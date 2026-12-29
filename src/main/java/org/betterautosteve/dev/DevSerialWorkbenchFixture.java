package org.betterautosteve.dev;

import org.betterautosteve.client.PlayerInventoryReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 固定串行工作台验收夹具；持久一次性许可由外层隔离门负责。 */
public final class DevSerialWorkbenchFixture {
    // 只准备真实NEI控制器树的七种叶料；抽屉中间品必须由A工作台真实加工，绝不预种。
    private static final Material[] MATERIALS = {
        new Material("minecraft", "wooden_slab", 0, 8), new Material("minecraft", "chest", 0, 1),
        new Material("gregtech", "gt.metaitem.01", 17306, 2),
        new Material("ProjRed|Integration", "projectred.integration.gate", 26, 2),
        new Material("gregtech", "gt.metaitem.01", 17804, 2), new Material("dreamcraft", "CircuitMV", 0, 1),
        new Material("gregtech", "gt.metaitem.01", 17500, 1)
    };
    private static final int[][] NEIGHBORS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private final Access access;
    private boolean attempted;
    public DevSerialWorkbenchFixture() { this(new ReflectiveAccess()); }
    DevSerialWorkbenchFixture(Access access) {
        if (access == null) { throw new IllegalArgumentException("缺少串行夹具接口"); }
        this.access = access;
    }
    public synchronized Map<String, Object> prepare(Object player) throws ReflectiveOperationException {
        if (attempted) { throw failure("串行夹具已尝试，不重建、不补种"); }
        attempted = true;
        if (player == null) { throw failure("服务端玩家未就绪"); }
        Object world = access.world(player);
        if (world == null || access.remote(world)) { throw failure("串行夹具只允许服务端世界"); }
        int dimension = access.dimension(world);
        double[] position = access.position(player);
        if (position == null || position.length != 6) { throw failure("玩家位置无效"); }
        position = position.clone();
        for (double value : position) {
            if (Double.isNaN(value) || Double.isInfinite(value) || Math.abs(value) > 29999996) {
                throw failure("玩家位置超出夹具支持范围");
            }
        }
        int baseX = (int) Math.floor(position[0]), y = (int) Math.floor(position[1]), baseZ = (int) Math.floor(position[2]);
        if (y < 1 || y > 254) { throw failure("玩家高度无法安全准备夹具"); }
        List<int[]> selected = new ArrayList<int[]>();
        // 只读选择齐三处再首写；固定49个平层候选，不强加载、不定位或清障。
        for (int dx = -3; dx <= 3 && selected.size() < 3; dx++) {
            for (int dz = -3; dz <= 3 && selected.size() < 3; dz++) {
                int x = baseX + dx, z = baseZ + dz;
                if ((dx == 0 && dz == 0) || edge(x) || edge(z)
                        || squared(x + 0.5 - position[3], y + 0.5 - position[4], z + 0.5 - position[5]) > 12.25) { continue; }
                if (safe(world, x, y, z, selected.isEmpty())) { selected.add(new int[] {x, y, z}); }
            }
        }
        if (selected.size() != 3) { throw failure("附近没有三处安全已加载空气位置；不重试不清障"); }
        if (access.world(player) != world || access.dimension(world) != dimension
                || !Arrays.equals(position, access.position(player))) { throw failure("候选选择后玩家或世界变化，未创建夹具"); }
        for (int index = 0; index < 3; index++) {
            int[] point = selected.get(index);
            if (!safe(world, point[0], point[1], point[2], index == 0)) { throw failure("候选位置已变化，未开始放置"); }
        }
        for (int index = 0; index < 3; index++) {
            int[] point = selected.get(index);
            if (!safe(world, point[0], point[1], point[2], index == 0)) { throw failure("放置前位置变化；保留部分现场不补建"); }
            boolean placed = index == 0 ? access.placeChest(world, point[0], point[1], point[2])
                    : access.placeWorkbench(world, point[0], point[1], point[2]);
            if (!placed) { throw failure("固定方块放置失败；保留部分现场不补建"); }
            if (index > 0 && (!access.exists(world, point[0], point[1], point[2])
                    || !access.workbench(world, point[0], point[1], point[2]))) { throw failure("工作台读回不符；不重建"); }
        }
        int[] source = selected.get(0);
        Object chest = existingChest(world, source);
        for (int slot = 0; slot < 27; slot++) {
            if (!matches(access.stack(chest, slot), null, 0)) { throw failure("新箱不是27槽全空，未覆盖原物品"); }
        }
        if (existingChest(world, source) != chest) { throw failure("种料前箱物理对象改变，未覆盖"); }
        for (int slot = 0; slot < MATERIALS.length; slot++) {
            // 方块或库存回调可能改变下一槽；不覆盖首轮空箱观察之后出现的物品。
            if (existingChest(world, source) != chest || !matches(access.stack(chest, slot), null, 0)) {
                throw failure("种料目标已变化；保留部分事实不覆盖");
            }
            access.seed(chest, slot);
        }
        access.dirty(chest);
        List<Map<String, Object>> materials = new ArrayList<Map<String, Object>>();
        for (int slot = 0; slot < 27; slot++) {
            Material expected = slot < MATERIALS.length ? MATERIALS[slot] : null;
            Map<String, Object> observed = access.stack(chest, slot);
            if (!matches(observed, expected == null ? null : expected.identity, expected == null ? 0 : expected.count)) {
                throw failure("固定17叶料或空槽读回不符，保留真实库存不重试");
            }
            if (expected != null) {
                Map<String, Object> material = new LinkedHashMap<String, Object>();
                material.put("slot", slot); material.put("identity", observed.get("identity")); material.put("count", expected.count);
                materials.add(Collections.unmodifiableMap(material));
            }
        }
        if (existingChest(world, source) != chest) { throw failure("最终箱物理对象改变，未报告成功"); }
        for (int index = 1; index < 3; index++) {
            int[] point = selected.get(index);
            if (!access.exists(world, point[0], point[1], point[2])
                    || !access.workbench(world, point[0], point[1], point[2])) { throw failure("最终工作台读回改变，未报告成功"); }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("chest", location(selected.get(0), dimension));
        result.put("benchA", location(selected.get(1), dimension)); result.put("benchB", location(selected.get(2), dimension));
        result.put("all27SlotsVerified", true); result.put("totalMaterialCount", 17);
        result.put("materials", Collections.unmodifiableList(materials));
        result.put("testFixture", true); result.put("serialWorkbenchFixture", true); result.put("observedOn", "server-thread");
        return Collections.unmodifiableMap(result);
    }
    private Object existingChest(Object world, int[] point) throws ReflectiveOperationException {
        if (!access.exists(world, point[0], point[1], point[2]) || !access.chest(world, point[0], point[1], point[2])) {
            throw failure("新箱已卸载或方块改变");
        }
        for (int[] neighbor : NEIGHBORS) {
            if (!access.exists(world, point[0] + neighbor[0], point[1], point[2] + neighbor[1])) { throw failure("新箱邻位未知"); }
        }
        for (int[] neighbor : NEIGHBORS) {
            if (access.chest(world, point[0] + neighbor[0], point[1], point[2] + neighbor[1])) { throw failure("新箱出现邻箱，不接受双箱"); }
        }
        Object chest = access.exactChest(world, point[0], point[1], point[2]);
        if (chest == null) { throw failure("新箱类型或27槽布局不符"); }
        return chest;
    }
    private boolean safe(Object world, int x, int y, int z, boolean chest) throws ReflectiveOperationException {
        if (!access.exists(world, x, y, z) || !access.exists(world, x, y + 1, z) || !access.exists(world, x, y - 1, z)) { return false; }
        if (chest) {
            for (int[] neighbor : NEIGHBORS) {
                if (!access.exists(world, x + neighbor[0], y, z + neighbor[1])) { return false; }
            }
        }
        if (!access.air(world, x, y, z) || !access.air(world, x, y + 1, z) || !access.support(world, x, y - 1, z)) { return false; }
        if (chest) {
            for (int[] neighbor : NEIGHBORS) {
                if (access.chest(world, x + neighbor[0], y, z + neighbor[1])) { return false; }
            }
        }
        return access.entityFree(world, x, y, z);
    }
    private static boolean matches(Map<String, Object> observed, String identity, int count) {
        if (observed == null) { return false; }
        Object actual = observed.get("count");
        return actual instanceof Number && ((Number) actual).longValue() == count
                && (identity == null ? observed.get("identity") == null : identity.equals(observed.get("identity")));
    }
    private static Map<String, Object> location(int[] point, int dimension) {
        Map<String, Object> value = new LinkedHashMap<String, Object>();
        value.put("x", point[0]); value.put("y", point[1]); value.put("z", point[2]); value.put("dimension", dimension);
        return Collections.unmodifiableMap(value);
    }
    private static boolean edge(int value) { int local = Math.floorMod(value, 16); return local == 0 || local == 15; }
    private static double squared(double x, double y, double z) { return x * x + y * y + z * z; }
    private static ReflectiveOperationException failure(String reason) { return new ReflectiveOperationException(reason); }
    private static final class Material {
        final String mod, name, identity;
        final int damage, count;
        Material(String mod, String name, int damage, int count) {
            this.mod = mod; this.name = name; this.damage = damage; this.count = count;
            String registry = mod + ":" + name;
            identity = registry.length() + ":" + registry + ":" + damage + ":null";
        }
    }
    interface Access {
        Object world(Object player) throws ReflectiveOperationException;
        boolean remote(Object world) throws ReflectiveOperationException;
        int dimension(Object world) throws ReflectiveOperationException;
        double[] position(Object player) throws ReflectiveOperationException;
        boolean exists(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean air(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean support(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean entityFree(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean chest(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean placeChest(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean placeWorkbench(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean workbench(Object world, int x, int y, int z) throws ReflectiveOperationException;
        Object exactChest(Object world, int x, int y, int z) throws ReflectiveOperationException;
        Map<String, Object> stack(Object chest, int slot) throws ReflectiveOperationException;
        void seed(Object chest, int slot) throws ReflectiveOperationException;
        void dirty(Object chest) throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        private final DevChestFixture.ReflectiveAccess chest = new DevChestFixture.ReflectiveAccess();
        private final DevWorkbenchFixture.ReflectiveAccess bench = new DevWorkbenchFixture.ReflectiveAccess();
        @Override public Object world(Object player) throws ReflectiveOperationException { return chest.world(player); }
        @Override public boolean remote(Object world) throws ReflectiveOperationException { return chest.remote(world); }
        @Override public int dimension(Object world) throws ReflectiveOperationException { return chest.dimension(world); }
        @Override public double[] position(Object player) throws ReflectiveOperationException { return chest.position(player); }
        @Override public boolean exists(Object world, int x, int y, int z) throws ReflectiveOperationException { return chest.exists(world, x, y, z); }
        @Override public boolean air(Object world, int x, int y, int z) throws ReflectiveOperationException { return chest.air(world, x, y, z); }
        @Override public boolean support(Object world, int x, int y, int z) throws ReflectiveOperationException { return chest.support(world, x, y, z); }
        @Override public boolean entityFree(Object world, int x, int y, int z) throws ReflectiveOperationException { return chest.entityFree(world, x, y, z); }
        @Override public boolean chest(Object world, int x, int y, int z) throws ReflectiveOperationException { return chest.chest(world, x, y, z); }
        @Override public boolean placeChest(Object world, int x, int y, int z) throws ReflectiveOperationException { return chest.place(world, x, y, z); }
        @Override public boolean placeWorkbench(Object world, int x, int y, int z) throws ReflectiveOperationException { return bench.place(world, x, y, z); }
        @Override public boolean workbench(Object world, int x, int y, int z) throws ReflectiveOperationException { return bench.workbench(world, x, y, z); }
        @Override public Object exactChest(Object world, int x, int y, int z) throws ReflectiveOperationException {
            Object tile = chest.exactChest(world, x, y, z);
            return tile != null && ((Number) method(tile.getClass(), new Class<?>[0], "getSizeInventory", "func_70302_i_").invoke(tile)).intValue() == 27 ? tile : null;
        }
        @Override public Map<String, Object> stack(Object chest, int slot) throws ReflectiveOperationException {
            return new PlayerInventoryReader().captureStack(method(chest.getClass(), new Class<?>[] {int.class}, "getStackInSlot", "func_70301_a").invoke(chest, slot));
        }
        @Override public void seed(Object chest, int slot) throws ReflectiveOperationException {
            if (slot < 0 || slot >= MATERIALS.length) { throw failure("固定叶料槽无效"); }
            Material selected = MATERIALS[slot];
            Class<?> stack = Class.forName("net.minecraft.item.ItemStack"), item = Class.forName("net.minecraft.item.Item");
            Object value = Class.forName("cpw.mods.fml.common.registry.GameRegistry").getMethod("findItem", String.class, String.class)
                    .invoke(null, selected.mod, selected.name);
            if (value == null) { throw failure("固定叶料注册项缺失：" + selected.identity); }
            Object material = stack.getConstructor(item, int.class, int.class).newInstance(value, selected.count, selected.damage);
            method(chest.getClass(), new Class<?>[] {int.class, stack}, "setInventorySlotContents", "func_70299_a").invoke(chest, slot, material);
        }
        @Override public void dirty(Object chest) throws ReflectiveOperationException {
            method(chest.getClass(), new Class<?>[0], "markDirty", "func_70296_d").invoke(chest);
        }
        private static Method method(Class<?> type, Class<?>[] parameters, String... names) throws ReflectiveOperationException {
            for (String name : names) {
                try { return type.getMethod(name, parameters); }
                catch (NoSuchMethodException absent) { /* 只尝试本版准确别名。 */ }
            }
            throw failure("串行夹具库存方法缺失");
        }
    }
}
