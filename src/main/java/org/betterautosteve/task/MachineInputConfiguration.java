package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 当前节点的单次投料编辑值；物理槽映射由外层核实，不是原生机器许可，也不修改配方目标或产率。 */
public final class MachineInputConfiguration {
    public final ExecutionPlan plan;
    public final ExecutionPlan.Node node;
    public final Map<Integer, String> materials;
    public final Map<Integer, Long> manualQuantities;

    private MachineInputConfiguration(ExecutionPlan plan, ExecutionPlan.Node node,
            Map<Integer, String> materials, Map<Integer, Long> manualQuantities) {
        if (materials.size() > 256) { throw invalid("最多配置256个输入槽"); }
        this.plan = plan; this.node = node;
        this.materials = Collections.unmodifiableMap(new TreeMap<Integer, String>(materials));
        this.manualQuantities = Collections.unmodifiableMap(new TreeMap<Integer, Long>(manualQuantities));
        quantities(1);
    }

    public static MachineInputConfiguration empty(ExecutionPlan plan, int nodeId) {
        if (plan != null) {
            for (ExecutionPlan.Step step : plan.steps) {
                if (step.node.id == nodeId) {
                    return new MachineInputConfiguration(plan, step.node,
                            Collections.<Integer, String>emptyMap(), Collections.<Integer, Long>emptyMap());
                }
            }
        }
        throw invalid("输入配置须属于当前冻结计划节点");
    }

    public MachineInputConfiguration assign(int slot, String item) {
        if (slot < 0 || slot >= 4096 || !node.inputsPerRun.containsKey(item)) {
            throw invalid("槽号无效或材料不属于当前配方投入");
        }
        Map<Integer, String> changed = new TreeMap<Integer, String>(materials);
        Map<Integer, Long> overrides = new TreeMap<Integer, Long>(manualQuantities);
        if (!item.equals(changed.put(slot, item))) { overrides.remove(slot); }
        return new MachineInputConfiguration(plan, node, changed, overrides);
    }

    public MachineInputConfiguration remove(int slot) {
        Map<Integer, String> changed = new TreeMap<Integer, String>(materials);
        Map<Integer, Long> overrides = new TreeMap<Integer, Long>(manualQuantities);
        changed.remove(slot); overrides.remove(slot);
        return new MachineInputConfiguration(plan, node, changed, overrides);
    }

    public MachineInputConfiguration quantity(int slot, long amount) {
        assigned(slot);
        if (amount < 0) { throw invalid("单次投料量不能为负"); }
        Map<Integer, Long> overrides = new TreeMap<Integer, Long>(manualQuantities);
        overrides.put(slot, amount);
        return new MachineInputConfiguration(plan, node, materials, overrides);
    }

    public MachineInputConfiguration automatic(int slot) {
        assigned(slot);
        Map<Integer, Long> overrides = new TreeMap<Integer, Long>(manualQuantities);
        overrides.remove(slot);
        return new MachineInputConfiguration(plan, node, materials, overrides);
    }

    /** 只在打开编辑器或恢复站点配置时清除旧手动量，历史任务回执仍按原记录读取。 */
    public MachineInputConfiguration recipeAmounts() {
        return manualQuantities.isEmpty() ? this : new MachineInputConfiguration(plan, node, materials, Collections.emptyMap());
    }

    public long suggestedQuantity(int slot) {
        String item = assigned(slot);
        int count = 0, before = 0;
        for (Map.Entry<Integer, String> entry : materials.entrySet()) {
            if (item.equals(entry.getValue())) {
                count++;
                if (entry.getKey() < slot) { before++; }
            }
        }
        long total = node.inputsPerRun.get(item);
        // 余数按物理槽号升序分配；手改只覆盖实际量，不反向扭曲其它槽的配方建议。
        return total / count + (before < total % count ? 1 : 0);
    }

    public long actualQuantity(int slot) {
        assigned(slot);
        Long manual = manualQuantities.get(slot);
        return manual == null ? suggestedQuantity(slot) : manual.longValue();
    }

    /** 汇总实际设置量供后续预检使用；不会根据预计产率确认任务进度。 */
    public Map<String, Long> quantities(long batches) {
        if (batches < 0) { throw invalid("投料次数不能为负"); }
        Map<String, Long> totals = new LinkedHashMap<String, Long>();
        try {
            for (Map.Entry<Integer, String> entry : materials.entrySet()) {
                long count = Math.multiplyExact(actualQuantity(entry.getKey()), batches);
                if (count == 0) { continue; }
                Long previous = totals.get(entry.getValue());
                totals.put(entry.getValue(), Math.addExact(previous == null ? 0 : previous.longValue(), count));
            }
        } catch (ArithmeticException error) { throw new IllegalArgumentException("实际投料数量溢出", error); }
        return Collections.unmodifiableMap(totals);
    }

    /** 只保存配置与冻结节点语义；自动量恢复时从同一配方重算，不保存库存或执行回执。 */
    public Map<String, Object> toData() {
        List<Object> slots = new ArrayList<Object>();
        for (Map.Entry<Integer, String> entry : materials.entrySet()) {
            slots.add(TaskConfiguration.data("slot", entry.getKey().longValue(), "item", entry.getValue(),
                    "manualQuantity", manualQuantities.get(entry.getKey())));
        }
        return TaskConfiguration.data("schema", 1L, "kind", "machine-input-slots", "node", nodeData(),
                "slots", Collections.unmodifiableList(slots));
    }

    /** 仅恢复同快照节点编辑；完整计划、世界、玩家、站点及原生权限仍须外层独立核验。 */
    public static MachineInputConfiguration fromData(ExecutionPlan currentPlan, Map<String, Object> value) {
        TaskConfiguration.fields(value, "schema", "kind", "node", "slots");
        if (TaskConfiguration.number(value, "schema") != 1 || !"machine-input-slots".equals(value.get("kind"))) {
            throw invalid("需要单次输入槽配置schema1");
        }
        Map<String, Object> storedNode = TaskConfiguration.map(value.get("node"));
        MachineInputConfiguration empty = empty(currentPlan, TaskConfiguration.integer(storedNode, "id"));
        if (!empty.nodeData().equals(storedNode)) { throw invalid("输入配置不属于当前完整冻结节点"); }
        Object raw = value.get("slots");
        if (!(raw instanceof List<?>) || ((List<?>)raw).size() > 256) { throw invalid("输入槽清单超限或无效"); }
        Map<Integer, String> materials = new TreeMap<Integer, String>();
        Map<Integer, Long> overrides = new TreeMap<Integer, Long>();
        for (Object entry : (List<?>)raw) {
            Map<String, Object> slot = TaskConfiguration.map(entry);
            TaskConfiguration.fields(slot, "slot", "item", "manualQuantity");
            int index = TaskConfiguration.integer(slot, "slot");
            String item = TaskConfiguration.string(slot, "item");
            if (index < 0 || index >= 4096 || !empty.node.inputsPerRun.containsKey(item)
                    || materials.put(index, item) != null) { throw invalid("输入槽重复、越界或材料不属于当前节点"); }
            if (slot.get("manualQuantity") != null) {
                long amount = TaskConfiguration.number(slot, "manualQuantity");
                if (amount < 0) { throw invalid("手动投料量不能为负"); }
                overrides.put(index, amount);
            }
        }
        return new MachineInputConfiguration(currentPlan, empty.node, materials, overrides);
    }

    private Map<String, Object> nodeData() {
        List<Long> dependencies = new ArrayList<Long>();
        for (Integer dependency : node.dependencies) { dependencies.add(dependency.longValue()); }
        return TaskConfiguration.data("snapshotId", plan.snapshotId, "id", (long)node.id,
                "recipeKey", node.recipeKey, "output", node.output, "target", node.target,
                "outputPerRun", node.outputPerRun, "inputsPerRun", node.inputsPerRun,
                "returnsPerRun", node.returnsPerRun, "dependencies", Collections.unmodifiableList(dependencies));
    }

    private String assigned(int slot) {
        String item = materials.get(slot);
        if (item == null) { throw invalid("请先为当前输入槽选择材料"); }
        return item;
    }
    private static IllegalArgumentException invalid(String message) { return new IllegalArgumentException(message); }
}
