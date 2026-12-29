package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.List;
import java.util.Map;

public final class PlayerInventoryReaderTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Fake access = new Fake();
        PlayerInventoryReader reader = new PlayerInventoryReader(access);
        access.items[0] = new Stack("test:item", 3, 12, 16, tag(false));
        Map<String, Object> captured = reader.capture(new Object());
        List<?> slots = (List<?>) captured.get("slots");
        check(slots.size() == 36, "只读取主背包36槽");
        Map<?, ?> slot = (Map<?, ?>) slots.get(0);
        check(slot.get("count").equals(3) && slot.get("reserved").equals(3), "私人物品默认全保留");
        check(slot.get("stackLimit").equals(16) && slot.get("slotLimit").equals(64), "读取真实堆叠上限");
        check(((Map<?, ?>) slots.get(35)).get("identity") == null, "空槽明确表示");
        String identity = (String) slot.get("identity");
        Map<String, Object> other = reader.captureStack(new Stack("test:item", 9, 12, 16, tag(true)));
        check(identity.equals(other.get("identity")), "件数不属于身份且NBT键排序稳定");
        check(!identity.equals(reader.captureStack(new Stack("test:item", 3, 13, 16, tag(false))).get("identity")),
                "耐久变化属于身份");
        access.cursor = access.items[0];
        captured = reader.capture(new Object());
        check(Boolean.FALSE.equals(captured.get("ready")) && Boolean.TRUE.equals(captured.get("cursorOccupied")),
                "光标非空阻断且不增加容量");
        check(slots.size() == 36, "不读取盔甲和光标为容量");
        access.items = new Object[37];
        invalid(new Action() { @Override public void run() throws Exception { reader.capture(new Object()); }});
        access.offhand = 36;
        access.items[36] = new Object();
        captured = reader.capture(new Object());
        check(((List<?>) captured.get("slots")).size() == 36
                && Boolean.TRUE.equals(captured.get("excludedOffhand"))
                && Integer.valueOf(37).equals(captured.get("sourceSlots")), "已核实副手布局只扫描前36槽");
        access.offhand = 35;
        invalid(new Action() { @Override public void run() throws Exception { reader.capture(new Object()); }});
        access.offhand = 36;
        access.items = new Object[38];
        invalid(new Action() { @Override public void run() throws Exception { reader.capture(new Object()); }});
        invalid(new Action() { @Override public void run() throws Exception {
            reader.captureStack(new Stack("test:item", 65, 0, 64, null));
        }});
        invalid(new Action() { @Override public void run() throws Exception {
            reader.captureStack(new Stack("test:item", 1, 0, 64, new byte[] {99}));
        }});
        invalid(new Action() { @Override public void run() throws Exception {
            reader.captureStack(new Stack("test:item", 1, 0, 64, new byte[65537]));
        }});
        invalid(new Action() { @Override public void run() throws Exception {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            for (int i = 0; i < 34; i++) { out.writeByte(10); out.writeUTF("nested"); }
            for (int i = 0; i < 35; i++) { out.writeByte(0); }
            reader.captureStack(new Stack("test:item", 1, 0, 64, bytes.toByteArray()));
        }});
        invalid(new Action() { @Override public void run() throws Exception {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(5); out.writeUTF("nan"); out.writeFloat(Float.NaN); out.writeByte(0);
            reader.captureStack(new Stack("test:item", 1, 0, 64, bytes.toByteArray()));
        }});
        invalid(new Action() { @Override public void run() throws Exception {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(9); out.writeUTF("list"); out.writeByte(1); out.writeInt(8192);
            out.write(new byte[8192]); out.writeByte(0);
            reader.captureStack(new Stack("test:item", 1, 0, 64, bytes.toByteArray()));
        }});
        check(identity.equals(slot.get("identity")), "读取结果不保留可变物品对象");
        access.failSerialization = true;
        invalid(new Action() { @Override public void run() throws Exception {
            reader.captureStack(new Stack("test:item", 1, 0, 64, null));
        }});
        System.out.println("PlayerInventoryReaderTest: " + checks + " checks passed");
    }
    private interface Action { void run() throws Exception; }
    private static void invalid(Action action) throws Exception {
        try { action.run(); throw new AssertionError("非法数据未阻断"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static byte[] tag(boolean reverse) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(3); out.writeUTF(reverse ? "z" : "a"); out.writeInt(reverse ? 2 : 1);
        out.writeByte(3); out.writeUTF(reverse ? "a" : "z"); out.writeInt(reverse ? 1 : 2);
        out.writeByte(0);
        return bytes.toByteArray();
    }
    private static void check(boolean value, String message) {
        if (!value) { throw new AssertionError(message); } checks++;
    }
    private static final class Stack {
        final String name; final int count; final int damage; final int limit; final byte[] tag;
        Stack(String name, int count, int damage, int limit, byte[] tag) {
            this.name = name; this.count = count; this.damage = damage; this.limit = limit; this.tag = tag;
        }
    }
    private static final class Fake implements PlayerInventoryReader.Access {
        Object[] items = new Object[36]; Object cursor;
        boolean failSerialization;
        int offhand = -1;
        public int offhandSlot(Object inventory) { return offhand; }
        @Override public Object inventory(Object player) { return this; }
        @Override public Object[] main(Object inventory) { return items; }
        @Override public Object cursor(Object inventory) { return cursor; }
        @Override public int slotLimit(Object inventory) { return 64; }
        @Override public int count(Object stack) { return ((Stack) stack).count; }
        @Override public int damage(Object stack) { return ((Stack) stack).damage; }
        @Override public int stackLimit(Object stack) { return ((Stack) stack).limit; }
        @Override public String name(Object stack) { return ((Stack) stack).name; }
        @Override public byte[] tag(Object stack) {
            if (failSerialization) { throw new StackOverflowError("模拟第三方循环NBT"); }
            return ((Stack) stack).tag;
        }
    }
}
