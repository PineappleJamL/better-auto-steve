package org.betterautosteve.client;

import java.util.Map;
import java.util.List;
import java.util.Collections;

/** 固定验收备料的当前原生树证明；只供开发辅助，不是Runtime机器许可。 */
final class DevFurnaceMaterialSelection {
    interface Access extends DevFurnacePreviewAction.Access {
        Object world() throws ReflectiveOperationException;
        Object player() throws ReflectiveOperationException;
        Object server() throws ReflectiveOperationException;
        long epoch();
    }
    final Map<String, Object> preview;
    private final Object world, player, server;
    private final long epoch;
    private DevFurnaceMaterialSelection(Map<String, Object> preview, Object world, Object player, Object server, long epoch) {
        this.preview = preview; this.world = world; this.player = player; this.server = server; this.epoch = epoch;
    }

    static DevFurnaceMaterialSelection capture(Access access) throws ReflectiveOperationException {
        Object world = access.world(), player = access.player(), server = access.server(); long epoch = access.epoch();
        if (world == null || player == null || server == null) { throw failure(); }
        Map<String, Object> preview = DevFurnacePreviewAction.capture(access);
        Object rows = preview.get("steps");
        if (!"selected-furnace-tree-quantity-preview".equals(preview.get("kind"))
                || !Boolean.TRUE.equals(preview.get("adapted"))
                || !Collections.singletonList(0).equals(preview.get("roots"))
                || !(rows instanceof List<?>) || ((List<?>) rows).size() != 1
                || !(((List<?>) rows).get(0) instanceof Map<?, ?>)) { throw failure(); }
        Map<?, ?> row = (Map<?, ?>) ((List<?>) rows).get(0);
        if (!Integer.valueOf(0).equals(row.get("node")) || !"21:minecraft:cooked_beef:0:null".equals(row.get("output"))
                || !exact(row.get("target"), 1) || !exact(row.get("outputPerRun"), 1)
                || !exact(row.get("runs"), 1) || !exact(row.get("surplus"), 0)
                || !Collections.emptyList().equals(row.get("dependencies"))
                || !Collections.singletonMap("14:minecraft:beef:0:null", 1L).equals(row.get("inputsPerRun"))
                || !Collections.emptyMap().equals(row.get("returnsPerRun"))) { throw failure(); }
        // 数据只来自本进程的当前原生适配器；请求JSON不能构造或提交这份证明。
        DevFurnaceMaterialSelection selected = new DevFurnaceMaterialSelection(preview, world, player, server, epoch);
        selected.requireCurrent(access);
        return selected;
    }
    void requireCurrent(Access access) throws ReflectiveOperationException {
        if (access.world() != world || access.player() != player || access.server() != server || access.epoch() != epoch) {
            throw new ReflectiveOperationException("原生树捕获期间世界、玩家或客户端会话改变，未排队备料");
        }
    }
    private static boolean exact(Object value, long expected) { return value instanceof Long && ((Long) value).longValue() == expected; }
    private static ReflectiveOperationException failure() { return new ReflectiveOperationException("固定备料需要当前真实生牛肉1→熟牛肉1的独立熔炼树"); }
}
