package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.GenericFluidPort;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 路线计划必须保留逐槽现货分配，直到批次执行能消费该计划。 */
public final class SerialRecipeSlotCandidatePlanTest {
    private static final String PLAYER = "123e4567-e89b-12d3-a456-426614174000";
    private static final TaskConfiguration.Endpoint FLEX = TaskConfiguration.Endpoint.inventory(
            "world", 0, 1, 4, 0, 8, 1, 1);
    private static final TaskConfiguration.Endpoint NARROW = TaskConfiguration.Endpoint.inventory(
            "world", 0, 1, 4, 0, 8, 2, 1);
    private static final TaskConfiguration.Endpoint OUTPUT = TaskConfiguration.Endpoint.inventory(
            "world", 0, 1, 4, 0, 8, 3, 1);
    private static int checks;

    public static void main(String[] args) {
        globalPlanningKeepsSlotAllocationAndDoesNotCreateLegacyBatch();
        sameIdentityDoesNotMergeFrozenPhysicalSlots();
        completeThirtyFiveNodeTreeRecalculatesEveryConfiguredCandidateSlot();
        differentProducerCandidatesCanSatisfySeparateSlots();
        scarceCandidateInventoryReportsTheSpecificRouteSlot();
        fluidCreditsAreNotTreatedAsObservedCandidateStock();
        sameProducerOutputIsAggregatedAcrossMissingSlots();
        candidateProducerFallsBackWhenPreferredProducerLacksInputs();
        candidateFallbackChecksNestedProducerFeasibility();
        nestedFeasibilityCompletesPartialObservedInput();
        nestedProducerUsesMultipleCandidatesForSeparateRuns();
        mixedNestedStockFallsBackForRemainingRuns();
        partialFluidStockCanFallBackForAnUnassignedRun();
        nestedProducerProbeProtectsNarrowCandidateSlot();
        sharedProducerSurplusServesSeparateConsumerGroups();
        wholeTreeReserveCannotConsumeReservedProducerCredit();
        genericOutputDemandPreservesReservedProducerCredit();
        partialStockUsesAnUpstreamCandidateForRemainingRuns();
        refusesToDispatchTheLegacyIdentityBatch();
        System.out.println("SerialRecipeSlotCandidatePlanTest: " + checks + " checks passed");
    }

    private static void globalPlanningKeepsSlotAllocationAndDoesNotCreateLegacyBatch() {
        Fixture fixture = fixture();
        SerialRecipePlan.Result result = SerialRecipePlan.calculate(fixture.plan, fixture.route,
                amounts("A", 1L, "B", 1L), Collections.emptyMap());
        SlotCandidateAllocator.Result allocation = result.slotInputAllocations.get(0).get(0);
        check(result.missing.isEmpty(), "重叠候选的全局现货分配满足两个物理槽");
        check(allocation.runs("flex", "B") == 1 && allocation.runs("narrow", "A") == 1,
                "宽槽使用 B，窄槽保留唯一 A");
        check(result.recipeItems.get(0).equals(amounts("A", 1L, "B", 1L)),
                "实际物品用量按候选身份汇总供库存顺序核算");
        check(result.batches.isEmpty(), "批次执行尚未消费槽级冻结计划时不生成旧身份批次");
    }

    private static void sameIdentityDoesNotMergeFrozenPhysicalSlots(){
        Fixture fixture=fixture();
        SerialRecipeConfiguration.Group original=fixture.route.recipes.group(0);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>(original.capacities);
        for(TaskConfiguration.Endpoint input:Arrays.asList(FLEX,NARROW)){
            capacities.put(SerialRecipeConfiguration.alternativeItemKey(input,"base","A"),SerialRecipeConfiguration.Capacity.item(64,64));
        }
        SerialRoute route=fixture.route.withRecipes(fixture.route.recipes.withGroup(original.withCapacities(capacities)));
        Map<String,String> selected=new LinkedHashMap<>();
        selected.put("flex","A");selected.put("narrow","A");
        SerialRecipePlan.Batch batch=SerialRecipePlan.batchWithSlotInputs(fixture.plan,route,0,1,0,selected);
        check(batch.nodes.size()==3&&batch.nodes.get(0).item==FLEX&&batch.nodes.get(1).item==NARROW
                &&batch.nodes.get(0).amount==1&&batch.nodes.get(1).amount==1,
                "两个独立逻辑槽冻结同一身份后依旧必须各自投料");
    }

    private static void completeThirtyFiveNodeTreeRecalculatesEveryConfiguredCandidateSlot() {
        final int size=35;
        List<ExecutionPlan.Node> recipes=new java.util.ArrayList<>();
        List<SerialRoute.Node> routeNodes=new java.util.ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new java.util.ArrayList<>();
        List<SerialRecipeConfiguration.SlotCandidates> configuredSlots=new java.util.ArrayList<>();
        Map<String,Long> stock=new LinkedHashMap<>();stock.put("shared-a",1L);
        for(int index=0;index<size;index++){
            String ingredient="representative-"+index,product="product-"+index,inputId="input-"+index,outputId="output-"+index;
            String upstream=index+1<size?"product-"+(index+1):null;
            List<Integer> children=index+1<size?Collections.singletonList(index+1):Collections.emptyList();
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(index,"fixed-recipe-"+index,product,1,1,
                    amounts(ingredient,1L),Collections.emptyMap(),Collections.emptyMap(),children,true);
            recipes.add(recipe);
            TaskConfiguration.Endpoint input=TaskConfiguration.Endpoint.inventory("world",0,1,4,0,64,index,1);
            TaskConfiguration.Endpoint output=TaskConfiguration.Endpoint.inventory("world",0,2,4,0,64,index,1);
            routeNodes.add(new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,ingredient,1,input,null));
            routeNodes.add(new SerialRoute.Node(outputId,SerialRoute.Kind.ITEM_OUTPUT,product,1,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
            capacities.put(SerialRecipeConfiguration.itemKey(input,ingredient),SerialRecipeConfiguration.Capacity.item(64,64));
            capacities.put(SerialRecipeConfiguration.alternativeItemKey(input,ingredient,upstream==null?"shared-a":upstream),SerialRecipeConfiguration.Capacity.item(64,64));
            if(upstream==null){capacities.put(SerialRecipeConfiguration.alternativeItemKey(input,ingredient,"fallback-34"),SerialRecipeConfiguration.Capacity.item(64,64));}
            capacities.put(SerialRecipeConfiguration.itemKey(output,product),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(index,recipe.recipeKey,Arrays.asList(inputId,outputId),
                    capacities,amounts(product,1L),Collections.emptyMap()));
            List<SerialRecipeConfiguration.Candidate> candidates=upstream==null
                    ?Arrays.asList(new SerialRecipeConfiguration.Candidate(false,"shared-a",1,"PLAYER",true),
                            new SerialRecipeConfiguration.Candidate(false,"fallback-34",1,"PLAYER",true))
                    :Arrays.asList(new SerialRecipeConfiguration.Candidate(false,ingredient,1,"NEI",true),
                            new SerialRecipeConfiguration.Candidate(false,upstream,1,"UPSTREAM",true));
            configuredSlots.add(new SerialRecipeConfiguration.SlotCandidates(index,inputId,true,false,input,null,candidates));
        }
        ExecutionPlan plan=ExecutionPlan.compile("fixed-35-node-slot-candidates",recipes,Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,routeNodes).withRecipes(
                new SerialRecipeConfiguration(groups,configuredSlots));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,stock,Collections.emptyMap());
        check(result.runs.size()==size&&result.runs.values().stream().allMatch(count->count==1L),
                "单根35节点依赖树的35个配方均进入固定执行计划");
        check(result.slotInputAllocations.size()==size&&configuredSlots.size()==size,
                "35节点全有独立物理输入槽候选配置");
        SlotCandidateAllocator.Result leaf=result.slotInputAllocations.get(size-1).get(0);
        check(leaf.runs("input-34","shared-a")==1&&leaf.runs("input-34","fallback-34")==0,
                "树叶按首选身份分配唯一现货");
        for(int index=0;index<size-1;index++){
            final int consumer=index,producer=index+1;
            check(result.slotInputDependencies.stream().anyMatch(dependency->dependency.recipeNodeId==consumer
                            &&dependency.producerNodeId==producer),
                    "连接树逐槽依赖相邻上游产物 index="+index);
        }
        try{
            java.nio.file.Path directory=java.nio.file.Files.createTempDirectory(java.nio.file.Paths.get("build"),"serial-route-35-tree-");
            try{
                SerialRouteStore.write(directory,plan,route);
                SerialRoute restored=SerialRouteStore.read(directory,plan,"world",PLAYER,0);
                SerialRecipePlan.Result reopened=SerialRecipePlan.calculate(plan,restored,stock,Collections.emptyMap());
                check(restored.recipes.slotCandidates.size()==size&&reopened.runs.equals(result.runs)
                                &&reopened.slotInputDependencies.size()==result.slotInputDependencies.size(),
                        "35节点连接树保存重开后全槽候选及依赖计划一致");
            }finally{
                try(java.nio.file.DirectoryStream<java.nio.file.Path> files=java.nio.file.Files.newDirectoryStream(directory)){
                    for(java.nio.file.Path file:files){java.nio.file.Files.deleteIfExists(file);}
                }
                java.nio.file.Files.deleteIfExists(directory);
            }
        }catch(java.io.IOException failure){throw new AssertionError("35节点配置往返失败",failure);}
    }

    private static void scarceCandidateInventoryReportsTheSpecificRouteSlot() {
        Fixture fixture = fixture();
        SerialRecipePlan.Result result = SerialRecipePlan.calculate(fixture.plan, fixture.route,
                amounts("A", 1L), Collections.emptyMap());
        check(result.missing.size() == 1 && "flex".equals(result.missing.get(0).routeNodeId),
                "候选不足报告缺料输入的具体路线槽");
        check(result.slotInputAllocations.get(0).get(0).runs("narrow", "A") == 1,
                "窄槽先保留 A 现货");
    }

    private static void differentProducerCandidatesCanSatisfySeparateSlots() {
        ExecutionPlan.Node consumer=new ExecutionPlan.Node(0,"two-producer-consumer","final",1,1,
                amounts("representative-a",1L,"representative-b",1L),Collections.emptyMap(),Collections.emptyMap(),
                Arrays.asList(1,2),true);
        ExecutionPlan.Node producerA=new ExecutionPlan.Node(1,"producer-a","A",1,1,
                amounts("ore-a",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node producerB=new ExecutionPlan.Node(2,"producer-b","B",1,1,
                amounts("ore-b",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("two-producer-slot-candidates",Arrays.asList(consumer,producerA,producerB),
                Collections.singletonList(0));
        TaskConfiguration.Endpoint sourceA=TaskConfiguration.Endpoint.inventory("world",0,3,4,0,8,0,1);
        TaskConfiguration.Endpoint outputA=TaskConfiguration.Endpoint.inventory("world",0,4,4,0,8,1,1);
        TaskConfiguration.Endpoint sourceB=TaskConfiguration.Endpoint.inventory("world",0,5,4,0,8,2,1);
        TaskConfiguration.Endpoint outputB=TaskConfiguration.Endpoint.inventory("world",0,6,4,0,8,3,1);
        TaskConfiguration.Endpoint inputA=TaskConfiguration.Endpoint.inventory("world",0,7,4,0,8,4,1);
        TaskConfiguration.Endpoint inputB=TaskConfiguration.Endpoint.inventory("world",0,8,4,0,8,5,1);
        TaskConfiguration.Endpoint finalOutput=TaskConfiguration.Endpoint.inventory("world",0,9,4,0,8,6,1);
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("source-a",SerialRoute.Kind.ITEM_INPUT,"ore-a",1,sourceA,null),
                new SerialRoute.Node("output-a",SerialRoute.Kind.ITEM_OUTPUT,"A",1,outputA,null),
                new SerialRoute.Node("source-b",SerialRoute.Kind.ITEM_INPUT,"ore-b",1,sourceB,null),
                new SerialRoute.Node("output-b",SerialRoute.Kind.ITEM_OUTPUT,"B",1,outputB,null),
                new SerialRoute.Node("input-a",SerialRoute.Kind.ITEM_INPUT,"representative-a",1,inputA,null),
                new SerialRoute.Node("input-b",SerialRoute.Kind.ITEM_INPUT,"representative-b",1,inputB,null),
                new SerialRoute.Node("final-output",SerialRoute.Kind.ITEM_OUTPUT,"final",1,finalOutput,null));
        Map<String,SerialRecipeConfiguration.Capacity> capA=capacities("ore-a",sourceA,"A",outputA);
        Map<String,SerialRecipeConfiguration.Capacity> capB=capacities("ore-b",sourceB,"B",outputB);
        Map<String,SerialRecipeConfiguration.Capacity> capConsumer=new LinkedHashMap<>();
        capConsumer.put(SerialRecipeConfiguration.itemKey(inputA,"representative-a"),SerialRecipeConfiguration.Capacity.item(64,64));
        capConsumer.put(SerialRecipeConfiguration.alternativeItemKey(inputA,"representative-a","A"),SerialRecipeConfiguration.Capacity.item(64,64));
        capConsumer.put(SerialRecipeConfiguration.itemKey(inputB,"representative-b"),SerialRecipeConfiguration.Capacity.item(64,64));
        capConsumer.put(SerialRecipeConfiguration.alternativeItemKey(inputB,"representative-b","B"),SerialRecipeConfiguration.Capacity.item(64,64));
        capConsumer.put(SerialRecipeConfiguration.itemKey(finalOutput,"final"),SerialRecipeConfiguration.Capacity.item(64,64));
        List<SerialRecipeConfiguration.Group> groups=Arrays.asList(
                new SerialRecipeConfiguration.Group(1,producerA.recipeKey,Arrays.asList("source-a","output-a"),capA,
                        amounts("A",1L),Collections.emptyMap()),
                new SerialRecipeConfiguration.Group(2,producerB.recipeKey,Arrays.asList("source-b","output-b"),capB,
                        amounts("B",1L),Collections.emptyMap()),
                new SerialRecipeConfiguration.Group(0,consumer.recipeKey,Arrays.asList("input-a","input-b","final-output"),capConsumer,
                        amounts("final",1L),Collections.emptyMap()));
        List<SerialRecipeConfiguration.SlotCandidates> slots=Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(0,"input-a",true,false,inputA,null,Arrays.asList(
                        new SerialRecipeConfiguration.Candidate(false,"representative-a",1,"NEI",true),
                        new SerialRecipeConfiguration.Candidate(false,"A",1,"UPSTREAM",true))),
                new SerialRecipeConfiguration.SlotCandidates(0,"input-b",true,false,inputB,null,Arrays.asList(
                        new SerialRecipeConfiguration.Candidate(false,"representative-b",1,"NEI",true),
                        new SerialRecipeConfiguration.Candidate(false,"B",1,"UPSTREAM",true))));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups,slots));
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,amounts("ore-a",1L,"ore-b",1L),Collections.emptyMap());
        check(result.missing.isEmpty()&&result.runs.size()==3&&result.runs.values().stream().allMatch(count->count==1L),
                "同一配方两个物理输入槽可由两个已配置上游分别满足");
        check(result.slotInputDependencies.size()==2&&result.slotInputDependencies.stream().anyMatch(dependency->
                        dependency.routeNodeId.equals("input-a")&&dependency.producerNodeId==1)
                        &&result.slotInputDependencies.stream().anyMatch(dependency->
                        dependency.routeNodeId.equals("input-b")&&dependency.producerNodeId==2),
                "逐槽依赖分别保留实际生产者，不合并跨槽身份");
    }

    private static void refusesToDispatchTheLegacyIdentityBatch() {
        Fixture fixture = fixture();
        expectInvalid(() -> SerialRecipePlan.batch(fixture.plan, fixture.route, 0, 1), "逐槽候选批次",
                "执行端未消费槽级计划前拒绝旧身份批次");
        ExecutionPlan unavailable=fixture.plan.withUnavailableRecipes(Collections.singletonMap(0,"投入不明"));
        expectInvalid(()->SerialRecipePlan.batchWithSlotInputs(unavailable,fixture.route,0,1,1,Collections.emptyMap()),
                "节点 0：投入不明","逐槽生成批次前拒绝未解析配方");
        List<SerialRoute.Node> moved=new java.util.ArrayList<>(fixture.route.nodes);
        moved.set(0,new SerialRoute.Node("flex",SerialRoute.Kind.ITEM_INPUT,"base",1,OUTPUT,null));
        expectInvalid(()->SerialRecipePlan.calculate(unavailable,fixture.route.withNodes(moved),
                amounts("product",1L),Collections.emptyMap()),"物理端点","有现货也须核对候选端点");
    }

    private static void fluidCreditsAreNotTreatedAsObservedCandidateStock() {
        ExecutionPlan.Node producer = new ExecutionPlan.Node(1, "fluid-producer", "water", 1, 2,
                Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap(),
                Collections.emptyList(), true, ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "fluid-consumer", "product", 1, 1,
                Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap(),
                Collections.singletonList(1), true);
        ExecutionPlan plan = ExecutionPlan.compile("fluid-credit", Arrays.asList(consumer, producer), Arrays.asList(1, 0));
        GenericFluidPort.Address producerAddress = new GenericFluidPort.Address("world", 0, 5, 4, 2, 1);
        GenericFluidPort.Address inputAddress = new GenericFluidPort.Address("world", 0, 6, 4, 2, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("producer-output", SerialRoute.Kind.FLUID_OUTPUT, "water", 1, null, producerAddress),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.FLUID_INPUT, "water", 1, null, inputAddress),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        SerialRecipeConfiguration.Group producerGroup = new SerialRecipeConfiguration.Group(1, producer.recipeKey,
                Collections.singletonList("producer-output"), Collections.emptyMap(), Collections.emptyMap(), amounts("water", 2L));
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"), capacities("product", OUTPUT), amounts("product", 1L),
                Collections.emptyMap());
        SerialRecipeConfiguration.SlotCandidates input = new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input",
                true, true, null, inputAddress,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(true, "water", 1, "PLAYER", true)));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(producerGroup, consumerGroup), Collections.singletonList(input)));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route, Collections.emptyMap(), Collections.emptyMap());
        check(result.missing.isEmpty() && result.slotInputDependencies.size() == 1,
                "流体候选由上游依赖满足，不把 credit 当作现货");
        check(result.runs.getOrDefault(1, 0L) == 1L,
                "流体依赖只消费同一 producer 的已规划 credit，不重复生产");
        check(result.slotInputAllocations.get(0).get(0).runs("consumer-input", "water") == 0,
                "上游规划 credit 不进入槽级实物库存分配");
    }

    private static void sameProducerOutputIsAggregatedAcrossMissingSlots() {
        ExecutionPlan.Node producer = new ExecutionPlan.Node(1, "producer", "B", 1, 2,
                amounts("raw", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "consumer", "product", 1, 1,
                amounts("representative", 2L), Collections.emptyMap(), Collections.singletonList(1), true);
        ExecutionPlan plan = ExecutionPlan.compile("shared-producer", Arrays.asList(consumer, producer),
                Collections.singletonList(0));
        TaskConfiguration.Endpoint producerInput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint producerOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint secondInput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 6, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("producer-input", SerialRoute.Kind.ITEM_INPUT, "raw", 1, producerInput, null),
                new SerialRoute.Node("producer-output", SerialRoute.Kind.ITEM_OUTPUT, "B", 1, producerOutput, null),
                new SerialRoute.Node("consumer-first", SerialRoute.Kind.ITEM_INPUT, "representative", 1, FLEX, null),
                new SerialRoute.Node("consumer-second", SerialRoute.Kind.ITEM_INPUT, "representative", 1, secondInput, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        Map<String,SerialRecipeConfiguration.Capacity> producerCapacities = capacities("raw", producerInput, "B", producerOutput);
        SerialRecipeConfiguration.Group producerGroup = new SerialRecipeConfiguration.Group(1, producer.recipeKey,
                Arrays.asList("producer-input", "producer-output"), producerCapacities,
                amounts("B", 2L), Collections.emptyMap());
        Map<String,SerialRecipeConfiguration.Capacity> consumerCapacities = capacities("representative", FLEX,
                "representative", secondInput);
        consumerCapacities.put(SerialRecipeConfiguration.itemKey(OUTPUT, "product"),
                SerialRecipeConfiguration.Capacity.item(64, 64));
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-first", "consumer-second", "consumer-output"), consumerCapacities,
                amounts("product", 1L), Collections.emptyMap());
        List<SerialRecipeConfiguration.SlotCandidates> slots = Arrays.asList(
                candidateSlot("consumer-first", FLEX), candidateSlot("consumer-second", secondInput));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(producerGroup, consumerGroup), slots));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route, amounts("raw", 1L), Collections.emptyMap());
        check(result.missing.isEmpty(), "同身份上游产出全局满足两个缺料槽");
        check(result.runs.getOrDefault(1, 0L) == 1L, "两个槽共用每份产两件的 producer，只计划一份");
        check(result.slotInputDependencies.size() == 2
                        && result.slotInputDependencies.stream().mapToLong(value -> value.amount).sum() == 2L,
                "依赖数量按物理输入槽分别冻结，总需求精确两件");
        check(result.recipeItems.get(1).getOrDefault("raw", 0L) == 1L,
                "共用 producer 的原料只预留一次");
        SerialRecipePlan.Result empty=SerialRecipePlan.preflight(plan,route,Collections.emptyMap(),Collections.emptyMap());
        check(empty.supplyMissing.size()==1&&"raw".equals(empty.supplyMissing.get(0).identity)
                        &&empty.supplyMissing.get(0).amount==1&&"producer-input".equals(empty.supplyMissing.get(0).routeNodeId),
                "首选 A 无生产配置时，两个槽共用 B 的一次产出，仅向原料消费槽请求一件补料");
        TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("world",0,2,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute.Node craft=SerialRoute.Node.craft("produce-on-bench",1,1,bench);
        SerialRecipeConfiguration.Group craftGroup=new SerialRecipeConfiguration.Group(1,producer.recipeKey,
                Collections.singletonList(craft.id),Collections.emptyMap());
        SerialRoute craftRoute=new SerialRoute("world",PLAYER,0,
                Arrays.asList(craft,nodes.get(2),nodes.get(3),nodes.get(4))).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(craftGroup,consumerGroup),slots));
        SerialRecipePlan.Result workbench=SerialRecipePlan.preflight(plan,craftRoute,Collections.emptyMap(),Collections.emptyMap());
        check(workbench.supplyMissing.size()==1&&"raw".equals(workbench.supplyMissing.get(0).identity)
                        &&craft.id.equals(workbench.supplyMissing.get(0).routeNodeId)&&workbench.supplyMissing.get(0).amount==1,
                "配置的工作台也只报告真正消费的原料");
        workbench=SerialRecipePlan.calculate(plan,craftRoute,amounts("raw",1L),Collections.emptyMap());
        check(workbench.missing.isEmpty()&&workbench.runs.get(1)==1L&&workbench.slotInputDependencies.size()==2,
                "工作台齐料后只制作一份，两个下游消费槽分别保留依赖");

        ExecutionPlan.Node duplicate=new ExecutionPlan.Node(2,"second-producer","B",1,1,
                amounts("raw-alt",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node ambiguous=new ExecutionPlan.Node(0,consumer.recipeKey,"product",1,1,
                amounts("representative",2L),Collections.emptyMap(),Arrays.asList(1,2),true);
        ExecutionPlan multiple=ExecutionPlan.compile("ambiguous-slot-sources",Arrays.asList(ambiguous,producer,duplicate),
                Collections.singletonList(0));
        SerialRoute.Node secondCraft=SerialRoute.Node.craft("second-bench",2,1,bench);
        SerialRecipeConfiguration.Group secondGroup=new SerialRecipeConfiguration.Group(2,duplicate.recipeKey,
                Collections.singletonList(secondCraft.id),Collections.emptyMap());
        SerialRoute multipleRoute=new SerialRoute("world",PLAYER,0,
                Arrays.asList(craft,secondCraft,nodes.get(2),nodes.get(3),nodes.get(4))).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(craftGroup,secondGroup,consumerGroup),slots));
        SerialRecipePlan.Result unresolved=SerialRecipePlan.preflight(multiple,multipleRoute,Collections.emptyMap(),Collections.emptyMap());
        check(unresolved.supplyMissing.isEmpty()&&unresolved.unverified.size()==1
                        &&unresolved.unverified.get(0).contains("来源份额"),
                "逐槽同料多来源无法还原份额时单列核实问题，不任选一个来源或报父件缺料");
    }

    private static void partialStockUsesAnUpstreamCandidateForRemainingRuns() {
        ExecutionPlan.Node producer = new ExecutionPlan.Node(1, "producer", "B", 1, 1,
                amounts("raw", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "consumer", "product", 2, 1,
                amounts("representative", 2L), Collections.emptyMap(), Collections.singletonList(1), true);
        ExecutionPlan plan = ExecutionPlan.compile("slot-identity-lock", Arrays.asList(consumer, producer),
                Collections.singletonList(0));
        TaskConfiguration.Endpoint producerInput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint producerOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 5, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("producer-input", SerialRoute.Kind.ITEM_INPUT, "raw", 1, producerInput, null),
                new SerialRoute.Node("producer-output", SerialRoute.Kind.ITEM_OUTPUT, "B", 1, producerOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "representative", 1, FLEX, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        SerialRecipeConfiguration.Group producerGroup = new SerialRecipeConfiguration.Group(1, producer.recipeKey,
                Arrays.asList("producer-input", "producer-output"), capacities("raw", producerInput, "B", producerOutput),
                amounts("B", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"), capacities("representative", FLEX, "product", OUTPUT),
                amounts("product", 1L), Collections.emptyMap());
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(producerGroup, consumerGroup),
                        Collections.singletonList(candidateSlot("consumer-input", FLEX))));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route, amounts("A", 1L, "raw", 1L), Collections.emptyMap());
        check(result.slotInputAllocations.get(0).get(0).runs("consumer-input", "A") == 1,
                "部分现货已冻结为槽的 A 身份");
        check(result.slotInputDependencies.size()==1&&"B".equals(result.slotInputDependencies.get(0).identity)
                        &&result.slotInputDependencies.get(0).amount==1L&&result.missing.isEmpty(),
                "A现货满足一批后，同一槽剩余批次可由候选B的上游满足");
        check(result.runs.getOrDefault(1, 0L) == 1L,
                "只为B候选余量启动已配置producer");
    }

    private static void candidateProducerFallsBackWhenPreferredProducerLacksInputs() {
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "consumer", "product", 1, 1,
                amounts("representative", 1L), Collections.emptyMap(), Arrays.asList(1, 2), true);
        ExecutionPlan.Node preferred = new ExecutionPlan.Node(1, "preferred", "A", 1, 1,
                amounts("raw-a", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node fallback = new ExecutionPlan.Node(2, "fallback", "B", 1, 1,
                amounts("raw-b", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("candidate-producer-fallback",
                Arrays.asList(consumer, preferred, fallback), Collections.singletonList(0));
        TaskConfiguration.Endpoint preferredInput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint preferredOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint fallbackInput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 6, 1);
        TaskConfiguration.Endpoint fallbackOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 7, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("preferred-input", SerialRoute.Kind.ITEM_INPUT, "raw-a", 1, preferredInput, null),
                new SerialRoute.Node("preferred-output", SerialRoute.Kind.ITEM_OUTPUT, "A", 1, preferredOutput, null),
                new SerialRoute.Node("fallback-input", SerialRoute.Kind.ITEM_INPUT, "raw-b", 1, fallbackInput, null),
                new SerialRoute.Node("fallback-output", SerialRoute.Kind.ITEM_OUTPUT, "B", 1, fallbackOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "representative", 1, FLEX, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        SerialRecipeConfiguration.Group preferredGroup = new SerialRecipeConfiguration.Group(1, preferred.recipeKey,
                Arrays.asList("preferred-input", "preferred-output"), capacities("raw-a", preferredInput, "A", preferredOutput),
                amounts("A", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group fallbackGroup = new SerialRecipeConfiguration.Group(2, fallback.recipeKey,
                Arrays.asList("fallback-input", "fallback-output"), capacities("raw-b", fallbackInput, "B", fallbackOutput),
                amounts("B", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"), capacities("representative", FLEX, "product", OUTPUT),
                amounts("product", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.SlotCandidates input = new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input",
                true, false, FLEX, null, Arrays.asList(candidate("A"), candidate("B")));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(preferredGroup, fallbackGroup, consumerGroup),
                        Collections.singletonList(input)));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route,
                amounts("raw-b", 1L), Collections.emptyMap());
        check(result.missing.isEmpty(), "首选上游缺料时尝试下一个可行槽候选");
        check(result.runs.getOrDefault(1, 0L) == 0L && result.runs.getOrDefault(2, 0L) == 1L,
                "缺料首选 producer 不启动，改用有现货原料的后续 producer");
        check(result.slotInputDependencies.size() == 1
                        && result.slotInputDependencies.get(0).producerNodeId == 2
                        && "B".equals(result.slotInputDependencies.get(0).identity),
                "槽依赖冻结到实际可行的后续候选 producer");
        ExecutionPlan blocked=plan.withUnavailableRecipes(Collections.singletonMap(1,"首选无法解析"));
        result=SerialRecipePlan.calculate(blocked,route,amounts("raw-a",1L,"raw-b",1L),Collections.emptyMap());
        check(result.missing.isEmpty()&&!result.runs.containsKey(1)&&result.runs.get(2)==1L,
                "未解析首选不可试算产出，有其他可行候选时继续使用");
        expectInvalid(()->SerialRecipePlan.calculate(blocked,route,amounts("raw-a",1L),Collections.emptyMap()),
                "节点 1：首选无法解析","无可行替代时报告所需的未解析节点");
    }

    private static void candidateFallbackChecksNestedProducerFeasibility() {
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "nested-consumer", "product", 1, 1,
                amounts("representative", 1L), Collections.emptyMap(), Arrays.asList(1, 2), true);
        ExecutionPlan.Node preferred = new ExecutionPlan.Node(1, "nested-preferred", "A", 1, 1,
                amounts("x-representative", 1L), Collections.emptyMap(), Collections.singletonList(3), true);
        ExecutionPlan.Node fallback = new ExecutionPlan.Node(2, "nested-fallback", "B", 1, 1,
                amounts("raw-b", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node missingUpstream = new ExecutionPlan.Node(3, "nested-missing", "X", 1, 1,
                amounts("raw-x", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("nested-candidate-feasibility",
                Arrays.asList(consumer, preferred, fallback, missingUpstream), Collections.singletonList(0));
        TaskConfiguration.Endpoint preferredInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint preferredOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint fallbackInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 6, 1);
        TaskConfiguration.Endpoint fallbackOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 7, 1);
        TaskConfiguration.Endpoint upstreamInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 0, 1);
        TaskConfiguration.Endpoint upstreamOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 2, 1);
        TaskConfiguration.Endpoint consumerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 3, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("preferred-input", SerialRoute.Kind.ITEM_INPUT, "x-representative", 1, preferredInput, null),
                new SerialRoute.Node("preferred-output", SerialRoute.Kind.ITEM_OUTPUT, "A", 1, preferredOutput, null),
                new SerialRoute.Node("fallback-input", SerialRoute.Kind.ITEM_INPUT, "raw-b", 1, fallbackInput, null),
                new SerialRoute.Node("fallback-output", SerialRoute.Kind.ITEM_OUTPUT, "B", 1, fallbackOutput, null),
                new SerialRoute.Node("upstream-input", SerialRoute.Kind.ITEM_INPUT, "raw-x", 1, upstreamInput, null),
                new SerialRoute.Node("upstream-output", SerialRoute.Kind.ITEM_OUTPUT, "X", 1, upstreamOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "representative", 1, consumerInput, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        Map<String,SerialRecipeConfiguration.Capacity> preferredLimits=capacities("x-representative",preferredInput,"A",preferredOutput);
        preferredLimits.put(SerialRecipeConfiguration.alternativeItemKey(preferredInput,"x-representative","X"),
                SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group preferredGroup = new SerialRecipeConfiguration.Group(1, preferred.recipeKey,
                Arrays.asList("preferred-input", "preferred-output"), preferredLimits,
                amounts("A", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group fallbackGroup = new SerialRecipeConfiguration.Group(2, fallback.recipeKey,
                Arrays.asList("fallback-input", "fallback-output"), capacities("raw-b", fallbackInput, "B", fallbackOutput),
                amounts("B", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group upstreamGroup = new SerialRecipeConfiguration.Group(3, missingUpstream.recipeKey,
                Arrays.asList("upstream-input", "upstream-output"), capacities("raw-x", upstreamInput, "X", upstreamOutput),
                amounts("X", 1L), Collections.emptyMap());
        Map<String,SerialRecipeConfiguration.Capacity> limits=capacities("representative",consumerInput,"product",OUTPUT);
        for(String choice:Arrays.asList("A","B")){
            limits.put(SerialRecipeConfiguration.alternativeItemKey(consumerInput,"representative",choice),
                    SerialRecipeConfiguration.Capacity.item(64,64));
        }
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"), limits,
                amounts("product", 1L), Collections.emptyMap());
        List<SerialRecipeConfiguration.SlotCandidates> slots = Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(1, "preferred-input", true, false, preferredInput, null,
                        Collections.singletonList(candidate("X"))),
                new SerialRecipeConfiguration.SlotCandidates(2, "fallback-input", true, false, fallbackInput, null,
                        Collections.singletonList(candidate("raw-b"))),
                new SerialRecipeConfiguration.SlotCandidates(3, "upstream-input", true, false, upstreamInput, null,
                        Collections.singletonList(candidate("raw-x"))),
                new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input", true, false, consumerInput, null,
                        Arrays.asList(candidate("A"), candidate("B"))));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(preferredGroup, fallbackGroup, upstreamGroup, consumerGroup), slots));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route, amounts("raw-b", 1L), Collections.emptyMap());
        check(result.missing.isEmpty(), "嵌套上游缺料时回退到后续可行候选");
        check(result.runs.getOrDefault(1, 0L) == 0L && result.runs.getOrDefault(3, 0L) == 0L
                        && result.runs.getOrDefault(2, 0L) == 1L,
                "只读试算不留下不可行首选及其嵌套上游计划");
        check(result.slotInputDependencies.size() == 1 && result.slotInputDependencies.get(0).producerNodeId == 2,
                "实际槽依赖指向有完整输入来源的 producer");
        ExecutionPlan blocked=plan.withUnavailableRecipes(Collections.singletonMap(3,"嵌套槽无法解析"));
        result=SerialRecipePlan.calculate(blocked,route,amounts("raw-x",1L,"raw-b",1L),Collections.emptyMap());
        check(result.missing.isEmpty()&&!result.runs.containsKey(3)&&result.runs.get(2)==1L,
                "嵌套试算不能用未解析配方的预计量抢占可行候选");
        expectInvalid(()->SerialRecipePlan.calculate(blocked,route,amounts("raw-x",1L),Collections.emptyMap()),
                "节点 3：嵌套槽无法解析","嵌套候选全部不可行时保留原故障");
        result=SerialRecipePlan.preflight(blocked,route,Collections.emptyMap(),Collections.emptyMap());
        check(result.unverified.containsKey(3)&&result.supplyMissing.isEmpty(),
                "未核实的生产步骤单独提示，不把中间件计入确定缺料");
        ExecutionPlan unknownBackup=plan.withUnavailableRecipes(Collections.singletonMap(2,"备用槽无法解析"));
        result=SerialRecipePlan.preflight(unknownBackup,route,Collections.emptyMap(),Collections.emptyMap());
        check(result.unverified.isEmpty()&&result.supplyMissing.size()==1&&"raw-x".equals(result.supplyMissing.get(0).identity),
                "未采用的备用来源不遮住首选来源的确定缺口 "+result.unverified);
        for(SerialRecipePlan.Result empty:Arrays.asList(
                SerialRecipePlan.preflight(plan,route,Collections.emptyMap(),Collections.emptyMap()),
                SerialRecipePlan.calculate(plan,route,Collections.emptyMap(),Collections.emptyMap()))){
            check(empty.supplyMissing.size()==1&&"raw-x".equals(empty.supplyMissing.get(0).identity)
                            &&"upstream-input".equals(empty.supplyMissing.get(0).routeNodeId)
                            &&empty.supplyMissing.get(0).amount==1&&empty.batches.isEmpty(),
                    "全部候选缺料时，预检和执行只请求首选 A 经 X 的底料，不重复列 B 分支或派发批次");
        }
        TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("world",0,2,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute.Node craft=SerialRoute.Node.craft("fallback-craft",2,1,bench);
        List<SerialRoute.Node> craftNodes=new java.util.ArrayList<>(nodes);
        craftNodes.subList(2,4).clear();craftNodes.add(craft);
        SerialRecipeConfiguration.Group craftGroup=new SerialRecipeConfiguration.Group(2,fallback.recipeKey,
                Collections.singletonList(craft.id),Collections.emptyMap());
        List<SerialRecipeConfiguration.SlotCandidates> craftSlots=new java.util.ArrayList<>(slots);
        craftSlots.remove(1);
        SerialRoute craftRoute=new SerialRoute("world",PLAYER,0,craftNodes).withRecipes(new SerialRecipeConfiguration(
                Arrays.asList(preferredGroup,craftGroup,upstreamGroup,consumerGroup),craftSlots));
        SerialRecipePlan.StockRules grid=new SerialRecipePlan.StockRules(){
            @Override public boolean reusable(int id,String required,String actual){return false;}
            @Override public boolean matches(int id,String required,String actual){
                return required.equals(actual)||id==2&&"raw-b".equals(required)&&"raw-alt".equals(actual);
            }
            @Override public List<SerialRecipePlan.Ingredient> ingredients(int id){
                return id==2?Collections.singletonList(new SerialRecipePlan.Ingredient("raw-b",
                        new java.util.HashSet<>(Arrays.asList("raw-b","raw-alt")),false)):Collections.emptyList();
            }
        };
        result=SerialRecipePlan.calculate(plan,craftRoute,amounts("raw-alt",1L),Collections.emptyMap(),grid);
        check(result.missing.isEmpty()&&result.runs.get(2)==1L&&!result.runs.containsKey(1)
                        &&result.recipeItems.get(2).get("raw-alt")==1L,
                "首选机器缺料时，用原生工作台格可接受的现货完成备用候选");
    }

    private static void nestedFeasibilityCompletesPartialObservedInput() {
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "surplus-consumer", "product", 1, 1,
                amounts("representative", 1L), Collections.emptyMap(), Arrays.asList(1, 2), true);
        ExecutionPlan.Node producerA = new ExecutionPlan.Node(1, "surplus-A", "A", 1, 1,
                amounts("x-representative", 3L), Collections.emptyMap(), Collections.singletonList(3), true);
        ExecutionPlan.Node producerB = new ExecutionPlan.Node(2, "surplus-B", "B", 1, 1,
                amounts("raw-b", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node producerX = new ExecutionPlan.Node(3, "surplus-X", "X", 1, 2,
                amounts("raw-x", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("nested-producer-partial-stock",
                Arrays.asList(consumer, producerA, producerB, producerX), Collections.singletonList(0));
        TaskConfiguration.Endpoint xInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint xOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint aInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 6, 1);
        TaskConfiguration.Endpoint aOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 7, 1);
        TaskConfiguration.Endpoint bInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 0, 1);
        TaskConfiguration.Endpoint bOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 2, 1);
        TaskConfiguration.Endpoint consumerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 3, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("x-input", SerialRoute.Kind.ITEM_INPUT, "raw-x", 1, xInput, null),
                new SerialRoute.Node("x-output", SerialRoute.Kind.ITEM_OUTPUT, "X", 2, xOutput, null),
                new SerialRoute.Node("a-input", SerialRoute.Kind.ITEM_INPUT, "x-representative", 3, aInput, null),
                new SerialRoute.Node("a-output", SerialRoute.Kind.ITEM_OUTPUT, "A", 1, aOutput, null),
                new SerialRoute.Node("b-input", SerialRoute.Kind.ITEM_INPUT, "raw-b", 1, bInput, null),
                new SerialRoute.Node("b-output", SerialRoute.Kind.ITEM_OUTPUT, "B", 1, bOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "representative", 1, consumerInput, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        SerialRecipeConfiguration.Group xGroup = new SerialRecipeConfiguration.Group(3, producerX.recipeKey,
                Arrays.asList("x-input", "x-output"), capacities("raw-x", xInput, "X", xOutput),
                amounts("X", 2L), Collections.emptyMap());
        SerialRecipeConfiguration.Group aGroup = new SerialRecipeConfiguration.Group(1, producerA.recipeKey,
                Arrays.asList("a-input", "a-output"), capacities("x-representative", aInput, "A", aOutput),
                amounts("A", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group bGroup = new SerialRecipeConfiguration.Group(2, producerB.recipeKey,
                Arrays.asList("b-input", "b-output"), capacities("raw-b", bInput, "B", bOutput),
                amounts("B", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"), capacities("representative", consumerInput, "product", OUTPUT),
                amounts("product", 1L), Collections.emptyMap());
        List<SerialRecipeConfiguration.SlotCandidates> slots = Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(3, "x-input", true, false, xInput, null,
                        Collections.singletonList(candidate("raw-x"))),
                new SerialRecipeConfiguration.SlotCandidates(1, "a-input", true, false, aInput, null,
                        Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"X",3,"PLAYER",true))),
                new SerialRecipeConfiguration.SlotCandidates(2, "b-input", true, false, bInput, null,
                        Collections.singletonList(candidate("raw-b"))),
                new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input", true, false, consumerInput, null,
                        Arrays.asList(candidate("A"), candidate("B"))));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(xGroup, aGroup, bGroup, consumerGroup), slots));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route,
                amounts("raw-x", 2L, "X", 1L), Collections.emptyMap());
        check(result.missing.isEmpty(), "同身份现货的剩余缺量由同一上游 producer 递归补足");
        check(result.runs.getOrDefault(3, 0L) == 1L && result.runs.getOrDefault(1, 0L) == 1L
                        && result.runs.getOrDefault(2, 0L) == 0L,
                "锁定 X 身份补足现货余量，不切换 B，只计划一次上游");
        check(result.slotInputDependencies.size() == 2 && result.slotInputDependencies.stream()
                        .anyMatch(value -> value.recipeNodeId == 0 && value.producerNodeId == 1),
                "嵌套 surplus 与下游槽都保持各自 producer 来源");
        ExecutionPlan creditPlan = ExecutionPlan.compile("nested-partial-producer-credit",
                Arrays.asList(consumer, producerA, producerB, producerX), Arrays.asList(3, 0));
        SerialRecipePlan.Result creditResult = SerialRecipePlan.calculate(creditPlan, route,
                amounts("raw-x", 2L), Collections.emptyMap());
        check(creditResult.missing.isEmpty(), "同源 producer credit 的部分缺量继续递归补足");
        check(creditResult.runs.getOrDefault(3, 0L) == 2L && creditResult.runs.getOrDefault(1, 0L) == 1L
                        && creditResult.runs.getOrDefault(2, 0L) == 0L,
                "只用 X 的同源余量及真实缺口，不回退 B");
    }

    private static void nestedProducerProbeProtectsNarrowCandidateSlot() {
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "overlap-consumer", "product", 1, 1,
                amounts("representative", 1L), Collections.emptyMap(), Arrays.asList(1, 2), true);
        ExecutionPlan.Node preferred = new ExecutionPlan.Node(1, "overlap-preferred", "C", 1, 1,
                amounts("wide-representative", 1L, "narrow-representative", 1L), Collections.emptyMap(),
                Collections.emptyList(), true);
        ExecutionPlan.Node fallback = new ExecutionPlan.Node(2, "overlap-fallback", "D", 1, 1,
                amounts("raw-b", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("nested-overlap-allocation",
                Arrays.asList(consumer, preferred, fallback), Collections.singletonList(0));
        TaskConfiguration.Endpoint wide = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint narrow = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint preferredOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 6, 1);
        TaskConfiguration.Endpoint fallbackInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 7, 1);
        TaskConfiguration.Endpoint fallbackOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 0, 1);
        TaskConfiguration.Endpoint consumerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 2, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("wide-input", SerialRoute.Kind.ITEM_INPUT, "wide-representative", 1, wide, null),
                new SerialRoute.Node("narrow-input", SerialRoute.Kind.ITEM_INPUT, "narrow-representative", 1, narrow, null),
                new SerialRoute.Node("preferred-output", SerialRoute.Kind.ITEM_OUTPUT, "C", 1, preferredOutput, null),
                new SerialRoute.Node("fallback-input", SerialRoute.Kind.ITEM_INPUT, "raw-b", 1, fallbackInput, null),
                new SerialRoute.Node("fallback-output", SerialRoute.Kind.ITEM_OUTPUT, "D", 1, fallbackOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "representative", 1, consumerInput, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        Map<String,SerialRecipeConfiguration.Capacity> preferredCapacities = capacities("wide-representative", wide,
                "narrow-representative", narrow);
        preferredCapacities.put(SerialRecipeConfiguration.itemKey(preferredOutput, "C"),
                SerialRecipeConfiguration.Capacity.item(64, 64));
        SerialRecipeConfiguration.Group preferredGroup = new SerialRecipeConfiguration.Group(1, preferred.recipeKey,
                Arrays.asList("wide-input", "narrow-input", "preferred-output"), preferredCapacities,
                amounts("C", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group fallbackGroup = new SerialRecipeConfiguration.Group(2, fallback.recipeKey,
                Arrays.asList("fallback-input", "fallback-output"), capacities("raw-b", fallbackInput, "D", fallbackOutput),
                amounts("D", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"), capacities("representative", consumerInput, "product", OUTPUT),
                amounts("product", 1L), Collections.emptyMap());
        List<SerialRecipeConfiguration.SlotCandidates> slots = Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(1, "wide-input", true, false, wide, null,
                        Arrays.asList(candidate("A"), candidate("B"))),
                new SerialRecipeConfiguration.SlotCandidates(1, "narrow-input", true, false, narrow, null,
                        Collections.singletonList(candidate("A"))),
                new SerialRecipeConfiguration.SlotCandidates(2, "fallback-input", true, false, fallbackInput, null,
                        Collections.singletonList(candidate("raw-b"))),
                new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input", true, false, consumerInput, null,
                        Arrays.asList(candidate("C"), candidate("D"))));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(preferredGroup, fallbackGroup, consumerGroup), slots));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route,
                amounts("A", 1L, "B", 1L), Collections.emptyMap());
        check(result.missing.isEmpty(), "嵌套 producer 复用全局槽分配，避免宽槽抢窄槽现货");
        check(result.runs.getOrDefault(1, 0L) == 1L && result.runs.getOrDefault(2, 0L) == 0L,
                "A/B 与仅 A 的嵌套槽分配后保留首选 producer 可行");
        SlotCandidateAllocator.Result allocation = result.slotInputAllocations.get(1).get(0);
        check(allocation.runs("wide-input", "B") == 1L && allocation.runs("narrow-input", "A") == 1L,
                "窄槽获得唯一 A，宽槽使用 B");
    }

    private static void nestedProducerUsesMultipleCandidatesForSeparateRuns() {
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "multi-use-consumer", "product", 1, 1,
                amounts("p-representative", 2L), Collections.emptyMap(), Collections.singletonList(1), true);
        ExecutionPlan.Node producer = new ExecutionPlan.Node(1, "multi-use-producer", "P", 1, 1,
                amounts("input-representative", 2L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("nested-multi-candidate-runs",
                Arrays.asList(consumer, producer), Collections.singletonList(0));
        TaskConfiguration.Endpoint producerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint producerOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint consumerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 6, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("producer-input", SerialRoute.Kind.ITEM_INPUT, "input-representative", 2, producerInput, null),
                new SerialRoute.Node("producer-output", SerialRoute.Kind.ITEM_OUTPUT, "P", 1, producerOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "p-representative", 2, consumerInput, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        SerialRecipeConfiguration.Group producerGroup = new SerialRecipeConfiguration.Group(1, producer.recipeKey,
                Arrays.asList("producer-input", "producer-output"),
                capacities("input-representative", producerInput, "P", producerOutput),
                amounts("P", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"),
                capacities("p-representative", consumerInput, "product", OUTPUT),
                amounts("product", 1L), Collections.emptyMap());
        List<SerialRecipeConfiguration.SlotCandidates> slots = Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(1, "producer-input", true, false, producerInput, null,
                        Arrays.asList(candidate("A"), candidate("B"))),
                new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input", true, false, consumerInput, null,
                        Collections.singletonList(new SerialRecipeConfiguration.Candidate(false, "P", 2, "PLAYER", true))));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(producerGroup, consumerGroup), slots));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route,
                amounts("A", 1L, "B", 1L), Collections.emptyMap());
        check(result.missing.isEmpty(), "同一 producer 槽的 A/B 现货可分别满足两次需求");
        check(result.runs.getOrDefault(1, 0L) == 2L,
                "候选身份分配不误拒两个完整 producer run");
        SlotCandidateAllocator.Result allocation = result.slotInputAllocations.get(1).get(0);
        check(allocation.runs("producer-input", "A") == 1L && allocation.runs("producer-input", "B") == 1L,
                "嵌套输入槽保留两种身份各自的现货分配");
    }

    private static void mixedNestedStockFallsBackForRemainingRuns() {
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "mixed-consumer", "product", 1, 1,
                amounts("p-representative", 3L), Collections.emptyMap(), Collections.singletonList(1), true);
        ExecutionPlan.Node producer = new ExecutionPlan.Node(1, "mixed-producer", "P", 1, 1,
                amounts("input-representative", 3L), Collections.emptyMap(), Arrays.asList(2, 3), true);
        ExecutionPlan.Node unavailableA = new ExecutionPlan.Node(2, "mixed-A", "A", 1, 1,
                amounts("raw-a", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node availableB = new ExecutionPlan.Node(3, "mixed-B", "B", 1, 1,
                amounts("raw-b", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("mixed-nested-candidate-fallback",
                Arrays.asList(consumer, producer, unavailableA, availableB), Collections.singletonList(0));
        TaskConfiguration.Endpoint producerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint producerOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint consumerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 6, 1);
        TaskConfiguration.Endpoint aInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 7, 1);
        TaskConfiguration.Endpoint aOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 0, 1);
        TaskConfiguration.Endpoint bInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 2, 1);
        TaskConfiguration.Endpoint bOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 3, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("producer-input", SerialRoute.Kind.ITEM_INPUT, "input-representative", 3, producerInput, null),
                new SerialRoute.Node("producer-output", SerialRoute.Kind.ITEM_OUTPUT, "P", 1, producerOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "p-representative", 3, consumerInput, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null),
                new SerialRoute.Node("a-input", SerialRoute.Kind.ITEM_INPUT, "raw-a", 1, aInput, null),
                new SerialRoute.Node("a-output", SerialRoute.Kind.ITEM_OUTPUT, "A", 1, aOutput, null),
                new SerialRoute.Node("b-input", SerialRoute.Kind.ITEM_INPUT, "raw-b", 1, bInput, null),
                new SerialRoute.Node("b-output", SerialRoute.Kind.ITEM_OUTPUT, "B", 1, bOutput, null));
        SerialRecipeConfiguration.Group producerGroup = new SerialRecipeConfiguration.Group(1, producer.recipeKey,
                Arrays.asList("producer-input", "producer-output"),
                capacities("input-representative", producerInput, "P", producerOutput),
                amounts("P", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"),
                capacities("p-representative", consumerInput, "product", OUTPUT),
                amounts("product", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group aGroup = new SerialRecipeConfiguration.Group(2, unavailableA.recipeKey,
                Arrays.asList("a-input", "a-output"), capacities("raw-a", aInput, "A", aOutput),
                amounts("A", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group bGroup = new SerialRecipeConfiguration.Group(3, availableB.recipeKey,
                Arrays.asList("b-input", "b-output"), capacities("raw-b", bInput, "B", bOutput),
                amounts("B", 1L), Collections.emptyMap());
        List<SerialRecipeConfiguration.SlotCandidates> slots = Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(1, "producer-input", true, false, producerInput, null,
                        Arrays.asList(candidate("A"), candidate("B"))),
                new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input", true, false, consumerInput, null,
                        Collections.singletonList(new SerialRecipeConfiguration.Candidate(false, "P", 3, "PLAYER", true))),
                new SerialRecipeConfiguration.SlotCandidates(2, "a-input", true, false, aInput, null,
                        Collections.singletonList(candidate("raw-a"))),
                new SerialRecipeConfiguration.SlotCandidates(3, "b-input", true, false, bInput, null,
                        Collections.singletonList(candidate("raw-b"))));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(producerGroup, consumerGroup, aGroup, bGroup), slots));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route,
                amounts("A", 1L, "B", 1L, "raw-b", 1L), Collections.emptyMap());
        check(result.missing.isEmpty(), "混合候选现货后的剩余 run 可回退到可行上游来源");
        check(result.runs.getOrDefault(1, 0L) == 3L && result.runs.getOrDefault(2, 0L) == 0L
                        && result.runs.getOrDefault(3, 0L) == 1L,
                "保留 A/B 已满足的两份，仅生产一份缺量 B");
        check(result.slotInputDependencies.size() == 2 && result.slotInputDependencies.stream().anyMatch(value ->
                        value.recipeNodeId == 1 && value.producerNodeId == 3 && "B".equals(value.identity)),
                "混合现货后的单一缺量依赖锁定到首个可行候选 producer");

        SerialRecipePlan.Result partial = SerialRecipePlan.calculate(plan, route,
                amounts("P", 1L, "A", 1L, "raw-b", 1L), Collections.emptyMap());
        check(partial.missing.isEmpty() && partial.runs.getOrDefault(1, 0L) == 2L
                        && partial.runs.getOrDefault(2, 0L) == 0L && partial.runs.getOrDefault(3, 0L) == 1L,
                "还缺两份 P 时，深层试算应允许一批用 A 现货、另一批由 B 上游补足");
        check(partial.slotInputAllocations.get(1).get(0).runs("producer-input", "A") == 1L
                        && partial.slotInputDependencies.stream().anyMatch(value -> value.recipeNodeId == 1
                        && value.producerNodeId == 3 && "B".equals(value.identity) && value.amount == 1L),
                "深层试算保留 A 已分配的一批，仅为尚未满足的一批冻结 B 依赖");
        SerialRecipePlan.Result reverse = SerialRecipePlan.calculate(plan, route,
                amounts("P", 1L, "B", 1L, "raw-a", 1L), Collections.emptyMap());
        check(reverse.missing.isEmpty() && reverse.runs.getOrDefault(2, 0L) == 1L
                        && reverse.runs.getOrDefault(3, 0L) == 0L,
                "现货只有候选 B 时仍可由排在前面的候选 A 补足另一批");
        SerialRecipePlan.Result shortfall = SerialRecipePlan.calculate(plan, route,
                amounts("P", 1L, "A", 1L), Collections.emptyMap());
        check(shortfall.supplyMissing.size()==1&&"raw-a".equals(shortfall.supplyMissing.get(0).identity)
                        &&shortfall.supplyMissing.get(0).amount==1&&"a-input".equals(shortfall.supplyMissing.get(0).routeNodeId),
                "逐级抵扣 P 和 A 各一件，只补剩下一批的原料");
        check(shortfall.shortageProjection.containsAll(Arrays.asList(1,2))&&shortfall.batches.isEmpty(),
                "候选上游都缺料时，P 和 A 仅进入缺料推演，不能用于派发");
    }

    private static void partialFluidStockCanFallBackForAnUnassignedRun() {
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "partial-fluid-consumer", "product", 1, 1,
                amounts("p-representative", 3L), Collections.emptyMap(), Collections.singletonList(1), true);
        ExecutionPlan.Node producer = new ExecutionPlan.Node(1, "partial-fluid-producer", "P", 1, 1,
                Collections.emptyMap(), Collections.emptyMap(), amounts("fluid-representative", 1000L),
                Collections.singletonList(3), true);
        ExecutionPlan.Node fluidProducer = new ExecutionPlan.Node(3, "partial-fluid-B", "B", 1000, 1000,
                amounts("raw-b", 1L), Collections.emptyMap(), Collections.emptyMap(), Collections.emptyList(),
                true, ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan = ExecutionPlan.compile("partial-fluid-candidate-fallback",
                Arrays.asList(consumer, producer, fluidProducer), Collections.singletonList(0));
        TaskConfiguration.Endpoint pInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint pOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint consumerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 6, 1);
        TaskConfiguration.Endpoint bInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 7, 1);
        GenericFluidPort.Address aTank = new GenericFluidPort.Address("world", 0, 1, 4, 2, 1);
        GenericFluidPort.Address bTank = new GenericFluidPort.Address("world", 0, 1, 2, 2, 1);
        GenericFluidPort.Address bOutput = new GenericFluidPort.Address("world", 0, 1, 3, 2, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("producer-fluid-input", SerialRoute.Kind.FLUID_INPUT, "fluid-representative", 1000, null, aTank),
                new SerialRoute.Node("producer-output", SerialRoute.Kind.ITEM_OUTPUT, "P", 1, pOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "p-representative", 3, consumerInput, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null),
                new SerialRoute.Node("b-input", SerialRoute.Kind.ITEM_INPUT, "raw-b", 1, bInput, null),
                new SerialRoute.Node("b-output", SerialRoute.Kind.FLUID_OUTPUT, "B", 1000, null, bOutput));
        SerialRecipeConfiguration.Group producerGroup = new SerialRecipeConfiguration.Group(1, producer.recipeKey,
                Arrays.asList("producer-fluid-input", "producer-output"),
                capacities("P", pOutput), amounts("P", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"),
                capacities("p-representative", consumerInput, "product", OUTPUT),
                amounts("product", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group fluidGroup = new SerialRecipeConfiguration.Group(3, fluidProducer.recipeKey,
                Arrays.asList("b-input", "b-output"), capacities("raw-b", bInput),
                Collections.emptyMap(), amounts("B", 1000L));
        List<SerialRecipeConfiguration.SlotCandidates> slots = Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(1, "producer-fluid-input", true, true, null, aTank,
                        Arrays.asList(new SerialRecipeConfiguration.Candidate(true, "A", 1000, "PLAYER", true),
                                new SerialRecipeConfiguration.Candidate(true, "B", 1000, "PLAYER", true))),
                new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input", true, false, consumerInput, null,
                        Collections.singletonList(new SerialRecipeConfiguration.Candidate(false, "P", 3, "PLAYER", true))),
                new SerialRecipeConfiguration.SlotCandidates(3, "b-input", true, false, bInput, null,
                        Collections.singletonList(candidate("raw-b"))));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(producerGroup, consumerGroup, fluidGroup), slots));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route, amounts("raw-b", 1L),
                amounts("A", 1500L, "B", 1000L));
        check(result.missing.isEmpty(), "残余 500 mB 不够完整 run 时尝试下一流体候选的上游来源");
        check(result.runs.getOrDefault(1, 0L) == 3L && result.runs.getOrDefault(3, 0L) == 1L,
                "保留已用 A/B 各 1000 mB，只补一份 B 来源流体");
        check(result.slotInputDependencies.stream().anyMatch(value -> value.recipeNodeId == 1
                        && value.producerNodeId == 3 && "B".equals(value.identity) && value.fluid),
                "探针和主计划都把未分配 run 绑定到 B 流体 producer");
        SerialRoute withoutFluidProducer=new SerialRoute("world",PLAYER,0,nodes.subList(0,4)).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(producerGroup,consumerGroup),slots.subList(0,2)));
        result=SerialRecipePlan.preflight(plan,withoutFluidProducer,Collections.emptyMap(),amounts("A",2999L));
        check(result.supplyMissing.size()==1&&result.supplyMissing.get(0).fluid
                        &&"A".equals(result.supplyMissing.get(0).identity)&&result.supplyMissing.get(0).amount==1
                        &&"producer-fluid-input".equals(result.supplyMissing.get(0).routeNodeId),
                "首选流体现货已经覆盖两整份及 999 mB，缺口仅为该槽所需的 1 mB");
    }

    private static void sharedProducerSurplusServesSeparateConsumerGroups() {
        ExecutionPlan.Node firstConsumer = new ExecutionPlan.Node(0, "first-consumer", "first-product", 1, 1,
                amounts("representative-a", 1L), Collections.emptyMap(), Collections.singletonList(2), true);
        ExecutionPlan.Node secondConsumer = new ExecutionPlan.Node(1, "second-consumer", "second-product", 1, 1,
                amounts("representative-b", 1L), Collections.emptyMap(), Collections.singletonList(2), true);
        ExecutionPlan.Node producer = new ExecutionPlan.Node(2, "shared-producer", "B", 1, 2,
                amounts("raw", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("cross-group-producer-credit",
                Arrays.asList(firstConsumer, secondConsumer, producer), Arrays.asList(0, 1));
        TaskConfiguration.Endpoint producerInput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint producerOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint firstInput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 6, 1);
        TaskConfiguration.Endpoint firstOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 7, 1);
        TaskConfiguration.Endpoint secondInput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 0, 1);
        TaskConfiguration.Endpoint secondOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 2, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("producer-input", SerialRoute.Kind.ITEM_INPUT, "raw", 1, producerInput, null),
                new SerialRoute.Node("producer-output", SerialRoute.Kind.ITEM_OUTPUT, "B", 2, producerOutput, null),
                new SerialRoute.Node("first-input", SerialRoute.Kind.ITEM_INPUT, "representative-a", 1, firstInput, null),
                new SerialRoute.Node("first-output", SerialRoute.Kind.ITEM_OUTPUT, "first-product", 1, firstOutput, null),
                new SerialRoute.Node("second-input", SerialRoute.Kind.ITEM_INPUT, "representative-b", 1, secondInput, null),
                new SerialRoute.Node("second-output", SerialRoute.Kind.ITEM_OUTPUT, "second-product", 1, secondOutput, null));
        SerialRecipeConfiguration.Group producerGroup = new SerialRecipeConfiguration.Group(2, producer.recipeKey,
                Arrays.asList("producer-input", "producer-output"), capacities("raw", producerInput, "B", producerOutput),
                amounts("B", 2L), Collections.emptyMap());
        SerialRecipeConfiguration.Group firstGroup = new SerialRecipeConfiguration.Group(0, firstConsumer.recipeKey,
                Arrays.asList("first-input", "first-output"), capacities("representative-a", firstInput, "first-product", firstOutput),
                amounts("first-product", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group secondGroup = new SerialRecipeConfiguration.Group(1, secondConsumer.recipeKey,
                Arrays.asList("second-input", "second-output"), capacities("representative-b", secondInput, "second-product", secondOutput),
                amounts("second-product", 1L), Collections.emptyMap());
        List<SerialRecipeConfiguration.SlotCandidates> slots = Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(0, "first-input", true, false, firstInput, null,
                        Collections.singletonList(candidate("B"))),
                new SerialRecipeConfiguration.SlotCandidates(1, "second-input", true, false, secondInput, null,
                        Collections.singletonList(candidate("B"))));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(producerGroup, firstGroup, secondGroup), slots));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route, amounts("raw", 1L), Collections.emptyMap());
        check(result.missing.isEmpty(), "同一 producer 的 surplus 跨 consumer 配方组满足需求");
        check(result.runs.getOrDefault(2, 0L) == 1L,
                "producer 每次产两件时两个不同 consumer 组只需计划一次");
        check(result.slotInputDependencies.size() == 2
                        && result.slotInputDependencies.stream().mapToLong(value -> value.amount).sum() == 2L,
                "跨组来源回执仍按各自物理槽分别记录");
    }

    private static void genericOutputDemandPreservesReservedProducerCredit() {
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "slot-consumer", "product", 1, 1,
                amounts("representative", 1L), Collections.emptyMap(), Collections.singletonList(1), true);
        ExecutionPlan.Node first = new ExecutionPlan.Node(1, "reserved-producer", "X", 1, 2,
                Collections.emptyMap(), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node second = new ExecutionPlan.Node(2, "generic-producer", "X", 1, 2,
                Collections.emptyMap(), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node generic = new ExecutionPlan.Node(3, "generic-consumer", "side-product", 1, 1,
                amounts("X", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("reserved-producer-credit",
                Arrays.asList(consumer, first, second, generic), Arrays.asList(1, 2, 3, 0));
        TaskConfiguration.Endpoint firstOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint secondOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint consumerInput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 6, 1);
        TaskConfiguration.Endpoint genericOutput = TaskConfiguration.Endpoint.inventory(
                "world", 0, 1, 4, 0, 8, 2, 1);
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("reserved-output", SerialRoute.Kind.ITEM_OUTPUT, "X", 2, firstOutput, null),
                new SerialRoute.Node("generic-output", SerialRoute.Kind.ITEM_OUTPUT, "X", 2, secondOutput, null),
                new SerialRoute.Node("generic-input", SerialRoute.Kind.ITEM_INPUT, "X", 1, FLEX, null),
                new SerialRoute.Node("generic-side-output", SerialRoute.Kind.ITEM_OUTPUT, "side-product", 1, genericOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "representative", 1, consumerInput, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        SerialRecipeConfiguration.Group firstGroup = new SerialRecipeConfiguration.Group(1, first.recipeKey,
                Collections.singletonList("reserved-output"), capacities("X", firstOutput), amounts("X", 2L), Collections.emptyMap());
        SerialRecipeConfiguration.Group secondGroup = new SerialRecipeConfiguration.Group(2, second.recipeKey,
                Collections.singletonList("generic-output"), capacities("X", secondOutput), amounts("X", 2L), Collections.emptyMap());
        SerialRecipeConfiguration.Group genericGroup = new SerialRecipeConfiguration.Group(3, generic.recipeKey,
                Arrays.asList("generic-input", "generic-side-output"), capacities("X", FLEX, "side-product", genericOutput),
                amounts("side-product", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.Group consumerGroup = new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                Arrays.asList("consumer-input", "consumer-output"), capacities("representative", consumerInput, "product", OUTPUT),
                amounts("product", 1L), Collections.emptyMap());
        SerialRecipeConfiguration.SlotCandidates input = new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input",
                true, false, consumerInput, null, Collections.singletonList(candidate("X")));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(firstGroup, secondGroup, genericGroup, consumerGroup),
                        Collections.singletonList(input)));

        SerialRecipePlan.Result result = SerialRecipePlan.calculate(plan, route, Collections.emptyMap(), Collections.emptyMap());
        check(result.missing.isEmpty(), "同身份通用目标由其它来源满足并保留指定上游 credit");
        check(result.runs.getOrDefault(1, 0L) == 1L && result.runs.getOrDefault(2, 0L) == 1L,
                "通用材料消费其它来源 credit，不消耗保留给配置槽的 producer surplus");
        check(result.slotInputDependencies.size() == 1 && result.slotInputDependencies.get(0).producerNodeId == 1,
                "槽依赖仍按指定 producer 记录");
        SerialRecipePlan.StockRules gridRules = new SerialRecipePlan.StockRules() {
            @Override public boolean matches(int recipeNodeId,String required,String actual){return required.equals(actual);}
            @Override public boolean reusable(int recipeNodeId,String required,String actual){return false;}
            @Override public List<SerialRecipePlan.Ingredient> ingredients(int recipeNodeId){
                return recipeNodeId==3?Collections.singletonList(new SerialRecipePlan.Ingredient("X",
                        Collections.singleton("X"),false)):Collections.emptyList();
            }
        };
        expectInvalid(() -> SerialRecipePlan.calculate(plan,route,Collections.emptyMap(),Collections.emptyMap(),gridRules),
                "全局认领暂不与逐槽上游产出 credit 混用",
                "工作台全局候选认领在来源额度兼容完成前失败关闭");
    }

    private static void wholeTreeReserveCannotConsumeReservedProducerCredit() {
        ExecutionPlan.Node consumer = new ExecutionPlan.Node(0, "reserve-consumer", "product", 1, 1,
                amounts("representative", 1L), Collections.emptyMap(), Collections.singletonList(1), true);
        ExecutionPlan.Node reservedProducer = new ExecutionPlan.Node(1, "reserve-source", "X", 1, 2,
                amounts("raw", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node unconfiguredRoot = new ExecutionPlan.Node(2, "unconfigured-root", "X", 1, 1,
                Collections.emptyMap(), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("reserved-credit-whole-tree-reserve",
                Arrays.asList(consumer, reservedProducer, unconfiguredRoot), Arrays.asList(1, 2, 0));
        TaskConfiguration.Endpoint producerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 4, 1);
        TaskConfiguration.Endpoint producerOutput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 5, 1);
        TaskConfiguration.Endpoint consumerInput = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 6, 1);
        SerialRoute route = new SerialRoute("world", PLAYER, 0, Arrays.asList(
                new SerialRoute.Node("producer-input", SerialRoute.Kind.ITEM_INPUT, "raw", 1, producerInput, null),
                new SerialRoute.Node("producer-output", SerialRoute.Kind.ITEM_OUTPUT, "X", 2, producerOutput, null),
                new SerialRoute.Node("consumer-input", SerialRoute.Kind.ITEM_INPUT, "representative", 1, consumerInput, null),
                new SerialRoute.Node("consumer-output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null)))
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                        new SerialRecipeConfiguration.Group(1, reservedProducer.recipeKey,
                                Arrays.asList("producer-input", "producer-output"),
                                capacities("raw", producerInput, "X", producerOutput), amounts("X", 2L), Collections.emptyMap()),
                        new SerialRecipeConfiguration.Group(0, consumer.recipeKey,
                                Arrays.asList("consumer-input", "consumer-output"),
                                capacities("representative", consumerInput, "product", OUTPUT),
                                amounts("product", 1L), Collections.emptyMap())),
                        Collections.singletonList(new SerialRecipeConfiguration.SlotCandidates(0, "consumer-input", true,
                                false, consumerInput, null, Collections.singletonList(candidate("X"))))));

        expectInvalid(() -> SerialRecipePlan.calculate(plan, route, amounts("raw", 1L), Collections.emptyMap()),
                "全局库存认领暂不与逐槽上游产出 credit 混用",
                "整树 reserve 命中配置槽保留 credit 时失败关闭");
    }

    private static SerialRecipeConfiguration.SlotCandidates candidateSlot(String id, TaskConfiguration.Endpoint endpoint) {
        return new SerialRecipeConfiguration.SlotCandidates(0, id, true, false, endpoint, null,
                Arrays.asList(candidate("A"), candidate("B")));
    }

    private static Fixture fixture() {
        ExecutionPlan.Node recipe = new ExecutionPlan.Node(0, "slot-recipe", "product", 1, 1,
                amounts("base", 2L), Collections.emptyMap(), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("slot-candidate-plan", Collections.singletonList(recipe),
                Collections.singletonList(0));
        List<SerialRoute.Node> nodes = Arrays.asList(
                new SerialRoute.Node("flex", SerialRoute.Kind.ITEM_INPUT, "base", 1, FLEX, null),
                new SerialRoute.Node("narrow", SerialRoute.Kind.ITEM_INPUT, "base", 1, NARROW, null),
                new SerialRoute.Node("output", SerialRoute.Kind.ITEM_OUTPUT, "product", 1, OUTPUT, null));
        Map<String,SerialRecipeConfiguration.Capacity> capacities = new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(FLEX, "base"), SerialRecipeConfiguration.Capacity.item(64, 64));
        capacities.put(SerialRecipeConfiguration.itemKey(NARROW, "base"), SerialRecipeConfiguration.Capacity.item(64, 64));
        capacities.put(SerialRecipeConfiguration.itemKey(OUTPUT, "product"), SerialRecipeConfiguration.Capacity.item(64, 64));
        SerialRecipeConfiguration.Group group = new SerialRecipeConfiguration.Group(0, recipe.recipeKey,
                Arrays.asList("flex", "narrow", "output"), capacities);
        SerialRecipeConfiguration.SlotCandidates flexible = new SerialRecipeConfiguration.SlotCandidates(0, "flex",
                true, false, FLEX, null, Arrays.asList(candidate("A"), candidate("B")));
        SerialRecipeConfiguration.SlotCandidates narrow = new SerialRecipeConfiguration.SlotCandidates(0, "narrow",
                true, false, NARROW, null, Collections.singletonList(candidate("A")));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, nodes).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(group), Arrays.asList(flexible, narrow)));
        return new Fixture(plan, route);
    }

    private static SerialRecipeConfiguration.Candidate candidate(String identity) {
        return new SerialRecipeConfiguration.Candidate(false, identity, 1, "PLAYER", true);
    }

    private static Map<String,Long> amounts(Object... pairs) {
        Map<String,Long> result = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            result.put((String) pairs[index], (Long) pairs[index + 1]);
        }
        return result;
    }

    private static Map<String,SerialRecipeConfiguration.Capacity> capacities(
            String identity, TaskConfiguration.Endpoint endpoint) {
        Map<String,SerialRecipeConfiguration.Capacity> result = new LinkedHashMap<>();
        result.put(SerialRecipeConfiguration.itemKey(endpoint, identity),
                SerialRecipeConfiguration.Capacity.item(64, 64));
        return result;
    }

    private static Map<String,SerialRecipeConfiguration.Capacity> capacities(
            String firstIdentity, TaskConfiguration.Endpoint first,
            String secondIdentity, TaskConfiguration.Endpoint second) {
        Map<String,SerialRecipeConfiguration.Capacity> result = capacities(firstIdentity, first);
        result.put(SerialRecipeConfiguration.itemKey(second, secondIdentity),
                SerialRecipeConfiguration.Capacity.item(64, 64));
        return result;
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
        checks++;
    }

    private static void expectInvalid(Runnable action, String phrase, String message) {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains(phrase), message);
        }
    }

    private static final class Fixture {
        final ExecutionPlan plan;
        final SerialRoute route;
        Fixture(ExecutionPlan plan, SerialRoute route) { this.plan = plan; this.route = route; }
    }
}
