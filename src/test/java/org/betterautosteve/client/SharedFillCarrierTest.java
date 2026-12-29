package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;

/** 从真实共享仓位置取整件，装液始终在已复核的背包内进行。 */
public final class SharedFillCarrierTest {
    private static final String WATER="5:water:null";
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private SharedFillCarrierTest() {}

    public static void main(String[] args)throws Exception {
        for(Scenario scenario:Scenario.values()){source(scenario);}
        output(false,false);output(true,false);output(false,true);
        System.out.println("SharedFillCarrierTest: "+checks+" checks passed");
    }

    private enum Scenario { EMPTY, PARTIAL, DENIED, RESERVED, INGREDIENT, BAG, FULL, SLOTS, STORES, DEPOSIT, OVERSIZED }
    private static void source(Scenario scenario)throws Exception {
        boolean wait=scenario==Scenario.DENIED||scenario==Scenario.RESERVED||scenario==Scenario.INGREDIENT;
        int initial=scenario==Scenario.PARTIAL||scenario==Scenario.DENIED?400:0;
        FakeAccess access=new FakeAccess();
        access.realFluid=true;access.combinationCarriers=true;access.delayWalk=true;
        access.fluidTotals=Collections.emptyMap();access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(3,3000);
        Address inlet=new Address("world",0,2,4,0,1),source=new Address("world",0,3,4,0,1);
        boolean split=scenario==Scenario.SLOTS||scenario==Scenario.STORES;
        int slots=scenario==Scenario.SLOTS||scenario==Scenario.DEPOSIT?2:1;
        Endpoint store=Endpoint.inventory("world",0,8,4,0,slots,0,1);
        Endpoint extra=slots==2?store.inventorySlot(slots,1,store.side):Endpoint.inventory("world",0,10,4,0,1,0,1);
        Endpoint out=Endpoint.inventory("world",0,2,4,0,2,1,1);
        String item=initial==0?"empty":"filled-"+initial;
        access.values.put(store.physicalSlotId(),new Stack(item,split?2:4,64,64));
        if(split){access.values.put(extra.physicalSlotId(),new Stack(item,1,64,64));}
        access.storedFillCapacity.put(item,1000);access.storedInitial.put(item,initial);
        SerialRoute.Node feed=new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,WATER,1000,null,inlet);
        SerialRoute.Node output=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",1,out,null);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"use","product",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("water",Collections.singletonList(recipe),Collections.singletonList(0));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putFluidPort(0,TaskConfiguration.Role.SOURCE,WATER,source).putStorageContainer(store,slots);
        if(scenario==Scenario.STORES){saved=saved.putStorageContainer(extra,1);}
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(feed,output));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        BackpackLedger ledger=new BackpackLedger();
        port.useStorage(new ChainStorage(Collections.singletonList(saved)));port.manageSpace(ledger);
        if(scenario==Scenario.DENIED){access.stockSide=5;}
        if(scenario==Scenario.OVERSIZED){
            access.bag.set(1,new Stack("filled-2000",1,64,64));access.carrierAmounts.put(1,2000);
            access.fixedCarriers.add(1);access.fluidTotals=Collections.singletonMap(WATER,2000L);
        }
        if(scenario==Scenario.BAG){
            access.bag.set(0,new Stack("empty",1,64,64));access.carrierCapacities.put(0,1000);
        }
        if(scenario==Scenario.RESERVED){
            ChainStock.Bag held=(ChainStock.Bag)field(port,"ancestorBag");
            held.holdItem(store.stockSlotId(),item,4);held.items.put(item,1L);
            access.bag.set(1,new Stack(item,1,64,64));access.carrierCapacities.put(1,1000);
        }
        if(scenario==Scenario.INGREDIENT||split){
            if(split){((ChainStock.Bag)field(port,"ancestorBag")).holdItem(store.stockSlotId(),item,1);}
            java.util.Map<?,?> held=(java.util.Map<?,?>)field(field(port,"carrierStock"),"committed");
            @SuppressWarnings("unchecked") java.util.Map<String,Long> demand=(java.util.Map<String,Long>)held;
            demand.put(item,split?1L:4L);
        }
        if(scenario==Scenario.FULL||scenario==Scenario.DEPOSIT){
            for(int i=0;i<36;i++){access.bag.set(i,new Stack("personal",64,64,64));}
            if(scenario==Scenario.DEPOSIT){
                access.bag.set(0,new Stack(null,0,64,64));
                java.util.List<Stack> prior=new java.util.ArrayList<>(access.bag);
                access.bag.set(0,new Stack("spare",1,64,64));ledger.confirmed(prior,access.bag);
            }
        }
        for(int tick=0;tick<600&&access.fluidWrites<2;tick++){
            if(wait&&tick==160){
                check(access.actions.isEmpty()&&access.fluidWrites==0,"拒绝取出权限时保留仓储和罐中液体");
                if(scenario==Scenario.DENIED){access.stockSide=-2;}
                else{access.values.put(store.physicalSlotId(),new Stack(item,5,64,64));}
            }
            if(tick==160&&scenario==Scenario.FULL){
                check(port.spaceWaiting()&&access.actions.isEmpty()&&access.fluidWrites==0,"满包没有任务余料时保护私人物品");
                access.bag.set(0,new Stack(null,0,64,64));
            }
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;
            SerialRouteRun.Progress progress=port.step(feed,1000);
            if(progress.blockage()!=null||progress.shortage()){throw new AssertionError("应取整件或等待，实际 "+progress.blockage());}
        }
        if(scenario==Scenario.BAG){
            check(access.actions.isEmpty()&&access.values.get(store.physicalSlotId()).count==4,"优先用背包，不借仓储");
        }else if(split){
            int first=access.values.get(store.physicalSlotId()).count;
            check(access.actions.equals(Collections.singletonList("TAKE"))&&first>=1&&first+access.values.get(extra.physicalSlotId()).count==2,
                    scenario+" 先保护一件专属仓位，再跨槽合计保留一件整件原料；剩下一件可取 "+access.actions);
        }else if(scenario==Scenario.DEPOSIT){
            check(access.actions.equals(Arrays.asList("DEPOSIT","TAKE"))&&"spare".equals(access.values.get(extra.physicalSlotId()).item),
                    "只暂存一件任务余料，随后取一件容器 "+access.actions);
        }else{
            int left=scenario==Scenario.RESERVED||scenario==Scenario.INGREDIENT?4:3;
            check(access.actions.equals(Collections.singletonList("TAKE"))&&access.values.get(store.physicalSlotId()).count==left,
                    scenario+" 按需只取一件，权限恢复后也不重复取 "+access.actions);
        }
        if(scenario==Scenario.OVERSIZED){check("filled-2000".equals(access.bag.get(1).item),"不拆分2000mB固定桶");}
        check(access.movedFluidAmounts.equals(Arrays.asList(1000-initial,1000))&&access.fluidByPort.get(3)==2000+initial,
                "原液只抵扣一次，实际抽取差额 "+access.movedFluidAmounts);
    }
    private static Object field(Object target,String name)throws Exception {
        java.lang.reflect.Field field=target.getClass().getDeclaredField(name);
        field.setAccessible(true);return field.get(target);
    }
    private static void output(boolean shared,boolean fixed)throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.combinationCarriers=true;
        int total=fixed?1500:600;
        access.fluidTotals=Collections.emptyMap();access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(2,total);
        Address output=new Address("world",0,2,4,0,1);
        Endpoint store=Endpoint.inventory("world",0,8,4,0,1,0,1);
        String item=fixed?"empty":"filled-400";access.storedFixed=fixed;
        access.values.put(store.physicalSlotId(),new Stack(item,2,64,64));
        access.storedFillCapacity.put(item,1000);access.storedInitial.put(item,fixed?0:400);
        SerialRoute.Node receipt=shared?SerialRoute.Node.collection("water",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(true,WATER,total)),Collections.emptyList(),Collections.singletonList(output)))
                :new SerialRoute.Node("water",SerialRoute.Kind.FLUID_OUTPUT,WATER,total,null,output);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"use","product",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("water",Collections.singletonList(recipe),Collections.singletonList(0));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(store,1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(receipt));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        port.useStorage(new ChainStorage(Collections.singletonList(saved)));port.manageSpace(new BackpackLedger());
        for(int tick=0;tick<300;tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;
            SerialRouteRun.Progress progress=port.step(receipt,total);
            if(progress.finished()){break;}
            if(progress.blockage()!=null){throw new AssertionError(progress.blockage());}
        }
        if(fixed){
            check(access.actions.equals(Collections.singletonList("TAKE"))&&access.movedFluidAmounts.equals(Collections.singletonList(1000))
                    &&access.values.get(store.physicalSlotId()).count==1&&access.fluidByPort.get(2)==500,
                    "固定桶只借能装满的一件，500mB余量等待其他容器");
            return;
        }
        check(access.actions.equals(Collections.singletonList("TAKE"))&&access.movedFluidAmounts.equals(Collections.singletonList(600))
                &&access.bag.get(0).item.equals("filled-1000")&&access.fluidByPort.get(2)==0,
                "收货只记实际抽取的600mB，不重复记入原有400mB "+access.movedFluidAmounts);
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
