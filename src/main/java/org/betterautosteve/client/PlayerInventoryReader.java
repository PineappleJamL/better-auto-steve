package org.betterautosteve.client;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** 开发桥按需只读主背包；调用者必须在客户端线程调用，不访问盔甲或额外模组库存。 */
public final class PlayerInventoryReader {
    private static final int MAX_BYTES = 65536;
    // 缓存精确Class的成功查找元数据；库存值与第三方方法结果每次重新读取。
    private static final ClassValue<ConcurrentMap<List<String>,Field>> FIELDS=new ClassValue<ConcurrentMap<List<String>,Field>>() {
        @Override protected ConcurrentMap<List<String>,Field> computeValue(Class<?> type){return new ConcurrentHashMap<List<String>,Field>();}
    };
    private static final ClassValue<ConcurrentMap<MethodKey,Method>> METHODS=new ClassValue<ConcurrentMap<MethodKey,Method>>() {
        @Override protected ConcurrentMap<MethodKey,Method> computeValue(Class<?> type){return new ConcurrentHashMap<MethodKey,Method>();}
    };
    private final Access access;

    public PlayerInventoryReader() { this(new ReflectiveAccess()); }
    PlayerInventoryReader(Access access) { this.access = access; }

    /** 固定36主槽读取，完整身份按有界NBT核验，慢回调通过诊断记录。 */
    public Map<String, Object> capture(Object player) throws ReflectiveOperationException {
        Budget budget = new Budget();
        if (player == null) { throw failure("玩家未就绪"); }
        Object inventory = access.inventory(player);
        Object[] items = access.main(inventory);
        boolean excludedOffhand = items != null && items.length == 37 && access.offhandSlot(inventory) == 36;
        if (items == null || (items.length != 36 && !excludedOffhand)) { throw failure("主背包布局未适配"); }
        int slotLimit = access.slotLimit(inventory);
        if (slotLimit < 1 || slotLimit > 64) { throw failure("主背包槽位上限未适配"); }
        List<Map<String, Object>> slots = new ArrayList<Map<String, Object>>();
        for (int index = 0; index < 36; index++) {
            budget.check();
            Map<String, Object> slot = stack(items[index], budget);
            int count = ((Integer) slot.get("count")).intValue();
            if (count > slotLimit) { throw failure("真实堆叠超过槽位上限"); }
            slot.put("slot", index);
            slot.put("slotLimit", slotLimit);
            slot.put("reserved", count);
            slots.add(slot);
        }
        boolean cursor = access.cursor(inventory) != null;
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("schemaVersion", 1);
        result.put("kind", "player-main-inventory-observation");
        result.put("ready", !cursor);
        result.put("blockReason", cursor ? "CURSOR_OCCUPIED" : "");
        result.put("cursorOccupied", cursor);
        result.put("sourceSlots", items.length);
        result.put("excludedOffhand", excludedOffhand);
        result.put("slots", slots);
        result.put("executable", false);
        return result;
    }

    /** 同一身份算法供按需配方读取共用；仅返回纯数据，件数不进入identity。 */
    public Map<String, Object> captureStack(Object stack) throws ReflectiveOperationException {
        return stack(stack, new Budget());
    }

    /** 配方报告只读取身份。配方堆叠可超过玩家背包单槽上限，不能套用执行库存限制。 */
    Map<String, Object> captureRecipeStack(Object stack) throws ReflectiveOperationException {
        return stack(stack, new Budget(), true);
    }

    private Map<String, Object> stack(Object stack, Budget budget) throws ReflectiveOperationException {
        return stack(stack, budget, false);
    }

    private Map<String, Object> stack(Object stack, Budget budget, boolean recipe) throws ReflectiveOperationException {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        if (stack == null) {
            result.put("identity", null); result.put("count", 0); result.put("stackLimit", 64);
            return result;
        }
        int count = access.count(stack);
        int limit = access.stackLimit(stack);
        String name = access.name(stack);
        int damage = access.damage(stack);
        if (name == null || name.isEmpty() || name.length() > 1024 || damage < 0
                || limit < 1 || count < 1 || (!recipe && (limit > 64 || count > limit))) {
            throw failure("物品身份、数量或堆叠上限未适配");
        }
        String nbt = "null";
        final byte[] bytes;
        // 第三方write可能先递归溢出；将其转为明确失败仍不构成可抢占的时间预算。
        try { bytes = access.tag(stack); }
        catch (StackOverflowError invalidNbt) { throw new ReflectiveOperationException("NBT序列化递归溢出", invalidNbt); }
        budget.check();
        if (bytes != null) {
            if (bytes.length > MAX_BYTES) { throw failure("物品NBT超出字节上限"); }
            try {
                DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes));
                nbt = tag(input, 10, 0, budget);
                if (input.available() != 0) { throw failure("NBT含尾随数据"); }
            } catch (IOException error) { throw new ReflectiveOperationException("NBT无法读取", error); }
        }
        String identity = text(name) + ":" + damage + ":" + nbt;
        budget.characters += identity.length();
        if (budget.characters > 1024 * 1024) { throw failure("库存身份累计超出字符上限"); }
        result.put("identity", identity);
        result.put("registryName", name);
        result.put("damage", damage);
        result.put("count", count);
        result.put("stackLimit", limit);
        return result;
    }

    private static String tag(DataInputStream input, int type, int depth, Budget budget)
            throws IOException, ReflectiveOperationException {
        budget.check();
        if (depth > 32 || ++budget.nodes > 8192) { throw failure("NBT超出深度或节点上限"); }
        switch (type) {
            case 1: return "b" + input.readByte();
            case 2: return "s" + input.readShort();
            case 3: return "i" + input.readInt();
            case 4: return "l" + input.readLong();
            case 5: {
                int bits = input.readInt();
                if (Float.isNaN(Float.intBitsToFloat(bits))) { throw failure("NaN NBT无法确认堆叠等价"); }
                return "f" + Integer.toHexString(bits);
            }
            case 6: {
                long bits = input.readLong();
                if (Double.isNaN(Double.longBitsToDouble(bits))) { throw failure("NaN NBT无法确认堆叠等价"); }
                return "d" + Long.toHexString(bits);
            }
            case 7: {
                int length = length(input.readInt());
                StringBuilder output = new StringBuilder("bytes[");
                for (int i = 0; i < length; i++) { output.append(input.readByte()).append(','); }
                return output.append(']').toString();
            }
            case 8: return "string" + text(input.readUTF());
            case 9: {
                int childType = input.readUnsignedByte();
                int length = length(input.readInt());
                if (childType == 0 && length != 0) { throw failure("非空NBT列表类型无效"); }
                StringBuilder output = new StringBuilder("list" + childType + "[");
                for (int i = 0; i < length; i++) { output.append(tag(input, childType, depth + 1, budget)).append(';'); }
                return output.append(']').toString();
            }
            case 10: {
                Map<String, String> values = new TreeMap<String, String>();
                int childType;
                while ((childType = input.readUnsignedByte()) != 0) {
                    String key = input.readUTF();
                    if (values.containsKey(key)) { throw failure("NBT键重复"); }
                    values.put(key, tag(input, childType, depth + 1, budget));
                }
                StringBuilder output = new StringBuilder("compound{");
                for (Map.Entry<String, String> entry : values.entrySet()) {
                    output.append(text(entry.getKey())).append('=').append(entry.getValue()).append(';');
                }
                return output.append('}').toString();
            }
            case 11: {
                int length = length(input.readInt());
                StringBuilder output = new StringBuilder("ints[");
                for (int i = 0; i < length; i++) { output.append(input.readInt()).append(','); }
                return output.append(']').toString();
            }
            default: throw failure("NBT类型未适配");
        }
    }

    private static int length(int count) throws ReflectiveOperationException {
        if (count < 0 || count > 8192) { throw failure("NBT数组或列表超出上限"); }
        return count;
    }
    private static String text(String value) { return value.length() + ":" + value; }
    private static ReflectiveOperationException failure(String message) { return new ReflectiveOperationException(message); }

    private static final class Budget {
        private static volatile long lastSlowReport;
        final long start = System.nanoTime(); int nodes; int characters;int work;
        void check() throws ReflectiveOperationException {
            // NBT另守深度、节点及字节上限，稳定单栈可完成原子身份核验。
            if(++work>16384){throw failure("库存身份核验超过有限步骤");}
            long now=System.nanoTime();
            if(now-start>50000000L&&now-lastSlowReport>1000000000L){
                lastSlowReport=now;
                org.apache.logging.log4j.LogManager.getLogger(PlayerInventoryReader.class).warn("event=item_identity_read_slow elapsedNs={}",now-start);
            }
        }
    }

    interface Access {
        Object inventory(Object player) throws ReflectiveOperationException;
        Object[] main(Object inventory) throws ReflectiveOperationException;
        default int offhandSlot(Object inventory) throws ReflectiveOperationException { return -1; }
        Object cursor(Object inventory) throws ReflectiveOperationException;
        int slotLimit(Object inventory) throws ReflectiveOperationException;
        int count(Object stack) throws ReflectiveOperationException;
        int damage(Object stack) throws ReflectiveOperationException;
        int stackLimit(Object stack) throws ReflectiveOperationException;
        String name(Object stack) throws ReflectiveOperationException;
        byte[] tag(Object stack) throws ReflectiveOperationException;
    }

    private static final class ReflectiveAccess implements Access {
        @Override public Object inventory(Object player) throws ReflectiveOperationException {
            return field(player, "inventory", "field_71071_by");
        }
        @Override public Object[] main(Object inventory) throws ReflectiveOperationException {
            return (Object[]) field(inventory, "mainInventory", "field_70462_a");
        }
        @Override public int offhandSlot(Object inventory) throws ReflectiveOperationException {
            // 只支持本地精确核实的Backhand布局，额外副手槽不计入物流容量。
            ClassLoader loader = inventory.getClass().getClassLoader();
            final Class<?> contract;
            try { contract = Class.forName("xonin.backhand.api.core.IOffhandInventory", false, loader); }
            catch (ClassNotFoundException absent) { return -1; }
            if (!contract.isInstance(inventory)) { return -1; }
            Class<?> fmlLoader = Class.forName("cpw.mods.fml.common.Loader", false, loader);
            Object fml = fmlLoader.getMethod("instance").invoke(null);
            Object indexed = fmlLoader.getMethod("getIndexedModList").invoke(fml);
            if (!(indexed instanceof Map<?, ?>)) { return -1; }
            Object mod = ((Map<?, ?>) indexed).get("backhand");
            if (mod == null) { return -1; }
            Class<?> container = Class.forName("cpw.mods.fml.common.ModContainer", false, loader);
            if (!"1.8.18".equals(container.getMethod("getVersion").invoke(mod))) { return -1; }
            Object offhand = contract.getMethod("backhand$getOffhandSlot").invoke(inventory);
            return offhand instanceof Integer ? ((Integer) offhand).intValue() : -1;
        }
        @Override public Object cursor(Object inventory) throws ReflectiveOperationException {
            return method(inventory.getClass(), new Class<?>[0], "getItemStack", "func_70445_o").invoke(inventory);
        }
        @Override public int slotLimit(Object inventory) throws ReflectiveOperationException {
            return ((Number) method(inventory.getClass(), new Class<?>[0], "getInventoryStackLimit", "func_70297_j_")
                    .invoke(inventory)).intValue();
        }
        @Override public int count(Object stack) throws ReflectiveOperationException {
            return ((Number) field(stack, "stackSize", "field_77994_a")).intValue();
        }
        @Override public int damage(Object stack) throws ReflectiveOperationException {
            return ((Number) method(stack.getClass(), new Class<?>[0], "getItemDamage", "func_77960_j").invoke(stack)).intValue();
        }
        @Override public int stackLimit(Object stack) throws ReflectiveOperationException {
            return ((Number) method(stack.getClass(), new Class<?>[0], "getMaxStackSize", "func_77976_d").invoke(stack)).intValue();
        }
        @Override public String name(Object stack) throws ReflectiveOperationException {
            Object item = method(stack.getClass(), new Class<?>[0], "getItem", "func_77973_b").invoke(stack);
            Class<?> itemClass = item.getClass();
            while (itemClass != null && !"net.minecraft.item.Item".equals(itemClass.getName())) { itemClass = itemClass.getSuperclass(); }
            if (itemClass == null) { throw failure("不是Minecraft物品"); }
            Object identifier = Class.forName("cpw.mods.fml.common.registry.GameRegistry")
                    .getMethod("findUniqueIdentifierFor", itemClass).invoke(null, item);
            if (identifier == null) { throw failure("物品没有注册名"); }
            return String.valueOf(identifier);
        }
        @Override public byte[] tag(Object stack) throws ReflectiveOperationException {
            Object tag = method(stack.getClass(), new Class<?>[0], "getTagCompound", "func_77978_p").invoke(stack);
            if (tag == null) { return null; }
            BoundedBytes bytes = new BoundedBytes();
            DataOutputStream output = new DataOutputStream(bytes);
            method(tag.getClass(), new Class<?>[] {DataOutput.class}, "write", "func_74734_a").invoke(tag, output);
            return bytes.toByteArray();
        }
    }

    private static Object field(Object target, String... names) throws ReflectiveOperationException {
        Class<?> type = target.getClass();
        ConcurrentMap<List<String>,Field> cache=FIELDS.get(type);List<String> key=Arrays.asList(names.clone());Field cached=cache.get(key);
        if(cached!=null){return cached.get(target);}
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            for (String name : names) {
                try { Field field = type.getDeclaredField(name); field.setAccessible(true);Field prior=cache.putIfAbsent(key,field);return (prior==null?field:prior).get(target); }
                catch (NoSuchFieldException absent) { /* 继续尝试当前版本的别名。 */ }
            }
        }
        throw failure("缺少库存字段");
    }
    private static Method method(Class<?> type, Class<?>[] parameters, String... names) throws ReflectiveOperationException {
        ConcurrentMap<MethodKey,Method> cache=METHODS.get(type);MethodKey key=new MethodKey(parameters,names);Method cached=cache.get(key);
        if(cached!=null){return cached;}
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            for (String name : names) {
                try { Method method = type.getDeclaredMethod(name, parameters); method.setAccessible(true);Method prior=cache.putIfAbsent(key,method);return prior==null?method:prior; }
                catch (NoSuchMethodException absent) { /* 继续尝试当前版本的别名。 */ }
            }
        }
        throw failure("缺少库存方法");
    }
    private static final class MethodKey {
        final Class<?>[] parameters;final String[] names;
        MethodKey(Class<?>[] parameters,String[] names){this.parameters=parameters.clone();this.names=names.clone();}
        @Override public int hashCode(){return 31*Arrays.hashCode(parameters)+Arrays.hashCode(names);}
        @Override public boolean equals(Object other){if(!(other instanceof MethodKey)){return false;}MethodKey key=(MethodKey)other;return Arrays.equals(parameters,key.parameters)&&Arrays.equals(names,key.names);}
    }
    private static final class BoundedBytes extends ByteArrayOutputStream {
        @Override public synchronized void write(int value) {
            if (count >= MAX_BYTES) { throw new IllegalArgumentException("NBT字节超限"); }
            super.write(value);
        }
        @Override public synchronized void write(byte[] bytes, int offset, int length) {
            if (length < 0 || count > MAX_BYTES - length) { throw new IllegalArgumentException("NBT字节超限"); }
            super.write(bytes, offset, length);
        }
    }
}
