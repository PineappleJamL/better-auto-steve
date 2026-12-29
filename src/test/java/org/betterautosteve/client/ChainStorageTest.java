package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 未执行的链接也可贡献已授权仓储，机器输出及未配置的槽不能从别的任务借用。 */
public final class ChainStorageTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001",WATER="5:water:null";
    private final SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
    private final Endpoint a=at(4),b=at(7),other=b.inventorySlot(2,1,1);
    private final ExecutionPlan plan=plan("root","plate",2);
    private final ExecutionPlan linked=plan("child","part",4);
    private final StationBindings root=station(plan).putStorageContainer(a,2,Collections.singletonList(0));
    private final StationBindings child=station(linked).putStorageContainer(b,2,Collections.singletonList(0));
    private ChainStorageTest()throws Exception {access.autoProduce=false;access.delayWalk=true;}
    private static Endpoint at(int x){return Endpoint.inventory("world",0,x,4,0,2,0,1);}
    private static ExecutionPlan plan(String id,String product,int amount){
        return ExecutionPlan.compile(id,Collections.singletonList(new ExecutionPlan.Node(0,id,product,amount,1,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
    }
    private static StationBindings station(ExecutionPlan plan){return StationBindings.empty(plan,"world","episode",PLAYER,0);}
    private SerialRoute route(ExecutionPlan tree){
        Endpoint in=at(10),out=in.inventorySlot(2,1,1);
        ExecutionPlan.Node recipe=tree.treeSteps.get(0).node;
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(in,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(out,recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"ore",1,in,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,recipe.recipeKey,Arrays.asList("in","out"),caps))));
        return route;
    }
    private SerialRouteWorldPort port(ExecutionPlan tree,StationBindings saved){
        return new SerialRouteWorldPort(access,()->access.sequence,route(tree),tree,"episode",saved);
    }
    private SerialRecipePlan.Result read(SerialRouteWorldPort port,ChainStock stock)throws Exception {
        for(int i=0;i<160;i++){
            access.sequence++;
            SerialRecipePlan.Result result=port.pollPreflight(stock,Collections.emptyMap());
            if(result!=null){return result;}
        }
        throw new AssertionError("盘点没有结束");
    }
    public static void main(String[] args)throws Exception {
        java.util.List<String> differences=new java.util.ArrayList<>();
        new ChainStorageTest().linkedTankTour(false,differences);
        new ChainStorageTest().linkedTankTour(true,differences);
        new ChainStorageTest().tour(false,differences);
        new ChainStorageTest().tour(true,differences);
        new ChainStorageTest().surveyTour(differences);
        new ChainStorageTest().satisfiedBeforeSurvey(differences);
        new ChainStorageTest().cachedWarehouse(differences);
        if(!differences.isEmpty()){throw new AssertionError(differences);}
        new ChainStorageTest().deferredLiquid(true,false);
        new ChainStorageTest().deferredLiquid(false,false);
        new ChainStorageTest().deferredLiquid(true,true);
        new ChainStorageTest().satisfiedLinkedMachine();
        new ChainStorageTest().deferredWarehouses();
        new ChainStorageTest().deferredReservation();
        new ChainStorageTest().executionFallback();
        new ChainStorageTest().batchRemoteReads();
        new ChainStorageTest().share();
        new ChainStorageTest().transfer(false);
        new ChainStorageTest().transfer(true);
        new ChainStorageTest().liquid(false,false);
        new ChainStorageTest().liquid(false,false,true,false);
        new ChainStorageTest().liquid(false,false,true,true);
        new ChainStorageTest().dynamicAmounts();
        new ChainStorageTest().liquid(true,false);
        new ChainStorageTest().liquid(true,true);
        new ChainStorageTest().boundaries();
        new ChainStorageTest().repeatOutput();
        new ChainStorageTest().splitReceipt(false);
        new ChainStorageTest().splitReceipt(true);
        new ChainStorageTest().changedOutput();
        System.out.println("ChainStorageTest passed");
    }
    // 从 x=9 开始。x=10 是已授权的仓储槽 0 和另一用途的输出槽 1，远仓 x=24 属于链接树。
    private void tour(boolean execution,java.util.List<String> differences)throws Exception {
        access.remoteMachines=true;
        Endpoint local=at(10),out=local.inventorySlot(2,1,1),far=at(24);
        ChainStorage storage=new ChainStorage(Arrays.asList(
                station(plan).putStorageContainer(local,2,Collections.singletonList(0)),
                station(linked).putStorageContainer(far,2,Collections.singletonList(0))));
        SerialRouteWorldPort origin=port(plan,station(plan).putStorageContainer(at(9),2));
        access.values.put(at(9).physicalSlotId(),new Stack("plate",2,64,64));
        read(origin,new ChainStock());
        access.groupReads=0;access.slotPolls=0;access.remoteOutputs=0;
        if(execution){access.values.put(out.physicalSlotId(),new Stack("plate",2,64,64));}
        SerialRouteWorldPort current=port(plan,null);
        current.useStorage(storage);current.shareLocations(origin);
        java.util.List<Integer> walks=new java.util.ArrayList<>();
        boolean done=false;
        ChainStock ledger=new ChainStock();
        for(int tick=0;tick<100&&!done;tick++){
            access.sequence++;
            Endpoint previous=access.walk;
            if(execution){done=Boolean.TRUE.equals(current.goalMet());}
            else{
                SerialRecipePlan.Result result=current.pollPreflight(ledger,Collections.emptyMap());
                if(result!=null){
                    if(result.missing.size()!=1||result.missing.get(0).amount!=2){throw new AssertionError("漏报原料");}
                    done=true;
                }
            }
            if(access.walk!=null&&access.walk!=previous){walks.add(access.walk.x);}
        }
        String evidence="execution="+execution+" stops="+walks+" stores="+access.groupReads+" outputs="+access.slotPolls;
        System.out.println(evidence);
        if(!done||!walks.isEmpty()||access.remoteOutputs!=1
                ||access.groupReads!=(execution?1:2)||access.slotPolls!=0||!access.actions.isEmpty()){differences.add(evidence);}
    }
    // 相同的授权范围，纯物品分支无需绕回查罐，流体分支必须分别取到两个真实读数。
    private void linkedTankTour(boolean wet,java.util.List<String> differences)throws Exception {
        access.remoteMachines=true;
        ExecutionPlan liquid=wetPlan(WATER);
        StationBindings tanks=station(liquid).putFluidPort(0,Role.SOURCE,WATER,new Address("world",0,4,4,0,1))
                .putFluidPort(0,Role.SOURCE,WATER,new Address("world",0,7,4,0,1));
        access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.fluidReadBusy=1;
        access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(4,700);access.fluidByPort.put(7,300);
        SerialRouteWorldPort current=wet?new SerialRouteWorldPort(access,()->access.sequence,wetRoute(),liquid,"episode",null)
                :port(plan,null);
        current.useStorage(new ChainStorage(Arrays.asList(root,child,tanks)));
        java.util.List<Integer> walks=new java.util.ArrayList<>();
        Boolean result=null;
        for(int tick=0;tick<160&&result==null;tick++){
            access.sequence++;Endpoint before=access.walk;
            result=current.goalMet();
            if(access.walk!=null&&access.walk!=before){walks.add(access.walk.x);}
        }
        String evidence="wet="+wet+" walks="+walks+" polls="+access.tankPolls+" missing="+(current.preflightMissing()!=null);
        System.out.println(evidence);
        if(!Boolean.FALSE.equals(result)||!walks.isEmpty()||access.remoteOutputs!=1
                ||(wet?access.tankPolls<3:access.tankPolls!=0)||wet==(current.preflightMissing()!=null)
                ||access.groupReads!=2||!access.actions.isEmpty()){differences.add(evidence);}
    }
    private void surveyTour(java.util.List<String> differences)throws Exception {
        StationBindings stores=root.putFluidStore(new Address("world",0,22,4,0,0))
                .putFluidStore(new Address("world",0,6,4,0,0));
        SerialRouteWorldPort current=port(plan,null);
        current.useStorage(new ChainStorage(Collections.singletonList(stores),true));
        read(current,new ChainStock());
        System.out.println("survey="+access.surveyed);
        if(access.surveyed.size()!=3||!access.surveyed.containsAll(Arrays.asList(4,6,22))){differences.add("survey="+access.surveyed);}
    }
    private void satisfiedBeforeSurvey(java.util.List<String> differences)throws Exception {
        ExecutionPlan wet=ExecutionPlan.compile("water",Collections.singletonList(new ExecutionPlan.Node(
                0,"water",WATER,1000,1000,Collections.singletonMap("ore",1L),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));
        SerialRoute empty=new SerialRoute("world",PLAYER,0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        StationBindings stores=station(wet).putFluidStore(new Address("world",0,22,4,0,0));
        ChainStorage storage=new ChainStorage(Collections.singletonList(stores),true);
        access.knownCarrierContents.put("cell",new org.betterautosteve.inventory.GenericFluidTransfer.Contents(WATER,1000,true));
        access.bag.set(0,new Stack("cell",1,64,64));
        SerialRouteWorldPort current=new SerialRouteWorldPort(access,()->access.sequence,empty,wet,"episode",stores);
        current.useStorage(storage);
        current.monitor.observed(WATER,true,5000);
        ChainStock ledger=new ChainStock();
        SerialRecipePlan.Result result=read(current,ledger);
        if(!result.missing.isEmpty()||!result.runs.isEmpty()||access.arrived!=null||!access.surveyed.isEmpty()
                ||ledger.unclaimed()){differences.add("已满足的流体预检仍走仓或未记预留 "+access.surveyed);}
        if(current.monitor.snapshot().rows.get(0).stock!=5000){differences.add("未核远仓时不能覆盖上次完整数量");}
    }
    private void cachedWarehouse(java.util.List<String> differences)throws Exception {
        SerialRouteWorldPort first=port(plan,null);
        read(first,new ChainStock());
        // 从输出 x=10 出发。x=12 已在同轮核实，尚需实查 x=7、x=16。
        StationBindings targets=station(plan);
        for(int x:new int[]{12,7,16}){
            targets=targets.putStorageContainer(at(x),2,Collections.singletonList(0));
            access.values.put(at(x).physicalSlotId(),new Stack("ore",1,64,64));
        }
        ChainStock ledger=new ChainStock();
        ledger.remember(ChainStock.storageKey(Collections.singletonList(at(12)),false),
                Collections.singletonList(access.read(at(12))),Collections.emptyMap());
        SerialRouteWorldPort current=port(plan,targets);
        current.shareLocations(first);
        read(current,ledger);
        System.out.println("uncached="+access.craftStockChecks);
        if(!access.craftStockChecks.equals(Arrays.asList(7,16))){differences.add("缓存仓拉偏路线 "+access.craftStockChecks);}
    }
    private void changedOutput()throws Exception {
        Endpoint out=at(10).inventorySlot(2,1,1);
        access.values.put(out.physicalSlotId(),new Stack("plate",3,64,64));
        ChainStock stock=new ChainStock();
        read(port(plan,root),stock);
        access.values.remove(out.physicalSlotId());
        try{read(port(linked,child),stock);}
        catch(ChainStock.Changed expected){return;}
        throw new AssertionError("另一任务复查同槽发现清空时应撤销过期预检");
    }

    private void splitReceipt(boolean extra)throws Exception {
        ExecutionPlan.Node cycle=new ExecutionPlan.Node(0,"recycle","plate",2,1,Collections.singletonMap("ore",32L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan tree=ExecutionPlan.compile("cycle",Collections.singletonList(cycle),Collections.singletonList(0));
        Endpoint in=Endpoint.inventory("world",0,12,4,0,3,0,1),out=in.inventorySlot(3,1,1),returned=in.inventorySlot(3,2,1);
        Map<String,Long> outputs=new LinkedHashMap<>();
        outputs.put("plate",1L);outputs.put("ore",4L);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        for(Endpoint slot:Arrays.asList(in,out,returned)){
            caps.put(SerialRecipeConfiguration.itemKey(slot,slot==out?"plate":"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"ore",32,in,null),
                new SerialRoute.Node("plate",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,out,null),
                new SerialRoute.Node("return",SerialRoute.Kind.ITEM_OUTPUT,"ore",4,returned,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,"recycle",Arrays.asList("feed","plate","return"),caps,outputs,Collections.emptyMap()))));
        access.bag.set(0,new Stack("ore",60,64,64));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,tree,"episode",station(tree).putStorageContainer(a,2));
        SerialRouteRun run=new SerialRouteRun(route,port);
        int feeds=0,waiting=0,delayed=0;
        for(int tick=0;tick<400&&run.running();tick++){
            access.sequence++;run.tick();
            Stack input=access.values.get(in.physicalSlotId());
            if(input!=null&&input.count>0){
                if(input.count!=32||waiting!=0){throw new AssertionError("不得先用未来返还");}
                feeds++;waiting=8;
                access.values.remove(in.physicalSlotId());
                access.values.put(out.physicalSlotId(),new Stack("plate",1,64,64));
            }
            if(waiting>0&&--waiting==0){
                access.values.put(returned.physicalSlotId(),new Stack("ore",extra&&feeds==1?5:4,64,64));
                if(feeds==1){access.delayConfirmation=true;}
            }
            if(access.delayedConfirmation!=null&&!access.delayedConfirmation.isDone()){
                if(feeds!=1||access.actions.size()!=3){throw new AssertionError("最后一笔收货回执未确认，不得派下一段");}
                if(++delayed==12){access.delayedConfirmation.complete(null);}
            }
        }
        System.out.println("split cycle feeds="+feeds+" warehouseReads="+access.groupReads+" actions="+access.actions);
        if(!"COMPLETED".equals(run.status().get("phase"))||feeds!=2||delayed!=12||access.groupReads!=(extra?2:1)
                ||!access.actions.equals(Arrays.asList("FEED","COLLECT","COLLECT","FEED","COLLECT","COLLECT"))
                ||access.bag.stream().filter(slot->"ore".equals(slot.item)).mapToInt(slot->slot.count).sum()!=(extra?5:4)){
            throw new AssertionError("定额收妥后再投，多收须清续段并重核余量 "+run.status());
        }
    }
    private void deferredLiquid(boolean tank,boolean refreshed)throws Exception {
        ExecutionPlan wet=wetPlan(WATER);
        Address source=new Address("world",0,6,4,0,0);
        StationBindings saved=tank?station(plan).putFluidStore(source):root;
        ChainStorage storage=new ChainStorage(Collections.singletonList(saved),true);
        access.remoteMachines=true;
        access.realFluid=true;access.fluidTankCapacity=8000;access.fluidTotals=Collections.emptyMap();
        access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(6,1000);
        if(tank){
            access.storedLiquids.put(6,WATER);
            storage.deferSurvey(source);
        }else{
            access.deniedStores.add(a.x);
            access.knownCarrierContents.put("cell",new org.betterautosteve.inventory.GenericFluidTransfer.Contents(WATER,1000,true));
            access.values.put(a.physicalSlotId(),new Stack("cell",1,64,64));
        }
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,wetRoute(),wet,"episode",null);
        port.useStorage(storage);
        if(refreshed){
            Boolean done=null;
            for(int i=0;i<100&&done==null;i++){access.sequence++;done=port.goalMet();}
            if(!Boolean.FALSE.equals(done)||port.preflightMissing()!=null||access.surveyed.size()!=1||!access.actions.isEmpty()){
                throw new AssertionError("切换补料树后执行端首次缺液，须接管未知共享仓复核");
            }
            return;
        }
        SerialRecipePlan.Result result=read(port,new ChainStock());
        if(!result.missing.isEmpty()||!port.preflightProblems().isEmpty()||!access.actions.isEmpty()
                ||access.reached.stream().noneMatch(point->point.x==(tank?6:a.x))){
            throw new AssertionError("补料树缺液时应复核主树未知的"+(tank?"共享罐":"装液物品仓")+port.preflightProblems());
        }
    }
    private void satisfiedLinkedMachine()throws Exception {
        ExecutionPlan wet=wetPlan(WATER);
        access.realFluid=true;access.fluidTotals=Collections.emptyMap();
        access.values.put(a.physicalSlotId(),new Stack("plate",1,64,64));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,wetRoute(),wet,"episode",root);
        SerialRecipePlan.Result result=null;
        ChainStock ledger=new ChainStock();
        for(int i=0;i<100&&result==null;i++){
            access.sequence++;
            result=port.pollPreflight(ledger,Collections.singletonMap(0,1L));
        }
        if(result==null||!result.runs.isEmpty()||!access.reached.isEmpty()||!port.preflightProblems().isEmpty()){
            throw new AssertionError("补料树现货已够，不应去复核无关的输出槽或输入罐");
        }
    }
    private void deferredWarehouses()throws Exception {
        access.remoteMachines=true;
        access.deniedStores.addAll(Arrays.asList(a.x,b.x));
        access.values.put(a.physicalSlotId(),new Stack("ore",2,64,64));
        ChainStorage stores=new ChainStorage(Arrays.asList(root,child));
        SerialRouteWorldPort first=port(plan,root);
        first.useStorage(stores);
        ChainStock ledger=new ChainStock();
        SerialRecipePlan.Result result=read(first,ledger);
        if(!result.supplyMissing.isEmpty()||!first.preflightProblems().isEmpty()||access.nearSourceReads!=1
                ||access.reached.stream().anyMatch(point->point.x==b.x)){
            throw new AssertionError("第一仓已足量，不应再走第二仓或因未用仓阻断 "+access.nearSourceReads);
        }
        access.values.put(b.physicalSlotId(),new Stack("ore",4,64,64));
        SerialRouteWorldPort next=port(linked,child);
        next.useStorage(stores);
        if(!read(next,ledger).supplyMissing.isEmpty()||access.nearSourceReads!=2||!access.actions.isEmpty()){
            throw new AssertionError("后续分支确有缺口时再核第二仓，首仓预留不重复计入");
        }
    }
    private void deferredReservation()throws Exception {
        access.remoteMachines=true;
        access.deniedStores.add(a.x);
        Endpoint store=a.inventorySlot(3,0,1);
        for(int slot=0;slot<3;slot++){
            access.values.put(store.inventorySlot(3,slot,1).physicalSlotId(),new Stack("ore",slot==2?8:64,64,64));
        }
        ChainStock ledger=new ChainStock();
        ExecutionPlan first=plan("first","plate",80),second=plan("second","part",60);
        SerialRouteWorldPort parent=port(first,station(first).putStorageContainer(store,3));
        if(!read(parent,ledger).missing.isEmpty()){throw new AssertionError("现场核实的136件应能满足80件");}
        // 试算未选的备选分支不得消耗随后入选分支的库存。
        for(ChainStock branch:Arrays.asList(ledger.copy(),ledger)){
            SerialRouteWorldPort next=port(second,station(second).putStorageContainer(store,3));
            SerialRecipePlan.Result result=read(next,branch);
            if(result.missing.size()!=1||result.missing.get(0).amount!=4||access.nearSourceReads!=1){
                throw new AssertionError("136件已用80件，再需60件，只应缺4件且只现场核实一次");
            }
        }
    }
    private void executionFallback()throws Exception {
        access.remoteMachines=true;
        StationBindings saved=station(plan);
        for(int x=40;x<43;x++){
            access.deniedStores.add(x);
            saved=saved.putStorageContainer(at(x),2,Collections.singletonList(0));
        }
        SerialRouteWorldPort port=port(plan,saved);
        Boolean met=null;
        for(int i=0;i<180&&met==null;i++){access.sequence++;met=port.goalMet();}
        if(!Boolean.FALSE.equals(met)||port.preflightMissing()==null||port.preflightMissing().amount!=2
                ||access.nearSourceReads!=3||!access.actions.isEmpty()){
            throw new AssertionError("本轮依次补查3仓不得折返，实查次数="+access.nearSourceReads);
        }
        access.deniedStores.clear();
        access.values.put(at(40).physicalSlotId(),new Stack("plate",2,64,64));
        met=null;
        for(int i=0;i<80&&met==null;i++){access.sequence++;met=port.goalMet();}
        if(!Boolean.TRUE.equals(met)||access.nearSourceReads!=3||!access.actions.isEmpty()){
            throw new AssertionError("重新盘点必须丢弃上一次的空仓观察和到站决定，优先远读新库存");
        }
    }
    private void batchRemoteReads()throws Exception {
        access.remoteMachines=true;
        StationBindings saved=station(plan);
        for(int x=40;x<72;x++){saved=saved.putStorageContainer(at(x),2,Collections.singletonList(0));}
        SerialRouteWorldPort current=port(plan,saved);
        ChainStock ledger=new ChainStock();
        int ticks=0,peak=0;
        SerialRecipePlan.Result result=null;
        while(result==null&&ticks<80){
            int before=access.remoteSourceReads;
            access.sequence++;ticks++;
            result=current.pollPreflight(ledger,Collections.emptyMap());
            peak=Math.max(peak,access.remoteSourceReads-before);
        }
        System.out.println("32 remote stores: ticks="+ticks+" peak="+peak);
        if(result==null||result.missing.size()!=1||access.remoteSourceReads!=32||peak<2||peak>16
                ||!access.reached.isEmpty()||!access.actions.isEmpty()){
            throw new AssertionError("已完成的小仓读取应在预算内连续推进，不能走动、重复读仓或无限扫描");
        }
    }
    private void repeatOutput()throws Exception {
        Endpoint out=at(10).inventorySlot(2,1,1);
        access.values.put(out.physicalSlotId(),new Stack("plate",3,64,64));
        ChainStock stock=new ChainStock();
        SerialRouteWorldPort first=port(plan,root);
        if(!read(first,stock).missing.isEmpty()){throw new AssertionError("应按真实输出抵扣");}
        access.arrived=a;
        long started=access.sequence;
        SerialRouteWorldPort second=port(plan,root);
        second.shareLocations(first);
        SerialRecipePlan.Result result=read(second,stock);
        System.out.println("same output second check ticks="+(access.sequence-started)+" reads="+access.craftStockChecks);
        if(result.missing.size()!=1||result.missing.get(0).amount!=1||access.arrived!=a||access.craftStockChecks.size()!=1){
            throw new AssertionError("相同输出范围在一次预检中只核一次，先前已用的两件不能重复抵扣");
        }
        access.values.put(out.physicalSlotId(),new Stack("part",4,64,64));
        ChainStock other=new ChainStock();
        if(read(port(plan,root),other).missing.isEmpty()||!read(port(linked,child),other).missing.isEmpty()){
            throw new AssertionError("同槽不同允许产物不得误用过滤后的空结果");
        }
        access.values.remove(out.physicalSlotId());
        first.resetPreflight();
        for(int i=0;i<80&&first.preflightMissing()==null;i++){access.sequence++;first.goalMet();}
        if(first.preflightMissing()==null||first.preflightMissing().amount!=2){
            throw new AssertionError("执行时不可用过期产物宣称任务完成");
        }
    }
    private void transfer(boolean reverse)throws Exception {
        Endpoint source=reverse?a:b;
        access.values.put(source.physicalSlotId(),new Stack("ore",6,64,64));
        SerialRouteWorldPort port=reverse?port(linked,child):port(plan,root);
        port.useStorage(new ChainStorage(Arrays.asList(root,child)));
        SerialRouteRun run=new SerialRouteRun(route(reverse?linked:plan),port);
        for(int i=0;i<160&&run.running()&&run.missing()==null&&access.actions.size()<2;i++){access.sequence++;run.tick();}
        if(!access.actions.equals(Arrays.asList("TAKE","FEED"))
                ||access.values.get(source.physicalSlotId()).count!=(reverse?2:4)){
            throw new AssertionError("双向取料必须沿正式回执路径完成 "+run.status()+access.actions);
        }
        if(root.storageContainers.size()!=1||child.storageContainers.size()!=1){throw new AssertionError("不能写回仓储");}
    }

    private void liquid(boolean change,boolean reserve) throws Exception {liquid(change,reserve,false,false);}
    private void liquid(boolean change,boolean reserve,boolean dynamic,boolean alternate) throws Exception {
        String bound=alternate?"9:lubricant:null":WATER;
        Address tank=new Address("world",0,6,4,0,1),input=new Address("world",0,9,4,0,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"wet","plate",1,1,
                reserve?Collections.singletonMap("linked-cell",1L):Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap(bound,1000L),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList("plate"),Collections.emptyMap(),
                alternate?Collections.singletonMap(bound,Arrays.asList(bound,WATER)):Collections.emptyMap());
        ExecutionPlan wet=ExecutionPlan.compile("wet",Collections.singletonList(recipe),Collections.singletonList(0));
        StationBindings remote=station(wet).putFluidPort(0,Role.SOURCE,bound,tank);
        if(dynamic){
            remote=station(plan).putStorageContainer(at(6),2,Collections.singletonList(0));
            access.storedLiquids.put(6,WATER);
        }
        ChainStorage storage=new ChainStorage(Arrays.asList(root,remote,remote),dynamic);
        if(!dynamic&&storage.fluids.size()!=1){throw new AssertionError("同储罐同面同液去重");}
        Endpoint out=at(9).inventorySlot(2,1,1);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.fluidKey(input,bound),SerialRecipeConfiguration.Capacity.fluid(8000));
        if(alternate){caps.put(SerialRecipeConfiguration.alternativeFluidKey(input,bound,WATER),SerialRecipeConfiguration.Capacity.fluid(8000));}
        caps.put(SerialRecipeConfiguration.itemKey(out,"plate"),SerialRecipeConfiguration.Capacity.item(64,64));
        java.util.List<SerialRoute.Node> steps=new java.util.ArrayList<>(Arrays.asList(
                new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,bound,1000,null,input),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,out,null)));
        if(reserve){
            access.knownCarrierContents.put("linked-cell",
                    new org.betterautosteve.inventory.GenericFluidTransfer.Contents(WATER,1000,true));
            access.values.put(a.physicalSlotId(),new Stack("linked-cell",1,64,64));
            caps.put(SerialRecipeConfiguration.itemKey(at(9),"linked-cell"),SerialRecipeConfiguration.Capacity.item(64,64));
            steps.add(1,new SerialRoute.Node("cell",SerialRoute.Kind.ITEM_INPUT,"linked-cell",1,at(9),null));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,steps)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"wet",reserve?Arrays.asList("water","cell","out"):Arrays.asList("water","out"),caps))));
        access.realFluid=true;access.fluidTankCapacity=8000;access.fluidTotals=Collections.emptyMap();
        access.combinationCarriers=true;access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(6,2000);
        access.bag.set(2,new Stack("empty",1,64,64));access.carrierCapacities.put(2,1000);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,wet,"episode",null);
        if(dynamic){
            SerialRouteWorldPort parent=port(plan,root);
            parent.useStorage(storage);
            ChainStock ledger=new ChainStock();
            read(parent,ledger);
            port.useStorage(storage);
            SerialRecipePlan.Result result=read(port,ledger);
            if(!result.missing.isEmpty()||!port.preflightProblems().isEmpty()){
                throw new AssertionError("主树不用水，旧物品仓仍应为链接任务提供水");
            }
            if(Collections.frequency(access.surveyed,6)!=1||access.surveyed.contains(9)||access.surveyed.contains(10)
                    ||access.fluidWrites!=0||access.transferAttempts!=0){throw new AssertionError("只盘一次且不得扫描机器或提前取液");}
            port.resetPreflight();
        }else{port.useStorage(storage);}
        SerialRouteRun run=new SerialRouteRun(route,port);
        if(change){
            for(int i=0;i<100&&run.checkingGoal();i++){access.sequence++;run.tick();}
            access.fluidByPort.put(6,0);
            for(int i=0;i<200&&run.running()&&run.missing()==null;i++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;run.tick();
            }
            if(run.missing()==null||run.missing().preflight){throw new AssertionError("应在冻结投料批次中缺水 "+run.status());}
            access.knownCarrierContents.put("linked-cell",
                    new org.betterautosteve.inventory.GenericFluidTransfer.Contents(WATER,1000,true));
            access.values.put(b.physicalSlotId(),new Stack("linked-cell",1,64,64));
            // 取消原罐后仅剩一个机器入口，使用夹具里与原生注液回写相同的观察量。
            access.fluidByPort=null;
            port.refreshMissingInput();run.retryMissing();
            port.replaceStorageAtShortage(new ChainStorage(Arrays.asList(root,child)));
        }
        for(int i=0;i<300&&run.running()&&run.missing()==null&&(reserve?!access.actions.contains("FEED"):access.filledSlots.isEmpty());i++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;run.tick();
        }
        if(change){
            if(access.fluidAmount!=1000||access.values.get(b.physicalSlotId()).count!=0){
                throw new AssertionError("换仓后只取新增授权仓的装液容器，同批继续注水 "+run.status());
            }
            if(reserve&&(!access.actions.equals(Arrays.asList("TAKE","TAKE","FEED"))
                    ||!"linked-cell".equals(access.values.get(at(9).physicalSlotId()).item)
                    ||access.values.get(at(9).physicalSlotId()).count!=1)){
                throw new AssertionError("换仓后仍须留一件完整水单元作物品原料 "+access.actions+run.status());
            }
        }else if(access.fluidByPort.get(6)!=1000||access.fluidAmount!=1000
                ||alternate&&!WATER.equals(access.lastDrainedIdentity)){
            throw new AssertionError("本地无仓也能按授权取一桶水并只向当前机器注液 "+run.status());
        }
    }

    private void dynamicAmounts()throws Exception {
        String chlorine="8:chlorine:null";
        Address first=new Address("world",0,6,4,0,0),second=new Address("world",0,7,4,0,0);
        // 主树保存时只有氯的旧取液绑定，后来原位置换成水。另一只纯流体罐没有固定身份。
        ExecutionPlan dry=wetPlan(chlorine);
        StationBindings saved=station(dry).putFluidPort(0,Role.SOURCE,chlorine,first).putFluidStore(second);
        ExecutionPlan wet=wetPlan(WATER);
        SerialRoute route=wetRoute();
        access.realFluid=true;access.fluidTankCapacity=8000;access.fluidTotals=Collections.emptyMap();
        access.storedLiquids.put(6,WATER);access.storedLiquids.put(7,WATER);
        access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(6,800);access.fluidByPort.put(7,600);
        ChainStorage storage=new ChainStorage(Arrays.asList(saved,saved),true);
        ChainStock ledger=new ChainStock();
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,wet,"episode",null);
        port.useStorage(storage);
        if(!read(port,ledger).missing.isEmpty()||storage.fluids.size()!=2
                ||storage.fluids.values().stream().anyMatch(t->!WATER.equals(t.fluidIdentity)||t.address.side!=1)){
            throw new AssertionError("按本轮可抽面合计换液后的两只罐，不能保留旧氯身份");
        }
        SerialRouteWorldPort sibling=new SerialRouteWorldPort(access,()->access.sequence,route,wet,"episode",null);
        sibling.useStorage(storage);
        SerialRecipePlan.Result rest=read(sibling,ledger);
        if(rest.missing.size()!=1||rest.missing.get(0).amount!=600||access.surveyed.size()!=2){
            throw new AssertionError("同罐库存 1400 mB，前一分支占用 1000，后一分支应缺 600，且不重走");
        }
        access.storedLiquids.put(6,chlorine);
        SerialRouteWorldPort again=new SerialRouteWorldPort(access,()->access.sequence,route,wet,"episode",null);
        again.useStorage(new ChainStorage(Collections.singletonList(saved),true));
        SerialRecipePlan.Result fresh=read(again,new ChainStock());
        if(fresh.missing.size()!=1||fresh.missing.get(0).amount!=400||access.surveyed.size()!=4){
            throw new AssertionError("新一轮按实际氯、水重新发现，不能沿用上一轮的水");
        }
        access.storedLiquids.put(6,"unloaded");
        SerialRouteWorldPort unknown=new SerialRouteWorldPort(access,()->access.sequence,route,wet,"episode",null);
        unknown.useStorage(new ChainStorage(Collections.singletonList(saved),true));
        ChainStock check=new ChainStock();
        try{read(unknown,check);throw new AssertionError("罐消失不能当空罐");}
        catch(ReflectiveOperationException failed){if(!unknown.skipUnavailablePreflight(failed)){throw failed;}}
        ChainPreflight.Scan scan=ChainPreflight.Scan.read(new ChainPreflight.Job("linked",wet,route,null,saved,null),
                unknown,read(unknown,check));
        if(scan.problems.size()!=1||!scan.needs.isEmpty()||access.fluidWrites!=0){
            throw new AssertionError("旧氯罐无法读取时不能给水报确定缺口");
        }
        // 同址机器即使也有物品仓许可，不能直接发现其输入液格。
        ChainStorage conflict=new ChainStorage(Collections.singletonList(station(plan)
                .putStorageContainer(at(9),2,Collections.singletonList(0))),true);
        conflict.excludeMachines(route);
        if(conflict.nextTank()!=null){throw new AssertionError("机器权限不得扩大");}
    }

    private static ExecutionPlan wetPlan(String identity){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"wet","plate",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap(identity,1000L),Collections.emptyList(),true);
        return ExecutionPlan.compile("wet",Collections.singletonList(recipe),Collections.singletonList(0));
    }
    private static SerialRoute wetRoute(){
        Endpoint out=at(9).inventorySlot(2,1,1);
        Address input=new Address("world",0,9,4,0,1);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.fluidKey(input,WATER),SerialRecipeConfiguration.Capacity.fluid(8000));
        caps.put(SerialRecipeConfiguration.itemKey(out,"plate"),SerialRecipeConfiguration.Capacity.item(64,64));
        return new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,WATER,1000,null,input),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"wet",Arrays.asList("water","out"),caps))));
    }

    private void boundaries()throws Exception {
        StationBindings stale=StationBindings.empty(linked,"world","previous",PLAYER,0);
        try{new ChainStorage(Arrays.asList(root,stale));throw new AssertionError("不可借用其它世界会话");}
        catch(IllegalArgumentException expected){if(!expected.getMessage().contains("共享仓储")){throw expected;}}
        ChainStorage storage=new ChainStorage(Arrays.asList(root,child,root));
        if(storage.items.size()!=2||storage.items.get(1).size()!=1){throw new AssertionError("不能扩大已配置槽表");}
        storage.unavailable(b,"箱子已拆除");
        if(!storage.skipped(b)||storage.skipped(a)||storage.skipped(b.inventorySlot(2,0,3))){
            throw new AssertionError("单仓失败不可传播到其它位置或面");
        }
        if(!storage.problem(b).contains("(7,4,0)")||!storage.problem(b).contains("箱子已拆除")
                ||!storage.shortage("缺料").contains("未核实")){
            throw new AssertionError("盘点保留未核实仓储的位置和具体原因");
        }
        SerialRouteRun direct=new SerialRouteRun(route(plan),new SerialRouteRun.Ports(){
            public Boolean goalMet(){return false;}
            public SerialRouteRun.Missing preflightMissing(){return SerialRouteRun.Missing.preflight("ore",false,1,1);}
            public boolean stockOnlyItem(String identity){return true;}
            public Map<String,String> failureDetails(){return Collections.singletonMap("unverifiedStorage","未核实 · 物品仓储 (7,4,0)");}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){throw new AssertionError();}
            public SerialRouteRun.Progress finishRound(){throw new AssertionError();}
        });
        direct.tick();
        if(!TaskFailureFeedback.from(direct.status()).lines.toString().contains("物品仓储 (7,4,0)")){
            throw new AssertionError("仅限现货的缺料也必须显示未核实位置");
        }
    }

    private void share()throws Exception {
        access.values.put(b.physicalSlotId(),new Stack("ore",5,64,64));
        access.values.put(other.physicalSlotId(),new Stack("ore",64,64,64));
        SerialRouteWorldPort parent=port(plan,root);
        SerialRouteWorldPort branch=port(linked,child);
        ChainStorage storage=new ChainStorage(Arrays.asList(root,child,child));
        parent.useStorage(storage);
        branch.useStorage(storage);
        ChainStock ledger=new ChainStock();
        SerialRecipePlan.Result first=read(parent,ledger);
        if(!first.missing.isEmpty()){throw new AssertionError("主树未使用下级仓库中的 5 件矿石");}
        SerialRecipePlan.Result second=read(branch,ledger);
        if(second.missing.size()!=1||second.missing.get(0).amount!=1){
            throw new AssertionError("同槽只能用一次，父用 2 后仅余 3，禁止取未授权槽");
        }
    }
}
