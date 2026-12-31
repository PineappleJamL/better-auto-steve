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
            assert blocked.getMessage().contains(id+" × 1"):blocked;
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
    public static void main(String[] args){
        fluid(false);fluid(true);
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
