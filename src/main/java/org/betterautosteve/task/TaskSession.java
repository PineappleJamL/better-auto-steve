package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;

/** 单线程纯状态会话；READY 只表示纯数据门控通过，绝不访问世界或驱动角色。 */
public final class TaskSession {
    public static final int MAX_RECORDS = 4096;
    public enum State { NEW, PRECHECK, READY, WAITING_PROCESS, PAUSED, NEEDS_CONFIRMATION, COMPLETED }
    public enum Processing { CLEAR, IN_FLIGHT, UNKNOWN }
    public enum Kind { TAKE, FEED, COLLECT, RETURN, DEPOSIT, CRAFT, FLUID_TAKE, FLUID_FEED, CARRIER_TAKE, CARRIER_RETURN, FLUID_COLLECT, SOURCE_COLLECT, INPUT_CLEANUP }

    public static final class Pending {
        public final String actionId;
        public final long generation;
        public final int stepIndex;
        public final Kind kind;
        public final String item;
        public final long count;
        public final long beforeCount;
        public final int inputSlot;
        public final String fluidIdentity;
        public final int amountMb;
        public final int carrierSlot;
        private Pending(long generation, int stepIndex, Kind kind, String item, long count, long beforeCount) {
            this(generation, stepIndex, kind, item, count, beforeCount, -1);
        }
        private Pending(long generation, int stepIndex, Kind kind, String item, long count, long beforeCount, int inputSlot) {
            this(UUID.randomUUID().toString(), generation, stepIndex, kind, item, count, beforeCount, inputSlot);
        }
        private Pending(String actionId, long generation, int stepIndex, Kind kind, String item, long count, long beforeCount) {
            this(actionId, generation, stepIndex, kind, item, count, beforeCount, -1);
        }
        private Pending(String actionId, long generation, int stepIndex, Kind kind, String item, long count, long beforeCount, int inputSlot) {
            this(actionId, generation, stepIndex, kind, item, count, beforeCount, inputSlot, null, 0, -1);
        }
        private Pending(String actionId, long generation, int stepIndex, Kind kind, String item, long count,
                long beforeCount, int inputSlot, String fluidIdentity, int amountMb, int carrierSlot) {
            this.actionId = actionId;
            this.generation = generation;
            this.stepIndex = stepIndex;
            this.kind = kind;
            this.item = item;
            this.count = count;
            this.beforeCount = beforeCount;
            this.inputSlot = inputSlot;
            this.fluidIdentity = fluidIdentity;
            this.amountMb = amountMb;
            this.carrierSlot = carrierSlot;
        }
    }

    public static final class Record {
        public final Pending action;
        public final long afterCount;
        private Record(Pending action, long afterCount) { this.action = action; this.afterCount = afterCount; }
    }

    public final ExecutionPlan plan;
    public final String taskId;
    public final String worldKey;
    private final int recordLimit;
    private final Map<Integer, MachineInputConfiguration> machineInputs;
    private final boolean inventoryLogistics;
    private final boolean hasFluidInputs;
    private final boolean carrierLifecycle;
    private final boolean backpackFluid;
    private final boolean backpackFluidSources;
    private final boolean backpackItemOutput;
    private final boolean backpackFluidChain;
    private final boolean backpackFluidGraph;
    private final boolean partialFluidProducts;
    private final boolean stockFluidItems;
    private final boolean sourceGoalCollection;
    private final Map<Integer,Pending> productCarriers=new LinkedHashMap<Integer,Pending>();
    private final Set<Integer> workbenchNodes;
    private long inputRuns = -1;
    private final Map<Integer, Long> fedSlots = new LinkedHashMap<Integer, Long>();
    private State state = State.NEW;
    private long generation;
    private int stepIndex;
    private long confirmedRuns;
    private StockPlan stockPlan;
    private long initialFluidCredit;
    private ExecutionPlan.Batch batch;
    private ExecutionPlan.Mode activeMode;
    private ExecutionPlan.Mode verifiedMode;
    private long verifiedRuns = -1;
    private Pending pending;
    private final List<Record> records = new ArrayList<Record>();
    private final Map<String, Long> fluidTakenMb = new LinkedHashMap<String, Long>();
    private final Map<String, Long> fluidFedMb = new LinkedHashMap<String, Long>();
    private final Map<Integer, Pending> filledCarriers = new LinkedHashMap<Integer, Pending>();
    private final Map<Integer, String> ownedCarriers = new LinkedHashMap<Integer, String>();
    private Map<String, Long> taken = new LinkedHashMap<String, Long>();
    private Map<String, Long> fed = new LinkedHashMap<String, Long>();
    private Map<String, Long> returned = new LinkedHashMap<String, Long>();
    private Map<String, Long> deposited = new LinkedHashMap<String, Long>();
    private Map<String, Long> requiredDeposits = new LinkedHashMap<String, Long>();
    private long collected;
    private final List<BatchLog> batchLogs = new ArrayList<BatchLog>();
    private static final class BatchLog {
        final ExecutionPlan.Mode mode;
        final int firstRecord;
        int endRecord;
        boolean finished;
        BatchLog(ExecutionPlan.Mode mode, int firstRecord) { this.mode = mode; this.firstRecord = firstRecord; this.endRecord = firstRecord; }
    }

    public TaskSession(ExecutionPlan plan, String taskId, String worldKey) { this(plan, taskId, worldKey, MAX_RECORDS); }

    public TaskSession(ExecutionPlan plan, String taskId, String worldKey, List<MachineInputConfiguration> inputs) {
        this(plan, taskId, worldKey, MAX_RECORDS, inputs);
    }

    TaskSession(ExecutionPlan plan, String taskId, String worldKey, int recordLimit) {
        this(plan, taskId, worldKey, recordLimit, Collections.<MachineInputConfiguration>emptyList());
    }

    private TaskSession(ExecutionPlan plan, String taskId, String worldKey, int recordLimit, List<MachineInputConfiguration> inputs) {
        this(plan, taskId, worldKey, recordLimit, inputs, false);
    }

    /** 显式库存物流语义；旧构造器与旧存档不会自动获得旧输出收货权限。 */
    public static TaskSession logistics(ExecutionPlan plan, String taskId, String worldKey, List<MachineInputConfiguration> inputs) {
        return new TaskSession(plan, taskId, worldKey, MAX_RECORDS, inputs, true);
    }

    /** 载体是独立运输工具，旧物流会话不会自动取得其所有权。 */
    public static TaskSession carrierLogistics(ExecutionPlan plan, String taskId, String worldKey, List<MachineInputConfiguration> inputs) {
        return new TaskSession(plan, taskId, worldKey, MAX_RECORDS, inputs, true, Collections.<Integer>emptySet(), true);
    }

    private TaskSession(ExecutionPlan plan, String taskId, String worldKey, int recordLimit,
            List<MachineInputConfiguration> inputs, boolean inventoryLogistics) {
        this(plan, taskId, worldKey, recordLimit, inputs, inventoryLogistics, Collections.<Integer>emptySet());
    }

    public static TaskSession mixedLogistics(ExecutionPlan plan, String taskId, String worldKey,
            List<MachineInputConfiguration> inputs, Set<Integer> workbenchNodes) {
        if (workbenchNodes == null || workbenchNodes.isEmpty()) { throw new IllegalArgumentException("混合路线缺少工作台节点"); }
        return new TaskSession(plan, taskId, worldKey, MAX_RECORDS, inputs, true, workbenchNodes);
    }

    private TaskSession(ExecutionPlan plan, String taskId, String worldKey, int recordLimit,
            List<MachineInputConfiguration> inputs, boolean inventoryLogistics, Set<Integer> workbenchNodes) {
        this(plan, taskId, worldKey, recordLimit, inputs, inventoryLogistics, workbenchNodes, false);
    }

    private TaskSession(ExecutionPlan plan, String taskId, String worldKey, int recordLimit,
            List<MachineInputConfiguration> inputs, boolean inventoryLogistics, Set<Integer> workbenchNodes, boolean carrierLifecycle) {
        this(plan,taskId,worldKey,recordLimit,inputs,inventoryLogistics,workbenchNodes,carrierLifecycle,false);
    }
    /** 背包产物是独立会话语义，不把旧借桶归还合同升级成产物所有权。 */
    public static TaskSession backpackFluidLogistics(ExecutionPlan plan,String taskId,String worldKey,List<MachineInputConfiguration> inputs){
        return new TaskSession(plan,taskId,worldKey,MAX_RECORDS,inputs,true,Collections.<Integer>emptySet(),false,true);
    }
    /** 来源取液权限独立保存，旧背包材料会话不会自动取得储罐提取权限。 */
    public static TaskSession backpackFluidSourceLogistics(ExecutionPlan plan,String taskId,String worldKey,List<MachineInputConfiguration> inputs){
        return new TaskSession(plan,taskId,worldKey,MAX_RECORDS,inputs,true,Collections.<Integer>emptySet(),false,true,true);
    }
    /** 物品产物仍按件收货，流体材料沿独立背包协议投入。 */
    public static TaskSession backpackItemFluidLogistics(ExecutionPlan plan,String taskId,String worldKey,List<MachineInputConfiguration> inputs,boolean sources){
        return new TaskSession(plan,taskId,worldKey,MAX_RECORDS,inputs,true,Collections.<Integer>emptySet(),false,true,sources,true);
    }
    /** 两节点链显式允许已确认上游流体产物供唯一后继使用。 */
    public static TaskSession backpackFluidChainLogistics(ExecutionPlan plan,String taskId,String worldKey,List<MachineInputConfiguration> inputs){
        return new TaskSession(plan,taskId,worldKey,MAX_RECORDS,inputs,true,Collections.<Integer>emptySet(),false,true,false,false,true);
    }
    /** 范围和来源权限独立冻结，不将旧两节点会话自动扩权。 */
    public static TaskSession backpackFluidGraphLogistics(ExecutionPlan plan,String taskId,String worldKey,List<MachineInputConfiguration> inputs,boolean sources){
        return new TaskSession(plan,taskId,worldKey,MAX_RECORDS,inputs,true,Collections.<Integer>emptySet(),false,true,sources,false,false,true);
    }
    /** 部分依赖耗用另存新版本，旧图不会因升级获得部分排液语义。 */
    public static TaskSession backpackPartialFluidGraphLogistics(ExecutionPlan plan,String taskId,String worldKey,List<MachineInputConfiguration> inputs,boolean sources){
        return new TaskSession(plan,taskId,worldKey,MAX_RECORDS,inputs,true,Collections.<Integer>emptySet(),false,true,sources,false,false,true,true);
    }
    /** 物品目标的现货分配单列版本，流体材料仍按实际批次mB执行。 */
    public static TaskSession backpackStockFluidGraphLogistics(ExecutionPlan plan,String taskId,String worldKey,List<MachineInputConfiguration> inputs,boolean sources){
        return new TaskSession(plan,taskId,worldKey,MAX_RECORDS,inputs,true,Collections.<Integer>emptySet(),false,true,sources,false,false,true,false,true);
    }
    /** 共享仓储目标必须真实搬入背包，不能把来源观察直接当成已收产物。 */
    public static TaskSession backpackSourceGoalFluidGraphLogistics(ExecutionPlan plan,String taskId,String worldKey,List<MachineInputConfiguration> inputs,boolean sources){
        return new TaskSession(plan,taskId,worldKey,MAX_RECORDS,inputs,true,Collections.<Integer>emptySet(),false,true,sources,false,false,true,false,true,true);
    }
    private TaskSession(ExecutionPlan plan,String taskId,String worldKey,int recordLimit,List<MachineInputConfiguration> inputs,
            boolean inventoryLogistics,Set<Integer> workbenchNodes,boolean carrierLifecycle,boolean backpackFluid){
        this(plan,taskId,worldKey,recordLimit,inputs,inventoryLogistics,workbenchNodes,carrierLifecycle,backpackFluid,false);
    }
    private TaskSession(ExecutionPlan plan,String taskId,String worldKey,int recordLimit,List<MachineInputConfiguration> inputs,
            boolean inventoryLogistics,Set<Integer> workbenchNodes,boolean carrierLifecycle,boolean backpackFluid,boolean backpackFluidSources){
        this(plan,taskId,worldKey,recordLimit,inputs,inventoryLogistics,workbenchNodes,carrierLifecycle,backpackFluid,backpackFluidSources,false);
    }
    private TaskSession(ExecutionPlan plan,String taskId,String worldKey,int recordLimit,List<MachineInputConfiguration> inputs,
            boolean inventoryLogistics,Set<Integer> workbenchNodes,boolean carrierLifecycle,boolean backpackFluid,boolean backpackFluidSources,boolean backpackItemOutput){
        this(plan,taskId,worldKey,recordLimit,inputs,inventoryLogistics,workbenchNodes,carrierLifecycle,backpackFluid,backpackFluidSources,backpackItemOutput,false);
    }
    private TaskSession(ExecutionPlan plan,String taskId,String worldKey,int recordLimit,List<MachineInputConfiguration> inputs,
            boolean inventoryLogistics,Set<Integer> workbenchNodes,boolean carrierLifecycle,boolean backpackFluid,boolean backpackFluidSources,boolean backpackItemOutput,boolean backpackFluidChain){
        this(plan,taskId,worldKey,recordLimit,inputs,inventoryLogistics,workbenchNodes,carrierLifecycle,backpackFluid,backpackFluidSources,backpackItemOutput,backpackFluidChain,false);
    }
    private TaskSession(ExecutionPlan plan,String taskId,String worldKey,int recordLimit,List<MachineInputConfiguration> inputs,
            boolean inventoryLogistics,Set<Integer> workbenchNodes,boolean carrierLifecycle,boolean backpackFluid,boolean backpackFluidSources,boolean backpackItemOutput,boolean backpackFluidChain,boolean backpackFluidGraph){
        this(plan,taskId,worldKey,recordLimit,inputs,inventoryLogistics,workbenchNodes,carrierLifecycle,backpackFluid,backpackFluidSources,backpackItemOutput,backpackFluidChain,backpackFluidGraph,false);
    }
    private TaskSession(ExecutionPlan plan,String taskId,String worldKey,int recordLimit,List<MachineInputConfiguration> inputs,
            boolean inventoryLogistics,Set<Integer> workbenchNodes,boolean carrierLifecycle,boolean backpackFluid,boolean backpackFluidSources,boolean backpackItemOutput,boolean backpackFluidChain,boolean backpackFluidGraph,boolean partialFluidProducts){
        this(plan,taskId,worldKey,recordLimit,inputs,inventoryLogistics,workbenchNodes,carrierLifecycle,backpackFluid,backpackFluidSources,backpackItemOutput,backpackFluidChain,backpackFluidGraph,partialFluidProducts,false);
    }
    private TaskSession(ExecutionPlan plan,String taskId,String worldKey,int recordLimit,List<MachineInputConfiguration> inputs,
            boolean inventoryLogistics,Set<Integer> workbenchNodes,boolean carrierLifecycle,boolean backpackFluid,boolean backpackFluidSources,boolean backpackItemOutput,boolean backpackFluidChain,boolean backpackFluidGraph,boolean partialFluidProducts,boolean stockFluidItems){
        this(plan,taskId,worldKey,recordLimit,inputs,inventoryLogistics,workbenchNodes,carrierLifecycle,backpackFluid,backpackFluidSources,backpackItemOutput,backpackFluidChain,backpackFluidGraph,partialFluidProducts,stockFluidItems,false);
    }
    private TaskSession(ExecutionPlan plan,String taskId,String worldKey,int recordLimit,List<MachineInputConfiguration> inputs,
            boolean inventoryLogistics,Set<Integer> workbenchNodes,boolean carrierLifecycle,boolean backpackFluid,boolean backpackFluidSources,boolean backpackItemOutput,boolean backpackFluidChain,boolean backpackFluidGraph,boolean partialFluidProducts,boolean stockFluidItems,boolean sourceGoalCollection){
        text(taskId); text(worldKey);
        if (plan == null || recordLimit < 1 || recordLimit > MAX_RECORDS) { throw new IllegalArgumentException("会话边界无效"); }
        plan.requireAutomaticExecution();
        // 先建立流体输出模型；收货与WAL尚未接通前不能按物品会话执行或保存。
        for (ExecutionPlan.Step step : plan.treeSteps) {
            if (!backpackFluid&&step.node.outputKind != ExecutionPlan.OutputKind.ITEM_COUNT) {
                throw new IllegalArgumentException("流体输出会话尚未接通，不能按物品数量执行");
            }
        }
        if(backpackFluid&&!backpackFluidChain&&!backpackFluidGraph&&(plan.scoped()||plan.treeSteps.size()!=1||plan.steps.size()!=1
                ||plan.steps.get(0).node.outputKind!=(backpackItemOutput?ExecutionPlan.OutputKind.ITEM_COUNT:ExecutionPlan.OutputKind.FLUID_MB)
                ||!plan.steps.get(0).node.dependencies.isEmpty()
                ||!inventoryLogistics||carrierLifecycle||!workbenchNodes.isEmpty())){
            throw new IllegalArgumentException("背包流体收货首片仅支持独立单节点流体产物");
        }
        this.backpackFluid=backpackFluid;
        this.backpackItemOutput=backpackItemOutput;
        this.backpackFluidChain=backpackFluidChain;
        this.backpackFluidGraph=backpackFluidGraph;
        this.partialFluidProducts=partialFluidProducts;
        this.stockFluidItems=stockFluidItems;
        this.sourceGoalCollection=sourceGoalCollection;
        if(sourceGoalCollection&&!stockFluidItems){throw new IllegalArgumentException("共享目标收货须独立现货会话");}
        if(stockFluidItems&&(!backpackFluidGraph||partialFluidProducts||!plan.scoped()
                ||!sourceGoalCollection&&plan.steps.stream().noneMatch(step->!step.node.fluidInputsMbPerRun.isEmpty())
                ||plan.steps.stream().anyMatch(step->step.node.outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT))){
            throw new IllegalArgumentException("流体现货会话须显式范围和纯物品产物，不把流体mB当作物品库存");
        }
        if(partialFluidProducts&&!backpackFluidGraph){throw new IllegalArgumentException("部分流体耗用只属于显式图版本");}
        if(backpackFluidChain){validateFluidChain(plan,inventoryLogistics,carrierLifecycle,backpackFluid,backpackFluidSources,backpackItemOutput,workbenchNodes);}
        if(backpackFluidGraph){validateFluidGraph(plan,inventoryLogistics,carrierLifecycle,backpackFluid,backpackItemOutput,workbenchNodes,sourceGoalCollection);}
        this.plan = plan;
        this.taskId = taskId;
        this.worldKey = worldKey;
        this.recordLimit = recordLimit;
        this.inventoryLogistics = inventoryLogistics;
        hasFluidInputs = plan.steps.stream().anyMatch(step -> !step.node.fluidInputsMbPerRun.isEmpty());
        if(backpackItemOutput&&(!backpackFluid||!hasFluidInputs)){throw new IllegalArgumentException("物品产物背包流体会话必须有流体材料");}
        if(backpackFluidSources&&(!backpackFluid||!hasFluidInputs)){throw new IllegalArgumentException("背包来源会话必须有明确流体材料");}
        this.backpackFluidSources=backpackFluidSources;
        this.carrierLifecycle = carrierLifecycle;
        if (carrierLifecycle && (!inventoryLogistics || !hasFluidInputs || !workbenchNodes.isEmpty())) {
            throw new IllegalArgumentException("载体生命周期仅用于显式非混合流体物流");
        }
        if (hasFluidInputs && !inventoryLogistics) {
            throw new IllegalArgumentException("流体投入必须使用显式库存物流会话");
        }
        if (inventoryLogistics) {
            for (ExecutionPlan.Step step : plan.steps) {
                if (!step.node.returnsPerRun.isEmpty()) { throw new IllegalArgumentException("物流首片尚未适配非空返还向量"); }
            }
        }
        if (inputs == null || inputs.size() > 512) { throw new IllegalArgumentException("机器输入预算规模无效"); }
        Map<Integer, MachineInputConfiguration> frozen = new LinkedHashMap<Integer, MachineInputConfiguration>();
        for (MachineInputConfiguration input : inputs) {
            if (input == null || input.plan != plan || input.materials.isEmpty()
                    || frozen.put(input.node.id, input) != null) { throw new IllegalArgumentException("机器输入须绑定同一冻结计划且槽位完整、不重复"); }
        }
        machineInputs = Collections.unmodifiableMap(frozen);
        this.workbenchNodes = Collections.unmodifiableSet(new java.util.TreeSet<Integer>(workbenchNodes));
        if (mixedLogistics()) {
            if (!inventoryLogistics || hasFluidInputs || this.workbenchNodes.size() + frozen.size() != plan.steps.size() || frozen.isEmpty() && !plan.scoped()) {
                throw new IllegalArgumentException("混合路线须逐节点划分工作台或机器");
            }
            for (ExecutionPlan.Step step : plan.steps) {
                int id = step.node.id;
                if (isWorkbenchNode(id) == frozen.containsKey(id) || isWorkbenchNode(id) && step.node.inputsPerRun.isEmpty()) {
                    throw new IllegalArgumentException("混合路线存在缺失或重复的节点角色");
                }
            }
        }
    }

    private static void validateFluidChain(ExecutionPlan plan,boolean inventory,boolean carriers,boolean fluid,boolean sources,boolean item,Set<Integer> workbenches){
        if(plan.scoped()||plan.steps.size()!=2||plan.treeSteps.size()!=2||!inventory||carriers||!fluid||sources||item||!workbenches.isEmpty()){
            throw new IllegalArgumentException("跨节点流体首片仅允许完整两节点线性链");
        }
        ExecutionPlan.Node producer=plan.steps.get(0).node,consumer=plan.steps.get(1).node;
        Long input=consumer.fluidInputsMbPerRun.get(producer.output);
        if(producer.outputKind!=ExecutionPlan.OutputKind.FLUID_MB||!producer.dependencies.isEmpty()
                ||consumer.dependencies.size()!=1||consumer.dependencies.get(0)!=producer.id
                ||plan.roots.size()!=1||plan.roots.get(0)!=consumer.id||producer.target<1||consumer.target<1||input==null
                ||Math.multiplyExact(input,plan.steps.get(1).runs)>producer.target){
            throw new IllegalArgumentException("跨节点流体依赖、单位或完整材料额度不符");
        }
    }

    private static void validateFluidGraph(ExecutionPlan plan,boolean inventory,boolean carriers,boolean fluid,boolean item,Set<Integer> workbenches,boolean sourceGoals){
        if(!inventory||carriers||!fluid||item||!workbenches.isEmpty()||plan.steps.isEmpty()||plan.steps.size()>512
                ||!sourceGoals&&!plan.steps.stream().anyMatch(step->step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB||!step.node.fluidInputsMbPerRun.isEmpty())){
            throw new IllegalArgumentException("背包流体图须为有界机器路线且包含真实流体输入或输出");
        }
        Map<Integer,ExecutionPlan.Step> selected=new LinkedHashMap<Integer,ExecutionPlan.Step>();
        for(ExecutionPlan.Step step:plan.steps){selected.put(step.node.id,step);}
        Map<Integer,Long> demand=new LinkedHashMap<Integer,Long>();
        for(ExecutionPlan.Step consumer:plan.steps){
            Set<String> matched=new HashSet<String>();
            for(Integer dependency:consumer.node.dependencies){
                ExecutionPlan.Step producer=selected.get(dependency);
                // 范围外依赖仍保留原树事实，实际材料由背包或明确来源提供。
                if(producer==null){continue;}
                Map<String,Long> materials=producer.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB
                        ?consumer.node.fluidInputsMbPerRun:consumer.node.inputsPerRun;
                Long perRun=materials.get(producer.node.output);
                if(perRun==null){throw new IllegalArgumentException("已选依赖的产物单位或材料身份不符");}
                String key=producer.node.outputKind.name()+":"+producer.node.output;
                if(!matched.add(key)){throw new IllegalArgumentException("同身份多上游尚未冻结材料分配");}
                long amount=Math.multiplyExact(perRun,consumer.runs);
                long total=Math.addExact(demand.containsKey(dependency)?demand.get(dependency):0L,amount);
                if(total>producer.node.target){throw new IllegalArgumentException("所有直接后继合计材料需求超过上游目标");}
                demand.put(dependency,total);
            }
        }
    }

    /** 现货分配是独立决定，不伪造加工或搬运回执；只允许首次动作前冻结。 */
    public void applyStockPlan(StockPlan value){
        require(!backpackFluid||stockFluidItems,"旧背包流体会话不能接入现货分配");
        require(!stockFluidItems||value!=null&&!value.legacyDeposits&&value.configuration.backpackOutput,"流体现货会话须背包产物且不使用旧回存语义");
        require(value!=null&&stockPlan==null&&plan.scoped()&&inventoryLogistics&&batch==null&&pending==null
                &&records.isEmpty()&&batchLogs.isEmpty()&&(state==State.PRECHECK||state==State.NEW),"现货决定只能在首次动作前建立");
        StockPlan checked=StockPlan.fromData(plan,new ArrayList<MachineInputConfiguration>(machineInputs.values()),value.toData(),value.legacyDeposits);
        stockPlan=checked;skipEmptySteps();
        if(stepIndex==plan.steps.size()){state=State.COMPLETED;}
    }
    public StockPlan stockPlan(){return stockPlan;}
    boolean backpackOutput(){return backpackFluid||stockPlan!=null && stockPlan.configuration.backpackOutput;}
    public boolean backpackFluid(){return backpackFluid;}
    public boolean backpackItemOutput(){return backpackFluidChain||backpackFluidGraph?plan.steps.get(Math.min(stepIndex,plan.steps.size()-1)).node.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT:backpackItemOutput;}
    public boolean backpackFluidChain(){return backpackFluidChain||backpackFluidGraph;}
    public boolean backpackFluidGraph(){return backpackFluidGraph;}
    public boolean partialFluidProducts(){return partialFluidProducts;}
    public boolean stockFluidItems(){return stockFluidItems;}
    public boolean sourceGoalCollection(){return sourceGoalCollection;}
    public boolean backpackFluidSources(){return backpackFluidSources;}
    public Map<Integer,Pending> sourcedFluidCarriers(){return backpackFluidSources?Collections.unmodifiableMap(new LinkedHashMap<Integer,Pending>(filledCarriers)):Collections.<Integer,Pending>emptyMap();}
    public Map<Integer,Pending> productCarriers(){return Collections.unmodifiableMap(new LinkedHashMap<Integer,Pending>(productCarriers));}
    boolean canReplanBatch(){
        if (batch == null || activeBatchFirstRecord() == records.size()) { return true; }
        if (!backpackOutput()) { return false; }
        // 投料批次继续收齐既有产物，背包里的取料事实可直接用于新一轮。
        if (remainingOutput() == 0) { return true; }
        for (int index = activeBatchFirstRecord(); index < records.size(); index++) {
            Kind kind = records.get(index).action.kind;
            if (kind == Kind.FEED || kind == Kind.FLUID_FEED) { return false; }
        }
        return true;
    }
    boolean hasInitialFluidCredit(){return initialFluidCredit>0;}
    boolean supportsInitialFluidCredit(){
        if(!partialFluidProducts||!plan.scoped()||plan.steps.size()!=1){return false;}
        ExecutionPlan.Node node=plan.steps.get(0).node;
        MachineInputConfiguration machine=machineInputs.get(node.id);
        // 抵扣量留在背包，当前配方不能把同一流体或盛有它的物品用作输入。
        return node.outputKind==ExecutionPlan.OutputKind.FLUID_MB
                &&!node.fluidInputsMbPerRun.containsKey(node.output)
                &&(machine==null?node.inputsPerRun.isEmpty():machine.quantities(1).isEmpty());
    }
    void applyInitialFluidCredit(long amount){
        require(supportsInitialFluidCredit()&&initialFluidCredit==0&&state==State.PRECHECK
                &&stepIndex==0&&batch==null&&pending==null&&records.isEmpty()
                &&amount>0&&amount<plan.steps.get(0).node.target,"初始流体现货决定与冻结任务不符");
        initialFluidCredit=amount;
    }
    public long targetFor(int index){
        ExecutionPlan.Node node=plan.steps.get(index).node;
        return stockPlan==null?node.target-initialFluidCredit:stockPlan.targets.get(node.id);
    }
    public long runsFor(int index){long target=targetFor(index),yield=plan.steps.get(index).node.outputPerRun;return target/yield+(target%yield==0?0:1);}
    public ExecutionPlan.Batch candidateBatch(ExecutionPlan.Mode mode){
        ExecutionPlan.Step step=plan.steps.get(stepIndex);
        return step.batch(Math.addExact(step.runs-runsFor(stepIndex),confirmedRuns),mode);
    }
    public State state() { return state; }
    public long generation() { return generation; }
    public int stepIndex() { return stepIndex; }
    public long confirmedRuns() { return confirmedRuns; }
    public long collected() { return collected; }
    public Pending pending() { return pending; }
    public ExecutionPlan.Batch batch() { return batch; }
    public Map<Integer, MachineInputConfiguration> machineInputs() { return machineInputs; }
    public boolean inventoryLogistics() { return inventoryLogistics; }
    public boolean hasFluidInputs() { return hasFluidInputs; }
    public boolean carrierLifecycle() { return carrierLifecycle; }
    public Map<Integer, String> ownedCarriers() { return Collections.unmodifiableMap(new LinkedHashMap<Integer, String>(ownedCarriers)); }
    public boolean carrierFilled(int slot) { return filledCarriers.containsKey(slot); }
    public boolean mixedLogistics() { return !workbenchNodes.isEmpty(); }
    public boolean isWorkbenchNode(int nodeId) { return workbenchNodes.contains(nodeId); }
    private boolean currentWorkbench() {
        return stepIndex < plan.steps.size() && isWorkbenchNode(plan.steps.get(stepIndex).node.id);
    }
    /** 首输入动作前按尚待收货数计算；首TAKE/FEED建成后不再缩减本批实际投入额度。 */
    public long deliveryRuns() {
        if (batch == null) { return 0; }
        if (!inventoryLogistics) { return batch.runs; }
        if (inputRuns >= 0) { return inputRuns; }
        long remaining = remainingOutput(), yield = plan.steps.get(stepIndex).node.outputPerRun;
        return remaining / yield + (remaining % yield == 0 ? 0 : 1);
    }
    public long remainingOutput() { return batch == null ? 0 : batchOutputGoal() - collected; }
    private long batchOutputGoal() {
        if (!inventoryLogistics || currentWorkbench()) { return batch.outputCount; }
        ExecutionPlan.Node node = plan.steps.get(stepIndex).node;
        long satisfied = Math.multiplyExact(confirmedRuns, node.outputPerRun);
        return Math.min(batch.outputCount, Math.subtractExact(targetFor(stepIndex), satisfied));
    }
    /** 实际投入独立于树预计产物；预检候选与当前批共用这一冻结来源。 */
    public Map<String, Long> inputRequirements(ExecutionPlan.Batch candidate) {
        if (candidate == null || stepIndex >= plan.steps.size()) { throw new IllegalArgumentException("缺少当前候选批次"); }
        MachineInputConfiguration input = machineInputs.get(plan.steps.get(stepIndex).node.id);
        long runs = inventoryLogistics && candidate == batch ? deliveryRuns() : candidate.runs;
        if (input != null) { return input.quantities(runs); }
        if (!inventoryLogistics || candidate != batch) { return candidate.inputs; }
        Map<String, Long> actual = new LinkedHashMap<String, Long>();
        if (runs > 0) {
            for (Map.Entry<String, Long> entry : plan.steps.get(stepIndex).node.inputsPerRun.entrySet()) {
                actual.put(entry.getKey(), Math.multiplyExact(entry.getValue(), runs));
            }
        }
        return Collections.unmodifiableMap(actual);
    }
    public Map<String, Long> fluidInputRequirements(ExecutionPlan.Batch candidate) {
        if (candidate == null || stepIndex >= plan.steps.size()) { throw new IllegalArgumentException("缺少当前候选批次"); }
        if (candidate != batch) { return candidate.fluidInputsMb; }
        Map<String, Long> amounts = new LinkedHashMap<String, Long>();
        long runs = deliveryRuns();
        if (runs > 0) {
            for (Map.Entry<String, Long> fluid : plan.steps.get(stepIndex).node.fluidInputsMbPerRun.entrySet()) {
                amounts.put(fluid.getKey(), Math.multiplyExact(fluid.getValue(), runs));
            }
        }
        return Collections.unmodifiableMap(amounts);
    }
    private MachineInputConfiguration machineInput() {
        return stepIndex >= plan.steps.size() ? null : machineInputs.get(plan.steps.get(stepIndex).node.id);
    }
    /** 只暴露已验证批次日志的边界，恢复协调器据此重建本批私人物品预留。 */
    public int activeBatchFirstRecord() {
        return batch == null ? records.size() : batchLogs.get(batchLogs.size() - 1).firstRecord;
    }
    public List<Record> records() { return Collections.unmodifiableList(new ArrayList<Record>(records)); }

    /** 当前批尚须存放的产物与返还；数量来自确认账本，不从现场余额反推。 */
    public Map<String, Long> remainingDeposits() {
        Map<String, Long> remaining = new LinkedHashMap<String, Long>();
        if (batch != null) {
            for (Map.Entry<String, Long> entry : requiredDeposits.entrySet()) {
                long count = entry.getValue() - amount(deposited, entry.getKey());
                if (count > 0) { remaining.put(entry.getKey(), count); }
            }
        }
        return Collections.unmodifiableMap(remaining);
    }

    public Map<String, Long> remainingReturns() {
        Map<String, Long> remaining = new LinkedHashMap<String, Long>();
        if (batch != null) {
            for (Map.Entry<String, Long> entry : batch.returns.entrySet()) {
                long count = entry.getValue() - amount(returned, entry.getKey());
                if (count > 0) { remaining.put(entry.getKey(), count); }
            }
        }
        return Collections.unmodifiableMap(remaining);
    }

    public void start() {
        require(state == State.NEW, "会话已启动");
        nextGeneration(); state = State.PRECHECK;
    }

    public void pause() {
        require(state != State.NEW && state != State.COMPLETED && state != State.PAUSED, "无法暂停当前状态");
        nextGeneration(); clearPrecheck(); state = State.PAUSED;
    }

    public void resume() {
        require(state == State.PAUSED, "会话未暂停");
        nextGeneration(); clearPrecheck();
        // 暂停前未确认的动作不能自动重放，也不能用新世界观察冒充原动作的确认。
        state = State.PRECHECK;
    }

    /**
     * 完整扫描、物理库存去重核对及顺序容量模拟由外层完成；仅接受当前任务世界与代次。
     * checkedMode/checkedRuns 必须描述真正模拟过的完整候选批次，不能用逐份容量认证整批。
     */
    public boolean approvePrecheck(long observedGeneration, String observedTaskId, String snapshotId,
            String observedWorldKey, boolean completeScan, boolean reconciled, boolean capacityOk,
            ExecutionPlan.Mode checkedMode, long checkedRuns, Processing processing) {
        if (state != State.PRECHECK || observedGeneration != generation || !taskId.equals(observedTaskId)
                || !plan.snapshotId.equals(snapshotId) || !worldKey.equals(observedWorldKey)
                || !completeScan || !reconciled || !capacityOk || processing == null || checkedMode == null) { return false; }
        if (pending != null || processing == Processing.UNKNOWN || (!inventoryLogistics && batch != null && !fed.isEmpty() && !fullyFed())) {
            state = State.NEEDS_CONFIRMATION; return false;
        }
        if (batch == null && processing == Processing.CLEAR) {
            skipEmptySteps();
            if (stepIndex == plan.steps.size()) {
                if (checkedRuns != 0) { return false; }
                state = State.COMPLETED; return true;
            }
        }
        long candidateRuns = batch == null ? candidateBatch(checkedMode).runs : batch.runs;
        if (checkedRuns != candidateRuns || (batch != null && checkedMode != activeMode)) { return false; }
        if (inventoryLogistics) {
            state = batch != null && (remainingOutput() == 0 || fullyFed()) ? State.WAITING_PROCESS : State.READY;
        } else if (processing == Processing.IN_FLIGHT) {
            if (batch == null || !fullyFed()) { state = State.NEEDS_CONFIRMATION; return false; }
            state = State.WAITING_PROCESS;
        } else { state = batch != null && fullyFed() ? State.WAITING_PROCESS : State.READY; }
        verifiedMode = checkedMode;
        verifiedRuns = checkedRuns;
        return true;
    }

    public void beginBatch(ExecutionPlan.Mode mode) {
        require(!stockFluidItems||stockPlan!=null,"流体物品目标须先保存现货决定");
        require(state == State.READY && batch == null && pending == null && stepIndex < plan.steps.size(), "不能启动批次");
        ExecutionPlan.Batch next = candidateBatch(mode);
        require(next.runs > 0, "步骤无剩余份数");
        require(mode == verifiedMode && next.runs == verifiedRuns, "批次模式或份数与容量预检凭据不符");
        require(batchLogs.size() < MAX_RECORDS + 1, "批次记录已达上限");
        Map<String, Long> deposits = new LinkedHashMap<String, Long>();
        String output = plan.steps.get(stepIndex).node.output;
        try {
            if (inventoryLogistics || machineInput() != null) { inputRequirements(next); }
            else { deposits.putAll(next.returns); deposits.put(output, Math.addExact(amount(deposits, output), next.outputCount)); }
        }
        catch (ArithmeticException error) { throw new IllegalArgumentException("产物和返还合计溢出", error); }
        batch = next;
        activeMode = mode;
        clearPrecheck();
        requiredDeposits = deposits;
        batchLogs.add(new BatchLog(mode, records.size()));
    }

    /**
     * beforeCount/afterCount 必须来自同一真实物理槽位或已归一的物品总量，不得用预测值确认。
     * 单个计数差量仅是抽象内核条件，不能证明真实转移成功；外层必须同时核对源、目标、
     * 与所选适配器相关的交互状态和服务端确认结果，并验证物品身份、任务世界及观察时序。
     * CRAFT 的 beforeCount 为背包原产物总量扣除本次同身份材料消耗后的基线，
     * afterCount 为加工后真实背包产物总量；多槽消费与返还必须另外由加工契约验证。
     */
    public Pending begin(Kind kind, String item, long count, long beforeCount) {
        return begin(kind, item, count, beforeCount, -1);
    }

    public Pending beginFeed(int inputSlot, String item, long count, long beforeCount) {
        return begin(Kind.FEED, item, count, beforeCount, inputSlot);
    }

    private Pending begin(Kind kind, String item, long count, long beforeCount, int inputSlot) {
        text(item);
        require(!backpackFluid||kind==Kind.TAKE||kind==Kind.FEED||backpackItemOutput()&&(kind==Kind.COLLECT||sourceGoalCollection&&kind==Kind.SOURCE_COLLECT),"流体产物只能通过流体收货动作登记");
        if (kind == null || fluidAction(kind) || carrierAction(kind) || count <= 0 || beforeCount < 0) { throw new IllegalArgumentException("物品动作类型或数量无效"); }
        require((state == State.READY || state == State.WAITING_PROCESS) && batch != null && pending == null,
                "动作必须在当前批次单独发起");
        MachineInputConfiguration machine = machineInput();
        require(inputSlot == -1 || machine != null && kind == Kind.FEED, "物理输入槽只能用于已冻结机器投料");
        if (machine != null && !inventoryLogistics) {
            require(kind == Kind.TAKE || kind == Kind.FEED, "机器实际转化与余料收尾尚未证明，不能登记产物、返还或完成");
        }
        if (records.size() >= recordLimit) { state = State.NEEDS_CONFIRMATION; throw new IllegalStateException("确认记录已达上限"); }
        long remaining;
        if (inventoryLogistics) {
            remaining = logisticsRemaining(kind, item, inputSlot);
        } else switch (kind) {
            case TAKE:
                require(state == State.READY && fed.isEmpty(), "投料后不追加取料");
                remaining = amount(inputRequirements(batch), item) - amount(taken, item); break;
            case FEED:
                require(state == State.READY, "在途加工不能重复投料");
                remaining = amount(inputRequirements(batch), item) - amount(fed, item);
                if (machine != null) {
                    require(item.equals(machine.materials.get(inputSlot)), "投料须明确对应当前材料的物理输入槽");
                    long slotRemaining = Math.multiplyExact(machine.actualQuantity(inputSlot), batch.runs)
                            - (fedSlots.containsKey(inputSlot) ? fedSlots.get(inputSlot) : 0);
                    remaining = Math.min(remaining, Math.min(slotRemaining, amount(taken, item) - amount(fed, item)));
                }
                break;
            case CRAFT:
                // 工作台是一次多槽转化；外层须用原生加工回执证明，不能用双端搬运凭据代替。
                require(state == State.READY && batch.runs == 1 && (backpackOutput() || taken.equals(batch.inputs))
                        && fed.isEmpty() && collected == 0 && returned.isEmpty() && batch.returns.isEmpty(),
                        "工作台加工须已取齐单份材料且没有在途投料或未适配返还");
                require(item.equals(plan.steps.get(stepIndex).node.output) && count == batch.outputCount,
                        "工作台加工须覆盖冻结配方完整单份产物");
                remaining = batch.outputCount; break;
            case COLLECT:
                require(fullyFed() && item.equals(plan.steps.get(stepIndex).node.output), "投料未完整或产物身份不符");
                remaining = batch.outputCount - collected; break;
            case RETURN:
                require(fullyFed(), "投料尚未完整");
                remaining = amount(batch.returns, item) - amount(returned, item); break;
            case DEPOSIT:
                require(fullyFed(), "投料尚未完整");
                long held = amount(returned, item);
                if (item.equals(plan.steps.get(stepIndex).node.output)) { held = Math.addExact(held, collected); }
                remaining = held - amount(deposited, item); break;
            default: throw new IllegalStateException("未知动作");
        }
        require(count <= remaining, "动作超出当前完整批次剩余量");
        if (decreases(kind)) { require(beforeCount >= count, "真实源库存不足"); }
        else if (count > Long.MAX_VALUE - beforeCount) { throw new IllegalArgumentException("动作观察数量溢出"); }
        if (inventoryLogistics) {
            if (kind == Kind.TAKE || kind == Kind.COLLECT || kind == Kind.RETURN) {
                Math.addExact(amount(requiredDeposits, item), count);
            }
            if ((kind == Kind.TAKE || kind == Kind.FEED) && inputRuns < 0) { inputRuns = deliveryRuns(); }
        }
        pending = new Pending(generation, stepIndex, kind, item, count, beforeCount, inputSlot);
        return pending;
    }

    /** 单件借用/归还只登记运输工具；不改变NEI材料、产物或返还额度。 */
    public Pending beginCarrier(Kind kind, String emptyItem, int backpackSlot, long beforeCount) {
        text(emptyItem);
        if (!carrierAction(kind) || backpackSlot < 0 || backpackSlot >= 36) {
            throw new IllegalArgumentException("载体动作类型或主背包槽无效");
        }
        require(carrierLifecycle && batch != null && pending == null
                && (state == State.READY || state == State.WAITING_PROCESS), "当前批次不能发起载体物流");
        if (records.size() >= recordLimit) { state = State.NEEDS_CONFIRMATION; throw new IllegalStateException("确认记录已达上限"); }
        if (kind == Kind.CARRIER_TAKE) {
            require(beforeCount == 0 && !ownedCarriers.containsKey(backpackSlot) && !filledCarriers.containsKey(backpackSlot)
                    && remainingOutput() > 0, "取载体须当前空槽且尚待流体投入");
            boolean needed = false;
            for (Map.Entry<String, Long> fluid : fluidInputRequirements(batch).entrySet()) {
                needed |= fluid.getValue() > amount(fluidFedMb, fluid.getKey());
            }
            require(needed, "当前节点流体投入已满足，不再取载体");
        } else {
            require(beforeCount == 1 && emptyItem.equals(ownedCarriers.get(backpackSlot))
                    && !filledCarriers.containsKey(backpackSlot), "只归还本任务持有的原始空载体");
        }
        pending = new Pending(generation, stepIndex, kind, emptyItem, 1, beforeCount, backpackSlot);
        return pending;
    }

    /** 罐体与载体同一动作，外层验证端口和完整联合观察后持久化。 */
    public Pending beginFluid(Kind kind, String actionId, String fluidIdentity, int amountMb, int carrierSlot) {
        text(actionId);
        text(fluidIdentity);
        if (!fluidAction(kind) || amountMb < 1 || carrierSlot < 0 || carrierSlot >= 36) {
            throw new IllegalArgumentException("流体动作类型、mB或载体位置无效");
        }
        if(kind==Kind.FLUID_COLLECT){
            require(backpackFluid&&!backpackItemOutput()&&batch!=null&&pending==null&&(state==State.READY||state==State.WAITING_PROCESS),"流体收货须在专用背包批次中独占发起");
            require(plan.steps.get(stepIndex).node.output.equals(fluidIdentity)&&amountMb<=remainingOutput()
                    &&!productCarriers.containsKey(carrierSlot)&&(!backpackFluidSources||!filledCarriers.containsKey(carrierSlot)),"流体收货身份、剩余额度或容器位置不符");
            if(records.size()>=recordLimit){state=State.NEEDS_CONFIRMATION;throw new IllegalStateException("确认记录已达上限");}
            for(Record record:records){require(!record.action.actionId.equals(actionId),"流体动作身份已使用");}
            pending=new Pending(actionId,generation,stepIndex,kind,null,0,0,-1,fluidIdentity,amountMb,carrierSlot);
            return pending;
        }
        boolean existingFilledCarrier=kind==Kind.FLUID_FEED&&filledCarriers.containsKey(carrierSlot);
        require(hasFluidInputs && batch != null && pending == null && (remainingOutput() > 0||existingFilledCarrier)
                && (state == State.READY || state == State.WAITING_PROCESS), "当前批次不能新增流体投入");
        if (records.size() >= recordLimit) { state = State.NEEDS_CONFIRMATION; throw new IllegalStateException("确认记录已达上限"); }
        for (Record record : records) { require(!record.action.actionId.equals(actionId), "流体动作身份已使用"); }
        Pending filled = filledCarriers.get(carrierSlot);
        require(!carrierLifecycle || ownedCarriers.containsKey(carrierSlot), "流体动作须持有当前任务已取得的载体");
        long required = amount(fluidInputRequirements(batch), fluidIdentity);
        if(backpackFluid){
            // 背包原有满容器由联合物理回执证明，不虚构旧模式的取液或借桶所有权。
            long reserved=0;
            if(backpackFluidSources){for(Pending held:filledCarriers.values()){
                if(fluidIdentity.equals(held.fluidIdentity)){reserved=Math.addExact(reserved,held.amountMb);}
            }}
            long available=required-amount(fluidFedMb,fluidIdentity);
            Pending product=productCarriers.get(carrierSlot);
            if(product!=null){require(kind==Kind.FLUID_FEED&&mayConsumeProduct(product,fluidIdentity,amountMb),"背包材料不能占用非依赖产物槽");}
            if(kind==Kind.FLUID_TAKE){
                require(backpackFluidSources&&filled==null&&amountMb<=available-reserved,"来源取液须匹配未预留投入额度及空载体槽");
            }else{
                require(kind==Kind.FLUID_FEED,"背包流体材料动作无效");
                if(backpackFluidSources&&filled!=null){
                    require(fluidIdentity.equals(filled.fluidIdentity)&&amountMb==filled.amountMb&&amountMb<=available,"来源卸液必须匹配同槽原取液整件");
                }else{
                    // 已取源液占用本批投入额度，不能由另一预装满桶先消耗其收尾份额。
                    require(amountMb<=available-reserved,"背包投液不能消耗已取源液预留额度");
                }
            }
        } else if (kind == Kind.FLUID_TAKE) {
            require(filled == null && amountMb <= required - amount(fluidTakenMb, fluidIdentity), "载体已被占用或超出当前取液额度");
        } else {
            require(filled != null && fluidIdentity.equals(filled.fluidIdentity) && amountMb == filled.amountMb
                    && amountMb <= required - amount(fluidFedMb, fluidIdentity), "投液须匹配当前已确认取出的整件载体");
        }
        if (inputRuns < 0) { inputRuns = deliveryRuns(); }
        pending = new Pending(actionId, generation, stepIndex, kind, null, 0, 0, -1, fluidIdentity, amountMb, carrierSlot);
        return pending;
    }

    private boolean mayConsumeProduct(Pending product,String identity,int amountMb){
        if(!backpackFluidChain()||product.stepIndex>=stepIndex||product.stepIndex<0){return false;}
        ExecutionPlan.Node current=plan.steps.get(stepIndex).node;
        return (backpackFluidGraph?current.dependencies.contains(plan.steps.get(product.stepIndex).node.id)
                :current.dependencies.size()==1&&current.dependencies.get(0)==plan.steps.get(product.stepIndex).node.id)
                &&product.fluidIdentity.equals(identity)&&(partialFluidProducts?amountMb<=product.amountMb:product.amountMb==amountMb);
    }

    private long logisticsRemaining(Kind kind, String item, int inputSlot) {
        MachineInputConfiguration machine = machineInput();
        long cargo = amount(requiredDeposits, item) - amount(deposited, item);
        switch (kind) {
            case TAKE:
                require(remainingOutput() > 0, "输出已满足，不再取料");
                return amount(inputRequirements(batch), item) - amount(taken, item);
            case FEED:
                require(!currentWorkbench(), "工作台通过原生合成消费摆格材料");
                require(remainingOutput() > 0, "输出已满足，不再投料");
                long quota = amount(inputRequirements(batch), item) - amount(fed, item);
                if (machine != null) {
                    require(item.equals(machine.materials.get(inputSlot)), "投料须对应当前材料的明确物理输入槽");
                    long slotQuota = Math.multiplyExact(machine.actualQuantity(inputSlot), deliveryRuns())
                            - (fedSlots.containsKey(inputSlot) ? fedSlots.get(inputSlot) : 0);
                    quota = Math.min(quota, slotQuota);
                }
                return backpackOutput() ? quota : Math.min(quota, Math.min(cargo, amount(taken, item) - amount(fed, item)));
            case SOURCE_COLLECT:
                require(sourceGoalCollection,"旧会话不能收取共享来源中的目标产物");
                require(item.equals(plan.steps.get(stepIndex).node.output),"共享来源目标身份不符");
                return remainingOutput();
            case COLLECT:
                require(!currentWorkbench(), "工作台产物须由原生合成回执确认");
                require(item.equals(plan.steps.get(stepIndex).node.output), "配置输出的完整物品身份不符");
                return remainingOutput();
            case DEPOSIT:
                require(!backpackOutput(), "背包任务没有存放动作");
                if (remainingOutput() == 0) { return cargo; }
                long received = amount(returned, item);
                if (item.equals(plan.steps.get(stepIndex).node.output)) { received = Math.addExact(received, collected); }
                return Math.min(cargo, received - amount(deposited, item));
            case RETURN:
                throw new IllegalStateException("物流首片没有非空返还向量，不登记预测返还");
            case CRAFT:
                require(currentWorkbench() && state == State.READY && batch.runs == 1 && (backpackOutput() || taken.equals(batch.inputs))
                        && fed.isEmpty() && collected == 0 && item.equals(plan.steps.get(stepIndex).node.output),
                        "混合路线只允许当前工作台节点完整加工单份配方");
                return batch.outputCount;
            default: throw new IllegalStateException("未知物流动作");
        }
    }

    public boolean confirm(String actionId, long observedGeneration, long afterCount) {
        if (!mayConfirm(actionId, observedGeneration) || fluidAction(pending.kind)) { return false; }
        long expected = decreases(pending.kind) ? pending.beforeCount - pending.count : pending.beforeCount + pending.count;
        if (afterCount < 0 || afterCount != expected) { state = State.NEEDS_CONFIRMATION; return false; }
        // 全部验证完成后一次性写入；上限在动作发起前预留，待确认期间不允许第二个动作。
        Pending action = pending;
        switch (action.kind) {
            case TAKE: add(taken, action.item, action.count); break;
            case FEED:
                add(fed, action.item, action.count);
                if (machineInput() != null) { fedSlots.put(action.inputSlot, Math.addExact(fedSlots.containsKey(action.inputSlot) ? fedSlots.get(action.inputSlot) : 0, action.count)); }
                break;
            case CRAFT:
                fed.putAll(batch.inputs); collected += action.count; break;
            case COLLECT: case SOURCE_COLLECT: collected += action.count; break;
            case RETURN: add(returned, action.item, action.count); break;
            case DEPOSIT: add(deposited, action.item, action.count); break;
            case CARRIER_TAKE: ownedCarriers.put(action.inputSlot, action.item); break;
            case CARRIER_RETURN: ownedCarriers.remove(action.inputSlot); break;
            default: throw new IllegalStateException("未知动作");
        }
        if (inventoryLogistics && !backpackOutput()) {
            if (action.kind == Kind.TAKE || action.kind == Kind.COLLECT || action.kind == Kind.RETURN) {
                add(requiredDeposits, action.item, action.count);
            } else if (action.kind == Kind.FEED) {
                removeCargo(action.item, action.count);
            } else if (action.kind == Kind.CRAFT) {
                for (Map.Entry<String, Long> used : batch.inputs.entrySet()) { removeCargo(used.getKey(), used.getValue()); }
                add(requiredDeposits, action.item, action.count);
            }
        }
        recordConfirmation(action, afterCount);
        return true;
    }

    public boolean confirmFluid(String actionId, long observedGeneration, int verifiedMb) {
        if (!mayConfirm(actionId, observedGeneration) || !fluidAction(pending.kind)) { return false; }
        if (verifiedMb != pending.amountMb) { state = State.NEEDS_CONFIRMATION; return false; }
        Pending action = pending;
        if (action.kind == Kind.FLUID_TAKE) {
            add(fluidTakenMb, action.fluidIdentity, verifiedMb);
            filledCarriers.put(action.carrierSlot, action);
        } else if(action.kind==Kind.FLUID_COLLECT){
            collected=Math.addExact(collected,verifiedMb);
            productCarriers.put(action.carrierSlot,action);
        } else {
            add(fluidFedMb, action.fluidIdentity, verifiedMb);
            filledCarriers.remove(action.carrierSlot);
            if(backpackFluidChain()){
                Pending previous=productCarriers.get(action.carrierSlot);
                if(partialFluidProducts&&previous!=null&&previous.amountMb>verifiedMb){
                    // 残液沿原产物归属继续保护；实际容器身份由Store联合回执验证。
                    productCarriers.put(action.carrierSlot,new Pending(previous.actionId,previous.generation,previous.stepIndex,
                            previous.kind,previous.item,previous.count,previous.beforeCount,previous.inputSlot,
                            previous.fluidIdentity,previous.amountMb-verifiedMb,previous.carrierSlot));
                }else{productCarriers.remove(action.carrierSlot);}
            }
        }
        recordConfirmation(action, 0);
        return true;
    }

    private boolean mayConfirm(String actionId, long observedGeneration) {
        return pending != null && pending.actionId.equals(actionId) && observedGeneration == generation
                && pending.generation == generation && (state == State.READY || state == State.WAITING_PROCESS);
    }

    private void recordConfirmation(Pending action, long afterCount) {
        records.add(new Record(action, afterCount));
        batchLogs.get(batchLogs.size() - 1).endRecord = records.size();
        pending = null;
        if (inventoryLogistics) { state = remainingOutput() == 0 || fullyFed() ? State.WAITING_PROCESS : State.READY; }
        else if (fullyFed()) { state = State.WAITING_PROCESS; }
    }

    private void removeCargo(String item, long count) {
        long held = amount(requiredDeposits, item) - count;
        if (held == 0) { requiredDeposits.remove(item); } else { requiredDeposits.put(item, held); }
    }

    public void confirmUnknown(String actionId) {
        require(pending != null && pending.actionId.equals(actionId), "不存在匹配的在途动作");
        state = State.NEEDS_CONFIRMATION;
    }

    public void finishBatch() {
        require(inventoryLogistics || machineInput() == null, "机器实际产物与剩余投入尚未专用确认，不能凭预计产率完成");
        require(batch != null && pending == null && state == State.WAITING_PROCESS && (inventoryLogistics || fullyFed())
                && collected == batchOutputGoal() && remainingReturns().isEmpty() && deposited.equals(requiredDeposits)
                && filledCarriers.isEmpty() && ownedCarriers.isEmpty(),
                "当前步骤产物或返还尚未全部处理");
        long nextRuns = confirmedRuns + batch.runs;
        long nextGeneration = checkedGeneration();
        batchLogs.get(batchLogs.size() - 1).finished = true;
        confirmedRuns = nextRuns;
        if (confirmedRuns == runsFor(stepIndex)) { stepIndex++; confirmedRuns = 0; skipEmptySteps(); }
        batch = null; activeMode = null; clearPrecheck(); collected = 0;
        taken = new LinkedHashMap<String, Long>(); fed = new LinkedHashMap<String, Long>();
        returned = new LinkedHashMap<String, Long>(); deposited = new LinkedHashMap<String, Long>();
        requiredDeposits = new LinkedHashMap<String, Long>();
        fedSlots.clear();
        fluidTakenMb.clear();
        fluidFedMb.clear();
        inputRuns = -1;
        generation = nextGeneration;
        state = stepIndex == plan.steps.size() ? State.COMPLETED : State.PRECHECK;
    }

    /** 生成深度不可变纯数据；只有在协调器完成写前日志后才能派发真实动作。 */
    public Map<String, Object> checkpoint() {
        Map<String, Object> result = object("schemaVersion", carrierLifecycle ? 6L : mixedLogistics() ? 5L : hasFluidInputs ? 4L : inventoryLogistics ? 3L : machineInputs.isEmpty() ? 1L : 2L, "taskId", taskId, "worldKey", worldKey,
                "generation", generation, "state", state.name(), "recordLimit", (long) recordLimit,
                "stepIndex", (long) stepIndex, "confirmedRuns", confirmedRuns);
        List<Object> nodes = new ArrayList<Object>();
        for (ExecutionPlan.Step step : plan.steps) {
            ExecutionPlan.Node node = step.node;
            List<Object> dependencies = new ArrayList<Object>();
            for (Integer id : node.dependencies) { dependencies.add(id.longValue()); }
            Map<String, Object> entry = object("id", (long) node.id, "recipeKey", node.recipeKey, "output", node.output,
                    "target", node.target, "outputPerRun", node.outputPerRun, "inputs", new LinkedHashMap<String, Long>(node.inputsPerRun),
                    "returns", new LinkedHashMap<String, Long>(node.returnsPerRun), "dependencies", dependencies);
            if (hasFluidInputs) { entry.put("fluidInputsMb", node.fluidInputsMbPerRun); }
            nodes.add(entry);
        }
        List<Object> roots = new ArrayList<Object>();
        for (Integer id : plan.roots) { roots.add(id.longValue()); }
        result.put("plan", object("snapshotId", plan.snapshotId, "roots", roots, "nodes", nodes));
        if (inventoryLogistics) { result.put("inventoryLogistics", true); }
        if (mixedLogistics()) {
            List<Object> workbenches = new ArrayList<Object>();
            for (Integer node : workbenchNodes) { workbenches.add(node.longValue()); }
            result.put("workbenchNodes", workbenches);
        }
        if (inventoryLogistics || !machineInputs.isEmpty()) {
            List<Object> inputs = new ArrayList<Object>();
            for (MachineInputConfiguration input : machineInputs.values()) { inputs.add(input.toData()); }
            result.put("machineInputs", inputs);
        }
        List<Object> logs = new ArrayList<Object>();
        for (BatchLog log : batchLogs) {
            logs.add(object("mode", log.mode.name(), "firstRecord", (long) log.firstRecord,
                    "endRecord", (long) log.endRecord, "finished", log.finished));
        }
        result.put("batches", logs);
        List<Object> saved = new ArrayList<Object>();
        for (Record record : records) {
            Map<String, Object> action = actionData(record.action);
            if (fluidAction(record.action.kind)) { action.put("appliedMb", (long) record.action.amountMb); }
            else { action.put("afterCount", record.afterCount); }
            saved.add(action);
        }
        result.put("records", saved); result.put("pending", pending == null ? null : actionData(pending));
        if (plan.scoped()&&!backpackFluidGraph) {
            result.put("baseSchemaVersion", result.get("schemaVersion"));
            result.put("schemaVersion", 7L);
            result.put("plan", plan.toData());
        }
        if(backpackFluid){result.put("schemaVersion",sourceGoalCollection?19L:stockFluidItems?18L:partialFluidProducts?17L:backpackFluidGraph?16L:backpackFluidChain?15L:backpackItemOutput?(backpackFluidSources?14L:13L):backpackFluidSources?12L:hasFluidInputs?11L:10L);result.put("plan",plan.toData());}
        if(backpackFluidGraph){result.put("graphSources",backpackFluidSources);}
        if(initialFluidCredit>0){
            result.put("schemaVersion",20L);
            result.put("initialFluidCredit",initialFluidCredit);
        }
        if(stockFluidItems){result.put("stockPlan",stockPlan==null?null:stockPlan.toData());}
        else if(stockPlan!=null){
            result.put("stockBaseSchemaVersion",result.get("schemaVersion"));
            result.put("schemaVersion",stockPlan.legacyDeposits?8L:9L);
            result.put("stockPlan",stockPlan.toData());
        }
        return immutableObject(result);
    }

    /** 重放只用于纯验证；任何旧的预检权限都不会发布给调用方。 */
    public static TaskSession restore(Map<String, Object> checkpoint, String currentWorldKey) {
        long version = number(checkpoint.get("schemaVersion"), 1, 20);
        long fluidCredit=0;
        if(version==20){
            fluidCredit=number(checkpoint.get("initialFluidCredit"),1,Long.MAX_VALUE);
            Map<String,Object> base=new LinkedHashMap<String,Object>(checkpoint);
            base.remove("initialFluidCredit");base.put("schemaVersion",17L);
            checkpoint=base;version=17;
        }
        boolean backpackFluid=version>=10;
        // 外层版本确定恢复规则，旧库存决定仍按原规则重放。
        boolean legacyDeposits=version==8;
        Object stockData=null;
        if(version==18||version==19){
            require(checkpoint.containsKey("stockPlan"),"流体物品现货会话缺少决定字段");
            stockData=checkpoint.get("stockPlan");
            require(stockData==null||stockData instanceof Map<?,?>,"流体物品现货决定无效");
            Map<String,Object> base=new LinkedHashMap<String,Object>(checkpoint);base.remove("stockPlan");checkpoint=base;
        }
        if(legacyDeposits||version==9){
            stockData=checkpoint.get("stockPlan");require(stockData instanceof Map<?,?>,"现货会话缺少独立库存决定");version=number(checkpoint.get("stockBaseSchemaVersion"),7,7);
            Map<String,Object> base=new LinkedHashMap<String,Object>(checkpoint);base.remove("stockPlan");base.remove("stockBaseSchemaVersion");base.put("schemaVersion",version);checkpoint=base;
        }
        boolean scoped = version == 7;
        if (scoped) {
            version = number(checkpoint.get("baseSchemaVersion"), 1, 6);
            Map<String, Object> base = new LinkedHashMap<String, Object>(checkpoint);
            base.remove("baseSchemaVersion");
            base.put("schemaVersion", version);
            checkpoint = base;
        }
        boolean graphSources=false;
        if(version==16||version==17||version==18||version==19){
            graphSources=bool(checkpoint.get("graphSources"));
            Map<String,Object> base=new LinkedHashMap<String,Object>(checkpoint);base.remove("graphSources");checkpoint=base;
        }
        Map<String, Object> cp = version == 1 ? fields(checkpoint, "schemaVersion", "taskId", "worldKey", "generation", "state",
                "recordLimit", "stepIndex", "confirmedRuns", "plan", "batches", "records", "pending")
                : version == 2 ? fields(checkpoint, "schemaVersion", "taskId", "worldKey", "generation", "state", "recordLimit", "stepIndex", "confirmedRuns", "plan", "batches", "records", "pending", "machineInputs")
                : version == 5 ? fields(checkpoint, "schemaVersion", "taskId", "worldKey", "generation", "state", "recordLimit", "stepIndex", "confirmedRuns", "plan", "batches", "records", "pending", "machineInputs", "inventoryLogistics", "workbenchNodes")
                : fields(checkpoint, "schemaVersion", "taskId", "worldKey", "generation", "state", "recordLimit", "stepIndex", "confirmedRuns", "plan", "batches", "records", "pending", "machineInputs", "inventoryLogistics");
        require(version < 3 || bool(cp.get("inventoryLogistics")), "新物流存档必须显式声明物流模式");
        String world = string(cp.get("worldKey"));
        require(world.equals(currentWorldKey), "恢复任务不属于当前世界");
        long savedGeneration = number(cp.get("generation"), 0, Long.MAX_VALUE - 1);
        State savedState = State.valueOf(string(cp.get("state")));
        int limit = (int) number(cp.get("recordLimit"), 1, MAX_RECORDS);
        ExecutionPlan plan = scoped||backpackFluid ? ExecutionPlan.fromData(map(cp.get("plan"))) : readPlan(cp.get("plan"), version);
        require(!scoped || plan.scoped(), "范围会话缺少显式冻结步骤");
        List<MachineInputConfiguration> inputs = new ArrayList<MachineInputConfiguration>();
        if (version >= 2) {
            for (Object input : list(cp.get("machineInputs"), 512)) { inputs.add(MachineInputConfiguration.fromData(plan, map(input))); }
            require(version >= 3 || !inputs.isEmpty(), "新机器存档缺少实际输入契约");
        }
        Set<Integer> workbenches = new HashSet<Integer>();
        if (version == 5) {
            for (Integer node : integers(cp.get("workbenchNodes"))) { require(workbenches.add(node), "工作台节点重复"); }
            require(!workbenches.isEmpty(), "混合会话缺少工作台节点");
        }
        TaskSession restored = new TaskSession(plan, string(cp.get("taskId")), world, limit, inputs, version >= 3, workbenches, version == 6,backpackFluid,version==12||version==14||(version==16||version==17||version==18||version==19)&&graphSources,version==13||version==14,version==15,version==16||version==17||version==18||version==19,version==17,version==18||version==19,version==19);
        require(version==16||version==17||version==18||version==19||restored.hasFluidInputs == (version == 4 || version == 6 || version>=11), "流体会话格式与冻结计划不符");
        List<?> actions = list(cp.get("records"), limit);
        List<?> logs = list(cp.get("batches"), MAX_RECORDS + 1);
        Set<String> actionIds = new HashSet<String>();
        int nextRecord = 0;
        restored.start();
        if(fluidCredit>0){restored.applyInitialFluidCredit(fluidCredit);}
        if(stockData!=null){restored.applyStockPlan(StockPlan.fromData(plan,inputs,map(stockData),legacyDeposits));}
        for (int index = 0; index < logs.size(); index++) {
            Map<String, Object> log = fields(logs.get(index), "mode", "firstRecord", "endRecord", "finished");
            ExecutionPlan.Mode mode = ExecutionPlan.Mode.valueOf(string(log.get("mode")));
            int first = (int) number(log.get("firstRecord"), 0, actions.size());
            int end = (int) number(log.get("endRecord"), first, actions.size());
            boolean finished = bool(log.get("finished"));
            require(first == nextRecord && (finished || index == logs.size() - 1), "批次边界不连续");
            restored.replayPrecheck(mode);
            restored.beginBatch(mode);
            for (int recordIndex = first; recordIndex < end; recordIndex++) {
                Map<String, Object> record = actionFields(actions.get(recordIndex), version, true);
                Pending action = readAction(record, savedGeneration, actionIds, version);
                restored.replayPending(action);
                boolean confirmed = fluidAction(action.kind)
                        ? restored.confirmFluid(action.actionId, action.generation, (int) number(record.get("appliedMb"), 1, Integer.MAX_VALUE))
                        : restored.confirm(action.actionId, action.generation, number(record.get("afterCount"), 0, Long.MAX_VALUE));
                require(confirmed, "确认记录无法重放");
            }
            if (finished) { restored.finishBatch(); }
            nextRecord = end;
        }
        require(nextRecord == actions.size(), "存在未归属批次的动作");
        if (cp.get("pending") != null) {
            Map<String, Object> pending = actionFields(cp.get("pending"), version, false);
            Pending action = readAction(pending, savedGeneration, actionIds, version);
            restored.replayPending(action);
        }
        int savedStep = (int) number(cp.get("stepIndex"), 0, restored.plan.steps.size());
        // 零目标节点可在尚无批次的预检阶段跳过，不能据此跳过任何非零目标。
        if (restored.batch == null && savedStep > restored.stepIndex) { restored.skipEmptySteps(); }
        require(restored.stepIndex == savedStep && restored.confirmedRuns == number(cp.get("confirmedRuns"), 0, Long.MAX_VALUE),
                "存档进度与确认日志不符");
        require(savedGeneration >= (savedState == State.NEW ? 0 : 1), "存档代次与生命周期不符");
        require(savedState != State.NEW || logs.isEmpty() && actions.isEmpty() && cp.get("pending") == null
                && savedGeneration == 0 && savedStep == 0, "未启动任务包含执行记录");
        require(savedState != State.COMPLETED || restored.stepIndex == restored.plan.steps.size() && restored.batch == null,
                "伪造完成任务");
        require(savedState != State.WAITING_PROCESS || restored.fullyFed()
                || restored.inventoryLogistics && restored.batch != null && restored.remainingOutput() == 0, "等待状态与已确认物流账本不符");
        require(savedState != State.PAUSED || savedGeneration >= 2, "暂停状态代次无效");
        require(savedGeneration >= restored.generation || savedState == State.NEW, "存档代次早于执行日志");
        restored.generation = savedGeneration + 1;
        restored.clearPrecheck();
        restored.state = restored.pending != null || savedState == State.NEEDS_CONFIRMATION
                || !restored.inventoryLogistics && restored.batch != null && !restored.fed.isEmpty() && !restored.fullyFed()
                ? State.NEEDS_CONFIRMATION : State.PRECHECK;
        return restored;
    }

    private void replayPrecheck(ExecutionPlan.Mode mode) {
        skipEmptySteps();
        require(stepIndex < plan.steps.size(), "完成后存在多余批次");
        long runs = candidateBatch(mode).runs;
        require(approvePrecheck(generation, taskId, plan.snapshotId, worldKey, true, true, true, mode, runs, Processing.CLEAR),
                "批次无法重放预检");
    }
    private void replayPending(Pending action) {
        require(action.stepIndex == stepIndex && action.generation >= generation, "动作步骤或代次倒退");
        generation = action.generation;
        if (fluidAction(action.kind)) {
            beginFluid(action.kind, action.actionId, action.fluidIdentity, action.amountMb, action.carrierSlot);
        } else if (carrierAction(action.kind)) {
            require(action.count == 1, "载体搬运必须为单件");
            beginCarrier(action.kind, action.item, action.inputSlot, action.beforeCount);
        } else {
            begin(action.kind, action.item, action.count, action.beforeCount, action.inputSlot);
        }
        pending = action;
    }
    private static Map<String, Object> actionFields(Object value, long version, boolean record) {
        Map<String, Object> data = map(value);
        Kind kind = Kind.valueOf(string(data.get("kind")));
        require(kind!=Kind.SOURCE_COLLECT||version==19,"旧会话不能解释共享来源目标收货");
        boolean fluid = fluidAction(kind);
        require(!fluid || version == 4 || version == 6 || version>=10, "旧存档不能解释为流体动作");
        require(kind!=Kind.FLUID_COLLECT||version==10||version==11||version==12||version==15||version==16||version==17,"旧流体动作不能解释为背包收货");
        require(!carrierAction(kind) || version == 6, "旧存档不能解释为载体动作");
        List<String> names = new ArrayList<String>();
        Collections.addAll(names, "actionId", "generation", "stepIndex", "kind");
        if (fluid) {
            Collections.addAll(names, "fluidIdentity", "amountMb", "carrierSlot");
            if (record) { names.add("appliedMb"); }
        } else {
            Collections.addAll(names, "item", "count", "beforeCount");
            if (version >= 2) { names.add("inputSlot"); }
            if (record) { names.add("afterCount"); }
        }
        return fields(value, names.toArray(new String[0]));
    }
    private static Pending readAction(Map<String, Object> data, long generation, Set<String> actionIds, long version) {
        String id = string(data.get("actionId"));
        require(actionIds.add(id), "重复动作身份");
        Kind kind = Kind.valueOf(string(data.get("kind")));
        long actionGeneration = number(data.get("generation"), 1, generation);
        int step = (int) number(data.get("stepIndex"), 0, 511);
        if (fluidAction(kind)) {
            return new Pending(id, actionGeneration, step, kind, null, 0, 0, -1,
                    string(data.get("fluidIdentity")), (int) number(data.get("amountMb"), 1, Integer.MAX_VALUE),
                    (int) number(data.get("carrierSlot"), 0, 35));
        }
        return new Pending(id, actionGeneration, step, kind, string(data.get("item")), number(data.get("count"), 1, Long.MAX_VALUE),
                number(data.get("beforeCount"), 0, Long.MAX_VALUE), version == 1 ? -1 : (int)number(data.get("inputSlot"), -1, 4095));
    }
    private static ExecutionPlan readPlan(Object value, long version) {
        Map<String, Object> planData = fields(value, "snapshotId", "roots", "nodes");
        List<ExecutionPlan.Node> nodes = new ArrayList<ExecutionPlan.Node>();
        List<Integer> order = new ArrayList<Integer>();
        for (Object entry : list(planData.get("nodes"), 512)) {
            Map<String, Object> node = version == 4 || version == 6
                    ? fields(entry, "id", "recipeKey", "output", "target", "outputPerRun", "inputs", "returns", "fluidInputsMb", "dependencies")
                    : fields(entry, "id", "recipeKey", "output", "target", "outputPerRun", "inputs", "returns", "dependencies");
            int id = (int) number(node.get("id"), 0, 511); order.add(id);
            nodes.add(new ExecutionPlan.Node(id, string(node.get("recipeKey")), string(node.get("output")),
                    number(node.get("target"), 0, Long.MAX_VALUE), number(node.get("outputPerRun"), 1, Long.MAX_VALUE),
                    quantities(node.get("inputs")), quantities(node.get("returns")),
                    version == 4 || version == 6 ? quantities(node.get("fluidInputsMb")) : Collections.<String, Long>emptyMap(),
                    integers(node.get("dependencies")), true));
        }
        ExecutionPlan result = ExecutionPlan.compile(string(planData.get("snapshotId")), nodes, integers(planData.get("roots")));
        for (int i = 0; i < order.size(); i++) { require(order.get(i) == result.steps.get(i).node.id, "冻结计划步骤顺序不符"); }
        return result;
    }
    private static Map<String, Long> quantities(Object value) {
        Map<String, Object> map = map(value); require(map.size() <= 512, "配方物品项超限");
        Map<String, Long> result = new LinkedHashMap<String, Long>();
        for (Map.Entry<String, Object> e : map.entrySet()) { result.put(string(e.getKey()), number(e.getValue(), 1, Long.MAX_VALUE)); }
        return result;
    }
    private static List<Integer> integers(Object value) {
        List<Integer> result = new ArrayList<Integer>();
        for (Object id : list(value, 512)) { result.add((int) number(id, 0, 511)); }
        return result;
    }
    private Map<String, Object> actionData(Pending action) {
        if (fluidAction(action.kind)) {
            return object("actionId", action.actionId, "generation", action.generation, "stepIndex", (long) action.stepIndex,
                    "kind", action.kind.name(), "fluidIdentity", action.fluidIdentity, "amountMb", (long) action.amountMb,
                    "carrierSlot", (long) action.carrierSlot);
        }
        Map<String, Object> result = object("actionId", action.actionId, "generation", action.generation, "stepIndex", (long) action.stepIndex,
                "kind", action.kind.name(), "item", action.item, "count", action.count, "beforeCount", action.beforeCount);
        if (inventoryLogistics || !machineInputs.isEmpty()) { result.put("inputSlot", (long)action.inputSlot); }
        return result;
    }
    private static Map<String, Object> object(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) { result.put((String) pairs[i], pairs[i + 1]); }
        return result;
    }
    private static Map<String, Object> fields(Object value, String... names) {
        Map<String, Object> result = map(value);
        require(result.size() == names.length, "存档字段数量不符");
        for (String name : names) { require(result.containsKey(name), "缺少存档字段：" + name); }
        return result;
    }
    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        if (!(value instanceof Map<?, ?>)) { throw new IllegalArgumentException("应为存档对象"); }
        for (Object key : ((Map<?, ?>) value).keySet()) { if (!(key instanceof String)) { throw new IllegalArgumentException("字段名无效"); } }
        return (Map<String, Object>) value;
    }
    private static List<?> list(Object value, int limit) {
        if (!(value instanceof List<?>) || ((List<?>) value).size() > limit) { throw new IllegalArgumentException("存档列表无效或超限"); }
        return (List<?>) value;
    }
    private static long number(Object value, long min, long max) {
        if (!(value instanceof Long) && !(value instanceof Integer)) { throw new IllegalArgumentException("存档必须使用精确整数"); }
        long result = ((Number) value).longValue();
        if (result < min || result > max) { throw new IllegalArgumentException("存档整数超界"); }
        return result;
    }
    private static String string(Object value) {
        if (!(value instanceof String)) { throw new IllegalArgumentException("存档文本无效"); }
        text((String) value); return (String) value;
    }
    private static boolean bool(Object value) {
        if (!(value instanceof Boolean)) { throw new IllegalArgumentException("存档布尔值无效"); }
        return (Boolean) value;
    }
    private static Map<String, Object> immutableObject(Map<String, Object> value) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> entry : value.entrySet()) { result.put(entry.getKey(), immutable(entry.getValue())); }
        return Collections.unmodifiableMap(result);
    }
    private static Object immutable(Object value) {
        if (value instanceof Map<?, ?>) { return immutableObject(map(value)); }
        if (value instanceof List<?>) {
            List<Object> result = new ArrayList<Object>();
            for (Object item : (List<?>) value) { result.add(immutable(item)); }
            return Collections.unmodifiableList(result);
        }
        return value;
    }

    private boolean fullyFed() {
        if (batch == null) { return false; }
        if (machineInput() == null && !inventoryLogistics) { return fed.equals(batch.inputs); }
        Map<String, Long> actual = inputRequirements(batch);
        Map<String, Long> fluids = fluidInputRequirements(batch);
        return (!actual.isEmpty() || !fluids.isEmpty()) && fed.equals(actual) && fluidFedMb.equals(fluids);
    }
    private void clearPrecheck() { verifiedMode = null; verifiedRuns = -1; }
    private void skipEmptySteps() {
        while (stepIndex < plan.steps.size() && runsFor(stepIndex) == 0) { stepIndex++; }
    }
    private static boolean decreases(Kind kind) { return kind == Kind.FEED || kind == Kind.DEPOSIT || kind == Kind.CARRIER_RETURN; }
    private static boolean carrierAction(Kind kind) { return kind == Kind.CARRIER_TAKE || kind == Kind.CARRIER_RETURN; }
    private static boolean fluidAction(Kind kind) { return kind == Kind.FLUID_TAKE || kind == Kind.FLUID_FEED || kind==Kind.FLUID_COLLECT; }
    private static long amount(Map<String, Long> map, String key) { Long amount = map.get(key); return amount == null ? 0 : amount; }
    private static void add(Map<String, Long> map, String key, long count) { map.put(key, Math.addExact(amount(map, key), count)); }
    private long checkedGeneration() {
        if (generation == Long.MAX_VALUE) { throw new IllegalStateException("会话代次已达上限"); } return generation + 1;
    }
    private void nextGeneration() { generation = checkedGeneration(); }
    private static void require(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }
    private static void text(String value) {
        if (value == null || value.isEmpty() || value.length() > 65536) { throw new IllegalArgumentException("会话身份无效"); }
    }
}
