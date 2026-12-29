package org.betterautosteve.plan;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 当前步骤的纯数据库存核对；结果只描述缺口，不授权实际取放。 */
public final class InventoryReconciler {
    public enum ScanStatus { SCANNED, UNLOADED, UNREACHABLE, UNSCANNED, FAILED }
    public enum Processing { CLEAR, CONFIRMED_IN_FLIGHT, UNKNOWN }
    public enum Status {
        READY, MISSING_MATERIALS, SCAN_REQUIRED, STALE_OBSERVATION,
        CONFLICTING_OBSERVATION, BASELINE_REQUIRED, WAITING_PROCESS, PROCESS_UNKNOWN
    }

    public static final class Slot {
        public final String inventoryId;
        public final int slot;
        public final long generation;
        public final ScanStatus status;
        public final String itemKey;
        public final long count;
        public final boolean usable;

        /** inventoryId 必须已将双箱、侧面访问等别名归一为同一物理库存。 */
        public Slot(String inventoryId, int slot, long generation, ScanStatus status,
                String itemKey, long count, boolean usable) {
            text(inventoryId);
            if (slot < 0 || slot >= 4096 || generation < 0 || status == null || count < 0
                    || (count > 0 && itemKey == null) || (itemKey != null && count == 0)) {
                throw new IllegalArgumentException("无效库存观察");
            }
            if (itemKey != null) { text(itemKey); }
            this.inventoryId = inventoryId;
            this.slot = slot;
            this.generation = generation;
            this.status = status;
            this.itemKey = itemKey;
            this.count = count;
            this.usable = usable;
        }

        private boolean same(Slot other) {
            return generation == other.generation && status == other.status && count == other.count
                    && usable == other.usable && Objects.equals(itemKey, other.itemKey);
        }
    }

    public static final class Result {
        public final Status status;
        public final Map<String, Long> available;
        public final Map<String, Long> missing;
        public final Slot blockedObservation;

        private Result(Status status, Map<String, Long> available, Map<String, Long> missing, Slot blockedObservation) {
            this.status = status;
            this.available = Collections.unmodifiableMap(new LinkedHashMap<String, Long>(available));
            this.missing = Collections.unmodifiableMap(new LinkedHashMap<String, Long>(missing));
            this.blockedObservation = blockedObservation;
        }
    }

    private InventoryReconciler() {}

    /**
     * grossDemand 仅接受已验证为抵扣前、按完整物品身份聚合的当前步骤需求。
     * 扫描层必须提交全部配置范围的观察，未扫描的条目也要提交明确状态，不得省略。
     * 物品身份包含注册名、耐久和规范化 NBT；可用量应已排除其他步骤的预留。
     */
    public static Result reconcile(Map<String, Long> grossDemand, List<Slot> observations,
            long expectedGeneration, boolean importedNetOfInventory, Processing processing) {
        if (grossDemand == null || grossDemand.size() > 512 || observations == null
                || observations.size() > 4096 || expectedGeneration < 0 || processing == null) {
            throw new IllegalArgumentException("核对输入超出边界");
        }
        Map<String, Long> demand = new LinkedHashMap<String, Long>();
        for (Map.Entry<String, Long> entry : grossDemand.entrySet()) {
            text(entry.getKey());
            if (entry.getValue() == null || entry.getValue() < 0) {
                throw new IllegalArgumentException("无效需求量");
            }
            demand.put(entry.getKey(), entry.getValue());
        }
        Map<String, Map<Integer, Slot>> physical = new LinkedHashMap<String, Map<Integer, Slot>>();
        Map<String, Long> available = new LinkedHashMap<String, Long>();
        for (Slot observation : observations) {
            if (observation == null) { throw new IllegalArgumentException("缺失观察"); }
            if (observation.generation != expectedGeneration) { return blocked(Status.STALE_OBSERVATION, observation); }
            if (observation.status != ScanStatus.SCANNED) { return blocked(Status.SCAN_REQUIRED, observation); }
            Map<Integer, Slot> slots = physical.get(observation.inventoryId);
            if (slots == null) {
                slots = new LinkedHashMap<Integer, Slot>();
                physical.put(observation.inventoryId, slots);
            }
            Slot previous = slots.put(observation.slot, observation);
            if (previous != null) {
                if (!previous.same(observation)) { return blocked(Status.CONFLICTING_OBSERVATION, observation); }
                continue;
            }
            if (observation.usable && observation.count > 0) {
                Long count = available.get(observation.itemKey);
                try { available.put(observation.itemKey, Math.addExact(count == null ? 0L : count, observation.count)); }
                catch (ArithmeticException overflow) { throw new IllegalArgumentException("库存累计溢出", overflow); }
            }
        }
        // 已扣库存的树需要独立基线适配；不能凭当前扫描重复抵扣。
        if (importedNetOfInventory) { return blocked(Status.BASELINE_REQUIRED); }
        if (processing == Processing.UNKNOWN) { return blocked(Status.PROCESS_UNKNOWN); }
        if (processing == Processing.CONFIRMED_IN_FLIGHT) { return blocked(Status.WAITING_PROCESS); }
        Map<String, Long> missing = new LinkedHashMap<String, Long>();
        for (Map.Entry<String, Long> entry : demand.entrySet()) {
            Long count = available.get(entry.getKey());
            long deficit = entry.getValue() - Math.min(entry.getValue(), count == null ? 0L : count);
            if (deficit > 0) { missing.put(entry.getKey(), deficit); }
        }
        return new Result(missing.isEmpty() ? Status.READY : Status.MISSING_MATERIALS, available, missing, null);
    }

    private static Result blocked(Status status) {
        return blocked(status, null);
    }

    private static Result blocked(Status status, Slot observation) {
        return new Result(status, Collections.<String, Long>emptyMap(), Collections.<String, Long>emptyMap(), observation);
    }

    private static void text(String value) {
        if (value == null || value.isEmpty() || value.length() > 65536) {
            throw new IllegalArgumentException("无效库存或物品身份");
        }
    }
}
