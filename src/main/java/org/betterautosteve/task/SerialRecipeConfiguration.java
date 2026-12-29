package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 配方绑定不含书签数量；容量只来自绑定时核实的真实结构。 */
public final class SerialRecipeConfiguration {
    private static final int MAX_CANDIDATE_IDENTITY_LENGTH = 1049606;
    /** 一个候选的资源身份和当前槽每批用量。来源文字只供配置展示，不授权端点。 */
    public static final class Candidate {
        public final boolean fluid;
        public final String identity, source;
        public final long amount;
        public final boolean consumed;

        public Candidate(boolean fluid, String identity, long amount, String source, boolean consumed) {
            TaskConfiguration.text(identity, MAX_CANDIDATE_IDENTITY_LENGTH);
            TaskConfiguration.text(source);
            if (source.length() > 128 || amount < 1 || amount > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("槽位候选身份、来源或每批数量无效");
            }
            this.fluid = fluid;
            this.identity = identity;
            this.amount = amount;
            this.source = source;
            this.consumed = consumed;
        }

        Map<String,Object> toData() {
            return TaskConfiguration.data("fluid", fluid, "identity", identity, "amount", amount,
                    "source", source, "consumed", consumed);
        }

        static Candidate fromData(Map<String,Object> value) {
            TaskConfiguration.fields(value, "fluid", "identity", "amount", "source", "consumed");
            if (!(value.get("fluid") instanceof Boolean) || !(value.get("consumed") instanceof Boolean)) {
                throw new IllegalArgumentException("槽位候选计量单位或消耗语义无效");
            }
            return new Candidate((Boolean) value.get("fluid"), candidateIdentity(value.get("identity")),
                    TaskConfiguration.number(value, "amount"), TaskConfiguration.string(value, "source"),
                    (Boolean) value.get("consumed"));
        }

        private static String candidateIdentity(Object value) {
            if (!(value instanceof String)) { throw new IllegalArgumentException("需要槽位候选身份字符串"); }
            TaskConfiguration.text((String) value, MAX_CANDIDATE_IDENTITY_LENGTH);
            return (String) value;
        }
    }

    /** 候选关联一个配方节点、路线节点和具体物理端点。 */
    public static final class SlotCandidates {
        public final int recipeNodeId;
        public final String routeNodeId;
        public final boolean input, fluid;
        public final TaskConfiguration.Endpoint item;
        public final GenericFluidPort.Address fluidAddress;
        public final List<Candidate> candidates;

        public SlotCandidates(int recipeNodeId, String routeNodeId, boolean input, boolean fluid,
                TaskConfiguration.Endpoint item, GenericFluidPort.Address fluidAddress, List<Candidate> candidates) {
            TaskConfiguration.text(routeNodeId);
            if (recipeNodeId < 0 || recipeNodeId >= 512 || routeNodeId.length() > 128
                    || candidates == null || candidates.size() > 64) {
                throw new IllegalArgumentException("槽位候选端点或规模无效");
            }
            if (fluid ? item != null || fluidAddress == null : item == null || fluidAddress != null) {
                throw new IllegalArgumentException("槽位候选端点类型无效");
            }
            Set<String> identities = new HashSet<>();
            for (Candidate candidate : candidates) {
                if (candidate == null || candidate.fluid != fluid || !identities.add(candidate.identity)) {
                    throw new IllegalArgumentException("槽位候选身份与物品或流体单位不符");
                }
            }
            this.recipeNodeId = recipeNodeId;
            this.routeNodeId = routeNodeId;
            this.input = input;
            this.fluid = fluid;
            this.item = item;
            this.fluidAddress = fluidAddress;
            this.candidates = Collections.unmodifiableList(new ArrayList<>(candidates));
        }

        Map<String,Object> toData() {
            List<Object> values = new ArrayList<>();
            for (Candidate candidate : candidates) { values.add(candidate.toData()); }
            return TaskConfiguration.data("recipeNodeId", recipeNodeId, "routeNodeId", routeNodeId,
                    "input", input, "fluid", fluid, "item", item == null ? null : item.toData(),
                    "fluidAddress", fluidAddress == null ? null : fluidAddress.toData(), "candidates", values);
        }

        static SlotCandidates fromData(Map<String,Object> value) {
            TaskConfiguration.fields(value, "recipeNodeId", "routeNodeId", "input", "fluid", "item", "fluidAddress", "candidates");
            if (!(value.get("input") instanceof Boolean) || !(value.get("fluid") instanceof Boolean)
                    || !(value.get("candidates") instanceof List<?>)) {
                throw new IllegalArgumentException("槽位候选字段无效");
            }
            List<Candidate> candidates = new ArrayList<>();
            for (Object entry : (List<?>) value.get("candidates")) {
                candidates.add(Candidate.fromData(TaskConfiguration.map(entry)));
            }
            return new SlotCandidates(TaskConfiguration.integer(value, "recipeNodeId"),
                    TaskConfiguration.string(value, "routeNodeId"), (Boolean) value.get("input"),
                    (Boolean) value.get("fluid"),
                    value.get("item") == null ? null
                            : TaskConfiguration.Endpoint.fromData(TaskConfiguration.map(value.get("item"))),
                    value.get("fluidAddress") == null ? null
                            : GenericFluidPort.Address.fromData(TaskConfiguration.map(value.get("fluidAddress"))),
                    candidates);
        }

        String physicalKey() {
            return fluid ? "fluid:" + fluidAddress.physicalOwnerId() + ":" + fluidAddress.side
                    : "item:" + item.physicalSlotId();
        }
    }

    public static final class Capacity {
        public final boolean fluid;
        public final long stackLimit,slotLimit,tankCapacity;
        public Capacity(boolean fluid,long stackLimit,long slotLimit,long tankCapacity){
            if(fluid?(stackLimit!=0||slotLimit!=0||tankCapacity<1||tankCapacity>Integer.MAX_VALUE)
                    :(stackLimit<1||stackLimit>64||slotLimit<1||slotLimit>Integer.MAX_VALUE||tankCapacity!=0)){
                throw new IllegalArgumentException("绑定容量或计量单位无效");
            }
            this.fluid=fluid;this.stackLimit=stackLimit;this.slotLimit=slotLimit;this.tankCapacity=tankCapacity;
        }
        public static Capacity item(int stackLimit,int slotLimit){return new Capacity(false,stackLimit,slotLimit,0);}
        public static Capacity fluid(long capacity){return new Capacity(true,0,0,capacity);}
        public long maximum(){return fluid?tankCapacity:Math.min(stackLimit,slotLimit);}
        public boolean same(Capacity other){return other!=null&&fluid==other.fluid&&stackLimit==other.stackLimit
                &&slotLimit==other.slotLimit&&tankCapacity==other.tankCapacity;}
        public Map<String,Object> toData(){return TaskConfiguration.data("fluid",fluid,"stackLimit",stackLimit,"slotLimit",slotLimit,"tankCapacity",tankCapacity);}
        public static Capacity fromData(Map<String,Object> value){
            TaskConfiguration.fields(value,"fluid","stackLimit","slotLimit","tankCapacity");
            if(!(value.get("fluid") instanceof Boolean)){throw new IllegalArgumentException("容量单位无效");}
            return new Capacity((Boolean)value.get("fluid"),TaskConfiguration.number(value,"stackLimit"),
                    TaskConfiguration.number(value,"slotLimit"),TaskConfiguration.number(value,"tankCapacity"));
        }
    }
    public static final class Group {
        public final int recipeNodeId;
        public final String recipeKey;
        public final List<String> nodeIds;
        public final Map<String,Capacity> capacities;
        public final Map<String,Long> itemOutputs,fluidOutputs;
        public Group(int recipeNodeId,String recipeKey,List<String> nodeIds,Map<String,Capacity> capacities){
            this(recipeNodeId,recipeKey,nodeIds,capacities,Collections.emptyMap(),Collections.emptyMap());
        }
        public Group(int recipeNodeId,String recipeKey,List<String> nodeIds,Map<String,Capacity> capacities,
                Map<String,Long> itemOutputs,Map<String,Long> fluidOutputs){
            TaskConfiguration.text(recipeKey);
            if(recipeNodeId<0||recipeNodeId>=512||nodeIds==null||nodeIds.size()>512||capacities==null||capacities.size()>4096){
                throw new IllegalArgumentException("配方分组或绑定规模无效");
            }
            Set<String> seen=new HashSet<>();
            for(String id:nodeIds){TaskConfiguration.text(id);if(!seen.add(id)){throw new IllegalArgumentException("配方步骤重复");}}
            capacities.forEach((key,value)->{TaskConfiguration.text(key);if(value==null){throw new IllegalArgumentException("容量缺失");}});
            this.recipeNodeId=recipeNodeId;this.recipeKey=recipeKey;
            this.nodeIds=Collections.unmodifiableList(new ArrayList<>(nodeIds));this.capacities=Collections.unmodifiableMap(new LinkedHashMap<>(capacities));
            this.itemOutputs=outputs(itemOutputs);this.fluidOutputs=outputs(fluidOutputs);
        }
        public Group withNodes(List<String> ids){return new Group(recipeNodeId,recipeKey,ids,capacities,itemOutputs,fluidOutputs);}
        public Group withCapacities(Map<String,Capacity> values){return new Group(recipeNodeId,recipeKey,nodeIds,values,itemOutputs,fluidOutputs);}
        private static Map<String,Long> outputs(Map<String,Long> values){
            if(values==null||values.size()>512){throw new IllegalArgumentException("配方输出向量规模无效");}
            values.forEach((identity,count)->{TaskConfiguration.text(identity);if(count==null||count<1){throw new IllegalArgumentException("配方产率无效");}});
            return Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }
    }
    public final List<Group> groups;
    public final List<SlotCandidates> slotCandidates;
    public SerialRecipeConfiguration(List<Group> groups){
        this(groups, Collections.emptyList());
    }
    public SerialRecipeConfiguration(List<Group> groups, List<SlotCandidates> slotCandidates){
        if(groups==null||groups.size()>512){throw new IllegalArgumentException("配方分组规模无效");}
        Set<Integer> ids=new HashSet<>();Set<String> steps=new HashSet<>();
        for(Group group:groups){if(group==null||!ids.add(group.recipeNodeId)){throw new IllegalArgumentException("配方分组重复");}
            for(String id:group.nodeIds){if(!steps.add(id)){throw new IllegalArgumentException("同一步骤不能属于两个配方");}}}
        if (slotCandidates == null || slotCandidates.size() > 4096) {
            throw new IllegalArgumentException("逐槽候选规模无效");
        }
        Set<String> candidateNodes = new HashSet<>(), endpoints = new HashSet<>();
        for (SlotCandidates slot : slotCandidates) {
            if (slot == null || !candidateNodes.add(slot.recipeNodeId + ":" + slot.routeNodeId)
                    || !endpoints.add(slot.recipeNodeId + ":" + slot.physicalKey())) {
                throw new IllegalArgumentException("配方节点的槽候选或物理端点重复");
            }
        }
        this.groups=Collections.unmodifiableList(new ArrayList<>(groups));
        this.slotCandidates=Collections.unmodifiableList(new ArrayList<>(slotCandidates));
    }
    public Group group(int recipeNodeId){for(Group group:groups){if(group.recipeNodeId==recipeNodeId){return group;}}return null;}
    public Group groupFor(String nodeId){for(Group group:groups){if(group.nodeIds.contains(nodeId)){return group;}}return null;}
    public SerialRecipeConfiguration withGroup(Group replacement){
        List<Group> next=new ArrayList<>(groups);Group prior=group(replacement.recipeNodeId);
        if(prior==null){next.add(replacement);}else{next.set(next.indexOf(prior),replacement);}return new SerialRecipeConfiguration(next,slotCandidates);
    }
    public SerialRecipeConfiguration withSlotCandidates(List<SlotCandidates> replacement) {
        return new SerialRecipeConfiguration(groups, replacement);
    }
    public SerialRecipeConfiguration withoutNode(String nodeId){
        List<Group> next=new ArrayList<>();for(Group group:groups){List<String> ids=new ArrayList<>(group.nodeIds);ids.remove(nodeId);next.add(group.withNodes(ids));}
        List<SlotCandidates> candidates=new ArrayList<>();for(SlotCandidates slot:slotCandidates){if(!slot.routeNodeId.equals(nodeId)){candidates.add(slot);}}
        return new SerialRecipeConfiguration(next,candidates);
    }
    public static String itemKey(TaskConfiguration.Endpoint endpoint,String identity){
        return "item:"+endpoint.physicalSlotId()+":"+identity;
    }
    public static String alternativeItemKey(TaskConfiguration.Endpoint endpoint,String bound,String actual){
        return "alternative:"+endpoint.physicalSlotId()+":"+bound.length()+":"+bound+actual;
    }
    public static String fluidKey(GenericFluidPort.Address address,String identity){return "fluid:"+address.physicalOwnerId()+":"+address.side+":"+identity;}
    public static String alternativeFluidKey(GenericFluidPort.Address address,String bound,String actual){
        if(bound.equals(actual)){return fluidKey(address,bound);}
        return "fluid-input:"+address.physicalOwnerId()+":"+address.side+":"+bound.length()+":"+bound+actual;
    }
    public void verify(ExecutionPlan plan,SerialRoute route){
        Set<String> existing=new HashSet<>();for(SerialRoute.Node node:route.nodes){existing.add(node.id);}
        for(Group group:groups){
            ExecutionPlan.Node recipe=recipe(plan,group.recipeNodeId);
            if(recipe==null||!recipe.recipeKey.equals(group.recipeKey)||!existing.containsAll(group.nodeIds)){
                throw new IllegalArgumentException("配方分组与当前 NEI 节点或步骤不符");
            }
            boolean unavailable=plan.unavailableRecipes.containsKey(recipe.id);
            if(!group.itemOutputs.isEmpty()||!group.fluidOutputs.isEmpty()){
                Long yield=(recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB?group.fluidOutputs:group.itemOutputs)
                        .get(recipe.output);
                if(yield==null||!unavailable&&yield!=recipe.outputPerRun){
                    throw new IllegalArgumentException("配方完整输出向量与当前 NEI 主产物或产率不符");
                }
            }
            // 未解析节点只能用精确目标现货。旧产率和候选不授予生产权限，物理槽校验仍覆盖全路线。
            if(unavailable){continue;}
            if(recipe.verifiedOutputAlternatives.size()>1){
                if(recipe.outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT||group.itemOutputs.isEmpty()){
                    throw new IllegalArgumentException("候选产物缺少已保存的原生物品输出向量");
                }
                if(!group.fluidOutputs.isEmpty()||!group.itemOutputs.keySet().equals(new HashSet<>(recipe.verifiedOutputAlternatives))){
                    throw new IllegalArgumentException("候选产物向量含未核验身份或缺少候选身份");
                }
                for(String candidate:recipe.verifiedOutputAlternatives){
                    if(group.itemOutputs.getOrDefault(candidate,0L)!=recipe.outputPerRun){
                        throw new IllegalArgumentException("候选产物向量与已核验 NEI 身份或产率不符");
                    }
                }
            }else if(hasOutputVector(recipe)&&(!group.itemOutputs.isEmpty()||!group.fluidOutputs.isEmpty())
                    &&(!group.fluidOutputs.equals(recipe.outputFluidsMbPerRun)
                    ||!group.itemOutputs.entrySet().containsAll(recipe.outputItemsPerRun.entrySet())
                    ||group.itemOutputs.keySet().stream().anyMatch(identity->output(group,recipe,identity,false)==0))){
                throw new IllegalArgumentException("配方 "+recipe.id+" 保存的输出向量与当前 NEI 产物、单位或单次量不符");
            }
        }
        for (SlotCandidates slot : slotCandidates) {
            Group group = group(slot.recipeNodeId);
            SerialRoute.Node node = null;
            for (SerialRoute.Node candidate : route.nodes) {
                if (candidate.id.equals(slot.routeNodeId)) { node = candidate; break; }
            }
            if (group == null || !group.nodeIds.contains(slot.routeNodeId) || node == null
                    || node.kind.input() != slot.input || node.kind.fluid() != slot.fluid
                    || (slot.fluid ? node.fluid == null || !node.fluid.toData().equals(slot.fluidAddress.toData())
                            : node.item == null || !node.item.toData().equals(slot.item.toData()))) {
                throw new IllegalArgumentException("槽位候选未绑定当前配方节点的物理端点");
            }
        }
    }
    public static ExecutionPlan.Node recipe(ExecutionPlan plan,int id){
        for(ExecutionPlan.Step step:plan.treeSteps){if(step.node.id==id){return step.node;}}return null;
    }
    /** 保存时只核新槽位授权，旧记录仍按原范围验读。 */
    static void verifyCatalystConfiguration(ExecutionPlan plan,SerialRoute route){
        if(route.recipes!=null){route.recipes.verify(plan,route);}
        Set<String> setupIds=new HashSet<>();
        List<CatalystRouteBindings.Binding> explicit=new ArrayList<>();
        for(CatalystRouteBindings.Binding binding:route.catalystBindings){
            if(binding.setup!=null&&!setupIds.add(binding.setup)){throw new IllegalArgumentException("同一催化剂节点只能保存一次");}
            if(route.recipes!=null){
                Group group=route.recipes.group(binding.recipeNodeId);
                if(group==null||!group.recipeKey.equals(binding.recipeKey)
                        ||binding.setup!=null&&!group.nodeIds.contains(binding.setup)
                        ||!binding.independent()&&(!group.nodeIds.containsAll(binding.inputs)||!group.nodeIds.contains(binding.collection))){
                    throw new IllegalArgumentException("催化剂绑定未完整归属所选配方分组");
                }
            }
            if(binding.independent()){
                if(route.recipes==null){throw new IllegalArgumentException("独立催化剂槽位须归属当前 NEI 配方分组");}
                CatalystRouteBindings.verifySlots(recipe(plan,binding.recipeNodeId),route,binding);
                if(route.nodes.stream().noneMatch(node->binding.setup.equals(node.id)&&node.kind.catalyst())){
                    throw new IllegalArgumentException("催化剂槽位缺少绑定节点");
                }
            }else{explicit.add(binding);}
        }
        for(SerialRoute.Node node:route.nodes){
            if(node.kind.catalyst()&&!setupIds.contains(node.id)){
                throw new IllegalArgumentException("催化剂节点缺少已保存的催化剂和槽位");
            }
        }
        if(route.recipes==null){CatalystRouteBindings.resolve(plan,route,explicit,false);return;}
        for(Group group:route.recipes.groups){
            List<CatalystRouteBindings.Binding> bindings=recipeBindings(explicit,group.recipeNodeId);
            if(!bindings.isEmpty()){CatalystRouteBindings.verifyGroupedConfiguration(plan,recipeRoute(route,group),bindings);}
        }
    }

    /** 尚未配齐的独立节点没有执行范围，由真正需要加工的批次报告原因。 */
    public static Map<String,CatalystRouteBindings.Stage> catalystStages(ExecutionPlan plan,SerialRoute route){
        verifyCatalystConfiguration(plan,route);
        if(route.recipes==null){
            return CatalystRouteBindings.resolve(plan,route,route.catalystBindings);
        }
        Map<String,CatalystRouteBindings.Stage> result=new LinkedHashMap<>();
        for(Group group:route.recipes.groups){
            List<CatalystRouteBindings.Binding> bindings=recipeBindings(route.catalystBindings,group.recipeNodeId);
            if(bindings.isEmpty()){continue;}
            SerialRoute selected=recipeRoute(route,group);
            try{result.putAll(resolveRecipeCatalysts(plan,selected,group.recipeNodeId,bindings));}
            catch(IllegalArgumentException|ArithmeticException incomplete){
                // 配置可先单独保存，执行批次会用严格路径报告这个节点。
            }
        }
        return Collections.unmodifiableMap(result);
    }

    static Map<String,CatalystRouteBindings.Stage> resolveRecipeCatalysts(ExecutionPlan plan,SerialRoute selected,int recipeId,
            List<CatalystRouteBindings.Binding> bindings){
        String label="配方 "+(recipeId+1);
        if(bindings.isEmpty()){throw new IllegalArgumentException(label+" 缺少已绑定的催化剂和原生输入槽");}
        CatalystRouteBindings.Binding independent=bindings.stream().filter(CatalystRouteBindings.Binding::independent).findFirst().orElse(null);
        if(independent==null){return CatalystRouteBindings.resolve(plan,selected,bindings);}
        if(bindings.size()!=1){throw new IllegalArgumentException(label+" 有多个催化剂绑定，无法唯一关联节点「"+independent.setup+"」");}
        try{
            CatalystRouteBindings.Binding scope=CatalystRouteBindings.scope(selected,independent);
            return CatalystRouteBindings.resolve(plan,selected,Collections.singletonList(scope));
        }catch(IllegalArgumentException|ArithmeticException invalid){
            throw new IllegalArgumentException(label+" 的催化剂节点「"+independent.setup+"」："+invalid.getMessage(),invalid);
        }
    }

    static List<CatalystRouteBindings.Binding> recipeBindings(List<CatalystRouteBindings.Binding> bindings,int recipeId){
        List<CatalystRouteBindings.Binding> selected=new ArrayList<>();
        for(CatalystRouteBindings.Binding binding:bindings){if(binding.recipeNodeId==recipeId){selected.add(binding);}}
        return selected;
    }

    private static SerialRoute recipeRoute(SerialRoute route,Group group){
        List<SerialRoute.Node> nodes=new ArrayList<>();
        for(SerialRoute.Node node:route.nodes){if(group.nodeIds.contains(node.id)){nodes.add(node);}}
        return new SerialRoute(route.worldKey,route.playerUuid,route.dimension,nodes);
    }

    /** 首槽沿用节点 ID，其余槽以绑定次序派生，避免把既有独立节点合并。 */
    public static String inputStepId(String head,int index){
        return index==0?head:head+"~slot"+index;
    }

    public static long inputShare(long total,int count,int index){
        if(total<0||count<1||index<0||index>=count){throw new IllegalArgumentException("配方投入分配参数无效");}
        return total/count+(index<total%count?1:0);
    }

    public static String inputHead(SerialRoute.Node node,Group group){
        if(node.kind!=SerialRoute.Kind.ITEM_INPUT){return node.id;}
        int marker=node.id.lastIndexOf("~slot");
        if(marker<1){return node.id;}
        String head=node.id.substring(0,marker);
        return group.nodeIds.contains(head)&&node.id.substring(marker+5).matches("[1-9][0-9]{0,2}")?head:node.id;
    }

    /** 配置预览仅显示一份配方的分量。备用位置可为零，执行时按实际身份和整批容量重新分配。 */
    private static Map<String,Long> inputShares(ExecutionPlan.Node recipe,Group group,List<SerialRoute.Node> nodes){
        Map<String,List<SerialRoute.Node>> byMaterial=new LinkedHashMap<>();
        for(SerialRoute.Node node:nodes){
            if(node.kind.input()&&node.identity!=null&&group.nodeIds.contains(node.id)){
                byMaterial.computeIfAbsent(node.kind+":"+node.identity,ignored->new ArrayList<>()).add(node);
            }
        }
        Map<String,Long> shares=new LinkedHashMap<>();
        for(List<SerialRoute.Node> same:byMaterial.values()){
            SerialRoute.Node first=same.get(0);
            long total=(first.kind.fluid()?recipe.fluidInputsMbPerRun:recipe.inputsPerRun).getOrDefault(first.identity,0L);
            for(int i=0;i<same.size();i++){
                shares.put(same.get(i).id,inputShare(total,same.size(),i));
            }
        }
        return shares;
    }

    /** 自动数量只看配方向量；旧手填数不作为新配置的执行依据。 */
    public static SerialRoute normalize(ExecutionPlan plan,SerialRoute route){
        return normalize(plan,route,-1);
    }
    public static SerialRoute normalize(ExecutionPlan plan,SerialRoute route,int editedRecipe){
        if(route.recipes==null){return route;}
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        for(Group group:route.recipes.groups){
            if(editedRecipe>=0&&group.recipeNodeId!=editedRecipe){continue;}
            ExecutionPlan.Node recipe=recipe(plan,group.recipeNodeId);if(recipe==null){throw new IllegalArgumentException("NEI 配方已变化");}
            Map<String,Long> shares=inputShares(recipe,group,route.nodes);
            for(int i=0;i<nodes.size();i++){
                SerialRoute.Node node=nodes.get(i);if(!group.nodeIds.contains(node.id)){continue;}
                if(node.kind.circuit()||node.kind.catalyst()){continue;}
                if(node.kind.craft()){nodes.set(i,SerialRoute.Node.craft(node.id,recipe.id,1,node.item));continue;}
                if(node.kind.collection()){
                    List<SerialRoute.Resource> resources=new ArrayList<>();
                    for(SerialRoute.Resource resource:node.collection.resources){
                        long count=output(group,recipe,resource.identity,resource.fluid);
                        if(count>0){resources.add(new SerialRoute.Resource(resource.fluid,resource.identity,count));}
                    }
                    nodes.set(i,SerialRoute.Node.collection(node.id,new SerialRoute.CollectionOutput(resources,node.collection.itemSlots,node.collection.fluidPorts)));continue;
                }
                if(node.identity==null){continue;}
                long amount=node.kind.input()?shares.get(node.id):output(group,recipe,node.identity,node.kind.fluid());
                nodes.set(i,new SerialRoute.Node(node.id,node.kind,node.identity,amount,node.item,node.fluid));
            }
        }
        return route.withNodes(nodes);
    }
    static long output(ExecutionPlan.Node recipe,String identity,boolean fluid){
        if(recipe.output.equals(identity)&&fluid==(recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){return recipe.outputPerRun;}
        if(!fluid&&recipe.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT
                &&recipe.verifiedOutputAlternatives.contains(identity)){return recipe.outputPerRun;}
        return fluid?0:recipe.returnsPerRun.getOrDefault(identity,0L);
    }
    private static boolean hasOutputVector(ExecutionPlan.Node recipe){
        return !recipe.outputItemsPerRun.isEmpty()||!recipe.outputFluidsMbPerRun.isEmpty();
    }
    static long output(Group group,ExecutionPlan.Node recipe,String identity,boolean fluid){
        if(recipe.verifiedOutputAlternatives.size()>1&&recipe.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT
                &&(fluid||!recipe.verifiedOutputAlternatives.contains(identity))){return 0;}
        if(group.itemOutputs.isEmpty()&&group.fluidOutputs.isEmpty()){return output(recipe,identity,fluid);}
        long saved=(fluid?group.fluidOutputs:group.itemOutputs).getOrDefault(identity,0L);
        if(!hasOutputVector(recipe)){return saved;}
        // 直接分批也会读取此处。旧轮播候选不能变成副产物，工作台返还和当前同槽候选按各自依据核对。
        long actual=(fluid?recipe.outputFluidsMbPerRun:recipe.outputItemsPerRun)
                .getOrDefault(identity,output(recipe,identity,fluid));
        return saved==actual?saved:0;
    }
}
