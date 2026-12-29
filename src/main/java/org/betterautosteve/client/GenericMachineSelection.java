package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;

/** 完整已选树的单节点物流配置资格；不代表机器运行或真实产物来源。 */
public final class GenericMachineSelection {
    public final ExecutionPlan plan;
    public final String snapshotId,recipeKey,output;
    public final int nodeId;
    public final ExecutionPlan.OutputKind outputKind;
    public final long target,outputPerRun,runs,surplus;
    public final Map<String,Long> inputsPerRun;
    public final Map<String,Long> fluidInputsMbPerRun;
    /** 需要独立流体角色/载体配置；旧物品配置入口不能据此授予执行权限。 */
    public final boolean requiresFluidConfiguration;
    public final List<Integer> dependencies;
    private GenericMachineSelection(ExecutionPlan plan,int nodeId) {
        if(plan==null){throw new IllegalArgumentException("缺少完整已捕获机器计划");}
        ExecutionPlan.Step selected=null;
        for(ExecutionPlan.Step step:plan.steps){if(step.node.id==nodeId){selected=step;break;}}
        if(selected==null||selected.node.inputsPerRun.isEmpty()&&selected.node.fluidInputsMbPerRun.isEmpty()
                &&selected.node.outputKind!=ExecutionPlan.OutputKind.FLUID_MB||!selected.node.returnsPerRun.isEmpty()){
            throw new IllegalArgumentException("机器配置须属于完整已捕获计划，且无未表达的返还");
        }
        this.plan=plan;this.nodeId=nodeId;snapshotId=plan.snapshotId;recipeKey=selected.node.recipeKey;
        output=selected.node.output;outputKind=selected.node.outputKind;target=selected.node.target;outputPerRun=selected.node.outputPerRun;
        runs=selected.runs;surplus=selected.surplus;inputsPerRun=selected.node.inputsPerRun;dependencies=selected.node.dependencies;
        fluidInputsMbPerRun=selected.node.fluidInputsMbPerRun;
        requiresFluidConfiguration=!fluidInputsMbPerRun.isEmpty()||outputKind==ExecutionPlan.OutputKind.FLUID_MB;
    }
    /** 只由完整原生树守卫通过后产生；不公开纯JSON或计划重建资格入口。 */
    static GenericMachineSelection fromCapturedNode(ExecutionPlan plan,int nodeId){return new GenericMachineSelection(plan,nodeId);}
    /** 从同一完整捕获中选机器节点，保留原拓扑次序，不再捕另一份树或截断依赖。 */
    static List<GenericMachineSelection> fromCapturedNodes(ExecutionPlan plan,Set<Integer> nodes){
        List<GenericMachineSelection> result=new ArrayList<GenericMachineSelection>();
        for(ExecutionPlan.Step step:plan.steps){if(nodes.contains(step.node.id)){result.add(fromCapturedNode(plan,step.node.id));}}
        if(result.size()!=nodes.size()){throw new IllegalArgumentException("机器选择包含完整计划外节点");}
        return Collections.unmodifiableList(result);
    }
}
