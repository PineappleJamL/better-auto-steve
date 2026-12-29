package org.betterautosteve.plan;

import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只编译经过适配的配方和已核实保底；不选择替代路线或访问游戏对象。 */
public final class ExecutionPlan {
    public static final String CATALYST_EXECUTION_UNAVAILABLE="当前树含不消耗的实体催化剂，自动装换和取回尚不可用";
    private static final int MAX_VERIFIED_ITEM_ALTERNATIVES=4096;
    public enum Mode { ONE_RECIPE, ALL_REMAINING }
    /** 输出身份可重名，件数与毫桶必须随冻结路线一起传递。 */
    public enum OutputKind { ITEM_COUNT, FLUID_MB }
    public final String snapshotId;
    public final List<Integer> roots;
    public final List<Step> steps;
    /** 完整NEI树仍是路线与数量权威；steps只表示本次获准执行的节点。 */
    public final List<Integer> treeRoots;
    public final List<Step> treeSteps;
    /** 不派发制作的 NEI 节点编号及实际需要供应的物品身份。 */
    public final Map<Integer,String> stockOnlyNodes;
    /** 根目标仍使用原书签数量，即使该根只从现货供应。 */
    public final Map<Integer,Long> stockOnlyTargets;
    /** null保留旧整树契约；非空列表表示已显式冻结的执行范围。 */
    public final List<Integer> configuredNodeIds;
    /** 仅供NEI配置展示；从不授予任务执行资格。 */
    public final boolean configurationOnly;
    /** 仅保留已识别的树结构用于现货抵扣，禁止以此节点的数量派发生产。 */
    public final Map<Integer,String> unavailableRecipes;
    public final String configurationSnapshotKey;
    private final boolean orderedScope;
    private final String serialRouteReason;

    public static final class Node {
        public final int id;
        public final String recipeKey;
        public final String output;
        public final OutputKind outputKind;
        public final boolean multipleOutputs;
        public final long target;
        public final long outputPerRun;
        public final long maximumOutputPerRun;
        public final boolean variableOutput;
        public final boolean verifiedChanceOutput;
        /** 当前节点所选配方明确列出的等量物品产物候选，首项为树选产物。 */
        public final List<String> verifiedOutputAlternatives;
        public final Map<String, Long> inputsPerRun;
        /** 以绑定投入为键，候选按原树选料优先的顺序保存，每项保持完整物品身份。 */
        public final Map<String,List<String>> verifiedItemAlternatives;
        /** 等 mB 的已核实流体输入候选，每项首位为树选身份。 */
        public final Map<String,List<String>> verifiedFluidAlternatives;
        public final Map<String,Map<String,Long>> verifiedFluidAlternativeAmounts;
        public final Map<String,Map<String,Long>> verifiedAlternativeAmounts;
        public final Map<String, Long> returnsPerRun;
        public final Map<String, Long> fluidInputsMbPerRun;
        /** 配置投影中由 NEI 明确核到的全部物品产物及每份数量。 */
        public final Map<String, Long> outputItemsPerRun;
        /** 已核实可能出现的额外件数，不计入预计供货。 */
        public final Map<String, Long> optionalItemsPerRun;
        /** 配置投影中由 NEI 明确核到的全部流体产物及每份 mB。 */
        public final Map<String, Long> outputFluidsMbPerRun;
        /** 同一机器开工前须在位的实体，不乘执行次数，也不纳入消耗或返还库存。 */
        public final Map<String, Long> catalysts;
        /** 仅保存来源已核实的实体催化剂候选，绑定原身份始终保留。 */
        public final Map<String,List<String>> verifiedCatalystAlternatives;
        public final List<Integer> dependencies;

        /** verifiedGross 要求适配器已确认物品件数、抵扣前基准、完整配方和确定返还行为。 */
        public Node(int id, String recipeKey, String output, long target, long outputPerRun,
                Map<String, Long> inputsPerRun, Map<String, Long> returnsPerRun,
                List<Integer> dependencies, boolean verifiedGross) {
            this(id, recipeKey, output, target, outputPerRun, inputsPerRun, returnsPerRun,
                    Collections.<String, Long>emptyMap(), dependencies, verifiedGross);
        }

        public Node(int id, String recipeKey, String output, long target, long outputPerRun,
                Map<String, Long> inputsPerRun, Map<String, Long> returnsPerRun,
                Map<String, Long> fluidInputsMbPerRun, List<Integer> dependencies, boolean verifiedGross) {
            this(id, recipeKey, output, target, outputPerRun, inputsPerRun, returnsPerRun,
                    fluidInputsMbPerRun, dependencies, verifiedGross, OutputKind.ITEM_COUNT);
        }

        public Node(int id, String recipeKey, String output, long target, long outputPerRun,
                Map<String, Long> inputsPerRun, Map<String, Long> returnsPerRun,
                Map<String, Long> fluidInputsMbPerRun, List<Integer> dependencies, boolean verifiedGross, OutputKind outputKind) {
            this(id, recipeKey, output, target, outputPerRun, inputsPerRun, returnsPerRun, fluidInputsMbPerRun, dependencies,
                    verifiedGross, outputKind, false);
        }

        public Node(int id, String recipeKey, String output, long target, long outputPerRun,
                Map<String, Long> inputsPerRun, Map<String, Long> returnsPerRun,
                Map<String, Long> fluidInputsMbPerRun, List<Integer> dependencies, boolean verifiedGross, OutputKind outputKind,
                boolean multipleOutputs) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,Collections.emptyMap());
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,catalysts,outputPerRun,false);
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts,long maximumOutputPerRun,boolean verifiedChanceOutput) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,catalysts,maximumOutputPerRun,verifiedChanceOutput,Collections.emptyMap());
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts,long maximumOutputPerRun,boolean verifiedChanceOutput,
                Map<String,List<String>> verifiedItemAlternatives) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,catalysts,maximumOutputPerRun,verifiedChanceOutput,
                    verifiedItemAlternatives,Collections.emptyMap());
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts,long maximumOutputPerRun,boolean verifiedChanceOutput,
                Map<String,List<String>> verifiedItemAlternatives,Map<String,Map<String,Long>> verifiedAlternativeAmounts) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,catalysts,maximumOutputPerRun,verifiedChanceOutput,
                    verifiedItemAlternatives,verifiedAlternativeAmounts,Collections.singletonList(output));
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts,long maximumOutputPerRun,boolean verifiedChanceOutput,
                Map<String,List<String>> verifiedItemAlternatives,Map<String,Map<String,Long>> verifiedAlternativeAmounts,
                List<String> verifiedOutputAlternatives) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,catalysts,maximumOutputPerRun,verifiedChanceOutput,
                    verifiedItemAlternatives,verifiedAlternativeAmounts,verifiedOutputAlternatives,Collections.emptyMap());
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts,long maximumOutputPerRun,boolean verifiedChanceOutput,
                Map<String,List<String>> verifiedItemAlternatives,Map<String,Map<String,Long>> verifiedAlternativeAmounts,
                List<String> verifiedOutputAlternatives,Map<String,List<String>> verifiedCatalystAlternatives) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,catalysts,maximumOutputPerRun,verifiedChanceOutput,
                    verifiedItemAlternatives,verifiedAlternativeAmounts,verifiedOutputAlternatives,verifiedCatalystAlternatives,Collections.emptyMap());
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts,long maximumOutputPerRun,boolean verifiedChanceOutput,
                Map<String,List<String>> verifiedItemAlternatives,Map<String,Map<String,Long>> verifiedAlternativeAmounts,
                List<String> verifiedOutputAlternatives,Map<String,List<String>> verifiedCatalystAlternatives,
                Map<String,List<String>> verifiedFluidAlternatives) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,catalysts,maximumOutputPerRun,verifiedChanceOutput,
                    verifiedItemAlternatives,verifiedAlternativeAmounts,verifiedOutputAlternatives,verifiedCatalystAlternatives,
                    verifiedFluidAlternatives,Collections.emptyMap());
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts,long maximumOutputPerRun,boolean verifiedChanceOutput,
                Map<String,List<String>> verifiedItemAlternatives,Map<String,Map<String,Long>> verifiedAlternativeAmounts,
                List<String> verifiedOutputAlternatives,Map<String,List<String>> verifiedCatalystAlternatives,
                Map<String,List<String>> verifiedFluidAlternatives,Map<String,Map<String,Long>> verifiedFluidAlternativeAmounts) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,catalysts,maximumOutputPerRun,verifiedChanceOutput,
                    verifiedItemAlternatives,verifiedAlternativeAmounts,verifiedOutputAlternatives,verifiedCatalystAlternatives,
                    verifiedFluidAlternatives,verifiedFluidAlternativeAmounts,Collections.emptyMap(),Collections.emptyMap());
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts,long maximumOutputPerRun,boolean verifiedChanceOutput,
                Map<String,List<String>> verifiedItemAlternatives,Map<String,Map<String,Long>> verifiedAlternativeAmounts,
                List<String> verifiedOutputAlternatives,Map<String,List<String>> verifiedCatalystAlternatives,
                Map<String,List<String>> verifiedFluidAlternatives,Map<String,Map<String,Long>> verifiedFluidAlternativeAmounts,
                Map<String,Long> outputItemsPerRun,Map<String,Long> outputFluidsMbPerRun) {
            this(id,recipeKey,output,target,outputPerRun,inputsPerRun,returnsPerRun,fluidInputsMbPerRun,dependencies,
                    verifiedGross,outputKind,multipleOutputs,catalysts,maximumOutputPerRun,verifiedChanceOutput,
                    verifiedItemAlternatives,verifiedAlternativeAmounts,verifiedOutputAlternatives,verifiedCatalystAlternatives,
                    verifiedFluidAlternatives,verifiedFluidAlternativeAmounts,outputItemsPerRun,outputFluidsMbPerRun,Collections.emptyMap());
        }

        public Node(int id,String recipeKey,String output,long target,long outputPerRun,
                Map<String,Long> inputsPerRun,Map<String,Long> returnsPerRun,Map<String,Long> fluidInputsMbPerRun,
                List<Integer> dependencies,boolean verifiedGross,OutputKind outputKind,boolean multipleOutputs,
                Map<String,Long> catalysts,long maximumOutputPerRun,boolean verifiedChanceOutput,
                Map<String,List<String>> verifiedItemAlternatives,Map<String,Map<String,Long>> verifiedAlternativeAmounts,
                List<String> verifiedOutputAlternatives,Map<String,List<String>> verifiedCatalystAlternatives,
                Map<String,List<String>> verifiedFluidAlternatives,Map<String,Map<String,Long>> verifiedFluidAlternativeAmounts,
                Map<String,Long> outputItemsPerRun,Map<String,Long> outputFluidsMbPerRun,Map<String,Long> optionalItemsPerRun) {
            text(recipeKey);
            text(output);
            if (id < 0 || id >= 512 || target < 0 || outputPerRun <= 0 || !verifiedGross
                    || dependencies == null || dependencies.size() > 512 || outputKind == null
                    || maximumOutputPerRun < outputPerRun || (!verifiedChanceOutput && maximumOutputPerRun != outputPerRun)
                    || (verifiedChanceOutput && outputKind != OutputKind.ITEM_COUNT)) {
                throw new IllegalArgumentException("配方、数量单位或库存基准尚未确认");
            }
            this.id = id;
            this.recipeKey = recipeKey;
            this.output = output;
            this.outputKind = outputKind;
            this.multipleOutputs = multipleOutputs;
            this.target = target;
            this.outputPerRun = outputPerRun;
            this.maximumOutputPerRun=maximumOutputPerRun;
            this.variableOutput=maximumOutputPerRun>outputPerRun;
            this.verifiedChanceOutput=verifiedChanceOutput;
            this.verifiedOutputAlternatives=freezeVerifiedOutputAlternatives(verifiedOutputAlternatives,output,outputKind);
            this.inputsPerRun = quantities(inputsPerRun, 1);
            this.verifiedItemAlternatives = freezeVerifiedItemAlternatives(verifiedItemAlternatives,this.inputsPerRun);
            this.returnsPerRun = quantities(returnsPerRun, 1);
            this.fluidInputsMbPerRun = quantities(fluidInputsMbPerRun, 1);
            this.outputItemsPerRun = quantities(outputItemsPerRun, 1);
            this.optionalItemsPerRun = quantities(optionalItemsPerRun, 1);
            if(this.optionalItemsPerRun.size()>64){throw new IllegalArgumentException("概率副产物种类超限");}
            this.outputFluidsMbPerRun = quantities(outputFluidsMbPerRun, 1);
            this.verifiedFluidAlternatives=freezeVerifiedItemAlternatives(verifiedFluidAlternatives,this.fluidInputsMbPerRun);
            this.verifiedFluidAlternatives.forEach((bound,choices)->{
                if(!bound.equals(choices.get(0))){throw new IllegalArgumentException("流体候选必须以树选流体为首");}
            });
            this.catalysts = quantities(catalysts,1);
            this.verifiedCatalystAlternatives=freezeVerifiedItemAlternatives(verifiedCatalystAlternatives,this.catalysts);
            if(!this.catalysts.isEmpty()){
                // 旧计划和直接构建的节点也必须遵守来源采集时的互斥约束。
                Set<String> consumed=new HashSet<>(this.inputsPerRun.keySet());
                this.verifiedItemAlternatives.values().forEach(consumed::addAll);
                if(!Collections.disjoint(consumed,this.catalysts.keySet())
                        ||this.verifiedCatalystAlternatives.values().stream().anyMatch(values->!Collections.disjoint(consumed,values))){
                    throw new IllegalArgumentException("普通投入和实体催化剂不能共用同一物品身份");
                }
            }
            for(String bound:this.verifiedCatalystAlternatives.keySet()){
                if(this.catalysts.get(bound)!=1L){throw new IllegalArgumentException("零消耗催化剂候选的存在条件须为一件");}
            }
            if(verifiedAlternativeAmounts==null){throw new IllegalArgumentException("缺少候选物品原生用量");}
            this.verifiedAlternativeAmounts=freezeAmounts(verifiedAlternativeAmounts,this.verifiedItemAlternatives);
            this.verifiedFluidAlternativeAmounts=freezeAmounts(verifiedFluidAlternativeAmounts,this.verifiedFluidAlternatives);
            if(verifiedChanceOutput&&(!this.returnsPerRun.isEmpty()||!this.catalysts.isEmpty())){
                throw new IllegalArgumentException("保底产物不支持工具返还及实体催化剂");
            }
            if(this.catalysts.size()>64||this.catalysts.values().stream().anyMatch(count->count>64)){
                throw new IllegalArgumentException("实体催化剂的槽位或数量超限");
            }
            Set<Integer> unique = new HashSet<Integer>();
            for (Integer dependency : dependencies) {
                if (dependency == null || dependency < 0 || dependency >= 512 || !unique.add(dependency)) {
                    throw new IllegalArgumentException("无效或重复依赖");
                }
            }
            this.dependencies = Collections.unmodifiableList(new ArrayList<Integer>(dependencies));
        }

        private static Map<String,Map<String,Long>> freezeAmounts(Map<String,Map<String,Long>> source,Map<String,List<String>> candidates){
            if(source==null){throw new IllegalArgumentException("缺少替代用量");}
            Map<String,Map<String,Long>> amounts=new LinkedHashMap<>();
            source.forEach((bound,variants)->{
                List<String> allowed=candidates.get(bound);
                if(allowed==null||variants==null||variants.isEmpty()||variants.containsKey(bound)||!allowed.containsAll(variants.keySet())){
                    throw new IllegalArgumentException("替代用量不属于已核对的候选槽");
                }
                Map<String,Long> measured=quantities(variants,1);
                if(measured.values().stream().anyMatch(amount->amount>Integer.MAX_VALUE)){
                    throw new IllegalArgumentException("替代用量超出原生接口范围");
                }
                amounts.put(bound,measured);
            });
            return Collections.unmodifiableMap(amounts);
        }

        public long alternativeFluidAmount(String bound,String actual){
            return verifiedFluidAlternativeAmounts.getOrDefault(bound,Collections.emptyMap()).getOrDefault(actual,fluidInputsMbPerRun.get(bound));
        }

        public long alternativeItemAmount(String bound,String actual){
            return verifiedAlternativeAmounts.getOrDefault(bound,Collections.emptyMap()).getOrDefault(actual,inputsPerRun.get(bound));
        }
    }

    public static final class Step {
        public final Node node;
        public final long runs;
        public final long produced;
        public final long surplus;

        private Step(Node node) {
            this.node = node;
            // 避免 target + yield - 1 的向上取整溢出。
            runs = node.target / node.outputPerRun + (node.target % node.outputPerRun == 0 ? 0 : 1);
            produced = multiply(runs, node.outputPerRun);
            surplus = produced - node.target;
            quantities(node.inputsPerRun, runs);
            quantities(node.returnsPerRun, runs);
            quantities(node.fluidInputsMbPerRun, runs);
        }

        /** confirmedRuns 只能来自已确认收货并处理完应回收物的执行记录。 */
        public Batch batch(long confirmedRuns, Mode mode) {
            if (confirmedRuns < 0 || confirmedRuns > runs || mode == null) {
                throw new IllegalArgumentException("无效步骤进度");
            }
            long remaining = runs - confirmedRuns;
            return new Batch(node, mode == Mode.ONE_RECIPE ? Math.min(1, remaining) : remaining);
        }
    }

    public static final class Batch {
        public final long runs;
        public final OutputKind outputKind;
        public final long outputCount;
        public final Map<String, Long> inputs;
        public final Map<String, Long> returns;
        public final Map<String, Long> fluidInputsMb;

        private Batch(Node node, long runs) {
            this.runs = runs;
            outputKind = node.outputKind;
            outputCount = multiply(node.outputPerRun, runs);
            inputs = quantities(node.inputsPerRun, runs);
            returns = quantities(node.returnsPerRun, runs);
            fluidInputsMb = quantities(node.fluidInputsMbPerRun, runs);
        }
    }

    private ExecutionPlan(String snapshotId, List<Integer> roots, List<Step> steps, Map<Integer,String> stockOnlyNodes,
            Map<Integer,Long> stockOnlyTargets) {
        this(snapshotId, roots, steps, roots, steps, null, false,stockOnlyNodes,stockOnlyTargets);
    }

    private ExecutionPlan(String snapshotId, List<Integer> roots, List<Step> steps,
            List<Integer> treeRoots, List<Step> treeSteps, List<Integer> configuredNodeIds, boolean orderedScope,
            Map<Integer,String> stockOnlyNodes, Map<Integer,Long> stockOnlyTargets) {
        this(snapshotId,roots,steps,treeRoots,treeSteps,configuredNodeIds,orderedScope,stockOnlyNodes,stockOnlyTargets,false,null);
    }

    private ExecutionPlan(String snapshotId, List<Integer> roots, List<Step> steps,
            List<Integer> treeRoots, List<Step> treeSteps, List<Integer> configuredNodeIds, boolean orderedScope,
            Map<Integer,String> stockOnlyNodes, Map<Integer,Long> stockOnlyTargets,boolean configurationOnly) {
        this(snapshotId,roots,steps,treeRoots,treeSteps,configuredNodeIds,orderedScope,stockOnlyNodes,stockOnlyTargets,configurationOnly,null);
    }

    private ExecutionPlan(String snapshotId, List<Integer> roots, List<Step> steps,
            List<Integer> treeRoots, List<Step> treeSteps, List<Integer> configuredNodeIds, boolean orderedScope,
            Map<Integer,String> stockOnlyNodes, Map<Integer,Long> stockOnlyTargets,boolean configurationOnly,String configurationSnapshotKey) {
        this(snapshotId,roots,steps,treeRoots,treeSteps,configuredNodeIds,orderedScope,stockOnlyNodes,
                stockOnlyTargets,configurationOnly,configurationSnapshotKey,Collections.emptyMap());
    }

    private ExecutionPlan(String snapshotId, List<Integer> roots, List<Step> steps,
            List<Integer> treeRoots, List<Step> treeSteps, List<Integer> configuredNodeIds, boolean orderedScope,
            Map<Integer,String> stockOnlyNodes, Map<Integer,Long> stockOnlyTargets,boolean configurationOnly,
            String configurationSnapshotKey,Map<Integer,String> unavailableRecipes) {
        this.unavailableRecipes=unavailableRecipes;
        this.snapshotId = snapshotId;
        this.orderedScope = orderedScope;
        this.roots = Collections.unmodifiableList(new ArrayList<Integer>(roots));
        this.steps = Collections.unmodifiableList(new ArrayList<Step>(steps));
        this.treeRoots = Collections.unmodifiableList(new ArrayList<Integer>(treeRoots));
        this.treeSteps = Collections.unmodifiableList(new ArrayList<Step>(treeSteps));
        this.stockOnlyNodes=stockOnlyNodes;
        this.stockOnlyTargets=stockOnlyTargets;
        this.configurationOnly=configurationOnly;
        this.configurationSnapshotKey=configurationSnapshotKey;
        this.serialRouteReason = !unavailableRecipes.isEmpty()?"未解析节点仅可按串行路线抵扣现货":
                stockOnlyNodes.isEmpty()?serialRouteReason(treeSteps):"当前树含仅从现货供应的节点，请使用已配置的串行路线";
        this.configuredNodeIds = configuredNodeIds == null ? null
                : Collections.unmodifiableList(new ArrayList<Integer>(configuredNodeIds));
    }

    public boolean scoped() { return configuredNodeIds != null; }

    public ExecutionPlan withUnavailableRecipes(Map<Integer,String> reasons) {
        if(reasons==null||reasons.size()>treeSteps.size()||!reasons.entrySet().containsAll(unavailableRecipes.entrySet())){
            throw new IllegalArgumentException("不可移除原有配方阻断或增加树外节点");
        }
        if(reasons.equals(unavailableRecipes)){return this;}
        Set<Integer> ids=new HashSet<>();
        for(Step step:treeSteps){ids.add(step.node.id);}
        reasons.forEach((id,reason)->{
            if(!ids.contains(id)||reason==null||reason.trim().isEmpty()||reason.length()>512){
                throw new IllegalArgumentException("未解析配方的节点或原因无效");
            }
        });
        return new ExecutionPlan(snapshotId,roots,steps,treeRoots,treeSteps,configuredNodeIds,orderedScope,
                stockOnlyNodes,stockOnlyTargets,configurationOnly,configurationSnapshotKey,
                Collections.unmodifiableMap(new LinkedHashMap<>(reasons)));
    }

    public ExecutionPlan asConfigurationOnly(String snapshotKey) {
        if(snapshotKey==null||!snapshotKey.matches("[0-9a-f]{64}")){throw new IllegalArgumentException("配置树身份摘要无效");}
        if(configurationOnly&&snapshotKey.equals(configurationSnapshotKey)){return this;}
        return new ExecutionPlan(snapshotId,roots,steps,treeRoots,treeSteps,configuredNodeIds,orderedScope,
                stockOnlyNodes,stockOnlyTargets,true,snapshotKey,unavailableRecipes);
    }

    public void requireDispatchable() {
        if(configurationOnly){throw new IllegalArgumentException("NEI树快照仅用于配置，不能执行任务");}
    }

    public boolean orderedConfiguredNodes() { return orderedScope; }
    public boolean stockOnlyItem(String identity) { return stockOnlyNodes.containsValue(identity); }
    public boolean hasOnlyStockTargets() { return treeSteps.isEmpty()&&!stockOnlyTargets.isEmpty(); }

    /** 新快照ID可以变化；完整路线、原数量和获准步骤必须逐项相同。 */
    public boolean sameTreeAndScope(ExecutionPlan other) {
        if (other == null || configurationOnly != other.configurationOnly
                || !unavailableRecipes.equals(other.unavailableRecipes)
                || !java.util.Objects.equals(configurationSnapshotKey,other.configurationSnapshotKey) || orderedScope != other.orderedScope
                || !treeRoots.equals(other.treeRoots) || !roots.equals(other.roots)
                || !stockOnlyNodes.equals(other.stockOnlyNodes) || !stockOnlyTargets.equals(other.stockOnlyTargets)
                || treeSteps.size() != other.treeSteps.size() || steps.size() != other.steps.size()) { return false; }
        for (int i = 0; i < treeSteps.size(); i++) {
            Node first = treeSteps.get(i).node, second = other.treeSteps.get(i).node;
            if (first.id != second.id || !first.recipeKey.equals(second.recipeKey) || !first.output.equals(second.output)
                    || first.outputKind != second.outputKind || first.multipleOutputs != second.multipleOutputs
                    || first.target != second.target || first.outputPerRun != second.outputPerRun
                    || first.maximumOutputPerRun != second.maximumOutputPerRun || first.verifiedChanceOutput != second.verifiedChanceOutput
                    || !first.inputsPerRun.equals(second.inputsPerRun) || !first.returnsPerRun.equals(second.returnsPerRun)
                    || !first.verifiedItemAlternatives.equals(second.verifiedItemAlternatives)
                    || !first.verifiedFluidAlternatives.equals(second.verifiedFluidAlternatives)
                    || !first.verifiedFluidAlternativeAmounts.equals(second.verifiedFluidAlternativeAmounts)
                    || !first.verifiedAlternativeAmounts.equals(second.verifiedAlternativeAmounts)
                    || !first.verifiedOutputAlternatives.equals(second.verifiedOutputAlternatives)
                    || !first.outputItemsPerRun.equals(second.outputItemsPerRun)
                    || !first.optionalItemsPerRun.equals(second.optionalItemsPerRun)
                    || !first.outputFluidsMbPerRun.equals(second.outputFluidsMbPerRun)
                    || !first.catalysts.equals(second.catalysts)
                    || !first.verifiedCatalystAlternatives.equals(second.verifiedCatalystAlternatives)
                    || !first.fluidInputsMbPerRun.equals(second.fluidInputsMbPerRun) || !first.dependencies.equals(second.dependencies)) { return false; }
        }
        for (int i = 0; i < steps.size(); i++) { if (steps.get(i).node.id != other.steps.get(i).node.id) { return false; } }
        return true;
    }

    private static String serialRouteReason(List<Step> tree) {
        if(tree.stream().anyMatch(step->!step.node.catalysts.isEmpty())){
            return CATALYST_EXECUTION_UNAVAILABLE;
        }
        Set<String> seen = new HashSet<>();
        Set<String> duplicates = new HashSet<>();
        for (Step step : tree) {
            if (step.node.verifiedChanceOutput) { return "当前树含按保底计件的产物，请使用已配置的串行路线"; }
            if (step.node.verifiedOutputAlternatives.size()>1) { return "当前树含已核验的产物候选，尚未接入串行收货"; }
            if (!step.node.verifiedItemAlternatives.isEmpty()||!step.node.verifiedFluidAlternatives.isEmpty()) { return "当前树含已核对的原生替代投入，请使用已配置的串行路线"; }
            if (step.node.multipleOutputs) { return "当前树含多产物配方，请先配置并保存串行收取路线"; }
            if (!seen.add(step.node.recipeKey)) { duplicates.add(step.node.recipeKey); }
        }
        if(tree.stream().anyMatch(step->!step.node.returnsPerRun.isEmpty()&&WorkbenchTransaction.isStandardRecipeKey(step.node.recipeKey))){
            return "当前树含配方返还物，请使用已配置的串行合成节点";
        }
        // 同一配方跨分支复用余产时，固定逐节点执行会重复备料和制作。
        for (Step step : tree) {
            if (!duplicates.contains(step.node.recipeKey)) { continue; }
            if (WorkbenchTransaction.isStandardRecipeKey(step.node.recipeKey)
                    && step.node.inputsPerRun.keySet().stream().anyMatch(item -> WorkbenchTransaction.toolCandidateKey(item)!=null)) {
                return "当前树多个分支使用同一带工具配方，请使用已配置的串行合成节点";
            }
            if (step.surplus > 0 || step.node.target == 0) {
                return "当前树的多个分支共用合成余产，请使用已配置的串行合成节点";
            }
        }
        return "";
    }

    public String serialRouteReason() { return serialRouteReason; }
    public boolean hasPhysicalCatalysts(){
        return treeSteps.stream().anyMatch(step->!step.node.catalysts.isEmpty());
    }
    public boolean requiresSerialRoute() { return !serialRouteReason.isEmpty(); }

    public void requireAutomaticExecution() {
        requireDispatchable();
        if (requiresSerialRoute()) {
            throw new IllegalArgumentException(serialRouteReason);
        }
    }

    /** 串行收货仍按绑定身份核验，候选产物必须等实际身份回执接通后才能启动。 */
    public void requireSerialOutputCompatibility() {
        requireSerialOutputCompatibility(null);
    }

    /** 只检查本次配置执行范围，未配置分支不应阻断当前任务。 */
    public void requireSerialOutputCompatibility(Set<Integer> activeRecipeNodeIds) {
        if(activeRecipeNodeIds!=null&&activeRecipeNodeIds.size()>512){throw new IllegalArgumentException("串行执行范围超限");}
        if(treeSteps.stream().anyMatch(step->(activeRecipeNodeIds==null||activeRecipeNodeIds.contains(step.node.id))
                &&step.node.verifiedOutputAlternatives.size()>1)){
            throw new IllegalArgumentException("NEI产物候选尚未接入串行收货");
        }
    }

    /** 候选收货仅在精确身份集合、唯一收货节点和逐候选槽容量都已冻结时放行。 */
    public void requireSerialOutputCompatibility(Set<Integer> activeRecipeNodeIds,SerialRoute route){
        if(route==null||route.recipes==null){
            if(!unavailableRecipes.isEmpty()){throw new IllegalArgumentException("未解析配方需要按配方分组的路线核对现货");}
            requireSerialOutputCompatibility(activeRecipeNodeIds);return;
        }
        if(activeRecipeNodeIds!=null&&activeRecipeNodeIds.size()>512){throw new IllegalArgumentException("串行执行范围超限");}
        for(Step step:treeSteps){
            Node recipe=step.node;
            if(unavailableRecipes.containsKey(recipe.id)){continue;}
            if((activeRecipeNodeIds!=null&&!activeRecipeNodeIds.contains(recipe.id))||recipe.verifiedOutputAlternatives.size()<2){continue;}
            if(recipe.outputKind!=OutputKind.ITEM_COUNT||recipe.verifiedChanceOutput||!recipe.returnsPerRun.isEmpty()){
                throw new IllegalArgumentException("候选产物类型或副产物尚未接入串行收货");
            }
            SerialRecipeConfiguration.Group group=route.recipes.group(recipe.id);
            if(group==null||!group.recipeKey.equals(recipe.recipeKey)
                    ||!group.itemOutputs.keySet().equals(new HashSet<>(recipe.verifiedOutputAlternatives))){
                throw new IllegalArgumentException("候选产物缺少当前配方的完整已核验输出向量");
            }
            for(String candidate:recipe.verifiedOutputAlternatives){
                if(!Long.valueOf(recipe.outputPerRun).equals(group.itemOutputs.get(candidate))){
                    throw new IllegalArgumentException("候选产物数量与 NEI 已核验产率不符");
                }
            }
            List<SerialRoute.Node> outputs=new ArrayList<>();
            for(SerialRoute.Node node:route.nodes){
                if(group.nodeIds.contains(node.id)&&(node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind.collection())){outputs.add(node);}
            }
            if(outputs.size()!=1){throw new IllegalArgumentException("候选产物必须使用唯一的已绑定收货节点");}
            SerialRoute.Node output=outputs.get(0);
            List<TaskConfiguration.Endpoint> endpoints=new ArrayList<>();
            if(output.kind==SerialRoute.Kind.ITEM_OUTPUT){
                if(!recipe.verifiedOutputAlternatives.contains(output.identity)||output.item==null){
                    throw new IllegalArgumentException("候选产物输出槽未绑定原 NEI 候选");
                }
                endpoints.add(output.item);
            }else{
                if(output.collection==null||output.collection.itemSlots.isEmpty()||!output.collection.fluidPorts.isEmpty()
                        ||output.collection.resources.size()!=1||output.collection.resources.get(0).fluid
                        ||!recipe.verifiedOutputAlternatives.contains(output.collection.resources.get(0).identity)){
                    throw new IllegalArgumentException("候选产物共用收货须绑定一个物品候选资源");
                }
                endpoints.addAll(output.collection.itemSlots);
            }
            for(String candidate:recipe.verifiedOutputAlternatives){
                for(TaskConfiguration.Endpoint endpoint:endpoints){
                    SerialRecipeConfiguration.Capacity capacity=group.capacities.get(SerialRecipeConfiguration.itemKey(endpoint,candidate));
                    if(capacity==null||capacity.fluid){throw new IllegalArgumentException("候选产物槽缺少逐身份容量核验："+candidate);}
                }
            }
        }
    }

    /** 只过滤原顺序，不补依赖、不重算目标，也不删除节点上的原依赖事实。 */
    public ExecutionPlan selectConfiguredNodes(List<Integer> selected) {
        requireDispatchable();
        if (selected == null || selected.isEmpty() || selected.size() > treeSteps.size()) {
            throw new IllegalArgumentException("没有已配置执行步骤，或执行范围超出当前树");
        }
        Set<Integer> remaining = new HashSet<Integer>();
        for (Integer id : selected) {
            if (id == null || !remaining.add(id)) { throw new IllegalArgumentException("执行范围含空或重复节点"); }
        }
        List<Step> ordered = new ArrayList<Step>();
        List<Integer> scope = new ArrayList<Integer>();
        Set<Integer> consumed = new HashSet<Integer>();
        for (Step step : treeSteps) {
            if (remaining.remove(step.node.id)) {
                ordered.add(step); scope.add(step.node.id); consumed.addAll(step.node.dependencies);
            }
        }
        if (!remaining.isEmpty()) { throw new IllegalArgumentException("执行范围包含当前树以外节点"); }
        List<Integer> terminals = new ArrayList<Integer>();
        for (Integer id : scope) { if (!consumed.contains(id)) { terminals.add(id); } }
        return new ExecutionPlan(snapshotId, terminals, ordered, treeRoots, treeSteps, scope, false,stockOnlyNodes,stockOnlyTargets,false,null,unavailableRecipes);
    }

    /** 新任务冻结玩家顺序，同时保留原树供备料及恢复核验。 */
    public ExecutionPlan selectOrderedConfiguredNodes(List<Integer> selected) {
        requireDispatchable();
        ExecutionPlan originalScope = selectConfiguredNodes(selected);
        Map<Integer, Integer> positions = new HashMap<Integer, Integer>();
        for (int i = 0; i < selected.size(); i++) { positions.put(selected.get(i), i); }
        List<Step> ordered = new ArrayList<Step>(Collections.nCopies(selected.size(), null));
        Map<Integer, Integer> latestAncestorPositions = new HashMap<Integer, Integer>();
        for (Step step : treeSteps) {
            int latest = -1;
            // 沿原树顺序传递最晚的已配置上游位置，连同未配置的中间依赖一起检查。
            for (Integer parent : step.node.dependencies) {
                latest = Math.max(latest, latestAncestorPositions.get(parent));
            }
            Integer position = positions.get(step.node.id);
            if (position != null) {
                if (position <= latest) {
                    throw new IllegalArgumentException("节点顺序存在前置步骤冲突，请把上游节点移到使用它的节点前面");
                }
                ordered.set(position, step);
                latest = position;
            }
            latestAncestorPositions.put(step.node.id, latest);
        }
        List<Integer> terminals = new ArrayList<Integer>();
        for (Integer id : selected) {
            if (originalScope.roots.contains(id)) { terminals.add(id); }
        }
        return new ExecutionPlan(snapshotId, terminals, ordered, treeRoots, treeSteps, selected, true,stockOnlyNodes,stockOnlyTargets,false,null,unavailableRecipes);
    }

    /** 新范围格式完整保存树；不能把裁剪后的依赖图冒充原树。 */
    public Map<String, Object> toData() {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("snapshotId", snapshotId);
        result.put("roots", integerData(treeRoots));
        List<Object> nodes = new ArrayList<Object>();
        for (Step step : treeSteps) {
            Node node = step.node;
            Map<String, Object> value = new LinkedHashMap<String, Object>();
            value.put("id", (long) node.id); value.put("recipeKey", node.recipeKey); value.put("output", node.output);
            // 旧物品计划保持原格式，避免改变已保存配置与会话的身份比较。
            if (node.outputKind != OutputKind.ITEM_COUNT) { value.put("outputKind", node.outputKind.name()); }
            if (node.multipleOutputs) { value.put("multipleOutputs", true); }
            if (!node.catalysts.isEmpty()) { value.put("catalysts",node.catalysts); }
            if (!node.verifiedCatalystAlternatives.isEmpty()) { value.put("verifiedCatalystAlternatives",node.verifiedCatalystAlternatives); }
            if (node.verifiedChanceOutput) { value.put("maximumOutputPerRun",node.maximumOutputPerRun); }
            if (node.verifiedOutputAlternatives.size()>1) { value.put("verifiedOutputAlternatives",node.verifiedOutputAlternatives); }
            if (!node.verifiedItemAlternatives.isEmpty()) { value.put("verifiedItemAlternatives",node.verifiedItemAlternatives); }
            if (!node.verifiedFluidAlternatives.isEmpty()) { value.put("verifiedFluidAlternatives",node.verifiedFluidAlternatives); }
            if (!node.verifiedFluidAlternativeAmounts.isEmpty()) { value.put("verifiedFluidAlternativeAmounts",node.verifiedFluidAlternativeAmounts); }
            if (!node.verifiedAlternativeAmounts.isEmpty()) { value.put("verifiedAlternativeAmounts",node.verifiedAlternativeAmounts); }
            value.put("target", node.target); value.put("outputPerRun", node.outputPerRun);
            value.put("inputs", node.inputsPerRun); value.put("returns", node.returnsPerRun);
            value.put("fluidInputsMb", node.fluidInputsMbPerRun); value.put("dependencies", integerData(node.dependencies));
            if(!node.outputItemsPerRun.isEmpty()){value.put("outputItemsPerRun",node.outputItemsPerRun);}
            if(!node.optionalItemsPerRun.isEmpty()){value.put("optionalItemsPerRun",node.optionalItemsPerRun);}
            if(!node.outputFluidsMbPerRun.isEmpty()){value.put("outputFluidsMbPerRun",node.outputFluidsMbPerRun);}
            nodes.add(Collections.unmodifiableMap(value));
        }
        result.put("nodes", Collections.unmodifiableList(nodes));
        if (!stockOnlyNodes.isEmpty()) { result.put("stockOnlyNodes",stockOnlyData()); }
        if (!unavailableRecipes.isEmpty()) { result.put("unavailableRecipes",indexedData(unavailableRecipes)); }
        if (!stockOnlyTargets.isEmpty()) { result.put("stockOnlyTargets",indexedData(stockOnlyTargets)); }
        if(configurationOnly){result.put("configurationOnly",true);result.put("configurationSnapshotKey",configurationSnapshotKey);}
        if (scoped()) {
            result.put(orderedScope ? "orderedConfiguredNodeIds" : "configuredNodeIds", integerData(configuredNodeIds));
        }
        return Collections.unmodifiableMap(result);
    }

    /** 只读取新完整树格式；旧会话仍由其原版本解析器处理。 */
    public static ExecutionPlan fromData(Map<String, Object> value) {
        Set<String> expected = new HashSet<String>();
        Collections.addAll(expected, "snapshotId", "roots", "nodes");
        if (value.containsKey("stockOnlyNodes")) { expected.add("stockOnlyNodes"); }
        if (value.containsKey("unavailableRecipes")) { expected.add("unavailableRecipes"); }
        if (value.containsKey("stockOnlyTargets")) { expected.add("stockOnlyTargets"); }
        if (value.containsKey("configuredNodeIds")) { expected.add("configuredNodeIds"); }
        boolean configurationOnly=value.containsKey("configurationOnly");
        String configurationSnapshotKey=null;
        if(configurationOnly){
            expected.add("configurationOnly");expected.add("configurationSnapshotKey");
            if(!Boolean.TRUE.equals(value.get("configurationOnly"))||!(value.get("configurationSnapshotKey") instanceof String)
                    ||!((String)value.get("configurationSnapshotKey")).matches("[0-9a-f]{64}")){
                throw new IllegalArgumentException("配置展示标记或树身份摘要无效");
            }
            configurationSnapshotKey=(String)value.get("configurationSnapshotKey");
        }
        boolean ordered = value.containsKey("orderedConfiguredNodeIds");
        if (ordered) { expected.add("orderedConfiguredNodeIds"); }
        if ((ordered && value.containsKey("configuredNodeIds")) || !value.keySet().equals(expected)
                || !(value.get("snapshotId") instanceof String)) {
            throw new IllegalArgumentException("完整树字段缺失或未知");
        }
        List<Node> nodes = new ArrayList<Node>();
        List<Integer> order = new ArrayList<Integer>();
        for (Object raw : dataList(value.get("nodes"))) {
            Map<String, Object> node = dataMap(raw);
            Set<String> fields = new HashSet<String>();
            Collections.addAll(fields, "id", "recipeKey", "output", "target", "outputPerRun", "inputs", "returns", "fluidInputsMb", "dependencies");
            if (node.containsKey("outputKind")) { fields.add("outputKind"); }
            Map<String,Long> catalysts=Collections.emptyMap();
            if(node.containsKey("catalysts")){
                fields.add("catalysts");
                catalysts=dataQuantities(node.get("catalysts"));
                if(catalysts.isEmpty()){throw new IllegalArgumentException("空催化剂字段无效");}
            }
            boolean catalystAlternatives=node.containsKey("verifiedCatalystAlternatives");
            if(catalystAlternatives){fields.add("verifiedCatalystAlternatives");}
            boolean multipleOutputs = node.containsKey("multipleOutputs");
            if (multipleOutputs) {
                fields.add("multipleOutputs");
                if (!Boolean.TRUE.equals(node.get("multipleOutputs"))) { throw new IllegalArgumentException("多产物标记无效"); }
            }
            boolean chanceOutput=node.containsKey("maximumOutputPerRun");
            if(chanceOutput){fields.add("maximumOutputPerRun");}
            boolean outputAlternatives=node.containsKey("verifiedOutputAlternatives");
            List<String> verifiedOutputs=outputAlternatives?dataStrings(node.get("verifiedOutputAlternatives")):null;
            if(outputAlternatives){fields.add("verifiedOutputAlternatives");}
            boolean itemAlternatives=node.containsKey("verifiedItemAlternatives");
            if(itemAlternatives){fields.add("verifiedItemAlternatives");}
            boolean fluidAlternatives=node.containsKey("verifiedFluidAlternatives");
            if(fluidAlternatives){fields.add("verifiedFluidAlternatives");}
            Map<String,Map<String,Long>> alternativeAmounts=dataAmounts(node,fields,"verifiedAlternativeAmounts");
            Map<String,Map<String,Long>> fluidAmounts=dataAmounts(node,fields,"verifiedFluidAlternativeAmounts");
            Map<String,Long> outputItems=node.containsKey("outputItemsPerRun")?dataQuantities(node.get("outputItemsPerRun")):Collections.emptyMap();
            if(node.containsKey("outputItemsPerRun")){fields.add("outputItemsPerRun");}
            Map<String,Long> optionalItems=node.containsKey("optionalItemsPerRun")?dataQuantities(node.get("optionalItemsPerRun")):Collections.emptyMap();
            if(node.containsKey("optionalItemsPerRun")){fields.add("optionalItemsPerRun");}
            Map<String,Long> outputFluids=node.containsKey("outputFluidsMbPerRun")?dataQuantities(node.get("outputFluidsMbPerRun")):Collections.emptyMap();
            if(node.containsKey("outputFluidsMbPerRun")){fields.add("outputFluidsMbPerRun");}
            if (!node.keySet().equals(fields) || !(node.get("recipeKey") instanceof String) || !(node.get("output") instanceof String)) {
                throw new IllegalArgumentException("完整树节点字段缺失或未知");
            }
            long id = dataNumber(node.get("id"));
            if (id < 0 || id >= 512) { throw new IllegalArgumentException("完整树节点编号无效"); }
            order.add((int) id);
            OutputKind outputKind = OutputKind.ITEM_COUNT;
            if (node.containsKey("outputKind")) {
                Object kind = node.get("outputKind");
                if (!(kind instanceof String)) { throw new IllegalArgumentException("完整树输出类型无效"); }
                outputKind = OutputKind.valueOf((String) kind);
            }
            long minimum=dataNumber(node.get("outputPerRun"));
            nodes.add(new Node((int) id, (String) node.get("recipeKey"), (String) node.get("output"),
                    dataNumber(node.get("target")), minimum,
                    dataQuantities(node.get("inputs")), dataQuantities(node.get("returns")), dataQuantities(node.get("fluidInputsMb")),
                    dataIntegers(node.get("dependencies")), true, outputKind, multipleOutputs,catalysts,
                    chanceOutput?dataNumber(node.get("maximumOutputPerRun")):minimum,chanceOutput,
                    itemAlternatives?dataVerifiedItemAlternatives(node.get("verifiedItemAlternatives")):Collections.emptyMap(),alternativeAmounts,
                    outputAlternatives?verifiedOutputs:Collections.singletonList((String)node.get("output")),
                    catalystAlternatives?dataVerifiedItemAlternatives(node.get("verifiedCatalystAlternatives")):Collections.emptyMap(),
                    fluidAlternatives?dataVerifiedItemAlternatives(node.get("verifiedFluidAlternatives")):Collections.emptyMap(),fluidAmounts,
                    outputItems,outputFluids,optionalItems));
        }
        Map<Integer,String> stockOnly=new LinkedHashMap<>();
        if(value.containsKey("stockOnlyNodes")){
            for(Map.Entry<String,Object> entry:dataMap(value.get("stockOnlyNodes")).entrySet()){
                if(!(entry.getValue() instanceof String)){
                    throw new IllegalArgumentException("仅现货节点字段无效");
                }
                stockOnly.put(dataIndex(entry.getKey()),(String)entry.getValue());
            }
            if(stockOnly.isEmpty()){throw new IllegalArgumentException("仅现货节点字段为空");}
        }
        Map<Integer,Long> stockTargets=new LinkedHashMap<>();
        if(value.containsKey("stockOnlyTargets")){
            for(Map.Entry<String,Object> entry:dataMap(value.get("stockOnlyTargets")).entrySet()){
                stockTargets.put(dataIndex(entry.getKey()),dataNumber(entry.getValue()));
            }
            if(stockTargets.isEmpty()){throw new IllegalArgumentException("仅现货目标字段为空");}
        }
        ExecutionPlan tree = compileInternal((String) value.get("snapshotId"), nodes, dataIntegers(value.get("roots")),
                stockOnly,stockTargets,configurationOnly);
        for (int i = 0; i < order.size(); i++) {
            if (order.get(i) != tree.steps.get(i).node.id) { throw new IllegalArgumentException("完整树步骤顺序不符"); }
        }
        ExecutionPlan result;
        if (ordered) { result=tree.selectOrderedConfiguredNodes(dataIntegers(value.get("orderedConfiguredNodeIds"))); }
        else if (!value.containsKey("configuredNodeIds")) { result=tree; }
        else {
            List<Integer> selected = dataIntegers(value.get("configuredNodeIds"));
            result = tree.selectConfiguredNodes(selected);
            if (!selected.equals(result.configuredNodeIds)) { throw new IllegalArgumentException("冻结执行范围顺序不符"); }
        }
        if(value.containsKey("unavailableRecipes")){
            Map<Integer,String> reasons=new LinkedHashMap<>();
            for(Map.Entry<String,Object> entry:dataMap(value.get("unavailableRecipes")).entrySet()){
                if(!(entry.getValue() instanceof String)){throw new IllegalArgumentException("未解析配方缺少原因");}
                reasons.put(dataIndex(entry.getKey()),(String)entry.getValue());
            }
            if(reasons.isEmpty()){throw new IllegalArgumentException("未解析配方列表为空");}
            result=result.withUnavailableRecipes(reasons);
        }
        return configurationOnly?result.asConfigurationOnly(configurationSnapshotKey):result;
    }

    private static List<Object> integerData(List<Integer> values) {
        List<Object> result = new ArrayList<Object>();
        for (Integer value : values) { result.add(value.longValue()); }
        return Collections.unmodifiableList(result);
    }

    private static List<?> dataList(Object value) {
        if (!(value instanceof List<?>) || ((List<?>) value).size() > 512) { throw new IllegalArgumentException("完整树列表无效或超限"); }
        return (List<?>) value;
    }

    private static Map<String, Object> dataMap(Object value) {
        if (!(value instanceof Map<?, ?>)) { throw new IllegalArgumentException("完整树对象无效"); }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
            if (!(entry.getKey() instanceof String)) { throw new IllegalArgumentException("完整树字段无效"); }
            result.put((String) entry.getKey(), entry.getValue());
        }
        return result;
    }

    private static long dataNumber(Object value) {
        if (!(value instanceof Long)) { throw new IllegalArgumentException("完整树数值必须为精确整数"); }
        return (Long) value;
    }

    private static List<Integer> dataIntegers(Object value) {
        List<Integer> result = new ArrayList<Integer>();
        for (Object raw : dataList(value)) {
            long id = dataNumber(raw);
            if (id < 0 || id >= 512) { throw new IllegalArgumentException("完整树节点编号无效"); }
            result.add((int) id);
        }
        return result;
    }

    private static Map<String,Map<String,Long>> dataAmounts(Map<String,Object> node,Set<String> fields,String field){
        if(!node.containsKey(field)){return Collections.emptyMap();}
        fields.add(field);
        Map<String,Map<String,Long>> amounts=new LinkedHashMap<>();
        dataMap(node.get(field)).forEach((bound,variants)->amounts.put(bound,dataQuantities(variants)));
        if(amounts.isEmpty()){throw new IllegalArgumentException("空替代用量字段无效");}
        return amounts;
    }

    private static Map<String, Long> dataQuantities(Object value) {
        Map<String, Object> source = dataMap(value);
        Map<String, Long> result = new LinkedHashMap<String, Long>();
        for (Map.Entry<String, Object> entry : source.entrySet()) { result.put(entry.getKey(), dataNumber(entry.getValue())); }
        return result;
    }

    private static Map<String,List<String>> dataVerifiedItemAlternatives(Object value) {
        if (!(value instanceof Map<?,?>) || ((Map<?,?>)value).isEmpty() || ((Map<?,?>)value).size()>512) {
            throw new IllegalArgumentException("已核实替代物品字段无效或超限");
        }
        Map<String,List<String>> result=new LinkedHashMap<>();
        int remaining=MAX_VERIFIED_ITEM_ALTERNATIVES;
        for (Map.Entry<String,Object> entry : dataMap(value).entrySet()) {
            Object raw=entry.getValue();
            if (!(raw instanceof List<?>) || ((List<?>)raw).size()>remaining) {
                throw new IllegalArgumentException("已核实替代物品列表无效或超限");
            }
            List<?> values=(List<?>)raw;
            remaining-=values.size();
            List<String> candidates=new ArrayList<>(values.size());
            for (Object candidate : values) {
                if (!(candidate instanceof String)) { throw new IllegalArgumentException("替代物品身份无效"); }
                candidates.add((String)candidate);
            }
            result.put(entry.getKey(),candidates);
        }
        return result;
    }

    public static ExecutionPlan compile(String snapshotId, List<Node> nodes, List<Integer> roots) {
        return compile(snapshotId,nodes,roots,Collections.emptyMap());
    }

    public Map<String,String> stockOnlyData() {
        return indexedData(stockOnlyNodes);
    }

    private static <T> Map<String,T> indexedData(Map<Integer,T> source) {
        Map<String,T> values=new LinkedHashMap<>();
        for(Map.Entry<Integer,T> entry:source.entrySet()){
            values.put(entry.getKey().toString(),entry.getValue());
        }
        return Collections.unmodifiableMap(values);
    }

    private static int dataIndex(String value){
        if(!value.matches("0|[1-9][0-9]{0,2}")){throw new IllegalArgumentException("仅现货节点编号无效");}
        return Integer.parseInt(value);
    }

    public static ExecutionPlan compile(String snapshotId, List<Node> nodes, List<Integer> roots,Map<Integer,String> stockOnlyNodes) {
        return compile(snapshotId,nodes,roots,stockOnlyNodes,Collections.emptyMap());
    }

    public static ExecutionPlan compile(String snapshotId, List<Node> nodes, List<Integer> roots,Map<Integer,String> stockOnlyNodes,
            Map<Integer,Long> stockOnlyTargets) {
        return compileInternal(snapshotId,nodes,roots,stockOnlyNodes,stockOnlyTargets,false);
    }

    /** 流体现货只允许存在于不可派发的配置树投影中。 */
    public static ExecutionPlan compileConfigurationProjection(String snapshotId,List<Node> nodes,List<Integer> roots,
            Map<Integer,String> stockOnlyNodes,Map<Integer,Long> stockOnlyTargets,String snapshotKey) {
        return compileInternal(snapshotId,nodes,roots,stockOnlyNodes,stockOnlyTargets,true).asConfigurationOnly(snapshotKey);
    }

    private static ExecutionPlan compileInternal(String snapshotId,List<Node> nodes,List<Integer> roots,
            Map<Integer,String> stockOnlyNodes,Map<Integer,Long> stockOnlyTargets,boolean allowFluidStockOnly) {
        text(snapshotId);
        if (nodes == null || stockOnlyTargets==null || (nodes.isEmpty()&&stockOnlyTargets.isEmpty()) || nodes.size() > 512 || roots == null
                || roots.isEmpty() || roots.size() > 512) {
            throw new IllegalArgumentException("计划规模超出边界");
        }
        Map<Integer, Node> byId = new LinkedHashMap<Integer, Node>();
        int links = 0;
        long textBudget = snapshotId.length();
        for (Node node : nodes) {
            if (node == null || byId.put(node.id, node) != null) {
                throw new IllegalArgumentException("重复或空节点");
            }
            links += node.dependencies.size();
            textBudget += node.recipeKey.length() + node.output.length();
            for (String key : node.inputsPerRun.keySet()) { textBudget += key.length(); }
            for (Map.Entry<String,List<String>> entry : node.verifiedItemAlternatives.entrySet()) {
                textBudget+=entry.getKey().length();
                for (String candidate : entry.getValue()) { textBudget+=candidate.length(); }
            }
            for(String candidate:node.verifiedOutputAlternatives){textBudget+=candidate.length();}
            for(Map.Entry<String,List<String>> entry:node.verifiedFluidAlternatives.entrySet()){
                textBudget+=entry.getKey().length();
                for(String candidate:entry.getValue()){textBudget+=candidate.length();}
            }
            for(Map.Entry<String,List<String>> entry:node.verifiedCatalystAlternatives.entrySet()){
                textBudget+=entry.getKey().length();
                for(String candidate:entry.getValue()){textBudget+=candidate.length();}
            }
            for (String key : node.returnsPerRun.keySet()) { textBudget += key.length(); }
            for (String key : node.fluidInputsMbPerRun.keySet()) { textBudget += key.length(); }
            if (links > 8192 || textBudget > 4L * 1024 * 1024) {
                throw new IllegalArgumentException("计划链接或文本超出边界");
            }
        }
        Set<Integer> uniqueRoots = new HashSet<Integer>();
        Map<Integer, Integer> state = new HashMap<Integer, Integer>();
        List<Step> ordered = new ArrayList<Step>();
        for (Integer root : roots) {
            if (root == null || !uniqueRoots.add(root)) { throw new IllegalArgumentException("无效根节点"); }
            if(stockOnlyTargets.containsKey(root)){continue;}
            visit(root, byId, state, ordered);
        }
        if (ordered.size() != nodes.size()) { throw new IllegalArgumentException("存在不属于目标的孤立节点"); }
        if(stockOnlyNodes==null||stockOnlyNodes.size()+nodes.size()>512){throw new IllegalArgumentException("仅现货节点超限");}
        Set<String> consumedResources=new HashSet<>();
        for(Node node:nodes){
            consumedResources.addAll(node.inputsPerRun.keySet());
            if(allowFluidStockOnly){consumedResources.addAll(node.fluidInputsMbPerRun.keySet());}
        }
        Map<Integer,String> stockOnly=new LinkedHashMap<>();
        for(Map.Entry<Integer,String> entry:stockOnlyNodes.entrySet()){
            Integer id=entry.getKey();String identity=entry.getValue();
            text(identity);
            textBudget+=identity.length();
            if(id==null||id<0||id>=512||byId.containsKey(id)||textBudget>4L*1024*1024
                    ||(!consumedResources.contains(identity)&&!stockOnlyTargets.containsKey(id))){
                throw new IllegalArgumentException("仅现货节点的编号或消费物品不符");
            }
            stockOnly.put(id,identity);
        }
        Map<Integer,Long> stockTargets=new LinkedHashMap<>();
        for(Map.Entry<Integer,Long> entry:stockOnlyTargets.entrySet()){
            if(!uniqueRoots.contains(entry.getKey())||!stockOnly.containsKey(entry.getKey())||entry.getValue()==null||entry.getValue()<1){
                throw new IllegalArgumentException("仅现货目标的编号或数量无效");
            }
            stockTargets.put(entry.getKey(),entry.getValue());
        }
        return new ExecutionPlan(snapshotId, roots, ordered,Collections.unmodifiableMap(stockOnly),Collections.unmodifiableMap(stockTargets));
    }

    private static void visit(int id, Map<Integer, Node> nodes, Map<Integer, Integer> state, List<Step> ordered) {
        Integer previous = state.get(id);
        if (previous != null) {
            if (previous == 1) { throw new IllegalArgumentException("依赖包含循环"); }
            return;
        }
        Node node = nodes.get(id);
        if (node == null) { throw new IllegalArgumentException("依赖节点不存在"); }
        state.put(id, 1);
        for (int dependency : node.dependencies) { visit(dependency, nodes, state, ordered); }
        ordered.add(new Step(node));
        state.put(id, 2);
    }

    private static Map<String, Long> quantities(Map<String, Long> source, long scale) {
        if (source == null || source.size() > 512) { throw new IllegalArgumentException("配方物品项超限"); }
        Map<String, Long> copy = new LinkedHashMap<String, Long>();
        for (Map.Entry<String, Long> entry : source.entrySet()) {
            text(entry.getKey());
            if (entry.getValue() == null || entry.getValue() <= 0) { throw new IllegalArgumentException("配方数量无效"); }
            if (scale > 0) { copy.put(entry.getKey(), multiply(entry.getValue(), scale)); }
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Map<String,List<String>> freezeVerifiedItemAlternatives(Map<String,List<String>> alternatives,Map<String,Long> inputs) {
        if (alternatives==null || alternatives.size()>inputs.size()) { throw new IllegalArgumentException("替代物品投入超限"); }
        if (alternatives.isEmpty()) { return Collections.emptyMap(); }
        Map<String,List<String>> copy=new LinkedHashMap<>();
        int remaining=MAX_VERIFIED_ITEM_ALTERNATIVES;
        for (Map.Entry<String,List<String>> entry : alternatives.entrySet()) {
            String input=entry.getKey();
            List<String> source=entry.getValue();
            if (!inputs.containsKey(input) || source==null || source.size()>remaining) {
                throw new IllegalArgumentException("替代物品未绑定有效投入或候选超限");
            }
            List<String> candidates=new ArrayList<>(source);
            if(candidates.size()<2||candidates.size()>remaining){throw new IllegalArgumentException("替代物品候选数量无效");}
            remaining-=candidates.size();
            Set<String> unique=new HashSet<>();
            for (String candidate : candidates) {
                text(candidate);
                if (!unique.add(candidate)) { throw new IllegalArgumentException("替代物品身份重复"); }
            }
            if (!unique.contains(input)) { throw new IllegalArgumentException("替代物品候选缺少绑定投入"); }
            copy.put(input,Collections.unmodifiableList(candidates));
        }
        return Collections.unmodifiableMap(copy);
    }

    private static List<String> freezeVerifiedOutputAlternatives(List<String> alternatives,String output,OutputKind kind) {
        if(alternatives==null||alternatives.isEmpty()||alternatives.size()>MAX_VERIFIED_ITEM_ALTERNATIVES
                ||kind!=OutputKind.ITEM_COUNT){
            if(alternatives!=null&&alternatives.size()==1&&output.equals(alternatives.get(0))&&kind==OutputKind.FLUID_MB){
                return Collections.singletonList(output);
            }
            throw new IllegalArgumentException("产物候选必须是有界的物品身份集合");
        }
        if(!output.equals(alternatives.get(0))){throw new IllegalArgumentException("产物候选首项必须是树选身份");}
        List<String> copy=new ArrayList<>(alternatives);
        Set<String> unique=new HashSet<>();
        for(String candidate:copy){text(candidate);if(!unique.add(candidate)){throw new IllegalArgumentException("产物候选身份重复");}}
        return Collections.unmodifiableList(copy);
    }

    private static List<String> dataStrings(Object value){
        if(!(value instanceof List<?>)){throw new IllegalArgumentException("产物候选字段无效");}
        List<?> source=(List<?>)value;
        if(source.isEmpty()||source.size()>MAX_VERIFIED_ITEM_ALTERNATIVES){throw new IllegalArgumentException("产物候选规模无效");}
        List<String> result=new ArrayList<>();
        for(Object candidate:source){if(!(candidate instanceof String)){throw new IllegalArgumentException("产物候选身份无效");}result.add((String)candidate);}
        return result;
    }

    private static long multiply(long amount, long scale) {
        try { return Math.multiplyExact(amount, scale); }
        catch (ArithmeticException error) { throw new IllegalArgumentException("计划数量溢出", error); }
    }

    private static void text(String value) {
        if (value == null || value.isEmpty() || value.length() > 65536) { throw new IllegalArgumentException("计划标识无效"); }
    }
}
