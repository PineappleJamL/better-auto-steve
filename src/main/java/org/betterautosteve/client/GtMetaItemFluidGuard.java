package org.betterautosteve.client;

import java.lang.reflect.Method;

/** 按本版GT物品能力纠正NEI流体容器误判。 */
public final class GtMetaItemFluidGuard {
    private static final String MACHINE_ITEM = "gregtech.common.blocks.ItemMachines";
    private final Access access;
    public GtMetaItemFluidGuard() { this(new ReflectiveAccess()); }
    GtMetaItemFluidGuard(Access access) {
        if (access == null) { throw new IllegalArgumentException("缺少GT流体核对接口"); }
        this.access = access;
    }
    public boolean isFluid(Object stack, boolean fluidDisplay, boolean coarseFluid) {
        if (fluidDisplay) { return true; }
        if (!coarseFluid) { return false; }
        try {
            Object single = access.singleCopy(stack);
            if (single == null || single == stack) { return true; }
            String itemClass = access.itemClassName(single);
            if (MACHINE_ITEM.equals(itemClass)) {
                return !access.ordinaryMachine(single) || !Boolean.FALSE.equals(access.registered(single));
            }
            if (!known(itemClass)) { return true; }
            // 同一原生深拷贝只读核对四项；空统计数组、零量流体及注册空容器都不是普通物品证明。
            if (access.stats(single) != null) { return true; }
            Object capacity = access.capacity(single);
            if (!(capacity instanceof Integer) || ((Integer) capacity).intValue() != 0) { return true; }
            if (access.fluid(single) != null) { return true; }
            Object registered = access.registered(single);
            return !(registered instanceof Boolean) || ((Boolean) registered).booleanValue();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // 缺少精确API或第三方只读查询失败，保留原来的容器拒绝，绝不推测为空。
            return true;
        }
    }
    private static boolean known(String name) {
        return "gregtech.common.items.MetaGeneratedItem01".equals(name)
                || "gregtech.common.items.MetaGeneratedItem02".equals(name)
                || "gregtech.common.items.MetaGeneratedItem03".equals(name);
    }
    interface Access {
        Object singleCopy(Object stack) throws ReflectiveOperationException;
        String itemClassName(Object single) throws ReflectiveOperationException;
        boolean ordinaryMachine(Object single) throws ReflectiveOperationException;
        Object stats(Object single) throws ReflectiveOperationException;
        Object capacity(Object single) throws ReflectiveOperationException;
        Object fluid(Object single) throws ReflectiveOperationException;
        Object registered(Object single) throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        @Override public Object singleCopy(Object stack) throws ReflectiveOperationException { return NeiPlanAdapter.copySingleStack(stack); }
        @Override public String itemClassName(Object single) throws ReflectiveOperationException { return item(single).getClass().getName(); }
        @Override public boolean ordinaryMachine(Object single) throws ReflectiveOperationException {
            ClassLoader loader = single.getClass().getClassLoader();
            Class<?> machine = Class.forName(MACHINE_ITEM, false, loader);
            Class<?> metaType = Class.forName("gregtech.api.interfaces.metatileentity.IMetaTileEntity", false, loader);
            Class<?> carrier = Class.forName("gregtech.api.interfaces.metatileentity.IFluidContainerItemMetaTile", false, loader);
            if (item(single).getClass() != machine) { return false; }
            Method lookup = machine.getMethod("getMetaTileEntity", single.getClass());
            if (lookup.getDeclaringClass() != machine || lookup.getReturnType() != metaType
                    || !java.lang.reflect.Modifier.isStatic(lookup.getModifiers())) { return false; }
            Object meta = lookup.invoke(null, single);
            // ItemMachines的getCapacity读取已放置机器的储液容量，物品可否盛液由元机器的载体接口决定。
            return metaType.isInstance(meta) && !carrier.isInstance(meta);
        }
        @Override public Object stats(Object single) throws ReflectiveOperationException {
            return query(single, "gregtech.api.items.MetaGeneratedItem", "getFluidContainerStats", Long[].class);
        }
        @Override public Object capacity(Object single) throws ReflectiveOperationException {
            return query(single, "gregtech.api.items.MetaBaseItem", "getCapacity", Integer.TYPE);
        }
        @Override public Object fluid(Object single) throws ReflectiveOperationException {
            Class<?> type = Class.forName("net.minecraftforge.fluids.FluidStack", false, single.getClass().getClassLoader());
            return query(single, "gregtech.api.items.MetaBaseItem", "getFluid", type);
        }
        @Override public Object registered(Object single) throws ReflectiveOperationException {
            ClassLoader loader = single.getClass().getClassLoader();
            Class<?> stack = Class.forName("net.minecraft.item.ItemStack", false, loader);
            Method method = Class.forName("net.minecraftforge.fluids.FluidContainerRegistry", false, loader).getMethod("isContainer", stack);
            if (method.getReturnType() != Boolean.TYPE) { throw new NoSuchMethodException("isContainer返回类型不符"); }
            return method.invoke(null, single);
        }
        private static Object query(Object single, String ownerName, String methodName, Class<?> result) throws ReflectiveOperationException {
            ClassLoader loader = single.getClass().getClassLoader();
            Class<?> stack = Class.forName("net.minecraft.item.ItemStack", false, loader);
            Class<?> owner = Class.forName(ownerName, false, loader);
            Object item = item(single);
            Class<?> exact = Class.forName(item.getClass().getName(), false, loader);
            if (!known(exact.getName()) || item.getClass() != exact || !owner.isInstance(item)) { throw new NoSuchMethodException("GT精确物品类不符"); }
            Method method = exact.getMethod(methodName, stack);
            if (method.getDeclaringClass() != owner || method.getReturnType() != result) { throw new NoSuchMethodException("GT只读流体方法归属或返回类型不符"); }
            return method.invoke(item, single);
        }
        private static Object item(Object stack) throws ReflectiveOperationException {
            if (stack == null) { throw new ReflectiveOperationException("单件物品副本缺失"); }
            Class<?> type = Class.forName("net.minecraft.item.ItemStack", false, stack.getClass().getClassLoader());
            if (stack.getClass() != type) { throw new ReflectiveOperationException("不是精确原生ItemStack"); }
            Method method;
            try { method = type.getMethod("getItem"); }
            catch (NoSuchMethodException absent) { method = type.getMethod("func_77973_b"); }
            Object item = method.invoke(stack);
            if (item == null) { throw new ReflectiveOperationException("物品类型缺失"); }
            return item;
        }
    }
}
