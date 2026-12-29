package org.betterautosteve.client;

import java.util.LinkedHashMap;
import java.util.Map;

public final class GtMetaItemFluidGuardTest {
    private static int checks;
    private GtMetaItemFluidGuardTest() {}
    public static void main(String[] arguments) throws Exception {
        for (String suffix : new String[] {"01", "02", "03"}) {
            Fake fake = new Fake(); fake.name = "gregtech.common.items.MetaGeneratedItem" + suffix;
            check(!new GtMetaItemFluidGuard(fake).isFluid(fake.original, false, true), "精确普通GT类四证据均为空才解除" + suffix);
            check(fake.copies == 1 && fake.queries == 4 && fake.single != fake.original, "四个查询共享唯一副本");
            check(fake.single.stackSize == 1 && fake.original.stackSize == 64 && fake.single.tag != fake.original.tag
                    && Integer.valueOf(7).equals(fake.original.tag.get("keep")), "原64堆叠及NBT保留");
        }
        Fake fake = new Fake(); GtMetaItemFluidGuard guard = new GtMetaItemFluidGuard(fake);
        check(guard.isFluid(fake.original, true, true) && fake.copies == 0, "流体显示不走例外");
        check(guard.isFluid(fake.original, true, false) && fake.copies == 0, "显示独立于粗容器结果");
        check(!guard.isFluid(fake.original, false, false) && fake.copies == 0, "非粗容器旧路径不变");
        fake = machine();
        check(!new GtMetaItemFluidGuard(fake).isFluid(fake.original, false, true)
                && fake.copies == 1 && fake.queries == 2, "非流体载体的已注册机器方块按物品计件");
        fake = machine(); fake.ordinaryMachine = false;
        blocked(fake, "真正的GT流体载体及未解析机器元数据继续拒绝");
        fake = machine(); fake.registered = true;
        blocked(fake, "Forge注册的GT机器容器继续拒绝");
        fake = machine(); fake.registered = null;
        blocked(fake, "Forge容器识别返回未知继续拒绝");
        fake = machine(); fake.failure = 7;
        blocked(fake, "GT机器能力接口读取失败继续拒绝");
        fake = machine(); fake.name += "Child";
        blocked(fake, "未知GT机器物品子类无法沿用精确原生语义");
        for (String name : new String[] {"minecraft.Item", "gregtech.api.items.MetaBaseItem", "gregtech.common.items.MetaGeneratedItem01Child", "gregtech.common.items.MetaGeneratedItem04", null}) {
            fake = new Fake(); fake.name = name; check(new GtMetaItemFluidGuard(fake).isFluid(fake.original, false, true) && fake.queries == 0, "未知或子类不放行");
        }
        for (Object stats : new Object[] {new Long[0], new Long[] {0L}, new Long[] {-1L}, "wrong"}) {
            fake = new Fake(); fake.stats = stats; blocked(fake, "任意非null容量参数均拒绝");
        }
        for (Object capacity : new Object[] {-1, 1, 1000, 0L, "0", null}) {
            fake = new Fake(); fake.capacity = capacity; blocked(fake, "正负容量或错误类型拒绝");
        }
        for (Object fluid : new Object[] {new ZeroFluid(), new Object(), "wrong"}) {
            fake = new Fake(); fake.fluid = fluid; blocked(fake, "任意非null流体含零量拒绝");
        }
        for (Object registered : new Object[] {Boolean.TRUE, "false", 0, null}) {
            fake = new Fake(); fake.registered = registered; blocked(fake, "注册空满容器或类型未知拒绝");
        }
        for (int failure = 1; failure <= 6; failure++) {
            fake = new Fake(); fake.failure = failure; blocked(fake, "复制或API缺失抛错拒绝" + failure);
        }
        fake = new Fake(); fake.runtimeFailure = true; blocked(fake, "只读API运行异常仍拒绝");
        fake = new Fake(); fake.linkageFailure = true; blocked(fake, "可选API链接失败仍拒绝");
        fake = new Fake(); fake.sameCopy = true; blocked(fake, "原对象不能当副本查询");
        fake = new Fake(); fake.nullCopy = true; blocked(fake, "空副本拒绝");
        System.out.println("GtMetaItemFluidGuardTest: " + checks + " checks passed");
    }
    private static Fake machine() {
        Fake fake = new Fake();
        fake.name = "gregtech.common.blocks.ItemMachines";
        fake.ordinaryMachine = true;
        return fake;
    }
    private static void blocked(Fake fake, String reason) { check(new GtMetaItemFluidGuard(fake).isFluid(fake.original, false, true), reason); }
    private static void check(boolean condition, String reason) { if (!condition) { throw new AssertionError(reason); } checks++; }
    private static final class ZeroFluid { final int amount = 0; }
    public static final class Stack {
        public int stackSize = 64;
        public Map<String, Object> tag = new LinkedHashMap<String, Object>();
        public Stack() { tag.put("keep", 7); }
        public Stack copy() { Stack result = new Stack(); result.stackSize = stackSize; result.tag = new LinkedHashMap<String, Object>(tag); return result; }
    }
    private static final class Fake implements GtMetaItemFluidGuard.Access {
        final Stack original = new Stack(); Stack single;
        String name = "gregtech.common.items.MetaGeneratedItem01";
        Object stats, capacity = 0, fluid, registered = false;
        int copies, queries, failure;
        boolean sameCopy, nullCopy, runtimeFailure, linkageFailure, ordinaryMachine;
        @Override public Object singleCopy(Object value) throws ReflectiveOperationException {
            fail(1); copies++; if (nullCopy) { return null; } if (sameCopy) { return original; }
            single = (Stack) NeiPlanAdapter.copySingleStack(value); return single;
        }
        @Override public String itemClassName(Object value) throws ReflectiveOperationException { fail(2); return name; }
        @Override public Object stats(Object value) throws ReflectiveOperationException {
            query(value); fail(3);
            if (runtimeFailure) { throw new IllegalStateException("只读查询异常"); }
            if (linkageFailure) { throw new NoClassDefFoundError("缺API"); }
            return stats;
        }
        @Override public Object capacity(Object value) throws ReflectiveOperationException { query(value); fail(4); return capacity; }
        @Override public Object fluid(Object value) throws ReflectiveOperationException { query(value); fail(5); return fluid; }
        @Override public Object registered(Object value) throws ReflectiveOperationException { query(value); fail(6); return registered; }
        @Override public boolean ordinaryMachine(Object value) throws ReflectiveOperationException { query(value); fail(7); return ordinaryMachine; }
        private void query(Object value) { if (value != single || single.stackSize != 1) { throw new AssertionError("查询必须在相同原生单件副本"); } queries++; }
        private void fail(int step) throws ReflectiveOperationException { if (failure == step) { throw new NoSuchMethodException("精确API缺失"); } }
    }
}
