package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SerialRecipePlanTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final TaskConfiguration.Endpoint ITEM=TaskConfiguration.Endpoint.inventory("world",0,1,4,0,8,2,1);
    private static final GenericFluidPort.Address WATER=new GenericFluidPort.Address("world",0,1,4,0,3);
    private static int checks;
    public static void main(String[] args)throws Exception {
        batchesAndMinimalSurplus(); sharedStockAndMissing(); oldFilesRemainUnchanged(); capacityAliases();
        unavailableRecipeNeedsActualProduction();
        capacityDrivenDistribution(); missingRequiredAndByproducts(); distinctRecipesStaySeparate(); draftsAndCapacityFailures();
        splitInputUsesActualCandidateCapacities();
        fluidAlternativeUsesOnlyApprovedPorts();
        frozenCandidateNeedsItsOwnCapacity();
        sharedOutputCapacity(); catalystCountsStayFixed();
        sameParentDistinctRecipes();
        reusableVariantsAndReturns(); stockOnlyReservationIgnoresTraversalOrder();
        preciseCellCandidates(); rootDemandOverridePreservesOriginalShares();
        allocationCandidateIndexPreservesToolAliases();
        simultaneousReusableCells();
        crossRecipeVariantAllocation();
        stockOnlyKeepsNarrowVariant();
        remainingBudgetPreservesNarrowCells();
        machineAlternativesPreferSelectedAndKeepSlotsExact();
        machineCandidateStockSplitsUseNativeAmountsAndBatchLimits();
        machineAlternativesBeforeUpstream();
        machineAlternativesDoNotDuplicateSharedInventory();
        machineAlternativesReleaseStockNeededByExactRecipe();
        machineAlternativeChainsIgnoreRootOrder();
        machineUnequalAlternativesUseExactAmounts();
        inputTankCredit();
        inputTankDependencies();
        fluidAlternativesUseNativeAmounts();
        fluidAlternativesUseWholeRuns();
        fluidAlternativesReserveExactInputs();
        fluidAlternativesBeforeUpstream();
        outputCandidateStockCountsTowardSharedTarget();
        unobservedOutputCandidateDoesNotSupplyDependency();
        nestedCandidateProducerReturnsSafePrefix();
        unacceptedObservedCandidateDoesNotRepeatProducer();
        candidateOutputSurplusCannotPromisePreferredIdentity();
        System.out.println("SerialRecipePlanTest: "+checks+" checks passed");
    }

    private static ExecutionPlan.Node fluidConsumer(long target,List<Integer> dependencies){
        return fluidConsumer(target,dependencies,Collections.emptyMap());
    }
    private static ExecutionPlan.Node fluidConsumer(long target,List<Integer> dependencies,Map<String,Map<String,Long>> amounts){
        return new ExecutionPlan.Node(0,"recipe","product",target,1,map("iron",2L),Collections.emptyMap(),
                map("water",1000L),dependencies,true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),
                1,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("product"),Collections.emptyMap(),
                Collections.singletonMap("water",Arrays.asList("water","distilled")),amounts);
    }
    private static SerialRoute fluidRoute(ExecutionPlan plan,long capacity){
        SerialRoute base=route(plan);
        SerialRecipeConfiguration.Group group=base.recipes.group(0);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>(group.capacities);
        caps.put(SerialRecipeConfiguration.alternativeFluidKey(WATER,"water","distilled"),SerialRecipeConfiguration.Capacity.fluid(capacity));
        return base.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group.withCapacities(caps))));
    }
    private static GenericFluidPort.Tank tank(String liquid,int amount)throws Exception {
        java.lang.reflect.Constructor<GenericFluidPort.Tank> constructor=GenericFluidPort.Tank.class
                .getDeclaredConstructor(String.class,String.class,int.class,int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(liquid,"null",amount,16000);
    }
    private static SerialRecipePlan.StockRules preloaded(Map<String,GenericFluidPort.Tank> tanks){
        return new SerialRecipePlan.StockRules(){
            @Override public GenericFluidPort.Tank inputTank(SerialRoute.Node input){return tanks.get(input.id);}
            @Override public boolean matches(int id,String required,String actual){return required.equals(actual);}
            @Override public boolean reusable(int id,String required,String actual){return false;}
        };
    }
    private static final String WATER_ID="5:water:null",OIL_ID="3:oil:null";
    private static void inputTankCredit()throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,map("iron",2L),Collections.emptyMap(),
                map(WATER_ID,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),
                1,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("product"),Collections.emptyMap(),
                Collections.singletonMap(WATER_ID,Arrays.asList(WATER_ID,OIL_ID)),Collections.singletonMap(WATER_ID,map(OIL_ID,337L)));
        ExecutionPlan plan=ExecutionPlan.compile("preloaded",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute original=route(plan);
        List<SerialRoute.Node> nodes=new ArrayList<>(original.nodes);
        nodes.set(1,new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,WATER_ID,1000,null,WATER));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>(original.recipes.group(0).capacities);
        caps.remove(SerialRecipeConfiguration.fluidKey(WATER,"water"));
        caps.put(SerialRecipeConfiguration.fluidKey(WATER,WATER_ID),SerialRecipeConfiguration.Capacity.fluid(16000));
        caps.put(SerialRecipeConfiguration.alternativeFluidKey(WATER,WATER_ID,OIL_ID),SerialRecipeConfiguration.Capacity.fluid(16000));
        SerialRoute route=original.withNodes(nodes).withRecipes(original.recipes.withGroup(original.recipes.group(0).withCapacities(caps)));
        SerialRecipePlan.StockRules local=preloaded(Collections.singletonMap("water",tank("water",400)));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("iron",2L),map(WATER_ID,600L),local);
        check(result.missing.isEmpty()&&result.batches.get(0).nodes.get(1).amount==1000,"槽内400 mB 加共享600 mB 应够一份，执行节点保留1000 mB");
        SerialRecipePlan.Result check=SerialRecipePlan.preflight(plan,route,map("iron",2L),map(WATER_ID,600L),local,Collections.emptyMap());
        check(check.dependencyFailure==null&&check.committedFluids.equals(map(WATER_ID,600L)),"原位水只抵扣当前输入，不占共享水额度");
        SerialRecipePlan.Result missing=SerialRecipePlan.calculate(plan,route,map("iron",2L),map(WATER_ID,300L),local);
        check(missing.missing.size()==1&&missing.missing.get(0).amount==300&&missing.missing.get(0).required==1000,
                "输入槽的400 mB 水应计入缺量，所需总量仍为1000");
        SerialRecipePlan.Result alternate=SerialRecipePlan.calculate(plan,route,map("iron",2L),map(WATER_ID,1000L),
                preloaded(Collections.singletonMap("water",tank("oil",337))));
        check(alternate.missing.isEmpty()&&alternate.batches.get(0).nodes.get(1).identity.equals(OIL_ID)
                &&alternate.batches.get(0).nodes.get(1).amount==337,"可用的原位异量备选优先于仓库中的书签液");
        SerialRecipePlan.Result partial=SerialRecipePlan.calculate(plan,route,map("iron",2L),map(WATER_ID,1000L,OIL_ID,1L),
                preloaded(Collections.singletonMap("water",tank("oil",336))));
        check(partial.missing.isEmpty()&&partial.batches.get(0).nodes.get(1).identity.equals(WATER_ID),"原位备选不足一份，仍优先书签液");
        check(route.nodes.get(1).identity.equals(WATER_ID),"原位备选不改写旧路线");
        inputTankReservesSharedStock(recipe,route,local);
        check(result.inputFluidCredits.equals(map("water",400L))&&result.inputFluidIdentities.get("water").equals(WATER_ID),
                "原位抵扣须按实际节点和身份记录");
        SerialRecipePlan.Result surplus=SerialRecipePlan.calculate(plan,route,map("iron",2L),Collections.emptyMap(),
                preloaded(Collections.singletonMap("water",tank("water",1200))));
        check(surplus.inputFluidCredits.equals(map("water",1000L))&&surplus.missing.isEmpty(),"同液超出需求只抵扣一次所需量");
        GenericFluidPort.Address other=new GenericFluidPort.Address("world",0,2,4,0,3);
        nodes.add(2,new SerialRoute.Node("water2",SerialRoute.Kind.FLUID_INPUT,WATER_ID,1000,null,other));
        caps.put(SerialRecipeConfiguration.fluidKey(other,WATER_ID),SerialRecipeConfiguration.Capacity.fluid(16000));
        SerialRecipeConfiguration.Group group=route.recipes.group(0).withNodes(Arrays.asList("iron","water","water2","out")).withCapacities(caps);
        SerialRoute split=route.withNodes(nodes).withRecipes(route.recipes.withGroup(group));
        Map<String,GenericFluidPort.Tank> tanks=new LinkedHashMap<>();
        tanks.put("water",tank("water",400));tanks.put("water2",tank("water",600));
        SerialRecipePlan.Result prefilled=SerialRecipePlan.calculate(plan,split,map("iron",2L),Collections.emptyMap(),preloaded(tanks));
        check(prefilled.inputFluidCredits.equals(map("water",400L,"water2",600L))&&prefilled.batches.get(0).nodes.size()==4
                &&prefilled.batches.get(0).nodes.get(1).amount==400&&prefilled.batches.get(0).nodes.get(2).amount==600,
                "两个已绑定输入罐按现场400和600拆量，不再全部排给第一罐");
        Path folder=Files.createTempDirectory(Paths.get("build"),"r45-plan-layout-");
        java.util.UUID run=java.util.UUID.randomUUID();
        CatalystLedger ledger=new CatalystLedger(folder,split,plan,run);
        CatalystLedger.Snapshot first=ledger.write(ledger.read().withBatch(prefilled.batches.get(0)).withProgress(0,2,0));
        CatalystLedger.Snapshot fluidStep=ledger.write(first.withProgress(0,0,0));
        ledger.write(fluidStep.withProgress(1,400,0));
        check(new CatalystLedger(folder,split,plan,run).read().remaining==400,"读回原位布局按真实冻结量核验，不回退到旧的首槽全额");
        GenericFluidPort.Address alias=new GenericFluidPort.Address("world",0,1,4,0,4);
        nodes.set(2,new SerialRoute.Node("water2",SerialRoute.Kind.FLUID_INPUT,WATER_ID,1000,null,alias));
        caps.remove(SerialRecipeConfiguration.fluidKey(other,WATER_ID));
        caps.put(SerialRecipeConfiguration.fluidKey(alias,WATER_ID),SerialRecipeConfiguration.Capacity.fluid(16000));
        SerialRoute aliased=split.withNodes(nodes).withRecipes(split.recipes.withGroup(group.withCapacities(caps)));
        tanks.put("water2",tank("water",400));
        SerialRecipePlan.Result once=SerialRecipePlan.calculate(plan,aliased,map("iron",2L),Collections.emptyMap(),preloaded(tanks));
        check(once.missing.size()==1&&once.missing.get(0).amount==600,"同一物理输入罐不同面只计一次");
        tanks.put("water2",tank("water",401));
        reject(()->SerialRecipePlan.calculate(plan,aliased,map("iron",2L),Collections.emptyMap(),preloaded(tanks)),
                "不一致","不同面内容变化不能继续使用旧量");
    }
    private static void inputTankReservesSharedStock(ExecutionPlan.Node recipe,SerialRoute route,SerialRecipePlan.StockRules local){
        ExecutionPlan.Node exact=new ExecutionPlan.Node(1,"exact","second",1,1,Collections.emptyMap(),Collections.emptyMap(),
                map(WATER_ID,600L),Collections.emptyList(),true);
        GenericFluidPort.Address other=new GenericFluidPort.Address("world",0,2,4,0,3);
        List<SerialRoute.Node> pair=new ArrayList<>(route.nodes);
        pair.add(new SerialRoute.Node("exact-feed",SerialRoute.Kind.FLUID_INPUT,WATER_ID,600,null,other));
        pair.add(new SerialRoute.Node("exact-out",SerialRoute.Kind.ITEM_OUTPUT,"second",1,ITEM,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.fluidKey(other,WATER_ID),SerialRecipeConfiguration.Capacity.fluid(16000));
        caps.put(SerialRecipeConfiguration.itemKey(ITEM,"second"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute both=route.withNodes(pair).withRecipes(route.recipes.withGroup(new SerialRecipeConfiguration.Group(
                1,"exact",Arrays.asList("exact-feed","exact-out"),caps)));
        for(List<Integer> roots:Arrays.asList(Arrays.asList(0,1),Arrays.asList(1,0))){
            ExecutionPlan shared=ExecutionPlan.compile("preloaded-shared",Arrays.asList(recipe,exact),roots);
            SerialRecipePlan.Result use=SerialRecipePlan.preflight(shared,both,map("iron",2L),map(WATER_ID,600L,OIL_ID,337L),local,Collections.emptyMap());
            check(use.missing.isEmpty()&&use.dependencyFailure==null&&use.inputFluidCredits.isEmpty()
                    &&use.machineFluidBudgets.get(0).get(WATER_ID).equals(map(OIL_ID,337L))
                    &&use.committedFluids.equals(map(WATER_ID,600L,OIL_ID,337L)),"改选另一合法流体时，只释放共享部分给专用配方，不把原位400 mB 变成共享额度");
        }
    }
    private static void inputTankDependencies()throws Exception {
        ExecutionPlan.Node consumer=new ExecutionPlan.Node(0,"consumer","product",1,1,Collections.emptyMap(),Collections.emptyMap(),
                map(WATER_ID,1000L),Collections.singletonList(1),true);
        ExecutionPlan.Node producer=new ExecutionPlan.Node(1,"producer",WATER_ID,1000,100,map("raw",1L),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("preloaded-source",Arrays.asList(consumer,producer),Collections.singletonList(0));
        GenericFluidPort.Address source=new GenericFluidPort.Address("world",0,2,4,0,3);
        TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,4,1);
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("feed",SerialRoute.Kind.FLUID_INPUT,WATER_ID,1000,null,WATER),
                new SerialRoute.Node("product",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null),
                new SerialRoute.Node("raw",SerialRoute.Kind.ITEM_INPUT,"raw",1,ITEM,null),
                new SerialRoute.Node("source",SerialRoute.Kind.FLUID_OUTPUT,WATER_ID,100,null,source));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.fluidKey(WATER,WATER_ID),SerialRecipeConfiguration.Capacity.fluid(16000));
        caps.put(SerialRecipeConfiguration.itemKey(output,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group first=new SerialRecipeConfiguration.Group(0,"consumer",Arrays.asList("feed","product"),caps);
        Map<String,SerialRecipeConfiguration.Capacity> make=new LinkedHashMap<>();
        make.put(SerialRecipeConfiguration.fluidKey(source,WATER_ID),SerialRecipeConfiguration.Capacity.fluid(16000));
        make.put(SerialRecipeConfiguration.itemKey(ITEM,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Arrays.asList(first,
                new SerialRecipeConfiguration.Group(1,"producer",Arrays.asList("raw","source"),make))));
        SerialRecipePlan.Result partial=SerialRecipePlan.calculate(plan,route,map("raw",5L),map(WATER_ID,100L),
                preloaded(Collections.singletonMap("feed",tank("water",400))));
        check(partial.missing.isEmpty()&&partial.runs.get(1)==5&&partial.batches.get(0).recipeNodeId==1,
                "上游只生产扣完本机400 mB和共享100 mB后的500 mB");
        SerialRecipePlan.Result enough=SerialRecipePlan.calculate(plan,route,map(),map(),
                preloaded(Collections.singletonMap("feed",tank("water",1500))));
        check(enough.runs.equals(Collections.singletonMap(0,1L))&&enough.missing.isEmpty(),
                "足量原位液不排上游生产，也不触发缺原料");
        ExecutionPlan.Node later=new ExecutionPlan.Node(1,"later","result",1,1,Collections.emptyMap(),Collections.emptyMap(),
                map(WATER_ID,1000L),Collections.emptyList(),true);
        consumer=new ExecutionPlan.Node(0,"consumer","product",1,1,Collections.emptyMap(),Collections.emptyMap(),
                map(WATER_ID,1000L),Collections.emptyList(),true);
        ExecutionPlan shared=ExecutionPlan.compile("preloaded-same",Arrays.asList(consumer,later),Arrays.asList(0,1));
        for(GenericFluidPort.Address at:Arrays.asList(WATER,source)){
            List<SerialRoute.Node> pair=new ArrayList<>(nodes.subList(0,2));
            pair.add(new SerialRoute.Node("later-feed",SerialRoute.Kind.FLUID_INPUT,WATER_ID,1000,null,at));
            pair.add(new SerialRoute.Node("later-out",SerialRoute.Kind.ITEM_OUTPUT,"result",1,ITEM,null));
            Map<String,SerialRecipeConfiguration.Capacity> laterCaps=new LinkedHashMap<>();
            laterCaps.put(SerialRecipeConfiguration.fluidKey(at,WATER_ID),SerialRecipeConfiguration.Capacity.fluid(16000));
            laterCaps.put(SerialRecipeConfiguration.itemKey(ITEM,"result"),SerialRecipeConfiguration.Capacity.item(64,64));
            SerialRoute both=route.withNodes(pair).withRecipes(new SerialRecipeConfiguration(Arrays.asList(first,
                    new SerialRecipeConfiguration.Group(1,"later",Arrays.asList("later-feed","later-out"),laterCaps))));
            Map<String,GenericFluidPort.Tank> facts=new LinkedHashMap<>();
            facts.put("feed",tank("water",1200));
            if(at==WATER){facts.put("later-feed",facts.get("feed"));}
            SerialRecipePlan.Result use=SerialRecipePlan.calculate(shared,both,map(),map(),preloaded(facts));
            check(use.missing.size()==1&&use.missing.get(0).amount==(at==WATER?800L:1000L)
                    &&use.inputFluidCredits.get("feed")==1000&&use.inputFluidCredits.getOrDefault("later-feed",0L)==(at==WATER?200:0),
                    "同一罐按余量给后续配方，未绑定到此罐的配方不跨机冒用");
        }
    }
    private static void fluidAlternativesUseNativeAmounts(){
        for(long unit:new long[]{500,2000}){
            ExecutionPlan.Node node=fluidConsumer(2,Collections.emptyList(),Collections.singletonMap("water",map("distilled",unit)));
            ExecutionPlan plan=ExecutionPlan.compile("fluid-amount-"+unit,Collections.singletonList(node),Collections.singletonList(0));
            SerialRoute route=fluidRoute(plan,unit);
            SerialRecipePlan.Result projected=SerialRecipePlan.calculate(plan,route,map("iron",4L),map("distilled",2*unit));
            check(projected.missing.isEmpty()&&projected.machineFluidBudgets.get(0).get("water").equals(map("distilled",2*unit)),
                    "异量候选独立按原生 mB 预算，单份="+unit);
            SerialRecipePlan.Batch batch=projected.batches.get(0);
            check(batch.runs==1&&batch.nodes.get(1).amount==unit&&batch.machineFluidUse.get("water").equals(map("distilled",unit)),
                    "实际投料、容量上限和确认额度都使用候选单份 mB，单份="+unit);
            SerialRecipePlan.Result shortfall=SerialRecipePlan.calculate(plan,route,map("iron",4L),map("water",1999L,"distilled",unit-1));
            check(shortfall.batches.isEmpty()&&shortfall.missing.get(0).amount==1,"两种候选剩余量不能折算凑份");
            reject(()->SerialRecipePlan.batch(plan,route,0,1,0,Collections.emptyMap(),
                    Collections.singletonMap("water",map("distilled",unit/2))),"完整配方份数","拒绝非整份异量预算");
        }
    }
    private static void fluidAlternativesUseWholeRuns(){
        ExecutionPlan plan=ExecutionPlan.compile("fluid-alternatives",Collections.singletonList(fluidConsumer(1,Collections.emptyList())),
                Collections.singletonList(0));
        SerialRoute route=fluidRoute(plan,16000);
        SerialRecipePlan.Result fallback=SerialRecipePlan.calculate(plan,route,map("iron",2L),map("water",600L,"distilled",1000L));
        check(fallback.missing.isEmpty()&&fallback.batches.get(0).nodes.get(1).identity.equals("distilled")
                        &&fallback.batches.get(0).nodes.get(1).amount==1000,
                "水不足整份须用足量蒸馏水，不能先注入少量水");
        SerialRecipePlan.Result split=SerialRecipePlan.calculate(plan,route,map("iron",2L),map("water",600L,"distilled",400L));
        check(split.batches.isEmpty()&&split.missing.size()==1&&split.missing.get(0).fluid&&split.missing.get(0).amount==400,
                "不同流体不能凑满一份，按树选流体报告实际缺量");
        SerialRecipePlan.Result preferred=SerialRecipePlan.calculate(plan,route,map("iron",2L),map("distilled",3000L,"water",1000L));
        check(preferred.batches.get(0).nodes.get(1).identity.equals("water"),"候选库存更多且排在前面仍优先树选流体");
        ExecutionPlan three=ExecutionPlan.compile("fluid-switch",Collections.singletonList(fluidConsumer(3,Collections.emptyList())),
                Collections.singletonList(0));
        SerialRecipePlan.Result mixed=SerialRecipePlan.calculate(three,route,map("iron",6L),map("water",2000L,"distilled",1000L));
        SerialRecipePlan.Batch first=mixed.batches.get(0);
        check(mixed.machineFluidBudgets.get(0).get("water").equals(map("water",2000L,"distilled",1000L))
                        &&first.runs==2&&first.nodes.get(1).identity.equals("water")&&first.nodes.get(1).amount==2000
                        &&first.machineFluidUse.get("water").equals(map("water",2000L)),
                "同种流体可合批，切换身份必须另起批次");
        SerialRecipePlan.Batch last=SerialRecipePlan.batch(three,route,0,1,0,Collections.emptyMap(),
                Collections.singletonMap("water",map("distilled",1000L)));
        check(last.runs==1&&last.nodes.get(1).identity.equals("distilled")&&last.nodes.get(1).amount==1000
                        &&last.machineFluidUse.get("water").equals(map("distilled",1000L))&&route.nodes.get(1).identity.equals("water"),
                "后续批次按实际身份投料，不改变保存的树选身份");
        check(SerialRecipePlan.calculate(three,fluidRoute(three,1000),map("iron",6L),map("distilled",3000L)).batches.get(0).runs==1,
                "候选按自身认证容量拆批");
        SerialRoute old=route(plan);
        SerialRecipeConfiguration.Group saved=old.recipes.group(0);
        Map<String,SerialRecipeConfiguration.Capacity> previous=new LinkedHashMap<>(saved.capacities);
        previous.put(SerialRecipeConfiguration.fluidKey(WATER,"distilled"),SerialRecipeConfiguration.Capacity.fluid(16000));
        List<SerialRoute.Node> outputNodes=new ArrayList<>(old.nodes);
        outputNodes.add(new SerialRoute.Node("distilled-out",SerialRoute.Kind.FLUID_OUTPUT,"distilled",1000,null,WATER));
        SerialRecipeConfiguration.Group withOutput=new SerialRecipeConfiguration.Group(0,"recipe",
                Arrays.asList("iron","water","out","distilled-out"),previous,map("product",1L),map("distilled",1000L));
        SerialRoute unrelated=old.withNodes(outputNodes).withRecipes(old.recipes.withGroup(withOutput));
        for(SerialRoute denied:Arrays.asList(old,fluidRoute(plan,999),unrelated)){
            SerialRecipePlan.Result blocked=SerialRecipePlan.calculate(plan,denied,map("iron",2L),map("distilled",1000L));
            check(blocked.batches.isEmpty()&&blocked.missing.get(0).amount==1000,"同口输出容量、未授权或容量不足均不可作为候选许可");
        }
        reject(()->SerialRecipePlan.batch(plan,route,0,1,0,Collections.emptyMap(),
                Collections.singletonMap("water",map("fake",1000L))),"超出已保存","伪造身份不能进入批次");
        reject(()->SerialRecipePlan.batch(plan,route,0,1,0,Collections.emptyMap(),
                Collections.singletonMap("water",map("water",600L,"distilled",400L))),"完整配方份数","伪造混用预算不能进入批次");
    }

    private static void fluidAlternativesReserveExactInputs(){
        for(boolean reverse:Arrays.asList(false,true)){
            ExecutionPlan.Node exact=new ExecutionPlan.Node(1,"exact","second",1,1,Collections.emptyMap(),Collections.emptyMap(),
                    map("water",1000L),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("fluid-shared-"+reverse,Arrays.asList(fluidConsumer(1,Collections.emptyList()),exact),
                    reverse?Arrays.asList(1,0):Arrays.asList(0,1));
            SerialRoute base=fluidRoute(plan,16000);
            List<SerialRoute.Node> nodes=new ArrayList<>(base.nodes);
            TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,4,1);
            nodes.add(new SerialRoute.Node("exact-in",SerialRoute.Kind.FLUID_INPUT,"water",1000,null,WATER));
            nodes.add(new SerialRoute.Node("exact-out",SerialRoute.Kind.ITEM_OUTPUT,"second",1,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.fluidKey(WATER,"water"),SerialRecipeConfiguration.Capacity.fluid(16000));
            caps.put(SerialRecipeConfiguration.itemKey(output,"second"),SerialRecipeConfiguration.Capacity.item(64,64));
            SerialRoute route=base.withNodes(nodes).withRecipes(base.recipes.withGroup(new SerialRecipeConfiguration.Group(
                    1,"exact",Arrays.asList("exact-in","exact-out"),caps)));
            SerialRecipePlan.Result projected=SerialRecipePlan.calculate(plan,route,map("iron",2L),map("water",1000L,"distilled",1000L));
            check(projected.missing.isEmpty()&&projected.runs.size()==2
                            &&projected.machineFluidBudgets.get(0).get("water").equals(map("distilled",1000L)),
                    "为精确配方预留不可替代的水，根顺序="+reverse);
            SerialRecipePlan.Result shortfall=SerialRecipePlan.calculate(plan,route,map("iron",2L),map("water",1000L));
            check(shortfall.batches.isEmpty()&&shortfall.missing.get(0).amount==1000,"同一份水不能供两个配方重复使用");
        }
    }

    private static void fluidAlternativesBeforeUpstream(){
        ExecutionPlan.Node source=new ExecutionPlan.Node(1,"source","water",2000,1000,map("raw",1L),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("fluid-upstream",Arrays.asList(fluidConsumer(2,Collections.singletonList(1)),source),
                Collections.singletonList(0));
        SerialRoute base=fluidRoute(plan(2,1),16000);
        List<SerialRoute.Node> nodes=new ArrayList<>(base.nodes);
        nodes.add(new SerialRoute.Node("raw",SerialRoute.Kind.ITEM_INPUT,"raw",1,ITEM,null));
        nodes.add(new SerialRoute.Node("source-out",SerialRoute.Kind.FLUID_OUTPUT,"water",1000,null,WATER));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(ITEM,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.fluidKey(WATER,"water"),SerialRecipeConfiguration.Capacity.fluid(16000));
        SerialRoute route=base.withNodes(nodes).withRecipes(base.recipes.withGroup(new SerialRecipeConfiguration.Group(
                1,"source",Arrays.asList("raw","source-out"),caps)));
        SerialRecipePlan.Result stocked=SerialRecipePlan.calculate(plan,route,map("iron",4L),map("distilled",2000L));
        check(stocked.missing.isEmpty()&&!stocked.runs.containsKey(1)&&stocked.batches.get(0).runs==2,
                "候选现货够用时，不能因树选流体缺少而强行启动上游");
        SerialRecipePlan.Result partial=SerialRecipePlan.calculate(plan,route,map("iron",4L,"raw",1L),map("distilled",1000L));
        check(partial.missing.isEmpty()&&partial.runs.get(1)==1&&partial.batches.get(0).recipeNodeId==1
                        &&partial.batches.get(0).nodes.get(1).identity.equals("water")
                        &&partial.machineFluidBudgets.get(0).get("water").equals(map("water",1000L,"distilled",1000L)),
                "候选现货只够一份时，仅补一份，产物精确匹配原配方");
    }

    private static void outputCandidateStockCountsTowardSharedTarget(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"candidate-output","lens-a",3,1,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,Collections.emptyMap(),
                Collections.emptyMap(),Arrays.asList("lens-a","lens-b"));
        ExecutionPlan plan=ExecutionPlan.compile("candidate-output-stock",Collections.singletonList(recipe),Collections.singletonList(0));
        TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,3,1);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(output,"lens-a"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(output,"lens-b"),SerialRecipeConfiguration.Capacity.item(64,64));
        Map<String,Long> outputs=new LinkedHashMap<>();outputs.put("lens-a",1L);outputs.put("lens-b",1L);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"lens-a",1,output,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,"candidate-output",Collections.singletonList("output"),capacities,outputs,Collections.emptyMap()))));
        SerialRecipePlan.Result combined=SerialRecipePlan.calculate(plan,route,map("lens-a",1L,"lens-b",2L),Collections.emptyMap());
        check(combined.missing.isEmpty()&&combined.runs.isEmpty()&&combined.batches.isEmpty(),
                "NEI产物候选库存合计满足原目标数量");
        ExecutionPlan current=ExecutionPlan.compile("verified-output-candidates",Collections.singletonList(
                withOutputs(recipe,map("lens-a",1L),Collections.emptyMap())),Collections.singletonList(0));
        check(SerialRecipePlan.calculate(current,route,map("lens-b",3L),Collections.emptyMap()).runs.isEmpty()
                        &&SerialRecipeConfiguration.output(route.recipes.group(0),current.treeSteps.get(0).node,"lens-b",false)==1,
                "当前仍明确认可同槽替代时，主产物向量仅记首项也保留替代身份");
        ExecutionPlan blocked=plan.withUnavailableRecipes(Collections.singletonMap(0,"候选范围未核实"));
        reject(()->SerialRecipePlan.calculate(blocked,route,map("lens-a",1L,"lens-b",2L),Collections.emptyMap()),
                "节点 0：候选范围未核实","未解析节点仅能用精确目标现货，旧候选不得扩大授权");
        SerialRecipePlan.Result foreign=SerialRecipePlan.calculate(plan,route,map("lens-c",3L),Collections.emptyMap());
        check(foreign.missing.isEmpty()&&foreign.runs.get(0)==3&&foreign.batches.size()==1,
                "不在该配方NEI产物候选中的库存不能抵扣目标");
    }

    private static void unobservedOutputCandidateDoesNotSupplyDependency(){
        ExecutionPlan.Node parent=new ExecutionPlan.Node(0,"candidate-parent","product",1,1,
                Collections.singletonMap("lens-a",1L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList(1),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                Collections.singletonMap("lens-a",Arrays.asList("lens-a","lens-b")),Collections.emptyMap());
        ExecutionPlan.Node child=new ExecutionPlan.Node(1,"candidate-child","lens-a",1,1,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,Collections.emptyMap(),
                Collections.emptyMap(),Arrays.asList("lens-a","lens-b"));
        ExecutionPlan plan=ExecutionPlan.compile("unobserved-output-candidate",Arrays.asList(parent,child),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=new ArrayList<>();List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Node recipe:Arrays.asList(parent,child)){
            String inputId="input-"+recipe.id,outputId="output-"+recipe.id;
            TaskConfiguration.Endpoint input=ITEM.inventorySlot(8,2+recipe.id,1);
            TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,5+recipe.id,1);
            String inputIdentity=recipe.inputsPerRun.keySet().iterator().next();
            nodes.add(new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,inputIdentity,1,input,null));
            nodes.add(new SerialRoute.Node(outputId,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
            capacities.put(SerialRecipeConfiguration.itemKey(input,inputIdentity),SerialRecipeConfiguration.Capacity.item(64,64));
            if(recipe.id==0){capacities.put(SerialRecipeConfiguration.itemKey(input,"lens-b"),SerialRecipeConfiguration.Capacity.item(64,64));}
            capacities.put(SerialRecipeConfiguration.itemKey(output,recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
            Map<String,Long> outputs=new LinkedHashMap<>();
            for(String candidate:recipe.verifiedOutputAlternatives){outputs.put(candidate,recipe.outputPerRun);
                capacities.put(SerialRecipeConfiguration.itemKey(output,candidate),SerialRecipeConfiguration.Capacity.item(64,64));}
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(inputId,outputId),capacities,
                    outputs,Collections.emptyMap()));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("raw",1L),Collections.emptyMap());
        check(result.missing.isEmpty()&&result.runs.size()==1&&result.runs.get(1)==1&&result.runs.get(0)==null,
                "未观察到候选身份时只安排上游候选生产者，不预排下游");
        SerialRecipePlan.StockRules grid=new SerialRecipePlan.StockRules(){
                    @Override public boolean matches(int id,String required,String actual){return required.equals(actual);}
                    @Override public boolean reusable(int id,String required,String actual){return false;}
                    @Override public List<SerialRecipePlan.Ingredient> ingredients(int id){
                        return id==0?Collections.singletonList(new SerialRecipePlan.Ingredient("lens-a",
                                new java.util.LinkedHashSet<>(Arrays.asList("lens-a","lens-b")),false)):Collections.emptyList();
                    }
                };
        SerialRecipePlan.Result observedB=SerialRecipePlan.calculate(plan,route,map("raw",1L,"lens-b",1L),Collections.emptyMap(),grid);
        check(observedB.missing.isEmpty()&&observedB.runs.size()==1&&observedB.runs.get(0)==1&&observedB.runs.get(1)==null,
                "候选实收为下游认可身份后，按当前库存重算并只安排下游");
        ExecutionPlan.Node two=new ExecutionPlan.Node(0,"candidate-parent","product",2,1,
                parent.inputsPerRun,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                parent.verifiedItemAlternatives,Collections.emptyMap());
        ExecutionPlan partial=ExecutionPlan.compile("partial-grid",Arrays.asList(two,child),Collections.singletonList(0));
        SerialRecipePlan.Result topUp=SerialRecipePlan.calculate(partial,route,map("raw",1L,"lens-b",1L),Collections.emptyMap(),grid);
        check(topUp.missing.isEmpty()&&topUp.runs.equals(Collections.singletonMap(1,1L)),
                "工作台已有一件认可的非树选候选时只补剩下一件");
        SerialRecipePlan.Result observedForeign=SerialRecipePlan.calculate(plan,route,map("lens-c",1L),Collections.emptyMap(),
                new SerialRecipePlan.StockRules(){
                    @Override public boolean matches(int id,String required,String actual){return required.equals(actual);}
                    @Override public boolean reusable(int id,String required,String actual){return false;}
                });
        check(!observedForeign.missing.isEmpty(),
                "候选外库存不能假记为上游投料或下游材料，缺料继续显式报告");
    }

    private static void candidateOutputSurplusCannotPromisePreferredIdentity(){
        ExecutionPlan.Node first=new ExecutionPlan.Node(0,"uses-candidate-a","final-a",1,1,
                Collections.singletonMap("candidate-a",1L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList(2),true);
        ExecutionPlan.Node second=new ExecutionPlan.Node(1,"uses-candidate-a-again","final-b",1,1,
                Collections.singletonMap("candidate-a",1L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList(2),true);
        ExecutionPlan.Node candidate=new ExecutionPlan.Node(2,"candidate-surplus","candidate-a",3,2,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),2,false,Collections.emptyMap(),Collections.emptyMap(),
                Arrays.asList("candidate-a","candidate-b"));
        ExecutionPlan plan=ExecutionPlan.compile("candidate-surplus-credit",Arrays.asList(first,second,candidate),Arrays.asList(0,1));
        TaskConfiguration.Endpoint outputA=ITEM.inventorySlot(8,3,1),outputB=ITEM.inventorySlot(8,4,1),outputCandidate=ITEM.inventorySlot(8,5,1);
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("input-a",SerialRoute.Kind.ITEM_INPUT,"candidate-a",1,ITEM,null),
                new SerialRoute.Node("output-a",SerialRoute.Kind.ITEM_OUTPUT,"final-a",1,outputA,null),
                new SerialRoute.Node("input-b",SerialRoute.Kind.ITEM_INPUT,"candidate-a",1,ITEM,null),
                new SerialRoute.Node("output-b",SerialRoute.Kind.ITEM_OUTPUT,"final-b",1,outputB,null),
                new SerialRoute.Node("raw",SerialRoute.Kind.ITEM_INPUT,"raw",1,ITEM,null),
                SerialRoute.Node.collection("candidate-output",new SerialRoute.CollectionOutput(
                        Collections.singletonList(new SerialRoute.Resource(false,"candidate-a",2)),
                        Collections.singletonList(outputCandidate),Collections.emptyList())));
        Map<String,SerialRecipeConfiguration.Capacity> shared=new LinkedHashMap<>();
        for(TaskConfiguration.Endpoint endpoint:Arrays.asList(ITEM,outputA,outputB,outputCandidate)){
            for(String identity:Arrays.asList("candidate-a","candidate-b","raw","final-a","final-b")){
                shared.put(SerialRecipeConfiguration.itemKey(endpoint,identity),SerialRecipeConfiguration.Capacity.item(64,64));
            }
        }
        Map<String,Long> candidateVector=new LinkedHashMap<>();candidateVector.put("candidate-a",2L);candidateVector.put("candidate-b",2L);
        List<SerialRecipeConfiguration.Group> groups=Arrays.asList(
                new SerialRecipeConfiguration.Group(0,first.recipeKey,Arrays.asList("input-a","output-a"),shared),
                new SerialRecipeConfiguration.Group(1,second.recipeKey,Arrays.asList("input-b","output-b"),shared),
                new SerialRecipeConfiguration.Group(2,candidate.recipeKey,Arrays.asList("raw","candidate-output"),shared,candidateVector,Collections.emptyMap()));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        SerialRecipePlan.Result prefix=SerialRecipePlan.calculate(plan,route,map("raw",3L),Collections.emptyMap());
        check(prefix.missing.isEmpty()&&prefix.runs.size()==1&&prefix.runs.containsKey(2)
                        &&prefix.batches.size()==1&&prefix.batches.get(0).recipeNodeId==2,
                "未实收候选的余产不能承诺给精确下游，只执行候选生产者前缀");
    }

    private static void nestedCandidateProducerReturnsSafePrefix(){
        ExecutionPlan.Node parent=new ExecutionPlan.Node(0,"parent","final",1,1,Collections.singletonMap("y",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true);
        ExecutionPlan.Node middle=new ExecutionPlan.Node(1,"middle","y",1,1,Collections.singletonMap("x",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(2),true);
        ExecutionPlan.Node producer=new ExecutionPlan.Node(2,"candidate-producer","x",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),Arrays.asList("x","x-alt"));
        ExecutionPlan plan=ExecutionPlan.compile("nested-candidate-prefix",Arrays.asList(parent,middle,producer),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=new ArrayList<>();List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Node recipe:Arrays.asList(parent,middle,producer)){
            String inputId="input-"+recipe.id,outputId="output-"+recipe.id;
            TaskConfiguration.Endpoint input=ITEM.inventorySlot(8,2+recipe.id,1),output=ITEM.inventorySlot(8,5+recipe.id,1);
            String identity=recipe.inputsPerRun.keySet().iterator().next();
            nodes.add(new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,identity,1,input,null));
            nodes.add(new SerialRoute.Node(outputId,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
            capacities.put(SerialRecipeConfiguration.itemKey(input,identity),SerialRecipeConfiguration.Capacity.item(64,64));
            capacities.put(SerialRecipeConfiguration.itemKey(output,recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
            Map<String,Long> outputs=new LinkedHashMap<>();
            for(String candidate:recipe.verifiedOutputAlternatives){outputs.put(candidate,recipe.outputPerRun);
                capacities.put(SerialRecipeConfiguration.itemKey(output,candidate),SerialRecipeConfiguration.Capacity.item(64,64));}
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(inputId,outputId),capacities,
                    outputs,Collections.emptyMap()));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("raw",1L),Collections.emptyMap());
        check(result.missing.isEmpty()&&result.runs.size()==1&&result.runs.get(2)==1,
                "候选生产者前缀覆盖多层依赖，只先安排最深候选上游");
        ExecutionPlan.Node needsSeed=new ExecutionPlan.Node(1,"middle","y",1,1,map("x",1L,"z",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(2),true);
        ExecutionPlan seeded=ExecutionPlan.compile("candidate-seed",Arrays.asList(parent,needsSeed,producer),Collections.singletonList(0));
        TaskConfiguration.Endpoint seedInput=ITEM.inventorySlot(8,0,1),seedOutput=ITEM.inventorySlot(8,1,1);
        nodes.add(new SerialRoute.Node("seed",SerialRoute.Kind.ITEM_INPUT,"z",1,seedInput,null));
        nodes.add(new SerialRoute.Node("returned",SerialRoute.Kind.ITEM_OUTPUT,"z",1,seedOutput,null));
        Map<String,SerialRecipeConfiguration.Capacity> seedCaps=new LinkedHashMap<>(groups.get(1).capacities);
        seedCaps.put(SerialRecipeConfiguration.itemKey(seedInput,"z"),SerialRecipeConfiguration.Capacity.item(64,64));
        seedCaps.put(SerialRecipeConfiguration.itemKey(seedOutput,"z"),SerialRecipeConfiguration.Capacity.item(64,64));
        groups.set(1,new SerialRecipeConfiguration.Group(1,"middle",Arrays.asList("input-1","seed","output-1","returned"),
                seedCaps,map("y",1L,"z",1L),Collections.emptyMap()));
        SerialRoute seedRoute=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        reject(()->SerialRecipePlan.calculate(seeded,seedRoute,map("raw",1L),Collections.emptyMap()),"实物依赖",
                "中间配方的返还不能代替首份原料，候选上游不得掩盖其它排序失败");
        check(SerialRecipePlan.calculate(seeded,seedRoute,map("raw",1L,"z",1L),Collections.emptyMap()).runs
                .equals(Collections.singletonMap(2,1L)),"首份原料已备齐时仍只执行候选生产者");
        groups.set(1,new SerialRecipeConfiguration.Group(1,"middle",Arrays.asList("input-1","seed","output-1"),seedCaps));
        SerialRoute missingRoute=seedRoute.withRecipes(new SerialRecipeConfiguration(groups));
        SerialRecipePlan.Result shortage=SerialRecipePlan.calculate(seeded,missingRoute,map("raw",1L),Collections.emptyMap());
        check(shortage.missing.size()==1&&"z".equals(shortage.missing.get(0).identity)&&shortage.batches.isEmpty(),
                "下游另缺普通材料时无可派发批次");
    }

    private static void unacceptedObservedCandidateDoesNotRepeatProducer(){
        ExecutionPlan.Node consumer=new ExecutionPlan.Node(0,"exact-consumer","final",1,1,Collections.singletonMap("x",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true);
        ExecutionPlan.Node producer=new ExecutionPlan.Node(1,"candidate-producer","x",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),Arrays.asList("x","x-alt"));
        ExecutionPlan plan=ExecutionPlan.compile("unaccepted-observed-candidate",Arrays.asList(consumer,producer),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=new ArrayList<>();List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Node recipe:Arrays.asList(consumer,producer)){
            String inputId="input-"+recipe.id,outputId="output-"+recipe.id;
            TaskConfiguration.Endpoint input=ITEM.inventorySlot(8,2+recipe.id,1),output=ITEM.inventorySlot(8,5+recipe.id,1);
            String identity=recipe.inputsPerRun.keySet().iterator().next();
            nodes.add(new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,identity,1,input,null));
            nodes.add(new SerialRoute.Node(outputId,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
            capacities.put(SerialRecipeConfiguration.itemKey(input,identity),SerialRecipeConfiguration.Capacity.item(64,64));
            capacities.put(SerialRecipeConfiguration.itemKey(output,recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
            Map<String,Long> outputs=new LinkedHashMap<>();
            for(String candidate:recipe.verifiedOutputAlternatives){outputs.put(candidate,recipe.outputPerRun);
                capacities.put(SerialRecipeConfiguration.itemKey(output,candidate),SerialRecipeConfiguration.Capacity.item(64,64));}
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(inputId,outputId),capacities,
                    outputs,Collections.emptyMap()));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("raw",1L,"x-alt",1L),Collections.emptyMap());
        check(!result.missing.isEmpty()&&result.batches.isEmpty(),
                "已有候选实收不被下游接受时显示缺料，不派发重复候选生产者批次");
        SerialRecipePlan.StockRules exactGrid=new SerialRecipePlan.StockRules(){
            @Override public boolean matches(int id,String required,String actual){return required.equals(actual);}
            @Override public boolean reusable(int id,String required,String actual){return false;}
            @Override public List<SerialRecipePlan.Ingredient> ingredients(int id){
                return id==0?Collections.singletonList(new SerialRecipePlan.Ingredient("x",Collections.singleton("x"),false))
                        :Collections.emptyList();
            }
        };
        SerialRecipePlan.Result blocked=SerialRecipePlan.calculate(plan,route,map("raw",1L,"x-alt",1L),Collections.emptyMap(),exactGrid);
        check(!blocked.missing.isEmpty()&&blocked.batches.isEmpty(),"工作台不接受的实收身份不能抵扣缺口或触发重复投料");
        ExecutionPlan.Node two=new ExecutionPlan.Node(0,"exact-consumer","final",2,1,Collections.singletonMap("x",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true);
        ExecutionPlan partial=ExecutionPlan.compile("partial-candidate",Arrays.asList(two,producer),Collections.singletonList(0));
        SerialRecipePlan.Result topUp=SerialRecipePlan.calculate(partial,route,map("raw",1L,"x",1L),Collections.emptyMap());
        check(topUp.missing.isEmpty()&&topUp.runs.equals(Collections.singletonMap(1,1L)),
                "精确下游已有一件树选身份时仅补另一件，不把可用现货当作不兼容产物");
        SerialRecipePlan.Result blockedTwo=SerialRecipePlan.calculate(partial,route,map("raw",1L,"x-alt",1L),Collections.emptyMap(),exactGrid);
        check(!blockedTwo.missing.isEmpty()&&blockedTwo.batches.isEmpty(),"工作台拒绝的实收身份不足两件时也不能重复派发上游");
    }
    private static void machineAlternativesPreferSelectedAndKeepSlotsExact(){
        ExecutionPlan.Node recipe=machineAlternativeRecipe(3,Collections.emptyList());
        ExecutionPlan plan=ExecutionPlan.compile("machine-alts",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute base=machineAlternativeRoute(plan,8);
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,base,map("secondary",8L,"iron",2L,"preferred",4L),Collections.emptyMap());
        Map<String,Map<String,Long>> budget=result.machineItemBudgets.get(0);
        check(result.missing.isEmpty()&&budget.get("iron").equals(map("preferred",4L,"secondary",2L)),
                "现货先取树选，再取已认证的同槽替代，库存枚举顺序不改变结果");
        SerialRecipePlan.Batch first=result.batches.get(0);
        check(first.runs==2&&first.nodes.get(0).identity.equals("preferred")&&first.nodes.get(0).amount==4
                        &&first.machineItemUse.get("iron").equals(map("preferred",4L)),
                "运行批次按实物身份与已确认份数冻结，先完成树选身份的两份");
        SerialRecipePlan.Batch remaining=SerialRecipePlan.batch(plan,base,0,1,0,
                Collections.singletonMap("iron",map("preferred",0L,"secondary",2L)));
        check(remaining.runs==1&&remaining.nodes.get(0).identity.equals("secondary")
                        &&remaining.machineItemUse.get("iron").equals(map("secondary",2L)),
                "上一实物批次确认后，剩余额度改为第二种实际身份");
        reject(()->SerialRecipePlan.batch(plan,base,0,1,0,Collections.singletonMap("iron",map("unknown",2L))),
                "超出已保存","批次拒绝脱离原配方和已认证位置的伪造候选");
        reject(()->SerialRecipePlan.batch(plan,base,0,1,0,Collections.singletonMap("iron",map("preferred",1L,"secondary",1L))),
                "完整配方份数","同一槽不拼接两个不满一份的不同身份");

        SerialRoute small=machineAlternativeRoute(plan,2);
        SerialRecipePlan.Batch limited=SerialRecipePlan.calculate(plan,small,map("preferred",6L),Collections.emptyMap()).batches.get(0);
        check(limited.runs==1&&limited.nodes.get(0).amount==2,"用实际候选槽容量分批，不能沿用原绑定材料的上限");
        SerialRecipePlan.Batch skipSmall=SerialRecipePlan.calculate(plan,machineAlternativeRoute(plan,1),
                map("preferred",6L,"secondary",6L),Collections.emptyMap()).batches.get(0);
        check(skipSmall.nodes.get(0).identity.equals("secondary"),"树选替代品的实际认证容量不足一份时尝试下一个可用身份");
        Map<String,SerialRecipeConfiguration.Capacity> oldCaps=new LinkedHashMap<>(base.recipes.group(0).capacities);
        oldCaps.remove(SerialRecipeConfiguration.alternativeItemKey(ITEM,"iron","preferred"));
        oldCaps.remove(SerialRecipeConfiguration.alternativeItemKey(ITEM,"iron","secondary"));
        oldCaps.put(SerialRecipeConfiguration.itemKey(ITEM,"preferred"),SerialRecipeConfiguration.Capacity.item(64,64));
        oldCaps.put(SerialRecipeConfiguration.itemKey(ITEM,"secondary"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute legacy=base.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(base.recipes.group(0).withCapacities(oldCaps))));
        SerialRecipePlan.Result old=SerialRecipePlan.calculate(plan,legacy,map("preferred",6L,"secondary",6L),Collections.emptyMap());
        check(old.machineItemBudgets.isEmpty()&&old.missing.size()==1&&old.missing.get(0).identity.equals("iron"),
                "旧绑定缺少针对实际身份的槽容量证据，仍只接受原绑定身份");
        TaskConfiguration.Endpoint extra=ITEM.inventorySlot(8,4,1);
        Map<String,SerialRecipeConfiguration.Capacity> partialCaps=new LinkedHashMap<>(base.recipes.group(0).capacities);
        partialCaps.put(SerialRecipeConfiguration.itemKey(extra,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
        partialCaps.put(SerialRecipeConfiguration.alternativeItemKey(extra,"iron","secondary"),SerialRecipeConfiguration.Capacity.item(64,64));
        List<SerialRoute.Node> nodes=new ArrayList<>(base.nodes);
        nodes.add(1,new SerialRoute.Node("extra",SerialRoute.Kind.ITEM_INPUT,"iron",2,extra,null));
        SerialRecipeConfiguration.Group partialGroup=base.recipes.group(0).withCapacities(partialCaps)
                .withNodes(Arrays.asList("input","extra","output"));
        SerialRoute partial=base.withNodes(nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(partialGroup)));
        SerialRecipePlan.Batch permitted=SerialRecipePlan.calculate(plan,partial,map("preferred",6L,"secondary",6L),
                Collections.emptyMap()).batches.get(0);
        check(permitted.nodes.size()==2&&permitted.nodes.get(0).identity.equals("preferred")
                        &&permitted.nodes.get(0).item==ITEM&&permitted.nodes.get(0).amount==6,
                "仅使用实际候选已认证的位置，不借用同材料的另一未认证入口");
        TaskConfiguration.Endpoint otherMachine=TaskConfiguration.Endpoint.inventory("world",0,2,4,0,8,3,1);
        Map<String,SerialRecipeConfiguration.Capacity> splitCaps=new LinkedHashMap<>(base.recipes.group(0).capacities);
        splitCaps.put(SerialRecipeConfiguration.itemKey(otherMachine,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute split=base.withNodes(Arrays.asList(base.nodes.get(0),
                        new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,otherMachine,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(base.recipes.group(0).withCapacities(splitCaps))));
        SerialRecipePlan.Result splitResult=SerialRecipePlan.calculate(plan,split,map("preferred",6L),Collections.emptyMap());
        check(splitResult.machineItemBudgets.isEmpty()&&splitResult.missing.get(0).identity.equals("iron"),
                "投入与收货跨机器时不能借原配方同槽候选改变实物身份");
    }

    private static void machineAlternativesBeforeUpstream(){
        ExecutionPlan.Node target=machineAlternativeRecipe(3,Collections.singletonList(1));
        ExecutionPlan.Node producer=new ExecutionPlan.Node(1,"produce-iron","iron",6,2,map("raw",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("machine-alts-upstream",Arrays.asList(target,producer),Collections.singletonList(0));
        SerialRoute route=machineAlternativeRoute(plan,8);
        TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,3,1);
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        nodes.add(new SerialRoute.Node("raw",SerialRoute.Kind.ITEM_INPUT,"raw",1,ITEM,null));
        nodes.add(new SerialRoute.Node("made",SerialRoute.Kind.ITEM_OUTPUT,"iron",2,output,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(ITEM,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(output,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group producerGroup=new SerialRecipeConfiguration.Group(1,"produce-iron",Arrays.asList("raw","made"),caps);
        route=route.withNodes(nodes).withRecipes(route.recipes.withGroup(producerGroup));
        SerialRecipePlan.Result skip=SerialRecipePlan.calculate(plan,route,map("preferred",6L),Collections.emptyMap());
        check(skip.runs.equals(Collections.singletonMap(0,3L))&&skip.missing.isEmpty(),
                "已批准的树选现货完整覆盖时不展开 NEI 已配上游");
        SerialRecipePlan.Result use=SerialRecipePlan.calculate(plan,route,map("preferred",2L,"secondary",2L,"raw",1L),Collections.emptyMap());
        check(use.runs.get(1)==1&&use.missing.isEmpty()&&use.batches.get(0).recipeNodeId==1
                        &&use.machineItemBudgets.get(0).get("iron").equals(map("preferred",2L,"secondary",2L,"iron",2L)),
                "树选及替代现货不足后，只按剩余完整份数调原绑定上游，采用真实库存次序");
    }

    private static void machineCandidateStockSplitsUseNativeAmountsAndBatchLimits(){
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"candidate-batches","product",64,1,map("iron",2L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.singletonMap("iron",Arrays.asList("iron","secondary")),
                Collections.singletonMap("iron",Collections.singletonMap("secondary",1L)));
        ExecutionPlan plan=ExecutionPlan.compile("candidate-batches",Collections.singletonList(node),Collections.singletonList(0));
        SerialRoute route=machineAlternativeRoute(plan,64);
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("iron",80L,"secondary",24L),Collections.emptyMap());
        check(result.missing.isEmpty()
                        &&result.machineItemBudgets.get(0).get("iron").equals(map("iron",80L,"secondary",24L)),
                "先用树选现货，再按另一候选原生数量补足40+24份需求");
        SerialRecipePlan.Batch first=result.batches.get(0);
        check(first.runs==32&&first.nodes.get(0).identity.equals("iron")&&first.nodes.get(0).amount==64,
                "机器单槽按64件堆叠上限截断树选材料首批");
        SerialRecipePlan.Batch selectedRemainder=SerialRecipePlan.batch(plan,route,0,32,0,
                Collections.singletonMap("iron",map("iron",16L,"secondary",24L)));
        check(selectedRemainder.runs==8&&selectedRemainder.nodes.get(0).identity.equals("iron")
                        &&selectedRemainder.nodes.get(0).amount==16,
                "已确认首批后继续耗尽8份树选材料");
        SerialRecipePlan.Batch alternateRemainder=SerialRecipePlan.batch(plan,route,0,24,0,
                Collections.singletonMap("iron",Collections.singletonMap("secondary",24L)));
        check(alternateRemainder.runs==24&&alternateRemainder.nodes.get(0).identity.equals("secondary")
                        &&alternateRemainder.nodes.get(0).amount==24,
                "替代材料另起批次且按每份1件的原生数量完成24份");
    }

    private static void machineUnequalAlternativesUseExactAmounts(){
        ExecutionPlan.Node target=new ExecutionPlan.Node(0,"alternatives","product",3,1,map("iron",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.singletonMap("iron",Arrays.asList("iron","preferred","secondary")),
                Collections.singletonMap("iron",map("preferred",2L,"secondary",1L)));
        ExecutionPlan.Node producer=new ExecutionPlan.Node(1,"produce-iron","iron",3,1,map("raw",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("unequal-machine-alts",Arrays.asList(target,producer),Collections.singletonList(0));
        SerialRoute base=machineAlternativeRoute(plan,8);
        SerialRecipePlan.Result mixed=SerialRecipePlan.calculate(plan,base,map("iron",1L,"preferred",6L,"secondary",1L),Collections.emptyMap());
        check(mixed.missing.isEmpty()&&mixed.machineItemBudgets.get(0).get("iron").equals(map("iron",1L,"secondary",1L,"preferred",2L))
                &&mixed.batches.get(0).nodes.get(0).identity.equals("iron"),"树选与等量现货先分配，不等量候选只补剩余份数");
        SerialRecipePlan.Batch equal=SerialRecipePlan.batch(plan,base,0,2,0,
                Collections.singletonMap("iron",map("preferred",4L,"secondary",1L)));
        check(equal.runs==1&&equal.nodes.get(0).identity.equals("secondary")&&equal.nodes.get(0).amount==1,
                "后续批次仍先用剩余等量候选");
        SerialRecipePlan.Result unequal=SerialRecipePlan.calculate(plan,base,map("preferred",6L),Collections.emptyMap());
        SerialRecipePlan.Batch full=unequal.batches.get(0);
        check(unequal.missing.isEmpty()&&full.runs==3&&full.nodes.get(0).amount==6&&full.nodes.get(1).amount==3
                &&full.machineItemUse.equals(Collections.singletonMap("iron",map("preferred",6L)))
                &&unequal.recipeItems.get(0).equals(map("preferred",6L)),"不等量按6件实际投料、确认3份的产量");
        SerialRecipePlan.Batch limited=SerialRecipePlan.calculate(plan,machineAlternativeRoute(plan,3),
                map("preferred",6L),Collections.emptyMap()).batches.get(0);
        check(limited.runs==1&&limited.nodes.get(0).amount==2,"不等量候选的容量只容一份时按一份分批");
        SerialRecipePlan.Result unusable=SerialRecipePlan.calculate(plan,machineAlternativeRoute(plan,1),
                map("preferred",6L),Collections.emptyMap());
        check(unusable.missing.size()==1&&unusable.missing.get(0).identity.equals("iron")&&unusable.missing.get(0).amount==3,
                "即使不等量库存够，候选槽容量不到一份时也不给本次任务计入现货");
        reject(()->SerialRecipePlan.batch(plan,base,0,1,0,Collections.singletonMap("iron",map("preferred",3L))),
                "完整配方份数","拒绝含有非整数份的实际候选额度");

        TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,3,1);
        List<SerialRoute.Node> nodes=new ArrayList<>(base.nodes);
        nodes.add(new SerialRoute.Node("raw",SerialRoute.Kind.ITEM_INPUT,"raw",1,ITEM,null));
        nodes.add(new SerialRoute.Node("made",SerialRoute.Kind.ITEM_OUTPUT,"iron",1,output,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(ITEM,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(output,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group upstream=new SerialRecipeConfiguration.Group(1,"produce-iron",Arrays.asList("raw","made"),caps);
        SerialRoute route=base.withNodes(nodes).withRecipes(base.recipes.withGroup(upstream));
        SerialRecipePlan.Result fallback=SerialRecipePlan.calculate(plan,route,map("preferred",5L,"raw",1L),Collections.emptyMap());
        check(fallback.missing.isEmpty()&&fallback.runs.get(1)==1&&fallback.batches.get(0).recipeNodeId==1
                &&fallback.machineItemBudgets.get(0).get("iron").equals(map("preferred",4L,"iron",1L)),
                "剩余不足一份的替代品保留，原绑定上游只补一份");

        SerialRecipePlan.Result scarce=SerialRecipePlan.calculate(plan,route,map("preferred",5L),Collections.emptyMap());
        check(scarce.missing.size()==1&&scarce.missing.get(0).identity.equals("raw")&&scarce.missing.get(0).amount==1,
                "现货和上游均不足时报告未满足的原料缺口");

        nodes.set(2,new SerialRoute.Node("raw",SerialRoute.Kind.ITEM_INPUT,"iron",1,ITEM,null));
        nodes.set(3,new SerialRoute.Node("made",SerialRoute.Kind.ITEM_OUTPUT,"other-product",1,output,null));
        ExecutionPlan.Node exact=new ExecutionPlan.Node(1,"exact-iron","other-product",1,1,map("iron",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node flexible=new ExecutionPlan.Node(0,"alternatives","product",3,1,target.inputsPerRun,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,target.verifiedItemAlternatives,target.verifiedAlternativeAmounts);
        ExecutionPlan sharedPlan=ExecutionPlan.compile("unequal-machine-shared",Arrays.asList(flexible,exact),Arrays.asList(0,1));
        caps.clear();
        caps.put(SerialRecipeConfiguration.itemKey(ITEM,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(output,"other-product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group exactGroup=new SerialRecipeConfiguration.Group(1,"exact-iron",Arrays.asList("raw","made"),caps);
        SerialRoute sharedRoute=base.withNodes(nodes).withRecipes(base.recipes.withGroup(exactGroup));
        SerialRecipePlan.Result reallocated=SerialRecipePlan.calculate(sharedPlan,sharedRoute,map("iron",1L,"preferred",6L),Collections.emptyMap());
        check(reallocated.missing.isEmpty()&&reallocated.machineItemBudgets.get(0).get("iron").equals(map("preferred",6L))
                &&reallocated.recipeItems.get(1).equals(map("iron",1L)),"为只能用原材料的配方让出1件时按2件替代品换回一份");
    }

    private static void machineAlternativesDoNotDuplicateSharedInventory(){
        ExecutionPlan.Node a=machineAlternativeRecipe(1,Collections.emptyList());
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"other-recipe","other-product",1,1,map("iron",2L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,a.verifiedItemAlternatives);
        ExecutionPlan plan=ExecutionPlan.compile("machine-alts-shared",Arrays.asList(a,b),Arrays.asList(0,1));
        SerialRoute base=machineAlternativeRoute(plan,8);
        TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,3,1);
        List<SerialRoute.Node> nodes=new ArrayList<>(base.nodes);
        nodes.add(new SerialRoute.Node("second-input",SerialRoute.Kind.ITEM_INPUT,"iron",2,ITEM,null));
        nodes.add(new SerialRoute.Node("second-output",SerialRoute.Kind.ITEM_OUTPUT,"other-product",1,output,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>(base.recipes.group(0).capacities);
        caps.put(SerialRecipeConfiguration.itemKey(output,"other-product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group other=new SerialRecipeConfiguration.Group(1,"other-recipe",
                Arrays.asList("second-input","second-output"),caps);
        SerialRoute route=base.withNodes(nodes).withRecipes(base.recipes.withGroup(other));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("preferred",2L,"secondary",2L),Collections.emptyMap());
        check(result.missing.isEmpty()&&result.machineItemBudgets.get(0).get("iron").equals(map("preferred",2L))
                        &&result.machineItemBudgets.get(1).get("iron").equals(map("secondary",2L)),
                "两个机器配方共享同一份现货，树选身份和替代品各只分配一次");
        SerialRecipePlan.Result shortfall=SerialRecipePlan.calculate(plan,route,map("preferred",2L),Collections.emptyMap());
        check(shortfall.missing.size()==1&&shortfall.missing.get(0).amount==2
                        &&shortfall.missing.get(0).identity.equals("iron"),
                "一份合格候选不能同时覆盖两个配方");
    }

    private static ExecutionPlan.Node machineAlternativeRecipe(long target,List<Integer> dependencies){
        return new ExecutionPlan.Node(0,"alternatives","product",target,1,map("iron",2L),
                Collections.emptyMap(),Collections.emptyMap(),dependencies,true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.singletonMap("iron",Arrays.asList("preferred","secondary","iron")));
    }

    private static void machineAlternativesReleaseStockNeededByExactRecipe(){
        for(int scenario=0;scenario<4;scenario++){
            String exact=scenario%2==0?"preferred":"secondary";
            boolean acceptAsAlternative=scenario>=2;
            String bound=acceptAsAlternative?"fixed-preferred":exact;
            ExecutionPlan.Node wide=machineAlternativeRecipe(1,Collections.emptyList());
            ExecutionPlan.Node fixed=new ExecutionPlan.Node(1,"fixed-recipe","fixed-product",1,1,map(bound,2L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(2),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                    false,Collections.emptyMap(),1,false,acceptAsAlternative?Collections.singletonMap(bound,Arrays.asList(bound,exact)):Collections.emptyMap());
            ExecutionPlan.Node producer=new ExecutionPlan.Node(2,"producer",bound,2,2,map("raw",1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("wide-and-fixed",Arrays.asList(wide,fixed,producer),Arrays.asList(0,1));
            SerialRoute base=machineAlternativeRoute(plan,8);
            TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,3,1);
            List<SerialRoute.Node> nodes=new ArrayList<>(base.nodes);
            SerialRecipeConfiguration recipes=base.recipes;
            for(ExecutionPlan.Node recipe:Arrays.asList(fixed,producer)){
                String inputId="fixed-input-"+recipe.id,outputId="fixed-output-"+recipe.id;
                String identity=recipe.inputsPerRun.keySet().iterator().next();
                nodes.add(new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,identity,recipe.inputsPerRun.get(identity),ITEM,null));
                nodes.add(new SerialRoute.Node(outputId,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,recipe.outputPerRun,output,null));
                Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
                caps.put(SerialRecipeConfiguration.itemKey(ITEM,identity),SerialRecipeConfiguration.Capacity.item(64,64));
                if(recipe.id==1&&acceptAsAlternative){
                    caps.put(SerialRecipeConfiguration.alternativeItemKey(ITEM,bound,exact),SerialRecipeConfiguration.Capacity.item(64,64));
                }
                caps.put(SerialRecipeConfiguration.itemKey(output,recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
                recipes=recipes.withGroup(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(inputId,outputId),caps));
            }
            SerialRoute route=base.withNodes(nodes).withRecipes(recipes);
            String other=exact.equals("preferred")?"secondary":"iron";
            SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map(exact,2L,other,2L,"raw",1L),Collections.emptyMap());
            check(result.missing.isEmpty()&&!result.runs.containsKey(2)&&result.machineItemBudgets.get(0).get("iron").equals(map(other,2L)),
                    "先前宽配方让出后续精确配方必需的库存，免开已配置的补料上游");
            check(result.batches.get(0).nodes.get(0).identity.equals(other)&&result.recipeItems.get(0).equals(map(other,2L)),
                    "重新分配后，宽配方批次和共享库存预算使用同一实际身份");
        }
    }

    private static SerialRoute machineAlternativeRoute(ExecutionPlan plan,int preferredCapacity){
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,0);
        TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,3,1);
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"iron",recipe.inputsPerRun.get("iron"),ITEM,null),
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        for(String identity:Arrays.asList("preferred","secondary","iron")){
            String capacityKey=identity.equals("iron")?SerialRecipeConfiguration.itemKey(ITEM,identity)
                    :SerialRecipeConfiguration.alternativeItemKey(ITEM,"iron",identity);
            caps.put(capacityKey,
                    SerialRecipeConfiguration.Capacity.item(identity.equals("preferred")?preferredCapacity:64,64));
        }
        caps.put(SerialRecipeConfiguration.itemKey(output,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,Arrays.asList("input","output"),caps);
        return new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
    }

    private static void machineAlternativeChainsIgnoreRootOrder(){
        for(boolean reverseRoots:Arrays.asList(false,true)){
            ExecutionPlan.Node first=machineDemand(0,"first","product-a","A",Arrays.asList("A","B"));
            ExecutionPlan.Node second=machineDemand(1,"second","product-b","B",Arrays.asList("B","C"));
            ExecutionPlan.Node exact=machineDemand(2,"exact","product-c","A",Collections.emptyList());
            List<Integer> roots=reverseRoots?Arrays.asList(2,0,1):Arrays.asList(0,1,2);
            ExecutionPlan plan=ExecutionPlan.compile("machine-alternative-chain-"+reverseRoots,
                    Arrays.asList(first,second,exact),roots);
            SerialRoute route=machineDemandRoute(plan);
            Map<String,Long> stock=reverseRoots?map("C",1L,"B",1L,"A",1L):map("A",1L,"B",1L,"C",1L);
            SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,stock,Collections.emptyMap());
            check(result.missing.isEmpty()&&result.runs.size()==3,
                    "多步替代重排不因根顺序误报缺料，顺序="+reverseRoots+"，missing="+result.missing
                            +"，runs="+result.runs+"，items="+result.recipeItems+"，budgets="+result.machineItemBudgets);
            check(result.recipeItems.get(0).equals(map("B",1L))
                            &&result.recipeItems.get(1).equals(map("C",1L))
                            &&result.recipeItems.get(2).equals(map("A",1L)),
                    "增广替代链保留三份现货且符合每个配方实际候选，顺序="+reverseRoots);
            check(result.machineItemBudgets.get(0).get("A").equals(map("B",1L))
                            &&result.machineItemBudgets.get(1).get("B").equals(map("C",1L))
                            &&!result.machineItemBudgets.containsKey(2),
                    "替代重排后的机器槽预算与配方库存一致，顺序="+reverseRoots);
            for(SerialRecipePlan.Batch batch:result.batches){
                check(batch.runs==1&&batch.nodes.size()==2&&batch.nodes.get(0).amount==1
                                &&result.recipeItems.get(batch.recipeNodeId).containsKey(batch.nodes.get(0).identity),
                        "重排后仍只派发完整单份，配方="+batch.recipeNodeId);
            }
        }
    }

    private static ExecutionPlan.Node machineDemand(int id,String recipe,String output,String bound,List<String> alternatives){
        Map<String,List<String>> candidates=alternatives.isEmpty()?Collections.emptyMap()
                :Collections.singletonMap(bound,alternatives);
        return new ExecutionPlan.Node(id,recipe,output,1,1,Collections.singletonMap(bound,1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,candidates);
    }

    private static SerialRoute machineDemandRoute(ExecutionPlan plan){
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Step step:plan.treeSteps){
            ExecutionPlan.Node recipe=step.node;
            String bound=recipe.inputsPerRun.keySet().iterator().next();
            TaskConfiguration.Endpoint input=ITEM.inventorySlot(8,2+recipe.id,1);
            TaskConfiguration.Endpoint output=ITEM.inventorySlot(8,5+recipe.id,1);
            String inputId="input-"+recipe.id,outputId="output-"+recipe.id;
            nodes.add(new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,bound,1,input,null));
            nodes.add(new SerialRoute.Node(outputId,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
            for(String actual:recipe.verifiedItemAlternatives.getOrDefault(bound,Collections.emptyList())){
                String key=actual.equals(bound)?SerialRecipeConfiguration.itemKey(input,bound)
                        :SerialRecipeConfiguration.alternativeItemKey(input,bound,actual);
                capacities.put(key,SerialRecipeConfiguration.Capacity.item(64,64));
            }
            if(recipe.verifiedItemAlternatives.getOrDefault(bound,Collections.emptyList()).isEmpty()){
                capacities.put(SerialRecipeConfiguration.itemKey(input,bound),SerialRecipeConfiguration.Capacity.item(64,64));
            }
            capacities.put(SerialRecipeConfiguration.itemKey(output,recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(inputId,outputId),capacities));
        }
        return new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
    }

    private static void batchesAndMinimalSurplus(){
        ExecutionPlan plan=plan(33,1);
        SerialRoute route=route(plan);
        Map<String,Long> stock=map("iron",66L);
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,stock,map("water",33000L));
        check(result.missing.isEmpty()&&result.runs.get(0)==33,"完整原料不阻断");
        check(result.batches.get(0).runs==16,"水罐16000限制为16份");
        check(result.batches.get(0).nodes.get(0).amount==32&&result.batches.get(0).nodes.get(1).amount==16000,"投料同比缩放");
        check(SerialRecipePlan.calculate(plan,route,map("iron",34L,"product",16L),map("water",17000L)).batches.get(0).runs==16,"第二批16");
        SerialRecipePlan.Batch last=SerialRecipePlan.calculate(plan,route,map("iron",2L,"product",32L),map("water",1000L)).batches.get(0);
        check(last.runs==1&&last.nodes.get(0).amount==2&&last.nodes.get(1).amount==1000,"末批只投一份");
        ExecutionPlan four=plan(33,4);
        check(SerialRecipePlan.calculate(four,route(four),map("iron",18L),map("water",9000L)).runs.get(0)==9,"固定4产率最少9份即36件");
        check(SerialRecipePlan.calculate(plan,route,map("product",33L),Collections.emptyMap()).batches.isEmpty(),"现货足量跳过所有步骤");
    }
    private static void sharedStockAndMissing(){
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"a","A",1,1,map("common",1L),Collections.emptyMap(),Collections.singletonList(2),true);
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"b","B",1,1,map("common",1L),Collections.emptyMap(),Collections.singletonList(2),true);
        ExecutionPlan.Node common=new ExecutionPlan.Node(2,"common","common",2,1,map("raw",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("diamond",Arrays.asList(a,b,common),Arrays.asList(0,1));
        List<SerialRoute.Node> nodes=new ArrayList<>();List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Node recipe:Arrays.asList(a,b,common)){
            String in="in"+recipe.id,out="out"+recipe.id;
            String identity=recipe.inputsPerRun.keySet().iterator().next();
            nodes.add(new SerialRoute.Node(in,SerialRoute.Kind.ITEM_INPUT,identity,1,ITEM,null));
            nodes.add(new SerialRoute.Node(out,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,ITEM.inventorySlot(8,3,1),null));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(ITEM,identity),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(ITEM.inventorySlot(8,3,1),recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(in,out),caps));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("common",1L,"raw",1L),Collections.emptyMap());
        check(result.runs.get(2)==1&&result.runs.get(0)==1&&result.runs.get(1)==1,"共享现货只抵扣一次");
        result=SerialRecipePlan.calculate(plan,route,map("A",1L,"B",1L),Collections.emptyMap());
        check(result.runs.isEmpty()&&result.missing.isEmpty(),"祖先现货覆盖时不展开子树");
        ExecutionPlan blocked=plan.withUnavailableRecipes(Collections.singletonMap(2,"原料槽无法解析"));
        SerialRoute configured=route;
        result=SerialRecipePlan.calculate(blocked,configured,map("common",2L),Collections.emptyMap());
        check(result.missing.isEmpty()&&result.runs.size()==2&&!result.runs.containsKey(2),"两份现货足量跳过未解析上游");
        reject(()->SerialRecipePlan.calculate(blocked,configured,map("common",1L,"raw",99L),Collections.emptyMap()),
                "节点 2：原料槽无法解析","共享库存只抵一次，另一份不得用未解析上游制造");
        route=route.withRecipes(new SerialRecipeConfiguration(groups.subList(0,2)));
        result=SerialRecipePlan.calculate(blocked,route,map("common",1L,"raw",99L),Collections.emptyMap());
        check(result.missing.size()==1&&result.missing.get(0).identity.equals("common")&&result.missing.get(0).amount==1,"未配中间产物只报真实缺口，不自动制作");
    }
    private static void unavailableRecipeNeedsActualProduction(){
        ExecutionPlan plan=plan(3,1).withUnavailableRecipes(Collections.singletonMap(0,"产率无法确认"));
        SerialRoute route=route(plan);
        List<SerialRoute.Node> projected=new ArrayList<>(route.nodes);
        projected.set(0,new SerialRoute.Node("iron",SerialRoute.Kind.ITEM_INPUT,"iron",0,ITEM,null));
        SerialRoute zero=route.withNodes(projected);
        check(!zero.configurationProblem().isEmpty()&&zero.configurationProblem(plan).isEmpty()
                &&!zero.configurationProblem(plan(3,1)).isEmpty(),"仅未解析的分组可把零量检查推迟到盘点后");
        reject(()->plan.requireSerialOutputCompatibility(null,new SerialRoute("world",PLAYER,0,route.nodes)),
                "分组","未分组路线不可跳过实际需求计算");
        reject(()->SerialRecipePlan.calculate(plan,route,map("product",2L,"iron",2L),map("water",1000L)),
                "节点 0：产率无法确认","差一件时给出实际阻断节点和原因");
        reject(()->SerialRecipePlan.batch(plan,route,0,1),"节点 0：产率无法确认","直接批次不能绕开未解析标记");
        check(SerialRecipePlan.previewRuns(plan).isEmpty(),"未解析产率不能生成预计份数");
        SerialRecipeConfiguration.Group old=route.recipes.group(0);
        SerialRecipeConfiguration.Group changed=new SerialRecipeConfiguration.Group(0,old.recipeKey,
                old.nodeIds,old.capacities,map("product",4L),Collections.emptyMap());
        SerialRoute mismatched=route.withRecipes(route.recipes.withGroup(changed));
        check(SerialRecipePlan.calculate(plan,mismatched,map("product",3L),Collections.emptyMap()).runs.isEmpty(),
                "未解析节点不以旧产率阻断足量现货");
        reject(()->SerialRecipePlan.calculate(plan(3,1),mismatched,map("product",3L),Collections.emptyMap()),
                "产率不符","已解析节点不能跳过保存产率核对");
        SerialRecipeConfiguration.Group other=new SerialRecipeConfiguration.Group(0,"different",old.nodeIds,old.capacities);
        reject(()->SerialRecipePlan.calculate(plan,route.withRecipes(route.recipes.withGroup(other)),map("product",3L),Collections.emptyMap()),
                "配方分组","即使现货足量，树外配方仍不可沿用");
        SerialRecipeConfiguration.Group wrongOutput=new SerialRecipeConfiguration.Group(0,old.recipeKey,
                old.nodeIds,old.capacities,map("foreign",1L),Collections.emptyMap());
        reject(()->SerialRecipePlan.calculate(plan,route.withRecipes(route.recipes.withGroup(wrongOutput)),
                map("product",3L),Collections.emptyMap()),"主产物","不能跳过保存产物身份检查");
    }
    private static void oldFilesRemainUnchanged()throws Exception {
        Path directory=Files.createTempDirectory(Paths.get("build"),"recipe-store-");ExecutionPlan plan=plan(33,1);
        SerialRoute old=new SerialRoute("world",PLAYER,0,route(plan).nodes);
        Path oldFile=SerialRouteStore.write(directory,plan,old);byte[] bytes=Files.readAllBytes(oldFile);
        Path next=SerialRouteStore.write(directory,plan,route(plan));
        check(!next.equals(oldFile)&&Arrays.equals(bytes,Files.readAllBytes(oldFile)),"新配置另存旧路线字节不变");
        SerialRoute restored=SerialRouteStore.read(directory,plan(5,1),"world",PLAYER,0);
        check(restored.recipes!=null&&restored.recipes.group(0).capacities.size()==3,"数量变化仍恢复配方和容量");
    }
    private static void capacityAliases(){
        ExecutionPlan plan=plan(33,1);SerialRoute route=route(plan);
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        nodes.set(0,new SerialRoute.Node("iron",SerialRoute.Kind.ITEM_INPUT,"iron",1,ITEM,null));
        nodes.add(1,new SerialRoute.Node("iron2",SerialRoute.Kind.ITEM_INPUT,"iron",1,ITEM.inventorySlot(8,2,2),null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>(route.recipes.group(0).capacities);
        caps.put(SerialRecipeConfiguration.itemKey(ITEM,"iron"),SerialRecipeConfiguration.Capacity.item(16,16));
        caps.put(SerialRecipeConfiguration.itemKey(ITEM.inventorySlot(8,2,2),"iron"),SerialRecipeConfiguration.Capacity.item(16,16));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"recipe",Arrays.asList("iron","iron2","water","out"),caps);
        route=route.withNodes(nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        check(SerialRecipePlan.calculate(plan,route,map("iron",66L),map("water",33000L)).batches.get(0).runs==8,"同物理槽不同面合计容量而非重复用满");
    }
    private static void capacityDrivenDistribution(){
        ExecutionPlan plan=plan(33,1);SerialRoute route=route(plan);List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        TaskConfiguration.Endpoint extra=ITEM.inventorySlot(8,4,1);
        nodes.set(0,new SerialRoute.Node("iron",SerialRoute.Kind.ITEM_INPUT,"iron",100,ITEM,null));
        nodes.add(1,new SerialRoute.Node("iron2",SerialRoute.Kind.ITEM_INPUT,"iron",1,extra,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>(route.recipes.group(0).capacities);
        caps.put(SerialRecipeConfiguration.itemKey(ITEM,"iron"),SerialRecipeConfiguration.Capacity.item(1,1));
        caps.put(SerialRecipeConfiguration.itemKey(extra,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
        route=route.withNodes(nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"recipe",
                Arrays.asList("iron","iron2","water","out"),caps))));
        SerialRecipePlan.Batch batch=SerialRecipePlan.calculate(plan,route,map("iron",66L),map("water",33000L)).batches.get(0);
        check(batch.runs==16,"不同槽限按容量而非平均分配限制批数");
        long total=0;for(SerialRoute.Node node:batch.nodes){if(node.kind==SerialRoute.Kind.ITEM_INPUT){total+=node.amount;check(node.item.slot!=2||node.amount==1,"小容量槽只分配1件");}}
        check(total==32,"忽略旧手填100，实际只投NEI 2乘16");
    }
    private static void frozenCandidateNeedsItsOwnCapacity(){
        ExecutionPlan.Node recipe=machineAlternativeRecipe(1,Collections.emptyList());
        ExecutionPlan plan=ExecutionPlan.compile("slot-cap",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute base=machineAlternativeRoute(plan,1);
        SerialRecipeConfiguration.SlotCandidates slot=new SerialRecipeConfiguration.SlotCandidates(0,"input",true,false,ITEM,null,
                Arrays.asList(new SerialRecipeConfiguration.Candidate(false,"iron",2,"NEI",true),
                        new SerialRecipeConfiguration.Candidate(false,"preferred",2,"NEI",true),
                        new SerialRecipeConfiguration.Candidate(false,"secondary",2,"NEI",true)));
        SerialRoute route=base.withRecipes(base.recipes.withSlotCandidates(Collections.singletonList(slot)));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("preferred",2L,"secondary",2L),Collections.emptyMap());
        check(result.slotInputAllocations.get(0).get(0).runs("input","secondary")==1,
                "逐槽现货分配不能冻结容量不足一份的候选");
        SerialRecipePlan.Result shortfall=SerialRecipePlan.calculate(plan,route,map("iron",1L),Collections.emptyMap());
        check(shortfall.missing.size()==1&&shortfall.missing.get(0).amount==1&&shortfall.missing.get(0).required==2,
                "逐槽缺料扣除当前同身份现货，不把半份原料当作整份短缺");
        SerialRecipeConfiguration.SlotCandidates stale=new SerialRecipeConfiguration.SlotCandidates(0,"input",true,false,ITEM,null,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"secondary",1,"NEI",true)));
        SerialRoute staleRoute=base.withRecipes(base.recipes.withSlotCandidates(Collections.singletonList(stale)));
        reject(()->SerialRecipePlan.batchWithSlotInputs(plan,staleRoute,0,1,0,Collections.singletonMap("input","secondary")),
                "原生","旧的逐槽数量不能覆盖当前 NEI 已证明的两件需求");
    }

    private static void splitInputUsesActualCandidateCapacities(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"split","product",2,1,map("iron",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.singletonMap("iron",Arrays.asList("iron","alloy")),
                Collections.singletonMap("iron",map("alloy",3L)));
        ExecutionPlan plan=ExecutionPlan.compile("split",Collections.singletonList(recipe),Collections.singletonList(0));
        TaskConfiguration.Endpoint second=ITEM.inventorySlot(8,4,1),output=ITEM.inventorySlot(8,3,1);
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("metal",SerialRoute.Kind.ITEM_INPUT,"iron",100,ITEM,null),
                new SerialRoute.Node("metal~slot1",SerialRoute.Kind.ITEM_INPUT,"iron",222,second,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(ITEM,"iron"),SerialRecipeConfiguration.Capacity.item(1,1));
        caps.put(SerialRecipeConfiguration.itemKey(second,"iron"),SerialRecipeConfiguration.Capacity.item(1,1));
        caps.put(SerialRecipeConfiguration.alternativeItemKey(ITEM,"iron","alloy"),SerialRecipeConfiguration.Capacity.item(1,1));
        caps.put(SerialRecipeConfiguration.alternativeItemKey(second,"iron","alloy"),SerialRecipeConfiguration.Capacity.item(5,5));
        caps.put(SerialRecipeConfiguration.itemKey(output,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"split",Arrays.asList("metal","metal~slot1","out"),caps);
        SerialRoute route=SerialRecipeConfiguration.normalize(plan,new SerialRoute("world",PLAYER,0,nodes)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group))));
        check(route.nodes.get(0).amount==1&&route.nodes.get(1).amount==0&&route.configurationProblem(plan).isEmpty(),
                "允许单份一件配置多个可用槽，预览清除手填数，备用槽无需假造投入");
        check(!new SerialRoute("world",PLAYER,0,route.nodes).configurationProblem().isEmpty(),"独立旧路线仍不允许派发零件输入");
        SerialRecipePlan.Batch primary=SerialRecipePlan.calculate(plan,route,map("iron",2L,"alloy",6L),Collections.emptyMap()).batches.get(0);
        check(primary.runs==2&&primary.nodes.get(0).amount==1&&primary.nodes.get(1).amount==1
                &&primary.nodes.get(1).identity.equals("iron"),"两份可用备用槽，主选有货不消耗备用身份");
        SerialRecipePlan.Batch alternate=SerialRecipePlan.calculate(plan,route,map("alloy",6L),Collections.emptyMap()).batches.get(0);
        check(alternate.runs==2&&alternate.nodes.get(0).amount==1&&alternate.nodes.get(1).amount==5
                &&alternate.machineItemUse.get("iron").equals(map("alloy",6L)),"异量备选按真实容量分成1+5，不固定均分或重复整份");
        ExecutionPlan.Node chosen=new ExecutionPlan.Node(0,"split","product",2,1,map("iron",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.singletonMap("iron",Arrays.asList("alloy","iron")),
                Collections.singletonMap("iron",map("alloy",3L)));
        ExecutionPlan preferred=ExecutionPlan.compile("preferred",Collections.singletonList(chosen),Collections.singletonList(0));
        SerialRecipePlan.Batch first=SerialRecipePlan.calculate(preferred,route,map("iron",2L,"alloy",6L),Collections.emptyMap()).batches.get(0);
        check(first.machineItemUse.get("iron").equals(map("alloy",6L)),"原生首选即使用量更多也优先，不按单位消耗打乱优先级");
    }

    private static void fluidAlternativeUsesOnlyApprovedPorts(){
        ExecutionPlan.Node recipe=fluidConsumer(2,Collections.emptyList(),Collections.singletonMap("water",map("distilled",337L)));
        ExecutionPlan plan=ExecutionPlan.compile("split-fluid",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute base=route(plan);
        GenericFluidPort.Address other=new GenericFluidPort.Address("world",0,2,4,0,3);
        List<SerialRoute.Node> nodes=new ArrayList<>(base.nodes);
        nodes.add(2,new SerialRoute.Node("second",SerialRoute.Kind.FLUID_INPUT,"water",888,null,other));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>(base.recipes.group(0).capacities);
        caps.put(SerialRecipeConfiguration.alternativeFluidKey(other,"water","distilled"),SerialRecipeConfiguration.Capacity.fluid(674));
        SerialRecipeConfiguration.Group group=base.recipes.group(0).withCapacities(caps).withNodes(Arrays.asList("iron","water","second","out"));
        SerialRoute route=base.withNodes(nodes).withRecipes(base.recipes.withGroup(group));
        SerialRecipePlan.Batch batch=SerialRecipePlan.calculate(plan,route,map("iron",4L),map("distilled",674L)).batches.get(0);
        check(batch.runs==2&&batch.nodes.size()==3&&batch.nodes.get(1).fluid==other&&batch.nodes.get(1).amount==674
                        &&batch.nodes.get(1).identity.equals("distilled"),"只对已认证的流体入口分配两份337 mB");
        caps.remove(SerialRecipeConfiguration.fluidKey(WATER,"water"));
        SerialRoute onlyAlternate=route.withRecipes(route.recipes.withGroup(group.withCapacities(caps)));
        SerialRecipePlan.Batch replacement=SerialRecipePlan.calculate(plan,onlyAlternate,map("iron",4L),map("distilled",674L)).batches.get(0);
        check(replacement.nodes.get(1).fluid==other&&replacement.nodes.get(1).amount==674,"主选无可用口时仍可使用单独核准的备选入口");
        SerialRecipePlan.Result shortfall=SerialRecipePlan.calculate(plan,onlyAlternate,map("iron",4L),map("distilled",600L));
        check(shortfall.missing.size()==1&&shortfall.missing.get(0).identity.equals("distilled")
                &&shortfall.missing.get(0).amount==74,"仅备选口可用时按其原生量扣除不足一份的零头");
        caps.remove(SerialRecipeConfiguration.alternativeFluidKey(other,"water","distilled"));
        caps.put(SerialRecipeConfiguration.fluidKey(WATER,"water"),SerialRecipeConfiguration.Capacity.fluid(2000));
        SerialRoute onlyPrimary=route.withRecipes(route.recipes.withGroup(group.withCapacities(caps)));
        SerialRecipePlan.Batch selected=SerialRecipePlan.calculate(plan,onlyPrimary,map("iron",4L),map("water",2000L)).batches.get(0);
        check(selected.nodes.size()==3&&selected.nodes.get(1).fluid==WATER&&selected.nodes.get(1).amount==2000,
                "备用口无容量证据不应阻断其它位置已获认证的主选输入");
        List<SerialRecipeConfiguration.SlotCandidates> duplicate=new ArrayList<>();
        for(SerialRoute.Node input:nodes){
            if(input.kind!=SerialRoute.Kind.FLUID_INPUT){continue;}
            duplicate.add(new SerialRecipeConfiguration.SlotCandidates(0,input.id,true,true,null,input.fluid,
                    Collections.singletonList(new SerialRecipeConfiguration.Candidate(true,"water",1000,"NEI",true))));
        }
        SerialRoute unsafe=onlyPrimary.withRecipes(onlyPrimary.recipes.withSlotCandidates(duplicate));
        reject(()->SerialRecipePlan.calculate(plan,unsafe,map("iron",4L),map("water",4000L)),"重复",
                "残留显式逐槽候选不能对两个口各投一整份");
    }
    private static ExecutionPlan.Node withOutputs(ExecutionPlan.Node recipe,Map<String,Long> items,Map<String,Long> fluids){
        return new ExecutionPlan.Node(recipe.id,recipe.recipeKey,recipe.output,recipe.target,recipe.outputPerRun,recipe.inputsPerRun,
                recipe.returnsPerRun,recipe.fluidInputsMbPerRun,recipe.dependencies,true,recipe.outputKind,items.size()+fluids.size()>1,
                recipe.catalysts,recipe.maximumOutputPerRun,recipe.verifiedChanceOutput,recipe.verifiedItemAlternatives,
                recipe.verifiedAlternativeAmounts,recipe.verifiedOutputAlternatives,recipe.verifiedCatalystAlternatives,
                recipe.verifiedFluidAlternatives,recipe.verifiedFluidAlternativeAmounts,items,fluids);
    }
    private static void verifySavedOutputAuthority(ExecutionPlan.Node producer,ExecutionPlan.Node consumer,SerialRoute route){
        ExecutionPlan.Node onlyMain=withOutputs(producer,map("product",1L),Collections.emptyMap());
        ExecutionPlan current=ExecutionPlan.compile("single-output",Arrays.asList(onlyMain,consumer),Arrays.asList(1,0));
        reject(()->SerialRecipePlan.calculate(current,route,map("iron",2L),map("water",1000L)),
                "输出向量","历史同槽第二候选不能变成当前独立副产物并抵扣下游缺料");
        reject(()->SerialRecipePlan.batch(current,route,0,1),"非 NEI 收货","直接分批也不能收取历史第二候选");
        ExecutionPlan unavailable=current.withUnavailableRecipes(Collections.singletonMap(0,"当前材料未知"));
        SerialRecipePlan.Result skipped=SerialRecipePlan.calculate(unavailable,route,map("product",1L),Collections.emptyMap());
        check(skipped.runs.get(0)==null&&skipped.missing.size()==1&&skipped.missing.get(0).identity.equals("byproduct"),
                "未解析配方有精确现货时跳过，旧向量不赋予副产物额度");
        ExecutionPlan.Node complete=withOutputs(producer,map("product",1L,"byproduct",1L),Collections.emptyMap());
        ExecutionPlan legal=ExecutionPlan.compile("multi-output",Arrays.asList(complete,consumer),Arrays.asList(1,0));
        check(SerialRecipePlan.calculate(legal,route,map("iron",2L),map("water",1000L)).missing.isEmpty(),
                "完整向量中的真实副产物仍能供给下游");
        ExecutionPlan.Node changed=withOutputs(producer,map("product",1L,"byproduct",2L),Collections.emptyMap());
        ExecutionPlan changedPlan=ExecutionPlan.compile("yield",Arrays.asList(changed,consumer),Arrays.asList(1,0));
        reject(()->SerialRecipePlan.calculate(changedPlan,route,map("iron",2L),map("water",1000L)),
                "输出向量","副产物单次量变化也要拒绝旧向量");
        ExecutionPlan.Node fluid=withOutputs(producer,map("product",1L),map("byproduct",1L));
        ExecutionPlan fluidPlan=ExecutionPlan.compile("fluid",Arrays.asList(fluid,consumer),Arrays.asList(1,0));
        reject(()->SerialRecipePlan.calculate(fluidPlan,route,map("iron",2L),map("water",1000L)),
                "输出向量","同名流体不能沿用物品副产物授权");
    }
    private static void missingRequiredAndByproducts(){
        SerialRecipePlan.Result missing=SerialRecipePlan.calculate(plan(33,1),route(plan(33,1)),map("iron",65L),map("water",33000L));
        check(missing.missing.size()==1&&missing.missing.get(0).amount==1&&missing.missing.get(0).required==66,"补料缺量与总需分开，已有65不重复扣减");
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"recipe","product",1,1,map("iron",2L),Collections.emptyMap(),map("water",1000L),Collections.emptyList(),true);
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"B","B",1,1,map("byproduct",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("byproducts",Arrays.asList(a,b),Arrays.asList(1,0));
        SerialRoute base=route(plan(1,1));List<SerialRoute.Node> nodes=new ArrayList<>(base.nodes);
        TaskConfiguration.Endpoint extra=ITEM.inventorySlot(8,4,1);
        nodes.add(new SerialRoute.Node("by",SerialRoute.Kind.ITEM_OUTPUT,"byproduct",1,extra,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>(base.recipes.group(0).capacities);
        caps.put(SerialRecipeConfiguration.itemKey(extra,"byproduct"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group first=new SerialRecipeConfiguration.Group(0,"recipe",Arrays.asList("iron","water","out","by"),caps,
                map("product",1L,"byproduct",1L),Collections.emptyMap());
        nodes.add(new SerialRoute.Node("b-in",SerialRoute.Kind.ITEM_INPUT,"byproduct",1,ITEM,null));
        nodes.add(new SerialRoute.Node("b-out",SerialRoute.Kind.ITEM_OUTPUT,"B",1,extra,null));
        Map<String,SerialRecipeConfiguration.Capacity> bCaps=new LinkedHashMap<>();
        bCaps.put(SerialRecipeConfiguration.itemKey(ITEM,"byproduct"),SerialRecipeConfiguration.Capacity.item(64,64));
        bCaps.put(SerialRecipeConfiguration.itemKey(extra,"B"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group second=new SerialRecipeConfiguration.Group(1,"B",Arrays.asList("b-in","b-out"),bCaps);
        SerialRoute route=base.withNodes(nodes).withRecipes(new SerialRecipeConfiguration(Arrays.asList(first,second)));
        verifySavedOutputAuthority(a,b,route);
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("iron",2L),map("water",1000L));
        check(result.missing.isEmpty(),"后遍历的已配置收货副产物覆盖前分支假缺料");
        check(result.batches.get(0).recipeNodeId==0,"副产物提供配方排在消耗配方之前");
        ExecutionPlan blocked=plan.withUnavailableRecipes(Collections.singletonMap(0,"产物无法确认"));
        SerialRecipePlan.Result skipped=SerialRecipePlan.calculate(blocked,route,map("product",1L),Collections.emptyMap());
        check(skipped.batches.isEmpty()&&skipped.missing.size()==1&&skipped.missing.get(0).identity.equals("byproduct")
                &&!skipped.runs.containsKey(0),"未运行的未解析配方不得供应副产物");
        ExecutionPlan stockOnly=ExecutionPlan.compile("stock-only-byproduct",Arrays.asList(a,b),Arrays.asList(0,1),
                Collections.singletonMap(2,"byproduct"));
        SerialRecipePlan.Result absentStock=SerialRecipePlan.calculate(stockOnly,route,map("iron",2L),map("water",1000L));
        check(absentStock.missing.size()==1&&absentStock.missing.get(0).identity.equals("byproduct")
                        &&absentStock.missing.get(0).amount==1&&absentStock.batches.isEmpty(),
                "概率零产量中间原料只用现场现货；其它分支预计收货不能消除预检缺口");
        SerialRecipePlan.Result presentStock=SerialRecipePlan.calculate(stockOnly,route,map("iron",2L,"byproduct",1L),map("water",1000L));
        check(presentStock.missing.isEmpty()&&presentStock.runs.size()==2,"真实现货足量可正常规划其余确定配方");
        route=route.withRecipes(new SerialRecipeConfiguration(Arrays.asList(first.withNodes(Arrays.asList("iron","water","out")),second)));
        result=SerialRecipePlan.calculate(plan,route,map("iron",2L),map("water",1000L));
        check(result.missing.size()==1&&result.missing.get(0).identity.equals("byproduct"),"未绑定收货的副产物不能当现场可用");
    }
    private static void distinctRecipesStaySeparate(){
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"one","same",1,1,map("iron",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"two","same",1,1,map("gold",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("same",Arrays.asList(a,b),Arrays.asList(0,1));
        List<SerialRoute.Node> nodes=new ArrayList<>();List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Node recipe:Arrays.asList(a,b)){
            String in="in"+recipe.id,out="out"+recipe.id,material=recipe.inputsPerRun.keySet().iterator().next();
            nodes.add(new SerialRoute.Node(in,SerialRoute.Kind.ITEM_INPUT,material,1,ITEM,null));
            nodes.add(new SerialRoute.Node(out,SerialRoute.Kind.ITEM_OUTPUT,"same",1,ITEM.inventorySlot(8,3,1),null));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();caps.put(SerialRecipeConfiguration.itemKey(ITEM,material),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(ITEM.inventorySlot(8,3,1),"same"),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(in,out),caps));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("iron",1L,"gold",1L),Collections.emptyMap());
        check(result.batches.size()==2&&result.batches.get(0).recipeNodeId!=result.batches.get(1).recipeNodeId,"同物不同配方保持两个绑定");
        check(SerialRecipePlan.calculate(plan,route,map("same",1L,"gold",1L),Collections.emptyMap()).runs.size()==1,"同身份现货只有1件只能抵一个根目标");
        for(int id=0;id<2;id++){
            ExecutionPlan blocked=plan.withUnavailableRecipes(Collections.singletonMap(id,"投入量未知"));
            SerialRecipePlan.Result shared=SerialRecipePlan.calculate(blocked,route,
                    map("same",1L,"iron",1L,"gold",1L),Collections.emptyMap());
            check(shared.missing.isEmpty()&&shared.runs.equals(Collections.singletonMap(1-id,1L)),
                    "同物不同配方优先将唯一现货留给未解析分支，不受根顺序影响");
        }
    }
    private static void draftsAndCapacityFailures(){
        ExecutionPlan plan=plan(33,1);SerialRoute complete=route(plan);
        SerialRoute draft=complete.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"recipe",
                Collections.singletonList("iron"),Collections.emptyMap()))));
        check(SerialRecipeConfiguration.normalize(plan,draft).nodes.get(0).amount==2,"未完成配置可推导已有节点每份量");
        SerialRoute noCapacity=complete.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(complete.recipes.group(0).withCapacities(Collections.emptyMap()))));
        reject(()->SerialRecipePlan.calculate(plan,noCapacity,map("iron",66L),map("water",33000L)),"缺少已核实容量","执行拒未经容量认证配置");
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>(complete.recipes.group(0).capacities);
        caps.put(SerialRecipeConfiguration.fluidKey(WATER,"water"),SerialRecipeConfiguration.Capacity.fluid(999));
        SerialRoute small=complete.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(complete.recipes.group(0).withCapacities(caps))));
        reject(()->SerialRecipePlan.calculate(plan,small,map("iron",66L),map("water",33000L)),"不足一份","真实容量不到完整配方时停止");
    }
    private static void sharedOutputCapacity(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"free","main",1000,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("shared-output",Collections.singletonList(recipe),Collections.singletonList(0));
        List<TaskConfiguration.Endpoint> slots=new ArrayList<>();Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        List<SerialRoute.Resource> resources=Arrays.asList(new SerialRoute.Resource(false,"main",1),new SerialRoute.Resource(false,"by1",1),new SerialRoute.Resource(false,"by2",1));
        for(int i=0;i<32;i++){TaskConfiguration.Endpoint endpoint=ITEM.inventorySlot(64,i,1);slots.add(endpoint);
            for(SerialRoute.Resource resource:resources){caps.put(SerialRecipeConfiguration.itemKey(endpoint,resource.identity),SerialRecipeConfiguration.Capacity.item(64,64));}}
        SerialRoute.Node node=SerialRoute.Node.collection("collect",new SerialRoute.CollectionOutput(resources,slots,Collections.emptyList()));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"free",Collections.singletonList("collect"),caps,
                map("main",1L,"by1",1L,"by2",1L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(node)).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRecipePlan.Batch batch=SerialRecipePlan.calculate(plan,route,Collections.emptyMap(),Collections.emptyMap()).batches.get(0);
        check(batch.runs==640,"32个64容量槽容纳3种身份，最大完整批640而非682或2048");
        List<SerialRoute.Resource> two=resources.subList(0,2);SerialRoute.Node oneSlot=SerialRoute.Node.collection("collect",new SerialRoute.CollectionOutput(two,slots.subList(0,1),Collections.emptyList()));
        SerialRoute conflict=route.withNodes(Collections.singletonList(oneSlot));
        reject(()->SerialRecipePlan.calculate(plan,conflict,Collections.emptyMap(),Collections.emptyMap()),"不足一份","同一槽不能同时容纳两种产物身份");
    }
    private static void catalystCountsStayFixed(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"catalyst","product",33,1,map("iron",2L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,map("mold",1L));
        ExecutionPlan plan=ExecutionPlan.compile("catalyst",Collections.singletonList(recipe),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("iron",SerialRoute.Kind.ITEM_INPUT,"iron",2,ITEM,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",1,ITEM.inventorySlot(8,3,1),null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();caps.put(SerialRecipeConfiguration.itemKey(ITEM,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(ITEM.inventorySlot(8,3,1),"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0,"catalyst",Arrays.asList("setup","iron","out"),caps))));
        SerialRoute unbound=route;
        check(SerialRecipePlan.calculate(plan,route,map("product",33L),Collections.emptyMap()).runs.isEmpty(),"现货足量无需认证未用催化剂");
        reject(()->SerialRecipePlan.calculate(plan,unbound,map("iron",66L),Collections.emptyMap()),"催化剂","需要制作时在投料前拒绝未绑定催化剂");
        Map<String,TaskConfiguration.Endpoint> molds=new LinkedHashMap<>();molds.put("mold",ITEM.inventorySlot(8,5,1));
        route=route.withCatalystBindings(Collections.singletonList(new CatalystRouteBindings.Binding(0,"catalyst",molds,Collections.singletonList("iron"),"out","setup")));
        SerialRecipePlan.Batch batch=SerialRecipePlan.calculate(plan,route,map("iron",66L),Collections.emptyMap()).batches.get(0);
        check(batch.runs==32&&batch.nodes.get(0).amount==0&&route.catalystBindings.get(0).catalystSlots.size()==1,"32份加工保留独立催化剂节点与单件身份，不倍增NC");
        ExecutionPlan.Node combined=new ExecutionPlan.Node(0,"catalyst","product",1,1,map("iron",2L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,map("mold",1L),1,false,
                Collections.singletonMap("iron",Arrays.asList("iron","steel")),Collections.emptyMap(),Collections.singletonList("product"),
                Collections.singletonMap("mold",Arrays.asList("mold","other-mold")));
        ExecutionPlan dual=ExecutionPlan.compile("combined",Collections.singletonList(combined),Collections.singletonList(0));
        caps.put(SerialRecipeConfiguration.alternativeItemKey(ITEM,"iron","steel"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute certified=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0,"catalyst",Arrays.asList("setup","iron","out"),caps))));
        SerialRecipePlan.Result chosen=SerialRecipePlan.calculate(dual,certified,map("steel",2L),Collections.emptyMap());
        check(chosen.missing.isEmpty()&&"steel".equals(chosen.batches.get(0).nodes.get(1).identity),
                "同机绑定的普通输入和催化剂可同时使用各自的候选");
        check(!SerialRecipePlan.calculate(dual,route,map("steel",2L),Collections.emptyMap()).missing.isEmpty(),
                "未保存替代容量的旧配置禁止自动启用普通候选");
        SerialRoute wrongMachine=certified.withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(
                0,"catalyst",Collections.singletonMap("mold",TaskConfiguration.Endpoint.inventory("world",0,2,4,0,8,5,1)),"setup")));
        reject(()->SerialRecipePlan.calculate(dual,wrongMachine,map("steel",2L),Collections.emptyMap()),"催化剂","候选仍须使用原机器");
    }
    private static void sameParentDistinctRecipes(){
        ExecutionPlan.Node parent=new ExecutionPlan.Node(0,"parent","parent",4,1,map("same",3L),Collections.emptyMap(),Arrays.asList(1,2),true);
        ExecutionPlan.Node first=new ExecutionPlan.Node(1,"one","same",4,1,map("iron",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node second=new ExecutionPlan.Node(2,"two","same",8,1,map("gold",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("different-children",Arrays.asList(parent,first,second),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=new ArrayList<>();List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Node recipe:Arrays.asList(parent,first,second)){
            String in="in"+recipe.id,out="out"+recipe.id,material=recipe.inputsPerRun.keySet().iterator().next();
            nodes.add(new SerialRoute.Node(in,SerialRoute.Kind.ITEM_INPUT,material,1,ITEM,null));nodes.add(new SerialRoute.Node(out,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,ITEM.inventorySlot(8,3,1),null));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();caps.put(SerialRecipeConfiguration.itemKey(ITEM,material),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(ITEM.inventorySlot(8,3,1),recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(in,out),caps));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("iron",4L,"gold",8L),Collections.emptyMap());
        check(result.runs.get(1)==4&&result.runs.get(2)==8,"同父同物两配方按原子项4:8需求推导每份1:2，不择一路替代");
        result=SerialRecipePlan.calculate(plan,route,map("parent",2L,"iron",2L,"gold",4L),Collections.emptyMap());
        check(result.runs.get(1)==2&&result.runs.get(2)==4,"父现货抵扣后仍保持NEI两子方精确份额");
        result=SerialRecipePlan.calculate(plan,route,map("same",5L,"iron",0L,"gold",7L),Collections.emptyMap());
        check(!result.runs.containsKey(1)&&result.runs.get(2)==7,"同身份现货跨两条子配方只抵扣一次");
        ExecutionPlan.Node uncertain=new ExecutionPlan.Node(2,"two","same",7,1,map("gold",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan invalid=ExecutionPlan.compile("uncertain",Arrays.asList(parent,first,uncertain),Collections.singletonList(0));
        reject(()->SerialRecipePlan.calculate(invalid,route,map("iron",4L,"gold",8L),Collections.emptyMap()),"份额","不能精确推导原NEI份额时拒绝猜测");
    }
    private static void reusableVariantsAndReturns(){
        TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"craft","product",3,1,map("tool",1L,"oak",1L,"water-bucket",1L),map("bucket",1L),Collections.emptyList(),true);
        ExecutionPlan.Node other=new ExecutionPlan.Node(1,"other","other",3,1,map("bucket",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("variants",Arrays.asList(other,recipe),Arrays.asList(1,0));
        SerialRoute.Node craft=SerialRoute.Node.craft("craft",0,99,bench),craftOther=SerialRoute.Node.craft("other",1,99,bench);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(craftOther,craft)).withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                new SerialRecipeConfiguration.Group(0,"craft",Collections.singletonList("craft"),Collections.emptyMap()),
                new SerialRecipeConfiguration.Group(1,"other",Collections.singletonList("other"),Collections.emptyMap()))));
        SerialRecipePlan.StockRules rules=new SerialRecipePlan.StockRules(){
            @Override public boolean matches(int id,String required,String actual){return required.equals(actual)||id==0&&required.equals("oak")&&actual.equals("birch")
                    ||id==0&&required.equals("tool")&&actual.equals("damaged-tool");}
            @Override public boolean reusable(int id,String required,String actual){return id==0&&required.equals("tool")&&(actual.equals("tool")||actual.equals("damaged-tool"));}
        };
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("damaged-tool",1L,"birch",3L,"water-bucket",3L),Collections.emptyMap(),rules);
        check(result.missing.isEmpty()&&result.runs.get(0)==3,"一把可复用损耗工具做3次，NEI批准桦木替代橡木");
        check(result.batches.get(0).recipeNodeId==0&&result.runs.get(1)==3,"前序工作台真实返还桶供另一枝，按返还依赖排序");
        ExecutionPlan strictReturns=ExecutionPlan.compile("verified-return",Arrays.asList(other,
                withOutputs(recipe,map("product",1L),Collections.emptyMap())),Arrays.asList(1,0));
        SerialRoute returned=route.withRecipes(route.recipes.withGroup(new SerialRecipeConfiguration.Group(
                0,"craft",Collections.singletonList("craft"),Collections.emptyMap(),map("product",1L,"bucket",1L),Collections.emptyMap())));
        check(SerialRecipePlan.calculate(strictReturns,returned,map("damaged-tool",1L,"birch",3L,"water-bucket",3L),
                Collections.emptyMap(),rules).missing.isEmpty(),"主产物向量不含工作台返还时，仍按已核验的真实返还供给下游");
        result=SerialRecipePlan.calculate(plan,route,map("birch",3L,"water-bucket",3L),Collections.emptyMap(),rules);
        SerialRecipePlan.Missing tool=null;for(SerialRecipePlan.Missing missing:result.missing){if(missing.identity.equals("tool")){tool=missing;}}
        check(tool!=null&&tool.amount==1,"缺可复用工具只报一把不乘加工次数");
        SerialRecipePlan.Result strict=SerialRecipePlan.calculate(plan,route,map("damaged-tool",1L,"birch",3L,"water-bucket",3L),Collections.emptyMap());
        check(!strict.missing.isEmpty(),"未提供批准变体规则时保持精确身份，不猜候选");
    }
    private static void stockOnlyReservationIgnoresTraversalOrder(){
        for(boolean reversed:Arrays.asList(false,true)){
            ExecutionPlan.Node parent=new ExecutionPlan.Node(0,"parent","parent",1,1,map("same",2L),Collections.emptyMap(),
                    reversed?Arrays.asList(2,1):Arrays.asList(1,2),true);
            ExecutionPlan.Node produced=new ExecutionPlan.Node(1,"produce","same",1,1,map("raw",1L),Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan.Node stockOnly=new ExecutionPlan.Node(2,"stock-only","same",1,1,map("other",1L),Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("stock-only",Arrays.asList(parent,produced,stockOnly),Collections.singletonList(0));
            List<SerialRoute.Node> nodes=new ArrayList<>();List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
            for(ExecutionPlan.Node recipe:Arrays.asList(parent,produced)){
                String in="in"+recipe.id,out="out"+recipe.id,material=recipe.inputsPerRun.keySet().iterator().next();
                nodes.add(new SerialRoute.Node(in,SerialRoute.Kind.ITEM_INPUT,material,1,ITEM,null));nodes.add(new SerialRoute.Node(out,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,ITEM.inventorySlot(8,3,1),null));
                Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();caps.put(SerialRecipeConfiguration.itemKey(ITEM,material),SerialRecipeConfiguration.Capacity.item(64,64));
                caps.put(SerialRecipeConfiguration.itemKey(ITEM.inventorySlot(8,3,1),recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
                groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Arrays.asList(in,out),caps));
            }
            SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
            SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("same",1L,"raw",1L),Collections.emptyMap());
            check(result.missing.isEmpty()&&result.runs.get(1)==1&&result.runs.get(0)==1,"库存优先留仅现货分支，可制作分支补一份，遍历顺序="+reversed);
        }
    }
    private static void preciseCellCandidates(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"cells","product",1,1,map("oak",2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("cells",Collections.singletonList(recipe),Collections.singletonList(0));
        TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,1,bench)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"cells",Collections.singletonList("craft"),Collections.emptyMap()))));
        SerialRecipePlan.StockRules rules=new SerialRecipePlan.StockRules(){
            @Override public boolean matches(int id,String required,String actual){return actual.equals("oak")||actual.equals("birch");}
            @Override public boolean reusable(int id,String required,String actual){return false;}
            @Override public List<SerialRecipePlan.Ingredient> ingredients(int id){return Arrays.asList(
                    new SerialRecipePlan.Ingredient("oak",Collections.singleton("oak"),false),
                    new SerialRecipePlan.Ingredient("oak",new java.util.HashSet<>(Arrays.asList("oak","birch")),false));}
        };
        SerialRecipePlan.Result blocked=SerialRecipePlan.calculate(plan,route,map("birch",2L),Collections.emptyMap(),rules);
        check(blocked.missing.size()==1&&blocked.missing.get(0).identity.equals("oak")&&blocked.missing.get(0).amount==1,"宽格候选并集不能把两桦木塞进窄橡木格");
        check(SerialRecipePlan.calculate(plan,route,map("oak",1L,"birch",1L),Collections.emptyMap(),rules).missing.isEmpty(),"橡木一加桦木一匹配窄宽各格");
        SerialRecipePlan.StockRules swapped=new SerialRecipePlan.StockRules(){
            @Override public boolean matches(int id,String required,String actual){return rules.matches(id,required,actual);}
            @Override public boolean reusable(int id,String required,String actual){return false;}
            @Override public List<SerialRecipePlan.Ingredient> ingredients(int id){List<SerialRecipePlan.Ingredient> cells=new ArrayList<>(rules.ingredients(id));Collections.reverse(cells);return cells;}
        };
        check(SerialRecipePlan.calculate(plan,route,map("oak",1L,"birch",1L),Collections.emptyMap(),swapped).missing.isEmpty(),"宽格先遍历时网络回退仍给窄格保橡木");
    }
    private static void allocationCandidateIndexPreservesToolAliases(){
        String required="23:gregtech:gt.metatool.01:278:0:null";
        String variant="23:gregtech:gt.metatool.01:278:1:null";
        String alias=WorkbenchTransaction.toolCandidateKey(required);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"two-tool-variants","product",1,1,
                Collections.singletonMap(required,2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("tool-candidate-index",Collections.singletonList(recipe),Collections.singletonList(0));
        TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,1,bench)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,"two-tool-variants",Collections.singletonList("craft"),Collections.emptyMap()))));
        SerialRecipePlan.StockRules rules=new SerialRecipePlan.StockRules(){
            @Override public boolean matches(int id,String needed,String actual){return WorkbenchTransaction.matchesIngredient(
                    new java.util.HashSet<>(Arrays.asList(needed,alias)),actual);}
            @Override public boolean reusable(int id,String needed,String actual){return false;}
            @Override public List<SerialRecipePlan.Ingredient> ingredients(int id){return Arrays.asList(
                    new SerialRecipePlan.Ingredient(required,new java.util.HashSet<>(Arrays.asList(required,alias)),false),
                    new SerialRecipePlan.Ingredient(required,new java.util.HashSet<>(Arrays.asList(required,alias)),false));}
        };
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map(required,1L,variant,1L),Collections.emptyMap(),rules);
        check(result.missing.isEmpty()&&result.recipeItems.get(0).equals(map(required,1L,variant,1L)),
                "精确身份和同组GT工具别名分别连到每个格，候选索引不重复或漏配容量");
    }
    private static void rootDemandOverridePreservesOriginalShares(){
        ExecutionPlan.Node parent=new ExecutionPlan.Node(0,"parent","parent",4,1,map("same",3L),Collections.emptyMap(),Arrays.asList(1,2),true);
        ExecutionPlan.Node first=new ExecutionPlan.Node(1,"one","same",4,1,map("iron",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node second=new ExecutionPlan.Node(2,"two","same",8,1,map("gold",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("supply-root",Arrays.asList(parent,first,second),Collections.singletonList(0));
        TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1);
        List<SerialRoute.Node> nodes=new ArrayList<>();List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(ExecutionPlan.Node recipe:Arrays.asList(parent,first,second)){
            String id="craft"+recipe.id;nodes.add(SerialRoute.Node.craft(id,recipe.id,1,bench));groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,Collections.singletonList(id),Collections.emptyMap()));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        SerialRecipePlan.StockRules exact=new SerialRecipePlan.StockRules(){public boolean matches(int id,String required,String actual){return required.equals(actual);}public boolean reusable(int id,String required,String actual){return false;}};
        Map<Integer,Long> overrides=new LinkedHashMap<>();overrides.put(0,1L);
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("iron",1L,"gold",2L),Collections.emptyMap(),exact,overrides);
        check(result.runs.get(0)==1&&result.runs.get(1)==1&&result.runs.get(2)==2,"补料根只需1份，原NEI4份与子4:8比例仍保持每份1:2");
        check(SerialRecipeConfiguration.recipe(plan,0).target==4&&SerialRecipeConfiguration.recipe(plan,2).target==8,"补料覆盖不改原树目标");
    }
    private static void simultaneousReusableCells(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"two-tools","product",3,1,map("tool",2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("two-tools",Collections.singletonList(recipe),Collections.singletonList(0));
        TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,1,bench)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"two-tools",Collections.singletonList("craft"),Collections.emptyMap()))));
        SerialRecipePlan.StockRules rules=new SerialRecipePlan.StockRules(){
            public boolean matches(int id,String required,String actual){return required.equals(actual);}
            public boolean reusable(int id,String required,String actual){return true;}
            public List<SerialRecipePlan.Ingredient> ingredients(int id){return Arrays.asList(new SerialRecipePlan.Ingredient("tool",Collections.singleton("tool"),true),new SerialRecipePlan.Ingredient("tool",Collections.singleton("tool"),true));}
        };
        SerialRecipePlan.Result missing=SerialRecipePlan.calculate(plan,route,map("tool",1L),Collections.emptyMap(),rules);
        check(missing.missing.size()==1&&missing.missing.get(0).amount==1,"两个同时在格工具不能复用同一把填两格");
        check(SerialRecipePlan.calculate(plan,route,map("tool",2L),Collections.emptyMap(),rules).missing.isEmpty(),"两把工具够连续3次，无需6把");
    }
    private static void crossRecipeVariantAllocation(){
        for(boolean reversed:Arrays.asList(false,true)){
            ExecutionPlan.Node wide=new ExecutionPlan.Node(0,"wide","wide",1,1,map("oak",1L),Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan.Node narrow=new ExecutionPlan.Node(1,"narrow","narrow",1,1,map("oak",1L),Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("cross-variants",Arrays.asList(wide,narrow),reversed?Arrays.asList(1,0):Arrays.asList(0,1));
            TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1);
            SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(SerialRoute.Node.craft("wide",0,1,bench),SerialRoute.Node.craft("narrow",1,1,bench)))
                    .withRecipes(new SerialRecipeConfiguration(Arrays.asList(new SerialRecipeConfiguration.Group(0,"wide",Collections.singletonList("wide"),Collections.emptyMap()),
                            new SerialRecipeConfiguration.Group(1,"narrow",Collections.singletonList("narrow"),Collections.emptyMap()))));
            SerialRecipePlan.StockRules rules=new SerialRecipePlan.StockRules(){
                public boolean matches(int id,String required,String actual){return actual.equals("oak")||id==0&&actual.equals("birch");}
                public boolean reusable(int id,String required,String actual){return false;}
                public List<SerialRecipePlan.Ingredient> ingredients(int id){return Collections.singletonList(new SerialRecipePlan.Ingredient("oak",id==0?new java.util.HashSet<>(Arrays.asList("oak","birch")):Collections.singleton("oak"),false));}
            };
            SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("oak",1L,"birch",1L),Collections.emptyMap(),rules);
            check(result.missing.isEmpty()&&result.runs.size()==2,"跨配方共享变体材料可全树回退分配，根顺序="+reversed);
            check(result.recipeItems.get(0).equals(map("birch",1L))&&result.recipeItems.get(1).equals(map("oak",1L)),"实际消费额度冻结宽格桦木和窄格橡木，根顺序="+reversed);
        }
    }
    private static void stockOnlyKeepsNarrowVariant(){
        ExecutionPlan.Node wide=new ExecutionPlan.Node(0,"wide","wide",1,1,map("oak",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node stockOnly=new ExecutionPlan.Node(1,"stock-only","oak",1,1,map("raw",1L),Collections.emptyMap(),Collections.emptyList(),true);
        TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("wide",0,1,bench)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"wide",Collections.singletonList("wide"),Collections.emptyMap()))));
        SerialRecipePlan.StockRules rules=new SerialRecipePlan.StockRules(){
            public boolean matches(int id,String required,String actual){return actual.equals("oak")||id==0&&actual.equals("birch");}
            public boolean reusable(int id,String required,String actual){return false;}
            public List<SerialRecipePlan.Ingredient> ingredients(int id){return id==0?Collections.singletonList(new SerialRecipePlan.Ingredient("oak",new java.util.HashSet<>(Arrays.asList("oak","birch")),false)):Collections.emptyList();}
        };
        for(boolean reverse:Arrays.asList(false,true)){
            ExecutionPlan plan=ExecutionPlan.compile("stock-variant",Arrays.asList(wide,stockOnly),reverse?Arrays.asList(1,0):Arrays.asList(0,1));
            SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,map("oak",1L,"birch",1L),Collections.emptyMap(),rules);
            check(result.missing.isEmpty()&&result.recipeItems.get(0).equals(map("birch",1L)),"跨格回退给仅现货橡木留足，根顺序="+reverse
                    +"，缺料="+result.missing.stream().map(item->item.identity+"="+item.amount).collect(java.util.stream.Collectors.toList())
                    +"，实际投入="+result.recipeItems+"，批次="+result.batches);
        }
    }
    private static void remainingBudgetPreservesNarrowCells(){
        List<SerialRecipePlan.Ingredient> cells=Arrays.asList(new SerialRecipePlan.Ingredient("oak",Collections.singleton("oak"),false),
                new SerialRecipePlan.Ingredient("oak",new java.util.HashSet<>(Arrays.asList("oak","birch")),false));
        check(SerialRecipePlan.canAllocateIngredients(cells,map("oak",2L,"birch",2L),2),"两轮窄宽格最初预算足量");
        check(!SerialRecipePlan.canAllocateIngredients(cells,map("oak",0L,"birch",2L),1),"首轮耗橡木2后只有桦木2，拒绝使下一轮窄格无法匹配的摆法");
        check(SerialRecipePlan.canAllocateIngredients(cells,map("oak",1L,"birch",1L),1),"首轮各耗1仍保下一轮完整窄宽格");
        check(SerialRecipePlan.canAllocateIngredients(cells,Collections.emptyMap(),0),"已无剩余次数无需预留下一轮");
        List<SerialRecipePlan.Ingredient> tools=Collections.singletonList(new SerialRecipePlan.Ingredient("tool",Collections.singleton("tool"),true));
        check(SerialRecipePlan.canAllocateIngredients(tools,Collections.emptyMap(),100),"无消耗格不从消费预算要求工具，保原原生工具生命周期");
    }
    private static void reject(Runnable action,String text,String reason){boolean rejected=false;try{action.run();}catch(IllegalArgumentException expected){rejected=expected.getMessage().contains(text);}check(rejected,reason);}
    private static ExecutionPlan plan(long target,long yield){
        return ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","product",target,yield,
                map("iron",2L),Collections.emptyMap(),map("water",1000L),Collections.emptyList(),true)),Collections.singletonList(0));
    }
    private static SerialRoute route(ExecutionPlan plan){
        long yield=plan.treeSteps.get(0).node.outputPerRun;
        List<SerialRoute.Node> nodes=Arrays.asList(new SerialRoute.Node("iron",SerialRoute.Kind.ITEM_INPUT,"iron",2,ITEM,null),
                new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,"water",1000,null,WATER),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",yield,ITEM.inventorySlot(8,3,1),null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(ITEM,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.fluidKey(WATER,"water"),SerialRecipeConfiguration.Capacity.fluid(16000));
        caps.put(SerialRecipeConfiguration.itemKey(ITEM.inventorySlot(8,3,1),"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        return new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0,"recipe",Arrays.asList("iron","water","out"),caps))));
    }
    private static Map<String,Long> map(Object... values){Map<String,Long> result=new LinkedHashMap<>();for(int i=0;i<values.length;i+=2){result.put((String)values[i],(Long)values[i+1]);}return result;}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
