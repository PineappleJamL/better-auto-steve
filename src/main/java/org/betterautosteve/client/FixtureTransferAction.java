package org.betterautosteve.client;

import org.betterautosteve.plan.InventoryCapacity;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 隔离夹具的附近库存API验收；不是通用机器适配器，也不需要窗口或光标交互。 */
public final class FixtureTransferAction {
    private final Access access;
    private final java.util.function.BooleanSupplier current;
    private Object held;
    private boolean attempted;
    private final List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();

    public boolean hasHeld() { return held != null; }
    public Map<String, Object> status() {
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("attempted", attempted); data.put("heldPresent", held != null);
        data.put("confirmedTransfers", records.size());
        data.put("confirmations", new ArrayList<Map<String, Object>>(records));
        return data;
    }

    FixtureTransferAction(Access access) { this(access, () -> true); }
    FixtureTransferAction(Access access, java.util.function.BooleanSupplier current) {
        this.access = access; this.current = current;
    }
    public FixtureTransferAction(Object serverPlayer, Map<String, Object> position) throws ReflectiveOperationException {
        this(serverPlayer, position, () -> true);
    }

    public FixtureTransferAction(Object serverPlayer, Map<String, Object> position,
            java.util.function.BooleanSupplier current) throws ReflectiveOperationException {
        this(new ReflectiveAccess(serverPlayer, position), current);
    }

    /** 调用者只在ServerTick执行一次，并保留本对象，未知结果不得重新派发。 */
    public Map<String, Object> roundtrip() throws ReflectiveOperationException {
        if (attempted) { throw failure("本夹具动作已尝试；请重扫，不得自动重放"); }
        attempted = true;
        Snapshot initial = access.observe();
        require(initial, 12, 0);
        if (initial.limit < 12) { throw failure("精确目标槽不足整堆12件；未取料"); }
        if (!access.permitted(true) || !access.permitted(false)) { throw failure("往返任一方向槽位权限拒绝"); }
        InventoryCapacity.Item item = new InventoryCapacity.Item(initial.identity, 64);
        List<InventoryCapacity.Slot> bag = new ArrayList<InventoryCapacity.Slot>();
        for (int i = 0; i < 36; i++) { bag.add(InventoryCapacity.Slot.empty(initial.limit)); }
        InventoryCapacity.Result capacity = InventoryCapacity.simulate(bag, Arrays.asList(
                InventoryCapacity.Operation.add(item, 12), InventoryCapacity.Operation.remove(0, item, 12)));
        if (!capacity.fits) { throw failure("整批顺序容量预检未通过"); }
        move(true, initial.identity, records);
        move(false, initial.identity, records);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("kind", "fixture-nearby-inventory-roundtrip");
        result.put("interaction", "nearby-inventory-api");
        result.put("confirmedTransfers", records.size()); result.put("roundtripConfirmed", true);
        result.put("confirmations", records); result.put("observedOn", "server-thread");
        result.put("executable", false); result.put("cursorUsed", false);
        return result;
    }

    private void move(boolean toPlayer, String identity, List<Map<String, Object>> records) throws ReflectiveOperationException {
        if (!current.getAsBoolean()) { throw failure("会话已暂停或过期；未派发下一段转移"); }
        Snapshot before = access.observe();
        require(before, toPlayer ? 12 : 0, toPlayer ? 0 : 12);
        if (!identity.equals(before.identity) || !access.permitted(toPlayer)) { throw failure("转移前身份或权限改变"); }
        Object candidate = access.source(toPlayer);
        Map<String, Object> candidateItem = access.item(candidate);
        if (!identity.equals(candidateItem.get("identity")) || !Integer.valueOf(12).equals(candidateItem.get("count"))) {
            throw failure("移出前真实整堆身份或数量不符");
        }
        if (!current.getAsBoolean()) { throw failure("预检期间会话过期；未提取"); }
        try {
            // decr可能清槽后在markDirty中抛错；调用前先持有已核对的原生整堆引用。
            held = candidate;
            Object extractedStack = access.extract(toPlayer);
            if (extractedStack != held) { throw failure("精确整堆提取未返回原引用"); }
            // 只在已解析的精确原版接口之间搬运，临界段不做NBT或全背包序列化。
            access.insert(toPlayer, held);
            Map<String, Object> extracted = access.item(held);
            if (!identity.equals(extracted.get("identity")) || !Integer.valueOf(12).equals(extracted.get("count"))) {
                throw failure("提取数量或身份异常；保留真实取出栈待核对");
            }
            Snapshot after = access.observe();
            require(after, toPlayer ? 0 : 12, toPlayer ? 12 : 0);
            if (!identity.equals(after.identity)) { throw failure("插入后身份不符"); }
            held = null;
            access.dirty();
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("direction", toPlayer ? "CHEST_TO_PLAYER" : "PLAYER_TO_CHEST");
            row.put("before", before.data()); row.put("after", after.data());
            row.put("conserved", before.chest + before.bag == after.chest + after.bag);
            records.add(row);
        } catch (ReflectiveOperationException | RuntimeException error) {
            // setter可能先写后抛错：仅在权威读回两个槽均空、手中确为原堆叠时才归还，绝不盲回滚。
            if (held != null) {
                try {
                    if (access.recover(toPlayer, held)) { held = null; access.dirty(); }
                } catch (ReflectiveOperationException | RuntimeException recovery) { error.addSuppressed(recovery); }
            }
            throw new ReflectiveOperationException("转移结果未确认；已停止，必须重扫；held=" + (held != null), error);
        }
    }

    private static void require(Snapshot state, int chest, int bag) throws ReflectiveOperationException {
        if (state == null || !state.ready || state.chest != chest || state.bag != bag
                || state.limit < 1 || state.limit > 64 || (chest + bag > 0 && state.identity == null)) {
            throw failure("夹具真实槽位、光标或容量前提不符");
        }
    }
    private static ReflectiveOperationException failure(String message) { return new ReflectiveOperationException(message); }

    static final class Snapshot {
        final String identity; final int chest, bag, limit; final boolean ready;
        Snapshot(String identity, int chest, int bag, int limit, boolean ready) {
            this.identity = identity; this.chest = chest; this.bag = bag; this.limit = limit; this.ready = ready;
        }
        Map<String, Object> data() {
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("identity", identity); data.put("chestCount", chest); data.put("playerCount", bag);
            data.put("totalCount", chest + bag); data.put("cursorCount", 0); return data;
        }
    }
    interface Access {
        Snapshot observe() throws ReflectiveOperationException;
        boolean permitted(boolean toPlayer) throws ReflectiveOperationException;
        Object extract(boolean toPlayer) throws ReflectiveOperationException;
        Object source(boolean toPlayer) throws ReflectiveOperationException;
        void insert(boolean toPlayer, Object stack) throws ReflectiveOperationException;
        Map<String, Object> item(Object stack) throws ReflectiveOperationException;
        void dirty() throws ReflectiveOperationException;
        boolean recover(boolean toPlayer, Object stack) throws ReflectiveOperationException;
    }

    private static final class ReflectiveAccess implements Access {
        final Object player, world, chest, bag;
        final int x, y, z, dimension;
        final Class<?> stackClass, playerClass;
        final Method chestTake, bagTake, chestPut, bagPut, chestDirty, bagDirty;
        ReflectiveAccess(Object player, Map<String, Object> position) throws ReflectiveOperationException {
            this.player = player;
            playerClass = Class.forName("net.minecraft.entity.player.EntityPlayer");
            if (!Class.forName("net.minecraft.entity.player.EntityPlayerMP").isInstance(player)) { throw failure("不是服务端玩家"); }
            world = field(player, "worldObj", "field_70170_p");
            x = number(position.get("x")); y = number(position.get("y")); z = number(position.get("z"));
            dimension = number(position.get("dimension"));
            if (Boolean.TRUE.equals(field(world, "isRemote", "field_72995_K"))) { throw failure("拒绝客户端代理"); }
            loaded();
            chest = call(world, new Class<?>[] {int.class, int.class, int.class}, new Object[] {x, y, z}, "getTileEntity", "func_147438_o");
            if (chest == null || !"net.minecraft.tileentity.TileEntityChest".equals(chest.getClass().getName())) { throw failure("仅支持精确原版单箱"); }
            bag = field(player, "inventory", "field_71071_by");
            if (!"net.minecraft.entity.player.InventoryPlayer".equals(bag.getClass().getName())) { throw failure("主背包类型未适配"); }
            Class<?> sided = Class.forName("net.minecraft.inventory.ISidedInventory");
            if (sided.isInstance(chest) || sided.isInstance(bag)) { throw failure("侧面库存须专用适配，夹具不绕过规则"); }
            stackClass = Class.forName("net.minecraft.item.ItemStack");
            validate();
            chestTake = resolve(chest, new Class<?>[] {int.class, int.class}, "decrStackSize", "func_70298_a");
            bagTake = resolve(bag, new Class<?>[] {int.class, int.class}, "decrStackSize", "func_70298_a");
            chestPut = resolve(chest, new Class<?>[] {int.class, stackClass}, "setInventorySlotContents", "func_70299_a");
            bagPut = resolve(bag, new Class<?>[] {int.class, stackClass}, "setInventorySlotContents", "func_70299_a");
            chestDirty = resolve(chest, new Class<?>[0], "markDirty", "func_70296_d");
            bagDirty = resolve(bag, new Class<?>[0], "markDirty", "func_70296_d");
        }
        private void loaded() throws ReflectiveOperationException {
            for (int[] offset : new int[][] {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                if (!Boolean.TRUE.equals(call(world, new Class<?>[] {int.class, int.class, int.class},
                        new Object[] {x + offset[0], y, z + offset[1]}, "blockExists", "func_72899_e"))) { throw failure("夹具邻域未加载"); }
            }
        }
        private void validate() throws ReflectiveOperationException {
            loaded();
            if (field(player, "worldObj", "field_70170_p") != world || field(player, "inventory", "field_71071_by") != bag
                    || number(field(player, "dimension", "field_71093_bK")) != dimension
                    || call(world, new Class<?>[] {int.class, int.class, int.class}, new Object[] {x, y, z}, "getTileEntity", "func_147438_o") != chest) {
                throw failure("玩家、维度或物理箱绑定改变");
            }
            double distance = ((Number) call(player, new Class<?>[] {double.class, double.class, double.class},
                    new Object[] {x + 0.5, y + 0.5, z + 0.5}, "getDistanceSq", "func_70092_e")).doubleValue();
            if (Double.isNaN(distance) || distance > 12.25) { throw failure("角色不在真实可操作范围"); }
            if (!Boolean.TRUE.equals(call(chest, new Class<?>[] {playerClass}, new Object[] {player}, "isUseableByPlayer", "func_70300_a"))
                    || !Boolean.TRUE.equals(call(bag, new Class<?>[] {playerClass}, new Object[] {player}, "isUseableByPlayer", "func_70300_a"))) {
                throw failure("库存使用权限拒绝");
            }
            if (number(call(chest, new Class<?>[0], new Object[0], "getSizeInventory", "func_70302_i_")) != 27) { throw failure("箱槽形状变化"); }
            for (int[] offset : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                Object neighbor = call(world, new Class<?>[] {int.class, int.class, int.class}, new Object[] {x + offset[0], y, z + offset[1]}, "getTileEntity", "func_147438_o");
                if (neighbor != null && "net.minecraft.tileentity.TileEntityChest".equals(neighbor.getClass().getName())) { throw failure("夹具不支持相邻双箱"); }
            }
        }
        @Override public Snapshot observe() throws ReflectiveOperationException {
            validate();
            Map<String, Object> inventory = new PlayerInventoryReader().capture(player);
            if (Boolean.TRUE.equals(inventory.get("cursorOccupied"))) { throw failure("光标非空"); }
            Object source = stack(chest); Object target = stack(bag);
            Map<String, Object> a = item(source), b = item(target);
            for (int i = 1; i < 27; i++) {
                if (call(chest, new Class<?>[] {int.class}, new Object[] {i}, "getStackInSlot", "func_70301_a") != null) { throw failure("夹具其他箱槽非空"); }
            }
            Object rows = inventory.get("slots");
            if (!(rows instanceof List<?>)) { throw failure("背包观察无效"); }
            for (Object row : (List<?>) rows) {
                Map<?, ?> slot = (Map<?, ?>) row;
                if (number(slot.get("slot")) != 0 && number(slot.get("count")) != 0) { throw failure("夹具背包存在私人物品"); }
            }
            for (Map<String, Object> data : Arrays.asList(a, b)) {
                if (number(data.get("count")) > 0 && (!"minecraft:cobblestone".equals(data.get("registryName"))
                        || !Integer.valueOf(0).equals(data.get("damage")))) { throw failure("夹具物品不是指定圆石"); }
            }
            if (a.get("identity") != null && b.get("identity") != null && !a.get("identity").equals(b.get("identity"))) { throw failure("夹具身份冲突"); }
            String identity = (String) (a.get("identity") != null ? a.get("identity") : b.get("identity"));
            int limit = Math.min(number(call(chest, new Class<?>[0], new Object[0], "getInventoryStackLimit", "func_70297_j_")),
                    number(call(bag, new Class<?>[0], new Object[0], "getInventoryStackLimit", "func_70297_j_")));
            limit = Math.min(limit, Math.min(number(a.get("stackLimit")), number(b.get("stackLimit"))));
            return new Snapshot(identity, number(a.get("count")), number(b.get("count")), limit, true);
        }
        private Object stack(Object inventory) throws ReflectiveOperationException {
            return call(inventory, new Class<?>[] {int.class}, new Object[] {0}, "getStackInSlot", "func_70301_a");
        }
        @Override public boolean permitted(boolean toPlayer) throws ReflectiveOperationException {
            validate();
            Object source = toPlayer ? chest : bag; Object destination = toPlayer ? bag : chest;
            Object material = stack(source);
            if (material == null) { material = stack(destination); }
            if (material == null) { return false; }
            Class<?> slotType = Class.forName("net.minecraft.inventory.Slot");
            Object from = slotType.getConstructor(Class.forName("net.minecraft.inventory.IInventory"), int.class, int.class, int.class)
                    .newInstance(source, 0, 0, 0);
            Object to = slotType.getConstructor(Class.forName("net.minecraft.inventory.IInventory"), int.class, int.class, int.class)
                    .newInstance(destination, 0, 0, 0);
            return Boolean.TRUE.equals(call(from, new Class<?>[] {playerClass}, new Object[] {player}, "canTakeStack", "func_82869_a"))
                    && Boolean.TRUE.equals(call(to, new Class<?>[] {stackClass}, new Object[] {material}, "isItemValid", "func_75214_a"))
                    && Boolean.TRUE.equals(call(destination, new Class<?>[] {int.class, stackClass}, new Object[] {0, material}, "isItemValidForSlot", "func_94041_b"))
                    && number(call(to, new Class<?>[0], new Object[0], "getSlotStackLimit", "func_75219_a")) >= 12;
        }
        @Override public Object extract(boolean toPlayer) throws ReflectiveOperationException {
            return (toPlayer ? chestTake : bagTake).invoke(toPlayer ? chest : bag, 0, 12);
        }
        @Override public Object source(boolean toPlayer) throws ReflectiveOperationException {
            return stack(toPlayer ? chest : bag);
        }
        @Override public void insert(boolean toPlayer, Object stack) throws ReflectiveOperationException {
            (toPlayer ? bagPut : chestPut).invoke(toPlayer ? bag : chest, 0, stack);
        }
        @Override public Map<String, Object> item(Object stack) throws ReflectiveOperationException { return new PlayerInventoryReader().captureStack(stack); }
        @Override public void dirty() throws ReflectiveOperationException {
            chestDirty.invoke(chest); bagDirty.invoke(bag);
            Object container = field(player, "inventoryContainer", "field_71069_bz");
            call(container, new Class<?>[0], new Object[0], "detectAndSendChanges", "func_75142_b");
        }
        @Override public boolean recover(boolean toPlayer, Object held) throws ReflectiveOperationException {
            Object source = toPlayer ? chest : bag, destination = toPlayer ? bag : chest;
            // 不调用validate、距离、权限或NBT：异常时先保证真实取出栈仍由某个已知库存持有。
            if (stack(source) == held || stack(destination) == held) { return true; }
            if (stack(source) != null || stack(destination) != null) { return false; }
            if (number(field(held, "stackSize", "field_77994_a")) != 12) { return false; }
            try { (toPlayer ? chestPut : bagPut).invoke(source, 0, held); }
            catch (ReflectiveOperationException failedSetter) {
                if (stack(source) != held) { throw failedSetter; }
            }
            return stack(source) == held;
        }
    }
    private static int number(Object value) throws ReflectiveOperationException {
        if (!(value instanceof Number)) { throw failure("缺少整数"); } return ((Number) value).intValue();
    }
    private static Object field(Object owner, String... names) throws ReflectiveOperationException {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            for (String name : names) {
                try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(owner); }
                catch (NoSuchFieldException ignored) { /* 已知MCP/SRG字段别名。 */ }
            }
        }
        throw new NoSuchFieldException(names[0]);
    }
    private static Object call(Object owner, Class<?>[] parameters, Object[] arguments, String... names) throws ReflectiveOperationException {
        return resolve(owner, parameters, names).invoke(owner, arguments);
    }
    private static Method resolve(Object owner, Class<?>[] parameters, String... names) throws ReflectiveOperationException {
        for (String name : names) {
            try { return owner.getClass().getMethod(name, parameters); }
            catch (NoSuchMethodException ignored) { /* 已知MCP/SRG公开方法别名。 */ }
        }
        throw new NoSuchMethodException(names[0]);
    }
}
