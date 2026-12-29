package org.betterautosteve.plan;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class InventoryReconcilerTest {
    private static int passed;

    public static void main(String[] args) {
        Map<String, Long> demand = demand(5L);
        InventoryReconciler.Slot same = slot("box", 0, "iron", 2L);
        InventoryReconciler.Result result = reconcile(demand, same, same, slot("bag", 0, "iron", 1L));
        check(result.status == InventoryReconciler.Status.MISSING_MATERIALS, "缺料明确返回");
        check(result.available.get("iron") == 3L && result.missing.get("iron") == 2L, "跨角色同槽只算一次");
        check(demand.get("iron") == 5L, "树目标不变");
        check(reconcile(demand, same, slot("box", 0, "iron", 3L)).status
                == InventoryReconciler.Status.CONFLICTING_OBSERVATION, "同槽冲突阻断");
        check(reconcile(demand, slot("box", 0, "iron:otherNBT", 5L)).missing.get("iron") == 5L,
                "NBT身份不混用");
        check(reconcile(demand, new InventoryReconciler.Slot("box", 0, 7L,
                InventoryReconciler.ScanStatus.SCANNED, "iron", 5L, false)).missing.get("iron") == 5L,
                "未授权物品不用于任务");
        for (InventoryReconciler.ScanStatus status : InventoryReconciler.ScanStatus.values()) {
            if (status == InventoryReconciler.ScanStatus.SCANNED) { continue; }
            result = reconcile(demand, new InventoryReconciler.Slot("box", 0, 7L, status, null, 0L, true));
            check(result.status == InventoryReconciler.Status.SCAN_REQUIRED && result.missing.isEmpty(),
                    "未知库存不能按空库存返回缺料");
            check(result.blockedObservation.status == status, "保留未加载、不可达、未扫描及失败的具体原因");
        }
        check(reconcile(demand, new InventoryReconciler.Slot("box", 0, 6L,
                InventoryReconciler.ScanStatus.SCANNED, "iron", 5L, true)).status
                == InventoryReconciler.Status.STALE_OBSERVATION, "旧扫描不能授权操作");
        result = InventoryReconciler.reconcile(demand, Collections.singletonList(same), 7L, true,
                InventoryReconciler.Processing.CLEAR);
        check(result.status == InventoryReconciler.Status.BASELINE_REQUIRED && result.missing.isEmpty(),
                "已扣库存的导入没有基线不能再扣");
        for (InventoryReconciler.Processing processing : InventoryReconciler.Processing.values()) {
            if (processing == InventoryReconciler.Processing.CLEAR) { continue; }
            result = InventoryReconciler.reconcile(demand, Collections.singletonList(same), 7L, false, processing);
            check(result.missing.isEmpty() && result.status != InventoryReconciler.Status.READY,
                    "确认在途或状态不明不生成补投缺口");
        }
        check(reconcile(demand, slot("box", 0, "iron", 6L)).status == InventoryReconciler.Status.READY,
                "现场足够无需改目标");
        check(reconcile(demand(5000000000L), slot("box", 0, "iron", 1L)).missing.get("iron") == 4999999999L,
                "大数量不截断");
        expectInvalid(new Runnable() { @Override public void run() {
            reconcile(demand(1L), slot("a", 0, "iron", Long.MAX_VALUE), slot("b", 0, "iron", 1L));
        }});
        expectInvalid(new Runnable() { @Override public void run() { demand(-1L); reconcile(demand(-1L)); }});
        final InventoryReconciler.Result immutable = reconcile(demand, same);
        try { immutable.missing.put("iron", 0L); throw new AssertionError("可变结果"); }
        catch (UnsupportedOperationException expected) { passed++; }
        System.out.println("InventoryReconcilerTest: " + passed + " checks passed");
    }

    private static InventoryReconciler.Result reconcile(Map<String, Long> demand, InventoryReconciler.Slot... slots) {
        return InventoryReconciler.reconcile(demand, Arrays.asList(slots), 7L, false, InventoryReconciler.Processing.CLEAR);
    }

    private static InventoryReconciler.Slot slot(String inventory, int index, String item, long count) {
        return new InventoryReconciler.Slot(inventory, index, 7L, InventoryReconciler.ScanStatus.SCANNED,
                item, count, true);
    }

    private static Map<String, Long> demand(long count) {
        Map<String, Long> result = new LinkedHashMap<String, Long>();
        result.put("iron", count);
        return result;
    }

    private static void expectInvalid(Runnable action) {
        try { action.run(); throw new AssertionError("无效数据被接受"); }
        catch (IllegalArgumentException expected) { passed++; }
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
        passed++;
    }
}
