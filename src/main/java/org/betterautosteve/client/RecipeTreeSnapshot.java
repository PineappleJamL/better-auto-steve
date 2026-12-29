package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只读 NEI 树结构，不含任何物流授权或执行计划。 */
public final class RecipeTreeSnapshot {
    public static final class Node {
        public final int id;
        public final int parentId;
        public final List<Integer> children;
        public final long requestedAmount;
        public final boolean fluidDisplay;
        public final long inputFluidAmountMb;
        public final long preferredFluidAmountMb;
        private final long savedInputMb,savedPreferredMb;
        private final Map<String,Long> savedOutputFluids;
        public final String recipeKey;
        public final String inputIdentity;
        public final String preferredIdentity;
        public final Map<String,Long> catalysts;
        public final boolean multipleOutputs;
        public final boolean outputMetadataKnown;
        public final int circuitDefault;
        public final Map<String,Long> outputItemsPerRun;
        public final Map<String,Long> outputFluidsMbPerRun;

        Node(int id, int parentId, List<Integer> children, long requestedAmount, boolean fluidDisplay, String recipeKey,
                String inputIdentity, String preferredIdentity) {
            this(id,parentId,children,requestedAmount,fluidDisplay,fluidDisplay?requestedAmount:0L,
                    fluidDisplay?requestedAmount:0L,recipeKey,inputIdentity,preferredIdentity,Collections.<String,Long>emptyMap(),false);
        }

        Node(int id, int parentId, List<Integer> children, long requestedAmount, boolean fluidDisplay, long fluidAmountMb,
                String recipeKey, String inputIdentity, String preferredIdentity) {
            this(id,parentId,children,requestedAmount,fluidDisplay,fluidAmountMb,fluidAmountMb,recipeKey,inputIdentity,preferredIdentity,
                    Collections.<String,Long>emptyMap(),false);
        }

        Node(int id, int parentId, List<Integer> children, long requestedAmount, boolean fluidDisplay,
                long inputFluidAmountMb,long preferredFluidAmountMb,String recipeKey,String inputIdentity,String preferredIdentity) {
            this(id,parentId,children,requestedAmount,fluidDisplay,inputFluidAmountMb,preferredFluidAmountMb,recipeKey,inputIdentity,
                    preferredIdentity,Collections.<String,Long>emptyMap(),false,false);
        }

        Node(int id, int parentId, List<Integer> children, long requestedAmount, boolean fluidDisplay,
                long inputFluidAmountMb,long preferredFluidAmountMb,String recipeKey,String inputIdentity,String preferredIdentity,
                Map<String,Long> catalysts,boolean multipleOutputs) {
            this(id,parentId,children,requestedAmount,fluidDisplay,inputFluidAmountMb,preferredFluidAmountMb,recipeKey,inputIdentity,
                    preferredIdentity,catalysts,multipleOutputs,false,-1);
        }

        Node(int id, int parentId, List<Integer> children, long requestedAmount, boolean fluidDisplay,
                long inputFluidAmountMb,long preferredFluidAmountMb,String recipeKey,String inputIdentity,String preferredIdentity,
                Map<String,Long> catalysts,boolean multipleOutputs,boolean outputMetadataKnown) {
            this(id,parentId,children,requestedAmount,fluidDisplay,inputFluidAmountMb,preferredFluidAmountMb,recipeKey,inputIdentity,
                    preferredIdentity,catalysts,multipleOutputs,outputMetadataKnown,-1,Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap());
        }

        Node(int id, int parentId, List<Integer> children, long requestedAmount, boolean fluidDisplay,
                long inputFluidAmountMb,long preferredFluidAmountMb,String recipeKey,String inputIdentity,String preferredIdentity,
                Map<String,Long> catalysts,boolean multipleOutputs,boolean outputMetadataKnown,int circuitDefault) {
            this(id,parentId,children,requestedAmount,fluidDisplay,inputFluidAmountMb,preferredFluidAmountMb,recipeKey,inputIdentity,
                    preferredIdentity,catalysts,multipleOutputs,outputMetadataKnown,circuitDefault,
                    Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap());
        }

        Node(int id, int parentId, List<Integer> children, long requestedAmount, boolean fluidDisplay,
                long inputFluidAmountMb,long preferredFluidAmountMb,String recipeKey,String inputIdentity,String preferredIdentity,
                Map<String,Long> catalysts,boolean multipleOutputs,boolean outputMetadataKnown,int circuitDefault,
                Map<String,Long> outputItemsPerRun,Map<String,Long> outputFluidsMbPerRun) {
            this(id,parentId,children,requestedAmount,fluidDisplay,inputFluidAmountMb,preferredFluidAmountMb,recipeKey,
                    inputIdentity,preferredIdentity,catalysts,multipleOutputs,outputMetadataKnown,circuitDefault,
                    outputItemsPerRun,outputFluidsMbPerRun,inputFluidAmountMb,preferredFluidAmountMb,outputFluidsMbPerRun);
        }

        Node(int id,int parentId,List<Integer> children,long requestedAmount,boolean fluidDisplay,
                long inputFluidAmountMb,long preferredFluidAmountMb,String recipeKey,String inputIdentity,String preferredIdentity,
                Map<String,Long> catalysts,boolean multipleOutputs,boolean outputMetadataKnown,int circuitDefault,
                Map<String,Long> outputItemsPerRun,Map<String,Long> outputFluidsMbPerRun,long savedInputMb,long savedPreferredMb,
                Map<String,Long> savedOutputFluids) {
            this.id = id;
            this.parentId = parentId;
            this.children = Collections.unmodifiableList(new ArrayList<Integer>(children));
            this.requestedAmount = requestedAmount;
            this.fluidDisplay = fluidDisplay;
            this.inputFluidAmountMb = fluidDisplay ? inputFluidAmountMb : 0L;
            this.preferredFluidAmountMb = fluidDisplay ? preferredFluidAmountMb : 0L;
            this.savedInputMb=fluidDisplay?savedInputMb:0L;
            this.savedPreferredMb=fluidDisplay?savedPreferredMb:0L;
            this.recipeKey = recipeKey;
            this.inputIdentity = inputIdentity;
            this.preferredIdentity = preferredIdentity;
            this.catalysts=Collections.unmodifiableMap(new LinkedHashMap<String,Long>(catalysts));
            this.multipleOutputs=multipleOutputs;
            this.outputMetadataKnown=outputMetadataKnown;
            this.circuitDefault=circuitDefault;
            this.outputItemsPerRun=Collections.unmodifiableMap(new LinkedHashMap<String,Long>(outputItemsPerRun));
            this.outputFluidsMbPerRun=Collections.unmodifiableMap(new LinkedHashMap<String,Long>(outputFluidsMbPerRun));
            this.savedOutputFluids=outputFluidsMbPerRun.equals(savedOutputFluids)?this.outputFluidsMbPerRun:
                    Collections.unmodifiableMap(new LinkedHashMap<>(savedOutputFluids));
        }
    }

    public final String snapshotId;
    public final List<Integer> roots;
    public final List<Node> nodes;
    private final Map<Integer,Long> displayedChanceRuns;
    private final Map<Integer,Long> zeroInputPerRun;
    private final Map<Integer,WorkbenchSelection> verifiedWorkbenches;
    private final Map<Integer,Integer> candidateAliases;
    private final Set<Integer> currentMachineEdges;

    RecipeTreeSnapshot(String snapshotId, List<Integer> roots, List<Node> nodes) {
        this(snapshotId,roots,nodes,Collections.emptyMap());
    }

    RecipeTreeSnapshot(String snapshotId,List<Integer> roots,List<Node> nodes,Map<Integer,Long> displayedChanceRuns){
        this(snapshotId,roots,nodes,displayedChanceRuns,Collections.emptyMap());
    }

    RecipeTreeSnapshot(String snapshotId,List<Integer> roots,List<Node> nodes,Map<Integer,Long> displayedChanceRuns,
            Map<Integer,Long> zeroInputPerRun){
        this(snapshotId,roots,nodes,displayedChanceRuns,zeroInputPerRun,Collections.emptyMap(),Collections.emptySet());
    }

    RecipeTreeSnapshot(String snapshotId,List<Integer> roots,List<Node> nodes,Map<Integer,Long> displayedChanceRuns,
            Map<Integer,Long> zeroInputPerRun,Map<Integer,Integer> aliases,Set<Integer> currentEdges){
        currentMachineEdges=Collections.unmodifiableSet(new HashSet<>(currentEdges));
        candidateAliases=Collections.unmodifiableMap(new LinkedHashMap<>(aliases));
        if (snapshotId == null || snapshotId.isEmpty() || roots == null || roots.isEmpty()
                || nodes == null || nodes.isEmpty() || roots.size() > 512 || nodes.size() > 512) {
            throw new IllegalArgumentException("树快照范围无效");
        }
        this.snapshotId = snapshotId;
        this.roots = Collections.unmodifiableList(new ArrayList<Integer>(roots));
        this.nodes = Collections.unmodifiableList(new ArrayList<Node>(nodes));
        this.displayedChanceRuns=Collections.unmodifiableMap(new LinkedHashMap<>(displayedChanceRuns));
        this.zeroInputPerRun=Collections.unmodifiableMap(new LinkedHashMap<>(zeroInputPerRun));
        this.verifiedWorkbenches=Collections.emptyMap();
    }

    /** 本次核对临时使用，保留原快照、指纹和展示量，不持久化九格或跨入口复用。 */
    private RecipeTreeSnapshot(RecipeTreeSnapshot source,List<WorkbenchSelection> verified) {
        currentMachineEdges=source.currentMachineEdges;
        candidateAliases=source.candidateAliases;
        snapshotId=source.snapshotId;roots=source.roots;nodes=source.nodes;
        displayedChanceRuns=source.displayedChanceRuns;zeroInputPerRun=source.zeroInputPerRun;
        Map<Integer,WorkbenchSelection> byNode=new HashMap<>();
        for(WorkbenchSelection choice:verified){byNode.put(choice.nodeId,choice);}
        verifiedWorkbenches=Collections.unmodifiableMap(byNode);
    }

    RecipeTreeSnapshot withVerifiedWorkbenches(List<WorkbenchSelection> verified) {
        return verified.isEmpty()&&verifiedWorkbenches.isEmpty()?this:new RecipeTreeSnapshot(this,verified);
    }

    /** 只核对预览可见的节点身份与拓扑，任务入口仍须重新严格捕获原树。 */
    boolean matches(ExecutionPlan plan) {
        return plan!=null&&!plan.configurationOnly&&matchesPlan(plan,true);
    }

    boolean matchesConfigurationPlan(ExecutionPlan plan) {
        return plan!=null&&plan.configurationOnly&&matchesConfigurationTree(plan);
    }

    boolean matchesConfigurationTree(ExecutionPlan plan) {
        return configurationTreeMismatch(plan).isEmpty();
    }

    boolean matchesConfigurationTree(ExecutionPlan plan,List<WorkbenchSelection> verified) {
        return withVerifiedWorkbenches(verified).matchesConfigurationTree(plan);
    }

    String configurationTreeMismatch(ExecutionPlan plan) {
        if(plan==null){return "missing-plan";}
        if(plan.configurationOnly){
            RecipeTreeSnapshot source=matchingSnapshot(plan);
            if(source==null&&!zeroInputPerRun.isEmpty()){
                // 旧版本未记录零需求投入。仅按原格式复核已保存的只读投影，不改变当前树的执行量或权限。
                source=new RecipeTreeSnapshot(snapshotId,roots,nodes,displayedChanceRuns).matchingSnapshot(plan);
            }
            if(source==null){return "configuration-snapshot-key";}
            // 配置计划可能来自旧版本保存文件。重新生成投影并逐项核对投入向量，
            // 防止旧的空流体字段继续绕过当前树候选。
            try{return source.configurationProjection().sameTreeAndScope(plan)?"":"configuration-projection";}
            catch(RuntimeException rejected){return "configuration-projection-invalid";}
        }
        return planMismatch(plan,true);
    }

    private RecipeTreeSnapshot matchingSnapshot(ExecutionPlan plan){
        RecipeTreeSnapshot match=matchOutputMetadata(plan);
        if(match!=null){return match;}
        // 原显示量只用来复原旧格式指纹和完整只读投影，不能替代当前计划的单份量。
        List<Node> original=null;
        for(int i=0;i<nodes.size();i++){
            Node n=nodes.get(i);
            if(n.inputFluidAmountMb==n.savedInputMb&&n.preferredFluidAmountMb==n.savedPreferredMb
                    &&n.outputFluidsMbPerRun.equals(n.savedOutputFluids)){continue;}
            if(original==null){original=new ArrayList<>(nodes);}
            original.set(i,new Node(n.id,n.parentId,n.children,n.requestedAmount,n.fluidDisplay,n.savedInputMb,n.savedPreferredMb,
                    n.recipeKey,n.inputIdentity,n.preferredIdentity,n.catalysts,n.multipleOutputs,n.outputMetadataKnown,
                    n.circuitDefault,n.outputItemsPerRun,n.savedOutputFluids));
        }
        return original==null?null:withOutputMetadata(original).matchOutputMetadata(plan);
    }

    private RecipeTreeSnapshot matchOutputMetadata(ExecutionPlan plan){
        if(fingerprint().equals(plan.configurationSnapshotKey)){return this;}
        RecipeTreeSnapshot restored=withSavedUnknownOutputs(plan);
        return restored!=null&&restored.fingerprint().equals(plan.configurationSnapshotKey)?restored:null;
    }

    /** 旧投影缺产率时，只还原当时的未知标记，再逐字核对原指纹和完整投影。 */
    private RecipeTreeSnapshot withSavedUnknownOutputs(ExecutionPlan plan){
        Set<Integer> unknown=new HashSet<>();
        for(ExecutionPlan.Step step:plan.treeSteps){
            ExecutionPlan.Node saved=step.node;
            if(saved.outputPerRun==1&&saved.outputItemsPerRun.isEmpty()&&saved.outputFluidsMbPerRun.isEmpty()){
                unknown.add(saved.id);
            }
        }
        List<Node> restored=null;
        for(int i=0;i<nodes.size();i++){
            Node n=nodes.get(i);
            if(!unknown.contains(n.id)||!n.outputMetadataKnown||n.preferredIdentity==null
                    ||!(n.fluidDisplay?n.outputFluidsMbPerRun:n.outputItemsPerRun).containsKey(n.preferredIdentity)){continue;}
            if(restored==null){restored=new ArrayList<>(nodes);}
            restored.set(i,new Node(n.id,n.parentId,n.children,n.requestedAmount,n.fluidDisplay,n.inputFluidAmountMb,
                    n.preferredFluidAmountMb,n.recipeKey,n.inputIdentity,n.preferredIdentity,n.catalysts,n.multipleOutputs,
                    false,n.circuitDefault));
        }
        return restored==null?null:withOutputMetadata(restored);
    }

    RecipeTreeSnapshot withOutputMetadata(List<Node> updated){
        return new RecipeTreeSnapshot(snapshotId,roots,updated,displayedChanceRuns,zeroInputPerRun);
    }

    boolean sameTree(RecipeTreeSnapshot other) {
        if(other==null||!currentMachineEdges.equals(other.currentMachineEdges)||!candidateAliases.equals(other.candidateAliases)||!roots.equals(other.roots)||nodes.size()!=other.nodes.size()
                ||!displayedChanceRuns.equals(other.displayedChanceRuns)||!zeroInputPerRun.equals(other.zeroInputPerRun)){return false;}
        for(int i=0;i<nodes.size();i++){
            Node first=nodes.get(i),second=other.nodes.get(i);
            if(first.id!=second.id||first.parentId!=second.parentId||!first.children.equals(second.children)
                    ||first.requestedAmount!=second.requestedAmount||first.fluidDisplay!=second.fluidDisplay
                    ||first.inputFluidAmountMb!=second.inputFluidAmountMb
                    ||first.preferredFluidAmountMb!=second.preferredFluidAmountMb
                    ||first.multipleOutputs!=second.multipleOutputs||first.outputMetadataKnown!=second.outputMetadataKnown
                    ||first.circuitDefault!=second.circuitDefault
                    ||!first.outputItemsPerRun.equals(second.outputItemsPerRun)
                    ||!first.outputFluidsMbPerRun.equals(second.outputFluidsMbPerRun)
                    ||!first.catalysts.equals(second.catalysts)
                    ||!java.util.Objects.equals(first.recipeKey,second.recipeKey)
                    ||!java.util.Objects.equals(first.inputIdentity,second.inputIdentity)
                    ||!java.util.Objects.equals(first.preferredIdentity,second.preferredIdentity)){return false;}
        }
        return true;
    }

    public ExecutionPlan configurationProjection() {
        Map<Integer,Node> byId=new HashMap<Integer,Node>();
        for(Node node:nodes){byId.put(node.id,node);}
        Set<Integer> recipeIds=new HashSet<Integer>();
        for(Node node:nodes){if(node.recipeKey!=null&&node.preferredIdentity!=null){recipeIds.add(node.id);}}
        List<ExecutionPlan.Node> recipes=new ArrayList<ExecutionPlan.Node>();
        Map<Integer,String> stockOnly=new LinkedHashMap<Integer,String>();
        Map<Integer,Long> stockTargets=new LinkedHashMap<Integer,Long>();
        for(Node root:nodes){
            if(root.parentId<0&&root.recipeKey==null){
                String identity=root.inputIdentity==null?root.preferredIdentity:root.inputIdentity;
                long target=root.requestedAmount;
                if(identity!=null&&target>0){
                    stockOnly.put(root.id,identity);stockTargets.put(root.id,target);
                }
            }
        }
        for(Node node:nodes){
            if(!recipeIds.contains(node.id)){continue;}
            Map<String,Long> itemInputs=new LinkedHashMap<String,Long>();
            Map<String,Long> fluidInputs=new LinkedHashMap<String,Long>();
            List<Integer> dependencies=new ArrayList<Integer>();
            for(Integer childId:node.children){
                Node child=byId.get(childId);
                if(recipeIds.contains(child.id)){dependencies.add(child.id);}
                String identity=child.inputIdentity==null?child.preferredIdentity:child.inputIdentity;
                if(identity==null){continue;}
                Map<String,Long> target=child.fluidDisplay?fluidInputs:itemInputs;
                long amount=child.requestedAmount;
                if(amount==0&&zeroInputPerRun.containsKey(child.id)){
                    amount=zeroInputPerRun.get(child.id);
                }else if(child.recipeKey!=null&&child.fluidDisplay){
                    amount=child.inputFluidAmountMb>0?child.inputFluidAmountMb:child.preferredFluidAmountMb;
                }
                if(amount<=0){continue;}
                target.put(identity,Math.addExact(target.getOrDefault(identity,0L),amount));
                // 上游配方和零需求投入都是可选端口，不产生额外现货要求。
                if(child.recipeKey==null&&child.requestedAmount>0){stockOnly.put(child.id,identity);}
            }
            Map<String,Long> catalysts=Collections.disjoint(node.catalysts.keySet(),itemInputs.keySet())
                    ?node.catalysts:Collections.<String,Long>emptyMap();
            ExecutionPlan.OutputKind outputKind=node.fluidDisplay?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT;
            long outputPerRun=node.fluidDisplay
                    ?node.outputFluidsMbPerRun.getOrDefault(node.preferredIdentity,1L)
                    :node.outputItemsPerRun.getOrDefault(node.preferredIdentity,1L);
            recipes.add(new ExecutionPlan.Node(node.id,node.recipeKey,node.preferredIdentity,node.requestedAmount,outputPerRun,
                    itemInputs,Collections.<String,Long>emptyMap(),fluidInputs,dependencies,true,
                    outputKind,
                    node.multipleOutputs,catalysts,outputPerRun, false,
                    Collections.<String,List<String>>emptyMap(),Collections.<String,Map<String,Long>>emptyMap(),
                    Collections.singletonList(node.preferredIdentity),Collections.<String,List<String>>emptyMap(),
                    Collections.<String,List<String>>emptyMap(),Collections.<String,Map<String,Long>>emptyMap(),
                    node.outputItemsPerRun,node.outputFluidsMbPerRun));
        }
        Set<Integer> dependedOn=new HashSet<Integer>();
        for(ExecutionPlan.Node recipe:recipes){dependedOn.addAll(recipe.dependencies);}
        List<Integer> projectedRoots=new ArrayList<Integer>();
        for(ExecutionPlan.Node recipe:recipes){if(!dependedOn.contains(recipe.id)){projectedRoots.add(recipe.id);}}
        for(Integer root:roots){if(stockTargets.containsKey(root)){projectedRoots.add(root);}}
        if(recipes.isEmpty()){
            throw new IllegalArgumentException("树中没有可配置的配方节点");
        }
        return ExecutionPlan.compileConfigurationProjection(snapshotId,recipes,projectedRoots,stockOnly,stockTargets,fingerprint());
    }

    private String fingerprint() {
        StringBuilder value=new StringBuilder();
        value.append(roots.size()).append(';');for(Integer root:roots){value.append(root).append(';');}
        for(Node node:nodes){
            value.append(node.id).append(';').append(node.parentId).append(';').append(node.requestedAmount).append(';')
                    .append(node.fluidDisplay?'1':'0').append(';').append(node.inputFluidAmountMb).append(';')
                    .append(node.preferredFluidAmountMb).append(';').append(node.multipleOutputs?'1':'0').append(';')
                    .append(node.outputMetadataKnown?'1':'0').append(';')
                    .append(node.circuitDefault).append(';')
                    .append(node.children.size()).append(';');
            for(Integer child:node.children){value.append(child).append(';');}
            node.outputItemsPerRun.forEach((identity,count)->{appendIdentity(value,identity);value.append(count).append(';');});
            node.outputFluidsMbPerRun.forEach((identity,count)->{appendIdentity(value,identity);value.append(count).append(';');});
            node.catalysts.forEach((identity,count)->{appendIdentity(value,identity);value.append(count).append(';');});
            appendIdentity(value,node.recipeKey);appendIdentity(value,node.inputIdentity);appendIdentity(value,node.preferredIdentity);
            if(zeroInputPerRun.containsKey(node.id)){value.append('z').append(zeroInputPerRun.get(node.id)).append(';');}
        }
        try{
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(value.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder(64);for(byte current:digest){hex.append(Character.forDigit((current>>>4)&15,16)).append(Character.forDigit(current&15,16));}
            return hex.toString();
        }catch(NoSuchAlgorithmException unavailable){throw new IllegalStateException("SHA-256不可用",unavailable);}
    }

    private static void appendIdentity(StringBuilder target,String identity){
        if(identity==null){target.append("-1:");return;}
        target.append(identity.length()).append(':').append(identity);
    }

    private boolean matchesPlan(ExecutionPlan plan,boolean requireCompleteProjection) {
        return planMismatch(plan,requireCompleteProjection).isEmpty();
    }

    private String planMismatch(ExecutionPlan plan,boolean requireCompleteProjection) {
        if (plan == null) { return "missing-plan"; }
        if (!plan.configurationOnly&&!roots.equals(plan.treeRoots)) { return "tree-roots"; }
        Map<Integer, Node> byId = new HashMap<Integer, Node>();
        for (Node node : nodes) { byId.put(node.id, node); }
        Set<Integer> stockBranches=new HashSet<>();
        if(requireCompleteProjection&&!plan.configurationOnly){
            java.util.ArrayDeque<Integer> omitted=new java.util.ArrayDeque<>();
            for(int id:plan.stockOnlyNodes.keySet()){
                Node node=byId.get(id);
                if(node!=null&&node.recipeKey!=null){
                    if(node.fluidDisplay||!displayedChanceRuns.containsKey(id)){return "stock-node-recipe-"+id;}
                    omitted.addAll(node.children);
                }
            }
            while(!omitted.isEmpty()){
                int id=omitted.removeFirst();
                if(stockBranches.add(id)){
                    Node node=byId.get(id);
                    if(node==null){return "stock-node-child-"+id;}
                    omitted.addAll(node.children);
                }
            }
        }
        Set<Integer> recipeIds = new HashSet<Integer>();
        for (ExecutionPlan.Step step : plan.treeSteps) { recipeIds.add(step.node.id); }
        if(plan.configurationOnly){
            Set<Integer> projectedRoots=new HashSet<Integer>();
            projectedRoots.addAll(recipeIds);
            for(ExecutionPlan.Step step:plan.treeSteps){projectedRoots.removeAll(step.node.dependencies);}
            projectedRoots.addAll(plan.stockOnlyTargets.keySet());
            if(!projectedRoots.equals(new HashSet<Integer>(plan.treeRoots))
                    ||plan.treeRoots.size()!=projectedRoots.size()){return "configuration-roots";}
        }
        if(requireCompleteProjection){
            Set<Integer> snapshotRecipes=new HashSet<Integer>();
            for(Node node:nodes){if(node.recipeKey!=null&&node.preferredIdentity!=null){snapshotRecipes.add(node.id);}}
            snapshotRecipes.removeAll(candidateAliases.keySet());
            if(!plan.configurationOnly){
                snapshotRecipes.removeAll(plan.stockOnlyNodes.keySet());snapshotRecipes.removeAll(stockBranches);
            }
            if(!plan.configurationOnly&&!snapshotRecipes.equals(recipeIds)){return "recipe-node-set";}
            if(!plan.configurationOnly){
                Set<Integer> plannedNodes=new HashSet<Integer>(recipeIds);
                plannedNodes.addAll(plan.stockOnlyNodes.keySet());
                String materialMismatch=materialLeafMismatch(plan,recipeIds,byId);
                if(materialMismatch!=null){return materialMismatch;}
                for(Node node:nodes){
                    if(candidateAliases.containsKey(node.id)){continue;}
                    if(stockBranches.contains(node.id)){
                        if(plannedNodes.contains(node.id)){return "stock-subtree-planned-"+node.id;}
                        continue;
                    }
                    if(plannedNodes.contains(node.id)){
                        if(plan.stockOnlyNodes.containsKey(node.id)
                                &&node.recipeKey==null&&!node.children.isEmpty()){return "stock-node-topology-"+node.id;}
                    }else if(!isMaterialLeaf(node,recipeIds,plan)
                            &&(node.recipeKey!=null||node.requestedAmount!=0||!node.children.isEmpty())){
                        return "unplanned-node-"+node.id;
                    }
                }
            }
        }
        for (ExecutionPlan.Step step : plan.treeSteps) {
            ExecutionPlan.Node expected = step.node;
            Node actual = byId.get(expected.id);
            if (actual == null) { return "step-missing-"+expected.id; }
            if(actual.requestedAmount != expected.target){return "step-target-"+expected.id;}
            if(!expected.recipeKey.equals(actual.recipeKey)){return "step-recipe-"+expected.id;}
            if(!expected.output.equals(actual.preferredIdentity)){return "step-output-"+expected.id;}
            if(!expected.catalysts.equals(actual.catalysts)){return "step-catalysts-"+expected.id;}
            if(actual.outputMetadataKnown&&expected.multipleOutputs!=actual.multipleOutputs){return "step-output-count-"+expected.id;}
            if(actual.fluidDisplay!=(expected.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){return "step-output-unit-"+expected.id;}
            if(actual.outputMetadataKnown&&!expected.verifiedChanceOutput&&!plan.unavailableRecipes.containsKey(expected.id)
                    &&(!actual.outputItemsPerRun.isEmpty()||!actual.outputFluidsMbPerRun.isEmpty())){
                Long yield=(actual.fluidDisplay?actual.outputFluidsMbPerRun:actual.outputItemsPerRun).get(expected.output);
                if(yield==null||yield!=expected.outputPerRun||!actual.outputItemsPerRun.equals(expected.outputItemsPerRun)
                        ||!actual.outputFluidsMbPerRun.equals(expected.outputFluidsMbPerRun)){return "step-output-vector-"+expected.id;}
            }
            List<Integer> recipeChildren = new ArrayList<Integer>();
            for (Integer child : actual.children) { if (recipeIds.contains(child)) { recipeChildren.add(child); } }
            if (!recipeChildren.equals(expected.dependencies)) { return "step-dependencies-"+expected.id; }
        }
        for (Map.Entry<Integer, String> stock : plan.stockOnlyNodes.entrySet()) {
            Node actual = byId.get(stock.getKey());
            Long target = plan.stockOnlyTargets.get(stock.getKey());
            if (actual == null) { return "stock-node-missing-"+stock.getKey(); }
            if(target != null && actual.requestedAmount != target.longValue()){return "stock-node-target-"+stock.getKey();}
            if(!stock.getValue().equals(actual.inputIdentity==null?actual.preferredIdentity:actual.inputIdentity)){
                return "stock-node-identity-"+stock.getKey();
            }
        }
        return "";
    }

    /** 与 NEI RecipeChainMath.addShift 一致。需求按产物累计，已安排的批次由同配方各产物共用。 */
    static final class InputRuns {
        private final Map<String,Map<String,Long>> demand=new HashMap<>();
        private final Map<String,Long> scheduled=new HashMap<>();
        long additional(String key,String output,long requested,long yield){
            return additionalWeighted(key,output,requested,yield,1);
        }
        long additionalWeighted(String key,String output,long requested,long yield,long units){
            long total=demand.computeIfAbsent(key,ignored->new HashMap<>()).merge(output,Math.multiplyExact(requested,units),Math::addExact);
            long required=total/yield+(total%yield==0?0:1);
            long prior=scheduled.getOrDefault(key,0L);
            scheduled.put(key,Math.max(prior,required));
            return Math.max(0L,required-prior);
        }
    }

    /** 严格路线把普通原料叶节点写入配方输入向量，不把它们重复登记为 stockOnly。 */
    private String materialLeafMismatch(ExecutionPlan plan,Set<Integer> recipeIds,Map<Integer,Node> byId){
        Map<Integer,ExecutionPlan.Step> steps=new HashMap<>();
        for(ExecutionPlan.Step step:plan.treeSteps){steps.put(step.node.id,step);}
        InputRuns runs=new InputRuns();
        // 树展示顺序决定余产抵扣。执行顺序已经按依赖重排，不能用于该计算。
        for(Node parent:nodes){
            ExecutionPlan.Step step=steps.get(candidateAliases.getOrDefault(parent.id,parent.id));
            if(step==null){continue;}
            // 概率配方的展示次数来自 NEI 期望值，调度则使用保底数，二者不能混算。
            long batches=displayedChanceRuns.containsKey(parent.id)?displayedChanceRuns.get(parent.id):
                    parent.parentId<0||step.node.verifiedChanceOutput?step.runs:
                    runs.additional(step.node.recipeKey,step.node.output,step.node.target,step.node.outputPerRun);
            // 余产抵扣后各投入请求都为零，仍须逐项核对单份量，避免复用换料前的配置。
            long comparisonRuns=batches==0?1:batches;
            Map<String,Long> expectedItems=scaled(step.node.inputsPerRun,comparisonRuns);
            Map<String,Long> expectedFluids=scaled(step.node.fluidInputsMbPerRun,comparisonRuns);
            Map<String,Long> actualItems=new LinkedHashMap<String,Long>();
            Map<String,Long> actualFluids=new LinkedHashMap<String,Long>();
            boolean hasPositiveMaterialLeaf=false;
            for(Integer childId:parent.children){
                Node child=byId.get(childId);
                if(child==null){return "step-child-missing-"+step.node.id;}
                if(candidateAliases.containsKey(childId)&&!candidateAliases.containsKey(parent.id)){
                    if(!currentMachineEdges.contains(childId)||!equalItemCandidate(step.node,child.preferredIdentity,child.inputIdentity)){
                        return "step-candidate-"+parent.id;
                    }
                    continue;
                }
                if(batches==0){
                    Long unit=zeroInputPerRun.get(childId);
                    if(child.requestedAmount!=0||child.inputIdentity==null||unit==null){return "step-zero-input-"+step.node.id;}
                    Map<String,Long> actual=child.fluidDisplay?actualFluids:actualItems;
                    actual.merge(steps.containsKey(candidateAliases.getOrDefault(childId,childId))?recipeInput(child,step.node):child.inputIdentity,unit,Math::addExact);
                    continue;
                }
                if(steps.containsKey(candidateAliases.getOrDefault(childId,childId))){
                    String identity=recipeInput(child,step.node);
                    long amount=child.requestedAmount;
                    if(identity==null||amount<0){return "step-input-identity-"+step.node.id;}
                    Map<String,Long> expected=child.fluidDisplay?expectedFluids:expectedItems;
                    Long remaining=expected.get(identity);
                    if(remaining==null||remaining.longValue()<amount){return "step-input-"+step.node.id;}
                    if(remaining.longValue()==amount){expected.remove(identity);}
                    else{expected.put(identity,remaining.longValue()-amount);}
                    continue;
                }
                if(plan.stockOnlyNodes.containsKey(childId)){
                    String identity=child.inputIdentity==null?child.preferredIdentity:child.inputIdentity;
                    if(identity==null){return "step-input-identity-"+step.node.id;}
                    expectedItems.remove(identity);
                    expectedFluids.remove(identity);
                    continue;
                }
                if(isMaterialLeaf(child,recipeIds,plan)){
                    String identity=child.inputIdentity==null?child.preferredIdentity:child.inputIdentity;
                    if(identity==null||child.requestedAmount<0){return "step-input-identity-"+step.node.id;}
                    if(child.requestedAmount==0){continue;}
                    hasPositiveMaterialLeaf=true;
                    Map<String,Long> actual=child.fluidDisplay?actualFluids:actualItems;
                    actual.put(identity,Math.addExact(actual.getOrDefault(identity,0L),child.requestedAmount));
                }
            }
            if((batches==0||hasPositiveMaterialLeaf)&&(!expectedItems.equals(actualItems)||!expectedFluids.equals(actualFluids))){
                return "step-input-"+step.node.id;
            }
        }
        return null;
    }

    /** 原书签代表和上游实际产物须同时属于本次选定的同一格。数量仍由完整投入向量核对。 */
    private String recipeInput(Node child,ExecutionPlan.Node parent){
        String original=child.inputIdentity,selected=child.preferredIdentity;
        if(original==null){return selected;}
        if(child.fluidDisplay||selected==null||selected.equals(original)){return original;}
        // 机器按上游实际产物记账。只有当前原生槽已证明书签首选及等量替代时，才对齐两种身份。
        if(currentMachineEdges.contains(child.id)&&equalItemCandidate(parent,selected,original)
                &&original.equals(parent.verifiedItemAlternatives.get(selected).get(0))){return selected;}
        WorkbenchSelection choice=verifiedWorkbenches.get(parent.id);
        if(choice!=null&&choice.recipeKey.equals(parent.recipeKey)&&choice.inputsPerRun.equals(parent.inputsPerRun)){
            for(int cell=0;cell<choice.grid.size();cell++){
                Set<String> candidates=choice.candidates.get(cell);
                if(selected.equals(choice.grid.get(cell))&&candidates.contains(original)&&candidates.contains(selected)){return selected;}
            }
        }
        return original;
    }

    static boolean equalItemCandidate(ExecutionPlan.Node parent,String selected,String original){
        List<String> alternatives=parent.verifiedItemAlternatives.get(selected);
        return alternatives!=null&&alternatives.contains(original)&&alternatives.contains(selected)
                &&parent.alternativeItemAmount(selected,original)==parent.inputsPerRun.get(selected);
    }

    private static Map<String,Long> scaled(Map<String,Long> source,long factor){
        Map<String,Long> result=new LinkedHashMap<String,Long>();
        for(Map.Entry<String,Long> entry:source.entrySet()){
            result.put(entry.getKey(),Math.multiplyExact(entry.getValue(),factor));
        }
        return result;
    }

    private static boolean isMaterialLeaf(Node node,Set<Integer> recipeIds,ExecutionPlan plan){
        return node.recipeKey==null&&node.children.isEmpty()&&node.parentId>=0
                &&(!recipeIds.contains(node.id)||plan.stockOnlyNodes.containsKey(node.id));
    }
}
