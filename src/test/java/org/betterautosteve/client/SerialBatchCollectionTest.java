package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 只改变授权输出端的实物，不模拟机器运行状态。 */
public final class SerialBatchCollectionTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001",WATER="5:water:null";
    private static final Endpoint IN=Endpoint.inventory("world",0,10,4,0,3,0,1);
    private static final Endpoint OUT=IN.inventorySlot(3,1,1),SECOND=IN.inventorySlot(3,2,1);
    private static final Address TANK=new Address("world",0,11,4,0,1);
    private static int checks;

    public static void main(String[] args)throws Exception {
        for(boolean shared:new boolean[]{false,true}){
            gradualItems(shared);
            gradualFluid(shared);
            stalled(shared);
            countedStock(shared);
            tightTank(shared);
        }
        fullSlot();
        splitSlots();
        blockedSibling();
        candidates();
        System.out.println("SerialBatchCollectionTest: "+checks+" checks passed");
    }

    private static void gradualItems(boolean shared)throws Exception {
        Batch batch=new Batch(shared,false);
        for(int count=1;count<4;count++){
            batch.output(OUT,count,64);batch.advance(24);
            check(batch.access.actions.equals(Collections.singletonList("FEED"))&&batch.run.running(),
                    "有空间时分次出现的产物暂不拆收 "+batch.run.status()+batch.access.actions);
        }
        batch.output(OUT,4,64);batch.advance(30);
        batch.complete(1);
    }
    private static void gradualFluid(boolean shared)throws Exception {
        Batch batch=new Batch(shared,true);
        batch.access.fluidAmount=1000;batch.advance(18);
        check(batch.access.fluidWrites==0&&batch.access.probes==0&&batch.run.running(),
                "未到量时不规划载体、不抽液 "+batch.run.status());
        batch.access.fluidAmount=4000;batch.advance(120);
        check(batch.access.movedFluidAmounts.equals(Collections.singletonList(4000)),"等够后一次装满 "+batch.run.status());
        batch.complete(0);
    }
    private static void stalled(boolean shared)throws Exception {
        Batch batch=new Batch(shared,false);
        batch.output(OUT,1,64);batch.advance(4);
        for(int i=0;i<80;i++){batch.run.tick();}
        batch.advance(32);
        check(batch.access.actions.equals(Collections.singletonList("FEED")),"同一服务端刻内多次轮询不得耗尽40刻等待");
        batch.advance(32);
        check(batch.access.actions.equals(Arrays.asList("FEED","COLLECT"))&&batch.run.running(),"无增长有界退回部分收货，不能结批");
        batch.output(OUT,3,64);batch.advance(30);batch.complete(2);
    }
    private static void fullSlot()throws Exception {
        Batch batch=new Batch(true,false,1,0);
        batch.output(OUT,1,1);batch.advance(15);
        check(batch.access.actions.equals(Arrays.asList("FEED","COLLECT"))&&batch.run.running(),"满槽须及时让位 "+batch.run.status()+batch.access.actions);
        batch.output(SECOND,3,64);batch.advance(30);batch.complete(2);
    }
    private static void splitSlots()throws Exception {
        Batch batch=new Batch(true,false);
        batch.output(OUT,1,64);batch.output(SECOND,3,64);batch.advance(30);batch.complete(2);
    }
    private static void blockedSibling()throws Exception {
        Batch batch=new Batch(true,false);
        batch.output(OUT,1,64);batch.access.values.put(SECOND.physicalSlotId(),new Stack("foreign",1,64,64));
        batch.advance(30);
        check(batch.run.running()&&"output".equals(batch.run.status().get("nodeId"))
                &&batch.access.actions.equals(Arrays.asList("FEED","COLLECT"))
                &&batch.access.values.get(OUT.physicalSlotId()).count==1&&batch.access.values.get(SECOND.physicalSlotId()).count==0
                &&batch.access.bag.stream().anyMatch(stack->"foreign".equals(stack.item)&&stack.count==1),
                "共用输出槽异物先收进背包，不计入目标库存 "+batch.run.status());
        batch.output(OUT,4,64);batch.advance(30);batch.complete(2);
    }
    private static void candidates()throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"pool","dust",4,1,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),
                Arrays.asList("dust","other"));
        ExecutionPlan plan=ExecutionPlan.compile("pool",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node output=SerialRoute.Node.collection("output",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"dust",1)),Arrays.asList(OUT,SECOND),Collections.emptyList()));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        Map<String,Long> vector=new LinkedHashMap<>();
        for(String identity:recipe.verifiedOutputAlternatives){
            vector.put(identity,1L);
            for(Endpoint endpoint:Arrays.asList(OUT,SECOND)){limits.put(SerialRecipeConfiguration.itemKey(endpoint,identity),Capacity.item(64,64));}
        }
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"pool",
                Collections.singletonList("output"),limits,vector,Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        FakeAccess access=new FakeAccess();
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int i=0;i<40&&"GOAL".equals(run.status().get("phase"));i++){access.sequence++;run.tick();}
        access.values.put(OUT.physicalSlotId(),new Stack("dust",1,64,64));
        access.values.put(SECOND.physicalSlotId(),new Stack("other",3,64,64));
        for(int i=0;i<36&&run.running();i++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("COLLECT","COLLECT")),
                "同一候选池跨槽合计已够，不能等到停滞回退 "+run.status());
    }
    private static void countedStock(boolean shared)throws Exception {
        Batch batch=new Batch(shared,false,64,1);
        batch.output(OUT,3,64);batch.advance(14);
        check(batch.access.actions.equals(Collections.singletonList("FEED")),"已计入库存的1件不能再计入本批3件");
        batch.output(OUT,4,64);batch.advance(30);batch.complete(1);
    }
    private static void tightTank(boolean shared)throws Exception {
        Batch batch=new Batch(shared,true);
        batch.access.fluidAmount=3500;batch.advance(28);
        check(batch.access.movedFluidAmounts.equals(Collections.singletonList(3500))&&batch.run.running(),
                "罐余量500mB不足一份1000mB须及时让位 "+batch.run.status());
    }
    private static final class Batch {
        final FakeAccess access=new FakeAccess();
        final SerialRouteRun run;
        Batch(boolean shared,boolean fluid)throws Exception {this(shared,fluid,64,0);}
        Batch(boolean shared,boolean fluid,int firstLimit,int prior)throws Exception {
            access.autoProduce=false;
            access.bag.set(0,new Stack("raw",4,64,64));
            String identity=fluid?WATER:"dust";
            int unit=fluid?1000:1;
            Map<String,Capacity> limits=new LinkedHashMap<>();
            limits.put(SerialRecipeConfiguration.itemKey(IN,"raw"),Capacity.item(64,64));
            if(fluid){
                access.realFluid=true;access.combinationCarriers=true;access.fluidTotals=Collections.emptyMap();
                access.knownCarrierContents.put("filled-4000",new Contents(WATER,4000,true));
                access.bag.set(2,new Stack("empty",1,64,64));access.carrierCapacities.put(2,4000);
                limits.put(SerialRecipeConfiguration.fluidKey(TANK,WATER),Capacity.fluid(4000));
            }else{
                output(OUT,prior,firstLimit);
                limits.put(SerialRecipeConfiguration.itemKey(OUT,identity),Capacity.item(64,firstLimit));
                if(shared){limits.put(SerialRecipeConfiguration.itemKey(SECOND,identity),Capacity.item(64,64));}
            }
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"batch",identity,unit*4,unit,
                    Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),
                    Collections.emptyList(),true,fluid?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
            ExecutionPlan plan=ExecutionPlan.compile("batch",Collections.singletonList(recipe),Collections.singletonList(0));
            SerialRoute.Node input=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"raw",1,IN,null);
            SerialRoute.Node output=shared?SerialRoute.Node.collection("output",new SerialRoute.CollectionOutput(
                    Collections.singletonList(new SerialRoute.Resource(fluid,identity,unit)),
                    fluid?Collections.emptyList():Arrays.asList(OUT,SECOND),fluid?Collections.singletonList(TANK):Collections.emptyList()))
                    :new SerialRoute.Node("output",fluid?SerialRoute.Kind.FLUID_OUTPUT:SerialRoute.Kind.ITEM_OUTPUT,
                            identity,unit,fluid?null:OUT,fluid?TANK:null);
            SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(input,output)).withRecipes(
                    new SerialRecipeConfiguration(Collections.singletonList(
                            new SerialRecipeConfiguration.Group(0,"batch",Arrays.asList("input","output"),limits))));
            run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
            for(int i=0;i<100&&run.running()&&!"output".equals(run.status().get("nodeId"));i++){advance(1);}
            check("output".equals(run.status().get("nodeId"))&&access.values.get(IN.physicalSlotId()).count==4-prior,
                    "必须一次投足本批缺量 "+run.status());
        }
        void output(Endpoint endpoint,int count,int limit){access.values.put(endpoint.physicalSlotId(),new Stack(count==0?null:"dust",count,64,limit));}
        void advance(int ticks){
            for(int i=0;i<ticks&&run.running();i++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;run.tick();
            }
        }
        void complete(int collects){
            check("COMPLETED".equals(run.status().get("phase"))&&access.actions.size()==1+collects
                    &&Collections.frequency(access.actions,"FEED")==1,"只确认实际收货，不重复投料 "+run.status()+access.actions);
        }
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
