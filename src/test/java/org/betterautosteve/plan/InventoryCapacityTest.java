package org.betterautosteve.plan;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class InventoryCapacityTest {
    private static int checks;
    private InventoryCapacityTest() {}

    public static void main(String[] args) {
        InventoryCapacity.Item a = new InventoryCapacity.Item("a:0:{}", 64);
        InventoryCapacity.Item tagged = new InventoryCapacity.Item("a:0:{tag:1}", 64);
        InventoryCapacity.Item tool = new InventoryCapacity.Item("tool:12:{}", 1);
        InventoryCapacity.Slot empty = InventoryCapacity.Slot.empty(64);
        InventoryCapacity.Slot occupied = new InventoryCapacity.Slot(a, 63, 64, 0);
        InventoryCapacity.Result result = InventoryCapacity.simulate(Arrays.asList(occupied, empty),
                Arrays.asList(InventoryCapacity.Operation.add(a, 65), InventoryCapacity.Operation.remove(1, a, 64)));
        check(result.fits && result.peakOccupiedSlots == 2, "顺序峰值及跨槽合并");
        check(occupied.count == 63 && result.slots.get(0).count == 64, "成功也不改变输入");
        result = InventoryCapacity.simulate(Collections.singletonList(occupied),
                Arrays.asList(InventoryCapacity.Operation.add(a, 2), InventoryCapacity.Operation.remove(0, a, 2)));
        check(!result.fits && result.failedOperation == 0, "最终能放下不代表中途峰值能放下");
        check(result.slots.isEmpty() && occupied.count == 63, "失败不发布部分模拟结果");
        check(!InventoryCapacity.simulate(Collections.singletonList(occupied),
                Collections.singletonList(InventoryCapacity.Operation.add(tagged, 1))).fits, "不同NBT不合并");
        check(!InventoryCapacity.simulate(Collections.singletonList(empty),
                Collections.singletonList(InventoryCapacity.Operation.add(tool, 2))).fits, "耐久工具不堆叠");
        check(!InventoryCapacity.simulate(Collections.singletonList(new InventoryCapacity.Slot(a, 10, 64, 9)),
                Collections.singletonList(InventoryCapacity.Operation.remove(0, a, 2))).fits, "私人物品保留量不能移除");
        check(!InventoryCapacity.simulate(Collections.singletonList(empty),
                Collections.singletonList(InventoryCapacity.Operation.add(a, Long.MAX_VALUE))).fits, "极大数量有界失败");
        check(!InventoryCapacity.simulate(Collections.singletonList(occupied),
                Collections.singletonList(InventoryCapacity.Operation.remove(0, tagged, 1))).fits, "移除匹配真实物品身份");
        check(InventoryCapacity.simulate(Collections.singletonList(occupied), Arrays.asList(
                InventoryCapacity.Operation.remove(0, a, 63), InventoryCapacity.Operation.add(tagged, 64))).fits,
                "投料腾出的槽位可收产物和容器");
        check(!InventoryCapacity.simulate(Collections.singletonList(InventoryCapacity.Slot.empty(16)),
                Collections.singletonList(InventoryCapacity.Operation.add(a, 17))).fits, "尊重槽位限制");
        invalid(new Runnable() { @Override public void run() { InventoryCapacity.Operation.add(a, 0); } });
        invalid(new Runnable() { @Override public void run() { new InventoryCapacity.Item("", 64); } });
        invalid(new Runnable() { @Override public void run() { new InventoryCapacity.Slot(a, 65, 64, 0); } });
        InventoryCapacity.Item damaged = new InventoryCapacity.Item("tool:13:{}", 1);
        check(!InventoryCapacity.simulate(Collections.singletonList(new InventoryCapacity.Slot(tool, 1, 64, 0)),
                Collections.singletonList(InventoryCapacity.Operation.remove(0, damaged, 1))).fits,
                "不同耐久的工具身份不可互换");
        final InventoryCapacity.Result immutable = InventoryCapacity.simulate(Collections.singletonList(empty),
                Collections.<InventoryCapacity.Operation>emptyList());
        try { immutable.slots.clear(); throw new AssertionError("可变结果槽位列表"); }
        catch (UnsupportedOperationException expected) { checks++; }
        invalid(new Runnable() { @Override public void run() {
            InventoryCapacity.simulate(Collections.singletonList(occupied), Collections.singletonList(
                    InventoryCapacity.Operation.add(new InventoryCapacity.Item("a:0:{}", 16), 1)));
        } });
        final List<InventoryCapacity.Slot> maxSlots = new ArrayList<InventoryCapacity.Slot>(
                Collections.nCopies(InventoryCapacity.MAX_SLOTS, empty));
        check(InventoryCapacity.simulate(maxSlots, Collections.<InventoryCapacity.Operation>emptyList()).fits,
                "接受恰好256槽");
        maxSlots.add(empty);
        invalid(new Runnable() { @Override public void run() {
            InventoryCapacity.simulate(maxSlots, Collections.<InventoryCapacity.Operation>emptyList());
        } });
        final List<InventoryCapacity.Operation> maxOperations = new ArrayList<InventoryCapacity.Operation>();
        for (int index = 0; index < InventoryCapacity.MAX_OPERATIONS / 2; index++) {
            maxOperations.add(InventoryCapacity.Operation.add(a, 1));
            maxOperations.add(InventoryCapacity.Operation.remove(0, a, 1));
        }
        check(InventoryCapacity.simulate(Collections.singletonList(empty), maxOperations).fits,
                "接受恰好4096动作");
        maxOperations.add(InventoryCapacity.Operation.add(a, 1));
        invalid(new Runnable() { @Override public void run() {
            InventoryCapacity.simulate(Collections.singletonList(empty), maxOperations);
        } });
        result = InventoryCapacity.simulate(Collections.singletonList(new InventoryCapacity.Slot(a, 1, 64, 0)),
                Arrays.asList(InventoryCapacity.Operation.remove(0, a, 1),
                        InventoryCapacity.Operation.add(tagged, 64), InventoryCapacity.Operation.add(tool, 1)));
        check(!result.fits && result.failedOperation == 2, "产物占满后工具或容器返还放不下应整批暂停");
        System.out.println("InventoryCapacityTest: " + checks + " checks passed");
    }

    private static void invalid(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("非法输入应被拒绝");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) { throw new AssertionError(message); }
    }
}
