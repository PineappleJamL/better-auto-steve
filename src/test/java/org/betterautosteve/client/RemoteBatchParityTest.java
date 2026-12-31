package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 实际回执改变了已冻结批次的可用量。确认缺料后不得继续搬运本批仍然够用的部分。 */
public final class RemoteBatchParityTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static Endpoint at(int x,int slot){return Endpoint.inventory("world",0,x,4,1,3,slot,1);}
    private static Stack stack(String item,int amount){return new Stack(item,amount,64,64);}
    private static RemoteOp.Result receipt(int moved,Map<Integer,Stack> slots,Stack... bag){
        return new RemoteOp.Result(Arrays.asList(bag),slots,Collections.emptyMap(),Collections.emptyMap(),moved,null);
    }
    private static RemoteSchedule start(){
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put("iron",4L);inputs.put("tin",1L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"alloy","plate",1,1,inputs,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("machine",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(at(2,0),"iron"),Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(at(2,1),"tin"),Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(at(2,2),"plate"),Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"alloy",
                Arrays.asList("a","b","out"),capacities,Collections.singletonMap("plate",1L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("a",SerialRoute.Kind.ITEM_INPUT,"iron",4,at(2,0),null),
                new SerialRoute.Node("b",SerialRoute.Kind.ITEM_INPUT,"tin",1,at(2,1),null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,at(2,2),null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        StationBindings storage=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(at(10,0),3,Collections.singletonList(0))
                .putStorageContainer(at(11,0),3,Collections.singletonList(0));
        Job job=new Job("main",plan,route,null,storage,null);
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),Collections.emptyMap());
        for(int i=0;i<8;i++){
            RemoteOp op=schedule.next();
            if(op.kind==Kind.TAKE){assert op.x()==10&&op.amount==2;return schedule;}
            assert !op.write();
            Map<Integer,Stack> slots=op.kind==Kind.BAG?Collections.emptyMap():
                    Collections.singletonMap(op.item.slot,op.x()==2?stack(null,0):stack("iron",2));
            schedule.accept(receipt(0,slots,stack("tin",1)));
        }
        throw new AssertionError("未派发首笔取料");
    }
    private static void missing(String id,Stack... bag){
        RemoteSchedule schedule=start();
        try{
            schedule.accept(receipt("iron".equals(id)?1:2,Collections.singletonMap(0,stack(null,0)),bag));
            RemoteOp extra=schedule.next();
            throw new AssertionError("已知缺 "+id+" 后仍派发 "+(extra==null?"等待":extra.kind));
        }catch(IllegalStateException blocked){
            assert blocked instanceof RemoteScheduleStock.Shortage:blocked;
            RemoteScheduleStock.Shortage missing=(RemoteScheduleStock.Shortage)blocked;
            assert missing.identity.equals(id)&&missing.amount==1&&!missing.fluid;
            assert !schedule.done()&&schedule.next()==null;
        }
    }
    private static void fluid(boolean loss){
        String water="5:water:null";
        Address tank=new Address("world",0,2,4,1,1);
        Address store=new Address("world",0,3,4,1,0);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"wet","plate",1,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap(water,1000L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("fluid",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.fluidKey(tank,water),Capacity.fluid(4000));
        limits.put(SerialRecipeConfiguration.itemKey(at(2,2),"plate"),Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"wet",Arrays.asList("in","out"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.FLUID_INPUT,water,1000,null,tank),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,at(2,2),null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        StationBindings storage=StationBindings.empty(plan,"world","episode",PLAYER,0).putFluidStore(store);
        Job job=new Job("main",plan,route,null,storage,null);
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),Collections.emptyMap());
        for(int i=0;i<8;i++){
            RemoteOp op=schedule.next();
            if(op.write()){
                assert op.kind==Kind.FLUID_FEED&&op.amount==1000;
                try{
                    schedule.accept(receipt(500,Collections.emptyMap(),loss?stack("empty",2):stack("half",1)));
                    RemoteOp next=schedule.next();
                    assert !loss&&next.kind==Kind.FLUID_FEED&&next.amount==500:"确认缺液后不应再去储罐取余量";
                }catch(IllegalStateException blocked){
                    assert loss&&blocked.getMessage().contains(water+" × 200 mB"):blocked;
                    assert schedule.next()==null;
                }
                return;
            }
            schedule.accept(new RemoteOp.Result(Collections.singletonList(stack("half",2)),
                    op.item==null?Collections.emptyMap():Collections.singletonMap(2,stack(null,0)),
                    op.fluid==store?Collections.singletonMap(water,300L):Collections.emptyMap(),
                    Collections.singletonMap("half",new Contents(water,500,true)),0,null,
                    op.fluid==tank?Tank.fromIdentity(null,0,4000):null));
        }
        throw new AssertionError("未派发注液");
    }
    private static void collectFluid(long measured,int moved,boolean partial,boolean shared){
        String water="5:water:null";
        Address output=new Address("world",0,2,4,1,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"wet",water,144,144,Collections.singletonMap("ice",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("fluid",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(at(2,0),"ice"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(output,water),Capacity.fluid(4000));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"wet",Arrays.asList("in","out"),limits);
        SerialRoute.Node collect=shared?SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(true,water,144)),Collections.emptyList(),Collections.singletonList(output)))
                :new SerialRoute.Node("out",SerialRoute.Kind.FLUID_OUTPUT,water,144,null,output);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"ice",1,at(2,0),null),collect))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        Job job=new Job("main",plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),Collections.emptyMap());
        for(int i=0;i<8;i++){
            RemoteOp op=schedule.next();
            if(op.kind==Kind.FEED){
                schedule.accept(receipt(1,Collections.emptyMap(),stack("empty",1)));
                RemoteOp read=schedule.next();
                assert read.kind==Kind.READ&&read.fluid==output:"收液前须实查产物，现为 "+read.kind+" × "+read.amount;
                if(shared){
                    // 首次实查为空。提交时刚产出整桶，服务端未写入，以同刻回执公布最新可抽量。
                    schedule.accept(receipt(0,Collections.emptyMap()));
                    RemoteOp empty=schedule.next();
                    assert empty.kind==Kind.FLUID_COLLECT&&empty.amount==144&&water.equals(empty.identity);
                    schedule.accept(new RemoteOp.Result(Collections.singletonList(stack("empty",1)),Collections.emptyMap(),
                            Collections.singletonMap(water,1000L),Collections.emptyMap(),0,null));
                    RemoteOp retry=schedule.next();
                    assert retry!=null&&retry.kind==Kind.READ&&retry.fluid==output:"确认零写入且刚出液，应复核同一输出口";
                }
                Map<String,Long> observed=new LinkedHashMap<>();
                observed.put("5:water:other",2000L);observed.put(water,measured);
                schedule.accept(new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),observed,
                        Collections.emptyMap(),0,null));
                RemoteOp take=schedule.next();
                assert take.kind==Kind.FLUID_COLLECT&&take.fluid==output&&water.equals(take.identity)&&take.amount==measured:
                        "收液只用授权端口同身份实测量，不能被 144 mB 门槛截断或计入其它液体";
                if(moved==0){
                    try{
                        schedule.accept(new RemoteOp.Result(Collections.singletonList(stack("empty",1)),Collections.emptyMap(),
                                Collections.singletonMap(water,measured+1000),Collections.emptyMap(),0,null));
                        throw new AssertionError("持续增长不能掩盖载体不足");
                    }catch(IllegalStateException expected){
                        assert expected.getMessage().contains("载体")&&schedule.next()==null;
                    }
                    return;
                }
                schedule.accept(new RemoteOp.Result(Collections.singletonList(stack("filled",1)),Collections.emptyMap(),
                        Collections.singletonMap(water,measured-moved),Collections.singletonMap("filled",new Contents(water,moved,partial)),moved,null));
                RemoteOp next=schedule.next();
                if(moved>=144){assert next==null&&schedule.done():"实收够量后不应重投";}
                else{assert !schedule.done()&&next!=null&&next.kind==Kind.READ:"仅按实际回执计量，未收足重新检查原口";}
                return;
            }
            assert !op.write();
            schedule.accept(receipt(0,Collections.emptyMap(),stack("ice",1),stack("empty",1)));
        }
        throw new AssertionError("未派发产液配方");
    }
    public static void main(String[] args){
        collectFluid(1000,1000,false,false);
        collectFluid(1000,1000,false,true);
        collectFluid(1000,0,false,true);
        collectFluid(1000,144,true,false);
        collectFluid(100,100,true,true);
        fluid(false);fluid(true);
        for(boolean empty:new boolean[]{true,false}){
            RemoteSchedule changed=start();
            try{
                changed.accept(receipt(0,Collections.singletonMap(0,empty?stack(null,0):stack("iron",2)),stack("tin",1)));
                throw new AssertionError("零搬运不能放行后续投料");
            }catch(IllegalStateException stopped){
                assert (stopped instanceof RemoteScheduleStock.Shortage)==empty:stopped;
                if(empty){assert ((RemoteScheduleStock.Shortage)stopped).amount==2;}
                assert changed.next()==null;
            }
        }
        missing("iron",stack("iron",1),stack("tin",1));
        missing("tin",stack("iron",2));
        RemoteSchedule schedule=start();
        schedule.accept(receipt(2,Collections.singletonMap(0,stack(null,0)),stack("iron",2),stack("tin",1)));
        RemoteOp second=schedule.next();
        assert second.kind==Kind.TAKE&&second.x()==11&&second.amount==2;
        schedule.accept(receipt(2,Collections.singletonMap(0,stack(null,0)),stack("iron",4),stack("tin",1)));
        assert schedule.next().amount==4;
        schedule.accept(receipt(1,Collections.emptyMap(),stack("iron",3),stack("tin",1)));
        RemoteOp rest=schedule.next();
        assert rest.kind==Kind.FEED&&rest.amount==3;
        schedule.accept(receipt(3,Collections.emptyMap(),stack("tin",1)));
        assert "tin".equals(schedule.next().identity);
        schedule.accept(receipt(1,Collections.emptyMap()));
        assert schedule.next().kind==Kind.COLLECT;
        schedule.accept(receipt(1,Collections.emptyMap(),stack("plate",1)));
        assert schedule.next()==null&&schedule.done();
        System.out.println("RemoteBatchParityTest passed");
    }
}
