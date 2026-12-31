package org.betterautosteve.client;

import org.betterautosteve.inventory.CircuitTestFixture;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** 正式串行端口的全树库存预检，不以纯planner结果替代真实取料和回执。 */
public final class SerialRecipeStockIntegrationTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        crossRecipeVariantsKeepTheAssignedStock();
        supplyFluidIsDeliveredBeforeCompletion();
        capacityChangeStopsBeforeNewFeed();
        runtimeSupplyKeepsTheConfirmedBatch();
        aliasedSourceIsCountedOnce();
        intermediateStockSkipsItsEntireGroup();
        supplyLeavesItsPrivateStockInThePlayersBag();
        matchingSupplyRootsOnlyReceiveOneGap();
        inheritedSharedStockCannotSupplyTheGapTwice();
        chanceCollectionUsesConfirmedExtra();
        chanceProducerFeedsOnlyVerifiedSlotDemand();
        chanceCollectionWithCircuitAndFluidFirst();
        chanceCollectionKeepsOtherRequiredOutputsSeparate();
        incidentalAshUsesOnlyRequiredSteelBatches();
        nativeVariantsUseExactWals();
        stockOnlyGoalsNeverOpenSupply();
        System.out.println("SerialRecipeStockIntegrationTest: "+checks+" checks passed");
    }
    private static void nativeVariantsUseExactWals()throws Exception {
        Endpoint input=Endpoint.inventory("world",0,10,4,0,2,0,1),output=input.inventorySlot(2,1,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"native-wood","dust",2,1,Collections.singletonMap("oak",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.singletonMap("oak",Arrays.asList("oak","spruce")));
        ExecutionPlan plan=ExecutionPlan.compile("native-variants",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(input,"oak"),SerialRecipeConfiguration.Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.alternativeItemKey(input,"oak","spruce"),SerialRecipeConfiguration.Capacity.item(16,64));
        limits.put(SerialRecipeConfiguration.itemKey(output,"dust"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"oak",1,input,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"dust",1,output,null))).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"native-wood",Arrays.asList("in","out"),limits))));
        TaskMonitor main=new TaskMonitor(),linked=new TaskMonitor();
        Map<String,Long> stock=Collections.singletonMap("oak",2L);
        linked.project(plan,org.betterautosteve.task.SerialRecipePlan.calculate(plan,route,stock,Collections.emptyMap()),stock,Collections.emptyMap());
        main.chain(Collections.singletonMap("supply",linked),Collections.emptyList());
        check(main.snapshot().total==2,"预计补料两份");
        main.satisfied();
        check(main.snapshot().total==0&&main.snapshot().rows.stream().noneMatch(r->r.planned>0),"外部补齐成品撤回未执行的预计量");
        linked.project(plan,org.betterautosteve.task.SerialRecipePlan.calculate(plan,route,stock,Collections.emptyMap()),stock,Collections.emptyMap());
        main.link("supply",new TaskMonitor());
        check(main.snapshot().rows.isEmpty(),"切换候选后没有旧分支的虚假待制材料");
        for(boolean pause:new boolean[]{false,true}){
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();access.autoProduce=false;
            access.bag.set(0,new Stack("spruce",1,16,64));access.bag.set(1,new Stack("oak",1,64,64));
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
            SerialRouteRun run=new SerialRouteRun(route,port);
            List<String> feeds=new ArrayList<>();
            boolean waiting=false;
            TaskMonitor.Snapshot first=null;
            for(int i=0;i<255&&run.running();i++){
                access.sequence++;run.tick();
                TaskMonitor.Snapshot view=port.monitor.snapshot();
                check(view==port.monitor.snapshot(),"未变化的监控不重新汇总");
                for(TaskMonitor.Row row:view.rows){
                    if(!"dust".equals(row.identity)){continue;}
                    if(row.planned==2&&row.done==0){first=view;}
                    if(row.waiting>0){
                        waiting=true;
                        check(row.waiting==1&&row.planned+row.waiting+row.done==2,"只把已投的当前批标记为待收");
                    }
                }
                long fed=access.actions.stream().filter("FEED"::equals).count();
                if(fed>feeds.size()){
                    Stack placed=access.values.get(input.physicalSlotId());feeds.add(placed.item);
                    if("spruce".equals(placed.item)){
                        Map<?,?> intent=(Map<?,?>)((Map<?,?>)access.durable.get("receipt")).get("intent");
                        check("spruce".equals(intent.get("item"))&&access.durable.get("chanceStation")!=null,
                                "替代实物按真实身份持久记录，收齐前保护机器");
                        if(pause){run.pause();port.discard();break;}
                    }
                    access.values.put(input.physicalSlotId(),new Stack(null,0,64,64));
                    access.values.put(output.physicalSlotId(),new Stack("dust",1,64,64));
                }
            }
            check(first!=null&&first.total==2&&first.completed==0&&waiting,"计划、回执和历史快照隔离");
            TaskMonitor.Snapshot end=port.monitor.snapshot();
            check(end.rows.stream().anyMatch(row->"dust".equals(row.identity)&&row.done==(pause?1:2)),"回执未到不得提前确认产物");
            check(end.rows.stream().anyMatch(row->"spruce".equals(row.identity)),"实际候选出现在监控中");
            if(!pause){check(end.completed==2&&end.total==2,"整轮完成份数");}
            check(feeds.equals(Arrays.asList("oak","spruce")),"优先树选现货，下一完整份才选替代物 "+run.status());
            check(SerialRuntimeJournal.needsReview(access.file,"world")==pause
                    &&(pause||"COMPLETED".equals(run.status().get("phase"))),"正常收齐释放机器；替代投料后暂停保留原机保护");
        }
    }
    private static void runtimeSupplyKeepsTheConfirmedBatch()throws Exception {
        Map<String,Long> materials=new LinkedHashMap<>();materials.put("a",1L);materials.put("b",1L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"two-inputs","product",1,1,materials,Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("mid-batch-supply",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint first=Endpoint.inventory("world",0,10,4,0,3,0,1),second=first.inventorySlot(3,1,1),output=first.inventorySlot(3,2,1);
        List<SerialRoute.Node> nodes=Arrays.asList(new SerialRoute.Node("a",SerialRoute.Kind.ITEM_INPUT,"a",1,first,null),
                new SerialRoute.Node("b",SerialRoute.Kind.ITEM_INPUT,"b",1,second,null),new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null));
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(first,"a"),SerialRecipeConfiguration.Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(second,"b"),SerialRecipeConfiguration.Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(output,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0,recipe.recipeKey,Arrays.asList("a","b","out"),limits))));
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();access.autoProduce=false;
        access.bag.set(0,new Stack("a",1,64,64));access.bag.set(1,new Stack("b",1,64,64));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int i=0;i<100&&run.missing()==null;i++){
            access.sequence++;run.tick();
            if(!access.actions.isEmpty()){access.bag.set(1,new Stack(null,0,64,64));}
        }
        check(run.missing()!=null&&run.missing().nodeIndex==1&&access.actions.equals(Collections.singletonList("FEED")),
                "首批第一种已投后现场缺料，保留原节点与已确认进度");
        check(port.monitor.snapshot().rows.stream().anyMatch(row->"b".equals(row.identity)&&row.missing==1),"到站后短缺显示实时缺量");
        access.bag.set(1,new Stack("b",1,64,64));port.refreshMissingInput();run.retryMissing();
        for(int i=0;i<100&&run.running();i++){
            if(access.actions.size()>=2&&!access.values.containsKey(output.physicalSlotId())){access.values.put(output.physicalSlotId(),new Stack("product",1,64,64));}
            access.sequence++;run.tick();
        }
        check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("FEED","FEED","COLLECT")),
                "补料复核只投剩余b，不重清槽、不重投a，按同一批收货完成："+run.status());
        check(access.values.get(first.physicalSlotId()).count==1,"原已投a保留在机器，不因补料被清回重投");
    }
    private static void capacityChangeStopsBeforeNewFeed()throws Exception {
        ExecutionPlan.Node recipe=recipe(0,"capacity","product","material",Collections.emptyList());
        ExecutionPlan plan=ExecutionPlan.compile("changed-capacity",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=route(recipe);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();access.autoProduce=false;
        access.bag.set(0,new Stack("material",1,64,64));access.values.put(at(10,0).physicalSlotId(),new Stack(null,0,64,32));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        tick(access,run,40);
        check("BLOCKED".equals(run.status().get("phase"))&&run.status().get("reason").toString().contains("槽 0"),
                "到站核新槽限，报告具体绑定后中止："+run.status());
        check(access.actions.isEmpty()&&!java.nio.file.Files.exists(access.file),"真实槽限32与已保存64不同，不先投料再报错");
    }
    private static void supplyFluidIsDeliveredBeforeCompletion()throws Exception {
        String water="5:water:null";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"fluid-supply",water,100000,1000,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap(water,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("fluid-supply",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.emptyList()).withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        org.betterautosteve.inventory.GenericFluidPort.Address source=new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,6,4,0,1);
        org.betterautosteve.inventory.GenericFluidPort.Address empty=new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,5,4,0,1);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putFluidPort(0,TaskConfiguration.Role.SOURCE,water,empty).putFluidPort(0,TaskConfiguration.Role.SOURCE,water,source);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;access.realFluid=true;access.combinationCarriers=true;access.delayWalk=true;
        access.bag.set(2,new Stack("empty",1,64,64));access.carrierCapacities.put(2,1000);
        access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(6,1000);access.fluidTotals=Collections.emptyMap();
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,
                SerialRouteRun.Missing.preflight(water,true,500,2000)));
        int tripsBeforePickup=0;
        for(int i=0;i<250&&run.running();i++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            if(access.fluidWrites>0){access.fluidTotals=Collections.singletonMap(water,500L);}
            Endpoint previous=access.walk;
            access.sequence++;run.tick();
            if(previous==null&&access.walk!=null&&access.fluidWrites==0){tripsBeforePickup++;}
        }
        check("COMPLETED".equals(run.status().get("phase")),"子储罐需真实抽500交背包，不按原大书签或父总量生产："+run.status());
        check(access.movedFluidAmounts.equals(Collections.singletonList(500))&&access.fluidByPort.get(6)==500,
                "补液只取净缺量500并等mB守恒回执落盘才结束");
        System.out.println("Linked fluid visits before first pickup="+tripsBeforePickup);
        check(tripsBeforePickup==2,"盘点两罐后先在实测有水的罐取液，不折回空罐");
    }
    private static void crossRecipeVariantsKeepTheAssignedStock()throws Exception {
        String oak="16:minecraft:planks:0:null",birch="16:minecraft:planks:2:null";
        ExecutionPlan.Node first=recipe(0,"wide","A",oak,Collections.emptyList()),second=recipe(1,"narrow","B",oak,Collections.emptyList());
        ExecutionPlan plan=ExecutionPlan.compile("global-variant",Arrays.asList(first,second),Arrays.asList(0,1));
        List<WorkbenchSelection> choices=new ArrayList<>();List<SerialRoute.Node> operations=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Node recipe:Arrays.asList(first,second)){
            List<String> grid=new ArrayList<>(Collections.nCopies(9,null));grid.set(0,oak);
            java.util.Set<String> permitted=new java.util.LinkedHashSet<>(recipe.id==0?Arrays.asList(oak,birch):Collections.singletonList(oak));
            List<java.util.Set<String>> candidates=new ArrayList<>(Collections.nCopies(9,Collections.emptySet()));candidates.set(0,permitted);
            choices.add(WorkbenchSelection.select(recipe,grid,Collections.singletonList(new WorkbenchSelection.Material(oak,
                    Collections.singletonList(oak),oak,permitted,false)),candidates));
            String id="craft"+recipe.id;
            operations.add(SerialRoute.Node.craft(id,recipe.id,1,Endpoint.block("world",0,10+recipe.id,4,0,"minecraft-workbench",1,0,-1)));
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Collections.singletonList(id),Collections.emptyMap()));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,operations).withRecipes(new SerialRecipeConfiguration(groups));
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();access.autoProduce=false;
        access.bag.set(0,new Stack(oak,1,64,64));access.bag.set(1,new Stack(birch,1,64,64));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,null,choices));
        tick(access,run,250);
        check("COMPLETED".equals(run.status().get("phase")),"全树批准变体的分配必须真实用于合成："+run.status());
        check(access.craftOutputs.size()==2&&access.bag.stream().anyMatch(stack->"A".equals(stack.item))
                &&access.bag.stream().anyMatch(stack->"B".equals(stack.item)),"宽格用桦木、窄格保留橡木，两配方均完成");
    }
    private static void inheritedSharedStockCannotSupplyTheGapTwice()throws Exception {
        Endpoint source=at(6,0);
        ExecutionPlan.Node parentRecipe=new ExecutionPlan.Node(0,"parent","product",10,1,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan parentPlan=ExecutionPlan.compile("parent-needs-10",Collections.singletonList(parentRecipe),Collections.singletonList(0));
        SerialRoute parentRoute=new SerialRoute("world",PLAYER,0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        StationBindings parentSaved=StationBindings.empty(parentPlan,"world","episode",PLAYER,0).putStorageContainer(source,2,Collections.singletonList(0));
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;access.recipeProduction=true;access.recipeOutput=at(10,1);
        access.values.put(source.physicalSlotId(),new Stack("product",7,64,64));access.bag.set(1,new Stack("material",3,64,64));
        SerialRouteWorldPort parentPort=new SerialRouteWorldPort(access,()->access.sequence,parentRoute,parentPlan,"episode",parentSaved);
        SerialRouteRun parent=new SerialRouteRun(parentRoute,parentPort);tick(access,parent,100);
        check(parent.missing()!=null&&parent.missing().amount==3&&access.actions.isEmpty(),"父预检保留共享仓已有7，仅申请补足3");
        ExecutionPlan.Node childRecipe=new ExecutionPlan.Node(0,"child","product",100,1,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan childPlan=ExecutionPlan.compile("child-original-100",Collections.singletonList(childRecipe),Collections.singletonList(0));
        SerialRoute childRoute=route(childRecipe);
        StationBindings childSaved=StationBindings.empty(childPlan,"world","episode",PLAYER,0).putStorageContainer(source,2,Collections.singletonList(0));
        SerialRouteWorldPort childPort=new SerialRouteWorldPort(access,()->access.sequence,childRoute,childPlan,"episode",childSaved,parent.missing());
        childPort.inheritSupplyStock(parentPort);
        parentPort.monitor.link("child",childPort.monitor);
        parentPort.monitor.shortage("product",false,0);
        SerialRouteRun child=new SerialRouteRun(childRoute,childPort);tick(access,child,250);
        check("COMPLETED".equals(child.status().get("phase"))&&access.recipeFeeds.equals(Collections.singletonList(3)),
                "子任务必须实际生产3，不能拿父已抵扣的共享7再次抵扣："+child.status());
        TaskMonitor.Snapshot chain=parentPort.monitor.snapshot();
        check(chain.completed==3&&chain.total==3,"只计链接实际份数");
        check(chain.rows.stream().anyMatch(r->"product".equals(r.identity)&&r.stock==10&&r.done==3&&r.missing==0),
                "最近盘点含共享仓7件和背包新增3件，不能扣除父预留或重复加共享库存");
        check(access.values.get(source.physicalSlotId()).count==7&&access.actions.equals(Arrays.asList("FEED","COLLECT")),
                "父域原7件不动，新增3件只经真实投料收货交到背包");
    }
    private static void matchingSupplyRootsOnlyReceiveOneGap()throws Exception {
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        for(int id=0;id<2;id++){
            recipes.add(new ExecutionPlan.Node(id,"supply-"+id,"product",100,1,Collections.singletonMap("material",1L),
                    Collections.emptyMap(),Collections.emptyList(),true));
        }
        ExecutionPlan plan=ExecutionPlan.compile("supply-two-roots",recipes,Arrays.asList(0,1));
        SerialRoute route=route(recipes.toArray(new ExecutionPlan.Node[0]));
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;access.recipeProduction=true;access.recipeOutput=at(10,1);
        access.bag.set(0,new Stack("product",7,64,64));access.bag.set(1,new Stack("material",3,64,64));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,
                SerialRouteRun.Missing.preflight("product",false,3,10)));
        tick(access,run,250);
        check("COMPLETED".equals(run.status().get("phase"))&&access.recipeFeeds.equals(Collections.singletonList(3)),
                "多个匹配root只分配一遍父缺口3，另一root不追加相同目标："+run.status());
    }
    private static void supplyLeavesItsPrivateStockInThePlayersBag()throws Exception {
        for(boolean fromStorage:new boolean[]{true,false}){
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"supply","product",100,1,Collections.singletonMap("material",1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("supply-domain",Collections.singletonList(recipe),Collections.singletonList(0));
            SerialRoute route=route(recipe);
            Endpoint source=at(6,0);
            StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(source,2,Collections.singletonList(0));
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
            access.autoProduce=false;access.recipeProduction=true;access.recipeOutput=at(10,1);
            if(fromStorage){access.values.put(source.physicalSlotId(),new Stack("product",7,64,64));}
            else{access.bag.set(0,new Stack("product",7,64,64));access.bag.set(1,new Stack("material",3,64,64));}
            SerialRouteRun.Missing need=SerialRouteRun.Missing.preflight("product",false,3,10);
            SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,need));
            tick(access,run,250);
            check("COMPLETED".equals(run.status().get("phase")),"子任务按父缺口而非原书签100完成："+run.status());
            long products=access.bag.stream().filter(stack->"product".equals(stack.item)).mapToLong(stack->stack.count).sum();
            if(fromStorage){
                check(products==3&&access.actions.equals(Collections.singletonList("TAKE")),"子仓现成7只取缺口3到父可见背包，零投料");
                check(access.values.get(source.physicalSlotId()).count==4,"子仓多余4件原地保留");
            }else{
                check(products==10&&access.recipeFeeds.equals(Collections.singletonList(3)),"背包已有7只生产3补至10，不套原书签100");
                check(access.actions.equals(Arrays.asList("FEED","COLLECT")),"子任务只执行缺口对应完整配方，无额外搬运");
            }
        }
    }
    private static void aliasedSourceIsCountedOnce()throws Exception {
        ExecutionPlan.Node a=recipe(0,"A","a","material",Collections.emptyList());
        ExecutionPlan.Node b=recipe(1,"B","b","material",Collections.emptyList());
        ExecutionPlan plan=ExecutionPlan.compile("shared-alias",Arrays.asList(a,b),Arrays.asList(0,1));
        SerialRoute route=route(a,b);
        Endpoint source=at(6,0),alternate=source.inventorySlot(2,0,2);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .replaceSlots(0,TaskConfiguration.Role.SOURCE,source,2,Collections.singletonList(0),Collections.singletonList(0))
                .replaceSlots(1,TaskConfiguration.Role.SOURCE,alternate,2,Collections.singletonList(0),Collections.singletonList(0));
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;access.values.put(source.physicalSlotId(),new Stack("material",1,64,64));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved));
        tick(access,run,100);
        check(run.missing()!=null&&"material".equals(run.missing().identity)&&run.missing().amount==1,
                "同槽两个访问面只算一件，跨两个分支仍缺一件："+run.status());
        check(access.actions.isEmpty()&&!java.nio.file.Files.exists(access.file),"整树缺口在第一笔投料和写前记录之前发现");
        check(access.groupReads==2,"每个明确授权的面核验一次，物理槽身份抵扣去重");
    }
    private static void intermediateStockSkipsItsEntireGroup()throws Exception {
        ExecutionPlan.Node middle=recipe(0,"middle","intermediate","ore",Collections.emptyList());
        ExecutionPlan.Node root=recipe(1,"root","product","intermediate",Collections.singletonList(0));
        ExecutionPlan plan=ExecutionPlan.compile("stock-only-middle",Arrays.asList(middle,root),Collections.singletonList(1));
        SerialRoute route=route(middle,root);
        SerialRoute.Node circuit=new SerialRoute.Node("middle-circuit",SerialRoute.Kind.SET_CIRCUIT,null,1,
                Endpoint.block("world",0,10,4,0,"gt-virtual-circuit",1,0,-1),null);
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);nodes.add(0,circuit);
        SerialRecipeConfiguration.Group group=route.recipes.group(0);
        List<String> ids=new ArrayList<>(group.nodeIds);ids.add(0,circuit.id);
        route=route.withNodes(nodes).withRecipes(route.recipes.withGroup(group.withNodes(ids)));
        Endpoint source=at(6,0);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(source,2,Collections.singletonList(0));
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;access.recipeProduction=true;access.recipeOutput=at(11,1);
        access.values.put(source.physicalSlotId(),new Stack("intermediate",1,64,64));
        access.values.put(at(10,0).physicalSlotId(),new Stack("old-machine-material",7,64,64));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved));
        tick(access,run,200);
        check("COMPLETED".equals(run.status().get("phase")),"授权共享仓储已有中间产物时根配方真实取料并完成："+run.status());
        check(access.actions.equals(Arrays.asList("TAKE","FEED","COLLECT")),"中间配方整组跳过，仅执行根配方的取料投料收货");
        check(access.values.get(at(10,0).physicalSlotId()).count==7,"跳过中间产物的配方时不清理其旧输入");
        check(access.recipeFeeds.equals(Collections.singletonList(1)),"库存只抵扣一次，根配方仅投一份");
        check(access.bag.stream().filter(stack->"product".equals(stack.item)).mapToInt(stack->stack.count).sum()==1,"最终实物留在背包");
    }
    private static ExecutionPlan.Node recipe(int id,String key,String output,String input,List<Integer> dependencies){
        return new ExecutionPlan.Node(id,key,output,1,1,Collections.singletonMap(input,1L),Collections.emptyMap(),dependencies,true);
    }
    private static void nativeCleanupAfterDrift(SerialRoute route,ExecutionPlan plan,Endpoint input)throws Exception {
        SerialRouteWorldPortTest.FakeAccess stock=new SerialRouteWorldPortTest.FakeAccess();
        stock.bag.set(0,new Stack("wood",1,64,64));
        stock.values.put(input.physicalSlotId(),new Stack("scrap",1,64,64));
        int[] window={0},checks={0};
        Class<?> type=SerialRouteWorldPort.Access.class;
        SerialRouteWorldPort.Access access=(SerialRouteWorldPort.Access)java.lang.reflect.Proxy.newProxyInstance(
                type.getClassLoader(),new Class<?>[]{type},(proxy,method,args)->{
                    if("boundSlotLimit".equals(method.getName())){
                        if(window[0]==1){throw new AssertionError("已失距，不能在释放窗口前读保底容量");}
                        if(window[0]==2){checks[0]++;}
                        return 64;
                    }
                    if("pollNativeInputCleanup".equals(method.getName())){
                        if(window[0]++==0){return SerialRouteRun.Progress.busy();}
                        CatalystWindowTransfer.Approach approach=(CatalystWindowTransfer.Approach)args[6];
                        check(approach.reach(input)&&checks[0]==3,"回到原站重开前复查两个输出槽和输入槽");
                        stock.values.remove(input.physicalSlotId());
                        stock.bag.set((Integer)args[2],new Stack("scrap",1,64,64));
                        return SerialRouteRun.Progress.done();
                    }
                    try{return method.invoke(stock,args);}
                    catch(java.lang.reflect.InvocationTargetException ex){throw ex.getCause();}
                });
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->stock.sequence,route,plan,"episode",null));
        for(int n=0;n<100&&run.running()&&window[0]<2;n++){stock.sequence++;run.tick();}
        check(window[0]==2&&checks[0]>=3&&run.running(),"失距后先交还原生清槽窗口再重验 "+run.status());
    }

    private static void chanceCollectionUsesConfirmedExtra()throws Exception {
        for(int target:new int[]{4,7,13,14}){
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"chance","dust",target,6,Collections.singletonMap("wood",1L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                    Collections.emptyMap(),7,true);
            ExecutionPlan plan=ExecutionPlan.compile("wood-chance",Collections.singletonList(recipe),Collections.singletonList(0));
            Endpoint in=Endpoint.inventory("world",0,10,4,0,3,0,1),guaranteed=in.inventorySlot(3,1,1),bonus=in.inventorySlot(3,2,1);
            SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"wood",1,in,null);
            SerialRoute.Node out=SerialRoute.Node.collection("collection",new SerialRoute.CollectionOutput(
                    Collections.singletonList(new SerialRoute.Resource(false,"dust",6)),Arrays.asList(guaranteed,bonus),Collections.emptyList()));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(in,"wood"),SerialRecipeConfiguration.Capacity.item(64,64));
            for(Endpoint slot:Arrays.asList(guaranteed,bonus)){caps.put(SerialRecipeConfiguration.itemKey(slot,"dust"),SerialRecipeConfiguration.Capacity.item(64,64));}
            SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(feed,out)).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                    new SerialRecipeConfiguration.Group(0,"chance",Arrays.asList("feed","collection"),caps))));
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();access.autoProduce=false;
            access.bag.set(0,new Stack("wood",3,64,64));
            SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
            if(target==4){nativeCleanupAfterDrift(route,plan,in);}
            int fired=0;
            for(int i=0;i<400&&run.running();i++){
                access.sequence++;run.tick();
                long feeds=access.actions.stream().filter("FEED"::equals).count();
                if(feeds>fired){
                    fired++;
                    access.values.put(in.physicalSlotId(),new Stack(null,0,64,64));
                    access.values.put(guaranteed.physicalSlotId(),new Stack("dust",6,64,64));
                    if(fired==1&&target!=4){access.values.put(bonus.physicalSlotId(),new Stack("dust",1,64,64));}
                }
            }
            check("COMPLETED".equals(run.status().get("phase"))&&fired==(target>13?3:target>7?2:1),
                    "保底批量与实收抵扣只发必要的批次，额外为零也及时结束，目标 "+target+"："+run.status());
            int bag=access.bag.stream().filter(stack->"dust".equals(stack.item)).mapToInt(stack->stack.count).sum();
            int left=access.values.get(guaranteed.physicalSlotId()).count
                    +access.values.getOrDefault(bonus.physicalSlotId(),new Stack(null,0,64,64)).count;
            check(bag==(target==4?6:1+6*fired)&&left==0,"收齐绑定槽里的木粉，含超出实际缺量的产物");
            if(target==7){
                check(!SerialRuntimeJournal.needsReview(access.file,"world")&&access.durable.get("chanceStation")==null
                                &&actionKind(access.durable.get("receipt")).equals("COLLECT"),
                        "保底收货后落盘清除机器标记并保留真实收货回执");
                chanceJournalSurvivesRestart(plan,route,in);
                SerialRoute.Node subset=SerialRoute.Node.collection("collection",new SerialRoute.CollectionOutput(
                        Collections.singletonList(new SerialRoute.Resource(false,"dust",6)),Collections.singletonList(guaranteed),Collections.emptyList()));
                SerialRoute.Node single=new SerialRoute.Node("collection",SerialRoute.Kind.ITEM_OUTPUT,"dust",6,guaranteed,null);
                for(SerialRoute.Node configuredOut:Arrays.asList(single,subset)){
                    SerialRoute partial=route.withNodes(Arrays.asList(feed,configuredOut));
                    SerialRouteWorldPortTest.FakeAccess bound=new SerialRouteWorldPortTest.FakeAccess();
                    bound.autoProduce=false;bound.bag.set(0,new Stack("wood",2,64,64));
                    SerialRouteRun selected=new SerialRouteRun(partial,new SerialRouteWorldPort(bound,()->bound.sequence,partial,plan,"episode",null));
                    tick(bound,selected,60);
                    check(selected.running()&&bound.actions.equals(Collections.singletonList("FEED")),
                            "仅绑定一个原生输出槽时仍能执行一次投料："+selected.status());
                    int remaining=7;
                    bound.values.put(in.physicalSlotId(),new Stack(null,0,64,64));
                    bound.values.put(bonus.physicalSlotId(),new Stack("dust",remaining,64,64));
                    tick(bound,selected,80);
                    check(selected.running()&&bound.actions.equals(Collections.singletonList("FEED"))
                                    &&bound.values.get(bonus.physicalSlotId()).count==remaining
                                    &&SerialRuntimeJournal.needsReview(bound.file,"world"),
                            "只有未绑定槽含产物时继续等待，保留原投料记录："+selected.status());
                    bound.values.put(guaranteed.physicalSlotId(),new Stack("dust",remaining,64,64));
                    tick(bound,selected,80);
                    check("COMPLETED".equals(selected.status().get("phase"))
                                    &&bound.actions.equals(Arrays.asList("FEED","COLLECT"))
                                    &&bound.values.get(guaranteed.physicalSlotId()).count==0
                                    &&bound.values.get(bonus.physicalSlotId()).count==remaining
                                    &&!SerialRuntimeJournal.needsReview(bound.file,"world"),
                            "绑定槽出货后仅收其产物并完成原批次："+selected.status());
                }
                SerialRouteWorldPortTest.FakeAccess replaced=new SerialRouteWorldPortTest.FakeAccess();replaced.autoProduce=false;
                replaced.bag.set(0,new Stack("wood",2,64,64));
                SerialRouteRun guarded=new SerialRouteRun(route,new SerialRouteWorldPort(replaced,()->replaced.sequence,route,plan,"episode",null));
                boolean pending=false;
                for(int i=0;i<80&&guarded.running();i++){
                    replaced.sequence++;guarded.tick();
                    if(org.betterautosteve.task.SerialRuntimeJournal.needsReview(replaced.file,"world")){
                        pending=true;replaced.values.put(bonus.physicalSlotId(),new Stack(null,0,64,32));
                    }
                }
                check(pending&&"BLOCKED".equals(guarded.status().get("phase"))&&replaced.actions.isEmpty(),
                        "已写前但尚未派发时绑定输出槽容量改变，拦截投料并保留待核请求："+guarded.status());
            }
        }
    }
    private static void chanceJournalSurvivesRestart(ExecutionPlan plan,SerialRoute route,Endpoint input)throws Exception {
        for(String mode:Arrays.asList("queued","confirmed","in-flight","rejected")){
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
            access.autoProduce=false;
            access.bag.set(0,new Stack("wood",2,64,64));
            access.changeFirstFeed=mode.equals("rejected");
            access.transferBusy=mode.equals("in-flight")?1:0;
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
            SerialRouteRun run=new SerialRouteRun(route,port);
            Predicate<SerialRouteWorldPortTest.FakeAccess> stop;
            switch(mode){
                case "queued": stop=fixture->fixture.durable!=null&&fixture.durable.get("chanceStation")!=null;break;
                case "confirmed": stop=fixture->fixture.actions.contains("FEED");break;
                case "in-flight": stop=fixture->!fixture.executionIds.isEmpty();break;
                default: stop=fixture->fixture.notAppliedReceipts==1;
            }
            for(int i=0;i<80&&run.running()&&!stop.test(access);i++){access.sequence++;run.tick();}
            check(stop.test(access),"到达保底在途测试阶段 "+mode+" "+run.status());
            if(mode.equals("queued")){
                check(access.actions.isEmpty()&&actionKind(access.durable.get("action")).equals("FEED"),"首笔投料派发前先落盘物理机器位置");
            }
            if(mode.equals("confirmed")){
                check(access.durable.get("action")==null&&actionKind(access.durable.get("receipt")).equals("FEED"),
                        "投料已确认且原请求已结算，仍保留机器在途标记");
            }
            run.pause();port.discard();
            boolean unresolved=mode.equals("confirmed")||mode.equals("in-flight");
            check(SerialRuntimeJournal.needsReview(access.file,"world")==unresolved,
                    "仅撤销证明未执行的首笔投料，不把分帧未返回当成未执行 "+mode);
            if(!unresolved){
                Object receipt=access.durable.get("receipt");
                check(access.actions.isEmpty()&&receipt instanceof Map<?,?>&&"NOT_APPLIED".equals(((Map<?,?>)receipt).get("status")),
                        "确定零实物变更可释放机器且保留回执");
            }
            verifyRestartChanceEvidence(access.file,input,unresolved);
        }
    }

    private static void chanceCollectionWithCircuitAndFluidFirst()throws Exception {
        String water="5:water:null";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"chance-fluid","dust",7,6,Collections.singletonMap("wood",1L),
                Collections.emptyMap(),Collections.singletonMap(water,1000L),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),7,true);
        ExecutionPlan plan=ExecutionPlan.compile("chance-fluid",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint input=Endpoint.inventory("world",0,10,4,0,3,0,1),out=input.inventorySlot(3,1,1),extra=input.inventorySlot(3,2,1);
        Endpoint circuit=Endpoint.block("world",0,10,4,0,GtVirtualCircuit.ADAPTER,1,0,-1);
        GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,12,4,0,1);
        List<SerialRoute.Node> nodes=Arrays.asList(new SerialRoute.Node("circuit",SerialRoute.Kind.SET_CIRCUIT,null,11,circuit,null),
                new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_INPUT,water,1000,null,tank),
                new SerialRoute.Node("item",SerialRoute.Kind.ITEM_INPUT,"wood",1,input,null),
                SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                        Collections.singletonList(new SerialRoute.Resource(false,"dust",6)),Arrays.asList(out,extra),Collections.emptyList())));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.fluidKey(tank,water),SerialRecipeConfiguration.Capacity.fluid(4000));
        capacities.put(SerialRecipeConfiguration.itemKey(input,"wood"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(out,"dust"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(extra,"dust"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0,recipe.recipeKey,Arrays.asList("circuit","fluid","item","out"),capacities))));
        for(boolean stopAfterFluid:new boolean[]{true,false}){
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
            access.autoProduce=false;access.realFluid=true;access.fluidTotals=Collections.singletonMap(water,2000L);
            access.bag.set(0,new Stack("wood",2,64,64));
            for(int slot:new int[]{2,3}){access.bag.set(slot,new Stack("filled",1,64,64));access.carrierAmounts.put(slot,1000);}
            CircuitTestFixture circuitAccess=new CircuitTestFixture();
            Class<?> type=SerialRouteWorldPort.Access.class;
            SerialRouteWorldPort.Access proxy=(SerialRouteWorldPort.Access)java.lang.reflect.Proxy.newProxyInstance(
                    type.getClassLoader(),new Class<?>[]{type},(unused,method,args)->{
                        if("circuit".equals(method.getName())){return circuitAccess.adapter();}
                        if("boundSlotLimit".equals(method.getName())){
                            check(((Endpoint)args[0]).slot>=0,"虚拟电路没有可供核对的原生物品槽");
                        }
                        try{return method.invoke(access,args);}
                        catch(java.lang.reflect.InvocationTargetException failure){throw failure.getCause();}
                    });
            SerialRouteWorldPort port=new SerialRouteWorldPort(proxy,()->access.sequence,route,plan,"episode",null);
            SerialRouteRun run=new SerialRouteRun(route,port);
            boolean hadFluidWal=false,produced=false;
            for(int i=0;i<360&&run.running();i++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;run.tick();
                if(access.durable!=null&&access.durable.get("action") instanceof Map<?,?>
                        &&GenericFluidTransfer.Direction.CARRIER_TO_TANK.name().equals(((Map<?,?>)access.durable.get("action")).get("direction"))){
                    check(access.fluidWrites==0&&access.durable.get("chanceStation")!=null
                            &&circuitAccess.setting==11,"首次投液前落盘保底机器标记且电路已确认");
                    hadFluidWal=true;
                }
                if(access.fluidWrites==1){
                    access.fluidTotals=Collections.singletonMap(water,1000L);
                    if(stopAfterFluid){break;}
                }
                if(!produced&&access.actions.contains("FEED")){
                    access.values.put(out.physicalSlotId(),new Stack("dust",6,64,64));
                    access.values.put(extra.physicalSlotId(),new Stack("dust",1,64,64));
                    access.values.remove(input.physicalSlotId());produced=true;
                }
            }
            check(hadFluidWal&&access.fluidWrites==1&&circuitAccess.setCalls==1,"流体只投一次且电路只设置一次："+run.status());
            if(stopAfterFluid){
                run.pause();port.discard();
                check(SerialRuntimeJournal.needsReview(access.file,"world")&&access.actions.isEmpty(),
                        "仅投液后停止，仍保留上轮未收齐的保底批次记录");
                verifyRestartChanceEvidence(access.file,input,true);
            }else{
                check("COMPLETED".equals(run.status().get("phase"))&&produced&&access.actions.stream().filter("FEED"::equals).count()==1
                        &&access.bag.stream().filter(row->"dust".equals(row.item)).mapToInt(row->row.count).sum()==7
                        &&!SerialRuntimeJournal.needsReview(access.file,"world"),
                        "收齐实物按七件抵扣，保留最后一份木材并结清批次："+run.status());
            }
        }
    }

    private static void chanceProducerFeedsOnlyVerifiedSlotDemand()throws Exception {
        ExecutionPlan.Node producer=new ExecutionPlan.Node(0,"chance-upstream","dust",2,2,Collections.singletonMap("wood",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),3,true);
        ExecutionPlan.Node consumer=new ExecutionPlan.Node(1,"uses-dust","product",2,1,Collections.singletonMap("dust",1L),
                Collections.emptyMap(),Collections.singletonList(0),true);
        ExecutionPlan plan=ExecutionPlan.compile("chance-upstream",Arrays.asList(producer,consumer),Collections.singletonList(1));
        SerialRoute route=route(producer,consumer);
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        nodes.set(1,new SerialRoute.Node("out-0",SerialRoute.Kind.ITEM_OUTPUT,"dust",2,at(10,1),null));
        SerialRecipeConfiguration.SlotCandidates from=new SerialRecipeConfiguration.SlotCandidates(0,"in-0",true,false,at(10,0),null,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"wood",1,"NEI",true)));
        SerialRecipeConfiguration.SlotCandidates to=new SerialRecipeConfiguration.SlotCandidates(1,"in-1",true,false,at(11,0),null,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"dust",1,"NEI",true)));
        route=route.withNodes(nodes).withRecipes(route.recipes.withSlotCandidates(Arrays.asList(from,to)));
        SerialRecipePlan.Result result=SerialRecipePlan.preflight(plan,route,Collections.singletonMap("wood",1L),Collections.emptyMap());
        check(result.missing.isEmpty()&&result.unverified.isEmpty()&&result.dependencyFailure==null
                &&result.runs.get(0)==1&&result.outputDemand.get(0)==2,"织入逐槽已配置上游时只按保底计划一份");
        check(result.slotInputDependencies.size()==1&&result.slotInputDependencies.get(0).amount==2,
                "下游只分配经绑定且有正保底的产量");
        SerialRecipePlan.Batch batch=SerialRecipePlan.batchWithSlotInputs(plan,route,0,1,2,Collections.singletonMap("in-0","wood"));
        check(batch.guaranteedPrimaryItems==2&&batch.runs==1&&"out-0".equals(batch.chanceCollectionId),
                "冻结投入候选后仍保留原生保底、收货范围和写前标记");
    }

    private static void chanceCollectionKeepsOtherRequiredOutputsSeparate()throws Exception {
        Map<String,Long> exact=new LinkedHashMap<>();exact.put("dust",6L);exact.put("scrap",4L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"chance-and-scrap","dust",7,6,Collections.singletonMap("wood",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,true,
                Collections.emptyMap(),7,true,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("dust"),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),exact,Collections.emptyMap());
        ExecutionPlan plan=ExecutionPlan.compile("chance-and-scrap",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint in=Endpoint.inventory("world",0,10,4,0,3,0,1),product=in.inventorySlot(3,1,1),scrap=in.inventorySlot(3,2,1);
        SerialRoute.Node input=new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"wood",1,in,null);
        SerialRoute.Node output=SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                Arrays.asList(new SerialRoute.Resource(false,"scrap",4),new SerialRoute.Resource(false,"dust",6)),
                Arrays.asList(product,scrap),Collections.emptyList()));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(in,"wood"),SerialRecipeConfiguration.Capacity.item(64,64));
        for(Endpoint slot:Arrays.asList(product,scrap)){
            for(String item:exact.keySet()){caps.put(SerialRecipeConfiguration.itemKey(slot,item),SerialRecipeConfiguration.Capacity.item(64,64));}
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(input,output)).withRecipes(new SerialRecipeConfiguration(
                Collections.singletonList(new SerialRecipeConfiguration.Group(0,recipe.recipeKey,Arrays.asList("in","out"),
                        caps,exact,Collections.emptyMap()))));
        for(boolean dustFirst:new boolean[]{false,true}){
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();access.autoProduce=false;
            access.bag.set(0,new Stack("wood",2,64,64));
            SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
            tick(access,run,40);
            check(access.actions.equals(Collections.singletonList("FEED")),"未预投第二份");
            access.values.remove(in.physicalSlotId());
            access.values.put((dustFirst?product:scrap).physicalSlotId(),dustFirst?new Stack("dust",7,64,64):new Stack("scrap",4,64,64));
            tick(access,run,36);
            check(run.running()&&access.actions.equals(Arrays.asList("FEED","COLLECT"))&&SerialRuntimeJournal.needsReview(access.file,"world"),
                    "一种产物实收不能替代另一种，仍等待原批 "+run.status());
            access.values.put((dustFirst?scrap:product).physicalSlotId(),dustFirst?new Stack("scrap",4,64,64):new Stack("dust",7,64,64));
            tick(access,run,150);
            check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("FEED","COLLECT","COLLECT"))
                    &&!SerialRuntimeJournal.needsReview(access.file,"world"),"两种产物均实收才结批并抵扣主产物额外一件 "+run.status());
        }
    }
    private static void verifyRestartChanceEvidence(Path file,Endpoint input,boolean unresolved)throws Exception {
        Path worldRoot=file.getParent();
        Path journal=Files.createDirectories(worldRoot.resolve("data/gtnhwalking")).resolve("serial-route-run-old.json");
        Files.copy(file,journal);
        byte[] original=Files.readAllBytes(journal);
        Class<?> worldFiles=Class.forName(TaskRuntimeHost.class.getName()+"$WorldFiles");
        Constructor<?> ctor=worldFiles.getDeclaredConstructor(Path.class,String.class);ctor.setAccessible(true);
        Object loaded=ctor.newInstance(worldRoot,"world");
        Method load=worldFiles.getDeclaredMethod("loadSerialEvidence");load.setAccessible(true);load.invoke(loaded);
        java.lang.reflect.Field reviews=worldFiles.getDeclaredField("serialReviews");reviews.setAccessible(true);
        Map<?,?> row=(Map<?,?>)((List<?>)reviews.get(loaded)).get(0);
        check(Boolean.valueOf(unresolved).equals(row.get("unknown")),"重启后仍能区分已结算和待核对的上轮记录");
        if(unresolved){
            Map<?,?> station=(Map<?,?>)row.get("chanceStation");
            check(((Number)station.get("x")).intValue()==input.x&&((Number)station.get("y")).intValue()==input.y
                            &&((Number)station.get("z")).intValue()==input.z&&((Number)station.get("dimension")).intValue()==input.dimension,
                    "上轮待核对记录保留实际机器位置");
        }
        check(Arrays.equals(original,Files.readAllBytes(journal)),"重启校验只读旧轮文件");
    }
    private static String actionKind(Object value){
        if(!(value instanceof Map<?,?>)){return "";}
        Map<?,?> action=(Map<?,?>)value;
        return action.containsKey("intent")?actionKind(action.get("intent")):String.valueOf(action.get("kind"));
    }
    private static void stockOnlyGoalsNeverOpenSupply()throws Exception {
        for(boolean mixed:new boolean[]{false,true}){
            ExecutionPlan.Node regular=recipe(0,"regular","regular-out","ore",Collections.emptyList());
            ExecutionPlan plan=ExecutionPlan.compile("stock-root",mixed?Collections.singletonList(regular):Collections.emptyList(),
                    mixed?Arrays.asList(0,1):Collections.singletonList(1),Collections.singletonMap(1,"rare"),Collections.singletonMap(1,3L));
            SerialRoute route=mixed?route(regular):new SerialRoute("world",PLAYER,0,Collections.emptyList())
                    .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();access.autoProduce=false;
            access.bag.set(0,new Stack("rare",2,64,64));
            SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
            tick(access,run,60);
            check("BLOCKED".equals(run.status().get("phase"))&&run.missing()==null&&access.actions.isEmpty(),
                    "零保底根缺料发出具体停止状态，即使其它根也缺料亦不打开补料选择");
            check(run.status().get("reasonItems").toString().contains("amount=1"),"零保底根只报真实缺量1");
            if(!mixed){
                access.bag.set(0,new Stack("rare",3,64,64));
                SerialRouteRun enough=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
                tick(access,enough,60);
                check("COMPLETED".equals(enough.status().get("phase"))&&access.actions.isEmpty(),"只有现货目标的空路线能只读达标");
            }
        }
    }
    private static void incidentalAshUsesOnlyRequiredSteelBatches()throws Exception {
        Endpoint input=Endpoint.inventory("world",0,10,4,0,3,0,1),steel=input.inventorySlot(3,1,1),ash=input.inventorySlot(3,2,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"mixed-steel","steel",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("steel"),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap("steel",1L),
                Collections.emptyMap(),Collections.singletonMap("ash",1L));
        ExecutionPlan plan=ExecutionPlan.compile("incidental-ash",Collections.singletonList(recipe),Arrays.asList(0,1),
                Collections.singletonMap(1,"ash"),Collections.singletonMap(1,1L));
        Map<String,Long> output=Collections.singletonMap("steel",1L);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(input,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
        for(Endpoint at:Arrays.asList(steel,ash)){
            capacities.put(SerialRecipeConfiguration.itemKey(at,"steel"),SerialRecipeConfiguration.Capacity.item(64,64));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"ore",1,input,null),
                SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                        Collections.singletonList(new SerialRoute.Resource(false,"steel",1)),
                        Arrays.asList(steel,ash),Collections.emptyList())))).withRecipes(new SerialRecipeConfiguration(
                        Collections.singletonList(new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                                Arrays.asList("in","out"),capacities,output,Collections.emptyMap()))));
        RemoteScheduleTest.incidental(new ChainPreflight.Job("main",plan,route,null,null,null));
        SerialRecipePlan.Result preflight=SerialRecipePlan.preflight(plan,route,Collections.singletonMap("ore",8L),Collections.emptyMap());
        check(preflight.incidentalBatches.equals(Collections.singletonList(0))&&preflight.missing.size()==1&&"ash".equals(preflight.missing.get(0).identity)
                &&preflight.runs.equals(Collections.singletonMap(0,1L)),"只允许已需的炼钢批，灰烬始终是实物缺口");
        check(SerialRecipePlan.preflight(plan,route,Collections.singletonMap("steel",1L),Collections.emptyMap()).incidentalBatches.isEmpty(),
                "钢锭已达标时禁止为灰烬派发炼钢");
        check(SerialRecipePlan.preflight(plan,route,Collections.emptyMap(),Collections.emptyMap()).incidentalBatches.isEmpty(),
                "同时缺铁矿时不能用预检虚构库存派发炼钢");
        Map<Integer,String> heldItems=new LinkedHashMap<>();
        heldItems.put(1,"ash");heldItems.put(2,"ore");
        Map<Integer,Long> heldTargets=new LinkedHashMap<>();
        heldTargets.put(1,1L);heldTargets.put(2,1L);
        ExecutionPlan heldPlan=ExecutionPlan.compile("incidental-held-root",Collections.singletonList(recipe),Arrays.asList(0,1,2),
                heldItems,heldTargets);
        check(SerialRecipePlan.preflight(heldPlan,route,Collections.singletonMap("ore",1L),Collections.emptyMap()).incidentalBatches.isEmpty(),
                "不能将已达到另一根目标的实物用作机会批投入");
        for(int variant=0;variant<3;variant++){
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();access.autoProduce=false;
            access.bag.set(0,new Stack("ore",8,64,64));
            if(variant==2){access.bag.set(1,new Stack("ash",1,64,64));}
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
            SerialRouteRun run=new SerialRouteRun(route,port);
            tick(access,run,40);
            check(access.actions.equals(Collections.singletonList("FEED")),"无灰也可投原本需要的一份钢锭 "+run.status());
            access.values.remove(input.physicalSlotId());
            access.values.put(steel.physicalSlotId(),new Stack("steel",1,64,64));
            if(variant==1){access.values.put(ash.physicalSlotId(),new Stack("ash",1,64,64));}
            tick(access,run,160);
            check((variant==0?"BLOCKED":"COMPLETED").equals(run.status().get("phase"))
                    &&access.actions.stream().filter("FEED"::equals).count()==1,"缺灰不能重复投料，有灰按实收完成 "+run.status());
            check((variant==1?3:2)==access.actions.size(),"灰烬用已有收货授权单独搬运且只发生一次");
            if(variant==0){check(run.status().get("reasonItems").toString().contains("ash"),"未掉落时反馈灰烬缺量");}
        }
    }
    private static SerialRoute route(ExecutionPlan.Node...recipes){
        List<SerialRoute.Node> nodes=new ArrayList<>();List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Node recipe:recipes){
            Endpoint input=at(10+recipe.id,0),output=at(10+recipe.id,1);
            String in="in-"+recipe.id,out="out-"+recipe.id;
            String material=recipe.inputsPerRun.keySet().iterator().next();
            nodes.add(new SerialRoute.Node(in,SerialRoute.Kind.ITEM_INPUT,material,1,input,null));
            nodes.add(new SerialRoute.Node(out,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
            capacities.put(SerialRecipeConfiguration.itemKey(input,material),SerialRecipeConfiguration.Capacity.item(64,64));
            capacities.put(SerialRecipeConfiguration.itemKey(output,recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(in,out),capacities));
        }
        return new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
    }
    private static Endpoint at(int x,int slot){return Endpoint.inventory("world",0,x,4,0,2,slot,1);}
    private static void tick(SerialRouteWorldPortTest.FakeAccess access,SerialRouteRun run,int maximum){
        for(int i=0;i<maximum&&run.running()&&run.missing()==null;i++){access.sequence++;run.tick();}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
