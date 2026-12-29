package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/** 仅向当次服务端创建且已校验身份的开发夹具发送一次正常右键，不确认窗口成功打开。 */
public final class ChestOpenAction {
    private final Access access;
    public ChestOpenAction() { this(new ReflectiveAccess()); }
    ChestOpenAction(Access access) { this.access = access; }

    /** fixture仅允许由DevActions保留的当次服务端结果提供，禁止将外部请求参数当作坐标。 */
    public Map<String, Object> open(Object player, Object world, Object minecraft, Map<String, Object> fixture)
            throws ReflectiveOperationException {
        if (player == null || world == null || minecraft == null || fixture == null
                || !Boolean.TRUE.equals(fixture.get("testFixture"))) { throw failure("玩家、世界或当次夹具未就绪"); }
        int x = integer(fixture.get("x")); int y = integer(fixture.get("y")); int z = integer(fixture.get("z"));
        int dimension = integer(fixture.get("dimension"));
        if (Math.abs((long) x) > 30000000 || Math.abs((long) z) > 30000000 || y < 1 || y > 254
                || access.dimension(world) != dimension) { throw failure("夹具维度或坐标无效"); }
        // 原版箱激活还会检查水平邻箱及上方；边界箱可能间接访问相邻区块，开发工具保守拒绝。
        if ((x & 15) == 0 || (x & 15) == 15 || (z & 15) == 0 || (z & 15) == 15) {
            throw failure("夹具箱位于区块边界，拒绝可能跨区块的激活");
        }
        if (!access.exists(world, x, y, z)) { throw failure("夹具区块未加载"); }
        if (!access.exists(world, x - 1, y, z) || !access.exists(world, x + 1, y, z)
                || !access.exists(world, x, y, z - 1) || !access.exists(world, x, y, z + 1)
                || !access.exists(world, x, y + 1, z)) { throw failure("箱子激活邻域未完整加载"); }
        if (!access.chest(world, x, y, z)) { throw failure("夹具不是原版箱子"); }
        if (access.held(player) || access.cursor(player) || access.otherContainer(player)) {
            throw failure("手持、光标或其他窗口占用，未发送右键");
        }
        double[] eyes = access.eyes(player);
        double reach = access.reach(minecraft);
        if (eyes == null || eyes.length != 3 || !finite(reach) || reach <= 0) { throw failure("触及距离或玩家位置无效"); }
        for (double value : eyes) { if (!finite(value) || Math.abs(value) > 30000000) { throw failure("玩家位置无效"); } }
        double[] center = {x + 0.5, y + 0.5, z + 0.5};
        double dx = center[0] - eyes[0], dy = center[1] - eyes[1], dz = center[2] - eyes[2];
        double limit = Math.min(reach, 3.5);
        if (dx * dx + dy * dy + dz * dz > limit * limit) { throw failure("箱子中心超出保守触及距离"); }
        // 射线经过的短包围盒也只允许已加载方块，避免射线间接触发区块加载。
        for (int bx = (int) Math.floor(Math.min(eyes[0], center[0])); bx <= (int) Math.floor(Math.max(eyes[0], center[0])); bx++) {
            for (int by = (int) Math.floor(Math.min(eyes[1], center[1])); by <= (int) Math.floor(Math.max(eyes[1], center[1])); by++) {
                for (int bz = (int) Math.floor(Math.min(eyes[2], center[2])); bz <= (int) Math.floor(Math.max(eyes[2], center[2])); bz++) {
                    if (!access.exists(world, bx, by, bz)) { throw failure("视线路径包含未加载方块"); }
                }
            }
        }
        Hit hit = access.trace(world, eyes, center);
        if (hit == null || hit.x != x || hit.y != y || hit.z != z || hit.side < 0 || hit.side > 5 || hit.vector == null) {
            throw failure("视线未命中夹具箱子");
        }
        // 不重试、不直接打开GUI、不触碰服务端库存；后续窗口及服务端扫描单独确认。
        boolean accepted = access.click(player, world, minecraft, x, y, z, hit);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("openRequested", true);
        result.put("controllerAccepted", accepted);
        result.put("executable", false);
        result.put("confirmationRequired", "等待客户端窗口及服务端扫描确认，右键返回值不是成功打开证明");
        return result;
    }

    static final class Hit {
        final int x; final int y; final int z; final int side; final Object vector;
        Hit(int x, int y, int z, int side, Object vector) { this.x = x; this.y = y; this.z = z; this.side = side; this.vector = vector; }
    }
    interface Access {
        int dimension(Object world) throws ReflectiveOperationException;
        boolean exists(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean chest(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean held(Object player) throws ReflectiveOperationException;
        boolean cursor(Object player) throws ReflectiveOperationException;
        boolean otherContainer(Object player) throws ReflectiveOperationException;
        double[] eyes(Object player) throws ReflectiveOperationException;
        double reach(Object minecraft) throws ReflectiveOperationException;
        Hit trace(Object world, double[] eyes, double[] center) throws ReflectiveOperationException;
        boolean click(Object player, Object world, Object minecraft, int x, int y, int z, Hit hit) throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        @Override public int dimension(Object world) throws ReflectiveOperationException {
            return ((Number) field(field(world, "provider", "field_73011_w"), "dimensionId", "field_76574_g")).intValue();
        }
        @Override public boolean exists(Object world, int x, int y, int z) throws ReflectiveOperationException {
            return (Boolean) call(world, new String[] {"blockExists", "func_72899_e"}, new Class<?>[] {int.class, int.class, int.class}, x, y, z);
        }
        @Override public boolean chest(Object world, int x, int y, int z) throws ReflectiveOperationException {
            Object tile = call(world, new String[] {"getTileEntity", "func_147438_o"}, new Class<?>[] {int.class, int.class, int.class}, x, y, z);
            return tile != null && tile.getClass().getName().equals("net.minecraft.tileentity.TileEntityChest");
        }
        @Override public boolean held(Object player) throws ReflectiveOperationException {
            return call(player, new String[] {"getHeldItem", "func_70694_bm"}, new Class<?>[0]) != null;
        }
        @Override public boolean cursor(Object player) throws ReflectiveOperationException {
            return call(field(player, "inventory", "field_71071_by"), new String[] {"getItemStack", "func_70445_o"}, new Class<?>[0]) != null;
        }
        @Override public boolean otherContainer(Object player) throws ReflectiveOperationException {
            return field(player, "openContainer", "field_71070_bA") != field(player, "inventoryContainer", "field_71069_bz");
        }
        @Override public double[] eyes(Object player) throws ReflectiveOperationException {
            return new double[] {number(field(player, "posX", "field_70165_t")),
                    number(field(player, "posY", "field_70163_u")) + number(call(player, new String[] {"getEyeHeight", "func_70047_e"}, new Class<?>[0])),
                    number(field(player, "posZ", "field_70161_v"))};
        }
        @Override public double reach(Object minecraft) throws ReflectiveOperationException {
            return number(call(field(minecraft, "playerController", "field_71442_b"),
                    new String[] {"getBlockReachDistance", "func_78757_d"}, new Class<?>[0]));
        }
        @Override public Hit trace(Object world, double[] eyes, double[] center) throws ReflectiveOperationException {
            ClassLoader loader = world.getClass().getClassLoader();
            Class<?> vec = Class.forName("net.minecraft.util.Vec3", false, loader);
            Object from = staticCall(vec, new String[] {"createVectorHelper", "func_72443_a"}, eyes);
            Object to = staticCall(vec, new String[] {"createVectorHelper", "func_72443_a"}, center);
            Object hit = call(world, new String[] {"rayTraceBlocks", "func_72933_a"}, new Class<?>[] {vec, vec}, from, to);
            if (hit == null || !"BLOCK".equals(String.valueOf(field(hit, "typeOfHit", "field_72313_a")))) { return null; }
            return new Hit(((Number) field(hit, "blockX", "field_72311_b")).intValue(),
                    ((Number) field(hit, "blockY", "field_72312_c")).intValue(), ((Number) field(hit, "blockZ", "field_72309_d")).intValue(),
                    ((Number) field(hit, "sideHit", "field_72310_e")).intValue(), field(hit, "hitVec", "field_72307_f"));
        }
        @Override public boolean click(Object player, Object world, Object minecraft, int x, int y, int z, Hit hit)
                throws ReflectiveOperationException {
            ClassLoader loader = player.getClass().getClassLoader();
            Class<?> playerType = Class.forName("net.minecraft.entity.player.EntityPlayer", false, loader);
            Class<?> worldType = Class.forName("net.minecraft.world.World", false, loader);
            Class<?> stackType = Class.forName("net.minecraft.item.ItemStack", false, loader);
            Class<?> vec = Class.forName("net.minecraft.util.Vec3", false, loader);
            return (Boolean) call(field(minecraft, "playerController", "field_71442_b"),
                    new String[] {"onPlayerRightClick", "func_78760_a"},
                    new Class<?>[] {playerType, worldType, stackType, int.class, int.class, int.class, int.class, vec},
                    player, world, null, x, y, z, hit.side, hit.vector);
        }
    }
    private static Object staticCall(Class<?> type, String[] names, double[] values) throws ReflectiveOperationException {
        for (String name : names) {
            try { return type.getMethod(name, double.class, double.class, double.class).invoke(null, values[0], values[1], values[2]); }
            catch (NoSuchMethodException ignored) { /* 尝试另一套MCP/SRG名称。 */ }
        }
        throw new NoSuchMethodException(names[0]);
    }
    private static Object field(Object owner, String... names) throws ReflectiveOperationException {
        if (owner == null) { throw failure("字段所属对象未就绪"); }
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            for (String name : names) {
                try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(owner); }
                catch (NoSuchFieldException ignored) { /* 检查父类及另一套映射。 */ }
            }
        }
        throw new NoSuchFieldException(names[0]);
    }
    private static Object call(Object owner, String[] names, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        if (owner == null) { throw failure("方法所属对象未就绪"); }
        for (String name : names) {
            try { Method method = owner.getClass().getMethod(name, types); return method.invoke(owner, args); }
            catch (NoSuchMethodException ignored) { /* 尝试另一套MCP/SRG名称。 */ }
        }
        throw new NoSuchMethodException(names[0]);
    }
    private static int integer(Object value) throws ReflectiveOperationException {
        if (!(value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte)) { throw failure("坐标不是整数"); }
        long integer = ((Number) value).longValue();
        if (integer < Integer.MIN_VALUE || integer > Integer.MAX_VALUE) { throw failure("坐标越界"); } return (int) integer;
    }
    private static double number(Object value) throws ReflectiveOperationException {
        if (!(value instanceof Number)) { throw failure("位置不是数值"); } return ((Number) value).doubleValue();
    }
    private static boolean finite(double value) { return !Double.isNaN(value) && !Double.isInfinite(value); }
    private static ReflectiveOperationException failure(String reason) { return new ReflectiveOperationException("开发箱夹具右键被阻断：" + reason); }
}
