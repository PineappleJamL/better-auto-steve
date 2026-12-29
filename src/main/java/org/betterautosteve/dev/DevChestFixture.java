package org.betterautosteve.dev;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 仅供DevBridge严格隔离门控后的ServerTick创建验收夹具，绝不是产品物流取放。
 * 不允许外部坐标或物品参数；不挖地、不覆盖、不自动删除可能已被玩家修改的箱。
 */
public final class DevChestFixture {
    private static final int[][] NEIGHBORS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private final Access access;
    public DevChestFixture() { this(new ReflectiveAccess()); }
    DevChestFixture(Access access) { this.access = access; }

    public Map<String, Object> prepare(Object serverPlayer) throws ReflectiveOperationException {
        if (serverPlayer == null) { throw failure("服务端玩家未就绪"); }
        Object world = access.world(serverPlayer);
        if (world == null || access.remote(world)) { throw failure("夹具只允许服务端世界"); }
        int dimension = access.dimension(world);
        double[] position = access.position(serverPlayer);
        if (position == null || position.length != 6) { throw failure("玩家位置无效"); }
        for (double value : position) {
            if (Double.isNaN(value) || Double.isInfinite(value) || Math.abs(value) > 30000000) {
                throw failure("玩家位置超出支持范围");
            }
        }
        int baseX = (int) Math.floor(position[0]);
        int baseY = (int) Math.floor(position[1]);
        int baseZ = (int) Math.floor(position[2]);
        // 固定7×7×3搜索，不访问或强制加载候选范围以外的区块。
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    int x = baseX + dx; int y = baseY + dy; int z = baseZ + dz;
                    if (y < 1 || y > 254 || (dx == 0 && dz == 0)
                            || chunkEdge(x) || chunkEdge(z)
                            || distance(x + 0.5 - position[3], y + 0.5 - position[4], z + 0.5 - position[5]) > 12.25) {
                        continue;
                    }
                    if (!safe(world, x, y, z)) { continue; }
                    // 保留同区块四邻避免后续开箱跨区块；视线仍由真实开箱动作确认，失败不自动重建。
                    // ServerTick同线程中放置前复核，不以旧候选扫描覆盖任何已有块。
                    if (!safe(world, x, y, z)) { throw failure("候选位置已变化，未创建夹具"); }
                    if (!access.place(world, x, y, z)) { throw failure("新箱放置失败，未继续创建其他箱"); }
                    Object chest = access.exactChest(world, x, y, z);
                    if (chest == null || !access.empty(chest)) { throw failure("新箱类型或空库存未确认；未种料且不自动删箱"); }
                    access.seed(chest, 12);
                    if (!access.verifySeed(chest, 12)) { throw failure("种料读回不符；未确认夹具成功且不自动删箱"); }
                    Map<String, Object> result = new LinkedHashMap<String, Object>();
                    result.put("x", x); result.put("y", y); result.put("z", z);
                    result.put("dimension", dimension);
                    result.put("seedItem", "minecraft:cobblestone"); result.put("count", 12);
                    result.put("testFixture", true);
                    return result;
                }
            }
        }
        throw failure("玩家触及范围内没有已加载的安全空位置；未挖地或覆盖方块");
    }

    private boolean safe(Object world, int x, int y, int z) throws ReflectiveOperationException {
        if (!access.exists(world, x, y, z) || !access.exists(world, x, y + 1, z)
                || !access.exists(world, x, y - 1, z)) { return false; }
        for (int[] neighbor : NEIGHBORS) {
            if (!access.exists(world, x + neighbor[0], y, z + neighbor[1])) { return false; }
        }
        if (!access.air(world, x, y, z) || !access.air(world, x, y + 1, z)
                || !access.support(world, x, y - 1, z)) { return false; }
        for (int[] neighbor : NEIGHBORS) {
            if (access.chest(world, x + neighbor[0], y, z + neighbor[1])) { return false; }
        }
        // 全块包围盒比原版箱体更保守，防玩家跨块站位或其他实体被新箱卡住。
        return access.entityFree(world, x, y, z);
    }
    private static double distance(double x, double y, double z) { return x * x + y * y + z * z; }
    private static boolean chunkEdge(int coordinate) {
        int local = Math.floorMod(coordinate, 16);
        return local == 0 || local == 15;
    }
    private static ReflectiveOperationException failure(String reason) { return new ReflectiveOperationException(reason); }

    interface Access {
        Object world(Object player) throws ReflectiveOperationException;
        boolean remote(Object world) throws ReflectiveOperationException;
        double[] position(Object player) throws ReflectiveOperationException;
        int dimension(Object world) throws ReflectiveOperationException;
        boolean exists(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean air(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean support(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean chest(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean entityFree(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean place(Object world, int x, int y, int z) throws ReflectiveOperationException;
        Object exactChest(Object world, int x, int y, int z) throws ReflectiveOperationException;
        boolean empty(Object chest) throws ReflectiveOperationException;
        void seed(Object chest, int count) throws ReflectiveOperationException;
        boolean verifySeed(Object chest, int count) throws ReflectiveOperationException;
    }

    static final class ReflectiveAccess implements Access {
        @Override public Object world(Object player) throws ReflectiveOperationException {
            Class<?> serverPlayer = Class.forName("net.minecraft.entity.player.EntityPlayerMP");
            if (!serverPlayer.isInstance(player)) { throw failure("需要真实服务端玩家"); }
            return field(player, "worldObj", "field_70170_p");
        }
        @Override public boolean remote(Object world) throws ReflectiveOperationException {
            return (Boolean) field(world, "isRemote", "field_72995_K");
        }
        @Override public double[] position(Object player) throws ReflectiveOperationException {
            double x = ((Number) field(player, "posX", "field_70165_t")).doubleValue();
            double y = ((Number) field(player, "posY", "field_70163_u")).doubleValue();
            double z = ((Number) field(player, "posZ", "field_70161_v")).doubleValue();
            double eye = ((Number) method(player.getClass(), new Class<?>[0], "getEyeHeight", "func_70047_e")
                    .invoke(player)).doubleValue();
            return new double[] {x, y, z, x, y + eye, z};
        }
        @Override public int dimension(Object world) throws ReflectiveOperationException {
            return ((Number) field(field(world, "provider", "field_73011_w"), "dimensionId", "field_76574_g")).intValue();
        }
        @Override public boolean exists(Object world, int x, int y, int z) throws ReflectiveOperationException {
            return (Boolean) coords(world, "blockExists", "func_72899_e", x, y, z);
        }
        @Override public boolean air(Object world, int x, int y, int z) throws ReflectiveOperationException {
            // 仅原版空气方块可被替换，不把模组的可替换植被或isAir扩展视为新空气。
            return coords(world, "getBlock", "func_147439_a", x, y, z) == block("air", "field_150350_a");
        }
        @Override public boolean support(Object world, int x, int y, int z) throws ReflectiveOperationException {
            Object below = coords(world, "getBlock", "func_147439_a", x, y, z);
            // 安全白名单刻意保守：不在仙人掌、岩浆、机器或未验证模组方块上建夹具。
            String[][] safe = {{"stone", "field_150348_b"}, {"cobblestone", "field_150347_e"},
                    {"grass", "field_150349_c"}, {"dirt", "field_150346_d"}, {"planks", "field_150344_f"},
                    {"sandstone", "field_150322_A"}, {"bedrock", "field_150357_h"}};
            for (String[] name : safe) { if (below == block(name[0], name[1])) { return true; } }
            return false;
        }
        @Override public boolean chest(Object world, int x, int y, int z) throws ReflectiveOperationException {
            return Class.forName("net.minecraft.block.BlockChest").isInstance(coords(world, "getBlock", "func_147439_a", x, y, z));
        }
        @Override public boolean entityFree(Object world, int x, int y, int z) throws ReflectiveOperationException {
            Class<?> bounds = Class.forName("net.minecraft.util.AxisAlignedBB");
            Object box = method(bounds, new Class<?>[] {double.class, double.class, double.class,
                    double.class, double.class, double.class}, "getBoundingBox", "func_72330_a")
                    .invoke(null, (double) x, (double) y, (double) z, x + 1.0, y + 1.0, z + 1.0);
            return (Boolean) method(world.getClass(), new Class<?>[] {bounds}, "checkNoEntityCollision", "func_72855_b")
                    .invoke(world, box);
        }
        @Override public boolean place(Object world, int x, int y, int z) throws ReflectiveOperationException {
            Class<?> type = Class.forName("net.minecraft.block.Block");
            return (Boolean) method(world.getClass(), new Class<?>[] {int.class, int.class, int.class, type, int.class, int.class},
                    "setBlock", "func_147465_d").invoke(world, x, y, z, block("chest", "field_150486_ae"), 0, 3);
        }
        @Override public Object exactChest(Object world, int x, int y, int z) throws ReflectiveOperationException {
            Object tile = coords(world, "getTileEntity", "func_147438_o", x, y, z);
            return tile != null && tile.getClass() == Class.forName("net.minecraft.tileentity.TileEntityChest") ? tile : null;
        }
        @Override public boolean empty(Object chest) throws ReflectiveOperationException {
            int size = ((Number) method(chest.getClass(), new Class<?>[0], "getSizeInventory", "func_70302_i_").invoke(chest)).intValue();
            if (size != 27) { return false; }
            Method slot = method(chest.getClass(), new Class<?>[] {int.class}, "getStackInSlot", "func_70301_a");
            for (int index = 0; index < 27; index++) { if (slot.invoke(chest, index) != null) { return false; } }
            return true;
        }
        @Override public void seed(Object chest, int count) throws ReflectiveOperationException {
            Class<?> stack = Class.forName("net.minecraft.item.ItemStack");
            Class<?> block = Class.forName("net.minecraft.block.Block");
            Object cobble = stack.getConstructor(block, int.class, int.class)
                    .newInstance(block("cobblestone", "field_150347_e"), count, 0);
            method(chest.getClass(), new Class<?>[] {int.class, stack}, "setInventorySlotContents", "func_70299_a")
                    .invoke(chest, 0, cobble);
        }
        @Override public boolean verifySeed(Object chest, int count) throws ReflectiveOperationException {
            int size = ((Number) method(chest.getClass(), new Class<?>[0], "getSizeInventory", "func_70302_i_")
                    .invoke(chest)).intValue();
            if (size != 27) { return false; }
            Method slot = method(chest.getClass(), new Class<?>[] {int.class}, "getStackInSlot", "func_70301_a");
            Object seed = slot.invoke(chest, 0);
            Class<?> stack = Class.forName("net.minecraft.item.ItemStack");
            if (seed == null || seed.getClass() != stack
                    || ((Number) field(seed, "stackSize", "field_77994_a")).intValue() != count
                    || ((Number) method(stack, new Class<?>[0], "getItemDamage", "func_77960_j").invoke(seed)).intValue() != 0
                    || method(stack, new Class<?>[0], "getTagCompound", "func_77978_p").invoke(seed) != null) { return false; }
            Object item = method(stack, new Class<?>[0], "getItem", "func_77973_b").invoke(seed);
            Class<?> itemClass = Class.forName("net.minecraft.item.Item");
            Object expected = method(itemClass, new Class<?>[] {Class.forName("net.minecraft.block.Block")},
                    "getItemFromBlock", "func_150898_a").invoke(null, block("cobblestone", "field_150347_e"));
            if (item != expected) { return false; }
            for (int index = 1; index < 27; index++) { if (slot.invoke(chest, index) != null) { return false; } }
            return true;
        }
        private Object block(String mcp, String srg) throws ReflectiveOperationException {
            return staticField(Class.forName("net.minecraft.init.Blocks"), mcp, srg);
        }
    }

    private static Object coords(Object target, String mcp, String srg, int x, int y, int z) throws ReflectiveOperationException {
        return method(target.getClass(), new Class<?>[] {int.class, int.class, int.class}, mcp, srg).invoke(target, x, y, z);
    }
    private static Object field(Object target, String... names) throws ReflectiveOperationException {
        return findField(target.getClass(), names).get(target);
    }
    private static Object staticField(Class<?> type, String... names) throws ReflectiveOperationException {
        return findField(type, names).get(null);
    }
    private static Field findField(Class<?> type, String... names) throws ReflectiveOperationException {
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            for (String name : names) {
                try { Field found = type.getDeclaredField(name); found.setAccessible(true); return found; }
                catch (NoSuchFieldException absent) { /* 尝试已知版本别名。 */ }
            }
        }
        throw failure("夹具字段缺失");
    }
    private static Method method(Class<?> type, Class<?>[] parameters, String... names) throws ReflectiveOperationException {
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            for (String name : names) {
                try { Method found = type.getDeclaredMethod(name, parameters); found.setAccessible(true); return found; }
                catch (NoSuchMethodException absent) { /* 尝试已知版本别名。 */ }
            }
        }
        throw failure("夹具方法缺失");
    }
}
