package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
    private static Job recipe(){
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
        return new Job("main",plan,route,null,storage,null);
    }
    private static RemoteSchedule start(){
        Job job=recipe();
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
    private static void shortageOnNoSpace(){
        RemoteSchedule schedule=start();
        Stack[] bag=new Stack[36];
        Arrays.fill(bag,stack("private",64));
        try{
            // 取铁时背包已满，原先预留的锡也已消失。服务端明确未写入，且已给出完整背包。
            schedule.accept(RemoteOp.Result.noSpace(Arrays.asList(bag),Collections.emptyMap()));
            throw new AssertionError("缺位回执已确认缺锡，不得继续取铁或尝试腾位");
        }catch(RemoteScheduleStock.Shortage missing){
            assert "tin".equals(missing.identity)&&missing.amount==1&&!missing.fluid;
            assert !schedule.done()&&schedule.next()==null;
        }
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
    private static void collectAfterSpaceRecovery(RemoteSchedule schedule,RemoteOp take){
        Stack[] full=new Stack[36];
        Arrays.fill(full,stack("private",64));
        full[0]=stack("empty",59);full[1]=stack("empty",5);
        schedule.accept(RemoteOp.Result.noSpace(Arrays.asList(full),Collections.emptyMap()));
        assert schedule.next().kind==Kind.BAG:"零写入后先复核主背包";
        schedule.accept(receipt(0,Collections.emptyMap(),full));
        assert schedule.next().kind==Kind.MERGE:"优先检查可合并的空载体";
        full[0]=stack("empty",64);full[1]=stack(null,0);
        schedule.accept(receipt(1,Collections.emptyMap(),full));
        RemoteOp retry=schedule.next();
        assert retry.kind==Kind.FLUID_COLLECT&&retry.fluid==take.fluid&&retry.amount==take.amount
                &&retry.identity.equals(take.identity):"腾位不能重新投料、跳过当前收货或扣除缺位请求";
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
                if(shared&&moved==1000){collectAfterSpaceRecovery(schedule,take);}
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
    // 本轮上一步已收的锡暂存到可取回仓位，先取铁投料，随后从原授权仓位取回锡。
    private static void stowLaterInput(){
        Job job=recipe();
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),Collections.emptyMap());
        Stack[] bag=new Stack[36];
        Arrays.fill(bag,stack("private",64));
        bag[35]=stack(null,0);
        RemoteScheduleStock stock=schedule.stock;
        stock.backpack.accept(new RemoteOp(Kind.BAG,null,null,null,0,null),receipt(0,Collections.emptyMap(),bag),0);
        bag[35]=stack("tin",1);
        stock.backpack.accept(RemoteOp.take(at(11,0),"tin",1,false),receipt(1,Collections.singletonMap(0,stack(null,0)),bag),0);
        boolean stowed=false,ironFed=false,tinFed=false;
        for(int tick=0;tick<32&&!schedule.done();tick++){
            RemoteOp op=schedule.next();
            if(op==null){continue;}
            Map<Integer,Stack> slots=new LinkedHashMap<>();
            if(op.kind==Kind.READ){
                slots.put(op.item.slot,op.x()==10?stack("iron",4):stack(null,0));
            }else if(op.kind==Kind.STOW){
                assert !stowed&&op.x()==11&&op.bagSlot==35&&op.identity.equals("tin")&&op.amount==1;
                slots.put(0,bag[35]);bag[35]=stack(null,0);stowed=true;
            }else if(op.kind==Kind.TAKE){
                assert stowed&&bag[35].count==0;
                assert ironFed?op.x()==11&&op.identity.equals("tin"):op.x()==10&&op.identity.equals("iron");
                bag[35]=stack(op.identity,(int)op.amount);slots.put(0,stack(null,0));
            }else if(op.kind==Kind.FEED){
                assert op.identity.equals(bag[35].item)&&op.amount==bag[35].count;
                if(ironFed){assert !tinFed&&op.identity.equals("tin");tinFed=true;}else{ironFed=true;}
                bag[35]=stack(null,0);
            }else if(op.kind==Kind.COLLECT){
                assert tinFed;bag[35]=stack("plate",1);slots.put(2,stack(null,0));
            }else{assert op.kind==Kind.BAG;}
            int moved=op.kind==Kind.COLLECT?1:op.write()?(int)op.amount:0;
            schedule.accept(receipt(moved,slots,bag));
        }
        assert stowed&&ironFed&&tinFed&&schedule.done():"整链预留不应锁死可重取的本批后续投入";
    }
    private static void waitForAssignedInputs(){
        ExecutionPlan.Node producer=new ExecutionPlan.Node(0,"mill","dust",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node consumer=new ExecutionPlan.Node(1,"press","plate",2,1,Collections.singletonMap("dust",1L),
                Collections.emptyMap(),Collections.singletonList(0),true);
        ExecutionPlan plan=ExecutionPlan.compile("chain",Arrays.asList(producer,consumer),Collections.singletonList(1));
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        List<SerialRecipeConfiguration.SlotCandidates> slots=new ArrayList<>();
        for(ExecutionPlan.Node recipe:Arrays.asList(producer,consumer)){
            Endpoint input=at(2+recipe.id,0),output=at(2+recipe.id,1);
            String in="in-"+recipe.id,out="out-"+recipe.id,material=recipe.inputsPerRun.keySet().iterator().next();
            nodes.add(new SerialRoute.Node(in,SerialRoute.Kind.ITEM_INPUT,material,1,input,null));
            nodes.add(new SerialRoute.Node(out,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,output,null));
            slots.add(new SerialRecipeConfiguration.SlotCandidates(recipe.id,in,true,false,input,null,
                    Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,material,1,"NEI",true))));
            Map<String,Capacity> caps=new LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(input,material),Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(output,recipe.output),Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(in,out),caps));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups,slots));
        Job job=new Job("main",plan,route,null,null,null);
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(job));
        stock.bag=Arrays.asList(stack("ore",1),stack("dust",1));
        RemoteSchedulePlan projection=new RemoteSchedulePlan(stock,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap());
        List<RemoteScheduleBatch> ready=projection.batches(job,new LinkedHashMap<>());
        assert ready.size()==1&&ready.get(0).next(0,projection.heldItems()).identity.equals("ore"):
                "逐槽现货只够一份，仍有一份依赖待收，不应提前拆出下游批次";
        stock.bag=Collections.singletonList(stack("dust",2));
        ready=projection.batches(job,new LinkedHashMap<>());
        assert ready.size()==1&&ready.get(0).next(1,projection.heldItems()).amount==2:"收齐上游后按两份冻结下游";
    }
    private static void recheckWholeCarrier(){
        String water="5:water:null";
        Address input=new Address("world",0,2,4,1,1);
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"wet","plate",1,1,Collections.singletonMap("cell",1L),
                Collections.emptyMap(),Collections.singletonMap(water,500L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("wet",Collections.singletonList(node),Collections.singletonList(0));
        Map<String,Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(at(2,0),"cell"),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(at(2,2),"plate"),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.fluidKey(input,water),Capacity.fluid(4000));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"wet",Arrays.asList("cell","wet","out"),caps);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("cell",SerialRoute.Kind.ITEM_INPUT,"cell",1,at(2,0),null),
                new SerialRoute.Node("wet",SerialRoute.Kind.FLUID_INPUT,water,500,null,input),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,at(2,2),null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        StationBindings stores=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(at(10,0),3,Collections.singletonList(0));
        Job job=new Job("main",plan,route,null,stores,null);
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(job));
        stock.contents.put("cell",new Contents(water,500,true));
        stock.update(new RemoteOp(Collections.singletonMap(0,at(10,0))),receipt(0,Collections.singletonMap(0,stack("cell",2))));
        RemoteSchedulePlan projection=new RemoteSchedulePlan(stock,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap());
        RemoteScheduleBatch batch=projection.batches(job,new LinkedHashMap<>()).get(0);
        RemoteOp take=batch.next(0,projection.heldItems());
        assert take.kind==Kind.TAKE&&take.amount==1;
        RemoteOp.Result result=receipt(1,Collections.singletonMap(0,stack(null,0)),stack("cell",1));
        stock.update(take,result);
        try{
            batch.accept(take,result,1);
            throw new AssertionError("取料回执只剩一件物品，不能同时抵扣其内含液体");
        }catch(RemoteScheduleStock.Shortage missing){
            assert missing.fluid&&missing.identity.equals(water)&&missing.amount==500;
        }
    }
    public static void main(String[] args){
        recheckWholeCarrier();
        waitForAssignedInputs();
        shortageOnNoSpace();
        stowLaterInput();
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
