package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 同批先收物品占满背包，流体从两个堆叠空单元拆出一只，需要额外结果槽。 */
public final class BackpackFluidFlowTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String WATER="5:water:null";
    private static final Endpoint IN=Endpoint.inventory("world",0,6,4,0,2,0,1);
    private static final Endpoint OUT=IN.inventorySlot(2,1,1);
    private static final Endpoint STORE=Endpoint.inventory("world",0,8,4,0,1,0,1);
    private static final Address TANK=new Address("world",0,10,4,0,1);

    public static void main(String[] args)throws Exception {
        run(false);
        run(true);
        System.out.println("BackpackFluidFlowTest passed: 2 scenarios");
    }
    private static void run(boolean shared)throws Exception {
        FakeAccess access=new FakeAccess();
        access.autoProduce=false;access.recipeProduction=true;access.recipeOutput=OUT;access.delayWalk=true;
        access.realFluid=true;access.combinationCarriers=true;access.fluidTotals=Collections.emptyMap();
        access.knownCarrierContents.put("filled-1000",new Contents(WATER,1000,true));
        access.bag.set(0,new Stack("raw",2,64,64));
        access.bag.set(1,new Stack("empty",2,64,64));access.carrierCapacities.put(1,1000);
        for(int slot=3;slot<36;slot++){access.bag.set(slot,new Stack("private"+slot,64,64,64));}
        access.values.put(STORE.physicalSlotId(),new Stack("other",64,64,64));
        List<SerialRoute.Node> nodes=new ArrayList<>();
        nodes.add(new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"raw",1,IN,null));
        if(shared){
            nodes.add(SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(Arrays.asList(
                    new SerialRoute.Resource(false,"product",1),new SerialRoute.Resource(true,WATER,1000)),
                    Collections.singletonList(OUT),Collections.singletonList(TANK))));
        }else{
            nodes.add(new SerialRoute.Node("item",SerialRoute.Kind.ITEM_OUTPUT,"product",1,OUT,null));
            nodes.add(new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_OUTPUT,WATER,1000,null,TANK));
        }
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","product",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,true);
        ExecutionPlan plan=ExecutionPlan.compile("fluid-space",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(IN,"raw"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(OUT,"product"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(TANK,WATER),Capacity.fluid(4000));
        List<String> ids=new ArrayList<>();
        for(SerialRoute.Node node:nodes){ids.add(node.id);}
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,ids,limits,
                Collections.singletonMap("product",1L),Collections.singletonMap(WATER,1000L));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(STORE,1);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        port.useStorage(new ChainStorage(Collections.singletonList(saved)));
        // 本轮取得的空单元也可入仓，但本次装液所需的数量须留在背包。
        BackpackLedger ledger=new BackpackLedger();
        List<Stack> before=new ArrayList<>(access.bag);before.set(1,new Stack(null,0,64,64));
        ledger.confirmed(before,access.bag);
        port.manageSpace(ledger);
        SerialRouteRun run=new SerialRouteRun(route,port);
        advance(access,run,160);
        if(!run.running()||!access.actions.equals(Arrays.asList("FEED","COLLECT"))||access.bag.get(2).count!=1){
            throw new AssertionError("应只收齐物品并继续等流体 "+run.status()+access.actions);
        }
        access.fluidAmount=1000;
        advance(access,run,350);
        if(!run.running()||run.missing()!=null||!access.actions.equals(Arrays.asList("FEED","COLLECT"))
                ||access.fluidAmount!=1000||access.fluidWrites!=0||access.bag.get(1).count!=2){
            throw new AssertionError("仓满时须保留两只空单元和槽内流体，已投不重做 "+run.status()+access.actions);
        }
        access.values.remove(STORE.physicalSlotId());
        advance(access,run,520);
        Stack stored=access.values.get(STORE.physicalSlotId());
        if(!"COMPLETED".equals(run.status().get("phase"))||!access.actions.equals(Arrays.asList("FEED","COLLECT","DEPOSIT"))
                ||stored==null||!"product".equals(stored.item)||stored.count!=1||access.bag.get(0).count!=1
                ||access.fluidWrites!=1||access.fluidReplaces!=1||access.fluidAmount!=0
                ||!access.movedFluidAmounts.equals(Collections.singletonList(1000))
                ||!"empty".equals(access.bag.get(1).item)||access.bag.get(1).count!=1
                ||!"filled-1000".equals(access.bag.get(2).item)||access.bag.get(2).count!=1
                ||SerialRuntimeJournal.evidence(access.file,"world").get("action")!=null){
            throw new AssertionError("腾位后只装一次 1000 mB，保留一只空单元，既有物品收货不得重复 "+run.status()+access.actions);
        }
    }
    private static void advance(FakeAccess access,SerialRouteRun run,int ticks){
        for(int i=0;i<ticks&&run.running();i++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;run.tick();
        }
    }
}
