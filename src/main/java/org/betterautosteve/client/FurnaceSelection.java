package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Map;

/** 当前原生熔炼树的冻结数量和路线；不包含燃料、站点或真实加工执行权限。 */
public final class FurnaceSelection {
    public final ExecutionPlan plan;
    public final String snapshotId, recipeKey, output, input;
    public final int nodeId;
    public final long target, outputPerRun, runs, surplus;
    public final Map<String, Long> inputsPerRun;

    private FurnaceSelection(ExecutionPlan plan) {
        this(plan, singleNode(plan), true);
    }

    private static int singleNode(ExecutionPlan plan) {
        if (plan == null || plan.steps.size() != 1 || plan.roots.size() != 1) {
            throw new IllegalArgumentException("熔炉配置资格需要完整单根加工计划");
        }
        return plan.steps.get(0).node.id;
    }

    private FurnaceSelection(ExecutionPlan plan, int nodeId, boolean singleRoot) {
        if (plan == null) { throw new IllegalArgumentException("缺少完整已捕获计划"); }
        ExecutionPlan.Step step = null;
        for (ExecutionPlan.Step candidate : plan.steps) { if (candidate.node.id == nodeId) { step = candidate; break; } }
        if (step == null || singleRoot && plan.roots.get(0).intValue() != step.node.id || step.node.target <= 0
                || step.node.inputsPerRun.size() != 1 || !step.node.inputsPerRun.values().iterator().next().equals(1L)
                || !step.node.returnsPerRun.isEmpty() || singleRoot && !step.node.dependencies.isEmpty()) {
            throw new IllegalArgumentException("熔炉配置资格须是完整捕获计划中的单件原料、无返还节点");
        }
        this.plan = plan;
        snapshotId = plan.snapshotId; this.nodeId = step.node.id; recipeKey = step.node.recipeKey;
        output = step.node.output; target = step.node.target; outputPerRun = step.node.outputPerRun;
        runs = step.runs; surplus = step.surplus; inputsPerRun = step.node.inputsPerRun;
        input = inputsPerRun.keySet().iterator().next();
    }

    /** 仅由原生树适配器在完整守卫通过后调用；外部不能拿预览数据申请资格。 */
    static FurnaceSelection fromCapturedPlan(ExecutionPlan plan) { return new FurnaceSelection(plan); }

    /** 完整物流树守卫通过后按节点生成资格；仍保留同一个完整计划及全部依赖。 */
    static FurnaceSelection fromCapturedNode(ExecutionPlan plan, int nodeId) { return new FurnaceSelection(plan, nodeId, false); }
}
