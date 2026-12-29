package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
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

/** 通过分组路线、共享仓储、写前日志和实际载体转移内核验证库存与投液。 */
public final class StorageCarrierStockTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String WATER="5:water:null",FULL="filled-cell",PRODUCT="product";
    private static final Endpoint CHEST=Endpoint.inventory("world",0,8,4,0,3,1,1);
    private static final Endpoint INPUT=Endpoint.inventory("world",0,9,4,0,2,0,1);
    private static final Endpoint OUT=INPUT.inventorySlot(2,1,1);
    private static final Address TANK=new Address("world",0,9,4,0,1);
    private static final List<String> failures=new ArrayList<>();
    private static int checks;

    public static void main(String[] args)throws Exception {
        cuttingSawFallback(false);
        cuttingSawFallback(true);
        Fixture carried=new Fixture(6480,10,false);
        carried.access.bag.set(4,new Stack(FULL,7,64,64));
        carried.advance();
        check(carried.completed()&&carried.left()==10&&carried.access.fluidAmount==6480
                &&carried.carried("empty")==6&&carried.carried("residual-520")==1,
                "背包已有七件时不动仓储，使用真实载体转移",carried);

        Fixture full=new Fixture(6480,10,false);
        full.access.delayWalk=true;
        full.advance();
        check(full.completed()&&full.left()==3&&full.access.fluidAmount==6480
                &&full.carried("empty")==6&&full.carried("residual-520")==1&&full.carried(FULL)==0,
                "可部分排液的 1000 mB 容器只取七件，空容器及 520 mB 余液留包",full);
        check(full.access.fluidWrites==7&&full.access.fluidReplaces==7
                &&full.access.filledIdentities.stream().allMatch(WATER::equals)
                &&!SerialRuntimeJournal.needsReview(full.access.file,"world"),"七次注液均有完整回执",full);

        Fixture partial=new Fixture(1500,4,false);
        partial.access.bag.set(4,new Stack(FULL,1,64,64));
        partial.advance();
        check(partial.completed()&&partial.left()==3&&partial.access.fluidAmount==1500
                &&partial.carried("empty")==1&&partial.carried("residual-500")==1,"先抵扣背包，只取一件补足差量",partial);
        Fixture residual=new Fixture(2480,10,false);
        residual.access.knownCarrierContents.put("prior-480",new Contents(WATER,480,true));
        residual.access.bag.set(4,new Stack("prior-480",1,64,64));
        residual.advance();
        check(residual.completed()&&residual.left()==8&&residual.carried("empty")==3
                &&residual.access.movedFluidAmounts.equals(Arrays.asList(480,1000,1000)),
                "已有 480 mB 余液时从仓储只取两件，先用余量再用整件",residual);

        Fixture shortfall=new Fixture(6480,6,false);
        shortfall.advance();
        check(shortfall.run.missing()!=null&&WATER.equals(shortfall.run.missing().identity)
                &&shortfall.run.missing().amount==480&&shortfall.untouched(),"六件只差 480 mB，缺料时不搬运",shortfall);

        Fixture conflict=new Fixture(1000,1,true);
        conflict.advance();
        check(conflict.run.missing()!=null&&conflict.untouched(),"同一件不能同时作物品原料与流体来源",conflict);
        Fixture separate=new Fixture(1000,2,true);
        separate.advance();
        check(separate.completed()&&separate.left()==0&&separate.carried("empty")==1
                &&separate.access.actions.stream().filter("FEED"::equals).count()==1
                &&separate.access.fluidAmount==1000,"两件分别供物品和流体，不应全量排除",separate);

        Fixture fixed=new Fixture(2000,3,false);
        fixed.access.knownCarrierContents.put(FULL,new Contents(WATER,1000,false));
        fixed.advance();
        check(fixed.completed()&&fixed.left()==1&&fixed.carried("empty")==2
                &&fixed.access.movedFluidAmounts.equals(Arrays.asList(1000,1000)),"固定载体可按完整两件供液",fixed);
        Fixture indivisible=new Fixture(1500,3,false);
        indivisible.access.knownCarrierContents.put(FULL,new Contents(WATER,1000,false));
        indivisible.advance();
        check(!indivisible.completed()&&indivisible.access.fluidWrites==0&&indivisible.access.fluidAmount==0
                &&(!indivisible.run.running()||indivisible.run.missing()!=null),
                "整件 1000 mB 无法合成准确的 1500 mB，不得提前投液或过投",indivisible);
        Fixture wrong=new Fixture(1000,3,false);
        wrong.access.knownCarrierContents.put(FULL,new Contents("4:lava:null",1000,true));
        wrong.advance();
        check(wrong.untouched()&&wrong.run.missing()!=null&&wrong.run.missing().amount==1000,
                "同容量其他流体不能抵扣",wrong);

        Fixture denied=new Fixture(1000,2,false);
        denied.access.deniedTakeSource=CHEST;
        denied.advance();
        check(denied.untouched()&&denied.left()==2&&!denied.completed()
                &&(!denied.run.running()||denied.run.missing()!=null),"真实取出许可被拒时不得取料或投液",denied);
        Fixture inaccessible=new Fixture(1000,2,false);
        inaccessible.access.stockSide=4;
        inaccessible.advance();
        check(inaccessible.untouched()&&inaccessible.run.missing()!=null&&inaccessible.run.missing().amount==1000,
                "盘点时无取出权限的槽不得抵扣",inaccessible);

        Fixture pending=new Fixture(1000,2,false);
        for(int i=0;i<200&&pending.run.running()&&pending.run.missing()==null&&pending.access.actions.isEmpty();i++){
            pending.tick();
        }
        for(int i=0;i<20;i++){pending.access.sequence++;pending.run.tick();}
        check(pending.access.actions.equals(Collections.singletonList("TAKE"))&&pending.access.fluidWrites==0
                &&pending.access.fluidGate!=null&&!pending.access.fluidGate.isDone()&&pending.access.durable.get("receipt")!=null,
                "取出回执持久化前不注液或再次取出",pending);
        pending.advance();
        check(pending.completed()&&pending.left()==1&&pending.access.fluidWrites==1,"取料回执确认后仅完成一次注液",pending);

        Fixture unknown=new Fixture(1000,2,false);
        unknown.access.failTakeAfterMutation=true;
        unknown.advance();
        for(int i=0;i<40;i++){unknown.tick();}
        check("BLOCKED".equals(unknown.run.status().get("phase"))&&unknown.left()==1
                &&unknown.access.actions.equals(Collections.singletonList("TAKE"))&&unknown.access.fluidWrites==0
                &&SerialRuntimeJournal.needsReview(unknown.access.file,"world"),"取出已执行但回执中断时保留写前记录，不重发或注液",unknown);
        fluidSupplyDeliversToBackpack();
        lastStorageSlotIsExact();
        alternativeReservesOnlyNecessaryCarriers(false);
        alternativeReservesOnlyNecessaryCarriers(true);
        Fixture reserved=new Fixture(2000,2,true,3,true);
        reserved.access.knownCarrierContents.put("second",new Contents(WATER,1000,true));
        reserved.access.values.put(CHEST.inventorySlot(3,2,1).physicalSlotId(),new Stack("second",1,64,64));
        for(int tick=0;tick<180&&reserved.access.actions.isEmpty()&&reserved.run.running();tick++){reserved.tick();}
        check(reserved.access.actions.equals(Collections.singletonList("TAKE"))&&reserved.left()==1,
                "归并相同容量不能搬走首槽预留的整件",reserved);
        reserved.advance();
        check(reserved.completed()&&reserved.access.fluidAmount==2000,"两槽分别取液后仍有一件可投入",reserved);

        if(!failures.isEmpty()){throw new AssertionError(String.join("\n",failures));}
        System.out.println("StorageCarrierStockTest: "+checks+" checks passed");
    }

    private static void lastStorageSlotIsExact()throws Exception {
        Fixture exact=new Fixture(480,1,false,37);
        exact.access.knownCarrierContents.put(FULL,new Contents(WATER,1000,false));
        exact.access.knownCarrierContents.put("exact",new Contents(WATER,480,false));
        for(int i=0;i<37;i++){
            exact.access.values.put(CHEST.inventorySlot(37,i,1).physicalSlotId(),new Stack(i==36?"exact":FULL,1,64,64));
        }
        exact.advance();
        boolean untouched=true;
        for(int i=0;i<36;i++){
            Stack slot=exact.access.values.get(CHEST.inventorySlot(37,i,1).physicalSlotId());
            untouched&=FULL.equals(slot.item)&&slot.count==1;
        }
        check(exact.completed()&&untouched&&exact.access.values.get(CHEST.inventorySlot(37,36,1).physicalSlotId()).count==0
                &&exact.access.actions.equals(Arrays.asList("TAKE","COLLECT"))&&exact.carried("empty")==1
                &&exact.access.movedFluidAmounts.equals(Collections.singletonList(480)),
                "前 36 槽均为固定 1000 mB，必须取第 37 槽精确的 480 mB",exact);
    }

    private static void alternativeReservesOnlyNecessaryCarriers(boolean spare)throws Exception {
        FakeAccess access=new FakeAccess();
        access.realFluid=true;access.autoProduce=false;access.fluidTotals=Collections.emptyMap();
        access.knownCarrierContents.put(FULL,new Contents(WATER,1000,false));
        access.knownCarrierContents.put("lava-cell",new Contents("4:lava:null",1000,false));
        access.bag.set(4,new Stack(FULL,1,64,64));
        access.bag.set(5,new Stack("lava-cell",1,64,64));
        access.bag.set(6,new Stack("ordinary",1,64,64));
        if(spare){
            access.knownCarrierContents.put("spare",new Contents(WATER,1000,false));
            access.bag.set(7,new Stack("spare",1,64,64));
        }
        Map<String,Long> items=new LinkedHashMap<>();
        items.put(FULL,1L);items.put("lava-cell",1L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"mixed-inputs",PRODUCT,1,1,items,Collections.emptyMap(),
                Collections.singletonMap(WATER,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),1,false,Collections.singletonMap(FULL,Arrays.asList(FULL,"ordinary")));
        ExecutionPlan plan=ExecutionPlan.compile("mixed-carriers",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint a=INPUT.inventorySlot(3,0,1),b=INPUT.inventorySlot(3,1,1),out=INPUT.inventorySlot(3,2,1);
        List<SerialRoute.Node> steps=Arrays.asList(new SerialRoute.Node("a",SerialRoute.Kind.ITEM_INPUT,FULL,1,a,null),
                new SerialRoute.Node("b",SerialRoute.Kind.ITEM_INPUT,"lava-cell",1,b,null),
                new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,WATER,1000,null,TANK),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,PRODUCT,1,out,null));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(a,FULL),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.alternativeItemKey(a,FULL,"ordinary"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(b,"lava-cell"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(TANK,WATER),Capacity.fluid(4000));
        limits.put(SerialRecipeConfiguration.itemKey(out,PRODUCT),Capacity.item(64,64));
        Group group=new Group(0,recipe.recipeKey,Arrays.asList("a","b","water","out"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,steps).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",storage(plan)));
        for(int i=0;i<500&&run.running()&&run.missing()==null;i++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            if(access.fluidAmount==1000){access.values.putIfAbsent(out.physicalSlotId(),new Stack(PRODUCT,1,64,64));}
            access.sequence++;run.tick();
        }
        checks++;
        if(!"COMPLETED".equals(run.status().get("phase"))||!access.attemptedFeedItems.equals(Arrays.asList(spare?FULL:"ordinary","lava-cell"))
                ||!access.movedFluidAmounts.equals(Collections.singletonList(1000))||!"empty".equals(access.bag.get(spare?7:4).item)){
            failures.add("水载体可用普通物品替代，熔岩载体必须整件投入，水载体只供水 "+run.status()+" "+access.attemptedFeedItems);
        }
    }

    private static void fluidSupplyDeliversToBackpack()throws Exception {
        FakeAccess access=new FakeAccess();
        access.delayWalk=true;
        access.realFluid=true;access.autoProduce=false;access.fluidTotals=Collections.emptyMap();
        access.knownCarrierContents.put(FULL,new Contents(WATER,1000,false));
        access.knownCarrierContents.put("prior-600",new Contents(WATER,600,true));
        access.bag.set(4,new Stack("prior-600",1,64,64));
        access.values.put(CHEST.physicalSlotId(),new Stack(FULL,10,64,64));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"water-supply",WATER,20000,1000,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),
                true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("supply-water",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node in=new SerialRoute.Node("ore",SerialRoute.Kind.ITEM_INPUT,"ore",1,INPUT,null);
        SerialRoute.Node out=new SerialRoute.Node("water",SerialRoute.Kind.FLUID_OUTPUT,WATER,1000,null,TANK);
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(INPUT,"ore"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(TANK,WATER),Capacity.fluid(4000));
        Group recipeGroup=new Group(0,recipe.recipeKey,Arrays.asList(in.id,out.id),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(in,out)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(recipeGroup)));
        SerialRouteRun.Missing need=SerialRouteRun.Missing.preflight(WATER,true,1500,2100);
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,
                "episode",storage(plan),need));
        for(int i=0;i<500&&run.running()&&run.missing()==null;i++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;run.tick();
        }
        checks++;
        if(!"COMPLETED".equals(run.status().get("phase"))||access.values.get(CHEST.physicalSlotId()).count!=8
                ||access.bag.stream().filter(slot->FULL.equals(slot.item)).mapToLong(slot->slot.count).sum()!=2
                ||!"prior-600".equals(access.bag.get(4).item)||access.fluidWrites!=0
                ||!access.actions.equals(Collections.singletonList("TAKE"))||SerialRuntimeJournal.needsReview(access.file,"world")){
            failures.add("补料只按父任务缺口取两只整件载体入包，不在仓储中直接排液 "+run.status()+" "+access.actions);
        }
    }

    private static StationBindings storage(ExecutionPlan plan){
        return StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(CHEST.inventorySlot(3,0,1),3,Collections.singletonList(CHEST.slot));
    }

    private static void check(boolean success,String message,Fixture fixture){
        checks++;
        if(!success){failures.add(message+" "+fixture.run.status().get("phase")+" "+fixture.run.status().get("reason")
                +" missing="+fixture.run.status().get("reasonItems")+" actions="+fixture.access.actions
                +" left="+fixture.left()+" mB="+fixture.access.fluidAmount+" moves="+fixture.access.movedFluidAmounts);}
    }

    private static void cuttingSawFallback(boolean thirdChoice)throws Exception {
        String oil="9:lubricant:null";
        String distilled="17:ic2distilledwater:null";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"saw",PRODUCT,2,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap(oil,84L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(PRODUCT),
                Collections.emptyMap(),Collections.singletonMap(oil,Arrays.asList(oil,distilled,WATER)),
                Collections.singletonMap(oil,Collections.singletonMap(WATER,337L)));
        ExecutionPlan plan=ExecutionPlan.compile("saw",Collections.singletonList(recipe),Collections.singletonList(0));
        FakeAccess access=new FakeAccess();
        access.realFluid=true;access.autoProduce=false;access.fluidTotals=Collections.emptyMap();
        access.knownCarrierContents.put(FULL,new Contents(WATER,1000,true));
        access.values.put(CHEST.physicalSlotId(),new Stack(FULL,2,64,64));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        if(thirdChoice){
            limits.put(SerialRecipeConfiguration.alternativeFluidKey(TANK,oil,distilled),Capacity.fluid(4000));
        }else{limits.put(SerialRecipeConfiguration.fluidKey(TANK,oil),Capacity.fluid(128000));}
        limits.put(SerialRecipeConfiguration.itemKey(OUT,PRODUCT),Capacity.item(64,64));
        Group group=new Group(0,recipe.recipeKey,Arrays.asList("input","out"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("input",SerialRoute.Kind.FLUID_INPUT,oil,84,null,TANK),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,PRODUCT,1,OUT,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",storage(plan));
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<512&&run.running()&&run.missing()==null;tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            if(access.fluidAmount==674){access.values.putIfAbsent(OUT.physicalSlotId(),new Stack(PRODUCT,2,64,64));}
            access.sequence++;run.tick();
        }
        if(!"COMPLETED".equals(run.status().get("phase"))||!access.movedFluidAmounts.equals(Collections.singletonList(674))
                ||access.values.get(CHEST.physicalSlotId()).count!=1||access.bag.stream().noneMatch(slot->"residual-326".equals(slot.item))){
            throw new AssertionError("应按每份 337 mB 取一件水并准确投入两份，余 326 mB "+run.status()+access.movedFluidAmounts);
        }
        checks++;
    }

    private static final class Fixture {
        final FakeAccess access=new FakeAccess();
        final SerialRouteRun run;
        final int required;
        Fixture(int amount,int count,boolean itemInput)throws Exception {
            this(amount,count,itemInput,0);
        }
        Fixture(int amount,int count,boolean itemInput,int allSlots)throws Exception {
            this(amount,count,itemInput,allSlots,false);
        }
        Fixture(int amount,int count,boolean itemInput,int allSlots,boolean fluidFirst)throws Exception {
            required=amount;
            access.realFluid=true;access.autoProduce=false;access.fluidTankCapacity=8000;
            access.fluidTotals=Collections.emptyMap();
            access.knownCarrierContents.put(FULL,new Contents(WATER,1000,true));
            access.values.put(CHEST.physicalSlotId(),new Stack(FULL,count,64,64));
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"water-use",PRODUCT,1,1,
                    itemInput?Collections.singletonMap(FULL,1L):Collections.emptyMap(),Collections.emptyMap(),
                    Collections.singletonMap(WATER,(long)amount),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("storage-carrier",Collections.singletonList(recipe),Collections.singletonList(0));
            List<SerialRoute.Node> steps=new ArrayList<>();
            Map<String,Capacity> limits=new LinkedHashMap<>();
            if(itemInput){
                steps.add(new SerialRoute.Node("item",SerialRoute.Kind.ITEM_INPUT,FULL,1,INPUT,null));
                limits.put(SerialRecipeConfiguration.itemKey(INPUT,FULL),Capacity.item(64,64));
            }
            steps.add(new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,WATER,amount,null,TANK));
            steps.add(new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,PRODUCT,1,OUT,null));
            limits.put(SerialRecipeConfiguration.fluidKey(TANK,WATER),Capacity.fluid(8000));
            limits.put(SerialRecipeConfiguration.itemKey(OUT,PRODUCT),Capacity.item(64,64));
            if(fluidFirst){Collections.swap(steps,0,1);}
            List<String> ids=new ArrayList<>();
            for(SerialRoute.Node step:steps){ids.add(step.id);}
            Group group=new Group(0,recipe.recipeKey,ids,limits);
            SerialRoute route=new SerialRoute("world",PLAYER,0,steps).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
            StationBindings bindings=allSlots==0?storage(plan):StationBindings.empty(plan,"world","episode",PLAYER,0)
                    .putStorageContainer(CHEST.inventorySlot(allSlots,0,1),allSlots);
            run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",bindings));
        }
        int left(){return access.values.get(CHEST.physicalSlotId()).count;}
        long carried(String item){return access.bag.stream().filter(slot->item.equals(slot.item)).mapToLong(slot->slot.count).sum();}
        boolean completed(){return "COMPLETED".equals(run.status().get("phase"))&&carried(PRODUCT)==1;}
        boolean untouched(){return access.actions.isEmpty()&&access.fluidWrites==0;}
        void tick(){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            if(access.fluidAmount==required){access.values.putIfAbsent(OUT.physicalSlotId(),new Stack(PRODUCT,1,64,64));}
            access.sequence++;run.tick();
        }
        void advance(){
            for(int i=0;i<2000&&run.running()&&run.missing()==null;i++){tick();}
        }
    }
}
