package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.IdentityHashMap;

public final class NeiPlanAdapterTest {
    private static int checks;
    private NeiPlanAdapterTest() {}
    public static void main(String[] args) throws Exception {
        Fake access = new Fake();
        NeiPlanAdapter adapter = new NeiPlanAdapter(access);
        Map<String, Object> recipe = map("key", "recipe-a", "handler", "codechicken.nei.recipe.ShapedRecipeHandler");
        Map<String, Object> input = item("ore", recipe, 2);
        Map<String, Object> output = item("plate", recipe, 1);
        Map<String, Object> leaf = node(input, null, 6);
        Map<String, Object> root = node(output, output, 3);
        Map<String, Object> materializedOutput = item("plate", recipe, 1);
        Map<Object, Object> children = new IdentityHashMap<Object, Object>();
        children.put(root, Collections.singletonList(leaf));
        Map<Object, Object> parents = new IdentityHashMap<Object, Object>(); parents.put(leaf, root);
        Map<String, Object> math = map("items", Arrays.asList(root, leaf), "rootSlots", Collections.singletonList(root),
                "childrenOf", children, "parentOf", parents, "initialItems", Collections.emptyList(),
                "recipeIngredients", Collections.singletonList(input), "recipeResults", Collections.singletonList(materializedOutput));
        Map<String, Object> screen = map("math", math, "uiState", map("useInventorySnapshot", false));
        ExecutionPlan plan = adapter.captureFields(screen, "snapshot");
        check(plan.steps.size() == 1 && plan.steps.get(0).node.target == 3, "只纳入配方节点保持树目标");
        check(plan.steps.get(0).batch(0, ExecutionPlan.Mode.ONE_RECIPE).inputs.get("ore") == 2L,
                "每份数量使用getStackSize(getAmount(1))而非一件");
        check(access.wrongStackSizeCalls == 0, "不误用getStackSize(1)");
        leaf.put("requestedAmount", 999L); leaf.put("producedAmount", 999L); reject(adapter, screen);
        leaf.put("requestedAmount", 6L); leaf.put("producedAmount", 6L);
        Map<String, Object> differentInput = item("wrong-ore", recipe, 2);
        leaf.put("ingrItem", differentInput); reject(adapter, screen); leaf.put("ingrItem", input);
        Map<String, Object> wrongRecipeInput = item("ore", map("key", "wrong-recipe"), 2);
        leaf.put("ingrItem", wrongRecipeInput); reject(adapter, screen); leaf.put("ingrItem", input);
        root.put("multiplier", 999L); reject(adapter, screen); root.put("multiplier", 3L);
        materializedOutput.put("factor", 2L); reject(adapter, screen); materializedOutput.put("factor", 1L);
        math.put("initialItems", Collections.singletonList(input)); reject(adapter, screen);
        math.put("initialItems", Collections.emptyList());
        ((Map<?, ?>) screen.get("uiState")).clear(); screen.put("uiState", map("useInventorySnapshot", true));
        reject(adapter, screen); screen.put("uiState", map("useInventorySnapshot", false));
        output.put("chance", 9999L); reject(adapter, screen); output.put("chance", 10000L);
        input.put("factor", 0L); reject(adapter, screen); input.put("factor", 2L);
        input.put("fluidCellAmount", 1000); reject(adapter, screen); input.put("fluidCellAmount", 1);
        root.put("producedAmount", 4L); reject(adapter, screen); root.put("producedAmount", 3L);
        root.put("ingeritRequestedAmount", 1L); reject(adapter, screen); root.put("ingeritRequestedAmount", 0L);
        children.put(root, Collections.emptyList()); reject(adapter, screen);
        children.put(root, Collections.singletonList(leaf));
        input.put("container", true); reject(adapter, screen); input.put("container", false);
        output.put("rawContainer", true); rejectReason(adapter, screen, "plate", "返还"); output.put("rawContainer", false);
        int beforeFluid = access.fluidCalls;
        output.put("rawContainer", true); access.failFluid = true;
        rejectReason(adapter, screen, "plate", "返还");
        check(access.fluidCalls == beforeFluid, "原始返还门先拒绝，不查询或放松流体例外");
        output.put("rawContainer", false); access.failFluid = false;
        input.put("fluid", true); rejectReason(adapter, screen, "ore", "流体"); input.put("fluid", false);
        output.put("foreign", true); reject(adapter, screen); output.put("foreign", false);
        recipe.put("handler", "machine"); reject(adapter, screen);
        recipe.put("handler", "codechicken.nei.recipe.ShapelessRecipeHandler");
        check(adapter.captureFields(screen, "snapshot").steps.size() == 1, "支持普通无序合成书签预览");
        Fake slow=new Fake();slow.timeStep=10000000L;
        check(new NeiPlanAdapter(slow).captureFields(screen,"slow").steps.size()==1&&slow.clock>50000000L,
                "稳定完整树累计超过50ms仍完成语义及原字段核验");
        try { adapter.capture(screen, "bad-screen"); throw new AssertionError("非真实屏幕被接受"); }
        catch (ReflectiveOperationException expected) { checks++; }
        CopyStack original = new CopyStack();
        CopyStack single = (CopyStack) NeiPlanAdapter.copySingleStack(original);
        check(single != original && single.stackSize == 1 && original.stackSize == 999,
                "单件身份副本不修改原聚合Count");
        check(single.tag != null && single.tag.isEmpty() && single.tag != original.tag,
                "原生copy保留空NBT及副本独立性");
        SrgStack srg = new SrgStack();
        SrgStack srgSingle = (SrgStack) NeiPlanAdapter.copySingleStack(srg);
        check(srgSingle.field_77994_a == 1 && srg.field_77994_a == 9, "支持正式SRG拷贝及件数字段");
        System.out.println("NeiPlanAdapterTest: " + checks + " checks passed");
    }
    private static Map<String, Object> node(Object ingr, Object pref, long count) {
        return map("ingrItem", ingr, "prefItem", pref, "requestedAmount", count, "producedAmount", count,
                "containerAmount", 0L, "ingeritRequestedAmount", 0L, "isFluidDisplay", false, "isContainerItem", false,
                "multiplier", count);
    }
    private static Map<String, Object> item(String identity, Object recipe, long factor) {
        return map("identity", identity, "recipeId", recipe, "factor", factor, "chance", 10000L,
                "fluidCellAmount", 1, "container", false, "rawContainer", false, "fluid", false, "foreign", false);
    }
    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) { result.put((String) pairs[i], pairs[i + 1]); }
        return result;
    }
    private static void reject(NeiPlanAdapter adapter, Object screen) throws Exception {
        try { adapter.captureFields(screen, "snapshot"); }
        catch (ReflectiveOperationException expected) { checks++; return; }
        throw new AssertionError("未支持语义应阻断预览");
    }
    private static void rejectReason(NeiPlanAdapter adapter, Object screen, String item, String cause) throws Exception {
        try { adapter.captureFields(screen, "snapshot"); throw new AssertionError("未支持物品必须拒绝"); }
        catch (ReflectiveOperationException expected) {
            check(expected.getMessage().contains(item) && expected.getMessage().contains(cause), "拒绝应指出具体物品与返还／流体分支");
        }
    }
    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); } checks++;
    }
    private static final class Fake implements NeiPlanAdapter.Access {
        final NeiPlanAdapter.Access nativeFields=(NeiPlanAdapter.Access)(Object)new NeiGenericMachineSelectionTest.Fixture().access;
        final Map<Object,Object> rawStacks=new IdentityHashMap<Object,Object>();
        int wrongStackSizeCalls, fluidCalls;
        boolean failFluid;
        long clock,timeStep;
        @Override public long nanoTime(){clock+=timeStep;return clock;}
        @Override public Object field(Object owner, String name) { return ((Map<?, ?>) owner).get(name); }
        @Override public Object call(Object owner, String name, Object... arguments) {
            Map<?, ?> value = (Map<?, ?>) owner;
            if (name.equals("toJsonObject")) { return value.get("key"); }
            if (name.equals("getHandlerName")) { return value.get("handler"); }
            if (name.equals("emptyFactor")) { return ((Number) value.get("factor")).longValue() <= 0; }
            if (name.equals("getAmount")) { return value.get("factor"); }
            if (name.equals("getStackSize")) {
                if (((Number) arguments[0]).longValue() != ((Number) value.get("factor")).longValue()) {
                    wrongStackSizeCalls++;
                }
                return arguments[0];
            }
            if (name.equals("hasContainerItem")) { return ((Map<?, ?>) arguments[0]).get("container"); }
            if (name.equals("isForeignBoxBoundary")) { return ((Map<?, ?>) arguments[0]).get("foreign"); }
            throw new AssertionError(name);
        }
        @Override public Map<String, Object> stack(Object bookmark) { return map("identity", ((Map<?, ?>) bookmark).get("identity")); }
        @Override public boolean fluid(Object bookmark) {
            fluidCalls++; if (failFluid) { throw new AssertionError("返还门后不应查询流体"); }
            return (Boolean) ((Map<?, ?>) bookmark).get("fluid");
        }
        @Override public boolean rawHasContainer(Object bookmark) {
            Map<?, ?> value = (Map<?, ?>) bookmark;
            return (Boolean) value.get("container") || (Boolean) value.get("rawContainer");
        }
        @Override public Object itemStack(Object bookmark) {
            Object stack=rawStacks.get(bookmark);
            if(stack==null){stack=new NeiGenericMachineSelectionTest.Raw((String)((Map<?,?>)bookmark).get("identity"),1);rawStacks.put(bookmark,stack);}
            return stack;
        }
        @Override public NeiPlanAdapter.RawStack rawStack(Object stack)throws ReflectiveOperationException{return nativeFields.rawStack(stack);}
    }

    public static final class CopyStack {
        public int stackSize = 999;
        public Map<String, Object> tag = new LinkedHashMap<String, Object>();
        public CopyStack copy() {
            CopyStack result = new CopyStack();
            result.stackSize = stackSize;
            result.tag = tag == null ? null : new LinkedHashMap<String, Object>(tag);
            return result;
        }
    }

    public static final class SrgStack {
        public int field_77994_a = 9;
        public SrgStack func_77946_l() { return new SrgStack(); }
    }
}
