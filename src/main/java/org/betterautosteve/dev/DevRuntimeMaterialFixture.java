package org.betterautosteve.dev;

import org.betterautosteve.client.PlayerInventoryReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只为隔离验收准备固定材料；任何真实搬运仍交给唯一产品运行器。 */
public final class DevRuntimeMaterialFixture {
    private static final String COBBLE = "21:minecraft:cobblestone:0:null";
    private static final String SLAB = "21:minecraft:wooden_slab:4:null";
    private static final String CHEST = "15:minecraft:chest:0:null";
    private final Access access;
    private boolean attempted;
    public DevRuntimeMaterialFixture() { this(new ReflectiveAccess()); }
    DevRuntimeMaterialFixture(Access access) { if (access == null) { throw new IllegalArgumentException("缺少夹具接口"); } this.access = access; }

    public synchronized Map<String,Object> prepare(Object serverPlayer) throws ReflectiveOperationException {
        if (attempted) { throw failure("本材料夹具已尝试，不重建、不重发"); }
        // 首次尝试即封闭，创建、种料或读回失败都保留事实，绝不自动寻找第二处位置。
        attempted = true;
        Map<String,Object> location = access.prepare(serverPlayer);
        Object chest = access.chest(serverPlayer, location);
        if (chest == null) { throw failure("新创建箱对象未确认"); }
        for (int slot = 0; slot < 27; slot++) {
            if (!matches(access.stack(chest,slot),slot == 0 ? COBBLE : null,slot == 0 ? 12 : 0)) {
                throw failure("新箱初始12圆石或其余空槽不符；未覆盖材料");
            }
        }
        if (access.chest(serverPlayer,location) != chest) { throw failure("新箱物理对象已改变；未种料"); }
        access.seed(chest,0);
        access.seed(chest,1);
        access.dirty(chest);
        List<Object> materials = new ArrayList<Object>();
        for (int slot = 0; slot < 27; slot++) {
            Map<String,Object> observed = access.stack(chest,slot);
            String expected = slot == 0 ? SLAB : slot == 1 ? CHEST : null;
            int count = slot == 0 ? 8 : slot == 1 ? 1 : 0;
            if (!matches(observed,expected,count)) { throw failure("固定材料种料读回不符，保留真实库存不重试"); }
            if (slot < 2) {
                Map<String,Object> material = new LinkedHashMap<String,Object>();
                material.put("slot",slot); material.put("identity",observed.get("identity")); material.put("count",count);
                materials.add(Collections.unmodifiableMap(material));
            }
        }
        if (access.chest(serverPlayer,location) != chest) { throw failure("种料后箱对象已改变；不报告成功"); }
        Map<String,Object> result = new LinkedHashMap<String,Object>();
        for (String key : new String[]{"x","y","z","dimension"}) { result.put(key,location.get(key)); }
        result.put("testFixture",true); result.put("runtimeMaterialFixture",true);
        result.put("slabIdentity",SLAB); result.put("chestIdentity",CHEST);
        result.put("materials",Collections.unmodifiableList(materials)); result.put("all27SlotsVerified",true);
        return Collections.unmodifiableMap(result);
    }
    private static boolean matches(Map<String,Object> observed,String identity,int count) {
        Object actual = observed.get("count");
        return actual instanceof Number && ((Number)actual).longValue() == count
                && (identity == null ? observed.get("identity") == null : identity.equals(observed.get("identity")));
    }
    interface Access {
        Map<String,Object> prepare(Object player) throws ReflectiveOperationException;
        Object chest(Object player,Map<String,Object> location) throws ReflectiveOperationException;
        Map<String,Object> stack(Object chest,int slot) throws ReflectiveOperationException;
        void seed(Object chest,int slot) throws ReflectiveOperationException;
        void dirty(Object chest) throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        private final DevChestFixture fixture = new DevChestFixture();
        @Override public Map<String,Object> prepare(Object player)throws ReflectiveOperationException { return fixture.prepare(player); }
        @Override public Object chest(Object player,Map<String,Object> location)throws ReflectiveOperationException {
            Object world = field(player,"worldObj","field_70170_p");
            if (Boolean.TRUE.equals(field(world,"isRemote","field_72995_K"))) { throw failure("需要服务端世界"); }
            Object tile = method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o")
                    .invoke(world,location.get("x"),location.get("y"),location.get("z"));
            if (tile == null || tile.getClass() != Class.forName("net.minecraft.tileentity.TileEntityChest")
                    || ((Number)method(tile.getClass(),new Class<?>[0],"getSizeInventory","func_70302_i_").invoke(tile)).intValue() != 27) {
                throw failure("新箱类型或槽数已改变");
            }
            return tile;
        }
        @Override public Map<String,Object> stack(Object chest,int slot)throws ReflectiveOperationException {
            Object stack = method(chest.getClass(),new Class<?>[]{int.class},"getStackInSlot","func_70301_a").invoke(chest,slot);
            return new PlayerInventoryReader().captureStack(stack);
        }
        @Override public void seed(Object chest,int slot)throws ReflectiveOperationException {
            if (slot != 0 && slot != 1) { throw failure("固定材料槽无效"); }
            Class<?> item = Class.forName("net.minecraft.item.Item");
            Object value = Class.forName("cpw.mods.fml.common.registry.GameRegistry").getMethod("findItem",String.class,String.class)
                    .invoke(null,"minecraft",slot == 0 ? "wooden_slab" : "chest");
            if (value == null) { throw failure("原版固定材料注册项缺失"); }
            Class<?> stack = Class.forName("net.minecraft.item.ItemStack");
            Object material = stack.getConstructor(item,int.class,int.class).newInstance(value,slot == 0 ? 8 : 1,slot == 0 ? 4 : 0);
            method(chest.getClass(),new Class<?>[]{int.class,stack},"setInventorySlotContents","func_70299_a").invoke(chest,slot,material);
        }
        @Override public void dirty(Object chest)throws ReflectiveOperationException {
            method(chest.getClass(),new Class<?>[0],"markDirty","func_70296_d").invoke(chest);
        }
    }
    private static Object field(Object target,String... names)throws ReflectiveOperationException {
        for(Class<?> type=target.getClass();type!=null;type=type.getSuperclass()) {
            for(String name:names) { try { Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(target); }catch(NoSuchFieldException absent){/* 精确版本别名。 */} }
        }
        throw failure("夹具字段缺失");
    }
    private static Method method(Class<?> type,Class<?>[] arguments,String... names)throws ReflectiveOperationException {
        for(String name:names) {try{return type.getMethod(name,arguments);}catch(NoSuchMethodException absent){/* 精确版本别名。 */}}
        throw failure("夹具方法缺失");
    }
    private static ReflectiveOperationException failure(String message){return new ReflectiveOperationException(message);}
}
