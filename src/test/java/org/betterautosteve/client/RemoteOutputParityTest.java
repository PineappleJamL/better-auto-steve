package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.network.RemoteProtocolTest;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

public final class RemoteOutputParityTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint OUT=Endpoint.inventory("world",0,2,4,1,2,1,1);
    private static void check(boolean test,String reason){if(!test){throw new AssertionError(reason);}}
    private static RemoteOp.Result answer(int moved,Stack seen,Stack... bag){
        return new RemoteOp.Result(Arrays.asList(bag),Collections.singletonMap(OUT.slot,seen),
                Collections.emptyMap(),Collections.emptyMap(),moved,null);
    }
    private static RemoteOp next(RemoteSchedule schedule){
        for(int i=0;i<50;i++){
            RemoteOp op=schedule.next();
            if(op!=null){return op;}
        }
        throw new AssertionError("没有下一条动作 "+schedule.status());
    }
    private static void candidates(boolean shared){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"pool","dust",1,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),Arrays.asList("dust","other"));
        ExecutionPlan plan=ExecutionPlan.compile("pool",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node out=shared?SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"dust",1)),Collections.singletonList(OUT),Collections.emptyList()))
                :new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"dust",1,OUT,null);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        Map<String,Long> vector=new LinkedHashMap<>();vector.put("dust",1L);vector.put("other",1L);
        for(String name:vector.keySet()){
            caps.put(SerialRecipeConfiguration.itemKey(OUT,name),SerialRecipeConfiguration.Capacity.item(64,64));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(out)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"pool",
                        Collections.singletonList("out"),caps,vector,Collections.emptyMap()))));
        Job job=new Job("nei-group:"+PLAYER,plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),Collections.emptyMap());
        Stack empty=new Stack(null,0,64,64);
        while(!schedule.initialStockReady()){
            RemoteOp op=next(schedule);check(!op.write(),"盘点期间不得收货");
            schedule.accept(answer(0,empty));
        }
        RemoteOp preferred=next(schedule);
        check(preferred.kind==Kind.COLLECT&&"dust".equals(preferred.identity),"先检书签产物");
        schedule.accept(answer(0,new Stack("other",1,64,64)));
        RemoteOp other=next(schedule);
        check(other.kind==Kind.COLLECT&&"other".equals(other.identity),"同一物理槽未检查 NEI 合法候选 shared="+shared);
        schedule.accept(answer(1,empty,new Stack("other",1,64,64)));
        check(schedule.next()==null&&schedule.done(),"合法候选形成同一份产量");
    }
    private static final String WATER="5:water:null",OIL="3:oil:null";
    private static final Address TANK=new Address("world",0,3,4,1,2);
    private static RemoteScheduleBatch batch(boolean liquid,boolean shared){
        return batch(liquid,shared,null);
    }
    private static RemoteScheduleBatch batch(boolean liquid,boolean shared,ChainStock reserved){
        Endpoint in=Endpoint.inventory("world",0,2,4,1,2,0,1);
        String id=liquid?WATER:"dust";
        int amount=liquid?1000:1;
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"machine",id,amount,amount,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                liquid?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("machine",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node input=new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,in,null);
        SerialRoute.Node output=shared?SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(liquid,id,amount)),
                liquid?Collections.emptyList():Collections.singletonList(OUT),liquid?Collections.singletonList(TANK):Collections.emptyList()))
                :new SerialRoute.Node("out",liquid?SerialRoute.Kind.FLUID_OUTPUT:SerialRoute.Kind.ITEM_OUTPUT,
                        id,amount,liquid?null:OUT,liquid?TANK:null);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(in,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        if(liquid){caps.put(SerialRecipeConfiguration.fluidKey(TANK,id),SerialRecipeConfiguration.Capacity.fluid(4000));}
        else{caps.put(SerialRecipeConfiguration.itemKey(OUT,id),SerialRecipeConfiguration.Capacity.item(64,64));}
        Map<String,Long> vector=Collections.singletonMap(id,(long)amount);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(input,output)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"machine",
                        Arrays.asList("in","out"),caps,liquid?Collections.emptyMap():vector,liquid?vector:Collections.emptyMap()))));
        Job job=new Job("nei-group:"+PLAYER,plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(job));
        stock.bag=Collections.singletonList(new Stack("raw",1,64,64));
        RemoteScheduleBatch step=new RemoteScheduleBatch(job,SerialRecipePlan.batch(plan,route,0,1),null,stock,
                SerialRecipePlan.calculate(plan,route,stock.carried(),Collections.emptyMap()),stock.carried(),null);
        if(reserved!=null){step.reserveOutputs(reserved);}
        step.machine.opened(new RemoteMachine.Reply());
        RemoteOp read=step.next(1,Collections.emptyMap());
        check(read.kind==Kind.READ&&read.outputCleanup&&read.boundOutput==liquid,"实际投料前先核已绑定的输出位置");
        java.util.function.Predicate<RemoteProtocol.Query> allowed=RemoteProtocolTest.readScope("world",0,
                stock.scope("world",0,Collections.singletonList(job)));
        RemoteProtocol.Query query=RemoteProtocolClient.stockRequest(read,"world",0,false,0,1,1);
        check(allowed.test(query),"投前输出查询须匹配本轮已授权范围");
        if(liquid){
            query.boundOutput=false;
            check(!allowed.test(query),"输出盘点许可不得当作输入许可");
        }
        return step;
    }
    private static RemoteOp.Result liquid(String id,int amount){
        return new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),
                0,null,Tank.fromIdentity(id,amount,4000));
    }
    private static void beforeFeed(boolean shared){
        RemoteScheduleBatch step=batch(false,shared);
        RemoteOp read=step.next(1,Collections.emptyMap());
        step.accept(read,answer(0,new Stack("other",3,64,64)),1);
        RemoteOp clear=step.next(2,Collections.emptyMap());
        check(clear.outputCleanup&&clear.kind==Kind.COLLECT&&clear.amount==3&&clear.item.sameInventorySlot(OUT),
                "先清理阻挡投料的旧物");
        Stack empty=new Stack(null,0,64,64);
        step.accept(clear,answer(3,empty),2);
        read=step.next(3,Collections.emptyMap());
        check(read.kind==Kind.READ&&!step.collecting(),"清理回执不能结算产量或推进投料");
        step.accept(read,answer(0,empty),3);
        RemoteOp feed=step.next(4,Collections.emptyMap());
        check(feed.kind==Kind.FEED,"确认清空后投料");
        step.accept(feed,answer(1,empty),4);
        check(step.collecting()&&!step.done()&&step.next(5,Collections.emptyMap()).kind==Kind.COLLECT,"仍须等待本批产物");
        step=batch(false,shared);
        step.accept(step.next(1,Collections.emptyMap()),answer(0,new Stack("dust",1,64,64)),1);
        check(step.next(2,Collections.emptyMap()).kind==Kind.FEED,"合法未满输出不误清");
        step=batch(false,shared);
        step.accept(step.next(1,Collections.emptyMap()),answer(0,new Stack("dust",64,64,64)),1);
        check(step.next(2,Collections.emptyMap()).outputCleanup,"已满输出先清理");
        step=batch(false,shared);
        try{
            step.accept(step.next(1,Collections.emptyMap()),answer(0,new Stack("other",1,64,2)),1);
            throw new AssertionError("输出槽容量改变不能清理");
        }catch(IllegalStateException expected){check(expected.getMessage().contains("容量"),"绑定槽容量改变");}
        step=batch(true,shared);
        try{
            step.accept(step.next(1,Collections.emptyMap()),new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),
                    Collections.emptyMap(),Collections.emptyMap(),0,null,Tank.fromIdentity(OIL,1000,2000)),1);
            throw new AssertionError("输出罐容量改变不能清理");
        }catch(IllegalStateException expected){check(expected.getMessage().contains("容量"),"绑定罐容量改变");}
        ChainStock reserved=new ChainStock();
        ChainStock.View view=new ChainStock.View(reserved);
        view.tank(reserved,ChainStock.inputKey(TANK,OIL,false),OIL,2000);
        check(view.reserve(reserved,OIL,true,1000)==0,"预留异液测试须有实际份额");
        step=batch(true,shared,reserved);
        try{
            step.accept(step.next(1,Collections.emptyMap()),liquid(OIL,2000),1);
            throw new AssertionError("存在预留的异液不能清理");
        }catch(IllegalStateException expected){check(expected.getMessage().contains("预留"),"保留整罐预留异液");}
        step=batch(true,shared);
        step.accept(step.next(1,Collections.emptyMap()),liquid(OIL,2000),1);
        clear=step.next(2,Collections.emptyMap());
        check(clear.kind==Kind.FLUID_COLLECT&&OIL.equals(clear.identity)&&clear.amount==2000
                &&clear.outputCapacity==4000&&clear.outputCleanup,"绑定输出异液须按实物和原容量清理");
        step.accept(clear,answer(1000,empty),2);
        step.accept(step.next(3,Collections.emptyMap()),liquid(OIL,1000),3);
        clear=step.next(4,Collections.emptyMap());
        check(clear.amount==1000,"部分收取后按现场剩余量继续");
        step.accept(clear,answer(1000,empty),4);
        step.accept(step.next(5,Collections.emptyMap()),liquid(null,0),5);
        check(step.next(6,Collections.emptyMap()).kind==Kind.FEED,"实体输出罐清空后才投料");
        step=batch(true,shared);
        step.accept(step.next(1,Collections.emptyMap()),liquid(WATER,1000),1);
        clear=step.next(2,Collections.emptyMap());
        check(clear.kind==Kind.FLUID_COLLECT&&clear.outputCleanup,"投前同液现货也单独结算");
        try{step.accept(clear,answer(0,empty),2);throw new AssertionError("清理未确认不能再投料");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("清理未确认"),"拒绝零回执");}
    }
    private static void pooledReservation(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"oil",WATER,1000,1000,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("liquid",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node output=new SerialRoute.Node("out",SerialRoute.Kind.FLUID_OUTPUT,WATER,1000,null,TANK);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"oil",
                        Collections.singletonList("out"),Collections.singletonMap(SerialRecipeConfiguration.fluidKey(TANK,WATER),
                        SerialRecipeConfiguration.Capacity.fluid(4000)),Collections.emptyMap(),Collections.singletonMap(WATER,1000L)))));
        Job job=new Job("nei-group:"+PLAYER,plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(job));
        ChainStock reserved=new ChainStock();
        ChainStock.View view=new ChainStock.View(reserved);
        view.tank(reserved,"tank:"+WATER,WATER,2000);
        check(view.reserve(reserved,WATER,true,2000)==0,"整链预留同液");
        RemoteOutputCheck check=new RemoteOutputCheck(job,SerialRecipePlan.batch(plan,route,0,1),stock,
                Collections.singletonMap(WATER,1000L));
        check.reserve(reserved);
        RemoteOp original=new RemoteOp(Kind.READ,null,TANK,null,0,null);
        stock.update(original,new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),
                Collections.singletonMap(WATER,2000L),Collections.emptyMap(),0,null));
        check.accept(check.next(),liquid(WATER,2000));
        RemoteOp clear=check.next();
        check(clear!=null&&clear.amount==1000,"只能释放本批必取的同液，不能占用其他批次的份额");
        RemoteOp.Result moved=new RemoteOp.Result(Collections.singletonList(new Stack("bucket",1,1,64)),Collections.emptyMap(),
                Collections.singletonMap(WATER,1000L),Collections.singletonMap("bucket",
                new org.betterautosteve.inventory.GenericFluidTransfer.Contents(WATER,1000,false)),1000,null);
        stock.update(clear,moved);check.accept(clear,moved);
        check.accept(check.next(),liquid(WATER,1000));
        check(check.next()==null,"分次装桶不能重复释放已取走的预留份额");
    }
    public static void main(String[] args){
        candidates(false);candidates(true);beforeFeed(false);beforeFeed(true);pooledReservation();
        System.out.println("RemoteOutputParityTest passed");
    }
}
