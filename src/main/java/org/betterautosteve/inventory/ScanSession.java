package org.betterautosteve.inventory;

import org.betterautosteve.plan.InventoryReconciler;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 单线程扫描清单；外部世界访问由调用者在正确线程执行，本类只处理纯数据。 */
public final class ScanSession {
    public static final int MAX_INVENTORIES = 128;
    public static final int MAX_SLOTS = 4096;
    public static final int MAX_ROLES = 512;
    public static final int MAX_BATCH = 256;
    private static final int MAX_ROLE_SLOT_REFERENCES = 65536;

    public static final class Context {
        public final String snapshotId;
        public final String worldKey;
        public final long bindingRevision;
        public Context(String snapshotId, String worldKey, long bindingRevision) {
            text(snapshotId); text(worldKey);
            if (bindingRevision < 0) { throw new IllegalArgumentException("绑定版本无效"); }
            this.snapshotId = snapshotId;
            this.worldKey = worldKey;
            this.bindingRevision = bindingRevision;
        }
        private boolean matches(Context other) {
            return other != null && snapshotId.equals(other.snapshotId) && worldKey.equals(other.worldKey)
                    && bindingRevision == other.bindingRevision;
        }
    }

    public static final class InventoryRef {
        public final String id;
        public final int slotCount;
        /** id必须由适配器归一为物理库存身份，不能使用面向或角色别名。 */
        public InventoryRef(String id, int slotCount) {
            text(id);
            if (slotCount < 1 || slotCount > MAX_SLOTS) { throw new IllegalArgumentException("库存槽位规模无效"); }
            this.id = id; this.slotCount = slotCount;
        }
    }

    public static final class RoleBinding {
        public final String role;
        public final String inventoryId;
        public final List<Integer> slots;
        public final boolean usable;
        /** usable表示是否允许当前任务消耗该槽物品；多角色同槽取权限交集。 */
        public RoleBinding(String role, String inventoryId, List<Integer> slots, boolean usable) {
            text(role); text(inventoryId);
            if (slots == null || slots.isEmpty() || slots.size() > MAX_SLOTS) {
                throw new IllegalArgumentException("角色槽位范围无效");
            }
            for (Integer slot : slots) {
                if (slot == null || slot < 0 || slot >= MAX_SLOTS) { throw new IllegalArgumentException("角色槽位无效"); }
            }
            this.role = role; this.inventoryId = inventoryId;
            this.slots = Collections.unmodifiableList(new ArrayList<Integer>(slots));
            this.usable = usable;
        }
    }

    public static final class Work {
        public final String scanId;
        public final long generation;
        public final Context context;
        public final String inventoryId;
        public final int slot;
        private Work(String scanId, long generation, Context context, String inventoryId, int slot) {
            this.scanId = scanId; this.generation = generation; this.context = context;
            this.inventoryId = inventoryId; this.slot = slot;
        }
    }

    public static final class Block {
        public final String inventoryId;
        public final int slot;
        public final InventoryReconciler.ScanStatus status;
        public final boolean inFlight;
        private Block(Entry entry) {
            inventoryId = entry.inventoryId; slot = entry.slot;
            status = entry.status; inFlight = entry.inFlight != null;
        }
    }

    private static final class Entry {
        final String inventoryId;
        final int slot;
        boolean usable;
        InventoryReconciler.ScanStatus status = InventoryReconciler.ScanStatus.UNSCANNED;
        String itemKey;
        long count;
        Work inFlight;
        Entry(String inventoryId, int slot, boolean usable) {
            this.inventoryId = inventoryId; this.slot = slot; this.usable = usable;
        }
        void reset() {
            status = InventoryReconciler.ScanStatus.UNSCANNED;
            itemKey = null; count = 0L; inFlight = null;
        }
    }

    private final String scanId = UUID.randomUUID().toString();
    private final Map<String, Map<Integer, Entry>> required = new LinkedHashMap<String, Map<Integer, Entry>>();
    private final List<Entry> entries = new ArrayList<Entry>();
    private Context context;
    private long generation;

    public ScanSession(Context context, List<InventoryRef> inventories, List<RoleBinding> roles) {
        if (context == null || inventories == null || inventories.isEmpty() || inventories.size() > MAX_INVENTORIES
                || roles == null || roles.isEmpty() || roles.size() > MAX_ROLES) {
            throw new IllegalArgumentException("扫描配置缺失或超出规模上限");
        }
        this.context = context;
        Map<String, InventoryRef> refs = new LinkedHashMap<String, InventoryRef>();
        for (InventoryRef ref : inventories) {
            if (ref == null) { throw new IllegalArgumentException("缺失库存引用"); }
            InventoryRef previous = refs.put(ref.id, ref);
            if (previous != null && previous.slotCount != ref.slotCount) {
                throw new IllegalArgumentException("同物理库存槽位数量冲突");
            }
        }
        int references = 0;
        for (RoleBinding binding : roles) {
            if (binding == null || !refs.containsKey(binding.inventoryId)) {
                throw new IllegalArgumentException("角色引用未配置的库存");
            }
            references += binding.slots.size();
            if (references > MAX_ROLE_SLOT_REFERENCES) { throw new IllegalArgumentException("角色槽位引用总数超限"); }
            Map<Integer, Entry> slots = required.get(binding.inventoryId);
            if (slots == null) { slots = new LinkedHashMap<Integer, Entry>(); required.put(binding.inventoryId, slots); }
            for (Integer slot : binding.slots) {
                if (slot >= refs.get(binding.inventoryId).slotCount) { throw new IllegalArgumentException("槽位超出库存范围"); }
                Entry entry = slots.get(slot);
                if (entry == null) {
                    if (entries.size() >= MAX_SLOTS) { throw new IllegalArgumentException("物理槽位清单超限"); }
                    entry = new Entry(binding.inventoryId, slot, binding.usable);
                    slots.put(slot, entry); entries.add(entry);
                } else { entry.usable &= binding.usable; }
            }
        }
        if (required.size() != refs.size()) { throw new IllegalArgumentException("配置库存缺少明确槽位范围"); }
    }

    public String scanId() { return scanId; }
    public long generation() { return generation; }
    public Context context() { return context; }

    /** 每次仅派发给定预算的槽位；已派发槽位必须先明确回填结果。 */
    public List<Work> nextBatch(int budget) {
        if (budget < 1 || budget > MAX_BATCH) { throw new IllegalArgumentException("扫描批次预算无效"); }
        List<Work> work = new ArrayList<Work>();
        for (Entry entry : entries) {
            if (work.size() == budget) { break; }
            if (entry.status != InventoryReconciler.ScanStatus.UNSCANNED || entry.inFlight != null) { continue; }
            entry.inFlight = new Work(scanId, generation, context, entry.inventoryId, entry.slot);
            work.add(entry.inFlight);
        }
        return Collections.unmodifiableList(work);
    }

    /** 只接受本次派发令牌；旧代次、其他任务或同代次旧重试结果均不能覆盖当前观察。 */
    public boolean accept(Work work, InventoryReconciler.ScanStatus status, String itemKey, long count) {
        if (work == null || !scanId.equals(work.scanId) || generation != work.generation || !context.matches(work.context)) {
            return false;
        }
        Map<Integer, Entry> inventory = required.get(work.inventoryId);
        Entry entry = inventory == null ? null : inventory.get(work.slot);
        if (entry == null || entry.inFlight != work) { return false; }
        if (status == null || status == InventoryReconciler.ScanStatus.UNSCANNED
                || (status != InventoryReconciler.ScanStatus.SCANNED && (itemKey != null || count != 0L))) {
            throw new IllegalArgumentException("扫描必须回填明确结果；未知库存不能携带推测数量");
        }
        // 复用核对器数据校验；非法结果不得消耗有效在途令牌。
        InventoryReconciler.Slot observed = new InventoryReconciler.Slot(entry.inventoryId, entry.slot,
                generation, status, itemKey, count, entry.usable);
        entry.status = observed.status; entry.itemKey = observed.itemKey; entry.count = observed.count;
        entry.inFlight = null;
        return true;
    }

    /** 未加载、不可达或失败的结果需调用者决定何时重试，不在批次轮询中自动反复扫描。 */
    public void retryUnready() {
        for (Entry entry : entries) {
            if (entry.status != InventoryReconciler.ScanStatus.SCANNED && entry.inFlight == null) { entry.reset(); }
        }
    }

    /** 仅同上下文的现场观察失效；任务、世界或绑定版本变化必须建立新清单会话。 */
    public void invalidate(Context replacement) {
        if (!context.matches(replacement)) {
            throw new IllegalArgumentException("任务、世界或绑定已改变，必须建立新的扫描清单");
        }
        if (generation == Long.MAX_VALUE) { throw new IllegalStateException("扫描代次已耗尽，必须建立新会话"); }
        generation++;
        context = replacement;
        for (Entry entry : entries) { entry.reset(); }
    }

    public boolean complete() { return block() == null; }
    public Block block() {
        for (Entry entry : entries) {
            if (entry.status != InventoryReconciler.ScanStatus.SCANNED) { return new Block(entry); }
        }
        return null;
    }

    /** 完整清单始终包含尚未观察的槽，防止调用方误把缺失观察当成空库存。 */
    public List<InventoryReconciler.Slot> observations() {
        List<InventoryReconciler.Slot> result = new ArrayList<InventoryReconciler.Slot>(entries.size());
        for (Entry entry : entries) {
            result.add(new InventoryReconciler.Slot(entry.inventoryId, entry.slot, generation,
                    entry.status, entry.itemKey, entry.count, entry.usable));
        }
        return Collections.unmodifiableList(result);
    }

    private static void text(String value) {
        if (value == null || value.isEmpty() || value.length() > 1024) { throw new IllegalArgumentException("扫描身份无效"); }
    }
}
