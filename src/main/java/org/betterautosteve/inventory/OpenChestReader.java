package org.betterautosteve.inventory;

import org.betterautosteve.client.PlayerInventoryReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 仅在服务端 tick 读取已打开的原版箱子，不打开容器、不取放、不加载区块。 */
public final class OpenChestReader {
    private static final String CONTAINER = "net.minecraft.inventory.ContainerChest";
    private static final String LARGE = "net.minecraft.inventory.InventoryLargeChest";
    private static final String CHEST = "net.minecraft.tileentity.TileEntityChest";
    private final Access injected;

    public OpenChestReader() { injected = null; }
    OpenChestReader(Access access) { injected = access; }

    /**
     * 调用者必须在 ServerTick 上传入当次单人服务端玩家及会话 worldKey。
     * 50ms 是按需开发读取的合作预算，不能抢占第三方调用，不是正式 tick 预算。
     * 所有槽默认不可用于任务；绑定和执行记录须另行决定可用量。
     */
    public Map<String, Object> capture(Object serverPlayer, String worldKey, int expectedWindowId)
            throws ReflectiveOperationException {
        State state = new State(injected == null ? new ReflectiveAccess() : injected);
        state.text(worldKey);
        if (worldKey.length() > 512 || serverPlayer == null || expectedWindowId < 1 || expectedWindowId > 255) {
            throw failure("玩家、会话或窗口编号无效");
        }
        Object world = state.field(serverPlayer, "worldObj", "field_70170_p");
        if (state.bool(state.field(world, "isRemote", "field_72995_K"))) { throw failure("拒绝客户端世界代理"); }
        Object container = state.field(serverPlayer, "openContainer", "field_71070_bA");
        if (!CONTAINER.equals(state.access.type(container))) { throw failure("只支持原版ContainerChest"); }
        int window = state.integer(state.field(container, "windowId", "field_75152_c"));
        if (window != expectedWindowId) { throw failure("窗口已改变"); }
        Object lower = state.call(container, new String[] {"getLowerChestInventory", "func_85151_d"});
        List<PhysicalSlot> chestSlots = new ArrayList<PhysicalSlot>();
        IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<Object, Boolean>();
        resolve(state, lower, world, serverPlayer, worldKey, chestSlots, visited, 0);
        if (chestSlots.size() != 27 && chestSlots.size() != 54) { throw failure("箱子物理槽位形状未适配"); }
        // 原版可用性检查自身会访问方块实体，必须在区块与物理身份确认后才调用。
        if (!state.bool(state.call(container, new String[] {"canInteractWith", "func_75145_c"}, serverPlayer))) {
            throw failure("玩家不能使用当前容器");
        }
        Object bag = state.field(serverPlayer, "inventory", "field_71071_by");
        Map<String, Object> playerInventory = state.access.playerSnapshot(serverPlayer);
        state.check();
        List<?> slots = state.list(state.field(container, "inventorySlots", "field_75151_b"), 128);
        List<Map<String, Object>> observations = new ArrayList<Map<String, Object>>();
        Set<Integer> chestIndices = new HashSet<Integer>();
        Set<Integer> bagIndices = new HashSet<Integer>();
        Set<String> physicalIds = new HashSet<String>();
        int excludedOffhand = 0;
        for (int position = 0; position < slots.size(); position++) {
            state.check();
            Object slot = slots.get(position);
            int number = state.integer(state.field(slot, "slotNumber", "field_75222_d"));
            if (number != position) { throw failure("窗口槽号与列表不一致"); }
            Object owner = state.field(slot, "inventory", "field_75224_c");
            int index = state.integer(state.call(slot, new String[] {"getSlotIndex"}));
            PhysicalSlot physical;
            String role;
            if (owner == lower) {
                if (index < 0 || index >= chestSlots.size() || !chestIndices.add(index)) {
                    throw failure("箱槽索引越界或重复");
                }
                physical = chestSlots.get(index);
                role = "CHEST";
            } else if (owner == bag) {
                if (index == 36 && Integer.valueOf(37).equals(playerInventory.get("sourceSlots"))
                        && Boolean.TRUE.equals(playerInventory.get("excludedOffhand")) && ++excludedOffhand == 1) {
                    continue;
                }
                if (index < 0 || index >= 36 || !bagIndices.add(index)) { throw failure("玩家库存槽位未适配或重复"); }
                physical = new PhysicalSlot(state.text(worldKey + ":player-main"), index);
                role = "PLAYER_MAIN";
            } else { throw failure("窗口包含未确认的库存包装"); }
            String physicalId = physical.inventoryId + ":slot:" + physical.index;
            if (!physicalIds.add(physicalId)) { throw failure("物理槽位重复"); }
            Object stack = state.call(slot, new String[] {"getStack", "func_75211_c"});
            Map<String, Object> item = state.access.stack(stack);
            state.check();
            int limit = state.integer(state.call(slot, new String[] {"getSlotStackLimit", "func_75219_a"}));
            int count = state.integer(item.get("count"));
            int stackLimit = state.integer(item.get("stackLimit"));
            Object identity = item.get("identity");
            if (limit < 1 || limit > 64 || stackLimit < 1 || stackLimit > 64 || count < 0
                    || count > Math.min(limit, stackLimit) || (identity == null ? count != 0 : count == 0)) {
                throw failure("实际槽位数量或堆叠限制异常");
            }
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("inventoryId", state.text(physical.inventoryId));
            row.put("slot", physical.index);
            row.put("windowSlot", number);
            row.put("role", role);
            row.put("identity", identity == null ? null : state.text(identity));
            row.put("count", count);
            row.put("stackLimit", stackLimit);
            row.put("slotLimit", limit);
            row.put("canTake", state.bool(state.call(slot, new String[] {"canTakeStack", "func_82869_a"}, serverPlayer)));
            row.put("reserved", count);
            row.put("usable", false);
            observations.add(row);
        }
        if (chestIndices.size() != chestSlots.size() || bagIndices.size() != 36) {
            throw failure("窗口没有完整覆盖物理箱槽及主背包");
        }
        if (state.field(serverPlayer, "openContainer", "field_71070_bA") != container
                || state.field(serverPlayer, "worldObj", "field_70170_p") != world
                || state.integer(state.field(container, "windowId", "field_75152_c")) != window) {
            throw failure("读取期间玩家、世界或窗口已改变");
        }
        // 背包身份文本也计入本次观察预算，不把注入对象或游戏对象交给后台。
        for (Object row : state.list(playerInventory.get("slots"), 36)) {
            if (!(row instanceof Map<?, ?>)) { throw failure("背包观察格式错误"); }
            Object identity = ((Map<?, ?>) row).get("identity");
            if (identity != null) { state.text(identity); }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("schemaVersion", 1);
        result.put("kind", "open-chest-server-observation");
        result.put("worldKey", worldKey);
        result.put("windowId", window);
        result.put("containerClass", CONTAINER);
        result.put("chestSlots", chestSlots.size());
        result.put("excludedOffhandSlots", excludedOffhand);
        result.put("slots", observations);
        result.put("playerInventory", playerInventory);
        result.put("executable", false);
        state.check();
        return result;
    }

    private static void resolve(State state, Object inventory, Object playerWorld, Object player, String worldKey,
            List<PhysicalSlot> slots, IdentityHashMap<Object, Boolean> visited, int depth)
            throws ReflectiveOperationException {
        state.check();
        if (inventory == null || depth > 1 || visited.put(inventory, true) != null) { throw failure("箱子包装循环或重复"); }
        String type = state.access.type(inventory);
        if (!LARGE.equals(type) && !CHEST.equals(type)) { throw failure("库存不是已确认的真实箱子，拒绝客户端代理"); }
        int size = state.integer(state.call(inventory, new String[] {"getSizeInventory", "func_70302_i_"}));
        if (LARGE.equals(type)) {
            if (depth != 0 || size != 54) { throw failure("双箱形状未适配"); }
            resolve(state, state.field(inventory, "upperChest", "field_70477_b"), playerWorld, player,
                    worldKey, slots, visited, depth + 1);
            resolve(state, state.field(inventory, "lowerChest", "field_70478_c"), playerWorld, player,
                    worldKey, slots, visited, depth + 1);
            if (!state.bool(state.call(inventory, new String[] {"isUseableByPlayer", "func_70300_a"}, player))) {
                throw failure("真实双箱不可使用");
            }
            return;
        }
        if (size != 27) { throw failure("原版箱子槽数异常"); }
        Object world = state.field(inventory, "worldObj", "field_145850_b");
        if (world != playerWorld) { throw failure("箱子与玩家不在同一真实世界"); }
        int x = state.integer(state.field(inventory, "xCoord", "field_145851_c"));
        int y = state.integer(state.field(inventory, "yCoord", "field_145848_d"));
        int z = state.integer(state.field(inventory, "zCoord", "field_145849_e"));
        if (!state.bool(state.call(world, new String[] {"blockExists", "func_72899_e"}, x, y, z))) {
            throw failure("箱子区块未加载");
        }
        if (state.call(world, new String[] {"getTileEntity", "func_147438_o"}, x, y, z) != inventory) {
            throw failure("箱子实体已改变，物理身份不符");
        }
        if (!state.bool(state.call(inventory, new String[] {"isUseableByPlayer", "func_70300_a"}, player))) {
            throw failure("真实箱子不可使用");
        }
        Object provider = state.field(world, "provider", "field_73011_w");
        int dimension = state.integer(state.field(provider, "dimensionId", "field_76574_g"));
        String id = state.text(worldKey + ":chest:" + dimension + ":" + x + ":" + y + ":" + z);
        for (int i = 0; i < size; i++) { slots.add(new PhysicalSlot(id, i)); }
    }

    private static final class PhysicalSlot {
        final String inventoryId;
        final int index;
        PhysicalSlot(String inventoryId, int index) { this.inventoryId = inventoryId; this.index = index; }
    }

    interface Access {
        String type(Object owner) throws ReflectiveOperationException;
        Object field(Object owner, String... names) throws ReflectiveOperationException;
        Object call(Object owner, String[] names, Object... arguments) throws ReflectiveOperationException;
        Map<String, Object> stack(Object stack) throws ReflectiveOperationException;
        Map<String, Object> playerSnapshot(Object player) throws ReflectiveOperationException;
    }

    private static final class State {
        final Access access;
        final long started = System.nanoTime();
        long textBytes;
        State(Access access) { this.access = access; }
        void check() throws ReflectiveOperationException {
            if (System.nanoTime() - started > 50000000L) { throw failure("超过50ms一次性合作读取预算"); }
        }
        Object field(Object owner, String... names) throws ReflectiveOperationException {
            check(); if (owner == null) { throw failure("字段所属对象缺失"); }
            Object value = access.field(owner, names); check(); return value;
        }
        Object call(Object owner, String[] names, Object... arguments) throws ReflectiveOperationException {
            check(); if (owner == null) { throw failure("方法所属对象缺失"); }
            Object value = access.call(owner, names, arguments); check(); return value;
        }
        String text(Object value) throws ReflectiveOperationException {
            if (!(value instanceof String) || ((String) value).isEmpty() || ((String) value).length() > 65536) {
                throw failure("纯文本身份缺失或超限");
            }
            textBytes += ((String) value).getBytes(StandardCharsets.UTF_8).length;
            if (textBytes > 1024 * 1024) { throw failure("观察累计文本超出1MiB字节预算"); }
            return (String) value;
        }
        int integer(Object value) throws ReflectiveOperationException {
            if (!(value instanceof Integer || value instanceof Short || value instanceof Byte)) { throw failure("非整数槽位元数据"); }
            return ((Number) value).intValue();
        }
        boolean bool(Object value) throws ReflectiveOperationException {
            if (!(value instanceof Boolean)) { throw failure("非布尔状态"); } return (Boolean) value;
        }
        List<?> list(Object value, int max) throws ReflectiveOperationException {
            if (!(value instanceof List<?>) || ((List<?>) value).size() > max) { throw failure("槽位列表缺失或超限"); }
            return (List<?>) value;
        }
    }

    private static final class ReflectiveAccess implements Access {
        final Map<Class<?>, Map<String, Field>> fields = new HashMap<Class<?>, Map<String, Field>>();
        final Map<Class<?>, Map<String, Method>> methods = new HashMap<Class<?>, Map<String, Method>>();
        @Override public String type(Object owner) throws ReflectiveOperationException {
            if (owner == null) { throw failure("类型所属对象缺失"); } return owner.getClass().getName();
        }
        @Override public Object field(Object owner, String... names) throws ReflectiveOperationException {
            Map<String, Field> cached = fields.get(owner.getClass());
            if (cached == null) { cached = new HashMap<String, Field>(); fields.put(owner.getClass(), cached); }
            Field found = cached.get(names[0]);
            if (found == null) {
                for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
                    for (String name : names) {
                        try { found = type.getDeclaredField(name); found.setAccessible(true); break; }
                        catch (NoSuchFieldException ignored) { /* 继续检查同一已知字段的SRG别名。 */ }
                    }
                    if (found != null) { break; }
                }
                if (found == null) { throw new NoSuchFieldException(names[0]); }
                cached.put(names[0], found);
            }
            return found.get(owner);
        }
        @Override public Object call(Object owner, String[] names, Object... arguments) throws ReflectiveOperationException {
            Class<?>[] parameters = new Class<?>[arguments.length];
            for (int i = 0; i < arguments.length; i++) {
                parameters[i] = arguments[i] instanceof Integer ? int.class
                        : Class.forName("net.minecraft.entity.player.EntityPlayer", false, owner.getClass().getClassLoader());
            }
            String key = names[0] + ":" + arguments.length;
            Map<String, Method> cached = methods.get(owner.getClass());
            if (cached == null) { cached = new HashMap<String, Method>(); methods.put(owner.getClass(), cached); }
            Method found = cached.get(key);
            if (found == null) {
                for (String name : names) {
                    try { found = owner.getClass().getMethod(name, parameters); break; }
                    catch (NoSuchMethodException ignored) { /* 仅查已知公开签名，不枚举接口或世界。 */ }
                }
                if (found == null) { throw new NoSuchMethodException(names[0]); }
                cached.put(key, found);
            }
            return found.invoke(owner, arguments);
        }
        @Override public Map<String, Object> stack(Object stack) throws ReflectiveOperationException {
            return new PlayerInventoryReader().captureStack(stack);
        }
        @Override public Map<String, Object> playerSnapshot(Object player) throws ReflectiveOperationException {
            return new PlayerInventoryReader().capture(player);
        }
    }

    private static ReflectiveOperationException failure(String reason) {
        return new ReflectiveOperationException("已打开箱子观察失败：" + reason);
    }
}
