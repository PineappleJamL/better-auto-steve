package org.betterautosteve.inventory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class OpenChestReaderTest {
    private static int checks;
    private OpenChestReaderTest() {}

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Fake access = new Fake();
        Fixture fixture = new Fixture(false);
        OpenChestReader reader = new OpenChestReader(access);
        Map<String, Object> result = reader.capture(fixture.player, "server-session", 7);
        List<?> slots = (List<?>) result.get("slots");
        check(slots.size() == 63 && Boolean.FALSE.equals(result.get("executable")), "单箱只读观察不是执行许可");
        Map<?, ?> first = (Map<?, ?>) slots.get(0);
        check(Integer.valueOf(0).equals(first.get("slot")) && Integer.valueOf(0).equals(first.get("windowSlot")),
                "物理槽与窗口槽分别记录");
        check(first.get("inventoryId").toString().contains(":3:10:64:20"), "物理ID保留维度与真实坐标");
        check(Boolean.FALSE.equals(first.get("usable")) && Integer.valueOf(2).equals(first.get("reserved")),
                "扫描不会授权使用箱中物品");
        Map<?, ?> playerSlot = (Map<?, ?>) slots.get(27);
        check("PLAYER_MAIN".equals(playerSlot.get("role")) && Integer.valueOf(9).equals(playerSlot.get("slot"))
                && Boolean.FALSE.equals(playerSlot.get("usable")), "私人物品按库存内索引且不自动可用");

        Fixture large = new Fixture(true);
        result = reader.capture(large.player, "server-session", 7);
        slots = (List<?>) result.get("slots");
        Map<?, ?> left = (Map<?, ?>) slots.get(26);
        Map<?, ?> right = (Map<?, ?>) slots.get(27);
        check(slots.size() == 90 && !left.get("inventoryId").equals(right.get("inventoryId")), "双箱拆分到两个真实库存");
        check(Integer.valueOf(26).equals(left.get("slot")) && Integer.valueOf(0).equals(right.get("slot")),
                "双箱下半槽索引从零开始");
        check(Integer.valueOf(27).equals(right.get("windowSlot")), "双箱窗口槽号保留");
        Fixture withOffhand = new Fixture(false);
        withOffhand.windowSlots.add(slot(withOffhand.bag, 36, 63, "unreadable-offhand"));
        check(((List<?>) reader.capture(withOffhand.player, "server-session", 7).get("slots")).size() == 63,
                "明确副手布局不扫描额外槽");

        reject(reader, new Fixture(false), 8);
        Fixture proxy = new Fixture(false);
        proxy.chest.put("type", "net.minecraft.inventory.InventoryBasic"); reject(reader, proxy, 7);
        Fixture unloaded = new Fixture(false);
        unloaded.world.put("loaded", false); reject(reader, unloaded, 7);
        check(access.unloadedTileReads == 0, "未加载不会访问方块实体");
        check(access.unloadedUsabilityReads == 0, "未加载也不会间接执行箱子可用性检查");
        Fixture replaced = new Fixture(false);
        replaced.world.put("replaceTile", true); reject(reader, replaced, 7);
        Fixture blocked = new Fixture(false);
        blocked.container.put("canInteractWith", false); reject(reader, blocked, 7);
        Fixture unusable = new Fixture(false);
        unusable.chest.put("isUseableByPlayer", false); reject(reader, unusable, 7);
        Fixture client = new Fixture(false);
        client.world.put("isRemote", true); reject(reader, client, 7);
        Fixture duplicate = new Fixture(false);
        duplicate.windowSlots.set(1, duplicate.windowSlots.get(0)); reject(reader, duplicate, 7);
        Fixture wrongInventory = new Fixture(false);
        ((Map<String, Object>) wrongInventory.windowSlots.get(0)).put("inventory", new Object());
        reject(reader, wrongInventory, 7);
        Fixture alias = new Fixture(true);
        ((Map<String, Object>) alias.container.get("lower")).put("lowerChest", alias.chest);
        reject(reader, alias, 7);
        Fixture switched = new Fixture(false);
        access.switchContainerOnFinalRead = true; reject(reader, switched, 7);
        access.switchContainerOnFinalRead = false;
        Fixture unknown = new Fixture(false);
        unknown.container.put("type", "mod.CustomChestContainer"); reject(reader, unknown, 7);
        Fixture overflowSlots = new Fixture(false);
        while (overflowSlots.windowSlots.size() < 129) { overflowSlots.windowSlots.add(overflowSlots.windowSlots.get(0)); }
        reject(reader, overflowSlots, 7);
        Fixture hugeText = new Fixture(false);
        access.hugeIdentity = true; reject(reader, hugeText, 7); access.hugeIdentity = false;
        Fixture invalidWindow = new Fixture(false); reject(reader, invalidWindow, 0);
        Fixture unknownShape = new Fixture(false);
        unknownShape.chest.put("getSizeInventory", 26); reject(reader, unknownShape, 7);
        System.out.println("OpenChestReaderTest: " + checks + " checks passed");
    }

    private static final class Fixture {
        final Map<String, Object> world = map("isRemote", false, "provider", map("dimensionId", 3), "loaded", true);
        final Map<String, Object> bag = map("type", "net.minecraft.entity.player.InventoryPlayer");
        final Map<String, Object> chest;
        final Map<String, Object> container;
        final Map<String, Object> player;
        final List<Object> windowSlots = new ArrayList<Object>();
        Fixture(boolean doubleChest) {
            chest = chest(world, 10);
            Object lower = chest;
            int size = 27;
            if (doubleChest) {
                lower = map("type", "net.minecraft.inventory.InventoryLargeChest", "upperChest", chest,
                        "lowerChest", chest(world, 11), "getSizeInventory", 54, "isUseableByPlayer", true);
                size = 54;
            }
            for (int i = 0; i < size; i++) { windowSlots.add(slot(lower, i, windowSlots.size(), i == 0 ? "iron" : null)); }
            for (int i = 9; i < 36; i++) { windowSlots.add(slot(bag, i, windowSlots.size(), "private")); }
            for (int i = 0; i < 9; i++) { windowSlots.add(slot(bag, i, windowSlots.size(), null)); }
            container = map("type", "net.minecraft.inventory.ContainerChest", "windowId", 7,
                    "inventorySlots", windowSlots, "lower", lower, "canInteractWith", true);
            player = map("openContainer", container, "inventory", bag, "worldObj", world);
            List<Object> tiles = new ArrayList<Object>();
            tiles.add(chest);
            if (doubleChest) { tiles.add(((Map<?, ?>) lower).get("lowerChest")); }
            world.put("tiles", tiles);
        }
    }

    private static Map<String, Object> chest(Object world, int x) {
        return map("type", "net.minecraft.tileentity.TileEntityChest", "worldObj", world, "xCoord", x,
                "yCoord", 64, "zCoord", 20, "getSizeInventory", 27, "isUseableByPlayer", true);
    }
    private static Map<String, Object> slot(Object inventory, int index, int number, Object item) {
        return map("inventory", inventory, "getSlotIndex", index, "slotNumber", number,
                "getStack", item, "getSlotStackLimit", 64, "canTakeStack", true);
    }
    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) { result.put((String) pairs[i], pairs[i + 1]); }
        return result;
    }
    private static void reject(OpenChestReader reader, Fixture fixture, int window) throws Exception {
        try { reader.capture(fixture.player, "server-session", window); }
        catch (ReflectiveOperationException expected) { checks++; return; }
        throw new AssertionError("不可靠库存应拒绝");
    }
    private static void check(boolean value, String message) {
        if (!value) { throw new AssertionError(message); } checks++;
    }

    private static final class Fake implements OpenChestReader.Access {
        boolean switchContainerOnFinalRead;
        int openReads;
        int unloadedTileReads;
        int unloadedUsabilityReads;
        boolean hugeIdentity;
        @Override public String type(Object owner) { return ((Map<?, ?>) owner).get("type").toString(); }
        @Override public Object field(Object owner, String... names) {
            if (names[0].equals("openContainer")) {
                if (switchContainerOnFinalRead && ++openReads % 2 == 0) { return new Object(); }
            }
            return ((Map<?, ?>) owner).get(names[0]);
        }
        @Override public Object call(Object owner, String[] names, Object... args) {
            Map<?, ?> map = (Map<?, ?>) owner;
            String name = names[0];
            if (name.equals("getLowerChestInventory")) { return map.get("lower"); }
            if (name.equals("isUseableByPlayer") && map.get("worldObj") instanceof Map<?, ?>
                    && Boolean.FALSE.equals(((Map<?, ?>) map.get("worldObj")).get("loaded"))) {
                unloadedUsabilityReads++;
            }
            if (name.equals("blockExists")) { return map.get("loaded"); }
            if (name.equals("getTileEntity")) {
                if (!Boolean.TRUE.equals(map.get("loaded"))) { unloadedTileReads++; }
                if (Boolean.TRUE.equals(map.get("replaceTile"))) { return new Object(); }
                for (Object tile : (List<?>) map.get("tiles")) {
                    Map<?, ?> data = (Map<?, ?>) tile;
                    if (Arrays.asList(args).equals(Arrays.asList(data.get("xCoord"), data.get("yCoord"), data.get("zCoord")))) {
                        return tile;
                    }
                }
                return null;
            }
            return map.get(name);
        }
        @Override public Map<String, Object> stack(Object stack) {
            if ("unreadable-offhand".equals(stack)) { throw new AssertionError("不能扫描副手"); }
            if (hugeIdentity && stack != null) {
                char[] chars = new char[65536]; Arrays.fill(chars, '中');
                return map("identity", new String(chars), "count", 2, "stackLimit", 64);
            }
            return map("identity", stack, "count", stack == null ? 0 : 2, "stackLimit", 64);
        }
        @Override public Map<String, Object> playerSnapshot(Object player) {
            return map("sourceSlots", 37, "excludedOffhand", true, "cursorOccupied", false,
                    "slots", Collections.emptyList(), "executable", false);
        }
    }
}
