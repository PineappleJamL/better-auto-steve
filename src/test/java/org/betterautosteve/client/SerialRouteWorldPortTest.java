package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.inventory.GenericInventoryPort;
import org.betterautosteve.inventory.CircuitTestFixture;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** 在真实 WAL 写读与替身双端搬运上覆盖产品适配层状态边界。 */
public final class SerialRouteWorldPortTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint IN=endpoint(1),OUT=endpoint(2),BIN=endpoint(3);
    private static int checks;
    private SerialRouteWorldPortTest() { }
    public static void main(String[] args)throws Exception{
        preloadedFluidInput();
        walkingStockChange();
        walkingFailureStatus();
        candidateOutputPoolCollectsActualIdentity();
        candidateOutputUnknownBlocksRestart();
        unexpectedRecipeOutputIsCollectedWithoutCredit();
        otherRecipeStockInSameOutputSlot();
        splitOutputReservations();
        for(boolean shared:new boolean[]{false,true}){
            for(Occupancy scenario:Occupancy.values()){occupiedItemOutputKeepsReservation(shared,scenario);}
        }
        candidateOutputReplansDownstreamFromReceipt();
        slotCandidatePlanDispatchesFrozenStockIdentity();
        partialCandidateStockCompletesRemainingRunsFromUpstream();
        separateSlotCandidatesExecuteFromDifferentProducers();
        thirtyFiveNodeTreeKeepsUnknownReceiptAndStartsFreshFromObservedStock();
        slotCandidateFallsBackAfterExplicitNotApplied();
        unconfiguredOutputInOneSlotDoesNotBlockOtherAuthorizedOutput();
        unconfiguredOutputInSharedCollectionDoesNotBlockOtherAuthorizedSlot();
        unexpectedOutputUsesConfiguredStorageWhenSpaceIsNeeded();
        occupiedFluidOutputIsRecovered();
        otherFluidDoesNotBlockAdjacentOutput();
        sharedItemDenialRequiresOutstandingDemand();
        recipeBatchesUseRemainingAndStopBeforeMissing();
        splitBatchWaitsForEveryOutput(false);
        splitBatchWaitsForEveryOutput(true);
        machineOutputsCollectAll();
        catalystCannotFallThroughToOrdinaryFeed();
        restoredStorageSuppliesCatalyst(false);
        restoredStorageSuppliesCatalyst(true);
        fluidCatalystBatch();
        workbenchCraft();
        workbenchFindsNativeResultVariant();
        workbenchAcceptsGloveAppearance();
        workbenchCraftChain();
        workbenchRepeatedToolRecipes();
        workbenchUsesDurableToolFromStorage();
        workbenchOrdinaryReturns();
        workbenchAggregatesBranchShortages();
        workbenchMaterialBeyondBackpack();
        workbenchStockPermissionChanges();
        workbenchRemoteStores();
        scanSharedInventoryOnce();
        sharedFluidNetRequirement();
        remoteConfiguredStockAvoidsUnneededWalk();
        parallelFluidRetryReadsSameTankOnce();
        unknownFluidEvidence();
        oldBatchBlocksExactFluidMutation();
        leastFluidFirst();
        feasibleFluidCarrierCombinations();
        filledCarrierMergingThroughNormalSteps();
        alternateTailNeededForResultSpace();
        rejectedHydrochloricCarrierDoesNotHideLaterCombination();
        dynamicTailRejectionKeepsOtherValidAmounts();
        refreshCandidateBeforeJournal();
        refreshDurableCandidateBeforeMutation();
        obsoleteReceiptMustFinish();
        refreshDurableFluidCandidate();
        refreshFluidBeforeJournal();
        wholeRound();pauseDuringConfirmedWrite();cancelUnexecutedWrite();noPartialOutputWhenFull();
        outputThresholdOpensWholeLot();fluidThresholdIgnoresOtherFluids();specialHatchWaitsForRemainder();occupiedFluidSlot();
        stockInBagIgnoresOldReceiver();missingOutputBlocksBeforeInput();fluidGoalUsesRealMb();mergeExistingProduct();
        occupiedItemSlot();
        cleanupKeepsCurrentGroupInputs();
        cleanupProtectsUncollectedMachineAcrossRounds();
        cleanupSeparatesFluidReturnFromFeed();
        fourNodeChainWaitsForFinalOutput();
        fluidProbeBudget();
        preferPartialCarrier();
        fluidOutputProbeBudget();
        automaticItemSides();
        automaticSidesWithUnrelatedChanges();
        goalReadBudgetRecovery();
        refreshBackpackBeforeJournal();
        refreshBackpackCapacity();
        refreshBackpackGoal();
        refreshBackpackFluidPrepare();
        incrementalNodeReads();
        incrementalFluidMove();
        missingHydrogenStopsBeforePickup();
        supplyStopsAtParentTarget();
        incrementalFluidDrain("water", "hydrogen");
        incrementalFluidDrain("hydrogen", "water");
        fullBagMergeReadCanWait();
        System.out.println("SerialRouteWorldPortTest: "+checks+" checks passed");
    }

    private static void candidateOutputPoolCollectsActualIdentity()throws Exception {
        String preferred="candidate-a",actual="candidate-b";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"candidate-output","candidate-a",2,2,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),2,false,Collections.emptyMap(),Collections.emptyMap(),
                Arrays.asList(preferred,actual));
        ExecutionPlan plan=ExecutionPlan.compile("candidate-output-runtime",Collections.singletonList(recipe),Collections.singletonList(0));
        for(boolean shared:new boolean[]{false,true}){
            SerialRoute.Node output=shared?SerialRoute.Node.collection("output",new SerialRoute.CollectionOutput(
                    Collections.singletonList(new SerialRoute.Resource(false,preferred,2)),Collections.singletonList(OUT),Collections.emptyList()))
                    :new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,preferred,2,OUT,null);
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
            capacities.put(SerialRecipeConfiguration.itemKey(OUT,preferred),SerialRecipeConfiguration.Capacity.item(64,64));
            capacities.put(SerialRecipeConfiguration.itemKey(OUT,actual),SerialRecipeConfiguration.Capacity.item(64,64));
            Map<String,Long> outputVector=new LinkedHashMap<>();outputVector.put(preferred,2L);outputVector.put(actual,2L);
            SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                    Collections.singletonList(output.id),capacities,outputVector,Collections.emptyMap());
            SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
            FakeAccess access=new FakeAccess();access.autoProduce=false;
            SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
            // 已有产物在盘点时即可满足目标。这里验证盘点后到货的实际候选回执。
            for(int tick=0;tick<40&&"GOAL".equals(run.status().get("phase"));tick++){access.sequence++;run.tick();}
            access.put(OUT,actual,2);
            for(int tick=0;tick<120&&run.running();tick++){access.sequence++;run.tick();}
            check("COMPLETED".equals(run.status().get("phase"))&&access.values.get(OUT.physicalSlotId()).count==0
                    &&access.bag.stream().anyMatch(stack->actual.equals(stack.item)&&stack.count==2),
                    "actual candidate identity is collected and jointly satisfies target shared="+shared);
            check(access.actions.stream().filter("COLLECT"::equals).count()==1,
                    "candidate output is moved once using actual identity shared="+shared);
        }
    }

    private static void candidateOutputReplansDownstreamFromReceipt()throws Exception {
        String selected="candidate-a",actual="candidate-b";
        Endpoint parentInput=IN.inventorySlot(8,3,1),parentOutput=IN.inventorySlot(8,4,1);
        Endpoint childInput=IN.inventorySlot(8,5,1),childOutput=IN.inventorySlot(8,6,1);
        ExecutionPlan.Node parent=new ExecutionPlan.Node(0,"consume-candidate","final",1,1,
                Collections.singletonMap(selected,1L),Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                Collections.singletonMap(selected,Arrays.asList(selected,actual)),Collections.emptyMap());
        ExecutionPlan.Node child=new ExecutionPlan.Node(1,"candidate-producer",selected,1,1,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),
                Arrays.asList(selected,actual));
        ExecutionPlan plan=ExecutionPlan.compile("candidate-replan-runtime",Arrays.asList(parent,child),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("parent-in",SerialRoute.Kind.ITEM_INPUT,selected,1,parentInput,null),
                new SerialRoute.Node("parent-out",SerialRoute.Kind.ITEM_OUTPUT,"final",1,parentOutput,null),
                new SerialRoute.Node("child-in",SerialRoute.Kind.ITEM_INPUT,"raw",1,childInput,null),
                new SerialRoute.Node("child-out",SerialRoute.Kind.ITEM_OUTPUT,selected,1,childOutput,null));
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        Map<String,SerialRecipeConfiguration.Capacity> parentCaps=new LinkedHashMap<>();
        parentCaps.put(SerialRecipeConfiguration.itemKey(parentInput,selected),SerialRecipeConfiguration.Capacity.item(64,64));
        parentCaps.put(SerialRecipeConfiguration.alternativeItemKey(parentInput,selected,selected),SerialRecipeConfiguration.Capacity.item(64,64));
        parentCaps.put(SerialRecipeConfiguration.alternativeItemKey(parentInput,selected,actual),SerialRecipeConfiguration.Capacity.item(64,64));
        parentCaps.put(SerialRecipeConfiguration.itemKey(parentOutput,"final"),SerialRecipeConfiguration.Capacity.item(64,64));
        groups.add(new SerialRecipeConfiguration.Group(0,parent.recipeKey,Arrays.asList("parent-in","parent-out"),parentCaps));
        Map<String,SerialRecipeConfiguration.Capacity> childCaps=new LinkedHashMap<>();
        childCaps.put(SerialRecipeConfiguration.itemKey(childInput,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        childCaps.put(SerialRecipeConfiguration.itemKey(childOutput,selected),SerialRecipeConfiguration.Capacity.item(64,64));
        childCaps.put(SerialRecipeConfiguration.itemKey(childOutput,actual),SerialRecipeConfiguration.Capacity.item(64,64));
        Map<String,Long> childOutputs=new LinkedHashMap<>();childOutputs.put(selected,1L);childOutputs.put(actual,1L);
        groups.add(new SerialRecipeConfiguration.Group(1,child.recipeKey,Arrays.asList("child-in","child-out"),childCaps,
                childOutputs,Collections.emptyMap()));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        FakeAccess access=new FakeAccess();access.recipeProduction=true;access.bag.set(0,stack("raw",1));
        access.recipeOutputs.put(childInput.physicalSlotId(),new FakeAccess.Produced(actual,childOutput));
        access.recipeOutputs.put(parentInput.physicalSlotId(),new FakeAccess.Produced("final",parentOutput));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<500&&run.running();tick++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))
                        &&access.bag.stream().anyMatch(stack->"final".equals(stack.item)&&stack.count==1)
                        &&access.values.get(parentInput.physicalSlotId()).count==0
                        &&access.values.get(childOutput.physicalSlotId()).count==0,
                "候选 B 实收后按真实库存重算，获认可的下游只投料一次并完成："+run.status()+" missing="+
                        (run.missing()==null?null:run.missing().identity+"/"+run.missing().amount)+" bag="+access.bag+" values="+access.values+" feeds="+access.recipeFeeds);
        check(access.recipeFeeds.size()==2&&access.actions.stream().filter("FEED"::equals).count()==2,
                "候选生产者和下游各只执行一批，不重复投料");

        FakeAccess interrupted=new FakeAccess();
        interrupted.recipeProduction=true;interrupted.recipeOutputs.putAll(access.recipeOutputs);
        interrupted.bag.set(0,stack("raw",1));interrupted.failCollectAfterMutation=true;
        SerialRouteRun first=new SerialRouteRun(route,new SerialRouteWorldPort(interrupted,()->interrupted.sequence,route,plan,"before",null));
        for(int tick=0;tick<500&&first.running();tick++){interrupted.sequence++;first.tick();}
        check("BLOCKED".equals(first.status().get("phase"))&&SerialRuntimeJournal.needsReview(interrupted.file,"world")
                        &&interrupted.actions.equals(Arrays.asList("FEED","COLLECT")),
                "上游实收后回执中断，本轮不重发也不启动下游");
        byte[] unresolved=Files.readAllBytes(interrupted.file);
        FakeAccess fresh=new FakeAccess();
        fresh.recipeProduction=true;fresh.recipeOutputs.putAll(access.recipeOutputs);
        fresh.bag.clear();fresh.bag.addAll(interrupted.bag);fresh.values.putAll(interrupted.values);
        SerialRouteRun next=new SerialRouteRun(route,new SerialRouteWorldPort(fresh,()->fresh.sequence,route,plan,"after",null));
        for(int tick=0;tick<500&&next.running();tick++){fresh.sequence++;next.tick();}
        check("COMPLETED".equals(next.status().get("phase"))&&fresh.actions.equals(Arrays.asList("FEED","COLLECT"))
                        &&fresh.bag.stream().anyMatch(stack->"final".equals(stack.item)&&stack.count==1)
                        &&Arrays.equals(unresolved,Files.readAllBytes(interrupted.file)),
                "新任务只按背包实物启动下游，旧 UNKNOWN 原样保留");
    }

    private static void slotCandidatePlanDispatchesFrozenStockIdentity()throws Exception {
        Endpoint first=IN.inventorySlot(8,3,1),output=IN.inventorySlot(8,5,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"slot-candidate-runtime","product",4,1,
                Collections.singletonMap("representative",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("slot-candidate-runtime",Collections.singletonList(recipe),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("first",SerialRoute.Kind.ITEM_INPUT,"representative",1,first,null),
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(first,"representative"),SerialRecipeConfiguration.Capacity.item(64,2));
        capacities.put(SerialRecipeConfiguration.alternativeItemKey(first,"representative","A"),SerialRecipeConfiguration.Capacity.item(64,2));
        capacities.put(SerialRecipeConfiguration.alternativeItemKey(first,"representative","B"),SerialRecipeConfiguration.Capacity.item(64,2));
        capacities.put(SerialRecipeConfiguration.itemKey(output,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Arrays.asList("first","output"),capacities,Collections.singletonMap("product",1L),Collections.emptyMap());
        SerialRecipeConfiguration.Candidate b=new SerialRecipeConfiguration.Candidate(false,"B",1,"PLAYER",true);
        SerialRecipeConfiguration.Candidate a=new SerialRecipeConfiguration.Candidate(false,"A",1,"PLAYER",true);
        List<SerialRecipeConfiguration.SlotCandidates> slots=Collections.singletonList(
                new SerialRecipeConfiguration.SlotCandidates(0,"first",true,false,first,null,Arrays.asList(b,a)));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(group),slots));
        FakeAccess access=new FakeAccess();access.autoProduce=false;access.recipeProduction=true;access.recipeOutput=output;
        access.values.put(first.physicalSlotId(),new Stack(null,0,64,2));
        access.bag.set(0,stack("B",4));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int tick=0;tick<240&&run.running();tick++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))&&access.feedItems.equals(Arrays.asList("B","B"))
                        &&access.recipeFeeds.equals(Arrays.asList(2,2)),
                "冻结计划跨容量分批后，两批真实投料仍使用候选身份 B feeds="+access.recipeFeeds+" items="+access.feedItems
                        +" phase="+run.status().get("phase")+" reason="+run.status().get("reason"));
        check(access.feedTargets.size()==2&&access.feedTargets.stream().allMatch(target->target.toData().equals(first.toData()))
                        &&access.actions.equals(Arrays.asList("FEED","COLLECT","FEED","COLLECT")),
                "两个候选批次仍只搬到已授权物理槽，并经现有 WAL/真实回执收取 targets="+access.feedTargets+" actions="+access.actions
                        +" phase="+run.status().get("phase")+" reason="+run.status().get("reason"));
        check(access.feedAcceptedTargets.size()==2&&access.feedAcceptedTargets.stream().allMatch(values->values.equals(Arrays.asList("B","A"))),
                "写前请求只携带当前物理输入槽且用量相同的已验证候选身份");
        check(Files.exists(access.file),"候选搬运写入真实事务记录");

        FakeAccess splitFallback=new FakeAccess();splitFallback.autoProduce=false;splitFallback.recipeProduction=true;
        splitFallback.recipeOutput=output;splitFallback.bag.set(0,stack("B",4));
        splitFallback.values.put(first.physicalSlotId(),new Stack(null,0,64,2));
        splitFallback.notAppliedFeedIdentity="B";splitFallback.notAppliedFeedReplacement="A";
        SerialRouteRun splitRun=new SerialRouteRun(route,
                new SerialRouteWorldPort(splitFallback,()->splitFallback.sequence,route,plan,"episode",null));
        for(int tick=0;tick<160&&splitRun.running();tick++){splitFallback.sequence++;splitRun.tick();}
        check("BLOCKED".equals(splitRun.status().get("phase"))&&splitFallback.notAppliedFeeds.equals(Collections.singletonList("B"))
                        &&splitFallback.feedItems.isEmpty()&&splitFallback.actions.isEmpty(),
                "候选回退不跨批次重写未执行余量的冻结分配 feeds="+splitFallback.feedItems+" actions="+splitFallback.actions
                        +" phase="+splitRun.status().get("phase")+" reason="+splitRun.status().get("reason"));
    }

    private static void slotCandidateFallsBackAfterExplicitNotApplied()throws Exception {
        Endpoint input=IN.inventorySlot(8,6,1),output=IN.inventorySlot(8,7,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"slot-candidate-fallback","product",1,1,
                Collections.singletonMap("representative",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("slot-candidate-fallback",Collections.singletonList(recipe),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"representative",1,input,null),
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(input,"representative"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.alternativeItemKey(input,"representative","B"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.alternativeItemKey(input,"representative","A"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(output,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Arrays.asList("input","output"),capacities,Collections.singletonMap("product",1L),Collections.emptyMap());
        List<SerialRecipeConfiguration.Candidate> candidates=Arrays.asList(
                new SerialRecipeConfiguration.Candidate(false,"B",1,"PLAYER",true),
                new SerialRecipeConfiguration.Candidate(false,"A",1,"PLAYER",true));
        SerialRecipeConfiguration.SlotCandidates slot=new SerialRecipeConfiguration.SlotCandidates(
                0,"input",true,false,input,null,candidates);
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(group),Collections.singletonList(slot)));
        FakeAccess access=new FakeAccess();access.autoProduce=false;access.recipeProduction=true;access.recipeOutput=output;
        access.bag.set(0,stack("B",1));access.notAppliedFeedIdentity="B";access.notAppliedFeedReplacement="A";
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int tick=0;tick<240&&run.running();tick++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))&&access.notAppliedFeeds.equals(Collections.singletonList("B"))
                        &&access.feedItems.equals(Collections.singletonList("A")),
                "仅在 B 的完整 NOT_APPLIED 回执后回退到候选顺序中的 A feeds="+access.feedItems
                        +" phase="+run.status().get("phase")+" reason="+run.status().get("reason"));
        check(access.actions.equals(Arrays.asList("FEED","COLLECT"))&&access.feedTargets.size()==1
                        &&access.feedTargets.get(0).toData().equals(input.toData()),
                "回退继续使用同一物理槽和原搬运/收货路径");
        check(access.notAppliedPersistedBeforeFallback,"下一候选派发前已持久化前一身份 NOT_APPLIED 回执");

        FakeAccess cleanup=new FakeAccess();cleanup.autoProduce=false;cleanup.recipeProduction=true;cleanup.recipeOutput=output;
        cleanup.bag.set(0,stack("B",1));cleanup.notAppliedFeedIdentity="B";cleanup.notAppliedFeedReplacement="A";
        cleanup.put(input,"C",1);
        SerialRouteRun cleaned=new SerialRouteRun(route,new SerialRouteWorldPort(cleanup,()->cleanup.sequence,route,plan,"episode",null));
        for(int tick=0;tick<240&&cleaned.running();tick++){cleanup.sequence++;cleaned.tick();}
        check("COMPLETED".equals(cleaned.status().get("phase"))&&cleanup.notAppliedPersistedBeforeFallback
                        &&cleanup.actions.equals(Arrays.asList("INPUT_CLEANUP","FEED","COLLECT"))
                        &&cleanup.feedItems.equals(Collections.singletonList("A")),
                "退回旧料 C 不应锁定本槽候选 "+cleaned.status()+cleanup.actions);

        FakeAccess denied=new FakeAccess();denied.autoProduce=false;denied.recipeProduction=true;denied.recipeOutput=output;
        denied.allowedSide=12;denied.bag.set(0,stack("B",1));denied.bag.set(1,stack("A",1));
        SerialRouteRun deniedRun=new SerialRouteRun(route,new SerialRouteWorldPort(denied,()->denied.sequence,route,plan,"episode",null));
        for(int tick=0;tick<160&&deniedRun.running();tick++){denied.sequence++;deniedRun.tick();}
        check("BLOCKED".equals(deniedRun.status().get("phase"))&&denied.attemptedFeedItems.isEmpty()
                        &&denied.notAppliedFeeds.isEmpty()&&denied.actions.isEmpty(),
                "权限拒绝不是 NOT_APPLIED 回执，不能触发候选回退");

        FakeAccess unknown=new FakeAccess();unknown.autoProduce=false;unknown.recipeProduction=true;unknown.recipeOutput=output;
        unknown.failFeedAfterMutation=true;unknown.bag.set(0,stack("B",1));unknown.bag.set(1,stack("A",1));
        SerialRouteRun unknownRun=new SerialRouteRun(route,new SerialRouteWorldPort(unknown,()->unknown.sequence,route,plan,"episode",null));
        for(int tick=0;tick<160&&unknownRun.running();tick++){unknown.sequence++;unknownRun.tick();}
        check("BLOCKED".equals(unknownRun.status().get("phase"))&&unknown.attemptedFeedItems.equals(Collections.singletonList("B"))
                        &&unknown.notAppliedFeeds.isEmpty()&&SerialRuntimeJournal.needsReview(unknown.file,"world"),
                "UNKNOWN 保留 B 的原写前 WAL，不能派发候选 A");

        Endpoint source=Endpoint.block("world",0,9,4,0,"minecraft-chest",1,0,-1);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(source,27);
        FakeAccess afterTake=new FakeAccess();afterTake.autoProduce=false;afterTake.recipeProduction=true;afterTake.recipeOutput=output;
        afterTake.values.put(source.inventorySlot(27,0,-1).physicalSlotId(),stack("B",1));
        afterTake.notAppliedFeedIdentity="B";afterTake.notAppliedFeedReplacement="A";
        SerialRouteRun afterTakeRun=new SerialRouteRun(route,
                new SerialRouteWorldPort(afterTake,()->afterTake.sequence,route,plan,"episode",saved));
        for(int tick=0;tick<240&&afterTakeRun.running();tick++){afterTake.sequence++;afterTakeRun.tick();}
        check("BLOCKED".equals(afterTakeRun.status().get("phase"))&&afterTake.actions.equals(Collections.singletonList("TAKE"))
                        &&afterTake.attemptedFeedItems.equals(Collections.singletonList("B"))
                        &&afterTake.feedItems.isEmpty()&&afterTake.bag.stream().anyMatch(stack->"A".equals(stack.item)),
                "本槽 TAKE 已确认后锁定 B，后续 B 的 NOT_APPLIED 不能切换到袋内 A");
    }

    private static void thirtyFiveNodeTreeKeepsUnknownReceiptAndStartsFreshFromObservedStock()throws Exception {
        final int size=35;
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> routeNodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        List<SerialRecipeConfiguration.SlotCandidates> slots=new ArrayList<>();
        List<Endpoint> inputs=new ArrayList<>(),outputs=new ArrayList<>();
        for(int index=0;index<size;index++){
            List<Integer> children=index+1<size?Collections.singletonList(index+1):Collections.emptyList();
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(index,"runtime-fixed-recipe-"+index,"product-"+index,1,1,
                    Collections.singletonMap("representative-"+index,1L),Collections.emptyMap(),Collections.emptyMap(),children,true);
            recipes.add(recipe);
            Endpoint input=Endpoint.inventory("world",0,10+index,4,0,4,0,1);
            Endpoint output=Endpoint.inventory("world",0,50+index,4,0,4,1,1);
            inputs.add(input);outputs.add(output);
        }
        for(int index=0;index<size;index++){
            String inputId="runtime-input-"+index,outputId="runtime-output-"+index,ingredient="representative-"+index;
            String candidate=index+1<size?"product-"+(index+1):"shared-a";
            routeNodes.add(new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,ingredient,1,inputs.get(index),null));
            routeNodes.add(new SerialRoute.Node(outputId,SerialRoute.Kind.ITEM_OUTPUT,"product-"+index,1,outputs.get(index),null));
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
            capacities.put(SerialRecipeConfiguration.itemKey(inputs.get(index),ingredient),SerialRecipeConfiguration.Capacity.item(64,64));
            capacities.put(SerialRecipeConfiguration.alternativeItemKey(inputs.get(index),ingredient,candidate),SerialRecipeConfiguration.Capacity.item(64,64));
            capacities.put(SerialRecipeConfiguration.itemKey(outputs.get(index),"product-"+index),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(index,recipes.get(index).recipeKey,Arrays.asList(inputId,outputId),
                    capacities,Collections.singletonMap("product-"+index,1L),Collections.emptyMap()));
            List<SerialRecipeConfiguration.Candidate> candidates=index+1<size
                    ?Arrays.asList(new SerialRecipeConfiguration.Candidate(false,ingredient,1,"NEI",true),
                            new SerialRecipeConfiguration.Candidate(false,candidate,1,"UPSTREAM",true))
                    :Arrays.asList(new SerialRecipeConfiguration.Candidate(false,"shared-a",1,"PLAYER",true),
                            new SerialRecipeConfiguration.Candidate(false,"fallback",1,"PLAYER",true));
            slots.add(new SerialRecipeConfiguration.SlotCandidates(index,inputId,true,false,inputs.get(index),null,candidates));
        }
        ExecutionPlan plan=ExecutionPlan.compile("runtime-fixed-35-node-tree",recipes,Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,routeNodes).withRecipes(new SerialRecipeConfiguration(groups,slots));
        FakeAccess interrupted=new FakeAccess();interrupted.recipeProduction=true;interrupted.failCollectAfterMutation=true;
        interrupted.bag.set(0,stack("shared-a",1));
        for(int index=0;index<size;index++){
            interrupted.recipeOutputs.put(inputs.get(index).physicalSlotId(),new FakeAccess.Produced("product-"+index,outputs.get(index)));
        }
        SerialRouteRun first=new SerialRouteRun(route,new SerialRouteWorldPort(interrupted,()->interrupted.sequence,route,plan,"first",null));
        for(int tick=0;tick<4000&&first.running();tick++){interrupted.sequence++;first.tick();}
        check("BLOCKED".equals(first.status().get("phase"))&&SerialRuntimeJournal.needsReview(interrupted.file,"world")
                        &&interrupted.actions.equals(Arrays.asList("FEED","COLLECT")),
                "35节点依赖树在首个真实收货回执未知时冻结WAL且不派发下游动作 phase="+first.status().get("phase")
                        +" actions="+interrupted.actions+" reason="+first.status().get("reason"));
        byte[] unresolved=Files.readAllBytes(interrupted.file);
        FakeAccess nextAccess=new FakeAccess();nextAccess.recipeProduction=true;nextAccess.recipeOutputs.putAll(interrupted.recipeOutputs);
        nextAccess.bag.clear();nextAccess.bag.addAll(interrupted.bag);nextAccess.values.putAll(interrupted.values);
        SerialRouteRun next=new SerialRouteRun(route,new SerialRouteWorldPort(nextAccess,()->nextAccess.sequence,route,plan,"fresh",null));
        for(int tick=0;tick<4000&&next.running();tick++){nextAccess.sequence++;next.tick();}
        check("COMPLETED".equals(next.status().get("phase"))&&nextAccess.recipeFeeds.size()==size-1
                        &&SerialRuntimeJournal.needsReview(interrupted.file,"world")
                        &&Arrays.equals(unresolved,Files.readAllBytes(interrupted.file)),
                "新任务以未知收货后背包中的实际上游候选继续整树，旧WAL原样保留 feeds="+nextAccess.recipeFeeds.size()
                        +" items="+nextAccess.feedItems+" bag="+nextAccess.bag+" actions="+nextAccess.actions
                        +" phase="+next.status().get("phase")+" reason="+next.status().get("reason"));
    }

    private static void partialCandidateStockCompletesRemainingRunsFromUpstream()throws Exception {
        Endpoint producerInput=Endpoint.inventory("world",0,10,4,0,64,10,1),producerOutput=Endpoint.inventory("world",0,10,4,0,64,11,2);
        Endpoint consumerInput=Endpoint.inventory("world",0,12,4,0,64,12,1),consumerOutput=Endpoint.inventory("world",0,12,4,0,64,13,2);
        ExecutionPlan.Node consumer=new ExecutionPlan.Node(0,"partial-stock-consumer","product",2,1,
                Collections.singletonMap("representative",1L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList(1),true);
        ExecutionPlan.Node producer=new ExecutionPlan.Node(1,"partial-stock-producer","B",1,1,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("partial-candidate-runtime",Arrays.asList(consumer,producer),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("producer-input",SerialRoute.Kind.ITEM_INPUT,"raw",1,producerInput,null),
                new SerialRoute.Node("producer-output",SerialRoute.Kind.ITEM_OUTPUT,"B",1,producerOutput,null),
                new SerialRoute.Node("consumer-input",SerialRoute.Kind.ITEM_INPUT,"representative",1,consumerInput,null),
                new SerialRoute.Node("consumer-output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,consumerOutput,null));
        Map<String,SerialRecipeConfiguration.Capacity> producerCapacities=new LinkedHashMap<>();
        producerCapacities.put(SerialRecipeConfiguration.itemKey(producerInput,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        producerCapacities.put(SerialRecipeConfiguration.itemKey(producerOutput,"B"),SerialRecipeConfiguration.Capacity.item(64,64));
        Map<String,SerialRecipeConfiguration.Capacity> consumerCapacities=new LinkedHashMap<>();
        consumerCapacities.put(SerialRecipeConfiguration.itemKey(consumerInput,"representative"),SerialRecipeConfiguration.Capacity.item(64,64));
        consumerCapacities.put(SerialRecipeConfiguration.alternativeItemKey(consumerInput,"representative","A"),SerialRecipeConfiguration.Capacity.item(64,64));
        consumerCapacities.put(SerialRecipeConfiguration.alternativeItemKey(consumerInput,"representative","B"),SerialRecipeConfiguration.Capacity.item(64,64));
        consumerCapacities.put(SerialRecipeConfiguration.itemKey(consumerOutput,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group producerGroup=new SerialRecipeConfiguration.Group(1,producer.recipeKey,
                Arrays.asList("producer-input","producer-output"),producerCapacities,Collections.singletonMap("B",1L),Collections.emptyMap());
        SerialRecipeConfiguration.Group consumerGroup=new SerialRecipeConfiguration.Group(0,consumer.recipeKey,
                Arrays.asList("consumer-input","consumer-output"),consumerCapacities,Collections.singletonMap("product",1L),Collections.emptyMap());
        List<SerialRecipeConfiguration.SlotCandidates> slots=Collections.singletonList(
                new SerialRecipeConfiguration.SlotCandidates(0,"consumer-input",true,false,consumerInput,null,Arrays.asList(
                        new SerialRecipeConfiguration.Candidate(false,"A",1,"PLAYER",true),
                        new SerialRecipeConfiguration.Candidate(false,"B",1,"UPSTREAM",true))));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(producerGroup,consumerGroup),slots));
        Map<String,Long> items=new LinkedHashMap<>();items.put("A",1L);items.put("raw",1L);
        SerialRecipePlan.Result preflight=SerialRecipePlan.calculate(plan,route,items,Collections.emptyMap());
        check(preflight.missing.isEmpty()&&preflight.runs.getOrDefault(0,0L)==2L&&preflight.runs.getOrDefault(1,0L)==1L,
                "部分A现货与B生产计划的计算阶段应完整 missing="+preflight.missing.stream().map(value->value.identity+"/"+value.amount+"/"+value.routeNodeId).collect(java.util.stream.Collectors.toList())
                        +" runs="+preflight.runs+" deps="+preflight.slotInputDependencies.size());
        FakeAccess access=new FakeAccess();access.recipeProduction=true;
        access.bag.set(0,stack("A",1));access.bag.set(1,stack("raw",1));
        access.recipeOutputs.put(producerInput.physicalSlotId(),new FakeAccess.Produced("B",producerOutput));
        access.recipeOutputs.put(consumerInput.physicalSlotId(),new FakeAccess.Produced("product",consumerOutput));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"partial-stock",null));
        for(int tick=0;tick<600&&run.running();tick++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))&&access.feedItems.equals(Arrays.asList("raw","A","B"))
                        &&access.recipeFeeds.equals(Arrays.asList(1,1,1)),
                "一个A现货批次先于B上游缺量批次执行，两个配方run均按冻结候选投料 feeds="+access.feedItems
                        +" phase="+run.status().get("phase")+" reason="+run.status().get("reason")
                        +" missing="+(run.missing()==null?null:run.missing().identity+"/"+run.missing().amount)
                        +" preRuns="+preflight.runs+" preDeps="+preflight.slotInputDependencies.size()
                        +" actions="+access.actions+" feeds="+access.recipeFeeds);
        check(access.actions.equals(Arrays.asList("FEED","COLLECT","FEED","COLLECT","FEED","COLLECT"))
                        &&access.bag.stream().anyMatch(value->"product".equals(value.item)&&value.count==2),
                "部分现货与上游候选各只真实搬运一次，最终输出按目标收齐 actions="+access.actions);
    }

    private static void separateSlotCandidatesExecuteFromDifferentProducers()throws Exception {
        Endpoint sourceA=Endpoint.inventory("world",0,20,4,0,64,20,1),outputA=Endpoint.inventory("world",0,20,4,0,64,21,2);
        Endpoint sourceB=Endpoint.inventory("world",0,22,4,0,64,22,1),outputB=Endpoint.inventory("world",0,22,4,0,64,23,2);
        Endpoint inputA=Endpoint.inventory("world",0,24,4,0,64,24,1),inputB=Endpoint.inventory("world",0,24,4,0,64,25,1);
        Endpoint finalOutput=Endpoint.inventory("world",0,24,4,0,64,26,2);
        Map<String,Long> consumerInputs=new LinkedHashMap<>();consumerInputs.put("representative-a",1L);consumerInputs.put("representative-b",1L);
        ExecutionPlan.Node consumer=new ExecutionPlan.Node(0,"two-producer-consumer","final",1,1,
                consumerInputs,Collections.emptyMap(),Collections.emptyMap(),Arrays.asList(1,2),true);
        ExecutionPlan.Node producerA=new ExecutionPlan.Node(1,"producer-a","A",1,1,
                Collections.singletonMap("raw-a",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node producerB=new ExecutionPlan.Node(2,"producer-b","B",1,1,
                Collections.singletonMap("raw-b",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("two-producer-slot-runtime",Arrays.asList(consumer,producerA,producerB),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("source-a",SerialRoute.Kind.ITEM_INPUT,"raw-a",1,sourceA,null),
                new SerialRoute.Node("output-a",SerialRoute.Kind.ITEM_OUTPUT,"A",1,outputA,null),
                new SerialRoute.Node("source-b",SerialRoute.Kind.ITEM_INPUT,"raw-b",1,sourceB,null),
                new SerialRoute.Node("output-b",SerialRoute.Kind.ITEM_OUTPUT,"B",1,outputB,null),
                new SerialRoute.Node("input-a",SerialRoute.Kind.ITEM_INPUT,"representative-a",1,inputA,null),
                new SerialRoute.Node("input-b",SerialRoute.Kind.ITEM_INPUT,"representative-b",1,inputB,null),
                new SerialRoute.Node("final-output",SerialRoute.Kind.ITEM_OUTPUT,"final",1,finalOutput,null));
        Map<String,SerialRecipeConfiguration.Capacity> capA=new LinkedHashMap<>();
        capA.put(SerialRecipeConfiguration.itemKey(sourceA,"raw-a"),SerialRecipeConfiguration.Capacity.item(64,64));
        capA.put(SerialRecipeConfiguration.itemKey(outputA,"A"),SerialRecipeConfiguration.Capacity.item(64,64));
        Map<String,SerialRecipeConfiguration.Capacity> capB=new LinkedHashMap<>();
        capB.put(SerialRecipeConfiguration.itemKey(sourceB,"raw-b"),SerialRecipeConfiguration.Capacity.item(64,64));
        capB.put(SerialRecipeConfiguration.itemKey(outputB,"B"),SerialRecipeConfiguration.Capacity.item(64,64));
        Map<String,SerialRecipeConfiguration.Capacity> consumerCaps=new LinkedHashMap<>();
        consumerCaps.put(SerialRecipeConfiguration.itemKey(inputA,"representative-a"),SerialRecipeConfiguration.Capacity.item(64,64));
        consumerCaps.put(SerialRecipeConfiguration.alternativeItemKey(inputA,"representative-a","A"),SerialRecipeConfiguration.Capacity.item(64,64));
        consumerCaps.put(SerialRecipeConfiguration.itemKey(inputB,"representative-b"),SerialRecipeConfiguration.Capacity.item(64,64));
        consumerCaps.put(SerialRecipeConfiguration.alternativeItemKey(inputB,"representative-b","B"),SerialRecipeConfiguration.Capacity.item(64,64));
        consumerCaps.put(SerialRecipeConfiguration.itemKey(finalOutput,"final"),SerialRecipeConfiguration.Capacity.item(64,64));
        List<SerialRecipeConfiguration.Group> groups=Arrays.asList(
                new SerialRecipeConfiguration.Group(1,producerA.recipeKey,Arrays.asList("source-a","output-a"),capA,Collections.singletonMap("A",1L),Collections.emptyMap()),
                new SerialRecipeConfiguration.Group(2,producerB.recipeKey,Arrays.asList("source-b","output-b"),capB,Collections.singletonMap("B",1L),Collections.emptyMap()),
                new SerialRecipeConfiguration.Group(0,consumer.recipeKey,Arrays.asList("input-a","input-b","final-output"),consumerCaps,Collections.singletonMap("final",1L),Collections.emptyMap()));
        List<SerialRecipeConfiguration.SlotCandidates> candidates=Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(0,"input-a",true,false,inputA,null,Arrays.asList(
                        new SerialRecipeConfiguration.Candidate(false,"representative-a",1,"NEI",true),
                        new SerialRecipeConfiguration.Candidate(false,"A",1,"UPSTREAM",true))),
                new SerialRecipeConfiguration.SlotCandidates(0,"input-b",true,false,inputB,null,Arrays.asList(
                        new SerialRecipeConfiguration.Candidate(false,"representative-b",1,"NEI",true),
                        new SerialRecipeConfiguration.Candidate(false,"B",1,"UPSTREAM",true))));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups,candidates));
        FakeAccess access=new FakeAccess();access.recipeProduction=true;
        access.bag.set(0,stack("raw-a",1));access.bag.set(1,stack("raw-b",1));
        access.recipeOutputs.put(sourceA.physicalSlotId(),new FakeAccess.Produced("A",outputA));
        access.recipeOutputs.put(sourceB.physicalSlotId(),new FakeAccess.Produced("B",outputB));
        access.recipeOutputs.put(inputA.physicalSlotId(),new FakeAccess.Produced("final",finalOutput));
        access.recipeOutputs.put(inputB.physicalSlotId(),new FakeAccess.Produced("final",finalOutput));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"two-producer-slots",null));
        for(int tick=0;tick<600&&run.running();tick++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))&&access.feedItems.equals(Arrays.asList("raw-a","raw-b","A","B"))
                        &&access.recipeFeeds.equals(Arrays.asList(1,1,1,1)),
                "两个物理输入槽分别等待不同上游并按冻结候选执行 feeds="+access.feedItems+" phase="+run.status().get("phase")
                        +" reason="+run.status().get("reason")+" actions="+access.actions);

        FakeAccess unknownSecondProducer=new FakeAccess();unknownSecondProducer.recipeProduction=true;
        unknownSecondProducer.recipeOutputs.putAll(access.recipeOutputs);
        unknownSecondProducer.bag.set(0,stack("raw-a",1));unknownSecondProducer.bag.set(1,stack("raw-b",1));
        unknownSecondProducer.failCollectAfterMutation=true;unknownSecondProducer.failCollectFrom=outputB;
        SerialRouteRun interrupted=new SerialRouteRun(route,new SerialRouteWorldPort(unknownSecondProducer,
                ()->unknownSecondProducer.sequence,route,plan,"two-producer-unknown",null));
        for(int tick=0;tick<500&&interrupted.running();tick++){unknownSecondProducer.sequence++;interrupted.tick();}
        check("BLOCKED".equals(interrupted.status().get("phase"))
                        &&unknownSecondProducer.actions.equals(Arrays.asList("FEED","COLLECT","FEED","COLLECT"))
                        &&unknownSecondProducer.feedItems.equals(Arrays.asList("raw-a","raw-b"))
                        &&unknownSecondProducer.collectedSources.size()==2
                        &&unknownSecondProducer.collectedSources.get(0).toData().equals(outputA.toData())
                        &&unknownSecondProducer.collectedSources.get(1).toData().equals(outputB.toData())
                        &&unknownSecondProducer.bag.stream().anyMatch(stack->"A".equals(stack.item)&&stack.count==1)
                        &&unknownSecondProducer.bag.stream().anyMatch(stack->"B".equals(stack.item)&&stack.count==1)
                        &&unknownSecondProducer.failedCollectJournalBeforeTransfer!=null
                        &&Arrays.equals(unknownSecondProducer.failedCollectJournalBeforeTransfer,Files.readAllBytes(unknownSecondProducer.file))
                        &&SerialRuntimeJournal.needsReview(unknownSecondProducer.file,"world"),
                "第二上游输出回执 UNKNOWN 时保留两份实物和 WAL，不能启动双槽下游 status="+interrupted.status()
                        +" actions="+unknownSecondProducer.actions+" feeds="+unknownSecondProducer.feedItems
                        +" attempted="+unknownSecondProducer.attemptedFeedItems+" collected="+unknownSecondProducer.collectedSources
                        +" values="+unknownSecondProducer.values+" bag="+unknownSecondProducer.bag);
        byte[] unknownJournal=unknownSecondProducer.failedCollectJournalBeforeTransfer;
        for(int tick=0;tick<10;tick++){unknownSecondProducer.sequence++;interrupted.tick();}
        check(!interrupted.running()&&unknownSecondProducer.actions.equals(Arrays.asList("FEED","COLLECT","FEED","COLLECT"))
                        &&Arrays.equals(unknownJournal,Files.readAllBytes(unknownSecondProducer.file))
                        &&SerialRuntimeJournal.needsReview(unknownSecondProducer.file,"world"),
                "多生产者 UNKNOWN 后同一运行不能重试动作，旧 WAL 字节保持不变");
    }

    private static void unconfiguredOutputInOneSlotDoesNotBlockOtherAuthorizedOutput()throws Exception {
        Endpoint input=IN.inventorySlot(8,3,1),blocked=IN.inventorySlot(8,4,1),available=IN.inventorySlot(8,5,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"partial-configured-outputs","product",4,4,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,true);
        ExecutionPlan plan=ExecutionPlan.compile("partial-configured-outputs",Collections.singletonList(recipe),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null),
                new SerialRoute.Node("blocked-output",SerialRoute.Kind.ITEM_OUTPUT,"product",2,blocked,null),
                new SerialRoute.Node("available-output",SerialRoute.Kind.ITEM_OUTPUT,"product",2,available,null));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(input,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(blocked,"product"),SerialRecipeConfiguration.Capacity.item(64,2));
        capacities.put(SerialRecipeConfiguration.itemKey(available,"product"),SerialRecipeConfiguration.Capacity.item(64,2));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Arrays.asList("input","blocked-output","available-output"),capacities,
                Collections.singletonMap("product",4L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRecipePlan.calculate(plan,route,Collections.singletonMap("raw",1L),Collections.emptyMap());
        FakeAccess access=new FakeAccess();access.autoProduce=false;access.recipeProduction=true;access.recipeOutput=available;
        access.recipeOutputCount=2;
        access.values.put(blocked.physicalSlotId(),new Stack("unconfigured-byproduct",1,64,2));
        access.values.put(available.physicalSlotId(),new Stack(null,0,64,2));access.bag.set(0,stack("raw",1));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<240&&run.running();tick++){access.sequence++;run.tick();}
        check(run.running()&&"NODE".equals(run.status().get("phase"))&&"blocked-output".equals(run.status().get("nodeId"))
                        &&Boolean.TRUE.equals(run.status().get("waiting"))&&!port.hasPending()
                        &&!SerialRuntimeJournal.needsReview(access.file,"world")
                        &&access.actions.equals(Arrays.asList("COLLECT","FEED","COLLECT"))
                        &&access.collectedSources.size()==2&&access.collectedSources.get(0).toData().equals(blocked.toData())
                        &&access.collectedSources.get(1).toData().equals(available.toData())
                        &&access.read(blocked).count==0&&access.read(available).count==0
                        &&access.bag.stream().filter(stack->"product".equals(stack.item)).mapToInt(stack->stack.count).sum()==2,
                "清空任务外物品后先收取另一授权槽，再回到原槽等待缺量，不能提前结束或重投 phase="+run.status()+" actions="+access.actions);
        access.put(blocked,"product",2);
        for(int tick=0;tick<240&&run.running();tick++){access.sequence++;run.tick();}
        String reason=String.valueOf(run.status().get("reason"));
        check("COMPLETED".equals(run.status().get("phase"))
                        &&!port.hasPending()&&!SerialRuntimeJournal.needsReview(access.file,"world")
                        &&access.actions.equals(Arrays.asList("COLLECT","FEED","COLLECT","COLLECT"))
                        &&access.collectedSources.size()==3&&access.collectedSources.get(2).toData().equals(blocked.toData())
                        &&access.values.get(blocked.physicalSlotId()).count==0
                        &&access.bag.stream().anyMatch(stack->"unconfigured-byproduct".equals(stack.item))
                        &&access.bag.stream().filter(stack->"product".equals(stack.item)).mapToInt(stack->stack.count).sum()==4
                        &&!reason.contains("unconfigured-byproduct")&&!reason.contains("输出槽发现未配置物品"),
                "迟到的目标产物实收后只完成一次，任务外物品不计目标 actions="+access.actions
                        +" collected="+access.collectedSources+" values="+access.values+" phase="+run.status());
    }

    private static void unconfiguredOutputInSharedCollectionDoesNotBlockOtherAuthorizedSlot()throws Exception {
        Endpoint input=IN.inventorySlot(8,3,1),blocked=IN.inventorySlot(8,4,1),available=IN.inventorySlot(8,5,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"partial-shared-outputs","product",4,4,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,true);
        ExecutionPlan plan=ExecutionPlan.compile("partial-shared-outputs",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node collection=SerialRoute.Node.collection("outputs",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"product",4)),Arrays.asList(blocked,available),
                Collections.emptyList()));
        List<SerialRoute.Node> nodes=Arrays.asList(new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null),collection);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(input,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(blocked,"product"),SerialRecipeConfiguration.Capacity.item(64,2));
        capacities.put(SerialRecipeConfiguration.itemKey(available,"product"),SerialRecipeConfiguration.Capacity.item(64,2));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Arrays.asList("input","outputs"),capacities,Collections.singletonMap("product",4L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(group)));
        FakeAccess access=new FakeAccess();access.autoProduce=false;access.recipeProduction=true;access.recipeOutput=available;
        access.recipeOutputCount=2;access.values.put(blocked.physicalSlotId(),new Stack("unconfigured-byproduct",1,64,2));
        access.values.put(available.physicalSlotId(),new Stack(null,0,64,2));access.bag.set(0,stack("raw",1));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int tick=0;tick<240&&run.running();tick++){access.sequence++;run.tick();}
        String reason=String.valueOf(run.status().get("reason"));
        check("NODE".equals(run.status().get("phase"))&&run.running()&&"outputs".equals(run.status().get("nodeId"))
                        &&access.actions.equals(Arrays.asList("COLLECT","FEED","COLLECT"))
                        &&access.collectedSources.size()==2&&access.collectedSources.get(0).toData().equals(blocked.toData())
                        &&access.collectedSources.get(1).toData().equals(available.toData())
                        &&access.values.get(blocked.physicalSlotId()).count==0
                        &&access.bag.stream().anyMatch(stack->"unconfigured-byproduct".equals(stack.item))
                        &&access.bag.stream().anyMatch(stack->"product".equals(stack.item))
                        &&!reason.contains("unconfigured-byproduct")&&!reason.contains("输出槽发现未配置物品"),
                "共享收货收走任务外输出并收取其余授权产物，仍等候正常目标缺量 phase="+run.status()+" actions="+access.actions);
        access.put(blocked,"product",2);
        for(int tick=0;tick<240&&run.running();tick++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("COLLECT","FEED","COLLECT","COLLECT"))
                        &&access.bag.stream().filter(stack->"product".equals(stack.item)).mapToInt(stack->stack.count).sum()==4
                        &&!SerialRuntimeJournal.needsReview(access.file,"world"),
                "共用收货实收迟到缺量后完成，原投料不重发 "+run.status());
    }

    private static void unexpectedOutputUsesConfiguredStorageWhenSpaceIsNeeded()throws Exception {
        String expected="configured-product",unexpected="unrelated-output";
        Endpoint input=IN.inventorySlot(8,3,1),output=IN.inventorySlot(8,4,1);
        Endpoint store=Endpoint.inventory("world",0,17,64,26,8,3,1);
        Endpoint storeBase=store.inventorySlot(3,0,store.side);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"output-storage","configured-product",1,1,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false);
        ExecutionPlan plan=ExecutionPlan.compile("output-storage",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null);
        SerialRoute.Node collect=new SerialRoute.Node("collect",SerialRoute.Kind.ITEM_OUTPUT,expected,1,output,null);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(input,"raw"),SerialRecipeConfiguration.Capacity.item(64,1));
        capacities.put(SerialRecipeConfiguration.itemKey(output,expected),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Arrays.asList("feed","collect"),capacities,Collections.singletonMap(expected,1L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(feed,collect))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRecipePlan.calculate(plan,route,Collections.singletonMap("raw",1L),Collections.emptyMap());
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(storeBase,3,Arrays.asList(1,2));
        FakeAccess access=new FakeAccess();access.autoProduce=false;
        access.values.put(input.physicalSlotId(),new Stack(null,0,64,1));
        // 保留已投料后背包仅腾出一个位置的场景。
        access.bag.set(0,new Stack("raw",1,64,1));
        for(int slot=1;slot<36;slot++){access.bag.set(slot,new Stack("private-"+slot,64,64,64));}
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        port.useStorage(new ChainStorage(Collections.singletonList(saved),true));
        port.manageSpace(new BackpackLedger());
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<100&&run.running()&&!access.actions.contains("FEED");tick++){access.sequence++;run.tick();}
        check(access.actions.contains("FEED"),"先完成输入，随后出现意外产物");
        access.values.put(output.physicalSlotId(),new Stack(unexpected,3,64,64));
        access.checkBackpackCurrent=true;access.sliceFullBag=true;
        for(int tick=0;tick<400&&run.running()&&access.read(output).count>0;tick++){
            if(access.carrierSlice==1){
                // 此节点此前曾有一笔明确未执行的候选，仍须同时丢弃背包及其流体分片。
                java.lang.reflect.Field changes=SerialRouteWorldPort.class.getDeclaredField("preWriteChanges");
                changes.setAccessible(true);changes.setInt(port,1);
            }
            access.bag.set(35,new Stack("private-timer-"+tick,64,64,64));
            access.sequence++;run.tick();
        }
        long stored=0;
        for(int slot=1;slot<=2;slot++){
            Stack value=access.values.get(store.inventorySlot(3,slot,store.side).physicalSlotId());
            if(value!=null&&unexpected.equals(value.item)){stored+=value.count;}
        }
        check(run.running()&&stored==2&&access.read(output).count==0
                        &&Collections.frequency(access.actions,"DEPOSIT")==2
                        &&access.actions.stream().filter("COLLECT"::equals).count()==3,
                "背包空间不足时只在确需腾位后把已收任务外产物存入授权仓位 actions="
                        +access.actions+" stored="+stored+" output="+access.read(output).count+" phase="+run.status());
        check(!access.values.containsKey(storeBase.physicalSlotId())
                        &&access.bag.subList(1,36).stream().allMatch(stack->stack.item.startsWith("private-")&&stack.count==64),
                "只使用已指定的共享仓位，私人堆不动");
        access.put(output,expected,1);
        for(int tick=0;tick<300&&run.running();tick++){access.sequence++;run.tick();}
        stored=0;
        for(int slot=1;slot<=2;slot++){
            Stack value=access.values.get(store.inventorySlot(3,slot,store.side).physicalSlotId());
            if(value!=null&&unexpected.equals(value.item)){stored+=value.count;}
        }
        check("COMPLETED".equals(run.status().get("phase"))&&stored==3
                        &&access.bag.stream().anyMatch(stack->expected.equals(stack.item)&&stack.count==1)
                        &&Collections.frequency(access.actions,"DEPOSIT")==3
                        &&!SerialRuntimeJournal.needsReview(access.file,"world"),
                "后续收货腾位才存入第三件任务外物品，且目标产物按自身身份确认 "+run.status()+" actions="+access.actions);
    }

    private static void otherFluidDoesNotBlockAdjacentOutput()throws Exception {
        String water="5:water:null";
        GenericFluidPort.Address a=new GenericFluidPort.Address("world",0,8,4,1,1);
        GenericFluidPort.Address b=new GenericFluidPort.Address("world",0,9,4,1,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"two-outputs",water,2000,2000,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.FLUID_MB,true);
        ExecutionPlan plan=ExecutionPlan.compile("two-outputs",Collections.singletonList(recipe),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"raw",1,IN,null),
                new SerialRoute.Node("first",SerialRoute.Kind.FLUID_OUTPUT,water,1000,null,a),
                new SerialRoute.Node("second",SerialRoute.Kind.FLUID_OUTPUT,water,1000,null,b));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(IN,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        for(GenericFluidPort.Address port:Arrays.asList(a,b)){
            capacities.put(SerialRecipeConfiguration.fluidKey(port,water),SerialRecipeConfiguration.Capacity.fluid(1000));
        }
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Arrays.asList("feed","first","second"),capacities,Collections.emptyMap(),Collections.singletonMap(water,2000L));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        FakeAccess access=new FakeAccess();access.autoProduce=false;access.realFluid=true;access.combinationCarriers=true;
        access.fluidByPort=new LinkedHashMap<>();access.fluidTankCapacity=1000;
        access.bag.set(0,stack("raw",1));access.fluidTotals=Collections.emptyMap();
        for(int i=1;i<=3;i++){
            access.bag.set(i,stack("empty",1));access.carrierCapacities.put(i,i==1?500:1000);access.fixedCarriers.add(i);
        }
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int tick=0;tick<400&&run.running();tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            if(access.actions.contains("FEED")&&access.fluidByPort.isEmpty()){
                access.fluidByPort.put(a.x,500);access.fluidByPort.put(b.x,1000);access.fluidName="saltwater";
            }
            if(access.fluidWrites>0){access.fluidName="water";}
            access.sequence++;run.tick();
        }
        check(access.drainedPorts.equals(Arrays.asList(a.x,b.x))&&"first".equals(run.status().get("nodeId"))
                &&Boolean.TRUE.equals(run.status().get("waiting"))&&access.actions.equals(Collections.singletonList("FEED")),
                "投后异液清空再取相邻出口，回来等待原目标 "+run.status()+" "+access.drainedPorts);
        access.fluidByPort.put(a.x,1000);
        for(int tick=0;tick<200&&run.running();tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.fluidTotals=Collections.singletonMap(water,2000L-access.fluidByPort.get(a.x));
            access.sequence++;run.tick();
        }
        check("COMPLETED".equals(run.status().get("phase"))&&access.drainedPorts.equals(Arrays.asList(a.x,b.x,a.x))
                &&access.actions.equals(Collections.singletonList("FEED")),"只收两份目标，异液不推进本批 "+run.status());
    }

    private enum OldLiquid { RECEIPT, BEFORE_FEED, COUNTED, AFTER_SCAN, UNKNOWN, OLD_CIRCUIT, UNKNOWN_CIRCUIT, BUSY_AFTER_CLEAR }
    private static void occupiedFluidOutputIsRecovered()throws Exception {
        for(boolean shared:new boolean[]{false,true}){
            for(OldLiquid scenario:OldLiquid.values()){collectOldLiquid(shared,scenario);}
            checkFluidOutputOccupancy(shared,false,false);
            checkFluidOutputOccupancy(shared,true,true);
        }
    }
    private static void collectOldLiquid(boolean shared,OldLiquid scenario)throws Exception {
        boolean feed=scenario!=OldLiquid.RECEIPT,unknown=scenario==OldLiquid.UNKNOWN;
        boolean late=scenario==OldLiquid.AFTER_SCAN,same=late||scenario==OldLiquid.COUNTED;
        boolean busyAfterClear=scenario==OldLiquid.BUSY_AFTER_CLEAR;
        boolean oldCircuit=scenario==OldLiquid.OLD_CIRCUIT||scenario==OldLiquid.UNKNOWN_CIRCUIT||busyAfterClear;
        String water="5:water:null";
        GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,8,4,1,1);
        SerialRoute.Node input=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"material",1,IN,null);
        SerialRoute.Node output=shared?SerialRoute.Node.collection("water-output",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(true,water,1000)),Collections.emptyList(),Collections.singletonList(tank)))
                :new SerialRoute.Node("water-output",SerialRoute.Kind.FLUID_OUTPUT,water,1000,null,tank);
        String key=oldCircuit?"{\"handlerName\":\"gt.recipe.largechemicalreactor\",\"ingredients\":["
                +"{\"Count\":1,\"Damage\":2633,\"strId\":\"gregtech:gt.metaitem.01\"}],"
                +"\"result\":{\"Count\":\"0L\",\"neiFluidName\":\"water\"}}":"fluid-cleanup";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,key,water,same&&!late?1500:1000,1000,
                feed?Collections.singletonMap("material",1L):Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB,!feed);
        ExecutionPlan plan=ExecutionPlan.compile("fluid-cleanup",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        if(feed){capacities.put(SerialRecipeConfiguration.itemKey(IN,"material"),SerialRecipeConfiguration.Capacity.item(64,64));}
        capacities.put(SerialRecipeConfiguration.fluidKey(tank,water),SerialRecipeConfiguration.Capacity.fluid(4000));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                feed?Arrays.asList(input.id,output.id):Collections.singletonList(output.id),capacities,Collections.emptyMap(),Collections.singletonMap(water,1000L));
        SerialRoute route=new SerialRoute("world",PLAYER,0,feed?Arrays.asList(input,output):Collections.singletonList(output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();
        access.autoProduce=false;access.combinationCarriers=true;access.fluidAmount=late?0:same?500:1500;
        access.fluidName=same?"water":"saltwater";access.failCarrierReplace=unknown;
        if(feed){access.bag.set(0,stack("material",1));}
        access.bag.set(2,stack("empty",1));access.carrierCapacities.put(2,same?500:1000);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        if(oldCircuit){
            Endpoint bus=Endpoint.block("world",0,IN.x,IN.y,IN.z,GtVirtualCircuit.ADAPTER,1,0,-1);
            access.circuitFixture=new CircuitTestFixture();
            access.circuitFixture.setting=24;
            access.circuitFixture.throwAfterSet=scenario==OldLiquid.UNKNOWN_CIRCUIT;
            port.guard=new MachineGuard("output-cleanup",(r,parts,ownership,selectedRecipe)->{
                boolean hasCircuit=access.circuitFixture.setting!=0;
                boolean busy=busyAfterClear&&!hasCircuit;
                return new MachineIsolation.Result(Collections.singleton("bus"),false,busy,false,
                        busy?"机器正在加工":hasCircuit?"机器仍留有编程电路，本配方未配置切换":"",
                        hasCircuit?Collections.singletonList(bus):Collections.emptyList());
            });
        }
        SerialRouteRun run=new SerialRouteRun(route,port);
        int clearReceiptWaits=0;
        for(int tick=0;tick<180&&run.running()&&access.fluidWrites<1;tick++){
            if(late&&"feed".equals(run.status().get("nodeId"))){access.fluidAmount=500;}
            if(access.fluidGate!=null){
                Object receipt=access.durable.get("receipt");
                Object request=receipt instanceof Map<?,?>?((Map<?,?>)receipt).get("request"):null;
                boolean circuitReceipt=request instanceof Map<?,?>&&"GT_VIRTUAL_CIRCUIT".equals(((Map<?,?>)request).get("kind"));
                if(circuitReceipt&&clearReceiptWaits++<3){
                    check(access.circuitFixture.setCalls==1&&access.fluidWrites==0&&access.actions.isEmpty(),
                            "等待电路回执落盘时不抽液、不投料、不再清电");
                }else{access.fluidGate.complete(null);}
            }
            access.sequence++;run.tick();
        }
        if(scenario==OldLiquid.UNKNOWN_CIRCUIT){
            check("BLOCKED".equals(run.status().get("phase"))&&access.circuitFixture.setCalls==1
                    &&access.fluidWrites==0&&access.fluidAmount==1500&&access.actions.isEmpty()
                    &&SerialRuntimeJournal.needsReview(access.file,"world"),"电路写后未知不排旧液、不投料、不重发 "+run.status());
            return;
        }
        if(busyAfterClear){
            check("BLOCKED".equals(run.status().get("phase"))&&access.circuitFixture.setCalls==1
                    &&String.valueOf(run.status().get("reason")).contains("机器正在加工")
                    &&!String.valueOf(run.status().get("reason")).contains("旧编程电路未清空")
                    &&access.fluidWrites==0&&access.actions.isEmpty()&&!SerialRuntimeJournal.needsReview(access.file,"world"),
                    "清电已确认后的忙碌阻断保留真实原因，不抽旧液、不投料 "+run.status());
            return;
        }
        if(oldCircuit){
            check(access.circuitFixture.setCalls==1&&access.circuitFixture.setting==0
                    &&clearReceiptWaits>=4&&access.fluidWrites==1,"先确认清空 24 号电路，再抽出旧液 "+run.status());
        }
        check(access.fluidWrites==1&&access.fluidAmount==(same?0:500)&&access.actions.isEmpty()
                &&(same?water:"9:saltwater:null").equals(access.lastDrainedIdentity),
                "先用已有容器取回旧液，未确认前不投料、不计新产量 "+shared+"/"+feed+"/"+same+" "+run.status());
        if(unknown){
            for(int tick=0;tick<100&&run.running();tick++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;run.tick();
            }
            check("BLOCKED".equals(run.status().get("phase"))&&access.fluidWrites==1&&access.actions.isEmpty()
                    &&SerialRuntimeJournal.needsReview(access.file,"world"),"清槽回执不明时保留待核对记录，禁止重抽和投料 "+run.status());
            return;
        }
        if(!same){access.bag.set(5,stack("empty",1));access.carrierCapacities.put(5,500);}
        for(int tick=0;tick<200&&run.running();tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            if(same){access.fluidTotals=Collections.singletonMap(water,500L);}
            access.sequence++;run.tick();
            if(!access.actions.isEmpty()){check(access.fluidAmount==0,"投料前已取回异液");}
            if(Boolean.TRUE.equals(run.status().get("waiting"))){break;}
        }
        check(run.running()&&Boolean.TRUE.equals(run.status().get("waiting"))&&access.fluidAmount==0
                &&access.fluidWrites==(same?1:2)&&access.actions.size()==(feed?1:0),
                "旧液收完后仍等待本批目标，未重复投料 "+run.status());
        access.fluidName="water";access.fluidAmount=1000;
        access.bag.set(6,stack("empty",1));access.carrierCapacities.put(6,1000);
        for(int tick=0;tick<200&&run.running();tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.fluidTotals=Collections.singletonMap(water,(same?1500L:1000L)-access.fluidAmount);
            access.sequence++;run.tick();
        }
        check("COMPLETED".equals(run.status().get("phase"))&&access.fluidAmount==0&&water.equals(access.lastDrainedIdentity)
                &&access.fluidWrites==(same?2:3)&&access.actions.size()==(feed?1:0)&&!SerialRuntimeJournal.needsReview(access.file,"world"),
                "只计实际收货并正常完成，无遗留写前动作 "+run.status());
    }
    private static void checkFluidOutputOccupancy(boolean shared,boolean allowed,boolean empty)throws Exception {
        String water="5:water:null";
        GenericFluidPort.Address endpoint=new GenericFluidPort.Address("world",0,8,4,1,1);
        SerialRoute.Node output=shared?SerialRoute.Node.collection("water-output",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(true,water,1000)),Collections.emptyList(),Collections.singletonList(endpoint)))
                :new SerialRoute.Node("water-output",SerialRoute.Kind.FLUID_OUTPUT,water,1000,null,endpoint);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"partial-fluid-output",water,1000,1000,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.FLUID_MB,true);
        ExecutionPlan plan=ExecutionPlan.compile("partial-fluid-output",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.fluidKey(endpoint,water),SerialRecipeConfiguration.Capacity.fluid(4000));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Collections.singletonList(output.id),capacities,Collections.emptyMap(),Collections.singletonMap(water,1000L));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(group)));
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();
        java.lang.reflect.Constructor<GenericFluidPort.Observation> constructor=GenericFluidPort.Observation.class.getDeclaredConstructor(
                GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class,boolean.class,int.class);
        constructor.setAccessible(true);
        access.fluid=constructor.newInstance(endpoint,Arrays.asList(access.fluidTank("otherinput",3000,4000),
                access.fluidTank("saltwater",empty?0:1000,4000)),water,false,allowed,false,1);
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int tick=0;tick<100&&run.running();tick++){access.sequence++;run.tick();}
        if(empty){
            check(Boolean.TRUE.equals(run.status().get("waiting"))&&access.fluidWrites==0,"旁路输入液格不占用输出 "+run.status());
            return;
        }
        check("BLOCKED".equals(run.status().get("phase"))&&access.fluidWrites==0
                        &&String.valueOf(run.status().get("reason")).contains("saltwater")
                        &&!String.valueOf(run.status().get("reason")).contains("otherinput")
                        &&String.valueOf(run.status().get("reason")).contains(endpoint.physicalOwnerId()),
                "无法核验异液取出权限时保留在授权输出槽，报告实际身份和端点 "+run.status());
    }

    private static void candidateOutputUnknownBlocksRestart()throws Exception {
        String preferred="candidate-a",actual="candidate-b";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"candidate-output-unknown",preferred,2,2,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),2,false,Collections.emptyMap(),Collections.emptyMap(),
                Arrays.asList(preferred,actual));
        ExecutionPlan plan=ExecutionPlan.compile("candidate-output-unknown",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node output=new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,preferred,2,OUT,null);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(OUT,preferred),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(OUT,actual),SerialRecipeConfiguration.Capacity.item(64,64));
        Map<String,Long> outputVector=new LinkedHashMap<>();outputVector.put(preferred,2L);outputVector.put(actual,2L);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Collections.singletonList(output.id),capacities,outputVector,Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        FakeAccess access=new FakeAccess();access.autoProduce=false;access.failCollectAfterMutation=true;
        SerialRouteRun first=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int tick=0;tick<40&&"GOAL".equals(first.status().get("phase"));tick++){access.sequence++;first.tick();}
        access.put(OUT,actual,2);
        for(int tick=0;tick<120&&first.running();tick++){access.sequence++;first.tick();}
        check("BLOCKED".equals(first.status().get("phase"))&&SerialRuntimeJournal.needsReview(access.file,"world")
                        &&access.actions.stream().filter("COLLECT"::equals).count()==1
                        &&access.bag.stream().anyMatch(stack->actual.equals(stack.item)&&stack.count==2),
                "候选收货效果未知时保留旧请求与实际库存，不伪造回执");
        access.earlierBatch=access.file;
        SerialRouteRun restarted=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int tick=0;tick<120&&restarted.running();tick++){access.sequence++;restarted.tick();}
        check("COMPLETED".equals(restarted.status().get("phase"))&&access.actions.stream().filter("COLLECT"::equals).count()==1
                        &&SerialRuntimeJournal.needsReview(access.file,"world"),
                "新运行只按现场已收候选库存满足目标，旧 UNKNOWN 记录保留且不重复搬运");
    }

    private static void otherRecipeStockInSameOutputSlot()throws Exception {
        Endpoint slot=Endpoint.inventory("world",0,14,64,20,8,7,1);
        String current="dense-obsidian-plate",previous="double-dark-steel-plate";
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(String identity:Arrays.asList(current,previous)){
            int id=recipes.size();
            long amount=id+1;
            recipes.add(new ExecutionPlan.Node(id,"press-"+id,identity,amount,amount,
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true));
            nodes.add(new SerialRoute.Node("out-"+id,SerialRoute.Kind.ITEM_OUTPUT,identity,amount,slot,null));
            groups.add(new SerialRecipeConfiguration.Group(id,recipes.get(id).recipeKey,Collections.singletonList(nodes.get(id).id),
                    Collections.singletonMap(SerialRecipeConfiguration.itemKey(slot,identity),SerialRecipeConfiguration.Capacity.item(64,64)),
                    Collections.singletonMap(identity,amount),Collections.emptyMap()));
        }
        ExecutionPlan plan=ExecutionPlan.compile("same-output",recipes,Arrays.asList(0,1));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        FakeAccess access=new FakeAccess();access.autoProduce=false;access.put(slot,previous,2);
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int tick=0;tick<120&&run.running();tick++){access.sequence++;run.tick();}
        check(run.running()&&Boolean.TRUE.equals(run.status().get("waiting"))&&"out-0".equals(run.status().get("nodeId"))
                &&access.actions.equals(Collections.singletonList("COLLECT"))&&access.read(slot).count==0
                &&access.bag.stream().anyMatch(stack->previous.equals(stack.item)&&stack.count==2),
                "同槽另一配方的双重玄钢板计现货，不抵扣致密黑曜石板 "+run.status()+" "+access.actions);
        access.put(slot,current,1);
        for(int tick=0;tick<120&&run.running();tick++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("COLLECT","COLLECT"))
                &&access.bag.stream().anyMatch(stack->current.equals(stack.item)&&stack.count==1)
                &&!SerialRuntimeJournal.needsReview(access.file,"world"),
                "实际收齐本配方后不再次索取另一配方的已收库存 "+run.status()+" "+access.actions);
    }

    private static void splitOutputReservations(){
        ChainStock.Bag parent=new ChainStock.Bag(),first=new ChainStock.Bag();
        String slot=OUT.stockSlotId(),item="foil";
        parent.holdItem(slot,item,6);
        first.copyFrom(parent);first.holdItem(slot,item,16);
        ChainStock.Bag second=first.storageAfter(parent);
        Set<ChainStock.Bag> views=new LinkedHashSet<>(Arrays.asList(parent,first,second));
        ChainStock.Bag.relocateItems(views,slot,item,13,9);
        check(first.items.get(item)==9L&&first.heldItem(slot,item)==13L
                &&parent.items.getOrDefault(item,0L)+second.items.getOrDefault(item,0L)==9L
                &&parent.heldItem(slot,item)+second.heldItem(slot,item)==13L,"分次搬运只迁移实际收到的独立份额，副本不重复");
        ChainStock.Bag.relocateItems(views,slot,item,0,13);
        check(parent.items.get(item)==6L&&second.items.get(item)==16L&&first.items.get(item)==22L,
                "跨两次回执后，父树及兄弟分支各保留自己的数量");
        ChainStock.Bag later=new ChainStock.Bag(),claimed=new ChainStock.Bag();
        later.includeParent(parent);later.include(second);claimed.items.put(item,6L);
        claimed.includeBranch(later,Collections.emptyMap(),Collections.singletonMap(item,6L),null);
        check(claimed.items.get(item)==22L,"父树已重盘的六张不重复计入兄弟预留");
    }

    private enum Occupancy {
        BEFORE, LATE, DENIED, UNKNOWN, SPLIT, FULL_BAG, SAME_PRODUCT, OLD_INPUT, OLD_WITH_CIRCUIT, REFILLED, READY
    }
    private static void occupiedItemOutputKeepsReservation(boolean shared,Occupancy scenario)throws Exception {
        boolean late=scenario==Occupancy.LATE,denied=scenario==Occupancy.DENIED,split=scenario==Occupancy.SPLIT;
        boolean circuit=scenario==Occupancy.OLD_WITH_CIRCUIT,oldInput=circuit||scenario==Occupancy.OLD_INPUT||scenario==Occupancy.REFILLED;
        Endpoint input=IN.inventorySlot(8,5,2),output=IN.inventorySlot(8,7,2);
        String raw="polyethylene-plate",product="polyethylene-foil";
        String foil=scenario==Occupancy.SAME_PRODUCT?product:"aluminium-foil";
        int physical=scenario==Occupancy.SAME_PRODUCT?64:22,held=split?17:physical;
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"bender",product,16,4,
                Collections.singletonMap(raw,1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,true);
        ExecutionPlan plan=ExecutionPlan.compile("occupied-output",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,raw,1,input,null);
        SerialRoute.Node collect=shared?SerialRoute.Node.collection("output",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,product,4)),Collections.singletonList(output),
                Collections.emptyList())):new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,product,4,output,null);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(input,raw),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(output,product),SerialRecipeConfiguration.Capacity.item(64,64));
        List<SerialRoute.Node> nodes=new ArrayList<>();
        if(circuit){
            Endpoint bus=Endpoint.block("world",0,IN.x,IN.y,IN.z,GtVirtualCircuit.ADAPTER,1,0,-1);
            nodes.add(new SerialRoute.Node("setting",SerialRoute.Kind.SET_CIRCUIT,null,10,bus,null));
        }
        nodes.add(feed);nodes.add(collect);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                nodes.stream().map(n->n.id).collect(java.util.stream.Collectors.toList()),caps,Collections.singletonMap(product,4L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(group)));
        FakeAccess access=new FakeAccess();
        access.autoProduce=false;access.bag.set(0,stack(raw,4));
        if(denied){access.deniedCollectSource=output;}
        if(scenario==Occupancy.UNKNOWN){access.failCollectAfterMutation=true;}
        if(split){access.bag.set(1,new Stack(null,0,64,9));}
        if(scenario==Occupancy.FULL_BAG){for(int i=1;i<36;i++){access.bag.set(i,stack("private",64));}}
        SerialRouteWorldPort parent=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,
                SerialRouteRun.Missing.preflight(product,false,16,16));
        ChainStock.Bag later=new ChainStock.Bag(),parentClaim=new ChainStock.Bag();
        if(scenario!=Occupancy.READY){parentClaim.holdItem(output.stockSlotId(),foil,held);}
        later.includeParent(parentClaim);
        parent.trackReservations(Collections.singletonMap("later",later));
        port.inheritSupplyStock(parent,later);
        port.manageSpace(new BackpackLedger());
        java.lang.reflect.Field ancestors=SerialRouteWorldPort.class.getDeclaredField("ancestorBag");
        ancestors.setAccessible(true);
        ChainStock.Bag inherited=(ChainStock.Bag)ancestors.get(port);
        if(scenario==Occupancy.READY){access.put(output,product,16);}
        else if(!late){access.put(output,foil,physical);}
        if(oldInput){
            access.put(input,raw,4);
            access.circuitFixture=new CircuitTestFixture();
            access.circuitFixture.setting=10;
            port.guard=new MachineGuard("bender",(r,parts,ownership,selectedRecipe)->{
                // 旧料仍在输入槽时，清空铝箔会让卷板机立即开工。
                boolean residue=access.read(input).count>0;
                boolean busy=residue&&access.actions.contains("COLLECT");
                return new MachineIsolation.Result(Collections.singleton("bender"),false,busy,residue&&!busy,
                        busy?"机器正在加工或尚有待交付产物":residue?"切换配方前须清理已配置输入并复核":"");
            });
        }
        SerialRouteRun run=new SerialRouteRun(route,port);
        if(late){
            for(int i=0;i<160&&run.running()&&!access.actions.contains("FEED");i++){access.sequence++;run.tick();}
            check(access.actions.equals(Collections.singletonList("FEED")),"先投料再构造后到占槽");
            access.put(output,foil,physical);
        }
        if(scenario==Occupancy.FULL_BAG){
            for(int i=0;i<160&&run.running();i++){access.sequence++;run.tick();}
            check(port.spaceWaiting()&&access.actions.isEmpty()&&access.read(output).count==physical
                    &&String.valueOf(run.status().get("reason")).contains("22")&&later.items.isEmpty(),
                    "满包保持原预留且持续提示槽中数量 "+run.status());
            access.bag.set(1,stack(null,0));
        }
        for(int i=0;i<550&&run.running();i++){
            access.sequence++;run.tick();
            if(scenario==Occupancy.REFILLED&&access.durable!=null&&access.durable.get("action") instanceof Map<?,?>
                    &&"COLLECT".equals(((Map<?,?>)access.durable.get("action")).get("kind"))){
                access.put(input,raw,1);
            }
        }
        if(scenario==Occupancy.REFILLED){
            check("BLOCKED".equals(run.status().get("phase"))&&access.actions.equals(Collections.singletonList("INPUT_CLEANUP"))
                    &&access.read(input).count==1&&access.read(output).count==22&&later.heldItems(access.read(output))==22,
                    "清输出写前等待期间旧料回流，保留铝箔与预留，不清槽不投料 "+run.status()+" "+access.actions);
            return;
        }
        if(scenario==Occupancy.READY){
            check("COMPLETED".equals(run.status().get("phase"))&&access.actions.size()==1&&!access.actions.contains("FEED")
                    &&access.read(output).count==0&&access.bag.stream().filter(st->product.equals(st.item)).mapToInt(st->st.count).sum()==16,
                    "新一轮已产出十六片时只取成品，不再投板 "+run.status()+" "+access.actions);
            return;
        }
        if(scenario==Occupancy.UNKNOWN){
            check(!run.running()&&SerialRuntimeJournal.needsReview(access.file,"world")
                    &&access.actions.equals(Collections.singletonList("COLLECT"))&&later.items.isEmpty()
                    &&inherited.heldItem(output.stockSlotId(),foil)==held,"清槽回执中断不迁移预留，不重发，不投料");
            return;
        }
        if(denied){
            String reason=String.valueOf(run.status().get("reason"));
            check(access.actions.isEmpty()&&access.read(output).count==22&&later.heldItems(access.read(output))==22
                    &&String.valueOf(run.status().get("reasonItems")).contains(foil)&&reason.contains("22")&&reason.contains("拒绝"),
                    "拒取须在投料前报告实物与原因 "+run.status()+" "+access.actions);
            return;
        }
        List<String> expectedActions=oldInput?Arrays.asList("INPUT_CLEANUP","COLLECT","FEED")
                :late?Arrays.asList("FEED","COLLECT"):split?Arrays.asList("COLLECT","COLLECT","FEED"):Arrays.asList("COLLECT","FEED");
        if(oldInput){
            check(access.read(input).count==4
                    &&access.bag.stream().filter(st->raw.equals(st.item)).mapToInt(st->st.count).sum()==4,
                    "须先退回旧板，再取铝箔，最后只投入本批四张板 "+run.status()+" "+access.actions);
        }
        check(access.actions.equals(expectedActions)
                &&access.read(output).count==0&&later.heldItem(output.stockSlotId(),foil)==0
                &&Long.valueOf(held).equals(later.items.get(foil))&&Long.valueOf(held).equals(inherited.items.get(foil))
                &&Long.valueOf(held).equals(parentClaim.items.get(foil))
                &&access.bag.stream().filter(stack->foil.equals(stack.item)).mapToInt(stack->stack.count).sum()==physical
                &&run.running()&&(shared?String.valueOf(run.status().get("collectionProgress")).contains("collected=0")
                        :Boolean.TRUE.equals(run.status().get("waiting"))),
                "铝箔实收后迁移原预留且不抵扣薄片 "+scenario+" "+run.status()+" "+access.actions+" "+later.items);
        access.put(output,product,16);
        for(int i=0;i<240&&run.running();i++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))
                &&Collections.frequency(access.actions,"FEED")==1&&Collections.frequency(access.actions,"COLLECT")==(split?3:2),
                "只按薄片实收结束且不重复投料 "+run.status()+" "+access.actions);
    }

    private static void unexpectedRecipeOutputIsCollectedWithoutCredit()throws Exception {
        String expected="configured-product",unexpected="unconfigured-product";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"unexpected-recipe-output",expected,1,1,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap());
        ExecutionPlan plan=ExecutionPlan.compile("unexpected-recipe-output",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node output=new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,expected,1,OUT,null);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(OUT,expected),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Collections.singletonList(output.id),capacities,Collections.singletonMap(expected,1L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        FakeAccess access=new FakeAccess();access.autoProduce=false;access.put(OUT,unexpected,1);
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        FakeAccess unknown=new FakeAccess();unknown.failCollectAfterMutation=true;unknown.put(OUT,unexpected,2);
        SerialRouteRun interrupted=new SerialRouteRun(route,new SerialRouteWorldPort(unknown,()->unknown.sequence,route,plan,"episode",null));
        for(int i=0;i<100;i++){unknown.sequence++;interrupted.tick();}
        check(!interrupted.running()&&unknown.actions.equals(Collections.singletonList("COLLECT"))
                        &&SerialRuntimeJournal.needsReview(unknown.file,"world")
                        &&Arrays.equals(unknown.failedCollectJournalBeforeTransfer,Files.readAllBytes(unknown.file)),
                "任务外收取回执中断时保留原请求，不重发、不算作目标");
        FakeAccess full=new FakeAccess();full.put(OUT,unexpected,2);
        for(int i=0;i<36;i++){full.bag.set(i,stack("private",64));}
        SerialRouteWorldPort fullPort=new SerialRouteWorldPort(full,()->full.sequence,route,plan,"episode",null);
        fullPort.manageSpace(new BackpackLedger());
        SerialRouteRun waiting=new SerialRouteRun(route,fullPort);
        for(int i=0;i<100;i++){full.sequence++;waiting.tick();}
        check(waiting.running()&&fullPort.spaceWaiting()&&full.read(OUT).count==2&&full.actions.isEmpty(),
                "没有可存仓位时保留槽内旧物，不移动私人物品");
        full.bag.set(5,stack(null,0));
        for(int i=0;i<100;i++){full.sequence++;waiting.tick();}
        check(waiting.running()&&full.read(OUT).count==0&&full.actions.equals(Collections.singletonList("COLLECT"))
                        &&unexpected.equals(full.bag.get(5).item)&&full.bag.get(5).count==2,
                "背包腾出后继续收取任务外物品，不立刻存仓");
        boolean expectedAppeared=false,unexpectedCollected=false;
        for(int tick=0;tick<80&&run.running();tick++){
            access.sequence++;run.tick();
            Stack machineOutput=access.values.get(OUT.physicalSlotId());
            if(!unexpectedCollected&&access.actions.contains("COLLECT")&&machineOutput.count==0){
                unexpectedCollected=true;
                check(run.running(),"任务外输出收取不得算作当前步骤产物或完成任务");
                access.put(OUT,expected,1);
                expectedAppeared=true;
            }
        }
        check(unexpectedCollected&&expectedAppeared&&"COMPLETED".equals(run.status().get("phase"))
                        &&access.actions.equals(Arrays.asList("COLLECT","COLLECT"))
                        &&access.bag.stream().anyMatch(stack->unexpected.equals(stack.item)&&stack.count==1)
                        &&access.bag.stream().anyMatch(stack->expected.equals(stack.item)&&stack.count==1),
                "先收走任务外旧物并等待，再只按实际身份收取本步骤产物 phase="+run.status().get("phase")
                        +" actions="+access.actions+" reason="+run.status().get("reason"));
    }

    private static void sharedItemDenialRequiresOutstandingDemand()throws Exception {
        Endpoint denied=Endpoint.inventory("world",0,17,64,26,8,3,1);
        for(int available:new int[]{4,2})for(String occupant:Arrays.asList("product","foreign-foil")){
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"denied-extra","product",4,4,
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                    ExecutionPlan.OutputKind.ITEM_COUNT,true);
            ExecutionPlan plan=ExecutionPlan.compile("denied-extra",Collections.singletonList(recipe),Collections.singletonList(0));
            SerialRoute.Node output=SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                    Collections.singletonList(new SerialRoute.Resource(false,"product",4)),Arrays.asList(denied,OUT),Collections.emptyList()));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            for(Endpoint slot:output.collection.itemSlots){
                caps.put(SerialRecipeConfiguration.itemKey(slot,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
            }
            SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                    Collections.singletonList(output.id),caps,Collections.singletonMap("product",4L),Collections.emptyMap());
            SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
            FakeAccess access=new FakeAccess();access.autoProduce=false;access.deniedCollectSource=denied;
            SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
            for(int tick=0;tick<50&&"GOAL".equals(run.status().get("phase"));tick++){access.sequence++;run.tick();}
            access.put(denied,occupant,7);access.put(OUT,"product",available);
            for(int tick=0;tick<500&&run.running();tick++){access.sequence++;run.tick();}
            check(access.values.get(denied.physicalSlotId()).count==7&&access.values.get(OUT.physicalSlotId()).count==0
                    &&access.actions.equals(Collections.singletonList("COLLECT")),"先收其它槽，拒取槽保持原物 "+run.status());
            if(available==4){
                check("COMPLETED".equals(run.status().get("phase")),"已足量，额外拒取库存不能阻断 "+run.status());
            }else{
                TaskFailureFeedback feedback=TaskFailureFeedback.from(run.status());
                check("BLOCKED".equals(run.status().get("phase"))&&"(17,64,26)".equals(run.status().get("failureTarget"))
                        &&feedback.items.size()==1&&occupant.equals(feedback.items.get(0).identity)&&feedback.items.get(0).amount==7
                        &&feedback.lines.stream().anyMatch(line->line.contains("拒绝")&&(!"product".equals(occupant)||line.contains("还缺 2"))
                                &&line.contains("槽 3")),
                        "须定位实际被拒槽、现货和缺口 "+run.status()+feedback.lines);
            }
        }
    }

    private static void machineOutputsCollectAll()throws Exception {
        for(boolean fluid:new boolean[]{false,true}){
            for(boolean shared:new boolean[]{false,true}){
                for(boolean limited:new boolean[]{false,true}){
                    verifyMachineCollection(fluid,shared,limited,false);
                    if(limited){verifyMachineCollection(fluid,shared,true,true);}
                }
            }
        }
    }

    private static void verifyMachineCollection(boolean fluid,boolean shared,boolean limited,boolean shortfall)throws Exception {
        String product=fluid?"5:water:null":"product";
        long required=shortfall?(fluid?1500:6):(fluid?500:4);
        GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"material",1,IN,null);
        SerialRoute.Node output=shared?SerialRoute.Node.collection("output",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(fluid,product,required)),
                fluid?Collections.emptyList():Collections.singletonList(OUT),
                fluid?Collections.singletonList(tank):Collections.emptyList()))
                :new SerialRoute.Node("output",fluid?SerialRoute.Kind.FLUID_OUTPUT:SerialRoute.Kind.ITEM_OUTPUT,
                        product,required,fluid?null:OUT,fluid?tank:null);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"all-output",product,required,required,
                Collections.singletonMap("material",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                fluid?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("all-output",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(IN,"material"),SerialRecipeConfiguration.Capacity.item(64,64));
        if(fluid){capacities.put(SerialRecipeConfiguration.fluidKey(tank,product),SerialRecipeConfiguration.Capacity.fluid(4000));}
        else{capacities.put(SerialRecipeConfiguration.itemKey(OUT,product),SerialRecipeConfiguration.Capacity.item(64,64));}
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(feed,output)).withRecipes(new SerialRecipeConfiguration(
                Collections.singletonList(new SerialRecipeConfiguration.Group(0,recipe.recipeKey,Arrays.asList(feed.id,output.id),capacities))));
        FakeAccess access=new FakeAccess();
        access.autoProduce=false;access.realFluid=fluid;access.combinationCarriers=fluid;
        access.fluidTotals=Collections.emptyMap();
        access.bag.set(0,stack("material",1));
        if(fluid){
            access.fluidAmount=0;
            access.bag.set(2,stack("empty",1));access.carrierCapacities.put(2,1000);
            if(!limited){access.bag.set(5,stack("empty",1));access.carrierCapacities.put(5,1000);}
        }else{
            if(limited){
                for(int slot=1;slot<36;slot++){access.bag.set(slot,stack("private",64));}
                access.bag.set(0,new Stack("material",1,64,5));
            }
        }
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        boolean produced=false,lateOutput=false;
        for(int tick=0;tick<400&&run.running();tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            if(!produced&&access.actions.contains("FEED")){
                if(fluid){access.fluidAmount=1500;}else{access.put(OUT,"product",6);}
                produced=true;
            }
            if(fluid&&produced){access.fluidTotals=Collections.singletonMap(product,1500L-access.fluidAmount);}
            access.sequence++;run.tick();
            if(!fluid&&!limited&&!lateOutput&&access.actions.contains("COLLECT")){
                access.put(OUT,"product",1);lateOutput=true;
            }
        }
        long left=fluid?access.fluidAmount:access.values.get(OUT.physicalSlotId()).count;
        if(fluid&&shortfall){
            check(run.running()&&left==500&&run.status().get("reason").toString().contains("500 mB"),
                    "缺少兼容容器时留液并等待补足，已收部分不撤销 "+run.status());
            access.bag.set(5,stack("empty",1));access.carrierCapacities.put(5,1000);
            for(int tick=0;tick<400&&run.running();tick++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.fluidTotals=Collections.singletonMap(product,1500L-access.fluidAmount);
                access.sequence++;run.tick();
            }
            left=access.fluidAmount;
        }
        check((shortfall&&!fluid?"BLOCKED":"COMPLETED").equals(run.status().get("phase"))
                        &&left==(fluid?(limited&&!shortfall?500:0):1),
                "尽量收取，已达标时不可装入的余量留在机器，仍缺时才报容量："+run.status()+" left="+left);
        if(shortfall&&!fluid){
            TaskFailureFeedback feedback=TaskFailureFeedback.from(run.status());
            check(feedback.items.size()==1&&feedback.items.get(0).amount==left&&feedback.items.get(0).fluid==fluid
                    &&feedback.lines.stream().anyMatch(line->line.contains("不足")),"容量提示包含剩余实物 "+feedback.lines);
        }
        check(access.actions.stream().filter("FEED"::equals).count()==1,"收货容量不会重投材料");
    }

    private static void catalystCannotFallThroughToOrdinaryFeed()throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","ingot",1,1,Collections.singletonMap("metal",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L));
        ExecutionPlan plan=ExecutionPlan.compile("catalyst-feed",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"metal",1,IN,null),
                new SerialRoute.Node("collect",SerialRoute.Kind.ITEM_OUTPUT,"ingot",1,OUT,null)));
        FakeAccess access=new FakeAccess();
        boolean blocked=false;
        try{new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,null);}
        catch(IllegalArgumentException refused){blocked=ExecutionPlan.CATALYST_EXECUTION_UNAVAILABLE.equals(refused.getMessage());}
        check(blocked&&access.actions.isEmpty()&&!Files.exists(access.file),
                "催化剂槽位编排未接通时，普通串行路线拒绝开始且不做任何实物动作");
    }

    private static void restoredStorageSuppliesCatalyst(boolean implicit)throws Exception {
        String mold="23:gregtech:gt.metaitem.01:32301:null",metal="metal",product="plate";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press",product,1,1,Collections.singletonMap(metal,1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap(mold,1L));
        ExecutionPlan plan=ExecutionPlan.compile("restored-catalyst-source",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint sourceA=Endpoint.inventory("world",180,15,64,4,27,0,-1);
        Endpoint sourceB=Endpoint.inventory("world",180,15,65,4,27,0,-1);
        String scope="nei-group:00000000-0000-0000-0000-000000000101";
        Files.createDirectories(Paths.get("build/reports/catalyst-storage-recovery"));
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/catalyst-storage-recovery")),"roundtrip-");
        StationBindings original=StationBindings.empty(plan,"world","episode",PLAYER,180)
                .putStorageContainer(sourceA,27).putStorageContainer(sourceB,27);
        StationBindings.write(directory,original,scope);
        StationBindings restored=StationBindings.readIndexed(directory,plan,"world","episode",PLAYER,180,
                Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),
                Collections.<GenericMachineSelection>emptyList(),scope);
        check(restored!=null&&restored.storageContainers.size()==2&&restored.genericMachines.isEmpty(),
                "当前书签组恢复两处共享仓储绑定");

        Endpoint moldSlot=Endpoint.inventory("world",180,19,64,9,27,5,4);
        Endpoint output=Endpoint.inventory("world",180,19,64,9,27,6,4);
        SerialRoute.CollectionOutput collection=new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,product,1)),Collections.singletonList(output),
                Collections.<GenericFluidPort.Address>emptyList());
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,metal,1,Endpoint.inventory("world",180,19,64,9,27,2,4),null),
                SerialRoute.Node.collection("collect",collection));
        if(implicit){nodes=nodes.subList(1,nodes.size());}
        SerialRoute route=new SerialRoute("world",PLAYER,180,nodes).withCatalystBindings(Collections.singletonList(
                new CatalystRouteBindings.Binding(0,recipe.recipeKey,Collections.singletonMap(mold,moldSlot),
                        Collections.singletonList("feed"),"collect",implicit?null:"setup")));
        FakeAccess access=new FakeAccess();
        access.delayWalk=true;
        if(implicit){access.put(sourceA.inventorySlot(27,2,-1),metal,1);}
        else{access.bag.set(0,stack(metal,1));}
        Endpoint stock=sourceB.inventorySlot(27,8,-1);access.put(stock,mold,1);
        CatalystLedger ledger=new CatalystLedger(Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/catalyst-storage-recovery")),"ledger-"),route,plan);
        access.catalystLedger=ledger;
        CatalystRunFile checkpoint=new CatalystRunFile(ledger,Runnable::run);
        List<String> catalystMoves=new ArrayList<>();
        CatalystMachineOperations operations=new CatalystMachineOperations(new CatalystMachineOperations.Machine(){
            @Override public boolean reach(Endpoint station){return access.reach(station);}
            @Override public Stack inspect(Endpoint station){
                TaskRuntime.Slot slot=access.read(station);return new Stack(slot.item,slot.count,slot.stackLimit,slot.slotLimit);
            }
            @Override public SerialRouteRun.Progress move(CatalystLedger.Debt permit,boolean install,int backpackSlot,int amount,
                    CatalystRunFile file)throws Exception {
                Endpoint backpack=Endpoint.player("world",180,PLAYER,"player-main",1,backpackSlot);
                TaskRuntime.Slot observed=access.read(permit.slot);
                Stack backpackStack=access.bag.get(backpackSlot),machineStack=new Stack(observed.item,observed.count,observed.stackLimit,observed.slotLimit);
                Stack source=install?backpackStack:machineStack,target=install?machineStack:backpackStack;
                if(!NativeCatalystSlot.canMove(source,target,permit.identity,amount)){
                    return SerialRouteRun.Progress.blocked("测试催化剂不满足原生槽搬运条件");
                }
                Map<String,Object> request=new LinkedHashMap<>();
                request.put("kind","GT_CATALYST");request.put("install",install);request.put("item",permit.identity);
                request.put("count",amount);request.put("machineSlot",permit.slot.slot);request.put("station",permit.slot.toData());
                request.put("catalystNodeId",permit.nodeId);request.put("catalystCollectionId",permit.collectionNodeId);
                request.put("source",source.toData());request.put("target",target.toData());
                file.save(file.poll().withPending(request));
                Stack sourceAfter=source.count==amount?stack(null,0):stack(source.item,source.count-amount);
                Stack targetAfter=stack(permit.identity,target.count+amount);
                if(install){access.bag.set(backpackSlot,sourceAfter);access.put(permit.slot,targetAfter.item,targetAfter.count);}
                else{access.put(permit.slot,sourceAfter.item,sourceAfter.count);access.bag.set(backpackSlot,targetAfter);}
                Map<String,Object> receipt=new LinkedHashMap<>();receipt.put("request",request);
                receipt.put("sourceAfter",sourceAfter.toData());receipt.put("targetAfter",targetAfter.toData());
                CatalystLedger.Snapshot confirmed=file.poll().confirmedCatalyst(receipt);
                if(install){file.save(confirmed.withDebt(new CatalystLedger.Debt(permit.nodeId,permit.collectionNodeId,
                        permit.slot,permit.identity,targetAfter.count)));}
                else{file.save(confirmed.withoutDebt(permit));}
                catalystMoves.add((install?"install ":"return ")+permit.identity+" "+amount);
                return SerialRouteRun.Progress.done();
            }
        },ledger);
        access.allowedSide=-1;
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",restored,
                Collections.<WorkbenchSelection>emptyList(),checkpoint,operations);
        SerialRouteRun run=SerialRouteRun.withCatalysts(route,port);
        java.lang.reflect.Field locations=SerialRouteWorldPort.class.getDeclaredField("itemLocations");
        locations.setAccessible(true);
        // 旧式路线没有整树盘点，分别模拟本轮有仓位提示和无提示的情况。
        if(!implicit){locations.set(port,Collections.singletonMap(mold,1));}
        for(int tick=0;tick<160&&run.running();tick++){access.sequence++;run.tick();}
        check("BLOCKED".equals(run.status().get("phase"))&&access.actions.equals(implicit?Arrays.asList("TAKE","TAKE"):Collections.singletonList("TAKE"))
                        &&!String.valueOf(run.status().get("reason")).contains("导航许可")
                        &&catalystMoves.equals(Collections.singletonList("install "+mold+" 1")),
                "恢复后的催化剂路线从共享仓储取料并通过原生槽边界安装："+run.status()+" actions="+access.actions+" moves="+catalystMoves);
        check(access.read(stock).count==0&&access.bag.stream().filter(stack->mold.equals(stack.item))
                        .mapToInt(stack->stack.count).sum()==0&&access.read(moldSlot).item.equals(mold)
                        &&access.read(moldSlot).count==1&&!SerialRuntimeJournal.needsReview(access.file,"world")
                        &&ledger.read().pending==null&&ledger.read().debts.size()==1,
                "仓储、背包与机器三端守恒，安装回执清除 pending 并登记一件原槽债务");
        check(!access.polledSources.isEmpty()&&access.polledSources.get(0).physicalInventoryId()
                        .equals((implicit?sourceA:sourceB).physicalInventoryId()),
                "有本轮模具位置时跳过空仓，无记录时按授权次序逐仓复核");
        check(access.values.getOrDefault(sourceA.inventorySlot(27,8,-1).physicalSlotId(),stack(null,0)).count==0,
                "另一共享容器保持未变");
    }

    private static void preloadedFluidInput()throws Exception {
        FluidCatalystFixture duringPrepare=new FluidCatalystFixture(false,true);
        duringPrepare.access.fluidAmount=100;
        duringPrepare.access.fluidTotals=Collections.singletonMap("12:molten.glass:null",188L);
        duringPrepare.access.carrierAmounts.put(2,188);
        for(int tick=0;tick<250&&duringPrepare.run.running()&&duringPrepare.access.fluidCapturePolls==0;tick++){duringPrepare.tick();}
        check(duringPrepare.access.fluidCapturePolls>0,"预装部分抵扣，进入补液分帧准备");
        duringPrepare.access.fluidAmount=0;
        for(int tick=0;tick<200&&duringPrepare.run.running()&&duringPrepare.run.missing()==null;tick++){duringPrepare.tick();}
        check(duringPrepare.access.fluidWrites==0&&duringPrepare.ledger.read().pending==null&&!duringPrepare.run.running(),
                "补液分帧准备期间原位量变化，停止并保留容器 "+duringPrepare.run.status());
        FluidCatalystFixture changed=new FluidCatalystFixture(false,true);
        changed.access.fluidAmount=100;
        changed.access.fluidTotals=Collections.singletonMap("12:molten.glass:null",188L);
        changed.access.carrierAmounts.put(2,188);
        for(int i=0;i<250&&changed.run.running()&&changed.preparations==0;i++){changed.tick();}
        check(changed.preparations==1,"装模前完成输入罐只读核验");
        changed.access.fluidAmount=0;
        for(int i=0;i<200&&changed.run.running()&&changed.run.missing()==null;i++){changed.tick();}
        check(changed.access.fluidWrites==0&&changed.ledger.read().pending==null
                &&(changed.run.missing()!=null||!changed.run.running()),
                "清槽与首次投入之间液体消失，不能沿用旧量或盲投 "+changed.run.status());

        for(int initial:new int[]{100,288,400}){
            FluidCatalystFixture fixture=new FluidCatalystFixture(false,true,initial==400);
            FakeAccess access=fixture.access;
            access.fluidAmount=initial;
            int deficit=Math.max(0,288-initial);
            access.fluidTotals=deficit>0?Collections.singletonMap("12:molten.glass:null",(long)deficit):Collections.emptyMap();
            access.carrierAmounts.put(2,deficit);
            if(deficit==0){access.bag.set(2,stack(null,0));}
            for(int i=0;i<350&&fixture.run.running()&&!Boolean.TRUE.equals(fixture.run.status().get("waiting"));i++){fixture.tick();}
            check(Boolean.TRUE.equals(fixture.run.status().get("waiting"))&&fixture.ledger.read().pending==null
                    &&access.fluidAmount==Math.max(initial,288)&&access.drainedSlots.isEmpty()
                    &&access.movedFluidAmounts.equals(deficit==0?Collections.emptyList():Collections.singletonList(deficit)),
                    "原位玻璃液只补差量，整份和超量均不取回或重灌 "+initial+" "+fixture.run.status());
            access.fluidAmount-=288;
            access.put(fixture.output,"glass-tube",2);
            for(int i=0;i<250&&fixture.run.running();i++){fixture.tick();}
            check("COMPLETED".equals(fixture.run.status().get("phase"))&&fixture.ledger.read().pending==null
                    &&access.fluidAmount==Math.max(0,initial-288),"预装抵扣后正常收货，已确认数量不能重投 "+fixture.run.status());
        }
    }

    private static void fluidCatalystBatch()throws Exception {
        FluidCatalystFixture changing=new FluidCatalystFixture(false);
        changing.access.changingSearch=true;
        changing.advanceUntilFilled();
        check(changing.access.freshReads>0&&changing.preparations==1,"有模具检查点时仍应同刻重读真实背包且只装一次模具");
        FluidCatalystFixture sliced=new FluidCatalystFixture(false);
        sliced.access.checkBackpackCurrent=true;
        sliced.access.knownCarrierContents.put("filled",new GenericFluidTransfer.Contents("12:molten.glass:null",288,true));
        for(int tick=0;tick<200&&sliced.run.running()&&sliced.access.fluidWrites==0;tick++){
            sliced.access.bag.set(35,stack("timer-"+tick,1));
            sliced.tick();
        }
        check(sliced.access.fluidWrites==1&&sliced.preparations==1,"持续无关变化不能重置分帧容量检查 "+sliced.run.status());
        FluidCatalystFixture creditMissing=new FluidCatalystFixture(false);
        creditMissing.access.fluidAmount=288;
        for(int i=0;i<200&&creditMissing.run.running()&&creditMissing.preparations==0;i++){creditMissing.tick();}
        check(creditMissing.preparations==1,"全额预装液仍需准备模具");
        creditMissing.access.put(creditMissing.moldSlot,null,0);
        for(int i=0;i<200&&creditMissing.run.running();i++){creditMissing.tick();}
        check("BLOCKED".equals(creditMissing.run.status().get("phase"))&&creditMissing.moldChecks==1
                &&creditMissing.access.fluidWrites==0&&creditMissing.ledger.read().pending==null
                &&creditMissing.access.fluidAmount==288,"预装液全额抵扣前模具被移走，不能转入待收货 "+creditMissing.run.status());
        FluidCatalystFixture preloaded=new FluidCatalystFixture(true);
        preloaded.access.put(preloaded.moldSlot,"alternate-mold",5);
        preloaded.advanceUntilFilled();
        check(preloaded.access.read(preloaded.moldSlot).count==5&&preloaded.preparations==1,
                "合法预装候选必须原位交给催化剂准备流程");
        FluidCatalystFixture unrelated=new FluidCatalystFixture(true);
        unrelated.access.put(unrelated.moldSlot,"foreign",5);
        while(unrelated.run.running()&&unrelated.access.sequence<500){unrelated.tick();}
        check("BLOCKED".equals(unrelated.run.status().get("phase"))&&unrelated.preparations==0
                &&unrelated.access.read(unrelated.moldSlot).count==5&&unrelated.access.actions.isEmpty(),"异物不得清空或授权投料");
        for(boolean changedBeforeFeed:new boolean[]{false,true}){
            FluidCatalystFixture queued=new FluidCatalystFixture(true,true);
            queued.access.changeFirstFeed=changedBeforeFeed;
            queued.advanceUntilFilled();
            check(queued.access.actions.equals(Collections.singletonList("FEED"))
                            &&queued.access.notAppliedReceipts==(changedBeforeFeed?1:0),
                    "单槽队列依次确认写前和取消记录，物品和流体各实际投入一次");
        }
        for(boolean mixed:new boolean[]{false,true}){
            FluidCatalystFixture complete=new FluidCatalystFixture(mixed);
            complete.advanceUntilFilled();
            check(complete.access.movedFluidAmounts.equals(Collections.singletonList(288))&&complete.moldChecks==(mixed?2:1),
                    "真实第18组流体量只投288 mB，混合配方的物品和流体均先确认已装模具");
            check(SerialRuntimeJournal.needsReview(complete.access.file,"world")&&complete.access.durable.containsKey("chanceStation"),
                    "第一笔已投料，尚未收齐前机器互锁留在写前记录");
            complete.access.put(complete.output,"glass-tube",3);
            for(int tick=0;tick<100&&complete.ledger.read().collected.isEmpty()&&complete.run.running();tick++){complete.tick();}
            check(complete.ledger.read().collected.equals(Collections.singletonList(1L))&&complete.returns==0
                    &&SerialRuntimeJournal.needsReview(complete.access.file,"world"),"两槽收货时首笔只记一根，仍保留模具和机器互锁");
            while(complete.run.running()&&complete.access.sequence<500){complete.tick();}
            check("COMPLETED".equals(complete.run.status().get("phase"))&&complete.returns==1
                    &&complete.ledger.read().debts.isEmpty()&&!SerialRuntimeJournal.needsReview(complete.access.file,"world"),
                    "三根均收齐后才解除机器标记并进入归还流程："+complete.run.status());
            check(complete.access.bag.stream().filter(stack->"glass-tube".equals(stack.item)).mapToInt(stack->stack.count).sum()==3,
                    "带催化剂的正式配方将超量实收写入账本并推进");
        }
        FluidCatalystFixture alternate=new FluidCatalystFixture(false,false,true);
        alternate.advanceUntilFilled();
        check(alternate.access.movedFluidAmounts.equals(Collections.singletonList(288)),"按实际候选身份向机器投液");
        check(alternate.ledger.read().batch.machineFluidUse.equals(Collections.singletonMap("5:water:null",
                Collections.singletonMap("12:molten.glass:null",288L))),"实际流体及毫升数须保留至收货");
        alternate.access.put(alternate.output,"glass-tube",2);
        while(alternate.run.running()&&alternate.access.sequence<500){alternate.tick();}
        check("COMPLETED".equals(alternate.run.status().get("phase"))&&alternate.access.fluidWrites==1,"候选流体收货后只扣一次库存");
        fluidCandidateSwitch();
        FluidCatalystFixture missing=new FluidCatalystFixture(false);
        missing.access.beforeDurableFluidPermission=()->missing.access.put(missing.moldSlot,null,0);
        while(missing.run.running()&&missing.access.sequence<500){missing.tick();}
        check("BLOCKED".equals(missing.run.status().get("phase"))&&missing.run.status().get("reason").toString().contains("模具变化")
                &&missing.access.fluidWrites==0&&missing.ledger.read().pending==null&&missing.ledger.read().remaining==288
                &&!SerialRuntimeJournal.needsReview(missing.access.file,"world"),"模具在真正注液前消失，零动作落盘后显示原因并停下");

        FluidCatalystFixture stopped=new FluidCatalystFixture(false);
        stopped.advanceUntilFilled();stopped.port.discard();
        FluidCatalystFixture restarted=new FluidCatalystFixture(false);
        restarted.access.earlierBatch=stopped.access.file;
        while(restarted.run.running()&&restarted.access.sequence<500){restarted.tick();}
        check("BLOCKED".equals(restarted.run.status().get("phase"))&&restarted.access.fluidWrites==0&&restarted.preparations==0,
                "旧轮已投料未收齐时，新任务在原生装模和再次投液前停下");

        FluidCatalystFixture unknown=new FluidCatalystFixture(false);
        unknown.access.failCarrierReplace=true;
        while(unknown.run.running()&&unknown.access.sequence<500){unknown.tick();}
        check("BLOCKED".equals(unknown.run.status().get("phase"))&&unknown.access.fluidWrites==1&&unknown.ledger.read().pending!=null
                &&SerialRuntimeJournal.needsReview(unknown.access.file,"world"),"注液后载体异常保留原写前请求和机器互锁");
        FluidCatalystFixture rejected=new FluidCatalystFixture(false);
        rejected.access.earlierBatch=unknown.access.file;
        while(rejected.run.running()&&rejected.access.sequence<500){rejected.tick();}
        check("BLOCKED".equals(rejected.run.status().get("phase"))&&rejected.access.fluidWrites==0&&rejected.preparations==0,
                "旧轮实际注液结果未知时不允许新任务再次投液");
    }

    private static void fluidCandidateSwitch()throws Exception{
        String water="5:water:null",glass="12:molten.glass:null";
        FluidCatalystFixture fixture=new FluidCatalystFixture(false,false,true);
        FakeAccess access=fixture.access;
        access.fluidName="water";
        access.fluidTotals=new LinkedHashMap<>();
        access.fluidTotals.put(water,144L);access.fluidTotals.put(glass,144L);
        access.carrierAmounts.put(2,144);access.carrierAmounts.put(4,80);access.carrierAmounts.put(5,64);
        access.carrierFluids.put(2,glass);access.carrierFluids.put(4,water);access.carrierFluids.put(5,water);
        access.bag.set(4,stack("filled",1));access.bag.set(5,stack("filled",1));
        while(fixture.run.running()&&access.sequence<400&&access.fluidWrites<2){fixture.tick();}
        check(access.filledIdentities.equals(Arrays.asList(water,water))&&access.fluidAmount==144,
                "第一份从两个水容器合计，逐笔写前记录均为树选水："+fixture.run.status());
        while(fixture.run.running()&&access.sequence<500&&fixture.ledger.read().pending!=null){fixture.tick();}
        access.fluidAmount=0;access.fluidName="molten.glass";access.fluidTotals.remove(water);
        access.put(fixture.output,"glass-tube",1);
        access.failCarrierReplace=true;
        while(fixture.run.running()&&access.sequence<1000){fixture.tick();}
        check(access.filledIdentities.equals(Arrays.asList(water,water,glass))&&access.fluidAmount==144
                        &&"BLOCKED".equals(fixture.run.status().get("phase")),"第二份切换候选，载体回执异常后不再重发："+fixture.run.status());
        fixture.port.discard();
        CatalystLedger fresh=new CatalystLedger(access.file.getParent(),fixture.route,fixture.plan);
        check(!fresh.file().equals(fixture.ledger.file())&&fresh.read().pending==null,"新任务不继承上一轮的未知注液");
        CatalystLedger.Snapshot frozen=fixture.ledger.read();
        check(frozen.pending!=null&&glass.equals(frozen.pending.get("fluidIdentity"))
                &&frozen.batch.machineFluidUse.equals(Collections.singletonMap(water,Collections.singletonMap(glass,144L))),
                "重读未确认记录仍保留第二份实际流体身份及完整用量");
    }

    private static final class FluidCatalystFixture {
        final FakeAccess access=new FakeAccess();
        final Endpoint input=Endpoint.inventory("world",0,1,4,0,8,2,1),output=input.inventorySlot(8,3,1);
        final Endpoint moldSlot=input.inventorySlot(8,5,1);
        final ExecutionPlan plan;
        final SerialRoute route;
        final CatalystLedger ledger;
        final SerialRouteWorldPort port;
        final SerialRouteRun run;
        final java.util.concurrent.ArrayBlockingQueue<Runnable> fileQueue=new java.util.concurrent.ArrayBlockingQueue<>(1);
        int preparations,moldChecks,returns;
        FluidCatalystFixture(boolean mixed)throws Exception{this(mixed,false);}
        FluidCatalystFixture(boolean mixed,boolean boundedFiles)throws Exception{
            this(mixed,boundedFiles,false);
        }
        FluidCatalystFixture(boolean mixed,boolean boundedFiles,boolean alternate)throws Exception{
            String glass="12:molten.glass:null",mold="tube-mold",product="glass-tube";
            String bound=alternate?"5:water:null":glass;
            access.realFluid=true;access.fluidName="molten.glass";access.autoProduce=false;
            access.fluidTotals=Collections.singletonMap(glass,288L);
            access.bag.set(0,new Stack(null,0,64,1));access.bag.set(2,stack("filled",1));access.carrierAmounts.put(2,288);
            GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,1,4,0,1);
            List<SerialRoute.Node> nodes=new ArrayList<>();
            nodes.add(new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            if(mixed){
                access.bag.set(4,stack("solid-ingredient",2));
                nodes.add(new SerialRoute.Node("item",SerialRoute.Kind.ITEM_INPUT,"solid-ingredient",1,input,null));
                caps.put(SerialRecipeConfiguration.itemKey(input,"solid-ingredient"),SerialRecipeConfiguration.Capacity.item(64,64));
            }
            nodes.add(new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_INPUT,bound,144,null,address));
            caps.put(SerialRecipeConfiguration.fluidKey(address,bound),SerialRecipeConfiguration.Capacity.fluid(4000));
            nodes.add(new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,product,1,output,null));
            if(alternate){caps.put(SerialRecipeConfiguration.alternativeFluidKey(address,bound,glass),SerialRecipeConfiguration.Capacity.fluid(4000));}
            caps.put(SerialRecipeConfiguration.itemKey(output,product),SerialRecipeConfiguration.Capacity.item(64,64));
            List<String> ids=new ArrayList<>();for(SerialRoute.Node node:nodes){ids.add(node.id);}
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(26,"gt.recipe.fluidsolidifier",product,2,1,
                    mixed?Collections.singletonMap("solid-ingredient",1L):Collections.emptyMap(),Collections.emptyMap(),
                    Collections.singletonMap(bound,144L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                    Collections.singletonMap(mold,1L),1,false,Collections.emptyMap(),Collections.emptyMap(),
                    Collections.singletonList(product),Collections.singletonMap(mold,Arrays.asList(mold,"alternate-mold")),
                    alternate?Collections.singletonMap(bound,Arrays.asList(bound,glass)):Collections.emptyMap());
            plan=ExecutionPlan.compile("solidifier",Collections.singletonList(recipe),Collections.singletonList(26));
            route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                    new SerialRecipeConfiguration.Group(26,recipe.recipeKey,ids,caps))))
                    .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(26,recipe.recipeKey,
                            Collections.singletonMap(mold,moldSlot),"setup")));
            ledger=new CatalystLedger(access.file.getParent(),route,plan);access.catalystLedger=ledger;
            java.util.concurrent.Executor writer=boundedFiles?work->{
                if(!fileQueue.offer(work)){throw new java.util.concurrent.RejectedExecutionException("单槽测试文件队列已满");}
            }:Runnable::run;
            if(boundedFiles){access.journalExecutor=writer;}
            CatalystRunFile checkpoint=new CatalystRunFile(ledger,writer);
            SerialRouteWorldPort.CatalystOperations operations=new SerialRouteWorldPort.CatalystOperations(){
                @Override public SerialRouteRun.Progress prepare(CatalystRouteBindings.Stage stage,CatalystRunFile file,
                        SerialRouteWorldPort.CatalystSupply supply){
                    check(stage.binding.catalystSlots.get(mold).sameInventorySlot(moldSlot),"运行阶段只装已选物理模具槽");
                    preparations++;if(access.read(moldSlot).count==0){access.put(moldSlot,mold,1);}return SerialRouteRun.Progress.done();
                }
                @Override public void requireInPlace(CatalystRouteBindings.Stage stage)throws Exception {
                    moldChecks++;
                    CatalystLedger.Snapshot current=ledger.read();
                    check(preparations==current.rounds+1&&(current.pending!=null||!mixed&&access.fluidAmount>=288),
                            "真正投料须有持久请求，仅全额预装液复核无需搬运");
                    if(access.read(moldSlot).count<1||!stage.candidates(mold).contains(access.read(moldSlot).item)){throw new IllegalStateException("模具变化");}
                }
                @Override public SerialRouteRun.Progress returnCatalysts(CatalystLedger.Snapshot snapshot,CatalystRunFile file,
                        SerialRouteWorldPort.CatalystSupply supply){
                    returns++;return SerialRouteRun.Progress.done();
                }
            };
            port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,Collections.emptyList(),checkpoint,operations);
            run=SerialRouteRun.withCatalysts(route,port);
        }
        void tick(){
            access.sequence++;run.tick();
            Runnable write=fileQueue.poll();if(write!=null){write.run();}
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
        }
        void advanceUntilFilled(){
            for(int tick=0;tick<200&&access.fluidWrites==0&&run.running();tick++){tick();}
            check(access.fluidWrites==1,"固化机原生注液路径只派发一笔："+run.status());
        }
    }

    private static void workbenchCraft()throws Exception {
        String material="16:minecraft:planks:0:null",output="15:minecraft:stick:0:null",alternate="16:minecraft:planks:1:null";
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe",output,8,4,Collections.singletonMap(material,2L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("workbench",Collections.singletonList(recipe),Collections.singletonList(0));
        List<String> pattern=new ArrayList<>(Collections.nCopies(9,null));
        pattern.set(0,material);pattern.set(1,material);
        List<java.util.Set<String>> candidates=new ArrayList<>(Collections.nCopies(9,null));
        candidates.set(0,new java.util.LinkedHashSet<>(Arrays.asList(material,alternate)));
        candidates.set(1,new java.util.LinkedHashSet<>(Arrays.asList(material,alternate)));
        WorkbenchSelection choice=WorkbenchSelection.select(recipe,pattern,Collections.singletonList(new WorkbenchSelection.Material(
                material,Collections.singletonList(material),material,new java.util.LinkedHashSet<>(Arrays.asList(material,alternate)),false)),candidates);
        SerialRoute.Node craft=SerialRoute.Node.craft("craft",0,2,table);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(craft));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(IN,1,Collections.singletonList(0));
        for(String storageItem:Arrays.asList(null,material,alternate)){
            FakeAccess access=new FakeAccess();
            access.bag.set(0,stack(material,1));
            access.bag.set(1,stack(alternate,2));
            if(storageItem!=null){access.put(IN,storageItem,3);}
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,Collections.singletonList(choice));
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int tick=0;tick<80&&run.running();tick++){access.sequence++;run.tick();}
            if(storageItem!=null){
                check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("CRAFT","TAKE","CRAFT")),
                        "总量核对后先用背包实际候选，只从共享仓储补一件，共确认两次合成："+run.status());
                check(access.read(IN).count==2&&!SerialRuntimeJournal.needsReview(access.file,"world"),"共享仓储只扣净缺口，原生合成回执已持久确认");
            }else{
                check("BLOCKED".equals(run.status().get("phase"))&&run.status().get("reason").toString().contains("minecraft:planks@0 ×1")
                        &&access.actions.isEmpty()&&access.craftPreflights==0,"所有次数的材料不足，显示缺口且未开始合成");
            }
        }
        for(boolean interrupted:new boolean[]{false,true}){
            FakeAccess station=new FakeAccess();
            station.bag.set(0,stack(material,4));
            station.gridOccupied=true;station.failGridReturn=interrupted;
            station.delayConfirmation=true;
            SerialRouteWorldPort returning=new SerialRouteWorldPort(station,()->station.sequence,route,plan,"episode",saved,null,Collections.singletonList(choice));
            SerialRouteRun active=new SerialRouteRun(route,returning);
            for(int tick=0;tick<100&&active.running();tick++){
                station.sequence++;active.tick();
                if(station.delayedConfirmation!=null&&tick==40){
                    check(station.actions.equals(Collections.singletonList("RETURN_GRID"))&&station.craftPreflights==0,
                            "退回结果未持久确认不预览、不扣料");
                    station.delayedConfirmation.complete(null);
                }
            }
            check(station.bag.get(4).count==3&&"old".equals(station.bag.get(4).item),"九宫格原物保留");
            check(interrupted?"BLOCKED".equals(active.status().get("phase"))&&SerialRuntimeJournal.needsReview(station.file,"world")
                    &&station.actions.equals(Collections.singletonList("RETURN_GRID")):
                    "COMPLETED".equals(active.status().get("phase"))&&station.actions.equals(Arrays.asList("RETURN_GRID","CRAFT","CRAFT")),
                    "清格不计加工次数，未明退回不重发 "+active.status()+station.actions);
        }
        for(int changes:new int[]{1,100}){
            FakeAccess grid=new FakeAccess();grid.gridOccupied=true;grid.gridChanges=changes;
            grid.bag.set(0,stack(material,4));
            SerialRouteWorldPort world=new SerialRouteWorldPort(grid,()->grid.sequence,route,plan,"episode",saved,null,Collections.singletonList(choice));
            SerialRouteRun retry=new SerialRouteRun(route,world);
            for(int tick=0;tick<160&&retry.running();tick++){grid.sequence++;retry.tick();}
            check(changes==1?"COMPLETED".equals(retry.status().get("phase"))&&grid.actions.equals(Arrays.asList("RETURN_GRID","CRAFT","CRAFT")):
                    "BLOCKED".equals(retry.status().get("phase"))&&grid.actions.isEmpty()&&grid.gridChanges==96
                    &&!SerialRuntimeJournal.needsReview(grid.file,"world"),"合成站退料写前变化有界复核，未执行不能当作退回 "+retry.status());
        }
        FakeAccess changed=new FakeAccess();
        changed.bag.set(0,stack(material,4));
        changed.changeBagBeforeCraft=true;
        changed.holdNotApplied=true;
        SerialRouteWorldPort changingPort=new SerialRouteWorldPort(changed,()->changed.sequence,route,plan,"episode",saved,null,Collections.singletonList(choice));
        SerialRouteRun changingRun=new SerialRouteRun(route,changingPort);
        for(int tick=0;tick<60&&changingRun.running()&&changed.notAppliedFile==null;tick++){changed.sequence++;changingRun.tick();}
        check(changed.notAppliedFile!=null&&changed.actions.isEmpty(),"背包在扣料前变化，必须写旧请求未执行回执");
        for(int tick=0;tick<5;tick++){changed.sequence++;changingRun.tick();}
        check(changed.journalActionIds.size()==1&&changed.actions.isEmpty(),"未执行回执未确认时不重新派发");
        Map<String,Object> review=SerialRouteReview.summarize(changed.durable,"changed",0L);
        check(Boolean.FALSE.equals(review.get("unknown"))&&review.get("lines").toString().contains("实际合成：0 件"),"工作台未执行回执显示零合成");
        changed.notAppliedFile.complete(null);
        for(int tick=0;tick<60&&changingRun.running();tick++){changed.sequence++;changingRun.tick();}
        check("COMPLETED".equals(changingRun.status().get("phase"))&&changed.actions.equals(Arrays.asList("CRAFT","CRAFT"))
                &&changed.bag.get(4).item.equals("picked-up")&&changed.journalActionIds.size()==3,
                "过期请求不计次，按新背包重新备料，只完成设定合成次数");
        FakeAccess stopped=new FakeAccess();
        stopped.bag.set(0,stack(material,4));
        stopped.failCraftAfterMutation=true;
        SerialRouteWorldPort port=new SerialRouteWorldPort(stopped,()->stopped.sequence,route,plan,"episode",saved,null,Collections.singletonList(choice));
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<40;tick++){stopped.sequence++;run.tick();}
        check("BLOCKED".equals(run.status().get("phase"))&&stopped.actions.equals(Collections.singletonList("CRAFT"))
                &&SerialRuntimeJournal.needsReview(stopped.file,"world"),"加工后失去回执时保存待核对请求，只发生一次原生加工");
    }
    private static void workbenchFindsNativeResultVariant()throws Exception {
        String first="16:minecraft:planks:0:null";
        String second="16:minecraft:planks:1:compound{finish=i2;}";
        String output="15:minecraft:stick:0:compound{finish=i2;}";
        List<String> rejected=Arrays.asList(first,second), matched=Arrays.asList(second,first);
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put(first,1L);
        inputs.put(second,1L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"variant-result",output,1,1,inputs,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("variant-result",Collections.singletonList(recipe),Collections.singletonList(0));
        Set<String> allowed=new LinkedHashSet<>(Arrays.asList(first,second));
        List<String> pattern=new ArrayList<>(Collections.nCopies(9,null));
        pattern.set(0,first);
        pattern.set(1,second);
        List<Set<String>> candidates=new ArrayList<>(Collections.nCopies(9,null));
        candidates.set(0,allowed);
        candidates.set(1,allowed);
        List<WorkbenchSelection.Material> materials=Arrays.asList(
                new WorkbenchSelection.Material(first,Collections.singletonList(first),first,allowed,false),
                new WorkbenchSelection.Material(second,Collections.singletonList(second),second,allowed,false));
        WorkbenchSelection choice=WorkbenchSelection.select(recipe,pattern,materials,candidates);
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute.Node craft=SerialRoute.Node.craft("craft",0,1,table);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(craft));
        for(String scenario:Arrays.asList("match","ticking","all-mismatch","native-error","unknown")){
            FakeAccess access=new FakeAccess();
            access.bag.set(0,stack(first,1));
            access.bag.set(1,stack(second,1));
            access.variantProducingFrozenResult="all-mismatch".equals(scenario)?Collections.emptyList():matched;
            access.failCraftAfterMutation="unknown".equals(scenario);
            if("native-error".equals(scenario)){
                access.variantPreflightFailure=new ReflectiveOperationException("工作台容量核对失败");
            }
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,
                    "episode",null,null,Collections.singletonList(choice));
            SerialRouteRun run=new SerialRouteRun(route,port);
            access.checkBackpackCurrent="ticking".equals(scenario);
            for(int tick=0;tick<100;tick++){
                if(access.checkBackpackCurrent){access.bag.set(35,stack("timer-"+tick,1));}
                access.sequence++;run.tick();
            }
            if("native-error".equals(scenario)){
                check(access.variantPreviews.equals(Collections.singletonList(rejected))
                                &&"BLOCKED".equals(run.status().get("phase"))
                                &&String.valueOf(run.status().get("reason")).contains("工作台容量核对失败")
                                &&access.actions.isEmpty()&&!Files.exists(access.file),
                        "普通原生预检异常原样阻断，不得试摆其他组合或写前日志");
                continue;
            }
            check(access.variantPreviews.equals(Arrays.asList(rejected,matched)),
                    "原生预检须尝试两格对调，且每个实际材料组合只试一次 "+access.variantPreviews);
            if("all-mismatch".equals(scenario)){
                check("BLOCKED".equals(run.status().get("phase"))&&access.actions.isEmpty()
                                &&!Files.exists(access.file)&&access.bag.get(0).count==1&&access.bag.get(1).count==1,
                        "背包内所有变体均不符合冻结产物时，零扣料且不留下日志");
                continue;
            }
            check(access.actions.equals(Collections.singletonList("CRAFT"))&&access.journalActionIds.size()==1
                            &&access.craftOutputs.equals(Collections.singletonList(output))
                            &&access.bag.get(0).count==0&&access.bag.get(1).count==0,
                    "只派发验证通过的摆法，保留冻结产物的完整身份");
            boolean unknown="unknown".equals(scenario);
            check((unknown?"BLOCKED":"COMPLETED").equals(run.status().get("phase"))
                            &&unknown==SerialRuntimeJournal.needsReview(access.file,"world"),
                    "实做后结果未知时保留原请求，禁止再次试摆或派发 "+scenario+" "+run.status());
        }
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(IN,1,Collections.singletonList(0)).putStorageContainer(OUT,1,Collections.singletonList(0));
        for(int mode=0;mode<5;mode++){
            FakeAccess access=new FakeAccess();
            if(mode==1){access.bag.set(0,stack(first,2));access.deniedStores.add(IN.x);}
            if(mode==4){access.deniedStores.add(OUT.x);}
            access.put(IN,first,8);
            access.put(OUT,second,8);
            access.variantProducingFrozenResult=mode==2?Collections.emptyList():Arrays.asList(second,second);
            if(mode==3){for(int slot=0;slot<36;slot++){access.bag.set(slot,stack(slot<2?first:"private",64));}}
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,
                    Collections.singletonList(choice));
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int tick=0;tick<130&&run.running();tick++){access.sequence++;run.tick();}
            check(access.read(IN).count==8,"首箱材料数量足够但无法产出目标时不搬动");
            check(access.reached.stream().noneMatch(point->point.x==IN.x),"变体原生样本远读，不去未选中的材料仓");
            if(mode<2||mode==4){
                check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("TAKE","CRAFT"))
                        &&access.read(OUT).count==6,"从后续共享仓储只取原生预览命中的两件："+run.status());
            }else{
                check("BLOCKED".equals(run.status().get("phase"))&&access.actions.isEmpty()
                        &&access.read(OUT).count==8&&!Files.exists(access.file),
                        "无匹配结果或背包放不下时不搬运、不加工："+run.status());
            }
        }
    }

    private static void workbenchAcceptsGloveAppearance()throws Exception {
        String red="14:minecraft:wool:14:null", white="14:minecraft:wool:0:null";
        String target="20:ExtraUtilities:glove:0:null", alternate="20:ExtraUtilities:glove:238:null";
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"glove",target,1,1,
                Collections.singletonMap(red,2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("glove",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,1,table)));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(IN,1,Collections.singletonList(0)).putStorageContainer(OUT,1,Collections.singletonList(0));
        List<String> pattern=new ArrayList<>(Collections.nCopies(9,null));
        pattern.set(0,red);pattern.set(1,red);
        Set<String> allowed=new LinkedHashSet<>(Arrays.asList(red,white));
        List<Set<String>> candidates=new ArrayList<>(Collections.nCopies(9,null));
        candidates.set(0,allowed);candidates.set(1,allowed);
        WorkbenchSelection choice=WorkbenchSelection.select(recipe,pattern,Collections.singletonList(
                new WorkbenchSelection.Material(red,Collections.singletonList(red),red,allowed,false)),candidates);
        for(int mode=0;mode<4;mode++){
            FakeAccess access=new FakeAccess();
            if(mode==0){access.bag.set(0,stack(red,2));}
            else{access.put(IN,red,8);}
            if(mode==2){access.put(OUT,white,8);}
            access.gloveResult=true;
            access.gloveHasNbt=mode==3;
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",
                    mode==0?null:saved,null,Collections.singletonList(choice));
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int tick=0;tick<220&&run.running();tick++){access.sequence++;run.tick();}
            if(mode==3){
                check("BLOCKED".equals(run.status().get("phase"))&&access.actions.isEmpty()&&access.read(IN).count==8,
                        "带 NBT 的差异不按颜色替代，零取料和扣料");
            }else{
                check("COMPLETED".equals(run.status().get("phase"))
                        &&access.craftOutputs.equals(Collections.singletonList(mode==2?target:alternate)),
                        "红手套实际回执只确认一次，有白色材料时先满足白手套："+run.status());
                if(mode==2){check(access.read(IN).count==8&&access.read(OUT).count==6,"目标颜色优先取料");}
                if(mode==1){
                    check(access.read(IN).count==6,"只取替代色的净缺口");
                    SerialRouteWorldPort reopened=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",
                            saved,null,Collections.singletonList(choice));
                    SerialRouteRun retry=new SerialRouteRun(route,reopened);
                    for(int tick=0;tick<50&&retry.running();tick++){access.sequence++;retry.tick();}
                    check("COMPLETED".equals(retry.status().get("phase"))&&access.actions.equals(Arrays.asList("TAKE","CRAFT")),
                            "新一轮清点实际已得到的同族手套，不重复扣料或加工");
                }
            }
        }
    }

    private static void workbenchMaterialBeyondBackpack()throws Exception {
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"compress","block",258,1,Collections.singletonMap("ingot",9L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("workbench-large",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,257,table)));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(IN,1,Collections.singletonList(0)).putStorageContainer(OUT,1,Collections.singletonList(0));
        for(int last:new int[]{8,9}){
            FakeAccess access=new FakeAccess();
            for(int slot=0;slot<35;slot++){access.bag.set(slot,stack("ingot",64));}
            access.bag.set(35,stack("block",1));
            access.put(IN,"ingot",64);access.put(OUT,"ingot",last);
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,
                    Collections.singletonList(workbenchSelection(recipe,"ingot",9)));
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int tick=0;tick<4000&&run.running();tick++){access.sequence++;run.tick();}
            if(last==8){
                check("BLOCKED".equals(run.status().get("phase"))&&run.status().get("reason").toString().contains("×1")
                        &&access.actions.isEmpty()&&access.craftPreflights==0,"仓储差一件，满背包也须在首次写入前准确停止");
            }else{
                check("COMPLETED".equals(run.status().get("phase"))&&access.craftOutputs.size()==257
                        &&access.actions.get(0).equals("CRAFT")&&Collections.frequency(access.actions,"TAKE")==2,
                        "满背包先合成腾空间，只取净缺口，完成设定次数：" + run.status());
                check(access.read(IN).count==0&&access.read(OUT).count==0&&!SerialRuntimeJournal.needsReview(access.file,"world"),
                        "大数量合成只使用已确认搬运并留下可核验回执");
            }
        }
    }

    private static void workbenchCraftChain()throws Exception {
        String rawLog="13:minecraft:log:1:null";
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"tap","tap",1,1,
                Collections.singletonMap("part",2L),Collections.emptyMap(),Collections.singletonList(1),true);
        ExecutionPlan.Node part=new ExecutionPlan.Node(1,"part","part",2,2,
                Collections.singletonMap("board",1L),Collections.emptyMap(),Collections.singletonList(2),true);
        ExecutionPlan.Node board=new ExecutionPlan.Node(2,"board","board",1,2,
                Collections.singletonMap(rawLog,1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("tap",Arrays.asList(root,part,board),Collections.singletonList(0));
        SerialRoute.Node craft=SerialRoute.Node.craft("craft",0,1,table);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(craft));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(IN,1,Collections.singletonList(0));
        List<WorkbenchSelection> recipes=Arrays.asList(workbenchSelection(root,"part",2),
                workbenchSelection(part,"board",1),workbenchSelection(board,rawLog,1));
        for(String storageItem:Arrays.asList(rawLog,"part",null)){
            FakeAccess access=new FakeAccess();
            if(storageItem!=null){access.put(IN,storageItem,2);}
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,recipes);
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int tick=0;tick<150&&run.running();tick++){access.sequence++;run.tick();}
            List<String> expected=rawLog.equals(storageItem)?Arrays.asList("board","part","tap"):Collections.singletonList("tap");
            if(storageItem==null){
                check("BLOCKED".equals(run.status().get("phase"))&&access.craftOutputs.isEmpty()
                        &&run.status().get("reason").toString().contains("minecraft:log@1 ×1"),"叶子缺料时不加工任何中间件");
            }else{
                check("COMPLETED".equals(run.status().get("phase"))&&access.craftOutputs.equals(expected),
                        "仅绑定终稿也能逐级制造缺少的中间件，仓储现货优先且只有终稿确认计次");
                check(access.read(IN).count==(rawLog.equals(storageItem)?1:0),"按真实缺口取料，合成产率的余量留背包");
            }
        }
        FakeAccess interrupted=new FakeAccess();
        interrupted.bag.set(0,stack(rawLog,1));
        interrupted.failCraftAfterMutation=true;
        SerialRouteWorldPort port=new SerialRouteWorldPort(interrupted,()->interrupted.sequence,route,plan,"episode",saved,null,recipes);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<100;tick++){interrupted.sequence++;run.tick();}
        check("BLOCKED".equals(run.status().get("phase"))&&interrupted.craftOutputs.equals(Collections.singletonList("board"))
                &&SerialRuntimeJournal.needsReview(interrupted.file,"world"),"未知中间件结果保留写前证据且不重发或继续到下游");
    }

    private static void workbenchAggregatesBranchShortages()throws Exception {
        String log="13:minecraft:log:0:null",stick="15:minecraft:stick:0:null";
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        ExecutionPlan.Node frame=new ExecutionPlan.Node(1,"frame","frame",1,1,Collections.singletonMap(log,1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node handle=new ExecutionPlan.Node(2,"handle","handle",1,1,Collections.singletonMap(log,1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        for(boolean needsStick:new boolean[]{false,true}){
            Map<String,Long> parts=new LinkedHashMap<>();
            parts.put("frame",1L);parts.put("handle",1L);
            if(needsStick){parts.put(stick,1L);}
            ExecutionPlan.Node root=new ExecutionPlan.Node(0,"result","result",1,1,parts,
                    Collections.emptyMap(),Arrays.asList(1,2),true);
            ExecutionPlan plan=ExecutionPlan.compile("branch-shortage",Arrays.asList(root,frame,handle),
                    Collections.singletonList(0));
            SerialRoute route=new SerialRoute("world",PLAYER,0,
                    Collections.singletonList(SerialRoute.Node.craft("craft",0,1,table)));
            StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                    .putStorageContainer(IN,1,Collections.singletonList(0));
            List<String> grid=new ArrayList<>(Collections.nCopies(9,null));
            List<WorkbenchSelection.Material> materials=new ArrayList<>();
            int cell=0;
            for(String material:parts.keySet()){
                grid.set(cell++,material);
                materials.add(new WorkbenchSelection.Material(material,Collections.singletonList(material),material));
            }
            List<WorkbenchSelection> recipes=Arrays.asList(WorkbenchSelection.select(root,grid,materials),
                    workbenchSelection(frame,log,1),workbenchSelection(handle,log,1));
            for(int stocked=0;stocked<2;stocked++){
                FakeAccess access=new FakeAccess();
                if(stocked>0){access.put(IN,log,stocked);}
                SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,recipes);
                SerialRouteRun run=new SerialRouteRun(route,port);
                for(int tick=0;tick<100&&run.running();tick++){access.sequence++;run.tick();}
                String reason=run.status().get("reason").toString();
                check("BLOCKED".equals(run.status().get("phase"))&&reason.contains("minecraft:log@0 ×"+(2-stocked))
                        &&(!needsStick||reason.contains("minecraft:stick@0 ×1")),
                        "汇总不同分支的净缺料，同一件仓储物品只抵扣一次："+run.status());
                check(access.actions.isEmpty()&&access.craftPreflights==0&&access.journalActionIds.isEmpty()
                        &&access.read(IN).count==stocked,"完整备料失败不取料、不填格、不记录在途动作");
            }
        }
    }

    private static void workbenchRepeatedToolRecipes()throws Exception {
        String registry="gregtech:gt.metatool.01";
        String toolPrefix=registry.length()+":"+registry+":8:";
        String tool=toolPrefix+"compound{wear=i0;}",worn=toolPrefix+"compound{wear=i100;}";
        String spare=toolPrefix+"compound{wear=i20;}",wornSpare=toolPrefix+"compound{wear=i120;}";
        String reusable=toolPrefix+"compound{wear=i200;}";
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        Map<String,Long> toolInputs=new LinkedHashMap<>();
        toolInputs.put("metal",1L);toolInputs.put(tool,1L);
        ExecutionPlan.Node leftMetal=new ExecutionPlan.Node(1,"same-tool-recipe","plate",1,2,toolInputs,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node rightMetal=new ExecutionPlan.Node(2,"same-tool-recipe","plate",2,2,toolInputs,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node left=new ExecutionPlan.Node(3,"left","left",1,1,Collections.singletonMap("plate",1L),
                Collections.emptyMap(),Collections.singletonList(1),true);
        ExecutionPlan.Node right=new ExecutionPlan.Node(4,"right","right",1,1,Collections.singletonMap("plate",2L),
                Collections.emptyMap(),Collections.singletonList(2),true);
        Map<String,Long> targetInputs=new LinkedHashMap<>();
        targetInputs.put("left",1L);targetInputs.put("right",1L);
        ExecutionPlan.Node target=new ExecutionPlan.Node(0,"target","target",1,1,targetInputs,
                Collections.emptyMap(),Arrays.asList(3,4),true);
        ExecutionPlan plan=ExecutionPlan.compile("repeated-tool",Arrays.asList(target,left,right,leftMetal,rightMetal),
                Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,1,table)));
        WorkbenchSelection.Material reusableTool=new WorkbenchSelection.Material(tool,Collections.singletonList(tool),tool,
                Collections.singleton(tool),true);
        List<String> toolGrid=new ArrayList<>(Collections.nCopies(9,null));
        toolGrid.set(0,"metal");toolGrid.set(1,tool);
        List<WorkbenchSelection.Material> materials=Arrays.asList(
                new WorkbenchSelection.Material("metal",Collections.singletonList("metal"),"metal"),reusableTool);
        List<String> targetGrid=new ArrayList<>(Collections.nCopies(9,null));
        targetGrid.set(0,"left");targetGrid.set(1,"right");
        List<WorkbenchSelection> recipes=Arrays.asList(WorkbenchSelection.select(leftMetal,toolGrid,materials),
                WorkbenchSelection.select(rightMetal,toolGrid,materials),workbenchSelection(left,"plate",1),
                workbenchSelection(right,"plate",2),WorkbenchSelection.select(target,targetGrid,Arrays.asList(
                        new WorkbenchSelection.Material("left",Collections.singletonList("left"),"left"),
                        new WorkbenchSelection.Material("right",Collections.singletonList("right"),"right"))));
        for(int mode=0;mode<3;mode++){
            FakeAccess access=new FakeAccess();
            access.bag.set(0,stack("metal",2));
            access.bag.set(1,new Stack(tool,1,1,64));
            if(mode==2){access.bag.set(2,new Stack(spare,1,1,64));}
            access.craftToolReturns.put(tool,mode==0?new Stack(worn,1,1,64):stack(null,0));
            access.craftToolReturns.put(worn,new Stack(reusable,1,1,64));
            access.craftToolReturns.put(spare,new Stack(wornSpare,1,1,64));
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,null,recipes);
            SerialRouteRun run=new SerialRouteRun(route,port);
            boolean maintainedTargetCount=true;
            for(int tick=0;tick<160&&run.running();tick++){
                Map<String,Object> before=run.status();
                if("NODE".equals(before.get("phase"))&&!access.craftOutputs.contains("target")){
                    maintainedTargetCount&=Long.valueOf(1).equals(before.get("remaining"));
                }
                access.sequence++;run.tick();
            }
            check(maintainedTargetCount&&!SerialRuntimeJournal.needsReview(access.file,"world"),
                    "两个上游同配方的真实回执保留已确认状态，余量不抵扣绑定成品的制作次数");
            if(mode==1){
                check("BLOCKED".equals(run.status().get("phase"))&&access.craftOutputs.isEmpty()
                        &&access.craftedToolInputs.isEmpty()&&access.bag.get(0).count==2&&!Files.exists(access.file),
                        "原生预检确认工具下一次损坏且余下路线无备用，填格前停止："+run.status());
            }else{
                String remainingTool=mode==0?reusable:wornSpare;
                check("COMPLETED".equals(run.status().get("phase"))
                        &&access.craftOutputs.equals(Arrays.asList("plate","left","plate","right","target"))
                        &&access.craftedToolInputs.equals(Arrays.asList(tool,mode==0?worn:spare))
                        &&access.bag.stream().anyMatch(slot->remainingTool.equals(slot.item)),
                        "跨分支共享余产，第二次按磨损后的工具或备用工具加工，最终只完成一次绑定配方："
                                +run.status()+" / "+access.craftOutputs+" / "+access.craftedToolInputs);
            }
        }
    }

    private static void workbenchUsesDurableToolFromStorage()throws Exception {
        String disposable="17:ggfab:gt.ggfab.d1:7:null";
        String tool="23:gregtech:gt.metatool.01:10:compound{wear=i0;}";
        String worn="23:gregtech:gt.metatool.01:10:compound{wear=i100;}";
        String finalTool="23:gregtech:gt.metatool.01:10:compound{wear=i200;}";
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put("log",1L);inputs.put(disposable,1L);
        ExecutionPlan.Node boards=new ExecutionPlan.Node(0,"saw-boards","board",5,4,inputs,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("saw-boards",Collections.singletonList(boards),Collections.singletonList(0));
        List<String> declared=new ArrayList<>(Collections.nCopies(9,null));
        declared.set(0,"log");declared.set(1,disposable);
        List<Set<String>> candidates=new ArrayList<>(Collections.nCopies(9,null));
        candidates.set(0,Collections.singleton("log"));
        candidates.set(1,new LinkedHashSet<>(Arrays.asList(disposable,tool)));
        WorkbenchSelection recipe=WorkbenchSelection.select(boards,declared,Arrays.asList(
                new WorkbenchSelection.Material("log",Collections.singletonList("log"),"log"),
                new WorkbenchSelection.Material(disposable,Collections.singletonList(disposable),disposable)),candidates);
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,2,table)));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(IN,1,Collections.singletonList(0));
        for(int mode=0;mode<3;mode++){
            FakeAccess access=new FakeAccess();
            access.put(IN,tool,1);
            access.bag.set(0,stack("log",2));
            if(mode==2){access.bag.set(1,new Stack(tool,1,1,64));}
            access.craftToolReturns.put(tool,mode==0?new Stack(worn,1,1,64):stack(null,0));
            access.craftToolReturns.put(worn,new Stack(finalTool,1,1,64));
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,
                    Collections.singletonList(recipe));
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int tick=0;tick<160&&run.running();tick++){access.sequence++;run.tick();}
            if(mode==1){
                check("BLOCKED".equals(run.status().get("phase"))&&access.actions.isEmpty()&&access.read(IN).count==1,
                        "仓储预检已知锯用一次就坏且不够用，取料前停止："+run.status());
            }else if(mode==2){
                check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("CRAFT","TAKE","CRAFT")),
                        "先消耗背包锯，再取同一身份的仓储备用锯："+run.status()+" / "+access.actions);
            }else{
                check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("TAKE","CRAFT","CRAFT"))
                        &&access.craftedToolInputs.equals(Arrays.asList(tool,worn))
                        &&access.bag.stream().anyMatch(stack->finalTool.equals(stack.item)),
                        "共享箱只取一把锯，第二次使用首轮原生回执返还的磨损锯："+run.status()+" / "+access.actions);
            }
        }
    }

    private static void workbenchOrdinaryReturns()throws Exception {
        String filled="21:minecraft:milk_bucket:0:null",empty="16:minecraft:bucket:0:null";
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        ExecutionPlan.Node useEmpty=new ExecutionPlan.Node(1,"handle","handle",2,1,Collections.singletonMap(empty,1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node drain=new ExecutionPlan.Node(2,"cake","cake",2,1,Collections.singletonMap(filled,1L),
                Collections.singletonMap(empty,1L),Collections.emptyList(),true);
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put("handle",1L);inputs.put("cake",1L);
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"result","result",2,1,inputs,Collections.emptyMap(),Arrays.asList(1,2),true);
        ExecutionPlan plan=ExecutionPlan.compile("container-returns",Arrays.asList(root,useEmpty,drain),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,2,table)));
        List<String> grid=new ArrayList<>(Collections.nCopies(9,null));grid.set(0,"handle");grid.set(1,"cake");
        List<WorkbenchSelection> recipes=Arrays.asList(workbenchSelection(useEmpty,empty,1),workbenchSelection(drain,filled,1),
                WorkbenchSelection.select(root,grid,Arrays.asList(new WorkbenchSelection.Material("handle",Collections.singletonList("handle"),"handle"),
                        new WorkbenchSelection.Material("cake",Collections.singletonList("cake"),"cake"))));
        for(int mode=0;mode<4;mode++){
            FakeAccess access=new FakeAccess();
            access.bag.set(0,new Stack(filled,1,1,64));
            if(mode!=1){access.bag.set(1,new Stack(filled,1,1,64));}
            access.craftReturnStacks.put("cake",Collections.singletonList(new Stack(mode==2?"wrong-return":empty,1,16,64)));
            access.failCraftAfterMutation=mode==3;
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,null,recipes);
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int tick=0;tick<160&&run.running();tick++){access.sequence++;run.tick();}
            if(mode==0){
                check("COMPLETED".equals(run.status().get("phase"))&&access.craftOutputs.equals(
                        Arrays.asList("cake","cake","handle","handle","result","result")), "整轮按实物返还确认，空桶用于后续分支："+run.status());
                check(access.bag.stream().noneMatch(slot->filled.equals(slot.item)||empty.equals(slot.item))
                        &&access.bag.stream().filter(slot->"result".equals(slot.item)).mapToInt(slot->slot.count).sum()==2
                        &&!SerialRuntimeJournal.needsReview(access.file,"world"),"普通装料容器实际消耗，返还与后续消费守恒");
            }else if(mode==1){
                check("BLOCKED".equals(run.status().get("phase"))&&access.craftPreflights==0&&access.actions.isEmpty()
                        &&run.status().get("reason").toString().contains("minecraft:milk_bucket@0 ×1"),
                        "普通容器不是耐久工具，全部次数缺一桶时不能先做："+run.status());
            }else if(mode==2){
                check("BLOCKED".equals(run.status().get("phase"))&&access.craftPreflights==1&&access.actions.isEmpty()
                        &&access.journalActionIds.isEmpty()&&run.status().get("reason").toString().contains("原生工作台返还与配方不符"),
                        "实机预检返还不同，写前或实物动作均未发生："+run.status());
            }else{
                check("BLOCKED".equals(run.status().get("phase"))&&access.craftOutputs.equals(Collections.singletonList("cake"))
                        &&SerialRuntimeJournal.needsReview(access.file,"world"),"普通容器实际返还后的未知动作不允许重发或继续");
            }
        }
    }

    private static void workbenchRemoteStores()throws Exception {
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","part",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("workbench-remote",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,1,table)));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(IN,1,Collections.singletonList(0)).putStorageContainer(OUT,1,Collections.singletonList(0));
        for(int mode=0;mode<3;mode++){
            FakeAccess access=new FakeAccess();
            access.delayWalk=true;
            if(mode!=0){access.deniedStores.add(IN.x);}
            Endpoint source=mode==2?IN:OUT;
            access.put(source,"raw",1);
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,
                    Collections.singletonList(workbenchSelection(recipe,"raw",1)));
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int tick=0;tick<150&&run.running();tick++){access.sequence++;run.tick();}
            check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("TAKE","CRAFT"))
                            &&access.reached.stream().noneMatch(point->point.x==(source==OUT?IN.x:OUT.x))
                            &&access.firstReachRemoteReads>=2&&access.nearSourceReads==(mode==2?2:1),
                    "工作台只走到实际取料仓，远读无法核实且材料不足才补查，仍须取前复核 "+mode+" "+run.status()
                            +" remote="+access.remoteSourceReads+" near="+access.nearSourceReads);
        }
    }
    private static void workbenchStockPermissionChanges()throws Exception {
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","part",2,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("stock-changes",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,2,table)));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(IN,1,Collections.singletonList(0)).putStorageContainer(OUT,1,Collections.singletonList(0));
        for(int mode=0;mode<4;mode++){
            FakeAccess access=new FakeAccess();
            access.put(IN,"raw",2);access.put(OUT,"raw",2);
            if(mode==1){access.deniedTakeSource=IN;}
            if(mode==2){access.changeEveryTake=true;}
            if(mode==3){access.limitTakeToOne=true;}
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,
                    Collections.singletonList(workbenchSelection(recipe,"raw",1)));
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int tick=0;tick<200&&run.running();tick++){access.sequence++;run.tick();}
            if(mode==2){
                check("BLOCKED".equals(run.status().get("phase"))&&access.actions.isEmpty()&&access.journalActionIds.size()==4
                        &&!SerialRuntimeJournal.needsReview(access.file,"world"),"持续过时的取料请求有限重核，未执行回执不算扣料");
            }else{
                check("COMPLETED".equals(run.status().get("phase"))&&access.craftOutputs.size()==2,
                        "权限拒绝可换已配置来源或按一件重试："+run.status());
                check(access.read(IN).count==(mode==1?2:0)&&access.read(OUT).count==(mode==1?0:2),
                        "仅取相符仓储中的净缺口");
                if(mode==0){check(access.craftStockChecks.equals(Collections.singletonList(IN.x)),
                        "在首仓已可满足直接配方时不走访多余仓储");}
                if(mode==3){check(Collections.frequency(access.actions,"TAKE")==2,"只允许逐件取出的仓储仍可备料");}
            }
        }
    }

    private static WorkbenchSelection workbenchSelection(ExecutionPlan.Node node,String material,int count)throws Exception {
        List<String> pattern=new ArrayList<>(Collections.nCopies(9,null));
        for(int cell=0;cell<count;cell++){pattern.set(cell,material);}
        return WorkbenchSelection.select(node,pattern,Collections.singletonList(
                new WorkbenchSelection.Material(material,Collections.singletonList(material),material)));
    }

    private static void sharedFluidNetRequirement()throws Exception {
        String water="5:water:null";
        for(boolean fixed:new boolean[]{false,true}){
            FakeAccess f=new FakeAccess();f.realFluid=true;f.combinationCarriers=true;
            if(!fixed){f.bag.set(0,stack("other",1));}
            f.carrierAmounts.put(2,600);f.bag.set(2,stack("filled-600",1));f.fluidTotals=Collections.singletonMap(water,600L);
            f.carrierCapacities.put(5,1000);f.bag.set(5,stack("empty",1));if(fixed){f.fixedCarriers.add(5);}
            GenericFluidPort.Address inlet=new GenericFluidPort.Address("world",0,2,4,0,1),source=new GenericFluidPort.Address("world",0,3,4,0,1);
            f.fluidByPort=new LinkedHashMap<>();f.fluidByPort.put(3,2000);
            SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.FLUID_INPUT,water,1000,null,inlet);
            ExecutionPlan.Node root=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(water,1000L),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("net",Collections.singletonList(root),Collections.singletonList(0));
            StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putFluidPort(0,TaskConfiguration.Role.SOURCE,water,source);
            SerialRouteWorldPort port=new SerialRouteWorldPort(f,()->f.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(feed)),plan,"episode",saved);
            for(int i=0;i<500&&f.fluidGate==null;i++){
                f.sequence++;port.step(feed,1000);
                if(!fixed&&"other".equals(f.bag.get(0).item)&&f.combinationProbes.contains("0:400")){
                    f.bag.set(0,stack("empty",1));f.carrierCapacities.put(0,400);
                }
            }
            check(f.fluidGate!=null&&Integer.valueOf(fixed?1000:400).equals(((Map<?,?>)f.durable.get("action")).get("amountMb")),
                    "优先取净缺口，固定整桶仅取能用于本步的一件");
            check(fixed||Integer.valueOf(0).equals(((Map<?,?>)f.durable.get("action")).get("sourceSlot")),
                    "共享抽液分帧扫描期间更换背包，从首槽重扫");
        }
    }
    private static void parallelFluidRetryReadsSameTankOnce()throws Exception {
        String water="5:water:null";
        FakeAccess access=new FakeAccess();access.realFluid=true;access.combinationCarriers=true;
        access.fluidTotals=Collections.emptyMap();
        access.bag.set(2,stack("empty",1));access.carrierCapacities.put(2,1000);
        access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(3,0);
        GenericFluidPort.Address inlet=new GenericFluidPort.Address("world",0,2,4,0,1);
        GenericFluidPort.Address source=new GenericFluidPort.Address("world",0,3,4,0,1);
        SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.FLUID_INPUT,water,720,null,inlet);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"parallel-fluid", "product",1,1,
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(water,720L),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("parallel-fluid",Collections.singletonList(recipe),Collections.singletonList(0));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putFluidPort(0,TaskConfiguration.Role.SOURCE,water,source);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(feed));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        for(int tick=0;tick<80;tick++){access.sequence++;port.step(feed,720);}
        int readsBefore=access.fluidAdapterCreations+access.fluidCapturePolls;
        access.fluidByPort.put(3,720);
        check(port.retryParallelFluidInput(),"并行流体缺口允许同源重读一次");
        check(!port.retryParallelFluidInput(),"同一并行批次不得第二次重读流体来源");
        for(int tick=0;tick<180&&access.fluidGate==null;tick++){access.sequence++;port.step(feed,720);}
        int readsAfter=access.fluidAdapterCreations+access.fluidCapturePolls;
        check(access.fluidGate!=null&&readsAfter>readsBefore&&access.fluidWrites==0,
                "同一储罐新鲜读到720mB后形成一次写前动作，不重复投料");
    }
    private static void oldBatchBlocksExactFluidMutation()throws Exception {
        for(boolean intoMachine:new boolean[]{true,false}){
            FakeAccess access=new FakeAccess();access.realFluid=true;
            access.fluidTotals=Collections.emptyMap();access.bag.set(2,stack(intoMachine?"filled":"empty",1));
            access.fluidAmount=intoMachine?0:1000;access.lockedStation=2;
            GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
            SerialRoute.Node fluid=new SerialRoute.Node("locked-exact-fluid",intoMachine?SerialRoute.Kind.FLUID_INPUT:SerialRoute.Kind.FLUID_OUTPUT,
                    "5:water:null",1000,null,address);
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"exact-fluid","product",1,1,Collections.singletonMap("ore",1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(fluid));
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                    ExecutionPlan.compile("locked-exact-fluid",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
            for(int tick=0;tick<100&&access.fluidGate==null;tick++){access.sequence++;port.step(fluid,intoMachine?1000:0);}
            check(access.fluidGate!=null,"流体动作先写前记录");access.fluidGate.complete(null);
            boolean stopped=false;
            for(int tick=0;tick<25&&!stopped;tick++){
                try{access.sequence++;port.step(fluid,intoMachine?1000:0);}
                catch(IllegalStateException blocked){stopped=blocked.getMessage().contains("旧批次");}
            }
            check(stopped&&access.fluidWrites==0,"旧批次锁拦精确配方真实注液与抽液");
        }
    }
    private static void unknownFluidEvidence()throws Exception {
        FakeAccess f=new FakeAccess();f.realFluid=true;f.fluidTotals=Collections.emptyMap();f.bag.set(2,stack("filled",1));f.failCarrierReplace=true;
        GenericFluidPort.Address inlet=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node feed=new SerialRoute.Node("unknown",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,inlet);
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(f,()->f.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(feed)),
                ExecutionPlan.compile("unknown",Collections.singletonList(root),Collections.singletonList(0)),"episode",null);
        for(int i=0;i<100&&f.fluidGate==null;i++){f.sequence++;port.step(feed,1000);}
        Object original=f.durable.get("action");f.fluidGate.complete(null);
        String reason="";
        for(int i=0;i<50&&reason.isEmpty();i++){try{f.fluidGate.complete(null);f.sequence++;port.step(feed,1000);}catch(IllegalStateException failed){reason=failed.getMessage();}}
        Map<?,?> receipt=(Map<?,?>)f.durable.get("receipt");
        check(reason.contains("carrier callback")&&original.equals(f.durable.get("action"))&&receipt!=null&&"UNKNOWN".equals(receipt.get("status"))
                &&Integer.valueOf(1000).equals(receipt.get("actualMb"))&&SerialRuntimeJournal.needsReview(f.file,"world"),"已填液的异常必须保留原写前申请、读回事实和具体原因");
        check("UNKNOWN".equals(port.failureDetails().get("feedState")),"注液回执未知不能宣称尚未投料或已确认");
        try{port.servicePending(false);throw new AssertionError("未知请求不可恢复执行");}
        catch(IllegalStateException expected){check(f.fluidWrites==1,"失败后不再填液");}
    }
    private static void scanSharedInventoryOnce()throws Exception {
        FakeAccess access=new FakeAccess();
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.singletonMap("material",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("shared-box",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint anchor=Endpoint.inventory("world",0,6,4,0,128,0,1);
        StationBindings storage=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(anchor,128,Arrays.asList(0,64,127));
        access.put(Endpoint.inventory("world",0,6,4,0,128,63,1),"material",1);
        SerialRoute.Node node=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"material",1,IN,null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(node,new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,OUT,null)));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",storage);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int ticks=0;ticks<12&&run.missing()==null;ticks++){access.sequence++;run.tick();}
        check(run.missing()!=null&&run.missing().amount==1&&access.actions.isEmpty(),"非授权槽的同料不能满足取料");
        check(access.groupReads==1,"同箱同面全部已选槽一次观察，空箱不逐槽复读");

        FakeAccess changed=new FakeAccess();
        changed.allowedSide=0;changed.put(anchor,"material",1);
        port=new SerialRouteWorldPort(changed,()->changed.sequence,route,plan,"episode",storage);
        changed.sequence++;port.step(node,1);
        Endpoint last=Endpoint.inventory("world",0,6,4,0,128,127,1);
        changed.allowedSide=1;changed.put(last,"material",1);
        for(int tick=0;tick<4&&changed.durable==null;tick++){changed.sequence++;port.step(node,1);}
        check(changed.durable!=null&&((Map<?,?>)((Map<?,?>)changed.durable.get("action")).get("source")).get("slot").equals(127),
                "首槽拒绝后跨刻重读余下授权槽，能看到原本空槽刚收到的物品");
        for(boolean fallback:new boolean[]{false,true}){
            FakeAccess projected=new FakeAccess();projected.projectedSourceX=anchor.x;
            Endpoint ordinary=Endpoint.inventory("world",0,8,4,0,27,0,1);
            projected.put(anchor,"material",1);projected.put(ordinary,"material",1);
            StationBindings selection=fallback?storage.putStorageContainer(ordinary,27,Collections.singletonList(0)):storage;
            SerialRouteRun selectionRun=new SerialRouteRun(route,new SerialRouteWorldPort(projected,()->projected.sequence,route,plan,"episode",selection));
            for(int tick=0;tick<20&&selectionRun.running()&&projected.durable==null;tick++){projected.sequence++;selectionRun.tick();}
            if(fallback){
                check(projected.durable!=null&&((Map<?,?>)((Map<?,?>)projected.durable.get("action")).get("source")).get("x").equals(ordinary.x),
                        "投影箱有料时仍可从另一个普通仓储取料");
            }else{
                check(projected.durable==null&&selectionRun.missing()==null&&String.valueOf(selectionRun.status().get("reason")).contains("深储桶或抽屉"),
                        "只配置投影来源时说明无法核实真实数量");
            }
        }
    }
    private static void refreshFluidBeforeJournal()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();
        access.bag.set(2,stack("empty",1));access.fluidAmount=1000;access.depletePreparing=true;
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node node=new SerialRoute.Node("fluid-refresh-before",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",1000,null,address);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(node)),
                ExecutionPlan.compile("fluid-refresh-before",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        for(int tick=0;tick<60;tick++){access.sequence++;port.step(node,0);}
        check(access.fluidCapturePolls>=8&&access.fluidJournalWrites==0&&access.fluidWrites==0,"准备期间自然耗尽仅刷新观察，没有写前记录或实际动作");
        access.fluidAmount=1000;
        for(int tick=0;tick<100&&access.fluidGate==null;tick++){access.sequence++;port.step(node,0);}
        check(access.fluidGate!=null&&access.fluidWrites==0,"流体恢复后同节点重新规划，不需新开任务");
    }
    private static void refreshDurableFluidCandidate()throws Exception {
        for(boolean fill:new boolean[]{true,false}){for(int mode=0;mode<3;mode++){
            FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.holdNotApplied=true;
            access.bag.set(2,stack(fill?"filled":"empty",1));access.fluidAmount=fill?0:1000;
            if(!fill){access.bag.set(3,stack("empty",1));}
            GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
            SerialRoute.Node node=new SerialRoute.Node("fluid-refresh",fill?SerialRoute.Kind.FLUID_INPUT:SerialRoute.Kind.FLUID_OUTPUT,
                    "5:water:null",1000,null,address);
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(node)),
                    ExecutionPlan.compile("fluid-refresh",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
            for(int tick=0;tick<150&&access.fluidGate==null;tick++){access.sequence++;port.step(node,1000);}
            check(access.fluidGate!=null&&access.fluidWrites==0,"流体旧候选已写前但零真实填排");
            Object original=access.durable.get("action");CompletableFuture<Void> first=access.fluidGate;
            access.fluidAmount+=1000;first.complete(null);
            for(int tick=0;tick<100&&access.notAppliedFile==null;tick++){access.sequence++;port.step(node,1000);}
            check(access.notAppliedFile!=null&&access.fluidWrites==0&&access.fluidReplaces==0,"罐体自然变化后记录未执行事实，不写罐体或载体");
            Map<?,?> receipt=(Map<?,?>)access.durable.get("receipt");
            check(original.equals(receipt.get("request")),"流体未执行回执携带完整原请求");
            Map<String,Object> held=access.durable;
            for(int tick=0;tick<10;tick++){access.sequence++;port.step(node,1000);}
            check(held==access.durable&&access.fluidWrites==0,"未执行事实文件确认前不生成替代流体动作");
            if(mode==1){port.discard();access.notAppliedFile.complete(null);check(port.servicePending(false)&&access.fluidWrites==0,"取消后晚到文件不填排");continue;}
            if(mode==2){
                access.notAppliedFile.completeExceptionally(new IllegalStateException("disk"));
                try{access.sequence++;port.step(node,1000);throw new AssertionError("文件失败必须保留阻断");}
                catch(java.util.concurrent.ExecutionException expected){check(access.fluidWrites==0,"未执行回执写失败不替代派发");}
                continue;
            }
            access.notAppliedFile.complete(null);
            for(int tick=0;tick<150&&access.fluidGate==first;tick++){access.sequence++;port.step(node,1000);}
            check(access.fluidGate!=first&&!original.equals(access.durable.get("action"))&&access.fluidWrites==0,"仅确认原未执行事实后才按当前罐体规划新请求 fill="+fill+" polls="+access.fluidCapturePolls+" slot="+access.lastProbeSlot+" gate="+(access.fluidGate!=first));
            access.fluidGate.complete(null);
            for(int tick=0;tick<30&&access.fluidWrites==0;tick++){access.sequence++;port.step(node,1000);}
            check(access.fluidWrites==1&&access.fluidReplaces==1&&access.fluidAmount==(fill?2000:1000),"新鲜流体动作只执行一次并保持实际mB守恒");
        }}
    }
    private static void obsoleteReceiptMustFinish()throws Exception {
        for(int mode=0;mode<3;mode++){
            Fixture fixture=new Fixture(false);fixture.access.handle(1);
            fixture.access.growOutputAfterJournal=true;fixture.access.holdNotApplied=true;
            for(int tick=0;tick<100&&fixture.access.notAppliedFile==null;tick++){fixture.tick(1);}
            check(fixture.access.notAppliedFile!=null&&fixture.access.transferAttempts==1,
                    "未执行回执尚未确认前只发生原投料，零收取："+fixture.run.status()+" attempts="+fixture.access.transferAttempts);
            Map<String,Object> original=fixture.access.durable;fixture.tick(10);
            check(fixture.access.durable==original&&fixture.access.transferAttempts==1,"回执等待中不建立新动作或更换旧请求");
            if(mode==1){fixture.run.pause();fixture.port.discard();fixture.access.notAppliedFile.complete(null);}
            else if(mode==2){fixture.access.notAppliedFile.completeExceptionally(new IllegalStateException("disk"));}
            else{fixture.access.notAppliedFile.complete(null);}
            fixture.tick(100);
            if(mode==0){check("COMPLETED".equals(fixture.run.status().get("phase"))&&fixture.access.transferAttempts==2,"未执行事实文件成功后才允许新鲜收取一次");}
            else{check(fixture.access.transferAttempts==1&&!fixture.run.running(),"Esc或回执文件失败后不派发替代收取");}
        }
    }
    private static void refreshDurableCandidateBeforeMutation()throws Exception {
        Fixture fixture=new Fixture(false);fixture.access.handle(1);fixture.access.growOutputAfterJournal=true;
        fixture.tick(100);
        check("COMPLETED".equals(fixture.run.status().get("phase"))&&fixture.access.actions.equals(Arrays.asList("FEED","COLLECT")),
                "已落盘收取请求过时但尚未发生动作时，先保存未执行回执再原节点重新规划");
        check(fixture.access.notAppliedReceipts==1&&fixture.access.transferAttempts==2,
                "旧动作具有明确未执行回执，只有新动作真正收取一次");
        check(fixture.access.bag.stream().filter(stack->"product".equals(stack.item)).mapToInt(stack->stack.count).sum()==4,
                "写前等待时产物从2件增加到4件，重新规划按当前库存收取");
    }
    private static void refreshCandidateBeforeJournal()throws Exception {
        Fixture fixture=new Fixture(false);fixture.access.handle(1);fixture.access.growOutputDuringCandidate=true;
        fixture.tick(100);
        check("COMPLETED".equals(fixture.run.status().get("phase")),"机器继续出料使候选过时时原输出节点自动重新观察并完成");
        check(fixture.access.actions.equals(Arrays.asList("FEED","COLLECT"))&&fixture.access.transferAttempts==2,
                "重新观察候选不回首节点重复投料，真实投入及收取各一次");
        check(fixture.access.bag.stream().filter(stack->"product".equals(stack.item)).mapToInt(stack->stack.count).sum()==3,
                "输出候选从2件刷新为当前3件，收取量与当前库存一致");
        check(!SerialRuntimeJournal.needsReview(fixture.access.file,"world"),"只有新鲜收取请求建立WAL且最终回执闭合");
    }
    private static void fullBagMergeReadCanWait()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.bagAlwaysSliced=true;
        for(int slot=0;slot<36;slot++){access.bag.set(slot,stack(slot==2?"filled":"occupied",1));}
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node input=new SerialRoute.Node("full-fluid-input",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,address);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(input)),
                ExecutionPlan.compile("full-fluid-input",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        for(int tick=0;tick<100&&access.fluidGate==null;tick++){access.sequence++;port.step(input,1000);}
        check(access.fluidGate!=null&&access.fluidWrites==0,
                "满包无需合堆时，分片读取完整基线后可继续同槽返还的合法注液准备");
    }
    private static void incrementalFluidMove()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();
        access.bag.set(2,stack("filled",1));access.fluidReadBusy=3;
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node input=new SerialRoute.Node("fluid-input",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,address);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(input)),
                ExecutionPlan.compile("fluid-incremental",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        for(int tick=0;tick<6;tick++){access.sequence++;port.step(input,1000);}
        check(access.fluidGate==null&&access.fluidWrites==0&&access.fluidCapturePolls>0,
                "真实准备观察尚未完成时无WAL也无填排");
        for(int tick=0;tick<100&&access.fluidGate==null;tick++){access.sequence++;port.step(input,1000);}
        check(access.fluidGate!=null&&access.lastProbeSlot==2&&access.fluidWrites==0,
                "候选满载槽在流体端口读取等待后仍保留，完整分片准备才建立写前记录");
        check(SerialRuntimeJournal.needsReview(access.file,"world")&&access.fluidAdapterCreations==1,"分片准备复用同一个流体端口并保留完整WAL");
        Object action=access.durable.get("action");
        check(((Number)((Map<?,?>)action).get("sequence")).longValue()<access.sequence&&access.fluidCapturePolls>=8,
                "多片准备保持首次服务端序号，真实准备器核对同一动作身份");
        for(int tick=0;tick<10;tick++){access.sequence++;port.step(input,1000);}
        check(access.fluidWrites==0&&action.equals(access.durable.get("action")),"写前Future等待期间不重新准备或改请求身份");
        access.fluidGate.complete(null);
        for(int tick=0;tick<20&&access.fluidWrites==0;tick++){access.sequence++;port.step(input,1000);}
        check(access.fluidWrites==1&&access.fluidReplaces==1&&access.bag.get(2).item.equals("empty")&&access.fluidAmount==1000,
                "完整真实联合协调器执行填排和载体各一次");
        check(access.fluidJournalWrites==2,"一次联合动作只写原请求与完整回执各一次");
        check(SerialRuntimeJournal.needsReview(access.file,"world")==false,"完整联合回执落盘后才闭合在途记录");
        access.fluidGate.complete(null);
        for(int tick=0;tick<10;tick++){access.sequence++;port.step(input,1000);if(access.fluidGate!=null){access.fluidGate.complete(null);}}
        check(access.fluidWrites==1,"回执等待和后续tick不重复注液");
        FakeAccess single=new FakeAccess();single.realFluid=true;single.fluidTotals=Collections.emptyMap();
        single.bag.set(2,stack("filled",1));single.disposable=true;
        SerialRouteWorldPort consume=new SerialRouteWorldPort(single,()->single.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(input)),
                ExecutionPlan.compile("fluid-disposable",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        BackpackLedger account=new BackpackLedger();account.observe(single.bag);consume.manageSpace(account);
        for(int tick=0;tick<120;tick++){
            single.sequence++;consume.step(input,1000);
            if(single.fluidGate!=null){single.fluidGate.complete(null);}
            if(single.fluidJournalWrites==2&&consume.servicePending(false)){break;}
        }
        check(single.fluidWrites==1&&single.bag.get(2).count==0&&single.fluidJournalWrites==2,
                "一次性载体只消耗一件，回执落盘后不返还空件");
        List<Stack> restocked=new ArrayList<>(single.bag);restocked.set(2,stack("filled",1));
        account.confirmed(single.bag,restocked);
        check(account.movable("filled")==1,"单人一次性私人载体用完后，本轮重新取到的同种物品仍可暂存");
        FakeAccess cancelled=new FakeAccess();cancelled.realFluid=true;cancelled.fluidTotals=Collections.emptyMap();cancelled.bag.set(2,stack("filled",1));
        SerialRouteWorldPort stop=new SerialRouteWorldPort(cancelled,()->cancelled.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(input)),
                ExecutionPlan.compile("fluid-stop",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        for(int tick=0;tick<100&&cancelled.fluidGate==null;tick++){cancelled.sequence++;stop.step(input,1000);}
        stop.discard();cancelled.fluidGate.complete(null);
        check(stop.servicePending(false)&&cancelled.fluidWrites==0&&cancelled.fluidDiscarded
                &&SerialRuntimeJournal.needsReview(cancelled.file,"world"),"取消后迟到文件不填排，不清原WAL且丢弃读取");
        FakeAccess early=new FakeAccess();early.realFluid=true;early.fluidTotals=Collections.emptyMap();early.bag.set(2,stack("filled",1));
        SerialRouteWorldPort preparing=new SerialRouteWorldPort(early,()->early.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(input)),
                ExecutionPlan.compile("fluid-early-stop",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        early.sequence++;preparing.step(input,1000);preparing.discard();
        check(early.fluidJournalWrites==0&&early.fluidWrites==0&&early.fluidDiscarded,
                "准备中取消只撤销读取，没有写前文件或真实动作");
    }
    private static void missingHydrogenStopsBeforePickup()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.singletonMap("8:hydrogen:null",600L);
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node input=new SerialRoute.Node("first",SerialRoute.Kind.FLUID_INPUT,"8:hydrogen:null",1000,null,address);
        SerialRoute.Node output=new SerialRoute.Node("final",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",1000,null,address);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(input,output));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe",output.identity,1000,1000,
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(input.identity,1000L),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB,true);
        ExecutionPlan plan=ExecutionPlan.compile("missing-hydrogen",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<150&&run.running();tick++){access.sequence++;run.tick();}
        SerialRouteRun.Missing need=run.missing();
        check(need!=null&&need.fluid&&need.amount==400&&need.remaining==1000&&need.nodeIndex==0
                        &&input.identity.equals(need.identity),"缺料按现货量扣除，保留当前节点与剩余投料量");
        check(access.fluidWrites==0&&access.fluidJournalWrites==0,"缺少首批氢气时没有真实搬运");
    }
    private static void supplyStopsAtParentTarget()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;
        String water="5:water:null";
        access.fluidTotals=Collections.singletonMap(water,600L);
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node input=new SerialRoute.Node("input",SerialRoute.Kind.FLUID_INPUT,water,1000,null,address);
        SerialRoute waiting=new SerialRoute("world",PLAYER,0,Collections.singletonList(input));
        SerialRouteRun parent=new SerialRouteRun(waiting,new SerialRouteRun.Ports(){
            public Boolean goalMet(){return false;}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){return SerialRouteRun.Progress.shortage(400);}
            public SerialRouteRun.Progress finishRound(){throw new AssertionError("投料未完成");}
        });
        parent.tick();parent.tick();
        SerialRoute.Node output=new SerialRoute.Node("output",SerialRoute.Kind.FLUID_OUTPUT,water,1000,null,address);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe",water,20000,1000,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("supply-goal",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute child=waiting.withNodes(Collections.singletonList(output));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,child,plan,"episode",null,parent.missing());
        check(Boolean.FALSE.equals(port.goalMet()),"已有600mB时本次只需额外生产400mB");
        port.finishRound();access.fluidTotals=Collections.singletonMap(water,1600L);access.sequence++;
        check(Boolean.TRUE.equals(port.goalMet())&&access.fluidTotals.get(water)==1600L,
                "一批1000mB后满足父投料目标，旧树保存的20000mB不会触发下一批");
        SerialRouteWorldPort noGain=new SerialRouteWorldPort(access,()->access.sequence,child,plan,"episode",null,parent.missing());
        access.fluidTotals=Collections.singletonMap(water,600L);
        check(Boolean.FALSE.equals(noGain.goalMet()),"缺口未满足时可运行首轮");
        noGain.finishRound();access.sequence++;
        try{noGain.goalMet();throw new AssertionError("补料无净增加应停止");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("没有增加"),"无净增加不得无限派发下一轮");}
    }
    private static void incrementalFluidDrain(String selected,String other)throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();
        access.fluidName=selected;access.otherFluidName=other;
        access.bag.set(2,stack("empty",1));access.fluidAmount=1000;access.fluidReadBusy=2;
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node output=new SerialRoute.Node("fluid-output",SerialRoute.Kind.FLUID_OUTPUT,selected.length()+":"+selected+":null",1000,null,address);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(output)),
                ExecutionPlan.compile("fluid-drain",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        for(int tick=0;tick<150&&access.fluidGate==null;tick++){access.sequence++;port.step(output,0);}
        check(access.fluidGate!=null&&access.fluidWrites==0&&access.fluidAdapterCreations==1,
                "输出容量检查和分片准备复用真实流体协调器，未确认写前记录零抽液");
        access.fluidGate.complete(null);
        access.delayWalk=true;
        for(int tick=0;tick<2;tick++){access.sequence++;port.step(output,0);}
        check(access.walk!=null&&access.walk.x==address.x&&access.fluidWrites==0,"抽液前漂离须等原端口重新可达");
        for(int tick=0;tick<30&&access.fluidWrites==0;tick++){access.sequence++;port.step(output,0);}
        check(access.fluidWrites==1&&access.fluidReplaces==1&&access.fluidAmount==0&&"filled".equals(access.bag.get(2).item)
                &&access.fluidJournalWrites==2,"抽液与满载件返还各一次，完整回执闭合原请求");
        access.fluidGate.complete(null);
        for(int tick=0;tick<5;tick++){access.sequence++;port.step(output,0);}
        check(access.fluidWrites==1,"抽液回执确认后不会重发空罐抽液");
        check(output.identity.equals(access.lastDrainedIdentity)&&access.fluidTanks(output.fluid).get(1).amountMb==500,
                "只抽取配置身份，同一端口另一项流体保持原量");
    }
    private static void incrementalNodeReads()throws Exception {
        Fixture drift=new Fixture(false);drift.access.handle(1);drift.access.autoProduce=true;
        for(int tick=0;tick<30&&!drift.port.hasPending();tick++){drift.tick(1);}
        check(drift.port.hasPending()&&drift.access.transferAttempts==0,"等待真实写前文件");
        drift.access.delayWalk=true;
        drift.tick(2);
        check(drift.access.transferAttempts==0&&drift.access.walk!=null&&drift.access.walk.x==IN.x,
                "写前文件落盘期间漂离，回原机器前禁止搬运");
        drift.tick(80);
        check("COMPLETED".equals(drift.run.status().get("phase"))&&drift.access.transferAttempts==2,
                "回到真实站点后只投收各一次");
        Fixture delayed=new Fixture(false);delayed.access.handle(1);delayed.access.autoProduce=true;
        delayed.access.slotBusy=3;delayed.access.bagBusy=3;delayed.access.allowedBusy=3;delayed.access.transferBusy=3;
        delayed.tick(100);
        check("COMPLETED".equals(delayed.run.status().get("phase"))&&delayed.access.transferAttempts==2,
                "节点背包、槽位、许可及写前核验分别等待后仍一次投料一次收货");
        check(delayed.access.permissionIds.size()==1&&delayed.access.executionIds.size()==1,
                "同一分片准备和执行始终保留原actionId，不每tick创建新动作");
        Fixture cancelled=new Fixture(false);cancelled.access.handle(1);cancelled.access.transferBusy=100;
        cancelled.tick(12);
        check(SerialRuntimeJournal.needsReview(cancelled.access.file,"world")&&cancelled.access.transferAttempts==0,
                "分片执行前等待保留同一WAL且没有搬运");
        check(!cancelled.port.servicePending(true),"停止分片物品不能用空回执消除未知记录");
        cancelled.run.pause();cancelled.port.discard();cancelled.tick(20);
        check(cancelled.access.transferAttempts==0&&SerialRuntimeJournal.needsReview(cancelled.access.file,"world"),
                "停止后迟到tick不搬运，不清原在途记录");
    }
    private static void goalReadBudgetRecovery()throws Exception {
        Fixture sliced=new Fixture(false);sliced.access.goalReadBusy=3;
        sliced.tick(1);sliced.run.tick();
        check(sliced.run.running()&&sliced.access.goalPolls==1&&sliced.access.backpackReads==0&&sliced.access.durable==null,
                "目标分帧读取每服务端序号只推进一次，半快照不派发节点");
        sliced.tick(2);
        check(sliced.access.goalPolls==3&&sliced.access.backpackReads==0&&sliced.access.actions.isEmpty(),"正常分帧等待不消耗错误重试额度或读完整同步背包");
        sliced.access.bag.set(5,stack("product",2));sliced.tick(1);
        check("COMPLETED".equals(sliced.run.status().get("phase")),"分帧最终完整观察返回后才判断目标");
        Fixture cancelledSlice=new Fixture(false);cancelledSlice.access.goalReadBusy=10;cancelledSlice.tick(1);
        cancelledSlice.run.pause();cancelledSlice.port.discard();cancelledSlice.tick(10);
        check(cancelledSlice.access.goalPolls==1&&cancelledSlice.access.goalDiscarded,"取消直接丢弃分帧读取对象，迟到tick不再检查物品");
        Fixture transientRead=new Fixture(false);transientRead.access.backpackBudgetFailures=1;
        transientRead.tick(1);
        check(transientRead.run.running()&&transientRead.access.actions.isEmpty()&&transientRead.access.durable==null,
                "首次目标纯读预算超时让出tick，未执行节点或落盘");
        transientRead.run.tick();
        check(transientRead.access.backpackReads==1,"同一服务端观察序号不得重复耗时读取");
        transientRead.access.bag.set(5,stack("product",2));transientRead.tick(1);
        check("COMPLETED".equals(transientRead.run.status().get("phase"))&&transientRead.access.backpackReads==2
                &&transientRead.access.actions.isEmpty(),"隔tick重新读取整包，按新实物判断足量，零搬运");
        Fixture persistent=new Fixture(false);persistent.access.backpackBudgetFailures=10;persistent.tick(20);
        check("BLOCKED".equals(persistent.run.status().get("phase"))&&persistent.access.backpackReads==4
                &&persistent.access.durable==null,"持续超时最多初次加三次重读，第四次仍超时则停止");
        Fixture ordinary=new Fixture(false);ordinary.access.backpackFailure=new ReflectiveOperationException("通用库存合作预算超限");ordinary.tick(10);
        check("BLOCKED".equals(ordinary.run.status().get("phase"))&&ordinary.access.backpackReads==1,
                "同文字普通异常不是读取预算标记，不重试权限或身份错误");
        Fixture paused=new Fixture(false);paused.access.backpackBudgetFailures=1;paused.tick(1);paused.run.pause();paused.tick(10);
        check(paused.access.backpackReads==1&&"PAUSED".equals(paused.run.status().get("phase")),"等待重读时暂停不再读包或派发节点");
        Fixture action=new Fixture(false);action.access.handle(1);action.tick(1);action.access.backpackBudgetFailures=1;action.tick(10);
        check("BLOCKED".equals(action.run.status().get("phase"))&&action.access.backpackReads==2
                &&action.access.actions.isEmpty(),"节点阶段同类超时仍停止，不扩大到可能有动作的范围");
        Fixture uncertain=new Fixture(false);uncertain.access.handle(1);uncertain.access.transferBudgetFailure=true;uncertain.tick(30);
        check("BLOCKED".equals(uncertain.run.status().get("phase"))&&uncertain.access.transferAttempts==1
                &&SerialRuntimeJournal.needsReview(uncertain.access.file,"world"),"实际搬运抛同类预算异常仍保留未知WAL，绝不重发");
    }
    private static void refreshBackpackBeforeJournal()throws Exception {
        Fixture fixture=new Fixture(false);
        FakeAccess access=fixture.access;
        access.checkBackpackCurrent=true;
        access.handle(1);
        access.allowedBusy=1;
        for(int tick=0;tick<10&&access.permissionIds.isEmpty();tick++){fixture.tick(1);}
        check(access.permissionIds.size()==1&&access.durable==null,"旧材料候选的许可尚未完成，未建立写前记录");
        access.bag.set(5,access.bag.get(0));
        access.bag.set(0,stack(null,0));
        fixture.tick(100);
        check("COMPLETED".equals(fixture.run.status().get("phase")),"材料换槽后重新检索并完成原任务");
        check(access.actions.equals(Arrays.asList("FEED","COLLECT"))&&access.executedBagSlots.get(0)==5,
                "真实投料只消费新槽一次");
        check(Collections.disjoint(access.permissionIds,access.journalActionIds)&&access.journalActionIds.size()==2,
                "旧许可候选未写入日志，新候选各有自己的写前记录");
    }
    private static void refreshBackpackCapacity()throws Exception {
        for(boolean stillFits:new boolean[]{true,false}){
            Fixture fixture=new Fixture(true);
            FakeAccess access=fixture.access;
            access.checkBackpackCurrent=true;
            access.values.put(OUT.physicalSlotId(),stack("product",2));
            for(int slot=0;slot<35;slot++){access.bag.set(slot,stack("occupied-"+slot,64));}
            access.allowedBusy=1;
            for(int tick=0;tick<10&&access.permissionIds.isEmpty();tick++){fixture.tick(1);}
            check(access.permissionIds.size()==1&&access.durable==null,"收货空间候选正在等待许可，未写前落盘");
            access.bag.set(35,stack("picked-up",1));
            if(stillFits){access.bag.set(6,stack(null,0));}
            fixture.tick(100);
            if(stillFits){
                check("COMPLETED".equals(fixture.run.status().get("phase"))&&access.actions.equals(Collections.singletonList("COLLECT"))
                        &&access.executedBagSlots.equals(Collections.singletonList(6))&&access.bag.get(6).count==2,
                        "容量仍足够时收货改用腾出的槽位");
            }else{
                check("BLOCKED".equals(fixture.run.status().get("phase"))&&access.durable==null&&access.actions.isEmpty(),
                        "新快照确认没有收货空间后停止，零写前记录和实物搬运");
                check(String.valueOf(fixture.run.status().get("reason")).contains("背包空间不足"),"缺收货空间时说明具体原因");
            }
            check(Collections.disjoint(access.permissionIds,access.journalActionIds),"过时的接收槽未写入日志");
        }
    }
    private static void refreshBackpackGoal()throws Exception {
        Fixture ticking=new Fixture(false);
        ticking.access.changingSearch=true;ticking.access.bag.set(6,stack("product",2));
        ticking.tick(20);
        check("COMPLETED".equals(ticking.run.status().get("phase"))&&ticking.access.freshReads==1
                &&ticking.access.durable==null,"普通路线无法跨刻观察时须同刻重核成品，不得一直等待");

        Fixture fixture=new Fixture(false);
        FakeAccess access=fixture.access;
        access.checkBackpackCurrent=true;
        access.goalSnapshotChange=()->access.bag.set(5,stack("product",2));
        fixture.tick(1);
        check(fixture.run.running()&&access.goalPolls==1&&access.durable==null,"目标核对快照失效时丢弃旧判断，未启动任何搬运");
        fixture.run.tick();
        check(access.goalPolls==1,"同一个服务端序号不重复失效的目标读取");
        fixture.tick(2);
        check("COMPLETED".equals(fixture.run.status().get("phase"))&&access.goalPolls==1&&access.freshReads==1&&access.actions.isEmpty()&&access.durable==null,
                "自动重查后按新拾取的成品判断目标已满足，零写前记录");
    }
    private static void refreshBackpackFluidPrepare()throws Exception {
        FakeAccess access=new FakeAccess();
        access.realFluid=true;access.checkBackpackCurrent=true;access.fluidTotals=Collections.emptyMap();
        access.bag.set(2,stack("filled",1));
        access.bag.set(16,stack("clock-0",1));
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node input=new SerialRoute.Node("fluid-backpack-refresh",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,address);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(input));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                ExecutionPlan.compile("fluid-backpack-refresh",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        for(int tick=0;tick<50&&access.fluidCapturePolls==0;tick++){access.sequence++;port.step(input,1000);}
        check(access.fluidCapturePolls>0&&access.durable==null,"旧流体候选已进入分帧准备，尚无写前记录");
        access.bag.set(5,access.bag.get(2));access.bag.set(2,stack(null,0));access.carrierAmounts.put(5,1000);
        for(int tick=0;tick<100&&access.fluidGate==null;tick++){
            access.sequence++;access.bag.set(16,stack("clock-"+tick,1));port.step(input,1000);
        }
        Map<?,?> action=access.durable==null?Collections.emptyMap():(Map<?,?>)access.durable.get("action");
        check(access.fluidDiscarded&&Integer.valueOf(5).equals(action.get("sourceSlot"))
                &&access.fluidJournalWrites==1&&access.fluidWrites==0,"丢弃过时流体准备，只为新容器槽建立写前记录");
    }
    private static void automaticSidesWithUnrelatedChanges()throws Exception {
        Fixture f=new Fixture(false);
        f.access.handle(4);f.access.checkBackpackCurrent=true;f.access.allowedSide=5;
        for(int tick=0;tick<150&&f.run.running();tick++){
            f.access.bag.set(35,stack("clock-"+tick,1));
            f.tick(1);
        }
        check("COMPLETED".equals(f.run.status().get("phase"))&&f.access.actions.equals(Arrays.asList("FEED","COLLECT"))
                &&f.access.executedSides.equals(Arrays.asList(5,5)),
                "无关槽持续变化时须完成多面许可核验，不能从第一面反复开始 "+f.run.status());
    }
    private static void automaticItemSides()throws Exception {
        Fixture fixture=new Fixture(false);fixture.access.handle(4);
        fixture.access.allowedSide=0;
        for(int tick=0;tick<80;tick++){
            int previous=fixture.access.sideChecks.size();fixture.tick(1);
            check(fixture.access.sideChecks.size()-previous<=1,"同tick最多核一个物品候选面，不集中重复完整背包读取");
        }
        check("COMPLETED".equals(fixture.run.status().get("phase")),"命中面列出槽位但拒绝真实插取时，同物理槽自动选允许面完成");
        check(fixture.access.actions.equals(Arrays.asList("FEED","COLLECT"))&&fixture.access.executedSides.equals(Arrays.asList(0,0)),
                "投入与收取均按真实许可面执行，且每个动作只搬一次");
        check(IN.side==1&&OUT.side==1,"运行自动面不改保存节点的命中面");
        Fixture denied=new Fixture(false);denied.access.handle(1);denied.access.allowedSide=7;
        denied.tick(80);
        check("BLOCKED".equals(denied.run.status().get("phase"))&&denied.access.sideChecks.size()==6
                &&denied.access.actions.isEmpty()&&denied.access.durable==null,"六面均拒绝后有限停止，零物品动作和WAL");
        Fixture changed=new Fixture(false);changed.access.handle(1);changed.access.allowedSide=0;
        changed.access.permissionException=true;changed.tick(30);
        check("BLOCKED".equals(changed.run.status().get("phase"))&&changed.access.sideChecks.size()==1
                &&changed.access.actions.isEmpty(),"候选许可异常立即停止，不能吞异常当普通拒绝并换面");
        Fixture outputDenied=new Fixture(true);outputDenied.access.allowedSide=7;
        outputDenied.access.values.put(OUT.physicalSlotId(),stack("product",2));
        for(int tick=0;tick<250;tick++){
            int previous=outputDenied.access.sideChecks.size();outputDenied.tick(1);
            check(outputDenied.access.sideChecks.size()-previous<=1,"输出多背包候选仍每tick最多核一个真实许可");
        }
        check("BLOCKED".equals(outputDenied.run.status().get("phase"))&&outputDenied.access.sideChecks.size()==216
                &&outputDenied.access.actions.isEmpty()&&outputDenied.access.durable==null,
                "输出36个接收候选六面全拒后有限停止，不从首槽永远重扫");
        Fixture laterBag=new Fixture(true);laterBag.access.allowedSide=0;laterBag.access.allowedBagSlot=1;
        laterBag.access.values.put(OUT.physicalSlotId(),stack("product",2));laterBag.tick(80);
        check("COMPLETED".equals(laterBag.run.status().get("phase"))&&laterBag.access.bag.get(0).count==0
                &&laterBag.access.bag.get(1).count==2&&laterBag.access.executedSides.equals(Collections.singletonList(0)),
                "首背包槽拒绝后仍可检查后续合法接收槽，不把某双端拒绝扩大为整机拒绝");
        Fixture revoked=new Fixture(false);revoked.access.handle(1);revoked.access.allowedSide=0;revoked.access.revokeOnWrite=true;
        revoked.tick(40);
        check("BLOCKED".equals(revoked.run.status().get("phase"))&&revoked.access.actions.isEmpty()
                &&revoked.access.sideChecks.equals(Arrays.asList(1,0))&&SerialRuntimeJournal.needsReview(revoked.access.file,"world"),
                "pending落盘后权限改变只保留未知现场，不换面重发或发布确认");
    }
    private static void preferPartialCarrier()throws Exception {
        FakeAccess a=new FakeAccess();a.realFluid=true;a.fluidTotals=Collections.emptyMap();a.combinationCarriers=true;
        a.bag.set(2,stack("empty",1));a.carrierCapacities.put(2,1000);
        a.bag.set(5,stack("filled-50",1));a.carrierCapacities.put(5,1000);a.carrierAmounts.put(5,50);
        for(int round=2;round<=21;round++){
            a.fluidAmount=50;
            SerialRoute.Node output=new SerialRoute.Node("take"+round,SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",50,null,
                    new GenericFluidPort.Address("world",0,2,4,0,1));
            SerialRouteWorldPort port=combinationPort(a,output);
            for(int tick=0;tick<300&&a.fluidAmount>0;tick++){
                if(a.fluidGate!=null){a.fluidGate.complete(null);}
                a.sequence++;port.step(output,0);
            }
            check(a.fluidAmount==0&&a.carrierAmounts.get(5)==Math.min(1000,50*round)
                    &&a.carrierAmounts.getOrDefault(2,0)==(round==21?50:0),"每次50mB先续装后槽，第21次才用前槽空容器");
        }
    }
    private static void fluidOutputProbeBudget()throws Exception {
        FakeAccess access=new FakeAccess();access.fluidTotals=Collections.emptyMap();
        access.preparingReadOnly=true;
        access.bag.set(0,stack("carrier",32));access.carrierCapacity=1000;
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node output=new SerialRoute.Node("fluid-output",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",1000,null,address);
        java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);
        tank.setAccessible(true);
        java.lang.reflect.Constructor<GenericFluidPort.Observation> observation=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class);
        observation.setAccessible(true);
        access.fluid=observation.newInstance(address,Collections.singletonList(tank.newInstance("water","null",32000,64000)),output.identity,Boolean.FALSE,Boolean.TRUE);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(output)),
                ExecutionPlan.compile("output-budget",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        port.step(output,0);
        check(access.probes==1,"32件同身份空载体只估一次容量，不逐件重复完整检查");
        check(access.fluidCapturePolls<=1&&access.fluidWrites==0&&access.durable==null,"完整容量见证当步至多一片正式联合准备，读取未齐前零写前与物理动作");
        access.carrierCapacity=0;
        for(int tick=0;tick<36;tick++){int previous=access.probes;port.step(output,0);check(access.probes-previous<=1,"抽液候选扫描每tick最多一次完整检查");}
        check(access.durable==null&&access.fluidWrites==0,"正式联合观察未完成时不把容量估计当执行许可或落盘抽液");
    }
    private static void feasibleFluidCarrierCombinations()throws Exception {
        FakeAccess input=new FakeAccess();input.realFluid=true;input.fluidTotals=Collections.emptyMap();input.combinationCarriers=true;
        input.carrierAmounts.put(2,250);input.carrierAmounts.put(5,1000);input.fixedCarriers.add(5);
        input.bag.set(2,stack("filled",1));input.bag.set(5,stack("filled",1));
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node feed=new SerialRoute.Node("combination-feed",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,address);
        SerialRouteWorldPort inputPort=combinationPort(input,feed);
        java.lang.reflect.Field count=SerialRouteRun.Progress.class.getDeclaredField("count");count.setAccessible(true);
        long remaining=1000;
        for(int tick=0;tick<700&&remaining>0;tick++){
            if(input.fluidGate!=null){input.fluidGate.complete(null);}
            input.sequence++;remaining-=count.getLong(inputPort.step(feed,remaining));
        }
        check(remaining==0&&input.fluidAmount==1000,"250动态余液加不可拆1000桶能完成1000mB投入");
        check(input.filledSlots.equals(Collections.singletonList(5))&&input.movedFluidAmounts.equals(Collections.singletonList(1000)),
                "正式写前请求只选满桶，不先投入250mB后留下不可完成缺口");
        check(input.bag.get(2).item.equals("filled")&&input.carrierAmounts.get(2)==250,"未选小余液实物保持原槽原量");
        for(boolean fixedFirst:new boolean[]{false,true}){
            FakeAccess output=new FakeAccess();output.realFluid=true;output.fluidTotals=Collections.emptyMap();output.combinationCarriers=true;
            output.fluidAmount=1500;output.bag.set(2,stack("empty",1));output.bag.set(5,stack("empty",1));
            output.carrierCapacities.put(2,1000);output.carrierCapacities.put(5,1000);
            int fixed=fixedFirst?2:5,dynamic=fixedFirst?5:2;output.fixedCarriers.add(fixed);
            SerialRoute.Node collect=new SerialRoute.Node("combination-collect",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",1500,null,address);
            SerialRouteWorldPort outputPort=combinationPort(output,collect);
            for(int tick=0;tick<700&&output.fluidAmount>0;tick++){
                if(output.fluidGate!=null){output.fluidGate.complete(null);}
                output.sequence++;outputPort.step(collect,0);
            }
            check(output.fluidAmount==0&&output.fluidWrites==2,"1500mB产物在固定与动态容器两种槽序都能整批收取");
            check(output.drainedSlots.equals(Arrays.asList(2,5))&&output.movedFluidAmounts.equals(fixedFirst?Arrays.asList(1000,500):Arrays.asList(500,1000)),
                    "实际动作复用可行预检组合与稳定槽序，动态槽在前只先取500，不先取1000卡在固定500");
            check(output.carrierAmounts.get(fixed)==1000&&output.carrierAmounts.get(dynamic)==500,"真实载体与端口mB共同守恒");
        }
        for(boolean fill:new boolean[]{true,false}){
            FakeAccess impossible=new FakeAccess();impossible.realFluid=true;impossible.fluidTotals=Collections.emptyMap();impossible.combinationCarriers=true;
            impossible.bag.set(2,stack(fill?"filled":"empty",1));impossible.fixedCarriers.add(2);
            if(fill){impossible.carrierAmounts.put(2,1000);}else{impossible.carrierCapacities.put(2,1000);impossible.fluidAmount=1500;}
            SerialRoute.Node blocked=new SerialRoute.Node("combination-impossible",fill?SerialRoute.Kind.FLUID_INPUT:SerialRoute.Kind.FLUID_OUTPUT,
                    "5:water:null",fill?750:1500,null,address);
            SerialRouteWorldPort blockedPort=combinationPort(impossible,blocked);
            for(int tick=0;tick<300;tick++){
                if(impossible.fluidGate!=null){impossible.fluidGate.complete(null);}
                impossible.sequence++;blockedPort.step(blocked,fill?750:0);
            }
            if(fill){
                check(impossible.fluidWrites==0&&impossible.fluidJournalWrites==0&&impossible.durable==null,
                        "固定桶不能投入不足整件的750mB");
            }else{
                check(impossible.fluidWrites==1&&impossible.fluidJournalWrites==2&&impossible.fluidAmount==500
                        &&impossible.movedFluidAmounts.equals(Collections.singletonList(1000)),
                        "固定桶先收一件，保留500mB等待合适容器");
            }
        }
    }
    private static void rejectedHydrochloricCarrierDoesNotHideLaterCombination()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.combinationCarriers=true;
        access.fluidName="hydrochloricacid";access.fluidAmount=3000;
        for(int slot:new int[]{2,5,7}){access.bag.set(slot,stack("empty",1));}
        access.carrierCapacities.put(2,4000);access.carrierCapacities.put(5,1000);access.carrierCapacities.put(7,2000);
        access.rejectedCarriers.add(2);access.fixedCarriers.add(5);
        String identity=access.fluidName.length()+":"+access.fluidName+":null";
        SerialRoute.Node output=new SerialRoute.Node("hydrochloric-carriers",SerialRoute.Kind.FLUID_OUTPUT,identity,3000,null,
                new GenericFluidPort.Address("world",0,2,4,0,1));
        finishCombinationOutput(access,output);
        check(access.fluidAmount==0&&access.drainedSlots.equals(Arrays.asList(5,7)),"首个动态载体合法拒绝盐酸时继续后续真实匹配固定与动态组合");
        check(access.movedFluidAmounts.equals(Arrays.asList(1000,2000))&&access.bag.get(2).item.equals("empty"),"盐酸只装入匹配载体，拒绝槽零变动，总量3000mB守恒");
        check(identity.equals(access.lastDrainedIdentity)&&!SerialRuntimeJournal.needsReview(access.file,"world"),"盐酸正式搬运身份保持且回执确认后闭合WAL");
    }
    private static void dynamicTailRejectionKeepsOtherValidAmounts()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.combinationCarriers=true;
        access.fluidAmount=1500;
        for(int slot:new int[]{2,5,7}){access.bag.set(slot,stack("empty",1));}
        access.carrierCapacities.put(2,1000);access.carrierCapacities.put(5,750);access.carrierCapacities.put(7,1000);
        access.carrierMultiples.put(2,500);access.fixedCarriers.add(5);access.fixedCarriers.add(7);
        SerialRoute.Node output=new SerialRoute.Node("dynamic-tail-alternative",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",1500,null,
                new GenericFluidPort.Address("world",0,2,4,0,1));
        finishCombinationOutput(access,output);
        check(access.rejectedTailAmounts.contains(750),"动态1000载体按初选组合真实试装750mB被拒绝");
        check(access.fluidAmount==0&&access.drainedSlots.equals(Arrays.asList(2,7))&&access.movedFluidAmounts.equals(Arrays.asList(500,1000)),
                "拒绝750尾量后仍找到动态500加固定1000，不将整个动态载体误降为不可部分");
        check(access.bag.get(5).item.equals("empty")&&access.carrierAmounts.get(2)==500&&access.carrierAmounts.get(7)==1000,
                "替代组合只改变实际采用载体，未用750容器不变且mB守恒");
        check(!SerialRuntimeJournal.needsReview(access.file,"world"),"替代尾量各真实搬运均在WAL确认后闭合");
    }
    private static void finishCombinationOutput(FakeAccess access,SerialRoute.Node output)throws Exception {
        SerialRouteWorldPort port=combinationPort(access,output);
        java.lang.reflect.Field kind=SerialRouteRun.Progress.class.getDeclaredField("kind");kind.setAccessible(true);
        for(int tick=0;tick<1000;tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;
            SerialRouteRun.Progress progress=port.step(output,0);
            if("DONE".equals(String.valueOf(kind.get(progress)))){return;}
            if("BLOCKED".equals(String.valueOf(kind.get(progress)))){break;}
        }
        check(false,"合法流体载体组合应完成而非阻塞或循环");
    }
    private static void filledCarrierMergingThroughNormalSteps()throws Exception {
        for(int scenario=0;scenario<3;scenario++){
            FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.combinationCarriers=true;
            for(int slot=0;slot<36;slot++){access.bag.set(slot,stack("occupied-"+slot,1));}
            access.bag.set(2,stack("empty",3));access.carrierCapacities.put(2,1000);access.fixedCarriers.add(2);
            int target=scenario==2?2500:3000;access.fluidAmount=target;
            if(scenario==0){access.bag.set(10,stack(null,0));}
            else if(scenario==1){
                access.bag.set(10,stack("filled-1000",61));access.carrierAmounts.put(10,1000);
                access.bag.set(11,stack("filled-1000",2));access.carrierAmounts.put(11,1000);
            }else{
                // 500mB和1000mB为不同完整身份；只允许对应尾量填入相同堆。
                access.fixedCarriers.remove(2);
                access.bag.set(10,stack("filled-1000",62));access.carrierAmounts.put(10,1000);
                access.bag.set(11,stack("filled-500",63));access.carrierAmounts.put(11,500);
            }
            GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
            SerialRoute.Node output=new SerialRoute.Node("stack-output-"+scenario,SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",target,null,address);
            SerialRouteWorldPort port=combinationPort(access,output);boolean done=false;
            for(int tick=0;tick<1200;tick++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}access.sequence++;
                SerialRouteRun.Progress progress=port.step(output,0);
                java.lang.reflect.Field state=progress.getClass().getDeclaredField("kind");state.setAccessible(true);
                String kind=String.valueOf(state.get(progress));
                check(!"BLOCKED".equals(kind),"逐件合堆的完整可行组合不能误报容量不足，场景"+scenario);
                if("DONE".equals(kind)){done=true;break;}
            }
            check(done&&access.fluidAmount==0&&access.fluidWrites==3&&access.fluidJournalWrites==6,
                    "三件通过普通step与真实联合内核逐次完成，保留6次日志，场景"+scenario);
            check(access.bag.get(2).count==0,"三件空载体实际全部用尽，场景"+scenario);
            if(scenario==0){
                check("filled-1000".equals(access.bag.get(10).item)&&access.bag.get(10).count==3,
                        "empty乘3加1空槽可反复填入同一新满载堆");
            }else if(scenario==1){
                check(access.bag.get(10).count==64&&access.bag.get(11).count==2,"满包61件原堆吸收3件，另一散堆不整理");
            }else{
                check(access.movedFluidAmounts.equals(Arrays.asList(1000,1000,500)),"2500mB尾量仍单独精确搬500");
                check(access.bag.get(10).count==64&&access.bag.get(11).count==64
                        &&"filled-1000".equals(access.bag.get(10).item)&&"filled-500".equals(access.bag.get(11).item),
                        "不同mB身份不混堆，500尾量只进入对应满载堆");
            }
        }
    }

    private static void alternateTailNeededForResultSpace()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.combinationCarriers=true;
        for(int slot=0;slot<36;slot++){access.bag.set(slot,stack("occupied-"+slot,1));}
        access.bag.set(0,stack("empty",3));access.carrierCapacities.put(0,1000);
        access.bag.set(1,stack("empty",1));access.carrierCapacities.put(1,750);access.fixedCarriers.add(1);
        access.bag.set(2,stack(null,0));access.bag.set(3,stack("filled-750",63));access.carrierAmounts.put(3,750);
        access.fluidAmount=1500;
        SerialRoute.Node output=new SerialRoute.Node("tail-alternative",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",1500,null,
                new GenericFluidPort.Address("world",0,2,4,0,1));
        SerialRouteWorldPort port=combinationPort(access,output);boolean done=false;
        for(int tick=0;tick<900;tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}access.sequence++;
            SerialRouteRun.Progress progress=port.step(output,0);
            java.lang.reflect.Field state=progress.getClass().getDeclaredField("kind");state.setAccessible(true);
            String kind=String.valueOf(state.get(progress));
            check(!"BLOCKED".equals(kind),"合法500尾占位失败后仍探索750尾与固定750的可放下组合");
            if("DONE".equals(kind)){done=true;break;}
        }
        check(done&&access.fluidWrites==2&&access.fluidJournalWrites==4&&access.fluidAmount==0,
                "替代750尾组合普通step完成，保留每件WAL");
        check(access.movedFluidAmounts.equals(Arrays.asList(750,750)),"不执行放不下的1000加500首选组合");
        check(Collections.frequency(access.combinationProbes,"0:500")==1&&access.combinationProbes.contains("0:750"),
                "合法500尾只探测一次，容量排除后继续探测750而非无限重复同尾量");
        check(access.bag.get(0).count==2&&access.bag.get(3).count==64&&"filled-750".equals(access.bag.get(1).item),
                "750尾叠原堆，固定750单件原位变形，剩余empty不整理");
    }

    private static SerialRouteWorldPort combinationPort(FakeAccess access,SerialRoute.Node node){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        return new SerialRouteWorldPort(access,()->access.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(node)),
                ExecutionPlan.compile(node.id,Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
    }
    private static void leastFluidFirst()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();
        access.carrierAmounts.put(2,1000);access.carrierAmounts.put(5,100);access.carrierAmounts.put(7,100);
        for(int slot:access.carrierAmounts.keySet()){access.bag.set(slot,stack("filled",1));}
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node input=new SerialRoute.Node("least-input",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,address);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(input)),
                ExecutionPlan.compile("least",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        for(int tick=0;tick<150&&access.fluidGate==null;tick++){access.sequence++;port.step(input,1000);}
        Map<?,?> request=(Map<?,?>)access.durable.get("action");
        check(((Number)request.get("sourceSlot")).intValue()==5,"较后槽的100mB先于较前槽1000mB，同余量保留槽位顺序");
        check(((Number)request.get("amountMb")).intValue()==100,"少量容器不足需求时先用尽该容器");
        check(access.fluidWrites==0,"完成完整比较及持久pending前零注液");
        long remaining=1000;
        java.lang.reflect.Field count=SerialRouteRun.Progress.class.getDeclaredField("count");count.setAccessible(true);
        for(int tick=0;tick<500&&remaining>0;tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;
            SerialRouteRun.Progress progress=port.step(input,remaining);
            remaining-=count.getLong(progress);
        }
        check(remaining==0&&access.fluidAmount==1000,"连续清空两个100mB，再从1000mB容器补足800mB");
        check(access.filledSlots.equals(Arrays.asList(5,7,2)),"实际注液顺序遵循单件余量与同量稳定顺序");
        check("empty".equals(access.bag.get(5).item)&&"empty".equals(access.bag.get(7).item)
                &&"residual-200".equals(access.bag.get(2).item),"两个小容器用尽，大容器的200mB余液留在原槽");
        FakeAccess capped=new FakeAccess();capped.realFluid=true;capped.fluidTotals=Collections.emptyMap();
        capped.carrierAmounts.put(2,1000);capped.carrierAmounts.put(5,300);
        capped.bag.set(2,stack("filled",1));capped.bag.set(5,stack("filled",1));
        SerialRouteWorldPort cappedPort=new SerialRouteWorldPort(capped,()->capped.sequence,new SerialRoute("world",PLAYER,0,Collections.singletonList(input)),
                ExecutionPlan.compile("capped",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        for(int tick=0;tick<150&&capped.fluidGate==null;tick++){capped.sequence++;cappedPort.step(input,200);}
        Map<?,?> cappedRequest=(Map<?,?>)capped.durable.get("action");
        check(((Number)cappedRequest.get("sourceSlot")).intValue()==5,"需求200mB时按真实300与1000比较，不能都截断为200");
        check(((Number)cappedRequest.get("amountMb")).intValue()==200,"选定余量较小容器仍只投入当前需求");
    }
    private static void fluidProbeBudget()throws Exception {
        FakeAccess access=new FakeAccess();access.fluidTotals=Collections.emptyMap();access.probeDelayNs=50000;
        for(int slot=0;slot<36;slot++){access.bag.set(slot,stack("ordinary-"+slot,1));}
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node input=new SerialRoute.Node("fluid-input",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,address);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(input));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                ExecutionPlan.compile("budget",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        port.step(input,1000);port.step(input,1000);
        long start=System.nanoTime();port.step(input,1000);long elapsed=System.nanoTime()-start;
        System.out.println("Fluid input candidate probes in one step: "+access.probes+", elapsedNs="+elapsed);
        check(access.probes<=1,"单tick最多对一个候选作完整流体检查，不集中检查36个背包槽");
        for(int tick=0;tick<40;tick++){int previous=access.probes;port.step(input,1000);check(access.probes-previous<=1,"后续候选仍按tick有界检查");}
        check(access.probes==36&&access.actions.isEmpty(),"分帧仍检查完整背包且不伪造载体或跳过普通物品");
        access.bag.set(0,stack("new-carrier",1));for(int i=0;i<3;i++){port.step(input,1000);}
        check(access.lastProbeSlot==0&&access.probes==37,"分帧检查期间背包改变后从首槽重扫，不漏掉新载体");
    }
    private static void fourNodeChainWaitsForFinalOutput()throws Exception {
        FakeAccess access=new FakeAccess();access.handle(4);access.autoProduce=false;
        Endpoint downstreamInput=endpoint(4),finalOutput=endpoint(5);
        SerialRoute.Node firstInput=new SerialRoute.Node("first-input",SerialRoute.Kind.ITEM_INPUT,"material",1,IN,null);
        SerialRoute.Node intermediateOutput=new SerialRoute.Node("intermediate-output",SerialRoute.Kind.ITEM_OUTPUT,"intermediate",1,OUT,null);
        SerialRoute.Node nextInput=new SerialRoute.Node("next-input",SerialRoute.Kind.ITEM_INPUT,"intermediate",1,downstreamInput,null);
        SerialRoute.Node lastOutput=new SerialRoute.Node("last-output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,finalOutput,null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(firstInput,intermediateOutput,nextInput,lastOutput));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                ExecutionPlan.compile("chain",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<30;tick++){access.sequence++;run.tick();}
        check(access.actions.equals(Collections.singletonList("FEED"))&&Integer.valueOf(1).equals(run.status().get("index")),
                "四节点链先投入首节点，再等待中间产物，不提前执行下游");
        // 产物由测试明确放入对应输出；投料替身不能顺便制造后续机器的成品。
        access.values.put(OUT.physicalSlotId(),stack("intermediate",1));access.delayConfirmation=true;
        for(int tick=0;tick<30&&access.delayedConfirmation==null;tick++){access.sequence++;run.tick();}
        check(access.delayedConfirmation!=null&&access.actions.equals(Arrays.asList("FEED","COLLECT")),
                "中间产物已实际收取，确认文件回执仍可延迟");
        for(int tick=0;tick<20;tick++){access.sequence++;run.tick();}
        check(Integer.valueOf(1).equals(run.status().get("index"))&&"intermediate-output".equals(run.status().get("nodeId"))
                &&!access.values.containsKey(downstreamInput.physicalSlotId()),"输出确认未结束时不能推进或提前投入下一节点");
        access.delayedConfirmation.complete(null);
        for(int tick=0;tick<60;tick++){access.sequence++;run.tick();}
        List<String> beforeFinal=Arrays.asList("FEED","COLLECT","FEED");
        check(access.actions.equals(beforeFinal)&&Integer.valueOf(3).equals(run.status().get("index"))
                &&"last-output".equals(run.status().get("nodeId"))&&"NODE".equals(run.status().get("phase")),
                "中间产物转入下游后，等待的是第四节点最终输出");
        check(access.values.get(downstreamInput.physicalSlotId()).count==1&&access.values.get(OUT.physicalSlotId()).count==0,
                "下游实物收到中间产物，前一输出已空");
        for(int tick=0;tick<60;tick++){access.sequence++;run.tick();}
        check(access.actions.equals(beforeFinal)&&"last-output".equals(run.status().get("nodeId")),
                "最终产物未出现期间不重复收取中间产物、不重复投入");
        access.values.put(finalOutput.physicalSlotId(),stack("product",1));
        for(int tick=0;tick<40;tick++){access.sequence++;run.tick();}
        check("COMPLETED".equals(run.status().get("phase"))&&access.actions.equals(Arrays.asList("FEED","COLLECT","FEED","COLLECT")),
                "最终产物出现后仅收取一次，整轮结束按背包实物完成");
        check(access.bag.get(0).item.equals("product")&&access.bag.get(0).count==1&&access.bag.get(1).count==4
                &&!SerialRuntimeJournal.needsReview(access.file,"world"),"最终成品与私人物品留背包，搬运写前记录完整闭合");
    }
    private static void walkingStockChange()throws Exception {
        FakeAccess access=new FakeAccess();access.delayWalk=true;
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",2,2,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("walking",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint storage=Endpoint.inventory("world",0,6,4,0,27,0,1);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(storage,27);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"material",1,IN,null),
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",2,OUT,null)));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved));
        boolean changed=false;
        for(int tick=0;tick<100&&run.running();tick++){
            access.sequence++;run.tick();
            if(access.walk!=null&&access.walk.x==storage.x&&!changed){
                access.bag.set(0,stack("material",1));changed=true;
            }
        }
        check(changed&&"COMPLETED".equals(run.status().get("phase"))&&access.walk==null
                &&access.actions.equals(Arrays.asList("FEED","COLLECT")),
                "途中背包补足，先收妥原行走许可，再按实物投料一次并收货 "+run.status()+access.actions);
    }

    private static void remoteConfiguredStockAvoidsUnneededWalk()throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("remote-stock",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint store=Endpoint.inventory("world",0,8,4,0,27,0,1);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(store,27);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(IN,"material"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(OUT,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"material",1,IN,null),
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,OUT,null))).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                        Arrays.asList("input","output"),capacities,Collections.singletonMap("product",1L),Collections.emptyMap())),
                        Collections.emptyList()));

        FakeAccess available=new FakeAccess();available.put(store,"material",1);
        SerialRouteWorldPort availablePort=new SerialRouteWorldPort(available,()->available.sequence,route,plan,"episode",saved);
        Boolean availableGoal=null;for(int tick=0;tick<100&&availableGoal==null;tick++){available.sequence++;availableGoal=availablePort.goalMet();}
        check(available.remoteSourceReads>0&&Boolean.FALSE.equals(availableGoal),
                "已加载且可核实的配置仓储先远读排产，不把只读观察当成已执行 "+available.remoteSourceReads+"/"+
                        availableGoal+"/"+available.reached+"/"+available.actions);

        FakeAccess deniedButBagEnough=new FakeAccess();deniedButBagEnough.remoteUnavailableX=store.x;
        deniedButBagEnough.bag.set(0,stack("material",1));
        SerialRouteWorldPort bagPort=new SerialRouteWorldPort(deniedButBagEnough,()->deniedButBagEnough.sequence,
                route,plan,"episode",saved);
        Boolean bagGoal=null;for(int tick=0;tick<100&&bagGoal==null;tick++){deniedButBagEnough.sequence++;bagGoal=bagPort.goalMet();}
        check(deniedButBagEnough.remoteSourceReads>0&&deniedButBagEnough.nearSourceReads==0
                        &&deniedButBagEnough.reached.stream().noneMatch(endpoint->endpoint.x==store.x),
                "未知配置仓储不计空，背包已足量时不走到仓边复核");

        FakeAccess shortageNeedsReview=new FakeAccess();shortageNeedsReview.remoteUnavailableX=store.x;
        shortageNeedsReview.put(store,"material",1);
        SerialRouteWorldPort fallbackPort=new SerialRouteWorldPort(shortageNeedsReview,()->shortageNeedsReview.sequence,
                route,plan,"episode",saved);
        Boolean fallbackGoal=null;for(int tick=0;tick<140&&fallbackGoal==null;tick++){shortageNeedsReview.sequence++;fallbackGoal=fallbackPort.goalMet();}
        check(shortageNeedsReview.remoteSourceReads>0&&shortageNeedsReview.nearSourceReads>0
                        &&shortageNeedsReview.reached.stream().anyMatch(endpoint->endpoint.x==store.x)&&Boolean.FALSE.equals(fallbackGoal),
                "缺料依赖未知配置仓储时才走到现场复核 "+fallbackGoal+"/"+shortageNeedsReview.nearSourceReads);
    }

    private static void walkingFailureStatus()throws Exception {
        for(boolean fed:new boolean[]{false,true}){
            Fixture f=new Fixture(false);f.access.handle(4);f.access.delayWalk=true;
            f.access.failWalkAt=fed?OUT.x:IN.x;
            f.tick(60);
            Map<String,Object> status=f.run.status();
            check("BLOCKED".equals(status.get("phase"))&&(fed?"CONFIRMED":"NONE").equals(status.get("feedState"))
                    &&String.valueOf(status.get("failureTarget")).contains("("+f.access.failWalkAt+",4,0)")
                    &&String.valueOf(status.get("failureAction")).contains(fed?"收货":"清理机器输入槽")
                    &&f.access.actions.size()==(fed?1:0),"导航受阻保留实际操作、目标及投料回执 "+status);
        }
    }

    private static void wholeRound()throws Exception {
        Fixture fixture=new Fixture(false);
        fixture.access.handle(4L);
        fixture.tick(60);
        check("COMPLETED".equals(fixture.run.status().get("phase")),"真实目标留在背包后完成");
        check(fixture.access.actions.equals(Arrays.asList("FEED","COLLECT")),"节点串行，只投料和收取，无自动入箱");
        check(!fixture.access.values.containsKey(BIN.physicalSlotId())&&fixture.access.bag.get(0).count==2
                &&fixture.access.bag.get(1).count==4,"物品完整留在背包，私人物品未变化，旧接收箱未访问");
        check(!SerialRuntimeJournal.needsReview(fixture.access.file,"world"),"已确认动作不留下轮次续跑标记");
    }
    private static void pauseDuringConfirmedWrite()throws Exception {
        Fixture fixture=new Fixture(false);
        fixture.access.handle(4L);
        for(int tick=0;tick<30&&fixture.access.actions.isEmpty();tick++){fixture.tick(1);}
        check(fixture.access.actions.equals(Collections.singletonList("FEED"))&&fixture.port.hasPending(),
                "暂停发生在真实投料之后、确认推进之前");
        fixture.run.pause();
        fixture.port.discard();
        check(fixture.port.servicePending(true)&&!fixture.port.hasPending(),"终止丢弃旧动作引用，已投实物留在机器");
        check(!fixture.run.resume(),"同一在途轮次不可续核");
        fixture.tick(60);
        check(fixture.access.actions.equals(Collections.singletonList("FEED")),"旧轮次停止后不再回放投入或收取");
        check("PAUSED".equals(fixture.run.status().get("phase")),"旧轮次保持终止报告");
    }
    private static void cancelUnexecutedWrite()throws Exception {
        Fixture fixture=new Fixture(false);
        fixture.access.handle(4L);
        fixture.tick(2);
        check(fixture.port.hasPending()&&fixture.access.actions.isEmpty(),"先保留写前记录而尚未搬运");
        fixture.run.pause();fixture.port.discard();
        for(int i=0;i<10;i++){fixture.port.servicePending(false);fixture.tick(1);}
        check(fixture.access.actions.isEmpty()&&fixture.access.bag.get(0).count==1,"终止后已提交写前记录不能派发旧动作");
    }
    private static void noPartialOutputWhenFull()throws Exception {
        Fixture fixture=new Fixture(true);
        fixture.access.values.put(OUT.physicalSlotId(),stack("product",2));
        for(int slot=0;slot<36;slot++){fixture.access.bag.set(slot,stack("private",64));}
        fixture.access.bag.set(6,new Stack(null,0,1,1));
        fixture.tick(30);
        check("BLOCKED".equals(fixture.run.status().get("phase"))&&fixture.access.actions.isEmpty(),
                "只够接收一部分时不提前收走产物");
    }
    private static void outputThresholdOpensWholeLot()throws Exception {
        Fixture partial=new Fixture(true,6);
        partial.access.bag.set(0,new Stack(null,0,3,3));
        partial.access.values.put(OUT.physicalSlotId(),stack("product",8));
        for(int tick=0;tick<60&&partial.access.actions.isEmpty();tick++){partial.tick(1);}
        check(partial.access.read(OUT).count==5,"分次收货首笔只搬实际容量");
        partial.access.put(OUT,"replacement",2);
        partial.tick(40);
        check("BLOCKED".equals(partial.run.status().get("phase"))&&partial.access.actions.size()==1
                        &&partial.access.read(OUT).count==2,"同一批尚有五件已观察余量时，外部换栈须保留现场");

        Fixture fixture=new Fixture(true,6);
        fixture.access.values.put(OUT.physicalSlotId(),stack("different",12));
        fixture.tick(20);
        fixture.access.values.put(OUT.physicalSlotId(),stack("product",5));
        fixture.tick(20);
        check(fixture.access.actions.equals(Collections.singletonList("COLLECT"))
                        &&fixture.access.collectedSources.get(0).toData().equals(OUT.toData())
                        &&fixture.access.bag.stream().anyMatch(stack->"different".equals(stack.item)&&stack.count==12)
                        &&fixture.run.status().get("reason").toString().contains("6 件"),
                "任务外产物先收进背包，低于门槛的正确产物仍等待");
        fixture.access.bag.set(1,new Stack(null,0,3,3));
        fixture.access.values.put(OUT.physicalSlotId(),stack("product",8));
        fixture.tick(80);
        check(fixture.access.actions.size()==3&&fixture.access.actions.stream().allMatch("COLLECT"::equals),
                "达到门槛后分两次收取，不对剩余批次重新检查门槛");
        check(fixture.access.bag.stream().filter(stack->"product".equals(stack.item)).mapToInt(stack->stack.count).sum()==8
                        &&fixture.access.bag.stream().anyMatch(stack->"different".equals(stack.item)&&stack.count==12)
                        &&"COMPLETED".equals(fixture.run.status().get("phase")),
                "已收旧物保留，当前节点只按身份收取实际目标");
    }
    private static void stockInBagIgnoresOldReceiver()throws Exception {
        Fixture fixture=new Fixture(false);
        fixture.access.bag.set(5,stack("product",2));
        fixture.tick(2);
        check("COMPLETED".equals(fixture.run.status().get("phase"))&&fixture.access.actions.isEmpty(),
                "旧配置选过成品箱仍以背包实物足量零动作完成");
        fixture.access.bag.set(5,stack(null,0));
        fixture.access.values.put(BIN.physicalSlotId(),stack("product",64));
        check(!fixture.port.goalMet(),"旧成品箱满也不能代替背包实物计入目标");
    }
    private static void missingOutputBlocksBeforeInput()throws Exception {
        FakeAccess access=new FakeAccess();access.handle(1);
        SerialRoute.Node input=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"material",1,IN,null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(input));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",2,2,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                ExecutionPlan.compile("tree",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);run.tick();
        check("BLOCKED".equals(run.status().get("phase"))&&access.actions.isEmpty()
                &&run.status().get("reason").toString().contains("没有对应的收取节点"),"目标有缺口且缺少对应输出时首个输入零动作");
    }
    private static void fluidGoalUsesRealMb()throws Exception {
        FakeAccess access=new FakeAccess();
        access.fluidTotals=Collections.singletonMap("5:water:null",500L);
        access.bag.set(0,stack("filled-carrier",1));
        SerialRoute.Node output=new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",1000,null,
                new GenericFluidPort.Address("world",0,2,4,0,1));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output));
        ExecutionPlan.Node goal=new ExecutionPlan.Node(0,"recipe","5:water:null",1000,1000,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap("5:steam:null",1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                ExecutionPlan.compile("tree",Collections.singletonList(goal),Collections.singletonList(0)),"episode",null);
        check(!port.goalMet(),"单个真实载体只有500mB时不满足1000mB目标");
        access.fluidTotals=Collections.singletonMap("5:water:null",1500L);
        check(port.goalMet()&&access.actions.isEmpty(),"单个真实载体1500mB按流体量满足目标，零搬运");
    }
    private static void mergeExistingProduct()throws Exception {
        Fixture fixture=new Fixture(true);
        fixture.access.bag.set(0,stack("product",1));
        for(int slot=1;slot<36;slot++){fixture.access.bag.set(slot,stack("private",64));}
        fixture.access.values.put(OUT.physicalSlotId(),stack("product",3));
        fixture.tick(20);
        check("COMPLETED".equals(fixture.run.status().get("phase"))&&fixture.access.bag.get(0).count==4
                &&fixture.access.actions.equals(Collections.singletonList("COLLECT")),"背包无空槽但已有同种成品可合法合堆收取整批");
    }
    private static void occupiedFluidSlot()throws Exception {
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();
        access.bag.set(2,stack("filled",1));access.carrierAmounts.put(2,1000);
        String salt="9:saltwater:null";
        List<GenericFluidPort.Tank> tanks=Arrays.asList(access.fluidTank("water",600,4000),access.fluidTank("saltwater",1000,4000));
        java.lang.reflect.Constructor<GenericFluidPort.Observation> constructor=GenericFluidPort.Observation.class.getDeclaredConstructor(
                GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class,boolean.class,int.class);
        constructor.setAccessible(true);
        access.fluid=constructor.newInstance(address,tanks,salt,true,false,false,0);
        SerialRoute.Node input=new SerialRoute.Node("occupied-in",SerialRoute.Kind.FLUID_INPUT,salt,1000,null,address);
        SerialRouteWorldPort inputPort=combinationPort(access,input);
        java.lang.reflect.Field reason=SerialRouteRun.Progress.class.getDeclaredField("reason");reason.setAccessible(true);
        java.lang.reflect.Field kind=SerialRouteRun.Progress.class.getDeclaredField("kind");kind.setAccessible(true);
        String why="";
        for(int i=0;i<80&&why.isEmpty();i++){
            access.sequence++;SerialRouteRun.Progress progress=inputPort.step(input,1000);
            if("BUSY".equals(String.valueOf(kind.get(progress)))&&String.valueOf(reason.get(progress)).contains("600 mB")){
                why=(String)reason.get(progress);
            }
        }
        check(why.contains("容器")&&why.contains("600 mB")&&access.fluidWrites==0&&access.durable==null,
                "输入液格有旧水且缺容器时提示待取体积，零注液或抽取");
        access.fluid=constructor.newInstance(address,tanks,"5:water:null",false,false,false,1);
        SerialRoute.Node output=new SerialRoute.Node("wrong-out",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",400,null,address);
        SerialRouteWorldPort outputPort=combinationPort(access,output);
        check("WAITING".equals(String.valueOf(kind.get(outputPort.step(output,0))))&&access.fluidWrites==0&&access.durable==null,
                "输出格仅有盐水时等待，即使机器输入罐已有足量目标水");
    }
    private static void occupiedItemSlot()throws Exception{
        FakeAccess access=new FakeAccess();
        access.bag.set(0,stack("material",2));
        access.values.put(IN.physicalSlotId(),stack("other",64));
        SerialRoute.Node input=new SerialRoute.Node("occupied-item",SerialRoute.Kind.ITEM_INPUT,"material",2,IN,null);
        SerialRouteWorldPort port=combinationPort(access,input);
        feed(port,access,input);
        check(access.actions.equals(Arrays.asList("INPUT_CLEANUP","FEED"))&&"other".equals(access.bag.get(1).item)
                &&access.bag.get(1).count==64&&access.values.get(IN.physicalSlotId()).count==2,
                "先取回已绑定输入槽的旧物，另记写前回执后才投入配置数量");
    }
    private static void cleanupKeepsCurrentGroupInputs()throws Exception {
        FakeAccess access=new FakeAccess();access.autoProduce=false;Endpoint second=endpoint(4);
        SerialRoute.Node first=new SerialRoute.Node("a-first",SerialRoute.Kind.ITEM_INPUT,"metal",1,IN,null);
        SerialRoute.Node next=new SerialRoute.Node("b",SerialRoute.Kind.ITEM_INPUT,"other",1,second,null);
        SerialRoute.Node revisit=new SerialRoute.Node("a-second",SerialRoute.Kind.ITEM_INPUT,"metal",1,IN,null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(first,next,revisit));
        ExecutionPlan.Node goal=new ExecutionPlan.Node(0,"press","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                ExecutionPlan.compile("input-cleanup",Collections.singletonList(goal),Collections.singletonList(0)),"episode",null);
        access.put(IN,"metal",3);access.put(second,"other",4);access.put(OUT,"untouched",1);
        feed(port,access,first);feed(port,access,next);feed(port,access,revisit);
        check(access.actions.equals(Arrays.asList("INPUT_CLEANUP","FEED","INPUT_CLEANUP","FEED","FEED"))
                &&access.values.get(IN.physicalSlotId()).count==2&&access.values.get(second.physicalSlotId()).count==1
                &&"untouched".equals(access.values.get(OUT.physicalSlotId()).item),
                "重用同种退料，A B A 按路线执行而且同组只清一次，未绑定槽保留");
    }
    private static void cleanupSeparatesFluidReturnFromFeed()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.fluidAmount=1000;
        access.bag.set(2,stack("empty",1));
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node input=new SerialRoute.Node("clean-then-fill",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,address);
        SerialRouteWorldPort port=combinationPort(access,input);
        java.lang.reflect.Field count=SerialRouteRun.Progress.class.getDeclaredField("count");count.setAccessible(true);
        long remaining=input.amount;
        for(int i=0;i<150&&remaining>0;i++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;SerialRouteRun.Progress progress=port.step(input,remaining);
            remaining-=count.getLong(progress);
        }
        check(remaining==0&&access.fluidWrites==0&&access.fluidAmount==1000
                &&access.drainedSlots.isEmpty()&&access.filledSlots.isEmpty(),
                "同液原位满足整个输入时，兼容既有单步路线，不取回、不重灌");
    }
    private static void cleanupProtectsUncollectedMachineAcrossRounds()throws Exception {
        FakeAccess access=new FakeAccess();access.autoProduce=false;
        Endpoint input=Endpoint.inventory("world",0,1,4,0,3,0,1),output=input.inventorySlot(3,2,1);
        SerialRoute.Node first=new SerialRoute.Node("first",SerialRoute.Kind.ITEM_INPUT,"material",1,input,null);
        SerialRoute.Node collect=new SerialRoute.Node("collect",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null);
        SerialRoute.Node last=new SerialRoute.Node("last",SerialRoute.Kind.ITEM_INPUT,"material",1,input,null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(first,collect,last));
        ExecutionPlan.Node goal=new ExecutionPlan.Node(0,"press","product",1,2,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                ExecutionPlan.compile("uncollected-input",Collections.singletonList(goal),Collections.singletonList(0)),"episode",null);
        access.bag.set(0,stack("material",2));feed(port,access,first);
        access.put(input,null,0);access.put(output,"product",1);
        boolean collected=false;
        for(int i=0;i<20&&!collected;i++){access.sequence++;collected=port.step(collect,0).finished();}
        check(collected,"首组完成同机收货");
        feed(port,access,last);check(port.finishRound().finished(),"现有路线可以走到轮末");
        java.lang.reflect.Field reason=SerialRouteRun.Progress.class.getDeclaredField("reason");reason.setAccessible(true);
        check(String.valueOf(reason.get(port.step(first,1))).contains("上一组没有确认同机收货")
                &&access.values.get(input.physicalSlotId()).count==1&&!access.actions.contains("INPUT_CLEANUP"),
                "同机另一组跨轮未收货时保留已投入物品");
    }
    private static void feed(SerialRouteWorldPort port,FakeAccess access,SerialRoute.Node node)throws Exception {
        java.lang.reflect.Field count=SerialRouteRun.Progress.class.getDeclaredField("count");count.setAccessible(true);
        boolean complete=false;
        long remaining=node.amount;
        for(int i=0;i<80&&!complete;i++){
            access.sequence++;
            remaining-=count.getLong(port.step(node,remaining));
            complete=remaining==0;
        }
        check(complete,"投料完成 "+node.id);
    }
    private static void specialHatchWaitsForRemainder()throws Exception {
        FakeAccess access=new FakeAccess();access.realFluid=true;access.fluidTotals=Collections.emptyMap();
        access.combinationCarriers=true;access.partialOutput=true;access.fluidAmount=600;
        for(int slot:new int[]{2,5}){access.bag.set(slot,stack("empty",1));access.carrierCapacities.put(slot,1000);}
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node output=new SerialRoute.Node("incremental",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",1000,null,address);
        SerialRouteWorldPort port=combinationPort(access,output);
        for(int tick=0;tick<160;tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;port.step(output,0);
        }
        check(access.movedFluidAmounts.equals(Collections.singletonList(600))&&access.fluidAmount==0,
                "特殊输出仓先收实际600mB，等待期间不重复抽取");
        access.fluidAmount=700;
        for(int tick=0;tick<160&&access.fluidWrites<2;tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;port.step(output,0);
        }
        check(access.movedFluidAmounts.equals(Arrays.asList(600,400))&&access.fluidAmount==300,"补足目标后不多收");
    }
    private static void fluidThresholdIgnoresOtherFluids()throws Exception {
        FakeAccess access=new FakeAccess();
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node output=new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",1000,null,address);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output));
        ExecutionPlan.Node goal=new ExecutionPlan.Node(0,"recipe","5:water:null",1000,1000,
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap("5:steam:null",1000L),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("tree",Collections.singletonList(goal),Collections.singletonList(0));
        java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);
        tank.setAccessible(true);
        List<GenericFluidPort.Tank> tanks=Arrays.asList(tank.newInstance("water","null",500,4000),tank.newInstance("steam","null",1000,4000));
        java.lang.reflect.Constructor<GenericFluidPort.Observation> observation=GenericFluidPort.Observation.class.getDeclaredConstructor(
                GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class);
        observation.setAccessible(true);
        access.fluid=observation.newInstance(address,tanks,output.identity,Boolean.FALSE,Boolean.TRUE);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        check(port.step(output,0)!=null&&access.durable==null,"只计算匹配流体，不为低于门槛的罐体尝试载体或写前记录");
    }
    private static final class Fixture {
        final FakeAccess access=new FakeAccess();
        final SerialRouteWorldPort port;
        final SerialRouteRun run;
        Fixture(boolean onlyOutput)throws Exception{
            this(onlyOutput,0);
        }
        Fixture(boolean onlyOutput,long threshold)throws Exception{
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",2,2,Collections.singletonMap("material",1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("tree",Collections.singletonList(recipe),Collections.singletonList(0));
            SerialRoute.Node input=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"material",1,IN,null);
            SerialRoute.Node output=new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",threshold,OUT,null);
            SerialRoute route=new SerialRoute("world",PLAYER,0,onlyOutput?Collections.singletonList(output):Arrays.asList(input,output))
                    .withReceiver(BIN,Collections.singletonList(0));
            port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
            run=new SerialRouteRun(route,port);
        }
        void tick(int count){for(int i=0;i<count;i++){access.sequence++;run.tick();}}
    }
    private static void recipeBatchesUseRemainingAndStopBeforeMissing()throws Exception {
        for(boolean split:new boolean[]{false,true})for(boolean shortage:new boolean[]{false,true}){
            FakeAccess access=new FakeAccess();access.recipeProduction=true;access.delayWalk=split;
            access.bag.set(0,new Stack("material",shortage?32:33,64,64));
            Endpoint input=Endpoint.inventory("world",0,1,4,0,2,0,1);
            Endpoint output=Endpoint.inventory("world",0,split?7:1,4,0,2,1,1);access.recipeOutput=output;
            access.values.put(input.physicalSlotId(),new Stack(null,0,64,16));
            access.values.put(output.physicalSlotId(),new Stack(null,0,64,64));
            SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"material",99,input,null);
            SerialRoute.Node collect=new SerialRoute.Node("collect",SerialRoute.Kind.ITEM_OUTPUT,"product",99,output,null);
            Map<String,org.betterautosteve.task.SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
            limits.put(org.betterautosteve.task.SerialRecipeConfiguration.itemKey(input,"material"),
                    org.betterautosteve.task.SerialRecipeConfiguration.Capacity.item(64,16));
            limits.put(org.betterautosteve.task.SerialRecipeConfiguration.itemKey(output,"product"),
                    org.betterautosteve.task.SerialRecipeConfiguration.Capacity.item(64,64));
            SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(feed,collect)).withRecipes(
                    new org.betterautosteve.task.SerialRecipeConfiguration(Collections.singletonList(
                    new org.betterautosteve.task.SerialRecipeConfiguration.Group(0,"recipe",Arrays.asList("feed","collect"),limits))));
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",33,1,Collections.singletonMap("material",1L),Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("batches",Collections.singletonList(recipe),Collections.singletonList(0));
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
            SerialRouteRun run=new SerialRouteRun(route,port);
            for(int i=0;i<400&&run.running()&&run.missing()==null;i++){access.sequence++;run.tick();}
            if(shortage){
                check(run.missing()!=null&&run.missing().amount==1&&access.actions.isEmpty(),"整树原料少1时第一笔投料前走补料入口");
            }else{
                check("COMPLETED".equals(run.status().get("phase")),"新配方批次真实收齐后达到原目标："+run.status());
                check(access.recipeFeeds.equals(Arrays.asList(16,16,1)),"固定节点99不生效，按容量和最后缺口投16/16/1");
                long products=access.bag.stream().filter(value->"product".equals(value.item)).mapToLong(value->value.count).sum();
                check(products==33,"最后一批不多产且所有收货留背包");
            }
        }
    }
    private static void splitBatchWaitsForEveryOutput(boolean shared)throws Exception {
        FakeAccess access=new FakeAccess();
        access.autoProduce=false;access.recipeProduction=true;access.delayWalk=true;
        access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.fluidAmount=0;
        access.bag.set(0,stack("raw",2));access.combinationCarriers=true;
        for(int slot:new int[]{3,4}){access.bag.set(slot,stack("empty",1));access.carrierCapacities.put(slot,1000);}
        Endpoint input=Endpoint.inventory("world",0,6,4,0,2,0,1);
        Endpoint output=input.inventorySlot(2,1,1);access.recipeOutput=output;
        access.values.put(input.physicalSlotId(),new Stack(null,0,64,1));
        String water="5:water:null";
        GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,10,4,0,1);
        List<SerialRoute.Node> nodes=new ArrayList<>();
        nodes.add(new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null));
        if(shared){
            nodes.add(SerialRoute.Node.collection("both",new SerialRoute.CollectionOutput(Arrays.asList(
                    new SerialRoute.Resource(false,"product",1),new SerialRoute.Resource(true,water,1000)),
                    Collections.singletonList(output),Collections.singletonList(tank))));
        }else{
            nodes.add(new SerialRoute.Node("main",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null));
            nodes.add(new SerialRoute.Node("extra",SerialRoute.Kind.FLUID_OUTPUT,water,1000,null,tank));
        }
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"split-batch","product",2,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,true);
        ExecutionPlan plan=ExecutionPlan.compile("split-batch",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(input,"raw"),SerialRecipeConfiguration.Capacity.item(64,1));
        limits.put(SerialRecipeConfiguration.itemKey(output,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(tank,water),SerialRecipeConfiguration.Capacity.fluid(4000));
        List<String> ids=new ArrayList<>();for(SerialRoute.Node node:nodes){ids.add(node.id);}
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,ids,limits,
                Collections.singletonMap("product",1L),Collections.singletonMap(water,1000L));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        String machine=org.betterautosteve.task.SerialInputCleanupPlan.build(route).get("feed").machineKey;
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int batch=1;batch<=2;batch++){
            for(int tick=0;tick<100&&run.running();tick++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;run.tick();
            }
            check(run.running()&&access.recipeFeeds.size()==batch&&access.collectedSources.size()==batch
                    &&access.fluidWrites==batch-1&&port.hasUnfinishedInput(machine),
                    "已收物品，仍缺流体时所有输入仓必须继续隔离，批次 "+batch+" "+run.status());
            if(batch==1){
                check(port.finishRound().blockage()!=null&&port.hasUnfinishedInput(machine),"不得越过未确认的副产物提前结批");
            }
            access.fluidAmount=1000;
            for(int tick=0;tick<100&&run.running()&&access.fluidWrites<batch;tick++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;run.tick();
            }
            check(access.fluidWrites==batch&&port.hasPending()&&port.hasUnfinishedInput(machine),
                    "末笔流体回执落盘前不释放 "+run.status()+" writes="+access.fluidWrites+" batch="+batch+" shared="+shared);
        }
        for(int tick=0;tick<100&&run.running();tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;run.tick();
        }
        check("COMPLETED".equals(run.status().get("phase"))&&!port.hasUnfinishedInput(machine)
                &&access.recipeFeeds.equals(Arrays.asList(1,1))&&access.fluidWrites==2,
                "两批各自取得物品和流体确认后释放 "+run.status());
    }

    static final class FakeAccess implements SerialRouteWorldPort.Access {
        int lockedStation=Integer.MIN_VALUE;
        CircuitTestFixture circuitFixture;
        @Override public GtVirtualCircuit circuit()throws Exception {
            return circuitFixture==null?SerialRouteWorldPort.Access.super.circuit():circuitFixture.adapter();
        }
        Path earlierBatch;
        @Override public void requireStationMutation(Endpoint endpoint)throws Exception {
            if(endpoint.x==lockedStation){throw new IllegalStateException("旧批次尚未确认收齐");}
            if(earlierBatch!=null&&SerialRuntimeJournal.needsReview(earlierBatch,"world")){
                throw new IllegalStateException("旧批次尚未确认收齐");
            }
        }
        boolean recipeProduction;
        Endpoint recipeOutput;
        final List<Integer> recipeFeeds=new ArrayList<>();
        final List<List<String>> feedAcceptedTargets=new ArrayList<>();
        final Map<String,Produced> recipeOutputs=new LinkedHashMap<>();
        static final class Produced {final String identity;final Endpoint endpoint;Produced(String identity,Endpoint endpoint){this.identity=identity;this.endpoint=endpoint;}}
        boolean growOutputDuringCandidate;
        int craftPreflights;
        final Map<String,List<Stack>> craftReturnStacks=new LinkedHashMap<>();
        final Map<String,Stack> craftToolReturns=new LinkedHashMap<>();
        final List<String> craftedToolInputs=new ArrayList<>();
        final List<String> craftOutputs=new ArrayList<>();
        List<String> variantProducingFrozenResult;
        boolean gloveResult,gloveHasNbt;
        Exception variantPreflightFailure;
        final List<List<String>> variantPreviews=new ArrayList<>();
        boolean failCraftAfterMutation;
        boolean failCollectAfterMutation,failTakeAfterMutation;
        Endpoint failCollectFrom;
        byte[] failedCollectJournalBeforeTransfer;
        boolean changeBagBeforeCraft;
        boolean growOutputAfterJournal,changeFirstFeed;int notAppliedReceipts;
        boolean changeEveryTake,limitTakeToOne;
        Endpoint deniedTakeSource;
        Endpoint deniedCollectSource;
        final List<Integer> craftStockChecks=new ArrayList<>();
        boolean holdNotApplied;CompletableFuture<Void> notAppliedFile;
        int slotBusy,bagBusy,allowedBusy,transferBusy,bagSlicePolls;boolean bagAlwaysSliced;
        final java.util.Set<String> permissionIds=new java.util.HashSet<>(),executionIds=new java.util.HashSet<>();
        final java.util.Set<String> journalActionIds=new java.util.HashSet<>();
        final List<Integer> executedBagSlots=new ArrayList<>();
        boolean checkBackpackCurrent,sliceFullBag;
        int carrierSlice;
        @Override public Map<String,Long> freshGoalFluid(Endpoint anchor,List<Stack> before,
                Map<String,GenericFluidTransfer.Contents> contents)throws Exception {
            if(sliceFullBag){return Collections.emptyMap();}
            return SerialRouteWorldPort.Access.super.freshGoalFluid(anchor,before,contents);
        }
        List<Stack> backpackSnapshot;
        Runnable goalSnapshotChange;
        boolean changingSearch;
        int freshReads;
        @Override public List<Stack> freshBackpack(List<Endpoint> slots)throws ReflectiveOperationException{
            if(sliceFullBag&&carrierSlice>0){throw new AssertionError("重新读物品前须清掉原流体分片");}
            freshReads++;return backpack(slots);
        }
        int slotPolls,tankPolls,goalFluidPolls,largeTakeRejections;
        int takeLimit=64;
        boolean slicedIronPickup;
        @Override public TaskRuntime.Slot pollRead(Endpoint endpoint)throws Exception {slotPolls++;if(slotBusy-->0){return null;}return read(endpoint);}
        @Override public List<Stack> pollBackpack(List<Endpoint> slots)throws Exception {
            if(sliceFullBag&&backpackSnapshot!=null){requireBackpackCurrent();return backpackSnapshot;}
            if(bagAlwaysSliced&&(++bagSlicePolls&1)==1){return null;}
            if(bagBusy-->0){return null;}return backpack(slots);
        }
        @Override public Boolean pollAllowed(TransferIntent request,TaskConfiguration scope,List<Stack> before,List<Integer> reserved)throws Exception {
            if("TAKE".equals(request.kind.name())&&request.count>takeLimit){largeTakeRejections++;return false;}
            if(slicedIronPickup&&"TAKE".equals(request.kind.name())&&"iron".equals(request.item)){
                if(request.target.slot==1){return false;}
                if(request.target.slot==2){slicedIronPickup=false;return null;}
            }
            if("COLLECT".equals(request.kind.name())&&request.source.sameInventorySlot(deniedCollectSource)){return false;}
            if("TAKE".equals(request.kind.name())&&(request.source.sameInventorySlot(deniedTakeSource)
                    ||limitTakeToOne&&request.count>1)){return false;}
            if(growOutputDuringCandidate&&request.kind==org.betterautosteve.task.TaskSession.Kind.COLLECT){
                growOutputDuringCandidate=false;
                check(!SerialRuntimeJournal.needsReview(file,"world"),"候选刷新前仅有已确认投料记录，收取尚未写前落盘");
                put(OUT,"product",3);
                throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.CandidateChangedException();
            }
            if(allowedBusy>0){permissionIds.add(request.actionId);allowedBusy--;return null;}return allowed(request,scope,before,reserved);
        }
        @Override public TransferReceipt pollTransfer(TransferIntent request,TaskConfiguration scope,List<Stack> before,List<Integer> reserved,long tick)throws Exception {
            if(changeFirstFeed&&request.kind==org.betterautosteve.task.TaskSession.Kind.FEED){
                changeFirstFeed=false;
                throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.CandidateChangedException();
            }
            if(changeEveryTake&&"TAKE".equals(request.kind.name())){
                throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.CandidateChangedException();
            }
            if(growOutputAfterJournal&&request.kind==org.betterautosteve.task.TaskSession.Kind.COLLECT){
                growOutputAfterJournal=false;put(OUT,"product",4);
                check(SerialRuntimeJournal.needsReview(file,"world"),"已落盘旧候选仍保原pending，未伪造成功");
                throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.CandidateChangedException();
            }
            if(failCollectAfterMutation&&request.kind==org.betterautosteve.task.TaskSession.Kind.COLLECT
                    &&(failCollectFrom==null||request.source.sameInventorySlot(failCollectFrom))){
                failCollectAfterMutation=false;failedCollectJournalBeforeTransfer=Files.readAllBytes(file);
                transfer(request,scope,before,reserved,tick);
                throw new IllegalStateException("候选收货回执中断");
            }
            if(failTakeAfterMutation&&request.kind==org.betterautosteve.task.TaskSession.Kind.TAKE){
                failTakeAfterMutation=false;
                transfer(request,scope,before,reserved,tick);
                throw new IllegalStateException("从仓储取料后回执中断");
            }
            if(transferBusy>0){executionIds.add(request.actionId);transferBusy--;return null;}return transfer(request,scope,before,reserved,tick);
        }
        final List<Stack> bag=new ArrayList<>();
        final Map<String,Stack> values=new LinkedHashMap<>();
        final List<String> actions=new ArrayList<>();
        final List<String> feedItems=new ArrayList<>();
        final List<Endpoint> feedTargets=new ArrayList<>();
        final List<Endpoint> collectedSources=new ArrayList<>();
        final List<String> notAppliedFeeds=new ArrayList<>();
        final List<String> attemptedFeedItems=new ArrayList<>();
        boolean notAppliedPersistedBeforeFallback;
        String notAppliedFeedIdentity,notAppliedFeedReplacement;
        final Path file;
        Map<String,Object> durable;
        org.betterautosteve.task.CatalystLedger catalystLedger;
        GenericFluidPort.Observation fluid;
        Map<String,Long> fluidTotals;
        long sequence;
        long recipeOutputCount=-1;
        int probes;
        int lastProbeSlot=-1;boolean partialOutput;
        long probeDelayNs;
        int carrierCapacity;
        boolean autoProduce=true,delayConfirmation,failFeedAfterMutation;
        int allowedSide=-2;
        int stockSide=-2;
        int allowedBagSlot=-1;
        boolean permissionException;
        boolean revokeOnWrite;
        int backpackBudgetFailures,backpackReads;
        ReflectiveOperationException backpackFailure;
        int goalReadBusy,goalPolls;
        boolean goalDiscarded;
        boolean transferBudgetFailure;
        boolean realFluid,fluidDiscarded,depletePreparing;int fluidReadBusy,fluidCapturePolls,fluidAdapterCreations,fluidWrites,fluidReplaces,fluidAmount,fluidJournalWrites;
        Map<Integer,Integer> fluidByPort;
        Integer independentSideAmount;
        final List<Integer> drainedPorts=new ArrayList<>();
        GenericFluidTransfer realFluidAdapter;CompletableFuture<Void> fluidGate;
        CarrierExchange exchange;
        @Override public CarrierExchange exchange(){return exchange;}
        String fluidName="water",otherFluidName,lastDrainedIdentity;
        final Map<Integer,String> storedLiquids=new LinkedHashMap<>();
        final List<Integer> surveyed=new ArrayList<>();
        @Override public Map<String,GenericFluidPort.Observation> storedFluids(GenericFluidPort.Address at,GenericFluidPort.StorageSurvey survey)throws Exception {
            if(delayWalk&&(arrived==null||arrived.x!=at.x)){throw new AssertionError("不得远查流体仓储");}
            return remoteStoredFluids(at,survey);
        }
        @Override public Map<String,GenericFluidPort.Observation> remoteStoredFluids(GenericFluidPort.Address at,
                GenericFluidPort.StorageSurvey survey)throws Exception {
            surveyed.add(at.x);
            String identity=storedLiquids.get(at.x);
            if(identity==null){return Collections.emptyMap();}
            if("unloaded".equals(identity)){throw new ReflectiveOperationException("流体站点未加载");}
            GenericFluidPort.Address side=new GenericFluidPort.Address(at.worldKey,at.dimension,at.x,at.y,at.z,1);
            String old=fluidName;
            fluidName=identity.split(":")[1];
            try{return Collections.singletonMap(identity,pollFluid(side,identity,false));}
            finally{fluidName=old;}
        }
        final Map<Integer,Integer> carrierAmounts=new LinkedHashMap<>();
        final Map<String,GenericFluidTransfer.Contents> knownCarrierContents=new LinkedHashMap<>();
        int fluidTankCapacity=4000;
        final Map<String,Integer> capacityByPort=new LinkedHashMap<>();
        final Map<Integer,String> carrierFluids=new LinkedHashMap<>();
        final List<String> filledIdentities=new ArrayList<>();
        boolean storedFixed;
        final Map<String,Integer> storedFillCapacity=new LinkedHashMap<>(),storedInitial=new LinkedHashMap<>();
        final Map<Integer,Integer> carrierCapacities=new LinkedHashMap<>();
        final java.util.Set<Integer> fixedCarriers=new java.util.HashSet<>();
        final java.util.Set<Integer> rejectedCarriers=new java.util.HashSet<>();
        final Map<Integer,Integer> carrierMultiples=new LinkedHashMap<>();
        final List<Integer> rejectedTailAmounts=new ArrayList<>();
        boolean combinationCarriers,failCarrierReplace,disposable;
        Runnable beforeDurableFluidPermission;
        final List<String> combinationProbes=new ArrayList<>();
        boolean preparingReadOnly;
        final List<Integer> filledSlots=new ArrayList<>();
        final List<Integer> drainedSlots=new ArrayList<>(),movedFluidAmounts=new ArrayList<>();
        int transferAttempts;
        final List<Integer> sideChecks=new ArrayList<>(),executedSides=new ArrayList<>();
        CompletableFuture<Void> delayedConfirmation;
        FakeAccess()throws Exception{
            file=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/serial-port")),"wal-").resolve("serial.json");
            for(int slot=0;slot<36;slot++){bag.add(stack(null,0));}
        }
        void handle(long privateItems){bag.set(0,stack("material",1));bag.set(1,stack("private",(int)privateItems));}
        boolean delayWalk;
        int remoteUnavailableX=Integer.MIN_VALUE,remoteSourceReads,nearSourceReads,firstReachRemoteReads=-1;
        final List<Endpoint> reached=new ArrayList<>();
        final List<Endpoint> polledSources=new ArrayList<>();
        int failWalkAt=Integer.MIN_VALUE;
        Endpoint walk,arrived;
        long arrivalTick;
        @Override public boolean reach(Endpoint endpoint){
            reached.add(endpoint);if(firstReachRemoteReads<0){firstReachRemoteReads=remoteSourceReads;}
            if(!delayWalk){return true;}
            if(walk!=null){
                if(!walk.physicalInventoryId().equals(endpoint.physicalInventoryId())){
                    throw new IllegalStateException("导航许可属于其它物理站点");
                }
                if(sequence<arrivalTick){return false;}
                if(endpoint.x==failWalkAt){throw new IllegalStateException("真实步行停止：未接近下一站点");}
                arrived=walk;walk=null;
            }
            if(arrived!=null&&arrived.physicalInventoryId().equals(endpoint.physicalInventoryId())){return true;}
            walk=endpoint;arrivalTick=sequence+3;return false;
        }
        @Override public List<TaskRuntime.Slot> pollCraftStockAllowed(List<TaskRuntime.Slot> rows){
            craftStockChecks.add(rows.get(0).endpoint.x);
            return stockSide==-2||rows.get(0).endpoint.side==stockSide?rows:Collections.emptyList();
        }
        @Override public List<TaskRuntime.Slot> pollStorageStock(List<TaskRuntime.Slot> rows,
                Map<String,GenericFluidTransfer.Contents> contents){
            List<TaskRuntime.Slot> allowed=pollCraftStockAllowed(rows);
            for(TaskRuntime.Slot row:allowed){
                GenericFluidTransfer.Contents value=knownCarrierContents.get(row.item);
                if(value!=null){contents.put(row.item,value);}
            }
            return allowed;
        }
        @Override public Map<String,Long> pollGoalFluid(Endpoint anchor,List<Stack> before)throws Exception {
            return knownCarrierContents.isEmpty()?SerialRouteWorldPort.Access.super.pollGoalFluid(anchor,before)
                    :pollGoalFluid(anchor,before,new LinkedHashMap<>());
        }
        @Override public Map<String,Long> pollGoalFluid(Endpoint anchor,List<Stack> before,
                Map<String,GenericFluidTransfer.Contents> contents)throws Exception {
            goalFluidPolls++;
            if(sliceFullBag&&before.stream().noneMatch(stack->stack.count==0)){
                return ++carrierSlice<5?null:Collections.emptyMap();
            }
            if(knownCarrierContents.isEmpty()){return SerialRouteWorldPort.Access.super.pollGoalFluid(anchor,before);}
            Map<String,Long> totals=new LinkedHashMap<>();
            for(Stack stack:before){
                GenericFluidTransfer.Contents value=knownCarrierContents.get(stack.item);
                if(value==null){continue;}
                contents.put(stack.item,value);
                totals.merge(value.identity,(long)value.amountMb*stack.count,Math::addExact);
            }
            return totals;
        }
        @Override public List<TaskRuntime.Slot> pollCraftStockAllowed(List<TaskRuntime.Slot> rows,Map<String,Object> samples,
                java.util.Set<String> wanted){
            for(TaskRuntime.Slot row:rows){
                if(WorkbenchTransaction.matchesIngredient(wanted,row.item)){samples.putIfAbsent(row.item,row.item);}
            }
            return pollCraftStockAllowed(rows);
        }
        @Override public List<Stack> previewCraftStock(Endpoint station,List<Stack> before,List<Integer> grid,
                List<Object> samples,String output,long count)throws Exception{
            check(!SerialRuntimeJournal.needsReview(file,"world"),"仓储预览不能有在途实物动作");
            if(variantProducingFrozenResult!=null){check(actions.isEmpty()&&!Files.exists(file),"仓储候选在首个搬运写前记录前预览");}
            List<String> items=new ArrayList<>();
            for(int slot:grid){if(slot>=0){items.add(slot<36?before.get(slot).item:(String)samples.get(slot-36));}}
            matchGlove(output,items);
            if(variantProducingFrozenResult!=null&&!variantProducingFrozenResult.equals(items)){
                throw new WorkbenchAdapter.ResultMismatchException();
            }
            List<Stack> returns=new ArrayList<>();
            for(String item:items){
                Stack returned=craftToolReturns.get(item);
                if(returned!=null&&returned.count>0){returns.add(returned);}
            }
            return returns;
        }
        int gridChanges;
        boolean gridOccupied,failGridReturn;
        @Override public SerialRouteWorldPort.Mutation prepareGridReturn(Endpoint table,List<Stack> before){
            if(!gridOccupied){return null;}
            return new SerialRouteWorldPort.Mutation(){
                public Endpoint station(){return table;}
                public Map<String,Object> request(){return Collections.singletonMap("kind","RETURN_CRAFTING_GRID");}
                public Map<String,Object> execute()throws Exception{
                    check(request().equals(durable.get("action"))&&SerialRuntimeJournal.needsReview(file,"world"),"退回前写前记录已落盘");
                    if(gridChanges>0){gridChanges--;throw new GenericInventoryPort.BackpackChangedException();}
                    bag.set(4,stack("old",3));actions.add("RETURN_GRID");gridOccupied=false;
                    if(failGridReturn){throw new IllegalStateException("退回结果未知");}
                    return Collections.singletonMap("request",request());
                }
            };
        }
        @Override public List<Stack> workbenchPreflight(WorkbenchTransaction.Intent intent)throws Exception{
            craftPreflights++;
            if(gloveResult){matchGlove(intent.output,craftIngredients(intent));}
            if(variantProducingFrozenResult!=null){
                check(!SerialRuntimeJournal.needsReview(file,"world"),"实物预检发生在本次合成写前记录之前");
                List<String> ingredients=craftIngredients(intent);
                variantPreviews.add(ingredients);
                if(variantPreflightFailure!=null){throw variantPreflightFailure;}
                if(!variantProducingFrozenResult.equals(ingredients)){throw new WorkbenchAdapter.ResultMismatchException();}
            }
            return craftReturns(intent,false);
        }
        private void matchGlove(String expected,List<String> items)throws WorkbenchAdapter.ResultMismatchException {
            if(!gloveResult){return;}
            int damage=0;
            for(String item:items){damage=damage*16+(item.endsWith(":14:null")?14:0);}
            String output="20:ExtraUtilities:glove:"+damage+(gloveHasNbt?":compound{test=i1;}":":null");
            if(!expected.equals(output)){throw new WorkbenchAdapter.ResultMismatchException(stack(output,1));}
        }
        @Override public WorkbenchTransaction.Receipt workbenchCraft(WorkbenchTransaction.Intent intent,long tick)throws Exception {
            check(intent.toData().equals(durable.get("action"))&&SerialRuntimeJournal.needsReview(file,"world"),"合成必须先持久保存完整摆格请求");
            if(variantProducingFrozenResult!=null){
                check(variantProducingFrozenResult.equals(craftIngredients(intent)),"实际加工沿用通过预检的变体九格");
            }
            if(changeBagBeforeCraft){
                changeBagBeforeCraft=false;bag.set(4,stack("picked-up",1));
                throw new GenericInventoryPort.BackpackChangedException();
            }
            List<Stack> operationBefore=new ArrayList<>(bag);
            check(intent.compatibleBackpack(operationBefore),"工作台写前实际背包必须仍与选料及返还相容");
            List<Stack> returns=craftReturns(intent,true);
            for(int slot:intent.grid){
                if(slot>=0){
                    Stack current=bag.get(slot);
                    bag.set(slot,current.count==1?new Stack(null,0,64,current.slotLimit)
                            :new Stack(current.item,current.count-1,current.stackLimit,current.slotLimit));
                }
            }
            for(Stack returned:returns){insertCraftStack(returned);}
            Stack output=stack(intent.output,(int)intent.outputCount);
            insertCraftStack(output);
            craftOutputs.add(intent.output);
            actions.add("CRAFT");
            if(failCraftAfterMutation){throw new IllegalStateException("合成已尝试，结果待核对");}
            return new WorkbenchTransaction.Receipt(intent,intent.episode,tick,bag,Collections.nCopies(9,stack(null,0)),
                    output,"net.minecraft.inventory.SlotCrafting",operationBefore);
        }
        private List<String> craftIngredients(WorkbenchTransaction.Intent intent){
            List<String> ingredients=new ArrayList<>();
            for(int slot:intent.grid){
                if(slot>=0){ingredients.add(intent.before.get(slot).item);}
            }
            return ingredients;
        }
        private List<Stack> craftReturns(WorkbenchTransaction.Intent intent,boolean executed){
            List<Stack> ordinary=craftReturnStacks.getOrDefault(intent.output,Collections.emptyList());
            if(craftToolReturns.isEmpty()){return ordinary;}
            List<Stack> result=new ArrayList<>(ordinary);
            for(int slot:intent.grid){
                if(slot<0){continue;}
                String input=intent.before.get(slot).item;
                Stack returned=craftToolReturns.get(input);
                if(returned!=null){
                    if(executed){craftedToolInputs.add(input);}
                    if(returned.count>0){result.add(returned);}
                }
            }
            return result;
        }
        private void insertCraftStack(Stack addition){
            int destination=35;
            for(int slot=35;slot>=0;slot--){
                if(addition.item.equals(bag.get(slot).item)&&bag.get(slot).count+addition.count<=bag.get(slot).stackLimit){destination=slot;break;}
                if(bag.get(slot).count==0&&bag.get(destination).count!=0){destination=slot;}
            }
            bag.set(destination,new Stack(addition.item,bag.get(destination).count+addition.count,addition.stackLimit,64));
        }
        final Map<String,Endpoint> drawerRoutes=new LinkedHashMap<>();
        @Override public TaskRuntime.Slot read(Endpoint endpoint){
            endpoint=drawerRoutes.getOrDefault(endpoint.physicalSlotId(),endpoint);
            if(endpoint.physicalSlotId().equals(BIN.physicalSlotId())){throw new AssertionError("禁止访问旧成品箱");}
            Stack value=endpoint.playerUuid==null?values.getOrDefault(endpoint.physicalSlotId(),stack(null,0)):bag.get(endpoint.slot);
            return new TaskRuntime.Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit);
        }
        int groupReads;
        int projectedSourceX=-1;
        @Override public List<TaskRuntime.Slot> pollSourceSlots(List<Endpoint> endpoints,String requiredItem)throws Exception {
            polledSources.add(endpoints.get(0));
            nearSourceReads++;
            List<TaskRuntime.Slot> rows=readReceiving(endpoints);
            if(endpoints.get(0).x==projectedSourceX&&rows.stream().anyMatch(row->requiredItem.equals(row.item))){
                throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.ProjectedSourceException();
            }
            return rows;
        }
        @Override public List<TaskRuntime.Slot> pollRemoteSourceSlots(List<Endpoint> endpoints)throws Exception {
            remoteSourceReads++;
            if(endpoints.get(0).x==remoteUnavailableX||deniedStores.contains(endpoints.get(0).x)){throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException("测试远端拒读");}
            return readReceiving(endpoints);
        }
        final Set<Integer> deniedStores=new LinkedHashSet<>();
        boolean remoteMachines;
        int remoteOutputs,remoteInputs,remoteCatalysts,remoteTanks;
        public TaskRuntime.Slot remoteOutputSlot(Endpoint point)throws Exception {
            if(!remoteMachines){throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException("输出须现场核验");}
            remoteOutputs++;return read(point);
        }
        public List<TaskRuntime.Slot> pollRemoteOutputAllowed(List<TaskRuntime.Slot> rows){return pollCraftStockAllowed(rows);}
        public TaskRuntime.Slot remoteCatalystSlot(Endpoint point)throws Exception {
            if(!remoteMachines){throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException("模具须现场核验");}
            remoteCatalysts++;return read(point);
        }
        @Override public GenericFluidPort.Tank remoteInputCleanupTank(GenericFluidPort.Address at,boolean separate)throws Exception {
            if(!remoteMachines){throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException("取液须现场核验");}
            return pollInputCleanupTank(at,separate);
        }
        public GenericFluidPort.Observation remoteBoundInput(GenericFluidPort.Address at,String id)throws Exception {
            if(!remoteMachines){throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException("输入须现场核验");}
            remoteInputs++;return pollFluid(at,id,true);
        }
        @Override public GenericFluidPort.Observation remoteFluid(GenericFluidPort.Address at,String id,boolean fill)throws Exception {
            if(!remoteMachines){throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException("储罐须现场核验");}
            remoteTanks++;return pollFluid(at,id,fill);
        }
        @Override public List<TaskRuntime.Slot> pollRemoteStockAllowed(List<TaskRuntime.Slot> rows){return pollCraftStockAllowed(rows);}
        @Override public List<TaskRuntime.Slot> pollRemoteStockAllowed(List<TaskRuntime.Slot> rows,Map<String,Object> samples,
                Set<String> wanted){return pollCraftStockAllowed(rows,samples,wanted);}
        @Override public List<TaskRuntime.Slot> pollRemoteStorageStock(List<TaskRuntime.Slot> rows,
                Map<String,GenericFluidTransfer.Contents> contents){return pollStorageStock(rows,contents);}
        @Override public List<TaskRuntime.Slot> readReceiving(List<Endpoint> endpoints){
            groupReads++;
            List<TaskRuntime.Slot> values=new ArrayList<>();for(Endpoint endpoint:endpoints){values.add(read(endpoint));}return values;
        }
        @Override public List<Stack> backpack(List<Endpoint> slots)throws ReflectiveOperationException {
            backpackReads++;
            if(backpackFailure!=null){throw backpackFailure;}
            if(backpackBudgetFailures>0){backpackBudgetFailures--;throw new org.betterautosteve.inventory.ReadBudgetExceededException("通用库存合作预算超限");}
            List<Stack> result=new ArrayList<>(bag);
            if(checkBackpackCurrent){backpackSnapshot=result;}
            return result;
        }
        @Override public List<Stack> goalBackpack(List<Endpoint> slots)throws ReflectiveOperationException {
            goalPolls++;if(goalReadBusy>0){goalReadBusy--;return null;}
            if(changingSearch){throw new GenericInventoryPort.BackpackChangedException(5,"9:demo:cell:0:tag");}
            List<Stack> result=backpack(slots);
            if(goalSnapshotChange!=null){goalSnapshotChange.run();goalSnapshotChange=null;}
            return result;
        }
        @Override public void requireBackpackCurrent()throws ReflectiveOperationException {
            if(backpackSnapshot!=null&&!backpackSnapshot.equals(bag)){throw new GenericInventoryPort.BackpackChangedException();}
        }
        @Override public void discardGoalRead(){goalDiscarded=true;backpackSnapshot=null;carrierSlice=0;}
        @Override public void discardReads(){discardGoalRead();fluidDiscarded=true;if(realFluidAdapter!=null){realFluidAdapter.discardRead();}}
        @Override public boolean allowed(TransferIntent request,TaskConfiguration scope,List<Stack> before,List<Integer> reserved){            if("A".equals(request.item)&&notAppliedFeedReplacement!=null){
                try{
                    Map<String,Object> prior=SerialRuntimeJournal.evidence(file,"world");Object receipt=prior.get("receipt");
                    notAppliedPersistedBeforeFallback=receipt instanceof Map<?,?>
                            &&"NOT_APPLIED".equals(((Map<?,?>)receipt).get("status"))&&prior.get("action")==null;
                }catch(Exception failure){throw new AssertionError(failure);}
            }
            Endpoint block=request.source.playerUuid==null?request.source:request.target;
            sideChecks.add(block.side);
            if(permissionException){throw new IllegalStateException("权限读取期间站点变化");}
            check(scope.bindings.stream().anyMatch(binding->binding.endpoint.toData().equals(block.toData())),"候选面拥有本次精确授权，不用命中面授权偷换执行面");
            Endpoint player=request.source.playerUuid!=null?request.source:request.target;
            return (allowedSide== -2||block.side==allowedSide)&&(allowedBagSlot<0||player.slot==allowedBagSlot);
        }
        @Override public TransferReceipt transfer(TransferIntent request,TaskConfiguration scope,List<Stack> before,List<Integer> reserved,long tick)throws Exception{
            transferAttempts++;
            if("FEED".equals(request.kind.name())){attemptedFeedItems.add(request.item);feedAcceptedTargets.add(request.acceptedTargetItems);}
            if("COLLECT".equals(request.kind.name())){collectedSources.add(request.source);}
            check(catalystLedger==null?request.toData().equals(durable.get("action"))&&SerialRuntimeJournal.needsReview(file,"world")
                    :org.betterautosteve.task.CatalystLedger.sameRequest(catalystLedger.read().pending,request.toData()),
                    "真实搬运前必须存在已确认写前记录");
            if(transferBudgetFailure){throw new org.betterautosteve.inventory.ReadBudgetExceededException("实际搬运中的预算异常");}
            if(revokeOnWrite){throw new IllegalStateException("已落盘后原生权限撤销");}
            if("FEED".equals(request.kind.name())&&notAppliedFeedIdentity!=null&&notAppliedFeedIdentity.equals(request.item)){
                notAppliedFeeds.add(request.item);notAppliedFeedIdentity=null;
                bag.set(request.source.slot,stack(notAppliedFeedReplacement,(int)request.sourceBefore));
                throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.CandidateChangedException();
            }
            Endpoint block=request.source.playerUuid==null?request.source:request.target;
            check(allowedSide== -2||block.side==allowedSide,"已落盘动作仍执行原生允许面");executedSides.add(block.side);
            executedBagSlots.add(request.source.playerUuid!=null?request.source.slot:request.target.slot);
            put(request.source,request.item,request.sourceExpectedAfter);put(request.target,request.item,request.targetExpectedAfter);
            actions.add(request.kind.name());
            if(autoProduce&&"FEED".equals(request.kind.name())){put(OUT,"product",2);}
            if(recipeProduction&&"FEED".equals(request.kind.name())){
                recipeFeeds.add((int)request.count);feedItems.add(request.item);feedTargets.add(request.target);put(request.target,null,0);
                Produced produced=recipeOutputs.get(request.target.physicalSlotId());
                Endpoint destination=produced==null?recipeOutput:produced.endpoint;
                String identity=produced==null?"product":produced.identity;
                Stack present=values.getOrDefault(destination.physicalSlotId(),stack(null,0));
                put(destination,identity,present.count+(recipeOutputCount<0?request.count:recipeOutputCount));
            }
            if(failFeedAfterMutation&&"FEED".equals(request.kind.name())){failFeedAfterMutation=false;throw new IllegalStateException("投料效果未知");}
            return new TransferReceipt(request,request.episode,tick,request.sourceExpectedAfter==0?null:request.item,
                    request.sourceExpectedAfter,request.item,request.targetExpectedAfter);
        }
        private void put(Endpoint endpoint,String item,long count){
            Stack previous=endpoint.playerUuid==null?values.getOrDefault(endpoint.physicalSlotId(),stack(null,0)):bag.get(endpoint.slot);
            Stack value=new Stack(count==0?null:item,(int)count,previous.stackLimit,previous.slotLimit);
            if(endpoint.playerUuid!=null&&storedFillCapacity.containsKey(value.item)){
                if(storedFixed){fixedCarriers.add(endpoint.slot);}
                carrierCapacities.put(endpoint.slot,storedFillCapacity.get(value.item));
                carrierAmounts.put(endpoint.slot,storedInitial.getOrDefault(value.item,0));
            }
            if(endpoint.playerUuid!=null){bag.set(endpoint.slot,value);}else{values.put(endpoint.physicalSlotId(),value);}
        }
        @Override public GenericFluidPort.Observation fluid(GenericFluidPort.Address endpoint,String identity,boolean fill){
            if(fluid==null){throw new AssertionError("未授权流体");}
            return fluid;
        }
        @Override public GenericFluidPort.Observation pollFluid(GenericFluidPort.Address endpoint,String identity,boolean fill)throws Exception {
            tankPolls++;
            if(!realFluid||fluid!=null){return fluid(endpoint,identity,fill);}if(fluidReadBusy-->0){return null;}
            java.lang.reflect.Constructor<GenericFluidPort.Observation> constructor=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class);
            if(partialOutput){
                constructor=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class,boolean.class);
                constructor.setAccessible(true);return constructor.newInstance(endpoint,fluidTanks(endpoint),identity,fill,Boolean.TRUE,true);
            }
            constructor.setAccessible(true);return constructor.newInstance(endpoint,fluidTanks(endpoint),identity,fill,Boolean.TRUE);
        }
        @Override public GenericFluidPort.Tank pollInputCleanupTank(GenericFluidPort.Address endpoint,boolean separateOutput)throws Exception {
            if(fluid!=null&&fluid.directedTank>=0){return fluid.tanks.get(fluid.directedTank);}
            return fluidTanks(endpoint).get(0);
        }
        private List<GenericFluidPort.Tank> fluidTanks(GenericFluidPort.Address endpoint)throws Exception {
            if(independentSideAmount!=null&&endpoint.side==2){return Collections.singletonList(fluidTank(independentSideAmount,4000));}
            GenericFluidPort.Tank selected=fluidTank(fluidByPort==null?fluidAmount:fluidByPort.getOrDefault(endpoint.x,0),capacityByPort.getOrDefault(endpoint.physicalOwnerId(),fluidTankCapacity));
            return otherFluidName==null?Collections.singletonList(selected):Arrays.asList(selected,fluidTank(otherFluidName,500,4000));
        }
        private GenericFluidPort.Tank fluidTank(int amount,int capacity)throws Exception {
            return fluidTank(fluidName,amount,capacity);
        }
        private GenericFluidPort.Tank fluidTank(String fluid,int amount,int capacity)throws Exception {
            java.lang.reflect.Constructor<GenericFluidPort.Tank> constructor=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);
            constructor.setAccessible(true);return constructor.newInstance(amount==0?null:fluid,amount==0?null:"null",amount,capacity);
        }
        @Override public GenericFluidTransfer fluidTransfer()throws Exception{
            if(fluidTotals==null){throw new AssertionError("未授权流体");}
            if(realFluid&&realFluidAdapter!=null){return realFluidAdapter;}
            Class<?> type=Class.forName("org.betterautosteve.inventory.GenericFluidTransfer$Access");
            Object delegate=java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(proxy,method,args)->{
                if(preparingReadOnly&&"pollCapture".equals(method.getName())){fluidCapturePolls++;return null;}
                if(realFluid){
                    String name=method.getName();
                    if("discardRead".equals(name)){fluidDiscarded=true;return null;}
                    if("inspectFilledCarrierAmount".equals(name)){
                        lastProbeSlot=((Endpoint)args[0]).slot;
                        if(!knownCarrierContents.isEmpty()){
                            String item=bag.get(lastProbeSlot).item;
                            GenericFluidTransfer.Contents value=knownCarrierContents.get(item);
                            int maximum=(Integer)args[2];
                            return value!=null&&value.identity.equals(args[1])&&(value.partial||value.amountMb<=maximum)
                                    ?new TaskRuntime.FluidCarrierSelection(stack(item,1),Math.min(value.amountMb,maximum),
                                            value.amountMb,value.partial,true,false):null;
                        }
                        if(carrierFluids.containsKey(lastProbeSlot)&&!carrierFluids.get(lastProbeSlot).equals(args[1])){return null;}
                        int amount=carrierAmounts.getOrDefault(lastProbeSlot,lastProbeSlot==2?1000:0);
                        if(combinationCarriers){
                            boolean partial=!fixedCarriers.contains(lastProbeSlot);int maximum=(Integer)args[2];
                            if(exchange!=null&&amount>0&&bag.get(lastProbeSlot).item!=null&&bag.get(lastProbeSlot).item.startsWith("filled")
                                    &&(partial||amount<=maximum||carrierMultiples.containsKey(lastProbeSlot)
                                    &&maximum%carrierMultiples.get(lastProbeSlot)==0)){
                                int taken=Math.min(amount,maximum);
                                Stack returned=stack(taken==amount?"empty":"residual-"+(amount-taken),1);
                                return new TaskRuntime.FluidCarrierSelection(stack(bag.get(lastProbeSlot).item,1),taken,
                                        amount,partial,true,false,null,returned,taken==amount,true);
                            }
                            return amount>0&&bag.get(lastProbeSlot).item!=null&&bag.get(lastProbeSlot).item.startsWith("filled")&&(partial||amount<=maximum)
                                    ?new TaskRuntime.FluidCarrierSelection(stack(bag.get(lastProbeSlot).item,1),Math.min(amount,maximum),amount,partial,true,false):null;
                        }
                        return amount>0&&"filled".equals(bag.get(lastProbeSlot).item)?new TaskRuntime.FluidCarrierSelection(stack("filled",1),Math.min(amount,(Integer)args[2]),amount,true,true,false):null;
                    }
                    if("inspectCarrierAmount".equals(name)){
                        Endpoint source=(Endpoint)args[0];
                        if(source.playerUuid==null){
                            Stack current=values.get(source.physicalSlotId());
                            if(current==null||!storedFillCapacity.containsKey(current.item)){return null;}
                            int initial=storedInitial.getOrDefault(current.item,0);
                            int added=Math.min(storedFillCapacity.get(current.item)-initial,(Integer)args[2]);
                            if(storedFixed&&added!=storedFillCapacity.get(current.item)){return null;}
                            return added<=0?null:new TaskRuntime.FluidCarrierSelection(stack(current.item,1),
                                    added,added,!storedFixed,true,false,stack("filled-"+(initial+added),1),initial);
                        }
                        lastProbeSlot=((Endpoint)args[0]).slot;
                        if(combinationCarriers){
                            int capacity=carrierCapacities.getOrDefault(lastProbeSlot,0),maximum=(Integer)args[2];boolean partial=!fixedCarriers.contains(lastProbeSlot);
                            combinationProbes.add(lastProbeSlot+":"+maximum);
                            if(rejectedCarriers.contains(lastProbeSlot)){return null;}
                            if(partial&&bag.get(lastProbeSlot).item.startsWith("filled-")){
                                int initial=carrierAmounts.get(lastProbeSlot),added=Math.min(capacity-initial,maximum);
                                return added<=0?null:new TaskRuntime.FluidCarrierSelection(stack("filled-"+initial,1),added,added,true,true,false,
                                        stack("filled-"+(initial+added),1),initial);
                            }
                            int requested=Math.min(capacity,maximum),multiple=carrierMultiples.getOrDefault(lastProbeSlot,1);
                            if(requested>0&&requested%multiple!=0){rejectedTailAmounts.add(requested);return null;}
                            return capacity>0&&"empty".equals(bag.get(lastProbeSlot).item)&&(partial||capacity<=maximum)
                                    ?new TaskRuntime.FluidCarrierSelection(stack("empty",1),Math.min(capacity,maximum),capacity,partial,true,false,
                                            stack("filled-"+Math.min(capacity,maximum),1)):null;
                        }
                        return (lastProbeSlot==2||lastProbeSlot==3)&&"empty".equals(bag.get(lastProbeSlot).item)?new TaskRuntime.FluidCarrierSelection(stack("empty",1),1000,1000,false,true,false,stack("filled",1)):null;
                    }
                    if("capture".equals(name)||"pollCapture".equals(name)){
                        if("pollCapture".equals(name)&&++fluidCapturePolls%4!=0){return null;}
                        if(depletePreparing&&"pollCapture".equals(name)&&fluidCapturePolls==8){fluidAmount=0;depletePreparing=false;}
                        Class<?> state=Class.forName("org.betterautosteve.inventory.GenericFluidTransfer$State");
                        java.lang.reflect.Constructor<?> constructor=state.getDeclaredConstructor(Object.class,List.class,List.class,Object.class);constructor.setAccessible(true);
                        return constructor.newInstance(this,new ArrayList<Stack>(bag),fluidTanks((GenericFluidPort.Address)args[0]),null);
                    }
                    if("candidate".equals(name)){
                        Class<?> candidate=Class.forName("org.betterautosteve.inventory.GenericFluidTransfer$Candidate");
                        java.lang.reflect.Constructor<?> constructor=candidate.getDeclaredConstructor(Stack.class,GenericFluidPort.Tank.class,Object.class);constructor.setAccessible(true);
                        boolean fill=args[2]==GenericFluidTransfer.Direction.CARRIER_TO_TANK;
                        int amount=(Integer)args[5];
                        if(combinationCarriers){
                            check(!rejectedCarriers.contains((Integer)args[3])&&amount%carrierMultiples.getOrDefault((Integer)args[3],1)==0,
                                    "正式隔离准备不能绕过载体流体拒绝或真实可接受量");
                        }
                        if(combinationCarriers&&fixedCarriers.contains((Integer)args[3])){
                            int whole=(fill?carrierAmounts:carrierCapacities).get((Integer)args[3]);
                            check(amount==whole||exchange!=null&&fill&&carrierMultiples.containsKey((Integer)args[3])
                                    &&amount%carrierMultiples.get((Integer)args[3])==0,"固定载体正式准备必须整件搬运，不允许伪造部分填排");
                        }
                        GenericFluidTransfer.Contents contents=knownCarrierContents.get(bag.get((Integer)args[3]).item);
                        int left=(contents==null?carrierAmounts.getOrDefault((Integer)args[3],amount):contents.amountMb)-amount;
                        if(contents!=null){
                            check(fill&&left>=0&&(contents.partial||left==0),"不得超额抽取或拆分固定载体");
                            if(left>0){knownCarrierContents.put("residual-"+left,
                                    new GenericFluidTransfer.Contents(contents.identity,left,contents.partial));}
                        }
                        // 流体mB属于完整身份；500和1000的满载结果不能作为同种堆叠合并。
                        String after=fill?(left>0?"residual-"+left:"empty"):combinationCarriers?"filled-"+(amount+carrierAmounts.getOrDefault((Integer)args[3],0)):"filled";
                        return constructor.newInstance(disposable?stack(null,0):stack(after,1),fluidTank(amount,amount),null);
                    }
                    if("allowReturnMerge".equals(name)){
                        // 返还空载体合堆只允许真实空载体，同一夹具不模拟权限变化。
                        Object candidate=args[3];
                        java.lang.reflect.Field afterField=candidate.getClass().getDeclaredField("after");
                        afterField.setAccessible(true);Stack returned=(Stack)afterField.get(candidate);
                        return returned!=null&&returned.count==1&&returned.item!=null&&returned.item.startsWith("empty");
                    }
                    if("permitted".equals(name)&&beforeDurableFluidPermission!=null&&catalystLedger.read().pending!=null){
                        beforeDurableFluidPermission.run();beforeDurableFluidPermission=null;
                    }
                    if("carriers".equals(name)){
                        // 与原生访问端一致，提供旧快照时只检查发生变化的槽。
                        List<?> previous=(List<?>)args[1];
                        java.util.Set<String> found=new java.util.HashSet<>();
                        for(int i=0;i<36;i++){
                            Stack now=bag.get(i);
                            if((previous==null||!now.sameValue((Stack)previous.get(i)))&&knownCarrierContents.containsKey(now.item)){
                                found.add(now.item);
                            }
                        }
                        return found;
                    }
                    if("sameBagLayout".equals(name)){return true;}
                    if("stable".equals(name)||"candidateStable".equals(name)||"sameCandidateScope".equals(name)||"permitted".equals(name)){return true;}
                    if("fill".equals(name)){
                        Map<?,?> request=durableFluidAction();int amount=((Number)request.get("amountMb")).intValue();
                        filledIdentities.add((String)request.get("fluidIdentity"));
                        filledSlots.add(((Number)request.get("sourceSlot")).intValue());movedFluidAmounts.add(amount);fluidWrites++;fluidAmount+=amount;
                        // 多储罐夹具也按实际写入地址提供同一刻的独立回读。
                        if(fluidByPort!=null){fluidByPort.merge(((GenericFluidPort.Address)args[1]).x,amount,Integer::sum);}
                        return amount;
                    }
                    if("drain".equals(name)){
                        Map<?,?> request=durableFluidAction();lastDrainedIdentity=(String)request.get("fluidIdentity");
                        int amount=((Number)request.get("amountMb")).intValue();
                        drainedSlots.add(((Number)request.get("sourceSlot")).intValue());movedFluidAmounts.add(amount);
                        int position=((GenericFluidPort.Address)args[1]).x;drainedPorts.add(position);
                        if(fluidByPort==null){fluidAmount-=amount;}else{fluidByPort.compute(position,(key,value)->value-amount);}
                        fluidWrites++;return fluidTank(amount,amount);
                    }
                    if("replaceCarrier".equals(name)){
                        if(failCarrierReplace){throw new IllegalStateException("carrier callback");}
                        fluidReplaces++;GenericFluidTransfer.Request request=(GenericFluidTransfer.Request)args[1];
                        // 只模拟正式请求获准修改的源和结果槽，其它槽保持真实值以便守恒捕获外部变更。
                        List<Stack> expected=request.expectedBackpack();
                        bag.set(request.sourceSlot,expected.get(request.sourceSlot));bag.set(request.carrierSlot,expected.get(request.carrierSlot));
                        if(combinationCarriers){
                            int amount=request.amountMb;
                            int originalAmount=carrierAmounts.getOrDefault(request.sourceSlot,0);
                            if(request.sourceSlot!=request.carrierSlot&&bag.get(request.sourceSlot).count==0){carrierAmounts.remove(request.sourceSlot);}
                            carrierAmounts.put(request.carrierSlot,request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?
                                    originalAmount-amount:originalAmount+amount);
                        }
                        return null;
                    }
                    if("dirty".equals(name)){return null;}
                }
                if("inspectBackpackFluid".equals(method.getName())||"pollInspectBackpackFluid".equals(method.getName())){
                    check(((List<?>)args[1]).size()==36,"流体现货检查得到完整36槽快照");return fluidTotals;
                }
                if("inspectFilledCarrierAmount".equals(method.getName())||"inspectCarrierAmount".equals(method.getName())){
                    lastProbeSlot=((Endpoint)args[0]).slot;
                    probes++;long until=System.nanoTime()+probeDelayNs;while(System.nanoTime()<until){/* 模拟每候选固定观察成本。 */}
                    return carrierCapacity==0?null:new TaskRuntime.FluidCarrierSelection(stack("carrier",1),Math.min(carrierCapacity,((Integer)args[2]).intValue()));
                }
                throw new AssertionError("非预期流体调用："+method.getName());
            });
            java.lang.reflect.Constructor<GenericFluidTransfer> constructor=GenericFluidTransfer.class.getDeclaredConstructor(type);
            constructor.setAccessible(true);GenericFluidTransfer adapter=constructor.newInstance(delegate);
            if(realFluid){fluidAdapterCreations++;realFluidAdapter=adapter;}return adapter;
        }
        private Map<?,?> durableFluidAction()throws Exception{
            if(catalystLedger!=null){
                Map<String,Object> request=catalystLedger.read().pending;
                check(request!=null&&SerialRuntimeJournal.needsReview(file,"world"),"真实填排前催化剂账本和机器占用均须持久确认");
                return request;
            }
            check(fluidGate!=null&&fluidGate.isDone()&&SerialRuntimeJournal.needsReview(file,"world"),"真实填排前原写前文件已确认");
            return (Map<?,?>)durable.get("action");
        }
        @Override public Future<Void> journal(Map<String,Object> entry)throws Exception{
            if(journalExecutor!=null){
                java.util.concurrent.FutureTask<Void> write=new java.util.concurrent.FutureTask<>(()->{
                    SerialRuntimeJournal.write(file,"world",entry);durable=entry;
                    if(entry.get("receipt") instanceof Map<?,?>
                            &&"NOT_APPLIED".equals(((Map<?,?>)entry.get("receipt")).get("status"))){notAppliedReceipts++;}
                    return null;
                });
                journalExecutor.execute(write);
                return write;
            }
            SerialRuntimeJournal.write(file,"world",entry);durable=entry;
            if(entry.get("action") instanceof Map<?,?>){journalActionIds.add(String.valueOf(((Map<?,?>)entry.get("action")).get("actionId")));}
            if(entry.get("receipt") instanceof Map<?,?>&&"NOT_APPLIED".equals(((Map<?,?>)entry.get("receipt")).get("status"))){
                notAppliedReceipts++;
                if(holdNotApplied){notAppliedFile=new CompletableFuture<>();return notAppliedFile;}
            }
            if(realFluid){fluidJournalWrites++;fluidGate=new CompletableFuture<Void>();return fluidGate;}
            if(revokeOnWrite&&entry.get("action")!=null){allowedSide=7;}
            if(delayConfirmation&&entry.get("receipt")!=null){
                delayConfirmation=false;delayedConfirmation=new CompletableFuture<Void>();return delayedConfirmation;
            }
            return CompletableFuture.completedFuture(null);
        }
        java.util.concurrent.Executor journalExecutor;
    }
    private static Endpoint endpoint(int x){return Endpoint.inventory("world",0,x,4,0,1,0,1);}
    private static Stack stack(String name,int count){return new Stack(name,count,64,64);}
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
