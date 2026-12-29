package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;

/** 熔炉独立配置契约；不包含库存、加工归属或真实取放授权。 */
public final class FurnacePermit {
    public final String snapshotId, worldKey, episode, recipeKey, inputItem, outputItem;
    public final int nodeId;
    public final long bindingRevision, target, outputPerRun;
    public final TaskConfiguration.Endpoint station, input, output;
    public final MachineInputConfiguration inputConfiguration;
    private final TaskConfiguration configuration;
    private final boolean actualBudget;

    public FurnacePermit(ExecutionPlan plan, int nodeId, TaskConfiguration configuration, String episode,
            TaskConfiguration.Endpoint station, TaskConfiguration.Endpoint input, TaskConfiguration.Endpoint output) {
        this(plan, nodeId, configuration, episode, station, input, output, null);
    }
    public FurnacePermit(ExecutionPlan plan, int nodeId, TaskConfiguration configuration, String episode,
            TaskConfiguration.Endpoint station, TaskConfiguration.Endpoint input, TaskConfiguration.Endpoint output,
            MachineInputConfiguration inputConfiguration) {
        TaskConfiguration.text(episode);
        ExecutionPlan.Node node = node(plan, nodeId);
        if (configuration == null || configuration.endpoints().size() > 256) { throw invalid("缺少完整有界配置"); }
        furnace(station, 0, -1); furnace(input, 0, 1); furnace(output, 2, 0);
        if (!station.physicalInventoryId().equals(input.physicalInventoryId())
                || !station.physicalInventoryId().equals(output.physicalInventoryId())
                || !configuration.worldKey.equals(station.worldKey)) { throw invalid("整炉观察与输入输出不是同一物理熔炉"); }
        exact(configuration.bindingsFor(nodeId, TaskConfiguration.Role.INPUT), input);
        exact(configuration.bindingsFor(nodeId, TaskConfiguration.Role.OUTPUT), output);
        MachineInputConfiguration actual = inputConfiguration == null
                ? MachineInputConfiguration.empty(plan, nodeId).assign(0, node.inputsPerRun.keySet().iterator().next()) : inputConfiguration;
        if (actual.plan != plan || actual.node.id != nodeId || actual.materials.size() != 1
                || !node.inputsPerRun.keySet().iterator().next().equals(actual.materials.get(0))) {
            throw invalid("实际投入须属于同一冻结节点且完整映射原料物理槽0");
        }
        boolean source = false, deposit = false;
        boolean[] backpack = new boolean[36]; String player = null; int bagCount = 0;
        for (TaskConfiguration.Binding binding : configuration.bindings) {
            TaskConfiguration.Endpoint endpoint = binding.endpoint;
            if (binding.stepNodeId != nodeId || endpoint.dimension != station.dimension) { throw invalid("配置含其他节点或维度"); }
            switch (binding.role) {
                case SOURCE:
                case DEPOSIT:
                    if (endpoint.location != TaskConfiguration.Location.BLOCK || !"minecraft-chest".equals(endpoint.adapter)
                            || endpoint.adapterVersion != 1 || endpoint.side != -1 || endpoint.slot > 26
                            || endpoint.physicalInventoryId().equals(station.physicalInventoryId())) { throw invalid("来源与去向须是独立普通单箱的明确槽位"); }
                    source |= binding.role == TaskConfiguration.Role.SOURCE;
                    deposit |= binding.role == TaskConfiguration.Role.DEPOSIT;
                    break;
                case BACKPACK:
                    if (endpoint.location != TaskConfiguration.Location.PLAYER || !"player-main".equals(endpoint.adapter)
                            || endpoint.adapterVersion != 1 || endpoint.slot >= 36 || backpack[endpoint.slot]
                            || player != null && !player.equals(endpoint.physicalInventoryId())) { throw invalid("必须完整绑定同一真实玩家普通背包36槽"); }
                    backpack[endpoint.slot] = true; player = endpoint.physicalInventoryId(); bagCount++;
                    break;
                case INPUT:
                case OUTPUT:
                    break;
                default: throw invalid("当前熔炉子集不授返还或燃料动作角色");
            }
        }
        if (!source || !deposit || bagCount != 36) { throw invalid("缺少来源、去向或完整背包基线"); }
        snapshotId = plan.snapshotId; this.nodeId = nodeId; worldKey = configuration.worldKey;
        this.episode = episode; bindingRevision = configuration.bindingRevision; recipeKey = node.recipeKey;
        inputItem = node.inputsPerRun.keySet().iterator().next(); outputItem = node.output;
        target = node.target; outputPerRun = node.outputPerRun;
        this.station = station; this.input = input; this.output = output; this.configuration = configuration;
        this.inputConfiguration = actual; actualBudget = inputConfiguration != null;
    }

    public TaskConfiguration configuration() { return configuration; }

    static FurnacePermit configured(ExecutionPlan plan, TaskConfiguration config, String episode, MachineInputConfiguration input) {
        List<TaskConfiguration.Endpoint> inputs = config.bindingsFor(input.node.id, TaskConfiguration.Role.INPUT);
        List<TaskConfiguration.Endpoint> outputs = config.bindingsFor(input.node.id, TaskConfiguration.Role.OUTPUT);
        if (inputs.size() != 1 || outputs.size() != 1) { throw invalid("当前实际执行仅认证单炉输入0与产物2"); }
        TaskConfiguration.Endpoint endpoint = inputs.get(0);
        TaskConfiguration.Endpoint station = TaskConfiguration.Endpoint.block(endpoint.worldKey, endpoint.dimension,
                endpoint.x, endpoint.y, endpoint.z, "minecraft-furnace", 1, 0, -1);
        return new FurnacePermit(plan, input.node.id, config, episode, station, endpoint, outputs.get(0), input);
    }

    public void verify(ExecutionPlan plan, TaskConfiguration configured, String currentEpisode, MachineInputConfiguration currentInput) {
        verify(plan, configured, currentEpisode);
        if (currentInput == null || currentInput.plan != plan || !inputConfiguration.toData().equals(currentInput.toData())) {
            throw invalid("实际逐槽量或手动覆盖状态已改变");
        }
    }

    /** 只核配置身份；通过后仍须服务端当前三槽、配方、容量和WAL屏障，不能据此投料。 */
    public void verify(ExecutionPlan plan, TaskConfiguration configured, String currentEpisode) {
        ExecutionPlan.Node node = node(plan, nodeId);
        if (!snapshotId.equals(plan.snapshotId) || !episode.equals(currentEpisode) || configured == null
                || !configuration.toData().equals(configured.toData()) || !recipeKey.equals(node.recipeKey)
                || !outputItem.equals(node.output) || target != node.target || outputPerRun != node.outputPerRun
                || !node.inputsPerRun.equals(java.util.Collections.singletonMap(inputItem, 1L))) {
            throw invalid("捕获快照、代次、配置修订或完整节点向量已改变");
        }
    }

    private static ExecutionPlan.Node node(ExecutionPlan plan, int nodeId) {
        if (plan == null || plan.steps.size() != 1 || plan.roots.size() != 1
                || plan.roots.get(0).intValue() != nodeId) { throw invalid("当前只认证一个独立熔炉根节点"); }
        ExecutionPlan.Node node = plan.steps.get(0).node;
        if (node.id != nodeId || node.target <= 0 || node.outputPerRun > Integer.MAX_VALUE
                || node.inputsPerRun.size() != 1 || node.inputsPerRun.values().iterator().next().longValue() != 1
                || !node.returnsPerRun.isEmpty() || !node.dependencies.isEmpty()) { throw invalid("节点不是单输入无返还的熔炼数量契约"); }
        JsonElement key;
        try { key = JsonParser.parseString(node.recipeKey); }
        catch (RuntimeException malformed) { throw invalid("熔炉配方键无效"); }
        JsonElement handler = key.isJsonObject() ? key.getAsJsonObject().get("handlerName") : null;
        if (handler == null || !handler.isJsonPrimitive() || !handler.getAsJsonPrimitive().isString()
                || !"codechicken.nei.recipe.FurnaceRecipeHandler".equals(handler.getAsString())) { throw invalid("不是精确熔炉处理器"); }
        return node;
    }

    /** 认证单输入熔炼形状的容量上界；不是转换事实、产物额度或完成许可。 */
    static long maximumOutput(MachineInputConfiguration input, long runs) {
        ExecutionPlan.Node node = node(input.plan, input.node.id);
        if (input.materials.size() != 1 || !node.inputsPerRun.keySet().iterator().next().equals(input.materials.get(0))) {
            throw invalid("当前容量证明仅覆盖原版炉单一原料物理槽0");
        }
        try { return Math.multiplyExact(input.actualQuantity(0), Math.multiplyExact(runs, node.outputPerRun)); }
        catch (ArithmeticException error) { throw new IllegalArgumentException("实际机器产物容量上界溢出", error); }
    }

    private static void furnace(TaskConfiguration.Endpoint endpoint, int slot, int side) {
        if (endpoint == null || endpoint.location != TaskConfiguration.Location.BLOCK
                || !"minecraft-furnace".equals(endpoint.adapter) || endpoint.adapterVersion != 1
                || endpoint.slot != slot || endpoint.side != side) { throw invalid("整炉观察句柄与顶面输入、底面输出必须明确分离"); }
    }
    private static void exact(List<TaskConfiguration.Endpoint> endpoints, TaskConfiguration.Endpoint expected) {
        if (endpoints.size() != 1 || !endpoints.get(0).toData().equals(expected.toData())) { throw invalid("输入输出角色不是唯一的精确槽与侧面"); }
    }
    private static IllegalArgumentException invalid(String message) { return new IllegalArgumentException("熔炉配置拒绝：" + message); }

    /** 不发布燃料选择、库存基线或可执行标志；燃料槽仅由后续整炉观察覆盖。 */
    public Map<String,Object> toData() {
        Map<String,Object> result = new java.util.LinkedHashMap<String,Object>(TaskConfiguration.data("kind", "furnace-node-configuration", "schema", actualBudget ? 2 : 1, "executable", false,
                "snapshotId", snapshotId, "nodeId", nodeId, "worldKey", worldKey, "episode", episode,
                "bindingRevision", bindingRevision, "recipeKey", recipeKey, "inputItem", inputItem,
                "outputItem", outputItem, "target", target, "outputPerRun", outputPerRun,
                "station", station.toData(), "input", input.toData(), "output", output.toData()));
        if (actualBudget) { result.put("inputConfiguration", inputConfiguration.toData()); }
        return java.util.Collections.unmodifiableMap(result);
    }
}
