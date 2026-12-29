package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.*;

/** 只基于一次完整配置扫描分配现货；不改变树或从未配置节点取得权限。 */
public final class StockPlan {
    final boolean legacyDeposits;
    final Map<Integer,WorkbenchInputs> workbenchInputs;

    static final class WorkbenchInputs {
        final List<String> grid;
        final List<Set<String>> candidates;
        final Set<String> reusable;
        WorkbenchInputs(List<String> grid,List<Set<String>> candidates,Set<String> reusable) {
            if (grid.size()!=9 || candidates.size()!=9) { throw new IllegalArgumentException("工作台现货候选格无效"); }
            this.grid = Collections.unmodifiableList(new ArrayList<String>(grid));
            List<Set<String>> frozen = new ArrayList<Set<String>>();
            for (Set<String> choices : candidates) {
                if (choices.size()>512) { throw new IllegalArgumentException("单格工作台候选过多"); }
                frozen.add(Collections.unmodifiableSet(new LinkedHashSet<String>(choices)));
            }
            this.candidates = Collections.unmodifiableList(frozen);
            this.reusable = Collections.unmodifiableSet(new LinkedHashSet<String>(reusable));
        }
        boolean matches(String nominal,String actual) {
            if (nominal.equals(actual)) { return true; }
            boolean found = false;
            for (int cell=0;cell<9;cell++) {
                if (!nominal.equals(grid.get(cell))) { continue; }
                if (!WorkbenchTransaction.matchesIngredient(candidates.get(cell),actual)) { return false; }
                found = true;
            }
            return found;
        }
    }
    private final Map<Integer,List<Handoff>> handoffs;
    public final Map<Integer,Long> targets;
    public final Map<String,Long> reserved;
    public final Map<String,Long> goalReserved;
    public final Map<Integer,Map<String,Long>> allocations;
    public final TaskConfiguration configuration;
    public final List<TaskRuntime.Slot> observations;
    private StockPlan(TaskConfiguration configuration,List<TaskRuntime.Slot> observations,Map<Integer,Long> targets,Map<String,Long> reserved,Map<String,Long> goalReserved,Map<Integer,Map<String,Long>> allocations,boolean legacyDeposits,Map<Integer,List<Handoff>> handoffs,Map<Integer,WorkbenchInputs> workbenchInputs){
        this.workbenchInputs = Collections.unmodifiableMap(new TreeMap<Integer,WorkbenchInputs>(workbenchInputs));
        this.legacyDeposits=legacyDeposits;
        this.handoffs=Collections.unmodifiableMap(handoffs);
        this.configuration=configuration;this.observations=Collections.unmodifiableList(new ArrayList<TaskRuntime.Slot>(observations));
        this.targets=Collections.unmodifiableMap(targets);this.reserved=Collections.unmodifiableMap(reserved);
        this.goalReserved=Collections.unmodifiableMap(goalReserved);
        Map<Integer,Map<String,Long>> frozen=new LinkedHashMap<Integer,Map<String,Long>>();for(Map.Entry<Integer,Map<String,Long>> entry:allocations.entrySet()){frozen.put(entry.getKey(),Collections.unmodifiableMap(new LinkedHashMap<String,Long>(entry.getValue())));}this.allocations=Collections.unmodifiableMap(frozen);
    }
    public static StockPlan compile(ExecutionPlan plan,TaskConfiguration configuration,List<MachineInputConfiguration> inputs,List<TaskRuntime.Slot> observations){
        return compile(plan,configuration,inputs,observations,false);
    }
    static StockPlan compile(ExecutionPlan plan,TaskConfiguration configuration,List<MachineInputConfiguration> inputs,List<TaskRuntime.Slot> observations,boolean legacyDeposits){
        return compile(plan,configuration,inputs,observations,legacyDeposits,Collections.emptyMap());
    }
    static StockPlan compile(ExecutionPlan plan,TaskConfiguration configuration,List<MachineInputConfiguration> inputs,
            List<TaskRuntime.Slot> observations,boolean legacyDeposits,Map<Integer,WorkbenchInputs> workbenchInputs) {
        if(plan==null||!plan.scoped()||configuration==null||observations==null){throw new IllegalArgumentException("缺少当前完整树、显式范围或配置扫描");}
        if (!workbenchInputs.isEmpty() && (!configuration.backpackOutput || legacyDeposits)) {
            throw new IllegalArgumentException("工作台候选只适用于背包任务");
        }
        for (Map.Entry<Integer,WorkbenchInputs> entry : workbenchInputs.entrySet()) {
            ExecutionPlan.Node node = plan.steps.stream().filter(step->step.node.id==entry.getKey()).findFirst()
                    .orElseThrow(()->new IllegalArgumentException("工作台候选越出任务范围")).node;
            Map<String,Long> gridCounts = new LinkedHashMap<String,Long>();
            for (String identity : entry.getValue().grid) { if (identity!=null) { gridCounts.merge(identity,1L,Long::sum); } }
            if (!node.inputsPerRun.equals(gridCounts) || !gridCounts.keySet().containsAll(entry.getValue().reusable)) {
                throw new IllegalArgumentException("工作台候选与原配方不一致");
            }
        }
        Map<String,TaskRuntime.Slot> stock=new LinkedHashMap<String,TaskRuntime.Slot>();
        Map<String,TaskConfiguration.Endpoint> expected=new LinkedHashMap<String,TaskConfiguration.Endpoint>();for(TaskConfiguration.Endpoint endpoint:configuration.endpoints()){expected.put(endpoint.physicalSlotId(),endpoint);}
        for(TaskRuntime.Slot slot:observations){if(slot==null||!expected.containsKey(slot.endpoint.physicalSlotId())||!expected.get(slot.endpoint.physicalSlotId()).toData().equals(slot.endpoint.toData())||stock.put(slot.endpoint.physicalSlotId(),slot)!=null){throw new IllegalArgumentException("现货扫描重复或越出配置");}}
        if(stock.size()!=expected.size()){throw new IllegalArgumentException("现货规划要求完整配置范围扫描");}
        Map<Integer,MachineInputConfiguration> actual=new LinkedHashMap<Integer,MachineInputConfiguration>();for(MachineInputConfiguration input:inputs){if(input.plan!=plan||actual.put(input.node.id,input)!=null){throw new IllegalArgumentException("实际投入不属于当前范围");}}
        Map<Integer,Long> demand=new LinkedHashMap<Integer,Long>(),targets=new LinkedHashMap<Integer,Long>();
        Map<Integer,List<Handoff>> handoffs=new LinkedHashMap<Integer,List<Handoff>>();
        Map<String,Long> available=new LinkedHashMap<String,Long>(),reserved=new LinkedHashMap<String,Long>(),goalReserved=new LinkedHashMap<String,Long>();
        Map<Integer,Map<String,Long>> allocations=new LinkedHashMap<Integer,Map<String,Long>>();
        for(TaskRuntime.Slot slot:stock.values()){available.put(slot.endpoint.physicalSlotId(),(long)slot.count);}
        if(legacyDeposits){for(ExecutionPlan.Step step:plan.steps){if(plan.roots.contains(step.node.id)){demand.put(step.node.id,step.node.target);}}}
        for(int index=plan.steps.size()-1;index>=0;index--){
            ExecutionPlan.Step step=plan.steps.get(index);ExecutionPlan.Node node=step.node;
            long downstream=demand.getOrDefault(node.id,0L);
            long requested=plan.roots.contains(node.id)?node.target:downstream;
            long missing=requested;
            Set<String> eligible=new LinkedHashSet<String>();
            // 下游已分配可取现货，剩余缺口不能由仅供本节点观察的库存抵扣。
            long supplyFloor=legacyDeposits?0L:downstream;
            for(TaskConfiguration.Binding binding:configuration.bindings){
                if(!configuration.backpackOutput && binding.stepNodeId==node.id&&(binding.role==TaskConfiguration.Role.SOURCE||binding.role==TaskConfiguration.Role.OUTPUT
                        ||binding.role==TaskConfiguration.Role.DEPOSIT)
                        &&(binding.role!=TaskConfiguration.Role.OUTPUT||node.output.equals(configuration.outputIdentity(node.id,node.output)))
                        &&binding.endpoint.location==TaskConfiguration.Location.BLOCK&&!"minecraft-workbench".equals(binding.endpoint.adapter)
                        || configuration.backpackOutput && binding.stepNodeId == node.id && binding.role == TaskConfiguration.Role.BACKPACK){
                    eligible.add(binding.endpoint.physicalSlotId());
                }
            }
            for(String id:eligible){TaskRuntime.Slot slot=stock.get(id);if(node.output.equals(slot.item)&&missing>supplyFloor){long used=Math.min(missing-supplyFloor,available.get(id));missing-=used;available.put(id,available.get(id)-used);goalReserved.put(id,Math.addExact(goalReserved.containsKey(id)?goalReserved.get(id):0L,used));reserved.put(id,Math.addExact(reserved.containsKey(id)?reserved.get(id):0L,used));}}
            targets.put(node.id,missing);
            long runs=missing/node.outputPerRun+(missing%node.outputPerRun==0?0:1);
            Map<String,Long> materials=actual.containsKey(node.id)?actual.get(node.id).quantities(runs):scaled(node.inputsPerRun,runs);
            WorkbenchInputs layout = workbenchInputs.get(node.id);
            for(Map.Entry<String,Long> material:materials.entrySet()){
                boolean reusable = layout!=null && layout.reusable.contains(material.getKey());
                long need=reusable?node.inputsPerRun.get(material.getKey()):material.getValue();
                Set<String> sourceIds=new LinkedHashSet<String>();for(TaskConfiguration.Endpoint source:configuration.bindingsFor(node.id,TaskConfiguration.Role.SOURCE)){sourceIds.add(source.physicalSlotId());}
                if (configuration.backpackOutput) {
                    // 背包现货先抵扣材料缺口，同一物理槽只分配一次。
                    Set<String> sources = new LinkedHashSet<String>();
                    for (TaskConfiguration.Endpoint endpoint : configuration.physicalBindingsFor(node.id, TaskConfiguration.Role.BACKPACK)) {
                        sources.add(endpoint.physicalSlotId());
                    }
                    sources.addAll(sourceIds);
                    sourceIds = sources;
                }
                for (String id : sourceIds) {
                    TaskRuntime.Slot slot = stock.get(id);
                    if (need==0 || slot==null) { continue; }
                    boolean inBackpack = slot.endpoint.location==TaskConfiguration.Location.PLAYER;
                    String nominal = material.getKey();
                    if (!nominal.equals(slot.item) && (!inBackpack || layout==null || !layout.matches(nominal,slot.item))) { continue; }
                    long used = Math.min(need,available.get(id));
                    need -= used;
                    if (!reusable || !inBackpack) {
                        available.put(id,available.get(id)-used);
                        reserve(allocations,node.id,id,used);
                        reserved.merge(id,used,Math::addExact);
                    }
                }
                if(need==0){continue;}
                for(ExecutionPlan.Node producer:producers(plan,node,material.getKey())){
                    long already=demand.getOrDefault(producer.id,0L);
                    long assigned=Math.min(need,Math.max(0,producer.target-already));
                    if(!legacyDeposits&&assigned>0){
                        List<TaskConfiguration.Endpoint> destinations=new ArrayList<TaskConfiguration.Endpoint>();
                        for(TaskConfiguration.Endpoint endpoint:configuration.bindingsFor(producer.id,TaskConfiguration.Role.DEPOSIT)){
                            if(sourceIds.contains(endpoint.physicalSlotId())){destinations.add(endpoint);}
                        }
                        if(!destinations.isEmpty()){
                            handoffs.computeIfAbsent(producer.id,id->new ArrayList<Handoff>()).add(new Handoff(assigned,destinations));
                        }
                    }
                    demand.put(producer.id,Math.addExact(already,assigned));need-=assigned;if(need==0){break;}
                }
            }
        }
        Map<Integer,Long> ordered=new LinkedHashMap<Integer,Long>();for(ExecutionPlan.Step step:plan.steps){ordered.put(step.node.id,targets.get(step.node.id));}
        // 先服务可用槽较少的下游，减少共用槽挤占唯一交接位置。
        handoffs.replaceAll((node,entries)->{
            entries.sort(Comparator.comparingInt(entry->entry.destinations.size()));
            return Collections.unmodifiableList(entries);
        });
        return new StockPlan(configuration,observations,ordered,reserved,goalReserved,allocations,legacyDeposits,handoffs,workbenchInputs);
    }
    List<Handoff> handoffs(int node){
        return handoffs.getOrDefault(node,Collections.<Handoff>emptyList());
    }
    static final class Handoff {
        final long count;
        final List<TaskConfiguration.Endpoint> destinations;
        Handoff(long count,List<TaskConfiguration.Endpoint> destinations){
            this.count=count;
            this.destinations=Collections.unmodifiableList(destinations);
        }
    }
    private static List<ExecutionPlan.Node> producers(ExecutionPlan plan,ExecutionPlan.Node consumer,String item){
        Map<Integer,ExecutionPlan.Node> tree=new LinkedHashMap<Integer,ExecutionPlan.Node>();for(ExecutionPlan.Step step:plan.treeSteps){tree.put(step.node.id,step.node);}
        Set<Integer> selected=new HashSet<Integer>();for(ExecutionPlan.Step step:plan.steps){selected.add(step.node.id);}
        List<ExecutionPlan.Node> result=new ArrayList<ExecutionPlan.Node>();Set<Integer> visited=new HashSet<Integer>();ArrayDeque<Integer> queue=new ArrayDeque<Integer>(consumer.dependencies);
        while(!queue.isEmpty()){
            int id=queue.removeFirst();if(!visited.add(id)){continue;}ExecutionPlan.Node candidate=tree.get(id);
            if(selected.contains(id)&&candidate.output.equals(item)){result.add(candidate);}
            queue.addAll(candidate.dependencies);
        }
        return result;
    }
    private static void reserve(Map<Integer,Map<String,Long>> allocations,int node,String slot,long count){
        Map<String,Long> selected=allocations.get(node);if(selected==null){selected=new LinkedHashMap<String,Long>();allocations.put(node,selected);}selected.put(slot,Math.addExact(selected.containsKey(slot)?selected.get(slot):0L,count));
    }
    private static Map<String,Long> scaled(Map<String,Long> input,long runs){Map<String,Long> result=new LinkedHashMap<String,Long>();if(runs>0){for(Map.Entry<String,Long> entry:input.entrySet()){result.put(entry.getKey(),Math.multiplyExact(entry.getValue(),runs));}}return result;}
    public Map<String,Object> toData(){
        List<Object> facts=new ArrayList<Object>();for(TaskRuntime.Slot slot:observations){facts.add(TaskConfiguration.data("endpoint",slot.endpoint.toData(),"item",slot.item,"count",(long)slot.count,"slotLimit",(long)slot.slotLimit,"stackLimit",(long)slot.stackLimit));}
        List<Object> goals=new ArrayList<Object>();for(Map.Entry<Integer,Long> entry:targets.entrySet()){goals.add(TaskConfiguration.data("node",entry.getKey().longValue(),"target",entry.getValue()));}
        Map<String,Object> data = new LinkedHashMap<String,Object>(TaskConfiguration.data("configuration",configuration.toData(),"observations",facts,"targets",goals));
        if (!workbenchInputs.isEmpty()) {
            List<Object> layouts = new ArrayList<Object>();
            for (Map.Entry<Integer,WorkbenchInputs> entry : workbenchInputs.entrySet()) {
                WorkbenchInputs inputs = entry.getValue();
                List<Object> candidates = new ArrayList<Object>();
                for (Set<String> choices : inputs.candidates) { candidates.add(new ArrayList<String>(choices)); }
                layouts.add(TaskConfiguration.data("node",entry.getKey().longValue(),"grid",inputs.grid,
                        "candidates",candidates,"reusable",new ArrayList<String>(inputs.reusable)));
            }
            data.put("workbenchInputs",layouts);
        }
        return TaskConfiguration.map(exactIntegerData(data));
    }
    /** 新格式统一用精确Long写出，保证首次内存Envelope与JSON读回后的原WAL可逐字段比较。 */
    private static Object exactIntegerData(Object value){
        if(value instanceof Integer){return ((Integer)value).longValue();}
        if(value==null||value instanceof Long||value instanceof String||value instanceof Boolean){return value;}
        if(value instanceof Map<?,?>){
            Map<String,Object> result=new LinkedHashMap<String,Object>();for(Map.Entry<?,?> entry:((Map<?,?>)value).entrySet()){
                if(!(entry.getKey() instanceof String)){throw new IllegalArgumentException("现货数据字段必须是字符串");}
                result.put((String)entry.getKey(),exactIntegerData(entry.getValue()));
            }return Collections.unmodifiableMap(result);
        }
        if(value instanceof List<?>){List<Object> result=new ArrayList<Object>();for(Object item:(List<?>)value){result.add(exactIntegerData(item));}return Collections.unmodifiableList(result);}
        throw new IllegalArgumentException("现货数据仅允许精确整数和纯数据");
    }
    public static StockPlan fromData(ExecutionPlan plan,List<MachineInputConfiguration> inputs,Map<String,Object> value){
        return fromData(plan,inputs,value,false);
    }
    static StockPlan fromData(ExecutionPlan plan,List<MachineInputConfiguration> inputs,Map<String,Object> value,boolean legacyDeposits){
        Map<Integer,WorkbenchInputs> layouts = new LinkedHashMap<Integer,WorkbenchInputs>();
        if (value.containsKey("workbenchInputs")) {
            TaskConfiguration.fields(value,"configuration","observations","targets","workbenchInputs");
            for (Object raw : list(value.get("workbenchInputs"),512)) {
                Map<String,Object> layout = TaskConfiguration.map(raw);
                TaskConfiguration.fields(layout,"node","grid","candidates","reusable");
                List<Set<String>> choices = new ArrayList<Set<String>>();
                for (Object cell : list(layout.get("candidates"),9)) { choices.add(new LinkedHashSet<String>(items(cell,512,false))); }
                if (layouts.put(TaskConfiguration.integer(layout,"node"),new WorkbenchInputs(items(layout.get("grid"),9,true),
                        choices,new LinkedHashSet<String>(items(layout.get("reusable"),9,false))))!=null) {
                    throw new IllegalArgumentException("工作台候选节点重复");
                }
            }
        } else { TaskConfiguration.fields(value,"configuration","observations","targets"); }
        TaskConfiguration config=TaskConfiguration.fromData(TaskConfiguration.map(value.get("configuration")));
        if(!(value.get("observations") instanceof List<?>)||((List<?>)value.get("observations")).size()>TaskConfiguration.MAX_BINDINGS){throw new IllegalArgumentException("现货事实列表无效");}
        List<TaskRuntime.Slot> facts=new ArrayList<TaskRuntime.Slot>();for(Object raw:(List<?>)value.get("observations")){Map<String,Object> fact=TaskConfiguration.map(raw);TaskConfiguration.fields(fact,"endpoint","item","count","slotLimit","stackLimit");Object item=fact.get("item");if(item!=null&&!(item instanceof String)){throw new IllegalArgumentException("现货身份无效");}facts.add(new TaskRuntime.Slot(TaskConfiguration.Endpoint.fromData(TaskConfiguration.map(fact.get("endpoint"))),(String)item,TaskConfiguration.number(fact,"count"),Math.toIntExact(TaskConfiguration.number(fact,"slotLimit")),Math.toIntExact(TaskConfiguration.number(fact,"stackLimit"))));}
        StockPlan checked=compile(plan,config,inputs,facts,legacyDeposits,layouts);
        // 配置和观察已逐字段严格解析；JSON读回整数为Long，不能与原Endpoint内Integer直接Map.equals。
        if(!(value.get("targets") instanceof List<?>)||((List<?>)value.get("targets")).size()!=checked.targets.size()){throw new IllegalArgumentException("现货目标列表无效");}
        List<?> goals=(List<?>)value.get("targets");int index=0;
        for(Map.Entry<Integer,Long> target:checked.targets.entrySet()){
            Map<String,Object> goal=TaskConfiguration.map(goals.get(index++));TaskConfiguration.fields(goal,"node","target");
            if(TaskConfiguration.number(goal,"node")!=target.getKey().longValue()||TaskConfiguration.number(goal,"target")!=target.getValue()){
                throw new IllegalArgumentException("现货决定与完整观察、原目标或实际投入不一致");
            }
        }
        return checked;
    }
    private static List<?> list(Object value,int limit) {
        if (!(value instanceof List<?>) || ((List<?>)value).size()>limit) { throw new IllegalArgumentException("工作台候选清单无效"); }
        return (List<?>)value;
    }
    private static List<String> items(Object value,int limit,boolean emptyCells) {
        List<String> result = new ArrayList<String>();
        for (Object item : list(value,limit)) {
            if (emptyCells && item==null) { result.add(null); continue; }
            if (!(item instanceof String)) { throw new IllegalArgumentException("工作台候选身份无效"); }
            TaskConfiguration.text((String)item);
            result.add((String)item);
        }
        return result;
    }
}
