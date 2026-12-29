package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.ArrayDeque;
import java.util.Arrays;

/** 对整树共用一份现场余额；只规划已选配方，不从产物身份另选路线。 */
public final class SerialRecipePlan {
    private SerialRecipePlan() { }
    public interface StockRules {
        boolean matches(int recipeNodeId,String required,String actual);
        boolean reusable(int recipeNodeId,String required,String actual);
        default Map<String,Long> borrowedCatalysts(ExecutionPlan.Node recipe){return recipe.catalysts;}
        default List<Ingredient> ingredients(int recipeNodeId){return Collections.emptyList();}
        default List<Ingredient> selectTools(int recipeId,List<Ingredient> grid,long runs,Map<String,Long> stock){return grid;}
        default String containedFluid(String item){return null;}
        default int containedMb(String item){return 0;}
        default long excludedMb(String item){return 0;}
        /** 已核实的本节点实体输入罐，调用方须从共享来源中去除同一份液量。 */
        default GenericFluidPort.Tank inputTank(SerialRoute.Node node){return null;}
    }
    public static final class Ingredient {
        public final String required;
        public final Set<String> candidates;
        public final boolean reusable;
        /** 保留原 NEI 需求身份，只允许把当前格缩小到实际分配的返还或消耗候选。 */
        public Ingredient(Ingredient original,Set<String> allowed,boolean reusable){
            if(allowed.isEmpty()||!original.candidates.containsAll(allowed)){throw new IllegalArgumentException("工作台实物候选超出原格范围");}
            this.required=original.required;this.candidates=Collections.unmodifiableSet(new HashSet<>(allowed));this.reusable=reusable;
        }
        public Ingredient(String required,Set<String> candidates,boolean reusable){
            TaskConfiguration.text(required);
            if(candidates==null||candidates.isEmpty()||candidates.size()>4096||!WorkbenchTransaction.matchesIngredient(candidates,required)){
                throw new IllegalArgumentException("配方格候选必须包含已选物品");
            }
            for(String candidate:candidates){TaskConfiguration.text(candidate);}
            this.required=required;this.candidates=Collections.unmodifiableSet(new HashSet<>(candidates));this.reusable=reusable;
        }
    }
    private static final StockRules EXACT=new StockRules(){
        @Override public boolean matches(int recipeNodeId,String required,String actual){return required.equals(actual);}
        @Override public boolean reusable(int recipeNodeId,String required,String actual){return false;}
    };
    public static final class Missing {
        public final String identity;
        /** 按消费槽分解的补料缺口携带路线节点，旧身份聚合缺料为 null。 */
        public final String routeNodeId;
        public final boolean fluid;
        public final long amount,required;
        Missing(String identity,boolean fluid,long amount,long required){this(identity,fluid,amount,required,null);}
        Missing(String identity,boolean fluid,long amount,long required,String routeNodeId){
            this.identity=identity;this.fluid=fluid;this.amount=amount;this.required=required;this.routeNodeId=routeNodeId;
        }
    }
    public static final class BindingFailure extends IllegalArgumentException {
        private static final long serialVersionUID=1L;
        public final int recipeNodeId;
        public final String identity;
        public final boolean input;
        final String routeNodeId;
        final transient SerialRecipeConfiguration.Candidate candidate;
        BindingFailure(int recipeNodeId,String identity,boolean input,String message){
            this(recipeNodeId,identity,input,message,null,null);
        }
        BindingFailure(int recipeNodeId,String identity,boolean input,String message,String routeNodeId,
                SerialRecipeConfiguration.Candidate candidate){
            super(message);this.recipeNodeId=recipeNodeId;this.identity=identity;this.input=input;
            this.routeNodeId=routeNodeId;this.candidate=candidate;
        }
    }
    /** 排序副本在某个步骤无法继续，不代表整条路线一定缺少这种原料。 */
    public static final class DependencyFailure extends IllegalArgumentException {
        private static final long serialVersionUID=1L;
        public final int recipeId;
        public final String identity;
        public final boolean fluid,searchLimited;
        public final long required,available;
        public DependencyFailure(int recipeId,String identity,boolean fluid,long required,long available,boolean searchLimited){
            super(searchLimited?"实物依赖顺序核对达到本轮上限":
                    "配方 "+(recipeId+1)+" 的实物依赖无法按当前顺序满足"
                            +(identity==null?"":"，需要 "+required+"，试排可用 "+available+(fluid?" mB":" 件")));
            this.recipeId=recipeId;this.identity=identity;this.fluid=fluid;
            this.required=required;this.available=available;this.searchLimited=searchLimited;
        }
    }
    /** 上游产出只形成依赖，不计入现场现货。 */
    public static final class SlotInputDependency {
        public final int recipeNodeId,producerNodeId;
        public final String routeNodeId,identity;
        public final boolean fluid,consumed;
        public final long amount,required;
        SlotInputDependency(int recipeNodeId,String routeNodeId,String identity,boolean fluid,boolean consumed,
                int producerNodeId,long amount,long required){
            this.recipeNodeId=recipeNodeId;this.routeNodeId=routeNodeId;this.identity=identity;this.fluid=fluid;
            this.consumed=consumed;this.producerNodeId=producerNodeId;this.amount=amount;this.required=required;
        }
    }
    public static final class Batch {
        public final int recipeNodeId;
        public final long runs;
        public final List<SerialRoute.Node> nodes;
        public final String chanceCollectionId;
        public final long guaranteedPrimaryItems, maximumPrimaryItems;
        /** 以原绑定用料为键，记录本批已决实际身份与须确认的数量。 */
        public final Map<String,Map<String,Long>> machineItemUse,machineFluidUse;
        /** 逐槽批次按输入节点保存实际身份，不能按原材料合并不同物理槽。 */
        final Map<String,String> slotInputs;
        /** 只冻结受罐内现货影响的分摊布局，数量是节点全额，不是已注入量。 */
        final Map<String,Map<String,Long>> inputFluidLayout;
        Batch(int recipeNodeId,long runs,List<SerialRoute.Node> nodes){
            this(recipeNodeId,runs,nodes,null,0,0,Collections.emptyMap(),Collections.emptyMap(),false);
        }
        Batch(int recipeNodeId,long runs,List<SerialRoute.Node> nodes,String chanceCollectionId,long guaranteedPrimaryItems,
                long maximumPrimaryItems,Map<String,Map<String,Long>> machineItemUse,Map<String,Map<String,Long>> machineFluidUse,
                boolean selectedSlotInputs){
            this(recipeNodeId,runs,nodes,chanceCollectionId,guaranteedPrimaryItems,maximumPrimaryItems,
                    machineItemUse,machineFluidUse,selectedSlotInputs,false);
        }
        private Batch(int recipeNodeId,long runs,List<SerialRoute.Node> nodes,String chanceCollectionId,long guaranteedPrimaryItems,
                long maximumPrimaryItems,Map<String,Map<String,Long>> machineItemUse,Map<String,Map<String,Long>> machineFluidUse,
                boolean selectedSlotInputs,boolean freezeFluidLayout){
            Map<String,Map<String,Long>> layout=new LinkedHashMap<>();
            if(freezeFluidLayout){
                for(SerialRoute.Node node:nodes){
                    if(node.kind==SerialRoute.Kind.FLUID_INPUT){layout.put(node.id,Collections.singletonMap(node.identity,node.amount));}
                }
            }
            inputFluidLayout=Collections.unmodifiableMap(layout);
            this.recipeNodeId=recipeNodeId;this.runs=runs;this.nodes=Collections.unmodifiableList(new ArrayList<>(nodes));
            this.chanceCollectionId=chanceCollectionId;
            this.guaranteedPrimaryItems=guaranteedPrimaryItems;this.maximumPrimaryItems=maximumPrimaryItems;
            this.machineItemUse=freezeItems(machineItemUse);
            this.machineFluidUse=freezeItems(machineFluidUse);
            if(selectedSlotInputs){
                Map<String,String> selected=new LinkedHashMap<>();
                for(SerialRoute.Node node:this.nodes){if(node.kind==SerialRoute.Kind.ITEM_INPUT){selected.put(node.id,node.identity);}}
                slotInputs=Collections.unmodifiableMap(selected);
            }else{slotInputs=Collections.emptyMap();}
        }
    }
    public static final class Result {
        /** 仅记录本次计划已作为整件材料或工具占用的现场库存，不含预计未来产出。 */
        public final Map<String,Long> committedItems;
        /** 链接预检中仅记录已核实库存的净占用，不含预计产出。 */
        public final Map<String,Long> committedFluids;
        /** 仅供制订批次及到站复核的预计原位用量。键是输入节点 ID，不代表搬运回执。 */
        public final Map<String,Long> inputFluidCredits;
        public final Map<String,String> inputFluidIdentities;
        private final Map<String,Long> retained;
        /** 本轮占用中只借用、会归还的现场工具和催化剂，不包含尚未制作的计划产物。 */
        public long retained(String identity,boolean fluid){return retained.getOrDefault(key(identity,fluid),0L);}
        public final List<RecipeCapacityIssue> capacityIssues;
        public final Map<Integer,String> unverified;
        public final DependencyFailure dependencyFailure;
        private final Map<String,Long> unassigned,surplus;
        /** 仅供链接预检复用确定性根产物的整份余量，不能作为现场库存执行。 */
        public long surplus(String identity,boolean fluid){return surplus.getOrDefault(key(identity,fluid),0L);}
        /** 仅供补料换算。排除已分配、已保留及计划中的未来产物。 */
        public long unassigned(String identity,boolean fluid){return unassigned.getOrDefault(key(identity,fluid),0L);}
        public final Map<Integer,Long> runs;
        /** 缺料时仅用于展开需求的分支，不得作为并行补料期间的执行候选。 */
        public final Set<Integer> shortageProjection;
        /** 同配方再次出现时另起一段。只在上一段已按计划实收后才能继续，任何偏差须重新盘点。 */
        public final List<Map<Integer,Long>> continuation;
        public final List<Missing> missing;
        /** 只放行一段本来就需要、无需假定概率产物到货的确定需求。段末重新盘点。 */
        public final List<Integer> incidentalBatches;
        public final List<Missing> supplyMissing;
        public final List<Batch> batches;
        public final Map<Integer,Map<String,Long>> recipeItems;
        /** 首轮现货分配保留实际槽节点；批次执行接入前不生成旧身份批次。 */
        public final Map<Integer,List<SlotCandidateAllocator.Result>> slotInputAllocations;
        public final List<SlotInputDependency> slotInputDependencies;
        public final Map<Integer,Long> outputDemand;
        /** 不同份可依次消费不同的已验证候选，每份仍归属原绑定用料。 */
        public final Map<Integer,Map<String,Map<String,Long>>> machineItemBudgets,machineFluidBudgets;
        Result(Map<String,Long> committedItems,Map<Integer,Long> runs,List<Missing> missing,List<Batch> batches,Map<Integer,Map<String,Long>> recipeItems,
                Map<Integer,Long> outputDemand,Map<Integer,Map<String,Map<String,Long>>> machineItemBudgets,
                Map<Integer,Map<String,Map<String,Long>>> machineFluidBudgets,
                Map<Integer,List<SlotCandidateAllocator.Result>> slotInputAllocations,
                List<SlotInputDependency> slotInputDependencies,Map<String,Long> unassigned,List<Missing> supplyMissing,
                Map<String,Long> committedFluids,List<RecipeCapacityIssue> capacityIssues,Map<Integer,String> unverified,
                Map<String,Long> surplus,Map<String,Long> retained,DependencyFailure dependencyFailure,
                List<Map<Integer,Long>> continuation,InputTanks inputTanks,Set<Integer> shortageProjection,List<Integer> incidentalBatches){
            inputFluidCredits=Collections.unmodifiableMap(inputTanks.claimed);
            inputFluidIdentities=Collections.unmodifiableMap(inputTanks.identities);
            this.dependencyFailure=dependencyFailure;
            List<Map<Integer,Long>> segments=new ArrayList<>();
            for(Map<Integer,Long> segment:continuation){segments.add(Collections.unmodifiableMap(segment));}
            this.continuation=Collections.unmodifiableList(segments);
            this.surplus=Collections.unmodifiableMap(surplus);
            this.retained=Collections.unmodifiableMap(retained);
            this.committedFluids=Collections.unmodifiableMap(committedFluids);
            this.capacityIssues=Collections.unmodifiableList(capacityIssues);
            this.unverified=Collections.unmodifiableMap(unverified);
            this.unassigned=Collections.unmodifiableMap(unassigned);
            this.supplyMissing=Collections.unmodifiableList(supplyMissing);
            this.committedItems=Collections.unmodifiableMap(committedItems);
            this.runs=Collections.unmodifiableMap(new LinkedHashMap<>(runs));this.missing=Collections.unmodifiableList(new ArrayList<>(missing));
            this.shortageProjection=Collections.unmodifiableSet(shortageProjection);
            this.incidentalBatches=Collections.unmodifiableList(incidentalBatches);
            this.batches=Collections.unmodifiableList(new ArrayList<>(batches));
            this.outputDemand=Collections.unmodifiableMap(new LinkedHashMap<>(outputDemand));
            this.machineItemBudgets=freezeBudgets(machineItemBudgets);
            this.machineFluidBudgets=freezeBudgets(machineFluidBudgets);
            Map<Integer,List<SlotCandidateAllocator.Result>> slots=new LinkedHashMap<>();
            slotInputAllocations.forEach((id,allocations)->slots.put(id,Collections.unmodifiableList(new ArrayList<>(allocations))));
            this.slotInputAllocations=Collections.unmodifiableMap(slots);
            this.slotInputDependencies=Collections.unmodifiableList(new ArrayList<>(slotInputDependencies));
            Map<Integer,Map<String,Long>> items=new LinkedHashMap<>();recipeItems.forEach((id,amounts)->items.put(id,Collections.unmodifiableMap(new LinkedHashMap<>(amounts))));
            this.recipeItems=Collections.unmodifiableMap(items);
        }

        private static Map<String,Set<String>> assignedInputs(Map<Integer,List<SlotCandidateAllocator.Result>> slotInputAllocations,
                List<SlotInputDependency> slotInputDependencies){
            Map<String,Set<String>> assigned=new HashMap<>();
            for(List<SlotCandidateAllocator.Result> allocations:slotInputAllocations.values()){
                for(SlotCandidateAllocator.Result allocation:allocations){
                    allocation.runsBySlot.forEach((slot,uses)->uses.forEach((identity,count)->{
                        if(count>0){assigned.computeIfAbsent(slot,key->new HashSet<>()).add(identity);}
                    }));
                }
            }
            for(SlotInputDependency dependency:slotInputDependencies){
                assigned.computeIfAbsent(dependency.routeNodeId,key->new HashSet<>()).add(dependency.identity);
            }
            return assigned;
        }

        /** 纯试算允许缺少执行证据。逐槽分配冻结后，在首次派发前补核全部实际要运行的配方。 */
        public void verifyBatches(ExecutionPlan plan,SerialRoute route,
                java.util.function.IntFunction<Map<String,String>> frozenInputs)throws SerialRouteRun.NodeFailure{
            if(!missing.isEmpty()){return;}
            // 后续段只含固定投入、固定产率的机器。按最大连续份数核一次，禁止用首段的逐槽冻结替代。
            Map<Integer,Long> later=new LinkedHashMap<>();
            for(Map<Integer,Long> segment:continuation){segment.forEach((id,count)->later.merge(id,count,Math::max));}
            for(Map.Entry<Integer,Long> entry:later.entrySet()){
                int id=entry.getKey();
                try{batch(plan,route,id,entry.getValue(),0,Collections.emptyMap(),Collections.emptyMap());}
                catch(BindingFailure failure){
                    throw new SerialRouteRun.NodeFailure(id,failure.identity,failure.input,failure);
                }catch(RuntimeException failure){throw new SerialRouteRun.NodeFailure(id,failure);}
            }
            if(slotInputAllocations.isEmpty()){return;}
            Map<String,Set<String>> assigned=assignedInputs(slotInputAllocations,slotInputDependencies);
            for(Map.Entry<Integer,Long> entry:runs.entrySet()){
                int id=entry.getKey();
                long demand=outputDemand.getOrDefault(id,0L);
                try{
                    Map<String,String> frozen=frozenInputs.apply(id);
                    if(frozen==null){
                        batch(plan,route,id,entry.getValue(),demand,machineItemBudgets.getOrDefault(id,Collections.emptyMap()),
                                machineFluidBudgets.getOrDefault(id,Collections.emptyMap()),inputFluidCredits,inputFluidIdentities);
                    }else{
                        batchWithSlotInputs(plan,route,id,1L,demand,frozen,assigned);
                    }
                }catch(BindingFailure failure){
                    throw new SerialRouteRun.NodeFailure(failure.recipeNodeId,failure.identity,failure.input,failure);
                }catch(RuntimeException failure){
                    throw new SerialRouteRun.NodeFailure(id,failure);
                }
            }
        }
    }
    private static Map<Integer,Map<String,Map<String,Long>>> freezeBudgets(Map<Integer,Map<String,Map<String,Long>>> budgets){
        Map<Integer,Map<String,Map<String,Long>>> frozen=new LinkedHashMap<>();
        budgets.forEach((id,amounts)->frozen.put(id,freezeItems(amounts)));
        return Collections.unmodifiableMap(frozen);
    }
    private static Map<String,Map<String,Long>> freezeItems(Map<String,Map<String,Long>> amounts){
        Map<String,Map<String,Long>> frozen=new LinkedHashMap<>();
        amounts.forEach((bound,actual)->frozen.put(bound,Collections.unmodifiableMap(new LinkedHashMap<>(actual))));
        return Collections.unmodifiableMap(frozen);
    }
    public static Result calculate(ExecutionPlan plan,SerialRoute route,Map<String,Long> items,Map<String,Long> fluids){
        return calculate(plan,route,items,fluids,EXACT);
    }
    public static Result calculate(ExecutionPlan plan,SerialRoute route,Map<String,Long> items,Map<String,Long> fluids,StockRules rules){
        return calculate(plan,route,items,fluids,rules,Collections.emptyMap());
    }
    public static Result calculate(ExecutionPlan plan,SerialRoute route,Map<String,Long> items,Map<String,Long> fluids,
            StockRules rules,Map<Integer,Long> rootDemandOverrides){
        return calculate(plan,route,items,fluids,rules,rootDemandOverrides,false,true);
    }
    public static Result preflight(ExecutionPlan plan,SerialRoute route,Map<String,Long> items,Map<String,Long> fluids){
        return preflight(plan,route,items,fluids,EXACT,Collections.emptyMap());
    }
    /** 仅做整链缺口与绑定诊断，不返回可派发批次。执行仍由 calculate 核验真实库存和当前配置。 */
    public static Result preflight(ExecutionPlan plan,SerialRoute route,Map<String,Long> items,Map<String,Long> fluids,
            StockRules rules,Map<Integer,Long> rootDemandOverrides){
        return calculate(plan,route,items,fluids,rules,rootDemandOverrides,true,true);
    }
    /** 仅供现场盘点中的工具、载体等占用试算，不可作为最终预检放行依据。 */
    public static Result preflightProjection(ExecutionPlan plan,SerialRoute route,Map<String,Long> items,Map<String,Long> fluids,
            StockRules rules,Map<Integer,Long> rootDemandOverrides){
        return calculate(plan,route,items,fluids,rules,rootDemandOverrides,true,false);
    }
    private static Result calculate(ExecutionPlan plan,SerialRoute route,Map<String,Long> items,Map<String,Long> fluids,
            StockRules rules,Map<Integer,Long> rootDemandOverrides,boolean preflight,boolean verifyOrder){
        if(plan==null||route==null||route.recipes==null){throw new IllegalArgumentException("需要按 NEI 配方分组的配置");}
        route.recipes.verify(plan,route);
        if(rootDemandOverrides==null||rootDemandOverrides.size()>plan.treeRoots.size()){throw new IllegalArgumentException("根目标覆盖规模无效");}
        rootDemandOverrides.forEach((id,count)->{if(!plan.treeRoots.contains(id)||count==null||count<0){throw new IllegalArgumentException("只允许覆盖当前根目标的实际缺量");}});
        Projection projection=new Projection(plan,route,items,fluids,rules);
        Map<Integer,String> unverified=new LinkedHashMap<>();
        if(preflight){projection.unverified=unverified;}
        for(Map.Entry<Integer,Long> root:plan.stockOnlyTargets.entrySet()){
            String item=plan.stockOnlyNodes.get(root.getKey());
            long observed=projection.consumeStockOnly(item,rootDemandOverrides.getOrDefault(root.getKey(),root.getValue()));
            projection.holdRootStock(key(item,false),observed);
        }
        for(Integer root:plan.treeRoots){
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,root);
            if(recipe!=null){projection.need(recipe,rootDemandOverrides.getOrDefault(root,recipe.target),null,null);}
        }
        // 先扣除其它来源可覆盖的余量，仅在整件保留会造成实际流体缺口时才换用已认证候选。
        if(!projection.machineStockClaims.isEmpty()){
            Map<String,Long> spare=new LinkedHashMap<>();
            for(Map.Entry<String,Long> item:items.entrySet()){
                String identity=item.getKey(),fluid=rules.containedFluid(identity);
                if(fluid==null){continue;}
                String resource=key(identity,false);
                long free=projection.observedStock(resource);
                long held=item.getValue()-free;
                if(held<=0){continue;}
                int mb=rules.containedMb(identity);
                long unused=spare.getOrDefault(fluid,projection.observedStock(key(fluid,true)));
                long reserved=Math.max(0L,Math.multiplyExact(held,mb)-rules.excludedMb(identity));
                if(reserved>unused){
                    projection.releaseMachineStock(identity,false,free+ceil(reserved-unused,mb),true);
                    long released=projection.observedStock(resource)-free;
                    reserved=Math.max(0L,reserved-Math.multiplyExact(released,mb));
                }
                spare.put(fluid,Math.max(0L,unused-reserved));
            }
        }
        Map<String,Long> deficits=new LinkedHashMap<>(projection.stockOnlyMissing);
        projection.missing.forEach((key,count)->{
            long shortfall=count-Math.min(count,Math.min(projection.stock.getOrDefault(key,0L),projection.credits.getOrDefault(key,0L)));
            if(shortfall>0){deficits.merge(key,shortfall,Math::addExact);}
        });
        Map<String,Long> onMachine=new HashMap<>();
        projection.inputTanks.claimed.forEach((id,amount)->onMachine.merge(key(projection.inputTanks.identities.get(id),true),amount,Math::addExact));
        List<Missing> missing=new ArrayList<>();deficits.forEach((key,count)->missing.add(new Missing(key.substring(2),key.startsWith("f:"),count,
                Math.addExact(Math.addExact(count,projection.initialStock.getOrDefault(key,0L)),onMachine.getOrDefault(key,0L)))));
        missing.addAll(projection.slotMissing);
        missing.sort(java.util.Comparator.comparing(need->need.fluid||!plan.stockOnlyItem(need.identity)));
        List<Batch> batches=new ArrayList<>();
        Map<Integer,Map<String,Long>> recipeItems=projection.recipeItems();
        Map<Integer,Long> ordered=projection.runs;
        List<Map<Integer,Long>> continuation=Collections.emptyList();
        DependencyFailure dependencyFailure=null;
        List<RecipeCapacityIssue> capacityIssues=new ArrayList<>();
        List<Integer> incidental=missing.isEmpty()||!verifyOrder?Collections.emptyList()
                :new InputOrder(projection,recipeItems).incidental(missing);
        if(preflight){
            Map<String,Set<String>> assigned=Result.assignedInputs(projection.slotInputAllocations,projection.slotInputDependencies);
            for(Missing need:projection.slotMissing){assigned.computeIfAbsent(need.routeNodeId,key->new HashSet<>()).add(need.identity);}
            for(int id:ordered.keySet()){
                try{
                    List<RecipeCapacityIssue> issues=RecipeCapacityIssue.inspect(plan,route,id);
                    capacityIssues.addAll(issues);
                    if(!issues.isEmpty()||unverified.containsKey(id)){continue;}
                    if(projection.slotInputAllocations.containsKey(id)){projection.checkSlotBatch(id,assigned);continue;}
                    batch(plan,route,id,1,projection.outputDemand.getOrDefault(id,0L),
                            projection.machineItemBudgets.getOrDefault(id,Collections.emptyMap()),
                            projection.machineFluidBudgets.getOrDefault(id,Collections.emptyMap()),
                            projection.inputTanks.claimed,projection.inputTanks.identities);
                }catch(IllegalArgumentException|ArithmeticException invalid){unverified.putIfAbsent(id,invalid.getMessage());}
            }
        }
        if(verifyOrder&&(preflight||missing.isEmpty())&&unverified.isEmpty()&&capacityIssues.isEmpty()){
            try{
                // 外部缺口仅在预检的排序副本中补齐。库存占用、下级补料和实际执行都不读取该副本。
                Map<String,Long> initial=new LinkedHashMap<>(projection.initialStock);
                for(Missing need:missing){initial.merge(key(need.identity,need.fluid),need.amount,Math::addExact);}
                InputOrder order=new InputOrder(projection,recipeItems);
                Map<Integer,Long> prefix=order.order(initial);
                if(!preflight){ordered=prefix;continuation=order.continuation;}
            }catch(DependencyFailure failure){
                if(!preflight){throw failure;}
                dependencyFailure=failure;
            }
        }
        if(!preflight&&missing.isEmpty()&&projection.slotInputAllocations.isEmpty()){
            for(Map.Entry<Integer,Long> entry:ordered.entrySet()){
                int id=entry.getKey();
                batches.add(batch(plan,route,id,entry.getValue(),projection.outputDemand.getOrDefault(id,0L),
                        projection.machineItemBudgets.getOrDefault(id,Collections.emptyMap()),
                        projection.machineFluidBudgets.getOrDefault(id,Collections.emptyMap()),
                        projection.inputTanks.claimed,projection.inputTanks.identities));
            }
        }
        Map<String,Long> committed=new LinkedHashMap<>();
        items.forEach((identity,total)->{
            String resource=key(identity,false);
            long consumed=total-projection.observedStock(resource);
            long held=projection.retained.getOrDefault(resource,0L);
            if(consumed>0||held>0){committed.put(identity,total-Math.max(0L,projection.observedStock(resource)-held));}
        });
        Map<String,Long> unassigned=new LinkedHashMap<>(),committedFluids=new LinkedHashMap<>(),retained=new LinkedHashMap<>();
        if(preflight||!missing.isEmpty()){
            for(String resource:projection.initialStock.keySet()){
                long observed=projection.observedStock(resource);
                long free=Math.max(0,observed-projection.retained.getOrDefault(resource,0L));
                long borrowed=Math.min(observed,projection.initialStock.get(resource))-free;
                if(preflight&&borrowed>0){retained.put(resource,borrowed);}
                if(free>0){unassigned.put(resource,free);}
                if(preflight&&resource.startsWith("f:")){
                    long used=projection.initialStock.get(resource)-free;
                    if(used>0){committedFluids.put(resource.substring(2),used);}
                }
            }
        }
        return new Result(committed,ordered,missing,batches,recipeItems,projection.outputDemand,projection.machineItemBudgets,
                projection.machineFluidBudgets,projection.slotInputAllocations,projection.slotInputDependencies,unassigned,
                projection.supplyMissing(missing),committedFluids,capacityIssues,unverified,
                preflight?projection.rootSurplus():Collections.emptyMap(),retained,dependencyFailure,continuation,
                projection.inputTanks,projection.shortageProjection,incidental);
    }
    /** 预览不需要现场库存或容量已齐；只返回零现货时按整树推导的配方次数。 */
    public static Map<Integer,Long> previewRuns(ExecutionPlan plan){
        Map<Integer,Long> result=new LinkedHashMap<>();Map<String,Long> surplus=new LinkedHashMap<>();
        for(Integer root:plan.treeRoots){
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,root);
            if(recipe!=null){preview(plan,recipe,recipe.target,surplus,result,new HashSet<>());}
        }
        return Collections.unmodifiableMap(result);
    }
    private static void preview(ExecutionPlan plan,ExecutionPlan.Node recipe,long amount,Map<String,Long> balance,
            Map<Integer,Long> runs,Set<Integer> visiting){
        String key=key(recipe.output,recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB);long used=Math.min(amount,balance.getOrDefault(key,0L));
        balance.put(key,balance.getOrDefault(key,0L)-used);amount-=used;if(amount==0){return;}
        if(plan.unavailableRecipes.containsKey(recipe.id)){return;}
        if(!visiting.add(recipe.id)){throw new IllegalArgumentException("NEI 配方依赖循环");}
        long count=ceil(amount,recipe.outputPerRun);
        recipe.inputsPerRun.forEach((identity,perRun)->previewMaterial(plan,recipe,identity,false,perRun,count,balance,runs,visiting));
        recipe.fluidInputsMbPerRun.forEach((identity,perRun)->previewMaterial(plan,recipe,identity,true,perRun,count,balance,runs,visiting));
        runs.merge(recipe.id,count,Math::addExact);
        if(!recipe.verifiedChanceOutput){balance.merge(key,Math.multiplyExact(count,recipe.outputPerRun)-amount,Math::addExact);}
        visiting.remove(recipe.id);
    }
    private static void requireProduction(ExecutionPlan plan,int id){
        String reason=plan.unavailableRecipes.get(id);
        if(reason!=null){throw new IllegalArgumentException("配方节点 "+id+"："+reason);}
    }
    /** 罐内现货只属于可直接使用它的输入位置，不得抵扣其它机器或整树目标。 */
    private static final class InputTanks {
        final Map<String,Long> claimed=new LinkedHashMap<>();
        final Map<String,String> identities=new LinkedHashMap<>();
        final Map<Integer,Map<String,Long>> byRecipe=new HashMap<>();
        final Map<Integer,List<SerialRoute.Node>> inputs=new HashMap<>();
        final Map<String,GenericFluidPort.Tank> observed=new HashMap<>();
        final Map<String,Long> used=new HashMap<>();

        InputTanks(SerialRoute route,StockRules rules){
            Map<String,GenericFluidPort.Tank> physical=new HashMap<>();
            for(SerialRoute.Node node:route.nodes){
                if(node.kind!=SerialRoute.Kind.FLUID_INPUT||node.fluid==null||node.identity==null){continue;}
                GenericFluidPort.Tank tank=rules.inputTank(node);
                if(tank==null){continue;}
                SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
                if(group==null){continue;}
                GenericFluidPort.Tank prior=physical.putIfAbsent(node.fluid.physicalOwnerId(),tank);
                if(prior!=null&&(prior.amountMb!=tank.amountMb||prior.capacityMb!=tank.capacityMb
                        ||!java.util.Objects.equals(prior.identity,tank.identity))){
                    throw new BindingFailure(group.recipeNodeId,node.identity,true,"同一输入罐的现场液量、容量或身份不一致");
                }
                if(tank.amountMb==0){continue;}
                SerialRecipeConfiguration.Capacity capacity=group.capacities.get(inputCapacityKey(node,tank.identity));
                if(capacity==null||!capacity.fluid||capacity.tankCapacity!=tank.capacityMb){continue;}
                observed.put(node.id,tank);
                inputs.computeIfAbsent(group.recipeNodeId,ignored->new ArrayList<>()).add(node);
            }
        }
        long available(int recipe,String bound,String actual){
            return query(recipe,bound,actual,Long.MAX_VALUE,false);
        }
        long claim(int recipe,String bound,String actual,long maximum){
            return query(recipe,bound,actual,maximum,true);
        }
        private long query(int recipe,String bound,String actual,long maximum,boolean reserve){
            if(maximum==0||!inputs.containsKey(recipe)){return 0;}
            Set<String> seen=new HashSet<>();
            long total=0;
            for(SerialRoute.Node node:inputs.get(recipe)){
                GenericFluidPort.Tank tank=observed.get(node.id);
                String physical=node.fluid.physicalOwnerId();
                if(!node.identity.equals(bound)||!actual.equals(tank.identity)||!seen.add(physical)){continue;}
                long take=Math.min(maximum-total,tank.amountMb-used.getOrDefault(physical,0L));
                if(take<=0){continue;}
                if(reserve){
                    used.merge(physical,take,Math::addExact);
                    claimed.merge(node.id,take,Math::addExact);
                    identities.put(node.id,actual);
                    byRecipe.computeIfAbsent(recipe,ignored->new HashMap<>()).merge(actual,take,Math::addExact);
                }
                total+=take;
                if(total==maximum){break;}
            }
            return total;
        }
        /** 共享库存被更严格的配方借回时，原位部分只归还原罐，不得凭空变成另一台机器的来源。 */
        void release(int recipe,String bound,String actual,long amount){
            List<SerialRoute.Node> nodes=inputs.get(recipe);
            for(int i=nodes.size()-1;i>=0&&amount>0;i--){
                SerialRoute.Node node=nodes.get(i);
                if(!bound.equals(node.identity)||!actual.equals(identities.get(node.id))){continue;}
                long before=claimed.get(node.id),returned=Math.min(before,amount);
                if(returned==before){claimed.remove(node.id);identities.remove(node.id);}
                else{claimed.put(node.id,before-returned);}
                used.merge(node.fluid.physicalOwnerId(),-returned,Math::addExact);
                byRecipe.get(recipe).merge(actual,-returned,Math::addExact);
                amount-=returned;
            }
            if(amount!=0){throw new IllegalStateException("原位流体抵扣额不足以撤销本次分配");}
        }
        long reserved(int recipe,String actual){
            return byRecipe.getOrDefault(recipe,Collections.emptyMap()).getOrDefault(actual,0L);
        }
    }

    private static final class Projection {
        Map<Integer,String> unverified;
        final ExecutionPlan plan;final SerialRoute route;
        final Map<String,Long> stock=new LinkedHashMap<>(),initialStock=new LinkedHashMap<>(),missing=new LinkedHashMap<>(),credits=new LinkedHashMap<>();
        final Map<String,Long> stockOnlyMissing=new LinkedHashMap<>();
        final Map<String,Long> retained=new LinkedHashMap<>();
        final Map<Integer,Long> runs=new LinkedHashMap<>();final Set<Integer> visiting=new HashSet<>();
        final Set<Integer> shortageProjection=new HashSet<>();
        final Map<String,Long> rootStock=new LinkedHashMap<>();
        final Map<Integer,Long> outputDemand=new LinkedHashMap<>();
        final Map<String,List<StockClaim>> claims=new LinkedHashMap<>();
        final StockRules rules;
        final InputTanks inputTanks;
        final ClaimsAllocator claimsAllocator=new ClaimsAllocator();
        final Map<Integer,Map<String,Long>> futureItems=new LinkedHashMap<>();
        final Map<Integer,List<Ingredient>> plannedGrids=new LinkedHashMap<>();
        final Map<Integer,Map<String,Map<String,Long>>> machineItemBudgets=new LinkedHashMap<>();
        final Map<Integer,Map<String,Map<String,Long>>> machineFluidBudgets=new LinkedHashMap<>();
        final Map<Integer,List<SlotCandidateAllocator.Result>> slotInputAllocations=new LinkedHashMap<>();
        final List<SlotInputDependency> slotInputDependencies=new ArrayList<>();
        final Map<Integer,Map<String,Long>> producerCredits=new LinkedHashMap<>();
        final List<Missing> slotMissing=new ArrayList<>();
        final Map<String,Map<String,Long>> byConsumer=new LinkedHashMap<>();
        final Map<Integer,Map<String,List<String>>> machineCandidates=new LinkedHashMap<>();
        final Map<Integer,Map<String,List<String>>> fluidCandidates=new LinkedHashMap<>();
        final Map<String,List<MachineStockClaim>> machineStockClaims=new LinkedHashMap<>();
        int work,stockSwapWork,machineStockClaimCount,producerProbeWork;
        boolean projectingShortage;
        Projection(ExecutionPlan plan,SerialRoute route,Map<String,Long> items,Map<String,Long> fluids,StockRules rules){
            this.plan=plan;this.route=route;this.rules=rules;
            inputTanks=new InputTanks(route,rules);
            addStock(items,false);addStock(fluids,true);initialStock.putAll(stock);
        }
        void addStock(Map<String,Long> source,boolean fluid){
            if(source==null||source.size()>16384){throw new IllegalArgumentException("现场库存缺失或规模超限");}
            source.forEach((identity,count)->{TaskConfiguration.text(identity);if(count==null||count<0){throw new IllegalArgumentException("现场库存数量无效");}stock.put(key(identity,fluid),count);});
        }
        void recordMissing(ExecutionPlan.Node owner,String bound,String identity,boolean fluid,long amount){
            String resource=key(identity,fluid);
            missing.merge(resource,amount,Math::addExact);
            if(owner==null){return;}
            SerialRecipeConfiguration.Group group=route.recipes.group(owner.id);
            for(SerialRoute.Node node:route.nodes){
                if(group.nodeIds.contains(node.id)&&(node.kind.input()&&node.kind.fluid()==fluid&&bound.equals(node.identity)
                        ||!fluid&&node.kind.craft()&&Integer.valueOf(owner.id).equals(node.craftRecipeNodeId()))){
                    byConsumer.computeIfAbsent(resource,ignored->new LinkedHashMap<>())
                            .merge(SerialRecipeConfiguration.inputHead(node,group),amount,Math::addExact);
                    break;
                }
            }
        }
        /** 原计划仍按身份汇总。链接只为当前消费槽补产，避免把某一分支的候选套到其他分支。 */
        List<Missing> supplyMissing(List<Missing> deficits){
            List<Missing> rows=new ArrayList<>();
            for(Missing absent:deficits){
                String resource=key(absent.identity,absent.fluid);
                Map<String,Long> portions=byConsumer.get(resource);
                if(absent.routeNodeId!=null||portions==null||stockOnlyMissing.containsKey(resource)){
                    rows.add(absent);continue;
                }
                long left=absent.amount;
                for(Map.Entry<String,Long> portion:portions.entrySet()){
                    long count=Math.min(left,portion.getValue());
                    rows.add(new Missing(absent.identity,absent.fluid,count,absent.required,portion.getKey()));
                    left-=count;
                    if(left==0){break;}
                }
                if(left>0){rows.add(new Missing(absent.identity,absent.fluid,left,absent.required));}
            }
            return rows;
        }
        void need(ExecutionPlan.Node recipe,long amount,ExecutionPlan.Node owner,String bound){
            boolean fluid=recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
            SerialRecipeConfiguration.Group group=route.recipes.group(recipe.id);
            boolean unavailable=plan.unavailableRecipes.containsKey(recipe.id);
            List<String> outputs=!unavailable&&!fluid
                    ?recipe.verifiedOutputAlternatives:Collections.singletonList(recipe.output);
            for(String identity:outputs){releaseMachineStock(identity,fluid,amount,false);}
            for(String identity:outputs){
                if(amount==0){break;}
                String resource=key(identity,fluid);
                long observed=owner==null?observedStock(resource):0;
                long before=amount;amount=consume(identity,fluid,amount);long taken=before-amount;
                if(owner==null){holdRootStock(resource,Math.min(observed,taken));}
                if(!unavailable&&group!=null&&!group.nodeIds.isEmpty()&&taken>0){
                    claims.computeIfAbsent(key(identity,fluid),ignored->new ArrayList<>()).add(new StockClaim(recipe,taken));
                }
            }
            if(amount==0){return;}
            if(group==null||group.nodeIds.isEmpty()){
                if(!fluid){
                    for(String identity:outputs){
                        if(amount==0){break;}
                        ensureNoProjectedCreditClaim(key(identity,false));
                        GridAllocation reserved=claimsAllocator.reserve(stock,identity,amount);
                        reserved.after.forEach((resource,total)->{spentCredit(resource,stock.getOrDefault(resource,0L)-total);stock.put(resource,total);});
                        amount=reserved.missing.getOrDefault(identity,0L);
                    }
                }
                for(String identity:outputs){if(amount==0){break;}amount=reclaim(identity,fluid,amount);}
                if(amount>0){recordMissing(owner,bound,recipe.output,fluid,amount);}return;
            }
            // 先让有生产能力的已配置分支归还同一物品的现货，未解析分支本身不可承诺补做。
            if(unavailable){amount=reclaim(recipe.output,fluid,amount);}
            if(amount>0){produce(recipe,amount);}
        }
        void holdRootStock(String resource,long observed){
            if(observed>0){rootStock.merge(resource,observed,Math::addExact);}
        }
        void produce(ExecutionPlan.Node recipe,long amount){
            if(projectingShortage){shortageProjection.add(recipe.id);}
            if(unverified!=null&&plan.unavailableRecipes.containsKey(recipe.id)){
                unverified.putIfAbsent(recipe.id,plan.unavailableRecipes.get(recipe.id));return;
            }
            requireProduction(plan,recipe.id);
            boolean fluid=recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
            if(++work>8192||!visiting.add(recipe.id)){throw new IllegalArgumentException("全树需求超限或出现依赖循环");}
            SerialRecipeConfiguration.Group group=route.recipes.group(recipe.id);
            if(recipe.verifiedChanceOutput){outputDemand.merge(recipe.id,amount,Math::addExact);}
            long count=ceil(amount,recipe.outputPerRun);
            Map<String,Long> heldTools=new LinkedHashMap<>();
            List<Ingredient> grid=rules.ingredients(recipe.id);
            boolean hasSlotInputs;
            try{hasSlotInputs=grid.isEmpty()&&allocateSlotInputs(recipe,group,count,heldTools);}
            catch(BindingFailure invalid){
                if(unverified==null||invalid.recipeNodeId!=recipe.id||slotInputAllocations.containsKey(recipe.id)){throw invalid;}
                // 只有在本节点尚未认领库存时才可跳过。该分支不生成余量或副产物承诺。
                unverified.putIfAbsent(recipe.id,invalid.getMessage());
                runs.merge(recipe.id,count,Math::addExact);visiting.remove(recipe.id);return;
            }
            if(grid.isEmpty()){
                if(!hasSlotInputs){
                    Map<String,List<String>> candidates=machineCandidates.computeIfAbsent(recipe.id,
                            ignored->approvedMachineAlternatives(recipe,group,route.nodes));
                    recipe.inputsPerRun.forEach((identity,perRun)->{
                        List<String> alternatives=candidates.get(identity);
                        if(alternatives==null){material(recipe,identity,identity,false,perRun,count,heldTools,rules);}
                        else{machineMaterial(recipe,identity,false,perRun,count,alternatives,heldTools);}
                    });
                }
            }
            else{materialGrid(recipe,count,grid,heldTools);}
            if(!hasSlotInputs){
                Map<String,List<String>> fluids=fluidCandidates.computeIfAbsent(recipe.id,
                        ignored->approvedFluidAlternatives(recipe,group,route.nodes));
                recipe.fluidInputsMbPerRun.forEach((identity,perRun)->{
                    List<String> candidates=fluids.get(identity);
                    if(candidates==null){material(recipe,identity,identity,true,perRun,count,heldTools,rules);}
                    else{machineMaterial(recipe,identity,true,perRun,count,candidates,heldTools);}
                });
            }
            heldTools.forEach((identity,held)->{
                retained.merge(identity,held,Math::max);
                stock.merge(identity,held,Math::addExact);
            });
            rules.borrowedCatalysts(recipe).forEach((identity,held)->retained.merge(key(identity,false),held,Math::max));
            runs.merge(recipe.id,count,Math::addExact);
            if(!recipe.verifiedChanceOutput&&recipe.verifiedOutputAlternatives.size()==1){
                long extra=Math.multiplyExact(count,recipe.outputPerRun)-amount;
                String resource=key(recipe.output,fluid);
                stock.merge(resource,extra,Math::addExact);credits.merge(resource,extra,Math::addExact);
                if(extra>0){producerCredits.computeIfAbsent(recipe.id,ignored->new LinkedHashMap<>()).merge(resource,extra,Math::addExact);}
            }
            Map<String,Long> collected=allOutputs(recipe,route,group);
            collected.forEach((identity,perRun)->{
                if(!identity.equals(key(recipe.output,fluid))){
                    long total=Math.multiplyExact(count,perRun);stock.merge(identity,total,Math::addExact);credits.merge(identity,total,Math::addExact);
                    producerCredits.computeIfAbsent(recipe.id,ignored->new LinkedHashMap<>()).merge(identity,total,Math::addExact);
                }
            });
            visiting.remove(recipe.id);
        }
        boolean allocateSlotInputs(ExecutionPlan.Node recipe,SerialRecipeConfiguration.Group group,long count,Map<String,Long> heldTools){
            List<SerialRecipeConfiguration.SlotCandidates> configured=new ArrayList<>();
            for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
                if(slot.recipeNodeId==recipe.id&&slot.input){configured.add(slot);}
            }
            if(configured.isEmpty()){return false;}
            verifySlotInputAmounts(recipe,group,route);
            Map<String,SerialRecipeConfiguration.SlotCandidates> byNode=new LinkedHashMap<>();
            for(SerialRecipeConfiguration.SlotCandidates slot:configured){byNode.put(slot.routeNodeId,slot);}
            List<SerialRecipeConfiguration.SlotCandidates> slots=new ArrayList<>();
            Map<String,Long> requested=new LinkedHashMap<>();
            for(SerialRoute.Node node:route.nodes){
                if(!group.nodeIds.contains(node.id)||!node.kind.input()||node.identity==null||node.amount<1){continue;}
                SerialRecipeConfiguration.SlotCandidates slot=byNode.get(node.id);
                if(slot==null){
                    SerialRecipeConfiguration.Candidate legacy=new SerialRecipeConfiguration.Candidate(node.kind.fluid(),
                            node.identity,node.amount,"LEGACY",true);
                    slot=new SerialRecipeConfiguration.SlotCandidates(recipe.id,node.id,true,node.kind.fluid(),node.item,node.fluid,
                            Collections.singletonList(legacy));
                }
                slots.add(usableSlot(recipe,group,node,slot,unverified!=null));requested.put(node.id,count);
            }
            if(slots.isEmpty()){return false;}
            Map<String,Long> items=observedInventory(false),fluids=observedInventory(true);
            SlotCandidateAllocator.Result allocation=SlotCandidateAllocator.allocate(slots,requested,items,fluids,200000);
            slotInputAllocations.computeIfAbsent(recipe.id,ignored->new ArrayList<>()).add(allocation);
            applySlotAllocation(recipe,slots,allocation,heldTools);
            Map<Integer,List<SlotInputDependency>> dependencies=new LinkedHashMap<>();
            Set<Integer> shortageSources=new HashSet<>();
            for(SerialRecipeConfiguration.SlotCandidates slot:slots){
                long missingRuns=allocation.missingRuns(slot.routeNodeId);
                if(missingRuns<1){continue;}
                Map<String,Long> use=allocation.runsBySlot.getOrDefault(slot.routeNodeId,Collections.emptyMap());
                String identity=use.size()==1?use.keySet().iterator().next()
                        :(slot.candidates.isEmpty()?nodeIdentity(group,slot.routeNodeId):slot.candidates.get(0).identity);
                SerialRecipeConfiguration.Candidate candidate=null;
                for(SerialRecipeConfiguration.Candidate value:slot.candidates){if(value.identity.equals(identity)){candidate=value;break;}}
                ExecutionPlan.Node producer=candidate==null?null:producerForCandidate(recipe,identity,slot.fluid);
                long needed=candidate==null?0:candidate.consumed?Math.multiplyExact(candidate.amount,missingRuns):candidate.amount;
                long debt=producer==null||candidate==null?needed:producerOutputDebt(producer,identity,slot.fluid,needed);
                // 试算只用于择优。没有可立即生产的候选时，仍沿首个已配置来源汇总需求，
                // 由正式核算抵扣现货、合并批次并把缺口交给真正消费底料的槽。
                boolean feasible=producer!=null&&(debt==0||producerInputsAvailable(producer,debt));
                if(!feasible){
                    for(SerialRecipeConfiguration.Candidate option:slot.candidates){
                        if(option==candidate){continue;}
                        ExecutionPlan.Node optionProducer=producerForCandidate(recipe,option.identity,option.fluid);
                        if(optionProducer==null){continue;}
                        long optionNeed=option.consumed?Math.multiplyExact(option.amount,missingRuns):option.amount;
                        long optionDebt=producerOutputDebt(optionProducer,option.identity,option.fluid,optionNeed);
                        feasible=optionDebt==0||producerInputsAvailable(optionProducer,optionDebt);
                        if(producer==null||feasible){producer=optionProducer;candidate=option;identity=option.identity;}
                        if(feasible){break;}
                    }
                }
                SerialRoute.Node node=routeNode(slot.routeNodeId);
                boolean fluid=slot.fluid;
                long unit=candidate==null?Math.max(1,node==null?1:node.amount):candidate.amount;
                long amount=candidate!=null&&!candidate.consumed?unit:Math.multiplyExact(unit,missingRuns);
                long required=candidate!=null&&!candidate.consumed?unit:Math.multiplyExact(unit,count);
                if(producer==null||candidate==null){
                    // 只抵扣同一身份的真实余量，不能拼接不同候选的零头或重复分给下一个缺口。
                    if(candidate!=null&&candidate.consumed){
                        String resource=key(identity,fluid);
                        long available=Math.min(amount,observedStock(resource));
                        if(available>0){stock.put(resource,stock.get(resource)-available);amount-=available;}
                    }
                    if(amount>0){
                        if(!hasConfiguredCandidateSource(recipe,slot)){
                            slotMissing.add(new Missing(identity,fluid,amount,required,slot.routeNodeId));
                        }else{
                            String reason="无法核实逐槽上游的产出绑定或来源份额："+slot.routeNodeId;
                            if(unverified==null){throw new BindingFailure(recipe.id,identity,true,reason);}
                            unverified.putIfAbsent(recipe.id,reason);
                        }
                    }
                    continue;
                }
                SlotInputDependency dependency=new SlotInputDependency(recipe.id,slot.routeNodeId,candidate.identity,
                        candidate.fluid,candidate.consumed,producer.id,amount,required);
                dependencies.computeIfAbsent(producer.id,ignored->new ArrayList<>()).add(dependency);
                if(!feasible){shortageSources.add(producer.id);}
            }
            for(Map.Entry<Integer,List<SlotInputDependency>> entry:dependencies.entrySet()){
                long total=0;for(SlotInputDependency dependency:entry.getValue()){total=Math.addExact(total,dependency.amount);}
                ExecutionPlan.Node producer=SerialRecipeConfiguration.recipe(plan,entry.getKey());
                boolean previous=projectingShortage;
                projectingShortage|=shortageSources.contains(producer.id);
                try{needExactProducerOutput(producer,entry.getValue().get(0).identity,entry.getValue().get(0).fluid,total);}
                finally{projectingShortage=previous;}
                for(SlotInputDependency dependency:entry.getValue()){
                    slotInputDependencies.add(dependency);
                    if(!dependency.consumed){heldTools.merge(key(dependency.identity,dependency.fluid),dependency.amount,Math::addExact);}
                }
            }
            return true;
        }
        ExecutionPlan.Node producerForCandidate(ExecutionPlan.Node recipe,String identity,boolean fluid){
            ExecutionPlan.Node match=null;
            for(Integer dependency:recipe.dependencies){
                ExecutionPlan.Node producer=SerialRecipeConfiguration.recipe(plan,dependency);
                if(producer==null||!producer.output.equals(identity)
                        ||(producer.outputKind==ExecutionPlan.OutputKind.FLUID_MB)!=fluid
                        ||!plan.unavailableRecipes.containsKey(dependency)
                                &&producer.verifiedOutputAlternatives.size()!=1){continue;}
                if(match!=null){return null;}match=producer;
            }
            if(match==null){return null;}
            SerialRecipeConfiguration.Group producerGroup=route.recipes.group(match.id);
            if(producerGroup==null||producerGroup.nodeIds.isEmpty()){return null;}
            if(plan.unavailableRecipes.containsKey(match.id)){return match;}
            return allOutputs(match,route,producerGroup).containsKey(key(identity,fluid))?match:null;
        }
        /** 有本地生产配置但无法定位唯一可用来源，不能把它当成没有生产配置的原料。 */
        boolean hasConfiguredCandidateSource(ExecutionPlan.Node recipe,SerialRecipeConfiguration.SlotCandidates slot){
            for(int id:recipe.dependencies){
                SerialRecipeConfiguration.Group group=route.recipes.group(id);
                if(group==null||group.nodeIds.isEmpty()){continue;}
                ExecutionPlan.Node producer=SerialRecipeConfiguration.recipe(plan,id);
                if(producer!=null&&(producer.outputKind==ExecutionPlan.OutputKind.FLUID_MB)==slot.fluid
                        &&(slot.fluid||!plan.stockOnlyItem(producer.output))
                        &&slot.candidates.stream().anyMatch(option->option.identity.equals(producer.output))){return true;}
            }
            return false;
        }
        boolean producerInputsAvailable(ExecutionPlan.Node producer,long outputAmount){
            ProbeInventory inventory=new ProbeInventory(observedInventory(false),observedInventory(true),producerCredits);
            int[] workProbe={producerProbeWork};
            boolean available=probeProducer(producer,outputAmount,inventory,new HashSet<>(),workProbe);
            producerProbeWork=workProbe[0];return available;
        }
        boolean probeProducer(ExecutionPlan.Node producer,long outputAmount,ProbeInventory inventory,
                Set<Integer> visitingProbe,int[] workProbe){
            if(++workProbe[0]>8192||producer==null){return false;}
            if(plan.unavailableRecipes.containsKey(producer.id)){return false;}
            if(!visitingProbe.add(producer.id)){return false;}
            try{
                SerialRecipeConfiguration.Group group=route.recipes.group(producer.id);
                if(group==null||group.nodeIds.isEmpty()){return false;}
                long count=ceil(outputAmount,producer.outputPerRun);
                Map<String,Long> heldItems=new LinkedHashMap<>(),heldFluids=new LinkedHashMap<>();
                List<SerialRecipeConfiguration.SlotCandidates> slots=new ArrayList<>();
                Map<String,Long> requested=new LinkedHashMap<>();
                boolean craft=false;
                for(String nodeId:group.nodeIds){
                    SerialRoute.Node node=routeNode(nodeId);
                    if(node==null){continue;}
                    if(node.kind.craft()){craft=true;continue;}
                    if(!node.kind.input()){continue;}
                    SerialRecipeConfiguration.SlotCandidates configured=null;
                    for(SerialRecipeConfiguration.SlotCandidates value:route.recipes.slotCandidates){
                        if(value.recipeNodeId==producer.id&&value.input&&value.routeNodeId.equals(nodeId)){configured=value;break;}
                    }
                    if(configured==null){
                        if(node.identity==null||node.amount<1){return false;}
                        SerialRecipeConfiguration.Candidate legacy=new SerialRecipeConfiguration.Candidate(
                                node.kind.fluid(),node.identity,node.amount,"LEGACY",true);
                        configured=new SerialRecipeConfiguration.SlotCandidates(producer.id,nodeId,true,node.kind.fluid(),
                                node.item,node.fluid,Collections.singletonList(legacy));
                    }
                    try{slots.add(usableSlot(producer,group,node,configured));}
                    catch(BindingFailure unavailable){return false;}
                    requested.put(nodeId,count);
                }
                if(craft){
                    if(!slots.isEmpty()||!producer.fluidInputsMbPerRun.isEmpty()
                            ||!probeCraftInputs(producer,count,inventory,heldItems,visitingProbe,workProbe)){return false;}
                }else if(slots.isEmpty()&&(!producer.inputsPerRun.isEmpty()||!producer.fluidInputsMbPerRun.isEmpty())){return false;}
                if(!slots.isEmpty()){
                    SlotCandidateAllocator.Result allocation=SlotCandidateAllocator.allocate(slots,requested,
                            inventory.items,inventory.fluids,200000);
                    if(allocation.workUnits>8192-workProbe[0]){return false;}
                    workProbe[0]+=Math.toIntExact(allocation.workUnits);
                    for(Map.Entry<String,Long> reserved:allocation.reservedItems.entrySet()){
                        if(!subtractProbeStock(inventory.items,reserved.getKey(),reserved.getValue())){return false;}
                    }
                    for(Map.Entry<String,Long> reserved:allocation.reservedFluids.entrySet()){
                        if(!subtractProbeStock(inventory.fluids,reserved.getKey(),reserved.getValue())){return false;}
                    }
                    for(SerialRecipeConfiguration.SlotCandidates slot:slots){
                        Map<String,Long> uses=allocation.runsBySlot.getOrDefault(slot.routeNodeId,Collections.emptyMap());
                        SerialRecipeConfiguration.Candidate selected=null;
                        for(Map.Entry<String,Long> use:uses.entrySet()){
                            String identity=use.getKey();
                            SerialRecipeConfiguration.Candidate used=null;
                            for(SerialRecipeConfiguration.Candidate option:slot.candidates){
                                if(option.identity.equals(identity)){used=option;break;}
                            }
                            if(used==null){return false;}
                            if(!used.consumed){(used.fluid?heldFluids:heldItems).merge(used.identity,used.amount,Math::addExact);}
                            if(uses.size()==1){selected=used;}
                        }
                        long missingRuns=allocation.missingRuns(slot.routeNodeId);
                        if(missingRuns<1){continue;}
                        // 与正式分配一致，优先补已用身份，未分配的批次仍可回退到同槽其它候选。
                        List<SerialRecipeConfiguration.Candidate> choices=slot.candidates;
                        if(selected!=null&&choices.get(0)!=selected){
                            choices=new ArrayList<>(slot.candidates);
                            choices.remove(selected);
                            choices.add(0,selected);
                        }
                        boolean supplied=false;
                        for(SerialRecipeConfiguration.Candidate option:choices){
                            if(++workProbe[0]>8192){return false;}
                            if(probeCandidateInput(producer,option,missingRuns,inventory,visitingProbe,workProbe)){
                                if(!option.consumed){(option.fluid?heldFluids:heldItems).merge(option.identity,option.amount,Math::addExact);}
                                supplied=true;break;
                            }
                        }
                        if(!supplied){return false;}
                    }
                }
                heldItems.forEach((identity,amount)->inventory.items.merge(identity,amount,Math::addExact));
                heldFluids.forEach((identity,amount)->inventory.fluids.merge(identity,amount,Math::addExact));
                boolean fluid=producer.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
                long proven=producer.verifiedChanceOutput?outputAmount:Math.multiplyExact(count,producer.outputPerRun);
                inventory.producerCredits.computeIfAbsent(producer.id,ignored->new LinkedHashMap<>())
                        .merge(key(producer.output,fluid),proven,Math::addExact);
                return true;
            }finally{visitingProbe.remove(producer.id);}
        }
        boolean probeCraftInputs(ExecutionPlan.Node recipe,long count,ProbeInventory inventory,Map<String,Long> held,
                Set<Integer> visitingProbe,int[] workProbe){
            List<Ingredient> grid=rules.ingredients(recipe.id);
            if(grid.isEmpty()){
                for(Map.Entry<String,Long> input:recipe.inputsPerRun.entrySet()){
                    boolean consumed=!rules.reusable(recipe.id,input.getKey(),input.getKey());
                    SerialRecipeConfiguration.Candidate exact=new SerialRecipeConfiguration.Candidate(
                            false,input.getKey(),input.getValue(),"LEGACY",consumed);
                    if(++workProbe[0]>8192||!probeCandidateInput(recipe,exact,count,inventory,visitingProbe,workProbe)){return false;}
                    if(!consumed){held.merge(exact.identity,exact.amount,Math::addExact);}
                }
                return true;
            }
            Map<String,Long> observed=new LinkedHashMap<>();
            inventory.items.forEach((id,amount)->observed.put(key(id,false),amount));
            workProbe[0]+=observed.size();
            List<Ingredient> cells=new ArrayList<>();
            for(Ingredient cell:grid){
                workProbe[0]+=cell.candidates.size();
                // 保持正式工作台对只能用现货的物品的限制。
                cells.add(plan.stockOnlyItem(cell.required)
                        ?new Ingredient(cell.required,Collections.singleton(cell.required),cell.reusable):cell);
            }
            if(workProbe[0]>8192){return false;}
            GridAllocation allocated;
            try{
                validateGrid(recipe,cells);
                allocated=allocateGrid(observed,rules.selectTools(recipe.id,cells,count,Collections.unmodifiableMap(observed)),count);
            }
            catch(IllegalArgumentException invalid){return false;}
            // 工作台原生格只能用本次观察到的库存证实可立即制作。
            if(!allocated.missing.isEmpty()){return false;}
            allocated.after.forEach((id,amount)->inventory.items.put(id.substring(2),amount));
            allocated.heldTools.forEach((id,amount)->held.merge(id.substring(2),amount,Math::addExact));
            return true;
        }
        boolean probeCandidateInput(ExecutionPlan.Node consumer,SerialRecipeConfiguration.Candidate candidate,
                long missingRuns,ProbeInventory inventory,Set<Integer> visitingProbe,int[] workProbe){
            long required=candidate.consumed?Math.multiplyExact(candidate.amount,missingRuns):candidate.amount;
            Map<String,Long> available=candidate.fluid?inventory.fluids:inventory.items;
            long observed=available.getOrDefault(candidate.identity,0L);
            ExecutionPlan.Node source=producerForCandidate(consumer,candidate.identity,candidate.fluid);
            String resource=key(candidate.identity,candidate.fluid);
            Map<String,Long> sourceCredits=source==null?Collections.emptyMap()
                    :inventory.producerCredits.getOrDefault(source.id,Collections.emptyMap());
            long credited=sourceCredits.getOrDefault(resource,0L),immediate=Math.addExact(observed,credited);
            if(immediate>=required){
                long fromCredit=Math.min(credited,required);
                if(fromCredit>0){sourceCredits.put(resource,credited-fromCredit);}
                long fromObserved=required-fromCredit;
                if(fromObserved>0){available.put(candidate.identity,observed-fromObserved);}
                return true;
            }
            if(source==null){return false;}
            ProbeInventory branch=inventory.copy();
            if(!probeProducer(source,required-immediate,branch,visitingProbe,workProbe)){return false;}
            Map<String,Long> branchCredits=branch.producerCredits.getOrDefault(source.id,Collections.emptyMap());
            Map<String,Long> branchAvailable=candidate.fluid?branch.fluids:branch.items;
            long newCredit=branchCredits.getOrDefault(resource,0L),newObserved=branchAvailable.getOrDefault(candidate.identity,0L);
            if(Math.addExact(newCredit,newObserved)<required){return false;}
            long fromCredit=Math.min(newCredit,required);
            if(fromCredit>0){branchCredits.put(resource,newCredit-fromCredit);}
            long fromObserved=required-fromCredit;
            if(fromObserved>0){branchAvailable.put(candidate.identity,newObserved-fromObserved);}
            inventory.replace(branch);return true;
        }
        boolean subtractProbeStock(Map<String,Long> inventory,String resource,long amount){
            if(resource.length()<3||(resource.charAt(0)!='i'&&resource.charAt(0)!='f')||resource.charAt(1)!=':'){return false;}
            String identity=resource.substring(2);long available=inventory.getOrDefault(identity,0L);
            if(available<amount){return false;}
            inventory.put(identity,available-amount);return true;
        }
        void needExactProducerOutput(ExecutionPlan.Node producer,String identity,boolean fluid,long amount){
            String resource=key(identity,fluid);
            Map<String,Long> sourceCredits=producerCredits.getOrDefault(producer.id,Collections.emptyMap());
            long sourceCredit=sourceCredits.getOrDefault(resource,0L),credited=Math.min(amount,sourceCredit);
            if(credited>0){
                stock.put(resource,stock.getOrDefault(resource,0L)-credited);
                credits.put(resource,credits.getOrDefault(resource,0L)-credited);
                sourceCredits.put(resource,sourceCredit-credited);
            }
            long remaining=amount-credited;
            long observed=Math.max(0,stock.getOrDefault(resource,0L)-credits.getOrDefault(resource,0L));
            long fromObserved=Math.min(remaining,observed);
            if(fromObserved>0){stock.put(resource,stock.get(resource)-fromObserved);}
            remaining-=fromObserved;
            if(remaining>0){produce(producer,remaining);}
        }
        long producerOutputDebt(ExecutionPlan.Node producer,String identity,boolean fluid,long amount){
            String resource=key(identity,fluid);
            long credit=producerCredits.getOrDefault(producer.id,Collections.emptyMap()).getOrDefault(resource,0L);
            long observed=observedStock(resource);
            return Math.max(0L,amount-Math.addExact(credit,observed));
        }
        Map<String,Long> observedInventory(boolean fluid){
            Map<String,Long> result=new LinkedHashMap<>();
            stock.forEach((resource,count)->{
                if(resource.startsWith(fluid?"f:":"i:")){
                    long observed=Math.max(0,count-credits.getOrDefault(resource,0L));
                    if(observed>0){result.put(resource.substring(2),observed);}
                }
            });
            return result;
        }
        void applySlotAllocation(ExecutionPlan.Node recipe,List<SerialRecipeConfiguration.SlotCandidates> slots,
                SlotCandidateAllocator.Result allocation,Map<String,Long> heldTools){
            for(SerialRecipeConfiguration.SlotCandidates slot:slots){
                Map<String,Long> uses=allocation.runsBySlot.getOrDefault(slot.routeNodeId,Collections.emptyMap());
                if(uses.isEmpty()){continue;}
                for(Map.Entry<String,Long> use:uses.entrySet()){
                    String identity=use.getKey();long runs=use.getValue();
                    SerialRecipeConfiguration.Candidate candidate=null;
                    for(SerialRecipeConfiguration.Candidate value:slot.candidates){if(value.identity.equals(identity)){candidate=value;break;}}
                    if(candidate==null){throw new IllegalArgumentException("槽级分配引用了未配置候选");}
                    long reserved=candidate.consumed?Math.multiplyExact(runs,candidate.amount):candidate.amount;
                    String resource=key(identity,candidate.fluid);
                    if(candidate.fluid||plan.stockOnlyItem(identity)){
                        long observed=candidate.fluid?stock.getOrDefault(resource,0L)-credits.getOrDefault(resource,0L):observedStock(resource);
                        if(observed<reserved){throw new IllegalArgumentException("槽级候选现货在规划期间已变化");}
                        if(plan.stockOnlyItem(identity)){consumeStockOnly(identity,reserved);}
                        else{stock.put(resource,stock.get(resource)-reserved);}
                    }else{
                        long observed=observedStock(resource);
                        if(observed<reserved){throw new IllegalArgumentException("槽级候选现货在规划期间已变化");}
                        stock.put(resource,stock.get(resource)-reserved);
                    }
                    if(candidate.consumed&&!candidate.fluid){addFuture(recipe.id,identity,reserved);}
                    if(!candidate.consumed){heldTools.merge(resource,reserved,Math::addExact);}
                }
            }
        }
        SerialRoute.Node routeNode(String id){for(SerialRoute.Node node:route.nodes){if(node.id.equals(id)){return node;}}return null;}
        String nodeIdentity(SerialRecipeConfiguration.Group group,String id){
            SerialRoute.Node node=routeNode(id);return node==null||node.identity==null?"unconfigured-slot":node.identity;
        }
        void materialGrid(ExecutionPlan.Node owner,long runs,List<Ingredient> grid,Map<String,Long> heldTools){
            validateGrid(owner,grid);
            grid=rules.selectTools(owner.id,grid,runs,Collections.unmodifiableMap(stock));
            plannedGrids.put(owner.id,grid);
            List<Ingredient> otherCells=new ArrayList<>();
            for(Ingredient cell:grid){
                long count=cell.reusable?1:runs;
                if(plan.stockOnlyItem(cell.required)&&producers(plan,owner,cell.required,false,owner.inputsPerRun.get(cell.required)).isEmpty()){
                    long taken=consumeStockOnly(cell.required,count);
                    if(cell.reusable){heldTools.merge(key(cell.required,false),taken,Math::addExact);}
                    else{addFuture(owner.id,cell.required,taken);}
                }else{otherCells.add(cell);}
            }
            if(otherCells.isEmpty()){return;}
            if(!route.recipes.slotCandidates.isEmpty()){
                for(Map.Entry<Integer,Map<String,Long>> source:producerCredits.entrySet()){
                    for(Map.Entry<String,Long> credit:source.getValue().entrySet()){
                        if(credit.getValue()<1||!credit.getKey().startsWith("i:")){continue;}
                        String actual=credit.getKey().substring(2);
                        for(Ingredient cell:otherCells){
                            if(rules.matches(owner.id,cell.required,actual)){
                                throw new IllegalArgumentException("工作台格全局认领暂不与逐槽上游产出 credit 混用");
                            }
                        }
                    }
                }
            }
            GridAllocation allocated=claimsAllocator.allocate(stock,owner,otherCells,runs);
            allocated.after.forEach((identity,count)->{spentCredit(identity,stock.getOrDefault(identity,0L)-count);stock.put(identity,count);});
            allocated.heldTools.forEach((identity,count)->heldTools.merge(identity,count,Math::addExact));
            for(Map.Entry<String,Long> need:allocated.missing.entrySet()){
                String identity=need.getKey();long absent=need.getValue(),covered=allocated.demands.get(identity)-absent;
                boolean reusable=allocated.reusable.get(identity);
                if(!reusable){addFuture(owner.id,identity,absent);}
                long effectiveRuns=reusable?1:runs,perRun=owner.inputsPerRun.get(identity);
                for(Map.Entry<ExecutionPlan.Node,Long> child:producers(plan,owner,identity,false,perRun).entrySet()){
                    long total=Math.multiplyExact(child.getValue(),effectiveRuns),fromStock=Math.min(covered,total);covered-=fromStock;
                    long make=Math.min(absent,total-fromStock);
                    // 可用的候选已按格分配。剩余异种产物不能再由上游按根目标合并抵扣。
                    if(make>0&&hasOtherCandidateStock(child.getKey())){continue;}
                    if(make>0){need(child.getKey(),make,owner,identity);absent-=make;if(reusable){heldTools.merge(key(identity,false),make,Math::addExact);}}
                }
                if(absent>0){absent=reclaim(identity,false,absent);}
                if(absent>0){recordMissing(owner,identity,identity,false,absent);}
            }
        }
        void machineMaterial(ExecutionPlan.Node owner,String bound,boolean fluid,long perRun,long runs,List<String> candidates,Map<String,Long> heldTools){
            Map<String,Long> allocated=(fluid?machineFluidBudgets:machineItemBudgets).computeIfAbsent(owner.id,ignored->new LinkedHashMap<>())
                    .computeIfAbsent(bound,ignored->new LinkedHashMap<>());
            // 只有原位现货足够整次需求时才抢在书签之前选择该合法候选。
            if(fluid){
                for(String candidate:candidates){
                    long unit=machineUnit(owner,bound,candidate,true);
                    if(inputTanks.available(owner.id,bound,candidate)/unit<runs){continue;}
                    long amount=Math.multiplyExact(runs,unit);
                    inputTanks.claim(owner.id,bound,candidate,amount);
                    allocated.merge(candidate,amount,Math::addExact);
                    return;
                }
            }
            long remaining=allocateMachineStock(owner,bound,fluid,runs,candidates,allocated,false);
            if(remaining>0){remaining=allocateMachineStock(owner,bound,fluid,remaining,candidates,allocated,true);}
            if(remaining>0){
                // 主选无可用入口时，缺量也须按实际可投候选的单份数量计算。
                String missingIdentity=candidates.contains(bound)?bound:candidates.get(0);
                long unit=missingIdentity.equals(bound)?perRun:machineUnit(owner,bound,missingIdentity,fluid);
                material(owner,bound,missingIdentity,fluid,unit,remaining,heldTools,EXACT);
                allocated.merge(missingIdentity,Math.multiplyExact(remaining,unit),Math::addExact);
            }
        }
        long allocateMachineStock(ExecutionPlan.Node recipe,String bound,boolean fluid,long remaining,List<String> candidates,
                Map<String,Long> allocated,boolean reassign){
            for(String actual:candidates){
                if(remaining==0){break;}
                String resource=key(actual,fluid);
                boolean stockOnly=!fluid&&(plan.stockOnlyItem(bound)||plan.stockOnlyItem(actual));
                long perRun=machineUnit(recipe,bound,actual,fluid);
                long local=fluid?inputTanks.available(recipe.id,bound,actual):0;
                if(reassign){releaseMachineStock(actual,fluid,remaining>Long.MAX_VALUE/perRun?Long.MAX_VALUE:remaining*perRun-local,stockOnly);}
                long have=stock.getOrDefault(resource,0L);
                if(stockOnly){have=Math.max(0,have-credits.getOrDefault(resource,0L));}
                // 同一份的这个槽只取足量的一种身份。
                long usable=Math.min(remaining,Math.addExact(have,local)/perRun);
                if(usable==0){continue;}
                long amount=Math.multiplyExact(usable,perRun);
                long external=amount-(fluid?inputTanks.claim(recipe.id,bound,actual,amount):0);
                long observed=stockOnly?amount:Math.max(0,external-credits.getOrDefault(resource,0L));
                if(stockOnly){consumeStockOnly(actual,amount);}else{consume(actual,fluid,external);}
                allocated.merge(actual,amount,Math::addExact);remaining-=usable;
                if(!fluid){addFuture(recipe.id,actual,amount);}
                long part=fluid&&external==observed?(amount-external)%perRun:0L;
                rememberMachineStock(resource,recipe,bound,candidates,allocated,observed/perRun+(part>0?1:0),part);
            }
            return remaining;
        }
        void material(ExecutionPlan.Node owner,String bound,String identity,boolean fluid,long perRun,long count,Map<String,Long> heldTools,StockRules materialRules){
            boolean reusable=!fluid&&materialRules.reusable(owner.id,identity,identity);
            long effectiveRuns=reusable?1:count;
            long amount=Math.multiplyExact(perRun,effectiveRuns),producedTool=0;
            long local=fluid?inputTanks.claim(owner.id,bound,identity,amount):0;
            amount-=local;
            if(amount==0){return;}
            releaseMachineStock(identity,fluid,amount,!fluid&&plan.stockOnlyItem(identity));
            for(Map.Entry<ExecutionPlan.Node,Long> child:producers(plan,owner,identity,fluid,perRun).entrySet()){
                long share=Math.multiplyExact(child.getValue(),effectiveRuns);
                long covered=Math.min(local,share);
                share-=covered;local-=covered;
                if(share==0||!fluid&&hasOtherCandidateStock(child.getKey())){continue;}
                need(child.getKey(),share,owner,bound);amount-=share;
                if(reusable){producedTool=Math.addExact(producedTool,share);}
                else if(!fluid){addFuture(owner.id,identity,share);}
            }
            if(producedTool>0){heldTools.merge(key(identity,false),producedTool,Math::addExact);}
            if(amount==0){return;}
            if(!fluid&&plan.stockOnlyItem(identity)){
                long taken=consumeStockOnly(identity,amount);
                if(reusable){heldTools.merge(key(identity,false),taken,Math::addExact);}
                else{addFuture(owner.id,identity,taken);}
                return;
            }
            Map<String,Long> before=fluid?Collections.emptyMap():new LinkedHashMap<>(stock);
            long absent=fluid?consume(identity,true,amount):consumeGenericMaterial(materialRules,owner.id,identity,perRun,count,heldTools);
            if(!fluid){before.forEach((resource,total)->{
                long consumed=total-stock.getOrDefault(resource,0L);
                if(consumed>0&&!materialRules.reusable(owner.id,identity,resource.substring(2))){addFuture(owner.id,resource.substring(2),consumed);}
            });if(absent>0&&!reusable){addFuture(owner.id,identity,absent);}}
            if(absent>0){absent=reclaim(identity,fluid,absent);}
            if(absent>0){recordMissing(owner,bound,identity,fluid,absent);}
        }
        boolean hasOtherCandidateStock(ExecutionPlan.Node recipe){
            if(plan.unavailableRecipes.containsKey(recipe.id)){return false;}
            for(String candidate:recipe.verifiedOutputAlternatives){
                if(!candidate.equals(recipe.output)&&stock.getOrDefault(key(candidate,false),0L)>0){return true;}
            }
            return false;
        }
        long reclaim(String identity,boolean fluid,long amount){
            List<StockClaim> available=claims.getOrDefault(key(identity,fluid),Collections.emptyList());
            for(StockClaim claim:available){
                if(amount==0){break;}if(claim.amount==0||visiting.contains(claim.recipe.id)){continue;}
                long transfer=Math.min(amount,claim.amount);claim.amount-=transfer;
                produce(claim.recipe,transfer);amount-=transfer;
            }
            return amount;
        }
        long consume(String identity,boolean fluid,long amount){
            String resource=key(identity,fluid);
            long observed=Math.max(0,stock.getOrDefault(resource,0L)-credits.getOrDefault(resource,0L));
            long fromObserved=Math.min(observed,amount),remaining=amount-fromObserved;
            if(fromObserved>0){stock.put(resource,stock.get(resource)-fromObserved);}
            for(Map.Entry<Integer,Map<String,Long>> source:producerCredits.entrySet()){
                if(remaining==0){break;}
                if(isReservedProducerCredit(source.getKey(),resource,fluid)){continue;}
                Map<String,Long> outputs=source.getValue();
                long available=outputs.getOrDefault(resource,0L),take=Math.min(available,remaining);
                if(take>0){outputs.put(resource,available-take);stock.put(resource,stock.getOrDefault(resource,0L)-take);
                    credits.put(resource,Math.max(0,credits.getOrDefault(resource,0L)-take));remaining-=take;}
            }
            return remaining;
        }
        long consumeGenericMaterial(StockRules materialRules,int recipe,String identity,long perRun,long runs,
                Map<String,Long> heldTools){
            Map<String,Long> available=genericAvailableStock();
            Map<String,Long> before=new LinkedHashMap<>(available);
            long absent=consumeIngredient(available,materialRules,recipe,identity,perRun,runs,heldTools);
            before.forEach((resource,total)->{
                long consumed=total-available.getOrDefault(resource,0L);
                if(consumed>0){consumeGenericResource(resource,consumed);}
            });
            return absent;
        }
        Map<String,Long> genericAvailableStock(){
            Map<String,Long> available=new LinkedHashMap<>();
            stock.forEach((resource,total)->{
                if(!resource.startsWith("i:")){return;}
                long observed=Math.max(0,total-credits.getOrDefault(resource,0L)),usable=observed;
                for(Map.Entry<Integer,Map<String,Long>> source:producerCredits.entrySet()){
                    if(!isReservedProducerCredit(source.getKey(),resource,false)){
                        usable=Math.addExact(usable,source.getValue().getOrDefault(resource,0L));
                    }
                }
                if(usable>0){available.put(resource,usable);}
            });
            return available;
        }
        void consumeGenericResource(String resource,long amount){
            long observed=Math.max(0,stock.getOrDefault(resource,0L)-credits.getOrDefault(resource,0L));
            long fromObserved=Math.min(observed,amount),remaining=amount-fromObserved;
            if(fromObserved>0){stock.put(resource,stock.get(resource)-fromObserved);}
            for(Map.Entry<Integer,Map<String,Long>> source:producerCredits.entrySet()){
                if(remaining==0){break;}
                if(isReservedProducerCredit(source.getKey(),resource,false)){continue;}
                Map<String,Long> outputs=source.getValue();
                long available=outputs.getOrDefault(resource,0L),take=Math.min(available,remaining);
                if(take>0){outputs.put(resource,available-take);stock.put(resource,stock.getOrDefault(resource,0L)-take);
                    credits.put(resource,Math.max(0,credits.getOrDefault(resource,0L)-take));remaining-=take;}
            }
            if(remaining>0){throw new IllegalStateException("普通材料扣减超过可用来源 credit");}
        }
        boolean isReservedProducerCredit(int producerId,String resource,boolean fluid){
            String identity=resource.substring(2);
            for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
                if(!slot.input||slot.fluid!=fluid||slot.candidates.stream().noneMatch(value->value.identity.equals(identity))){continue;}
                ExecutionPlan.Node consumer=SerialRecipeConfiguration.recipe(plan,slot.recipeNodeId);
                ExecutionPlan.Node source=consumer==null?null:producerForCandidate(consumer,identity,fluid);
                if(source!=null&&source.id==producerId){return true;}
            }
            return false;
        }
        void ensureNoProjectedCreditClaim(String resource){
            if(route.recipes.slotCandidates.isEmpty()||credits.getOrDefault(resource,0L)==0){return;}
            throw new IllegalArgumentException("全局库存认领暂不与逐槽上游产出 credit 混用");
        }
        long consumeStockOnly(String identity,long amount){
            String resource=key(identity,false);
            long inventory=stock.getOrDefault(resource,0L);
            long observed=observedStock(resource);
            long used=Math.min(amount,observed);
            stock.put(resource,inventory-used);
            long absent=amount-used;
            if(absent>0){stockOnlyMissing.merge(resource,absent,Math::addExact);}
            return used;
        }
        long observedStock(String resource){
            return Math.max(0,stock.getOrDefault(resource,0L)-credits.getOrDefault(resource,0L));
        }
        void rememberMachineStock(String resource,ExecutionPlan.Node recipe,String bound,List<String> candidates,
                Map<String,Long> allocated,long runs,long localMb){
            if(runs==0||machineStockClaimCount>=131072){return;}
            machineStockClaimCount++;
            machineStockClaims.computeIfAbsent(resource,ignored->new ArrayList<>())
                    .add(new MachineStockClaim(recipe,bound,candidates,allocated,runs,localMb));
        }
        void releaseMachineStock(String needed,boolean fluid,long amount,boolean stockOnly){
            if(machineStockClaims.isEmpty()){return;}
            releaseMachineStock(needed,fluid,amount,stockOnly,new HashSet<String>(),0);
        }
        void releaseMachineStock(String needed,boolean fluid,long amount,boolean stockOnly,Set<String> path,int depth){
            String resource=key(needed,fluid);
            if(amount<=0||depth>=64||!path.add(resource)){return;}
            long missing=amount-(stockOnly?observedStock(resource):stock.getOrDefault(resource,0L));
            if(missing<=0){path.remove(resource);return;}
            try{
                // 只改动本轮规划中的真实现货额度，且只能整份移到另一个已认证身份。
                List<MachineStockClaim> claims=machineStockClaims.getOrDefault(resource,Collections.emptyList());
                for(MachineStockClaim claim:new ArrayList<>(claims)){
                    if(++stockSwapWork>131072){return;}
                    if(claim.runs==0){continue;}
                    long oldPerRun=machineUnit(claim.recipe,claim.bound,needed,fluid);
                    long wantedRuns=Math.min(claim.runs,ceil(missing,oldPerRun));
                    for(String alternative:claim.candidates){
                        if(++stockSwapWork>131072){return;}
                        if(alternative.equals(needed)){continue;}
                        String alternativeKey=key(alternative,fluid);
                        if(path.contains(alternativeKey)){continue;}
                        long newPerRun=machineUnit(claim.recipe,claim.bound,alternative,fluid);
                        long have=observedStock(alternativeKey);
                        long wantedAmount=wantedRuns>Long.MAX_VALUE/newPerRun?Long.MAX_VALUE:wantedRuns*newPerRun;
                        if(have<wantedAmount){releaseMachineStock(alternative,fluid,wantedAmount,true,path,depth+1);}
                        have=observedStock(alternativeKey);
                        long shift=Math.min(wantedRuns,Math.min(claim.runs,have/newPerRun));
                        if(shift==0){continue;}
                        long oldCount=Math.multiplyExact(shift,oldPerRun),newCount=Math.multiplyExact(shift,newPerRun);
                        stock.put(alternativeKey,stock.get(alternativeKey)-newCount);
                        long local=shift==claim.runs?claim.localMb:0L;
                        if(local>0){inputTanks.release(claim.recipe.id,claim.bound,needed,local);}
                        stock.merge(resource,oldCount-local,Math::addExact);
                        moveUse(claim.allocated,needed,oldCount,alternative,newCount);
                        if(!fluid){moveUse(futureItems.get(claim.recipe.id),needed,oldCount,alternative,newCount);}
                        claim.runs-=shift;
                        rememberMachineStock(alternativeKey,claim.recipe,claim.bound,claim.candidates,claim.allocated,shift,0L);
                        missing-=oldCount-local;
                        if(missing<=0){return;}
                        if(claim.runs==0){break;}
                    }
                }
            }finally{path.remove(resource);}
        }
        void moveUse(Map<String,Long> ledger,String from,long fromCount,String to,long toCount){
            long left=ledger.get(from)-fromCount;
            if(left==0){ledger.remove(from);}else{ledger.put(from,left);}
            ledger.merge(to,toCount,Math::addExact);
        }
        /** 预检沿用正式逐槽分配结果，仅在试算中补入缺口身份，不创建可派发批次。 */
        void checkSlotBatch(int id,Map<String,Set<String>> assigned){
            Map<String,String> selected=new LinkedHashMap<>();
            for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
                if(slot.recipeNodeId!=id||!slot.input){continue;}
                Set<String> use=assigned.getOrDefault(slot.routeNodeId,Collections.emptySet());
                for(SerialRecipeConfiguration.Candidate candidate:slot.candidates){
                    if(use.contains(candidate.identity)){selected.put(slot.routeNodeId,candidate.identity);break;}
                }
            }
            batchWithSlotInputs(plan,route,id,1,outputDemand.getOrDefault(id,0L),selected,assigned);
        }
        Map<String,Long> rootSurplus(){
            Map<String,Long> surplus=new LinkedHashMap<>();
            for(int root:plan.treeRoots){
                ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,root);
                if(recipe==null||recipe.verifiedChanceOutput||recipe.verifiedOutputAlternatives.size()!=1){continue;}
                String resource=key(recipe.output,recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
                long extra=producerCredits.getOrDefault(root,Collections.emptyMap()).getOrDefault(resource,0L);
                if(extra>0){surplus.merge(resource,extra,Math::addExact);}
            }
            // 其它分支尚未直接认领的缺口也会在最终合并时抵扣，不能再算入跨树余量。
            surplus.replaceAll((resource,extra)->Math.max(0,Math.min(extra,Math.min(stock.getOrDefault(resource,0L),
                    credits.getOrDefault(resource,0L)))-missing.getOrDefault(resource,0L)));
            return surplus;
        }
        void spentCredit(String identity,long amount){
            if(amount<=0){return;}
            long remaining=amount;
            for(Map<String,Long> outputs:producerCredits.values()){
                long available=outputs.getOrDefault(identity,0L),spent=Math.min(available,remaining);
                if(spent>0){outputs.put(identity,available-spent);remaining-=spent;}
                if(remaining==0){break;}
            }
            credits.computeIfPresent(identity,(ignored,total)->Math.max(0,total-amount));
        }
        void addFuture(int recipe,String identity,long amount){if(amount>0){futureItems.computeIfAbsent(recipe,ignored->new LinkedHashMap<>()).merge(identity,amount,Math::addExact);}}
        Map<Integer,Map<String,Long>> recipeItems(){
            Map<Integer,Map<String,Long>> result=new LinkedHashMap<>();futureItems.forEach((id,items)->result.put(id,new LinkedHashMap<>(items)));
            // 全格工具均可返还时也要明确给出空消费额度。
            plannedGrids.keySet().forEach(id->result.putIfAbsent(id,new LinkedHashMap<>()));
            claimsAllocator.recipeItems.forEach((id,items)->{if(id>=0){items.forEach((identity,count)->result.computeIfAbsent(id,ignored->new LinkedHashMap<>()).merge(identity,count,Math::addExact));}});
            return result;
        }
    }
    private static final class MachineStockClaim {
        final ExecutionPlan.Node recipe;
        final String bound;
        final List<String> candidates;
        final Map<String,Long> allocated;
        long runs;
        final long localMb;
        MachineStockClaim(ExecutionPlan.Node recipe,String bound,List<String> candidates,Map<String,Long> allocated,long runs,long localMb){
            this.recipe=recipe;this.bound=bound;this.candidates=candidates;this.allocated=allocated;this.runs=runs;this.localMb=localMb;
        }
    }
    private static final class ProbeInventory {
        Map<String,Long> items,fluids;Map<Integer,Map<String,Long>> producerCredits;
        ProbeInventory(Map<String,Long> items,Map<String,Long> fluids,Map<Integer,Map<String,Long>> credits){
            this.items=items;this.fluids=fluids;this.producerCredits=copyCredits(credits);
        }
        ProbeInventory copy(){return new ProbeInventory(new LinkedHashMap<>(items),new LinkedHashMap<>(fluids),producerCredits);}
        void replace(ProbeInventory source){items=source.items;fluids=source.fluids;producerCredits=source.producerCredits;}
        private static Map<Integer,Map<String,Long>> copyCredits(Map<Integer,Map<String,Long>> credits){
            Map<Integer,Map<String,Long>> copy=new LinkedHashMap<>();
            credits.forEach((id,amounts)->copy.put(id,new LinkedHashMap<>(amounts)));
            return copy;
        }
    }
    private static final class StockClaim {
        final ExecutionPlan.Node recipe;long amount;
        StockClaim(ExecutionPlan.Node recipe,long amount){this.recipe=recipe;this.amount=amount;}
    }
    private static Map<ExecutionPlan.Node,Long> producers(ExecutionPlan plan,ExecutionPlan.Node owner,String identity,boolean fluid,long perRun){
        List<ExecutionPlan.Node> children=new ArrayList<>();
        for(Integer id:owner.dependencies){ExecutionPlan.Node child=SerialRecipeConfiguration.recipe(plan,id);
            if(child!=null&&child.output.equals(identity)
                    &&fluid==(child.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){
                children.add(child);
            }}
        Map<ExecutionPlan.Node,Long> result=new LinkedHashMap<>();
        if(children.size()==1){result.put(children.get(0),perRun);return result;}
        if(children.isEmpty()){return result;}
        // 适配器已核每个直接子项的requestedAmount，并将其原样保存为target。
        // 多来源只接受能整除原父配方次数、且加总恰为完整投入的份额，不按产物另选配方。
        long parentRuns=ceil(owner.target,owner.outputPerRun),sum=0;
        if(parentRuns==0){throw new IllegalArgumentException("同一 NEI 投入的多配方份额缺少原父需求："+identity);}
        for(ExecutionPlan.Node child:children){
            if(child.target<=0||child.target%parentRuns!=0){throw new IllegalArgumentException("同一 NEI 投入的多配方份额不能精确还原："+identity);}
            long share=child.target/parentRuns;sum=Math.addExact(sum,share);result.put(child,share);
        }
        if(sum!=perRun){throw new IllegalArgumentException("同一 NEI 投入的多配方份额与原配方向量不符："+identity);}
        return result;
    }
    private static void previewMaterial(ExecutionPlan plan,ExecutionPlan.Node owner,String identity,boolean fluid,long perRun,long count,
            Map<String,Long> balance,Map<Integer,Long> runs,Set<Integer> visiting){
        for(Map.Entry<ExecutionPlan.Node,Long> child:producers(plan,owner,identity,fluid,perRun).entrySet()){
            preview(plan,child.getKey(),Math.multiplyExact(child.getValue(),count),balance,runs,visiting);
        }
    }
    private static String key(String identity,boolean fluid){return (fluid?"f:":"i:")+identity;}
    private static long ceil(long amount,long yield){return amount/yield+(amount%yield==0?0:1);}

    public static Batch batch(ExecutionPlan plan,SerialRoute route,int id,long needed){
        requireProduction(plan,id);
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);
        long outstanding=recipe!=null&&recipe.verifiedChanceOutput
                ?Math.min(recipe.target,Math.multiplyExact(needed,recipe.outputPerRun)):0;
        return batch(plan,route,id,needed,outstanding);
    }
    public static Batch batch(ExecutionPlan plan,SerialRoute route,int id,long needed,long outstanding){
        return batch(plan,route,id,needed,outstanding,Collections.emptyMap());
    }

    public static Batch batch(ExecutionPlan plan,SerialRoute route,int id,long needed,long outstanding,
            Map<String,Map<String,Long>> remainingMachineItemBudgets){
        return batch(plan,route,id,needed,outstanding,remainingMachineItemBudgets,Collections.emptyMap());
    }

    public static Batch batch(ExecutionPlan plan,SerialRoute route,int id,long needed,long outstanding,
            Map<String,Map<String,Long>> remainingMachineItemBudgets,Map<String,Map<String,Long>> remainingMachineFluidBudgets){
        return batch(plan,route,id,needed,outstanding,remainingMachineItemBudgets,remainingMachineFluidBudgets,
                Collections.emptyMap(),Collections.emptyMap());
    }
    public static Batch batch(ExecutionPlan plan,SerialRoute route,int id,long needed,long outstanding,
            Map<String,Map<String,Long>> remainingMachineItemBudgets,Map<String,Map<String,Long>> remainingMachineFluidBudgets,
            Map<String,Long> inputFluidCredits,Map<String,String> inputFluidIdentities){
        return batchInternal(plan,route,id,needed,outstanding,remainingMachineItemBudgets,remainingMachineFluidBudgets,
                false,inputFluidCredits,inputFluidIdentities);
    }

    /** 对当前原生候选，在冻结身份之前剔除本入口不具备一份容量的选项。 */
    private static SerialRecipeConfiguration.SlotCandidates usableSlot(ExecutionPlan.Node recipe,
            SerialRecipeConfiguration.Group group,SerialRoute.Node input,SerialRecipeConfiguration.SlotCandidates slot){
        return usableSlot(recipe,group,input,slot,false);
    }
    private static SerialRecipeConfiguration.SlotCandidates usableSlot(ExecutionPlan.Node recipe,
            SerialRecipeConfiguration.Group group,SerialRoute.Node input,SerialRecipeConfiguration.SlotCandidates slot,
            boolean diagnostic){
        List<String> variants=(slot.fluid?recipe.verifiedFluidAlternatives:recipe.verifiedItemAlternatives).get(input.identity);
        if(variants==null||slot.candidates.isEmpty()){return slot;}
        List<SerialRecipeConfiguration.Candidate> allowed=new ArrayList<>();
        for(SerialRecipeConfiguration.Candidate candidate:slot.candidates){
            if(!variants.contains(candidate.identity)){continue;}
            if(candidate.amount!=machineUnit(recipe,input.identity,candidate.identity,slot.fluid)){
                throw new BindingFailure(recipe.id,input.identity,true,"逐槽投入与当前 NEI 原生单份用量不符："+input.id,input.id,candidate);
            }
            SerialRecipeConfiguration.Capacity capacity=group.capacities.get(inputCapacityKey(input,candidate.identity));
            if(capacity!=null&&capacity.fluid==slot.fluid&&capacity.maximum()>=candidate.amount){allowed.add(candidate);}
        }
        // 没有任何可放下一份的入口时，仅为缺口核算保留经 NEI 核实的候选。容量问题另报，绝不据此派发。
        if(allowed.isEmpty()&&diagnostic){
            for(SerialRecipeConfiguration.Candidate candidate:slot.candidates){
                if(variants.contains(candidate.identity)){allowed.add(candidate);}
            }
        }
        if(allowed.isEmpty()){
            throw new BindingFailure(recipe.id,input.identity,true,"配方 "+recipe.id+" 的已绑定入口缺少一份候选容量："+input.id,
                    input.id,slot.candidates.size()==1?slot.candidates.get(0):null);
        }
        return allowed.size()==slot.candidates.size()?slot:new SerialRecipeConfiguration.SlotCandidates(recipe.id,input.id,
                true,slot.fluid,slot.item,slot.fluidAddress,allowed);
    }

    /** 残留的显式分槽不能让同一配方用量被各入口重复申领。 */
    private static void verifySlotInputAmounts(ExecutionPlan.Node recipe,SerialRecipeConfiguration.Group group,SerialRoute route){
        Map<String,Long> totals=new LinkedHashMap<>();
        Map<String,SerialRecipeConfiguration.SlotCandidates> explicit=new LinkedHashMap<>();
        for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
            if(slot.recipeNodeId==recipe.id&&slot.input){explicit.put(slot.routeNodeId,slot);}
        }
        for(SerialRoute.Node input:route.nodes){
            if(!group.nodeIds.contains(input.id)||!input.kind.input()||input.identity==null){continue;}
            boolean fluid=input.kind.fluid();
            Long required=(fluid?recipe.fluidInputsMbPerRun:recipe.inputsPerRun).get(input.identity);
            if(required==null){continue;}
            long share=input.amount;
            SerialRecipeConfiguration.SlotCandidates slot=explicit.get(input.id);
            if(slot!=null){
                for(SerialRecipeConfiguration.Candidate candidate:slot.candidates){
                    if(candidate.identity.equals(input.identity)){share=candidate.amount;break;}
                }
            }
            if(totals.merge(key(input.identity,fluid),share,Math::addExact)>required){
                throw new BindingFailure(recipe.id,input.identity,true,"同一材料的逐槽候选重复分配了配方投入量："+input.identity);
            }
        }
    }

    /** 只为本批明确选定的已配置物品候选生成批次，仍以原路由端点和候选集合核验授权。 */
    public static Batch batchWithSlotInputs(ExecutionPlan plan,SerialRoute route,int id,long needed,long outstanding,
            Map<String,String> selectedIdentities){
        return batchWithSlotInputs(plan,route,id,needed,outstanding,selectedIdentities,Collections.emptyMap());
    }

    private static Batch batchWithSlotInputs(ExecutionPlan plan,SerialRoute route,int id,long needed,long outstanding,
            Map<String,String> selectedIdentities,Map<String,Set<String>> assigned){
        if(needed<1||selectedIdentities==null||route.recipes==null){throw new IllegalArgumentException("逐槽批次缺少冻结候选分配");}
        requireProduction(plan,id);
        route.recipes.verify(plan,route);
        ExecutionPlan.Node original=SerialRecipeConfiguration.recipe(plan,id);
        SerialRecipeConfiguration.Group originalGroup=route.recipes.group(id);
        if(original==null||originalGroup==null||!original.catalysts.isEmpty()
                ||!original.fluidInputsMbPerRun.isEmpty()){
            throw new IllegalArgumentException("当前逐槽正向批次仅支持无催化剂的物品输入配方");
        }
        verifySlotInputAmounts(original,originalGroup,route);
        List<SerialRecipeConfiguration.SlotCandidates> configured=new ArrayList<>();
        for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
            if(slot.recipeNodeId==id&&slot.input){configured.add(slot);}
        }
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        Set<String> inputIds=new HashSet<>();Map<String,Long> actualInputs=new LinkedHashMap<>();
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>(originalGroup.capacities);
        for(SerialRecipeConfiguration.SlotCandidates slot:configured){
            if(slot.fluid||!inputIds.add(slot.routeNodeId)){throw new IllegalArgumentException("逐槽正向批次遇到流体或重复物理输入槽");}
            String identity=selectedIdentities.get(slot.routeNodeId);
            if(identity==null){throw new IllegalArgumentException("逐槽批次缺少已冻结候选身份");}
            SerialRecipeConfiguration.Candidate selected=null;
            for(SerialRecipeConfiguration.Candidate candidate:slot.candidates){
                if(candidate.identity.equals(identity)){selected=candidate;break;}
            }
            if(selected==null||selected.fluid||!selected.consumed){throw new IllegalArgumentException("逐槽批次身份不在已授权消耗候选内");}
            int index=-1;
            for(int i=0;i<nodes.size();i++){if(nodes.get(i).id.equals(slot.routeNodeId)){index=i;break;}}
            if(index<0){throw new IllegalArgumentException("逐槽批次输入节点已变化");}
            SerialRoute.Node node=nodes.get(index);
            if(node.kind!=SerialRoute.Kind.ITEM_INPUT||node.item==null||!node.item.toData().equals(slot.item.toData())){
                throw new IllegalArgumentException("逐槽批次物理输入端点已变化");
            }
            List<SerialRecipeConfiguration.Candidate> usable=usableSlot(original,originalGroup,node,slot).candidates;
            if(!usable.contains(selected)){
                throw new BindingFailure(id,node.identity,true,"逐槽投入身份或容量不在本次 NEI 原生候选范围",node.id,selected);
            }
            // 已分给后续批次的候选同样要有容量，未使用的候选不阻断本轮。
            Set<String> required=assigned.getOrDefault(slot.routeNodeId,Collections.emptySet());
            for(SerialRecipeConfiguration.Candidate candidate:usable){
                if(candidate!=selected&&!required.contains(candidate.identity)){continue;}
                SerialRecipeConfiguration.Capacity capacity=originalGroup.capacities.get(inputCapacityKey(node,candidate.identity));
                if(capacity==null||capacity.fluid||capacity.maximum()<candidate.amount){
                    throw new BindingFailure(id,node.identity,true,"逐槽候选缺少该物理端点的容量授权："+node.id+" / "+candidate.identity,
                            node.id,candidate);
                }
                if(candidate==selected){capacities.put(SerialRecipeConfiguration.itemKey(node.item,identity),capacity);}
            }
            actualInputs.merge(identity,selected.amount,Math::addExact);
            nodes.set(index,new SerialRoute.Node(node.id,node.kind,identity,selected.amount,node.item,node.fluid));
        }
        long itemInputCount=0;
        for(String nodeId:originalGroup.nodeIds){
            for(SerialRoute.Node node:route.nodes){
                if(node.id.equals(nodeId)&&node.kind==SerialRoute.Kind.ITEM_INPUT){itemInputCount++;break;}
            }
        }
        if(configured.isEmpty()||inputIds.size()!=itemInputCount||selectedIdentities.size()!=configured.size()
                ||!selectedIdentities.keySet().equals(inputIds)||nodes.stream().anyMatch(node->originalGroup.nodeIds.contains(node.id)
                        &&node.kind==SerialRoute.Kind.FLUID_INPUT||originalGroup.nodeIds.contains(node.id)&&node.kind.craft())){
            throw new IllegalArgumentException("逐槽正向批次要求本配方全部为已配置物品输入");
        }
        SerialRecipeConfiguration.Group selectedGroup=new SerialRecipeConfiguration.Group(id,originalGroup.recipeKey,
                originalGroup.nodeIds,capacities,originalGroup.itemOutputs,originalGroup.fluidOutputs);
        SerialRecipeConfiguration selectedConfiguration=route.recipes.withGroup(selectedGroup);
        SerialRoute selectedRoute=route.withNodes(nodes).withRecipes(selectedConfiguration);
        List<ExecutionPlan.Node> executionNodes=new ArrayList<>();
        for(ExecutionPlan.Step step:plan.treeSteps){
            ExecutionPlan.Node recipe=step.node;
            if(recipe.id!=id){executionNodes.add(recipe);continue;}
            executionNodes.add(new ExecutionPlan.Node(recipe.id,recipe.recipeKey,recipe.output,recipe.target,recipe.outputPerRun,
                    actualInputs,recipe.returnsPerRun,Collections.emptyMap(),recipe.dependencies,true,recipe.outputKind,
                    recipe.multipleOutputs,Collections.emptyMap(),recipe.maximumOutputPerRun,recipe.verifiedChanceOutput,Collections.emptyMap(),
                    Collections.emptyMap(),recipe.verifiedOutputAlternatives,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),
                    recipe.outputItemsPerRun,recipe.outputFluidsMbPerRun,recipe.optionalItemsPerRun));
        }
        ExecutionPlan selectedPlan=ExecutionPlan.compile(plan.snapshotId,executionNodes,plan.treeRoots,
                plan.stockOnlyNodes,plan.stockOnlyTargets).withUnavailableRecipes(plan.unavailableRecipes);
        return batchInternal(selectedPlan,selectedRoute,id,needed,outstanding,Collections.emptyMap(),Collections.emptyMap(),true,
                Collections.emptyMap(),Collections.emptyMap());
    }

    private static Batch batchInternal(ExecutionPlan plan,SerialRoute route,int id,long needed,long outstanding,
            Map<String,Map<String,Long>> remainingMachineItemBudgets,Map<String,Map<String,Long>> remainingMachineFluidBudgets,
            boolean selectedSlotInputs,Map<String,Long> inputFluidCredits,Map<String,String> inputFluidIdentities){
        if(needed<1||route.recipes==null){throw new IllegalArgumentException("批次需要已确认配方和正整数份数");}
        requireProduction(plan,id);
        if(remainingMachineItemBudgets==null||remainingMachineFluidBudgets==null){throw new IllegalArgumentException("批次缺少实际用料额度");}
        if(!selectedSlotInputs&&route.recipes.slotCandidates.stream().anyMatch(slot->slot.recipeNodeId==id&&slot.input)){
            throw new IllegalArgumentException("逐槽候选批次尚未接入槽级搬运与 WAL 确认");
        }
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);SerialRecipeConfiguration.Group group=route.recipes.group(id);
        if(recipe==null||group==null){throw new IllegalArgumentException("批次配方绑定缺失");}
        List<SerialRoute.Node> steps=new ArrayList<>();
        for(SerialRoute.Node node:route.nodes){if(group.nodeIds.contains(node.id)){steps.add(node);}}
        if(steps.size()!=group.nodeIds.size()){throw new IllegalArgumentException("配方步骤缺失");}
        Map<String,CatalystRouteBindings.Stage> catalystStages=Collections.emptyMap();
        if(!recipe.catalysts.isEmpty()){
            catalystStages=SerialRecipeConfiguration.resolveRecipeCatalysts(plan,route.withNodes(steps),id,
                    SerialRecipeConfiguration.recipeBindings(route.catalystBindings,id));
            if(steps.stream().anyMatch(node->node.kind.craft())){
                throw new IllegalArgumentException("配方 "+id+" 的原生催化剂须绑定到机器投收步骤");
            }
        }
        if(steps.stream().anyMatch(node->node.kind.craft())){
            if(!remainingMachineItemBudgets.isEmpty()||!remainingMachineFluidBudgets.isEmpty()||recipe.verifiedChanceOutput||steps.stream().filter(node->node.kind.craft()).count()!=1||steps.stream().anyMatch(node->node.kind.input()||node.kind.collection()||node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind==SerialRoute.Kind.FLUID_OUTPUT)){
                throw new IllegalArgumentException("工作台配方不能混入额外投收步骤");
            }
            List<SerialRoute.Node> scaled=new ArrayList<>();
            long count=Math.min(needed,Integer.MAX_VALUE);
            for(SerialRoute.Node node:steps){scaled.add(node.kind.craft()?SerialRoute.Node.craft(node.id,id,count,node.item):node);}
            return new Batch(id,count,scaled);
        }
        Map<String,String> actualItems=chooseMachineInputs(recipe,group,steps,remainingMachineItemBudgets,false);
        Map<String,String> actualFluids=chooseMachineInputs(recipe,group,steps,remainingMachineFluidBudgets,true);
        Map<String,Long> preloaded=new LinkedHashMap<>();
        for(SerialRoute.Node node:steps){
            if(node.kind!=SerialRoute.Kind.FLUID_INPUT||node.identity==null){continue;}
            long amount=inputFluidCredits.getOrDefault(node.id,0L);
            if(amount>0&&actualFluids.getOrDefault(node.identity,node.identity).equals(inputFluidIdentities.get(node.id))){
                preloaded.put(node.id,amount);
            }
        }
        Map<String,Long> machineUnits=new LinkedHashMap<>(),output=new LinkedHashMap<>();
        recipe.inputsPerRun.forEach((identity,count)->machineUnits.put(key(identity,false),
                recipe.alternativeItemAmount(identity,actualItems.getOrDefault(identity,identity))));
        recipe.fluidInputsMbPerRun.forEach((identity,count)->machineUnits.put(key(identity,true),
                recipe.alternativeFluidAmount(identity,actualFluids.getOrDefault(identity,identity))));
        output.putAll(collectedOutputs(recipe,route,group));
        String main=key(recipe.output,recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
        if(output.getOrDefault(main,0L)!=recipe.outputPerRun){throw new BindingFailure(id,recipe.output,false,"配方 "+id+" 缺少精确主产物收货绑定");}
        Map<String,List<Position>> inputs=positions(group,steps,true,actualItems,actualFluids,recipe),
                outputs=positions(group,steps,false,Collections.emptyMap(),Collections.emptyMap(),recipe);
        String chanceCollectionId=null;
        if(recipe.verifiedChanceOutput){
            // 物品和电路仍须绑定同一台机。独立输入仓按原生流体端口单独核对。
            if(!singleMachine(group,steps)||steps.stream().anyMatch(node->node.kind!=SerialRoute.Kind.ITEM_INPUT
                    &&node.kind!=SerialRoute.Kind.FLUID_INPUT&&node.kind!=SerialRoute.Kind.SET_CIRCUIT
                    &&node.kind!=SerialRoute.Kind.ITEM_OUTPUT&&node.kind!=SerialRoute.Kind.FLUID_OUTPUT&&!node.kind.collection())){
                throw new BindingFailure(id,recipe.output,false,"保底产量配方须使用同一机器的物品投入、收货及编程电路");
            }
            List<SerialRoute.Node> collections=new ArrayList<>();
            for(SerialRoute.Node node:steps){
                if(node.kind==SerialRoute.Kind.ITEM_OUTPUT&&recipe.output.equals(node.identity)||node.kind.collection()
                        &&node.collection.resources.stream().anyMatch(resource->!resource.fluid&&recipe.output.equals(resource.identity))){
                    collections.add(node);
                }
            }
            if(outstanding<1||collections.size()!=1){
                throw new BindingFailure(id,recipe.output,false,"保底产物须由一个完整收货步骤按本次实际缺量调度");
            }
            chanceCollectionId=collections.get(0).id;
        }
        // 先确认这一份的真实产量，可抵掉下一份。固定下限和上限相同的配方仍按容量合批。
        long maximum=recipe.variableOutput?1:chanceCollectionId==null?needed:Math.min(needed,ceil(outstanding,recipe.outputPerRun));
        maximum=limitByBudget(maximum,machineUnits,actualItems,remainingMachineItemBudgets,false);
        maximum=limitByBudget(maximum,machineUnits,actualFluids,remainingMachineFluidBudgets,true);
        Map<String,Long> input=selectedSlotInputs?frozenInputs(steps,inputs):machineUnits;
        for(Map.Entry<String,Long> entry:input.entrySet()){
            try{maximum=Math.min(maximum,capacity(inputs,entry.getKey())/entry.getValue());}
            catch(IllegalArgumentException invalid){throw new BindingFailure(id,entry.getKey().substring(2),true,invalid.getMessage());}
        }
        for(Map.Entry<String,Long> entry:output.entrySet()){
            try{maximum=Math.min(maximum,capacity(outputs,entry.getKey())/entry.getValue());}
            catch(IllegalArgumentException invalid){throw new BindingFailure(id,entry.getKey().substring(2),false,invalid.getMessage());}
        }
        for(String resource:inputs.keySet()){if(!input.containsKey(resource)){throw new BindingFailure(id,resource.substring(2),true,"配方有非 NEI 投入："+resource.substring(2));}}
        for(String resource:outputs.keySet()){if(!output.containsKey(resource)){throw new BindingFailure(id,resource.substring(2),false,"配方有非 NEI 收货："+resource.substring(2));}}
        AllocationBudget allocationBudget=new AllocationBudget();
        long lower=0,upper=maximum;
        while(lower<upper){long candidate=lower+(upper-lower+1)/2;
            if(assignInputs(inputs,input,candidate,allocationBudget,preloaded)!=null&&assign(outputs,output,candidate,allocationBudget)!=null){lower=candidate;}
            else{upper=candidate-1;}}
        maximum=lower;
        if(maximum<1){throw new IllegalArgumentException("配方 "+id+" 的已绑定位置容量不足一份完整配方");}
        Map<String,Long> amounts=new LinkedHashMap<>();
        amounts.putAll(assignInputs(inputs,input,maximum,allocationBudget,preloaded));
        assign(outputs,output,maximum,allocationBudget).forEach((name,count)->amounts.merge(name,count,Math::addExact));
        long minimumPrimary=0,maximumPrimary=0;
        if(chanceCollectionId!=null){
            minimumPrimary=Math.min(outstanding,Math.multiplyExact(maximum,recipe.outputPerRun));
            maximumPrimary=Math.min(outstanding,Math.min(capacity(outputs,main),Math.multiplyExact(maximum,recipe.maximumOutputPerRun)));
            amounts.put(chanceCollectionId+"|"+main,maximumPrimary);
        }
        List<SerialRoute.Node> scaled=new ArrayList<>();
        for(SerialRoute.Node node:steps){
            if(node.kind.circuit()||node.kind.catalyst()){scaled.add(node);continue;}
            if(node.kind.collection()){
                List<SerialRoute.Resource> resources=new ArrayList<>();
                for(SerialRoute.Resource resource:node.collection.resources){long count=amounts.getOrDefault(node.id+"|"+key(resource.identity,resource.fluid),0L);
                    if(count>0&&candidateOutputPool(recipe,group,resource.identity,resource.fluid)){
                        for(String candidate:recipe.verifiedOutputAlternatives){resources.add(new SerialRoute.Resource(false,candidate,count));}
                    }else if(count>0){resources.add(new SerialRoute.Resource(resource.fluid,resource.identity,count));}}
                if(!resources.isEmpty()){scaled.add(SerialRoute.Node.collection(node.id,new SerialRoute.CollectionOutput(resources,node.collection.itemSlots,node.collection.fluidPorts)));}
            }else{
                long count=amounts.getOrDefault(node.id+"|"+key(node.identity,node.kind.fluid()),0L);
                if(count>0){
                    String identity=actualIdentity(node,actualItems,actualFluids);
                    scaled.add(new SerialRoute.Node(node.id,node.kind,identity,count,node.item,node.fluid));
                }
            }
        }
        if(!catalystStages.isEmpty()){
            Set<String> active=new HashSet<>();
            for(SerialRoute.Node node:scaled){active.add(node.id);}
            if(!active.containsAll(catalystStages.keySet())){
                throw new IllegalArgumentException("配方 "+id+" 的本批容量分配改变了已核对的催化剂投收范围");
            }
        }
        return new Batch(id,maximum,scaled,chanceCollectionId,minimumPrimary,maximumPrimary,
                batchUse(maximum,machineUnits,actualItems,false),batchUse(maximum,machineUnits,actualFluids,true),selectedSlotInputs,
                !preloaded.isEmpty()&&steps.stream().filter(node->node.kind==SerialRoute.Kind.FLUID_INPUT).count()>1);
    }

    private static long limitByBudget(long maximum,Map<String,Long> input,Map<String,String> selected,
            Map<String,Map<String,Long>> budgets,boolean fluid){
        for(Map.Entry<String,String> entry:selected.entrySet()){
            String bound=entry.getKey();
            maximum=Math.min(maximum,budgets.get(bound).get(entry.getValue())/input.get(key(bound,fluid)));
        }
        return maximum;
    }

    private static Map<String,Map<String,Long>> batchUse(long runs,Map<String,Long> input,Map<String,String> selected,boolean fluid){
        Map<String,Map<String,Long>> use=new LinkedHashMap<>();
        selected.forEach((bound,actual)->use.put(bound,Collections.singletonMap(actual,Math.multiplyExact(runs,input.get(key(bound,fluid))))));
        return use;
    }

    private static String actualIdentity(SerialRoute.Node node,Map<String,String> items,Map<String,String> fluids){
        if(node.kind==SerialRoute.Kind.ITEM_INPUT){return items.getOrDefault(node.identity,node.identity);}
        if(node.kind==SerialRoute.Kind.FLUID_INPUT){return fluids.getOrDefault(node.identity,node.identity);}
        return node.identity;
    }

    private static long machineUnit(ExecutionPlan.Node recipe,String bound,String actual,boolean fluid){
        return fluid?recipe.alternativeFluidAmount(bound,actual):recipe.alternativeItemAmount(bound,actual);
    }

    private static Map<String,String> chooseMachineInputs(ExecutionPlan.Node recipe,SerialRecipeConfiguration.Group group,
            List<SerialRoute.Node> steps,Map<String,Map<String,Long>> budgets,boolean fluid){
        if(budgets.isEmpty()){return Collections.emptyMap();}
        Map<String,List<String>> approved=fluid?approvedFluidAlternatives(recipe,group,steps):approvedMachineAlternatives(recipe,group,steps);
        Map<String,String> selected=new LinkedHashMap<>();
        budgets.forEach((bound,counts)->{
            List<String> alternatives=approved.get(bound);
            if(alternatives==null||counts==null||!alternatives.containsAll(counts.keySet())){
                throw new IllegalArgumentException("批次实际用料超出已保存的槽位或容量许可："+bound);
            }
            counts.forEach((actual,amount)->{
                long unit=machineUnit(recipe,bound,actual,fluid);
                if(amount==null||amount<0||amount%unit!=0){throw new IllegalArgumentException("实际候选需保留完整配方份数："+actual);}
            });
            for(String actual:alternatives){
                if(counts.getOrDefault(actual,0L)>0){selected.put(bound,actual);return;}
            }
            throw new IllegalArgumentException("已核实替代库存不足一份完整配方："+bound);
        });
        return selected;
    }

    /** 补料仅能使用当前槽真正可投的候选，和正式分配共用容量及单份量判据。 */
    public static Map<String,Long> supplyUnits(ExecutionPlan.Node recipe,SerialRoute route,SerialRoute.Node node){
        if(route.recipes==null||!node.kind.input()||node.identity==null){return Collections.emptyMap();}
        SerialRecipeConfiguration.Group group=route.recipes.group(recipe.id);
        if(group==null||!group.recipeKey.equals(recipe.recipeKey)||!group.nodeIds.contains(node.id)){return Collections.emptyMap();}
        boolean fluid=node.kind.fluid();
        Map<String,Long> units=new LinkedHashMap<>();
        boolean explicit=false;
        for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
            if(slot.recipeNodeId!=recipe.id||!slot.input){continue;}
            explicit=true;
            if(!node.id.equals(slot.routeNodeId)){continue;}
            if(slot.fluid!=fluid){return Collections.emptyMap();}
            for(SerialRecipeConfiguration.Candidate candidate:usableSlot(recipe,group,node,slot,true).candidates){
                if(!candidate.consumed){continue;}
                SerialRecipeConfiguration.Capacity capacity=group.capacities.get(inputCapacityKey(node,candidate.identity));
                if(capacity!=null&&capacity.fluid==fluid&&capacity.maximum()>=candidate.amount){
                    units.put(candidate.identity,candidate.amount);
                }
            }
            return units;
        }
        if(explicit){return Collections.emptyMap();}
        Map<String,List<String>> allowed=fluid?approvedFluidAlternatives(recipe,group,route.nodes)
                :approvedMachineAlternatives(recipe,group,route.nodes);
        for(String identity:allowed.getOrDefault(node.identity,Collections.emptyList())){
            units.put(identity,machineUnit(recipe,node.identity,identity,fluid));
        }
        return units;
    }

    static Map<String,List<String>> approvedFluidAlternatives(ExecutionPlan.Node recipe,SerialRecipeConfiguration.Group group,
            List<SerialRoute.Node> steps){
        return approvedAlternatives(recipe,group,steps,true);
    }
    static Map<String,List<String>> approvedMachineAlternatives(ExecutionPlan.Node recipe,SerialRecipeConfiguration.Group group,
            List<SerialRoute.Node> steps){
        if(recipe.verifiedItemAlternatives.isEmpty()||!singleMachine(group,steps)){return Collections.emptyMap();}
        return approvedAlternatives(recipe,group,steps,false);
    }

    /** 只统计该候选已核准的端口，按物理位置去重。配置中的数量仅供显示，不参与容量判断。 */
    private static Map<String,List<String>> approvedAlternatives(ExecutionPlan.Node recipe,SerialRecipeConfiguration.Group group,
            List<SerialRoute.Node> steps,boolean fluid){
        Map<String,List<String>> variants=fluid?recipe.verifiedFluidAlternatives:recipe.verifiedItemAlternatives;
        if(variants.isEmpty()){return Collections.emptyMap();}
        Map<String,Long> units=fluid?recipe.fluidInputsMbPerRun:recipe.inputsPerRun;
        Map<String,String> lanes=new LinkedHashMap<>();Set<String> overlap=new HashSet<>();
        units.keySet().forEach(identity->lanes.put(identity,identity));
        variants.forEach((bound,choices)->{
            for(String actual:choices){
                String existing=lanes.putIfAbsent(actual,bound);
                if(existing!=null&&!existing.equals(bound)){overlap.add(actual);}
            }
        });
        Map<String,List<String>> result=new LinkedHashMap<>();
        variants.forEach((bound,choices)->{
            List<SerialRoute.Node> endpoints=new ArrayList<>();
            for(SerialRoute.Node node:steps){
                if(!node.kind.input()||node.kind.fluid()!=fluid||!bound.equals(node.identity)||!group.nodeIds.contains(node.id)){continue;}
                if(fluid?node.fluid==null:node.item==null){return;}
                endpoints.add(node);
            }
            List<String> allowed=new ArrayList<>();
            for(String actual:choices){
                if(!fluid&&!actual.equals(bound)&&overlap.contains(actual)){continue;}
                long total=0;
                Set<String> seen=new HashSet<>();
                for(SerialRoute.Node node:endpoints){
                    SerialRecipeConfiguration.Capacity capacity=group.capacities.get(inputCapacityKey(node,actual));
                    if(capacity==null||capacity.fluid!=fluid){continue;}
                    if(seen.add(fluid?node.fluid.physicalOwnerId():node.item.physicalSlotId())){
                        total=Math.addExact(total,capacity.maximum());
                    }
                }
                if(total>=machineUnit(recipe,bound,actual,fluid)){allowed.add(actual);}
            }
            if(!fluid){
                String preferred=choices.get(0);
                allowed.sort(java.util.Comparator.comparing(actual->!preferred.equals(actual)
                        &&recipe.alternativeItemAmount(bound,actual)!=units.get(bound)));
            }
            if(allowed.size()>1||!allowed.isEmpty()&&!allowed.contains(bound)){result.put(bound,allowed);}
        });
        return result;
    }

    /** 物品替代仅限同一物品端点及电路。独立流体仓仍须逐个核对其绑定、容量与访问许可。 */
    public static boolean singleMachine(SerialRecipeConfiguration.Group group,List<SerialRoute.Node> steps){
        Set<String> blocks=new HashSet<>();
        for(SerialRoute.Node node:steps){
            if(!group.nodeIds.contains(node.id)){continue;}
            // 设置节点没有独立坐标，催化剂物理槽由 resolveRecipeCatalysts 逐槽核对。
            if(node.kind.catalyst()){continue;}
            if(node.collection!=null){
                if(!node.collection.ready()){return false;}
                for(TaskConfiguration.Endpoint item:node.collection.itemSlots){blocks.add(machineBlock(item));}
            }else if(node.item!=null&&!node.kind.craft()&&!node.kind.catalyst()){
                blocks.add(machineBlock(node.item));
            }else if(!node.kind.fluid()||node.fluid==null||node.identity==null){return false;}
            if(blocks.size()>1||blocks.contains(null)){return false;}
        }
        return blocks.size()==1;
    }

    private static String machineBlock(TaskConfiguration.Endpoint endpoint){
        if(endpoint.location!=TaskConfiguration.Location.BLOCK||endpoint.doubleChestAxis!=0){return null;}
        return endpoint.worldKey.length()+":"+endpoint.worldKey+":"+endpoint.dimension+":"+endpoint.x+":"+endpoint.y+":"+endpoint.z;
    }

    static String inputCapacityKey(SerialRoute.Node node,String actual){
        if(node.kind.fluid()){return SerialRecipeConfiguration.alternativeFluidKey(node.fluid,node.identity,actual);}
        return node.identity.equals(actual)?SerialRecipeConfiguration.itemKey(node.item,actual)
                :SerialRecipeConfiguration.alternativeItemKey(node.item,node.identity,actual);
    }
    private static Map<String,Long> collectedOutputs(ExecutionPlan.Node recipe,SerialRoute route,SerialRecipeConfiguration.Group group){
        Map<String,Long> output=new LinkedHashMap<>();
        for(SerialRoute.Node node:route.nodes){
            if(!group.nodeIds.contains(node.id)||node.kind.input()||node.kind.circuit()||node.kind.catalyst()||node.kind.craft()){continue;}
            if(node.kind.collection()){
                for(SerialRoute.Resource resource:node.collection.resources){collectOutput(output,group,recipe,resource.identity,resource.fluid);}
            }else if(node.identity!=null){collectOutput(output,group,recipe,node.identity,node.kind.fluid());}
        }
        return output;
    }
    private static Map<String,Long> allOutputs(ExecutionPlan.Node recipe,SerialRoute route,SerialRecipeConfiguration.Group group){
        Map<String,Long> output=collectedOutputs(recipe,route,group);
        if(recipe.verifiedOutputAlternatives.size()>1){
            for(String candidate:recipe.verifiedOutputAlternatives){output.remove(key(candidate,false));}
        }
        if(route.nodes.stream().anyMatch(node->node.kind.craft()&&group.nodeIds.contains(node.id))){
            output.put(key(recipe.output,false),recipe.outputPerRun);recipe.returnsPerRun.forEach((identity,count)->output.put(key(identity,false),count));
        }
        return output;
    }
    /** 先按整配方试排，停滞时只拆分身份和单份数量确定的机器步骤。任何试排都不能改变现场余额。 */
    private static final class InputOrder {
        private final Projection p;
        private final Map<Integer,Map<String,Long>> recipeItems;
        private final Map<Integer,Map<String,Long>> outputs=new HashMap<>();
        private final Map<Integer,Boolean> splittable=new HashMap<>();
        private final Map<Integer,Set<String>> consumed=new LinkedHashMap<>();
        private final Map<Integer,String> blocked=new LinkedHashMap<>();
        private final ArrayDeque<List<Integer>> alternatives=new ArrayDeque<>();
        private final Set<List<Integer>> tried=new HashSet<>();
        private final List<Map<Integer,Long>> continuation=new ArrayList<>();
        private int work,steps,recipeId;
        private String resource;
        private long need,have;

        InputOrder(Projection p,Map<Integer,Map<String,Long>> recipeItems){
            this.p=p;this.recipeItems=recipeItems;
        }

        List<Integer> incidental(List<Missing> missing){
            // 只考虑已纳入正常需求的产出步骤。未配置的产物和只用于推演缺料的步骤不派发。
            if(missing.stream().anyMatch(need->need.fluid)){return Collections.emptyList();}
            Set<String> requested=new HashSet<>();
            missing.forEach(need->requested.add(need.identity));
            Set<String> uncovered=new HashSet<>(requested);
            Set<Integer> producers=new LinkedHashSet<>();
            for(int id:p.runs.keySet()){
                ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(p.plan,id);
                if(p.shortageProjection.contains(id)||p.plan.unavailableRecipes.containsKey(id)
                        ||recipe.optionalItemsPerRun.isEmpty()||!hasItemCollection(id)){continue;}
                if(recipe.optionalItemsPerRun.keySet().stream().anyMatch(requested::contains)){
                    producers.add(id);
                    uncovered.removeAll(recipe.optionalItemsPerRun.keySet());
                }
            }
            if(!uncovered.isEmpty()){return Collections.emptyList();}
            // 仅用真实库存检查第一段。绝不假造概率产物、跳过逐槽依赖或跑候选补料树。
            Map<Integer,Long> pending=new LinkedHashMap<>(p.runs);
            List<Integer> ready=new ArrayList<>();
            for(int id:producers){
                if(incidentalReady(id,pending)){ready.add(id);}
            }
            Set<Integer> prerequisites=new HashSet<>(producers);
            ArrayDeque<Integer> remaining=new ArrayDeque<>(producers);
            while(!remaining.isEmpty()){
                ExecutionPlan.Node node=SerialRecipeConfiguration.recipe(p.plan,remaining.removeFirst());
                if(node==null){continue;}
                for(int dependency:node.dependencies){
                    if(prerequisites.add(dependency)){remaining.addLast(dependency);}
                }
            }
            for(int id:pending.keySet()){
                if(!producers.contains(id)&&prerequisites.contains(id)&&incidentalReady(id,pending)){ready.add(id);}
            }
            return ready;
        }

        private boolean hasItemCollection(int id){
            SerialRecipeConfiguration.Group group=p.route.recipes.group(id);
            return group!=null&&p.route.nodes.stream().anyMatch(node->group.nodeIds.contains(node.id)
                    &&(node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind.collection()&&!node.collection.itemSlots.isEmpty()));
        }

        private boolean incidentalReady(int id,Map<Integer,Long> pending){
            if(p.shortageProjection.contains(id)||p.plan.unavailableRecipes.containsKey(id)){return false;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(p.plan,id);
            for(SlotCandidateAllocator.Result allocation:p.slotInputAllocations.getOrDefault(id,Collections.emptyList())){
                if(!allocation.missingRuns.isEmpty()){return false;}
            }
            Map<String,Long> spendable=new LinkedHashMap<>(p.initialStock);
            // 主目标已有现货时保留该实物。只为等待概率副产物的机会批不能先花掉它。
            p.rootStock.forEach((resource,held)->spendable.computeIfPresent(resource,(key,amount)->Math.max(0L,amount-held)));
            return consume(recipe,pending.get(id),spendable,Collections.emptyMap(),pending);
        }

        Map<Integer,Long> order(Map<String,Long> initial){
            List<Integer> base=new ArrayList<>(p.runs.keySet());
            alternatives.add(base);
            while(!alternatives.isEmpty()){
                List<Integer> sequence=alternatives.removeFirst();
                Map<Integer,Long> prefix=tryOrder(sequence,initial,sequence!=base);
                if(prefix!=null){return prefix;}
                // 先让阻塞步骤使用与已排步骤争用的库存。对同一先后顺序只验证一次。
                for(Map.Entry<Integer,Set<String>> previous:consumed.entrySet()){
                    int id=previous.getKey();
                    boolean competing=false;
                    for(Map.Entry<Integer,String> wait:blocked.entrySet()){
                        if(wait.getKey()!=id&&previous.getValue().contains(wait.getValue())){competing=true;break;}
                    }
                    if(!competing){continue;}
                    List<Integer> retry=new ArrayList<>(sequence);
                    retry.remove(Integer.valueOf(id));retry.add(id);
                    if(tried.add(retry)){
                        if(tried.size()>32){throw limit();}
                        alternatives.addLast(retry);
                    }
                }
            }
            throw new DependencyFailure(recipeId,resource==null?null:resource.substring(2),
                    resource!=null&&resource.startsWith("f:"),need,have,false);
        }
        private DependencyFailure limit(){return new DependencyFailure(recipeId,null,false,0,0,true);}

        private Map<Integer,Long> tryOrder(List<Integer> sequence,Map<String,Long> initial,boolean retry){
            Map<Integer,Long> pending=new LinkedHashMap<>(),ordered=new LinkedHashMap<>(),prefix=null;
            for(Integer id:sequence){pending.put(id,p.runs.get(id));}
            Map<String,Long> stock=new LinkedHashMap<>(initial);
            consumed.clear();continuation.clear();
            boolean assumed=false,allowContinuation=true;
            while(!pending.isEmpty()){
                if(++steps>8192){throw limit();}
                blocked.clear();resource=null;need=0;have=0;
                int chosen=-1;
                long batch=0;
                for(int pass=0;pass<(retry?1:2)&&chosen<0;pass++){
                    if(pass!=0&&!assumed&&candidateProducerPrefix(p.plan,pending,ordered)){break;}
                    for(Map.Entry<Integer,Long> entry:pending.entrySet()){
                        if(++work>65536){throw limit();}
                        int id=entry.getKey();
                        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(p.plan,id);
                        long runs=entry.getValue();
                        if(pass!=0||retry){
                            if(runs>1&&splittable.computeIfAbsent(id,k->canSplit(recipe))){
                                long possible=availableRuns(recipe,stock,runs,ordered.getOrDefault(id,0L));
                                if(possible>0&&possible<runs){runs=possible;}
                                else if(pass!=0){continue;}
                            }else if(pass!=0){continue;}
                        }
                        Map<String,Long> next=new LinkedHashMap<>(stock);
                        if(!consume(recipe,runs,next,ordered,pending)){continue;}
                        if(prefix==null&&ordered.containsKey(id)){prefix=new LinkedHashMap<>(ordered);}
                        if(!assumed&&allowContinuation){
                            if(prefix==null){
                                allowContinuation=!recipe.variableOutput&&!recipe.verifiedChanceOutput
                                        &&recipe.verifiedOutputAlternatives.size()==1&&!craft(recipe);
                            }else if(splittable.computeIfAbsent(id,k->canSplit(recipe))){
                                if(continuation.isEmpty()||continuation.get(continuation.size()-1).containsKey(id)){
                                    continuation.add(new LinkedHashMap<>());
                                }
                                continuation.get(continuation.size()-1).put(id,runs);
                            }else{allowContinuation=false;}
                        }
                        Set<String> used=consumed.computeIfAbsent(id,k->new HashSet<>());
                        for(Map.Entry<String,Long> item:stock.entrySet()){
                            if(next.getOrDefault(item.getKey(),0L)<item.getValue()){used.add(item.getKey());}
                        }
                        Map<String,Long> produced=outputs.computeIfAbsent(id,k->allOutputs(recipe,p.route,p.route.recipes.group(id)));
                        for(Map.Entry<String,Long> item:produced.entrySet()){
                            long total=Math.multiplyExact(item.getValue(),runs);
                            if(recipe.verifiedChanceOutput&&item.getKey().equals(key(recipe.output,false))){
                                total=Math.min(total,p.outputDemand.get(id));
                            }
                            next.merge(item.getKey(),total,Math::addExact);
                        }
                        if(assumed&&recipe.verifiedOutputAlternatives.size()>1){
                            next.merge(key(recipe.output,false),Math.multiplyExact(recipe.outputPerRun,runs),Math::addExact);
                        }
                        chosen=id;batch=runs;stock=next;
                        break;
                    }
                }
                if(chosen<0){
                    if(!assumed&&candidateProducerPrefix(p.plan,pending,ordered)){
                        // 后续只验证候选生产者下游，不派发依赖假定产物的任何步骤。
                        assumed=true;
                        if(prefix==null){prefix=new LinkedHashMap<>(ordered);}
                        for(Map.Entry<Integer,Long> entry:ordered.entrySet()){
                            ExecutionPlan.Node producer=SerialRecipeConfiguration.recipe(p.plan,entry.getKey());
                            if(producer.verifiedOutputAlternatives.size()>1){
                                stock.merge(key(producer.output,false),Math.multiplyExact(producer.outputPerRun,entry.getValue()),Math::addExact);
                            }
                        }
                        continue;
                    }
                    // 整批不足时显示下一份真正受阻的投入，不能要求玩家一次备齐本树全部份数。
                    ExecutionPlan.Node first=SerialRecipeConfiguration.recipe(p.plan,recipeId);
                    if(pending.get(recipeId)>1&&splittable.computeIfAbsent(recipeId,k->canSplit(first))){
                        consume(first,1,new LinkedHashMap<>(stock),ordered,pending);
                    }
                    return null;
                }
                ordered.merge(chosen,batch,Math::addExact);
                long left=pending.get(chosen)-batch;
                if(left==0){pending.remove(chosen);}else{pending.put(chosen,left);}
            }
            // 每个配方只出现一次的连续前缀交给原有批次执行器。实际收货后再盘点下一轮。
            return prefix==null?ordered:prefix;
        }

        private boolean canSplit(ExecutionPlan.Node recipe){
            int id=recipe.id;
            if(recipe.variableOutput||recipe.verifiedChanceOutput||recipe.verifiedOutputAlternatives.size()!=1
                    ||p.slotInputAllocations.containsKey(id)||p.machineItemBudgets.containsKey(id)||p.machineFluidBudgets.containsKey(id)
                    ||!p.rules.ingredients(id).isEmpty()){return false;}
            for(String item:recipe.inputsPerRun.keySet()){
                if(p.rules.reusable(id,item,item)){return false;}
            }
            return !craft(recipe);
        }
        private boolean craft(ExecutionPlan.Node recipe){
            SerialRecipeConfiguration.Group group=p.route.recipes.group(recipe.id);
            return p.route.nodes.stream().anyMatch(node->node.kind.craft()&&group.nodeIds.contains(node.id));
        }

        private long availableRuns(ExecutionPlan.Node recipe,Map<String,Long> stock,long count,long completed){
            for(Map.Entry<String,Long> input:recipe.inputsPerRun.entrySet()){
                count=Math.min(count,stock.getOrDefault(key(input.getKey(),false),0L)/input.getValue());
            }
            for(Map.Entry<String,Long> input:recipe.fluidInputsMbPerRun.entrySet()){
                long local=remainingInput(recipe.id,input.getKey(),input.getValue(),completed);
                count=Math.min(count,Math.addExact(stock.getOrDefault(key(input.getKey(),true),0L),local)/input.getValue());
            }
            return count;
        }

        private long remainingInput(int id,String actual,long perRun,long completed){
            return Math.max(0L,p.inputTanks.reserved(id,actual)-Math.multiplyExact(perRun,completed));
        }

        private boolean shortage(int id,String item,long required,long available){
            if(blocked.isEmpty()||recipeId==id){recipeId=id;resource=item;need=required;have=available;}
            blocked.putIfAbsent(id,item);
            return false;
        }

        private boolean consume(ExecutionPlan.Node recipe,long runs,Map<String,Long> next,
                Map<Integer,Long> ordered,Map<Integer,Long> pending){
            int id=recipe.id;
            Map<String,Long> heldTools=new LinkedHashMap<>();
            List<SlotCandidateAllocator.Result> slots=p.slotInputAllocations.getOrDefault(id,Collections.emptyList());
            if(!slots.isEmpty()){
                for(SlotCandidateAllocator.Result slot:slots){
                    if(!reserve(id,next,slot.reservedItems,slot.consumedItems,heldTools)
                            ||!reserve(id,next,slot.reservedFluids,slot.consumedFluids,heldTools)){return false;}
                }
                for(SlotInputDependency dependency:p.slotInputDependencies){
                    if(dependency.recipeNodeId!=id){continue;}
                    String item=key(dependency.identity,dependency.fluid);
                    long available=next.getOrDefault(item,0L);
                    if(!ordered.containsKey(dependency.producerNodeId)||pending.containsKey(dependency.producerNodeId)
                            ||available<dependency.amount){return shortage(id,item,dependency.amount,available);}
                    next.put(item,available-dependency.amount);
                    if(!dependency.consumed){heldTools.merge(item,dependency.amount,Math::addExact);}
                }
            }else{
                List<Ingredient> grid=p.plannedGrids.getOrDefault(id,Collections.emptyList());
                if(!grid.isEmpty()){
                    List<Ingredient> tools=new ArrayList<>();for(Ingredient cell:grid){if(cell.reusable){tools.add(cell);}}
                    if(!tools.isEmpty()){
                        GridAllocation allocation=allocateDemands(next,tools,Collections.nCopies(tools.size(),1L),Collections.emptyList());
                        if(!allocation.missing.isEmpty()){
                            String item=allocation.missing.keySet().iterator().next();
                            long required=tools.stream().filter(cell->cell.required.equals(item)).count();
                            return shortage(id,key(item,false),required,required-allocation.missing.get(item));
                        }
                        next.clear();next.putAll(allocation.after);heldTools.putAll(allocation.heldTools);
                    }
                    if(!actual(id,next,recipeItems.getOrDefault(id,Collections.emptyMap()),false)){return false;}
                }else{
                    Map<String,Map<String,Long>> items=p.machineItemBudgets.getOrDefault(id,Collections.emptyMap());
                    for(Map.Entry<String,Long> ingredient:recipe.inputsPerRun.entrySet()){
                        String item=ingredient.getKey();
                        if(items.containsKey(item)){
                            if(!actual(id,next,items.get(item),false)){return false;}
                        }else{
                            long absent=consumeIngredient(next,p.rules,id,item,ingredient.getValue(),runs,heldTools);
                            if(absent>0){
                                long required=Math.multiplyExact(ingredient.getValue(),p.rules.reusable(id,item,item)?1:runs);
                                return shortage(id,key(item,false),required,required-absent);
                            }
                        }
                    }
                }
                Map<String,Map<String,Long>> fluids=p.machineFluidBudgets.getOrDefault(id,Collections.emptyMap());
                Map<String,Long> required=new LinkedHashMap<>();
                for(Map.Entry<String,Long> fluid:recipe.fluidInputsMbPerRun.entrySet()){
                    if(fluids.containsKey(fluid.getKey())){
                        fluids.get(fluid.getKey()).forEach((name,amount)->required.merge(name,amount,Math::addExact));
                    }else{
                        required.merge(fluid.getKey(),Math.multiplyExact(fluid.getValue(),runs),Math::addExact);
                    }
                }
                long completed=ordered.getOrDefault(id,0L);
                required.replaceAll((name,amount)->Math.max(0L,amount-remainingInput(id,name,
                        recipe.fluidInputsMbPerRun.getOrDefault(name,0L),completed)));
                if(!actual(id,next,required,true)){return false;}
            }
            heldTools.forEach((item,count)->next.merge(item,count,Math::addExact));
            return true;
        }

        private boolean reserve(int id,Map<String,Long> stock,Map<String,Long> reserved,
                Map<String,Long> spent,Map<String,Long> heldTools){
            for(Map.Entry<String,Long> entry:reserved.entrySet()){
                String item=entry.getKey();long amount=entry.getValue(),available=stock.getOrDefault(item,0L);
                if(available<amount){return shortage(id,item,amount,available);}
                stock.put(item,available-amount);
                long reusable=amount-spent.getOrDefault(item,0L);
                if(reusable>0){heldTools.merge(item,reusable,Math::addExact);}
            }
            return true;
        }

        private boolean actual(int id,Map<String,Long> stock,Map<String,Long> amounts,boolean fluid){
            for(Map.Entry<String,Long> item:amounts.entrySet()){
                String name=key(item.getKey(),fluid);long available=stock.getOrDefault(name,0L);
                if(available<item.getValue()){return shortage(id,name,item.getValue(),available);}
                stock.put(name,available-item.getValue());
            }
            return true;
        }
    }
    private static boolean candidateProducerPrefix(ExecutionPlan plan,Map<Integer,Long> pending,Map<Integer,Long> ordered){
        if(pending.isEmpty()||ordered.isEmpty()){return false;}
        Set<Integer> candidateProducers=new HashSet<>();
        for(Integer id:ordered.keySet()){
            ExecutionPlan.Node producer=SerialRecipeConfiguration.recipe(plan,id);
            if(producer!=null&&producer.verifiedOutputAlternatives.size()>1){candidateProducers.add(id);}
        }
        if(candidateProducers.isEmpty()){return false;}
        for(Integer id:pending.keySet()){
            if(!deferredByCandidateProducer(plan,id,pending,candidateProducers,new HashSet<Integer>())){return false;}
        }
        return true;
    }
    private static boolean deferredByCandidateProducer(ExecutionPlan plan,int recipeId,Map<Integer,Long> pending,
            Set<Integer> candidateProducers,Set<Integer> visited){
        if(!visited.add(recipeId)){return false;}
        ExecutionPlan.Node consumer=SerialRecipeConfiguration.recipe(plan,recipeId);
        if(consumer==null){return false;}
        Set<String> accepted=new HashSet<>(consumer.inputsPerRun.keySet());
        consumer.verifiedItemAlternatives.values().forEach(accepted::addAll);
        for(Integer producerId:candidateProducers){
            ExecutionPlan.Node producer=SerialRecipeConfiguration.recipe(plan,producerId);
            if(producer!=null&&dependsOn(plan,consumer,producerId,new HashSet<Integer>())
                    &&producer.verifiedOutputAlternatives.stream().anyMatch(accepted::contains)){return true;}
        }
        for(Integer dependency:consumer.dependencies){
            if(pending.containsKey(dependency)&&deferredByCandidateProducer(plan,dependency,pending,candidateProducers,visited)){return true;}
        }
        return false;
    }
    private static boolean dependsOn(ExecutionPlan plan,ExecutionPlan.Node consumer,int target,Set<Integer> visited){
        if(!visited.add(consumer.id)){return false;}
        for(Integer dependency:consumer.dependencies){
            if(dependency==target){return true;}
            ExecutionPlan.Node child=SerialRecipeConfiguration.recipe(plan,dependency);
            if(child!=null&&dependsOn(plan,child,target,visited)){return true;}
        }
        return false;
    }
    private static long consumeIngredient(Map<String,Long> stock,StockRules rules,int recipe,String required,long perRun,long runs,Map<String,Long> heldTools){
        long remaining=rules.reusable(recipe,required,required)?perRun:Math.multiplyExact(perRun,runs);List<String> candidates=new ArrayList<>(stock.keySet());
        candidates.sort((left,right)->Boolean.compare(!left.equals(key(required,false)),!right.equals(key(required,false))));
        for(String resource:candidates){
            if(remaining==0){break;}if(!resource.startsWith("i:")||!rules.matches(recipe,required,resource.substring(2))){continue;}
            long have=stock.getOrDefault(resource,0L);boolean reuse=rules.reusable(recipe,required,resource.substring(2));
            long take=Math.min(have,remaining);
            stock.put(resource,have-take);
            if(reuse){heldTools.merge(resource,take,Math::addExact);}remaining-=take;
        }
        return remaining;
    }
    private static final class GridAllocation {
        final Map<String,Long> after,heldTools=new LinkedHashMap<>(),demands=new LinkedHashMap<>(),missing=new LinkedHashMap<>();
        final Map<String,Boolean> reusable=new LinkedHashMap<>();
        final List<Long> matchedCounts=new ArrayList<>();
        final List<Map<String,Long>> consumedByCell=new ArrayList<>();
        GridAllocation(Map<String,Long> stock){after=new LinkedHashMap<>(stock);}
    }
    private static final class IngredientMatch {
        final int cell;final Flow.Edge edge;
        IngredientMatch(int cell,Flow.Edge edge){this.cell=cell;this.edge=edge;}
    }
    /** 候选实际消费后，余下额度仍须能满足每一窄格；工具由真实原生生命周期另核。 */
    public static boolean canAllocateIngredients(List<Ingredient> cells,Map<String,Long> budgets,long runs){
        if(cells==null||cells.size()>9||budgets==null||budgets.size()>16384||runs<0){throw new IllegalArgumentException("剩余工作台格、次数或消费额度无效");}
        List<Ingredient> consuming=new ArrayList<>();
        for(Ingredient cell:cells){if(cell==null){throw new IllegalArgumentException("工作台格候选缺失");}if(!cell.reusable){consuming.add(cell);}}
        if(consuming.isEmpty()||runs==0){return true;}
        Map<String,Long> stock=new LinkedHashMap<>();
        budgets.forEach((identity,amount)->{TaskConfiguration.text(identity);if(amount==null||amount<0){throw new IllegalArgumentException("剩余消费额度不能为负");}stock.put(key(identity,false),amount);});
        return allocateDemands(stock,consuming,Collections.nCopies(consuming.size(),runs),Collections.emptyList()).missing.isEmpty();
    }
    private static final class Claim {
        final int recipe;final Ingredient ingredient;final long amount;
        Claim(int recipe,Ingredient ingredient,long amount){this.recipe=recipe;this.ingredient=ingredient;this.amount=amount;}
    }
    private static final class ClaimsAllocator {
        final List<Claim> claims=new ArrayList<>();
        final Map<String,Long> consumed=new LinkedHashMap<>();
        final Map<Integer,Map<String,Long>> recipeItems=new LinkedHashMap<>();
        GridAllocation allocate(Map<String,Long> stock,ExecutionPlan.Node recipe,List<Ingredient> grid,long runs){
            List<Long> amounts=new ArrayList<>();for(Ingredient cell:grid){amounts.add(cell.reusable?1:runs);}
            return allocateClaims(stock,recipe.id,grid,amounts);
        }
        GridAllocation reserve(Map<String,Long> stock,String identity,long amount){
            if(amount==0){return new GridAllocation(stock);}
            return allocateClaims(stock,-1,Collections.singletonList(new Ingredient(identity,Collections.singleton(identity),false)),Collections.singletonList(amount));
        }
        GridAllocation allocateClaims(Map<String,Long> stock,int recipeId,List<Ingredient> grid,List<Long> requested){
            Map<String,Long> pool=new LinkedHashMap<>(stock);consumed.forEach((identity,count)->pool.merge(identity,count,Math::addExact));
            List<Ingredient> ingredients=new ArrayList<>();List<Long> amounts=new ArrayList<>();
            for(Claim claim:claims){ingredients.add(claim.ingredient);amounts.add(claim.amount);}
            int previous=claims.size();
            for(int cell=0;cell<grid.size();cell++){ingredients.add(grid.get(cell));amounts.add(requested.get(cell));}
            if(ingredients.size()>8192){throw new IllegalArgumentException("全树候选格分配超过8192项核验上限");}
            GridAllocation complete=allocateDemands(pool,ingredients,amounts,Collections.singletonList(previous));
            for(int cell=0;cell<previous;cell++){
                if(complete.matchedCounts.get(cell)!=claims.get(cell).amount){throw new IllegalArgumentException("全树重配不能撤销先前已保留的材料");}
            }
            GridAllocation current=new GridAllocation(complete.after);
            current.heldTools.putAll(complete.heldTools);
            for(int cell=0;cell<grid.size();cell++){
                Ingredient ingredient=grid.get(cell);long required=amounts.get(previous+cell),matched=complete.matchedCounts.get(previous+cell);
                current.demands.merge(ingredient.required,required,Math::addExact);current.reusable.put(ingredient.required,ingredient.reusable);
                if(required>matched){current.missing.merge(ingredient.required,required-matched,Math::addExact);}
                if(!ingredient.reusable&&matched>0){claims.add(new Claim(recipeId,ingredient,matched));}
            }
            consumed.clear();recipeItems.clear();int claim=0;
            for(int cell=0;cell<ingredients.size();cell++){
                if(ingredients.get(cell).reusable||complete.matchedCounts.get(cell)==0){continue;}
                Claim assigned=claims.get(claim++);
                for(Map.Entry<String,Long> entry:complete.consumedByCell.get(cell).entrySet()){
                    consumed.merge(entry.getKey(),entry.getValue(),Math::addExact);
                    recipeItems.computeIfAbsent(assigned.recipe,ignored->new LinkedHashMap<>()).merge(entry.getKey().substring(2),entry.getValue(),Math::addExact);
                }
            }
            return current;
        }
    }
    /** 按每格批准候选建立容量网络；回退边可把宽格已占用的材料让给窄格。 */
    private static GridAllocation allocateGrid(Map<String,Long> stock,List<Ingredient> cells,long runs){
        List<Long> amounts=new ArrayList<>();for(Ingredient cell:cells){amounts.add(cell.reusable?1:runs);}
        return allocateDemands(stock,cells,amounts,Collections.emptyList());
    }
    private static void validateGrid(ExecutionPlan.Node recipe,List<Ingredient> cells){
        if(cells==null||cells.isEmpty()||cells.size()>9){throw new IllegalArgumentException("工作台格候选布局无效");}
        Map<String,Long> perRun=new LinkedHashMap<>();
        Map<String,Boolean> reuse=new LinkedHashMap<>();
        for(Ingredient cell:cells){if(cell==null){throw new IllegalArgumentException("工作台格候选缺失");}perRun.merge(cell.required,1L,Math::addExact);
            Boolean prior=reuse.putIfAbsent(cell.required,cell.reusable);
            if(prior!=null&&prior!=cell.reusable){throw new IllegalArgumentException("同身份工作台格的复用规则不一致");}
        }
        if(!perRun.equals(recipe.inputsPerRun)){throw new IllegalArgumentException("工作台格候选与当前 NEI 每份向量不符");}
    }
    private static GridAllocation allocateDemands(Map<String,Long> stock,List<Ingredient> cells,List<Long> amounts,List<Integer> preservePrefix){
        GridAllocation result=new GridAllocation(stock);List<String> actuals=new ArrayList<>();
        for(Map.Entry<String,Long> entry:stock.entrySet()){if(entry.getKey().startsWith("i:")&&entry.getValue()>0){actuals.add(entry.getKey());}}
        int source=0,actualStart=1,cellStart=actualStart+actuals.size(),sink=cellStart+cells.size();
        Flow flow=new Flow(sink+1);List<Flow.Edge> supplies=new ArrayList<>(),requirements=new ArrayList<>();
        Map<String,List<Integer>> cellsByCandidate=new HashMap<>();
        for(int cell=0;cell<cells.size();cell++){
            for(String candidate:cells.get(cell).candidates){
                cellsByCandidate.computeIfAbsent(candidate,ignored->new ArrayList<>()).add(cell);
            }
        }
        List<List<IngredientMatch>> matching=new ArrayList<>();
        for(int item=0;item<actuals.size();item++){
            String identity=actuals.get(item).substring(2);
            supplies.add(flow.add(source,actualStart+item,stock.get(actuals.get(item))));
            matching.add(new ArrayList<IngredientMatch>());
            List<Integer> direct=cellsByCandidate.get(identity);
            String toolKey=WorkbenchTransaction.toolCandidateKey(identity);
            List<Integer> aliases=toolKey==null||toolKey.equals(identity)?null:cellsByCandidate.get(toolKey);
            int directIndex=0,aliasIndex=0;
            while(direct!=null&&directIndex<direct.size()||aliases!=null&&aliasIndex<aliases.size()){
                int cell;
                if(aliases==null||aliasIndex>=aliases.size()
                        ||direct!=null&&directIndex<direct.size()&&direct.get(directIndex)<aliases.get(aliasIndex)){
                    cell=direct.get(directIndex++);
                }else if(direct==null||directIndex>=direct.size()||aliases.get(aliasIndex)<direct.get(directIndex)){
                    cell=aliases.get(aliasIndex++);
                }else{
                    cell=direct.get(directIndex++);aliasIndex++;
                }
                Flow.Edge edge=flow.add(actualStart+item,cellStart+cell,stock.get(actuals.get(item)));
                matching.get(item).add(new IngredientMatch(cell,edge));
            }
        }
        int prefix=preservePrefix.isEmpty()?0:preservePrefix.get(0);
        for(int cell=0;cell<cells.size();cell++){
            Ingredient ingredient=cells.get(cell);long demand=amounts.get(cell);
            result.reusable.put(ingredient.required,ingredient.reusable);
            result.demands.merge(ingredient.required,demand,Math::addExact);
            requirements.add(flow.add(cellStart+cell,sink,cell<prefix?demand:0));
            result.consumedByCell.add(new LinkedHashMap<>());
        }
        if(prefix>0){flow.maximize(source,sink);}
        for(int cell=prefix;cell<cells.size();cell++){requirements.set(cell,flow.add(cellStart+cell,sink,amounts.get(cell)));}
        flow.maximize(source,sink);
        for(int item=0;item<actuals.size();item++){
            String actual=actuals.get(item);Flow.Edge supply=supplies.get(item);result.after.put(actual,stock.get(actual)-(supply.original-supply.capacity));
            for(IngredientMatch match:matching.get(item)){
                Flow.Edge matched=match.edge;
                if(matched!=null&&matched.original>matched.capacity){
                    long count=matched.original-matched.capacity;
                    result.consumedByCell.get(match.cell).put(actual,count);
                    if(cells.get(match.cell).reusable){result.heldTools.merge(actual,count,Math::addExact);}
                }
            }
        }
        for(int cell=0;cell<cells.size();cell++){
            long unmet=requirements.get(cell).capacity;result.matchedCounts.add(amounts.get(cell)-unmet);
            if(unmet>0){result.missing.merge(cells.get(cell).required,unmet,Math::addExact);}
        }
        return result;
    }
    private static final class Flow {
        static final class Edge {
            final int to,reverse;final long original;long capacity;
            Edge(int to,int reverse,long capacity){this.to=to;this.reverse=reverse;this.original=capacity;this.capacity=capacity;}
        }
        final List<List<Edge>> edges=new ArrayList<>();final int[] level,cursor;int count,work;
        Flow(int nodes){for(int node=0;node<nodes;node++){edges.add(new ArrayList<>());}level=new int[nodes];cursor=new int[nodes];}
        Edge add(int from,int to,long capacity){
            if(++count>262144){throw new IllegalArgumentException("全树候选库存分配超过262144条有界匹配边");}
            Edge forward=new Edge(to,edges.get(to).size(),capacity),reverse=new Edge(from,edges.get(from).size(),0);edges.get(from).add(forward);edges.get(to).add(reverse);return forward;
        }
        void maximize(int source,int sink){
            while(levels(source,sink)){Arrays.fill(cursor,0);while(push(source,sink,Long.MAX_VALUE,0)>0){/* 每次至少饱和一条有界网络边。 */}}
        }
        boolean levels(int source,int sink){
            Arrays.fill(level,-1);ArrayDeque<Integer> queue=new ArrayDeque<>();queue.add(source);level[source]=0;
            while(!queue.isEmpty()){int node=queue.remove();for(Edge edge:edges.get(node)){step();if(edge.capacity>0&&level[edge.to]<0){level[edge.to]=level[node]+1;queue.add(edge.to);}}}
            return level[sink]>=0;
        }
        long push(int node,int sink,long maximum,int depth){
            if(depth>128){throw new IllegalArgumentException("全树候选匹配增广链超过128层核验上限");}
            if(node==sink){return maximum;}
            for(;cursor[node]<edges.get(node).size();cursor[node]++){
                step();
                Edge edge=edges.get(node).get(cursor[node]);if(edge.capacity==0||level[edge.to]!=level[node]+1){continue;}
                long amount=push(edge.to,sink,Math.min(maximum,edge.capacity),depth+1);
                if(amount>0){edge.capacity-=amount;Edge reverse=edges.get(edge.to).get(edge.reverse);reverse.capacity=Math.addExact(reverse.capacity,amount);return amount;}
            }
            return 0;
        }
        void step(){if(++work>2097152){throw new IllegalArgumentException("全树候选库存匹配超过2097152个有界工作单元");}}
    }
    private static void collectOutput(Map<String,Long> output,SerialRecipeConfiguration.Group group,ExecutionPlan.Node recipe,String identity,boolean fluid){
        long count=SerialRecipeConfiguration.output(group,recipe,identity,fluid);
        if(count<1){throw new IllegalArgumentException("配方有非 NEI 收货："+identity);}
        output.put(key(identity,fluid),count);
    }
    static final class Position {
        final String nodeId,allocation,physical;final long maximum;
        Position(String nodeId,String resource,String physical,long maximum){this.nodeId=nodeId;this.allocation=nodeId+"|"+resource;this.physical=physical;this.maximum=maximum;}
    }
    /** 已按逻辑槽冻结过的逐槽用料不可再合并，即使不同槽本批选中同一身份。 */
    private static Map<String,Long> frozenInputs(List<SerialRoute.Node> steps,Map<String,List<Position>> inputs){
        Map<String,Long> units=new LinkedHashMap<>();
        Map<String,List<Position>> frozen=new LinkedHashMap<>();
        Map<String,Integer> offsets=new LinkedHashMap<>();
        for(SerialRoute.Node node:steps){
            if(node.kind!=SerialRoute.Kind.ITEM_INPUT){continue;}
            String resource=key(node.identity,false);
            Position position=inputs.get(resource).get(offsets.merge(resource,1,Integer::sum)-1);
            String slot="s:"+node.id;
            units.put(slot,node.amount);
            frozen.put(slot,Collections.singletonList(position));
        }
        inputs.clear();inputs.putAll(frozen);
        return units;
    }
    static Map<String,List<Position>> positions(SerialRecipeConfiguration.Group group,List<SerialRoute.Node> steps,boolean input,
            Map<String,String> actualItems,Map<String,String> actualFluids,ExecutionPlan.Node recipe){
        Map<String,List<Position>> result=new LinkedHashMap<>();
        Map<String,String> unverified=new LinkedHashMap<>();
        for(SerialRoute.Node node:steps){
            if(node.kind.circuit()||node.kind.catalyst()||node.kind.craft()||node.kind.input()!=input){continue;}
            if(node.kind.collection()){
                for(SerialRoute.Resource resource:node.collection.resources){
                    String resourceKey=key(resource.identity,resource.fluid);
                    if(resource.fluid){for(org.betterautosteve.inventory.GenericFluidPort.Address port:node.collection.fluidPorts){
                        addPosition(result,resourceKey,node.id,SerialRecipeConfiguration.fluidKey(port,resource.identity),"fluid:"+port.physicalOwnerId(),group,true,input);}}
                    else{for(TaskConfiguration.Endpoint slot:node.collection.itemSlots){addPosition(result,resourceKey,node.id,
                            SerialRecipeConfiguration.itemKey(slot,resource.identity),"item:"+slot.physicalSlotId(),group,false,input,
                            candidateOutputPoolForGroup(group,resource.identity,recipe)?candidateOutputCapacity(group,slot):null);}}
                }
            }else{
                if(node.identity==null||node.kind.fluid()&&node.fluid==null||!node.kind.fluid()&&node.item==null){
                    throw new BindingFailure(group.recipeNodeId,node.identity,input,"配方 "+group.recipeNodeId+" 的步骤 "+node.id+" 未完成绑定",
                            node.id,null);
                }
                String actual=actualIdentity(node,actualItems,actualFluids);
                String physical=node.kind.fluid()?"fluid:"+node.fluid.physicalOwnerId():"item:"+node.item.physicalSlotId();
                boolean candidate=candidateOutputPoolForGroup(group,node.identity,recipe)&&!input&&node.kind==SerialRoute.Kind.ITEM_OUTPUT;
                String capacityKey=inputCapacityKey(node,actual);
                // 允许某个入口仅支持部分候选。没有该身份的容量证据，绝不向这个位置分配。
                if(input&&!group.capacities.containsKey(capacityKey)){
                    unverified.putIfAbsent(key(node.identity,node.kind.fluid()),capacityKey);continue;
                }
                addPosition(result,key(node.identity,node.kind.fluid()),node.id,capacityKey,
                        physical,group,node.kind.fluid(),input,candidate?candidateOutputCapacity(group,node.item):null);
            }
        }
        unverified.forEach((resource,capacityKey)->{
            if(!result.containsKey(resource)){
                throw new BindingFailure(group.recipeNodeId,resource.substring(2),true,
                        "配方 "+group.recipeNodeId+" 缺少已核实容量："+capacityKey);
            }
        });
        return result;
    }
    private static void addPosition(Map<String,List<Position>> target,String resource,String node,String capacityKey,String physical,
            SerialRecipeConfiguration.Group group,boolean fluid,boolean input){
        addPosition(target,resource,node,capacityKey,physical,group,fluid,input,null);
    }
    private static void addPosition(Map<String,List<Position>> target,String resource,String node,String capacityKey,String physical,
            SerialRecipeConfiguration.Group group,boolean fluid,boolean input,Long maximumOverride){
        SerialRecipeConfiguration.Capacity capacity=group.capacities.get(capacityKey);
        if(capacity==null||capacity.fluid!=fluid){throw new BindingFailure(group.recipeNodeId,resource.substring(2),input,
                "配方 "+group.recipeNodeId+" 缺少已核实容量："+capacityKey,node,null);}
        target.computeIfAbsent(resource,ignored->new ArrayList<>()).add(new Position(node,resource,physical,
                maximumOverride==null?capacity.maximum():maximumOverride));
    }
    private static boolean candidateOutputPool(ExecutionPlan.Node recipe,SerialRecipeConfiguration.Group group,String identity,boolean fluid){
        return !fluid&&recipe.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT&&recipe.verifiedOutputAlternatives.size()>1
                &&recipe.verifiedOutputAlternatives.contains(identity)&&group.itemOutputs.keySet().equals(new HashSet<>(recipe.verifiedOutputAlternatives));
    }
    private static boolean candidateOutputPoolForGroup(SerialRecipeConfiguration.Group group,String identity,ExecutionPlan.Node recipe){
        return recipe.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT&&recipe.verifiedOutputAlternatives.size()>1
                &&group.itemOutputs.keySet().equals(new HashSet<>(recipe.verifiedOutputAlternatives))
                &&recipe.verifiedOutputAlternatives.contains(identity);
    }
    private static long candidateOutputCapacity(SerialRecipeConfiguration.Group group,TaskConfiguration.Endpoint endpoint){
        long maximum=Long.MAX_VALUE;
        for(String identity:group.itemOutputs.keySet()){
            SerialRecipeConfiguration.Capacity capacity=group.capacities.get(SerialRecipeConfiguration.itemKey(endpoint,identity));
            if(capacity==null||capacity.fluid){throw new IllegalArgumentException("候选产物缺少逐身份容量核验："+identity);}
            maximum=Math.min(maximum,capacity.maximum());
        }
        return maximum;
    }
    static long capacity(Map<String,List<Position>> positions,String identity){
        List<Position> values=positions.get(identity);if(values==null||values.isEmpty()){throw new IllegalArgumentException("配方缺少投入或收取绑定："+identity.substring(2));}
        Map<String,Long> capacities=new LinkedHashMap<>();
        for(Position value:values){Long before=capacities.putIfAbsent(value.physical,value.maximum);if(before!=null&&before!=value.maximum){throw new IllegalArgumentException("同一物理位置的绑定容量不一致："+value.physical);}}
        long total=0;for(long count:capacities.values()){total=Math.addExact(total,count);}return total;
    }
    private static final class AllocationBudget {
        int work;
        void step(){if(++work>131072){throw new IllegalArgumentException("配方共享槽位的完整容量分配超过核算上限，请减少重叠绑定");}}
    }
    static boolean fitsOne(Map<String,List<Position>> positions,Map<String,Long> perRun){
        return assign(positions,perRun,1,new AllocationBudget())!=null;
    }
    /** 先按原位实物拆分每个输入的位置，再用同一套共享槽位分配补齐缺量。 */
    private static Map<String,Long> assignInputs(Map<String,List<Position>> positions,Map<String,Long> perRun,long runs,
            AllocationBudget budget,Map<String,Long> preloaded){
        if(preloaded.isEmpty()){return assign(positions,perRun,runs,budget);}
        Map<String,Long> assigned=new LinkedHashMap<>(),remaining=new LinkedHashMap<>();
        Map<String,Position> occupied=new HashMap<>();
        for(Map.Entry<String,Long> entry:perRun.entrySet()){
            String resource=entry.getKey();
            long required=Math.multiplyExact(entry.getValue(),runs);
            for(Position position:positions.get(resource)){
                long credit=preloaded.getOrDefault(position.nodeId,0L);
                if(credit<=0||required==0){continue;}
                if(credit>position.maximum||occupied.putIfAbsent(position.physical,position)!=null){return null;}
                long use=Math.min(required,credit);
                assigned.put(position.allocation,use);required-=use;
            }
            if(required>0){remaining.put(resource,required);}
        }
        if(remaining.isEmpty()){return assigned;}
        Map<String,List<Position>> free=new LinkedHashMap<>();
        for(String resource:remaining.keySet()){
            List<Position> options=new ArrayList<>();
            for(Position position:positions.get(resource)){
                Position used=occupied.get(position.physical);
                if(used==null){options.add(position);}
                else if(used==position){
                    long room=position.maximum-assigned.get(position.allocation);
                    if(room>0){options.add(new Position(position.nodeId,resource,position.physical,room));}
                }
            }
            if(options.isEmpty()){return null;}
            free.put(resource,options);
        }
        Map<String,Long> extra=assign(free,remaining,1,budget);
        if(extra==null){return null;}
        extra.forEach((slot,amount)->assigned.merge(slot,amount,Math::addExact));
        return assigned;
    }
    /** 一个真实槽或罐在同批只能承载一种身份；不能把不同资源各自都算成可用全容量。 */
    private static Map<String,Long> assign(Map<String,List<Position>> positions,Map<String,Long> perRun,long runs,AllocationBudget budget){
        List<String> resources=new ArrayList<>(perRun.keySet());
        resources.sort((left,right)->Integer.compare(uniquePositions(positions.get(left)).size(),uniquePositions(positions.get(right)).size()));
        Map<String,Long> result=new LinkedHashMap<>();
        return assignResource(positions,perRun,runs,resources,0,new HashSet<>(),result,budget)?result:null;
    }
    private static List<Position> uniquePositions(List<Position> source){
        Map<String,Position> unique=new LinkedHashMap<>();for(Position position:source){unique.putIfAbsent(position.physical,position);}
        List<Position> result=new ArrayList<>(unique.values());result.sort((a,b)->Long.compare(b.maximum,a.maximum));return result;
    }
    private static boolean assignResource(Map<String,List<Position>> positions,Map<String,Long> perRun,long runs,List<String> resources,
            int resource,Set<String> occupied,Map<String,Long> allocated,AllocationBudget budget){
        budget.step();if(resource==resources.size()){return true;}
        String identity=resources.get(resource);List<Position> available=new ArrayList<>();
        for(Position position:uniquePositions(positions.get(identity))){if(!occupied.contains(position.physical)){available.add(position);}}
        long need=Math.multiplyExact(perRun.get(identity),runs),room=0;for(Position position:available){room=Math.addExact(room,position.maximum);}
        if(room<need){return false;}
        return choosePositions(positions,perRun,runs,resources,resource,available,0,need,occupied,allocated,budget);
    }
    private static boolean choosePositions(Map<String,List<Position>> positions,Map<String,Long> perRun,long runs,List<String> resources,
            int resource,List<Position> available,int index,long remaining,Set<String> occupied,Map<String,Long> allocated,AllocationBudget budget){
        budget.step();
        if(remaining==0){return assignResource(positions,perRun,runs,resources,resource+1,occupied,allocated,budget);}
        long room=0;for(int i=index;i<available.size();i++){room=Math.addExact(room,available.get(i).maximum);}
        if(room<remaining){return false;}
        Set<String> equivalent=new HashSet<>();
        for(int i=index;i<available.size();i++){
            Position position=available.get(i);
            String signature=positionSignature(position.physical,positions,resources,resource);
            if(!equivalent.add(signature)){continue;}
            long previous=allocated.getOrDefault(position.allocation,0L);
            long take=Math.min(remaining,Math.min(position.maximum,Integer.MAX_VALUE-previous));
            if(take==0){continue;}
            occupied.add(position.physical);allocated.put(position.allocation,Math.addExact(previous,take));
            if(choosePositions(positions,perRun,runs,resources,resource,available,i+1,remaining-take,occupied,allocated,budget)){return true;}
            occupied.remove(position.physical);if(previous==0){allocated.remove(position.allocation);}else{allocated.put(position.allocation,previous);}
            if(resource==resources.size()-1){return false;}
        }
        return false;
    }
    private static String positionSignature(String physical,Map<String,List<Position>> positions,List<String> resources,int start){
        StringBuilder result=new StringBuilder();
        for(int resource=start;resource<resources.size();resource++){
            long maximum=0;for(Position position:positions.get(resources.get(resource))){if(position.physical.equals(physical)){maximum=position.maximum;break;}}
            result.append(maximum).append(';');
        }
        return result.toString();
    }
}
