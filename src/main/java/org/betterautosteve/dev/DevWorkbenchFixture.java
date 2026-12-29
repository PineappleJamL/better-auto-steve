package org.betterautosteve.dev;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/** 隔离开发桥服务端的一次性工作台准备；不搬运材料、不执行产品加工。 */
public final class DevWorkbenchFixture {
    private final Access access;
    private boolean attempted;
    public DevWorkbenchFixture() { this(new ReflectiveAccess()); }
    DevWorkbenchFixture(Access access) { this.access = access; }

    public Map<String, Object> prepare(Object player) throws ReflectiveOperationException {
        return prepare(player, false);
    }
    /** 固定分离场景只放置一次工作台；不定位角色、不取放材料、不执行产品动作。 */
    public Map<String, Object> prepareSeparated(Object player) throws ReflectiveOperationException {
        return prepare(player, true);
    }
    private Map<String, Object> prepare(Object player, boolean separated) throws ReflectiveOperationException {
        if (attempted) { throw failure("工作台夹具已尝试，禁止重复创建"); }
        attempted = true;
        if (player == null) { throw failure("服务端玩家未就绪"); }
        Object world = access.world(player);
        if (world == null || access.remote(world)) { throw failure("夹具只允许服务端世界"); }
        int dimension = access.dimension(world);
        double[] position = access.position(player);
        if (position == null || position.length != 6) { throw failure("玩家位置无效"); }
        for (double value : position) {
            if (Double.isNaN(value) || Double.isInfinite(value) || Math.abs(value) > 30000000) { throw failure("玩家位置超界"); }
        }
        int baseX = (int) Math.floor(position[0]), baseY = (int) Math.floor(position[1]), baseZ = (int) Math.floor(position[2]);
        // 分离场景固定东侧12至14格平层15个候选；附近原场景仍为7×7×3，均不强加载。
        for (int dy = separated ? 0 : -1; dy <= (separated ? 0 : 1); dy++) {
            for (int dx = separated ? 12 : -3; dx <= (separated ? 14 : 3); dx++) {
                for (int dz = separated ? -2 : -3; dz <= (separated ? 2 : 3); dz++) {
                    int x = baseX + dx, y = baseY + dy, z = baseZ + dz;
                    if (y < 1 || y > 254 || (dx == 0 && dz == 0) || edge(x) || edge(z)
                            || Math.abs(x) > 30000000 || Math.abs(z) > 30000000
                            || !separated && squared(x + 0.5 - position[3], y + 0.5 - position[4], z + 0.5 - position[5]) > 12.25) { continue; }
                    if (!safe(world, x, y, z)) { continue; }
                    if (!safe(world, x, y, z)) { throw failure("候选已变化，未创建工作台"); }
                    if (!access.place(world, x, y, z)) { throw failure("工作台放置失败，不重试不删除"); }
                    if (!access.workbench(world, x, y, z)) { throw failure("工作台读回不符，不重试不删除"); }
                    Map<String, Object> result = new LinkedHashMap<String, Object>();
                    result.put("x", x); result.put("y", y); result.put("z", z); result.put("dimension", dimension);
                    result.put("testFixture", true); result.put("workbenchFixture", true); result.put("observedOn", "server");
                    if (separated) { result.put("separatedFixture", true); }
                    return result;
                }
            }
        }
        throw failure(separated ? "分离工作台范围内没有安全已加载空气位置，不挖地不覆盖" : "触及范围内没有安全已加载空气位置，不挖地不覆盖");
    }
    private boolean safe(Object world, int x, int y, int z) throws ReflectiveOperationException {
        if (!access.exists(world, x, y, z) || !access.exists(world, x, y + 1, z) || !access.exists(world, x, y - 1, z)) { return false; }
        return access.air(world, x, y, z) && access.air(world, x, y + 1, z)
                && access.support(world, x, y - 1, z) && access.entityFree(world, x, y, z);
    }
    private static double squared(double x, double y, double z) { return x * x + y * y + z * z; }
    private static boolean edge(int coordinate) { int local = Math.floorMod(coordinate, 16); return local == 0 || local == 15; }
    private static ReflectiveOperationException failure(String reason) { return new ReflectiveOperationException(reason); }

    interface Access {
        Object world(Object player) throws ReflectiveOperationException;
        boolean remote(Object world) throws ReflectiveOperationException;
        int dimension(Object world) throws ReflectiveOperationException;
        double[] position(Object player) throws ReflectiveOperationException;
        boolean exists(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean air(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean support(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean entityFree(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean place(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean workbench(Object world, int x, int y, int z) throws ReflectiveOperationException;
    }
    static final class ReflectiveAccess implements Access {
        @Override public Object world(Object player) throws ReflectiveOperationException {
            if (!Class.forName("net.minecraft.entity.player.EntityPlayerMP").isInstance(player)) { throw failure("需要真实服务端玩家"); }
            return field(player, "worldObj", "field_70170_p");
        }
        @Override public boolean remote(Object world) throws ReflectiveOperationException { return (Boolean) field(world, "isRemote", "field_72995_K"); }
        @Override public int dimension(Object world) throws ReflectiveOperationException {
            return ((Number) field(field(world, "provider", "field_73011_w"), "dimensionId", "field_76574_g")).intValue();
        }
        @Override public double[] position(Object player) throws ReflectiveOperationException {
            double x = ((Number) field(player, "posX", "field_70165_t")).doubleValue();
            double y = ((Number) field(player, "posY", "field_70163_u")).doubleValue();
            double z = ((Number) field(player, "posZ", "field_70161_v")).doubleValue();
            double eye = ((Number) method(player.getClass(), new Class<?>[0], "getEyeHeight", "func_70047_e").invoke(player)).doubleValue();
            return new double[] {x, y, z, x, y + eye, z};
        }
        @Override public boolean exists(Object world, int x, int y, int z) throws ReflectiveOperationException {
            return (Boolean) coords(world, "blockExists", "func_72899_e", x, y, z);
        }
        @Override public boolean air(Object world, int x, int y, int z) throws ReflectiveOperationException {
            return coords(world, "getBlock", "func_147439_a", x, y, z) == block("air", "field_150350_a");
        }
        @Override public boolean support(Object world, int x, int y, int z) throws ReflectiveOperationException {
            Object below = coords(world, "getBlock", "func_147439_a", x, y, z);
            String[][] safe = {{"stone", "field_150348_b"}, {"cobblestone", "field_150347_e"},
                    {"grass", "field_150349_c"}, {"dirt", "field_150346_d"}, {"planks", "field_150344_f"},
                    {"sandstone", "field_150322_A"}, {"bedrock", "field_150357_h"}};
            for (String[] name : safe) { if (below == block(name[0], name[1])) { return true; } }
            return false;
        }
        @Override public boolean entityFree(Object world, int x, int y, int z) throws ReflectiveOperationException {
            Class<?> bounds = Class.forName("net.minecraft.util.AxisAlignedBB");
            Object box = method(bounds, new Class<?>[] {double.class, double.class, double.class, double.class, double.class, double.class},
                    "getBoundingBox", "func_72330_a").invoke(null, (double) x, (double) y, (double) z, x + 1.0, y + 1.0, z + 1.0);
            return (Boolean) method(world.getClass(), new Class<?>[] {bounds}, "checkNoEntityCollision", "func_72855_b").invoke(world, box);
        }
        @Override public boolean place(Object world, int x, int y, int z) throws ReflectiveOperationException {
            Class<?> type = Class.forName("net.minecraft.block.Block");
            return (Boolean) method(world.getClass(), new Class<?>[] {int.class, int.class, int.class, type, int.class, int.class},
                    "setBlock", "func_147465_d").invoke(world, x, y, z, block("crafting_table", "field_150462_ai"), 0, 3);
        }
        @Override public boolean workbench(Object world, int x, int y, int z) throws ReflectiveOperationException {
            return coords(world, "getBlock", "func_147439_a", x, y, z) == block("crafting_table", "field_150462_ai");
        }
        private static Object block(String mcp, String srg) throws ReflectiveOperationException {
            return findField(Class.forName("net.minecraft.init.Blocks"), mcp, srg).get(null);
        }
    }
    private static Object coords(Object target, String mcp, String srg, int x, int y, int z) throws ReflectiveOperationException {
        return method(target.getClass(), new Class<?>[] {int.class, int.class, int.class}, mcp, srg).invoke(target, x, y, z);
    }
    private static Object field(Object target, String... names) throws ReflectiveOperationException { return findField(target.getClass(), names).get(target); }
    private static Field findField(Class<?> type, String... names) throws ReflectiveOperationException {
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            for (String name : names) {
                try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field; }
                catch (NoSuchFieldException absent) { /* 仅尝试精确版本别名。 */ }
            }
        }
        throw failure("夹具字段缺失");
    }
    private static Method method(Class<?> type, Class<?>[] parameters, String... names) throws ReflectiveOperationException {
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            for (String name : names) {
                try { Method method = type.getDeclaredMethod(name, parameters); method.setAccessible(true); return method; }
                catch (NoSuchMethodException absent) { /* 仅尝试精确版本别名。 */ }
            }
        }
        throw failure("夹具方法缺失");
    }
}
