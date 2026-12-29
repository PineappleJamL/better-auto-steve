package org.betterautosteve.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 按真实动作顺序预演背包；只处理已脱离游戏对象的快照。
 * 仅支持可接收任意普通物品的主背包槽，不适用于盔甲、机器过滤槽或特殊背包。
 * 实际取放适配器必须与 add 相同：按列表顺序先补已有同类堆叠，再占空槽。
 * 若真实点击行为、槽位许可或放置顺序不能保证一致，调用方必须暂停，不得据此授权搬运。
 */
public final class InventoryCapacity {
    public static final int MAX_SLOTS = 256;
    public static final int MAX_OPERATIONS = 4096;

    private InventoryCapacity() {}

    public static final class Item {
        public final String identity;
        public final int stackLimit;

        /** identity 必须由适配器包含注册名、meta 和规范化 NBT，不含件数。 */
        public Item(String identity, int stackLimit) {
            if (identity == null || identity.isEmpty() || identity.length() > 65536
                    || stackLimit < 1 || stackLimit > 64) {
                throw new IllegalArgumentException("Invalid item identity or stack limit");
            }
            this.identity = identity;
            this.stackLimit = stackLimit;
        }
    }

    public static final class Slot {
        public final Item item;
        public final int count;
        public final int slotLimit;
        public final int reserved;

        /** reserved 是不可被本任务移除的私人物品件数。 */
        public Slot(Item item, int count, int slotLimit, int reserved) {
            if (slotLimit < 1 || slotLimit > 64 || count < 0 || reserved < 0 || reserved > count
                    || (item == null ? count != 0 : count < 1 || count > Math.min(slotLimit, item.stackLimit))) {
                throw new IllegalArgumentException("Invalid inventory slot");
            }
            this.item = item;
            this.count = count;
            this.slotLimit = slotLimit;
            this.reserved = reserved;
        }

        public static Slot empty(int slotLimit) { return new Slot(null, 0, slotLimit, 0); }
    }

    public static final class Operation {
        public final boolean addition;
        public final int slot;
        public final Item item;
        public final long count;

        private Operation(boolean addition, int slot, Item item, long count) {
            if (item == null || count <= 0 || (!addition && slot < 0)) {
                throw new IllegalArgumentException("Invalid inventory operation");
            }
            this.addition = addition;
            this.slot = slot;
            this.item = item;
            this.count = count;
        }

        public static Operation add(Item item, long count) { return new Operation(true, -1, item, count); }
        public static Operation remove(int slot, Item item, long count) {
            return new Operation(false, slot, item, count);
        }
    }

    public static final class Result {
        public final boolean fits;
        public final int failedOperation;
        public final String reason;
        public final int peakOccupiedSlots;
        public final List<Slot> slots;

        private Result(boolean fits, int failedOperation, String reason, int peak, List<Slot> slots) {
            this.fits = fits;
            this.failedOperation = failedOperation;
            this.reason = reason;
            this.peakOccupiedSlots = peak;
            this.slots = Collections.unmodifiableList(new ArrayList<Slot>(slots));
        }
    }

    public static Result simulate(List<Slot> initial, List<Operation> operations) {
        if (initial == null || operations == null || initial.size() > MAX_SLOTS
                || operations.size() > MAX_OPERATIONS) {
            throw new IllegalArgumentException("Inventory simulation exceeds bounds");
        }
        List<Slot> slots = new ArrayList<Slot>(initial);
        Map<String, Integer> limits = new HashMap<String, Integer>();
        for (Slot slot : slots) {
            if (slot == null) { throw new IllegalArgumentException("Null slot"); }
            if (slot.item != null) { checkLimit(limits, slot.item); }
        }
        for (Operation operation : operations) {
            if (operation == null) { throw new IllegalArgumentException("Null operation"); }
            checkLimit(limits, operation.item);
        }
        int peak = occupied(slots);
        for (int index = 0; index < operations.size(); index++) {
            Operation operation = operations.get(index);
            String failure = operation.addition ? add(slots, operation) : remove(slots, operation);
            if (failure != null) {
                // 不暴露失败前的局部状态，调用方只能整批接受或暂停。
                return new Result(false, index, failure, peak, Collections.<Slot>emptyList());
            }
            peak = Math.max(peak, occupied(slots));
        }
        return new Result(true, -1, "", peak, slots);
    }

    private static void checkLimit(Map<String, Integer> limits, Item item) {
        Integer previous = limits.put(item.identity, item.stackLimit);
        if (previous != null && previous.intValue() != item.stackLimit) {
            throw new IllegalArgumentException("Conflicting stack limits for item identity");
        }
    }

    private static String add(List<Slot> slots, Operation operation) {
        long remaining = operation.count;
        // 先填已有同类堆叠，再占空槽，循环只受槽位数约束，不受件数约束。
        for (int pass = 0; pass < 2 && remaining > 0; pass++) {
            for (int index = 0; index < slots.size() && remaining > 0; index++) {
                Slot slot = slots.get(index);
                if (pass == 0 ? slot.item == null || !slot.item.identity.equals(operation.item.identity)
                        : slot.item != null) { continue; }
                int room = Math.min(slot.slotLimit, operation.item.stackLimit) - slot.count;
                int moved = (int) Math.min(remaining, room);
                if (moved > 0) {
                    slots.set(index, new Slot(operation.item, slot.count + moved, slot.slotLimit, slot.reserved));
                    remaining -= moved;
                }
            }
        }
        return remaining == 0 ? null : "INSUFFICIENT_CAPACITY";
    }

    private static String remove(List<Slot> slots, Operation operation) {
        if (operation.slot >= slots.size()) { return "INVALID_SOURCE_SLOT"; }
        Slot slot = slots.get(operation.slot);
        if (slot.item == null || !slot.item.identity.equals(operation.item.identity)) { return "SOURCE_ITEM_CHANGED"; }
        if (operation.count > slot.count - slot.reserved) { return "INSUFFICIENT_UNRESERVED_ITEMS"; }
        int count = slot.count - (int) operation.count;
        slots.set(operation.slot, count == 0 ? Slot.empty(slot.slotLimit)
                : new Slot(slot.item, count, slot.slotLimit, slot.reserved));
        return null;
    }

    private static int occupied(List<Slot> slots) {
        int count = 0;
        for (Slot slot : slots) { if (slot.item != null) { count++; } }
        return count;
    }
}
