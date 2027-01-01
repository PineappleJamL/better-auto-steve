package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Objects;
import java.util.Collections;
import java.util.List;

/** 串行调度只凭端口确认推进，端口负责走路、物理权限和持久搬运确认。 */
public final class SerialRouteRun {
    public interface Ports {
        /** 仅供本轮的只读统计使用，不能恢复执行。 */
        default void reportTerminal(String phase){}
        default Map<String,String> failureDetails(){return Collections.emptyMap();}
        default Map<String,String> batchFailureDetails(int recipeNodeId,SerialRoute.Node node){return failureDetails();}
        default ExecutionPlan recipePlan(){return null;}
        /** 仅诊断已选中的当前批次，不按库存或上一轮的步骤猜测配方。 */
        default int failureBatchRecipe(){return -1;}
        Boolean goalMet() throws Exception;
        Progress step(SerialRoute.Node node, long remaining) throws Exception;
        Progress finishRound() throws Exception;
        /** 新配方规划只开放本批次步骤；旧路线原样返回。 */
        default SerialRoute.Node plannedNode(SerialRoute.Node node){return node;}
        default Missing preflightMissing(){return null;}
        default boolean stockOnlyItem(String identity){return false;}
        default long requiredOutput(SerialRoute.Node node){return node.pickupThreshold();}
        default List<Map<String,Object>> collectionProgress(){return Collections.emptyList();}
        default String reviewNodeId(int recipeNodeId){return null;}
        default int reviewNodeIndex(int recipeNodeId){return -1;}
        default String reviewNodeId(int recipeNodeId,String identity,boolean input){return reviewNodeId(recipeNodeId);}
        default int reviewNodeIndex(int recipeNodeId,String identity,boolean input){return reviewNodeIndex(recipeNodeId);}
    }
    public static final class NodeFailure extends Exception {
        private static final long serialVersionUID=1L;
        public final int recipeNodeId;
        public final String identity;
        public final boolean input;
        private final String stage;
        /** 未分类失败不得伪装成输入或输出问题节点。 */
        public NodeFailure(int recipeNodeId,Throwable cause){this(recipeNodeId,"",true,cause);}
        public NodeFailure(int recipeNodeId,String identity,boolean input,Throwable cause){
            this(recipeNodeId,identity,input,null,cause);
        }
        public NodeFailure(int recipeNodeId,String stage,Throwable cause){this(recipeNodeId,"",true,stage,cause);}
        private NodeFailure(int recipeNodeId,String identity,boolean input,String stage,Throwable cause){
            super(cause.getMessage(),cause);this.recipeNodeId=recipeNodeId;this.identity=identity;this.input=input;this.stage=stage;
        }
    }
    /** 批次试排时尚无活动步骤，保留准确的输入节点及本次实物证据。 */
    public static final class FluidInputFailure extends Exception {
        private static final long serialVersionUID=1L;
        private final String nodeId;
        private final transient Progress problem;
        public FluidInputFailure(String nodeId,Progress problem){
            super(problem.blockage());
            if(problem.kind!=Progress.Kind.BLOCKED){throw new IllegalArgumentException("需要流体投料受阻记录");}
            this.nodeId=Objects.requireNonNull(nodeId);this.problem=problem;
        }
    }
    public interface CatalystPorts extends Ports {
        /** 只返回已落盘版本，文件操作尚未完成时返回 null。 */
        CatalystLedger.Snapshot pollCheckpoint() throws Exception;
        void saveCheckpoint(CatalystLedger.Snapshot snapshot) throws Exception;
        default CatalystLedger.Snapshot prepareBatch(CatalystLedger.Snapshot snapshot)throws Exception{return snapshot;}
        void beginNode(SerialRoute.Node node) throws Exception;
        /** 归还结果必须先与实物回执一起持久确认。 */
        Progress returnCatalysts(CatalystLedger.Snapshot snapshot) throws Exception;
    }

    public static final class Progress {
        private enum Kind { BUSY, WAITING, DEFER_OUTPUT, BLOCKED, SHORTAGE, VERIFIED, DONE }
        private final Kind kind;
        private final long count;
        private final String reason;
        private List<Map<String,Object>> reasonItems=Collections.emptyList();
        private String failureNodeId;

        private Progress(Kind kind, long count, String reason) {
            this.kind = kind;
            this.count = count;
            this.reason = reason;
        }

        public static Progress busy() { return new Progress(Kind.BUSY, 0, ""); }
        public static Progress busy(String reason) { return new Progress(Kind.BUSY, 0, reason); }
        public static Progress waiting() { return new Progress(Kind.WAITING, 0, ""); }
        public static Progress deferOutput() { return new Progress(Kind.DEFER_OUTPUT, 0, ""); }
        public static Progress blocked(String reason) {
            TaskConfiguration.text(reason);
            return new Progress(Kind.BLOCKED, 0, reason);
        }
        public static Progress blockedAt(String reason,String nodeId){
            Progress result=blocked(reason);
            result.failureNodeId=Objects.requireNonNull(nodeId);
            return result;
        }
        public static Progress blocked(String reason,Map<String,Long> items) {
            Progress result=blocked(reason);
            List<Map<String,Object>> rows=new java.util.ArrayList<>();
            items.forEach((item,count)->rows.add(TaskConfiguration.data("identity",item,"amount",count)));
            result.reasonItems=Collections.unmodifiableList(rows);
            return result;
        }
        public static Progress occupiedOutput(String reason,String identity,long amount,int slot,String cause){
            Progress result=blocked(reason);
            result.reasonItems=Collections.singletonList(TaskConfiguration.data("identity",identity,"amount",amount,
                    "fluid",false,"outputSlot",slot,"occupancyCause",cause));
            return result;
        }
        public static Progress blockedOutput(String reason,String identity,boolean fluid,long available,long missing,boolean denied,int slot) {
            Progress result=blocked(reason);
            result.reasonItems=Collections.singletonList(TaskConfiguration.data("identity",identity,"amount",available,
                    "fluid",fluid,"outputMissing",missing,"denied",denied,"outputSlot",fluid?null:slot));
            return result;
        }
        /** 空位是当前观察值，不是整批返还必需的格数。未能确认的实物量或空位传 -1。 */
        public static Progress blockedFluidInput(String identity,long required,long available,int emptySlots,String cause){
            String reason;
            if("SPACE".equals(cause)){reason="背包无法容纳返还的流体容器或余液";}
            else if("SOURCE".equals(cause)){reason="兼容容器的取液容量不足";}
            else if("QUANTITY".equals(cause)){reason="现有容器无法按量投液";}
            else if("LIMIT".equals(cause)){reason="流体容器组合核对达到上限";}
            else{cause="UNKNOWN";reason="无法确认流体容器能否按量投料";}
            Progress result=blocked(reason+"，需 "+required+" mB"+(available<0?"":"，可用 "+available+" mB")
                    +(emptySlots<0?"":"，背包空位 "+emptySlots));
            result.reasonItems=Collections.singletonList(TaskConfiguration.data("identity",identity,"amount",required,
                    "fluid",true,"fluidInput",cause,"available",available<0?null:available,"emptySlots",emptySlots<0?null:emptySlots));
            return result;
        }
        public static Progress shortage(long missing) {
            if (missing < 1) { throw new IllegalArgumentException("缺料量必须为正"); }
            return new Progress(Kind.SHORTAGE, missing, "");
        }
        public static Progress verified(long count) {
            if (count < 1) { throw new IllegalArgumentException("确认搬运量必须为正"); }
            return new Progress(Kind.VERIFIED, count, "");
        }
        public static Progress done() { return new Progress(Kind.DONE, 0, ""); }
        public boolean finished(){return kind==Kind.DONE;}
        public boolean waitingForOutput(){return kind==Kind.WAITING;}
        public String blockage(){return kind==Kind.BLOCKED?reason:null;}
        public boolean shortage(){return kind==Kind.SHORTAGE;}
        public long missingCount(){return shortage()?count:0;}
    }

    private enum Phase { CHECKPOINT, GOAL, NODE, SHORTAGE, ROUND, RETURN, COMPLETE_RETURN, PAUSED, BLOCKED, COMPLETED }

    public static final class Missing {
        public final String identity;
        public final boolean fluid;
        public final boolean preflight;
        public final int nodeIndex;
        public final long amount, remaining;
        public final List<Map<String,Object>> reasonItems;
        private Missing(SerialRoute.Node node, int nodeIndex, long amount, long remaining) {
            this.preflight = false;
            this.identity = node.identity;
            this.fluid = node.kind.fluid();
            this.nodeIndex = nodeIndex;
            this.amount = amount;
            this.remaining = remaining;
            this.reasonItems=Collections.singletonList(TaskConfiguration.data("identity",identity,"amount",amount,"fluid",fluid));
        }
        public static Missing preflight(String identity,boolean fluid,long missing,long required){
            if(missing<1||required<missing){throw new IllegalArgumentException("预检缺料数量无效");}
            return new Missing(identity,fluid,missing,required,-1,Collections.singletonList(
                    TaskConfiguration.data("identity",identity,"amount",missing,"fluid",fluid)));
        }
        public static Missing preflight(String identity,boolean fluid,long missing,long required,List<SerialRecipePlan.Missing> allMissing){
            return preflight(identity,fluid,missing,required,-1,allMissing);
        }
        public static Missing preflight(String identity,boolean fluid,long missing,long required,int nodeIndex,
                List<SerialRecipePlan.Missing> allMissing){
            Missing first=preflight(identity,fluid,missing,required);
            if(allMissing==null){allMissing=Collections.emptyList();}
            List<Map<String,Object>> items=new java.util.ArrayList<>();
            for(SerialRecipePlan.Missing item:allMissing){
                Map<String,Object> row=new java.util.LinkedHashMap<>();row.put("identity",item.identity);row.put("amount",item.amount);row.put("fluid",item.fluid);
                items.add(Collections.unmodifiableMap(row));
            }
            return new Missing(first.identity,first.fluid,first.amount,first.remaining,nodeIndex,items);
        }
        public static Missing preflightDetails(String identity,boolean fluid,long missing,long required,int nodeIndex,
                List<Map<String,Object>> allMissing){
            Missing first=preflight(identity,fluid,missing,required);
            List<Map<String,Object>> items=new java.util.ArrayList<>();
            if(allMissing!=null){for(Map<String,Object> row:allMissing){items.add(Collections.unmodifiableMap(new java.util.LinkedHashMap<>(row)));}}
            return new Missing(first.identity,first.fluid,first.amount,first.remaining,nodeIndex,items);
        }
        private Missing(String identity,boolean fluid,long amount,long remaining,int nodeIndex,List<Map<String,Object>> items){
            this.preflight = true;
            TaskConfiguration.text(identity);this.identity=identity;this.fluid=fluid;this.nodeIndex=nodeIndex;this.amount=amount;this.remaining=remaining;
            this.reasonItems=Collections.unmodifiableList(new java.util.ArrayList<>(items));
        }
    }

    private final SerialRoute route;
    private final Ports ports;
    private final CatalystPorts catalyst;
    private Phase phase = Phase.GOAL;
    private int index;
    private long remaining, rounds;
    private boolean waiting;
    private final ArrayDeque<Integer> deferredOutputs=new ArrayDeque<>();
    private int afterOutputs=-1;
    private int reviewIndex = -1;
    private int preparingBatch = -1;
    private Integer failureRecipe;
    private Map<String,Object> dependency;
    private SerialRoute.Node failureReviewNode;
    private CatalystLedger.Debt returningDebt;
    private Map<String,String> failureDetails=Collections.emptyMap();
    private List<Map<String,Object>> collectionProgress=Collections.emptyList();
    private String reason = "正在核对成品实际库存";
    private List<Map<String,Object>> reasonItems=Collections.emptyList();
    private Missing missing;
    private long awaitingRevision;

    public SerialRouteRun(SerialRoute route, Ports ports) {
        this(route,ports,null);
    }

    public static SerialRouteRun withCatalysts(SerialRoute route,CatalystPorts ports){
        if(route.catalystBindings.isEmpty()){throw new IllegalArgumentException("催化剂任务需要已绑定的配方和原生槽");}
        return new SerialRouteRun(route,ports,ports);
    }

    private SerialRouteRun(SerialRoute route,Ports ports,CatalystPorts catalyst) {
        this.route = Objects.requireNonNull(route);
        this.ports = Objects.requireNonNull(ports);
        this.catalyst=catalyst;
        String issue = route.configurationProblem(ports.recipePlan());
        if (!issue.isEmpty()) { block(issue,null,configurationIndex(issue),"核对路线配置",null); }
    }

    public boolean running() {
        return phase!=Phase.PAUSED&&phase!=Phase.BLOCKED&&phase!=Phase.COMPLETED;
    }

    public Missing missing() { return missing; }
    public boolean checkingGoal(){return phase==Phase.GOAL;}
    public boolean confirmingRound(){return phase==Phase.ROUND;}

    /** 仅活动运行器里的缺料点能恢复，仍由端口重新读取背包并确认投料。 */
    public void retryMissing() {
        if (phase != Phase.SHORTAGE) { throw new IllegalStateException("当前节点未在等待补料"); }
        // 预检中的步骤编号只负责定位。补料后必须重查实物，真正的半途缺料才沿用剩余投入量。
        phase = missing.preflight?Phase.GOAL:Phase.NODE;
        missing = null;
        reason = "正在重新核对投料";
    }

    public void stopForMissing(String detail) {
        if (phase == Phase.SHORTAGE) { block(detail); }
    }

    public void pause() {
        if (running()) {
            phase = Phase.PAUSED;
            clearProgress();
            reason = "已停止本轮；再次开始将重新核对现场";
        }
    }

    /** 每次开始都创建新一轮，终止的动作和进度不能成为续跑来源。 */
    public boolean resume() {
        return false;
    }

    public Map<String, Object> status() {
        SerialRoute.Node current = (phase == Phase.NODE || phase == Phase.SHORTAGE)&&index>=0&&index<route.nodes.size() ? nodeAt(index) : null;
        SerialRoute.Node review=phase==Phase.BLOCKED?failureReviewNode:reviewIndex<0?null:nodeAt(reviewIndex);
        return TaskConfiguration.data("phase", phase.name(), "index", index, "rounds", rounds,
                "failureAction",failureDetails.get("failureAction"),"failureTarget",failureDetails.get("failureTarget"),
                "failureStage",failureDetails.get("failureStage"),"failureSlot",failureDetails.get("failureSlot"),
                "failureMaterial",failureDetails.get("failureMaterial"),
                "failureMachine",failureDetails.get("failureMachine"),"feedState",failureDetails.get("feedState"),
                "feedConfirmed",failureDetails.get("feedConfirmed"),
                "batchFeedState",failureDetails.get("batchFeedState"),"failureProduct",failureDetails.get("failureProduct"),
                "failureRecipe",failureRecipe,"materialLabel",failureDetails.get("materialLabel"),"dependency",dependency,
                "unverifiedStorage",failureDetails.get("unverifiedStorage"),
                "remaining", remaining, "reason", reason, "running", running(),
                "reasonItems",reasonItems,
                "nodeId", current == null ? null : current.id, "nodeCount", route.nodes.size(),
                "nodeKind", current == null ? null : current.kind.name(),
                "nodeIdentity", current == null ? null : current.identity,
                "nodeAmount", displayAmount(current),
                "collectionProgress",collectionProgress,
                "waiting", waiting, "reviewIndex", reviewIndex,
                "reviewNodeId", review==null?null:review.id,
                "reviewNodeKind",review==null?null:review.kind.name(),
                "reviewNodeIdentity",review==null?null:review.identity,
                "reviewNodeAmount",displayAmount(review));
    }
    private Long displayAmount(SerialRoute.Node node){
        return node==null||node.kind.collection()||node.kind.catalyst()?null:
                node.kind.input()||node.kind.circuit()||node.kind.craft()?node.amount:ports.requiredOutput(node);
    }

    public void tick() {
        if (!running()) { return; }
        try {
            switch (phase) {
                case CHECKPOINT:
                    confirmTransition();
                    break;
                case GOAL:
                    Boolean met = ports.goalMet();
                    if (met == null) { return; }
                    if (met) {
                        if(catalyst==null||rounds==0){complete();}
                        else{saveTransition(confirmedCheckpoint().withProgress(returnIndex(),0,rounds),Phase.CHECKPOINT);}
                    } else if(ports.preflightMissing()!=null){
                        index=-1;
                        handleMissing(ports.preflightMissing(),"投料前发现缺料，等待选择补料任务");
                    } else if (route.nodes.isEmpty()) {
                        block("路线没有执行节点");
                    } else {
                        if(catalyst==null){startNode(0);}
                        else{advanceCheckpoint(0);}
                    }
                    break;
                case NODE:
                    advanceNode();
                    break;
                case ROUND:
                    Progress round = Objects.requireNonNull(ports.finishRound());
                    if (round.kind == Progress.Kind.BLOCKED) {
                        if(round.failureNodeId==null){block(round.reason);}
                        else{block(round.reason,null,routeIndex(round.failureNodeId),failureStage(),null);}
                    } else if (round.kind == Progress.Kind.DONE) {
                        // 严格走完排序后的整轮，再读取背包实物判断下一轮。
                        long completedRounds=Math.addExact(rounds,1);
                        if(catalyst==null){rounds=completedRounds;phase=Phase.GOAL;reason="正在核对成品实际库存";}
                        else{saveTransition(confirmedCheckpoint().withProgress(-1,0,completedRounds),Phase.CHECKPOINT);}
                    } else if (round.kind == Progress.Kind.WAITING) {
                        block("本轮确认无法继续");
                    }
                    break;
                case RETURN:
                    returnCatalysts();
                    break;
                case COMPLETE_RETURN:
                    CatalystLedger.Snapshot completed=catalyst.pollCheckpoint();
                    if(completed!=null&&completed.revision>=awaitingRevision){
                        if(!completed.completed()){throw new IllegalStateException("催化剂归还尚未完成持久确认");}
                        complete();
                    }
                    break;
                default:
                    break;
            }
        } catch (Exception error) {
            Throwable cause=error instanceof NodeFailure?error.getCause():error;
            if(cause instanceof FluidInputFailure&&phase==Phase.GOAL){
                blockFluidInput((FluidInputFailure)cause);
                return;
            }
            if(cause instanceof SerialRecipePlan.DependencyFailure){
                blockDependency((SerialRecipePlan.DependencyFailure)cause);
                return;
            }
            String detail = error.getMessage();
            block(detail == null || detail.isEmpty() ? error.getClass().getSimpleName() : detail,
                    error instanceof NodeFailure?(NodeFailure)error:null);
        }
    }

    private void confirmTransition()throws Exception {
        CatalystLedger.Snapshot stored=catalyst.pollCheckpoint();
        if(stored==null||stored.revision<awaitingRevision){return;}
        if(stored.pending!=null){block("上一笔搬运结果待核对，任务已停止");return;}
        preparingBatch=-1;
        rounds=stored.rounds;
        if(stored.nextNode<0){
            phase=Phase.GOAL;reason="正在核对成品实际库存";
        }else if(stored.nextNode==returnIndex()){
            phase=Phase.RETURN;reason="正在取回催化剂";
        }else if(stored.nextNode==route.nodes.size()){
            phase=Phase.ROUND;index=stored.nextNode;reason="正在确认本轮完成";
        }else{
            startNode(stored.nextNode);
            remaining=stored.remaining;
            SerialRoute.Node node=nodeAt(index);
            catalyst.beginNode(node);
        }
    }

    private void returnCatalysts()throws Exception {
        returningDebt=null;
        CatalystLedger.Snapshot stored=catalyst.pollCheckpoint();
        if(stored==null){return;}
        returningDebt=stored.debts.isEmpty()?null:stored.debts.get(0);
        Progress progress=Objects.requireNonNull(catalyst.returnCatalysts(stored));
        if(progress.kind==Progress.Kind.BLOCKED){
            reasonItems=progress.reasonItems;
            block(progress.reason);
        }else if(progress.kind==Progress.Kind.DONE){
            saveTransition(confirmedCheckpoint().completeReturn(returnIndex()),Phase.COMPLETE_RETURN);
        }
    }

    private CatalystLedger.Snapshot confirmedCheckpoint()throws Exception {
        CatalystLedger.Snapshot stored=catalyst.pollCheckpoint();
        if(stored==null||stored.pending!=null){throw new IllegalStateException("动作进度未持久确认");}
        return stored;
    }

    private int returnIndex(){return route.nodes.size()+1;}

    private void saveTransition(CatalystLedger.Snapshot draft,Phase next)throws Exception {
        catalyst.saveCheckpoint(draft);
        awaitingRevision=Math.addExact(draft.revision,1);
        phase=next;
    }

    private void advanceCheckpoint(int next)throws Exception {
        next=nextIndex(next);
        SerialRoute.Node node=next<route.nodes.size()?nodeAt(next):null;
        long count=node!=null&&(node.kind.input()||node.kind.craft())?node.amount:0;
        CatalystLedger.Snapshot stored=confirmedCheckpoint();
        if(rounds==0&&stored.revision!=0&&stored.nextNode<0){
            throw new IllegalStateException("启动必须使用本轮空白催化剂记录");
        }
        if(route.recipes!=null&&stored.nextNode<0){
            // 写入与轮询之间尚未进入首步骤。只记诊断位置，不提前推进执行游标。
            if(node!=null){preparingBatch=next;}
            stored=catalyst.prepareBatch(stored);
        }
        saveTransition(stored.withProgress(next,count,rounds),Phase.CHECKPOINT);
    }

    private void complete(){
        phase=Phase.COMPLETED;
        clearProgress();
        reason="目标已满足";
    }

    private void advanceNode() throws Exception {
        SerialRoute.Node node = nodeAt(index);
        Progress progress;
        try{progress=Objects.requireNonNull(ports.step(node, remaining));}
        finally{
            // 停止会释放执行端，已确认的数量仍供运行摘要显示。
            if(node.kind.collection()){
                List<Map<String,Object>> latest=ports.collectionProgress();
                if(!latest.isEmpty()){collectionProgress=latest;}
            }
        }
        waiting = progress.kind == Progress.Kind.WAITING;
        switch (progress.kind) {
            case BLOCKED:
                reasonItems=progress.reasonItems;
                block(progress.reason);
                return;
            case SHORTAGE:
                if (!node.kind.input() || progress.count > remaining) {
                    throw new IllegalStateException("缺料结果不符合当前投料节点");
                }
                handleMissing(new Missing(node, index, progress.count, remaining),"等待处理缺料");
                return;
            case BUSY:
                if(!progress.reason.isEmpty()){reason=progress.reason;}
                else if(!node.kind.craft()){reason=activeReason(node);}
                return;
            case DEFER_OUTPUT:
                // 只借用本批连续的同类独立收货步骤。回访时不再让位，也不能越过投料等其它步骤。
                int following=nextIndex(index+1);
                if(catalyst==null&&afterOutputs<0&&(node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind==SerialRoute.Kind.FLUID_OUTPUT)
                        &&following<route.nodes.size()&&nodeAt(following).kind==node.kind){
                    deferredOutputs.addLast(index);
                    startNode(following);
                }else{reason=activeReason(node);}
                return;
            case WAITING:
                if(node.kind.collection()){reason="等待共用收货缺项；全部收齐后进入下一步";}
                else if (node.kind.circuit()) { block("编程电路未确认"); }
                else if (node.kind.catalyst()) { block("催化剂未确认在位"); }
                else if (node.kind.craft()) { block("工作台合成未确认"); }
                else if (node.kind.input()) { block("输入材料暂不可用"); }
                else { reason = "等待至少 " + ports.requiredOutput(node) + (node.kind.fluid() ? " mB" : " 件") + "目标产物"; }
                return;
            case VERIFIED:
                if(node.kind.collection()){reason="共用收货已确认部分资源，继续等待缺项";return;}
                if (node.kind.circuit()||node.kind.catalyst()) { throw new IllegalStateException("配置节点需要独立完成确认"); }
                if (node.kind.input() || node.kind.craft()) {
                    if (progress.count > remaining) { throw new IllegalStateException("已确认数量超出当前节点设定"); }
                    remaining -= progress.count;
                    if(catalyst!=null&&confirmedCheckpoint().remaining!=remaining){
                        throw new IllegalStateException("本次实物确认与检查点的剩余量不一致");
                    }
                    if (remaining > 0) { return; }
                }
                break;
            case DONE:
                if ((node.kind.input() || node.kind.craft()) && remaining != 0) { throw new IllegalStateException("操作尚未达到设定数量"); }
                break;
            default:
                throw new IllegalStateException("未知路线动作结果");
        }
        int next = nextIndex(index + 1);
        if(catalyst!=null){advanceCheckpoint(next);return;}
        if(afterOutputs<0&&!deferredOutputs.isEmpty()
                &&(next==route.nodes.size()||nodeAt(next).kind!=node.kind)){
            afterOutputs=next;
        }
        if(afterOutputs>=0){
            if(!deferredOutputs.isEmpty()){startNode(deferredOutputs.removeFirst());return;}
            next=afterOutputs;
            afterOutputs=-1;
        }
        if (next == route.nodes.size()) {
            phase = Phase.ROUND;
            reason = "正在确认本轮完成";
            index = next;
        } else {
            startNode(next);
        }
    }

    private void startNode(int next) {
        next=nextIndex(next);
        if(next==route.nodes.size()){
            index=next;phase=Phase.ROUND;reason="正在确认本批配方完成";return;
        }
        waiting = false;
        index = next;
        // 停止后仅用于定位配置，不作为再次开始的续跑位置。
        reviewIndex = next;
        SerialRoute.Node node = nodeAt(index);
        collectionProgress=Collections.emptyList();
        remaining = node.kind.input() || node.kind.craft() ? node.amount : 0;
        phase = Phase.NODE;
        reason = activeReason(node);
        if (!node.ready()) { block("未完成节点设置",null,index,"核对路线配置",null); }
    }
    private void handleMissing(Missing shortage,String waitingReason){
        reasonItems=shortage.reasonItems;
        if(shortage.nodeIndex>=0){reviewIndex=shortage.nodeIndex;}
        if(!shortage.fluid&&ports.stockOnlyItem(shortage.identity)){
            if(reasonItems.isEmpty()){reasonItems=Collections.singletonList(TaskConfiguration.data("identity",shortage.identity,"amount",shortage.amount));}
            block("仅从现货供应，缺少 "+shortage.amount+" 件",null,shortage.nodeIndex,"核对材料",shortage.identity);
            return;
        }
        missing=shortage;phase=Phase.SHORTAGE;reason=waitingReason;
    }
    private SerialRoute.Node nodeAt(int position){return ports.plannedNode(route.nodes.get(position));}
    private int nextIndex(int position){
        while(position<route.nodes.size()&&nodeAt(position)==null){position++;}
        return position;
    }

    private static String activeReason(SerialRoute.Node node) {
        if (node.kind.collection()) { return "正在按精确数量共用收货"; }
        if (node.kind.circuit()) { return "正在设置编程电路"; }
        if (node.kind.catalyst()) { return "正在检查催化剂"; }
        if (node.kind.craft()) { return "正在备料或在工作台合成"; }
        return node.kind.input() ? "正在投料" : "正在检查产物";
    }

    private void block(String detail){block(detail,null);}

    private int configurationIndex(String issue){
        // 配置检查按原路线返回明确的步骤编号。此时没有执行游标。
        for(int i=0;i<route.nodes.size();i++){
            if(issue.startsWith("第 "+(i+1)+" 个节点：")){return i;}
        }
        return -1;
    }
    private int routeIndex(String id){
        if(id!=null){
            for(int i=0;i<route.nodes.size();i++){if(id.equals(route.nodes.get(i).id)){return i;}}
        }
        return -1;
    }
    private void locateFailure(int at,Integer recipe){
        reviewIndex=at>=0&&at<route.nodes.size()?at:-1;
        failureReviewNode=reviewIndex<0?null:route.nodes.get(reviewIndex);
        if(failureReviewNode!=null){
            SerialRoute.Node planned=ports.plannedNode(failureReviewNode);
            if(planned!=null&&planned.id.equals(failureReviewNode.id)){failureReviewNode=planned;}
        }
        SerialRecipeConfiguration.Group group=failureReviewNode==null||route.recipes==null?null:route.recipes.groupFor(failureReviewNode.id);
        failureRecipe=recipe!=null?recipe:group==null?null:group.recipeNodeId;
    }

    private void blockFluidInput(FluidInputFailure failure){
        locateFailure(routeIndex(failure.nodeId),null);
        failureDetails=new java.util.LinkedHashMap<>(ports.batchFailureDetails(failureRecipe==null?-1:failureRecipe,failureReviewNode));
        failureDetails.put("failureStage","核对流体投料");
        failureDetails.put("failureAction","核对流体投料，本批尚未派发");
        if(failureReviewNode!=null){failureDetails.put("failureMaterial",failureReviewNode.identity);}
        reasonItems=failure.problem.reasonItems;
        reason=failure.problem.reason;
        phase=Phase.BLOCKED;
        clearProgress();
    }

    /** 仅保存排序现场的纯数据。此处可用量受执行顺序和预留影响，不能当作整链缺口。 */
    public static Map<String,Object> dependencyDetails(SerialRecipePlan.DependencyFailure failure){
        return TaskConfiguration.data("recipeId",failure.recipeId,"searchLimited",failure.searchLimited,
                "identity",failure.identity,"fluid",failure.fluid,"required",failure.required,"available",failure.available);
    }

    private void blockDependency(SerialRecipePlan.DependencyFailure failure){
        dependency=dependencyDetails(failure);
        boolean identifiedMaterial=failure.identity!=null&&failure.required>0;
        locateFailure(failure.recipeId>=0&&identifiedMaterial?ports.reviewNodeIndex(failure.recipeId,failure.identity,true):-1,
                failure.recipeId<0?null:failure.recipeId);
        reasonItems=identifiedMaterial?Collections.singletonList(TaskConfiguration.data("identity",failure.identity,
                "fluid",failure.fluid,"amount",failure.required)):Collections.emptyList();
        failureDetails=new java.util.LinkedHashMap<>(ports.batchFailureDetails(failure.recipeId,failureReviewNode));
        failureDetails.put("failureStage","核对配方执行顺序");
        failureDetails.put("failureAction","核对配方执行顺序，本批尚未派发");
        if(identifiedMaterial){failureDetails.put("failureMaterial",failure.identity);}
        if(!reasonItems.isEmpty()){failureDetails.put("materialLabel","该步所需材料");}
        reason=failure.searchLimited?"配方执行顺序核对达到上限":"未能确定可执行的配方顺序";
        phase=Phase.BLOCKED;
        clearProgress();
    }

    private void block(String detail,NodeFailure failure) {
        if(missing!=null&&phase==Phase.SHORTAGE){block(detail,failure,missing.nodeIndex,"核对材料",missing.identity);}
        else{block(detail,failure,-1,null,null);}
    }

    private void block(String detail,NodeFailure failure,int knownIndex,String knownStage,String material) {
        // 终止会释放执行端，先冻结步骤、实物回执和现场，不能从清零后的进度推断投料。
        SerialRecipePlan.BindingFailure binding=failure!=null&&failure.getCause() instanceof SerialRecipePlan.BindingFailure
                ?(SerialRecipePlan.BindingFailure)failure.getCause():null;
        boolean currentNode=phase==Phase.NODE&&knownStage==null;
        boolean returning=phase==Phase.RETURN&&returningDebt!=null;
        if(failure!=null){
            // 同一配方可能多槽投入同料。只用已知槽或唯一对应的材料，不从配方首步猜测。
            int at=binding!=null&&binding.routeNodeId!=null?routeIndex(binding.routeNodeId)
                    :failure.identity==null||failure.identity.isEmpty()?-1:
                    ports.reviewNodeIndex(failure.recipeNodeId,failure.identity,failure.input);
            if(at<0&&currentNode&&binding==null&&failure.stage==null&&index>=0&&index<route.nodes.size()){
                // 已在节点内执行，只有当前游标与失败配方可以相互核实时才补上具体步骤。
                String activeId=route.nodes.get(index).id;
                SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.groupFor(activeId);
                if(group!=null&&group.recipeNodeId==failure.recipeNodeId||route.recipes==null
                        &&index==ports.reviewNodeIndex(failure.recipeNodeId)&&activeId.equals(ports.reviewNodeId(failure.recipeNodeId))){
                    at=index;
                }
            }
            locateFailure(at,failure.recipeNodeId);
        }else if(knownStage!=null){
            locateFailure(knownIndex,null);
        }else if(preparingBatch>=0){
            locateFailure(preparingBatch,null);
        }else if(currentNode){
            locateFailure(index,null);
        }else if(returning){
            CatalystRouteBindings.Binding bindingForDebt=route.catalystBindings.stream()
                    .filter(value->value.inputs.contains(returningDebt.nodeId)&&value.collection.equals(returningDebt.collectionNodeId))
                    .findFirst().orElse(null);
            locateFailure(bindingForDebt==null?-1:routeIndex(bindingForDebt.setup),
                    bindingForDebt==null?null:bindingForDebt.recipeNodeId);
        }else{
            int selected=phase==Phase.ROUND||phase==Phase.GOAL?ports.failureBatchRecipe():-1;
            locateFailure(-1,selected<0?null:selected);
        }
        String stage=knownStage!=null?knownStage:failure!=null&&failure.stage!=null?failure.stage:failureStage();
        SerialRoute.Node review=failureReviewNode;
        boolean batch=failureRecipe!=null||review!=null;
        failureDetails=new java.util.LinkedHashMap<>(batch?ports.batchFailureDetails(failureRecipe==null?-1:failureRecipe,review):ports.failureDetails());
        if(currentNode||returning){
            // 实际动作的端点优先。当前动作明确存在却没有端点时，不借用计划位置。
            Map<String,String> live=ports.failureDetails();
            if(live.containsKey("failureTarget")||live.containsKey("failureAction")){
                failureDetails.remove("failureTarget");failureDetails.remove("failureSlot");
            }
            for(Map.Entry<String,String> entry:live.entrySet()){
                if("failureTarget".equals(entry.getKey())||"failureAction".equals(entry.getKey())||"failureSlot".equals(entry.getKey())
                        ||"failureMaterial".equals(entry.getKey())||"batchFeedState".equals(entry.getKey())){
                    failureDetails.put(entry.getKey(),entry.getValue());
                }else if(entry.getValue()!=null){failureDetails.putIfAbsent(entry.getKey(),entry.getValue());}
            }
        }else if(!batch&&(phase!=Phase.GOAL||knownStage!=null)){
            // 整轮缺料或记录失败没有单步位置，不借用前一个读取位置。
            failureDetails.remove("failureTarget");failureDetails.remove("failureSlot");failureDetails.remove("failureMachine");
            failureDetails.remove("failureAction");failureDetails.remove("failureMaterial");
        }
        if(phase==Phase.ROUND&&review==null){
            // 整批收货或写入记录失败不指向任何一个输入端口。
            failureDetails.remove("failureTarget");failureDetails.remove("failureSlot");
        }
        failureDetails.put("failureStage",stage);
        if((failure!=null&&failure.stage!=null)||knownStage!=null){failureDetails.put("failureAction",stage);}
        failureDetails.putIfAbsent("failureAction",preparingBatch>=0?"确认批次记录，本批尚未派发":
                failureRecipe!=null&&phase==Phase.GOAL?"核对配方批次，本批尚未派发":stage);
        if(material!=null){failureDetails.put("failureMaterial",material);}
        else if(returning){failureDetails.put("failureMaterial",returningDebt.identity);}
        else if(binding!=null&&binding.candidate!=null){failureDetails.put("failureMaterial",binding.candidate.identity);}
        else if(failure!=null&&failure.identity!=null&&!failure.identity.isEmpty()){failureDetails.put("failureMaterial",failure.identity);}
        else if(review!=null&&review.identity!=null){failureDetails.putIfAbsent("failureMaterial",review.identity);}
        if(failureRecipe!=null&&knownStage==null&&(phase==Phase.GOAL||preparingBatch>=0)){
            // 只展示本批计划。未生成批次时，准确定位的材料只能附上原配置量。
            List<Map<String,Object>> items=new java.util.ArrayList<>();
            SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.group(failureRecipe);
            if(binding!=null&&binding.candidate!=null&&review!=null){
                SerialRecipeConfiguration.Candidate candidate=binding.candidate;
                items.add(TaskConfiguration.data("identity",candidate.identity,"amount",candidate.amount,"fluid",candidate.fluid));
            }else if(group!=null&&(preparingBatch>=0||review==null&&failure!=null&&"".equals(failure.identity)&&failure.stage==null)){
                for(SerialRoute.Node configured:route.nodes){
                    if(!group.nodeIds.contains(configured.id)){continue;}
                    SerialRoute.Node input=preparingBatch>=0?ports.plannedNode(configured):configured;
                    if(input!=null&&input.kind.input()&&input.amount>0){
                        items.add(TaskConfiguration.data("identity",input.identity,"amount",input.amount,"fluid",input.kind.fluid()));
                    }
                }
            }else if(review!=null&&review.identity!=null&&!review.kind.craft()&&review.amount>0){
                items.add(TaskConfiguration.data("identity",review.identity,"amount",review.amount,"fluid",review.kind.fluid()));
            }
            if(!items.isEmpty()){
                failureDetails.put("materialLabel",preparingBatch>=0?"本批计划投入":"相关材料（配置量）");
                reasonItems=Collections.unmodifiableList(items);
            }
        }
        reason = (phase == Phase.NODE || phase == Phase.SHORTAGE)&&reviewIndex>=0 ? "节点 " + (reviewIndex + 1) + "：" + detail : detail;
        phase = Phase.BLOCKED;
        clearProgress();
    }

    private String failureStage(){
        if(preparingBatch>=0){return "准备配方批次";}
        switch(phase){
            case GOAL: return "核对库存与配方";
            case NODE: return "执行配方步骤";
            case SHORTAGE: return "核对材料";
            case CHECKPOINT: return "确认任务记录";
            case ROUND: return "核对本批完成情况";
            case RETURN: return "取回模具";
            case COMPLETE_RETURN: return "确认模具归还记录";
            default: return "执行任务";
        }
    }

    private void clearProgress() {
        // 诊断通道故障不能将已完成的任务改成受阻，也不能妨碍撤销执行权。
        try{ports.reportTerminal(phase.name());}catch(RuntimeException|LinkageError ignored){ }
        waiting = false;
        index = 0;
        deferredOutputs.clear();afterOutputs=-1;
        remaining = 0;
        rounds = 0;
        missing = null;
    }
}
