package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidTransfer;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 会话、配置和双端事实同文件提交；未闭合意图只恢复待核对，不派发实际动作。 */
public final class TaskRuntimeStore {
    private TaskRuntimeStore() {}
    private static final TaskSessionStore.Validator VALIDATOR = new TaskSessionStore.Validator() {
        @Override public void validate(Map<String, Object> data) { Envelope.fromData(data); }
    };
    public static void write(Path path, Envelope envelope) throws IOException {
        if (envelope == null) { throw new IllegalArgumentException("缺少运行存档"); }
        TaskSessionStore.writeValidated(path, envelope.toData(), TaskSessionStore.MAX_BYTES, VALIDATOR);
    }
    public static Envelope read(Path path) throws IOException {
        return Envelope.fromData(TaskSessionStore.readValidated(path, VALIDATOR));
    }

    /** 尚无任何搬运事实的流体图允许重新确认配置，绝不清除已投或未知的历史。 */
    public static Envelope refreshUnstartedFluidConfiguration(Envelope saved,org.betterautosteve.plan.ExecutionPlan plan,
            TaskConfiguration config,List<MachineInputConfiguration> inputs) {
        if(saved==null||config==null||plan==null||inputs==null){throw new IllegalArgumentException("缺少原任务或当前配置");}
        TaskSession old=saved.restore(saved.configuration.worldKey);
        if(!old.backpackFluidGraph()||old.hasInitialFluidCredit()||!old.plan.sameTreeAndScope(plan)||!old.worldKey.equals(config.worldKey)
                ||!config.backpackOutput||config.bindingRevision<=saved.configuration.bindingRevision
                ||old.stepIndex()!=0||old.confirmedRuns()!=0||!old.records().isEmpty()||old.pending()!=null
                ||"COMPLETED".equals(saved.session.get("state"))||saved.pendingIntent!=null||saved.pendingWorkbench!=null
                ||saved.pendingFluid!=null||saved.pendingFluidResult!=null||!saved.receipts.isEmpty()
                ||!saved.workbenchReceipts.isEmpty()||!saved.fluidReceipts.isEmpty()||!saved.backpackRechecks.isEmpty()
                ||saved.furnaceFacts!=null||!old.ownedCarriers().isEmpty()||!old.productCarriers().isEmpty()||!old.sourcedFluidCarriers().isEmpty()){
            throw new IllegalStateException("原流体任务已有动作、在途记录或路线变化，不能替换冻结配置");
        }
        if(inputs.size()!=old.machineInputs().size()){throw new IllegalArgumentException("实际投入配置已改变");}
        java.util.Set<String> previousBackpack=new java.util.HashSet<String>(),nextBackpack=new java.util.HashSet<String>();
        for(Binding binding:saved.configuration.bindings){if(binding.role==Role.BACKPACK){previousBackpack.add(binding.endpoint.physicalSlotId());}}
        for(Binding binding:config.bindings){if(binding.role==Role.BACKPACK){nextBackpack.add(binding.endpoint.physicalSlotId());}}
        if(!previousBackpack.equals(nextBackpack)){throw new IllegalArgumentException("原玩家背包或维度已改变");}
        java.util.Set<Integer> nodes=new java.util.HashSet<Integer>();
        for(MachineInputConfiguration input:inputs){
            MachineInputConfiguration previous=old.machineInputs().get(input.node.id);
            if(!nodes.add(input.node.id)||previous==null||!previous.toData().get("slots").equals(input.toData().get("slots"))){
                throw new IllegalArgumentException("实际投入槽或单次量已改变，不能刷新来源");
            }
        }
        Map<String,Object> refreshed=new LinkedHashMap<String,Object>(saved.session);
        refreshed.put("graphSources",config.fluidBindings.stream().anyMatch(binding->binding.role==Role.SOURCE));
        // 原会话保留taskId、generation、完整冻结计划、批日志与原背包基线；联合codec再次核验新许可。
        return new Envelope(refreshed,config,null,saved.receipts,null,saved.workbenchReceipts,null,
                saved.initialBackpack,saved.privateReserved,null,saved.fluidReceipts,null,saved.backpackRechecks);
    }

    private static long sessionSchema(Map<String, Object> session) {
        long version = number(session, "schemaVersion");
        if(version==8||version==9){version=number(session,"stockBaseSchemaVersion");}
        return version == 7 ? number(session, "baseSchemaVersion") : version;
    }

    public static final class Envelope {
        public final Map<String, Object> session;
        public final TaskConfiguration configuration;
        public final TransferIntent pendingIntent;
        public final List<TransferReceipt> receipts;
        public final WorkbenchTransaction.Intent pendingWorkbench;
        public final List<WorkbenchTransaction.Receipt> workbenchReceipts;
        public final FurnaceProcessFacts furnaceFacts;
        public final List<WorkbenchTransaction.Stack> initialBackpack;
        public final List<Integer> privateReserved;
        public final Map<Integer,List<WorkbenchTransaction.Stack>> backpackRechecks;
        public final GenericFluidTransfer.Request pendingFluid;
        public final List<GenericFluidTransfer.Result> fluidReceipts;
        public final GenericFluidTransfer.Result pendingFluidResult;
        public Envelope(Map<String, Object> session, TaskConfiguration configuration,
                TransferIntent pendingIntent, List<TransferReceipt> receipts) {
            this(session, configuration, pendingIntent, receipts, null, Collections.<WorkbenchTransaction.Receipt>emptyList());
        }
        public Envelope(Map<String, Object> session, TaskConfiguration configuration,
                TransferIntent pendingIntent, List<TransferReceipt> receipts, WorkbenchTransaction.Intent pendingWorkbench,
                List<WorkbenchTransaction.Receipt> workbenchReceipts) {
            this(session,configuration,pendingIntent,receipts,pendingWorkbench,workbenchReceipts,null);
        }
        public Envelope(Map<String,Object> session,TaskConfiguration configuration,TransferIntent pendingIntent,
                List<TransferReceipt> receipts,WorkbenchTransaction.Intent pendingWorkbench,
                List<WorkbenchTransaction.Receipt> workbenchReceipts,FurnaceProcessFacts furnaceFacts) {
            this(session,configuration,pendingIntent,receipts,pendingWorkbench,workbenchReceipts,furnaceFacts,
                    Collections.<WorkbenchTransaction.Stack>emptyList(),Collections.<Integer>emptyList());
        }
        public Envelope(Map<String,Object> session,TaskConfiguration configuration,TransferIntent pendingIntent,
                List<TransferReceipt> receipts,WorkbenchTransaction.Intent pendingWorkbench,
                List<WorkbenchTransaction.Receipt> workbenchReceipts,FurnaceProcessFacts furnaceFacts,
                List<WorkbenchTransaction.Stack> initialBackpack,List<Integer> privateReserved) {
            this(session,configuration,pendingIntent,receipts,pendingWorkbench,workbenchReceipts,furnaceFacts,initialBackpack,privateReserved,
                    null,Collections.<GenericFluidTransfer.Result>emptyList(),null);
        }
        public Envelope(Map<String,Object> session,TaskConfiguration configuration,TransferIntent pendingIntent,
                List<TransferReceipt> receipts,WorkbenchTransaction.Intent pendingWorkbench,
                List<WorkbenchTransaction.Receipt> workbenchReceipts,FurnaceProcessFacts furnaceFacts,
                List<WorkbenchTransaction.Stack> initialBackpack,List<Integer> privateReserved,GenericFluidTransfer.Request pendingFluid,
                List<GenericFluidTransfer.Result> fluidReceipts,GenericFluidTransfer.Result pendingFluidResult) {
            this(session,configuration,pendingIntent,receipts,pendingWorkbench,workbenchReceipts,furnaceFacts,initialBackpack,
                    privateReserved,pendingFluid,fluidReceipts,pendingFluidResult,Collections.emptyMap());
        }
        Envelope(Map<String,Object> session,TaskConfiguration configuration,TransferIntent pendingIntent,
                List<TransferReceipt> receipts,WorkbenchTransaction.Intent pendingWorkbench,
                List<WorkbenchTransaction.Receipt> workbenchReceipts,FurnaceProcessFacts furnaceFacts,
                List<WorkbenchTransaction.Stack> initialBackpack,List<Integer> privateReserved,GenericFluidTransfer.Request pendingFluid,
                List<GenericFluidTransfer.Result> fluidReceipts,GenericFluidTransfer.Result pendingFluidResult,
                Map<Integer,List<WorkbenchTransaction.Stack>> backpackRechecks) {
            if (configuration == null || session == null || receipts == null || workbenchReceipts == null
                    || receipts.size() > TaskSession.MAX_RECORDS || workbenchReceipts.size() > TaskSession.MAX_RECORDS
                    || fluidReceipts==null||fluidReceipts.size()>TaskSession.MAX_RECORDS||receipts.size()+workbenchReceipts.size()+fluidReceipts.size()>TaskSession.MAX_RECORDS) {
                throw new IllegalArgumentException("运行存档边界无效");
            }
            // 先完整重放v1契约，不能用envelope绕过旧schema的严格恢复。
            TaskSession checked = TaskSession.restore(session, configuration.worldKey);
            if(checked.backpackFluid()&&(!backpackRechecks.isEmpty()&&!checked.sourceGoalCollection()||pendingWorkbench!=null||!workbenchReceipts.isEmpty()||furnaceFacts!=null)){
                throw new IllegalArgumentException("背包流体首片不能重写背包事实或携带内部加工记录");
            }
            if(configuration.backpackOutput && !checked.backpackOutput()
                    || checked.stockPlan()!=null&&!checked.stockPlan().configuration.toData().equals(configuration.toData())){
                throw new IllegalArgumentException("现货决定不属于运行配置，不能改变可用库存角色");
            }
            validateMachineInputs(checked, configuration);
            if(checked.mixedLogistics()&&(pendingFluid!=null||!fluidReceipts.isEmpty()||pendingFluidResult!=null||!configuration.fluidBindings.isEmpty())){throw new IllegalArgumentException("混合首片不能同时解释流体联合事实");}
            if((pendingFluid!=null||!fluidReceipts.isEmpty()||pendingFluidResult!=null)&&sessionSchema(session)!=4&&!checked.carrierLifecycle()&&!checked.backpackFluid()){throw new IllegalArgumentException("旧会话不能携带流体联合事实");}
            if(initialBackpack==null||privateReserved==null){throw new IllegalArgumentException("初始背包基线缺失");}
            if(checked.inventoryLogistics()) {
                if(furnaceFacts!=null||!checked.mixedLogistics()&&(pendingWorkbench!=null||!workbenchReceipts.isEmpty())
                        ||initialBackpack.size()!=36||privateReserved.size()!=36){throw new IllegalArgumentException("物流存档须完整背包基线且不含内部加工事实");}
                for(int slot=0;slot<36;slot++) {
                    WorkbenchTransaction.Stack initial=initialBackpack.get(slot);Integer reserved=privateReserved.get(slot);
                    if(initial==null||reserved==null||reserved!=(configuration.backpackOutput?0:initial.count)){
                        throw new IllegalArgumentException("物流初始预留与当前背包策略不一致");
                    }
                }
            }else if(!initialBackpack.isEmpty()||!privateReserved.isEmpty()){throw new IllegalArgumentException("旧模式不能带物流基线");}
            if (!checked.worldKey.equals(configuration.worldKey)) { throw new IllegalArgumentException("配置不属于任务世界"); }
            for (Binding binding : configuration.bindings) {
                boolean found = false;
                for (org.betterautosteve.plan.ExecutionPlan.Step step : checked.plan.steps) {
                    if (step.node.id == binding.stepNodeId) { found = true; break; }
                }
                if (!found) { throw new IllegalArgumentException("配置引用未冻结步骤"); }
            }
            for(FluidBinding binding:configuration.fluidBindings){
                boolean found=false;
                for(org.betterautosteve.plan.ExecutionPlan.Step step:checked.plan.steps){
                    if(step.node.id==binding.stepNodeId&&(binding.role==Role.OUTPUT
                            ?checked.backpackFluid()&&step.node.outputKind==org.betterautosteve.plan.ExecutionPlan.OutputKind.FLUID_MB&&step.node.output.equals(binding.fluidIdentity)
                            :(!checked.backpackFluid()||binding.role==Role.INPUT||checked.backpackFluidSources())&&step.node.fluidInputsMbPerRun.containsKey(binding.fluidIdentity))){found=true;break;}
                }
                if(!found||sessionSchema(session)!=4&&!checked.carrierLifecycle()&&!checked.backpackFluid()){throw new IllegalArgumentException("流体配置引用未冻结流体路线或旧会话");}
            }
            List<TaskSession.Record> records = checked.records();
            Map<Integer,List<WorkbenchTransaction.Stack>> rechecks = new java.util.TreeMap<Integer,List<WorkbenchTransaction.Stack>>();
            for (Map.Entry<Integer,List<WorkbenchTransaction.Stack>> entry : backpackRechecks.entrySet()) {
                if (!checked.backpackOutput() || entry.getKey() < 0 || entry.getKey() > records.size()
                        || entry.getValue().size() != 36 || entry.getValue().contains(null)) {
                    throw new IllegalArgumentException("背包重新核对的位置或槽记录无效");
                }
                rechecks.put(entry.getKey(),Collections.unmodifiableList(new ArrayList<WorkbenchTransaction.Stack>(entry.getValue())));
            }
            this.backpackRechecks = Collections.unmodifiableMap(rechecks);
            if (records.size() != receipts.size() + workbenchReceipts.size()+fluidReceipts.size()) { throw new IllegalArgumentException("每条确认记录必须有唯一真实回执"); }
            Map<String, TransferReceipt> transfers = new LinkedHashMap<String, TransferReceipt>();
            Map<String, WorkbenchTransaction.Receipt> crafts = new LinkedHashMap<String, WorkbenchTransaction.Receipt>();
            for (TransferReceipt receipt : receipts) {
                if (receipt == null || receipt.intent.kind == TaskSession.Kind.CRAFT
                        || transfers.put(receipt.intent.actionId, receipt) != null) { throw new IllegalArgumentException("双端回执缺失、重复或冒充加工"); }
            }
            for (WorkbenchTransaction.Receipt receipt : workbenchReceipts) {
                if (receipt == null || crafts.put(receipt.intent.actionId, receipt) != null
                        || transfers.containsKey(receipt.intent.actionId)) { throw new IllegalArgumentException("加工回执缺失或重复"); }
            }
            Map<String,GenericFluidTransfer.Result> fluids=new LinkedHashMap<String,GenericFluidTransfer.Result>();
            for(GenericFluidTransfer.Result receipt:fluidReceipts){
                if(receipt==null||!receipt.confirmed||fluids.put(receipt.request.actionId,GenericFluidTransfer.Result.fromData(receipt.evidence))!=null
                        ||transfers.containsKey(receipt.request.actionId)||crafts.containsKey(receipt.request.actionId)){throw new IllegalArgumentException("流体回执缺失、重复或未确认");}
            }
            Map<String, Long> sequences = new LinkedHashMap<String, Long>();
            Map<String, SlotFact> history = new LinkedHashMap<String, SlotFact>();
            Map<Integer, CarrierFact> carriers = new LinkedHashMap<Integer, CarrierFact>();
            Map<Integer, SourceCarrierFact> sourced = new LinkedHashMap<Integer, SourceCarrierFact>();
            java.util.Set<Integer> products = new java.util.HashSet<Integer>();
            Map<Integer,ProductCarrierFact> productFacts = new LinkedHashMap<Integer,ProductCarrierFact>();
            if(checked.inventoryLogistics()) {
                for(Endpoint endpoint:configuration.bindingsFor(checked.plan.steps.get(0).node.id,Role.BACKPACK)) {
                    WorkbenchTransaction.Stack initial=initialBackpack.get(endpoint.slot);
                    remember(history,endpoint,initial.item,initial.count,initial.slotLimit,initial.stackLimit);
                }
            }
            int confirmed = 0;
            for (TaskSession.Record record : records) {
                applyBackpackRecheck(history,configuration,checked,carriers,sourced,products,initialBackpack,privateReserved,rechecks.get(confirmed++));
                TaskSession.Pending action = record.action;
                if(fluidAction(action)){
                    GenericFluidTransfer.Result receipt=fluids.remove(action.actionId);
                    if(receipt==null){throw new IllegalArgumentException("流体动作缺少真实联合回执");}
                    checkFluid(checked,configuration,receipt.request,action,privateReserved);
                    productFluid(checked,products,productFacts,receipt.request,action,true);
                    if(checked.backpackFluidSources()){sourceFluid(sourced,receipt.request,action,true);}
                    if(checked.carrierLifecycle()){carrierFluid(carriers,receipt.request,action,receipt.backpackAfter,true);}
                    fluidBackpack(history,checked,configuration,receipt.request,receipt.request.backpackBefore,false);
                    fluidBackpack(history,checked,configuration,receipt.request,receipt.backpackAfter,true);
                    validatePrivate(history,configuration,checked,initialBackpack,privateReserved);
                    if(record.afterCount!=0){throw new IllegalArgumentException("流体确认不得借物品数量字段");}
                    checkSequence(sequences,receipt.request.episode,receipt.request.sequence,receipt.request.sequence);
                    if(action.kind==TaskSession.Kind.FLUID_COLLECT){
                        products.add(action.carrierSlot);
                        if(checked.backpackFluidChain()){productFacts.put(action.carrierSlot,new ProductCarrierFact(receipt.request,action));}
                    }
                }else if (action.kind == TaskSession.Kind.CRAFT) {
                    WorkbenchTransaction.Receipt receipt = crafts.remove(action.actionId);
                    if (receipt == null) { throw new IllegalArgumentException("加工动作缺少原生多槽回执"); }
                    checkWorkbench(checked, configuration, receipt.intent, action,privateReserved);
                    workbenchBefore(history, checked, configuration, receipt.intent);
                    workbenchAfter(history, checked, configuration, receipt.intent, receipt.after);
                    if(checked.mixedLogistics()){validatePrivate(history,configuration,checked,initialBackpack,privateReserved);}
                    long outputTotal = outputCount(receipt.after,action.item) - receipt.returnedCount(action.item);
                    if (record.afterCount != outputTotal) { throw new IllegalArgumentException("加工确认与真实背包产物总量不符"); }
                    checkSequence(sequences, receipt.episode, receipt.intent.serverSequence, receipt.serverSequence);
                } else {
                    TransferReceipt receipt = transfers.remove(action.actionId);
                    if (receipt == null) { throw new IllegalArgumentException("搬运动作缺少双端回执"); }
                    checkIntent(checked, configuration, receipt.intent, action);
                    protectProducts(products,receipt.intent);
                    protectSourceCarriers(sourced,receipt.intent);
                    if(checked.carrierLifecycle()){carrierTransfer(carriers,receipt.intent,action,privateReserved,true);}
                    transferBefore(history, receipt.intent,checked,configuration,privateReserved);
                    remember(history, receipt.intent.source, receipt.sourceItemAfter, receipt.sourceAfter, receipt.intent.sourceLimit, null);
                    remember(history, receipt.intent.target, receipt.targetItemAfter, receipt.targetAfter, receipt.intent.targetLimit, null);
                    if(checked.inventoryLogistics()){validatePrivate(history,configuration,checked,initialBackpack,privateReserved);}
                    long expected = decreases(receipt.intent.kind) ? receipt.sourceAfter : receipt.targetAfter;
                    if (record.afterCount != expected) { throw new IllegalArgumentException("回执与会话确认差量不符"); }
                    checkSequence(sequences, receipt.episode, receipt.intent.serverSequence, receipt.serverSequence);
                }
            }
            applyBackpackRecheck(history,configuration,checked,carriers,sourced,products,initialBackpack,privateReserved,rechecks.get(confirmed));
            if(checked.backpackFluidSources()&&!sourced.keySet().equals(checked.sourcedFluidCarriers().keySet())){
                throw new IllegalArgumentException("来源载体的真实未投记录与会话不符");
            }
            if(checked.backpackFluidChain()&&!products.equals(checked.productCarriers().keySet())){
                throw new IllegalArgumentException("跨节点产物槽的物理记录与会话不符");
            }
            if (!transfers.isEmpty() || !crafts.isEmpty()||!fluids.isEmpty()) { throw new IllegalArgumentException("存在未归属真实回执"); }
            int pendingCount=(pendingIntent==null?0:1)+(pendingWorkbench==null?0:1)+(pendingFluid==null?0:1);
            if(pendingCount>1||(checked.pending()==null)!=(pendingCount==0)){
                throw new IllegalArgumentException("会话pending与唯一真实意图不完整");
            }
            if (pendingIntent != null) {
                if (checked.pending().kind == TaskSession.Kind.CRAFT) { throw new IllegalArgumentException("双端意图不能替代加工意图"); }
                checkIntent(checked, configuration, pendingIntent, checked.pending());
                protectProducts(products,pendingIntent);
                protectSourceCarriers(sourced,pendingIntent);
                if(checked.carrierLifecycle()){carrierTransfer(carriers,pendingIntent,checked.pending(),privateReserved,false);}
                transferBefore(history, pendingIntent,checked,configuration,privateReserved);
                Long previous = sequences.get(pendingIntent.episode);
                if (previous != null && pendingIntent.serverSequence < previous) { throw new IllegalArgumentException("待执行意图序号倒退"); }
            }
            if (pendingWorkbench != null) {
                checkWorkbench(checked, configuration, pendingWorkbench, checked.pending(),privateReserved);
                workbenchBefore(history, checked, configuration, pendingWorkbench);
                Long previous = sequences.get(pendingWorkbench.episode);
                if (previous != null && pendingWorkbench.serverSequence < previous) { throw new IllegalArgumentException("待加工意图序号倒退"); }
            }
            if(pendingFluid!=null){
                GenericFluidTransfer.Request.fromData(pendingFluid.toData());
                checkFluid(checked,configuration,pendingFluid,checked.pending(),privateReserved);
                productFluid(checked,products,productFacts,pendingFluid,checked.pending(),false);
                if(checked.backpackFluidSources()){sourceFluid(sourced,pendingFluid,checked.pending(),false);}
                if(checked.carrierLifecycle()){carrierFluid(carriers,pendingFluid,checked.pending(),null,false);}
                fluidBackpack(history,checked,configuration,pendingFluid,pendingFluid.backpackBefore,false);
                Long previous=sequences.get(pendingFluid.episode);if(previous!=null&&pendingFluid.sequence<previous){throw new IllegalArgumentException("流体pending序号倒退");}
            }
            if(pendingFluidResult!=null&&(pendingFluid==null||pendingFluidResult.confirmed
                    ||!GenericFluidTransfer.Result.fromData(pendingFluidResult.evidence).request.toData().equals(pendingFluid.toData()))){
                throw new IllegalArgumentException("未知流体结果只附属于同一未闭合pending");
            }
            if(furnaceFacts!=null){
                FurnaceProcessFacts checkedFacts=FurnaceProcessFacts.fromData(furnaceFacts.toData(),receipts);
                if(records.isEmpty()||pendingIntent!=null||pendingWorkbench!=null||checked.batch()==null
                        ||!records.get(records.size()-1).action.actionId.equals(checkedFacts.feed.intent.actionId)
                        ||records.get(records.size()-1).action.kind!=TaskSession.Kind.FEED
                        ||!checkedFacts.feed.toData().equals(furnaceFacts.feed.toData())){
                    throw new IllegalArgumentException("机器旁事实只附属于当前最后真实FEED，不能覆盖在途或后续动作");
                }
                int node=checked.plan.steps.get(checked.stepIndex()).node.id;boolean output=false;
                for(Endpoint endpoint:configuration.bindingsFor(node,Role.OUTPUT)){
                    output|=endpoint.physicalInventoryId().equals(checkedFacts.feed.intent.target.physicalInventoryId())
                            &&"minecraft-furnace".equals(endpoint.adapter)&&endpoint.adapterVersion==1&&endpoint.slot==2&&endpoint.side==0;
                }
                if(!output){throw new IllegalArgumentException("机器旁事实缺同炉底面产物检测配置");}
            }
            this.pendingFluid=pendingFluid;this.fluidReceipts=Collections.unmodifiableList(new ArrayList<GenericFluidTransfer.Result>(fluidReceipts));
            this.pendingFluidResult=pendingFluidResult;
            this.session = copyMap(session); this.configuration = configuration;
            this.pendingIntent = pendingIntent;
            this.receipts = Collections.unmodifiableList(new ArrayList<TransferReceipt>(receipts));
            this.pendingWorkbench = pendingWorkbench;
            this.workbenchReceipts = Collections.unmodifiableList(new ArrayList<WorkbenchTransaction.Receipt>(workbenchReceipts));
            this.furnaceFacts=furnaceFacts;
            this.initialBackpack=Collections.unmodifiableList(new ArrayList<WorkbenchTransaction.Stack>(initialBackpack));
            this.privateReserved=Collections.unmodifiableList(new ArrayList<Integer>(privateReserved));
        }
        public TaskSession restore(String currentWorldKey) { return TaskSession.restore(session, currentWorldKey); }
        public Map<String, Object> toData() {
            Map<String, Object> legacy = legacyData();
            long sessionVersion=number(session,"schemaVersion");
            if(sessionVersion==19&&!backpackRechecks.isEmpty()){
                Map<String,Object> result=new LinkedHashMap<String,Object>(legacy);
                List<Object> rows=new ArrayList<Object>();
                for(Map.Entry<Integer,List<WorkbenchTransaction.Stack>> entry:backpackRechecks.entrySet()){
                    List<Object> bag=new ArrayList<Object>();for(WorkbenchTransaction.Stack stack:entry.getValue()){bag.add(stack.toData());}
                    rows.add(data("afterRecords",entry.getKey().longValue(),"backpack",Collections.unmodifiableList(bag)));
                }
                result.put("runtimeSchema",23L);result.put("baseRuntimeSchema",22L);result.put("backpackRechecks",Collections.unmodifiableList(rows));
                return Collections.unmodifiableMap(result);
            }
            if (sessionVersion < 7 || sessionVersion >= 10) { return legacy; }
            Map<String, Object> scoped = new LinkedHashMap<String, Object>(legacy);
            scoped.put("baseRuntimeSchema", legacy.get("runtimeSchema"));
            scoped.put("runtimeSchema",sessionVersion+2L);
            if (!backpackRechecks.isEmpty()) {
                List<Object> rechecks = new ArrayList<Object>();
                for (Map.Entry<Integer,List<WorkbenchTransaction.Stack>> entry : backpackRechecks.entrySet()) {
                    List<Object> bag = new ArrayList<Object>();
                    for (WorkbenchTransaction.Stack stack : entry.getValue()) { bag.add(stack.toData()); }
                    rechecks.add(data("afterRecords",entry.getKey().longValue(),"backpack",Collections.unmodifiableList(bag)));
                }
                scoped.put("runtimeSchema",12L);
                scoped.put("backpackRechecks",Collections.unmodifiableList(rechecks));
            }
            return Collections.unmodifiableMap(scoped);
        }
        private Map<String, Object> legacyData() {
            List<Object> list = new ArrayList<Object>();
            for (TransferReceipt receipt : receipts) { list.add(receipt.toData()); }
            if(sessionSchema(session)==5){
                List<Object> bag=new ArrayList<Object>();for(WorkbenchTransaction.Stack slot:initialBackpack){bag.add(slot.toData());}
                List<Object> crafts=new ArrayList<Object>();for(WorkbenchTransaction.Receipt receipt:workbenchReceipts){crafts.add(receipt.toData());}
                return data("runtimeSchema",7L,"session",session,"configuration",configuration.toData(),"pendingIntent",pendingIntent==null?null:pendingIntent.toData(),
                        "receipts",Collections.unmodifiableList(list),"initialBackpack",Collections.unmodifiableList(bag),"privateReserved",privateReserved,
                        "pendingWorkbench",pendingWorkbench==null?null:pendingWorkbench.toData(),"workbenchReceipts",Collections.unmodifiableList(crafts));
            }
            if(sessionSchema(session)==4||sessionSchema(session)==6||sessionSchema(session)==10||sessionSchema(session)==11||sessionSchema(session)==12||sessionSchema(session)==13||sessionSchema(session)==14||sessionSchema(session)==15||sessionSchema(session)==16||sessionSchema(session)==17||sessionSchema(session)==18||sessionSchema(session)==19||sessionSchema(session)==20){
                List<Object> bag=new ArrayList<Object>();for(WorkbenchTransaction.Stack slot:initialBackpack){bag.add(slot.toData());}
                List<Object> fluids=new ArrayList<Object>();for(GenericFluidTransfer.Result receipt:fluidReceipts){fluids.add(receipt.evidence);}
                return data("runtimeSchema",sessionSchema(session)==20?24L:sessionSchema(session)==19?22L:sessionSchema(session)==18?21L:sessionSchema(session)==17?20L:sessionSchema(session)==16?19L:sessionSchema(session)==15?18L:sessionSchema(session)==14?17L:sessionSchema(session)==13?16L:sessionSchema(session)==12?15L:sessionSchema(session)==11?14L:sessionSchema(session)==10?13L:sessionSchema(session)==6?8L:6L,"session",session,"configuration",configuration.toData(),"pendingIntent",pendingIntent==null?null:pendingIntent.toData(),
                        "receipts",Collections.unmodifiableList(list),"initialBackpack",Collections.unmodifiableList(bag),"privateReserved",privateReserved,
                        "pendingFluid",pendingFluid==null?null:pendingFluid.toData(),"fluidReceipts",Collections.unmodifiableList(fluids),"pendingFluidResult",pendingFluidResult==null?null:pendingFluidResult.evidence);
            }
            if(sessionSchema(session)==3) {
                List<Object> bag=new ArrayList<Object>();for(WorkbenchTransaction.Stack slot:initialBackpack){bag.add(slot.toData());}
                return data("runtimeSchema",5L,"session",session,"configuration",configuration.toData(),
                        "pendingIntent",pendingIntent==null?null:pendingIntent.toData(),"receipts",Collections.unmodifiableList(list),
                        "initialBackpack",Collections.unmodifiableList(bag),"privateReserved",privateReserved);
            }
            if (sessionSchema(session) == 2) {
                List<Object> crafts = new ArrayList<Object>();
                for (WorkbenchTransaction.Receipt receipt : workbenchReceipts) { crafts.add(receipt.toData()); }
                return data("runtimeSchema", 4L, "session", session, "configuration", configuration.toData(),
                        "pendingIntent", pendingIntent == null ? null : pendingIntent.toData(), "receipts", Collections.unmodifiableList(list),
                        "pendingWorkbench", pendingWorkbench == null ? null : pendingWorkbench.toData(), "workbenchReceipts", Collections.unmodifiableList(crafts),
                        "furnaceFacts", furnaceFacts == null ? null : furnaceFacts.toData());
            }
            if(furnaceFacts!=null){
                List<Object> crafts=new ArrayList<Object>();for(WorkbenchTransaction.Receipt receipt:workbenchReceipts){crafts.add(receipt.toData());}
                return data("runtimeSchema",3L,"session",session,"configuration",configuration.toData(),"pendingIntent",null,
                        "receipts",Collections.unmodifiableList(list),"pendingWorkbench",null,"workbenchReceipts",Collections.unmodifiableList(crafts),
                        "furnaceFacts",furnaceFacts.toData());
            }
            if (pendingWorkbench != null || !workbenchReceipts.isEmpty()) {
                List<Object> crafts = new ArrayList<Object>();
                for (WorkbenchTransaction.Receipt receipt : workbenchReceipts) { crafts.add(receipt.toData()); }
                return data("runtimeSchema", 2L, "session", session, "configuration", configuration.toData(),
                        "pendingIntent", pendingIntent == null ? null : pendingIntent.toData(), "receipts", Collections.unmodifiableList(list),
                        "pendingWorkbench", pendingWorkbench == null ? null : pendingWorkbench.toData(), "workbenchReceipts", Collections.unmodifiableList(crafts));
            }
            return data("runtimeSchema", 1L, "session", session, "configuration", configuration.toData(),
                    "pendingIntent", pendingIntent == null ? null : pendingIntent.toData(), "receipts", Collections.unmodifiableList(list));
        }
        public static Envelope fromData(Map<String, Object> value) {
            long version = number(value, "runtimeSchema");
            Map<Integer,List<WorkbenchTransaction.Stack>> rechecks = new LinkedHashMap<Integer,List<WorkbenchTransaction.Stack>>();
            if (version == 12||version==23) {
                boolean sourceRechecks=version==23;
                if(sourceRechecks&&(number(value,"baseRuntimeSchema")!=22||number(map(value.get("session")),"schemaVersion")!=19)){
                    throw new IllegalArgumentException("共享目标重检须专用运行存档及会话版本");
                }
                Object rawRechecks = value.get("backpackRechecks");
                if (!(rawRechecks instanceof List<?>) || ((List<?>)rawRechecks).isEmpty() || ((List<?>)rawRechecks).size() > TaskSession.MAX_RECORDS) {
                    throw new IllegalArgumentException("背包重新核对清单无效");
                }
                int previous = -1;
                for (Object rawRecheck : (List<?>)rawRechecks) {
                    Map<String,Object> recheck = map(rawRecheck);
                    fields(recheck,"afterRecords","backpack");
                    int index = integer(recheck,"afterRecords");
                    Object bag = recheck.get("backpack");
                    if (index <= previous || !(bag instanceof List<?>) || ((List<?>)bag).size() != 36) {
                        throw new IllegalArgumentException("背包重新核对顺序或槽位无效");
                    }
                    List<WorkbenchTransaction.Stack> slots = new ArrayList<WorkbenchTransaction.Stack>();
                    for (Object slot : (List<?>)bag) { slots.add(WorkbenchTransaction.Stack.fromData(map(slot))); }
                    rechecks.put(index,slots); previous = index;
                }
                value = new LinkedHashMap<String,Object>(value);
                value.remove("backpackRechecks");
                if(sourceRechecks){value.remove("baseRuntimeSchema");value.put("runtimeSchema",22L);version=22;}
                else{value.put("runtimeSchema",11L);version=11;}
            }
            boolean scoped = version >= 9 && version <= 11;
            if (scoped) {
                long baseVersion = number(value, "baseRuntimeSchema");
                if (baseVersion < 1 || baseVersion > 8 || number(map(value.get("session")), "schemaVersion") != version-2L) {
                    throw new IllegalArgumentException("范围运行存档缺少同版本会话与基础模式");
                }
                Map<String, Object> legacy = new LinkedHashMap<String, Object>(value);
                legacy.remove("baseRuntimeSchema"); legacy.put("runtimeSchema", baseVersion);
                value = legacy; version = baseVersion;
            } else if (version!=13 && version!=14 && version!=15 && version!=16 && version!=17 && version!=18 && version!=19 && version!=20 && version!=21 && version!=22 && version!=24 && number(map(value.get("session")), "schemaVersion") >= 7) {
                throw new IllegalArgumentException("旧运行存档不得解释显式执行范围");
            }
            if (version == 1) { fields(value, "runtimeSchema", "session", "configuration", "pendingIntent", "receipts"); }
            else if (version == 2) { fields(value, "runtimeSchema", "session", "configuration", "pendingIntent", "receipts", "pendingWorkbench", "workbenchReceipts"); }
            else if(version==3 || version==4){fields(value,"runtimeSchema","session","configuration","pendingIntent","receipts","pendingWorkbench","workbenchReceipts","furnaceFacts");}
            else if(version==7){fields(value,"runtimeSchema","session","configuration","pendingIntent","receipts","initialBackpack","privateReserved","pendingWorkbench","workbenchReceipts");}
            else if(version==6||version==8||version==13||version==14||version==15||version==16||version==17||version==18||version==19||version==20||version==21||version==22||version==24){fields(value,"runtimeSchema","session","configuration","pendingIntent","receipts","initialBackpack","privateReserved","pendingFluid","fluidReceipts","pendingFluidResult");}
            else if(version==5){fields(value,"runtimeSchema","session","configuration","pendingIntent","receipts","initialBackpack","privateReserved");}
            else { throw new IllegalArgumentException("未知运行存档版本"); }
            long sessionVersion=sessionSchema(map(value.get("session")));
            if ((version == 4) != (sessionVersion == 2)||(version==5)!=(sessionVersion==3)||(version==6)!=(sessionVersion==4)||(version==7)!=(sessionVersion==5)||(version==8)!=(sessionVersion==6)||(version==13)!=(sessionVersion==10)||(version==14)!=(sessionVersion==11)||(version==15)!=(sessionVersion==12)||(version==16)!=(sessionVersion==13)||(version==17)!=(sessionVersion==14)||(version==18)!=(sessionVersion==15)||(version==19)!=(sessionVersion==16)||(version==20)!=(sessionVersion==17)||(version==21)!=(sessionVersion==18)||(version==22)!=(sessionVersion==19)||(version==24)!=(sessionVersion==20)) {
                throw new IllegalArgumentException("实际逐槽预算必须使用专用运行存档版本，禁止降级解释");
            }
            Object raw = value.get("receipts");
            if (!(raw instanceof List<?>) || ((List<?>) raw).size() > TaskSession.MAX_RECORDS) { throw new IllegalArgumentException("回执清单无效"); }
            List<TransferReceipt> receipts = new ArrayList<TransferReceipt>();
            for (Object receipt : (List<?>) raw) { receipts.add(TransferReceipt.fromData(map(receipt))); }
            List<WorkbenchTransaction.Receipt> crafts = new ArrayList<WorkbenchTransaction.Receipt>();
            WorkbenchTransaction.Intent workbench = null;
            if (version == 2||version==3||version==4||version==7) {
                Object rawCrafts = value.get("workbenchReceipts");
                if (!(rawCrafts instanceof List<?>) || ((List<?>) rawCrafts).size() > TaskSession.MAX_RECORDS) { throw new IllegalArgumentException("加工回执清单无效"); }
                for (Object receipt : (List<?>) rawCrafts) { crafts.add(WorkbenchTransaction.Receipt.fromData(map(receipt))); }
                workbench = value.get("pendingWorkbench") == null ? null : WorkbenchTransaction.Intent.fromData(map(value.get("pendingWorkbench")));
                if (version==2&&workbench == null && crafts.isEmpty()) { throw new IllegalArgumentException("加工存档版本缺少加工事实"); }
            }
            List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>();List<Integer> reserved=new ArrayList<Integer>();
            if(version==5||version==6||version==7||version==8||version==13||version==14||version==15||version==16||version==17||version==18||version==19||version==20||version==21||version==22||version==24) {
                Object bag=value.get("initialBackpack"),privateCounts=value.get("privateReserved");
                if(!(bag instanceof List<?>)||((List<?>)bag).size()!=36||!(privateCounts instanceof List<?>)||((List<?>)privateCounts).size()!=36){throw new IllegalArgumentException("物流完整基线长度无效");}
                for(Object slot:(List<?>)bag){initial.add(WorkbenchTransaction.Stack.fromData(map(slot)));}
                for(Object count:(List<?>)privateCounts){reserved.add(integer(data("count",count),"count"));}
            }
            List<GenericFluidTransfer.Result> fluids=new ArrayList<GenericFluidTransfer.Result>();
            GenericFluidTransfer.Request pendingFluid=null;GenericFluidTransfer.Result unknownFluid=null;
            if(version==6||version==8||version==13||version==14||version==15||version==16||version==17||version==18||version==19||version==20||version==21||version==22||version==24){
                Object rawFluids=value.get("fluidReceipts");if(!(rawFluids instanceof List<?>)||((List<?>)rawFluids).size()>TaskSession.MAX_RECORDS){throw new IllegalArgumentException("流体回执规模无效");}
                for(Object receipt:(List<?>)rawFluids){fluids.add(GenericFluidTransfer.Result.fromData(map(receipt)));}
                pendingFluid=value.get("pendingFluid")==null?null:GenericFluidTransfer.Request.fromData(map(value.get("pendingFluid")));
                unknownFluid=value.get("pendingFluidResult")==null?null:GenericFluidTransfer.Result.fromData(map(value.get("pendingFluidResult")));
            }
            return new Envelope(map(value.get("session")), TaskConfiguration.fromData(map(value.get("configuration"))),
                    value.get("pendingIntent") == null ? null : TransferIntent.fromData(map(value.get("pendingIntent"))), receipts, workbench, crafts,
                    version==3 || version==4 && value.get("furnaceFacts")!=null ? FurnaceProcessFacts.fromData(map(value.get("furnaceFacts")),receipts):null,initial,reserved,pendingFluid,fluids,unknownFluid,rechecks);
        }
    }
    /** 按会话动作顺序核对同一物理槽链，搬运和加工不能各自构造互不相干的局部事实。 */
    private static final class SlotFact {
        final Endpoint endpoint; final String item; final long count, limit; final Integer stackLimit;
        SlotFact(Endpoint endpoint, String item, long count, long limit, Integer stackLimit) {
            this.endpoint = endpoint; this.item = item; this.count = count; this.limit = limit; this.stackLimit = stackLimit;
        }
    }
    /** 从逐条真实搬运/联合回执重建，不信任会话最终拥有量或现场同名物品。 */
    private static final class CarrierFact {
        final Endpoint source;
        final String emptyItem;
        final int stepIndex;
        String filledItem;
        CarrierFact(Endpoint source,String emptyItem,int stepIndex){this.source=source;this.emptyItem=emptyItem;this.stepIndex=stepIndex;}
    }
    /** 来源装液保留原空容器完整身份；不是借桶归还或普通物品所有权。 */
    private static final class SourceCarrierFact {
        final WorkbenchTransaction.Stack empty,filled;
        final TaskSession.Pending take;
        SourceCarrierFact(GenericFluidTransfer.Request request,TaskSession.Pending take){
            empty=request.unitBefore();filled=request.carrierAfter;this.take=take;
        }
    }
    /** 上游产物仅可沿原依赖作为下游材料，卸液必须恢复原空容器完整身份。 */
    private static final class ProductCarrierFact {
        final WorkbenchTransaction.Stack empty;
        WorkbenchTransaction.Stack filled;
        int remainingMb;
        final TaskSession.Pending collected;
        ProductCarrierFact(GenericFluidTransfer.Request request,TaskSession.Pending collected){
            empty=request.unitBefore();filled=request.carrierAfter;this.collected=collected;remainingMb=collected.amountMb;
        }
    }
    private static void productFluid(TaskSession session,java.util.Set<Integer> products,Map<Integer,ProductCarrierFact> facts,
            GenericFluidTransfer.Request request,TaskSession.Pending action,boolean confirmed){
        if(!products.contains(request.carrierSlot)){return;}
        ProductCarrierFact previous=facts.get(request.carrierSlot);
        org.betterautosteve.plan.ExecutionPlan.Node consumer=session.plan.steps.get(action.stepIndex).node;
        if(!session.backpackFluidChain()||previous==null||action.kind!=TaskSession.Kind.FLUID_FEED
                ||previous.collected.stepIndex>=action.stepIndex
                ||!consumer.dependencies.contains(session.plan.steps.get(previous.collected.stepIndex).node.id)
                ||!previous.collected.fluidIdentity.equals(action.fluidIdentity)
                ||(session.partialFluidProducts()&&request.schemaVersion==2?action.amountMb>previous.remainingMb:previous.remainingMb!=action.amountMb)
                ||!previous.filled.toData().equals(request.backpackBefore.get(request.carrierSlot).toData())
                ||request.sourceSlot!=request.carrierSlot
                ||request.schemaVersion==1&&!previous.empty.toData().equals(request.carrierAfter.toData())
                ||action.amountMb<previous.remainingMb&&request.carrierAfter.count!=1){
            throw new IllegalArgumentException("流体产物仅能沿原依赖整件投入并恢复原空容器");
        }
        if(confirmed){
            previous.remainingMb-=action.amountMb;
            if(previous.remainingMb>0){
                // 只有完整联合确认后更新残液栈，后续消费必须衔接同一真实容器。
                previous.filled=request.carrierAfter;
            }else{products.remove(request.carrierSlot);facts.remove(request.carrierSlot);}
        }
    }
    private static void protectSourceCarriers(Map<Integer,SourceCarrierFact> sourced,TransferIntent intent){
        for(Endpoint endpoint:new Endpoint[]{intent.source,intent.target}){
            if(endpoint.location==Location.PLAYER&&sourced.containsKey(endpoint.slot)){
                throw new IllegalArgumentException("来源满载材料槽不能由普通搬运触及");
            }
        }
    }
    private static void sourceFluid(Map<Integer,SourceCarrierFact> sourced,GenericFluidTransfer.Request request,
            TaskSession.Pending action,boolean confirmed){
        SourceCarrierFact previous=sourced.get(request.carrierSlot);
        if(action.kind==TaskSession.Kind.FLUID_TAKE){
            if(previous!=null){throw new IllegalArgumentException("来源装液不能覆盖尚未投出的载体");}
            if(confirmed){sourced.put(request.carrierSlot,new SourceCarrierFact(request,action));}
        }else if(previous!=null){
            if(action.kind!=TaskSession.Kind.FLUID_FEED||previous.take.stepIndex!=action.stepIndex
                    ||!previous.take.fluidIdentity.equals(action.fluidIdentity)||previous.take.amountMb!=action.amountMb
                    ||!previous.filled.toData().equals(request.backpackBefore.get(request.carrierSlot).toData())
                    ||request.schemaVersion==1&&!previous.empty.toData().equals(request.carrierAfter.toData())){
                throw new IllegalArgumentException("来源材料须沿完整满载事实投出并恢复原空容器");
            }
            if(confirmed){sourced.remove(request.carrierSlot);}
        }
    }
    private static void carrierTransfer(Map<Integer,CarrierFact> carriers,TransferIntent intent,TaskSession.Pending action,
            List<Integer> reserved,boolean confirmed) {
        boolean take=action.kind==TaskSession.Kind.CARRIER_TAKE,back=action.kind==TaskSession.Kind.CARRIER_RETURN;
        if(!take&&!back){
            for(Endpoint endpoint:new Endpoint[]{intent.source,intent.target}){
                if(endpoint.location==Location.PLAYER&&carriers.containsKey(endpoint.slot)){
                    throw new IllegalArgumentException("普通搬运不能占用当前任务载体槽");
                }
            }
            return;
        }
        Endpoint bag=take?intent.target:intent.source;
        if(action.count!=1||action.inputSlot!=bag.slot||bag.location!=Location.PLAYER||bag.slot<0||bag.slot>=36
                ||reserved.get(bag.slot)!=0||intent.sourceReserved!=0||intent.targetReserved!=0
                ||take&&(intent.targetBefore!=0||action.beforeCount!=0)
                ||back&&(intent.sourceBefore!=1||action.beforeCount!=1)){
            throw new IllegalArgumentException("载体搬运须非private单件及同主背包物理槽");
        }
        CarrierFact owned=carriers.get(bag.slot);
        if(take){
            if(owned!=null){throw new IllegalArgumentException("载体槽已被当前任务占用");}
            if(confirmed){carriers.put(bag.slot,new CarrierFact(intent.source,intent.item,action.stepIndex));}
        }else{
            if(owned==null||owned.filledItem!=null||owned.stepIndex!=action.stepIndex||!owned.emptyItem.equals(intent.item)
                    ||!owned.source.toData().equals(intent.target.toData())){
                throw new IllegalArgumentException("载体必须按原身份归还原取得的完整物理端点与侧面");
            }
            if(confirmed){carriers.remove(bag.slot);}
        }
    }
    private static void carrierFluid(Map<Integer,CarrierFact> carriers,GenericFluidTransfer.Request request,TaskSession.Pending action,
            List<WorkbenchTransaction.Stack> after,boolean confirmed){
        CarrierFact owned=carriers.get(request.carrierSlot);
        WorkbenchTransaction.Stack before=request.backpackBefore.get(request.carrierSlot);
        boolean take=request.direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER;
        if(owned==null||owned.stepIndex!=action.stepIndex||before.count!=1||request.privateReserved.get(request.carrierSlot)!=0
                ||take&&(owned.filledItem!=null||!owned.emptyItem.equals(before.item))
                ||!take&&(owned.filledItem==null||!owned.filledItem.equals(before.item)||!owned.emptyItem.equals(request.carrierAfter.item))){
            throw new IllegalArgumentException("流体载体须沿本任务取得、变形及恢复原空身份的历史");
        }
        if(confirmed){
            WorkbenchTransaction.Stack actual=after.get(request.carrierSlot);
            if(actual.count!=1||!take&&!owned.emptyItem.equals(actual.item)){
                throw new IllegalArgumentException("卸液联合结果未恢复原载体完整身份");
            }
            owned.filledItem=take?actual.item:null;
        }
    }
    private static void before(Map<String, SlotFact> history, Endpoint endpoint, String item, long count, long limit, Integer stackLimit) {
        SlotFact previous = history.get(endpoint.physicalSlotId());
        if (previous != null && (!java.util.Objects.equals(previous.item, item) || previous.count != count
                || previous.limit != limit || !previous.endpoint.adapter.equals(endpoint.adapter)
                || previous.endpoint.adapterVersion != endpoint.adapterVersion
                || previous.stackLimit != null && stackLimit != null && !previous.stackLimit.equals(stackLimit))) {
            throw new IllegalArgumentException("搬运与加工的物理槽变化链不连续");
        }
        remember(history, endpoint, item, count, limit, stackLimit);
    }
    private static void remember(Map<String, SlotFact> history, Endpoint endpoint, String item, long count, long limit, Integer stackLimit) {
        history.put(endpoint.physicalSlotId(), new SlotFact(endpoint, item, count, limit, stackLimit));
    }
    private static void applyBackpackRecheck(Map<String,SlotFact> history,TaskConfiguration config,TaskSession session,
            Map<Integer,CarrierFact> carriers,Map<Integer,SourceCarrierFact> sourced,java.util.Set<Integer> products,
            List<WorkbenchTransaction.Stack> initial,List<Integer> reserved,List<WorkbenchTransaction.Stack> recheck) {
        if (recheck == null) { return; }
        // 再次开始后，普通仓储允许按现场重读；已确认的搬运和载体原槽事实仍保留。
        history.values().removeIf(slot->slot.endpoint.location==Location.BLOCK);
        for (Endpoint endpoint : config.bindingsFor(session.plan.steps.get(0).node.id,Role.BACKPACK)) {
            WorkbenchTransaction.Stack current = recheck.get(endpoint.slot);
            if(current.count<reserved.get(endpoint.slot)||reserved.get(endpoint.slot)>0&&!java.util.Objects.equals(initial.get(endpoint.slot).item,current.item)){throw new IllegalArgumentException("重新核对不能消费私人物品");}
            if (carriers.containsKey(endpoint.slot)||sourced.containsKey(endpoint.slot)||products.contains(endpoint.slot)||reserved.get(endpoint.slot)>0) {
                before(history,endpoint,current.item,current.count,current.slotLimit,current.stackLimit);
            } else {
                remember(history,endpoint,current.item,current.count,current.slotLimit,current.stackLimit);
            }
        }
    }
    private static void transferBefore(Map<String, SlotFact> history, TransferIntent intent) {
        // 旧搬运契约没有堆叠上限证据，不能从数量或身份字符串补造。
        before(history, intent.source, intent.item, intent.sourceBefore, intent.sourceLimit, null);
        before(history, intent.target, intent.targetBefore == 0 ? null : intent.item, intent.targetBefore, intent.targetLimit, null);
    }
    private static void transferBefore(Map<String,SlotFact> history,TransferIntent intent,TaskSession session,
            TaskConfiguration config,List<Integer> reserved) {
        if(!session.inventoryLogistics()){transferBefore(history,intent);return;}
        for(Endpoint endpoint:new Endpoint[]{intent.source,intent.target}) {
            if(machineEndpoint(config,endpoint)){history.remove(endpoint.physicalSlotId());}
        }
        transferBefore(history,intent);
        if(intent.source.location==Location.PLAYER&&intent.sourceReserved!=reserved.get(intent.source.slot)
                ||intent.source.location!=Location.PLAYER&&intent.sourceReserved!=0||intent.targetReserved!=0) {
            throw new IllegalArgumentException("物流动作私人预留与完整初始背包基线不符");
        }
    }
    static boolean machineEndpoint(TaskConfiguration config,Endpoint endpoint) {
        if(endpoint.location!=Location.BLOCK){return false;}
        for(Binding binding:config.bindings){if((binding.role==Role.INPUT||binding.role==Role.OUTPUT||binding.role==Role.RETURN)
                &&binding.endpoint.physicalSlotId().equals(endpoint.physicalSlotId())){return true;}}
        return false;
    }
    private static void validatePrivate(Map<String,SlotFact> history,TaskConfiguration config,TaskSession session,
            List<WorkbenchTransaction.Stack> initial,List<Integer> reserved) {
        for(Endpoint endpoint:config.bindingsFor(session.plan.steps.get(0).node.id,Role.BACKPACK)) {
            SlotFact fact=history.get(endpoint.physicalSlotId());int count=reserved.get(endpoint.slot);
            if(fact==null||fact.count<count||count>0&&!java.util.Objects.equals(initial.get(endpoint.slot).item,fact.item)) {
                throw new IllegalArgumentException("物流回执消耗或替换私人物品");
            }
        }
    }
    private static void workbenchBefore(Map<String, SlotFact> history, TaskSession session, TaskConfiguration config, WorkbenchTransaction.Intent intent) {
        int node = session.plan.steps.get(intent.stepIndex).node.id;
        for (Endpoint endpoint : config.bindingsFor(node, Role.BACKPACK)) {
            WorkbenchTransaction.Stack slot = intent.before.get(endpoint.slot);
            before(history, endpoint, slot.item, slot.count, slot.slotLimit, slot.stackLimit);
        }
    }
    private static void workbenchAfter(Map<String, SlotFact> history, TaskSession session, TaskConfiguration config,
            WorkbenchTransaction.Intent intent, List<WorkbenchTransaction.Stack> after) {
        int node = session.plan.steps.get(intent.stepIndex).node.id;
        for (Endpoint endpoint : config.bindingsFor(node, Role.BACKPACK)) {
            WorkbenchTransaction.Stack slot = after.get(endpoint.slot);
            remember(history, endpoint, slot.item, slot.count, slot.slotLimit, slot.stackLimit);
        }
    }
    private static void checkSequence(Map<String, Long> sequences, String episode, long intentSequence, long receiptSequence) {
        Long previous = sequences.put(episode, receiptSequence);
        if (previous != null && intentSequence < previous) { throw new IllegalArgumentException("回执服务端序号倒退"); }
    }
    // 已收货的满载容器保留在原槽；不能被后续普通搬运或再次装液占用。
    private static void protectProduct(java.util.Set<Integer> products,int slot){
        if(products.contains(slot)){throw new IllegalArgumentException("已确认流体产物槽不能再次占用");}
    }
    private static void protectProducts(java.util.Set<Integer> products,TransferIntent intent){
        for(Endpoint endpoint:new Endpoint[]{intent.source,intent.target}){
            if(endpoint.location==Location.PLAYER){protectProduct(products,endpoint.slot);}
        }
    }
    private static boolean fluidAction(TaskSession.Pending action){return action!=null&&(action.kind==TaskSession.Kind.FLUID_TAKE||action.kind==TaskSession.Kind.FLUID_FEED||action.kind==TaskSession.Kind.FLUID_COLLECT);}
    private static void checkFluid(TaskSession session,TaskConfiguration config,GenericFluidTransfer.Request request,TaskSession.Pending action,List<Integer> reserved){
        if(!fluidAction(action)||!request.taskId.equals(session.taskId)||!request.snapshotId.equals(session.plan.snapshotId)
                ||!request.actionId.equals(action.actionId)||request.generation!=action.generation||request.bindingRevision!=config.bindingRevision
                ||request.node!=session.plan.steps.get(action.stepIndex).node.id||!config.worldKey.equals(request.address.worldKey)
                ||!(action.kind!=TaskSession.Kind.FLUID_FEED?request.direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER:request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK)
                ||!request.fluidIdentity.equals(action.fluidIdentity)||request.amountMb!=action.amountMb||request.carrierSlot!=action.carrierSlot
                ||!request.privateReserved.equals(reserved)){throw new IllegalArgumentException("流体联合请求与会话、代次或完整private基线不符");}
        boolean bound=false;Role role=action.kind==TaskSession.Kind.FLUID_COLLECT?Role.OUTPUT:action.kind==TaskSession.Kind.FLUID_TAKE?Role.SOURCE:Role.INPUT;
        for(FluidBinding binding:config.fluidBindings){bound|=binding.stepNodeId==request.node&&binding.role==role&&binding.fluidIdentity.equals(request.fluidIdentity)&&binding.address.toData().equals(request.address.toData());}
        if(!bound){throw new IllegalArgumentException("流体请求端口或完整身份未明确绑定当前角色");}
        List<Endpoint> bag=config.bindingsFor(request.node,Role.BACKPACK);boolean[] slots=new boolean[36];String owner=null;
        for(Endpoint endpoint:bag){if(endpoint.location!=Location.PLAYER||!"player-main".equals(endpoint.adapter)||endpoint.adapterVersion!=1||endpoint.slot>=36||slots[endpoint.slot]
                    ||endpoint.dimension!=request.address.dimension||owner!=null&&!owner.equals(endpoint.physicalInventoryId())){throw new IllegalArgumentException("流体联合证据须同玩家同维度完整36背包");}owner=endpoint.physicalInventoryId();slots[endpoint.slot]=true;}
        if(bag.size()!=36){throw new IllegalArgumentException("流体完整背包授权缺失");}
    }
    private static void fluidBackpack(Map<String,SlotFact> history,TaskSession session,TaskConfiguration config,GenericFluidTransfer.Request request,List<WorkbenchTransaction.Stack> bag,boolean after){
        if(bag==null||bag.size()!=36){throw new IllegalArgumentException("流体联合结果缺少完整背包");}
        for(Endpoint endpoint:config.bindingsFor(request.node,Role.BACKPACK)){
            WorkbenchTransaction.Stack stack=bag.get(endpoint.slot);
            if(after){remember(history,endpoint,stack.item,stack.count,stack.slotLimit,stack.stackLimit);}
            else{before(history,endpoint,stack.item,stack.count,stack.slotLimit,stack.stackLimit);}
        }
    }
    private static void checkWorkbench(TaskSession session, TaskConfiguration config, WorkbenchTransaction.Intent intent,
            TaskSession.Pending action,List<Integer> privateReserved) {
        org.betterautosteve.plan.ExecutionPlan.Node node = session.plan.steps.get(action.stepIndex).node;
        if(session.mixedLogistics()&&(!session.isWorkbenchNode(node.id)||!intent.privateReserved.equals(privateReserved))){throw new IllegalArgumentException("混合加工须归属明确工作台节点且private基线完全一致");}
        if (action.kind != TaskSession.Kind.CRAFT || !intent.taskId.equals(session.taskId)
                || !intent.snapshotId.equals(session.plan.snapshotId) || intent.generation != action.generation
                || !intent.actionId.equals(action.actionId) || intent.bindingRevision != config.bindingRevision
                || intent.stepIndex != action.stepIndex || !intent.recipeKey.equals(node.recipeKey)
                || !intent.output.equals(node.output) || !action.item.equals(node.output)
                || intent.outputCount != node.outputPerRun || action.count != intent.outputCount
                || !(config.backpackOutput?intent.nominalInputs():intent.inputs()).equals(node.inputsPerRun)
                || !config.backpackOutput&&!intent.expectedReturns.isEmpty() || !node.returnsPerRun.isEmpty()
                || !config.worldKey.equals(intent.station.worldKey)
                || !contains(config.bindingsFor(node.id, Role.INPUT), intent.station)
                || !contains(config.bindingsFor(node.id, Role.OUTPUT), intent.station)) {
            throw new IllegalArgumentException("加工意图与冻结配方、任务或工作台绑定不符");
        }
        if (config.backpackOutput) {
            StockPlan.WorkbenchInputs layout = session.stockPlan().workbenchInputs.get(node.id);
            if (layout!=null && !layout.grid.equals(intent.nominalGrid)) { throw new IllegalArgumentException("加工摆格与原工作台布局不符"); }
            for (int cell=0;cell<9;cell++) {
                int source = intent.grid.get(cell);
                if (source<0) { continue; }
                String actual = intent.before.get(source).item;
                if (!actual.equals(intent.nominalGrid.get(cell))
                        && (layout==null || !WorkbenchTransaction.matchesIngredient(layout.candidates.get(cell),actual))) {
                    throw new IllegalArgumentException("加工材料越出该配方格的候选范围");
                }
            }
        }
        List<Endpoint> backpack = config.bindingsFor(node.id, Role.BACKPACK);
        boolean[] seen = new boolean[36]; String inventory = null;
        for (Endpoint endpoint : backpack) {
            if (endpoint.location != Location.PLAYER || endpoint.dimension != intent.station.dimension
                    || !config.worldKey.equals(endpoint.worldKey) || !"player-main".equals(endpoint.adapter)
                    || endpoint.adapterVersion != 1 || endpoint.slot >= 36 || seen[endpoint.slot]
                    || inventory != null && !inventory.equals(endpoint.physicalInventoryId())) {
                throw new IllegalArgumentException("加工背包须绑定同维度同玩家普通36槽");
            }
            inventory = endpoint.physicalInventoryId(); seen[endpoint.slot] = true;
        }
        if (backpack.size() != 36) { throw new IllegalArgumentException("加工背包观察范围不完整"); }
        Long consumedOutput = intent.inputs().get(node.output);
        long base = outputCount(intent.before, node.output) - (consumedOutput == null ? 0 : consumedOutput);
        // 同身份材料可能被消耗；会话差量从已证明的消费后基线起算，不能将其误计为私人产物。
        if (base < 0 || action.beforeCount != base) { throw new IllegalArgumentException("加工动作与背包产物基线不符"); }
    }
    private static long outputCount(List<WorkbenchTransaction.Stack> bag, String item) {
        long count = 0;
        for (WorkbenchTransaction.Stack stack : bag) { if (item.equals(stack.item)) { count += stack.count; } }
        return count;
    }
    private static void checkIntent(TaskSession session, TaskConfiguration config, TransferIntent intent, TaskSession.Pending action) {
        if (intent.kind == TaskSession.Kind.CRAFT || !intent.taskId.equals(session.taskId) || !intent.snapshotId.equals(session.plan.snapshotId)
                || intent.bindingRevision != config.bindingRevision || !intent.actionId.equals(action.actionId)
                || intent.generation != action.generation || intent.kind != action.kind || !intent.item.equals(action.item)
                || intent.count != action.count || action.beforeCount != (decreases(intent.kind) ? intent.sourceBefore : intent.targetBefore)
                || !config.worldKey.equals(intent.source.worldKey) || !config.worldKey.equals(intent.target.worldKey)) {
            throw new IllegalArgumentException("双端意图与会话动作身份不符");
        }
        int node = session.plan.steps.get(action.stepIndex).node.id;
        String output=session.plan.steps.get(action.stepIndex).node.output;
        if(intent.kind==TaskSession.Kind.COLLECT&&!output.equals(config.outputIdentity(node,output))){
            throw new IllegalArgumentException("异于原配方产物的检测只允许观察，不能恢复收取意图或回执");
        }
        if(session.mixedLogistics()&&session.isWorkbenchNode(node)
                &&(intent.kind==TaskSession.Kind.FEED||intent.kind==TaskSession.Kind.COLLECT||intent.kind==TaskSession.Kind.RETURN)){
            throw new IllegalArgumentException("工作台节点不能借普通搬运模拟加工或产物收货");
        }
        if (session.machineInputs().containsKey(node) && intent.kind == TaskSession.Kind.FEED && intent.target.slot != action.inputSlot) {
            throw new IllegalArgumentException("投料回执的物理槽不属于该实际逐槽预算");
        }
        if((intent.kind==TaskSession.Kind.CARRIER_TAKE||intent.kind==TaskSession.Kind.CARRIER_RETURN)&&!session.carrierLifecycle()){
            throw new IllegalArgumentException("旧会话不能授权载体搬运");
        }
        if(intent.kind==TaskSession.Kind.SOURCE_COLLECT&&(!session.sourceGoalCollection()||!output.equals(intent.item))){throw new IllegalArgumentException("共享来源目标收货未获此版本授权");}
        Role sourceRole = intent.kind == TaskSession.Kind.SOURCE_COLLECT||intent.kind == TaskSession.Kind.TAKE||intent.kind==TaskSession.Kind.CARRIER_TAKE ? Role.SOURCE : intent.kind == TaskSession.Kind.COLLECT ? Role.OUTPUT
                : intent.kind == TaskSession.Kind.RETURN ? Role.RETURN : Role.BACKPACK;
        Role targetRole = intent.kind == TaskSession.Kind.FEED ? Role.INPUT : intent.kind == TaskSession.Kind.DEPOSIT ? Role.DEPOSIT
                :intent.kind==TaskSession.Kind.CARRIER_RETURN?Role.SOURCE:Role.BACKPACK;
        if (!contains(config.bindingsFor(node, sourceRole), intent.source) || !contains(config.bindingsFor(node, targetRole), intent.target)) {
            throw new IllegalArgumentException("动作端点未绑定当前步骤角色");
        }
    }
    private static boolean contains(List<Endpoint> endpoints, Endpoint expected) {
        for (Endpoint endpoint : endpoints) { if (endpoint.toData().equals(expected.toData())) { return true; } }
        return false;
    }
    /** 预算不能仅凭树中的炉配方获得机器解释；完整端点、侧面、背包及去向须共同认证。 */
    static void validateMachineInputs(TaskSession session, TaskConfiguration config) {
        if(session.inventoryLogistics()){validateLogisticsConfiguration(session,config);return;}
        for (MachineInputConfiguration input : session.machineInputs().values()) {
            FurnacePermit.configured(session.plan, config, "stored-configuration-only", input);
        }
    }
    static void validateLogisticsConfiguration(TaskSession session,TaskConfiguration config) {
        boolean fluidPlan=session.backpackFluid();int itemNodes=0,machineNodes=0;
        for(org.betterautosteve.plan.ExecutionPlan.Step step:session.plan.steps){fluidPlan|=!step.node.fluidInputsMbPerRun.isEmpty();if(!step.node.inputsPerRun.isEmpty()){itemNodes++;}if(!session.isWorkbenchNode(step.node.id)){machineNodes++;}}
        if(session.mixedLogistics()&&fluidPlan){throw new IllegalArgumentException("混合首片不解释流体路线");}
        if(config.endpoints().size()>TaskConfiguration.MAX_BINDINGS||session.machineInputs().size()!=(session.mixedLogistics()?machineNodes:fluidPlan?itemNodes:session.plan.steps.size())) {throw new IllegalArgumentException("物流须每个机器节点明确实际输入且扫描范围有界");}
        String bagInventory=null;
        java.util.Set<Integer> nodes=new java.util.HashSet<Integer>();for(org.betterautosteve.plan.ExecutionPlan.Step step:session.plan.steps){nodes.add(step.node.id);}
        for(Binding binding:config.bindings){if(!nodes.contains(binding.stepNodeId)){throw new IllegalArgumentException("物流绑定包含计划外节点");}}
        for(org.betterautosteve.plan.ExecutionPlan.Step step:session.plan.steps) {
            boolean itemOutput=step.node.outputKind==org.betterautosteve.plan.ExecutionPlan.OutputKind.ITEM_COUNT;
            if(session.backpackFluid()&&itemOutput){
                // 物品产物沿普通双端收货，不借流体OUTPUT或仓储回存扩大权限。
                if(config.bindingsFor(step.node.id,Role.OUTPUT).isEmpty()||!config.bindingsFor(step.node.id,Role.DEPOSIT).isEmpty()
                        ||!config.bindingsFor(step.node.id,Role.RETURN).isEmpty()){
                    throw new IllegalArgumentException("背包流体材料路线须物品输出且没有回存或返还角色");
                }
                for(FluidBinding binding:config.fluidBindings){if(binding.stepNodeId==step.node.id&&binding.role==Role.OUTPUT){throw new IllegalArgumentException("物品产物不能配置流体输出");}}
            }else if(session.backpackFluid()){
                boolean output=false;
                for(FluidBinding binding:config.fluidBindings){output|=binding.stepNodeId==step.node.id&&binding.role==Role.OUTPUT&&binding.fluidIdentity.equals(step.node.output);}
                if(!output||!config.bindingsFor(step.node.id,Role.OUTPUT).isEmpty()||!config.bindingsFor(step.node.id,Role.DEPOSIT).isEmpty()
                        ||!config.bindingsFor(step.node.id,Role.RETURN).isEmpty()||config.outputDetections.containsKey(step.node.id)){
                    throw new IllegalArgumentException("背包流体产物须明确流体输出，不借物品输出、检测替换或回存角色");
                }
            }
            MachineInputConfiguration input=session.machineInputs().get(step.node.id);
            boolean workbench=session.mixedLogistics()&&session.isWorkbenchNode(step.node.id);
            if(workbench&&input!=null||!workbench&&input==null&&(!fluidPlan||!step.node.inputsPerRun.isEmpty())||!step.node.returnsPerRun.isEmpty()){throw new IllegalArgumentException("当前物流子集节点分配或工具返还无效");}
            Endpoint bench=null;
            if(workbench){
                List<Endpoint> inputs=config.bindingsFor(step.node.id,Role.INPUT),outputs=config.bindingsFor(step.node.id,Role.OUTPUT);
                if(inputs.size()!=1||outputs.size()!=1||!inputs.get(0).toData().equals(outputs.get(0).toData())){throw new IllegalArgumentException("工作台须唯一同站点虚拟输入输出");}
                bench=inputs.get(0);
                if(bench.location!=Location.BLOCK||!"minecraft-workbench".equals(bench.adapter)||bench.adapterVersion!=1||bench.slot!=0||bench.side!=-1||bench.inventorySlots!=0){throw new IllegalArgumentException("混合工作台须正规虚拟站点，不借持久机器槽");}
            }
            for(String fluid:step.node.fluidInputsMbPerRun.keySet()){
                boolean source=false,target=false;
                for(FluidBinding binding:config.fluidBindings){if(binding.stepNodeId==step.node.id&&binding.fluidIdentity.equals(fluid)){source|=binding.role==Role.SOURCE;target|=binding.role==Role.INPUT;}}
                // 图模式的上游产物或背包预装材料可供料，开启取源权限不要求每种材料另配储罐。
                if((!session.backpackFluid()||session.backpackFluidSources()&&!session.backpackFluidGraph())&&!source||!target){throw new IllegalArgumentException("流体路线缺少明确来源和输入侧面端口");}
            }
            boolean[] bag=new boolean[36];int bags=0;Map<Integer,Endpoint> assigned=new LinkedHashMap<Integer,Endpoint>();
            List<Endpoint> bagEndpoints=config.bindingsFor(step.node.id,Role.BACKPACK);
            if(bagEndpoints.isEmpty()){throw new IllegalArgumentException("物流背包基线缺失");}int dimension=bagEndpoints.get(0).dimension;
            for(FluidBinding binding:config.fluidBindings){if(binding.stepNodeId==step.node.id&&binding.address.dimension!=dimension){throw new IllegalArgumentException("流体侧面端口须与真实行走玩家同维度");}}
            for(Binding binding:config.bindings) {
                if(binding.stepNodeId!=step.node.id){continue;}Endpoint endpoint=binding.endpoint;
                if(endpoint.dimension!=dimension){throw new IllegalArgumentException("当前物流配置须同维度真实角色范围");}
                if(binding.role==Role.BACKPACK) {
                    if(endpoint.location!=Location.PLAYER||!"player-main".equals(endpoint.adapter)||endpoint.adapterVersion!=1||endpoint.slot>=36||bag[endpoint.slot]
                            ||bagInventory!=null&&!bagInventory.equals(endpoint.physicalInventoryId())){throw new IllegalArgumentException("物流须同一真实玩家完整36槽");}
                    bagInventory=endpoint.physicalInventoryId();bag[endpoint.slot]=true;bags++;
                }else {
                    if(workbench&&(binding.role==Role.INPUT||binding.role==Role.OUTPUT)){
                        if(!endpoint.toData().equals(bench.toData())){throw new IllegalArgumentException("工作台角色站点不符");}continue;
                    }
                    if(endpoint.location!=Location.BLOCK||"minecraft-workbench".equals(endpoint.adapter)){throw new IllegalArgumentException("物流只授权明确方块库存，工作台须专用加工记录");}
                    if(binding.role==Role.INPUT) {
                        Endpoint previous=assigned.put(endpoint.slot,endpoint);
                        if(input==null||!input.materials.containsKey(endpoint.slot)
                                ||previous!=null&&(!"inventory-api".equals(endpoint.adapter)||!previous.sameInventorySlot(endpoint))){
                            throw new IllegalArgumentException("实际输入物理槽缺失或歧义");
                        }
                    }
                    if((binding.role==Role.SOURCE||binding.role==Role.DEPOSIT)&&machineEndpoint(config,endpoint)&&!configuredProducerSource(session,config,binding)){throw new IllegalArgumentException("普通仓储与动态机器角色不能别名同一物理槽");}
                }
            }
            if(bags!=36||assigned.size()!=(input==null?0:input.materials.size())||!config.backpackOutput&&!step.node.inputsPerRun.isEmpty()&&config.bindingsFor(step.node.id,Role.SOURCE).isEmpty()
                    ||(!session.backpackFluid()||itemOutput)&&config.bindingsFor(step.node.id,Role.OUTPUT).isEmpty()||!config.backpackOutput&&!session.backpackOutput()&&config.bindingsFor(step.node.id,Role.DEPOSIT).isEmpty()) {
                throw new IllegalArgumentException("物流来源去向、实际输入、检测输出或背包不完整");
            }
        }
    }
    /** 显式范围中的上游检测输出可作为下游材料来源；不能借此开放机器输入或任意槽。 */
    private static boolean configuredProducerSource(TaskSession session,TaskConfiguration config,Binding source){
        if(!session.plan.scoped()||source.role!=Role.SOURCE){return false;}
        org.betterautosteve.plan.ExecutionPlan.Node consumer=null;
        for(org.betterautosteve.plan.ExecutionPlan.Step step:session.plan.steps){if(step.node.id==source.stepNodeId){consumer=step.node;}}
        if(consumer==null){return false;}
        for(Binding binding:config.bindings){if(binding.role==Role.INPUT&&binding.endpoint.physicalSlotId().equals(source.endpoint.physicalSlotId())){return false;}}
        for(org.betterautosteve.plan.ExecutionPlan.Step producer:session.plan.steps){
            if(producer.node.id==consumer.id||!consumer.inputsPerRun.containsKey(producer.node.output)
                    ||!producer.node.output.equals(config.outputIdentity(producer.node.id,producer.node.output))
                    ||!ancestor(session.plan,consumer,producer.node.id,new java.util.HashSet<Integer>())){continue;}
            for(Endpoint endpoint:config.bindingsFor(producer.node.id,Role.OUTPUT)){if(endpoint.toData().equals(source.endpoint.toData())){return true;}}
        }
        return false;
    }
    private static boolean ancestor(org.betterautosteve.plan.ExecutionPlan plan,org.betterautosteve.plan.ExecutionPlan.Node node,int id,java.util.Set<Integer> visited){
        if(!visited.add(node.id)){return false;}for(Integer dependency:node.dependencies){if(dependency==id){return true;}
            for(org.betterautosteve.plan.ExecutionPlan.Step step:plan.treeSteps){if(step.node.id==dependency&&ancestor(plan,step.node,id,visited)){return true;}}}
        return false;
    }
    private static boolean decreases(TaskSession.Kind kind) { return kind == TaskSession.Kind.FEED || kind == TaskSession.Kind.DEPOSIT || kind == TaskSession.Kind.CARRIER_RETURN; }
    private static Map<String, Object> copyMap(Map<String, Object> source) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> entry : source.entrySet()) { result.put(entry.getKey(), copy(entry.getValue())); }
        return Collections.unmodifiableMap(result);
    }
    private static Object copy(Object value) {
        if (value instanceof Map<?, ?>) { return copyMap(map(value)); }
        if (value instanceof List<?>) {
            List<Object> result = new ArrayList<Object>(); for (Object item : (List<?>) value) { result.add(copy(item)); }
            return Collections.unmodifiableList(result);
        }
        return value;
    }
}
