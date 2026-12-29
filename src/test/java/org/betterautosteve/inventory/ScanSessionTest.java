package org.betterautosteve.inventory;

import org.betterautosteve.plan.InventoryReconciler;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class ScanSessionTest {
    private static int checks;
    public static void main(String[] args) {
        ScanSession.Context context = new ScanSession.Context("tree-a", "world-a", 1L);
        List<Integer> mutableSlots = new ArrayList<Integer>(Arrays.asList(0, 1));
        ScanSession session = new ScanSession(context,
                Arrays.asList(new ScanSession.InventoryRef("box", 2), new ScanSession.InventoryRef("bag", 1)),
                Arrays.asList(new ScanSession.RoleBinding("source", "box", mutableSlots, true),
                        new ScanSession.RoleBinding("output", "box", Collections.singletonList(0), false),
                        new ScanSession.RoleBinding("player", "bag", Collections.singletonList(0), true)));
        mutableSlots.clear();
        check(session.observations().size() == 3, "角色重叠仅生成唯一物理槽且配置复制");
        check(!session.complete() && session.block().status == InventoryReconciler.ScanStatus.UNSCANNED,
                "缺失观察是未知不是零库存");
        check(InventoryReconciler.reconcile(Collections.singletonMap("iron", 8L), session.observations(),
                session.generation(), false, InventoryReconciler.Processing.CLEAR).status
                == InventoryReconciler.Status.SCAN_REQUIRED, "完整未知清单直接阻断核对器");
        check(!session.observations().get(0).usable && session.observations().get(1).usable,
                "同槽权限取保守交集");
        List<ScanSession.Work> first = session.nextBatch(1);
        check(first.size() == 1 && session.block().inFlight, "批次预算与在途状态");
        List<ScanSession.Work> rest = session.nextBatch(256);
        check(rest.size() == 2 && session.nextBatch(1).isEmpty(), "未完成请求不能重复发出");
        check(!session.complete(), "请求发出不代表扫描完成");
        check(session.accept(first.get(0), InventoryReconciler.ScanStatus.SCANNED, "iron", 5L), "接收当前扫描");
        check(!session.accept(first.get(0), InventoryReconciler.ScanStatus.SCANNED, "iron", 8L), "重复结果不能覆盖");
        check(session.accept(rest.get(0), InventoryReconciler.ScanStatus.UNLOADED, null, 0L), "未知结果显式回填");
        check(session.accept(rest.get(1), InventoryReconciler.ScanStatus.SCANNED, null, 0L), "已扫空槽明确记录");
        check(session.block().status == InventoryReconciler.ScanStatus.UNLOADED && !session.complete(),
                "未加载保留阻断原因");
        check(session.nextBatch(1).isEmpty(), "未知结果不会无条件自动重试");
        session.retryUnready();
        ScanSession.Work retry = session.nextBatch(1).get(0);
        check(retry.slot == 1 && retry.inventoryId.equals("box"), "仅重新排队未就绪槽");
        check(!session.accept(rest.get(0), InventoryReconciler.ScanStatus.SCANNED, "iron", 100L),
                "同代次旧尝试结果不能顶替重试");
        session.accept(retry, InventoryReconciler.ScanStatus.SCANNED, "iron", 2L);
        check(session.complete() && session.block() == null, "完整清单全部已扫才完成");
        check(InventoryReconciler.reconcile(Collections.singletonMap("iron", 8L), session.observations(),
                session.generation(), false, InventoryReconciler.Processing.CLEAR).missing.get("iron") == 6L,
                "核对器按真实槽位和权限交集计算缺口");
        check(session.observations().get(0).count == 5L, "旧重复结果没有改写已确认数目");
        try { session.observations().clear(); throw new AssertionError("观察可变"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { first.clear(); throw new AssertionError("批次可变"); }
        catch (UnsupportedOperationException expected) { checks++; }
        long generation = session.generation();
        invalid(new Runnable() { @Override public void run() {
            session.invalidate(new ScanSession.Context("tree-b", "world-a", 1L));
        }});
        invalid(new Runnable() { @Override public void run() {
            session.invalidate(new ScanSession.Context("tree-a", "world-b", 1L));
        }});
        invalid(new Runnable() { @Override public void run() {
            session.invalidate(new ScanSession.Context("tree-a", "world-a", 2L));
        }});
        check(session.complete() && session.generation() == generation,
                "新上下文不能重贴旧范围或半写当前完成状态");
        session.invalidate(new ScanSession.Context("tree-a", "world-a", 1L));
        check(session.generation() == generation + 1L && !session.complete(), "失效清空完成状态并提升代次");
        check(!session.accept(retry, InventoryReconciler.ScanStatus.SCANNED, "iron", 999L), "旧世界任务结果拒绝");
        ScanSession other = one(context);
        check(!session.accept(other.nextBatch(1).get(0), InventoryReconciler.ScanStatus.SCANNED, null, 0L),
                "另一会话结果不能覆盖");
        ScanSession.Work invalid = session.nextBatch(1).get(0);
        invalid(new Runnable() { @Override public void run() {
            session.accept(invalid, InventoryReconciler.ScanStatus.UNREACHABLE, "iron", 1L);
        }});
        check(session.accept(invalid, InventoryReconciler.ScanStatus.FAILED, null, 0L), "非法结果不消耗在途令牌");
        check(session.observations().get(0).generation == session.generation(), "观察代次可直接用于核对器");
        invalid(new Runnable() { @Override public void run() { session.nextBatch(0); }});
        invalid(new Runnable() { @Override public void run() { session.nextBatch(257); }});
        invalid(new Runnable() { @Override public void run() {
            new ScanSession(context, Collections.singletonList(new ScanSession.InventoryRef("box", 1)),
                    Collections.singletonList(new ScanSession.RoleBinding("source", "other", Collections.singletonList(0), true)));
        }});
        invalid(new Runnable() { @Override public void run() {
            new ScanSession(context, Collections.singletonList(new ScanSession.InventoryRef("box", 1)),
                    Collections.singletonList(new ScanSession.RoleBinding("source", "box", Collections.singletonList(1), true)));
        }});
        invalid(new Runnable() { @Override public void run() {
            new ScanSession(context, Arrays.asList(new ScanSession.InventoryRef("box", 1),
                    new ScanSession.InventoryRef("unbound", 1)), Collections.singletonList(
                    new ScanSession.RoleBinding("source", "box", Collections.singletonList(0), true)));
        }});
        invalid(new Runnable() { @Override public void run() {
            List<ScanSession.InventoryRef> inventories = new ArrayList<ScanSession.InventoryRef>();
            for (int i = 0; i < 129; i++) { inventories.add(new ScanSession.InventoryRef("box" + i, 1)); }
            new ScanSession(context, inventories, Collections.<ScanSession.RoleBinding>emptyList());
        }});
        invalid(new Runnable() { @Override public void run() {
            List<ScanSession.RoleBinding> roles = new ArrayList<ScanSession.RoleBinding>();
            for (int i = 0; i < 513; i++) {
                roles.add(new ScanSession.RoleBinding("source" + i, "box", Collections.singletonList(0), true));
            }
            new ScanSession(context, Collections.singletonList(new ScanSession.InventoryRef("box", 1)), roles);
        }});
        invalid(new Runnable() { @Override public void run() {
            List<Integer> indices = new ArrayList<Integer>();
            for (int i = 0; i < 4096; i++) { indices.add(i); }
            new ScanSession(context, Arrays.asList(new ScanSession.InventoryRef("box", 4096),
                    new ScanSession.InventoryRef("bag", 1)), Arrays.asList(
                    new ScanSession.RoleBinding("source", "box", indices, true),
                    new ScanSession.RoleBinding("player", "bag", Collections.singletonList(0), true)));
        }});
        for (InventoryReconciler.ScanStatus status : InventoryReconciler.ScanStatus.values()) {
            ScanSession fresh = one(context);
            ScanSession.Work work = fresh.nextBatch(1).get(0);
            if (status == InventoryReconciler.ScanStatus.UNSCANNED) {
                invalid(new Runnable() { @Override public void run() { fresh.accept(work, status, null, 0L); }});
                check(fresh.nextBatch(1).isEmpty() && fresh.block().inFlight,
                        "UNSCANNED不能作为完成回填触发隐式重派");
            } else { fresh.accept(work, status, null, 0L); }
            check(fresh.complete() == (status == InventoryReconciler.ScanStatus.SCANNED), "只有SCANNED可以完成");
        }
        System.out.println("ScanSessionTest: " + checks + " checks passed");
    }
    private static ScanSession one(ScanSession.Context context) {
        return new ScanSession(context, Collections.singletonList(new ScanSession.InventoryRef("box", 1)),
                Collections.singletonList(new ScanSession.RoleBinding("source", "box", Collections.singletonList(0), true)));
    }
    private static void invalid(Runnable action) {
        try { action.run(); throw new AssertionError("非法输入未拒绝"); }
        catch (IllegalArgumentException expected) { checks++; }
    }
    private static void check(boolean value, String message) {
        if (!value) { throw new AssertionError(message); } checks++;
    }
}
