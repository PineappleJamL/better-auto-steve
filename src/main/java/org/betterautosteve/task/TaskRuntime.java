package org.betterautosteve.task;

import org.betterautosteve.inventory.ScanSession;
import org.betterautosteve.inventory.ReadBudgetExceededException;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.plan.InventoryCapacity;
import org.betterautosteve.plan.InventoryReconciler;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;

/** 唯一产品协调器；所有入口由服务端线程串行调用，外层只传命令，不传预检结论。 */
public final class TaskRuntime {
    public enum Phase { IDLE, NEEDS_CONFIGURATION, SCANNING, APPROACHING, READY, WRITE_CHECKPOINT, WRITE_PENDING, WRITE_CONFIRMED, PAUSED, BLOCKED, COMPLETED }
    public interface Ports {
        default void validateWorkspace(List<TaskConfiguration.Endpoint> endpoints, String episode) throws Exception { }
        default boolean prepareWorkspace(List<TaskConfiguration.Endpoint> endpoints, String episode) throws Exception { return true; }
        default void cancelMovement() {}
        Slot read(TaskConfiguration.Endpoint endpoint) throws Exception;
        /** 可选完整纯观察；空表保留旧端口单槽路径，不能用于动作授权。 */
        default List<Slot> readInventory(TaskConfiguration.Endpoint anchor)throws Exception {return Collections.emptyList();}
        Future<Void> write(TaskRuntimeStore.Envelope envelope);
        TransferReceipt execute(TransferIntent intent, String episode, long sequence) throws Exception;
        default TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,
                List<Integer> reserved,String episode,long sequence)throws Exception {
            throw new UnsupportedOperationException("库存物流转移尚未适配");
        }
        /** 仅在真实到站后查询候选插入许可；未接此能力不能假定允许。 */
        default boolean depositAllowed(TransferIntent candidate,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,
                List<Integer> reserved,String episode)throws Exception {
            throw new UnsupportedOperationException("存放候选只读许可尚未适配");
        }
        /** 仅pending前用真实源栈核已配置候选面；明确false可换面，异常不得重试。 */
        default boolean transferAllowed(TransferIntent candidate,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,
                List<Integer> reserved,String episode)throws Exception {
            throw new UnsupportedOperationException("自动选面只读许可尚未适配");
        }
        default TransferReceipt feedFurnace(FurnaceFeedTransaction.Request request,String episode,long sequence) throws Exception {
            throw new UnsupportedOperationException("原生熔炉专用投料未适配");
        }
        default FurnaceProcessFacts.Frame sampleFurnace(TaskConfiguration.Endpoint station,long serverTick,long worldTick,long nanoTime) throws Exception {
            throw new UnsupportedOperationException("机器被动状态未适配");
        }
        default void validateWorkbench(TaskConfiguration.Endpoint station) throws Exception { throw new UnsupportedOperationException("工作台未适配"); }
        default List<WorkbenchTransaction.Stack> preflightWorkbench(WorkbenchTransaction.Intent intent) throws Exception {
            return Collections.emptyList();
        }
        default WorkbenchTransaction.Receipt craft(WorkbenchTransaction.Intent intent, String episode, long sequence) throws Exception {
            throw new UnsupportedOperationException("工作台未适配");
        }
        default GenericFluidTransfer.Request prepareFluid(String taskId,String snapshotId,String actionId,String episode,long generation,
                long revision,long sequence,TaskConfiguration.FluidBinding binding,GenericFluidTransfer.Direction direction,
                int carrierSlot,int amountMb,List<Integer> reserved)throws Exception {
            throw new UnsupportedOperationException("流体载体未适配");
        }
        default GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope)throws Exception {
            throw new UnsupportedOperationException("流体转移未适配");
        }
        default WorkbenchTransaction.Stack inspectFluidCarrier(TaskConfiguration.Endpoint source,String fluidIdentity,int amountMb,String episode)throws Exception {
            throw new UnsupportedOperationException("共享仓储载体检查未适配");
        }
        default FluidCarrierSelection inspectFluidCarrierAmount(TaskConfiguration.Endpoint source,String fluidIdentity,int maxMb,String episode)throws Exception {
            throw new UnsupportedOperationException("共享仓储载体容量选择未适配");
        }
        default FluidCarrierSelection inspectFilledFluidCarrierAmount(TaskConfiguration.Endpoint source,String fluidIdentity,int maxMb,String episode)throws Exception {
            throw new UnsupportedOperationException("背包流体材料检查未适配");
        }
        default Map<String,Long> inspectBackpackFluid(TaskConfiguration.Endpoint anchor,List<WorkbenchTransaction.Stack> expected,String episode)throws Exception {
            throw new UnsupportedOperationException("背包流体现货观察未适配");
        }
        default org.betterautosteve.inventory.GenericFluidPort.Observation readFluid(TaskConfiguration.FluidBinding binding,String episode)throws Exception {
            throw new UnsupportedOperationException("共享流体来源观察未适配");
        }
    }
    /** 正规接口校验的单件载体与本次可转移量，装液载体另保留真实单件余量。 */
    public static final class FluidCarrierSelection {
        public final WorkbenchTransaction.Stack empty;
        public final int amountMb;
        public final int containedAmountMb;
        public final boolean partial,returnsContainer,requiresEmptySlot;
        public final WorkbenchTransaction.Stack filledAfter;
        public final int initialMb;
        public final WorkbenchTransaction.Stack returnedCarrier;
        public final boolean returnedCarrierEmpty,returnedCarrierKnown;
        public FluidCarrierSelection(WorkbenchTransaction.Stack empty,int amountMb){
            this(empty,amountMb,amountMb);
        }
        public FluidCarrierSelection(WorkbenchTransaction.Stack empty,int amountMb,int containedAmountMb){
            this(empty,amountMb,containedAmountMb,containedAmountMb>amountMb,true,false);
        }
        public FluidCarrierSelection(WorkbenchTransaction.Stack empty,int amountMb,int containedAmountMb,
                boolean partial,boolean returnsContainer,boolean requiresEmptySlot){
            this(empty,amountMb,containedAmountMb,partial,returnsContainer,requiresEmptySlot,null);
        }
        public FluidCarrierSelection(WorkbenchTransaction.Stack empty,int amountMb,int containedAmountMb,
                boolean partial,boolean returnsContainer,boolean requiresEmptySlot,WorkbenchTransaction.Stack filledAfter){
            this(empty,amountMb,containedAmountMb,partial,returnsContainer,requiresEmptySlot,filledAfter,0);
        }
        public FluidCarrierSelection(WorkbenchTransaction.Stack empty,int amountMb,int containedAmountMb,
                boolean partial,boolean returnsContainer,boolean requiresEmptySlot,WorkbenchTransaction.Stack filledAfter,int initialMb){
            this(empty,amountMb,containedAmountMb,partial,returnsContainer,requiresEmptySlot,filledAfter,null,false,false,initialMb);
        }
        public FluidCarrierSelection(WorkbenchTransaction.Stack empty,int amountMb,int containedAmountMb,
                boolean partial,boolean returnsContainer,boolean requiresEmptySlot,WorkbenchTransaction.Stack filledAfter,
                WorkbenchTransaction.Stack returnedCarrier,boolean returnedCarrierEmpty,boolean returnedCarrierKnown){
            this(empty,amountMb,containedAmountMb,partial,returnsContainer,requiresEmptySlot,filledAfter,returnedCarrier,returnedCarrierEmpty,returnedCarrierKnown,0);
        }
        private FluidCarrierSelection(WorkbenchTransaction.Stack empty,int amountMb,int containedAmountMb,
                boolean partial,boolean returnsContainer,boolean requiresEmptySlot,WorkbenchTransaction.Stack filledAfter,
                WorkbenchTransaction.Stack returnedCarrier,boolean returnedCarrierEmpty,boolean returnedCarrierKnown,int initialMb){
            if(initialMb<0||initialMb>Integer.MAX_VALUE-amountMb){throw new IllegalArgumentException("续装后流体量越界");}
            this.initialMb=initialMb;
            if(empty==null||empty.item==null||empty.count!=1||amountMb<1){throw new IllegalArgumentException("载体选择须完整单件身份与正mB");}
            if(containedAmountMb<amountMb){throw new IllegalArgumentException("单件余量不能少于本次投入量");}
            if(requiresEmptySlot&&!returnsContainer){throw new IllegalArgumentException("无返还容器不能要求返还槽");}
            if(returnedCarrier!=null&&(returnedCarrier.item==null||returnedCarrier.count!=1)){throw new IllegalArgumentException("返还载体须为完整单件身份");}
            if(returnedCarrierEmpty&&returnedCarrier==null||returnedCarrierKnown&&returnsContainer&&returnedCarrier==null
                    ||returnedCarrierKnown&&!returnsContainer&&returnedCarrier!=null){throw new IllegalArgumentException("返还载体证据与容器能力不符");}
            this.empty=empty;this.amountMb=amountMb;this.containedAmountMb=containedAmountMb;
            // partial只表示接口能力，任意具体分量仍须由正式prepare精确验证。
            this.partial=partial;this.returnsContainer=returnsContainer;this.requiresEmptySlot=requiresEmptySlot;
            if(filledAfter!=null&&(filledAfter.item==null||filledAfter.count!=1)){throw new IllegalArgumentException("装液结果须完整单件身份");}
            this.filledAfter=filledAfter;this.returnedCarrier=returnedCarrier;
            this.returnedCarrierEmpty=returnedCarrierEmpty;this.returnedCarrierKnown=returnedCarrierKnown;
        }
    }
    public static final class Slot {
        public final TaskConfiguration.Endpoint endpoint;
        public final String item;
        public final int count;
        public final int slotLimit;
        public final int stackLimit;
        public Slot(TaskConfiguration.Endpoint endpoint, String item, long count, int slotLimit, int stackLimit) {
            if (endpoint == null || count < 0 || count > Integer.MAX_VALUE) { throw new IllegalArgumentException("观察端点或数量无效"); }
            if(genericInventory(endpoint)) {
                // 外部存储容量与玩家可携带单栈分开；大仓储不能被普通背包的64件模型截断。
                if(slotLimit<1||stackLimit<1||stackLimit>64||count>slotLimit||(count==0)!=(item==null)) {
                    throw new IllegalArgumentException("通用库存身份、数量或容量无效");
                }
                if(item!=null){TaskConfiguration.text(item);}
            }else {
                new InventoryCapacity.Slot(item == null ? null : new InventoryCapacity.Item(item, stackLimit),
                        (int) count, slotLimit, 0);
            }
            this.endpoint = endpoint; this.item = item; this.count = (int) count;
            this.slotLimit = slotLimit; this.stackLimit = stackLimit;
        }
    }
    /** 当前显式捕获的纯布局许可；不携带库存、执行记录或跨进程自启资格。 */
    public static final class WorkbenchPermit {
        public final int nodeId;
        public final String recipeKey, output;
        public final long target, outputPerRun;
        public final Map<String,Long> inputs;
        public final List<String> grid;
        public final List<Set<String>> candidates;
        public final Set<String> reusableInputs;
        public final TaskConfiguration.Endpoint station;
        public WorkbenchPermit(int nodeId,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputs,List<String> grid,TaskConfiguration.Endpoint station) {
            this(nodeId,recipeKey,output,target,outputPerRun,inputs,grid,station,null,Collections.emptySet());
        }
        public WorkbenchPermit(int nodeId,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputs,List<String> grid,TaskConfiguration.Endpoint station,List<Set<String>> candidates,Set<String> reusableInputs) {
            if(inputs==null||grid==null||grid.size()!=9||station==null||candidates!=null&&candidates.size()!=9){throw new IllegalArgumentException("工作台许可缺少完整布局或站点");}
            this.nodeId=nodeId;this.recipeKey=recipeKey;this.output=output;this.target=target;this.outputPerRun=outputPerRun;
            this.inputs=Collections.unmodifiableMap(new LinkedHashMap<String,Long>(inputs));
            this.grid=Collections.unmodifiableList(new ArrayList<String>(grid));this.station=station;
            List<Set<String>> frozen = new ArrayList<Set<String>>();
            for (int cell=0;cell<9;cell++) {
                Set<String> values = candidates==null?Collections.emptySet():candidates.get(cell);
                frozen.add(Collections.unmodifiableSet(new java.util.LinkedHashSet<String>(values)));
            }
            this.candidates=Collections.unmodifiableList(frozen);
            this.reusableInputs=Collections.unmodifiableSet(new java.util.LinkedHashSet<String>(reusableInputs));
        }
    }
    private final Ports ports;
    private final ActiveTaskRegistry registry = new ActiveTaskRegistry();
    private final List<TransferReceipt> receipts = new ArrayList<TransferReceipt>();
    private final Map<String, Slot> slots = new LinkedHashMap<String, Slot>();
    private final Map<String, TaskConfiguration.Endpoint> endpoints = new LinkedHashMap<String, TaskConfiguration.Endpoint>();
    private final Map<String, Slot> expectedSlots = new LinkedHashMap<String, Slot>();
    private final Map<String, Integer> privateCounts = new LinkedHashMap<String, Integer>();
    private int batchFirstRecord;
    private boolean restoring;
    private boolean unstartedFluidBackpackRecheck;
    private boolean configuredFluidRecheck;
    private boolean configuredGoalSatisfied,freshGoalPauseWrite,initialFluidGoalCheck;
    private long scannedInitialFluidCredit;
    private boolean explicitItemGoalRecheck;
    private boolean unresolvedRecovery;
    private boolean confirmedWritePending;
    private boolean automaticCompletion;
    private String automaticCompletionReason = "尚未启用";
    private long automaticGeneration;
    private int automaticBatchFirstRecord;
    private boolean automaticWorkbench;
    private Map<Integer,WorkbenchPermit> automaticPermits=Collections.emptyMap();
    private Map<Integer,StockPlan.WorkbenchInputs> plannedWorkbenchInputs=Collections.emptyMap();
    private boolean replanAfterBatch;
    private boolean freshBatchSettlement;
    private long automaticBindingRevision;
    private Thread owner;
    private Phase phase = Phase.IDLE;
    private String reason = "";
    private String episode;
    private long sequence;
    private TaskConfiguration configuration;
    private ExecutionPlan.Mode mode;
    private ScanSession scan;
    private TransferIntent intent;
    private WorkbenchTransaction.Intent workbenchIntent;
    private final List<WorkbenchTransaction.Receipt> workbenchReceipts = new ArrayList<WorkbenchTransaction.Receipt>();
    private GenericFluidTransfer.Request pendingFluid;
    private GenericFluidTransfer.Result pendingFluidResult;
    private final List<GenericFluidTransfer.Result> fluidReceipts = new ArrayList<GenericFluidTransfer.Result>();
    private Future<Void> writing;
    private long writeStarted;
    private ScanSession.Work scanningWork;
    private String scanningInventory;
    private final Map<String,Slot> scanInventorySnapshot=new LinkedHashMap<String,Slot>();
    private boolean scanInventoryCaptured;
    private int scanReadRetries;
    private int fluidPrepareReadRetries;
    private long fluidPrepareRetrySequence=-1;
    private boolean initialBackpack;
    private Runnable approachingAction;
    private long approachingGeneration;
    private List<TaskConfiguration.Endpoint> actionScope;
    private boolean finishing;
    private long finishingGeneration;
    private int finishingBatch;
    private String currentAction = "待命", currentTarget = "", lastConfirmedResult = "暂无已确认结果";
    private String resultAwaitingWrite;
    private Map<String,Long> missingMaterials = Collections.emptyMap();
    private Map<String,Long> shortageAfterFinish = Collections.emptyMap();
    private long completedBatches, completedAfterWrite;
    private Long targetBatches;
    private boolean initialShortageEligible;
    private FurnaceProcessFacts.Recorder furnaceRecorder;
    private FurnaceProcessFacts restoredFurnaceFacts;
    private long observationServerTick=-1,observationWorldTick,observationNanoTime;
    private int persistedFurnaceFrames,writingFurnaceFrames,machineSubmittedFrames;
    private boolean persistedFurnaceGap,writingFurnaceGap,machineSubmittedGap,machineStorageFailed;
    private boolean furnaceFlushRequested;
    private Future<Void> machineWriting;
    private long machineWriteStarted;
    private boolean automaticLogistics;
    private boolean stockAware,stockDecisionWrite,completedStockRecheck,needsNewEpoch,recheckingStock;
    private boolean initialUnpersistedStart;
    private TaskRuntimeStore.Envelope boundaryArchive;
    private boolean contextRecoverySuspended;
    private Phase contextRecoveryWritePhase;
    private boolean logisticsMaterialsUnscanned;
    private long logisticsNextPoll;
    private int logisticsOutputIndex;
    private int automaticCarrierSearchIndex,automaticCarrierSlot=-1,automaticCarrierAmount;
    private String automaticCarrierSearchKey,automaticCarrierFluid;
    private int automaticFluidSourceIndex;
    private String automaticFluidSourceKey,automaticFluidShortage;
    private List<Map.Entry<String,Long>> backpackFeedNeeds;
    private int backpackFeedNeed,backpackFeedSlot;
    private TaskConfiguration.Endpoint backpackFeedEndpoint;
    private FluidCarrierSelection backpackFeedSelection;
    private List<WorkbenchTransaction.Stack> logisticsInitial=Collections.emptyList();
    private final Map<Integer,List<WorkbenchTransaction.Stack>> backpackRechecks = new LinkedHashMap<Integer,List<WorkbenchTransaction.Stack>>();
    private List<Integer> logisticsPrivate=Collections.emptyList();

    public TaskRuntime(Ports ports) { if (ports == null) { throw new IllegalArgumentException("缺少运行适配"); } this.ports = ports; }
    public Phase phase() { return phase; }
    public boolean machineObservationActive() {return furnaceRecorder!=null&&(registry.active()==null||!registry.active().inventoryLogistics());}
    public String reason() { return reason; }
    public boolean settlingBeforeReplan() { checkThread(); return replanAfterBatch||explicitItemGoalRecheck; }
    public Map<String, Object> status() {
        checkThread();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("phase", phase.name()); result.put("reason", reason); result.put("receiptCount", receipts.size());
        result.put("workbenchReceiptCount", workbenchReceipts.size());
        result.put("automaticCompletion", automaticCompletion);
        result.put("automaticCompletionReason", automaticCompletionReason);
        result.put("automaticWorkbench", automaticWorkbench);
        result.put("inventoryLogistics",registry.active()!=null&&registry.active().inventoryLogistics());
        result.put("sourceGoalCollection",registry.active()!=null&&registry.active().sourceGoalCollection());
        result.put("backpackOutput",configuration!=null&&configuration.backpackOutput);
        result.put("automaticLogistics",automaticLogistics);result.put("stockAware",stockAware);result.put("needsNewEpoch",needsNewEpoch);
        result.put("observationUse", "TOUR_PLANNING_ONLY");
        result.put("currentAction", currentAction); result.put("currentTarget", currentTarget);
        result.put("lastConfirmedResult", lastConfirmedResult); result.put("missingMaterials", missingMaterials);
        result.put("completedBatches", completedBatches); result.put("targetBatches", targetBatches);
        TaskSession session = registry.active();
        result.put("taskId", session == null ? null : session.taskId);
        result.put("snapshotId", session == null ? null : session.plan.snapshotId);
        result.put("generation", session == null ? null : session.generation());
        result.put("sessionState", session == null ? null : session.state().name());
        result.put("stepIndex", session == null ? null : session.stepIndex());
        if(session!=null&&configuration!=null&&!session.plan.steps.isEmpty()){
            ExecutionPlan.Node node=session.plan.steps.get(Math.min(session.stepIndex(),session.plan.steps.size()-1)).node;
            String detection=configuration.outputIdentity(node.id,node.output);
            result.put("outputDetection",detection);result.put("outputObserveOnly",!node.output.equals(detection));
        }
        result.put("fluidCarriers",session==null?Collections.emptyMap():session.ownedCarriers());
        result.put("pendingActionId", session == null || session.pending() == null ? null : session.pending().actionId);
        result.put("furnaceFacts",furnaceSummary());
        return Collections.unmodifiableMap(result);
    }
    /** 只发布当前任务的固定规模摘要；不重放记录，也不从候选配置推断原任务目标。 */
    public Map<String,Object> recoverySummary() {
        checkThread();TaskSession session=registry.active();
        if(session==null){return Collections.emptyMap();}
        boolean finished=session.stepIndex()>=session.plan.steps.size();
        int index=finished?session.plan.steps.size()-1:session.stepIndex();
        ExecutionPlan.Step step=session.plan.steps.get(index);
        long scheduledRuns=session.hasInitialFluidCredit()?session.runsFor(index):step.runs;
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("taskId",session.taskId);result.put("generation",session.generation());
        result.put("snapshotId",session.plan.snapshotId);result.put("bindingRevision",configuration.bindingRevision);
        // 结束游标位于最后一步之后；摘要仍展示最后真实步骤的目标与完成份数，不伪造0/0。
        result.put("stepIndex",session.stepIndex());result.put("confirmedRuns",finished?scheduledRuns:session.confirmedRuns());
        result.put("totalRuns",scheduledRuns);result.put("target",step.node.target);
        result.put("output",step.node.output);result.put("phase",phase.name());result.put("sessionState",session.state().name());
        return Collections.unmodifiableMap(result);
    }
    /** 发布不可变原计划引用，Host按引用缓存纯数据，避免每tick复制整树。 */
    public ExecutionPlan recoveryPlan(){checkThread();TaskSession active=registry.active();return active==null?null:active.plan;}
    /** 只核冻结树与执行范围，不恢复、扫描或给予动作许可。 */
    public void verifyPlanIdentity(ExecutionPlan candidate) {
        checkThread();TaskSession session=registry.active();
        if(session==null||!session.plan.sameTreeAndScope(candidate)){
            throw new IllegalStateException("当前树或已配置执行范围与原任务不同；请打开原树并恢复原配置");
        }
    }
    /** 新快照仅提供重新确认的摆格；所有任务数量、配置与历史仍由原协调器持有。 */
    public void verifyContinuation(ExecutionPlan candidate,TaskConfiguration configured) {
        checkThread();TaskSession session=registry.active();
        if(phase!=Phase.READY||session==null||writing!=null||intent!=null||workbenchIntent!=null||pendingFluid!=null
                ||confirmedWritePending||unresolvedRecovery||session.batch()==null&&!stockAware||mode!=ExecutionPlan.Mode.ONE_RECIPE){
            throw new IllegalStateException("继续前须完成原任务的新鲜扫描与持久核对，且没有在途动作");
        }
        if(automaticWorkbench||automaticCompletion||automaticLogistics){throw new IllegalStateException("原任务自动执行已启用，无需重复继续");}
        if(candidate==null||configured==null){throw new IllegalArgumentException("继续缺少当前认证路线或完整配置");}
        verifyPlanIdentity(candidate);
        if(session.plan.steps.size()!=candidate.steps.size()||!session.plan.roots.equals(candidate.roots)
                ||!configuration.toData().equals(configured.toData())){
            throw new IllegalStateException("继续候选与原任务的根节点、配置修订或完整槽位范围不同");
        }
        for(int index=0;index<session.plan.steps.size();index++){
            ExecutionPlan.Node original=session.plan.steps.get(index).node,selected=candidate.steps.get(index).node;
            // 显式重新捕获可产生新snapshotId；已完成节点也须逐字段完全一致。
            if(original.id!=selected.id||!original.recipeKey.equals(selected.recipeKey)||!original.output.equals(selected.output)
                    ||original.target!=selected.target||original.outputPerRun!=selected.outputPerRun
                    ||!original.inputsPerRun.equals(selected.inputsPerRun)||!original.returnsPerRun.equals(selected.returnsPerRun)
                    ||!original.fluidInputsMbPerRun.equals(selected.fluidInputsMbPerRun)
                    ||!original.dependencies.equals(selected.dependencies)||!original.returnsPerRun.isEmpty()){
                throw new IllegalStateException("继续候选改变了原冻结路线、目标数量、投入、返还或依赖");
            }
        }
    }
    /** 新导入只重认原任务的实际输入编辑，不能用同角色端点掩盖不同手改数量。 */
    public void verifyLogisticsContinuation(ExecutionPlan candidate,TaskConfiguration configured,List<MachineInputConfiguration> inputs) {
        verifyContinuation(candidate,configured);TaskSession session=registry.active();
        if(!session.inventoryLogistics()||inputs==null||inputs.size()!=session.machineInputs().size()) {
            throw new IllegalStateException("继续候选缺少原库存物流模式或完整实际输入编辑");
        }
        Map<Integer,MachineInputConfiguration> selected=new LinkedHashMap<Integer,MachineInputConfiguration>();
        for(MachineInputConfiguration input:inputs) {
            if(input==null||input.plan!=candidate||selected.put(input.node.id,input)!=null) {
                throw new IllegalStateException("物流继续候选实际编辑须属于同一新计划且节点不重复");
            }
        }
        for(MachineInputConfiguration original:session.machineInputs().values()) {
            MachineInputConfiguration next=selected.get(original.node.id);
            if(next==null||!original.materials.equals(next.materials)||!original.manualQuantities.equals(next.manualQuantities)) {
                throw new IllegalStateException("物流继续候选改变了原实际材料、输入槽或手动覆盖数量");
            }
        }
    }
    public void start(ExecutionPlan plan, TaskConfiguration config, String taskId, String runningEpisode, ExecutionPlan.Mode batchMode) {
        start(plan, config, taskId, runningEpisode, batchMode, Collections.<MachineInputConfiguration>emptyList());
    }
    public void start(ExecutionPlan plan, TaskConfiguration config, String taskId, String runningEpisode, ExecutionPlan.Mode batchMode,
            List<MachineInputConfiguration> machineInputs) {
        checkThread(); TaskConfiguration.text(runningEpisode);
        if (registry.active() != null) { throw new IllegalStateException("唯一产品协调器已有活动任务"); }
        if (batchMode == null || config == null) { phase = Phase.NEEDS_CONFIGURATION; throw new IllegalArgumentException("需要明确配置及批次模式"); }
        TaskSession candidate = new TaskSession(plan, taskId, config.worldKey, machineInputs);
        validateConfiguration(plan, config);
        TaskRuntimeStore.validateMachineInputs(candidate, config);
        for (MachineInputConfiguration input : candidate.machineInputs().values()) { FurnacePermit.configured(plan, config, runningEpisode, input); }
        registry.acquire(candidate, config.worldKey);
        configuration = config; episode = runningEpisode; mode = batchMode;
        initialShortageEligible = true;
        initializeProgress(candidate);
        if (!candidate.machineInputs().isEmpty() && candidate.inputRequirements(plan.steps.get(0).batch(0, batchMode)).isEmpty()) {
            block("实际投料量为0；不生成动作，树目标尚未完成"); return;
        }
        startScan();
    }
    public void start(ExecutionPlan plan, FurnacePermit permit, String taskId, String runningEpisode, ExecutionPlan.Mode batchMode) {
        if (permit == null) { throw new IllegalArgumentException("缺少实际熔炉配置契约"); }
        permit.verify(plan, permit.configuration(), runningEpisode, permit.inputConfiguration);
        start(plan, permit.configuration(), taskId, runningEpisode, batchMode, Collections.singletonList(permit.inputConfiguration));
    }
    /** 独立物流语义：只调度配置库存，不把机器状态或加工来源作为任务前提。 */
    /** 新树内入口显式请求现货优先；旧调用保持原完整生产语义。 */
    public void startStockAwareLogistics(ExecutionPlan plan,TaskConfiguration config,String taskId,String runningEpisode,
            ExecutionPlan.Mode batchMode,List<MachineInputConfiguration> inputs,List<WorkbenchPermit> workbenches){
        if(plan==null||!plan.scoped()){throw new IllegalArgumentException("现货优先须显式配置范围");}
        if(plan.steps.stream().anyMatch(step->step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){
            throw new IllegalArgumentException("流体路线须保留原毫桶目标，不能使用物品现货分配");
        }
        boolean fluidItems=config.backpackOutput&&workbenches.isEmpty();
        startLogistics(plan,config,taskId,runningEpisode,batchMode,inputs,workbenches,fluidItems);stockAware=true;initialUnpersistedStart=true;
        if (config.backpackOutput) {
            Map<Integer,StockPlan.WorkbenchInputs> layouts = new LinkedHashMap<Integer,StockPlan.WorkbenchInputs>();
            for (WorkbenchPermit permit : workbenches) {
                validatePermit(plan.steps.stream().filter(step->step.node.id==permit.nodeId).findFirst().get().node,permit);
                layouts.put(permit.nodeId,new StockPlan.WorkbenchInputs(permit.grid,permit.candidates,permit.reusableInputs));
            }
            plannedWorkbenchInputs = Collections.unmodifiableMap(layouts);
        }
    }
    public void startConfiguredFluidLogistics(ExecutionPlan plan,TaskConfiguration config,String taskId,String runningEpisode,
            List<MachineInputConfiguration> inputs,List<WorkbenchPermit> workbenches){
        startLogistics(plan,config,taskId,runningEpisode,ExecutionPlan.Mode.ONE_RECIPE,inputs,workbenches);
        initialFluidGoalCheck=plan.scoped()&&config.backpackOutput&&plan.steps.stream().anyMatch(step->
                plan.roots.contains(step.node.id)&&step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
        initialUnpersistedStart=initialFluidGoalCheck;
    }
    public void startLogistics(ExecutionPlan plan,TaskConfiguration config,String taskId,String runningEpisode,
            ExecutionPlan.Mode batchMode,List<MachineInputConfiguration> inputs) {
        startLogistics(plan,config,taskId,runningEpisode,batchMode,inputs,Collections.<WorkbenchPermit>emptyList());
    }
    public void startLogistics(ExecutionPlan plan,TaskConfiguration config,String taskId,String runningEpisode,
            ExecutionPlan.Mode batchMode,List<MachineInputConfiguration> inputs,List<WorkbenchPermit> workbenches) {
        startLogistics(plan,config,taskId,runningEpisode,batchMode,inputs,workbenches,false);
    }
    private void startLogistics(ExecutionPlan plan,TaskConfiguration config,String taskId,String runningEpisode,
            ExecutionPlan.Mode batchMode,List<MachineInputConfiguration> inputs,List<WorkbenchPermit> workbenches,boolean stockFluidItems) {
        checkThread();TaskConfiguration.text(runningEpisode);
        if(registry.active()!=null){throw new IllegalStateException("唯一产品协调器已有活动任务");}
        if(config==null||batchMode==null||workbenches==null){throw new IllegalArgumentException("物流缺少配置或批次模式");}
        plan.requireAutomaticExecution();
        java.util.Set<Integer> workbenchNodes=new java.util.HashSet<Integer>();
        for(WorkbenchPermit permit:workbenches){
            if(permit==null||!workbenchNodes.add(permit.nodeId)){throw new IllegalArgumentException("工作台许可节点缺失或重复");}
        }
        boolean fluidOutput=plan.steps.stream().anyMatch(step->step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
        if(fluidOutput&&!workbenchNodes.isEmpty()){throw new IllegalArgumentException("流体产物不能借工作台入口执行");}
        boolean fluids=plan.steps.stream().anyMatch(step->!step.node.fluidInputsMbPerRun.isEmpty());
        boolean fluidSources=config.fluidBindings.stream().anyMatch(binding->binding.role==TaskConfiguration.Role.SOURCE);
        boolean backpackItemFluid=!fluidOutput&&fluids&&config.backpackOutput;
        if(backpackItemFluid&&!workbenchNodes.isEmpty()){throw new IllegalArgumentException("背包流体材料不能借工作台入口执行");}
        boolean fluidChain=fluidOutput&&plan.steps.size()>1;
        boolean legacyChain=fluidChain&&!plan.scoped()&&!fluidSources&&plan.steps.size()==2
                &&plan.steps.get(0).node.outputKind==ExecutionPlan.OutputKind.FLUID_MB&&plan.steps.get(0).node.dependencies.isEmpty()
                &&plan.steps.get(1).node.dependencies.equals(Collections.singletonList(plan.steps.get(0).node.id))
                &&plan.roots.equals(Collections.singletonList(plan.steps.get(1).node.id));
        boolean fluidGraph=config.backpackOutput&&(fluidOutput||fluids)&&(plan.scoped()||plan.steps.size()>1&&!legacyChain);
        if((fluidChain||fluidGraph)&&!workbenchNodes.isEmpty()){throw new IllegalArgumentException("背包流体路线不能附加工作台");}
        TaskSession candidate=stockFluidItems?TaskSession.backpackSourceGoalFluidGraphLogistics(plan,taskId,config.worldKey,inputs,fluidSources):fluidGraph?TaskSession.backpackPartialFluidGraphLogistics(plan,taskId,config.worldKey,inputs,fluidSources):fluidChain?TaskSession.backpackFluidChainLogistics(plan,taskId,config.worldKey,inputs):backpackItemFluid?TaskSession.backpackItemFluidLogistics(plan,taskId,config.worldKey,inputs,fluidSources):fluidOutput?(fluidSources?TaskSession.backpackFluidSourceLogistics(plan,taskId,config.worldKey,inputs):TaskSession.backpackFluidLogistics(plan,taskId,config.worldKey,inputs)):workbenchNodes.isEmpty()?fluids?TaskSession.carrierLogistics(plan,taskId,config.worldKey,inputs):TaskSession.logistics(plan,taskId,config.worldKey,inputs)
                :TaskSession.mixedLogistics(plan,taskId,config.worldKey,inputs,workbenchNodes);
        if(candidate.mixedLogistics()&&batchMode!=ExecutionPlan.Mode.ONE_RECIPE){
            throw new IllegalArgumentException("混合路线工作台须逐份加工");
        }
        validateConfiguration(plan,config);TaskRuntimeStore.validateLogisticsConfiguration(candidate,config);
        registry.acquire(candidate,config.worldKey);configuration=config;episode=runningEpisode;mode=batchMode;
        initializeProgress(candidate);initialShortageEligible=false;startScan();
    }

    /** 零动作流体图可接入新来源；保留原任务、批次和背包基线，再新鲜扫描。 */
    public TaskRuntime refreshUnstartedFluidConfiguration(ExecutionPlan plan,TaskConfiguration config,List<MachineInputConfiguration> inputs) {
        checkThread();
        if(configuration!=null&&configuration.toData().equals(config.toData())){return this;}
        if(writing!=null||machineWriting!=null||confirmedWritePending||unresolvedRecovery||contextRecoverySuspended
                ||phase==Phase.SCANNING||phase==Phase.APPROACHING||automaticLogistics||automaticCompletion||automaticWorkbench
                ||mode!=ExecutionPlan.Mode.ONE_RECIPE){
            throw new IllegalStateException("原任务仍在检查、执行或持久核对，不能刷新配置");
        }
        TaskRuntimeStore.Envelope next=TaskRuntimeStore.refreshUnstartedFluidConfiguration(envelope(null),plan,config,inputs);
        TaskRuntime fresh=new TaskRuntime(ports);fresh.restore(next,config.worldKey,episode,mode);return fresh;
    }
    /** 用户再次开始零动作流体任务时，允许把手动整理后的背包作为新基线。 */
    public void recheckUnstartedFluidBackpack() {
        checkThread();TaskSession active=registry.active();
        if(active!=null&&active.backpackFluidGraph()&&!active.hasInitialFluidCredit()&&active.stepIndex()==0&&active.confirmedRuns()==0
                &&active.records().isEmpty()&&active.pending()==null&&receipts.isEmpty()&&fluidReceipts.isEmpty()
                &&workbenchReceipts.isEmpty()&&intent==null&&workbenchIntent==null&&pendingFluid==null&&pendingFluidResult==null
                &&writing==null&&!unresolvedRecovery&&!confirmedWritePending&&logisticsPrivate.stream().allMatch(value->value==0)){
            unstartedFluidBackpackRecheck=true;
        }
    }
    /** 新协议的显式开始重新观察普通来源和背包，已投额度与在途容器事实保持原账本。 */
    public void prepareFreshConfiguredRecheck(){
        checkThread();TaskSession active=registry.active();
        if(active==null||!active.sourceGoalCollection()){return;}
        if(writing!=null||intent!=null||workbenchIntent!=null||pendingFluid!=null||pendingFluidResult!=null
                ||active.pending()!=null||unresolvedRecovery||confirmedWritePending||contextRecoverySuspended){
            throw new IllegalStateException("原任务有未核对动作，不能重新读取材料基线");
        }
        configuredFluidRecheck=true;configuredGoalSatisfied=false;explicitItemGoalRecheck=true;
    }
    public void enableAutomaticLogistics() {
        enableAutomaticLogistics(Collections.<WorkbenchPermit>emptyList());
    }
    public void enableAutomaticLogistics(List<WorkbenchPermit> workbenches) {
        checkThread();TaskSession session=registry.active();
        if(session==null||!session.inventoryLogistics()||session.hasFluidInputs()&&!session.carrierLifecycle()&&!session.backpackFluid()||phase!=Phase.READY
                ||writing!=null||intent!=null||workbenchIntent!=null||pendingFluid!=null||pendingFluidResult!=null||unresolvedRecovery||workbenches==null) {
            throw new IllegalStateException("物流自动执行须完成新鲜预检且没有未知搬运动作");
        }
        Map<Integer,WorkbenchPermit> selected=new LinkedHashMap<Integer,WorkbenchPermit>();
        for(WorkbenchPermit permit:workbenches){
            if(permit==null||!session.isWorkbenchNode(permit.nodeId)||selected.put(permit.nodeId,permit)!=null){
                throw new IllegalArgumentException("工作台许可不属于冻结混合路线");
            }
        }
        for(ExecutionPlan.Step step:session.plan.steps){
            if(session.isWorkbenchNode(step.node.id)){validatePermit(step.node,selected.get(step.node.id));}
        }
        stopAutomatic("切换至配置库存物流");
        automaticPermits=Collections.unmodifiableMap(selected);
        automaticLogistics=true;logisticsNextPoll=sequence;logisticsOutputIndex=0;
        automaticCompletionReason=configuration.backpackOutput?"按实际库存取料、加工，产物留在背包":session.mixedLogistics()?"按冻结路线串行加工、取投、收货与存储":"按配置取料、投料、匹配收货与存储";
        if(session.carrierLifecycle()||session.backpackFluid()) {
            // 资格查询也可能拒绝；先保存同任务与完整私人基线，零pending、零伪造回执。
            phase=Phase.WRITE_CHECKPOINT;currentAction="保存任务";currentTarget="";
            reason="等待任务检查点保存；尚未查询流体载体";
            try{submitWrite();}
            catch(RuntimeException|LinkageError error){block("任务检查点保存失败，不自动重试："+error.getMessage());}
        }
    }

    public void restore(TaskRuntimeStore.Envelope saved, String worldKey, String runningEpisode, ExecutionPlan.Mode batchMode) {
        checkThread(); TaskConfiguration.text(runningEpisode);initialUnpersistedStart=false;
        if (batchMode == null || saved == null) { throw new IllegalArgumentException("恢复缺少明确模式或存档"); }
        TaskSession recovered = saved.restore(worldKey);
        validateConfiguration(recovered.plan, saved.configuration);
        registry.attachRestored(recovered, worldKey);
        configuration = saved.configuration; episode = runningEpisode; mode = batchMode;stockAware=recovered.stockPlan()!=null||recovered.stockFluidItems();
        if (recovered.stockPlan()!=null) { plannedWorkbenchInputs = recovered.stockPlan().workbenchInputs; }
        initializeProgress(recovered);
        receipts.addAll(saved.receipts); intent = saved.pendingIntent;
        workbenchIntent = saved.pendingWorkbench; workbenchReceipts.addAll(saved.workbenchReceipts);
        pendingFluid=saved.pendingFluid;pendingFluidResult=saved.pendingFluidResult;fluidReceipts.addAll(saved.fluidReceipts);
        restoredFurnaceFacts=saved.furnaceFacts;
        logisticsInitial=saved.initialBackpack;logisticsPrivate=saved.privateReserved;
        backpackRechecks.putAll(saved.backpackRechecks);
        if(recovered.inventoryLogistics()) {
            Map<String,Slot> history=logisticsHistory();expectedSlots.putAll(history);
            for(TaskConfiguration.Endpoint endpoint:configuration.bindingsFor(recovered.plan.steps.get(0).node.id,TaskConfiguration.Role.BACKPACK)) {
                privateCounts.put(endpoint.physicalSlotId(),logisticsPrivate.get(endpoint.slot));
            }
        }
        restoring = true;
        unresolvedRecovery = intent != null || workbenchIntent != null || pendingFluid != null
                || recovered.state() == TaskSession.State.NEEDS_CONFIRMATION||restoredFurnaceFacts!=null;
        for (TransferReceipt receipt : receipts) {
            if (!recovered.inventoryLogistics()&&(receipt.intent.kind == TaskSession.Kind.COLLECT || receipt.intent.kind == TaskSession.Kind.RETURN
                    || receipt.intent.kind == TaskSession.Kind.FEED && !recovered.machineInputs().isEmpty())) { unresolvedRecovery = true; }
        }
        if (unresolvedRecovery) {
            block("恢复记录含未闭合动作或缺少加工适配证明，禁止自动重发");
        }
        else { recheckingStock=stockAware&&!recovered.stockFluidItems();replanAfterBatch=!recovered.backpackFluid()&&recovered.backpackOutput()&&!recovered.canReplanBatch();startScan(); }
    }
    /** 只附着无在途货物的持久批边界；先原样归档，随后新运行器才允许扫描新库存。 */
    public boolean restoreBoundaryForReplan(TaskRuntimeStore.Envelope saved,String worldKey,String runningEpisode,ExecutionPlan.Mode batchMode){
        checkThread();if(saved==null){throw new IllegalArgumentException("缺少原任务存档");}
        TaskSession checked=saved.restore(worldKey);
        if(!checked.plan.scoped()||!checked.inventoryLogistics()||checked.pending()!=null||saved.pendingIntent!=null
                ||saved.pendingWorkbench!=null||saved.pendingFluid!=null||saved.pendingFluidResult!=null||saved.furnaceFacts!=null
                ||checked.state()==TaskSession.State.NEEDS_CONFIRMATION||!checked.ownedCarriers().isEmpty()
                ||!checked.sourcedFluidCarriers().isEmpty()||!checked.productCarriers().isEmpty()
                ||!checked.canReplanBatch()||!checked.remainingDeposits().isEmpty()||!checked.remainingReturns().isEmpty()){return false;}
        restore(saved,worldKey,runningEpisode,batchMode);boundaryArchive=saved;restoring=false;recheckingStock=false;
        phase=Phase.PAUSED;currentAction="保留原任务记录";reason="原任务处于安全批边界；先归档原记录，再建立新一轮核对库存";return true;
    }
    /** 只授权已加工的当前单份批次自动存放；不将该许可带到下一批或重启后。 */
    public void enableAutomaticCompletion() {
        checkThread();
        try {
            stopAutomatic("切换至当前批自动完成");
            requireAutomaticBatch(); verifyBackpack();
            automaticGeneration = registry.active().generation();
            automaticBatchFirstRecord = registry.active().activeBatchFirstRecord();
            automaticCompletion = true; automaticCompletionReason = "当前已加工批次自动存放与完成";
        } catch (Exception | LinkageError error) { block("自动完成未授权：" + error.getMessage()); }
    }
    /** 许可只保存真实当前树捕获的纯数据；跨批沿原路线推进，重启不继承。 */
    public void enableAutomaticWorkbench(String recipeKey, String output, long target, long outputPerRun,
            Map<String, Long> selectedInputs, List<String> grid, TaskConfiguration.Endpoint station) {
        checkThread();
        try {
            TaskSession session=registry.active();
            if(session==null||session.plan.steps.size()!=1){throw new IllegalStateException("单步骤许可不能授权多节点路线");}
            enableAutomaticWorkbenches(Collections.singletonList(new WorkbenchPermit(session.plan.steps.get(0).node.id,
                    recipeKey,output,target,outputPerRun,selectedInputs,grid,station)));
        } catch (Exception | LinkageError error) { block("自动工作台未授权：" + error.getMessage()); }
    }
    /** 整条冻结路线一次显式授权；每个节点独立布局，只有持久完成后的新扫描才进入下一步。 */
    public void enableAutomaticWorkbenches(List<WorkbenchPermit> permits) {
        checkThread();
        try {
            stopAutomatic("重新核对完整工作台授权");
            TaskSession session=registry.active();
            if(session==null||permits==null||permits.size()!=session.plan.steps.size()){
                throw new IllegalStateException("须完整认证全部冻结工作台步骤，不能截断路线");
            }
            Map<Integer,WorkbenchPermit> selected=new LinkedHashMap<Integer,WorkbenchPermit>();
            for(WorkbenchPermit permit:permits){
                if(permit==null||selected.put(permit.nodeId,permit)!=null){throw new IllegalStateException("工作台许可节点缺失或重复");}
            }
            for(ExecutionPlan.Step step:session.plan.steps){validatePermit(step.node,selected.get(step.node.id));}
            automaticPermits=Collections.unmodifiableMap(selected);
            automaticBindingRevision = configuration.bindingRevision;
            requireAutomaticWorkbench(); verifyBackpack();
            automaticWorkbench = true; automaticCompletionReason = "当前冻结工作台路线自动取料、加工、存放与完成";
        } catch (Exception | LinkageError error) { block("自动工作台未授权：" + error.getMessage()); }
    }
    private void requireAutomaticWorkbench() throws Exception {
        TaskSession session = registry.active();
        if (phase != Phase.READY || writing != null || intent != null || workbenchIntent != null || confirmedWritePending
                || session == null || session.batch() == null
                || mode != ExecutionPlan.Mode.ONE_RECIPE || session.batch().runs != 1 || !session.batch().returns.isEmpty()
                || configuration.bindingRevision != automaticBindingRevision) {
            throw new IllegalStateException("完整自动链仅支持已扫描的当前单份无返还工作台步骤");
        }
        ExecutionPlan.Node node = session.plan.steps.get(session.stepIndex()).node;
        validatePermit(node,automaticPermits.get(node.id));
        List<TaskSession.Record> records = session.records();
        for (int i = session.activeBatchFirstRecord(); i < records.size(); i++) {
            TaskSession.Kind kind = records.get(i).action.kind;
            if (kind != TaskSession.Kind.TAKE && kind != TaskSession.Kind.CRAFT && kind != TaskSession.Kind.DEPOSIT) {
                throw new IllegalStateException("当前批包含未适配的加工动作");
            }
        }
        automaticTargets();
    }
    private void validatePermit(ExecutionPlan.Node node,WorkbenchPermit permit) {
        if (permit==null||permit.nodeId!=node.id||!node.returnsPerRun.isEmpty()
                ||!node.recipeKey.equals(permit.recipeKey)||!node.output.equals(permit.output)||node.target!=permit.target
                ||node.outputPerRun!=permit.outputPerRun||!node.inputsPerRun.equals(permit.inputs)
                ||!contains(configuration.bindingsFor(node.id,TaskConfiguration.Role.INPUT),permit.station)
                ||!contains(configuration.bindingsFor(node.id,TaskConfiguration.Role.OUTPUT),permit.station)
                ||permit.station.location!=TaskConfiguration.Location.BLOCK||!"minecraft-workbench".equals(permit.station.adapter)
                ||permit.station.adapterVersion!=1||permit.station.slot!=0||permit.station.side!=-1) {
            throw new IllegalStateException("当前树候选、冻结路线或工作台绑定不符");
        }
        Map<String, Long> gridInputs = new LinkedHashMap<String, Long>();
        for (String material : permit.grid) {
            if (material != null) { gridInputs.put(material, amount(gridInputs, material) + 1); }
        }
        if (!gridInputs.equals(node.inputsPerRun)) { throw new IllegalStateException("实际候选摆格与冻结投入不符"); }
    }
    private void automaticWorkbenchTick() throws Exception {
        requireAutomaticWorkbench(); verifyBackpack();
        TaskSession session = registry.active();
        if (session.collected() == session.batch().outputCount) {
            automaticGeneration = session.generation(); automaticBatchFirstRecord = session.activeBatchFirstRecord();
            automaticTick(); return;
        }
        Map<String, Long> remaining = new LinkedHashMap<String, Long>(session.inputRequirements(session.batch()));
        List<TaskSession.Record> records = session.records();
        for (int i = session.activeBatchFirstRecord(); i < records.size(); i++) {
            TaskSession.Pending action = records.get(i).action;
            if (action.kind == TaskSession.Kind.TAKE) { subtract(remaining, action.item, action.count); }
        }
        int node = session.plan.steps.get(session.stepIndex()).node.id;
        for (Map.Entry<String, Long> entry : remaining.entrySet()) {
            if (entry.getValue() == 0) { continue; }
            TaskConfiguration.Endpoint target = firstDestination(entry.getKey()); Slot to = slots.get(target.physicalSlotId());
            for (TaskConfiguration.Endpoint source : configuration.physicalBindingsFor(node,TaskConfiguration.Role.SOURCE)) {
                Slot from = slots.get(source.physicalSlotId());
                if (!entry.getKey().equals(from.item) || from.count == 0) { continue; }
                long count = Math.min(entry.getValue(), Math.min(from.count,
                        Math.min(to.slotLimit, from.stackLimit) - to.count));
                if (count > 0) { transfer(TaskSession.Kind.TAKE, entry.getKey(), count, source, target); return; }
            }
            throw new IllegalStateException("剩余取料没有合法完整扫描来源");
        }
        WorkbenchPermit permit=automaticPermits.get(node);
        craft(permit.recipeKey,permit.output,permit.target,permit.outputPerRun,permit.inputs,permit.grid,permit.station);
    }
    private Map<String, Slot> requireAutomaticBatch() {
        TaskSession session = registry.active();
        if (phase != Phase.READY || writing != null || intent != null || workbenchIntent != null || confirmedWritePending
                || session == null || session.batch() == null || session.batch().runs != 1 || !session.batch().returns.isEmpty()
                || session.state() != TaskSession.State.WAITING_PROCESS || session.collected() != session.batch().outputCount) {
            throw new IllegalStateException("仅支持扫描及持久确认完成的单份无返还加工批次：" + reason);
        }
        int crafts = 0;
        List<TaskSession.Record> records = session.records();
        for (int i = session.activeBatchFirstRecord(); i < records.size(); i++) {
            TaskSession.Kind kind = records.get(i).action.kind;
            if (kind == TaskSession.Kind.CRAFT) { crafts++; }
            else if (kind != TaskSession.Kind.TAKE && kind != TaskSession.Kind.DEPOSIT) {
                throw new IllegalStateException("当前批含未适配的加工或返还动作");
            }
        }
        if (crafts != 1) { throw new IllegalStateException("当前批缺少唯一已确认的原生加工事实"); }
        // 即使已登记全部DEPOSIT，也必须确认其配置属于本自动适配支持的外部存放范围。
        return automaticTargets();
    }
    private Map<String, Slot> automaticTargets() {
        TaskSession session = registry.active();
        int node = session.plan.steps.get(session.stepIndex()).node.id;
        Map<String, Slot> targets = new LinkedHashMap<String, Slot>();
        List<TaskConfiguration.Endpoint> bag = backpack();
        for (TaskConfiguration.Endpoint endpoint : configuration.bindingsFor(node, TaskConfiguration.Role.DEPOSIT)) {
            if (endpoint.location != TaskConfiguration.Location.BLOCK || !"minecraft-chest".equals(endpoint.adapter)
                    || endpoint.adapterVersion != 1 || endpoint.side != -1 || endpoint.slot >= 27
                    || endpoint.dimension != bag.get(0).dimension) {
                throw new IllegalStateException("自动存放只支持同维度已配置的普通单箱槽");
            }
            targets.put(endpoint.physicalSlotId(), slots.get(endpoint.physicalSlotId()));
        }
        return targets;
    }
    private void automaticTick() throws Exception {
        Map<String, Slot> targets = requireAutomaticBatch();
        TaskSession session = registry.active();
        if (session.generation() != automaticGeneration || session.activeBatchFirstRecord() != automaticBatchFirstRecord) {
            throw new IllegalStateException("自动完成授权的批次或代次已改变");
        }
        verifyBackpack();
        Map<String, Long> remaining = session.remainingDeposits();
        if (remaining.isEmpty()) { finishBatch(); return; }
        TaskConfiguration.Endpoint firstSource = null, firstTarget = null;
        String firstItem = null; long firstCount = 0;
        // 先模拟全部剩余存放，再仅派发第一笔；不能因后续目标容量不足留下部分自动存放。
        for (Map.Entry<String, Long> entry : remaining.entrySet()) {
            long needed = entry.getValue();
            for (TaskConfiguration.Endpoint source : backpack()) {
                Slot from = slots.get(source.physicalSlotId());
                if (!entry.getKey().equals(from.item)) { continue; }
                int available = from.count - privateCount(source);
                for (int pass = 0; pass < 2 && available > 0 && needed > 0; pass++) {
                    for (Map.Entry<String, Slot> target : targets.entrySet()) {
                        Slot to = target.getValue();
                        if (!(pass == 0 ? entry.getKey().equals(to.item) : to.item == null)) { continue; }
                        int room = Math.min(to.slotLimit, Math.min(from.stackLimit, to.stackLimit)) - to.count;
                        int moved = (int)Math.min(needed, Math.min(available, room));
                        if (moved <= 0) { continue; }
                        if (firstSource == null) { firstSource = source; firstTarget = to.endpoint; firstItem = entry.getKey(); firstCount = moved; }
                        target.setValue(new Slot(to.endpoint, entry.getKey(), to.count + moved, to.slotLimit, from.stackLimit));
                        needed -= moved; available -= moved;
                        if (needed == 0 || available == 0) { break; }
                    }
                }
                if (needed == 0) { break; }
            }
            if (needed != 0) { throw new IllegalStateException("全部产物缺少非私人来源或合法存放容量，未派发部分动作"); }
        }
        if (firstSource == null) { throw new IllegalStateException("自动存放没有可证明的动作"); }
        transfer(TaskSession.Kind.DEPOSIT, firstItem, firstCount, firstSource, firstTarget);
    }
    private void stopAutomatic(String message) {
        backpackFeedNeeds=null;backpackFeedEndpoint=null;backpackFeedSelection=null;
        scanReadRetries=0;
        fluidPrepareReadRetries=0;fluidPrepareRetrySequence=-1;
        automaticCompletion = false; automaticWorkbench = false;automaticLogistics=false; automaticPermits=Collections.emptyMap(); automaticCompletionReason = message;
        automaticCarrierSearchIndex=0;automaticCarrierSearchKey=null;automaticCarrierSlot=-1;automaticCarrierAmount=0;automaticCarrierFluid=null;
        automaticFluidSourceIndex=0;automaticFluidSourceKey=null;automaticFluidShortage=null;
    }
    /** 全部产物及返还已真实存放后，先持久完成事实，再允许新批次预检。 */
    public void finishBatch() {
        checkThread();
        if (phase != Phase.READY || writing != null || intent != null || workbenchIntent != null || pendingFluid != null || confirmedWritePending) {
            throw new IllegalStateException("批次完成前必须等扫描及全部持久确认");
        }
        try {
            verifyBackpack();
            if(registry.active().inventoryLogistics()) {
                TaskSession session=registry.active();long runs=session.batch().runs;session.finishBatch();
                completedAfterWrite=progressAdd(completedBatches,runs);resultAwaitingWrite="物流本批已完成 "+runs+" 份";
                finishing=true;phase=Phase.WRITE_CONFIRMED;submitWrite();return;
            }
            finishing = true; finishingGeneration = registry.active().generation();
            finishingBatch = registry.active().activeBatchFirstRecord();
            // 当前所有持久库存都能就近新读、且本批只有认证工作台事实时，完成记录无需再访问无持久库存的工作台。
            if (canFinishLocally()) {
                if (!verifyAtActionStation()) {
                    approachingAction = this::finishBatch; approachingGeneration = finishingGeneration;
                    phase = Phase.APPROACHING; reason = "等待返回原站点核对本批完成条件"; return;
                }
                commitBatchFinish(); return;
            }
            startScan();
        } catch (Exception | LinkageError error) { block("批次尚未持久完成：" + error.getMessage()); }
    }
    public void pause() {
        checkThread();
        furnaceFlushRequested=true;
        initialShortageEligible = false;
        approachingAction = null; finishing = false;
        freshBatchSettlement=false;
        actionScope = null;
        scanInventorySnapshot.clear();scanInventoryCaptured=false;
        currentAction = "已暂停";
        ports.cancelMovement(); stopAutomatic("已暂停自动完成"); TaskSession session = registry.active();
        if (session != null && session.state() != TaskSession.State.PAUSED && session.state() != TaskSession.State.COMPLETED) { session.pause(); }
        phase = Phase.PAUSED; reason = "已暂停；未闭合动作保留核对";
    }
    /** 同一玩家/世界的短暂上下文故障只撤销执行权；不丢弃尚待文件确认的原事实。 */
    public void suspendForContextRecovery(){
        checkThread();
        if(!contextRecoverySuspended){contextRecoveryWritePhase=writing!=null&&(stockDecisionWrite||confirmedWritePending)?Phase.WRITE_CONFIRMED:phase;contextRecoverySuspended=true;}
        stopAutomatic("上下文暂不可用；任务保持暂停");approachingAction=null;actionScope=null;finishing=false;
        scanningWork=null;scanningInventory=null;scanInventorySnapshot.clear();scanInventoryCaptured=false;
        initialShortageEligible=false;recheckingStock=false;completedStockRecheck=false;
        TaskSession active=registry.active();if(active!=null&&active.state()!=TaskSession.State.PAUSED&&active.state()!=TaskSession.State.COMPLETED){active.pause();}
        phase=Phase.PAUSED;currentAction="已暂停";currentTarget="";reason="上下文暂不可用；等待恢复后再次点击开始";
        ports.cancelMovement();
    }
    /** 只收已有Future；true仅准许Host恢复配置入口，不授予扫描、移动或库存动作许可。 */
    public boolean serviceContextRecovery(){
        checkThread();if(!contextRecoverySuspended){return true;}
        try{
            if(writing!=null){
                if(!writing.isDone()){
                    return false;
                }
                writing.get();writing=null;acknowledgeFurnacePrefix(writingFurnaceFrames,writingFurnaceGap);
                if(contextRecoveryWritePhase==Phase.WRITE_CONFIRMED&&pendingFluidResult==null&&registry.active()!=null&&registry.active().pending()==null){
                    if(resultAwaitingWrite!=null){lastConfirmedResult=resultAwaitingWrite;resultAwaitingWrite=null;}
                    if(!stockDecisionWrite){completedBatches=completedAfterWrite;}
                    stockDecisionWrite=false;confirmedWritePending=false;intent=null;workbenchIntent=null;
                }
            }
            if(machineWriting!=null){
                if(!machineWriting.isDone()){
                    return false;
                }
                machineWriting.get();machineWriting=null;acknowledgeFurnacePrefix(machineSubmittedFrames,machineSubmittedGap);
            }
        }catch(Exception|LinkageError failure){
            unresolvedRecovery=true;machineStorageFailed|=furnaceRecorder!=null;contextRecoverySuspended=false;
            reason="上下文已恢复；任务写入失败，原动作待核对，不自动重试："+failure.getClass().getSimpleName();
            return true;
        }
        TaskSession active=registry.active();
        unresolvedRecovery|=intent!=null||workbenchIntent!=null||pendingFluid!=null||pendingFluidResult!=null||active!=null&&active.pending()!=null;
        contextRecoverySuspended=false;contextRecoveryWritePhase=null;phase=Phase.PAUSED;currentAction="已暂停";
        reason=unresolvedRecovery?"上下文已恢复；原在途动作待核对，任务保持暂停且不重发":"上下文已恢复；任务保持暂停，请再次点击开始";
        return true;
    }
    /** 替换上下文前证明全部事实已在原WAL；暂停代次/状态不授予也不删除执行事实。 */
    public boolean contextDurableForReplacement(TaskRuntimeStore.Envelope durable){
        checkThread();
        if(contextRecoverySuspended||writing!=null||machineWriting!=null||confirmedWritePending||stockDecisionWrite||machineStorageFailed
                ||automaticCompletion||automaticWorkbench||automaticLogistics||phase!=Phase.PAUSED){return false;}
        TaskSession active=registry.active();if(active==null){return durable==null;}
        if(durable==null){return false;}
        try{
            Map<String,Object> memory=new LinkedHashMap<String,Object>(envelope(furnaceSnapshot()).toData());
            Map<String,Object> stored=new LinkedHashMap<String,Object>(durable.toData());
            Map<String,Object> memorySession=new LinkedHashMap<String,Object>(TaskConfiguration.map(memory.get("session")));
            Map<String,Object> storedSession=new LinkedHashMap<String,Object>(TaskConfiguration.map(stored.get("session")));
            memorySession.remove("generation");memorySession.remove("state");storedSession.remove("generation");storedSession.remove("state");
            memory.put("session",memorySession);stored.put("session",storedSession);
            return memory.equals(stored);
        }catch(RuntimeException|LinkageError invalid){return false;}
    }
    public void worldChanged(String worldKey) {
        machineObservationGap("世界或玩家生命周期已结束，后续自然状态待确认");
        checkThread(); ports.cancelMovement(); registry.worldChanged(worldKey);
        scanInventorySnapshot.clear();scanInventoryCaptured=false;
        initialShortageEligible = false;
        if (registry.active() != null && !registry.active().worldKey.equals(worldKey)) { currentAction = "已暂停"; currentTarget = ""; actionScope = null; approachingAction = null; finishing = false; stopAutomatic("世界已改变"); phase = Phase.PAUSED; reason = "世界已改变"; }
    }
    /** 当前批尚无动作、无任务货物的边界可归档重规划；已投批次必须按原账本等待。 */
    public boolean stockDecisionPending(){
        checkThread();TaskSession active=registry.active();
        return stockDecisionWrite&&writing!=null&&phase==Phase.WRITE_CONFIRMED&&active!=null&&active.stockPlan()!=null
                &&active.pending()==null&&intent==null&&workbenchIntent==null&&pendingFluid==null&&pendingFluidResult==null&&!unresolvedRecovery;
    }
    public boolean canReplanAtBoundary(){
        checkThread();TaskSession active=registry.active();
        if(contextRecoverySuspended||active==null||!active.plan.scoped()||!active.inventoryLogistics()||writing!=null||machineWriting!=null||intent!=null||workbenchIntent!=null
                ||pendingFluid!=null||pendingFluidResult!=null||confirmedWritePending||unresolvedRecovery||active.pending()!=null
                ||!active.ownedCarriers().isEmpty()||!active.sourcedFluidCarriers().isEmpty()||!active.productCarriers().isEmpty()||furnaceRecorder!=null||restoredFurnaceFacts!=null
                ||phase==Phase.SCANNING||phase==Phase.APPROACHING||stockDecisionWrite||finishing){return false;}
        // 首次扫描还没有库存决定或背包基线，应重新扫描，不能先构造可归档的运行存档。
        return (!stockAware||active.stockPlan()!=null)&&active.canReplanBatch()
                &&active.remainingDeposits().isEmpty()&&active.remainingReturns().isEmpty();
    }
    public TaskRuntimeStore.Envelope archivedBoundaryEnvelope(){
        if(!canReplanAtBoundary()){throw new IllegalStateException("当前批已有投入、货物或未确认动作，不能重新规划或重投");}
        return boundaryArchive==null?envelope(null):boundaryArchive;
    }
    public TaskRuntime freshAfterArchivedBoundary(){archivedBoundaryEnvelope();return new TaskRuntime(ports);}
    /** 仅安全完成、全部文件已确认的任务可供Host归档；不清除原运行器。 */
    public TaskRuntimeStore.Envelope completedEnvelope(){
        checkThread();TaskSession active=registry.active();
        if(active==null||active.state()!=TaskSession.State.COMPLETED||phase!=Phase.COMPLETED
                ||writing!=null||intent!=null||workbenchIntent!=null||pendingFluid!=null||pendingFluidResult!=null
                ||confirmedWritePending||unresolvedRecovery||active.pending()!=null||!active.ownedCarriers().isEmpty()
                ||furnaceRecorder!=null||restoredFurnaceFacts!=null){throw new IllegalStateException("原任务尚未安全完成并持久确认，不能归档或另开一轮");}
        return envelope(null);
    }
    /** Host必须先持久归档completedEnvelope，再替换为此新运行器；原对象及记录保持完整。 */
    public TaskRuntime freshAfterArchivedCompletion(){completedEnvelope();return new TaskRuntime(ports);}
    /** 已完成任务可以处于暂停外层；归档资格以完整完成事实和全部文件屏障为准。 */
    public TaskRuntimeStore.Envelope completedArchiveEnvelope(){
        checkThread();TaskSession active=registry.active();
        if(active==null){throw new IllegalStateException("没有可归档的完成任务");}
        TaskRuntimeStore.Envelope result=boundaryArchive==null?envelope(null):boundaryArchive;
        if(active==null||!"COMPLETED".equals(result.session.get("state"))||active.pending()!=null
                ||writing!=null||machineWriting!=null||confirmedWritePending||unresolvedRecovery||contextRecoverySuspended
                ||intent!=null||workbenchIntent!=null||pendingFluid!=null||pendingFluidResult!=null
                ||!active.ownedCarriers().isEmpty()||!active.sourcedFluidCarriers().isEmpty()
                ||furnaceRecorder!=null||restoredFurnaceFacts!=null||phase!=Phase.COMPLETED&&phase!=Phase.PAUSED){
            throw new IllegalStateException("原任务未完成或仍有在途/文件屏障，不能建立新任务");
        }
        return result;
    }
    public void restoreCompletedForArchive(TaskRuntimeStore.Envelope saved,String worldKey,String runningEpisode,ExecutionPlan.Mode batchMode){
        if(saved==null||!"COMPLETED".equals(saved.session.get("state"))){throw new IllegalStateException("原持久任务尚未完成");}
        restore(saved,worldKey,runningEpisode,batchMode);
        boundaryArchive=saved;restoring=false;recheckingStock=false;phase=Phase.PAUSED;
        completedArchiveEnvelope();
    }
    public TaskRuntime freshAfterCompletedArchive(){completedArchiveEnvelope();return new TaskRuntime(ports);}
    /** 零动作的旧流体检查结果不构成投料事实；显式再次开始可先归档，再以现场重算。 */
    public boolean canRefreshUnstartedFluid(){
        checkThread();TaskSession active=registry.active();
        return active!=null&&active.backpackFluid()&&active.stepIndex()==0&&active.confirmedRuns()==0
                &&logisticsInitial.size()==36&&logisticsPrivate.size()==36
                &&active.state()!=TaskSession.State.COMPLETED&&active.state()!=TaskSession.State.NEEDS_CONFIRMATION
                &&active.records().isEmpty()&&active.pending()==null&&active.ownedCarriers().isEmpty()
                &&active.sourcedFluidCarriers().isEmpty()&&active.productCarriers().isEmpty()
                &&receipts.isEmpty()&&fluidReceipts.isEmpty()&&workbenchReceipts.isEmpty()
                &&intent==null&&workbenchIntent==null&&pendingFluid==null&&pendingFluidResult==null
                &&writing==null&&machineWriting==null&&!confirmedWritePending&&!unresolvedRecovery&&!contextRecoverySuspended
                &&!stockDecisionWrite&&!finishing&&furnaceRecorder==null&&restoredFurnaceFacts==null
                &&phase!=Phase.SCANNING&&phase!=Phase.APPROACHING;
    }
    /** 初扫只有进程内观察，尚未尝试保存任何任务事实时，可按新绑定重新建扫；不构造不完整存档。 */
    public boolean canRestartUnpersistedInitialScan(String worldKey){
        checkThread();TaskSession active=registry.active();
        return initialUnpersistedStart&&(stockAware||initialFluidGoalCheck)&&active!=null&&active.inventoryLogistics()&&active.worldKey.equals(worldKey)
                &&active.stockPlan()==null&&active.batch()==null&&active.stepIndex()==0&&active.confirmedRuns()==0
                &&active.state()!=TaskSession.State.COMPLETED&&active.state()!=TaskSession.State.NEEDS_CONFIRMATION
                &&active.records().isEmpty()&&active.pending()==null&&active.ownedCarriers().isEmpty()
                &&active.sourcedFluidCarriers().isEmpty()&&active.productCarriers().isEmpty()
                &&receipts.isEmpty()&&fluidReceipts.isEmpty()&&workbenchReceipts.isEmpty()
                &&intent==null&&workbenchIntent==null&&pendingFluid==null&&pendingFluidResult==null
                &&writing==null&&machineWriting==null&&!confirmedWritePending&&!unresolvedRecovery&&!contextRecoverySuspended
                &&!stockDecisionWrite&&!finishing&&boundaryArchive==null&&furnaceRecorder==null&&restoredFurnaceFacts==null
                &&(phase==Phase.BLOCKED||phase==Phase.PAUSED);
    }
    public TaskRuntime freshAfterUnpersistedInitialScan(String worldKey){
        if(!canRestartUnpersistedInitialScan(worldKey)){throw new IllegalStateException("原任务已有事实或尚未停止，不能替换初扫配置");}
        return new TaskRuntime(ports);
    }
    public static boolean unstartedFluidEnvelope(TaskRuntimeStore.Envelope saved,String worldKey){
        if(saved==null){return false;}TaskSession active=saved.restore(worldKey);
        return active.backpackFluid()&&active.stepIndex()==0&&active.confirmedRuns()==0
                &&!"COMPLETED".equals(saved.session.get("state"))&&active.state()!=TaskSession.State.NEEDS_CONFIRMATION
                &&active.records().isEmpty()&&active.pending()==null&&active.ownedCarriers().isEmpty()
                &&active.sourcedFluidCarriers().isEmpty()&&active.productCarriers().isEmpty()
                &&saved.receipts.isEmpty()&&saved.fluidReceipts.isEmpty()&&saved.workbenchReceipts.isEmpty()
                &&saved.pendingIntent==null&&saved.pendingWorkbench==null&&saved.pendingFluid==null&&saved.pendingFluidResult==null
                &&saved.furnaceFacts==null;
    }
    public TaskRuntimeStore.Envelope unstartedFluidArchiveEnvelope(){
        if(!canRefreshUnstartedFluid()){throw new IllegalStateException("流体任务已有动作或仍在检查，不能重新建立库存决定");}
        return boundaryArchive==null?envelope(null):boundaryArchive;
    }
    public void restoreUnstartedFluidForArchive(TaskRuntimeStore.Envelope saved,String worldKey,String runningEpisode,ExecutionPlan.Mode batchMode){
        if(!unstartedFluidEnvelope(saved,worldKey)){throw new IllegalStateException("原流体任务已有动作或在途记录，不能重开");}
        restore(saved,worldKey,runningEpisode,batchMode);
        boundaryArchive=saved;restoring=false;recheckingStock=false;phase=Phase.PAUSED;
        unstartedFluidArchiveEnvelope();
    }
    public TaskRuntime freshAfterUnstartedFluidArchive(){unstartedFluidArchiveEnvelope();return new TaskRuntime(ports);}

    /** 当前配置仍指向同一现场时，仅收齐本批已实际出现的产物，再以新任务重算。 */
    public void prepareFreshBatchSettlement(TaskConfiguration configured,List<MachineInputConfiguration> inputs,String worldKey){
        checkThread();TaskSession active=registry.active();
        if(active==null||!active.inventoryLogistics()||!active.backpackOutput()||active.batch()==null
                ||!active.sourcedFluidCarriers().isEmpty()||!active.ownedCarriers().isEmpty()
                ||!configuration.toData().equals(configured.toData())||inputs.size()!=active.machineInputs().size()){
            throw new IllegalStateException("当前配置、在途载体或批次无法安全核对");
        }
        for(MachineInputConfiguration input:inputs){
            MachineInputConfiguration old=active.machineInputs().get(input.node.id);
            if(old==null||!old.materials.equals(input.materials)||!old.manualQuantities.equals(input.manualQuantities)){
                throw new IllegalStateException("当前实配输入槽或单次投料量已变化");
            }
        }
        if(phase==Phase.SCANNING){
            prepareFreshConfiguredRecheck();
        }else{recheckConfiguredTask(worldKey);}
        explicitItemGoalRecheck=false;needsNewEpoch=false;freshBatchSettlement=true;replanAfterBatch=true;
    }
    /** 一键继续只重新扫描原任务，不清在途记录或重放未知动作。 */
    public void recheckConfiguredTask(String worldKey){
        checkThread();TaskSession active=registry.active();
        if(contextRecoverySuspended||boundaryArchive!=null||active==null||!active.worldKey.equals(worldKey)||writing!=null||intent!=null||workbenchIntent!=null||pendingFluid!=null
                ||pendingFluidResult!=null||unresolvedRecovery||confirmedWritePending||active.pending()!=null){
            throw new IllegalStateException("原任务存在未确认动作或文件屏障，不能重新开始；请核对原因");
        }
        // 该公开入口本身代表显式再次开始，不能只依赖Host预先设置重检标志。
        if(active.sourceGoalCollection()){prepareFreshConfiguredRecheck();}
        stopAutomatic("重新核对当前任务");
        recheckingStock=stockAware&&!active.stockFluidItems()&&active.stockPlan()!=null;
        if(active.state()==TaskSession.State.COMPLETED){completedStockRecheck=true;startScan();return;}
        replanAfterBatch=!active.backpackFluid()&&active.backpackOutput()&&!active.canReplanBatch();
        if(active.state()!=TaskSession.State.PAUSED){active.pause();}active.resume();startScan();
    }
    public void resume(String worldKey) {
        checkThread();
        if(contextRecoverySuspended){throw new IllegalStateException("上下文文件确认尚未完成，任务保持暂停");}
        if(boundaryArchive!=null){throw new IllegalStateException("原任务等待归档，不能绕过新一轮核对直接继续");}
        initialShortageEligible = false;
        if (writing != null || intent != null || workbenchIntent != null || pendingFluid != null
                || unresolvedRecovery || confirmedWritePending||furnaceRecorder!=null||restoredFurnaceFacts!=null) { block("文件动作、在途意图或恢复加工状态尚未核对"); return; }
        registry.resume(worldKey); startScan();
    }
    public void tick() {
        checkThread();
        if(contextRecoverySuspended){return;}
        if (sequence == Long.MAX_VALUE) { block("服务端序号耗尽"); return; }
        sequence++;
        try {
            if (phase == Phase.SCANNING) { scanTick(); }
            else if (phase == Phase.APPROACHING) {
                if (approachingAction == null || registry.active().generation() != approachingGeneration) {
                    throw new IllegalStateException("到站动作的代次已改变");
                }
                Runnable action = approachingAction; approachingAction = null; phase = Phase.READY; action.run();
            }
            else if (phase == Phase.WRITE_CHECKPOINT || phase == Phase.WRITE_PENDING || phase == Phase.WRITE_CONFIRMED) { writeTick(); }
            else if (phase == Phase.READY && automaticLogistics) { logisticsTick(); }
            else if (phase == Phase.READY && automaticWorkbench) { automaticWorkbenchTick(); }
            else if (phase == Phase.READY && automaticCompletion) { automaticTick(); }
        } catch (Exception | LinkageError error) { block("运行停止：" + error.getClass().getSimpleName() + ": " + error.getMessage()); }
    }
    /** 服务端真实END观察入口；独立于动作分派，不能拿Runtime.tick次数补造世界时间。 */
    public void observeMachine(long serverTick,long worldTick,long nanoTime){
        checkThread();if(contextRecoverySuspended){return;}observationServerTick=serverTick;observationWorldTick=worldTick;observationNanoTime=nanoTime;
        if(furnaceRecorder==null){return;}
        try{
            if(!furnaceRecorder.hasGap()){furnaceRecorder.observe(sampleFurnace(furnaceRecorder.feed()));}
            if(machineStorageFailed){return;}
            // 暂停或配置接管不派发动作；已提交的确认Future仍可确认其原始不可变前缀。
            if(writing!=null&&phase!=Phase.WRITE_PENDING&&phase!=Phase.WRITE_CONFIRMED&&writing.isDone()){
                try{writing.get();}catch(Exception error){machineStorageFailed=true;throw error;}
                writing=null;acknowledgeFurnacePrefix(writingFurnaceFrames,writingFurnaceGap);
            }
            serviceFurnaceWrite();
        }catch(Exception|LinkageError error){
            machineObservationGap("原生观察或事实落盘失败："+error.getClass().getSimpleName()+": "+error.getMessage());
            block("机器连续状态待确认；不补投、不收货");
        }
    }
    public void machineObservationGap(String reason){
        checkThread();if(furnaceRecorder!=null){furnaceRecorder.gap(Math.max(0,observationServerTick),reason);}
    }
    private FurnaceProcessFacts.Frame sampleFurnace(TransferReceipt feed)throws Exception {
        if(observationServerTick<0){throw new IllegalStateException("缺少真实服务端END时间戳");}
        TaskConfiguration.Endpoint target=feed.intent.target;
        TaskConfiguration.Endpoint station=TaskConfiguration.Endpoint.block(target.worldKey,target.dimension,target.x,target.y,target.z,"minecraft-furnace",1,0,-1);
        FurnaceProcessFacts.Frame frame=ports.sampleFurnace(station,observationServerTick,observationWorldTick,observationNanoTime);
        if(frame==null||frame.serverTick!=observationServerTick||frame.worldTick!=observationWorldTick||frame.nanoTime!=observationNanoTime
                ||!frame.station.toData().equals(station.toData())){throw new IllegalStateException("原生机器采样不是本次END或当前站点");}
        return frame;
    }
    private Map<String,Object> furnaceSummary(){
        FurnaceProcessFacts old=restoredFurnaceFacts;
        return TaskConfiguration.data("active",furnaceRecorder!=null,"frames",furnaceRecorder==null?old==null?0:old.frames.size():furnaceRecorder.size(),
                "persistedFrames",persistedFurnaceFrames,"gap",furnaceRecorder==null?old!=null:furnaceRecorder.hasGap(),
                "pendingWrite",machineWriting!=null,"productionVerified",false);
    }
    private FurnaceProcessFacts furnaceSnapshot(){return furnaceRecorder==null?restoredFurnaceFacts:furnaceRecorder.snapshot();}
    private TaskRuntimeStore.Envelope envelope(FurnaceProcessFacts facts){
        if(registry.active().inventoryLogistics()) {
            return new TaskRuntimeStore.Envelope(registry.active().checkpoint(),configuration,intent,receipts,workbenchIntent,
                    workbenchReceipts,null,logisticsInitial,logisticsPrivate,pendingFluid,fluidReceipts,pendingFluidResult,backpackRechecks);
        }
        return new TaskRuntimeStore.Envelope(registry.active().checkpoint(),configuration,intent,receipts,workbenchIntent,workbenchReceipts,facts);
    }
    private void acknowledgeFurnacePrefix(int frames,boolean gap){persistedFurnaceFrames=Math.max(persistedFurnaceFrames,frames);persistedFurnaceGap|=gap;}
    private void serviceFurnaceWrite()throws Exception {
        if(machineStorageFailed){return;}
        if(machineWriting!=null){
            if(!machineWriting.isDone()){
                return;
            }
            try{machineWriting.get();}catch(Exception error){machineStorageFailed=true;throw error;}
            machineWriting=null;acknowledgeFurnacePrefix(machineSubmittedFrames,machineSubmittedGap);
        }
        if(writing!=null){
            return;
        }
        boolean gap=furnaceRecorder.hasGap();int size=furnaceRecorder.size();
        // 最多每20个新END提交一次；缺口/暂停只补最后未持久前缀，不逐tick重写文件。
        if(size==persistedFurnaceFrames&&(!gap||persistedFurnaceGap)){return;}
        if(size-persistedFurnaceFrames<20&&!gap&&!furnaceFlushRequested){return;}
        FurnaceProcessFacts snapshot=furnaceSnapshot();machineSubmittedFrames=snapshot.frames.size();machineSubmittedGap=snapshot.hasGap();
        try{machineWriting=ports.write(envelope(snapshot));}
        catch(RuntimeException|LinkageError error){machineStorageFailed=true;throw error;}
        if(machineWriting==null){machineStorageFailed=true;throw new IllegalStateException("机器事实缺少文件结果令牌");}
        machineWriteStarted=System.nanoTime();furnaceFlushRequested=false;
    }
    /** 通用受控动作入口；配置角色、会话剩余量和双端现场全部由协调器校验。 */
    public void transfer(TaskSession.Kind kind, String item, long count, TaskConfiguration.Endpoint source, TaskConfiguration.Endpoint target) {
        checkThread();
        if (phase != Phase.READY || writing != null || intent != null||machineWriting!=null||furnaceRecorder!=null||restoredFurnaceFacts!=null) { throw new IllegalStateException("尚未完成扫描、持久确认或机器转换核对"); }
        if (kind == TaskSession.Kind.CRAFT || kind == TaskSession.Kind.RETURN ||kind == TaskSession.Kind.COLLECT&&!registry.active().inventoryLogistics()) {
            block("尚未适配真实加工确认，不能将箱内物品登记为产物或返还"); return;
        }
        TaskSession session = registry.active();
        if(source.location==TaskConfiguration.Location.PLAYER&&session.sourcedFluidCarriers().containsKey(source.slot)
                ||target.location==TaskConfiguration.Location.PLAYER&&session.sourcedFluidCarriers().containsKey(target.slot)){
            throw new IllegalArgumentException("普通搬运不能占用已取流体材料槽");
        }
        if(source.location==TaskConfiguration.Location.PLAYER&&session.productCarriers().containsKey(source.slot)
                ||target.location==TaskConfiguration.Location.PLAYER&&session.productCarriers().containsKey(target.slot)){
            throw new IllegalArgumentException("普通搬运不能占用已确认流体产物槽");
        }
        if(kind==TaskSession.Kind.CARRIER_TAKE||kind==TaskSession.Kind.CARRIER_RETURN){
            throw new IllegalArgumentException("载体须通过独立借用或原位返还入口");
        }
        if(session.carrierLifecycle()&&(source.location==TaskConfiguration.Location.PLAYER&&session.ownedCarriers().containsKey(source.slot)
                ||target.location==TaskConfiguration.Location.PLAYER&&session.ownedCarriers().containsKey(target.slot))){
            throw new IllegalArgumentException("普通搬运不能占用或消耗任务载体槽");
        }
        requireRoles(kind, source, target);
        try {
            currentAction = actionName(kind); currentTarget = targetText(source.location == TaskConfiguration.Location.BLOCK ? source : target);
            if (!prepareAction(java.util.Arrays.asList(source, target), new Runnable() {
                @Override public void run() { transfer(kind, item, count, source, target); }
            })) { return; }
            verifyActionScope();
            // 文件等待期间也可能有人改库存；这里和真实执行适配器分别重读，预测量不能充当回执。
            Slot from = observe(source); Slot to = observe(target);
            if (!item.equals(from.item) || to.item != null && !item.equals(to.item)) { throw new IllegalStateException("双端物品身份改变"); }
            if(count>transferCapacity(from,to)-to.count){throw new IllegalStateException("转移超出当前目的库存或普通物品栈容量");}
            if (!decreases(kind) && !firstDestination(item).physicalSlotId().equals(target.physicalSlotId())) {
                throw new IllegalStateException("背包目标不符合整批容量模拟的合堆顺序");
            }
            int reserved = source.location == TaskConfiguration.Location.PLAYER ? privateCount(source) : 0;
            long before = decreases(kind) ? from.count : to.count;
            if (kind == TaskSession.Kind.FEED) {
                MachineInputConfiguration machine = session.machineInputs().get(session.plan.steps.get(session.stepIndex()).node.id);
                if (!session.backpackOutput() && machine != null && count != Math.multiplyExact(machine.actualQuantity(target.slot), session.inventoryLogistics()?session.deliveryRuns():session.batch().runs)) {
                    throw new IllegalStateException("当前原版炉须一次完整投放该槽实际批次量，不裁剪、补投或分段");
                }
            }
            // 构造验证先于会话begin，避免非法槽容量留下半个pending。
            TransferIntent checked = new TransferIntent(session.taskId, session.plan.snapshotId, session.generation(), "validation",
                    configuration.bindingRevision, episode, sequence, kind, item, count, source, target, from.count, to.count,
                    from.slotLimit, to.slotLimit, reserved, 0);
            if(session.inventoryLogistics()&&configuration.automaticAccess){checked=chooseAutomaticAccess(checked);}
            if(!session.inventoryLogistics()&&kind==TaskSession.Kind.FEED&&"minecraft-furnace".equals(target.adapter)){furnaceFeedRequest(checked);}
            TaskSession.Pending pending = kind == TaskSession.Kind.FEED && session.machineInputs().containsKey(session.plan.steps.get(session.stepIndex()).node.id)
                    ? session.beginFeed(target.slot, item, count, before) : session.begin(kind, item, count, before);
            intent = new TransferIntent(checked.taskId, checked.snapshotId, checked.generation, pending.actionId, checked.bindingRevision,
                    checked.episode, checked.serverSequence, kind, item, count, checked.source, checked.target, from.count, to.count,
                    checked.sourceLimit, checked.targetLimit, reserved, 0);
            phase = Phase.WRITE_PENDING; submitWrite();
        } catch (Exception | LinkageError error) { block("动作未授权或结果待核对：" + error.getMessage()); }
    }
    private TransferIntent chooseAutomaticAccess(TransferIntent original)throws Exception {
        TaskSession session=registry.active();int node=session.plan.steps.get(session.stepIndex()).node.id;
        TaskConfiguration.Role sourceRole=original.kind==TaskSession.Kind.TAKE||original.kind==TaskSession.Kind.SOURCE_COLLECT?TaskConfiguration.Role.SOURCE:
                original.kind==TaskSession.Kind.COLLECT?TaskConfiguration.Role.OUTPUT:TaskConfiguration.Role.BACKPACK;
        TaskConfiguration.Role targetRole=original.kind==TaskSession.Kind.FEED?TaskConfiguration.Role.INPUT:
                original.kind==TaskSession.Kind.DEPOSIT?TaskConfiguration.Role.DEPOSIT:TaskConfiguration.Role.BACKPACK;
        List<TaskConfiguration.Endpoint> sources=accessCandidates(node,sourceRole,original.source),targets=accessCandidates(node,targetRole,original.target);
        List<WorkbenchTransaction.Stack> before=logisticsBackpack();List<Integer> reserved=logisticsReservations();
        Slot expectedSource=slots.get(original.source.physicalSlotId()),expectedTarget=slots.get(original.target.physicalSlotId());
        int accessChecks=0;
        for(TaskConfiguration.Endpoint source:sources){for(TaskConfiguration.Endpoint target:targets){
            if(++accessChecks>36){throw new IllegalStateException("本次自动选面超过36个候选组合");}
            TransferIntent candidate=new TransferIntent(original.taskId,original.snapshotId,original.generation,"automatic-access",
                    original.bindingRevision,original.episode,original.serverSequence,original.kind,original.item,original.count,source,target,
                    original.sourceBefore,original.targetBefore,original.sourceLimit,original.targetLimit,original.sourceReserved,original.targetReserved);
            boolean allowed=ports.transferAllowed(candidate,configuration,before,reserved,episode);
            verifyActionScope();
            if(!same(expectedSource,slots.get(source.physicalSlotId()))||!same(expectedTarget,slots.get(target.physicalSlotId()))){
                throw new IllegalStateException("候选许可检查期间双端库存改变；未建立动作");
            }
            if(allowed){return candidate;}
        }}
        throw new IllegalStateException("当前配置物理槽没有允许本次取放的访问面；未建立动作");
    }
    private List<TaskConfiguration.Endpoint> accessCandidates(int node,TaskConfiguration.Role role,TaskConfiguration.Endpoint preferred){
        List<TaskConfiguration.Endpoint> candidates=new ArrayList<TaskConfiguration.Endpoint>();candidates.add(preferred);
        for(TaskConfiguration.Endpoint endpoint:configuration.bindingsFor(node,role)){
            if(endpoint.sameInventorySlot(preferred)&&!endpoint.toData().equals(preferred.toData())){candidates.add(endpoint);}
        }
        if(candidates.size()>6){throw new IllegalStateException("同一角色物理槽候选面超过6面预算");}
        return candidates;
    }
    /** 所选树的摆格证明由客户端捕获，背包源槽及私人预留只能由唯一协调器选择。 */
    public void craft(String recipeKey, String output, long target, long outputPerRun,
            Map<String,Long> selectedInputs, List<String> grid, TaskConfiguration.Endpoint station) {
        checkThread();
        if (phase != Phase.READY || writing != null || intent != null || workbenchIntent != null) { throw new IllegalStateException("加工前必须完成完整扫描和持久确认："+phase+" "+reason); }
        try {
            currentAction = "工作台合成"; currentTarget = targetText(station);
            TaskSession session=registry.active(); ExecutionPlan.Node node=session.plan.steps.get(session.stepIndex()).node;
            if (!node.recipeKey.equals(recipeKey) || !node.output.equals(output) || node.target!=target
                    || node.outputPerRun!=outputPerRun || !node.inputsPerRun.equals(selectedInputs)
                    || !node.returnsPerRun.isEmpty() || session.batch().runs!=1 || grid==null || grid.size()!=9
                    || !contains(configuration.bindingsFor(node.id,TaskConfiguration.Role.INPUT),station)
                    || !contains(configuration.bindingsFor(node.id,TaskConfiguration.Role.OUTPUT),station)) {
                throw new IllegalArgumentException("所选树、单份工作台或冻结站点不符");
            }
            final Map<String,Long> frozenInputs = Collections.unmodifiableMap(new LinkedHashMap<String,Long>(selectedInputs));
            final List<String> frozenGrid = Collections.unmodifiableList(new ArrayList<String>(grid));
            if (!prepareAction(Collections.singletonList(station), new Runnable() {
                @Override public void run() { craft(recipeKey, output, target, outputPerRun, frozenInputs, frozenGrid, station); }
            })) { return; }
            ports.validateWorkbench(station); verifyActionScope();
            List<WorkbenchTransaction.Stack> before=new ArrayList<WorkbenchTransaction.Stack>();
            List<Integer> reserved=new ArrayList<Integer>(); List<Integer> sources=new ArrayList<Integer>();
            Slot[] ordered=new Slot[36]; int[] available=new int[36];
            for(TaskConfiguration.Endpoint endpoint:backpack()) { ordered[endpoint.slot]=slots.get(endpoint.physicalSlotId()); }
            long baseline=0;
            for(int i=0;i<36;i++) {
                Slot slot=ordered[i]; int privateCount=privateCount(slot.endpoint);
                before.add(new WorkbenchTransaction.Stack(slot.item,slot.count,slot.stackLimit,slot.slotLimit));
                reserved.add(privateCount);available[i]=slot.count-privateCount;
                if(output.equals(slot.item)){baseline+=slot.count;}
            }
            if (session.backpackOutput()) {
                WorkbenchPermit permit = automaticPermits.get(node.id);
                sources = WorkbenchTransaction.selectGrid(grid,permit==null?null:permit.candidates,before,workbenchReservations(node.id));
            } else for(String material:grid) {
                int source=-1;
                if(material!=null){for(int i=0;i<36;i++){if(available[i]>0 && material.equals(ordered[i].item)){source=i;available[i]--;break;}}
                    if(source<0){throw new IllegalStateException("已取的非私人材料不足以摆完整配方");}}
                sources.add(source);
            }
            WorkbenchTransaction.Intent checked=new WorkbenchTransaction.Intent(session.taskId,session.plan.snapshotId,session.generation(),
                    "validation",configuration.bindingRevision,episode,sequence,session.stepIndex(),station,recipeKey,sources,before,reserved,output,outputPerRun,session.backpackOutput()?grid:null,Collections.emptyList());
            if(!checked.nominalInputs().equals(node.inputsPerRun)){throw new IllegalStateException("实际摆格与树选定材料向量不符");}
            List<WorkbenchTransaction.Stack> returns = session.backpackOutput()?ports.preflightWorkbench(checked):Collections.emptyList();
            TaskSession.Pending pending=session.begin(TaskSession.Kind.CRAFT,output,outputPerRun,baseline-amount(checked.inputs(),output));
            workbenchIntent=new WorkbenchTransaction.Intent(session.taskId,session.plan.snapshotId,session.generation(),pending.actionId,
                    configuration.bindingRevision,episode,sequence,session.stepIndex(),station,recipeKey,sources,before,reserved,output,outputPerRun,
                    session.backpackOutput()?grid:null,returns);
            phase=Phase.WRITE_PENDING;submitWrite();
        } catch(Exception | LinkageError error){block("加工未授权或结果待核对："+error.getMessage());}
    }
    private void writeTick() throws Exception {
        if (writing == null) { throw new IllegalStateException("缺少文件结果"); }
        // 先消费已经完成的原Future；暂停调度导致迟消费不等于文件未写成。
        if (!writing.isDone()) {
            return;
        }
        Future<Void> completed = writing;
        completed.get(); writing = null;
        acknowledgeFurnacePrefix(writingFurnaceFrames,writingFurnaceGap);
        TaskSession session = registry.active();
        if(freshGoalPauseWrite){
            freshGoalPauseWrite=false;confirmedWritePending=false;phase=Phase.PAUSED;currentAction="目标已满足";
            reason="目标已满足；原批已投记录保留，不再投入，待当前产物处理后再开始";lastConfirmedResult=reason;return;
        }
        if(stockDecisionWrite){
            stockDecisionWrite=false;confirmedWritePending=false;
            if(resultAwaitingWrite!=null){lastConfirmedResult=resultAwaitingWrite;resultAwaitingWrite=null;}
            if(session.state()==TaskSession.State.COMPLETED){phase=Phase.COMPLETED;currentAction="目标已满足";reason="目标已满足";stopAutomatic("目标已满足");}
            else{phase=Phase.SCANNING;currentAction="核对配置缺口";reason="现货决定已保存，未派发搬运";}
            return;
        }
        if(phase==Phase.WRITE_CHECKPOINT) {
            if(!automaticLogistics||!session.carrierLifecycle()&&!session.backpackFluid()||session.batch()==null||session.pending()!=null
                    ||session.state()!=TaskSession.State.READY&&session.state()!=TaskSession.State.WAITING_PROCESS
                    ||intent!=null||workbenchIntent!=null||pendingFluid!=null||pendingFluidResult!=null) {
                block("任务检查点完成时执行许可或在途状态变化");return;
            }
            // 首次尚无actionScope；不进入动作确认分支，也不把文件保存记作库存结果。
            phase=Phase.READY;currentAction="等待执行";currentTarget="";
            reason="任务检查点已保存；等待物流调度";return;
        }
        if(pendingFluidResult!=null){
            block("流体联合结果未知，原在途记录已保留，不重发");return;
        }
        if (phase == Phase.WRITE_CONFIRMED) {
            if (resultAwaitingWrite != null) { lastConfirmedResult = resultAwaitingWrite; resultAwaitingWrite = null; }
            completedBatches = completedAfterWrite;
            intent = null; workbenchIntent = null; confirmedWritePending = false;
            if(furnaceRecorder!=null){block("机器自然状态已记录；转换与收货尚未认证，待确认且不补投");return;}
            if(finishing&&session.state()==TaskSession.State.COMPLETED&&explicitItemGoalRecheck&&session.sourceGoalCollection()){
                // 显式再次开始只在旧任务安全收尾后核原目标，不改旧投料额度或运行中的部分缺口。
                verifyBackpack();explicitItemGoalRecheck=false;finishing=false;
                needsNewEpoch=!backpackRootGoalsSatisfied(session);
                phase=Phase.COMPLETED;currentAction=needsNewEpoch?"原批已完成，目标仍有缺口":"目标已满足";
                reason=needsNewEpoch?"原批已确认收尾；当前背包仍缺目标，需要新一轮核对":"当前背包目标已满足";
                stopAutomatic(reason);return;
            }
            if (finishing && replanAfterBatch) {
                replanAfterBatch=false;freshBatchSettlement=false;finishing=false;needsNewEpoch=true;
                if (session.state()!=TaskSession.State.COMPLETED) { session.pause(); }
                phase=session.state()==TaskSession.State.COMPLETED?Phase.COMPLETED:Phase.PAUSED;
                currentAction="本批产物已收齐";reason="按当前库存重新核对剩余目标";stopAutomatic(reason);return;
            }
            if (session.state() == TaskSession.State.COMPLETED) { currentAction = "已完成"; stopAutomatic("任务确认已落盘"); phase = Phase.COMPLETED; reason = "任务确认已落盘"; }
            else if (finishing) {
                finishing = false;
                if (!shortageAfterFinish.isEmpty()) {
                    missingMaterials = shortageAfterFinish;
                    block("来源材料不足；本批已完成，停止下一批，不再重复巡回");
                } else if(session.inventoryLogistics()){startLogisticsScan(false);}
                else { startScan(); }
            }
            else { refreshConfirmed(); } return;
        }
        if(pendingFluid!=null){executePendingFluid(session,completed);return;}
        if(workbenchIntent!=null){
            if(workbenchIntent.generation!=session.generation() || !episode.equals(workbenchIntent.episode)){block("加工文件结果已过期");return;}
            if (!verifyPendingStation(completed)) { return; }
            ports.validateWorkbench(workbenchIntent.station);
            WorkbenchTransaction.Receipt receipt=ports.craft(workbenchIntent,episode,sequence);
            if(receipt==null || receipt.serverSequence!=sequence || !workbenchIntent.toData().equals(receipt.intent.toData())){throw new IllegalStateException("加工回执身份不符");}
            WorkbenchTransaction.Receipt.fromData(receipt.toData());
            long outputTotal=0;for(WorkbenchTransaction.Stack slot:receipt.after){if(workbenchIntent.output.equals(slot.item)){outputTotal+=slot.count;}}
            outputTotal -= receipt.returnedCount(workbenchIntent.output);
            if(!session.confirm(workbenchIntent.actionId,workbenchIntent.generation,outputTotal)){throw new IllegalStateException("会话拒绝真实加工事实");}
            for(TaskConfiguration.Endpoint endpoint:backpack()){
                WorkbenchTransaction.Stack actual=receipt.after.get(endpoint.slot);
                Slot updated = new Slot(endpoint,actual.item,actual.count,actual.slotLimit,actual.stackLimit);
                expectedSlots.put(endpoint.physicalSlotId(),updated); slots.put(endpoint.physicalSlotId(),updated);
            }
            resultAwaitingWrite = "已完成工作台合成 " + workbenchIntent.outputCount + " 件";
            workbenchReceipts.add(receipt);workbenchIntent=null;phase=Phase.WRITE_CONFIRMED;submitWrite();return;
        }
        if (intent == null || intent.generation != session.generation() || !episode.equals(intent.episode)) {
            block("文件结果已过期"); return;
        }
        if (!verifyPendingStation(completed)) { return; }
        if(session.inventoryLogistics()){verifyPendingEndpoints();}
        TransferReceipt receipt = session.inventoryLogistics()?ports.executeLogistics(intent,configuration,logisticsBackpack(),logisticsReservations(),episode,sequence)
                :intent.kind==TaskSession.Kind.FEED&&"minecraft-furnace".equals(intent.target.adapter)
                ? ports.feedFurnace(furnaceFeedRequest(intent),episode,sequence) : ports.execute(intent, episode, sequence);
        if (receipt == null || receipt.serverSequence != sequence || !intent.toData().equals(receipt.intent.toData())) {
            throw new IllegalStateException("回执不属于当前意图或调用序号");
        }
        // 重走严格构造验证，不能仅相信适配器传来的计数对象。
        TransferReceipt.fromData(receipt.toData());
        long after = decreases(intent.kind) ? receipt.sourceAfter : receipt.targetAfter;
        if (!session.confirm(intent.actionId, intent.generation, after)) { throw new IllegalStateException("会话拒绝双端回执"); }
        updateExpected(receipt);
        resultAwaitingWrite = "已" + actionName(intent.kind) + " " + intent.count + " 件";
        receipts.add(receipt); intent = null;
        if(!session.inventoryLogistics()&&receipt.intent.kind==TaskSession.Kind.FEED&&"minecraft-furnace".equals(receipt.intent.target.adapter)){
            try{furnaceRecorder=new FurnaceProcessFacts.Recorder(receipt,sampleFurnace(receipt));}
            catch(Exception|LinkageError error){furnaceRecorder=new FurnaceProcessFacts.Recorder(receipt,null);machineObservationGap("即时投料后首帧无法认证："+error.getClass().getSimpleName());}
        }
        phase = Phase.WRITE_CONFIRMED; submitWrite();
    }

    /** 从当前共享仓储借出独立载体；不把空容器添加到NEI材料向量。 */
    public void acquireFluidCarrier(TaskConfiguration.Endpoint source,int backpackSlot,String fluidIdentity,int amountMb) {
        checkThread();requireCarrierReady();TaskSession session=registry.active();
        try {
            int node=session.plan.steps.get(session.stepIndex()).node.id;
            TaskConfiguration.Endpoint target=carrierBackpack(backpackSlot);
            if(!contains(configuration.bindingsFor(node,TaskConfiguration.Role.SOURCE),source)
                    ||amountMb<1||amountMb>amount(session.fluidInputRequirements(session.batch()),fluidIdentity)){
                throw new IllegalArgumentException("载体须来自当前共享仓储并匹配冻结流体数量");
            }
            currentAction="取得流体载体";currentTarget=targetText(source);
            if(!prepareAction(java.util.Arrays.asList(source,target),()->acquireFluidCarrier(source,backpackSlot,fluidIdentity,amountMb))){return;}
            verifyActionScope();Slot from=slots.get(source.physicalSlotId()),to=slots.get(target.physicalSlotId());
            if(from==null||from.count<1||to.count!=0||privateCount(target)!=0){throw new IllegalStateException("载体来源不足或背包目标不是独立空槽");}
            WorkbenchTransaction.Stack carrier=ports.inspectFluidCarrier(source,fluidIdentity,amountMb,episode);
            if(carrier==null||carrier.count!=1||!java.util.Objects.equals(carrier.item,from.item)||carrier.stackLimit!=from.stackLimit){
                throw new IllegalStateException("正规空载体与当前仓储物品不符");
            }
            verifyActionScope();
            Map<String,Long> needed=carrierRemainingMaterials();
            if(!carrierMaterialSupply(source,needed)||!logisticsTakePreflight(needed)||!carrierCapacity(backpackSlot,carrier,needed)){return;}
            beginCarrierTransfer(TaskSession.Kind.CARRIER_TAKE,carrier.item,source,target);
        }catch(Exception|LinkageError error){block("取得载体未授权或待核对："+error.getMessage());}
    }
    /** 回到取得时的原物理槽及访问面；容量或权限不符就保留载体停止。 */
    public void returnFluidCarrier(int backpackSlot) {
        checkThread();requireCarrierReady();TaskSession session=registry.active();
        try {
            String empty=session.ownedCarriers().get(backpackSlot);
            if(empty==null||session.carrierFilled(backpackSlot)){throw new IllegalStateException("只返还本任务原始空载体，满载未卸不能返还");}
            TaskConfiguration.Endpoint source=carrierBackpack(backpackSlot),target=carrierOrigin(backpackSlot);
            currentAction="返还流体载体";currentTarget=targetText(target);
            if(!prepareAction(java.util.Arrays.asList(source,target),()->returnFluidCarrier(backpackSlot))){return;}
            verifyActionScope();Slot from=slots.get(source.physicalSlotId());
            if(from.count!=1||!empty.equals(from.item)||privateCount(source)!=0){throw new IllegalStateException("载体槽已改变，不移动或替换原物品");}
            beginCarrierTransfer(TaskSession.Kind.CARRIER_RETURN,empty,source,target);
        }catch(Exception|LinkageError error){block("返还载体未授权或待核对："+error.getMessage());}
    }
    private void requireCarrierReady() {
        TaskSession session=registry.active();
        if(phase!=Phase.READY||session==null||!session.carrierLifecycle()||session.batch()==null||writing!=null||intent!=null
                ||workbenchIntent!=null||pendingFluid!=null||pendingFluidResult!=null||unresolvedRecovery){
            throw new IllegalStateException("载体动作须完成当前真实扫描且没有未知或在途动作");
        }
    }
    private TaskConfiguration.Endpoint carrierBackpack(int slot) {
        for(TaskConfiguration.Endpoint endpoint:backpack()){if(endpoint.slot==slot){return endpoint;}}
        throw new IllegalArgumentException("缺少当前主背包载体槽");
    }
    private TaskConfiguration.Endpoint carrierOrigin(int slot) {
        TaskSession session=registry.active();String action=null;
        for(TaskSession.Record record:session.records().subList(session.activeBatchFirstRecord(),session.records().size())){
            if(record.action.inputSlot==slot){
                if(record.action.kind==TaskSession.Kind.CARRIER_TAKE){action=record.action.actionId;}
                else if(record.action.kind==TaskSession.Kind.CARRIER_RETURN){action=null;}
            }
        }
        for(TransferReceipt receipt:receipts){if(receipt.intent.actionId.equals(action)){return receipt.intent.source;}}
        throw new IllegalStateException("缺少本载体已确认的原始仓储端点");
    }
    private Map<String,Long> carrierRemainingMaterials() {
        TaskSession session=registry.active();Map<String,Long> needed=new LinkedHashMap<String,Long>(session.inputRequirements(session.batch()));
        for(TaskSession.Record record:session.records().subList(session.activeBatchFirstRecord(),session.records().size())){
            if(record.action.kind==TaskSession.Kind.TAKE){subtract(needed,record.action.item,record.action.count);}
        }
        return needed;
    }
    private boolean carrierMaterialSupply(TaskConfiguration.Endpoint borrowed,Map<String,Long> needed) {
        int node=registry.active().plan.steps.get(registry.active().stepIndex()).node.id;
        Map<String,Long> supply=new LinkedHashMap<String,Long>();java.util.Set<String> seen=new java.util.HashSet<String>();
        for(TaskConfiguration.Endpoint source:configuration.physicalBindingsFor(node,TaskConfiguration.Role.SOURCE)){
            if(!seen.add(source.physicalSlotId())){continue;}
            Slot value=slots.get(source.physicalSlotId());long available=value.count-(source.physicalSlotId().equals(borrowed.physicalSlotId())?1:0);
            if(value.item!=null&&available>0){supply.put(value.item,Math.addExact(amount(supply,value.item),available));}
        }
        Map<String,Long> missing=new LinkedHashMap<String,Long>();
        for(Map.Entry<String,Long> need:needed.entrySet()){
            long count=need.getValue()-amount(supply,need.getKey());if(count>0){missing.put(need.getKey(),count);}
        }
        if(!missing.isEmpty()){
            missingMaterials=Collections.unmodifiableMap(missing);block("预留借用载体后来源材料不足；未先取载体");return false;
        }
        return true;
    }
    private boolean carrierCapacity(int carrierSlot,WorkbenchTransaction.Stack carrier,Map<String,Long> needed) {
        // 载体固定独占一格；同时保守容纳全部待取料和目标产物，不借私人物品或预计卸料腾格。
        List<InventoryCapacity.Slot> bag=new ArrayList<InventoryCapacity.Slot>();
        for(WorkbenchTransaction.Stack value:logisticsBackpack()){
            bag.add(new InventoryCapacity.Slot(value.item==null?null:new InventoryCapacity.Item(value.item,value.stackLimit),value.count,value.slotLimit,0));
        }
        // 专槽在容量模型中封顶一件，普通同身份材料也不能借载体槽合堆。
        for(Integer held:registry.active().ownedCarriers().keySet()){
            InventoryCapacity.Slot current=bag.get(held);bag.set(held,new InventoryCapacity.Slot(current.item,current.count,current.count,current.count));
        }
        bag.set(carrierSlot,new InventoryCapacity.Slot(new InventoryCapacity.Item(carrier.item,carrier.stackLimit),1,1,1));
        List<InventoryCapacity.Operation> operations=new ArrayList<InventoryCapacity.Operation>();
        for(Map.Entry<String,Long> material:needed.entrySet()){if(material.getValue()>0){operations.add(InventoryCapacity.Operation.add(item(material.getKey()),material.getValue()));}}
        TaskSession session=registry.active();if(session.remainingOutput()>0){operations.add(InventoryCapacity.Operation.add(item(session.plan.steps.get(session.stepIndex()).node.output),session.remainingOutput()));}
        if(!InventoryCapacity.simulate(bag,operations).fits){block("载体、待取料及产物联合背包容量不足；未先取载体");return false;}
        return true;
    }
    private void beginCarrierTransfer(TaskSession.Kind kind,String empty,TaskConfiguration.Endpoint source,TaskConfiguration.Endpoint target) {
        TaskSession session=registry.active();Slot from=slots.get(source.physicalSlotId()),to=slots.get(target.physicalSlotId());
        if(!empty.equals(from.item)||to.item!=null&&!empty.equals(to.item)||transferCapacity(from,to)<=to.count){
            throw new IllegalStateException("载体真实双端身份或返还容量不符");
        }
        int reserved=source.location==TaskConfiguration.Location.PLAYER?privateCount(source):0;
        TransferIntent checked=new TransferIntent(session.taskId,session.plan.snapshotId,session.generation(),"validation",configuration.bindingRevision,
                episode,sequence,kind,empty,1,source,target,from.count,to.count,from.slotLimit,to.slotLimit,reserved,0);
        int slot=kind==TaskSession.Kind.CARRIER_TAKE?target.slot:source.slot;
        TaskSession.Pending action=session.beginCarrier(kind,empty,slot,kind==TaskSession.Kind.CARRIER_TAKE?to.count:from.count);
        intent=new TransferIntent(checked.taskId,checked.snapshotId,checked.generation,action.actionId,checked.bindingRevision,episode,sequence,kind,empty,1,
                source,target,from.count,to.count,from.slotLimit,to.slotLimit,reserved,0);
        phase=Phase.WRITE_PENDING;submitWrite();
    }
    /** 只在本任务、当前节点的已配侧面上用真实背包载体填排。 */
    public void transferFluid(TaskConfiguration.FluidBinding binding,int carrierSlot,int amountMb) {
        checkThread();
        TaskSession session=registry.active();
        if(phase!=Phase.READY||writing!=null||intent!=null||workbenchIntent!=null||pendingFluid!=null
                ||unresolvedRecovery||session==null||!session.hasFluidInputs()&&!session.backpackFluid()||session.batch()==null){
            throw new IllegalStateException("流体动作须在当前批次独占等待且没有在途文件");
        }
        try {
            int nodeId=session.plan.steps.get(session.stepIndex()).node.id;
            if(binding==null||binding.stepNodeId!=nodeId
                    ||configuration.fluidBindings.stream().noneMatch(allowed->allowed.toData().equals(binding.toData()))){
                throw new IllegalArgumentException("流体动作须使用当前节点明确配置的侧面与资源");
            }
            if((session.backpackFluid()?binding.role!=TaskConfiguration.Role.OUTPUT&&binding.role!=TaskConfiguration.Role.INPUT
                        &&!(session.backpackFluidSources()&&binding.role==TaskConfiguration.Role.SOURCE):binding.role==TaskConfiguration.Role.OUTPUT)
                    ||session.productCarriers().containsKey(carrierSlot)&&!(session.backpackFluidChain()&&binding.role==TaskConfiguration.Role.INPUT)){
                throw new IllegalArgumentException("流体输出角色或产物容器槽不匹配当前任务");
            }
            if(session.backpackItemOutput()&&binding.role==TaskConfiguration.Role.OUTPUT){throw new IllegalArgumentException("物品产物须通过物品收货记录，不能使用流体输出");}
            if(session.sourcedFluidCarriers().containsKey(carrierSlot)&&binding.role!=TaskConfiguration.Role.INPUT){
                throw new IllegalArgumentException("已取流体材料槽只能完成原材料注液");
            }
            GenericFluidTransfer.Direction direction=binding.role!=TaskConfiguration.Role.INPUT
                    ?GenericFluidTransfer.Direction.TANK_TO_CARRIER:GenericFluidTransfer.Direction.CARRIER_TO_TANK;
            TaskSession.Kind kind=binding.role==TaskConfiguration.Role.OUTPUT?TaskSession.Kind.FLUID_COLLECT:binding.role==TaskConfiguration.Role.SOURCE?TaskSession.Kind.FLUID_TAKE:TaskSession.Kind.FLUID_FEED;
            TaskConfiguration.Endpoint position=fluidPosition(binding);
            currentAction=kind==TaskSession.Kind.FLUID_FEED?"投流体":"取流体";currentTarget=targetText(position);
            if(fluidPrepareRetrySequence==sequence){return;}
            if(!prepareAction(Collections.singletonList(position),()->transferFluid(binding,carrierSlot,amountMb))){return;}
            verifyActionScope();
            String actionId=java.util.UUID.randomUUID().toString();
            GenericFluidTransfer.Request request;
            try{
                request=ports.prepareFluid(session.taskId,session.plan.snapshotId,actionId,episode,
                        session.generation(),configuration.bindingRevision,sequence,binding,direction,carrierSlot,amountMb,logisticsReservations());
            }catch(ReadBudgetExceededException error){
                // 尚未生成pending的纯准备读取才能让下一时刻重新决策；实际填排绝不走此分支。
                if(!automaticLogistics||phase!=Phase.READY||contextRecoverySuspended||writing!=null||machineWriting!=null||intent!=null||workbenchIntent!=null
                        ||pendingFluid!=null||pendingFluidResult!=null||session.pending()!=null||confirmedWritePending
                        ||unresolvedRecovery||++fluidPrepareReadRetries>3){throw error;}
                fluidPrepareRetrySequence=sequence;actionScope=null;
                currentAction="等待重新核对流体";
                reason="流体准备读取超出合作预算；下一时刻重新读取（"+fluidPrepareReadRetries+"/3）";
                return;
            }
            fluidPrepareReadRetries=0;fluidPrepareRetrySequence=-1;
            if(request==null||!session.taskId.equals(request.taskId)||!session.plan.snapshotId.equals(request.snapshotId)
                    ||!episode.equals(request.episode)||session.generation()!=request.generation||configuration.bindingRevision!=request.bindingRevision
                    ||nodeId!=request.node||!logisticsReservations().equals(request.privateReserved)
                    ||!actionId.equals(request.actionId)||request.sourceSlot!=carrierSlot||request.amountMb!=amountMb
                    ||request.sequence!=sequence||!request.address.toData().equals(binding.address.toData())||request.direction!=direction
                    ||!request.fluidIdentity.equals(binding.fluidIdentity)){
                throw new IllegalStateException("流体计划与配置的动作身份不符");
            }
            List<WorkbenchTransaction.Stack> before=logisticsBackpack();
            for(int slot=0;slot<36;slot++){
                if(!before.get(slot).toData().equals(request.backpackBefore.get(slot).toData())){throw new IllegalStateException("流体计划与当前完整背包不符");}
            }
            session.beginFluid(kind,actionId,binding.fluidIdentity,amountMb,request.carrierSlot);
            pendingFluid=request;phase=Phase.WRITE_PENDING;submitWrite();
        } catch(Exception|LinkageError error){
            block("流体动作未授权或等待核对："+error.getMessage());
        }
    }

    private static TaskConfiguration.Endpoint fluidPosition(TaskConfiguration.FluidBinding binding){
        org.betterautosteve.inventory.GenericFluidPort.Address address=binding.address;
        return TaskConfiguration.Endpoint.block(address.worldKey,address.dimension,address.x,address.y,address.z,"forge-fluid-side",1,0,address.side);
    }

    private void executePendingFluid(TaskSession session,Future<Void> completed)throws Exception {
        GenericFluidTransfer.Request request=pendingFluid;
        if(request.generation!=session.generation()||!episode.equals(request.episode)){
            throw new IllegalStateException("流体持久动作代次已失效");
        }
        if (!verifyPendingStation(completed)) { return; }
        // writeTick 已等待同一不可变请求的持久 Future，期间不会派发其它库存动作。
        GenericFluidTransfer.Result result=ports.executeFluid(request,exact->{
            if(phase!=Phase.WRITE_PENDING||writing!=null||session.pending()==null||pendingFluid!=request
                    ||!episode.equals(request.episode)||request.generation!=session.generation()
                    ||!request.actionId.equals(session.pending().actionId)||!request.toData().equals(exact)){
                throw new IllegalStateException("流体持久动作授权已失效");
            }
        });
        if(result==null||!request.toData().equals(result.request.toData())){
            throw new IllegalStateException("流体结果缺少匹配的原在途身份");
        }
        GenericFluidTransfer.Result checked=GenericFluidTransfer.Result.fromData(result.evidence);
        if(!checked.confirmed){
            session.confirmUnknown(request.actionId);pendingFluidResult=checked;submitWrite();return;
        }
        if(!session.confirmFluid(request.actionId,request.generation,checked.actualMb)){
            throw new IllegalStateException("会话未接受联合守恒结果");
        }
        rememberBackpack(session.plan.steps.get(session.stepIndex()).node.id,checked.backpackAfter);
        fluidReceipts.add(checked);pendingFluid=null;
        resultAwaitingWrite="已确认流体转移 "+checked.actualMb+" mB";
        phase=Phase.WRITE_CONFIRMED;submitWrite();
    }

    private void rememberBackpack(int node,List<WorkbenchTransaction.Stack> after) {
        for(TaskConfiguration.Endpoint endpoint:configuration.bindingsFor(node,TaskConfiguration.Role.BACKPACK)){
            WorkbenchTransaction.Stack value=after.get(endpoint.slot);
            Slot updated=new Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit);
            expectedSlots.put(endpoint.physicalSlotId(),updated);slots.put(endpoint.physicalSlotId(),updated);
        }
    }
    private FurnaceFeedTransaction.Request furnaceFeedRequest(TransferIntent transfer) {
        TaskSession session=registry.active();int nodeId=session.plan.steps.get(session.stepIndex()).node.id;
        TaskConfiguration.Endpoint input=transfer.target;
        List<TaskConfiguration.Endpoint> outputs=configuration.bindingsFor(nodeId,TaskConfiguration.Role.OUTPUT);
        if(outputs.size()!=1){throw new IllegalArgumentException("原炉投料缺少唯一产物检测槽");}
        TaskConfiguration.Endpoint station=TaskConfiguration.Endpoint.block(input.worldKey,input.dimension,input.x,input.y,input.z,
                "minecraft-furnace",1,0,-1);
        FurnacePermit permit=new FurnacePermit(session.plan,nodeId,configuration,episode,station,input,outputs.get(0),session.machineInputs().get(nodeId));
        WorkbenchTransaction.Stack[] ordered=new WorkbenchTransaction.Stack[36];Integer[] reserved=new Integer[36];
        for(TaskConfiguration.Endpoint endpoint:backpack()) {
            Slot value=slots.get(endpoint.physicalSlotId());
            if(value==null||endpoint.slot>=36||ordered[endpoint.slot]!=null){throw new IllegalStateException("原炉投料缺少完整唯一背包基线");}
            ordered[endpoint.slot]=new WorkbenchTransaction.Stack(value.item,value.count,value.stackLimit,value.slotLimit);
            reserved[endpoint.slot]=privateCount(endpoint);
        }
        return new FurnaceFeedTransaction.Request(transfer,permit,java.util.Arrays.asList(ordered),java.util.Arrays.asList(reserved),session.batch().runs);
    }
    private void submitWrite() {
        // 即使文件请求失败，也不能再把本任务视为仅有可丢弃的初扫观察。
        initialUnpersistedStart=false;
        if (phase == Phase.WRITE_CONFIRMED) { confirmedWritePending = true; }
        FurnaceProcessFacts facts=furnaceSnapshot();writingFurnaceFrames=facts==null?0:facts.frames.size();writingFurnaceGap=facts!=null&&facts.hasGap();
        try{writing = ports.write(envelope(facts));}
        catch(RuntimeException|LinkageError error){if(facts!=null){machineStorageFailed=true;machineObservationGap("投料确认文件请求失败，不自动重试");}throw error;}
        if (writing == null) { if(facts!=null){machineStorageFailed=true;machineObservationGap("投料确认缺少文件结果，不自动重试");}throw new IllegalStateException("文件端未返回结果令牌"); }
        writeStarted = System.nanoTime();
    }
    private boolean canFinishLocally() {
        TaskSession session = registry.active();
        if (actionScope == null || mode != ExecutionPlan.Mode.ONE_RECIPE || session.batch() == null
                || session.batch().runs != 1 || !session.batch().returns.isEmpty()
                || session.state() != TaskSession.State.WAITING_PROCESS || session.collected() != session.batch().outputCount
                || !session.remainingDeposits().isEmpty() || !session.remainingReturns().isEmpty()) { return false; }
        int crafts = 0;
        List<TaskSession.Record> records = session.records();
        for (int i = session.activeBatchFirstRecord(); i < records.size(); i++) {
            TaskSession.Kind kind = records.get(i).action.kind;
            if (kind == TaskSession.Kind.CRAFT) { crafts++; }
            else if (kind != TaskSession.Kind.TAKE && kind != TaskSession.Kind.DEPOSIT) { return false; }
        }
        if (crafts != 1) { return false; }
        for (TaskConfiguration.Endpoint endpoint : configuration.endpoints()) {
            if ("minecraft-workbench".equals(endpoint.adapter)) { continue; }
            if (!contains(actionScope,endpoint)) { return false; }
        }
        return true;
    }
    private void commitBatchFinish() throws Exception {
        TaskSession session = registry.active();
        long runs = session.batch().runs;
        boolean local = canFinishLocally();
        session.finishBatch();
        confirmedWritePending = true; phase = Phase.WRITE_CONFIRMED;
        // 这里只决定是否保守停止，绝不以缓存的远端正向观察授权下一次真实取放。
        if (local && session.stepIndex() < session.plan.steps.size()) {
            ExecutionPlan.Step next = session.plan.steps.get(session.stepIndex());
            List<InventoryReconciler.Slot> supply = new ArrayList<InventoryReconciler.Slot>();
            for (TaskConfiguration.Endpoint endpoint : configuration.physicalBindingsFor(next.node.id,TaskConfiguration.Role.SOURCE)) {
                Slot slot = slots.get(endpoint.physicalSlotId());
                supply.add(new InventoryReconciler.Slot(endpoint.physicalInventoryId(),endpoint.slot,0,
                        InventoryReconciler.ScanStatus.SCANNED,slot.item,slot.count,true));
            }
            shortageAfterFinish = InventoryReconciler.reconcile(session.inputRequirements(next.batch(session.confirmedRuns(),mode)),supply,0,false,
                    InventoryReconciler.Processing.CLEAR).missing;
        }
        if (!automaticWorkbench) { stopAutomatic("当前批完成已提交；不自动授权下一批"); }
        completedAfterWrite = progressAdd(completedBatches,runs);
        resultAwaitingWrite = "本批已完成 " + runs + " 份";
        currentAction = "确认本批完成";
        submitWrite();
    }
    private void initializeProgress(TaskSession session) {
        long total = 0, completed = 0;
        for (int i = 0; i < session.plan.steps.size(); i++) {
            long runs = session.runsFor(i);
            total = progressAdd(total,runs);
            if (i < session.stepIndex()) { completed = progressAdd(completed,runs); }
        }
        completedBatches = progressAdd(completed,session.confirmedRuns()); completedAfterWrite = completedBatches;
        targetBatches = total == Long.MAX_VALUE ? null : Long.valueOf(total);
    }
    private static long progressAdd(long left,long right) { return left > Long.MAX_VALUE-right ? Long.MAX_VALUE : left+right; }
    private static String actionName(TaskSession.Kind kind) {
        switch(kind) {
            case TAKE:return "取料";case FEED:return "投料";case DEPOSIT:return "存放成品";
            case CRAFT:return "工作台合成";case COLLECT:return "收取产物";case SOURCE_COLLECT:return "取用已有产物";case RETURN:return "回收容器";
            case CARRIER_TAKE:return "取得流体载体";case CARRIER_RETURN:return "返还流体载体";
            default:return "核对动作";
        }
    }
    private static String targetText(TaskConfiguration.Endpoint endpoint) {
        return endpoint.location == TaskConfiguration.Location.PLAYER ? "玩家背包" : "维度"+endpoint.dimension+" ("+endpoint.x+","+endpoint.y+","+endpoint.z+")";
    }
    private void startScan() {
        logisticsMaterialsUnscanned=false;
        startScan(configuration.endpoints(),true);
    }
    /** 仅在完成事实落盘后缩小新批巡回；首次启动、暂停恢复与存档恢复仍调用完整扫描。 */
    private void startLogisticsScan(boolean materials) {
        TaskSession session=registry.active();int node=session.plan.steps.get(session.stepIndex()).node.id;
        List<String> inventories=new ArrayList<String>();
        TaskConfiguration.Role[] roles=materials?new TaskConfiguration.Role[]{TaskConfiguration.Role.SOURCE,TaskConfiguration.Role.INPUT}
                :new TaskConfiguration.Role[]{TaskConfiguration.Role.OUTPUT,TaskConfiguration.Role.DEPOSIT};
        for(TaskConfiguration.Role role:roles){for(TaskConfiguration.Endpoint endpoint:configuration.bindingsFor(node,role)){
            if(!inventories.contains(endpoint.physicalInventoryId())){inventories.add(endpoint.physicalInventoryId());}
        }}
        List<TaskConfiguration.Endpoint> required=new ArrayList<TaskConfiguration.Endpoint>();
        // 同一物理库存的全部已配置槽仍一起核对；来源/去向同箱时不能借角色拆开其历史守恒。
        for(TaskConfiguration.Endpoint endpoint:configuration.endpoints()){
            if(endpoint.location==TaskConfiguration.Location.PLAYER){required.add(endpoint);}
        }
        for(String inventory:inventories){for(TaskConfiguration.Endpoint endpoint:configuration.endpoints()){
            if(inventory.equals(endpoint.physicalInventoryId())){required.add(endpoint);}
        }}
        logisticsMaterialsUnscanned=!materials;logisticsOutputIndex=0;logisticsNextPoll=sequence;
        startScan(required,!materials);
        currentAction=materials?"核对当前取投范围":"优先核对当前产物与去向";
        reason=materials?"当前产物不足；新读当前来源、输入与完整背包":"本批完成已落盘；先核当前产物、去向与完整背包";
    }
    private void startScan(List<TaskConfiguration.Endpoint> required,boolean clearObservations) {
        actionScope = null;
        currentAction = finishing ? "核对本批完成条件" : "巡回核对库存";
        currentTarget = ""; missingMaterials = Collections.emptyMap(); shortageAfterFinish = Collections.emptyMap();
        scanningWork = null; scanningInventory = null; initialBackpack = false;
        scanReadRetries=0;scannedInitialFluidCredit=0;
        scanInventorySnapshot.clear();scanInventoryCaptured=false;
        endpoints.clear();if(clearObservations){slots.clear();}
        // 动作授权索引始终保留整份配置，缩小的只有本轮巡回清单。
        for(TaskConfiguration.Endpoint endpoint:configuration.endpoints()){endpoints.put(endpoint.physicalSlotId(),endpoint);}
        List<ScanSession.InventoryRef> refs = new ArrayList<ScanSession.InventoryRef>();
        List<ScanSession.RoleBinding> roles = new ArrayList<ScanSession.RoleBinding>();
        Map<String, Integer> sizes = new LinkedHashMap<String, Integer>();
        Map<String, List<Integer>> configuredSlots=new LinkedHashMap<String,List<Integer>>();
        for (TaskConfiguration.Endpoint endpoint : required) {
            Integer previous = sizes.get(endpoint.physicalInventoryId());
            sizes.put(endpoint.physicalInventoryId(), Math.max(previous == null ? 0 : previous, endpoint.slot + 1));
            List<Integer> selected=configuredSlots.get(endpoint.physicalInventoryId());
            if(selected==null){selected=new ArrayList<Integer>();configuredSlots.put(endpoint.physicalInventoryId(),selected);}
            selected.add(endpoint.slot);
        }
        // 每个物理库存一条扫描角色，避免把动态大布局误变成超过512个角色。
        for(Map.Entry<String,List<Integer>> entry:configuredSlots.entrySet()){
            roles.add(new ScanSession.RoleBinding("configured",entry.getKey(),entry.getValue(),true));
        }
        for (Map.Entry<String, Integer> entry : sizes.entrySet()) { refs.add(new ScanSession.InventoryRef(entry.getKey(), entry.getValue())); }
        scan = new ScanSession(new ScanSession.Context(registry.active().plan.snapshotId, configuration.worldKey, configuration.bindingRevision), refs, roles);
        phase = Phase.SCANNING; reason = "等待完整配置范围扫描";
    }
    private void scanTick() throws Exception {
        // 仅重试尚未提交的巡回读取；后续会话更新、存盘及实际动作均不在此恢复范围。
        try { scanObservationTick(); }
        catch(ReadBudgetExceededException error){
            scanInventorySnapshot.clear();scanInventoryCaptured=false;
            if(++scanReadRetries>3){throw error;}
            currentAction="等待重新核对库存";
            reason="本次读取超出合作预算；下一时刻重新读取（"+scanReadRetries+"/3）";
            return;
        }
        if(phase!=Phase.SCANNING||!scan.complete()){return;}
        finishScanTick();
    }
    private void scanObservationTick() throws Exception {
        // 移动前固定背包基线；此后拾取或手改必须报告差异，不能重新归为私人库存。
        if (!initialBackpack) {
            ports.validateWorkspace(configuration.endpoints(),episode);
            observeScanBackpack();
            TaskSession session=registry.active();
            if(initialUnpersistedStart&&initialFluidGoalCheck&&session.batch()==null){
                Map<String,Long> fluids=ports.inspectBackpackFluid(backpack().get(0),logisticsBackpack(),episode);
                if(backpackRootGoalsSatisfied(session,fluids)){
                    // 已有足量成品，释放只读预检，避免巡回走访及占用下一棵树的任务入口。
                    registry.releaseReadOnlyPrecheck(session);
                    initialFluidGoalCheck=false;initialUnpersistedStart=false;
                    phase=Phase.COMPLETED;currentAction="目标已满足";reason=currentAction;lastConfirmedResult=reason;
                    completedBatches=0;targetBatches=null;
                    return;
                }
                if(session.supportsInitialFluidCredit()){
                    scannedInitialFluidCredit=amount(fluids,session.plan.steps.get(0).node.output);
                }
            }
            initialBackpack = true;
        }
        long started = System.nanoTime();
        // 一次只派发一项，确保时间预算到达时没有被遗留的在途令牌。
        for (int index = 0; index < 16 && System.nanoTime() - started < 2000000L; index++) {
            if (scanningWork == null) {
                List<ScanSession.Work> work = scan.nextBatch(1);
                if (work.isEmpty()) { break; }
                scanningWork = work.get(0);
            }
            ScanSession.Work token = scanningWork;
            TaskConfiguration.Endpoint endpoint = endpoints.get(token.inventoryId + ":" + token.slot);
            currentTarget = targetText(endpoint);
            if (endpoint.location == TaskConfiguration.Location.BLOCK) {
                if (!ports.prepareWorkspace(Collections.singletonList(endpoint), episode)) {
                    scanInventorySnapshot.clear();scanInventoryCaptured=false;
                    currentAction = "前往库存站点";
                    reason = "巡回前往配置站点；其它站点观察仅供规划"; return;
                }
                currentAction = "核对库存";
                if (!endpoint.physicalInventoryId().equals(scanningInventory)) {
                    observeScanBackpack();scanningInventory=endpoint.physicalInventoryId();
                    scanInventorySnapshot.clear();scanInventoryCaptured=false;
                }
            }
            Slot observed = observeScan(endpoint);
            scan.accept(token, InventoryReconciler.ScanStatus.SCANNED, observed.item, observed.count);
            scanningWork = null;
            if (stopForKnownInitialShortage()) { return; }
        }
    }
    private void finishScanTick() throws Exception {
        scanInventorySnapshot.clear();scanInventoryCaptured=false;
        TaskSession session = registry.active();
        if(completedStockRecheck){
            completedStockRecheck=false;recheckingStock=false;
            if(session.backpackFluid()){
                // 流体产物只能沿已确认容器链核对；物品现货计划不能按显示物品重算mB。
                reconcileLogistics();phase=Phase.COMPLETED;currentAction="目标已满足";reason="任务确认已落盘";return;
            }
            StockPlan current=StockPlan.compile(session.plan,configuration,new ArrayList<MachineInputConfiguration>(session.machineInputs().values()),new ArrayList<Slot>(slots.values()),false,plannedWorkbenchInputs);
            boolean satisfied=true;for(Integer root:session.plan.roots){satisfied&=current.targets.get(root)==0;}
            needsNewEpoch=!satisfied;phase=Phase.COMPLETED;currentAction=satisfied?"目标已满足":"目标尚有缺口";reason=satisfied?"目标已满足":"原任务已完成；当前目标有缺口，需要保留原记录后建立新一轮";lastConfirmedResult=reason;return;
        }
        if(recheckingStock){
            if (configuration.backpackOutput) { acceptBackpackRecheck(session); }
            boolean satisfied=false;
            if(!freshBatchSettlement){
                StockPlan current=StockPlan.compile(session.plan,configuration,new ArrayList<MachineInputConfiguration>(session.machineInputs().values()),
                        new ArrayList<Slot>(slots.values()),session.stockPlan()!=null&&session.stockPlan().legacyDeposits,plannedWorkbenchInputs);
                satisfied=true;for(Integer root:session.plan.roots){satisfied&=current.targets.get(root)==0;}
            }
            recheckingStock=false;
            if(!configuration.backpackOutput&&satisfied&&session.activeBatchFirstRecord()<session.records().size()){
                verifyBackpack();if(session.state()!=TaskSession.State.PAUSED){session.pause();}
                phase=Phase.PAUSED;currentAction="目标已满足";reason="目标已满足；已有投入或货物仍待收尾，保留原批且不再投料";lastConfirmedResult=reason;return;
            }
        }
        if(stockAware&&session.stockPlan()==null&&session.batch()==null&&session.records().isEmpty()){
            // 旧任务保护启动时的私人库存，背包任务则以实际匹配的库存补足配方。
            for(TaskConfiguration.Endpoint endpoint:backpack()){
                Slot slot=slots.get(endpoint.physicalSlotId());
                privateCounts.put(endpoint.physicalSlotId(),configuration.backpackOutput?0:slot.count);
            }
            logisticsInitial=logisticsBackpack();logisticsPrivate=logisticsReservations();
            session.applyStockPlan(StockPlan.compile(session.plan,configuration,new ArrayList<MachineInputConfiguration>(session.machineInputs().values()),new ArrayList<Slot>(slots.values()),false,plannedWorkbenchInputs));
            initializeProgress(session);stockDecisionWrite=true;phase=Phase.WRITE_CONFIRMED;currentAction="保存现货核对结果";
            resultAwaitingWrite=session.state()==TaskSession.State.COMPLETED?"目标已满足":"现货已核对；只补配置范围内缺口";submitWrite();return;
        }
        if (finishing) {
            if (session.generation() != finishingGeneration || session.activeBatchFirstRecord() != finishingBatch) {
                throw new IllegalStateException("完成巡回的批次身份改变");
            }
            verifyBackpack(); commitBatchFinish(); return;
        }
        if(configuredFluidRecheck){
            acceptBackpackRecheck(session);configuredFluidRecheck=false;
            configuredGoalSatisfied=!freshBatchSettlement&&backpackRootGoalsSatisfied(session);
        }
        if (restoring) { if(session.inventoryLogistics()){reconcileLogistics();}else{reconcileRestored();} restoring = false; }
        if(configuredGoalSatisfied&&session.sourcedFluidCarriers().isEmpty()&&session.ownedCarriers().isEmpty()){
            pauseForSatisfiedGoal();return;
        }
        if(unstartedFluidBackpackRecheck){
            logisticsInitial=logisticsBackpack();logisticsPrivate=logisticsReservations();
            backpackRechecks.clear();expectedSlots.putAll(slots);unstartedFluidBackpackRecheck=false;
        }
        if(scannedInitialFluidCredit>0){
            session.applyInitialFluidCredit(scannedInitialFluidCredit);
            scannedInitialFluidCredit=0;
            initializeProgress(session);
        }
        if (session.batch() == null) {
            if (session.stepIndex() == session.plan.steps.size() || session.runsFor(session.stepIndex()) == 0) {
                session.approvePrecheck(session.generation(), session.taskId, session.plan.snapshotId, session.worldKey,
                        scan.complete(), true, true, mode, 0, TaskSession.Processing.CLEAR);
                if (session.state() == TaskSession.State.COMPLETED) { phase = Phase.WRITE_CONFIRMED; submitWrite(); }
                else { startScan(); }
                return;
            }
            ExecutionPlan.Batch batch = session.candidateBatch(mode);
            if (!preflight(batch)) { return; }
            if (!session.approvePrecheck(session.generation(), session.taskId, session.plan.snapshotId, session.worldKey,
                    scan.complete(), true, true, mode, batch.runs, TaskSession.Processing.CLEAR)) { block("会话预检未通过"); return; }
            session.beginBatch(mode);
            batchFirstRecord = session.records().size();
            expectedSlots.putAll(slots);
            for (TaskConfiguration.Endpoint endpoint : backpack()) {
                Slot slot = slots.get(endpoint.physicalSlotId());
                expectedSlots.put(endpoint.physicalSlotId(), slot);
                if(!session.inventoryLogistics()||logisticsInitial.isEmpty()){privateCounts.put(endpoint.physicalSlotId(), session.backpackFluid()&&configuration.backpackOutput?0:slot.count);}
            }
            if(session.inventoryLogistics()&&logisticsInitial.isEmpty()) {
                logisticsInitial=logisticsBackpack();logisticsPrivate=logisticsReservations();
            }
        } else {
            if (!freshBatchSettlement&&!preflight(session.batch())) { return; }
            if (session.state() == TaskSession.State.PRECHECK && !session.approvePrecheck(session.generation(), session.taskId,
                    session.plan.snapshotId, session.worldKey, scan.complete(), true, true, mode, session.batch().runs,
                    TaskSession.Processing.CLEAR)) { block("恢复批次需加工状态核对"); return; }
        }
        phase = Phase.READY; currentAction = "等待执行"; currentTarget = "";
        reason = session.inventoryLogistics()?"库存扫描已就绪；等待显式物流执行许可":"完整扫描已就绪；加工适配仍须明确调用";
    }
    private boolean stopForKnownInitialShortage() {
        TaskSession session = registry.active();
        if(session.inventoryLogistics()){return false;}
        // 只为全新无历史任务提前停止；恢复及在途材料归属仍走完整核对，缺料结论不授予执行权限。
        if (!initialShortageEligible || restoring || finishing || session.batch() != null || mode != ExecutionPlan.Mode.ONE_RECIPE
                || session.plan.steps.size() != 1 || !receipts.isEmpty() || !workbenchReceipts.isEmpty()
                || session.plan.steps.get(0).runs == 0) { return false; }
        ExecutionPlan.Step step = session.plan.steps.get(0);
        List<InventoryReconciler.Slot> sources = new ArrayList<InventoryReconciler.Slot>();
        for (TaskConfiguration.Endpoint endpoint : configuration.physicalBindingsFor(step.node.id,TaskConfiguration.Role.SOURCE)) {
            Slot slot = slots.get(endpoint.physicalSlotId());
            if (slot == null || endpoint.location != TaskConfiguration.Location.BLOCK
                    || !"minecraft-chest".equals(endpoint.adapter) || endpoint.adapterVersion != 1 || endpoint.side != -1) { return false; }
            sources.add(new InventoryReconciler.Slot(endpoint.physicalInventoryId(),endpoint.slot,0,
                    InventoryReconciler.ScanStatus.SCANNED,slot.item,slot.count,true));
        }
        InventoryReconciler.Result result = InventoryReconciler.reconcile(session.inputRequirements(step.batch(session.confirmedRuns(),mode)),
                sources,0,false,InventoryReconciler.Processing.CLEAR);
        if (result.missing.isEmpty()) { return false; }
        missingMaterials = result.missing;
        block("来源材料不足；停止新动作，其余站点尚未核对"); return true;
    }
    private boolean preflight(ExecutionPlan.Batch batch) {
        TaskSession session = registry.active(); int node = session.plan.steps.get(session.stepIndex()).node.id;
        if(session.inventoryLogistics()){return true;}
        if (session.batch() == null) {
            // 未有本任务加工记录时不能把已有输入/输出猜为空闲或既有成果，保守停在核对。
            for (TaskConfiguration.Role role : new TaskConfiguration.Role[] {TaskConfiguration.Role.INPUT, TaskConfiguration.Role.OUTPUT, TaskConfiguration.Role.RETURN}) {
                for (TaskConfiguration.Endpoint endpoint : configuration.bindingsFor(node, role)) {
                    if (slots.get(endpoint.physicalSlotId()).count != 0) { block("加工端已有物品且缺少本任务确认记录"); return false; }
                }
            }
        }
        Map<String, Long> inputs = session.inputRequirements(batch);
        MachineInputConfiguration machine = session.machineInputs().get(node);
        if (machine != null && inputs.isEmpty()) { block("实际投料量为0；不生成动作，树目标尚未完成"); return false; }
        if (machine != null && session.batch() == null) {
            for (TaskConfiguration.Endpoint endpoint : configuration.physicalBindingsFor(node,TaskConfiguration.Role.INPUT)) {
                Slot target = slots.get(endpoint.physicalSlotId());
                long count = Math.multiplyExact(machine.actualQuantity(endpoint.slot), batch.runs);
                if (count > Math.min(target.slotLimit, machineItem(machine.materials.get(endpoint.slot)).stackLimit) - target.count) {
                    block("实际整批投料超出输入槽容量；未裁剪或分段投料"); return false;
                }
            }
        }
        Map<String, Long> remainingTake = new LinkedHashMap<String, Long>(inputs);
        Map<String, Long> remainingFeed = new LinkedHashMap<String, Long>(inputs);
        long remainingOutput = machine == null ? batch.outputCount : FurnacePermit.maximumOutput(machine, batch.runs);
        // 上界只用于容量，不能授予产物；保守同时预留全部原料收尾，未知机器不猜测产率。
        Map<String, Long> remainingReturns = new LinkedHashMap<String, Long>(machine == null ? batch.returns : inputs);
        List<TaskSession.Record> records = session.records();
        // 新候选批次尚无动作，已完成批次不能再次抵扣下一份需求。
        int firstRecord = session.batch() == null ? records.size() : batchFirstRecord;
        for (int i = firstRecord; i < records.size(); i++) {
            TaskSession.Pending action = records.get(i).action;
            if (action.kind == TaskSession.Kind.TAKE) { subtract(remainingTake, action.item, action.count); }
            if (action.kind == TaskSession.Kind.FEED) { subtract(remainingFeed, action.item, action.count); }
            if (action.kind == TaskSession.Kind.COLLECT) { remainingOutput -= action.count; }
            if (action.kind == TaskSession.Kind.RETURN) { subtract(remainingReturns, action.item, action.count); }
            if (action.kind == TaskSession.Kind.CRAFT) {
                for(Map.Entry<String,Long> input:inputs.entrySet()){subtract(remainingFeed,input.getKey(),input.getValue());}
                remainingOutput-=action.count;
            }
        }
        List<InventoryReconciler.Slot> supply = new ArrayList<InventoryReconciler.Slot>();
        for (TaskConfiguration.Endpoint endpoint : configuration.physicalBindingsFor(node,TaskConfiguration.Role.SOURCE)) {
            Slot slot = slots.get(endpoint.physicalSlotId());
            supply.add(new InventoryReconciler.Slot(endpoint.physicalInventoryId(), endpoint.slot, 0,
                    InventoryReconciler.ScanStatus.SCANNED, slot.item, slot.count, true));
        }
        InventoryReconciler.Result materials = InventoryReconciler.reconcile(remainingTake, supply, 0, false, InventoryReconciler.Processing.CLEAR);
        if (materials.status != InventoryReconciler.Status.READY) { missingMaterials = materials.missing; block("来源材料不足；不部分取料"); return false; }
        List<InventoryCapacity.Slot> bag = new ArrayList<InventoryCapacity.Slot>();
        for (TaskConfiguration.Endpoint endpoint : backpack()) {
            Slot slot = slots.get(endpoint.physicalSlotId());
            bag.add(new InventoryCapacity.Slot(slot.item == null ? null : new InventoryCapacity.Item(slot.item, slot.stackLimit),
                    slot.count, slot.slotLimit, session.batch() == null ? slot.count : privateCount(endpoint)));
        }
        List<InventoryCapacity.Operation> take = new ArrayList<InventoryCapacity.Operation>();
        for (Map.Entry<String, Long> entry : remainingTake.entrySet()) {
            if (entry.getValue() > 0) { take.add(InventoryCapacity.Operation.add(machine == null ? item(entry.getKey()) : machineItem(entry.getKey()), entry.getValue())); }
        }
        InventoryCapacity.Result loaded = InventoryCapacity.simulate(bag, take);
        if (!loaded.fits) { block("整批取料容量不足"); return false; }
        if (machine != null) {
            for (Map.Entry<Integer, String> entry : machine.materials.entrySet()) {
                long count = Math.multiplyExact(machine.actualQuantity(entry.getKey()), batch.runs);
                boolean singleSource = false;
                for (InventoryCapacity.Slot slot : loaded.slots) {
                    if (slot.item != null && entry.getValue().equals(slot.item.identity) && slot.count - slot.reserved >= count) {
                        singleSource = true; break;
                    }
                }
                if (!singleSource) { block("实际整批投料缺单一非私人来源槽容量；当前不分段或整理背包"); return false; }
            }
        }
        List<InventoryCapacity.Operation> rest = new ArrayList<InventoryCapacity.Operation>();
        for (int i = 0; i < bag.size(); i++) {
            InventoryCapacity.Slot slot = loaded.slots.get(i);
            long needed = slot.item == null ? 0 : amount(remainingFeed, slot.item.identity);
            int remove = (int)Math.min(needed, slot.count - slot.reserved);
            if (remove > 0) { rest.add(InventoryCapacity.Operation.remove(i, slot.item, remove)); subtract(remainingFeed, slot.item.identity, remove); }
        }
        for (Long missing : remainingFeed.values()) { if (missing != 0) { block("本批已取材料与待投料事实不符"); return false; } }
        if (remainingOutput > 0 && machine == null) {
            String output = session.plan.steps.get(session.stepIndex()).node.output;
            rest.add(InventoryCapacity.Operation.add(item(output), remainingOutput));
        }
        for (Map.Entry<String, Long> entry : remainingReturns.entrySet()) {
            if (entry.getValue() > 0) { rest.add(InventoryCapacity.Operation.add(machine == null ? item(entry.getKey()) : machineItem(entry.getKey()), entry.getValue())); }
        }
        InventoryCapacity.Result cleaned = InventoryCapacity.simulate(loaded.slots, rest);
        if (!cleaned.fits) { block("整批产物或返还容量不足"); return false; }
        if (machine != null) {
            // 未证明原生产物堆叠上限，不借私人已有产物合堆；每件保守预留一空槽，并同时保留全部投入收尾空间。
            long empty = 0;
            for (InventoryCapacity.Slot slot : cleaned.slots) { if (slot.item == null) { empty++; } }
            if (remainingOutput > empty) { block("机器实际产物保守容量不足；尚无原生产物堆叠上限证明"); return false; }
        }
        return true;
    }
    private static long amount(Map<String, Long> map, String item) { Long value = map.get(item); return value == null ? 0 : value; }
    /**
     * 回执只给出已发生的变化；先重放物理槽链，再用本次完整扫描核对，不能把日志当现场。
     * 原生工作台回执纳入同一动作序列；未记录机器转化与旧版初始材料抵扣仍拒绝。
     */
    private void reconcileRestored() {
        TaskSession session = registry.active();
        batchFirstRecord = session.activeBatchFirstRecord();
        Map<String, Slot> history = new LinkedHashMap<String, Slot>();
        Map<String, Integer> restoredPrivate = new LinkedHashMap<String, Integer>();
        Map<String, Long> currentFeeds = new LinkedHashMap<String, Long>();
        Map<String, String> currentFeedItems = new LinkedHashMap<String, String>();
        Map<String, TransferReceipt> transfers = new LinkedHashMap<String, TransferReceipt>();
        Map<String, WorkbenchTransaction.Receipt> crafts = new LinkedHashMap<String, WorkbenchTransaction.Receipt>();
        Map<String, Integer> stackLimits = new LinkedHashMap<String, Integer>();
        for (TransferReceipt receipt : receipts) { transfers.put(receipt.intent.actionId, receipt); }
        for (WorkbenchTransaction.Receipt receipt : workbenchReceipts) { crafts.put(receipt.intent.actionId, receipt); }
        List<TaskSession.Record> records = session.records();
        for (int index = 0; index < records.size(); index++) {
            TaskSession.Pending record = records.get(index).action;
            if (record.kind == TaskSession.Kind.CRAFT) {
                WorkbenchTransaction.Receipt craft = crafts.get(record.actionId);
                int node = session.plan.steps.get(record.stepIndex).node.id;
                for (TaskConfiguration.Endpoint endpoint : configuration.bindingsFor(node, TaskConfiguration.Role.BACKPACK)) {
                    String id = endpoint.physicalSlotId();
                    WorkbenchTransaction.Stack before = craft.intent.before.get(endpoint.slot), after = craft.after.get(endpoint.slot);
                    Integer limit = stackLimits.get(id);
                    if (limit != null && limit.intValue() != before.stackLimit) { throw new IllegalStateException("加工历史堆叠规则不连续"); }
                    replayEndpoint(history, endpoint, before.item, before.count, before.slotLimit, after.item, after.count);
                    stackLimits.put(id, after.stackLimit);
                    if (index >= batchFirstRecord && session.batch() != null) {
                        Integer reserved = restoredPrivate.get(id);
                        int baseline = reserved == null ? before.count : reserved;
                        if (baseline != craft.intent.privateReserved.get(endpoint.slot)) {
                            throw new IllegalStateException("加工私人预留与本批初始基线不符");
                        }
                        restoredPrivate.put(id, baseline);
                    }
                }
                continue;
            }
            TransferReceipt receipt = transfers.get(record.actionId); TransferIntent action = receipt.intent;
            replayEndpoint(history, action.source, action.item, action.sourceBefore, action.sourceLimit,
                    receipt.sourceItemAfter, receipt.sourceAfter);
            replayEndpoint(history, action.target, action.targetBefore == 0 ? null : action.item, action.targetBefore, action.targetLimit,
                    receipt.targetItemAfter, receipt.targetAfter);
            stackLimits.remove(action.source.physicalSlotId()); stackLimits.remove(action.target.physicalSlotId());
            if (index >= batchFirstRecord && session.batch() != null) {
                if (action.kind == TaskSession.Kind.FEED) {
                    String id = action.target.physicalSlotId(); String previous = currentFeedItems.put(id, action.item);
                    if (previous != null && !previous.equals(action.item)) { throw new IllegalStateException("同加工槽投料身份冲突"); }
                    currentFeeds.put(id, Math.addExact(amount(currentFeeds, id), action.count));
                }
                if (action.target.location == TaskConfiguration.Location.PLAYER) {
                    String id = action.target.physicalSlotId();
                    if (!restoredPrivate.containsKey(id)) { restoredPrivate.put(id, (int)action.targetBefore); }
                }
                if (action.source.location == TaskConfiguration.Location.PLAYER) {
                    Integer reserved = restoredPrivate.get(action.source.physicalSlotId());
                    if (reserved == null || reserved.longValue() != action.sourceReserved) {
                        throw new IllegalStateException("恢复动作缺少可证明的私人物品预留");
                    }
                }
            }
        }
        for (Slot expected : history.values()) {
            Slot actual = slots.get(expected.endpoint.physicalSlotId());
            if (actual == null || !java.util.Objects.equals(expected.item, actual.item) || expected.count != actual.count
                    || expected.slotLimit != actual.slotLimit
                    || stackLimits.containsKey(expected.endpoint.physicalSlotId())
                    && stackLimits.get(expected.endpoint.physicalSlotId()).intValue() != actual.stackLimit) {
                throw new IllegalStateException("恢复现场与已确认搬运加工槽事实不符");
            }
        }
        // 全历史守恒不等于本批加工归属；只有当前批已确认FEED可解释非空加工槽。
        for (TaskConfiguration.Binding binding : configuration.bindings) {
            if (binding.role == TaskConfiguration.Role.INPUT || binding.role == TaskConfiguration.Role.OUTPUT || binding.role == TaskConfiguration.Role.RETURN) {
                Slot slot = slots.get(binding.endpoint.physicalSlotId());
                String id = binding.endpoint.physicalSlotId(); long fed = amount(currentFeeds, id);
                if (slot.count != fed || !java.util.Objects.equals(slot.item, currentFeedItems.get(id))) {
                    throw new IllegalStateException("恢复加工库存不符合当前批已确认投料；不猜测加工或旧材料归属");
                }
            }
        }
        if (session.batch() != null) {
            Map<String, Integer> verifiedPrivate = new LinkedHashMap<String, Integer>();
            for (TaskConfiguration.Endpoint endpoint : backpack()) {
                Slot current = slots.get(endpoint.physicalSlotId()); Integer reserved = restoredPrivate.get(endpoint.physicalSlotId());
                int count = reserved == null ? current.count : reserved;
                if (count > current.count) { throw new IllegalStateException("恢复私人物品预留与现场不符"); }
                verifiedPrivate.put(endpoint.physicalSlotId(), count);
            }
            privateCounts.putAll(verifiedPrivate);
            expectedSlots.putAll(slots);
        }
    }
    private void replayEndpoint(Map<String, Slot> history, TaskConfiguration.Endpoint endpoint, String beforeItem,
            long beforeCount, long limit, String afterItem, long afterCount) {
        Slot previous = history.get(endpoint.physicalSlotId());
        if (previous != null && (!java.util.Objects.equals(previous.item, beforeItem) || previous.count != beforeCount
                || previous.slotLimit != limit || !previous.endpoint.adapter.equals(endpoint.adapter)
                || previous.endpoint.adapterVersion != endpoint.adapterVersion)) {
            throw new IllegalStateException("双端回执物理槽变化链不连续");
        }
        // 历史无法证明旧物品的堆叠上限；只在重放结构中保守使用真实数量上界，授权仍用新扫描。
        history.put(endpoint.physicalSlotId(), new Slot(endpoint, afterItem, afterCount, (int)limit, 64));
    }
    private static void subtract(Map<String, Long> map, String item, long count) {
        long remaining = amount(map, item) - count;
        if (remaining < 0) { throw new IllegalStateException("执行记录超出批次"); } map.put(item, remaining);
    }
    private int privateCount(TaskConfiguration.Endpoint endpoint) {
        Integer count = privateCounts.get(endpoint.physicalSlotId()); return count == null ? 0 : count;
    }
    private Slot observe(TaskConfiguration.Endpoint endpoint) throws Exception {
        Slot current = readEndpoint(endpoint);
        return recordObservation(endpoint,current);
    }
    /** 背包完整读成后才发布，预算中断不得留下半套新基线。 */
    private void observeScanBackpack() throws Exception {
        Map<TaskConfiguration.Endpoint,Slot> captured=new LinkedHashMap<TaskConfiguration.Endpoint,Slot>();
        for(TaskConfiguration.Endpoint endpoint:endpoints.values()){
            if(endpoint.location==TaskConfiguration.Location.PLAYER){captured.put(endpoint,readEndpoint(endpoint));}
        }
        for(Map.Entry<TaskConfiguration.Endpoint,Slot> entry:captured.entrySet()){
            recordObservation(entry.getKey(),entry.getValue());
        }
    }
    /** 仅规划巡回复用当前物理库存的一张完整观察；动作不会访问这个缓存。 */
    private Slot observeScan(TaskConfiguration.Endpoint endpoint)throws Exception {
        if(!genericInventory(endpoint)){return observe(endpoint);}
        if(!scanInventoryCaptured){
            scanInventorySnapshot.putAll(captureInventorySnapshot(endpoint));
            scanInventoryCaptured=true;
        }
        if(scanInventorySnapshot.isEmpty()){return observe(endpoint);}
        Slot current=scanInventorySnapshot.get(endpoint.physicalSlotId());
        if(current==null){throw new IllegalStateException("通用规划观察缺少当前配置槽");}
        return recordObservation(endpoint,current);
    }
    /** 每次调用重新获取完整表；调用者决定仅在本次核验内复用，不能跨动作阶段持有。 */
    private Map<String,Slot> captureInventorySnapshot(TaskConfiguration.Endpoint endpoint)throws Exception {
        List<Slot> captured=ports.readInventory(endpoint);
        if(captured==null){throw new IllegalStateException("通用批量观察缺少完整结果");}
        if(captured.isEmpty()){return Collections.emptyMap();}
        if(captured.size()!=endpoint.inventorySlots){throw new IllegalStateException("通用批量观察布局数量不符");}
        Map<String,Slot> complete=new LinkedHashMap<String,Slot>();
        for(Slot value:captured){
            if(value==null||!genericInventory(value.endpoint)
                    ||!endpoint.physicalInventoryId().equals(value.endpoint.physicalInventoryId())
                    ||value.endpoint.inventorySlots!=endpoint.inventorySlots
                    ||complete.put(value.endpoint.physicalSlotId(),value)!=null){
                throw new IllegalStateException("通用批量观察端点、布局或重复槽位无效");
            }
        }
        // 表包含整个声明布局；即便当前仅配部分角色，也不接受漏槽后的局部成功。
        for(int slot=0;slot<endpoint.inventorySlots;slot++){
            if(!complete.containsKey(endpoint.physicalInventoryId()+":"+slot)){
                throw new IllegalStateException("通用批量观察没有覆盖完整物理布局");
            }
        }
        Map<String,Slot> result=new LinkedHashMap<String,Slot>();
        for(TaskConfiguration.Endpoint configured:endpoints.values()){
            if(endpoint.physicalInventoryId().equals(configured.physicalInventoryId())){
                Slot value=complete.get(configured.physicalSlotId());
                if(value==null||!genericInventory(configured)||configured.inventorySlots!=endpoint.inventorySlots){
                    throw new IllegalStateException("通用批量观察未覆盖当前完整配置范围");
                }
                // 全表读取的访问面属于锚点；纯数量重绑配置面，插取权限留给实际执行适配器。
                result.put(configured.physicalSlotId(),new Slot(configured,value.item,value.count,value.slotLimit,value.stackLimit));
            }
        }
        return result;
    }
    private Slot recordObservation(TaskConfiguration.Endpoint endpoint,Slot current) {
        if (current == null || !endpoint.toData().equals(current.endpoint.toData())) { throw new IllegalStateException("扫描端点不符"); }
        Slot expected = expectedSlots.get(endpoint.physicalSlotId()), previous = slots.get(endpoint.physicalSlotId());
        boolean dynamic=registry.active()!=null&&registry.active().inventoryLogistics()&&TaskRuntimeStore.machineEndpoint(configuration,endpoint);
        boolean restoredLogistics=restoring&&registry.active()!=null&&registry.active().inventoryLogistics();
        boolean stockRecheck=recheckingStock && endpoint.location==TaskConfiguration.Location.BLOCK;
        TaskSession active=registry.active();
        boolean protectedCarrier=active!=null&&(active.ownedCarriers().containsKey(endpoint.slot)
                ||active.sourcedFluidCarriers().containsKey(endpoint.slot)||active.productCarriers().containsKey(endpoint.slot));
        boolean ordinarySourceRecheck=configuredFluidRecheck&&endpoint.location==TaskConfiguration.Location.BLOCK
                &&!TaskRuntimeStore.machineEndpoint(configuration,endpoint);
        boolean backpackRecheck=(recheckingStock||unstartedFluidBackpackRecheck||configuredFluidRecheck&&!protectedCarrier) && configuration.backpackOutput && endpoint.location==TaskConfiguration.Location.PLAYER;
        if (!dynamic&&!stockRecheck&&(!backpackRecheck&&!ordinarySourceRecheck && expected != null && !(restoredLogistics?sameInventoryValue(expected,current):same(expected,current))
                || previous != null && !same(previous,current))) {
            throw new IllegalStateException("配置库存发生未记录变化，需重新核对");
        }
        slots.put(endpoint.physicalSlotId(),current); return current;
    }
    private void verifyBackpack() throws Exception {
        for (TaskConfiguration.Endpoint endpoint : endpoints.values()) {
            if (endpoint.location == TaskConfiguration.Location.PLAYER) { observe(endpoint); }
        }
    }
    private boolean prepareAction(List<TaskConfiguration.Endpoint> targets, Runnable retry) throws Exception {
        List<TaskConfiguration.Endpoint> scope = new ArrayList<TaskConfiguration.Endpoint>();
        for (TaskConfiguration.Endpoint configured : endpoints.values()) {
            boolean include = configured.location == TaskConfiguration.Location.PLAYER;
            for (TaskConfiguration.Endpoint target : targets) {
                if (target.physicalInventoryId().equals(configured.physicalInventoryId())) { include = true; }
            }
            if (include) { scope.add(configured); }
        }
        // 流体端口的坐标参与导航，其罐体由独立流体协议核验。
        for(TaskConfiguration.Endpoint target:targets){
            if("forge-fluid-side".equals(target.adapter)){scope.add(target);}
        }
        // 提案只保存纯数据和同批身份，未到站前不begin、不写WAL，也不把巡回缓存当授权。
        verifyBackpack();
        if (!ports.prepareWorkspace(scope,episode)) {
            approachingAction = retry; approachingGeneration = registry.active().generation();
            currentAction = "前往"+currentAction+"站点";
            phase = Phase.APPROACHING; reason = "前往当前动作站点，等待近距新鲜授权"; return false;
        }
        actionScope = Collections.unmodifiableList(scope); return true;
    }
    private void verifyActionScope() throws Exception {
        if (!verifyAtActionStation()) {
            throw new IllegalStateException("动作站点的到达与输入释放许可失效");
        }
    }
    private boolean verifyPendingStation(Future<Void> completed) throws Exception {
        if (verifyAtActionStation()) { reason = "已到站核验，等待动作确认"; return true; }
        // 尚未派发时保留已成功的文件结果。下次仍核对原意图，不重新建单或写盘。
        writing = completed;
        reason = "等待返回原站点重新核验，尚未派发";
        return false;
    }
    private boolean verifyAtActionStation() throws Exception {
        if (actionScope == null) { throw new IllegalStateException("动作站点缺少原授权范围"); }
        if (!ports.prepareWorkspace(actionScope,episode)) { return false; }
        // 每次派发（包括pending落盘后）均新读全背包和当前物理库存全部配置槽。
        // 只在本次方法调用内复用每端一张完整表，绝不借用巡回或前一动作阶段的缓存。
        Map<String,Map<String,Slot>> currentInventories=new LinkedHashMap<String,Map<String,Slot>>();
        for(TaskConfiguration.Endpoint endpoint:actionScope){
            if("forge-fluid-side".equals(endpoint.adapter)){continue;}
            if(!genericInventory(endpoint)){observe(endpoint);continue;}
            String inventory=endpoint.physicalInventoryId();
            Map<String,Slot> current=currentInventories.get(inventory);
            if(current==null){current=captureInventorySnapshot(endpoint);currentInventories.put(inventory,current);}
            if(current.isEmpty()){observe(endpoint);}
            else{recordObservation(endpoint,current.get(endpoint.physicalSlotId()));}
        }
        return true;
    }
    private void refreshConfirmed() {
        try {
            if (!verifyAtActionStation()) {
                // 回执已落盘，只允许回读库存。暂停也不能把已确认动作变回待派发。
                approachingAction = this::refreshConfirmed; approachingGeneration = registry.active().generation();
                phase = Phase.APPROACHING; reason = "动作已确认，等待返回原站点核对库存"; return;
            }
            if (!preflight(registry.active().batch())) { return; }
            phase = Phase.READY; currentAction = "等待下一动作"; currentTarget = ""; reason = "当前站点已新读核对；远端巡回观察仅供规划";
        } catch (Exception | LinkageError error) { block("运行停止：" + error.getClass().getSimpleName() + ": " + error.getMessage()); }
    }
    private Slot readEndpoint(TaskConfiguration.Endpoint endpoint)throws Exception {
        if("minecraft-workbench".equals(endpoint.adapter)){
            ports.validateWorkbench(endpoint);
            // 原版工作台无TileEntity持久槽：只认证站点，真实网格始终属于有WAL的加工事务。
            return new Slot(endpoint,null,0,64,64);
        }
        return ports.read(endpoint);
    }
    private static boolean sameObservationEndpoint(TaskConfiguration.Endpoint left,TaskConfiguration.Endpoint right) {
        // 正规全库存中的物理数量唯一；不同已配置用途面不制造变化或第二份库存。
        // recordObservation仍先要求当前新读完整匹配被请求端点，动作授权也继续使用原面。
        return genericInventory(left)&&genericInventory(right)?left.sameInventorySlot(right):left.toData().equals(right.toData());
    }
    private static boolean same(Slot left, Slot right) {
        return sameObservationEndpoint(left.endpoint,right.endpoint) && java.util.Objects.equals(left.item, right.item)
                && left.count == right.count && left.slotLimit == right.slotLimit && left.stackLimit == right.stackLimit;
    }
    private static boolean sameInventoryValue(Slot left,Slot right) {
        return sameObservationEndpoint(left.endpoint,right.endpoint)&&java.util.Objects.equals(left.item,right.item)
                &&left.count==right.count&&left.slotLimit==right.slotLimit;
    }
    private List<WorkbenchTransaction.Stack> logisticsBackpack() {
        WorkbenchTransaction.Stack[] values=new WorkbenchTransaction.Stack[36];
        for(TaskConfiguration.Endpoint endpoint:backpack()) {
            Slot value=slots.get(endpoint.physicalSlotId());
            if(value==null){throw new IllegalStateException("物流缺少完整背包新鲜观察");}
            values[endpoint.slot]=new WorkbenchTransaction.Stack(value.item,value.count,value.stackLimit,value.slotLimit);
        }
        List<WorkbenchTransaction.Stack> result=new ArrayList<WorkbenchTransaction.Stack>();
        for(WorkbenchTransaction.Stack value:values){if(value==null){throw new IllegalStateException("物流背包缺槽");}result.add(value);}
        return Collections.unmodifiableList(result);
    }
    private List<Integer> logisticsReservations() {
        Integer[] values=new Integer[36];for(TaskConfiguration.Endpoint endpoint:backpack()){values[endpoint.slot]=privateCount(endpoint);}
        return Collections.unmodifiableList(new ArrayList<Integer>(java.util.Arrays.asList(values)));
    }
    private void verifyPendingEndpoints() {
        for(TaskConfiguration.Endpoint endpoint:new TaskConfiguration.Endpoint[]{intent.source,intent.target}) {
            Slot actual=slots.get(endpoint.physicalSlotId());boolean source=endpoint==intent.source;
            long count=source?intent.sourceBefore:intent.targetBefore,limit=source?intent.sourceLimit:intent.targetLimit;
            String item=count==0?null:intent.item;
            if(actual==null||actual.count!=count||actual.slotLimit!=limit||!java.util.Objects.equals(item,actual.item)) {
                throw new IllegalStateException("pending持久等待期间真实双端已改变，不执行旧意图");
            }
        }
    }
    private Map<String,Slot> logisticsHistory() {
        TaskSession session=registry.active();Map<String,Slot> history=new LinkedHashMap<String,Slot>();
        for(TaskConfiguration.Endpoint endpoint:configuration.bindingsFor(session.plan.steps.get(0).node.id,TaskConfiguration.Role.BACKPACK)) {
            WorkbenchTransaction.Stack initial=logisticsInitial.get(endpoint.slot);
            history.put(endpoint.physicalSlotId(),new Slot(endpoint,initial.item,initial.count,initial.slotLimit,initial.stackLimit));
        }
        int transferIndex=0,craftIndex=0,fluidIndex=0,confirmed=0;
        for(TaskSession.Record record:session.records()) {
            applyBackpackRecheck(history,session,confirmed++);
            List<WorkbenchTransaction.Stack> changedBag=null;
            if(record.action.kind==TaskSession.Kind.CRAFT){changedBag=workbenchReceipts.get(craftIndex++).after;}
            else if(record.action.kind==TaskSession.Kind.FLUID_TAKE||record.action.kind==TaskSession.Kind.FLUID_FEED||record.action.kind==TaskSession.Kind.FLUID_COLLECT){
                changedBag=fluidReceipts.get(fluidIndex++).backpackAfter;
            }
            if(changedBag!=null){
                for(TaskConfiguration.Endpoint endpoint:configuration.bindingsFor(session.plan.steps.get(record.action.stepIndex).node.id,TaskConfiguration.Role.BACKPACK)){
                    WorkbenchTransaction.Stack value=changedBag.get(endpoint.slot);
                    history.put(endpoint.physicalSlotId(),new Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit));
                }
                continue;
            }
            TransferReceipt receipt=receipts.get(transferIndex++);
            TransferIntent action=receipt.intent;
            if(!TaskRuntimeStore.machineEndpoint(configuration,action.source)) {
                history.put(action.source.physicalSlotId(),new Slot(action.source,receipt.sourceItemAfter,receipt.sourceAfter,(int)action.sourceLimit,64));
            }
            if(!TaskRuntimeStore.machineEndpoint(configuration,action.target)) {
                history.put(action.target.physicalSlotId(),new Slot(action.target,receipt.targetItemAfter,receipt.targetAfter,(int)action.targetLimit,64));
            }
        }
        applyBackpackRecheck(history,session,confirmed);
        return history;
    }
    private void applyBackpackRecheck(Map<String,Slot> history,TaskSession session,int confirmed) {
        List<WorkbenchTransaction.Stack> recheck = backpackRechecks.get(confirmed);
        if (recheck == null) { return; }
        history.values().removeIf(slot->slot.endpoint.location==TaskConfiguration.Location.BLOCK);
        for (TaskConfiguration.Endpoint endpoint : configuration.bindingsFor(session.plan.steps.get(0).node.id,TaskConfiguration.Role.BACKPACK)) {
            WorkbenchTransaction.Stack stack = recheck.get(endpoint.slot);
            history.put(endpoint.physicalSlotId(),new Slot(endpoint,stack.item,stack.count,stack.slotLimit,stack.stackLimit));
        }
    }
    private void acceptBackpackRecheck(TaskSession session) {
        Map<String,Slot> history = logisticsHistory();
        boolean changed = false;
        for (TaskConfiguration.Endpoint endpoint : backpack()) {
            String id = endpoint.physicalSlotId();
            Slot observed = slots.get(id);
            if (!sameInventoryValue(history.get(id),observed)) {
                if (session.ownedCarriers().containsKey(endpoint.slot)||session.sourcedFluidCarriers().containsKey(endpoint.slot)||session.productCarriers().containsKey(endpoint.slot)) {
                    throw new IllegalStateException("正在使用的流体载体槽已改变，需核对原载体");
                }
                changed = true;
            }
            expectedSlots.put(id,observed);
        }
        // 重新观测只替换此时的背包基线，之前已确认的动作及其回执仍按原顺序重放。
        for (Slot previous : history.values()) {
            if (previous.endpoint.location != TaskConfiguration.Location.BLOCK) { continue; }
            Slot current = slots.get(previous.endpoint.physicalSlotId());
            if (current != null && !sameInventoryValue(previous,current)) { changed = true; }
        }
        if (changed) { backpackRechecks.put(session.records().size(),logisticsBackpack()); }
        expectedSlots.putAll(slots);
    }
    private void reconcileLogistics() {
        TaskSession session=registry.active();batchFirstRecord=session.activeBatchFirstRecord();
        for(Slot expected:logisticsHistory().values()) {
            if(unstartedFluidBackpackRecheck&&expected.endpoint.location==TaskConfiguration.Location.PLAYER){continue;}
            Slot actual=slots.get(expected.endpoint.physicalSlotId());
            if(actual==null||actual.count!=expected.count||actual.slotLimit!=expected.slotLimit||!java.util.Objects.equals(actual.item,expected.item)) {
                throw new IllegalStateException("物流恢复背包或仓储与已确认真实搬运链不符");
            }
        }
        expectedSlots.putAll(slots);
    }
    private void logisticsRetry() {
        try{logisticsTick();}catch(Exception|LinkageError error){block("库存物流停止："+error.getMessage());}
    }
    private boolean backpackRootGoalsSatisfied(TaskSession session) {
        return backpackRootGoalsSatisfied(session,Collections.emptyMap());
    }
    private boolean backpackRootGoalsSatisfied(TaskSession session,Map<String,Long> observedFluids) {
        Map<String,Long> fluidNeeded=new LinkedHashMap<String,Long>();
        Map<String,Long> needed=new LinkedHashMap<String,Long>();
        for(ExecutionPlan.Step step:session.plan.steps){if(session.plan.roots.contains(step.node.id)){
            boolean fluid=step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
            if(fluid&&!observedFluids.containsKey(step.node.output)){return false;}
            Map<String,Long> goals=fluid?fluidNeeded:needed;
            goals.put(step.node.output,Math.addExact(amount(goals,step.node.output),step.node.target));
        }}
        if(needed.isEmpty()&&fluidNeeded.isEmpty()){return false;}
        for(TaskConfiguration.Endpoint endpoint:backpack()){
            Slot value=slots.get(endpoint.physicalSlotId());if(value.item!=null&&needed.containsKey(value.item)){
                needed.put(value.item,Math.max(0,needed.get(value.item)-value.count));
            }
        }
        for(long count:needed.values()){if(count>0){return false;}}
        for(Map.Entry<String,Long> goal:fluidNeeded.entrySet()){
            if(amount(observedFluids,goal.getKey())<goal.getValue()){return false;}
        }
        return true;
    }
    private void pauseForSatisfiedGoal(){
        TaskSession session=registry.active();stopAutomatic("目标已满足，保留原投料记录");
        if(session.state()!=TaskSession.State.PAUSED){session.pause();}
        freshGoalPauseWrite=true;phase=Phase.WRITE_CONFIRMED;currentAction="保存当前目标核对";submitWrite();
    }
    private void logisticsTick()throws Exception {
        TaskSession session=registry.active();
        if(!session.inventoryLogistics()||session.batch()==null||writing!=null||intent!=null){throw new IllegalStateException("物流当前批或文件屏障未就绪");}
        int node=session.plan.steps.get(session.stepIndex()).node.id;
        long remaining=session.remainingOutput();
        if(sequence<logisticsNextPoll){return;}
        verifyBackpack();
        if(session.backpackFluidSources()&&!session.sourcedFluidCarriers().isEmpty()){
            TaskSession.Pending material=session.sourcedFluidCarriers().values().iterator().next();
            transferFluid(automaticFluidBinding(material.fluidIdentity,TaskConfiguration.Role.INPUT),material.carrierSlot,material.amountMb);return;
        }
        if(configuredGoalSatisfied&&session.ownedCarriers().isEmpty()){pauseForSatisfiedGoal();return;}
        if(remaining==0) {if(automaticFluidOwned(true)){return;}logisticsDeposit();return;}
        if(!freshBatchSettlement&&session.sourceGoalCollection()&&collectGoalFromStorage(session,node,remaining)){return;}
        if(session.backpackFluid()&&!session.backpackItemOutput()&&automaticFluidCollect()){return;}
        if(!freshBatchSettlement&&session.backpackFluid()&&!session.backpackItemOutput()&&automaticBackpackFluidFeed()){return;}
        if(session.isWorkbenchNode(node)) {
            if(freshBatchSettlement){stopForUnconfirmedBatchOutput();return;}
            if(logisticsMaterialsUnscanned){startLogisticsScan(true);return;}
            WorkbenchPermit permit=automaticPermits.get(node);
            validatePermit(session.plan.steps.get(session.stepIndex()).node,permit);
            if (session.backpackOutput()) {
                List<Integer> grid = WorkbenchTransaction.selectGrid(permit.grid,permit.candidates,logisticsBackpack(),workbenchReservations(node));
                Map<String,Long> missing = new LinkedHashMap<String,Long>();
                for (int cell=0;cell<9;cell++) {
                    if (permit.grid.get(cell)!=null&&grid.get(cell)<0) { missing.merge(permit.grid.get(cell),1L,Long::sum); }
                }
                if (logisticsTake(node,missing)) { return; }
                craft(permit.recipeKey,permit.output,permit.target,permit.outputPerRun,permit.inputs,permit.grid,permit.station);
                return;
            }
            Map<String,Long> needed=new LinkedHashMap<String,Long>(session.inputRequirements(session.batch()));
            List<TaskSession.Record> records=session.records();
            for(TaskSession.Record record:records.subList(session.activeBatchFirstRecord(),records.size())){
                if(record.action.kind==TaskSession.Kind.TAKE){subtract(needed,record.action.item,record.action.count);}
            }
            if(!logisticsTakePreflight(needed)||logisticsTake(node,needed)){return;}
            craft(permit.recipeKey,permit.output,permit.target,permit.outputPerRun,permit.inputs,permit.grid,permit.station);
            return;
        }
        List<TaskConfiguration.Endpoint> outputs=configuration.physicalBindingsFor(node,TaskConfiguration.Role.OUTPUT);
        while(logisticsOutputIndex<outputs.size()) {
            TaskConfiguration.Endpoint endpoint=outputs.get(logisticsOutputIndex);
            currentAction="核对匹配产物";currentTarget=targetText(endpoint);
            if(!prepareAction(Collections.singletonList(endpoint),new Runnable(){@Override public void run(){logisticsRetry();}})){return;}
            verifyActionScope();Slot output=observe(endpoint);logisticsOutputIndex++;
            String wanted=session.plan.steps.get(session.stepIndex()).node.output;
            String detection=configuration.outputIdentity(node,wanted);
            // 玩家选择的异产物仅观察；既不收取，也不把它或被筛掉的原产物记为NEI目标。
            if(!wanted.equals(detection)){continue;}
            long reserved=freshBatchSettlement?0:stockReserved(endpoint,-1);
            long collectible=output.count-reserved;
            if(!wanted.equals(output.item)||collectible<=0){continue;}
            TaskConfiguration.Endpoint destination=logisticsCollectDestination(wanted,output.stackLimit);
            if(destination==null) {
                if (session.backpackOutput()) { throw new IllegalStateException("背包物品栏不足"); }
                Map<String,Long> ready=logisticsReadyDeposits();
                if(!ready.isEmpty()){logisticsOutputIndex=0;logisticsDeposit(ready);return;}
                throw new IllegalStateException("匹配产物无背包容量，且没有已收任务产物可先存放");
            }
            Slot target=slots.get(destination.physicalSlotId());
            long count=Math.min(remaining,Math.min(collectible,Math.min(target.slotLimit,Math.min(target.stackLimit,output.stackLimit))-target.count));
            if(count<=0){throw new IllegalStateException("匹配产物无合法背包容量");}
            logisticsOutputIndex=0;transfer(TaskSession.Kind.COLLECT,wanted,count,endpoint,destination);return;
        }
        logisticsOutputIndex=0;
        if(freshBatchSettlement){stopForUnconfirmedBatchOutput();return;}
        // 先收机器已有的匹配物品，确有缺口时才投入流体，避免满足目标后额外加工。
        if(session.backpackItemOutput()&&automaticBackpackFluidFeed()){return;}
        if(automaticFluidOwned(false)){return;}
        if(!session.backpackFluid()&&automaticFluidAcquire()){return;}
        MachineInputConfiguration machine=session.machineInputs().get(node);
        Map<String,Long> take=new LinkedHashMap<String,Long>(session.inputRequirements(session.batch()));
        Map<Integer,Long> fed=new LinkedHashMap<Integer,Long>();
        List<TaskSession.Record> records=session.records();
        for(int index=session.activeBatchFirstRecord();index<records.size();index++) {
            TaskSession.Pending action=records.get(index).action;
            if(action.kind==TaskSession.Kind.TAKE){subtract(take,action.item,action.count);}
            if(action.kind==TaskSession.Kind.FEED){Long old=fed.get(action.inputSlot);fed.put(action.inputSlot,Math.addExact(old==null?0:old,action.count));}
        }
        boolean needsFeed=false;
        for(Integer slot:machine==null?Collections.<Integer>emptySet():machine.materials.keySet()) {
            if(Math.multiplyExact(machine.actualQuantity(slot),session.deliveryRuns())>(fed.containsKey(slot)?fed.get(slot):0L)){needsFeed=true;}
        }
        if(!needsFeed){waitForLogisticsOutput();return;}
        if(logisticsMaterialsUnscanned){startLogisticsScan(true);return;}
        if (session.backpackOutput()) {
            feedFromBackpack(session, node, machine, fed);
            return;
        }
        if(!logisticsTakePreflight(take)){return;}
        if(logisticsTake(node,take)){return;}
        for(TaskConfiguration.Endpoint target:configuration.physicalBindingsFor(node,TaskConfiguration.Role.INPUT)) {
            long quota=Math.multiplyExact(machine.actualQuantity(target.slot),session.deliveryRuns());
            long done=fed.containsKey(target.slot)?fed.get(target.slot):0;
            if(done==quota){continue;}
            if(done!=0){throw new IllegalStateException("实际输入槽部分记录待核对，不补投");}
            String material=machine.materials.get(target.slot);
            for(TaskConfiguration.Endpoint source:backpack()) {
                Slot available=slots.get(source.physicalSlotId());
                if(material.equals(available.item)&&available.count-privateCount(source)>=quota) {
                    transfer(TaskSession.Kind.FEED,material,quota,source,target);return;
                }
            }
            throw new IllegalStateException("实际槽投料缺少单个非私人源栈，不能裁剪或补投");
        }
        waitForLogisticsOutput();
    }
    private void stopForUnconfirmedBatchOutput(){
        block("步骤 "+(registry.active().stepIndex()+1)+" 未读到当前配方所需产物；请检查机器内物料和运行状态，确认后重新开始");
    }
    private void feedFromBackpack(TaskSession session,int node,MachineInputConfiguration machine,Map<Integer,Long> fed) {
        for (TaskConfiguration.Endpoint target : configuration.physicalBindingsFor(node,TaskConfiguration.Role.INPUT)) {
            String material = machine.materials.get(target.slot);
            long remaining = Math.multiplyExact(machine.actualQuantity(target.slot),session.deliveryRuns())-fed.getOrDefault(target.slot,0L);
            if (remaining == 0) { continue; }
            for (TaskConfiguration.Endpoint source : backpack()) {
                Slot current = slots.get(source.physicalSlotId());
                long available = current.count - stockReserved(source,node);
                if (material.equals(current.item) && available > 0 && !session.ownedCarriers().containsKey(source.slot)&&!session.productCarriers().containsKey(source.slot)&&!session.sourcedFluidCarriers().containsKey(source.slot)) {
                    transfer(TaskSession.Kind.FEED,material,Math.min(available,remaining),source,target);
                    return;
                }
            }
            // 只为当前输入槽取实际缺口，前一槽用完即可释放背包空间。
            logisticsTake(node,Collections.singletonMap(material,remaining));
            return;
        }
        waitForLogisticsOutput();
    }
    private boolean collectGoalFromStorage(TaskSession session,int node,long remaining)throws Exception {
        String wanted=session.plan.steps.get(session.stepIndex()).node.output;
        for(TaskConfiguration.Endpoint source:configuration.physicalBindingsFor(node,TaskConfiguration.Role.SOURCE)){
            // 本次扫描仅筛选行走候选；匹配来源仍须到站重新读取并核权限，不能用旧观察授搬运。
            Slot planned=slots.get(source.physicalSlotId());
            if(planned==null||!wanted.equals(planned.item)||planned.count<=0){continue;}
            currentAction="核对已有产物";currentTarget=targetText(source);
            if(!prepareAction(Collections.singletonList(source),()->logisticsRetry())){return true;}
            verifyActionScope();Slot value=observe(source);
            long available=value.count-stockReserved(source,node);
            if(!wanted.equals(value.item)||available<=0){continue;}
            TaskConfiguration.Endpoint destination=firstDestination(wanted);Slot target=slots.get(destination.physicalSlotId());
            long count=Math.min(remaining,Math.min(available,Math.min(target.slotLimit,Math.min(target.stackLimit,value.stackLimit))-target.count));
            if(count<=0){throw new IllegalStateException("已有产物缺少背包接收空间");}
            transfer(TaskSession.Kind.SOURCE_COLLECT,wanted,count,source,destination);return true;
        }
        return false;
    }
    private Map<String,Long> backpackFluidFeedRemaining(){
        TaskSession session=registry.active();
        Map<String,Long> remaining=new LinkedHashMap<String,Long>(session.fluidInputRequirements(session.batch()));
        for(TaskSession.Record record:session.records().subList(session.activeBatchFirstRecord(),session.records().size())){
            if(record.action.kind==TaskSession.Kind.FLUID_FEED){subtract(remaining,record.action.fluidIdentity,record.action.amountMb);}
        }
        return remaining;
    }
    /** 分帧比较当前材料的可用容器，沿确认记录逐件补足本批流体。 */
    private boolean automaticBackpackFluidFeed()throws Exception {
        TaskSession session=registry.active();
        List<Map.Entry<String,Long>> needs=new ArrayList<Map.Entry<String,Long>>();
        for(Map.Entry<String,Long> need:backpackFluidFeedRemaining().entrySet()){if(need.getValue()>0){needs.add(need);}}
        if(!needs.equals(backpackFeedNeeds)){
            backpackFeedNeeds=needs;backpackFeedNeed=0;backpackFeedSlot=0;
            backpackFeedEndpoint=null;backpackFeedSelection=null;
        }
        List<TaskConfiguration.Endpoint> candidates=backpack();
        for(;backpackFeedNeed<needs.size();backpackFeedNeed++,backpackFeedSlot=0){
            Map.Entry<String,Long> need=needs.get(backpackFeedNeed);
            TaskConfiguration.FluidBinding binding=automaticFluidBinding(need.getKey(),TaskConfiguration.Role.INPUT);
            TaskConfiguration.Endpoint position=fluidPosition(binding);currentAction="投流体";currentTarget=targetText(position);
            if(!prepareAction(Collections.singletonList(position),()->{
                try{automaticBackpackFluidFeed();}catch(Exception|LinkageError error){block("背包流体投入停止："+error.getMessage());}
            })){return true;}
            verifyActionScope();int maximum=(int)Math.min(Integer.MAX_VALUE,need.getValue());
            while(backpackFeedSlot<candidates.size()){
                TaskConfiguration.Endpoint endpoint=candidates.get(backpackFeedSlot++);
                Slot value=slots.get(endpoint.physicalSlotId());
                if(value.count<1||privateCount(endpoint)!=0||session.sourcedFluidCarriers().containsKey(endpoint.slot)){continue;}
                TaskSession.Pending product=session.productCarriers().get(endpoint.slot);
                // 自产物和不符依赖的满容器不能遮住背包中仍可用的材料。
                if(product!=null&&(!session.backpackFluidChain()||product.stepIndex>=session.stepIndex()
                        ||!session.plan.steps.get(session.stepIndex()).node.dependencies.contains(session.plan.steps.get(product.stepIndex).node.id)
                        ||!product.fluidIdentity.equals(need.getKey())||product.amountMb>maximum&&!session.partialFluidProducts())){continue;}
                FluidCarrierSelection selected=ports.inspectFilledFluidCarrierAmount(endpoint,need.getKey(),maximum,episode);
                if(selected==null){return true;}
                if(selected.amountMb>maximum||!selected.empty.item.equals(value.item)||selected.empty.stackLimit!=value.stackLimit){
                    throw new IllegalStateException("背包满载材料与正规整件流体或剩余投入不符");
                }
                // 比较单件原始余量，不能拿被需求截断后的投入量排序。
                if(backpackFeedSelection==null||selected.containedAmountMb<backpackFeedSelection.containedAmountMb){
                    backpackFeedEndpoint=endpoint;backpackFeedSelection=selected;
                }
                return true;
            }
            if(backpackFeedSelection!=null){
                verifyBackpack();
                transferFluid(binding,backpackFeedEndpoint.slot,backpackFeedSelection.amountMb);
                backpackFeedNeeds=null;backpackFeedEndpoint=null;backpackFeedSelection=null;
                return true;
            }
        }
        backpackFeedNeeds=null;
        // 先检查所有预装材料；另一种流体的满容器可能释放取料所需的唯一空容器。
        if(!needs.isEmpty()){
            Map.Entry<String,Long> need=needs.get(0);
            if(session.backpackFluidSources()){return automaticBackpackFluidSource(need.getKey(),(int)Math.min(Integer.MAX_VALUE,need.getValue()));}
            throw new IllegalStateException("背包缺少可精确取用的流体材料或容器结果空间");
        }
        return false;
    }
    /** 每次只核一个来源；不同侧面的观察不相加，已取材料先沿原记录完成卸液。 */
    private boolean automaticBackpackFluidSource(String identity,int maximum)throws Exception {
        TaskSession session=registry.active();int node=session.plan.steps.get(session.stepIndex()).node.id;
        String key="backpack:"+node+":"+session.generation()+":"+session.activeBatchFirstRecord()+":"+identity+":"+maximum;
        if(!key.equals(automaticFluidSourceKey)){automaticFluidSourceKey=key;automaticFluidSourceIndex=0;}
        List<TaskConfiguration.FluidBinding> sources=new ArrayList<TaskConfiguration.FluidBinding>();
        for(TaskConfiguration.FluidBinding binding:configuration.fluidBindings){
            if(binding.stepNodeId==node&&binding.role==TaskConfiguration.Role.SOURCE&&identity.equals(binding.fluidIdentity)){sources.add(binding);}
        }
        if(automaticFluidSourceIndex>=sources.size()){throw new IllegalStateException("已配置流体来源不足正规整件材料，不重复取液或合并侧面存量");}
        TaskConfiguration.FluidBinding binding=sources.get(automaticFluidSourceIndex);
        TaskConfiguration.Endpoint position=fluidPosition(binding);currentAction="核对流体来源";currentTarget=targetText(position);
        if(!prepareAction(Collections.singletonList(position),()->{
            try{automaticBackpackFluidSource(identity,maximum);}catch(Exception|LinkageError error){block("背包流体取料停止："+error.getMessage());}
        })){return true;}
        verifyActionScope();
        org.betterautosteve.inventory.GenericFluidPort.Observation observation=ports.readFluid(binding,episode);
        if(observation==null||!binding.address.toData().equals(observation.address.toData())){throw new IllegalStateException("流体来源观察与已配端口不符");}
        long available=0;
        for(org.betterautosteve.inventory.GenericFluidPort.Tank tank:observation.tanks){
            if(identity.equals(tank.identity)){available=Math.addExact(available,(long)tank.amountMb);}
        }
        if(available>0){
            boolean container=false;
            int bestSlot=-1,bestInitial=-1,bestAmount=0;
            for(TaskConfiguration.Endpoint endpoint:backpack()){
                Slot value=slots.get(endpoint.physicalSlotId());
                if(value.count<1||privateCount(endpoint)!=0||session.productCarriers().containsKey(endpoint.slot)||session.sourcedFluidCarriers().containsKey(endpoint.slot)){continue;}
                FluidCarrierSelection selected=ports.inspectFluidCarrierAmount(endpoint,identity,(int)Math.min(maximum,available),episode);
                if(selected==null){continue;}
                if(selected.amountMb>maximum||!selected.empty.item.equals(value.item)||selected.empty.stackLimit!=value.stackLimit){
                    throw new IllegalStateException("来源取液的正规容器与当前背包或剩余额度不符");
                }
                container=true;
                if(selected.amountMb>available){continue;}
                if(selected.initialMb>bestInitial){
                    bestSlot=endpoint.slot;bestInitial=selected.initialMb;bestAmount=selected.amountMb;
                }
            }
            if(bestSlot>=0){verifyBackpack();transferFluid(binding,bestSlot,bestAmount);return true;}
            if(!container&&available>=maximum){throw new IllegalStateException("背包缺少可精确装液的空容器或结果空间");}
        }
        automaticFluidSourceIndex++;reason="当前流体来源不足整件材料，核对下一已配来源";return true;
    }
    /** 到站后读取罐体与正规容器，按接口支持的精确数量收液。 */
    private boolean automaticFluidCollect()throws Exception {
        TaskSession session=registry.active();int node=session.plan.steps.get(session.stepIndex()).node.id;
        for(TaskConfiguration.FluidBinding binding:configuration.fluidBindings){
            if(binding.stepNodeId!=node||binding.role!=TaskConfiguration.Role.OUTPUT){continue;}
            TaskConfiguration.Endpoint position=fluidPosition(binding);
            currentAction="核对流体产物";currentTarget=targetText(position);
            if(!prepareAction(Collections.singletonList(position),()->{
                try{automaticFluidCollect();}catch(Exception|LinkageError error){block("背包流体收货停止："+error.getMessage());}
            })){return true;}
            verifyActionScope();
            org.betterautosteve.inventory.GenericFluidPort.Observation observation=ports.readFluid(binding,episode);
            if(observation==null||!observation.address.toData().equals(binding.address.toData())){throw new IllegalStateException("流体输出观察与配置端口不符");}
            long available=0;
            for(org.betterautosteve.inventory.GenericFluidPort.Tank tank:observation.tanks){
                if(binding.fluidIdentity.equals(tank.identity)){available=Math.addExact(available,(long)tank.amountMb);}
            }
            if(available==0){continue;}
            int maximum=(int)Math.min(Integer.MAX_VALUE,session.remainingOutput());
            boolean usable=false;
            int bestSlot=-1,bestInitial=-1,bestAmount=0;
            for(TaskConfiguration.Endpoint endpoint:backpack()){
                Slot value=slots.get(endpoint.physicalSlotId());
                if(value.count<1||privateCount(endpoint)!=0||session.productCarriers().containsKey(endpoint.slot)||session.sourcedFluidCarriers().containsKey(endpoint.slot)){continue;}
                FluidCarrierSelection selected=ports.inspectFluidCarrierAmount(endpoint,binding.fluidIdentity,(int)Math.min(maximum,available),episode);
                if(selected==null){continue;}
                if(selected.amountMb>maximum||!selected.empty.item.equals(value.item)||selected.empty.stackLimit!=value.stackLimit){
                    throw new IllegalStateException("流体产物容器选择与当前完整背包或剩余额度不符");
                }
                usable=true;
                if(selected.amountMb>available){continue;}
                if(selected.initialMb>bestInitial){
                    bestSlot=endpoint.slot;bestInitial=selected.initialMb;bestAmount=selected.amountMb;
                }
            }
            if(bestSlot>=0){verifyBackpack();transferFluid(binding,bestSlot,bestAmount);return true;}
            if(!usable){
                // 可投满载材料可能释放原槽空容器；不因先看到产物而阻断合法容器复用。
                for(long pending:backpackFluidFeedRemaining().values()){if(pending>0){return false;}}
                throw new IllegalStateException("背包缺少可精确装液的空容器或结果空间");
            }
        }
        // 输出不足一整件时只等待；沿用本批已确认投料，不重新补投。
        return false;
    }
    /** 先闭合已取得载体；满载只沿原联合事实卸液，空载体不能遗留到finish。 */
    private boolean automaticFluidOwned(boolean finish)throws Exception {
        TaskSession session=registry.active();
        if(!session.carrierLifecycle()||session.ownedCarriers().isEmpty()){return false;}
        int slot=session.ownedCarriers().keySet().iterator().next();TaskSession.Pending filled=null,lastTake=null;
        for(TaskSession.Record record:session.records().subList(session.activeBatchFirstRecord(),session.records().size())){
            TaskSession.Pending action=record.action;
            if(action.kind==TaskSession.Kind.CARRIER_TAKE&&action.inputSlot==slot){filled=null;lastTake=null;}
            else if(action.carrierSlot==slot&&action.kind==TaskSession.Kind.FLUID_TAKE){filled=action;lastTake=action;}
            else if(action.carrierSlot==slot&&action.kind==TaskSession.Kind.FLUID_FEED){filled=null;}
        }
        if(session.carrierFilled(slot)){
            if(filled==null){throw new IllegalStateException("满载体缺少本批已确认流体事实");}
            transferFluid(automaticFluidBinding(filled.fluidIdentity,TaskConfiguration.Role.INPUT),slot,filled.amountMb);return true;
        }
        Map<String,Long> remaining=automaticFluidRemaining();
        if(!finish&&!remaining.isEmpty()){
            String identity=remaining.keySet().iterator().next();long needed=remaining.get(identity);
            int amount=automaticCarrierSlot==slot&&identity.equals(automaticCarrierFluid)?automaticCarrierAmount:
                    lastTake!=null&&identity.equals(lastTake.fluidIdentity)?lastTake.amountMb:0;
            if(amount>0&&amount<=needed&&automaticFluidShortage==null){
                automaticFluidSource(slot,identity,amount,needed);return true;
            }
        }
        // 恢复后的刚借空载体没有容量提案时，先沿持久原槽归还，再正规重新选择。
        automaticCarrierSlot=-1;automaticCarrierAmount=0;automaticCarrierFluid=null;
        returnFluidCarrier(slot);return true;
    }
    private Map<String,Long> automaticFluidRemaining(){
        TaskSession session=registry.active();Map<String,Long> remaining=new LinkedHashMap<String,Long>(session.fluidInputRequirements(session.batch()));
        for(TaskSession.Record record:session.records().subList(session.activeBatchFirstRecord(),session.records().size())){
            if(record.action.kind==TaskSession.Kind.FLUID_TAKE){subtract(remaining,record.action.fluidIdentity,record.action.amountMb);}
        }
        java.util.Iterator<Map.Entry<String,Long>> iterator=remaining.entrySet().iterator();
        while(iterator.hasNext()){if(iterator.next().getValue()==0){iterator.remove();}}
        return remaining;
    }
    private TaskConfiguration.FluidBinding automaticFluidBinding(String identity,TaskConfiguration.Role role){
        int node=registry.active().plan.steps.get(registry.active().stepIndex()).node.id;
        for(TaskConfiguration.FluidBinding binding:configuration.fluidBindings){
            if(binding.stepNodeId==node&&binding.role==role&&binding.fluidIdentity.equals(identity)){return binding;}
        }
        throw new IllegalStateException("当前流体缺少明确的"+role+"侧面");
    }
    /** 一次只读一个已配SOURCE，不跨面累加库存；实际联合动作会再次核全端口。 */
    private void automaticFluidSource(int carrierSlot,String identity,int amountMb,long needed)throws Exception {
        TaskSession session=registry.active();int node=session.plan.steps.get(session.stepIndex()).node.id;
        String key=node+":"+session.generation()+":"+session.activeBatchFirstRecord()+":"+identity+":"+needed;
        if(!key.equals(automaticFluidSourceKey)){automaticFluidSourceKey=key;automaticFluidSourceIndex=0;}
        List<TaskConfiguration.FluidBinding> sources=new ArrayList<TaskConfiguration.FluidBinding>();
        for(TaskConfiguration.FluidBinding binding:configuration.fluidBindings){if(binding.stepNodeId==node&&binding.role==TaskConfiguration.Role.SOURCE&&binding.fluidIdentity.equals(identity)){sources.add(binding);}}
        if(automaticFluidSourceIndex>=sources.size()){
            automaticFluidShortage="全部已配流体来源均不足一件"+amountMb+"mB载体；已停止新取液，不重复巡回";
            returnFluidCarrier(carrierSlot);return;
        }
        TaskConfiguration.FluidBinding binding=sources.get(automaticFluidSourceIndex);
        currentAction="核对共享流体来源";currentTarget=targetText(fluidPosition(binding));
        if(!prepareAction(Collections.singletonList(fluidPosition(binding)),()->{
            try{automaticFluidSource(carrierSlot,identity,amountMb,needed);}
            catch(Exception|LinkageError error){block("共享流体来源核对停止："+error.getMessage());}
        })){return;}
        verifyActionScope();
        org.betterautosteve.inventory.GenericFluidPort.Observation observation=ports.readFluid(binding,episode);
        if(observation==null||!binding.address.toData().equals(observation.address.toData())){throw new IllegalStateException("共享流体来源观察不属于当前完整侧面");}
        verifyActionScope();
        long available=0;
        for(org.betterautosteve.inventory.GenericFluidPort.Tank tank:observation.tanks){
            if(identity.equals(tank.identity)){available=Math.addExact(available,tank.amountMb);}
        }
        if(available<amountMb){automaticFluidSourceIndex++;reason="当前共享流体来源不足整件载体量；核下一已配来源";return;}
        // 有量来源在准备读取超时后仍须重读；取液确认会改变剩余量身份，届时才重新选择来源。
        transferFluid(binding,carrierSlot,amountMb);
    }
    /** 每tick最多正规检查一个仓储槽；不远读、不硬编码容器容量、不移动玩家private物。 */
    private boolean automaticFluidAcquire()throws Exception {
        TaskSession session=registry.active();Map<String,Long> remaining=automaticFluidRemaining();
        if(remaining.isEmpty()){return false;}
        if(automaticFluidShortage!=null){throw new IllegalStateException(automaticFluidShortage);}
        if(!session.carrierLifecycle()){throw new IllegalStateException("自动流体必须使用独占载体生命周期");}
        if(logisticsMaterialsUnscanned){startLogisticsScan(true);return true;}
        String identity=remaining.keySet().iterator().next();long needed=remaining.get(identity);
        int node=session.plan.steps.get(session.stepIndex()).node.id;
        String key=node+":"+session.generation()+":"+session.activeBatchFirstRecord()+":"+identity+":"+needed;
        if(!key.equals(automaticCarrierSearchKey)){automaticCarrierSearchKey=key;automaticCarrierSearchIndex=0;}
        List<TaskConfiguration.Endpoint> sources=configuration.physicalBindingsFor(node,TaskConfiguration.Role.SOURCE);
        java.util.Set<String> seen=new java.util.HashSet<String>();
        for(int index=0;index<automaticCarrierSearchIndex&&index<sources.size();index++){seen.add(sources.get(index).physicalSlotId());}
        while(automaticCarrierSearchIndex<sources.size()){
            TaskConfiguration.Endpoint source=sources.get(automaticCarrierSearchIndex);
            if(!seen.add(source.physicalSlotId())){automaticCarrierSearchIndex++;continue;}
            Slot value=slots.get(source.physicalSlotId());
            if(value==null||value.item==null||value.count==0){automaticCarrierSearchIndex++;continue;}
            currentAction="选择共享流体载体";currentTarget=targetText(source);
            if(!prepareAction(Collections.singletonList(source),()->{
                try{automaticFluidAcquire();}
                catch(Exception|LinkageError error){block("共享流体载体选择停止："+error.getMessage());}
            })){return true;}
            verifyActionScope();
            FluidCarrierSelection selected=ports.inspectFluidCarrierAmount(source,identity,(int)Math.min(Integer.MAX_VALUE,needed),episode);
            verifyActionScope();automaticCarrierSearchIndex++;
            if(selected==null){reason="当前仓储槽不是适用整件载体，继续有界选择";return true;}
            Slot actual=slots.get(source.physicalSlotId());
            if(selected.amountMb>needed||!selected.empty.item.equals(actual.item)||selected.empty.stackLimit!=actual.stackLimit){throw new IllegalStateException("载体容量选择与当前完整来源不符");}
            int slot=-1;for(TaskConfiguration.Endpoint candidate:backpack()){
                Slot bag=slots.get(candidate.physicalSlotId());if(bag.count==0&&privateCount(candidate)==0&&!session.ownedCarriers().containsKey(candidate.slot)){slot=candidate.slot;break;}
            }
            if(slot<0){throw new IllegalStateException("流体载体没有独占非private空背包槽");}
            automaticCarrierSlot=slot;automaticCarrierAmount=selected.amountMb;automaticCarrierFluid=identity;
            acquireFluidCarrier(source,slot,identity,selected.amountMb);return true;
        }
        throw new IllegalStateException("共享仓储没有可完整借还且不超过剩余"+needed+"mB的正规载体；不使用部分桶或私人物品");
    }
    /** 其它终端或尚未消费的下游现货不可重复分配；本任务真实TAKE后才减少预留。 */
    private long stockReserved(TaskConfiguration.Endpoint endpoint,int allowedNode){
        TaskSession active=registry.active();StockPlan decision=active.stockPlan();if(decision==null){return 0;}
        String id=endpoint.physicalSlotId();long reserved=decision.goalReserved.getOrDefault(id,0L);
        if (active.backpackOutput() && endpoint.location==TaskConfiguration.Location.PLAYER) {
            Slot current = slots.get(id);
            int activeIndex = active.stepIndex();
            if (!java.util.Objects.equals(logisticsInitial.get(endpoint.slot).item,current.item)) { return 0; }
            for (int index=activeIndex+1;index<active.plan.steps.size();index++) {
                int future = active.plan.steps.get(index).node.id;
                if (future!=allowedNode) { reserved += decision.allocations.getOrDefault(future,Collections.emptyMap()).getOrDefault(id,0L); }
            }
            return reserved;
        }
        Map<String,Integer> actionNodes=new LinkedHashMap<String,Integer>();
        for(TaskSession.Record record:active.records()){actionNodes.put(record.action.actionId,active.plan.steps.get(record.action.stepIndex).node.id);}
        Map<Integer,Long> consumed=new LinkedHashMap<Integer,Long>();
        for(TransferReceipt receipt:receipts){if(receipt.intent.kind==TaskSession.Kind.TAKE&&receipt.intent.source.physicalSlotId().equals(id)){
            Integer node=actionNodes.get(receipt.intent.actionId);if(node!=null){consumed.put(node,Math.addExact(consumed.containsKey(node)?consumed.get(node):0L,receipt.intent.count));}
        }}
        for(Map.Entry<Integer,Map<String,Long>> entry:decision.allocations.entrySet()){
            if(entry.getKey()==allowedNode){continue;}
            long remaining=entry.getValue().containsKey(id)?entry.getValue().get(id):0L;
            remaining=Math.max(0,remaining-(consumed.containsKey(entry.getKey())?consumed.get(entry.getKey()):0L));
            reserved=Math.addExact(reserved,remaining);
        }
        return reserved;
    }
    private List<Integer> workbenchReservations(int node) {
        List<Integer> reserved = new ArrayList<Integer>(Collections.nCopies(36,0));
        for (TaskConfiguration.Endpoint endpoint : backpack()) {
            Slot slot = slots.get(endpoint.physicalSlotId());
            reserved.set(endpoint.slot,(int)Math.min(slot.count,stockReserved(endpoint,node)));
        }
        return reserved;
    }
    private boolean logisticsTake(int node,Map<String,Long> needed) {
        for(Map.Entry<String,Long> need:needed.entrySet()) {
            if(need.getValue()==0){continue;}
            for(TaskConfiguration.Endpoint source:configuration.physicalBindingsFor(node,TaskConfiguration.Role.SOURCE)) {
                Slot available=slots.get(source.physicalSlotId());long usable=available.count-stockReserved(source,node);if(!need.getKey().equals(available.item)||usable<=0){continue;}
                TaskConfiguration.Endpoint target=firstDestination(need.getKey());Slot destination=slots.get(target.physicalSlotId());
                long count=Math.min(need.getValue(),Math.min(usable,Math.min(destination.slotLimit,available.stackLimit)-destination.count));
                if(count>0){transfer(TaskSession.Kind.TAKE,need.getKey(),count,source,target);return true;}
            }
            if (registry.active().backpackOutput()) { missingMaterials=Collections.singletonMap(need.getKey(),need.getValue()); }
            throw new IllegalStateException("来源实际材料不足，停止新动作");
        }
        return false;
    }
    private void waitForLogisticsOutput() {
        currentAction="等待产物";currentTarget="";reason="等待产物；已记录投料不会因输入变空而重投";
        TaskSession session=registry.active();org.betterautosteve.plan.ExecutionPlan.Node node=session.plan.steps.get(session.stepIndex()).node;
        if(!node.output.equals(configuration.outputIdentity(node.id,node.output))){
            reason="等待产物；当前检测物品与配方产物不同，仅观察、不搬走，原目标尚未满足；已记录投料不会重投";
        }
        logisticsNextPoll=progressAdd(sequence,20);
    }
    private boolean logisticsTakePreflight(Map<String,Long> needed) {
        TaskSession session=registry.active();int node=session.plan.steps.get(session.stepIndex()).node.id;
        Map<String,Long> supply=new LinkedHashMap<String,Long>();
        for(TaskConfiguration.Endpoint source:configuration.physicalBindingsFor(node,TaskConfiguration.Role.SOURCE)) {
            Slot value=slots.get(source.physicalSlotId());if(value.item!=null){supply.put(value.item,Math.addExact(amount(supply,value.item),Math.max(0,value.count-stockReserved(source,node))));}
        }
        Map<String,Long> missing=new LinkedHashMap<String,Long>();
        for(Map.Entry<String,Long> entry:needed.entrySet()) {
            long count=entry.getValue()-amount(supply,entry.getKey());if(count>0){missing.put(entry.getKey(),count);}
        }
        if(!missing.isEmpty()){missingMaterials=Collections.unmodifiableMap(missing);block("来源材料不足；停止新动作，不重复巡回");return false;}
        if (session.backpackOutput()) { return true; }
        List<InventoryCapacity.Slot> bag=new ArrayList<InventoryCapacity.Slot>();
        for(TaskConfiguration.Endpoint endpoint:backpack()) {
            Slot value=slots.get(endpoint.physicalSlotId());boolean carrier=session.ownedCarriers().containsKey(endpoint.slot);
            bag.add(new InventoryCapacity.Slot(value.item==null?null:new InventoryCapacity.Item(value.item,value.stackLimit),value.count,
                    carrier?value.count:value.slotLimit,carrier?value.count:privateCount(endpoint)));
        }
        List<InventoryCapacity.Operation> operations=new ArrayList<InventoryCapacity.Operation>();
        for(Map.Entry<String,Long> entry:needed.entrySet()){if(entry.getValue()>0){operations.add(InventoryCapacity.Operation.add(item(entry.getKey()),entry.getValue()));}}
        InventoryCapacity.Result loaded=InventoryCapacity.simulate(bag,operations);
        if(!loaded.fits){block("实际整批取料容量不足");return false;}
        MachineInputConfiguration machine=session.machineInputs().get(node);
        Map<Integer,Long> already=new LinkedHashMap<Integer,Long>();List<TaskSession.Record> records=session.records();
        for(int index=session.activeBatchFirstRecord();index<records.size();index++) {
            TaskSession.Pending action=records.get(index).action;if(action.kind==TaskSession.Kind.FEED){already.put(action.inputSlot,action.count);}
        }
        List<InventoryCapacity.Operation> afterFeed=new ArrayList<InventoryCapacity.Operation>();
        Map<String,Long> remove=new LinkedHashMap<String,Long>();
        if(session.isWorkbenchNode(node)) {
            remove.putAll(session.batch().inputs);
        } else for(TaskConfiguration.Endpoint target:configuration.physicalBindingsFor(node,TaskConfiguration.Role.INPUT)) {
            if(already.containsKey(target.slot)){continue;}
            String material=machine.materials.get(target.slot);long count=Math.multiplyExact(machine.actualQuantity(target.slot),session.deliveryRuns());
            if(count==0){continue;}Slot input=slots.get(target.physicalSlotId());
            if(input.item!=null&&!material.equals(input.item)||count>Math.min(input.slotLimit,item(material).stackLimit)-input.count) {
                block("实际输入槽身份或整批容量不足；未先取料");return false;
            }
            boolean source=false;
            for(InventoryCapacity.Slot slot:loaded.slots){if(slot.item!=null&&material.equals(slot.item.identity)&&slot.count-slot.reserved>=count){source=true;break;}}
            if(!source){block("实际槽投料缺少单一非私人源栈容量；未先取料");return false;}
            remove.put(material,Math.addExact(amount(remove,material),count));
        }
        for(int index=0;index<loaded.slots.size();index++) {
            InventoryCapacity.Slot slot=loaded.slots.get(index);long amount=slot.item==null?0:amount(remove,slot.item.identity);
            long count=Math.min(amount,slot.count-slot.reserved);
            if(count>0){afterFeed.add(InventoryCapacity.Operation.remove(index,slot.item,(int)count));subtract(remove,slot.item.identity,count);}
        }
        long output=session.remainingOutput();if(output>0){afterFeed.add(InventoryCapacity.Operation.add(item(session.plan.steps.get(session.stepIndex()).node.output),output));}
        if(!InventoryCapacity.simulate(loaded.slots,afterFeed).fits){block("实际取投后整批产物背包容量不足");return false;}
        return true;
    }
    private void logisticsDeposit()throws Exception {
        TaskSession session=registry.active();Map<String,Long> remaining=session.remainingDeposits();
        if(remaining.isEmpty()){finishBatch();return;}
        logisticsDeposit(remaining);
    }
    private Map<String,Long> logisticsReadyDeposits() {
        TaskSession session=registry.active();Map<String,Long> ready=new LinkedHashMap<String,Long>();
        List<TaskSession.Record> records=session.records();
        for(int index=session.activeBatchFirstRecord();index<records.size();index++) {
            TaskSession.Pending action=records.get(index).action;
            if(action.kind==TaskSession.Kind.COLLECT||action.kind==TaskSession.Kind.RETURN) {
                ready.put(action.item,Math.addExact(amount(ready,action.item),action.count));
            }else if(action.kind==TaskSession.Kind.DEPOSIT) {
                long count=amount(ready,action.item)-action.count;
                if(count<0){throw new IllegalStateException("已收可存货物账本不守恒");}ready.put(action.item,count);
            }
        }
        java.util.Iterator<Map.Entry<String,Long>> iterator=ready.entrySet().iterator();
        while(iterator.hasNext()){if(iterator.next().getValue()==0){iterator.remove();}}
        return ready;
    }
    private TaskConfiguration.Endpoint logisticsCollectDestination(String item,int stackLimit) {
        for(int pass=0;pass<2;pass++) {
            for(TaskConfiguration.Endpoint endpoint:backpack()) {
                Slot slot=slots.get(endpoint.physicalSlotId());
                if(!registry.active().ownedCarriers().containsKey(endpoint.slot)&&!registry.active().productCarriers().containsKey(endpoint.slot)&&!registry.active().sourcedFluidCarriers().containsKey(endpoint.slot)&&(pass==0?item.equals(slot.item):slot.item==null)&&slot.count<Math.min(slot.slotLimit,Math.min(slot.stackLimit,stackLimit))) {return endpoint;}
            }
        }
        return null;
    }
    private void logisticsDeposit(Map<String,Long> remaining)throws Exception {
        TaskSession session=registry.active();
        // 巡回观察只选择本次要靠近的已配容器；实际选槽和权限必须到站重核。
        for(Map.Entry<String,Long> entry:remaining.entrySet()){
            DepositSelection selection=logisticsDepositSelection(session,entry.getKey());
            for(int pass=0;pass<2;pass++){
                for(TaskConfiguration.Endpoint source:backpack()){
                    Slot from=slots.get(source.physicalSlotId());if(!entry.getKey().equals(from.item)||from.count<=privateCount(source)){continue;}
                    for(TaskConfiguration.Endpoint destination:selection.destinations){
                        Slot target=slots.get(destination.physicalSlotId());
                        if((pass==0?entry.getKey().equals(target.item):target.item==null)&&transferCapacity(from,target)>target.count){
                            logisticsDepositAt(Collections.unmodifiableMap(new LinkedHashMap<String,Long>(remaining)),destination);return;
                        }
                    }
                }
            }
        }
        throw new IllegalStateException("任务货物缺合法非私人来源或配置去向容量");
    }
    private DepositSelection logisticsDepositSelection(TaskSession session,String item){
        ExecutionPlan.Node node=session.plan.steps.get(session.stepIndex()).node;
        if(session.stockPlan()!=null&&node.output.equals(item)){
            List<StockPlan.Handoff> handoffs=session.stockPlan().handoffs(node.id);
            if(!handoffs.isEmpty()){
                // 从已确认存放回执扣减配额，跨批和恢复时也不会重复占用交接槽。
                Set<String> actionIds=new HashSet<String>();
                for(TaskSession.Record record:session.records()){
                    TaskSession.Pending action=record.action;
                    if(action.stepIndex==session.stepIndex()&&action.kind==TaskSession.Kind.DEPOSIT&&item.equals(action.item)){
                        actionIds.add(action.actionId);
                    }
                }
                Map<String,Long> delivered=new LinkedHashMap<String,Long>();
                for(TransferReceipt receipt:receipts){
                    if(actionIds.contains(receipt.intent.actionId)){
                        String id=receipt.intent.target.physicalSlotId();
                        delivered.put(id,Math.addExact(amount(delivered,id),receipt.intent.count));
                    }
                }
                for(StockPlan.Handoff handoff:handoffs){
                    long remaining=handoff.count;
                    Set<String> usedSlots=new HashSet<String>();
                    for(TaskConfiguration.Endpoint endpoint:handoff.destinations){
                        String id=endpoint.physicalSlotId();
                        if(!usedSlots.add(id)){continue;}
                        long used=Math.min(remaining,amount(delivered,id));
                        remaining-=used;
                        if(used>0){subtract(delivered,id,used);}
                        if(remaining==0){break;}
                    }
                    if(remaining>0){return new DepositSelection(handoff.destinations,remaining);}
                }
            }
        }
        return new DepositSelection(configuration.bindingsFor(node.id,TaskConfiguration.Role.DEPOSIT),Long.MAX_VALUE);
    }
    private static final class DepositSelection {
        final List<TaskConfiguration.Endpoint> destinations;
        final long limit;
        DepositSelection(List<TaskConfiguration.Endpoint> destinations,long limit){
            this.destinations=destinations;
            this.limit=limit;
        }
    }
    private void logisticsDepositAt(final Map<String,Long> remaining,final TaskConfiguration.Endpoint container)throws Exception {
        currentAction="选择允许存放位置";currentTarget=targetText(container);
        if(!prepareAction(Collections.singletonList(container),()->{
            try{logisticsDepositAt(remaining,container);}
            catch(Exception|LinkageError error){block("存放位置选择停止："+error.getMessage());}
        })){return;}
        verifyActionScope();int permissionChecks=0;
        TaskSession session=registry.active();
        for(Map.Entry<String,Long> entry:remaining.entrySet()) {
            DepositSelection selection=logisticsDepositSelection(session,entry.getKey());
            // 先尝试全部同完整身份已有堆叠，再使用空槽；低序空槽不能抢走合堆机会。
            for(int pass=0;pass<2;pass++) {
                for(TaskConfiguration.Endpoint source:backpack()) {
                    Slot from=slots.get(source.physicalSlotId());if(!entry.getKey().equals(from.item)||from.count<=privateCount(source)){continue;}
                    for(TaskConfiguration.Endpoint destination:selection.destinations) {
                        if(!container.physicalInventoryId().equals(destination.physicalInventoryId())){continue;}
                        Slot target=slots.get(destination.physicalSlotId());if(!(pass==0?entry.getKey().equals(target.item):target.item==null)){continue;}
                        long count=Math.min(Math.min(entry.getValue(),selection.limit),
                                Math.min(from.count-privateCount(source),transferCapacity(from,target)-target.count));
                        if(count<=0){continue;}
                        if(++permissionChecks>2L*36*TaskConfiguration.MAX_BINDINGS*512){throw new IllegalStateException("本容器存放许可检查超过有限候选数量");}
                        TransferIntent candidate=new TransferIntent(session.taskId,session.plan.snapshotId,session.generation(),"deposit-permission",
                                configuration.bindingRevision,episode,sequence,TaskSession.Kind.DEPOSIT,entry.getKey(),count,source,destination,
                                from.count,target.count,from.slotLimit,target.slotLimit,privateCount(source),0);
                        boolean allowed=ports.depositAllowed(candidate,configuration,logisticsBackpack(),logisticsReservations(),episode);
                        verifyActionScope();
                        if(allowed){transfer(TaskSession.Kind.DEPOSIT,entry.getKey(),count,source,destination);return;}
                    }
                }
            }
        }
        throw new IllegalStateException("当前配置接收容器没有允许写入的可用容量；未改选其他容器");
    }
    private TaskConfiguration.Endpoint firstDestination(String identity) {
        for (int pass = 0; pass < 2; pass++) {
            for (TaskConfiguration.Endpoint endpoint : backpack()) {
                Slot slot = slots.get(endpoint.physicalSlotId());
                if (!registry.active().ownedCarriers().containsKey(endpoint.slot)&&!registry.active().productCarriers().containsKey(endpoint.slot)&&!registry.active().sourcedFluidCarriers().containsKey(endpoint.slot)&&(pass == 0 ? identity.equals(slot.item) : slot.item == null)
                        && slot.count < Math.min(slot.slotLimit,registry.active().inventoryLogistics()?Math.min(slot.stackLimit,item(identity).stackLimit):item(identity).stackLimit)) { return endpoint; }
            }
        }
        throw new IllegalStateException(configuration.backpackOutput ? "背包物品栏不足" : "背包没有可用目标槽");
    }
    private void updateExpected(TransferReceipt receipt) {
        int stackLimit = item(receipt.intent.item).stackLimit;
        for (TaskConfiguration.Endpoint endpoint : new TaskConfiguration.Endpoint[] {receipt.intent.source, receipt.intent.target}) {
            {
                boolean source = endpoint == receipt.intent.source; Slot old = slots.get(endpoint.physicalSlotId());
                long count = source ? receipt.sourceAfter : receipt.targetAfter;
                Slot updated = new Slot(endpoint, source ? receipt.sourceItemAfter : receipt.targetItemAfter,
                        count, old.slotLimit, count == 0 ? 64 : stackLimit);
                expectedSlots.put(endpoint.physicalSlotId(),updated); slots.put(endpoint.physicalSlotId(),updated);
            }
        }
    }
    private InventoryCapacity.Item item(String identity) {
        for (Slot slot : slots.values()) { if (identity.equals(slot.item)) { return new InventoryCapacity.Item(identity, slot.stackLimit); } }
        // 未观察到的产物堆叠上限按1保守预留，不猜测模组物品的最大堆叠。
        return new InventoryCapacity.Item(identity, 1);
    }
    /** 尚无原生产物堆叠元数据时按不可堆叠预留；实际来源取最小已观察上限，不能借空槽的64放大容量。 */
    private InventoryCapacity.Item machineItem(String identity) {
        int limit = 64; boolean observed = false;
        for (Slot slot : slots.values()) {
            if (identity.equals(slot.item)) { limit = Math.min(limit, slot.stackLimit); observed = true; }
        }
        return new InventoryCapacity.Item(identity, observed ? limit : 1);
    }
    private List<TaskConfiguration.Endpoint> backpack() {
        int node = registry.active().plan.steps.get(Math.min(registry.active().stepIndex(),registry.active().plan.steps.size()-1)).node.id;
        return configuration.bindingsFor(node, TaskConfiguration.Role.BACKPACK);
    }
    private void requireRoles(TaskSession.Kind kind, TaskConfiguration.Endpoint source, TaskConfiguration.Endpoint target) {
        int node = registry.active().plan.steps.get(registry.active().stepIndex()).node.id;
        String output=registry.active().plan.steps.get(registry.active().stepIndex()).node.output;
        if(kind==TaskSession.Kind.COLLECT&&!output.equals(configuration.outputIdentity(node,output))){
            throw new IllegalArgumentException("当前检测物品与配方产物不同，仅观察、不允许收取");
        }
        TaskConfiguration.Role from; TaskConfiguration.Role to;
        switch (kind) {
            case TAKE:case CARRIER_TAKE: from = TaskConfiguration.Role.SOURCE; to = TaskConfiguration.Role.BACKPACK; break;
            case FEED: from = TaskConfiguration.Role.BACKPACK; to = TaskConfiguration.Role.INPUT; break;
            case COLLECT: from = TaskConfiguration.Role.OUTPUT; to = TaskConfiguration.Role.BACKPACK; break;
            case SOURCE_COLLECT: from = TaskConfiguration.Role.SOURCE; to = TaskConfiguration.Role.BACKPACK; break;
            case RETURN: from = TaskConfiguration.Role.RETURN; to = TaskConfiguration.Role.BACKPACK; break;
            case DEPOSIT: from = TaskConfiguration.Role.BACKPACK; to = TaskConfiguration.Role.DEPOSIT; break;
            case CARRIER_RETURN: from = TaskConfiguration.Role.BACKPACK; to = TaskConfiguration.Role.SOURCE; break;
            default: throw new IllegalArgumentException("未知动作");
        }
        if (!contains(configuration.bindingsFor(node, from), source) || !contains(configuration.bindingsFor(node, to), target)) {
            throw new IllegalArgumentException("端点不属于当前配方角色配置");
        }
    }
    private static boolean contains(List<TaskConfiguration.Endpoint> list, TaskConfiguration.Endpoint endpoint) {
        for (TaskConfiguration.Endpoint candidate : list) { if (candidate.toData().equals(endpoint.toData())) { return true; } } return false;
    }
    private static void validateConfiguration(ExecutionPlan plan, TaskConfiguration configuration) {
        if (configuration.endpoints().size() > TaskConfiguration.MAX_BINDINGS) { throw new IllegalArgumentException("当前产品扫描范围超出物理槽预算"); }
        for (ExecutionPlan.Step step : plan.steps) {
            // 专用流体输出由Store核验完整36槽、真实流体OUTPUT及实际材料预算。
            // 此处不补造物品OUTPUT/DEPOSIT来满足旧产品校验。
            if(step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){continue;}
            List<TaskConfiguration.Endpoint> bag = configuration.bindingsFor(step.node.id, TaskConfiguration.Role.BACKPACK);
            boolean[] seen = new boolean[36]; String player = null;
            for (TaskConfiguration.Endpoint endpoint : bag) {
                if (endpoint.location != TaskConfiguration.Location.PLAYER || endpoint.slot >= 36 || seen[endpoint.slot]
                        || player != null && !player.equals(endpoint.physicalInventoryId())) { throw new IllegalArgumentException("必须完整配置同一玩家普通背包36槽"); }
                seen[endpoint.slot] = true; player = endpoint.physicalInventoryId();
            }
            if (bag.size() != 36 || !configuration.backpackOutput && configuration.physicalBindingsFor(step.node.id,TaskConfiguration.Role.SOURCE).isEmpty()
                    || (step.node.fluidInputsMbPerRun.isEmpty()||!step.node.inputsPerRun.isEmpty())
                            &&configuration.bindingsFor(step.node.id, TaskConfiguration.Role.INPUT).isEmpty()
                    || configuration.bindingsFor(step.node.id, TaskConfiguration.Role.OUTPUT).isEmpty()
                    || !configuration.backpackOutput && configuration.bindingsFor(step.node.id, TaskConfiguration.Role.DEPOSIT).isEmpty()
                    || !step.node.returnsPerRun.isEmpty() && configuration.bindingsFor(step.node.id, TaskConfiguration.Role.RETURN).isEmpty()) {
                throw new IllegalArgumentException("步骤配置不完整");
            }
        }
    }
    private void block(String message) { scanInventorySnapshot.clear();scanInventoryCaptured=false;furnaceFlushRequested=true;currentAction = "已停止"; approachingAction = null; finishing = false; ports.cancelMovement(); stopAutomatic(message); phase = Phase.BLOCKED; reason = message; }
    private static boolean genericInventory(TaskConfiguration.Endpoint endpoint) {
        return endpoint.location==TaskConfiguration.Location.BLOCK&&"inventory-api".equals(endpoint.adapter)&&endpoint.adapterVersion==1;
    }
    private static int transferCapacity(Slot source,Slot target) {
        return genericInventory(target.endpoint)?target.slotLimit:Math.min(target.slotLimit,Math.min(source.stackLimit,target.stackLimit));
    }
    private static boolean decreases(TaskSession.Kind kind) { return kind == TaskSession.Kind.FEED || kind == TaskSession.Kind.DEPOSIT || kind==TaskSession.Kind.CARRIER_RETURN; }
    private void checkThread() {
        if (owner == null) { owner = Thread.currentThread(); }
        if (owner != Thread.currentThread()) { throw new IllegalStateException("产品协调器只能由同一服务端线程访问"); }
    }
}
