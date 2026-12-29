package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.WorkbenchTransaction;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 验证完整已选书签与正规物化配方，生成冻结数量计划或不可执行的开发预览。
 * 不认证真实工作台配方有效性、槽位布局或实际加工行为；调用方不得据此执行取放。
 */
public final class NeiPlanAdapter {
    private static final String TREE = "codechicken.nei.bookmark.tree.GuiCraftingTree";
    private enum Mode { WORKBENCH, FURNACE_PREVIEW, FURNACE_LOGISTICS, MACHINE_LOGISTICS, MIXED_ROUTES, FLUID_MACHINE_LOGISTICS }
    private final Access injected;
    private final java.util.function.BiConsumer<Integer,String> nodeCheck;
    private State lastCapturedState;

    public NeiPlanAdapter() { this(null); }
    NeiPlanAdapter(Access access) { this(access,null); }
    NeiPlanAdapter(Access access,java.util.function.BiConsumer<Integer,String> nodeCheck) {
        injected=access;this.nodeCheck=nodeCheck;
    }

    /** 一次完整原生捕获的两类节点资格；只有这一份计划拥有路线、数量与依赖。 */
    public static final class RouteSelections {
        public final ExecutionPlan plan;
        public final List<WorkbenchSelection> workbenches;
        public final List<GenericMachineSelection> machines;
        // 完整产物仅用于当前配置会话的取样，执行计划仍保留原选定目标。
        final Map<Integer,MachineOutputs> machineOutputs;
        // 已核对的零消耗电路仅为新增节点提供默认值。
        final Map<Integer,Integer> circuitDefaults;
        private RouteSelections(ExecutionPlan plan,List<WorkbenchSelection> workbenches,Set<Integer> machineNodes,
                Map<Integer,MachineOutputs> machineOutputs,Map<Integer,Integer> circuitDefaults){
            this.plan=plan;this.workbenches=Collections.unmodifiableList(new ArrayList<WorkbenchSelection>(workbenches));
            machines=GenericMachineSelection.fromCapturedNodes(plan,machineNodes);
            this.machineOutputs=Collections.unmodifiableMap(machineOutputs);
            this.circuitDefaults=Collections.unmodifiableMap(circuitDefaults);
        }
        private RouteSelections(ExecutionPlan plan,List<WorkbenchSelection> workbenches,List<GenericMachineSelection> machines){
            this.plan=plan;this.workbenches=Collections.unmodifiableList(new ArrayList<WorkbenchSelection>(workbenches));
            this.machines=Collections.unmodifiableList(new ArrayList<GenericMachineSelection>(machines));
            this.machineOutputs=Collections.emptyMap();this.circuitDefaults=Collections.emptyMap();
        }
        private RouteSelections(ExecutionPlan plan,List<WorkbenchSelection> workbenches,List<GenericMachineSelection> machines,
                Map<Integer,Integer> circuitDefaults){
            this.plan=plan;this.workbenches=Collections.unmodifiableList(new ArrayList<WorkbenchSelection>(workbenches));
            this.machines=Collections.unmodifiableList(new ArrayList<GenericMachineSelection>(machines));
            this.machineOutputs=Collections.emptyMap();this.circuitDefaults=Collections.unmodifiableMap(new LinkedHashMap<>(circuitDefaults));
        }
        private RouteSelections(ExecutionPlan plan,List<WorkbenchSelection> workbenches,List<GenericMachineSelection> machines,
                Map<Integer,MachineOutputs> machineOutputs,Map<Integer,Integer> circuitDefaults){
            this.plan=plan;this.workbenches=Collections.unmodifiableList(new ArrayList<WorkbenchSelection>(workbenches));
            this.machines=Collections.unmodifiableList(new ArrayList<GenericMachineSelection>(machines));
            this.machineOutputs=Collections.unmodifiableMap(new LinkedHashMap<>(machineOutputs));
            this.circuitDefaults=Collections.unmodifiableMap(new LinkedHashMap<>(circuitDefaults));
        }
        static RouteSelections configurationProjection(ExecutionPlan plan){
            if(plan==null||!plan.configurationOnly){throw new IllegalArgumentException("缺少仅配置树计划");}
            return new RouteSelections(plan,Collections.<WorkbenchSelection>emptyList(),Collections.<GenericMachineSelection>emptyList());
        }
        static RouteSelections configurationProjection(RecipeTreeSnapshot snapshot){
            if(snapshot==null){throw new IllegalArgumentException("缺少 NEI 树快照");}
            ExecutionPlan plan=snapshot.configurationProjection();
            if(!plan.configurationOnly){throw new IllegalArgumentException("缺少仅配置树计划");}
            Map<Integer,MachineOutputs> outputs=machineOutputs(plan);
            return new RouteSelections(plan,Collections.<WorkbenchSelection>emptyList(),Collections.<Integer>emptySet(),
                    outputs,snapshotCircuitDefaults(snapshot));
        }
        static RouteSelections configurationPlan(ExecutionPlan plan,List<WorkbenchSelection> workbenches,List<GenericMachineSelection> machines){
            if(plan==null||workbenches==null||machines==null){throw new IllegalArgumentException("路线配置选择不完整");}
            return new RouteSelections(plan,workbenches,machines);
        }
        static RouteSelections configurationPlan(ExecutionPlan plan,List<WorkbenchSelection> workbenches,
                List<GenericMachineSelection> machines,RecipeTreeSnapshot snapshot){
            if(plan==null||workbenches==null||machines==null||snapshot==null){throw new IllegalArgumentException("路线配置选择不完整");}
            return new RouteSelections(plan,workbenches,machines,machineOutputs(plan),snapshotCircuitDefaults(snapshot));
        }
        private static Map<Integer,MachineOutputs> machineOutputs(ExecutionPlan plan){
            Map<Integer,MachineOutputs> outputs=new LinkedHashMap<>();
            for(ExecutionPlan.Step step:plan.treeSteps){
                ExecutionPlan.Node node=step.node;
                if(!node.outputItemsPerRun.isEmpty()||!node.outputFluidsMbPerRun.isEmpty()){
                    outputs.put(node.id,new MachineOutputs(node.outputItemsPerRun,node.outputFluidsMbPerRun));
                }
            }
            return outputs;
        }
        private static Map<Integer,Integer> snapshotCircuitDefaults(RecipeTreeSnapshot snapshot){
            Map<Integer,Integer> result=new LinkedHashMap<>();
            for(RecipeTreeSnapshot.Node node:snapshot.nodes){if(node.circuitDefault>=0){result.put(node.id,node.circuitDefault);}}
            return result;
        }
    }
    /** 单次配置入口容器交接用的捕获结果，附带可重跑的被动字段终检。 */
    static final class ConfigurationCapture {
        final RouteSelections routes;
        final Object screen,math,items;
        private final State verification;
        private boolean consumed;
        ConfigurationCapture(RouteSelections routes,Object screen,Object math,Object items,State verification){
            if(routes==null||screen==null||math==null||items==null||verification==null){throw new IllegalArgumentException("NEI配置捕获凭证不完整");}
            this.routes=routes;this.screen=screen;this.math=math;this.items=items;this.verification=verification;
        }
        boolean verifyAndConsume(Object currentScreen,Object currentMath,Object currentItems)throws ReflectiveOperationException {
            if(consumed){return false;}consumed=true;
            if(screen!=currentScreen||math!=currentMath||items!=currentItems){return false;}
            try{return verification.verifyFresh();}
            catch(ReflectiveOperationException|RuntimeException|LinkageError stale){return false;}
        }
    }
    static final class MachineOutputs {
        final Map<String,Long> items,fluids,optionalItems;
        MachineOutputs(Map<String,Long> items,Map<String,Long> fluids){
            this(items,fluids,Collections.emptyMap());
        }
        MachineOutputs(Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> optionalItems){
            this.items=Collections.unmodifiableMap(items);
            this.fluids=Collections.unmodifiableMap(fluids);
            this.optionalItems=Collections.unmodifiableMap(optionalItems);
        }
    }
    public RouteSelections captureRouteSelections(Object screen)throws ReflectiveOperationException {
        return captureRouteSelections(screen,UUID.randomUUID().toString());
    }
    public RouteSelections captureRouteSelections(Object screen,String snapshotId)throws ReflectiveOperationException {
        Class<?> type=screen==null?null:screen.getClass();
        for(int depth=0;type!=null&&depth<32;depth++,type=type.getSuperclass()){
            if(TREE.equals(type.getName())){return captureRouteSelectionsFields(screen,snapshotId);}
        }
        throw failure("请先打开真实NEI合成树");
    }
    /** 日常配置保留原物品/混合路线；流体树另走完整原配方来源证明，不以显示空tag补许可。 */
    public RouteSelections captureConfigurationRoutes(Object screen,String snapshotId)throws ReflectiveOperationException {
        for(Class<?> type=screen==null?null:screen.getClass();type!=null;type=type.getSuperclass()){
            if(TREE.equals(type.getName())){return captureConfigurationRoutesFields(screen,snapshotId);}
        }
        throw failure("请先打开真实NEI合成树");
    }
    RouteSelections captureConfigurationRoutesFields(Object screen,String snapshotId)throws ReflectiveOperationException {
        return captureConfiguration(screen,snapshotId).routes;
    }
    ConfigurationCapture captureConfiguration(Object screen,String snapshotId)throws ReflectiveOperationException {
        return captureConfiguration(screen,snapshotId,false);
    }

    /** 物流只消费当前 NEI 选择，不重新枚举同显示键的 GT 加工配方。 */
    ConfigurationCapture captureLogisticsFields(Object screen,String snapshotId)throws ReflectiveOperationException {
        return captureConfiguration(screen,snapshotId,true);
    }

    private ConfigurationCapture captureConfiguration(Object screen,String snapshotId,boolean logistics)throws ReflectiveOperationException {
        lastCapturedState=null;
        State classification=new State(injected==null?new ReflectiveAccess():injected,true,false);
        boolean hasFluid=false;
        Object math=classification.field(screen,"math"),items=classification.field(math,"items");
        for(Object node:list(items,512)){
            hasFluid|=classification.bool(classification.field(node,"isFluidDisplay"));
        }
        List<WorkbenchSelection> workbenches=new ArrayList<>();
        Set<Integer> nodes=new HashSet<Integer>();
        Map<Integer,MachineOutputs> machineOutputs=new LinkedHashMap<>();
        Map<Integer,Integer> circuitDefaults=new LinkedHashMap<>();
        Mode mode=hasFluid?Mode.FLUID_MACHINE_LOGISTICS:Mode.MIXED_ROUTES;
        ExecutionPlan plan=captureFields(screen,snapshotId,mode,workbenches,nodes,machineOutputs,circuitDefaults,logistics);
        RouteSelections result=new RouteSelections(plan,workbenches,nodes,machineOutputs,circuitDefaults);
        // 分支只读原树标记；失败不重新捕获另一棵可能被回调改变的树。
        classification.restartBudget();classification.verifyFields();classification.check();
        return new ConfigurationCapture(result,screen,math,items,lastCapturedState);
    }
    RouteSelections captureRouteSelectionsFields(Object screen,String snapshotId)throws ReflectiveOperationException {
        List<WorkbenchSelection> workbenches=new ArrayList<WorkbenchSelection>();Set<Integer> machines=new HashSet<Integer>();
        ExecutionPlan plan=captureFields(screen,snapshotId,Mode.MIXED_ROUTES,workbenches,machines);
        return new RouteSelections(plan,workbenches,machines,Collections.emptyMap(),Collections.emptyMap());
    }

    public RecipeTreeSnapshot captureTreeSnapshot(Object screen, String snapshotId) throws ReflectiveOperationException {
        Class<?> type = screen == null ? null : screen.getClass();
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            if (TREE.equals(type.getName())) { return captureTreeSnapshotFields(screen, snapshotId); }
        }
        throw failure("请先打开真实NEI合成树");
    }
    RecipeTreeSnapshot captureTreeSnapshotFields(Object screen, String snapshotId) throws ReflectiveOperationException {
        if (snapshotId == null || snapshotId.isEmpty() || snapshotId.length() > 128) {
            throw failure("树快照身份无效");
        }
        State state = new State(injected == null ? new ReflectiveAccess() : injected, true, false);
        state.stage("tree-snapshot");
        Object math = state.field(screen, "math");
        List<?> items = list(state.field(math, "items"), 512);
        List<?> rawRoots = list(state.field(math, "rootSlots"), 512);
        Map<?, ?> children = mapping(state.field(math, "childrenOf"), 512);
        Map<?, ?> parents = mapping(state.field(math, "parentOf"), 512);
        Map<String,List<Object>> recipeInputs=snapshotRecipeIndex(state,math,"recipeIngredients");
        Map<String,List<Object>> recipeOutputs=snapshotRecipeIndex(state,math,"recipeResults");
        if (items.isEmpty() || rawRoots.isEmpty() || parents.size() > items.size()) {
            throw failure("树快照缺少根或节点");
        }

        IdentityHashMap<Object, Integer> indices = new IdentityHashMap<Object, Integer>();
        for (int i = 0; i < items.size(); i++) {
            Object item = items.get(i);
            if (item == null || indices.put(item, i) != null) { throw failure("树快照节点重复或为空"); }
        }
        for(Object child:parents.keySet()){
            if(!indices.containsKey(child)){throw failure("树快照父映射包含计划外节点");}
        }
        List<Integer> roots = new ArrayList<Integer>();
        Set<Object> rootSet = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        for (Object root : rawRoots) {
            if (!indices.containsKey(root) || parents.containsKey(root) || !rootSet.add(root)) {
                throw failure("树快照根连接异常");
            }
            roots.add(indices.get(root));
        }
        List<List<Integer>> childIds = new ArrayList<List<Integer>>(items.size());
        for (int i = 0; i < items.size(); i++) { childIds.add(new ArrayList<Integer>()); }
        int edgeCount = 0;
        for (Object item : items) {
            state.check();
            if (rootSet.contains(item)) { continue; }
            Object parent = parents.get(item);
            Integer parentId = indices.get(parent);
            if (parentId == null) { throw failure("树快照节点缺少有效父连接"); }
            int occurrences = 0;
            for (Object child : list(children.get(parent), 512)) {
                state.check();
                if (child == item) { occurrences++; }
            }
            if (occurrences != 1) { throw failure("树快照节点未被父节点唯一引用"); }
        }
        for (Map.Entry<?, ?> entry : children.entrySet()) {
            Integer parentId = indices.get(entry.getKey());
            if (parentId == null) { throw failure("树快照包含计划外父节点"); }
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
            for (Object child : list(entry.getValue(), 512)) {
                Integer childId = indices.get(child);
                if (childId == null || parents.get(child) != entry.getKey() || !seen.add(child)
                        || ++edgeCount > 512) { throw failure("树快照子连接重复、错绑或超限"); }
                childIds.get(parentId).add(childId);
            }
        }
        Set<Integer> reached = new HashSet<Integer>();
        List<Integer> pending = new ArrayList<Integer>(roots);
        for (int cursor = 0; cursor < pending.size(); cursor++) {
            Integer parentId = pending.get(cursor);
            if (!reached.add(parentId)) { throw failure("树快照连接包含环或重复路径"); }
            pending.addAll(childIds.get(parentId));
        }
        if (reached.size() != items.size()) { throw failure("树快照含未连接节点"); }

        List<RecipeTreeSnapshot.Node> nodes = new ArrayList<RecipeTreeSnapshot.Node>(items.size());
        Map<Integer,Integer> aliases=new LinkedHashMap<>();
        Map<Integer,Long> displayedChanceRuns=new LinkedHashMap<>();
        Map<Integer,Long> zeroInputPerRun=new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            state.check();
            Object item = items.get(i);
            long amount = state.number(state.field(item, "requestedAmount"));
            if (amount < 0) { throw failure("树快照节点数量为负"); }
            Object ingredient = state.field(item, "ingrItem");
            Object preferred = state.field(item, "prefItem");
            boolean fluid = state.bool(state.field(item, "isFluidDisplay"));
            String recipeKey = snapshotRecipeKey(state, preferred);
            if(recipeKey!=null&&childIds.get(i).size()==2){
                try{
                    candidateBranch(state,math,state.field(preferred,"recipeId"),recipeInputs.get(recipeKey),
                            list(children.get(item),512),children,indices,aliases);
                }catch(ReflectiveOperationException|RuntimeException missing){state.check();}
            }
            Map<String,Long> catalysts=snapshotCatalysts(state,math,preferred,recipeKey,recipeInputs);
            List<Object> outputs=recipeOutputs.get(recipeKey);
            OutputVectors outputVectors=snapshotOutputs(state,outputs,preferred,recipeKey,fluid);
            if(recipeKey!=null&&("visible-result-chance".equals(outputVectors.reason)
                    ||"preferred-result-chance".equals(outputVectors.reason)||"materialized-result-chance".equals(outputVectors.reason))){
                Object multiplier=state.field(item,"multiplier");
                if(multiplier instanceof Number){displayedChanceRuns.put(i,state.number(multiplier));}
            }
            if(recipeKey!=null&&i<32){
                org.apache.logging.log4j.LogManager.getLogger(NeiPlanAdapter.class).info(
                        "event=nei_tree_output_metadata node={} handler={} known={} reason={} itemOutputs={} fluidOutputs={}",
                        i,handlerName(state,preferred),outputVectors.known,outputVectors.reason,
                        outputSummary(outputVectors.items,false),outputSummary(outputVectors.fluids,true));
            }
            boolean multipleOutputs=outputVectors.known?outputVectors.size()!=1:outputs==null||outputs.size()!=1;
            int parentId = parents.containsKey(item) ? indices.get(parents.get(item)) : -1;
            String inputIdentity=snapshotIdentity(state,ingredient,fluid);
            String preferredIdentity=snapshotIdentity(state,preferred,fluid);
            FluidDisplay inputFluid=fluid?snapshotFluid(state,ingredient):null;
            FluidDisplay preferredFluid=fluid?snapshotFluid(state,preferred):null;
            if(amount==0&&parentId>=0&&inputIdentity!=null){
                String parentKey=snapshotRecipeKey(state,state.field(items.get(parentId),"prefItem"));
                long unit=snapshotZeroInput(state,math,ingredient,fluid,parentKey,recipeInputs.get(parentKey));
                if(unit>0){zeroInputPerRun.put(i,unit);}
            }
            int circuitDefault=snapshotCircuitDefault(state,math,preferred,recipeKey,recipeInputs);
            nodes.add(new RecipeTreeSnapshot.Node(i, parentId, childIds.get(i), amount, fluid,
                    inputFluid==null?0:inputFluid.amountMb,preferredFluid==null?0:preferredFluid.amountMb,
                    recipeKey,inputIdentity,preferredIdentity,catalysts,multipleOutputs,outputVectors.known,circuitDefault,
                    outputVectors.items,outputVectors.fluids,inputFluid==null?0:inputFluid.savedAmountMb,
                    preferredFluid==null?0:preferredFluid.savedAmountMb,outputVectors.savedFluids));
        }
        if(!displayedChanceRuns.isEmpty()){
            Set<String> chanceRecipes=new HashSet<>();
            displayedChanceRuns.keySet().forEach(id->chanceRecipes.add(nodes.get(id).recipeKey));
            RecipeTreeSnapshot.InputRuns displayedRuns=new RecipeTreeSnapshot.InputRuns();
            for(RecipeTreeSnapshot.Node node:nodes){
                if(!chanceRecipes.contains(node.recipeKey)||node.preferredIdentity==null){continue;}
                Object preferred=state.field(items.get(node.id),"prefItem");
                long weighted;
                if(node.fluidDisplay){weighted=Math.multiplyExact(node.preferredFluidAmountMb,10000);}
                else{
                    long chance=state.number(state.field(preferred,"chance"));
                    weighted=Math.multiplyExact(chance==10000?state.perRun(preferred,false)
                            :state.number(state.field(preferred,"factor")),chance);
                }
                if(weighted>0){displayedChanceRuns.put(node.id,displayedRuns.additionalWeighted(node.recipeKey,
                        node.preferredIdentity,node.requestedAmount,weighted,10000));}
            }
        }
        // 旧计划中的候选不能证明本次原生格仍支持替代。仅有实际换料的边需要额外核对。
        Set<Integer> currentEdges=new HashSet<>();
        state.logistics=true;
        for(RecipeTreeSnapshot.Node child:nodes){
            if(child.parentId<0||child.fluidDisplay||child.recipeKey==null||child.inputIdentity==null
                    ||child.inputIdentity.equals(child.preferredIdentity)){continue;}
            RecipeTreeSnapshot.Node parent=nodes.get(child.parentId);
            Object output=state.field(items.get(parent.id),"prefItem");
            try{
                if(output==null||isWorkbenchBookmark(state,output)){continue;}
                List<Object> inputs=recipeInputs.get(parent.recipeKey);
                if(inputs==null){continue;}
                Object ingredient=state.field(items.get(child.id),"ingrItem");
                Object bound=state.field(items.get(aliases.getOrDefault(child.id,child.id)),"ingrItem");
                if(bound!=ingredient){
                    inputs=new ArrayList<>(inputs);
                    inputs.removeIf(row->row==ingredient);
                }
                Object recipe=state.field(output,"recipeId");
                Map<Integer,String> zero=new LinkedHashMap<>();
                List<?> declared=list(state.field(recipe,"ingredients"),4096);
                for(int i=0;i<declared.size();i++){
                    InputToken token=inputToken(state,declared.get(i));
                    if(token.amount==0){zero.put(i,token.identity);}
                }
                Object raw=state.field(selectedMachine(state,recipe),"ingredients");
                MachineInputSlotMappings slots=neiTooltipItemSlots(state,recipe,raw,inputs,zero,parent.id);
                Long amount=state.perRun(ingredient,false);
                for(int i=0;i<slots.bookmarksByActual.size();i++){
                    Map<String,Long> choices=slots.tooltipItemSlots.get(i);
                    if(slots.bookmarksByActual.get(i)==bound&&amount.equals(choices.get(child.inputIdentity))
                            &&amount.equals(choices.get(child.preferredIdentity))){currentEdges.add(child.id);}
                }
            }catch(ReflectiveOperationException|RuntimeException missing){state.check();}
        }
        state.stage("tree-snapshot-final");
        state.verifyFields();
        state.check();
        return new RecipeTreeSnapshot(snapshotId, roots, nodes,displayedChanceRuns,zeroInputPerRun,aliases,currentEdges);
    }
    /** 只读配置保留零需求的单份投入。引用必须属于父配方，执行前仍须认证物化槽。 */
    private static long snapshotZeroInput(State state,Object math,Object input,boolean fluid,String key,List<Object> inputs)
            throws ReflectiveOperationException {
        if(key==null||inputs==null||!key.equals(snapshotRecipeKey(state,input))
                ||inputs.stream().noneMatch(entry->entry==input)){return 0;}
        try{
            long factor=state.number(state.field(input,"factor"));
            if(factor<=0||state.number(state.field(input,"chance"))!=10000
                    ||state.bool(state.call(input,"emptyFactor"))||state.bool(state.call(math,"isForeignBoxBoundary",input))){return 0;}
            if(fluid){return state.number(state.field(input,"fluidCellAmount"))==1?state.fluidPerRun(input):0;}
            long pieces=state.perRun(input,isWorkbenchBookmark(state,input));
            return pieces==factor?pieces:0;
        }catch(ReflectiveOperationException|RuntimeException unavailable){state.check();return 0;}
    }
    private static String snapshotRecipeKey(State state, Object bookmark) throws ReflectiveOperationException {
        if (bookmark == null) { return null; }
        try {
            Object recipe = state.field(bookmark, "recipeId");
            return recipe == null ? null : state.recipe(recipe);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            state.check();
            return null;
        }
    }
    private static Map<String,List<Object>> snapshotRecipeIndex(State state,Object math,String field)throws ReflectiveOperationException {
        try{return index(state,math,field);}
        catch(ReflectiveOperationException|RuntimeException unavailable){state.check();return Collections.emptyMap();}
    }
    private static final class OutputVectors {
        final Map<String,Long> items,fluids,savedFluids;final boolean known;final String reason;
        OutputVectors(Map<String,Long> items,Map<String,Long> fluids,boolean known){this(items,fluids,known,known?"known":"unknown");}
        OutputVectors(Map<String,Long> items,Map<String,Long> fluids,boolean known,String reason){
            this(items,fluids,known,reason,fluids);
        }
        OutputVectors(Map<String,Long> items,Map<String,Long> fluids,boolean known,String reason,Map<String,Long> savedFluids){
            this.items=items;this.fluids=fluids;this.known=known;this.reason=reason;this.savedFluids=savedFluids;
        }
        int size(){return items.size()+fluids.size();}
    }
    /** 只保存 NEI 明确给出身份和每份数量的产物。任何结果槽无法稳定读取时整体标为未知。 */
    private static OutputVectors snapshotOutputs(State state,List<Object> outputs,Object preferred,String recipeKey,boolean fluidDisplay)throws ReflectiveOperationException {
        boolean displayedKnown=outputs!=null&&!outputs.isEmpty();
        Map<String,Long> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>();
        Map<String,Long> savedFluids=new LinkedHashMap<>();
        try{
            for(Object output:displayedKnown?outputs:Collections.emptyList()){
                Object chance=state.field(output,"chance");
                if(!(chance instanceof Number)||((Number)chance).longValue()!=10000L){
                    return unknownOutputs("visible-result-chance");
                }
                Object stack=state.access.itemStack(output);
                if(stack==null){return unknownOutputs("visible-result-stack-missing");}
                FluidDisplay fluid=state.bookmarkDisplay(output,stack,true);
                if(fluid!=null){
                    if(fluid.amountMb<1){return unknownOutputs("visible-fluid-amount");}
                    fluids.put(fluid.identity,Math.addExact(fluids.getOrDefault(fluid.identity,0L),fluid.amountMb));
                    savedFluids.merge(fluid.identity,fluid.savedAmountMb,Math::addExact);
                }else{
                    String identity=state.rawIdentity(stack);long count=state.perRun(output,false);
                    if(identity==null||identity.isEmpty()||count<1){return unknownOutputs("visible-item-identity-or-amount");}
                    items.put(identity,Math.addExact(items.getOrDefault(identity,0L),count));
                }
            }
            // 仅直接采用书签产出的处理器曾保存显示总量。GT 物化产出不使用这个回退。
            boolean known=displayedKnown&&(!items.isEmpty()||!fluids.isEmpty());
            OutputVectors displayed=new OutputVectors(Collections.unmodifiableMap(items),Collections.unmodifiableMap(fluids),
                    known,known?"known":"unknown",Collections.unmodifiableMap(savedFluids));
            if(preferred==null||recipeKey==null){return displayed;}
            if(!displayedKnown){
                Object preferredChance=state.field(preferred,"chance");
                if(!(preferredChance instanceof Number)||((Number)preferredChance).longValue()!=10000L){
                    return unknownOutputs("preferred-result-chance");
                }
            }
            Object recipe=state.field(preferred,"recipeId");
            if(recipe==null){return displayed.known?displayed:unknownOutputs("selected-recipe-id-missing");}
            String handler=state.text(state.field(recipe,"handlerName"));
            Object actual=state.access.materializedRecipe(recipe);
            if(actual==null){
                if(++state.coldResolutions>512){return unknownOutputs("selected-recipe-resolution-budget-exceeded");}
                actual=state.access.resolveSelectedRecipe(recipe);state.check();
            }
            if(actual==null||!recipeKey.equals(state.recipe(state.call(actual,"getRecipeId")))
                    ||!handler.equals(state.text(state.field(actual,"handlerName")))){
                return unknownOutputs("selected-recipe-materialization-missing-or-mismatched");
            }
            if(!state.access.isGtRecipeHandler(recipe,handler)){
                if(handler.startsWith("gt.recipe.")){return unknownOutputs("gt-handler-identity-unverified");}
                return displayed.known?displayed:unknownOutputs("selected-handler-not-verified-gt");
            }
            Object rawResults=state.field(actual,"results");
            if(rawResults instanceof Object[]){
                for(Object part:(Object[])rawResults){
                    if(state.number(state.field(part,"chance"))!=10000){return unknownOutputs("materialized-result-chance");}
                }
            }
            Map<String,Long> actualFluids=new LinkedHashMap<>();
            Map<String,Long> actualItems=snapshotMaterializedOutputs(state,rawResults,actualFluids);
            String selected=snapshotIdentity(state,preferred,fluidDisplay);
            long selectedAmount;
            if(fluidDisplay){
                FluidDisplay selectedFluid=snapshotFluid(state,preferred);
                if(selectedFluid==null){return unknownOutputs("visible-fluid-amount");}
                selectedAmount=selectedFluid.amountMb;
                if(displayed.known&&(!displayed.fluids.containsKey(selected)||displayed.fluids.get(selected).longValue()!=selectedAmount)){
                    return unknownOutputs("visible-fluid-result-does-not-match-tree-choice");
                }
                if(actualFluids.getOrDefault(selected,0L)!=selectedAmount){
                    return unknownOutputs("materialized-fluid-result-does-not-match-tree-choice");
                }
            }else{
                Object selectedStack=state.access.itemStack(preferred);
                selectedAmount=state.perRun(preferred,false);
                if(displayed.known&&(!displayed.items.containsKey(selected)||displayed.items.get(selected).longValue()!=selectedAmount)
                        ||actualItems.getOrDefault(selected,0L)!=selectedAmount){
                    return unknownOutputs("materialized-item-result-does-not-match-tree-choice");
                }
            }
            return actualItems.isEmpty()&&actualFluids.isEmpty()
                    ?unknownOutputs("materialized-output-vector-empty")
                    :new OutputVectors(Collections.unmodifiableMap(actualItems),Collections.unmodifiableMap(actualFluids),true);
        }catch(ReflectiveOperationException|RuntimeException unavailable){
            state.check();return unknownOutputs(materializedOutputFailure(unavailable));
        }
    }
    private static String materializedOutputFailure(Throwable failure){
        if(failure instanceof AdapterFailure){
            String detail=((AdapterFailure)failure).reason.replace('\r',' ').replace('\n',' ');
            return "materialized-output-"+detail.substring(0,Math.min(detail.length(),120));
        }
        return "materialized-output-read-"+failure.getClass().getSimpleName();
    }
    private static OutputVectors unknownOutputs(String reason){
        return new OutputVectors(Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),false,reason);
    }
    private static String handlerName(State state,Object preferred)throws ReflectiveOperationException {
        if(preferred==null){return "unknown";}
        try{
            Object recipe=state.field(preferred,"recipeId"),handler=state.field(recipe,"handlerName");
            return handler instanceof String?((String)handler).substring(0,Math.min(((String)handler).length(),128)):"unknown";
        }catch(ReflectiveOperationException|RuntimeException unavailable){state.check();return "unknown";}
    }
    private static String outputSummary(Map<String,Long> values,boolean fluid){
        if(values.isEmpty()){return "[]";}
        StringBuilder result=new StringBuilder("[");int count=0;
        for(Map.Entry<String,Long> entry:values.entrySet()){
            if(count==16){result.append(",…");break;}
            if(count++>0){result.append(',');}
            String identity=fluid?entry.getKey():TreeCaptureDiagnostics.identity(entry.getKey());
            if(identity.length()>128){identity=identity.substring(0,128);}
            result.append(identity).append('=').append(entry.getValue());
        }
        return result.append(']').toString();
    }
    /** NEI Recipe.results 是 RecipeIngredient[]，产物数量在 amount 字段，栈在 items[activeIndex]。 */
    private static Map<String,Long> snapshotMaterializedOutputs(State state,Object rawResults,Map<String,Long> fluids)
            throws ReflectiveOperationException {
        if(!(rawResults instanceof Object[])||((Object[])rawResults).length<1||((Object[])rawResults).length>4096){
            throw failure("当前NEI物化结果数组缺失或超限");
        }
        Map<String,Long> items=new LinkedHashMap<>();
        for(Object result:(Object[])rawResults){
            Object rawItems=state.field(result,"items");
            if(!(rawItems instanceof Object[])||((Object[])rawItems).length<1||((Object[])rawItems).length>4096){
                throw failure("当前NEI物化产物身份列表缺失或超限");
            }
            Object activeValue=state.field(result,"activeIndex");
            Object amountValue=state.field(result,"amount");
            if(!(activeValue instanceof Number)||!(amountValue instanceof Number)){throw failure("当前NEI物化产物索引或数量未知");}
            int active=((Number)activeValue).intValue();long amount=((Number)amountValue).longValue();
            Object[] candidates=(Object[])rawItems;
            if(candidates.length!=1){throw failure("当前NEI物化产物含择一身份候选，不能视为同时产出");}
            if(active<0||active>=candidates.length||amount<1){throw failure("当前NEI物化产物索引或数量无效");}
            Object stack=candidates[active];
            state.freezeStack(stack,true);
            FluidDisplay fluid=state.display(stack,true);
            if(fluid!=null){
                if(fluid.amountMb!=amount){throw failure("NEI物化流体每份mB与显示栈不一致");}
                addQuantity(fluids,fluid.identity,amount);
            }else{
                String identity=state.rawIdentity(stack);
                if(state.rawCount(stack)!=amount){throw failure("NEI物化物品每份数量与显示栈不一致");}
                addQuantity(items,identity,amount);
            }
        }
        return items;
    }
    /** 只捕获当前 NEI 行可见的零消耗实体条件，不把它们变成配方来源或执行证明。 */
    private static Map<String,Long> snapshotCatalysts(State state,Object math,Object bookmark,String recipeKey,
            Map<String,List<Object>> recipeInputs)throws ReflectiveOperationException {
        if(bookmark==null||recipeKey==null){return Collections.emptyMap();}
        try{
            Object recipe=state.field(bookmark,"recipeId");
            if(recipe==null||!state.recipe(recipe).equals(recipeKey)
                    ||!state.text(state.call(recipe,"getHandlerName")).startsWith("gt.recipe.")){return Collections.emptyMap();}
            List<Object> inputs=recipeInputs.get(recipeKey);
            if(inputs==null){return Collections.emptyMap();}
            boolean hasZeroFactor=false;
            for(Object input:inputs){state.check();if(state.number(state.field(input,"factor"))==0){hasZeroFactor=true;break;}}
            if(!hasZeroFactor){return Collections.emptyMap();}
            Object materialized=state.access.materializedRecipe(recipe);
            if(materialized==null){materialized=state.access.resolveSelectedRecipe(recipe);state.check();}
            if(materialized==null||!state.access.isGtRecipeHandler(recipe,state.text(state.call(recipe,"getHandlerName")))){
                return Collections.emptyMap();
            }
            Object actualRecipe=state.call(materialized,"getRecipeId");
            if(actualRecipe==null||!recipeKey.equals(state.recipe(actualRecipe))
                    ||!state.text(state.field(materialized,"handlerName")).equals(state.text(state.call(recipe,"getHandlerName")))){
                return Collections.emptyMap();
            }
            Map<String,Long> catalysts=new LinkedHashMap<>();
            for(Object input:inputs){
                state.check();
                if(state.number(state.field(input,"factor"))!=0){continue;}
                Object stack=state.access.itemStack(input);
                String identity=state.rawIdentity(stack);
                if(state.rawCount(stack)!=0||state.number(state.field(input,"chance"))!=10000
                        ||state.number(state.field(input,"fluidCellAmount"))!=1
                        ||!state.bool(state.call(input,"emptyFactor"))
                        ||state.bool(state.call(math,"isForeignBoxBoundary",input))
                        ||state.display(stack,true)!=null||identity==null
                        ||isCircuitItem(identity)&&!isVirtualCircuitIdentity(identity)){
                    return Collections.emptyMap();
                }
                if(!isVirtualCircuitIdentity(identity)){addCatalyst(catalysts,identity);}
            }
            return Collections.unmodifiableMap(catalysts);
        }catch(ReflectiveOperationException|RuntimeException unavailable){
            state.check();
            return Collections.emptyMap();
        }
    }
    /** 只为新配置节点提供默认提示；不建立机器、槽位、材料或任务授权。 */
    private static int snapshotCircuitDefault(State state,Object math,Object bookmark,String recipeKey,
            Map<String,List<Object>> recipeInputs)throws ReflectiveOperationException {
        if(bookmark==null||recipeKey==null){return -1;}
        try{
            Object recipe=state.field(bookmark,"recipeId");
            if(recipe==null||!recipeKey.equals(state.recipe(recipe))){return -1;}
            String handler=state.text(state.call(recipe,"getHandlerName"));
            if(!handler.startsWith("gt.recipe.")){return -1;}
            List<Object> inputs=recipeInputs.get(recipeKey);
            if(inputs==null){return -1;}
            String circuit=null;
            for(Object input:inputs){
                state.check();if(state.number(state.field(input,"factor"))!=0){continue;}
                Object stack=state.access.itemStack(input);String identity=state.rawIdentity(stack);
                if(state.rawCount(stack)!=0||state.number(state.field(input,"chance"))!=10000
                        ||state.number(state.field(input,"fluidCellAmount"))!=1
                        ||!state.bool(state.call(input,"emptyFactor"))
                        ||state.bool(state.call(math,"isForeignBoxBoundary",input))){return -1;}
                if(isCircuitItem(identity)){
                    if(!isVirtualCircuitIdentity(identity)||circuit!=null){return -1;}
                    circuit=identity;
                }
            }
            if(circuit==null){
                Object implicit=omittedCircuitStack(state,list(state.field(recipe,"ingredients"),4096),inputs);
                if(implicit==null){return -1;}
                circuit=state.rawIdentity(implicit);
            }
            Object materialized=state.access.materializedRecipe(recipe);
            if(materialized==null){materialized=state.access.resolveSelectedRecipe(recipe);state.check();}
            if(materialized==null||!state.access.isGtRecipeHandler(recipe,handler))return -1;
            Object actualRecipe=state.call(materialized,"getRecipeId");
            if(actualRecipe==null||!recipeKey.equals(state.recipe(actualRecipe))
                    ||!handler.equals(state.text(state.field(materialized,"handlerName"))))return -1;
            Object actualInputs=state.field(materialized,"ingredients");
            if(!(actualInputs instanceof Object[]))return -1;
            int actualCircuitCount=0;
            for(Object input:(Object[])actualInputs){
                state.check();if(state.number(state.field(input,"amount"))!=0)continue;
                Object raw=state.field(input,"items");
                if(!(raw instanceof Object[])||((Object[])raw).length!=1)return -1;
                boolean circuitSlot=false;
                for(Object candidate:(Object[])raw){
                    String identity=state.rawIdentity(candidate);
                    if(state.rawCount(candidate)!=0)return -1;
                    if(isCircuitItem(identity)){
                        if(!isVirtualCircuitIdentity(identity)||!circuit.equals(identity))return -1;
                        circuitSlot=true;
                    }
                }
                if(circuitSlot){
                    if(state.number(state.field(input,"chance"))!=10000){return -1;}
                    actualCircuitCount++;
                }
            }
            if(actualCircuitCount!=1)return -1;
            java.util.regex.Matcher match=VIRTUAL_CIRCUIT.matcher(circuit);
            return match.matches()?Integer.parseInt(match.group(1)):-1;
        }catch(ReflectiveOperationException|RuntimeException unavailable){
            state.check();return -1;
        }
    }
    private static String snapshotIdentity(State state, Object bookmark, boolean fluid) throws ReflectiveOperationException {
        if (bookmark == null) { return null; }
        try {
            Object stack = state.access.itemStack(bookmark);
            state.check();
            if (stack == null) { return null; }
            if (fluid) {
                FluidDisplay display = state.bookmarkDisplay(bookmark,stack,true);
                return display == null ? null : display.identity;
            }
            return state.rawIdentity(stack);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            state.check();
            return null;
        }
    }
    private static FluidDisplay snapshotFluid(State state,Object bookmark)throws ReflectiveOperationException {
        if(bookmark==null){return null;}
        try{
            Object stack=state.access.itemStack(bookmark);state.check();
            return stack==null?null:state.bookmarkDisplay(bookmark,stack,true);
        }catch(ReflectiveOperationException|RuntimeException unavailable){state.check();return null;}
    }
    /** 捕获完整已选物品机器树；处理器名称只保留路线身份，不作为机器资格白名单。 */
    public List<GenericMachineSelection> captureMachineSelections(Object screen)throws ReflectiveOperationException {
        return captureMachineSelections(screen,UUID.randomUUID().toString());
    }
    public List<GenericMachineSelection> captureMachineSelections(Object screen,String snapshotId)throws ReflectiveOperationException {
        Class<?> type=screen==null?null:screen.getClass();
        for(int depth=0;type!=null&&depth<32;depth++,type=type.getSuperclass()){
            if(TREE.equals(type.getName())){return captureMachineSelectionsFields(screen,snapshotId);}
        }
        throw failure("请先打开真实NEI合成树");
    }
    List<GenericMachineSelection> captureMachineSelectionsFields(Object screen)throws ReflectiveOperationException {
        return captureMachineSelectionsFields(screen,UUID.randomUUID().toString());
    }
    List<GenericMachineSelection> captureMachineSelectionsFields(Object screen,String snapshotId)throws ReflectiveOperationException {
        ExecutionPlan plan=captureFields(screen,snapshotId,Mode.MACHINE_LOGISTICS);
        List<GenericMachineSelection> selected=new ArrayList<GenericMachineSelection>();
        for(ExecutionPlan.Step step:plan.steps){selected.add(GenericMachineSelection.fromCapturedNode(plan,step.node.id));}
        return Collections.unmodifiableList(selected);
    }
    /** 显式流体路线捕获；旧物品/混合配置入口继续拒绝流体，直到正式流体角色及载体配置接线。 */
    public List<GenericMachineSelection> captureFluidMachineSelections(Object screen,String snapshotId)throws ReflectiveOperationException {
        Class<?> type=screen==null?null:screen.getClass();
        for(int depth=0;type!=null&&depth<32;depth++,type=type.getSuperclass()){
            if(TREE.equals(type.getName())){return captureFluidMachineSelectionsFields(screen,snapshotId);}
        }throw failure("请先打开真实NEI合成树");
    }
    List<GenericMachineSelection> captureFluidMachineSelectionsFields(Object screen,String snapshotId)throws ReflectiveOperationException {
        ExecutionPlan plan=captureFields(screen,snapshotId,Mode.FLUID_MACHINE_LOGISTICS);List<GenericMachineSelection> result=new ArrayList<GenericMachineSelection>();
        for(ExecutionPlan.Step step:plan.steps){result.add(GenericMachineSelection.fromCapturedNode(plan,step.node.id));}return Collections.unmodifiableList(result);
    }

    /** 完整多炉树的逐节点配置资格；不截断依赖，不查询真实机器或授予库存写权限。 */
    public List<FurnaceSelection> captureFurnaceSelections(Object screen) throws ReflectiveOperationException {
        return captureFurnaceSelections(screen, UUID.randomUUID().toString());
    }

    public List<FurnaceSelection> captureFurnaceSelections(Object screen, String snapshotId) throws ReflectiveOperationException {
        Class<?> type = screen == null ? null : screen.getClass();
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            if (TREE.equals(type.getName())) { return captureFurnaceSelectionsFields(screen, snapshotId); }
        }
        throw failure("请先打开真实NEI合成树");
    }

    List<FurnaceSelection> captureFurnaceSelectionsFields(Object screen) throws ReflectiveOperationException {
        return captureFurnaceSelectionsFields(screen, UUID.randomUUID().toString());
    }

    List<FurnaceSelection> captureFurnaceSelectionsFields(Object screen, String snapshotId) throws ReflectiveOperationException {
        ExecutionPlan plan = captureFields(screen, snapshotId, Mode.FURNACE_LOGISTICS);
        List<FurnaceSelection> selections = new ArrayList<FurnaceSelection>();
        for (ExecutionPlan.Step step : plan.steps) { selections.add(FurnaceSelection.fromCapturedNode(plan, step.node.id)); }
        return Collections.unmodifiableList(selections);
    }

    /** 只认证当前熔炼树的配置资格，不授予真实库存动作或加工许可。 */
    public FurnaceSelection captureFurnaceSelection(Object screen) throws ReflectiveOperationException {
        return captureFurnaceSelection(screen, UUID.randomUUID().toString());
    }

    /** 重验时保留原快照ID；调用方仍须完整比较当前捕获的节点、路线和数量。 */
    public FurnaceSelection captureFurnaceSelection(Object screen, String snapshotId) throws ReflectiveOperationException {
        Class<?> type = screen == null ? null : screen.getClass();
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            if (TREE.equals(type.getName())) { return captureFurnaceSelectionFields(screen, snapshotId); }
        }
        throw failure("请先打开真实NEI合成树");
    }

    FurnaceSelection captureFurnaceSelectionFields(Object screen) throws ReflectiveOperationException {
        return captureFurnaceSelectionFields(screen, UUID.randomUUID().toString());
    }

    FurnaceSelection captureFurnaceSelectionFields(Object screen, String snapshotId) throws ReflectiveOperationException {
        // 与只读预览共用原生冻结和末尾守卫，但不从预览Map重建任何执行计划。
        return FurnaceSelection.fromCapturedPlan(captureFields(screen, snapshotId, Mode.FURNACE_PREVIEW));
    }

    /** 独立只读入口，不向任务执行器返回计划或加工许可。 */
    public Map<String, Object> captureFurnacePreview(Object screen) throws ReflectiveOperationException {
        Class<?> type = screen == null ? null : screen.getClass();
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            if (TREE.equals(type.getName())) { return captureFurnacePreviewFields(screen); }
        }
        throw failure("请先打开真实NEI合成树");
    }

    Map<String, Object> captureFurnacePreviewFields(Object screen) throws ReflectiveOperationException {
        ExecutionPlan plan = captureFields(screen, UUID.randomUUID().toString(), Mode.FURNACE_PREVIEW);
        ExecutionPlan.Step step = plan.steps.get(0);
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("node", step.node.id); row.put("recipeKey", step.node.recipeKey);
        row.put("output", step.node.output); row.put("target", step.node.target);
        row.put("outputPerRun", step.node.outputPerRun); row.put("runs", step.runs); row.put("surplus", step.surplus);
        row.put("dependencies", step.node.dependencies); row.put("inputsPerRun", step.node.inputsPerRun);
        row.put("returnsPerRun", step.node.returnsPerRun);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("kind", "selected-furnace-tree-quantity-preview"); result.put("adapted", true);
        result.put("executable", false);
        result.put("scope", "仅核无NBT原生物品的NEI当前物化熔炼树数量；未认证真实炉配方、燃料、站点、加工归属或执行权限");
        result.put("snapshotId", plan.snapshotId); result.put("roots", plan.roots);
        result.put("steps", Collections.singletonList(Collections.unmodifiableMap(row)));
        return Collections.unmodifiableMap(result);
    }

    public ExecutionPlan capture(Object screen) throws ReflectiveOperationException {
        return capture(screen, UUID.randomUUID().toString());
    }

    /** 客户端线程按需调用；50ms 合作预算不能抢占第三方方法，不是正式 tick 预算。 */
    public ExecutionPlan capture(Object screen, String snapshotId) throws ReflectiveOperationException {
        Class<?> type = screen == null ? null : screen.getClass();
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            if (TREE.equals(type.getName())) { return captureFields(screen, snapshotId); }
        }
        throw failure("请先打开真实NEI合成树");
    }

    ExecutionPlan captureFields(Object screen, String snapshotId) throws ReflectiveOperationException {
        return captureFields(screen, snapshotId, Mode.WORKBENCH);
    }

    private ExecutionPlan captureFields(Object screen, String snapshotId, Mode mode) throws ReflectiveOperationException {
        return captureFields(screen,snapshotId,mode,null,null);
    }
    private ExecutionPlan captureFields(Object screen,String snapshotId,Mode mode,List<WorkbenchSelection> workbenches,Set<Integer> machines)
            throws ReflectiveOperationException {
        return captureFields(screen,snapshotId,mode,workbenches,machines,null,null);
    }
    private ExecutionPlan captureFields(Object screen,String snapshotId,Mode mode,List<WorkbenchSelection> workbenches,
            Set<Integer> machines,Map<Integer,MachineOutputs> machineOutputs,Map<Integer,Integer> circuitDefaults)
            throws ReflectiveOperationException {
        return captureFields(screen,snapshotId,mode,workbenches,machines,machineOutputs,circuitDefaults,false);
    }
    private ExecutionPlan captureFields(Object screen,String snapshotId,Mode mode,List<WorkbenchSelection> workbenches,
            Set<Integer> machines,Map<Integer,MachineOutputs> machineOutputs,Map<Integer,Integer> circuitDefaults,
            boolean logistics) throws ReflectiveOperationException {
        boolean explicitRoute=machineOutputs!=null;
        boolean fluids=mode==Mode.FLUID_MACHINE_LOGISTICS;
        boolean itemRoutes=mode==Mode.MACHINE_LOGISTICS||mode==Mode.MIXED_ROUTES||fluids;
        boolean mixed=workbenches!=null;
        State state = new State(injected == null ? new ReflectiveAccess() : injected, mode != Mode.WORKBENCH,fluids,mixed);
        lastCapturedState=state;
        state.logistics=logistics;
        Map<Integer,String> unavailable=new LinkedHashMap<>();
        if (mode != Mode.WORKBENCH) { prepareFurnaceGuard(state, screen, mode == Mode.FURNACE_LOGISTICS||itemRoutes,itemRoutes,mixed,explicitRoute); }
        state.stage("tree");
        Object math = state.field(screen, "math");
        if (state.bool(state.field(state.field(screen, "uiState"), "useInventorySnapshot"))) {
            throw failure("库存快照抵扣尚未适配");
        }
        if (!list(state.field(math, "initialItems"), 4096).isEmpty()) { throw failure("存在初始库存抵扣"); }
        List<?> items = list(state.field(math, "items"), 512);
        List<?> roots = list(state.field(math, "rootSlots"), 512);
        Map<?, ?> children = mapping(state.field(math, "childrenOf"), 512);
        Map<?, ?> parents = mapping(state.field(math, "parentOf"), 512);
        IdentityHashMap<Object, Integer> indices = new IdentityHashMap<Object, Integer>();
        for (int i = 0; i < items.size(); i++) {
            state.check();
            if (items.get(i) == null || indices.put(items.get(i), i) != null) { throw failure("重复或空节点"); }
        }
        Map<String, List<Object>> inputs = index(state, math, "recipeIngredients");
        Map<String, List<Object>> outputs = index(state, math, "recipeResults");
        Set<String> used = new HashSet<String>();
        Set<String> repeatableRecipes = new HashSet<>();
        Map<String,Long> workbenchSurplus = new HashMap<>();
        RecipeTreeSnapshot.InputRuns machineRuns=new RecipeTreeSnapshot.InputRuns();
        Map<String,Long> ordinaryCredits=new LinkedHashMap<>(),ordinaryOutputs=new LinkedHashMap<>();
        Set<Object> coveredChildren = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Object> linkedMachineSubstitutions = Collections.newSetFromMap(new IdentityHashMap<>());
        List<ExecutionPlan.Node> nodes = new ArrayList<ExecutionPlan.Node>();
        Map<Integer,String> stockOnlyNodes = new LinkedHashMap<>();
        Map<Integer,Long> stockOnlyTargets = new LinkedHashMap<>();
        Map<Integer,Integer> aliases=new LinkedHashMap<>();
        Set<Integer> omittedNodes = new HashSet<>();
        Set<String> omittedRecipeKeys = new HashSet<>();
        IdentityHashMap<Object, Boolean> rootSet = new IdentityHashMap<Object, Boolean>();
        List<Integer> rootIds = new ArrayList<Integer>();
        for (Object root : roots) {
            state.check();
            if (!indices.containsKey(root) || rootSet.put(root, true) != null || parents.get(root) != null) {
                throw failure("根节点连接异常");
            }
            rootIds.add(indices.get(root));
        }
        if (mode == Mode.FURNACE_LOGISTICS||itemRoutes) { verifyCompleteLinks(state, items, indices, rootSet, children, parents); }
        int links = 0;
        for (Object item : items) {
            state.check();
            noteNode(indices.get(item),"CHECKING");
            Object ingr = state.field(item, "ingrItem");
            Object preferred = state.field(item, "prefItem");
            if(omittedNodes.contains(indices.get(item))){
                Object discardedRecipe=preferred==null?null:state.field(preferred,"recipeId");
                if(discardedRecipe!=null){omittedRecipeKeys.add(state.recipe(discardedRecipe));}
                noteNode(indices.get(item),"STOCK_ONLY_SUBTREE");
                continue;
            }
            boolean benchIngredient=mixed&&isWorkbenchBookmark(state,ingr);
            boolean benchOutput=mixed&&preferred!=null&&isWorkbenchBookmark(state,preferred);
            FluidDisplay leafFluid=fluids?state.bookmarkDisplay(ingr,false):null;
            if(leafFluid!=null&&(benchIngredient||benchOutput)){throw failure("工作台材料及产物必须按物品计件");}
            long chance=explicitRoute&&preferred!=null&&leafFluid==null&&!benchOutput?state.number(state.field(preferred,"chance")):10000;
            boolean chanced=chance!=10000;
            if(chanced&&chance<=0){throw failure("概率产出书签概率无效");}
            long ingredientChance=chanced&&rootSet.containsKey(item)?chance:10000;
            String ingredientIdentity = leafFluid==null?state.bookmark(math,ingr,benchIngredient||benchOutput,ingredientChance)
                    :state.fluidBookmark(math,ingr).identity;
            long requested = state.number(state.field(item, "requestedAmount"));
            boolean reusable=benchIngredient&&state.toolBookmark(ingr,ingredientIdentity);
            long produced=state.number(state.field(item,"producedAmount"));
            long container=state.number(state.field(item,"containerAmount"));
            if(leafFluid==null){
                requested=state.itemCount(ingr,requested,benchIngredient||benchOutput);
                produced=state.itemCount(ingr,produced,benchIngredient||benchOutput);
                container=state.itemCount(ingr,container,benchIngredient||benchOutput);
            }
            // 根必须由同一份零倍率产物书签证明。下层零需求只能由父配方逐槽核对后传入。
            boolean covered=coveredChildren.contains(item)||explicitRoute&&requested==0&&rootSet.containsKey(item)
                    &&preferred==ingr&&state.number(state.field(ingr,"multiplier"))==0
                    &&state.number(state.call(ingr,"getAmount"))==0;
            boolean ordinaryCredit=explicitRoute&&benchIngredient&&!reusable&&container>0
                    &&preferred==null&&!rootSet.containsKey(item)&&requested>=container&&requested-container==produced;
            if (requested < 0 || (requested==0)!=covered || produced<0 || container<0
                    || !reusable&&!ordinaryCredit&&(requested!=produced||container!=0)
                    || reusable&&!covered&&produced==0&&container==0
                    || covered&&(produced!=0||container!=0||state.number(state.field(item,"multiplier"))!=0)
                    || state.number(state.field(item, "ingeritRequestedAmount")) != 0
                    || !fluids&&state.bool(state.field(item, "isFluidDisplay"))
                    || !reusable&&!benchOutput&&state.bool(state.field(item, "isContainerItem"))) {
                throw failure("余量、容器、流体、继承需求或零量节点尚未适配");
            }
            if(ordinaryCredit){ordinaryCredits.merge(ingredientIdentity,container,Math::addExact);}
            if(leafFluid!=null&&!state.bool(state.field(item,"isFluidDisplay"))){
                throw failure("流体节点标记与正规显示协议不符");
            }
            if(fluids&&leafFluid==null&&state.bool(state.field(item,"isFluidDisplay"))){throw failure("流体叶子标记与正规显示协议不符");}
            if (!rootSet.containsKey(item) && !indices.containsKey(parents.get(item))) {
                throw failure("非根节点父连接缺失");
            }
            List<?> childItems = children.get(item) == null ? Collections.emptyList() : list(children.get(item), 512);
            links += childItems.size();
            if (links > 8192) { throw failure("树连接超限"); }
            List<Integer> dependencies = new ArrayList<Integer>();
            for (Object child : childItems) {
                state.check();
                if (!indices.containsKey(child) || parents.get(child) != item) { throw failure("子节点连接异常"); }
                Object pref = state.field(child, "prefItem");
                if (pref != null && state.field(pref, "recipeId") != null) { dependencies.add(indices.get(child)); }
            }
            if (preferred == null || state.field(preferred, "recipeId") == null) {
                if (rootSet.containsKey(item) || !childItems.isEmpty()) { throw failure("目标缺少配方或叶子仍有子树"); }
                noteNode(indices.get(item),"CHECKED_LEAF");
                continue;
            }
            Object recipe = state.field(preferred, "recipeId");
            String key = state.recipe(recipe);
            boolean firstUse = used.add(key);
            String handler = state.text(state.call(recipe, "getHandlerName"));
            if (!firstUse && !repeatableRecipes.contains(key)) {
                throw duplicateRecipeFailure(indices.get(item), handler, key, requested, "first-node-not-repeatable");
            }
            boolean workbench=mixed&&isWorkbenchHandler(handler);
            String identity = leafFluid==null?state.bookmark(math,preferred,workbench,chance):state.fluidBookmark(math,preferred).identity;
            if (!identity.equals(ingredientIdentity)) {
                Object parent = parents.get(item);
                // 只有消费方可以证明替代品确实适合原配方；根目标始终保持原身份。
                if (!mixed || parent == null || !linkedMachineSubstitutions.contains(item)
                        && !isWorkbenchBookmark(state, state.field(parent, "prefItem"))) {
                    throw substitutionFailure(indices.get(item), indices.get(parent), handler, ingredientIdentity, identity,
                            requested, produced, "missing-verified-consumer-slot");
                }
            }
            if (!itemRoutes&&(mode != Mode.WORKBENCH ? !handler.equals("codechicken.nei.recipe.FurnaceRecipeHandler")
                    : !handler.equals("codechicken.nei.recipe.ShapedRecipeHandler")
                    && !handler.equals("codechicken.nei.recipe.ShapelessRecipeHandler"))) {
                throw failure(mode != Mode.WORKBENCH ? "仅支持精确熔炉处理器的完整原生树数量"
                        : "仅支持普通有序或无序合成书签数量预览");
            }
            List<Object> recipeInputs = inputs.get(key);
            List<Object> recipeOutputs = outputs.get(key);
            boolean fluidWithoutInputs=fluids&&leafFluid!=null&&childItems.isEmpty()&&(recipeInputs==null||recipeInputs.isEmpty());
            if(fluidWithoutInputs){
                // 无投入产物仍须下方原配方键、实际物化向量和流体来源证明三方均为空。
                recipeInputs=Collections.emptyList();inputs.put(key,recipeInputs);
            }
            if (!fluidWithoutInputs&&(recipeInputs == null || recipeInputs.isEmpty()||childItems.isEmpty())
                    || recipeOutputs == null || recipeOutputs.isEmpty()
                    || recipeOutputs.size() != 1 && (!explicitRoute || !itemRoutes || workbench)) {
                throw failure("配方未完整物化或有多产物");
            }
            if (mode != Mode.WORKBENCH&&!itemRoutes && (recipeInputs.size() != 1 || childItems.size() != 1
                    || mode == Mode.FURNACE_PREVIEW && (!dependencies.isEmpty() || !rootSet.containsKey(item)))) {
                throw failure("熔炼每节点须完整单输入；旧预览只接受唯一根与原料叶子");
            }
            Map<String, Long> perRun = new LinkedHashMap<String, Long>();
            Set<String> tools=new HashSet<String>();
            Set<String> fixedReturnInputs=new HashSet<>();
            Map<String,Long> returns=new LinkedHashMap<>();
            Set<String> circuitConditions = new HashSet<String>();
            Map<String,Long> catalysts=new LinkedHashMap<>();
            Map<String,Long> fluidPerRun=new LinkedHashMap<String,Long>();
            Map<Object,String> inputReplacements = workbench||explicitRoute
                    ? linkedInputReplacements(state, math, recipeInputs, childItems, indices, indices.get(item),workbench,fluids,
                            linkedMachineSubstitutions)
                    : Collections.emptyMap();
            Object duplicate=logistics&&!workbench?candidateBranch(state,math,recipe,recipeInputs,childItems,children,indices,aliases):null;
            if(duplicate!=null){
                // 只对本次计划去重。两支仍按原始顺序核验，含 NEI 余产抵扣和零需求。
                Object extra=state.field(duplicate,"ingrItem");
                recipeInputs=new ArrayList<>(recipeInputs);
                recipeInputs.removeIf(row->row==extra);
                dependencies.remove(indices.get(duplicate));
            }
            Map<String,Long> originalItems=!workbench&&!inputReplacements.isEmpty()?new LinkedHashMap<>():null;
            Map<String,String> linkedItems=new HashMap<>();
            for (Object input : recipeInputs) {
                if (itemRoutes && !workbench && handler.startsWith("gt.recipe.") && state.number(state.field(input,"factor")) == 0) {
                    Object stack = state.access.itemStack(input);
                    String condition = state.rawIdentity(stack);
                    // 零消耗条件不创建材料子节点；须与同一 RecipeId 和物化槽核对。
                    if (state.rawCount(stack) != 0
                            || state.number(state.field(input,"chance")) != 10000
                            || state.number(state.field(input,"fluidCellAmount")) != 1
                            || !state.bool(state.call(input,"emptyFactor"))
                            || state.bool(state.call(math,"isForeignBoxBoundary",input))) {
                        throw failure("零消耗 GT 原料的书签数量或类型无效");
                    }
                    if (isVirtualCircuitIdentity(condition)){
                        addCircuitCondition(circuitConditions,condition);
                    }else{
                        if(!explicitRoute||state.display(stack,true)!=null||isCircuitItem(condition)){
                            throw failure("零消耗 GT 实体催化剂仅支持明确配置的串行路线");
                        }
                        addCatalyst(catalysts,condition);
                    }
                    continue;
                }
                FluidDisplay display=fluids?state.bookmarkDisplay(input,false):null;
                if(workbench&&display!=null){throw failure("工作台材料不能按流体mB摆格");}
                if(display!=null){display=state.fluidBookmark(math,input);addQuantity(fluidPerRun,display.identity,state.fluidPerRun(input));continue;}
                String originalIdentity=state.bookmark(math,input,workbench);
                String inputIdentity=inputReplacements.getOrDefault(input,originalIdentity);
                long amount = state.perRun(input,workbench);
                if(originalItems!=null){
                    addQuantity(originalItems,originalIdentity,amount);
                    if(!inputIdentity.equals(originalIdentity)){linkedItems.put(originalIdentity,inputIdentity);}
                }
                if(workbench&&state.hasContainer(input)){
                    if(WorkbenchTransaction.toolCandidateKey(inputIdentity)!=null){tools.add(inputIdentity);}
                    else{
                        if(inputReplacements.containsKey(input)){throw failure("普通容器返还投入必须沿用已核实的原始物品");}
                        String returned=state.access.fixedWorkbenchReturn(input);
                        if(returned==null||returned.equals(inputIdentity)){throw failure("普通容器缺少确定的异种单件返还");}
                        fixedReturnInputs.add(inputIdentity);
                        returns.merge(returned,amount,Math::addExact);
                    }
                }
                if (mode != Mode.WORKBENCH&&!itemRoutes && amount != 1) { throw failure("熔炼每份原料必须为一件"); }
                try { perRun.put(inputIdentity, Math.addExact(perRun.containsKey(inputIdentity) ? perRun.get(inputIdentity) : 0, amount)); }
                catch (ArithmeticException error) { throw failure("配方投入数量溢出"); }
            }
            if(!Collections.disjoint(catalysts.keySet(),perRun.keySet())){
                throw failure("同一物品同时是消耗原料和实体催化剂，无法安全复用");
            }
            long outputPerRun=0;
            long chanceWeight=0;
            boolean inspectHiddenOutputs=explicitRoute&&!workbench&&recipeOutputs.size()>1;
            if(chanced&&!logistics&&recipeOutputs.size()!=1){throw failure("概率书签必须合并为同一物品产物");}
            for(Object output:recipeOutputs){
                FluidDisplay shown=fluids||inspectHiddenOutputs?state.bookmarkDisplay(output,inspectHiddenOutputs):null;
                if((shown==null)!=(leafFluid==null)){continue;}
                long rowChance=logistics&&!workbench&&shown==null?state.number(state.field(output,"chance")):chance;
                String outputIdentity=shown==null?state.bookmark(math,output,workbench,rowChance):state.fluidBookmark(math,output).identity;
                if(identity.equals(outputIdentity)){
                    if(chance!=rowChance){throw failure("同一产物书签的概率不一致");}
                    if(chanced){
                        if(chanceWeight!=0){throw failure("同一概率产物的书签重复");}
                        chanceWeight=chancedBookmarkWeight(state,preferred,output,chance);
                    }
                    else{outputPerRun=Math.addExact(outputPerRun,shown==null?state.perRun(output,workbench):state.fluidPerRun(output));}
                }
            }
            if(chanced?chanceWeight<1:outputPerRun<1){throw failure("物化产物身份与树不符");}
            ExecutionPlan.OutputKind outputKind=leafFluid==null?ExecutionPlan.OutputKind.ITEM_COUNT:ExecutionPlan.OutputKind.FLUID_MB;
            MachineRecipeResult machine=null;
            if(itemRoutes&&!workbench){
                try{
                    machine=verifyMachineRecipe(state,recipe,identity,outputPerRun,
                    perRun,fluidPerRun,recipeInputs,outputKind,circuitConditions,catalysts,machineOutputs,indices.get(item),chanceWeight,
                    recipeOutputs.size()==1,originalItems,linkedItems);
                }catch(ReflectiveOperationException rejected){
                    // 书签身份、目标与每份量已经读出。槽解析失败只可抵扣该物品现货，不能生产。
                    if(!logistics||duplicate!=null){throw rejected;}
                    state.check();
                    // 概率槽不可读时只留书签原有的份数作结构投影。输出向量为空，禁用生产。
                    if(chanced){outputPerRun=state.number(state.field(preferred,"factor"));}
                    String reason=rejected.getMessage();
                    if(reason==null||reason.trim().isEmpty()){reason="无法读取 NEI 原生槽 "+rejected.getClass().getSimpleName();}
                    reason=reason.replace('\n',' ').replace('\r',' ');
                    unavailable.put(indices.get(item),reason.substring(0,Math.min(512,reason.length())));
                    machine=new MachineRecipeResult(recipeOutputs.size()>1,null,Collections.emptyMap(),Collections.emptyMap(),
                            Collections.singletonList(identity),Collections.emptyMap(),Collections.emptyMap());
                }
            }
            if(circuitDefaults!=null&&machine!=null&&!circuitConditions.isEmpty()){
                java.util.regex.Matcher circuit=VIRTUAL_CIRCUIT.matcher(circuitConditions.iterator().next());
                if(circuit.matches()){circuitDefaults.put(indices.get(item),Integer.valueOf(circuit.group(1)));}
            }
            long runs=chanced?chancedTreeRuns(requested,chanceWeight):ceilingDivide(requested,outputPerRun);
            if ((!chanced&&(leafFluid==null?state.perRun(preferred,workbench):state.fluidPerRun(preferred))!=outputPerRun)
                    ||state.number(state.field(item,"multiplier"))!=runs) {
                throw failure("树配方份数或首选产量与物化配方不符");
            }
            // 普通工作台的分支可共享已选同配方的余产。旧自动模式仍要求每处独占完整产量。
            boolean repeatableWorkbench=workbench&&!rootSet.containsKey(item)&&returns.isEmpty()
                    &&(explicitRoute||tools.isEmpty()&&requested%outputPerRun==0);
            boolean repeatableMachine=explicitRoute&&!workbench&&!rootSet.containsKey(item)&&!chanced
                    &&machine!=null&&machine.chance==null;
            MachineOutputs mixedOutputs=machineOutputs==null?null:machineOutputs.get(indices.get(item));
            boolean sharedChance=logistics&&mixedOutputs!=null&&!mixedOutputs.optionalItems.isEmpty();
            repeatableMachine|=sharedChance;
            boolean repeatable=repeatableWorkbench||repeatableMachine;
            if (firstUse && repeatable) {
                repeatableRecipes.add(key);
            } else if (!firstUse && !repeatable) {
                throw duplicateRecipeFailure(indices.get(item), handler, key, requested, "repeated-node-not-repeatable yield="+outputPerRun);
            }
            long inputRuns=runs;
            boolean shareMachineOutput=repeatableMachine&&recipeOutputs.stream().anyMatch(output->output==preferred);
            if(explicitRoute&&repeatableWorkbench){
                inputRuns=additionalTreeRuns(workbenchSurplus,key,requested,outputPerRun);
            }else if(shareMachineOutput){
                // NEI 的单节点 multiplier 仍按该处需求显示，子节点只承担新增批次。
                inputRuns=machineRuns.additionalWeighted(key,identity,requested,
                        chanced?chanceWeight:Math.multiplyExact(outputPerRun,10000),10000);
            }
            Map<String, Long> expectedInputs = new LinkedHashMap<String, Long>();
            Map<String, Long> treeInputs = new LinkedHashMap<String, Long>();
            Map<String,Long> expectedFluids=new LinkedHashMap<String,Long>(),treeFluids=new LinkedHashMap<String,Long>();
            try {
                for (Map.Entry<String, Long> input : perRun.entrySet()) {
                    expectedInputs.put(input.getKey(), Math.multiplyExact(input.getValue(), inputRuns));
                }
                for(Map.Entry<String,Long> input:fluidPerRun.entrySet()){expectedFluids.put(input.getKey(),Math.multiplyExact(input.getValue(),inputRuns));}
                Set<Object> zeroInputs=Collections.newSetFromMap(new IdentityHashMap<>());
                for (Object child : childItems) {
                    Object childIngredient = state.field(child, "ingrItem");
                    if (!key.equals(state.recipe(state.field(childIngredient, "recipeId")))) {
                        throw failure("直接子节点的消费配方与父配方不符");
                    }
                    FluidDisplay childFluid=fluids?state.bookmarkDisplay(childIngredient,false):null;
                    String childIdentity = childFluid==null?state.bookmark(math,childIngredient,workbench):state.fluidBookmark(math,childIngredient).identity;
                    childIdentity = inputReplacements.getOrDefault(childIngredient, childIdentity);
                    long childRequested = state.number(state.field(child, "requestedAmount"));
                    if(childFluid==null){childRequested=state.itemCount(childIngredient,childRequested,workbench);}
                    if (childRequested<=0) {
                        // NEI 在整份需求均由前序余量满足时仍展示原料子树，各格请求为零。
                        if(childRequested!=0||inputRuns!=0||!explicitRoute
                                ||!covered&&(firstUse||!(repeatableWorkbench||shareMachineOutput))
                                ||!zeroInputs.add(childIngredient)){throw failure("子节点请求量无效");}
                        coveredChildren.add(child);
                    }
                    if(child==duplicate){zeroInputs.remove(childIngredient);continue;}
                    if(childFluid!=null){treeFluids.put(childIdentity,Math.addExact(treeFluids.containsKey(childIdentity)?treeFluids.get(childIdentity):0L,childRequested));continue;}
                    treeInputs.put(childIdentity, Math.addExact(treeInputs.containsKey(childIdentity)
                            ? treeInputs.get(childIdentity) : 0L, childRequested));
                }
                if(inputRuns==0){
                    for(Object input:recipeInputs){
                        if(!state.bool(state.call(input,"emptyFactor"))&&!zeroInputs.remove(input)){
                            throw failure("零需求子树与同一已选配方的投入书签不符");
                        }
                    }
                    if(!zeroInputs.isEmpty()){throw failure("零需求子树含有不属于该配方的投入书签");}
                }
            } catch (ArithmeticException error) { throw failure("树输入向量数量溢出"); }
            // NEI 会按耐久折算树上展示的工具件数，摆格仍沿用物化配方的每份件数。
            for (String tool : tools) {
                long toolRequested=treeInputs.getOrDefault(tool,0L);
                long required=expectedInputs.get(tool);
                if (toolRequested>required || required>0&&toolRequested==0) { throw failure("树上的工具数量与物化配方需求不符"); }
                treeInputs.put(tool,expectedInputs.get(tool));
            }
            if(!expectedInputs.equals(treeInputs)||!expectedFluids.equals(treeFluids)){
                throw TreeCaptureDiagnostics.rejection("NEI配方数量预览未适配：树子节点物品/流体mB需求向量与配方完整批量不符",
                        "stage=input-amount node="+indices.get(item)+" handler="+handler+" requested="+requested
                        +" displayedRuns="+runs+" inputRuns="+inputRuns
                        +" item="+firstAmountDifference(expectedInputs,treeInputs)
                        +" fluidMb="+firstAmountDifference(expectedFluids,treeFluids));
            }
            for(Map.Entry<String,Long> returned:returns.entrySet()){
                ordinaryOutputs.merge(returned.getKey(),Math.multiplyExact(returned.getValue(),inputRuns),Math::addExact);
            }
            // verifiedGross 只确认本子集的书签件数及未抵扣基准，不表示真实加工已验证。
            YieldBounds source=machine==null?null:machine.chance;
            boolean multipleOutputs=machine!=null&&machine.multipleOutputs;
            if(source!=null&&source.minimum==0){
                if(!identity.equals(ingredientIdentity)){throw failure("仅供应现货的概率产物不能换用其它物品身份");}
                if(stockOnlyNodes.isEmpty()){verifyStockProjectionReachability(roots,items.size(),children);}
                int id=indices.get(item);
                stockOnlyNodes.put(id,identity);
                if(rootSet.containsKey(item)){stockOnlyTargets.put(id,requested);}
                omitStockOnlyDescendants(item,indices,children,omittedNodes);
                noteNode(id,"CHECKED_STOCK_ONLY");
                continue;
            }
            long maximum=source==null?outputPerRun:source.maximum;
            if(source!=null){outputPerRun=source.minimum;}
            Map<String,Long> outputItemsPerRun=Collections.emptyMap();
            Map<String,Long> outputFluidsMbPerRun=Collections.emptyMap();
            Map<String,Long> optionalItemsPerRun=Collections.emptyMap();
            if(machineOutputs!=null){
                MachineOutputs captured=machineOutputs.get(indices.get(item));
                if(captured!=null){
                    outputItemsPerRun=captured.items;
                    outputFluidsMbPerRun=captured.fluids;
                    optionalItemsPerRun=captured.optionalItems;
                }
            }
            if(!multipleOutputs&&!(chanced&&unavailable.containsKey(indices.get(item)))){
                if(outputKind==ExecutionPlan.OutputKind.ITEM_COUNT){
                    outputItemsPerRun=Collections.singletonMap(identity,outputPerRun);
                }else{
                    outputFluidsMbPerRun=Collections.singletonMap(identity,outputPerRun);
                }
            }
            ExecutionPlan.Node node=new ExecutionPlan.Node(indices.get(item), key, identity, requested, outputPerRun,
                    perRun, returns,fluidPerRun, dependencies, true,outputKind,multipleOutputs,catalysts,maximum,source!=null,
                    machine==null?Collections.emptyMap():machine.verifiedItemAlternatives,
                    machine==null?Collections.emptyMap():machine.verifiedAlternativeAmounts,
                    machine==null?Collections.singletonList(identity):machine.verifiedOutputAlternatives,
                    machine==null?Collections.emptyMap():machine.verifiedCatalystAlternatives,
                    machine==null?Collections.emptyMap():machine.verifiedFluidAlternatives,
                    machine==null?Collections.emptyMap():machine.verifiedFluidAlternativeAmounts,
                    outputItemsPerRun,outputFluidsMbPerRun,optionalItemsPerRun);
            if(duplicate!=null){
                String original=state.rawIdentity(state.access.itemStack(state.field(duplicate,"ingrItem")));
                if(!RecipeTreeSnapshot.equalItemCandidate(node,inputReplacements.get(state.field(duplicate,"ingrItem")),original)){
                    throw failure("重复书签未获同一原生槽等量候选证明");
                }
            }
            nodes.add(node);
            if(mixed){
                if(workbench){workbenches.add(workbenchSelection(state,recipe,handler,node,recipeInputs,tools,fixedReturnInputs,inputReplacements));}
                else if(!unavailable.containsKey(node.id)){machines.add(node.id);}
            }else if(machines!=null){machines.add(node.id);}
            noteNode(node.id,unavailable.containsKey(node.id)?"STOCK_REQUIRED":"CHECKED_RECIPE");
        }
        state.check();
        for(Map.Entry<String,Long> credit:ordinaryCredits.entrySet()){
            // 仍保留每份完整投入。树用前序返还抵扣时必须存在同身份的已核实返还来源。
            if(credit.getValue()>ordinaryOutputs.getOrDefault(credit.getKey(),0L)){
                throw failure("NEI 容器抵扣缺少同树确定返还来源："+TreeCaptureDiagnostics.identity(credit.getKey()));
            }
        }
        used.addAll(omittedRecipeKeys);
        if ((mode == Mode.FURNACE_LOGISTICS||itemRoutes) && (!used.equals(inputs.keySet()) || !used.equals(outputs.keySet()))) {
            throw failure("完整炉树不能遗留未归属或额外物化配方");
        }
        try {
            if(!aliases.isEmpty()){
                for(Integer alias:aliases.keySet()){
                    if(unavailable.containsKey(alias)||stockOnlyNodes.containsKey(alias)||omittedNodes.contains(alias)){
                        throw failure("重复候选分支未能完整核对");
                    }
                    machines.remove(alias);machineOutputs.remove(alias);circuitDefaults.remove(alias);
                }
                nodes.removeIf(node->aliases.containsKey(node.id));
            }
            if(!stockOnlyNodes.isEmpty()){
                nodes=projectStockOnlyNodes(nodes,stockOnlyNodes,omittedNodes);
                unavailable.keySet().removeIf(omittedNodes::contains);
            }
            ExecutionPlan result = ExecutionPlan.compile(snapshotId, nodes, rootIds,stockOnlyNodes,stockOnlyTargets)
                    .withUnavailableRecipes(unavailable);
            if(!unavailable.isEmpty()){
                StringBuilder summary=new StringBuilder();
                for(Map.Entry<Integer,String> entry:unavailable.entrySet()){
                    if(summary.length()>=2048){summary.append("…");break;}
                    summary.append(" node=").append(entry.getKey()).append(" reason=").append(entry.getValue());
                }
                org.apache.logging.log4j.LogManager.getLogger("BetterAutoSteve").info(
                        "event=nei_logistics_stock_required count={}{}",unavailable.size(),summary);
            }
            if(mixed){
                Map<Integer,WorkbenchSelection> ordered=new LinkedHashMap<Integer,WorkbenchSelection>();
                for(WorkbenchSelection selected:workbenches){ordered.put(selected.nodeId,selected);}
                workbenches.clear();for(ExecutionPlan.Step step:result.steps){if(ordered.containsKey(step.node.id)){workbenches.add(ordered.get(step.node.id));}}
            }
            if (mode == Mode.FURNACE_PREVIEW) {
                if (result.steps.size() != 1 || result.roots.size() != 1 || items.size() != 2) {
                    throw failure("熔炼预览仅接受一个加工根和一个原料叶子");
                }
            }
            if (mode != Mode.WORKBENCH) { state.stage("final-fields");state.verifyFields(); }
            state.check();
            state.completed();
            lastCapturedState=state;
            return result;
        }
        catch (IllegalArgumentException error) { throw new ReflectiveOperationException("预览计划拒绝：" + error.getMessage(), error); }
    }

    private void noteNode(int id,String status){if(nodeCheck!=null){nodeCheck.accept(id,status);}}

    private static <K> long additionalTreeRuns(Map<K,Long> surplus,K key,long requested,long outputPerRun){
        long available=surplus.getOrDefault(key,0L);
        if(requested<=available){
            surplus.put(key,available-requested);
            return 0;
        }
        long shortfall=requested-available;
        long remainder=shortfall%outputPerRun;
        surplus.put(key,remainder==0?0:outputPerRun-remainder);
        return shortfall/outputPerRun+(remainder==0?0:1);
    }

    private static String firstAmountDifference(Map<String,Long> expected,Map<String,Long> actual){
        for(Map.Entry<String,Long> input:expected.entrySet()){
            Long observed=actual.get(input.getKey());
            if(!input.getValue().equals(observed)){
                return TreeCaptureDiagnostics.identity(input.getKey())+"[expected="+input.getValue()+",observed="+observed+"]";
            }
        }
        for(Map.Entry<String,Long> input:actual.entrySet()){
            if(!expected.containsKey(input.getKey())){
                return TreeCaptureDiagnostics.identity(input.getKey())+"[unexpected="+input.getValue()+"]";
            }
        }
        return "match";
    }

    private static long ceilingDivide(long dividend,long divisor){
        return dividend/divisor+(dividend%divisor==0?0:1);
    }
    private static long chancedTreeRuns(long requested,long weighted)throws ReflectiveOperationException {
        try{return ceilingDivide(Math.multiplyExact(requested,10000),weighted);}
        catch(ArithmeticException overflow){throw failure("概率产出书签需求超过整数范围");}
    }
    private static long chancedBookmarkWeight(State state,Object preferred,Object output,long chance)throws ReflectiveOperationException {
        long factor=state.number(state.field(output,"factor"));
        if(state.number(state.field(preferred,"factor"))!=factor||state.number(state.field(output,"fluidCellAmount"))!=1
                ||state.number(state.field(preferred,"fluidCellAmount"))!=1){throw failure("同一概率产物的书签份数不符");}
        try{return Math.multiplyExact(factor,chance);}
        catch(ArithmeticException overflow){throw failure("概率产出书签份数超过整数范围");}
    }
    private static void omitStockOnlyDescendants(Object item,IdentityHashMap<Object,Integer> indices,
            Map<?,?> children,Set<Integer> omitted)throws ReflectiveOperationException {
        java.util.ArrayDeque<Object> descendants=new java.util.ArrayDeque<>();
        Object branches=children.get(item);
        if(branches!=null){descendants.addAll(list(branches,512));}
        while(!descendants.isEmpty()){
            Object child=descendants.removeFirst();
            if(!omitted.add(indices.get(child))){continue;}
            branches=children.get(child);
            if(branches!=null){descendants.addAll(list(branches,512));}
        }
    }
    private static void verifyStockProjectionReachability(List<?> roots,int expected,Map<?,?> children)
            throws ReflectiveOperationException {
        Set<Object> reached=Collections.newSetFromMap(new IdentityHashMap<>());
        java.util.ArrayDeque<Object> pending=new java.util.ArrayDeque<>(roots);
        while(!pending.isEmpty()){
            Object item=pending.removeFirst();
            if(!reached.add(item)){throw failure("仅现货投影的原树存在重复或循环连接");}
            Object branches=children.get(item);
            if(branches!=null){pending.addAll(list(branches,512));}
        }
        if(reached.size()!=expected){throw failure("仅现货投影的原树存在不可达节点");}
    }
    static List<ExecutionPlan.Node> projectStockOnlyNodes(List<ExecutionPlan.Node> nodes,Map<Integer,String> stockOnly,
            Set<Integer> omitted) {
        stockOnly.keySet().removeIf(omitted::contains);
        List<ExecutionPlan.Node> projected=new ArrayList<>();
        for(ExecutionPlan.Node node:nodes){
            if(omitted.contains(node.id)){continue;}
            List<Integer> dependencies=new ArrayList<>(node.dependencies);
            if(!dependencies.removeIf(stockOnly::containsKey)){projected.add(node);continue;}
            projected.add(new ExecutionPlan.Node(node.id,node.recipeKey,node.output,node.target,node.outputPerRun,
                    node.inputsPerRun,node.returnsPerRun,node.fluidInputsMbPerRun,dependencies,true,node.outputKind,
                    node.multipleOutputs,node.catalysts,node.maximumOutputPerRun,node.verifiedChanceOutput,node.verifiedItemAlternatives,
                    node.verifiedAlternativeAmounts,node.verifiedOutputAlternatives,node.verifiedCatalystAlternatives,
                    node.verifiedFluidAlternatives,node.verifiedFluidAlternativeAmounts,node.outputItemsPerRun,node.outputFluidsMbPerRun,
                    node.optionalItemsPerRun));
        }
        return projected;
    }

    /**
     * NEI 可同时保留换选行和原配方代表行。只识别唯一正消耗格、两行等量且共用同一生产书签的形状。
     * 此处只建立原树对应关系，最终仍须用本次物化槽认证两个身份，不由配方键授予替代资格。
     */
    private static Object candidateBranch(State state,Object math,Object recipe,List<Object> inputs,List<?> edges,
            Map<?,?> children,IdentityHashMap<Object,Integer> indices,Map<Integer,Integer> aliases)throws ReflectiveOperationException {
        if(inputs==null||edges.size()!=2||!state.text(state.field(recipe,"handlerName")).startsWith("gt.recipe.")){return null;}
        Object first=edges.get(0),second=edges.get(1);
        Object producer=state.field(first,"prefItem");
        if(producer==null||producer!=state.field(second,"prefItem")||state.field(producer,"recipeId")==null
                ||state.bool(state.field(first,"isFluidDisplay"))||state.bool(state.field(second,"isFluidDisplay"))){return null;}
        List<?> declared=list(state.field(recipe,"ingredients"),4096);
        if(inputs.size()!=declared.size()+1){return null;}
        Object positive=null;
        for(Object raw:declared){
            if(state.rawCount(raw)==0){continue;}
            if(positive!=null||state.rawCount(raw)<1||state.display(raw,true)!=null){return null;}
            positive=raw;
        }
        if(positive==null){return null;}
        String original=state.rawIdentity(positive),supplied=state.rawIdentity(state.access.itemStack(producer));
        if(original.equals(supplied)){return null;}
        Object extra=null,selected=null;
        for(Object edge:edges){
            Object input=state.field(edge,"ingrItem");
            if(inputs.stream().filter(row->row==input).count()!=1||state.perRun(input,false)!=state.rawCount(positive)){return null;}
            String id=state.bookmark(math,input,false);
            if(original.equals(id)){extra=edge;}
            if(supplied.equals(id)){selected=edge;}
        }
        if(extra==null||selected==null){return null;}
        // 单槽物化至少要显示原配方代表。若显示完整候选，则两种身份及数量都必须吻合。
        Object rawParts=state.field(selectedMachine(state,recipe),"ingredients");
        if(!(rawParts instanceof Object[])||((Object[])rawParts).length!=declared.size()){return null;}
        boolean found=false;
        for(Object part:(Object[])rawParts){
            long amount=state.number(state.field(part,"amount"));
            if(amount==0){continue;}
            Object choices=state.field(part,"items");
            if(found||amount!=state.rawCount(positive)||!(choices instanceof Object[])||((Object[])choices).length>4096){return null;}
            boolean hasOriginal=false,hasSelected=false;
            for(Object stack:(Object[])choices){
                String id=state.rawIdentity(stack);
                if((original.equals(id)||supplied.equals(id))&&state.rawCount(stack)!=amount){return null;}
                hasOriginal|=original.equals(id);hasSelected|=supplied.equals(id);
            }
            if(!hasOriginal||!hasSelected&&((Object[])choices).length!=1){return null;}
            found=true;
        }
        if(!found){return null;}
        for(Object input:inputs){
            if(input!=state.field(extra,"ingrItem")&&input!=state.field(selected,"ingrItem")
                    &&state.number(state.field(input,"factor"))!=0){return null;}
        }
        List<Object> copies=new ArrayList<>(),sources=new ArrayList<>();
        copies.add(extra);sources.add(selected);
        Map<Integer,Integer> pairs=new LinkedHashMap<>();
        for(int i=0;i<copies.size();i++){
            Object copy=copies.get(i),source=sources.get(i);
            Object preferred=state.field(copy,"prefItem");
            if(preferred!=state.field(source,"prefItem")||i>0&&state.field(copy,"ingrItem")!=state.field(source,"ingrItem")
                    ||state.bool(state.field(copy,"isFluidDisplay"))!=state.bool(state.field(source,"isFluidDisplay"))
                    ||pairs.put(indices.get(copy),indices.get(source))!=null){return null;}
            // 末端原料的请求量可能因前一支的余产不同。两处都须按各自原始批次逐项核对。
            if(preferred!=null&&(state.number(state.field(copy,"requestedAmount"))!=state.number(state.field(source,"requestedAmount"))
                    ||state.number(state.field(preferred,"chance"))!=10000||isWorkbenchBookmark(state,preferred))){return null;}
            List<?> left=children.get(copy)==null?Collections.emptyList():list(children.get(copy),512);
            List<?> right=children.get(source)==null?Collections.emptyList():list(children.get(source),512);
            if(left.size()!=right.size()||copies.size()+left.size()>indices.size()){return null;}
            copies.addAll(left);sources.addAll(right);
        }
        if(!Collections.disjoint(aliases.keySet(),pairs.keySet())||!Collections.disjoint(aliases.keySet(),pairs.values())){
            throw failure("重复候选分支嵌套，无法唯一核对");
        }
        aliases.putAll(pairs);
        return extra;
    }

    /** 同一树边的消费书签须与物化输入同对象，双方变体须在该书签中按一件等量记录。 */
    private static Map<Object,String> linkedInputReplacements(State state,Object math,List<Object> recipeInputs,
            List<?> children,IdentityHashMap<Object,Integer> indices,int parentId,boolean workbench,boolean fluids,
            Set<Object> linkedMachineSubstitutions)throws ReflectiveOperationException {
        Map<Object,String> replacements = new IdentityHashMap<>();
        Set<Object> matchedInputs = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object child : children) {
            Object ingredient = state.field(child, "ingrItem");
            Object producer = state.field(child, "prefItem");
            boolean unique = matchedInputs.add(ingredient);
            if (!unique && replacements.containsKey(ingredient)) {
                throw failure("替代物品不能分配给重复的原材料树边");
            }
            if (producer == null || state.field(producer, "recipeId") == null) { continue; }
            if(!workbench&&fluids&&state.bool(state.field(child,"isFluidDisplay"))){continue;}
            Object requiredStack = state.access.itemStack(ingredient);
            Object suppliedStack = state.access.itemStack(producer);
            String required = state.rawIdentity(requiredStack), supplied = state.rawIdentity(suppliedStack);
            if (required.equals(supplied)) { continue; }
            String producerHandler = state.text(state.field(state.field(producer,"recipeId"),"handlerName"));
            boolean sourceInput = false;
            for (Object recipeInput : recipeInputs) {
                if (recipeInput == ingredient) { sourceInput = true; break; }
            }
            if (!unique || !sourceInput || state.stacks.get(requiredStack).itemTag != null
                    || state.stacks.get(suppliedStack).itemTag != null || state.access.rawHasContainer(ingredient)
                    || state.access.rawHasContainer(producer) || state.access.fluid(ingredient) || state.access.fluid(producer)
                    || workbench&&!sameUnitCandidates(state,ingredient,required,supplied)) {
                throw substitutionFailure(indices.get(child),parentId,producerHandler,required,supplied,
                        state.number(state.field(child,"requestedAmount")),state.number(state.field(child,"producedAmount")),
                        "missing-exact-consumer-candidate-or-equal-unit");
            }
            state.bookmark(math,ingredient,workbench);
            replacements.put(ingredient, supplied);
            if(!workbench){linkedMachineSubstitutions.add(child);}
        }
        return replacements;
    }

    private static boolean sameUnitCandidates(State state,Object ingredient,String required,String supplied)throws ReflectiveOperationException {
        boolean requiredFound = false, suppliedFound = false;
        for (Object candidate : mapping(state.field(ingredient, "permutations"), 4096).values()) {
            String identity = state.rawIdentity(candidate);
            if (required.equals(identity)) {
                if (state.rawCount(candidate) != 1) { return false; }
                requiredFound = true;
            }
            if (supplied.equals(identity)) {
                if (state.rawCount(candidate) != 1) { return false; }
                suppliedFound = true;
            }
        }
        return requiredFound && suppliedFound;
    }

    private static ReflectiveOperationException substitutionFailure(Integer node,Integer parent,String handler,String required,
            String supplied,long requested,long produced,String reason) {
        return TreeCaptureDiagnostics.rejection("NEI配方数量预览未适配：替代物品身份尚未适配",
                "stage=substitution node="+node+" parent="+parent+" handler="+handler
                        +" required="+TreeCaptureDiagnostics.identity(required)+" supplied="+TreeCaptureDiagnostics.identity(supplied)
                        +" requested="+requested+" produced="+produced+" reason="+reason);
    }

    private static ReflectiveOperationException duplicateRecipeFailure(Integer node,String handler,String key,long requested,String reason) {
        return TreeCaptureDiagnostics.rejection("NEI配方数量预览未适配：重复配方涉及余量复用，尚未适配",
                "stage=duplicate-recipe node="+node+" handler="+handler+" recipe="+TreeCaptureDiagnostics.fingerprint(key)
                        +" requested="+requested+" reason="+reason);
    }

    private static boolean isWorkbenchHandler(String handler) {
        return "codechicken.nei.recipe.ShapedRecipeHandler".equals(handler)
                || "codechicken.nei.recipe.ShapelessRecipeHandler".equals(handler);
    }
    private static boolean isWorkbenchBookmark(State state,Object bookmark)throws ReflectiveOperationException {
        if (bookmark==null) { return false; }
        Object recipe=state.field(bookmark,"recipeId");
        return recipe!=null&&isWorkbenchHandler(state.text(state.field(recipe,"handlerName")));
    }

    /** 先冻结会被物品查询读到的树字段，末尾只读字段核对，不再调用物品查询钩子。 */
    private static void prepareFurnaceGuard(State state, Object screen, boolean logistics,boolean machine,boolean mixed,boolean explicitRoute) throws ReflectiveOperationException {
        Object math = state.field(screen, "math");
        Object ui = state.field(screen, "uiState"); state.field(ui, "useInventorySnapshot");
        List<?> items = list(state.field(math, "items"), logistics ? 512 : 2);
        List<?> roots = list(state.field(math, "rootSlots"), logistics ? 512 : 1);
        if (items.size() < (state.fluidInputs&&logistics?1:2) || roots.isEmpty() || !logistics && (items.size() != 2 || roots.size() != 1)) {
            throw failure("熔炼预览仅接受一个加工根和一个原料叶子");
        }
        state.field(math, "initialItems"); state.field(math, "childrenOf"); state.field(math, "parentOf");
        IdentityHashMap<Object, Boolean> bookmarks = new IdentityHashMap<Object, Boolean>();
        for (Object node : items) {
            for (String name : new String[] {"requestedAmount", "producedAmount", "containerAmount", "ingeritRequestedAmount",
                    "isFluidDisplay", "isContainerItem", "multiplier"}) { state.field(node, name); }
            bookmarks.put(state.field(node, "ingrItem"), false);
            Object preferred = state.field(node, "prefItem"); if (preferred != null) { bookmarks.put(preferred, false); }
        }
        for (String name : new String[] {"recipeIngredients", "recipeResults"}) {
            List<?> materialized = list(state.field(math, name), machine?4096:logistics ? 512 : 1);
            if (materialized.isEmpty()&&!(state.fluidInputs&&machine&&"recipeIngredients".equals(name))
                    || !logistics && materialized.size() != 1) { throw failure("熔炼物化输入和结果不完整，不筛除额外条目"); }
            boolean inspectOutput=mixed&&explicitRoute&&"recipeResults".equals(name);
            for (Object bookmark : materialized) {
                Object recipe=inspectOutput?state.field(bookmark,"recipeId"):null;
                bookmarks.put(bookmark,recipe!=null&&!isWorkbenchHandler(state.text(state.field(recipe,"handlerName"))));
            }
        }
        IdentityHashMap<Object, Boolean> recipes = new IdentityHashMap<Object, Boolean>();
        for (Object bookmark : bookmarks.keySet()) {
            for (String name : new String[] {"factor", "chance", "fluidCellAmount"}) { state.field(bookmark, name); }
            state.freezeStack(state.field(bookmark, "itemStack"),bookmarks.get(bookmark),true);
            Object recipe = state.field(bookmark, "recipeId"); if (recipe != null) { recipes.put(recipe, true); }
        }
        for (Object recipe : recipes.keySet()) {
            // 精确NEI 2.8.175 RecipeId字段；不调用of或重新加载配方。
            Object handler=state.field(recipe, "handlerName");
            List<?> ingredients = list(state.field(recipe, "ingredients"), 4096);
            if (logistics&&!machine && ingredients.size() != 1) { throw failure("完整炉树的原生配方键须恰含一个原料，不丢弃额外项"); }
            for (Object ingredient : ingredients) { state.freezeStack(ingredient); }
            Object result=state.field(recipe,"result");
            if(mixed&&isWorkbenchHandler(state.text(handler))){state.freezeStack(result);}
            else{state.freezeRecipeResult(result,mixed&&explicitRoute);}
        }
        if(mixed){
            for(Object bookmark:list(state.field(math,"recipeIngredients"),4096)){
                Object recipe=state.field(bookmark,"recipeId");
                if(recipe!=null&&isWorkbenchHandler(state.text(state.field(recipe,"handlerName")))){
                    Map<?,?> candidates=mapping(state.field(bookmark,"permutations"),4096);
                    if(candidates.isEmpty()){throw failure("工作台材料候选缺失");}
                    for(Object candidate:candidates.values()){state.freezeStack(candidate);}
                }
            }
        }
    }

    /** 复用已认证工作台九格匹配；从同一守卫内原生配方键和真实候选派生，不另捕数量树。 */
    private static WorkbenchSelection workbenchSelection(State state,Object recipe,String handler,ExecutionPlan.Node node,List<Object> inputs,
            Set<String> tools,Set<String> fixedReturnInputs,Map<Object,String> inputReplacements)
            throws ReflectiveOperationException {
        List<?> declared=list(state.field(recipe,"ingredients"),9);
        if(declared.isEmpty()){throw failure("工作台路线缺少实际投入");}
        List<String> originals=new ArrayList<String>();
        for(Object original:declared){if(state.rawCount(original)!=1){throw failure("工作台原始每格件数须为一");}originals.add(state.rawIdentity(original));}
        if(!node.output.equals(state.rawIdentity(state.field(recipe,"result")))){throw failure("工作台主结果身份与同一树不符");}
        List<WorkbenchSelection.Material> materials=new ArrayList<WorkbenchSelection.Material>();
        for(Object bookmark:inputs){
            String original=state.rawIdentity(state.field(bookmark,"itemStack"));
            String selected=inputReplacements.getOrDefault(bookmark,original);
            Object rawPermutations=state.field(bookmark,"permutations");
            Map<?,?> permutations=rawPermutations instanceof Map<?,?>?mapping(rawPermutations,4096):Collections.emptyMap();
            if(permutations.isEmpty()){throw failure("工作台实际候选缺失");}
            List<String> candidates=new ArrayList<String>();
            for(Object candidate:permutations.values()){candidates.add(state.rawIdentity(candidate));}
            Set<String> identities=fixedReturnInputs.contains(selected)?Collections.singleton(selected):new HashSet<>(candidates);
            materials.add(new WorkbenchSelection.Material(selected,candidates,selected,identities,
                    tools.contains(original),fixedReturnInputs.contains(selected)));
        }
        return positionedWorkbenchSelection(state,recipe,handler,node,originals,materials,inputReplacements.isEmpty());
    }

    /** 核对当前正规配方的每格候选。有序格恢复原位，无序格沿用已有存档的材料次序。 */
    private static WorkbenchSelection positionedWorkbenchSelection(State state,Object recipe,String handler,ExecutionPlan.Node node,List<String> declared,
            List<WorkbenchSelection.Material> materials,boolean unchangedInputs)
            throws ReflectiveOperationException {
        boolean shapeless="codechicken.nei.recipe.ShapelessRecipeHandler".equals(handler);
        Object actual=state.access.materializedRecipe(recipe);state.check();
        if(actual==null){
            if(++state.coldResolutions>512){throw failure("当前完整树超过512个已选节点解析预算");}
            actual=state.access.resolveSelectedRecipe(recipe);state.check();
        }
        if(actual==null){
            if(shapeless&&unchangedInputs){
                List<String> originalGrid=new ArrayList<>(declared);
                while(originalGrid.size()<9){originalGrid.add(null);}
                return WorkbenchSelection.select(node,originalGrid,materials);
            }
            throw failure("工作台缺少当前已选配方的正规物化位置");
        }
        if(!state.recipe(recipe).equals(state.recipe(state.call(actual,"getRecipeId")))
                ||!state.recipe(recipe).equals(state.recipe(state.field(actual,"recipeId")))
                ||!handler.equals(state.text(state.field(actual,"handlerName")))){
            throw failure("工作台物化位置不属于同一已选配方");
        }
        Object rawParts=state.field(actual,"ingredients");
        if(!(rawParts instanceof Object[])||((Object[])rawParts).length!=declared.size()){
            throw failure("工作台的物化格数与完整声明不符");
        }
        List<String> positioned=new ArrayList<String>(Collections.nCopies(9,(String)null));
        List<Set<String>> positionedCandidates=new ArrayList<Set<String>>(Collections.nCopies(9,null));
        boolean[] occupied=new boolean[9];
        int ordinal=0;
        for(Object part:(Object[])rawParts){
            long x=state.number(state.field(part,"relx")),y=state.number(state.field(part,"rely"));
            // 精确NEI 2.8.175 CachedShapedRecipe：x=25+18*列，y=6+18*行，声明按列优先保序。
            if(x<25||x>61||y<6||y>42||(x-25)%18!=0||(y-6)%18!=0){throw failure("工作台原生格位置不属于明确的3×3布局");}
            int slot=(int)((x-25)/18*3+(y-6)/18);
            if(occupied[slot]){throw failure("工作台物化位置重叠");}
            occupied[slot]=true;
            if(shapeless){slot=ordinal;}
            Object raw=state.field(part,"items");long active=state.number(state.field(part,"activeIndex"));
            if(!(raw instanceof Object[])||((Object[])raw).length<1||((Object[])raw).length>4096||active<0||active>=((Object[])raw).length
                    ||state.number(state.field(part,"amount"))!=1||state.number(state.field(part,"chance"))!=10000){
                throw failure("工作台物化格含概率、工具、空量或未知候选");
            }
            String original=declared.get(ordinal++);Set<String> actualCandidates=new HashSet<String>();
            for(Object permutation:(Object[])raw){
                if(state.rawCount(permutation)!=1){throw failure("工作台候选原始每格数量不为一");}
                actualCandidates.add(state.rawIdentity(permutation));
            }
            positioned.set(slot,original);
            positionedCandidates.set(slot,actualCandidates);
        }
        Object rawResults=state.field(actual,"results");
        if(!(rawResults instanceof Object[])||((Object[])rawResults).length!=1
                ||!machineParts(state,rawResults,null).equals(Collections.singletonMap(node.output,node.outputPerRun))){
            throw failure("工作台实际主结果或产率与冻结路线不符");
        }
        if(shapeless){return WorkbenchSelection.selectShapeless(node,positioned,materials,positionedCandidates,declared.size());}
        return WorkbenchSelection.select(node,positioned,materials,positionedCandidates);
    }

    /** RecipeId主结果Count归零，只核身份；完整物化结果还须与正规实际配方产率相同。 */
    private static final class MachineRecipeResult {
        final boolean multipleOutputs;
        final YieldBounds chance;
        final Map<String,List<String>> verifiedItemAlternatives;
        final Map<String,Map<String,Long>> verifiedAlternativeAmounts;
        final List<String> verifiedOutputAlternatives;
        final Map<String,List<String>> verifiedCatalystAlternatives;
        final Map<String,List<String>> verifiedFluidAlternatives=new LinkedHashMap<>();
        final Map<String,Map<String,Long>> verifiedFluidAlternativeAmounts=new LinkedHashMap<>();
        MachineRecipeResult(boolean multipleOutputs,YieldBounds chance,Map<String,List<String>> verifiedItemAlternatives,
                Map<String,Map<String,Long>> verifiedAlternativeAmounts,List<String> verifiedOutputAlternatives,
                Map<String,List<String>> verifiedCatalystAlternatives,Map<String,Map<String,Long>> provenFluids){
            this.multipleOutputs=multipleOutputs;this.chance=chance;this.verifiedItemAlternatives=verifiedItemAlternatives;
            this.verifiedAlternativeAmounts=verifiedAlternativeAmounts;this.verifiedOutputAlternatives=verifiedOutputAlternatives;
            this.verifiedCatalystAlternatives=verifiedCatalystAlternatives;
            provenFluids.forEach((bound,row)->{
                List<String> candidates=new ArrayList<>();
                Map<String,Long> amounts=new LinkedHashMap<>();
                candidates.add(bound);
                row.forEach((fluid,amount)->{
                    if(!bound.equals(fluid)){
                        candidates.add(fluid);
                        if(!row.get(bound).equals(amount)){amounts.put(fluid,amount);}
                    }
                });
                if(candidates.size()>1){verifiedFluidAlternatives.put(bound,candidates);}
                if(!amounts.isEmpty()){verifiedFluidAlternativeAmounts.put(bound,amounts);}
            });
        }
    }
    private static Object selectedMachine(State state,Object recipe)throws ReflectiveOperationException {
        Object actual=state.access.materializedRecipe(recipe);state.check();
        if(actual==null){
            if(++state.coldResolutions>512){throw failure("当前完整树超过512个已选节点解析预算；请减少本次任务节点后重新捕获");}
            actual=state.access.resolveSelectedRecipe(recipe);state.check();
        }
        if(actual==null){throw failure("NEI无法解析当前已选配方；请重新选择该节点的实际配方后重试");}
        Object actualKey=state.call(actual,"getRecipeId");
        String handler=state.text(state.field(recipe,"handlerName"));
        if(!state.recipe(recipe).equals(state.recipe(actualKey))
                ||!handler.equals(state.text(state.field(actual,"handlerName")))){
            throw failure("实际物化配方不是完整已选路线");
        }
        state.field(actual,"recipeId");
        return actual;
    }

    private static MachineRecipeResult verifyMachineRecipe(State state,Object recipe,String output,long yield,Map<String,Long> materialized,Map<String,Long> fluidInputs,
            List<Object> selectedBookmarks,
            ExecutionPlan.OutputKind outputKind,Set<String> circuitConditions,Map<String,Long> catalysts,Map<Integer,MachineOutputs> machineOutputs,
            int nodeId,long chanceWeight,boolean singleBookmarkOutput,Map<String,Long> originalItems,Map<String,String> linkedItems)throws ReflectiveOperationException {
        Map<String,Long> declared=new LinkedHashMap<String,Long>(),declaredFluids=new LinkedHashMap<String,Long>();
        Set<String> declaredCircuits = new HashSet<String>();
        Map<Integer,String> declaredZeroInputs=new LinkedHashMap<>();
        int inputIndex=0;
        for(Object raw:list(state.field(recipe,"ingredients"),4096)){
            FluidDisplay display=state.display(raw);
            if(display!=null){addQuantity(declaredFluids,display.identity,display.amountMb);inputIndex++;continue;}
            String identity=state.rawIdentity(raw);long count=state.rawCount(raw);
            if (count == 0 && circuitConditions.contains(identity)) {
                addCircuitCondition(declaredCircuits,identity);
                declaredZeroInputs.put(inputIndex,identity);
                inputIndex++;
                continue;
            }
            if(count==0){
                declaredZeroInputs.put(inputIndex,identity);
                inputIndex++;
                continue;
            }
            if(count<1){
                String handler=state.text(state.field(recipe,"handlerName"));
                throw TreeCaptureDiagnostics.rejection("原生机器配方含空量或展示原料",
                        "stage=machine-recipe-declared-input node="+nodeId+" handler="+handler+" slot="+inputIndex
                                +" item="+TreeCaptureDiagnostics.identity(identity)+" count="+count
                                +" declared="+quantitySummary(declared)+" selected="+quantitySummary(materialized)
                                +" declaredFluids="+quantitySummary(declaredFluids)+" selectedFluids="+quantitySummary(fluidInputs));
            }
            try{declared.put(identity,Math.addExact(declared.containsKey(identity)?declared.get(identity):0L,count));}
            catch(ArithmeticException overflow){throw failure("原生机器配方输入数量溢出");}
            inputIndex++;
        }
        if (!declaredCircuits.equals(circuitConditions)) { throw failure("书签电路条件与原生配方键不符"); }
        if(!declaredZeroInputs.isEmpty()&&declaredZeroInputs.size()<circuitConditions.size()+catalysts.size()){
            throw failure("书签零消耗条件与原生配方槽数量不符");
        }
        boolean configuration=machineOutputs!=null;
        if(!configuration&&((!state.fluidInputs&&!declared.equals(materialized))||!declaredFluids.equals(fluidInputs))){
            throw machineInputFailure("machine-input",nodeId,state.text(state.field(recipe,"handlerName")),
                    declared,materialized,declaredFluids,fluidInputs,
                    failure("机器物化物品/流体mB输入与完整原生配方键不符"));
        }
        Object keyResult=state.field(recipe,"result");
        state.freezeRecipeResult(keyResult,state.mixed&&machineOutputs!=null);
        String keyFluid=state.access.fluidRecipeResultIdentity(keyResult);state.check();
        String keyIdentity=keyFluid==null?state.rawIdentity(keyResult):keyFluid;
        Object actual=selectedMachine(state,recipe);
        String handler=state.text(state.field(recipe,"handlerName"));
        Map<String,Long> actualFluidInputs=new LinkedHashMap<String,Long>();
        Object rawInputs=state.field(actual,"ingredients");
        MachineInputSlotMappings inputSlots;
        try{inputSlots=neiTooltipItemSlots(state,recipe,rawInputs,selectedBookmarks,declaredZeroInputs,nodeId);}
        catch(ReflectiveOperationException rejected){
            throw machineInputFailure("machine-item-alternatives",nodeId,handler,
                    declared,materialized,declaredFluids,fluidInputs,rejected);
        }
        List<Map<String,Long>> tooltipItemSlots=inputSlots.tooltipItemSlots;
        for(Map.Entry<Integer,String> slot:inputSlots.declaredZeroInputsByActual.entrySet()){
            if(inputSlots.bookmarksByActual.get(slot.getKey())==null){
                addCircuitCondition(circuitConditions,slot.getValue());
            }
        }
        Map<String,List<String>> neiCatalystAlternatives=neiCatalystAlternatives(state,inputSlots.recipeInputsByActual,rawInputs,
                tooltipItemSlots,inputSlots.declaredZeroInputsByActual,circuitConditions,catalysts,nodeId);
        NeiFluidInputSlots fluidSlots=configuration&&state.fluidInputs?new NeiFluidInputSlots():null;
        boolean emptyFluidRecipe=state.fluidInputs&&outputKind==ExecutionPlan.OutputKind.FLUID_MB
                &&materialized.isEmpty()&&fluidInputs.isEmpty()&&circuitConditions.isEmpty()&&catalysts.isEmpty()
                &&rawInputs instanceof Object[]&&((Object[])rawInputs).length==0;
        Map<String,Long> actualInputs=emptyFluidRecipe?Collections.<String,Long>emptyMap()
                :machineParts(state,rawInputs,actualFluidInputs,circuitConditions,catalysts,false,fluidSlots);
        // 物流已将每个书签按 mB 绑定到唯一实际槽。旧来源诊断另核配方键和物化代表。
        if(!state.logistics&&fluidSlots!=null&&fluidSlots.hasAlternatives()){
            try {
                fluidSlots.verifySelection(declaredFluids);
                fluidSlots.verifySelection(fluidInputs);
            } catch (ReflectiveOperationException rejected) {
                throw machineInputFailure("machine-fluid-alternatives",nodeId,handler,
                        declared,materialized,declaredFluids,fluidInputs,rejected);
            }
        }else if(!state.logistics&&(!declaredFluids.equals(fluidInputs)||!actualFluidInputs.equals(fluidInputs))){
            throw machineInputFailure("machine-input",nodeId,handler,declared,materialized,declaredFluids,fluidInputs,
                    failure("机器物化物品/流体mB输入与完整原生配方键不符"));
        }
        Object rawResults=state.field(actual,"results");
        if(!(rawResults instanceof Object[])||((Object[])rawResults).length==0){throw failure("实际机器配方产物布局缺失");}
        Object[] resultSlots=(Object[])rawResults;
        boolean chanceSlots=false;
        for(Object result:resultSlots){chanceSlots|=state.number(state.field(result,"chance"))!=10000;}
        boolean selectedChanceSource=state.logistics&&(chanceWeight>0||chanceSlots||state.access.selectedHasNativeChance(recipe));
        if(!selectedChanceSource&&chanceWeight==0&&configuration&&singleBookmarkOutput&&outputKind==ExecutionPlan.OutputKind.ITEM_COUNT){
            for(Object result:resultSlots){
                if(state.number(state.field(result,"chance"))!=10000){
                    // 两项随机掉落的加权结果可恰好等于书签确定值，仍以原槽概率为准。
                    try{chanceWeight=Math.multiplyExact(yield,10000);}
                    catch(ArithmeticException overflow){throw failure("概率产量超过整数范围");}
                    break;
                }
            }
        }
        boolean chanced=!selectedChanceSource&&chanceWeight>0;
        if(chanced&&(outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT||!fluidInputs.isEmpty()||!circuitConditions.isEmpty()||!catalysts.isEmpty())){
            throw failure("概率产出只支持无流体或特殊条件的基础机器物品配方");
        }
        boolean multipleOutputs=!selectedChanceSource&&!chanced&&resultSlots.length>1;
        List<String> verifiedOutputAlternatives=selectedChanceSource||chanced?Collections.singletonList(output)
                :machineOutputCandidates(state,resultSlots,output,yield,outputKind);
        boolean itemAlternatives=!declared.equals(materialized)||!actualInputs.equals(materialized);
        boolean linked=!linkedItems.isEmpty();
        if(!state.logistics&&linked&&!state.access.isGtRecipeHandler(recipe,handler)){
            throw failure("机器上游替代需要可核对的 GT 原生输入槽");
        }
        // 回收配方的另一个原生行可能接受替代物，即使当前 NEI 行只有树选物。
        boolean recyclingSource=!state.logistics&&configuration&&"gt.recipe.category.macerator_recycling".equals(handler)
                &&state.access.isGtRecipeHandler(recipe,handler);
        // 旧来源诊断仍可单独运行，物流不枚举 GT 中显示相同的其它配方。
        boolean requireSource=!state.logistics&&(chanced||verifiedOutputAlternatives.size()>1||recyclingSource||linked||multipleOutputs
                ||!fluidInputs.isEmpty()||outputKind==ExecutionPlan.OutputKind.FLUID_MB
                ||state.fluidInputs&&!state.mixed&&!configuration);
        if(itemAlternatives||linked){
            if(linked&&!requireSource&&!state.logistics){
                throw failure("机器物化物品输入与完整原生配方键不符");
            }
            // 当前 NEI 配方逐槽候选足以判定输入身份，不额外调用 GT matcher 认证候选资格。
            try {
                verifyItemAlternatives(state,rawInputs,tooltipItemSlots,declared,materialized,originalItems,linkedItems);
            } catch (ReflectiveOperationException rejected) {
                throw machineInputFailure("machine-item-alternatives",nodeId,handler,
                        declared,materialized,declaredFluids,fluidInputs,rejected);
            }
            actualInputs=materialized;
        }
        if(multipleOutputs&&machineOutputs==null){throw failure("实际机器配方有副产物，须配置串行收取路线");}
        if(!selectedChanceSource&&!multipleOutputs&&(!output.equals(keyIdentity)||(keyFluid!=null)!=(outputKind==ExecutionPlan.OutputKind.FLUID_MB))){
            throw failure("机器物化产物与原生配方键主结果身份不符");
        }
        Map<String,Long> actualFluidOutputs=new LinkedHashMap<String,Long>();
        Map<String,Long> actualOutputs=Collections.emptyMap();
        Map<String,Long> optionalItems=Collections.emptyMap();
        YieldBounds chance=null;
        if(selectedChanceSource){
            if(!catalysts.isEmpty()){throw failure("概率产物尚未核实实体催化剂的执行条件");}
            long weighted=chanceWeight==0?Math.multiplyExact(yield,10000):chanceWeight;
            ChanceItemSource checked=state.access.selectedChanceRecipeSource(recipe,materialized,fluidInputs,output,weighted,
                    outputKind==ExecutionPlan.OutputKind.FLUID_MB,resultSlots);
            state.check();
            if(checked==null){throw failure("缺少本次所选概率配方的 GT 原生槽证明");}
            if(!(keyFluid==null?checked.possibleItems:checked.fixedFluids).containsKey(keyIdentity)){
                throw failure("概率配方的原生输出不含已选配方键中的主结果");
            }
            state.sourceProofs.add(checked.proof);
            actualOutputs=checked.guaranteedItems;
            actualFluidOutputs=checked.fixedFluids;
            optionalItems=new LinkedHashMap<>();
            for(Map.Entry<String,Long> item:checked.possibleItems.entrySet()){
                long extra=item.getValue()-actualOutputs.getOrDefault(item.getKey(),0L);
                if(extra>0){optionalItems.put(item.getKey(),extra);}
            }
            multipleOutputs=actualOutputs.size()+actualFluidOutputs.size()>1;
            if(checked.minimum!=checked.maximum){chance=checked;}
        }else if(chanced){chance=verifyChancedDisplay(state,resultSlots,output,chanceWeight);}
        else if(state.logistics&&verifiedOutputAlternatives.size()>1){
            // 同一输出槽轮播时，仅树选的那一项有收货授权。
            if(multipleOutputs){throw failure("多产物含择一候选，无法确认完整收货数量");}
            verifiedOutputAlternatives=Collections.singletonList(output);
            actualOutputs=Collections.singletonMap(output,yield);
        }
        else{
            actualOutputs=machineParts(state,rawResults,actualFluidOutputs,
                    Collections.<String>emptySet(),Collections.emptyMap(),multipleOutputs);
            Map<String,Long> selectedOutputs=outputKind==ExecutionPlan.OutputKind.ITEM_COUNT?actualOutputs:actualFluidOutputs;
            Map<String,Long> keyOutputs=keyFluid==null?actualOutputs:actualFluidOutputs;
            // 原配方键可指向另一项产物，树选产率仍按原配方中对应产物的完整数量验证。
            if(!keyOutputs.containsKey(keyIdentity)||selectedOutputs.getOrDefault(output,0L)!=yield){
                throw failure("实际机器配方完整投入或主产物产率与树物化数量不符");
            }
        }
        if(!actualInputs.equals(materialized)){throw failure("实际机器配方完整投入或主产物产率与树物化数量不符");}
        Map<String,List<String>> verifiedItemAlternatives=Collections.emptyMap();
        Map<String,List<String>> verifiedCatalystAlternatives=new LinkedHashMap<>(neiCatalystAlternatives);
        Map<String,Map<String,Long>> verifiedFluidAlternatives=Collections.emptyMap();
        Map<String,Map<String,Long>> verifiedAlternativeAmounts=Collections.emptyMap();
        if(requireSource){
            state.stage("recipe-source");
            try {
                SourceProof proof;
                if(chanced){
                    ChanceItemSource checked=state.access.chanceItemRecipeSource(recipe,materialized,fluidInputs,output,chanceWeight,catalysts);
                    if(checked==null){throw failure("缺少概率物品产出的GT原配方来源");}
                    chance=checked;
                    if(linked){
                        ChanceItemSource original=state.access.chanceItemRecipeSource(recipe,originalItems,fluidInputs,output,chanceWeight,catalysts);
                        if(original==null||original.minimum!=chance.minimum||original.maximum!=chance.maximum){
                            throw failure("书签选料和上游替代的GT产量不一致");
                        }
                        verifyLinkedFluidAlternatives(original.proof,checked.proof);
                        state.sourceProofs.add(original.proof);
                    }
                    proof=checked.proof;
                }else{
                    Map<String,Long> outputCandidates=verifiedOutputAlternatives.size()>1
                            ?outputCandidateVector(verifiedOutputAlternatives,yield):Collections.emptyMap();
                    Map<String,Long> proofOutputs=outputCandidates.isEmpty()?actualOutputs:outputCandidates;
                    proof=state.access.fluidRecipeSource(recipe,materialized,fluidInputs,proofOutputs,actualFluidOutputs,
                            catalysts,outputCandidates);
                    if(linked){
                        SourceProof original=state.access.fluidRecipeSource(recipe,originalItems,fluidInputs,proofOutputs,actualFluidOutputs,
                                catalysts,outputCandidates);
                        if(original==null){throw failure("书签选料缺少与上游替代对应的GT原槽证明");}
                        if(proof!=null&&!original.verifiedOutputAlternatives().equals(proof.verifiedOutputAlternatives())){
                            throw failure("书签选料和上游替代的 GT 产物候选不一致");
                        }
                        if(proof!=null){verifyLinkedFluidAlternatives(original,proof);}
                        state.sourceProofs.add(original);
                    }
                }
                state.check();
                if(proof==null){throw failure("NEI原配方流体tag来源未知，不能用丢tag显示授权");}
                if(verifiedOutputAlternatives.size()>1
                        &&!proof.verifiedOutputAlternatives().equals(verifiedOutputAlternatives)){
                    if(multipleOutputs||!proof.verifiedOutputAlternatives().equals(Collections.singletonList(output))){
                        throw failure("NEI产物候选身份未全部通过原生输出来源核验");
                    }
                    verifiedOutputAlternatives=Collections.singletonList(output);
                }
                state.sourceProofs.add(proof);
                if(configuration){
                    verifiedItemAlternatives=new LinkedHashMap<>(preferredAlternatives(proof.verifiedItemAlternatives(),linkedItems));
                    Map<String,Map<String,Long>> actualAmounts=new LinkedHashMap<>(proof.verifiedAlternativeAmounts());
                    actualAmounts.keySet().retainAll(verifiedItemAlternatives.keySet());
                    verifiedAlternativeAmounts=actualAmounts;
                    if(recyclingSource&&state.access instanceof ReflectiveAccess){
                        org.apache.logging.log4j.LogManager.getLogger(NeiPlanAdapter.class).debug(
                                "event=nei_recycling_alternatives node="+nodeId+" candidates="+actualAmounts.values().stream().mapToInt(Map::size).sum());
                    }
                }
            } catch (ReflectiveOperationException rejected) {
                throw machineInputFailure("recipe-source",nodeId,handler,
                        declared,materialized,declaredFluids,fluidInputs,rejected);
            }
            state.stage("tree-after-source");
        }
        if(configuration){
            if(linkedItems.isEmpty()||state.logistics){
                TooltipAlternatives direct=tooltipAlternatives(state,inputSlots.bookmarksByActual,tooltipItemSlots,materialized,nodeId,linkedItems);
                verifiedItemAlternatives=new LinkedHashMap<>(preferredAlternatives(direct.candidates,linkedItems));
                verifiedAlternativeAmounts=new LinkedHashMap<>(direct.amounts);
            }
            TooltipAlternatives directFluids=tooltipAlternatives(state,inputSlots.bookmarksByActual,tooltipItemSlots,fluidInputs,nodeId,Collections.emptyMap());
            verifiedFluidAlternatives=new LinkedHashMap<>();
            for(Map.Entry<String,List<String>> entry:directFluids.candidates.entrySet()){
                Map<String,Long> row=new LinkedHashMap<>();
                Map<String,Long> differing=directFluids.amounts.getOrDefault(entry.getKey(),Collections.emptyMap());
                long bound=fluidInputs.get(entry.getKey());
                row.put(entry.getKey(),bound);
                for(String candidate:entry.getValue()){
                    if(!candidate.equals(entry.getKey())){row.put(candidate,differing.getOrDefault(candidate,bound));}
                }
                verifiedFluidAlternatives.put(entry.getKey(),Collections.unmodifiableMap(row));
            }
        }
        if(multipleOutputs||verifiedOutputAlternatives.size()>1||selectedChanceSource){
            Map<String,Long> savedOutputs=verifiedOutputAlternatives.size()>1
                    ?verifiedMachineOutputVector(actualOutputs,verifiedOutputAlternatives,yield):actualOutputs;
            machineOutputs.put(nodeId,new MachineOutputs(savedOutputs,actualFluidOutputs,optionalItems));
        }
        if(configuration&&!catalysts.isEmpty()){
            // 双方的原绑定和候选都可能占用同一件库存。先取完整集合，再同步剔除冲突替代项。
            Set<String> consumed=new HashSet<>(materialized.keySet());
            verifiedItemAlternatives.values().forEach(consumed::addAll);
            Set<String> catalyst=new HashSet<>(catalysts.keySet());
            verifiedCatalystAlternatives.values().forEach(catalyst::addAll);
            removeConflictingAlternatives(verifiedCatalystAlternatives,consumed);
            removeConflictingAlternatives(verifiedItemAlternatives,catalyst);
            verifiedAlternativeAmounts.keySet().retainAll(verifiedItemAlternatives.keySet());
        }

        return new MachineRecipeResult(multipleOutputs,chance,verifiedItemAlternatives,verifiedAlternativeAmounts,
                verifiedOutputAlternatives,verifiedCatalystAlternatives,verifiedFluidAlternatives);
    }

    private static void verifyLinkedFluidAlternatives(SourceProof original,SourceProof linked)throws ReflectiveOperationException{
        if(!original.verifiedFluidAlternatives().equals(linked.verifiedFluidAlternatives())){
            throw failure("书签选料和上游替代的 GT 流体候选不一致");
        }
    }

    private static void removeConflictingAlternatives(Map<String,List<String>> alternatives,Set<String> reserved){
        if(alternatives.isEmpty()){return;}
        alternatives.replaceAll((bound,candidates)->{
            List<String> safe=new ArrayList<>(candidates);
            safe.removeIf(candidate->!candidate.equals(bound)&&reserved.contains(candidate));
            return Collections.unmodifiableList(safe);
        });
        alternatives.entrySet().removeIf(entry->entry.getValue().size()<2);
    }

    private static final class InputToken {
        final String identity;
        final long amount;
        final boolean fluid;
        InputToken(String identity,long amount,boolean fluid){this.identity=identity;this.amount=amount;this.fluid=fluid;}
    }

    private static final class MachineInputRow {
        final long amount;
        final boolean fluid;
        final Map<String,Long> candidates;
        MachineInputRow(long amount,boolean fluid,Map<String,Long> candidates){
            this.amount=amount;this.fluid=fluid;this.candidates=candidates;
        }
    }

    private static final class MachineInputBookmark {
        final Object bookmark,stack;
        final InputToken selected;
        final Map<String,Long> candidates;
        MachineInputBookmark(Object bookmark,Object stack,InputToken selected,Map<String,Long> candidates){
            this.bookmark=bookmark;this.stack=stack;this.selected=selected;this.candidates=candidates;
        }
    }

    private static final class MachineInputSlotMappings {
        final List<Object> recipeInputsByActual;
        final List<Object> bookmarksByActual;
        final List<Map<String,Long>> tooltipItemSlots;
        final Map<Integer,String> declaredZeroInputsByActual;
        MachineInputSlotMappings(List<Object> recipeInputsByActual,List<Object> bookmarksByActual,
                List<Map<String,Long>> tooltipItemSlots,Map<Integer,String> declaredZeroInputsByActual){
            this.recipeInputsByActual=recipeInputsByActual;
            this.bookmarksByActual=bookmarksByActual;
            this.tooltipItemSlots=tooltipItemSlots;
            this.declaredZeroInputsByActual=declaredZeroInputsByActual;
        }
    }

    private static final class InputMappingBudget {
        private static final int MAX_CANDIDATES=65536;
        private static final int MAX_COMPARISONS=262144;
        private int candidates;
        private int comparisons;
        void candidate()throws ReflectiveOperationException {
            if(++candidates>MAX_CANDIDATES){throw failure("NEI 输入候选总量超过处理上限");}
        }
        void comparison()throws ReflectiveOperationException {
            if(++comparisons>MAX_COMPARISONS){throw failure("NEI 输入槽关联超过处理上限");}
        }
    }

    /** NEI 可能省略独立的零消耗电路书签。这里只提取当前配方键的唯一电路，物化槽仍须逐项核对。 */
    private static Object omittedCircuitStack(State state,List<?> declared,List<Object> bookmarks)
            throws ReflectiveOperationException {
        if(bookmarks==null||bookmarks.size()+1!=declared.size()){return null;}
        Object circuit=null;
        for(Object stack:declared){
            state.check();
            if(state.display(stack,true)!=null||state.rawCount(stack)!=0||!isVirtualCircuitIdentity(state.rawIdentity(stack))){
                continue;
            }
            if(circuit!=null){return null;}
            circuit=stack;
        }
        return circuit;
    }

    /** 依完整身份、原生数量和候选集合关联 NEI 的三种输入顺序。 */
    private static MachineInputSlotMappings neiTooltipItemSlots(State state,Object recipe,Object actualInputs,
            List<Object> selectedBookmarks,Map<Integer,String> declaredZeroInputs,int nodeId)throws ReflectiveOperationException {
        List<?> recipeInputs=list(state.field(recipe,"ingredients"),4096);
        Object implicit=state.logistics?omittedCircuitStack(state,recipeInputs,selectedBookmarks):null;
        if(!(actualInputs instanceof Object[])||((Object[])actualInputs).length!=recipeInputs.size()
                ||selectedBookmarks==null||(selectedBookmarks.size()!=recipeInputs.size()&&implicit==null)){
            throw failure("NEI 当前配方物品候选无法逐槽关联");
        }
        Object[] materialized=(Object[])actualInputs;
        int size=recipeInputs.size();
        List<InputToken> declared=new ArrayList<>(size);
        Map<Integer,String> observedZeroInputs=new LinkedHashMap<>();
        for(int index=0;index<size;index++){
            state.check();
            Object raw=recipeInputs.get(index);
            InputToken token=inputToken(state,raw);
            if(token.amount<0){throw failure("NEI 原生配方输入数量无效");}
            declared.add(token);
            if(token.amount==0){observedZeroInputs.put(index,token.identity);}
        }
        if(!observedZeroInputs.equals(declaredZeroInputs)){
            throw failure("NEI 零消耗输入与当前原生配方键不符");
        }

        List<MachineInputRow> rows=new ArrayList<>(size);
        InputMappingBudget budget=new InputMappingBudget();
        for(int index=0;index<size;index++){
            state.check();
            Object part=materialized[index];
            long amount=state.number(state.field(part,"amount"));
            Object rawChoices=state.field(part,"items");
            if(amount<0||!(rawChoices instanceof Object[])||((Object[])rawChoices).length<1
                    ||((Object[])rawChoices).length>4096){throw failure("NEI 当前配方候选布局缺失或超限");}
            Map<String,Long> choices=new LinkedHashMap<>();
            Boolean fluid=null;
            for(Object candidate:(Object[])rawChoices){
                state.check();
                budget.candidate();
                InputToken token=inputToken(state,candidate);
                if(token.amount<0||amount==0&&token.amount!=0||amount>0&&token.amount<1){
                    throw failure("NEI 物化候选含零量或无效数量");
                }
                if(fluid!=null&&fluid.booleanValue()!=token.fluid){throw failure("NEI 原生槽候选混合物品与流体");}
                fluid=token.fluid;
                Long previous=choices.putIfAbsent(token.identity,token.amount);
                if(previous!=null&&previous.longValue()!=token.amount){throw failure("NEI 物化候选身份对应多个数量");}
            }
            rows.add(new MachineInputRow(amount,Boolean.TRUE.equals(fluid),Collections.unmodifiableMap(choices)));
        }

        List<MachineInputBookmark> bookmarks=new ArrayList<>(size);
        String recipeKey=state.recipe(recipe);
        for(Object bookmark:selectedBookmarks){
            state.check();
            Object bookmarkRecipe=state.field(bookmark,"recipeId");
            if(bookmarkRecipe==null||!recipeKey.equals(state.recipe(bookmarkRecipe))){
                throw failure("NEI 候选书签没有绑定当前已选配方");
            }
            Object selectedStack=state.field(bookmark,"itemStack");
            FluidDisplay bookmarkFluid=state.bookmarkDisplay(bookmark,selectedStack,true);
            InputToken selected=bookmarkFluid==null?new InputToken(state.rawIdentity(selectedStack),state.rawCount(selectedStack),false)
                    :new InputToken(bookmarkFluid.identity,bookmarkFluid.amountMb,true);
            if(state.logistics&&state.number(state.field(bookmark,"factor"))>0){
                // 重载后显示栈可能是整组数量，槽位只按书签的单份量匹配。
                selected=new InputToken(selected.identity,selected.fluid?state.fluidPerRun(bookmark):state.perRun(bookmark,false),selected.fluid);
            }
            Object rawPermutations=state.field(bookmark,"permutations");
            Map<?,?> permutations=rawPermutations instanceof Map<?,?>?mapping(rawPermutations,4096):Collections.emptyMap();
            Map<String,Long> candidates=null;
            if(!permutations.isEmpty()){
                candidates=new LinkedHashMap<>();
                Boolean fluid=null;
                for(Object candidate:permutations.values()){
                    state.check();
                    budget.candidate();
                    InputToken token=inputToken(state,candidate);
                    if(token.amount<0||fluid!=null&&fluid.booleanValue()!=token.fluid){
                        throw failure("NEI 原生 tooltip 候选类型或数量无效");
                    }
                    fluid=token.fluid;
                    Long previous=candidates.putIfAbsent(token.identity,token.amount);
                    if(previous!=null&&previous.longValue()!=token.amount){throw failure("NEI tooltip 候选身份对应多个数量");}
                }
                Long selectedAmount=candidates.get(selected.identity);
                if(candidates.isEmpty()||selectedAmount==null||Boolean.TRUE.equals(fluid)!=selected.fluid){
                    throw failure("NEI tooltip 未包含当前树选身份及其原生数量");
                }
                if(state.logistics&&(selectedAmount!=selected.amount
                        ||selected.amount>0&&candidates.containsValue(0L))){
                    throw failure("NEI 输入气泡与树选单份用量不符");
                }
                candidates=Collections.unmodifiableMap(candidates);
            }
            bookmarks.add(new MachineInputBookmark(bookmark,selectedStack,selected,candidates));
        }
        if(implicit!=null){
            String handler=state.text(state.field(recipe,"handlerName"));
            if(!handler.startsWith("gt.recipe.")||!state.access.isGtRecipeHandler(recipe,handler)){
                throw failure("省略电路书签的配方缺少 GT 原生处理器");
            }
            // 不创建书签，也不借用其它配方的电路。零消耗槽只可按同一精确身份直接匹配。
            bookmarks.add(new MachineInputBookmark(null,implicit,inputToken(state,implicit),null));
        }
        if(state.logistics){return logisticsInputSlots(state,declared,rows,bookmarks,budget,nodeId);}

        List<List<Integer>> bookmarkMatches=new ArrayList<>(size);
        for(InputToken input:declared){
            state.check();
            List<Integer> matches=new ArrayList<>();
            for(int bookmarkIndex=0;bookmarkIndex<bookmarks.size();bookmarkIndex++){
                state.check();
                budget.comparison();
                MachineInputBookmark bookmark=bookmarks.get(bookmarkIndex);
                if(bookmark.selected.fluid!=input.fluid){continue;}
                if(bookmark.candidates==null){
                    boolean compatible=bookmark.selected.identity.equals(input.identity);
                    if(!compatible){
                        for(MachineInputRow row:rows){
                            state.check();
                            budget.comparison();
                            if(row.fluid!=input.fluid){continue;}
                            Long chosen=row.candidates.get(bookmark.selected.identity);
                            if(chosen==null){continue;}
                            Long representative=row.candidates.get(input.identity);
                            if(input.amount==0?row.amount==0&&(representative==null||representative.longValue()==0)
                                    :representative!=null&&representative.longValue()==input.amount){compatible=true;break;}
                        }
                    }
                    if(compatible){matches.add(bookmarkIndex);}
                }else{
                    Long amount=bookmark.candidates.get(input.identity);
                    if(amount!=null&&amount.longValue()==input.amount){matches.add(bookmarkIndex);}
                }
            }
            if(matches.isEmpty()&&input.amount==0){
                for(int bookmarkIndex=0;bookmarkIndex<bookmarks.size();bookmarkIndex++){
                    MachineInputBookmark bookmark=bookmarks.get(bookmarkIndex);
                    if(bookmark.selected.fluid==input.fluid&&bookmark.selected.amount==0
                            &&(bookmark.candidates==null||bookmark.candidates.values().stream().allMatch(value->value==0))){
                        matches.add(bookmarkIndex);
                    }
                }
            }
            if(matches.isEmpty()){
                throw TreeCaptureDiagnostics.rejection("NEI 原生键无法关联到当前输入气泡",
                        "stage=tooltip-input node="+nodeId+" key="+TreeCaptureDiagnostics.identity(input.identity)
                                +" amount="+input.amount);
            }
            bookmarkMatches.add(matches);
        }
        int[] bookmarkByRecipe=uniqueInputAssignment(state,bookmarkMatches,size,budget);

        List<List<Integer>> actualMatches=new ArrayList<>(size);
        for(int recipeIndex=0;recipeIndex<size;recipeIndex++){
            state.check();
            InputToken input=declared.get(recipeIndex);
            MachineInputBookmark bookmark=bookmarks.get(bookmarkByRecipe[recipeIndex]);
            List<Integer> matches=new ArrayList<>();
            for(int actualIndex=0;actualIndex<size;actualIndex++){
                state.check();
                budget.comparison();
                MachineInputRow row=rows.get(actualIndex);
                if(row.fluid!=input.fluid||bookmark.selected.fluid!=input.fluid){continue;}
                if(input.amount==0){
                    if(row.amount!=0||bookmark.selected.amount!=0){continue;}
                    Long representative=row.candidates.get(input.identity);
                    if(representative!=null&&representative.longValue()!=0){continue;}
                }else{
                    if(row.candidates.get(input.identity)==null
                            ||row.candidates.get(input.identity).longValue()!=input.amount){continue;}
                }
                Long selectedAmount=row.candidates.get(bookmark.selected.identity);
                if(selectedAmount==null){continue;}
                Map<String,Long> tooltip=bookmark.candidates==null?row.candidates:bookmark.candidates;
                boolean compatible=true;
                for(Map.Entry<String,Long> choice:row.candidates.entrySet()){
                    if(!choice.getValue().equals(tooltip.get(choice.getKey()))){compatible=false;break;}
                }
                if(!compatible){continue;}
                Long declaredCandidate=tooltip.get(input.identity);
                if(input.amount!=0&&(declaredCandidate==null||declaredCandidate.longValue()!=input.amount)
                        ||declaredCandidate!=null&&declaredCandidate.longValue()!=input.amount
                        ||tooltip.get(bookmark.selected.identity)==null){continue;}
                matches.add(actualIndex);
            }
            if(matches.isEmpty()){
                throw TreeCaptureDiagnostics.rejection("NEI tooltip 候选没有覆盖当前树选身份或原生用量",
                        "stage=tooltip-input node="+nodeId+" input="+recipeIndex
                                +" key="+TreeCaptureDiagnostics.identity(input.identity)
                                +" selected="+TreeCaptureDiagnostics.identity(bookmark.selected.identity));
            }
            actualMatches.add(matches);
        }
        int[] actualByRecipe=uniqueInputAssignment(state,actualMatches,size,budget);
        List<Object> recipeByActual=new ArrayList<>(Collections.nCopies(size,(Object)null));
        List<Object> bookmarkByActual=new ArrayList<>(Collections.nCopies(size,(Object)null));
        List<Map<String,Long>> tooltipByActual=new ArrayList<>(Collections.nCopies(size,(Map<String,Long>)null));
        Map<Integer,String> zeroByActual=new LinkedHashMap<>();
        for(int recipeIndex=0;recipeIndex<size;recipeIndex++){
            int actualIndex=actualByRecipe[recipeIndex];
            InputToken input=declared.get(recipeIndex);
            MachineInputBookmark bookmark=bookmarks.get(bookmarkByRecipe[recipeIndex]);
            MachineInputRow row=rows.get(actualIndex);
            recipeByActual.set(actualIndex,recipeInputs.get(recipeIndex));
            bookmarkByActual.set(actualIndex,bookmark.bookmark);
            tooltipByActual.set(actualIndex,bookmark.candidates==null?row.candidates:bookmark.candidates);
            if(input.amount==0){zeroByActual.put(actualIndex,input.identity);}
        }
        return new MachineInputSlotMappings(Collections.unmodifiableList(recipeByActual),Collections.unmodifiableList(bookmarkByActual),
                Collections.unmodifiableList(tooltipByActual),Collections.unmodifiableMap(zeroByActual));
    }

    /** 物流直接关联树选书签和实际槽。配方键只用于识别仅显示代表物的行，不提供投入权限。 */
    private static MachineInputSlotMappings logisticsInputSlots(State state,List<InputToken> declared,
            List<MachineInputRow> rows,List<MachineInputBookmark> bookmarks,InputMappingBudget budget,int nodeId)
            throws ReflectiveOperationException {
        int size=rows.size();
        boolean[] representativeOnly=new boolean[size];
        for(int index=0;index<size;index++){
            MachineInputRow row=rows.get(index);
            if(row.amount==0||row.candidates.size()!=1){continue;}
            for(InputToken key:declared){
                budget.comparison();
                if(key.fluid==row.fluid&&key.amount==row.amount&&Long.valueOf(row.amount).equals(row.candidates.get(key.identity))){
                    representativeOnly[index]=true;break;
                }
            }
        }
        List<List<Integer>> matches=new ArrayList<>(size);
        for(MachineInputBookmark bookmark:bookmarks){
            InputToken selected=bookmark.selected;
            List<Integer> direct=new ArrayList<>(),representatives=new ArrayList<>();
            for(int index=0;index<size;index++){
                state.check();budget.comparison();
                MachineInputRow row=rows.get(index);
                if(row.fluid!=selected.fluid||(row.amount==0)!=(selected.amount==0)){continue;}
                boolean conflict=false;
                if(bookmark.candidates!=null){
                    for(Map.Entry<String,Long> entry:row.candidates.entrySet()){
                        budget.comparison();
                        Long count=bookmark.candidates.get(entry.getKey());
                        if(count!=null&&!count.equals(entry.getValue())){conflict=true;break;}
                    }
                }
                if(conflict){continue;}
                Long amount=row.candidates.get(selected.identity);
                if(amount!=null){
                    if(amount==selected.amount){direct.add(index);}
                    continue;
                }
                if(selected.amount==0||row.candidates.size()!=1){continue;}
                Map.Entry<String,Long> shown=row.candidates.entrySet().iterator().next();
                if(bookmark.candidates!=null&&bookmark.candidates.containsKey(shown.getKey())){
                    direct.add(index);
                }else if(representativeOnly[index]&&row.amount==selected.amount){
                    representatives.add(index);
                }
            }
            if(direct.isEmpty()&&representatives.isEmpty()){
                throw TreeCaptureDiagnostics.rejection("NEI 当前输入槽缺少树选材料或单份用量不符",
                        "stage=tooltip-input node="+nodeId+" selected="+TreeCaptureDiagnostics.identity(selected.identity)
                                +" amount="+selected.amount);
            }
            matches.add(direct.isEmpty()?representatives:direct);
        }
        int[] actual=uniqueInputAssignment(state,matches,size,budget);
        List<Object> selectedStacks=new ArrayList<>(Collections.nCopies(size,(Object)null));
        List<Object> bound=new ArrayList<>(Collections.nCopies(size,(Object)null));
        List<Map<String,Long>> slots=new ArrayList<>(Collections.nCopies(size,(Map<String,Long>)null));
        Map<Integer,String> zero=new LinkedHashMap<>();
        for(int i=0;i<size;i++){
            int index=actual[i];
            MachineInputBookmark bookmark=bookmarks.get(i);
            InputToken selected=bookmark.selected;
            MachineInputRow row=rows.get(index);
            bound.set(index,bookmark.bookmark);
            if(bookmark.bookmark==null&&row.candidates.size()!=1){throw failure("省略书签的电路槽候选不唯一");}
            selectedStacks.set(index,bookmark.stack);
            if(selected.amount==0){zero.put(index,selected.identity);}
            // 明确气泡优先。没有气泡且物化只给代表时，唯一授权是书签当前选中项。
            slots.set(index,bookmark.candidates!=null?bookmark.candidates:row.candidates.containsKey(selected.identity)
                    ?row.candidates:Collections.singletonMap(selected.identity,selected.amount));
        }
        return new MachineInputSlotMappings(selectedStacks,bound,slots,zero);
    }

    private static InputToken inputToken(State state,Object stack)throws ReflectiveOperationException {
        FluidDisplay fluid=state.display(stack,true);
        return fluid==null?new InputToken(state.rawIdentity(stack),state.rawCount(stack),false)
                :new InputToken(fluid.identity,fluid.amountMb,true);
    }

    private static int[] uniqueInputAssignment(State state,List<List<Integer>> choices,int rightSize,InputMappingBudget budget)
            throws ReflectiveOperationException {
        int size=choices.size();
        if(size!=rightSize){throw failure("NEI 输入槽映射数量不一致");}
        List<Set<Integer>> remainingLeft=new ArrayList<>(size);
        List<Set<Integer>> remainingRight=new ArrayList<>(rightSize);
        for(int index=0;index<rightSize;index++){remainingRight.add(new HashSet<>());}
        java.util.ArrayDeque<Integer> leftQueue=new java.util.ArrayDeque<>(),rightQueue=new java.util.ArrayDeque<>();
        boolean[] queuedLeft=new boolean[size],queuedRight=new boolean[rightSize],usedRight=new boolean[rightSize];
        int[] assignment=new int[size];java.util.Arrays.fill(assignment,-1);
        for(int left=0;left<size;left++){
            state.check();
            Set<Integer> edges=new HashSet<>();
            for(Integer right:choices.get(left)){
                state.check();
                budget.comparison();
                if(right==null||right<0||right>=rightSize){throw failure("NEI 输入槽映射目标无效");}
                edges.add(right);
            }
            if(edges.isEmpty()){throw failure("NEI 输入槽缺少可验证映射");}
            remainingLeft.add(edges);
            for(Integer right:edges){remainingRight.get(right).add(left);}
        }
        for(int left=0;left<size;left++){if(remainingLeft.get(left).size()==1){leftQueue.add(left);queuedLeft[left]=true;}}
        for(int right=0;right<rightSize;right++){
            state.check();
            if(remainingRight.get(right).isEmpty()){throw failure("NEI 输入槽没有对应候选");}
            if(remainingRight.get(right).size()==1){rightQueue.add(right);queuedRight[right]=true;}
        }
        int assigned=0;
        while(assigned<size){
            state.check();
            int left=-1,right=-1;
            while(!leftQueue.isEmpty()&&left<0){
                int candidate=leftQueue.remove();queuedLeft[candidate]=false;
                if(assignment[candidate]<0&&remainingLeft.get(candidate).size()==1){
                    left=candidate;right=remainingLeft.get(candidate).iterator().next();
                }
            }
            while(left<0&&!rightQueue.isEmpty()){
                int candidate=rightQueue.remove();queuedRight[candidate]=false;
                if(!usedRight[candidate]&&remainingRight.get(candidate).size()==1){
                    right=candidate;left=remainingRight.get(candidate).iterator().next();
                }
            }
            if(left<0||right<0||assignment[left]>=0||usedRight[right]){
                throw failure("NEI 输入候选无法构成唯一槽位映射");
            }
            assignment[left]=right;usedRight[right]=true;assigned++;
            Set<Integer> competingRight=new HashSet<>(remainingLeft.get(left));
            Set<Integer> competingLeft=new HashSet<>(remainingRight.get(right));
            for(Integer otherRight:competingRight){
                state.check();
                budget.comparison();
                remainingRight.get(otherRight).remove(left);
                if(!usedRight[otherRight]&&remainingRight.get(otherRight).isEmpty()){
                    throw failure("NEI 输入候选未覆盖全部槽位");
                }
                if(!usedRight[otherRight]&&remainingRight.get(otherRight).size()==1&&!queuedRight[otherRight]){
                    rightQueue.add(otherRight);queuedRight[otherRight]=true;
                }
            }
            for(Integer otherLeft:competingLeft){
                state.check();
                budget.comparison();
                remainingLeft.get(otherLeft).remove(right);
                if(assignment[otherLeft]<0&&remainingLeft.get(otherLeft).isEmpty()){
                    throw failure("NEI 输入候选未覆盖全部槽位");
                }
                if(assignment[otherLeft]<0&&remainingLeft.get(otherLeft).size()==1&&!queuedLeft[otherLeft]){
                    leftQueue.add(otherLeft);queuedLeft[otherLeft]=true;
                }
            }
            remainingLeft.get(left).clear();remainingRight.get(right).clear();
        }
        return assignment;
    }

    /** 仅用当前 NEI 已选配方的同一零消耗输入槽，恢复其 tooltip 候选。 */
    private static Map<String,List<String>> neiCatalystAlternatives(State state,List<?> recipeInputs,Object actualInputs,
            List<Map<String,Long>> tooltipItemSlots,
            Map<Integer,String> declaredZeroInputs,Set<String> circuitConditions,Map<String,Long> catalysts,int nodeId)
            throws ReflectiveOperationException {
        if(declaredZeroInputs.isEmpty()){
            if(!catalysts.isEmpty()||!circuitConditions.isEmpty()){throw failure("书签零消耗条件没有对应的原生输入槽");}
            return Collections.emptyMap();
        }
        if(!(actualInputs instanceof Object[])||((Object[])actualInputs).length!=recipeInputs.size()){
            throw failure("NEI 零消耗候选无法与原生配方输入槽逐项对齐");
        }
        Object[] materialized=(Object[])actualInputs;
        Set<Integer> visitedZeroSlots=new HashSet<>();
        Set<String> boundCatalysts=new HashSet<>();
        Map<String,List<String>> alternatives=new LinkedHashMap<>();
        for(int slot=0;slot<recipeInputs.size();slot++){
            state.check();
            // 物流已按单份用量关联物化槽。书签总量为零不能把正常投入变成催化剂。
            if(state.logistics&&!declaredZeroInputs.containsKey(slot)){continue;}
            Object raw=recipeInputs.get(slot);
            // 混合 GT 配方可以同时有零消耗电路和正规流体槽。流体身份由
            // FluidDisplay 读取，不能走普通物品 rawIdentity，否则合法流体会
            // 被误判为带 NBT 的未知物品并阻断整棵树。
            FluidDisplay declaredFluid=state.display(raw,true);
            if(declaredFluid!=null){continue;}
            String declared=state.rawIdentity(raw);
            if(state.rawCount(raw)!=0){continue;}
            String selected=declaredZeroInputs.get(slot);
            if(selected==null||!selected.equals(declared)){throw failure("零消耗原生槽索引或身份与当前书签不符");}
            visitedZeroSlots.add(slot);
            Object part=materialized[slot];
            long amount=state.number(state.field(part,"amount"));
            Object rawCandidates=state.field(part,"items");
            if(amount!=0||!(rawCandidates instanceof Object[])||((Object[])rawCandidates).length<1
                    ||((Object[])rawCandidates).length>4096
                    ||state.number(state.field(part,"chance"))!=10000){
                throw failure("NEI 零消耗输入槽的候选布局、数量或概率无效");
            }
            Object[] choices=(Object[])rawCandidates;
            Map<String,Long> tooltip=tooltipItemSlots.get(slot);
            if(tooltip==null||tooltip.isEmpty()){throw failure("NEI 零消耗槽的 tooltip 候选缺失");}
            List<String> identities=new ArrayList<>(tooltip.size());
            Set<String> unique=new HashSet<>();
            String bound=null;
            for(Map.Entry<String,Long> candidate:tooltip.entrySet()){
                String identity=candidate.getKey();
                if(candidate.getValue()!=0||!unique.add(identity)){
                    throw failure("NEI 零消耗槽含重复或非零候选");
                }
                identities.add(identity);
                if(catalysts.containsKey(identity)){
                    if(bound!=null&&!bound.equals(identity)){throw failure("同一 NEI 零消耗槽对应多个实体催化剂");}
                    bound=identity;
                }
            }
            if(isCircuitItem(declared)){
                if(!circuitConditions.contains(declared)||bound!=null||identities.size()!=1||!identities.contains(declared)){
                    throw failure("NEI 零消耗电路槽必须保持精确身份且不得混入催化剂候选");
                }
                continue;
            }
            if(bound==null||identities.stream().anyMatch(NeiPlanAdapter::isCircuitItem)
                    ||!boundCatalysts.add(bound)){
                throw failure("NEI 催化剂候选没有绑定当前同槽原生零消耗槽");
            }
            if(identities.size()>1){
                List<String> ordered=new ArrayList<>(identities);
                ordered.remove(bound);
                Collections.sort(ordered);
                ordered.add(0,bound);
                alternatives.put(bound,Collections.unmodifiableList(ordered));
            }
        }
        if(visitedZeroSlots.size()!=declaredZeroInputs.size()||!boundCatalysts.equals(catalysts.keySet())){
            throw failure("已选 NEI 催化剂与原生零消耗槽不构成一对一绑定");
        }
        return Collections.unmodifiableMap(alternatives);
    }

    private static TooltipAlternatives tooltipAlternatives(State state,List<Object> bookmarks,List<Map<String,Long>> slots,
            Map<String,Long> selected,int nodeId,Map<String,String> linkedItems)throws ReflectiveOperationException {
        Map<String,List<String>> candidates=new LinkedHashMap<>();
        Map<String,Map<String,Long>> amounts=new LinkedHashMap<>();
        for(int slot=0;slot<slots.size();slot++){
            Map<String,Long> row=slots.get(slot);
            if(row.isEmpty()||row.size()<2){continue;}
            Object stack=state.field(bookmarks.get(slot),"itemStack");
            FluidDisplay fluid=state.bookmarkDisplay(bookmarks.get(slot),stack,true);
            String bound=fluid==null?state.rawIdentity(stack):fluid.identity;
            bound=linkedItems.getOrDefault(bound,bound);
            Long boundAmount=row.get(bound);
            if(boundAmount==null||boundAmount==0||!selected.containsKey(bound)){continue;}
            if(!boundAmount.equals(selected.get(bound))||candidates.containsKey(bound)){
                throw TreeCaptureDiagnostics.rejection("NEI 候选输入槽无法唯一绑定当前树选投入",
                        "stage=tooltip-alternatives node="+nodeId+" slot="+slot+" bound="+TreeCaptureDiagnostics.identity(bound));
            }
            List<String> ordered=new ArrayList<>(row.keySet());
            ordered.remove(bound);
            Collections.sort(ordered);
            ordered.add(0,bound);
            candidates.put(bound,Collections.unmodifiableList(ordered));
            Map<String,Long> differentAmounts=new LinkedHashMap<>();
            for(String candidate:ordered){
                if(!candidate.equals(bound)&&!boundAmount.equals(row.get(candidate))){differentAmounts.put(candidate,row.get(candidate));}
            }
            if(!differentAmounts.isEmpty()){amounts.put(bound,Collections.unmodifiableMap(differentAmounts));}
        }
        return new TooltipAlternatives(Collections.unmodifiableMap(candidates),Collections.unmodifiableMap(amounts));
    }

    private static final class TooltipAlternatives {
        final Map<String,List<String>> candidates;
        final Map<String,Map<String,Long>> amounts;
        TooltipAlternatives(Map<String,List<String>> candidates,Map<String,Map<String,Long>> amounts){
            this.candidates=candidates;this.amounts=amounts;
        }
    }

    /** 只接受同一确定产物槽明确列出的等量物品身份。 */
    private static List<String> machineOutputCandidates(State state,Object[] results,String output,long yield,
            ExecutionPlan.OutputKind outputKind)throws ReflectiveOperationException {
        if(outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT){return Collections.singletonList(output);}
        List<String> found=null;
        for(Object part:results){
            Object raw=state.field(part,"items");long amount=state.number(state.field(part,"amount"));
            long chance=state.number(state.field(part,"chance"));long active=state.number(state.field(part,"activeIndex"));
            if(!(raw instanceof Object[])||((Object[])raw).length<1||((Object[])raw).length>4096
                    ||active<0||active>=((Object[])raw).length){throw failure("实际产物候选布局无效");}
            Object[] options=(Object[])raw;
            if(options.length<2){continue;}
            List<String> identities=new ArrayList<>();Set<String> unique=new HashSet<>();boolean contains=false;
            for(Object candidate:options){
                if(state.display(candidate)!=null){throw failure("同一产物候选槽混有流体和物品");}
                String identity=state.rawIdentity(candidate);
                if(state.rawCount(candidate)!=amount||!unique.add(identity)){throw failure("同一产物槽候选身份重复或数量不等");}
                identities.add(identity);contains|=output.equals(identity);
            }
            if(!contains){continue;}
            if(found!=null){throw failure("树选产物身份同时出现在多个候选槽");}
            if(chance!=10000||amount!=yield){throw failure("产物候选槽必须是确定且与树选产量相同");}
            identities.remove(output);identities.add(0,output);found=Collections.unmodifiableList(identities);
        }
        return found==null?Collections.singletonList(output):found;
    }

    private static Map<String,Long> outputCandidateVector(List<String> candidates,long amount){
        Map<String,Long> outputs=new LinkedHashMap<>();
        for(String candidate:candidates){outputs.put(candidate,amount);}
        return outputs;
    }

    static Map<String,Long> verifiedMachineOutputVector(Map<String,Long> observed,List<String> candidates,long amount){
        if(observed==null||observed.isEmpty()||candidates==null||candidates.size()<2||amount<1){
            throw new IllegalArgumentException("候选机器产物向量缺少核验依据");
        }
        java.util.Set<String> allowed=new java.util.LinkedHashSet<>(candidates);
        if(allowed.size()!=candidates.size()||!allowed.containsAll(observed.keySet())){
            throw new IllegalArgumentException("候选机器产物包含未核验身份");
        }
        if(observed.keySet().stream().noneMatch(allowed::contains)){
            throw new IllegalArgumentException("实际机器产物没有候选身份样本");
        }
        Map<String,Long> result=new LinkedHashMap<>();
        for(String candidate:candidates){
            Long count=observed.get(candidate);
            if(count!=null&&count!=amount){throw new IllegalArgumentException("候选机器产物数量与NEI保底产率不符");}
            result.put(candidate,amount);
        }
        return Collections.unmodifiableMap(result);
    }

    private static Map<String,List<String>> preferredAlternatives(Map<String,List<String>> alternatives,Map<String,String> linkedItems){
        if(linkedItems.isEmpty()){return alternatives;}
        Map<String,List<String>> result=new LinkedHashMap<>(alternatives);
        linkedItems.forEach((preferred,effective)->{
            List<String> supplied=alternatives.get(effective);
            if(supplied==null||!supplied.contains(preferred)){result.remove(effective);return;}
            List<String> ordered=new ArrayList<>(supplied);ordered.remove(preferred);ordered.add(0,preferred);
            result.put(effective,ordered);
        });
        return result;
    }

    private static YieldBounds verifyChancedDisplay(State state,Object[] results,String output,long expected)throws ReflectiveOperationException {
        if(results.length>64){throw failure("NEI概率产出槽布局不受支持");}
        long weighted=0,minimum=0,maximum=0;
        try{
            for(Object result:results){
                Object raw=state.field(result,"items");
                long count=state.number(state.field(result,"amount")),chance=state.number(state.field(result,"chance"));
                if(!(raw instanceof Object[])||((Object[])raw).length!=1||count<1||chance<1||chance>10000||state.number(state.field(result,"activeIndex"))!=0){
                    throw failure("NEI概率产出槽身份或份数未知");
                }
                Object item=((Object[])raw)[0];
                if(state.display(item,true)!=null||!output.equals(state.rawIdentity(item))||state.rawCount(item)!=count){
                    throw failure("NEI概率产出须使用同一物品身份及准确数量");
                }
                weighted=Math.addExact(weighted,Math.multiplyExact(count,chance));
                maximum=Math.addExact(maximum,count);
                if(chance==10000){minimum=Math.addExact(minimum,count);}
            }
        }catch(ArithmeticException overflow){throw failure("NEI物化概率数量超过整数范围");}
        if(weighted!=expected){throw failure("NEI物化概率与书签加权产量不符");}
        return new YieldBounds(minimum,maximum);
    }

    private static ReflectiveOperationException machineInputFailure(String stage,int node,String handler,
            Map<String,Long> declared,Map<String,Long> selected,Map<String,Long> declaredFluids,Map<String,Long> selectedFluids,
            ReflectiveOperationException rejected) {
        return TreeCaptureDiagnostics.rejection(rejected.getMessage(),
                "stage="+stage+" node="+node+" handler="+handler
                        +" declared="+quantitySummary(declared)+" selected="+quantitySummary(selected)
                        +" declaredFluids="+quantitySummary(declaredFluids)+" selectedFluids="+quantitySummary(selectedFluids),
                rejected);
    }
    private static String quantitySummary(Map<String,Long> values) {
        StringBuilder result=new StringBuilder("[");int count=0;
        for(Map.Entry<String,Long> entry:values.entrySet()){
            if(count++==8){result.append("… total=").append(values.size());break;}
            if(count>1){result.append(',');}
            result.append(TreeCaptureDiagnostics.identity(entry.getKey())).append('=').append(entry.getValue());
        }
        return result.append(']').toString();
    }
    private static final java.util.regex.Pattern VIRTUAL_CIRCUIT = java.util.regex.Pattern.compile(
            "30:gregtech:gt\\.integrated_circuit:([0-9]|1[0-9]|2[0-4]):null");

    static boolean isVirtualCircuitIdentity(String identity) {
        return identity != null && VIRTUAL_CIRCUIT.matcher(identity).matches();
    }
    static boolean isCircuitItem(String identity){
        return identity.startsWith("30:gregtech:gt.integrated_circuit:");
    }

    private static void addCatalyst(Map<String,Long> conditions,String identity) {
        // 同身份的 0 + 0 保持一个原生存在条件。
        conditions.put(identity,1L);
    }

    private static void addCircuitCondition(Set<String> conditions,String identity)throws ReflectiveOperationException {
        if (!conditions.isEmpty()) { throw failure("机器配方含多个零数量电路条件"); }
        conditions.add(identity);
    }

    /** 逐槽核对树选身份与配方代表，避免把候选集当作可任意混料的授权。 */
    private static void verifyItemAlternatives(State state,Object ingredients,List<Map<String,Long>> tooltipItemSlots,
            Map<String,Long> canonical,Map<String,Long> selected,
            Map<String,Long> originalItems,Map<String,String> linkedItems)throws ReflectiveOperationException {
        NeiItemInputSlots slots=new NeiItemInputSlots();
        Object[] parts=(Object[])ingredients;
        if(parts.length!=tooltipItemSlots.size()){throw failure("NEI 物品 tooltip 与当前物化输入槽数量不同");}
        for(int index=0;index<parts.length;index++){
            Object part=parts[index];long amount=state.number(state.field(part,"amount"));
            // 这里的零数量槽已在 machineParts 中核对为固定配方条件。
            if (amount == 0) { continue; }
            Map<String,Long> candidates=tooltipItemSlots.get(index);
            if(candidates.isEmpty()||candidates.keySet().stream().noneMatch(selected::containsKey)){continue;}
            slots.add(candidates);
        }
        if(!state.logistics){slots.select(canonical);}
        List<String> supplied=slots.select(selected);
        if(!linkedItems.isEmpty()){
            List<String> original=slots.select(originalItems);
            for(int index=0;index<original.size();index++){
                String identity=original.get(index);
                if(!linkedItems.getOrDefault(identity,identity).equals(supplied.get(index))){
                    throw failure("书签选料和上游产物不在同一物品输入槽");
                }
            }
        }
    }
    private static boolean hasGtItemAlternatives(State state,Object recipe,String handler,Object[] ingredients)
            throws ReflectiveOperationException {
        if(!state.access.isGtRecipeHandler(recipe,handler)){return false;}
        for(Object part:ingredients){
            Object[] choices=(Object[])state.field(part,"items");
            if(choices.length>1&&state.number(state.field(part,"amount"))>0&&state.display(choices[0])==null){return true;}
        }
        // NEI 物化时会过滤隐藏候选，原槽可能仍是多选。
        for(Object part:state.access.rawGtInputSlots(recipe)){
            Object choices=state.field(part,"items");
            if(!(choices instanceof Object[])||((Object[])choices).length==0){throw failure("NEI原始输入槽缺少候选");}
            if(((Object[])choices).length>1){return true;}
        }
        return false;
    }
    private static Map<String,Long> machineParts(State state,Object value,Map<String,Long> fluids)throws ReflectiveOperationException {
        return machineParts(state,value,fluids,Collections.<String>emptySet());
    }
    private static Map<String,Long> machineParts(State state,Object value,Map<String,Long> fluids,
            Set<String> circuitConditions)throws ReflectiveOperationException {
        return machineParts(state,value,fluids,circuitConditions,Collections.emptyMap(),false);
    }
    private static Map<String,Long> machineParts(State state,Object value,Map<String,Long> fluids,
            Set<String> circuitConditions,Map<String,Long> catalysts,boolean inspectHiddenFluids)throws ReflectiveOperationException {
        return machineParts(state,value,fluids,circuitConditions,catalysts,inspectHiddenFluids,null);
    }
    private static Map<String,Long> machineParts(State state,Object value,Map<String,Long> fluids,
            Set<String> circuitConditions,Map<String,Long> catalysts,boolean inspectHiddenFluids,NeiFluidInputSlots fluidSlots)
            throws ReflectiveOperationException {
        if(!(value instanceof Object[])||((Object[])value).length<1||((Object[])value).length>4096){throw failure("实际机器配方物品布局缺失或超限");}
        Map<String,Long> parts=new LinkedHashMap<String,Long>();
        Set<String> actualCircuits = new HashSet<String>();
        Map<String,Long> actualCatalysts=new LinkedHashMap<>();
        for(Object part:(Object[])value){
            Object raw=state.field(part,"items");long active=state.number(state.field(part,"activeIndex"));
            long amount=state.number(state.field(part,"amount"));
            if(!(raw instanceof Object[])||((Object[])raw).length<1||((Object[])raw).length>4096||active<0||active>=((Object[])raw).length
                    ||amount<0||state.number(state.field(part,"chance"))!=10000){throw failure("实际机器配方含概率、工具、空量或未知物品布局");}
            if (amount == 0) {
                Object[] candidates = (Object[]) raw;
                String condition=null;
                Set<String> identities=new HashSet<>();
                for (Object candidate : candidates) {
                    String identity=state.rawIdentity(candidate);
                    if(state.rawCount(candidate)!=0){throw failure("零消耗原生候选含非零数量");}
                    identities.add(identity);
                    if(circuitConditions.contains(identity)){
                        if(condition!=null&&!condition.equals(identity)){throw failure("同一零消耗槽对应多个已选条件");}
                        condition=identity;
                    }
                }
                if(identities.stream().anyMatch(circuitConditions::contains)){
                    if(condition==null||identities.size()!=1){throw failure("零消耗编程电路候选不一致");}
                    addCircuitCondition(actualCircuits,condition);
                }
                else{
                    String selected=null;
                    for(String identity:identities){if(catalysts.containsKey(identity)){if(selected!=null&&!selected.equals(identity)){
                        throw failure("实际零消耗输入槽匹配多个催化剂");}selected=identity;}}
                    if(selected==null){throw failure("实际机器配方含未经核对的零消耗条件");}
                    addCatalyst(actualCatalysts,selected);
                }
                continue;
            }
            for(Object permutation:(Object[])raw){state.freezeStack(permutation,inspectHiddenFluids);}
            Object selected=((Object[])raw)[(int)active];FluidDisplay display=state.display(selected,inspectHiddenFluids);
            if(display!=null){
                if(fluids==null||display.amountMb!=amount){throw failure("流体输出或原生mB与实际RecipeIngredient.amount不符");}
                Map<String,Long> choices=fluidSlots==null?null:new LinkedHashMap<>();
                for(Object permutation:(Object[])raw){
                    FluidDisplay choice=state.display(permutation,inspectHiddenFluids);
                    if(choice==null){throw failure("同一机器输入槽混有物品和流体候选");}
                    if(choices!=null){
                        if(choices.putIfAbsent(choice.identity,choice.amountMb)!=null){throw failure("同一流体槽含重复身份候选");}
                    }else if(!display.identity.equals(choice.identity)||choice.amountMb!=amount){
                        throw failure("流体候选必须完整同身份同mB，不选替代流体");
                    }
                }
                if(fluidSlots!=null){fluidSlots.add(choices);}
                addQuantity(fluids,display.identity,amount);continue;
            }
            String identity=state.rawIdentity(selected);
            if(state.rawCount(selected)!=amount){throw failure("实际机器配方原始栈数量与物化数量不同");}
            try{parts.put(identity,Math.addExact(parts.containsKey(identity)?parts.get(identity):0L,amount));}
            catch(ArithmeticException overflow){throw failure("实际机器配方数量溢出");}
        }
        if (!actualCircuits.equals(circuitConditions)) { throw failure("实际机器配方缺少已核对的编程电路条件"); }
        if (!actualCatalysts.equals(catalysts)) { throw failure("实际机器配方缺少已核对的实体催化剂条件"); }
        return parts;
    }
    private static void addQuantity(Map<String,Long> values,String identity,long amount)throws ReflectiveOperationException {
        if(amount<1){throw failure("投入数量须为正整数");}try{values.put(identity,Math.addExact(values.containsKey(identity)?values.get(identity):0L,amount));}
        catch(ArithmeticException overflow){throw failure("投入数量溢出");}
    }

    private static void verifyCompleteLinks(State state, List<?> items, IdentityHashMap<Object, Integer> indices,
            IdentityHashMap<Object, Boolean> roots, Map<?, ?> children, Map<?, ?> parents) throws ReflectiveOperationException {
        for (Object node : items) {
            state.check();
            if (roots.containsKey(node)) { continue; }
            Object parent = parents.get(node);
            if (!indices.containsKey(parent)) { throw failure("完整炉树节点缺少有效父连接"); }
            List<?> siblings = list(children.get(parent), 512); int occurrences = 0;
            for (Object child : siblings) { state.check(); if (child == node) { occurrences++; } }
            if (occurrences != 1) { throw failure("完整炉树节点未被父节点唯一引用"); }
        }
        for (Map.Entry<?, ?> entry : parents.entrySet()) {
            state.check();
            if (!indices.containsKey(entry.getKey()) || !indices.containsKey(entry.getValue()) || roots.containsKey(entry.getKey())) {
                throw failure("完整炉树包含计划外或根节点父映射");
            }
        }
        for (Map.Entry<?, ?> entry : children.entrySet()) {
            state.check();
            if (!indices.containsKey(entry.getKey())) { throw failure("完整炉树包含计划外子映射"); }
            IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<Object, Boolean>();
            for (Object child : list(entry.getValue(), 512)) {
                state.check();
                if (!indices.containsKey(child) || parents.get(child) != entry.getKey() || seen.put(child, true) != null) {
                    throw failure("完整炉树子连接重复、错绑或缺失");
                }
            }
        }
    }

    private static Map<String, List<Object>> index(State state, Object math, String field) throws ReflectiveOperationException {
        Map<String, List<Object>> result = new HashMap<String, List<Object>>();
        for (Object bookmark : list(state.field(math, field), 4096)) {
            state.check();
            String key = state.recipe(state.field(bookmark, "recipeId"));
            List<Object> group = result.get(key);
            if (group == null) { group = new ArrayList<Object>(); result.put(key, group); }
            if (group.size() >= 512 || result.size() > 512) { throw failure("物化配方规模超限"); }
            group.add(bookmark);
        }
        return result;
    }

    interface Access {
        default long nanoTime(){return System.nanoTime();}
        default boolean isGtRecipeHandler(Object recipe,String handler)throws ReflectiveOperationException {
            return handler.startsWith("gt.recipe.");
        }
        default List<?> rawGtInputSlots(Object recipe)throws ReflectiveOperationException {return Collections.emptyList();}
        Object field(Object owner, String name) throws ReflectiveOperationException;
        Object call(Object owner, String name, Object... arguments) throws ReflectiveOperationException;
        Map<String, Object> stack(Object bookmark) throws ReflectiveOperationException;
        boolean fluid(Object bookmark) throws ReflectiveOperationException;
        /** 只识别正规纯流体显示；实物容器不是mB投入，也不能丢弃其空容器返还。 */
        default FluidDisplay fluidDisplay(Object stack)throws ReflectiveOperationException {return null;}
        default FluidDisplay bookmarkDisplay(Object stack)throws ReflectiveOperationException {return fluidDisplay(stack);}
        default RawStack rawBookmarkStack(Object stack,boolean workbench)throws ReflectiveOperationException {
            return workbench?rawMixedRouteStack(stack):rawStack(stack);
        }
        /** RecipeId将结果数量归零；此处只取身份，不得作为产率或流体搬运量。 */
        default String fluidRecipeResultIdentity(Object stack)throws ReflectiveOperationException {
            FluidDisplay display=fluidDisplay(stack);return display==null?null:display.identity;
        }
        default RawStack rawRecipeResultStack(Object stack)throws ReflectiveOperationException {return rawStack(stack);}
        boolean rawHasContainer(Object bookmark) throws ReflectiveOperationException;
        default String fixedWorkbenchReturn(Object bookmark)throws ReflectiveOperationException{return null;}
        default long workbenchContainerAmount(Object stack)throws ReflectiveOperationException{return 0;}
        Object itemStack(Object bookmark) throws ReflectiveOperationException;
        default Object materializedRecipe(Object recipe)throws ReflectiveOperationException {throw failure("缺少已选路线正规物化证据");}
        /** 仅解析本次玩家已选recipeId；不得自行枚举或替换路线。 */
        default Object resolveSelectedRecipe(Object recipe)throws ReflectiveOperationException {return null;}
        /** 显示回读null不证明原tag为空；来源证明须涵盖全部同投影候选。 */
        default SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs)
                throws ReflectiveOperationException {return null;}
        /** 旧证明只覆盖无流体输出的配方，不能自动升级为产物流体证明。 */
        default SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,
                Map<String,Long> fluidOutputs)throws ReflectiveOperationException {
            return fluidOutputs.isEmpty()?fluidRecipeSource(recipe,items,fluids,outputs):null;
        }
        default SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,
                Map<String,Long> fluidOutputs,Map<String,Long> catalysts)throws ReflectiveOperationException {
            return catalysts.isEmpty()?fluidRecipeSource(recipe,items,fluids,outputs,fluidOutputs):null;
        }
        default SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,
                Map<String,Long> fluidOutputs,Map<String,Long> catalysts,Map<String,Long> outputCandidates)
                throws ReflectiveOperationException {
            return outputCandidates.isEmpty()?fluidRecipeSource(recipe,items,fluids,outputs,fluidOutputs,catalysts):null;
        }
        default ChanceItemSource chanceItemRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,
                String output,long weighted,Map<String,Long> catalysts)throws ReflectiveOperationException {return null;}
        default boolean selectedHasNativeChance(Object recipe)throws ReflectiveOperationException {return false;}
        default ChanceItemSource selectedChanceRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,
                String output,long weighted,boolean fluidOutput,Object results)throws ReflectiveOperationException {return null;}
        default Map<String,Object> rawValue(Object stack)throws ReflectiveOperationException {
            return new PlayerInventoryReader().captureStack(copySingleStack(stack));
        }
        default Map<String,Object> recipeRawValue(Object stack)throws ReflectiveOperationException {
            return new PlayerInventoryReader().captureRecipeStack(copySingleStack(stack));
        }
        default Object recipeIdentityStack(Object stack)throws ReflectiveOperationException {return copySingleStack(stack);}
        default RawStack rawStack(Object stack) throws ReflectiveOperationException {
            if (stack == null) { throw failure("缺少原生物品堆叠"); }
            ClassLoader loader = stack.getClass().getClassLoader();
            return rawStackFields(stack, Class.forName("net.minecraft.item.ItemStack", false, loader),
                    Class.forName("net.minecraft.item.Item", false, loader), Class.forName("net.minecraft.nbt.NBTTagCompound", false, loader),
                    Class.forName("cpw.mods.fml.common.registry.RegistryDelegate", false, loader),
                    Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate", false, loader));
        }
        default RawStack rawWorkbenchStack(Object stack)throws ReflectiveOperationException { return rawStack(stack); }
        default RawStack rawMixedRouteStack(Object stack)throws ReflectiveOperationException { return rawStack(stack); }
    }

    interface SourceProof {
        void verify() throws ReflectiveOperationException;
        default void verifyFresh(long started,long budgetNanos,FreshCheck check)throws ReflectiveOperationException{verify();}
        default Map<String,List<String>> verifiedItemAlternatives(){return Collections.emptyMap();}
        default Map<String,Map<String,Long>> verifiedFluidAlternatives(){return Collections.emptyMap();}
        default Map<String,Map<String,Long>> verifiedAlternativeAmounts(){return Collections.emptyMap();}
        default List<String> verifiedOutputAlternatives(){return Collections.emptyList();}
        default Map<String,List<String>> verifiedCatalystAlternatives(){return Collections.emptyMap();}
    }
    interface FreshCheck { void check()throws ReflectiveOperationException; }
    private static class YieldBounds {
        final long minimum,maximum;
        YieldBounds(long minimum,long maximum){
            if(minimum<0||maximum<1||minimum>maximum){throw new IllegalArgumentException("无效的概率物品产量");}
            this.minimum=minimum;this.maximum=maximum;
        }
    }
    static final class ChanceItemSource extends YieldBounds {
        final SourceProof proof;
        final Map<String,Long> guaranteedItems,fixedFluids,possibleItems;
        ChanceItemSource(long minimum,long maximum,SourceProof proof){
            this(minimum,maximum,proof,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap());
        }
        ChanceItemSource(long minimum,long maximum,SourceProof proof,Map<String,Long> guaranteedItems,Map<String,Long> fixedFluids,
                Map<String,Long> possibleItems){
            super(minimum,maximum);
            if(proof==null){throw new IllegalArgumentException("缺少产率来源");}
            this.proof=proof;
            this.guaranteedItems=guaranteedItems;
            this.fixedFluids=fixedFluids;
            this.possibleItems=possibleItems;
        }
    }

    private static final class State {
        final Access access;
        final FieldGuard guard;
        final IdentityHashMap<Object, RawStack> stacks = new IdentityHashMap<Object, RawStack>();
        final IdentityHashMap<Object,FluidDisplay> displays=new IdentityHashMap<Object,FluidDisplay>();
        final IdentityHashMap<Object,Boolean> containerInputs=new IdentityHashMap<>();
        final IdentityHashMap<Object,Long> containerUnits=new IdentityHashMap<>();
        final List<SourceProof> sourceProofs=new ArrayList<SourceProof>();
        long started;
        long stageStarted;
        String stage="initial-guard";
        final StringBuilder timings=new StringBuilder();
        int coldResolutions;
        long textLength;
        final boolean fluidInputs, mixed;
        boolean logistics;
        final long budgetNanos;
        private long freshVerificationBudgetNanos;
        private static volatile long lastSlowReport;
        // 原树及来源须在同次完整守卫下发布，累计墙钟只用于慢读取诊断。
        State(Access access,boolean guarded,boolean fluidInputs) { this(access,guarded,fluidInputs,false); }
        State(Access access,boolean guarded,boolean fluidInputs,boolean mixed) {
            this.access=access;this.fluidInputs=fluidInputs;this.mixed=mixed;
            guard=guarded?new FieldGuard():null;started=access.nanoTime();stageStarted=started;budgetNanos=fluidInputs?120000000L:50000000L;
        }
        void restartBudget() { started = access.nanoTime();stageStarted=started;stage="classification-final";timings.setLength(0); }
        boolean verifyFresh()throws ReflectiveOperationException {
            if(guard==null){return false;}
            long oldStarted=started,oldStageStarted=stageStarted;String oldStage=stage;
            StringBuilder oldTimings=new StringBuilder(timings);
            long oldFreshBudget=freshVerificationBudgetNanos;
            started=access.nanoTime();stageStarted=started;stage="handoff-passive-verification";timings.setLength(0);
            freshVerificationBudgetNanos=budgetNanos;
            try{verifyFields();check();return true;}
            finally{started=oldStarted;stageStarted=oldStageStarted;stage=oldStage;freshVerificationBudgetNanos=oldFreshBudget;timings.setLength(0);timings.append(oldTimings);}
        }
        void stage(String next) {long now=access.nanoTime();timings.append(stage).append('=').append((now-stageStarted)/1000L).append("us;");stage=next;stageStarted=now;}
        void completed(){if(fluidInputs){org.apache.logging.log4j.LogManager.getLogger("BetterAutoSteve").info("NEI explicit fluid capture completed: {}{}={}us; total={}us",timings,stage,(access.nanoTime()-stageStarted)/1000L,(access.nanoTime()-started)/1000L);}}
        void check() throws ReflectiveOperationException {
            // 树、各表、冷解析及文本均已分别有界，保持原有规模的完整证明。
            long elapsed=access.nanoTime()-started,now=System.nanoTime();
            if(freshVerificationBudgetNanos>0&&elapsed>freshVerificationBudgetNanos){throw failure("原配方来源终检超过单次预算");}
            if(elapsed>budgetNanos&&now-lastSlowReport>1000000000L){
                lastSlowReport=now;
                org.apache.logging.log4j.LogManager.getLogger("BetterAutoSteve").warn("event=nei_capture_slow stage={} elapsedNs={}",stage,elapsed);
            }
        }
        Object field(Object owner, String name) throws ReflectiveOperationException {
            check(); if (owner == null) { throw failure("缺少字段所属对象：" + name); }
            Object value = access.field(owner, name);
            if (guard != null) { guard.record(owner, name, value, this); check(); }
            return value;
        }
        void freezeStack(Object stack) throws ReflectiveOperationException {
            freezeStack(stack,false);
        }
        void freezeStack(Object stack,boolean inspectHiddenFluids) throws ReflectiveOperationException {
            freezeStack(stack,inspectHiddenFluids,false);
        }
        void freezeStack(Object stack,boolean inspectHiddenFluids,boolean bookmark)throws ReflectiveOperationException {
            check();
            RawStack old = stacks.get(stack);
            // 展开的树全是物品时，机器副产物仍可能是原生流体显示。
            if (old == null) {
                RawStack raw;
                if(bookmark&&(fluidInputs||inspectHiddenFluids)){raw=access.rawBookmarkStack(stack,mixed&&!inspectHiddenFluids);}
                else if(!mixed||inspectHiddenFluids){raw=access.rawStack(stack);}
                else if(fluidInputs){raw=access.rawMixedRouteStack(stack);}
                else{raw=access.rawWorkbenchStack(stack);}
                stacks.put(stack,raw);
            }
            else if (!old.unchanged()) { throw failure("读取期间原生栈字段变化"); }
            check();
        }
        void freezeRecipeResult(Object stack,boolean inspectHiddenFluids)throws ReflectiveOperationException {
            if(!fluidInputs&&!inspectHiddenFluids){freezeStack(stack);return;}
            check();RawStack old=stacks.get(stack);
            if(old==null){stacks.put(stack,access.rawRecipeResultStack(stack));}
            else if(!old.unchanged()){throw failure("配方主结果读取期间变化");}
            check();
        }
        void verifyFields() throws ReflectiveOperationException {
            if (guard == null) { return; }
            for(Map.Entry<Object,FluidDisplay> entry:displays.entrySet()){
                FluidDisplay current=entry.getValue().amountMb==0?access.bookmarkDisplay(entry.getKey()):access.fluidDisplay(entry.getKey());check();
                if(current==null||!entry.getValue().identity.equals(current.identity)||entry.getValue().amountMb!=current.amountMb){throw failure("最终正规流体身份或mB改变");}
            }
            for (Map.Entry<Object, Map<String, FieldValue>> owner : guard.values.entrySet()) {
                for (Map.Entry<String, FieldValue> entry : owner.getValue().entrySet()) {
                    check();
                    if (!entry.getValue().matches(access.field(owner.getKey(), entry.getKey()), this)) {
                        throw failure("物品查询期间树字段变化，整份熔炼预览作废");
                    }
                    check();
                }
            }
            for (RawStack stack : stacks.values()) {
                check();
                if (!stack.unchanged()) { throw failure("物品查询期间原生栈字段变化，整份熔炼预览作废"); }
                check();
            }
            // 所有显示和查询回调结束后再被动核来源，不能在此后重新调用NEI/显示钩子。
            for(SourceProof proof:sourceProofs){
                check();
                if(freshVerificationBudgetNanos>0){proof.verifyFresh(started,freshVerificationBudgetNanos,this::check);}
                else{proof.verify();}
                check();
            }
        }
        Object call(Object owner, String name, Object... arguments) throws ReflectiveOperationException {
            check(); if (owner == null) { throw failure("缺少方法所属对象：" + name); }
            Object value = access.call(owner, name, arguments); check(); return value;
        }
        long number(Object value) throws ReflectiveOperationException {
            if (!(value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte)) {
                throw failure("字段不是整数");
            }
            return ((Number) value).longValue();
        }
        boolean bool(Object value) throws ReflectiveOperationException {
            if (!(value instanceof Boolean)) { throw failure("字段不是布尔量"); } return (Boolean) value;
        }
        String text(Object value) throws ReflectiveOperationException {
            check();
            if (value == null) { throw failure("缺少文本"); }
            String text = value.toString();
            textLength += text.length();
            if (text.isEmpty() || text.length() > 65536 || textLength > 4L * 1024 * 1024) { throw failure("文本超限"); }
            return text;
        }
        String recipe(Object recipe) throws ReflectiveOperationException { return text(call(recipe, "toJsonObject")); }
        long perRun(Object bookmark,boolean workbench) throws ReflectiveOperationException {
            long amount = number(call(bookmark, "getAmount", 1L));
            long pieces=itemCount(bookmark,amount,workbench);
            if (amount <= 0 || pieces <= 0 || number(call(bookmark,"getStackSize",amount))!=pieces) {
                throw failure("配方含零量占位或容器计件不一致");
            }
            return pieces;
        }
        long itemCount(Object bookmark,long amount,boolean workbench)throws ReflectiveOperationException {
            long units=number(field(bookmark,"fluidCellAmount"));
            if(units<=1){return amount;}
            if(!workbench||amount%units!=0){throw failure("物品投入的容器换算不能得到整件");}
            Long known=containerUnits.get(bookmark);
            if(known==null){
                Object stack=access.itemStack(bookmark);
                freezeStack(stack);
                if(stacks.get(stack).displayTag!=null||!hasContainer(bookmark)
                        ||access.workbenchContainerAmount(stack)!=units){
                    throw failure("工作台含未核实内容量的物理容器");
                }
                check();containerUnits.put(bookmark,units);
            }
            return amount/units;
        }
        String rawIdentity(Object stack)throws ReflectiveOperationException {
            freezeStack(stack);if(stacks.get(stack).displayTag!=null){throw failure("流体显示或其它NBT不能作为普通物品/流体输出解释");}Map<String,Object> value=access.rawValue(stack);
            if(value==null){throw failure("原生配方栈身份缺失");}
            String identity=text(value.get("identity"));check();return identity;
        }
        long rawCount(Object stack)throws ReflectiveOperationException {freezeStack(stack);return stacks.get(stack).count;}
        FluidDisplay display(Object stack)throws ReflectiveOperationException {
            return display(stack,false);
        }
        FluidDisplay display(Object stack,boolean inspectHiddenFluids)throws ReflectiveOperationException {
            return display(stack,inspectHiddenFluids,false);
        }
        FluidDisplay display(Object stack,boolean inspectHiddenFluids,boolean bookmark)throws ReflectiveOperationException {
            if(!fluidInputs&&!inspectHiddenFluids){return null;}freezeStack(stack,inspectHiddenFluids,bookmark);
            if(stacks.get(stack).toolTag){return null;}
            FluidDisplay value=bookmark?access.bookmarkDisplay(stack):access.fluidDisplay(stack);check();
            if(!stacks.get(stack).unchanged()){throw failure("流体显示解析期间原生栈或mB字段改变");}
            FluidDisplay old=displays.get(stack);if(value!=null){if(old!=null&&(!old.identity.equals(value.identity)||old.amountMb!=value.amountMb)){throw failure("同原生流体显示的身份或mB漂移");}displays.put(stack,value);}else if(old!=null){throw failure("正规流体显示资格改变");}return value;
        }
        FluidDisplay bookmarkDisplay(Object bookmark,boolean inspectHiddenFluids)throws ReflectiveOperationException {
            return bookmarkDisplay(bookmark,access.itemStack(bookmark),inspectHiddenFluids);
        }
        FluidDisplay bookmarkDisplay(Object bookmark,Object stack,boolean inspectHiddenFluids)throws ReflectiveOperationException {
            FluidDisplay raw=display(stack,inspectHiddenFluids,true);
            if(raw==null||(raw.amountMb>0&&raw.amountMb==number(field(bookmark,"factor")))){return raw;}
            return scaledBookmarkDisplay(bookmark,raw);
        }
        FluidDisplay scaledBookmarkDisplay(Object bookmark,FluidDisplay raw)throws ReflectiveOperationException {
            // NEI 滚轮重算倍率时，底层显示栈可能仍是保存时的零份或多份总量。
            // 只在书签视图还原单份量。原栈仍逐次核对，实际槽和候选继续独立校验。
            long perRun=fluidPerRun(bookmark);
            if(number(field(bookmark,"fluidCellAmount"))!=1||number(field(bookmark,"chance"))!=10000
                    ||bool(call(bookmark,"emptyFactor"))||raw.amountMb%perRun!=0){
                throw failure("书签流体显示量无法按单份用量核实");
            }
            verifyBookmarkTotal(bookmark,perRun,number(call(bookmark,"getAmount")));
            return new FluidDisplay(raw,perRun);
        }
        private void verifyBookmarkTotal(Object bookmark,long factor,long total)throws ReflectiveOperationException {
            long multiplier=number(field(bookmark,"multiplier"));
            if(field(bookmark,"recipeId")==null||factor<1||multiplier<0||multiplier>Long.MAX_VALUE/factor
                    ||total!=factor*multiplier){throw failure("书签的配方、倍率或单份用量不一致");}
        }
        FluidDisplay fluidBookmark(Object math,Object bookmark)throws ReflectiveOperationException {
            if(number(field(bookmark,"factor"))<=0||number(field(bookmark,"chance"))!=10000||number(field(bookmark,"fluidCellAmount"))!=1
                    ||bool(call(bookmark,"emptyFactor"))||bool(call(math,"isForeignBoxBoundary",bookmark))){throw failure("流体投入不能含容器换算、概率、工具或跨盒");}
            FluidDisplay value=bookmarkDisplay(bookmark,false);
            if(value==null){throw failure("缺少正规书签流体显示");}
            if(value.amountMb!=fluidPerRun(bookmark)){throw failure("书签单份流体用量不一致");}
            return value;
        }
        long fluidPerRun(Object bookmark)throws ReflectiveOperationException {
            long amount=number(call(bookmark,"getAmount",1L));if(amount<1||amount>Integer.MAX_VALUE||amount!=number(field(bookmark,"factor"))){throw failure("流体单份mB未知、截断或超过int协议");}return amount;
        }
        String bookmark(Object math, Object bookmark) throws ReflectiveOperationException {
            return bookmark(math,bookmark,false);
        }
        boolean toolBookmark(Object bookmark,String identity)throws ReflectiveOperationException {
            return WorkbenchTransaction.toolCandidateKey(identity)!=null&&hasContainer(bookmark);
        }
        boolean hasContainer(Object bookmark)throws ReflectiveOperationException{
            Boolean value=containerInputs.get(bookmark);
            if(value!=null){return value;}
            boolean has=access.rawHasContainer(bookmark);
            containerInputs.put(bookmark,has);check();return has;
        }
        String bookmark(Object math,Object bookmark,boolean workbench) throws ReflectiveOperationException {
            return bookmark(math,bookmark,workbench,10000);
        }
        String bookmark(Object math,Object bookmark,boolean workbench,long expectedChance) throws ReflectiveOperationException {
            if (bookmark == null || number(field(bookmark, "factor")) <= 0
                    || number(field(bookmark, "chance")) != expectedChance
                    || bool(call(bookmark, "emptyFactor"))
                    || bool(call(math, "isForeignBoxBoundary", bookmark))) { throw failure("概率、工具、流体或跨盒书签未适配"); }
            long amount=number(call(bookmark,"getAmount"));
            if(amount<0){throw failure("书签数量无效");}
            if(amount==0&&expectedChance==10000){
                long factor=number(field(bookmark,"factor"));
                // 物理容器的 getAmount 返回内容量，factor 是件数，先按已核实的容器容量换算。
                if(perRun(bookmark,workbench)!=factor){throw failure("零量物品书签的单份数量不一致");}
                verifyBookmarkTotal(bookmark,factor,amount);
            }
            Object stack = access.itemStack(bookmark);
            if (stack == null) { throw failure("书签缺少真实物品堆叠"); }
            freezeStack(stack);RawStack raw=stacks.get(stack);
            if(raw.displayTag!=null||!workbench&&raw.toolTag){throw failure("物品计件入口不接受流体显示或格雷工具");}
            String identity = text(access.stack(bookmark).get("identity"));
            itemCount(bookmark,amount,workbench);
            if (!workbench&&hasContainer(bookmark)) { throw failure("物品声明返还，尚未适配：" + identity); }
            if (!workbench&&access.fluid(bookmark)) { throw failure("物品被识别为流体容器或流体显示，尚未适配：" + identity); }
            check(); return identity;
        }
    }
    static final class FluidDisplay {
        final String identity;final long amountMb,savedAmountMb;
        static FluidDisplay bookmark(String name,long amount){return new FluidDisplay(name,amount,true);}
        private FluidDisplay(FluidDisplay raw,long perRun){
            identity=raw.identity;amountMb=perRun;
            // 旧版只在零量时还原单份。原正数仅用于匹配旧的只读配置。
            savedAmountMb=raw.amountMb==0?perRun:raw.amountMb;
        }
        FluidDisplay(String registryName,long amountMb){
            this(registryName,amountMb,false);
        }
        private FluidDisplay(String registryName,long amountMb,boolean allowZero){
            if(registryName==null||registryName.isEmpty()||registryName.length()>1024||amountMb<(allowZero?0:1)||amountMb>Integer.MAX_VALUE){throw new IllegalArgumentException("正规流体显示身份或mB无效");}
            identity=registryName.length()+":"+registryName+":null";this.amountMb=amountMb;savedAmountMb=amountMb;
        }
    }

    private static final class FieldGuard {
        final IdentityHashMap<Object, Map<String, FieldValue>> values = new IdentityHashMap<Object, Map<String, FieldValue>>();
        void record(Object owner, String name, Object value, State state) throws ReflectiveOperationException {
            Map<String, FieldValue> fields = values.get(owner);
            if (fields == null) { fields = new LinkedHashMap<String, FieldValue>(); values.put(owner, fields); }
            FieldValue old = fields.get(name);
            if (old != null && !old.matches(value, state)) { throw failure("读取期间树字段变化"); }
            if (old == null) { fields.put(name, new FieldValue(value, state)); }
        }
    }

    /** 旧只读入口限制为无标签栈，并直接冻结原生字段。 */
    static RawStack rawStackFields(Object stack, Class<?> stackType, Class<?> itemType, Class<?> tagType,
            Class<?> delegateType, Class<?> delegateClass)
            throws ReflectiveOperationException {
        return new RawStack(stack, stackType, itemType, tagType, delegateType, delegateClass);
    }

    static final class RawStack {
        // 仅按精确Class缓存字段元数据；原栈、NBT、委托及其值仍由每次快照独立读取。
        private static final ClassValue<ConcurrentMap<FieldKey,Field>> FIELDS=new ClassValue<ConcurrentMap<FieldKey,Field>>() {
            @Override protected ConcurrentMap<FieldKey,Field> computeValue(Class<?> type) { return new ConcurrentHashMap<FieldKey,Field>(); }
        };
        private final Object stack, item, delegate, referant, name, type;
        private final Field itemField, countField, damageField, tagField;
        private final Field delegateField, referantField, nameField, typeField;
        private final int count, damage;
        final DisplayTag displayTag;
        final ItemTag itemTag;
        final boolean toolTag;
        RawStack(Object stack, Class<?> stackType, Class<?> itemType, Class<?> tagType,
                Class<?> delegateType, Class<?> delegateClass) throws ReflectiveOperationException {
            this(stack,stackType,itemType,tagType,delegateType,delegateClass,false,false,false);
        }
        RawStack(Object stack,Class<?> stackType,Class<?> itemType,Class<?> tagType,Class<?> delegateType,Class<?> delegateClass,
                boolean allowDisplayTag)throws ReflectiveOperationException {
            this(stack,stackType,itemType,tagType,delegateType,delegateClass,allowDisplayTag,false,false);
        }
        RawStack(Object stack,Class<?> stackType,Class<?> itemType,Class<?> tagType,Class<?> delegateType,
                Class<?> delegateClass,boolean allowDisplayTag,boolean allowToolTag,boolean allowItemTag)throws ReflectiveOperationException {
            if (stack == null || stack.getClass() != stackType) { throw failure("熔炼预览只接受精确原生ItemStack"); }
            this.stack = stack;
            itemField = rawField(stackType, itemType, "item", "field_151002_e");
            countField = rawField(stackType, int.class, "stackSize", "field_77994_a");
            damageField = rawField(stackType, int.class, "itemDamage", "field_77991_e");
            tagField = rawField(stackType, tagType, "stackTagCompound", "field_77990_d");
            item = itemField.get(stack); count = countField.getInt(stack); damage = damageField.getInt(stack);
            // NEI RecipeId把result Count归一化为0；只冻结该原始字段，产率仍从物化书签数量读取。
            Object tag=tagField.get(stack);
            if (item == null || count < 0) { throw failure("物化只读预览需要有效非负数量的原生栈"); }
            // 精确Forge的getItem实际走delegate.get；终检直接核其最终类字段，不再调用getItem或get。
            delegateField = rawField(stackType, delegateType, "delegate");
            delegate = delegateField.get(stack);
            if (!delegateType.isInterface() || !Modifier.isFinal(delegateClass.getModifiers())
                    || !delegateType.isAssignableFrom(delegateClass) || delegate == null || delegate.getClass() != delegateClass) {
                throw failure("熔炼预览物品注册委托实现未认证");
            }
            referantField = rawField(delegateClass, Object.class, "referant");
            nameField = rawField(delegateClass, String.class, "name");
            typeField = rawField(delegateClass, Class.class, "type");
            referant = referantField.get(delegate); name = nameField.get(delegate); type = typeField.get(delegate);
            if (!itemType.isInstance(referant) || type != itemType) { throw failure("熔炼预览物品注册委托指向或类型不符"); }
            toolTag=tag!=null&&"gregtech:gt.metatool.01".equals(name);
            if(toolTag&&!allowToolTag){throw failure("此配方位置不支持带标签的格雷工具");}
            boolean display=isNativeFluidDisplay(referant);
            if(display&&allowItemTag&&(!allowDisplayTag||tag==null)){throw failure("正规流体显示缺少可核对的mB元数据或出现在纯物品位置");}
            displayTag=tag!=null&&allowDisplayTag&&display?new DisplayTag(tag,tagType):null;
            itemTag=tag!=null&&displayTag==null&&(toolTag||allowItemTag)?new ItemTag(tag,tagType):null;
            if (tag!=null&&itemTag==null&&displayTag==null) { throw failure("熔炼只读预览仅支持无NBT的原生栈"); }
        }
        boolean unchanged() throws ReflectiveOperationException {
            return unchangedFields()&&unchangedTag();
        }
        private boolean unchangedFields()throws IllegalAccessException {
            return itemField.get(stack)==item&&countField.getInt(stack)==count&&damageField.getInt(stack)==damage
                    && delegateField.get(stack) == delegate && referantField.get(delegate) == referant
                    && nameField.get(delegate) == name && typeField.get(delegate) == type;
        }
        private boolean unchangedTag()throws ReflectiveOperationException {
            Object tag=tagField.get(stack);
            if (itemTag!=null) { return tag==itemTag.tag&&itemTag.unchanged(); }
            return displayTag==null?tag==null:tag==displayTag.tag&&displayTag.unchanged();
        }
        private static boolean isNativeFluidDisplay(Object item){
            String type=item.getClass().getName();
            return "codechicken.nei.item.ItemFluidDisplay".equals(type)||"gregtech.common.items.ItemFluidDisplay".equals(type);
        }
        private static Field rawField(Class<?> owner, Class<?> type, String... names) throws ReflectiveOperationException {
            FieldKey key=new FieldKey(type,names);ConcurrentMap<FieldKey,Field> cache=FIELDS.get(owner);Field cached=cache.get(key);
            if(cached!=null){return cached;}
            for (String name : names) {
                try {
                    Field field = owner.getDeclaredField(name);
                    if (field.getType() != type || Modifier.isStatic(field.getModifiers())) { throw failure("原生栈字段类型或归属不符"); }
                    field.setAccessible(true);Field prior=cache.putIfAbsent(key,field);return prior==null?field:prior;
                } catch (NoSuchFieldException absent) { /* 仅检查精确类的本版MCP/SRG别名。 */ }
            }
            throw new NoSuchFieldException(names[0]);
        }
        private static final class FieldKey {
            final Class<?> type;final String[] names;
            FieldKey(Class<?> type,String[] names){this.type=type;this.names=names.clone();}
            @Override public int hashCode(){return 31*System.identityHashCode(type)+Arrays.hashCode(names);}
            @Override public boolean equals(Object other){if(!(other instanceof FieldKey)){return false;}FieldKey key=(FieldKey)other;return type==key.type&&Arrays.equals(names,key.names);}
        }
    }
    private static final class ItemTag {
        final Object tag,snapshot;
        final Class<?> compound;
        ItemTag(Object tag,Class<?> compound)throws ReflectiveOperationException {
            org.betterautosteve.inventory.FurnaceReader.verifyStackTag(tag,compound);
            this.tag=tag;
            this.compound=compound;
            Method copy;
            try { copy=compound.getMethod("copy"); }
            catch (NoSuchMethodException absent) { copy=compound.getMethod("func_74737_b"); }
            // 配方保留完整物品标签，只允许已核对的原生NBT树参与复制或等值核验。
            snapshot=copy.invoke(tag);
            if (snapshot==tag||snapshot==null||!unchanged()) {
                throw failure("无法冻结原生物品NBT");
            }
        }
        boolean unchanged()throws ReflectiveOperationException {
            org.betterautosteve.inventory.FurnaceReader.verifyStackTag(tag,compound);
            org.betterautosteve.inventory.FurnaceReader.verifyStackTag(snapshot,compound);
            return snapshot.equals(tag);
        }
        static boolean empty(Object tag,Class<?> compound)throws ReflectiveOperationException {
            org.betterautosteve.inventory.FurnaceReader.verifyStackTag(tag,compound);
            Field map=RawStack.rawField(compound,Map.class,"tagMap","field_74784_a");
            return ((Map<?,?>)map.get(tag)).isEmpty();
        }
    }
    /** 只冻结正规GT/NEI流体显示的标量元数据，不扩为普通NBT物品或流体tag协议。 */
    private static final class DisplayTag {
        final Object tag;final Map<?,?> original;final Map<String,Object> raw=new LinkedHashMap<String,Object>(),values=new LinkedHashMap<String,Object>();
        final Map<String,Field> fields=new LinkedHashMap<String,Field>();final Field mapField;final String amountKey;
        DisplayTag(Object tag,Class<?> compound)throws ReflectiveOperationException {
            if(tag.getClass()!=compound){throw failure("流体显示NBT不是精确原生compound");}this.tag=tag;
            mapField=RawStack.rawField(compound,Map.class,"tagMap","field_74784_a");Object map=mapField.get(tag);
            if(!NativeNbtMap.isSupportedExact(map,compound.getClassLoader())){throw failure("流体显示NBT映射形状未知："+mapClass(map));}original=(Map<?,?>)map;
            amountKey=original.containsKey("neiFluidDisplayAmount")?"neiFluidDisplayAmount":"mFluidDisplayAmount";
            Set<String> allowed=new HashSet<String>(Arrays.asList(amountKey));
            if(amountKey.equals("mFluidDisplayAmount")){allowed.addAll(Arrays.asList("mFluidDisplayHeat","mFluidState","mHideStackSize","mFluidMaterialName"));}
            if(original.isEmpty()||original.size()>5||!original.containsKey(amountKey)){throw failure("流体显示缺少明确mB元数据");}
            ClassLoader loader=compound.getClassLoader();
            for(Map.Entry<?,?> entry:original.entrySet()){
                if(!(entry.getKey() instanceof String)||!allowed.contains(entry.getKey())||entry.getValue()==null){throw failure("流体显示含未表达NBT，不能静默丢弃");}
                String key=(String)entry.getKey();Object value=entry.getValue();String kind=key.equals("mFluidMaterialName")?"String":key.equals("mFluidState")||key.equals("mHideStackSize")?"Byte":"Long";
                if(value.getClass()!=Class.forName("net.minecraft.nbt.NBTTag"+kind,false,loader)){throw failure("流体显示mB元数据类型未知");}
                Class<?> primitive=kind.equals("String")?String.class:kind.equals("Byte")?byte.class:long.class;
                Field data=RawStack.rawField(value.getClass(),primitive,"data",kind.equals("String")?"field_74751_a":kind.equals("Byte")?"field_74756_a":"field_74753_a");
                raw.put(key,value);fields.put(key,data);values.put(key,data.get(value));
            }
        }
        private static String mapClass(Object value){return value==null?"null":value.getClass().getName();}
        long amount(){return ((Long)values.get(amountKey)).longValue();}
        boolean unchanged()throws IllegalAccessException {
            if(mapField.get(tag)!=original||original.size()!=raw.size()){return false;}
            for(String key:raw.keySet()){if(original.get(key)!=raw.get(key)||!values.get(key).equals(fields.get(key).get(raw.get(key)))){return false;}}return true;
        }
    }

    /** 集合只冻结结构和元素身份，不运行原生物品或NBT的equals方法。 */
    private static final class FieldValue {
        final Object original;
        final List<Object> keys;
        final List<Object> values;
        final List<List<Object>> nestedLists;
        FieldValue(Object value, State state) throws ReflectiveOperationException {
            original = value;
            keys = new ArrayList<Object>(); values = new ArrayList<Object>(); nestedLists = new ArrayList<List<Object>>();
            plainCollection(value);
            if (value instanceof List<?>) {
                values.addAll(copyList((List<?>) value, 4096, state));
            } else if(value instanceof Object[]){
                if(((Object[])value).length>4096){throw failure("终检数组超限");}
                values.addAll(Arrays.asList(((Object[])value).clone()));
            } else if (value instanceof Map<?, ?>) {
                if (((Map<?, ?>) value).size() > 512) { throw failure("终检映射超限"); }
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                    state.check(); plainCollection(entry.getKey()); plainCollection(entry.getValue());
                    keys.add(entry.getKey()); values.add(entry.getValue());
                    List<Object> nested = null;
                    if (entry.getValue() instanceof List<?>) {
                        nested = copyList((List<?>) entry.getValue(), 512, state);
                    }
                    nestedLists.add(nested);
                }
            }
        }
        boolean matches(Object value, State state) throws ReflectiveOperationException {
            if (!same(original, value)) { return false; }
            if (value instanceof List<?>) { return sameList(values, (List<?>) value, state); }
            if(value instanceof Object[]){return sameList(values,Arrays.asList((Object[])value),state);}
            if (value instanceof Map<?, ?>) {
                if (((Map<?, ?>) value).size() != keys.size()) { return false; }
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                    state.check();
                    int found = -1;
                    for (int i = 0; i < keys.size(); i++) { state.check(); if (keys.get(i) == entry.getKey()) { found = i; break; } }
                    if (found < 0 || !same(values.get(found), entry.getValue())) { return false; }
                    List<Object> nested = nestedLists.get(found);
                    if (nested != null && (!(entry.getValue() instanceof List<?>) || !sameList(nested, (List<?>) entry.getValue(), state))) { return false; }
                }
            }
            return true;
        }
        private static List<Object> copyList(List<?> value, int max, State state) throws ReflectiveOperationException {
            plainCollection(value);
            if (value.size() > max) { throw failure("终检列表超限"); }
            List<Object> result = new ArrayList<Object>();
            for (int i = 0; i < value.size(); i++) { state.check(); Object item = value.get(i); plainCollection(item); result.add(item); }
            return result;
        }
        private static void plainCollection(Object value) throws ReflectiveOperationException {
            if (value instanceof List<?>) {
                Class<?> type = value.getClass();
                if (type != ArrayList.class && type != Arrays.asList().getClass()
                        && type != Collections.emptyList().getClass() && type != Collections.singletonList(null).getClass()) {
                    throw failure("熔炼预览列表实现未认证");
                }
            } else if (value instanceof Map<?, ?>) {
                Class<?> type = value.getClass();
                if (type != HashMap.class && type != LinkedHashMap.class && type != IdentityHashMap.class
                        && type != Collections.emptyMap().getClass() && type != Collections.singletonMap(null, null).getClass()) {
                    throw failure("熔炼预览映射实现未认证");
                }
            }
        }
        private static boolean sameList(List<?> expected, List<?> actual, State state) throws ReflectiveOperationException {
            if (expected.size() != actual.size()) { return false; }
            for (int i = 0; i < expected.size(); i++) { state.check(); if (!same(expected.get(i), actual.get(i))) { return false; } }
            return true;
        }
        private static boolean same(Object first, Object second) {
            if (first == second) { return true; }
            if (first == null || second == null || first.getClass() != second.getClass()) { return false; }
            return (first instanceof String || first instanceof Boolean || first instanceof Integer || first instanceof Long
                    || first instanceof Short || first instanceof Byte) && first.equals(second);
        }
    }

    private static final class ReflectiveAccess implements Access {
        private static final ClassValue<ConcurrentMap<MethodKey,Method>> METHODS=new ClassValue<ConcurrentMap<MethodKey,Method>>() {
            @Override protected ConcurrentMap<MethodKey,Method> computeValue(Class<?> type){return new ConcurrentHashMap<MethodKey,Method>();}
        };
        private final Map<String, Field> fields = new HashMap<String, Field>();
        private final Map<Object,Object> materializedReferences = new IdentityHashMap<>();
        @Override public RawStack rawStack(Object stack)throws ReflectiveOperationException {
            return checkedRouteStack(stack,false);
        }
        @Override public RawStack rawMixedRouteStack(Object stack)throws ReflectiveOperationException {
            return checkedRouteStack(stack,true);
        }
        private RawStack checkedRouteStack(Object stack,boolean workbench)throws ReflectiveOperationException {
            return checkedRouteStack(stack,workbench,false);
        }
        @Override public RawStack rawBookmarkStack(Object stack,boolean workbench)throws ReflectiveOperationException {
            return checkedRouteStack(stack,workbench,true);
        }
        private RawStack checkedRouteStack(Object stack,boolean workbench,boolean bookmark)throws ReflectiveOperationException {
            RawStack raw=stackFields(stack,true,workbench);
            if(raw.displayTag!=null&&fluidDisplay(stack,raw,bookmark)==null){throw failure("仅正规纯流体显示可携带显示元数据");}
            if(!raw.unchanged()){throw failure("流体显示资格检查期间原生字段变化");}
            return raw;
        }
        @Override public RawStack rawWorkbenchStack(Object stack)throws ReflectiveOperationException {
            return stackFields(stack,false,true);
        }
        private RawStack displayStackFields(Object stack)throws ReflectiveOperationException {
            return stackFields(stack,true,false);
        }
        private RawStack stackFields(Object stack,boolean fluid,boolean workbench)throws ReflectiveOperationException {
            if(stack==null){throw failure("缺少原生物品堆叠");}ClassLoader loader=stack.getClass().getClassLoader();
            return new RawStack(stack,Class.forName("net.minecraft.item.ItemStack",false,loader),
                    Class.forName("net.minecraft.item.Item",false,loader),Class.forName("net.minecraft.nbt.NBTTagCompound",false,loader),
                    Class.forName("cpw.mods.fml.common.registry.RegistryDelegate",false,loader),
                    Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate",false,loader),fluid,workbench,true);
        }
        @Override public FluidDisplay fluidDisplay(Object stack)throws ReflectiveOperationException {
            return fluidDisplay(stack,displayStackFields(stack));
        }
        @Override public FluidDisplay bookmarkDisplay(Object stack)throws ReflectiveOperationException {
            return fluidDisplay(stack,displayStackFields(stack),true);
        }
        @Override public String fluidRecipeResultIdentity(Object stack)throws ReflectiveOperationException {
            FluidDisplay result=fluidDisplay(stack,displayStackFields(stack),true);
            return result==null?null:result.identity;
        }
        @Override public RawStack rawRecipeResultStack(Object stack)throws ReflectiveOperationException {
            RawStack raw=displayStackFields(stack);
            if(raw.displayTag!=null&&fluidDisplay(stack,raw,true)==null){throw failure("配方主结果不是正规流体显示");}
            if(!raw.unchanged()){throw failure("配方主结果身份读取期间变化");}
            return raw;
        }
        private FluidDisplay fluidDisplay(Object stack,RawStack raw)throws ReflectiveOperationException {
            return fluidDisplay(stack,raw,false);
        }
        private FluidDisplay fluidDisplay(Object stack,RawStack raw,boolean allowZero)throws ReflectiveOperationException {
            if(raw.displayTag==null){return null;}
            long amount=raw.displayTag.amount();
            if(amount<(allowZero?0:1)||amount>Integer.MAX_VALUE){throw failure("流体显示原始mB为零或超出正规int转移协议");}
            ClassLoader loader=stack.getClass().getClassLoader();Class<?> stackType=stack.getClass();Object fluidValue;
            if(raw.displayTag.amountKey.equals("neiFluidDisplayAmount")){
                Class<?> display=Class.forName("codechicken.nei.item.ItemFluidDisplay",false,loader);
                Object registered=display.getField("INSTANCE").get(null);
                if(raw.referant!=registered||registered==null||registered.getClass()!=display){throw failure("不是正规NEI纯流体显示");}
                Object nativeAmount=display.getMethod("getAmountLong",stackType).invoke(registered,stack);
                if(!(nativeAmount instanceof Long)||((Long)nativeAmount).longValue()!=amount){throw failure("NEI流体显示原始mB不一致");}
                fluidValue=display.getMethod("getFluid",stackType).invoke(registered,stack);
                if(display.getField("INSTANCE").get(null)!=registered){throw failure("NEI显示注册身份改变");}
            }else{
                Class<?> itemList=Class.forName("gregtech.api.enums.ItemList",false,loader);
                Object display=itemList.getField("Display_Fluid").get(null);
                Object registered=itemList.getMethod("getItem").invoke(display);
                if(raw.referant!=registered||registered==null){throw failure("不是正规GT纯流体显示");}
                Class<?> utility=Class.forName("gregtech.api.util.GTUtility",false,loader);
                fluidValue=utility.getMethod("getFluidFromDisplayStack",stackType).invoke(null,stack);
                if(itemList.getMethod("getItem").invoke(display)!=registered){throw failure("GT显示注册身份改变");}
            }
            Class<?> fluidStack=Class.forName("net.minecraftforge.fluids.FluidStack",false,loader);
            Class<?> fluidType=Class.forName("net.minecraftforge.fluids.Fluid",false,loader);
            if(fluidValue==null||fluidValue.getClass()!=fluidStack||fluidStack.getField("amount").getInt(fluidValue)!=amount
                    ||fluidStack.getField("tag").get(fluidValue)!=null){throw failure("正规显示未提供相同mB的无NBT完整流体");}
            Object fluid=fluidStack.getMethod("getFluid").invoke(fluidValue);
            Class<?> registry=Class.forName("net.minecraftforge.fluids.FluidRegistry",false,loader);
            Object name=registry.getMethod("getFluidName",fluidType).invoke(null,fluid);
            if(!(name instanceof String)||registry.getMethod("getFluid",String.class).invoke(null,name)!=fluid){throw failure("流体注册身份未知或变化");}
            if(!raw.unchanged()||fluidStack.getField("amount").getInt(fluidValue)!=amount||fluidStack.getField("tag").get(fluidValue)!=null
                    ||fluidStack.getMethod("getFluid").invoke(fluidValue)!=fluid){throw failure("流体显示解析期间身份或mB改变");}
            return new FluidDisplay((String)name,amount,allowZero);
        }
        @Override public Object materializedRecipe(Object recipe)throws ReflectiveOperationException {
            ClassLoader loader=recipe.getClass().getClassLoader();
            Class<?> reference=Class.forName("codechicken.nei.recipe.RecipeHandlerRef",false,loader);
            Field cacheField=reference.getDeclaredField("recipeRefCache");cacheField.setAccessible(true);
            Object cache=cacheField.get(null);
            if(cache==null||cache.getClass()!=Class.forName("codechicken.nei.LRUCache",false,loader)||!(cache instanceof Map<?,?>)){
                throw failure("本版原生配方引用缓存形状不符");
            }
            // 优先复用NEI已物化的handler/index；冷路径仅由有界的显式节点解析入口处理。
            Object cached=((Map<?,?>)cache).get(recipe);
            if(cached==null){return null;}
            if(cached.getClass()!=reference){throw failure("原生配方引用类型不符");}
            Object result=materializeReference(recipe,reference,cached,loader);
            if(((Map<?,?>)cache).get(recipe)!=cached){throw failure("物化期间原生配方引用变化");}
            return result;
        }
        @Override public Object resolveSelectedRecipe(Object recipe)throws ReflectiveOperationException {
            ClassLoader loader=recipe.getClass().getClassLoader();
            Class<?> reference=Class.forName("codechicken.nei.recipe.RecipeHandlerRef",false,loader);
            Class<?> recipeId=Class.forName("codechicken.nei.recipe.Recipe$RecipeId",false,loader);
            if(recipe.getClass()!=recipeId){throw failure("当前已选配方键不是正规NEI RecipeId");}
            // 官方按这一已选recipeId解析候选；不构造Recipe、不遍历全配方、不在后台持有原生对象。
            Object resolved=reference.getMethod("of",recipeId).invoke(null,recipe);
            if(resolved==null){return null;}
            if(resolved.getClass()!=reference){throw failure("NEI已选配方解析引用类型不符");}
            return materializeReference(recipe,reference,resolved,loader);
        }
        private Object materializeReference(Object requested,Class<?> reference,Object resolved,ClassLoader loader)
                throws ReflectiveOperationException {
            Class<?> actual=Class.forName("codechicken.nei.recipe.Recipe",false,loader);
            Object result;
            String handlerName=(String)field(requested,"handlerName");
            Object handler=reference.getField("handler").get(resolved);
            if(handler==null){throw failure("NEI已选配方缺少原生处理器");}
            if(isWorkbenchHandler(handlerName)){
                Class<?> handlerType=Class.forName("codechicken.nei.recipe.IRecipeHandler",false,loader);
                int index=reference.getField("recipeIndex").getInt(resolved);
                List<?> slots=new ArrayList<Object>(list(handlerType.getMethod("getIngredientStacks",int.class).invoke(handler,index),9));
                List<?> results=new ArrayList<Object>(list(handlerType.getMethod("getResultStacks",int.class).invoke(handler,index),1));
                Class<?> recipeId=Class.forName("codechicken.nei.recipe.Recipe$RecipeId",false,loader);
                Object rawKey=recipeId.getMethod("of",handlerType,int.class,List.class).invoke(null,handler,index,slots);
                result=actual.getMethod("of",List.class,String.class,List.class).invoke(null,results,handlerName,slots);
                if(result==null||result.getClass()!=actual){throw failure("NEI已选配方未提供正规完整物化结果");}
                Object expected=call(requested,"toJsonObject");
                // NEI 书签可来自原始代表或过滤后物化。两个键都从当前同一格列表生成。
                if(expected.equals(call(rawKey,"toJsonObject"))){
                    actual.getMethod("setCustomRecipeId",recipeId).invoke(result,rawKey);
                }else if(!expected.equals(call(call(result,"getRecipeId"),"toJsonObject"))){
                    throw failure("原生工作台位置不属于完整已选配方键");
                }
            }else{
                result=actual.getMethod("of",reference).invoke(null,resolved);
            }
            if(result==null||result.getClass()!=actual){throw failure("NEI已选配方未提供正规完整物化结果");}
            materializedReferences.put(requested,resolved);
            return result;
        }
        @Override public SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs)
                throws ReflectiveOperationException {
            return NeiFluidRecipeSource.capture(recipe,this,items,fluids,outputs);
        }
        @Override public SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,
                Map<String,Long> fluidOutputs)throws ReflectiveOperationException {
            return NeiFluidRecipeSource.capture(recipe,this,items,fluids,outputs,fluidOutputs);
        }
        @Override public SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,
                Map<String,Long> fluidOutputs,Map<String,Long> catalysts)throws ReflectiveOperationException {
            return NeiFluidRecipeSource.capture(recipe,this,items,fluids,outputs,fluidOutputs,catalysts);
        }
        @Override public SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,
                Map<String,Long> fluidOutputs,Map<String,Long> catalysts,Map<String,Long> outputCandidates)throws ReflectiveOperationException {
            return outputCandidates.isEmpty()?NeiFluidRecipeSource.capture(recipe,this,items,fluids,outputs,fluidOutputs,catalysts)
                    :NeiFluidRecipeSource.captureOutputCandidates(recipe,this,items,fluids,outputCandidates,catalysts);
        }
        @Override public ChanceItemSource chanceItemRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,
                String output,long weighted,Map<String,Long> catalysts)throws ReflectiveOperationException {
            return NeiFluidRecipeSource.captureChancedItem(recipe,this,items,fluids,output,weighted,catalysts);
        }
        @Override public ChanceItemSource selectedChanceRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,
                String output,long weighted,boolean fluidOutput,Object results)throws ReflectiveOperationException {
            Object reference=materializedReferences.get(recipe);
            if(reference==null){throw failure("概率配方缺少本次物化的原生 NEI 引用");}
            Object handler=reference.getClass().getField("handler").get(reference);
            int index=reference.getClass().getField("recipeIndex").getInt(reference);
            return NeiFluidRecipeSource.captureSingleHandlerChancedItem(recipe,this,items,fluids,output,weighted,
                    Collections.emptyMap(),handler,index,results,fluidOutput);
        }
        @Override public boolean selectedHasNativeChance(Object recipe)throws ReflectiveOperationException {
            Object reference=materializedReferences.get(recipe);
            if(reference==null){throw failure("NEI 已选配方缺少本次物化引用");}
            Object handler=reference.getClass().getField("handler").get(reference);
            int index=reference.getClass().getField("recipeIndex").getInt(reference);
            return NeiFluidRecipeSource.selectedHasNativeChance(this,handler,index);
        }
        @Override public boolean isGtRecipeHandler(Object recipe,String handler)throws ReflectiveOperationException {
            Object reference=materializedReferences.get(recipe);
            if(reference==null){throw failure("NEI已选配方缺少本次物化的原生处理器身份");}
            Object actualHandler=reference.getClass().getField("handler").get(reference);
            // 附属模组可给同一种 GT 处理器使用自定义 NEI 名称。
            try{
                return Class.forName("gregtech.nei.GTNEIDefaultHandler",false,recipe.getClass().getClassLoader())
                        .isInstance(actualHandler);
            }catch(ClassNotFoundException absent){return false;}
        }
        @Override public List<?> rawGtInputSlots(Object recipe)throws ReflectiveOperationException {
            Object reference=materializedReferences.get(recipe);
            Object handler=reference.getClass().getField("handler").get(reference);
            int index=reference.getClass().getField("recipeIndex").getInt(reference);
            Class<?> api=Class.forName("codechicken.nei.recipe.IRecipeHandler",false,recipe.getClass().getClassLoader());
            return list(api.getMethod("getIngredientStacks",int.class).invoke(handler,index),4096);
        }
        @Override public Object field(Object owner, String name) throws ReflectiveOperationException {
            String key = owner.getClass().getName() + ":" + name;
            Field found = fields.get(key);
            if (found == null) {
                for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
                    try { found = type.getDeclaredField(name); found.setAccessible(true); break; }
                    catch (NoSuchFieldException ignored) { /* 沿当前对象继承链检查已知字段。 */ }
                }
                if (found == null) { throw new NoSuchFieldException(name); } fields.put(key, found);
            }
            return found.get(owner);
        }
        @Override public Object call(Object owner, String name, Object... arguments) throws ReflectiveOperationException {
            return callAny(owner,new String[]{name},arguments);
        }
        private Object callAny(Object owner,String[] names,Object...arguments)throws ReflectiveOperationException {
            Class<?>[] types = new Class<?>[arguments.length];
            for (int i = 0; i < types.length; i++) { types[i] = arguments[i] instanceof Long ? long.class : arguments[i].getClass(); }
            MethodKey key=new MethodKey(names,types);ConcurrentMap<MethodKey,Method> cache=METHODS.get(owner.getClass());Method found=cache.get(key);
            if(found==null){
                for(String name:names){
                    for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass()){
                        try{found=type.getDeclaredMethod(name,types);found.setAccessible(true);break;}
                        catch(NoSuchMethodException ignored){/* 仅解析指定签名；别名顺序与原来逐次调用一致。 */}
                    }
                    if(found!=null){break;}
                }
                if(found==null){throw new NoSuchMethodException(names[0]);}
                Method prior=cache.putIfAbsent(key,found);if(prior!=null){found=prior;}
            }
            return found.invoke(owner,arguments);
        }
        private static final class MethodKey {
            final String[] names;final Class<?>[] types;
            MethodKey(String[] names,Class<?>[] types){this.names=names.clone();this.types=types.clone();}
            @Override public int hashCode(){return 31*Arrays.hashCode(names)+Arrays.hashCode(types);}
            @Override public boolean equals(Object value){if(!(value instanceof MethodKey)){return false;}MethodKey key=(MethodKey)value;return Arrays.equals(names,key.names)&&Arrays.equals(types,key.types);}
        }
        @Override public Object itemStack(Object bookmark) throws ReflectiveOperationException { return field(bookmark, "itemStack"); }
        @Override public boolean rawHasContainer(Object bookmark) throws ReflectiveOperationException {
            return rawStackHasContainer(itemStack(bookmark));
        }
        boolean rawStackHasContainer(Object source)throws ReflectiveOperationException {
            Object stack=copySingleStack(source);
            Object item;
            item = callAny(stack,new String[]{"getItem","func_77973_b"});
            if (item == null) { throw failure("物品类型缺失"); }
            Object value=callAny(item,new String[]{"hasContainerItem"},stack);
            if (!(value instanceof Boolean)) { throw failure("容器行为不是布尔结果"); }
            return (Boolean) value;
        }
        @Override public String fixedWorkbenchReturn(Object bookmark)throws ReflectiveOperationException{
            // 使用 Forge 与结果槽相同的回调，传入隔离的一件投入。原书签与格内实物都不交给回调。
            Object source=itemStack(bookmark),sample=copySingleStack(source);
            RawStack original=rawWorkbenchStack(source),isolated=rawWorkbenchStack(sample);
            if(original.itemTag!=null&&(isolated.itemTag==null||original.itemTag.tag==isolated.itemTag.tag)){
                throw failure("原生容器预览副本未隔离投入 NBT");
            }
            Object item=callAny(sample,new String[]{"getItem","func_77973_b"});
            Object returned=callAny(item,new String[]{"getContainerItem"},sample);
            if(returned==null||returned==sample||item==callAny(returned,new String[]{"getItem","func_77973_b"})
                    ||Boolean.TRUE.equals(callAny(returned,new String[]{"isItemStackDamageable","func_77984_f"}))){
                return null;
            }
            Map<String,Object> value=new PlayerInventoryReader().captureStack(returned);
            return Integer.valueOf(1).equals(value.get("count"))?(String)value.get("identity"):null;
        }
        @Override public long workbenchContainerAmount(Object stack)throws ReflectiveOperationException {
            Object sample=copySingleStack(stack);
            ClassLoader loader=sample.getClass().getClassLoader();
            Class<?> stackType=Class.forName("net.minecraft.item.ItemStack",false,loader);
            Class<?> info=Class.forName("codechicken.nei.recipe.StackInfo",false,loader);
            if(!Boolean.TRUE.equals(info.getMethod("isFluidContainer",stackType).invoke(null,sample))){return 0;}
            Object fluid=info.getMethod("getFluid",stackType).invoke(null,sample);
            return fluid==null?0:((Number)field(fluid,"amount")).longValue();
        }
        @Override public Map<String, Object> stack(Object bookmark) throws ReflectiveOperationException {
            return rawValue(itemStack(bookmark));
        }
        @Override public Map<String,Object> rawValue(Object stack)throws ReflectiveOperationException {
            return new PlayerInventoryReader().captureStack(recipeIdentityStack(stack));
        }
        @Override public Object recipeIdentityStack(Object stack)throws ReflectiveOperationException {
            Object single=copySingleStack(stack);
            Object item=callAny(single,new String[]{"getItem","func_77973_b"});
            if(item!=null&&"ic2.core.item.ItemFluidCell".equals(item.getClass().getName())){
                RawStack raw=stackFields(single,false,false);
                if(raw.itemTag!=null&&ItemTag.empty(raw.itemTag.tag,raw.itemTag.compound)){
                    // NEI 的书签查询会为这类 IC2 空单元写入空标签，而 RecipeId 会省略空标签。
                    // 仅修正配方读取副本；背包、机器库存以及已经保存的物品身份比较均保留原标签。
                    raw.tagField.set(single,null);
                }
            }
            return single;
        }
        @Override public boolean fluid(Object bookmark) throws ReflectiveOperationException {
            Object stack = itemStack(bookmark);
            Class<?> info = Class.forName("codechicken.nei.recipe.StackInfo", false, stack.getClass().getClassLoader());
            Object display = info.getMethod("isFluidDisplayItem", stack.getClass()).invoke(null, stack);
            if (!(display instanceof Boolean)) { throw failure("流体显示判定类型不符"); }
            if ((Boolean) display) { return true; }
            Object coarse = info.getMethod("isFluidContainer", stack.getClass()).invoke(null, stack);
            if (!(coarse instanceof Boolean)) { throw failure("流体容器判定类型不符"); }
            if (!((Boolean) coarse)) { return false; }
            return !emptyCarrier(stack)&&new GtMetaItemFluidGuard().isFluid(stack,false,true);
        }
        private boolean emptyCarrier(Object stack) {
            try {
                RawStack original=stackFields(stack,false,false);
                Object item=original.referant;
                ClassLoader loader=stack.getClass().getClassLoader();
                Object single=copySingleStack(stack);
                RawStack probe=stackFields(single,false,false);
                if(probe.referant!=item||probe.damage!=original.damage||probe.count!=1
                        ||original.itemTag!=null&&(probe.itemTag==null||probe.itemTag.tag==original.itemTag.tag
                        ||!probe.itemTag.snapshot.equals(original.itemTag.snapshot))
                        ||original.itemTag==null&&probe.itemTag!=null){return false;}
                Class<?> registry=Class.forName("net.minecraftforge.fluids.FluidContainerRegistry",false,loader);
                Class<?> stackType=stack.getClass();
                // 已装液容器和具有返还语义的书签仍由原有流体/返还校验处理。
                if(registry.getMethod("getFluidForFilledItem",stackType).invoke(null,single)!=null){return false;}
                boolean empty=Boolean.TRUE.equals(registry.getMethod("isEmptyContainer",stackType).invoke(null,single));
                if(!probe.unchanged()||!original.unchanged()){return false;}
                Class<?> dynamic=Class.forName("net.minecraftforge.fluids.IFluidContainerItem",false,loader);
                if(!dynamic.isInstance(item)){return empty;}
                if(dynamic.getMethod("getFluid",stackType).invoke(item,single)!=null){return false;}
                Object capacity=dynamic.getMethod("getCapacity",stackType).invoke(item,single);
                if(!(capacity instanceof Integer)||((Integer)capacity)<=0||!original.unchanged()){return false;}
                if(probe.unchanged()){return true;}
                Object newTag=probe.tagField.get(single);
                // 允许原生查询仅在隔离副本上创建空compound；其它变化不能证明为空。
                return probe.itemTag==null&&newTag!=null&&probe.unchangedFields()
                        &&ItemTag.empty(newTag,probe.tagField.getType())&&probe.tagField.get(single)==newTag;
            } catch (ReflectiveOperationException|RuntimeException|LinkageError unavailable) {
                return false;
            }
        }
    }

    /** 配置页从当前真实树找完整样本，数量和NBT仍由原生深拷贝保留。 */
    static Object configurationSample(Object screen,String identity)throws ReflectiveOperationException {
        Object basic=GameDisplayNames.item(identity).stack;
        if(basic!=null&&identity.equals(new PlayerInventoryReader().captureStack(basic).get("identity"))){return basic;}
        return configurationSample(screen,identity,new ReflectiveAccess());
    }
    static Object configurationSample(Object screen,String identity,Access access)throws ReflectiveOperationException {
        for(Object node:list(access.field(access.field(screen,"math"),"items"),512)){
            // 已认证最多512节点，每节点只核两种原生样本，沿完整身份匹配完成。
            for(String field:new String[]{"ingrItem","prefItem"}){
                Object bookmark=access.field(node,field);
                if(bookmark==null){continue;}
                Object stack=access.itemStack(bookmark);
                if(stack==null){continue;}
                try{if(identity.equals(access.rawValue(stack).get("identity"))){return access.recipeIdentityStack(stack);}}
                catch(ReflectiveOperationException unsupported){/* 正规流体显示不作为物品样本。 */}
            }
        }
        return null;
    }

    static String bookmarkFluidIdentity(Object bookmark)throws ReflectiveOperationException {
        ReflectiveAccess access=new ReflectiveAccess();
        FluidDisplay display=access.bookmarkDisplay(access.itemStack(bookmark));
        if(display!=null&&display.amountMb==0){display=new State(access,false,true).scaledBookmarkDisplay(bookmark,display);}
        return display==null?null:display.identity;
    }
    static String displayedFluidIdentity(Object stack) throws ReflectiveOperationException {
        FluidDisplay display = new ReflectiveAccess().fluidDisplay(stack);
        return display == null ? null : display.identity;
    }
    static String recipeItemIdentity(Object stack)throws ReflectiveOperationException {
        return (String)new ReflectiveAccess().rawValue(stack).get("identity");
    }

    static boolean configurationSampleHasContainer(Object stack)throws ReflectiveOperationException {
        return new ReflectiveAccess().rawStackHasContainer(stack);
    }

    static String configurationFluidSample(Object source)throws ReflectiveOperationException {
        if(source==null){return null;}
        Object copy=copySingleStack(source);ClassLoader loader=copy.getClass().getClassLoader();
        Class<?> stack=Class.forName("net.minecraft.item.ItemStack",false,loader),container=Class.forName("net.minecraftforge.fluids.IFluidContainerItem",false,loader);
        Object item=ConfigurationClient.NativeUi.method(stack,new Class<?>[0],"getItem","func_77973_b").invoke(copy);
        Class<?> display=Class.forName("codechicken.nei.item.ItemFluidDisplay",false,loader);
        Class<?> itemList=Class.forName("gregtech.api.enums.ItemList",false,loader);
        Object gt=itemList.getField("Display_Fluid").get(null);
        // 只让正规纯显示走显示协议；真实载体的任意NBT交给其正式容器接口。
        if(item==display.getField("INSTANCE").get(null)||item==itemList.getMethod("getItem").invoke(gt)){
            return displayedFluidIdentity(copy);
        }
        Object contained=container.isInstance(item)?container.getMethod("getFluid",stack).invoke(item,copy)
                :Class.forName("net.minecraftforge.fluids.FluidContainerRegistry",false,loader).getMethod("getFluidForFilledItem",stack).invoke(null,copy);
        return org.betterautosteve.inventory.GenericFluidPort.sampleIdentity(contained);
    }

    static Object copySingleStack(Object stack) throws ReflectiveOperationException {
        if (stack == null) { throw failure("缺少物品堆叠"); }
        // 使用原生深拷贝保留空NBT与类型信息，禁止序列化重建或修改NEI原堆叠。
        ReflectiveAccess access = new ReflectiveAccess();
        Object single;
        single = access.callAny(stack,new String[]{"copy","func_77946_l"});
        if (single == null || single == stack) { throw failure("无法安全复制物品堆叠"); }
        Field count;
        try { count = single.getClass().getField("stackSize"); }
        catch (NoSuchFieldException ignored) { count = single.getClass().getField("field_77994_a"); }
        count.setInt(single, 1);
        return single;
    }

    private static List<?> list(Object value, int max) throws ReflectiveOperationException {
        if (!(value instanceof List<?>) || ((List<?>) value).size() > max) { throw failure("列表缺失或超限"); }
        return (List<?>) value;
    }
    private static Map<?, ?> mapping(Object value, int max) throws ReflectiveOperationException {
        if (!(value instanceof Map<?, ?>) || ((Map<?, ?>) value).size() > max) { throw failure("映射缺失或超限"); }
        return (Map<?, ?>) value;
    }
    private static ReflectiveOperationException failure(String reason) {
        return new AdapterFailure(reason);
    }
    private static final class AdapterFailure extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        final String reason;
        AdapterFailure(String reason){super("NEI配方数量预览未适配："+reason);this.reason=reason;}
    }
}
