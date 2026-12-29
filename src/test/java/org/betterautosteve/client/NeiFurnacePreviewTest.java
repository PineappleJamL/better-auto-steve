package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class NeiFurnacePreviewTest {
    private static int checks;
    private NeiFurnacePreviewTest() {}
    public static void main(String[] args) throws Exception {
        if (args.length != 0) {
            if (args[0].equals("raw")) { rawStackChanges(); }
            else if (args[0].equals("normalized")) { normalizedRecipeResult(); }
            else if (args[0].startsWith("delegate")) { delegateChanges(args[0]); }
            else { unknownCollections(); }
            return;
        }
        Fixture basic = new Fixture(1, 1);
        Map<String, Object> result = basic.preview();
        check(Boolean.FALSE.equals(result.get("executable")), "数量预览不授执行许可");
        check(Boolean.TRUE.equals(result.get("adapted")), "明确只适配数量");
        check(((String) result.get("scope")).contains("燃料"), "说明未认证燃料");
        Map<?, ?> step = step(result);
        check(step.get("target").equals(1L) && step.get("outputPerRun").equals(1L), "保留真实树数量与产率");
        check(((Map<?, ?>) step.get("inputsPerRun")).equals(Collections.singletonMap("ore", 1L)), "只包含唯一真实原料，不虚构燃料");
        rejectOld(basic);
        Fixture multiYield = new Fixture(3, 2);
        Map<?, ?> yieldStep = step(multiYield.preview());
        check(yieldStep.get("runs").equals(2L) && yieldStep.get("surplus").equals(1L), "多产率按实际向上取整并保留余量");
        check(((Map<?, ?>) yieldStep.get("inputsPerRun")).get("ore").equals(1L), "多产率不改变单次原料");
        mutationRejected(result, "top", null);
        mutationRejected(result, "steps", null);
        mutationRejected(result, "roots", null);
        mutationRejected(result, "inputs", null);
        mutationRejected(result, "dependencies", null);
        mutationRejected(result, "row", null);
        Fixture workbench = new Fixture(1, 1); workbench.recipe.put("handlerName", "codechicken.nei.recipe.ShapedRecipeHandler"); reject(workbench);
        Fixture unknown = new Fixture(1, 1); unknown.recipe.put("handlerName", "codechicken.nei.recipe.FurnaceRecipeHandler$Other"); reject(unknown);
        Fixture twoInputs = new Fixture(1, 1); twoInputs.math.put("recipeIngredients", Arrays.asList(twoInputs.input, twoInputs.item("fuel", 1))); reject(twoInputs);
        Fixture foreignInput = new Fixture(1, 1); Map<String, Object> unrelated = foreignInput.item("fuel", 1); unrelated.put("recipeId", recipe("unrelated"));
        foreignInput.math.put("recipeIngredients", Arrays.asList(foreignInput.input, unrelated)); reject(foreignInput);
        Fixture twoOutputs = new Fixture(1, 1); twoOutputs.math.put("recipeResults", Arrays.asList(twoOutputs.materializedOutput, twoOutputs.item("extra", 1))); reject(twoOutputs);
        Fixture dependency = new Fixture(1, 1); dependency.leaf.put("prefItem", dependency.input); reject(dependency);
        Fixture perRunTwo = new Fixture(1, 1); perRunTwo.input.put("factor", 2L); perRunTwo.leaf.put("requestedAmount", 2L); perRunTwo.leaf.put("producedAmount", 2L); reject(perRunTwo);
        Fixture twoRoots = new Fixture(1, 1); twoRoots.math.put("rootSlots", Arrays.asList(twoRoots.root, twoRoots.leaf)); reject(twoRoots);
        Fixture noLeaf = new Fixture(1, 1); noLeaf.children.clear(); reject(noLeaf);
        Fixture extraNode = new Fixture(1, 1); extraNode.math.put("items", Arrays.asList(extraNode.root, extraNode.leaf, new LinkedHashMap<String, Object>())); reject(extraNode);
        Fixture snapshot = new Fixture(1, 1); snapshot.ui.put("useInventorySnapshot", true); reject(snapshot);
        Fixture initial = new Fixture(1, 1); initial.math.put("initialItems", Collections.singletonList(initial.input)); reject(initial);
        Fixture chance = new Fixture(1, 1); chance.input.put("chance", 9999L); reject(chance);
        Fixture fluid = new Fixture(1, 1); fluid.input.put("fluid", true); reject(fluid);
        Fixture returns = new Fixture(1, 1); returns.input.put("container", true); reject(returns);
        Fixture substituted = new Fixture(1, 1); substituted.root.put("ingrItem", substituted.item("other", 1)); reject(substituted);
        Fixture count = new Fixture(2, 1); count.root.put("multiplier", 1L); reject(count);
        Fixture vector = new Fixture(2, 1); vector.leaf.put("requestedAmount", 1L); vector.leaf.put("producedAmount", 1L); reject(vector);
        Fixture lateTarget = new Fixture(1, 1); lateTarget.access.late = () -> lateTarget.root.put("requestedAmount", 2L); reject(lateTarget);
        Fixture lateRecipe = new Fixture(1, 1); lateRecipe.access.late = () -> lateRecipe.output.put("recipeId", recipe("other")); reject(lateRecipe);
        Fixture lateList = new Fixture(1, 1); lateList.access.late = () -> lateList.children.get(lateList.root).clear(); reject(lateList);
        Fixture lateHandler = new Fixture(1, 1); lateHandler.access.late = () -> lateHandler.recipe.put("handlerName", "other"); reject(lateHandler);
        try { basic.adapter.captureFurnacePreview(basic.screen); throw new AssertionError("非真实屏幕被接受"); }
        catch (ReflectiveOperationException expected) { checks++; }
        rawStackChanges(); unknownCollections(); normalizedRecipeResult();
        delegateChanges("delegate-replace"); delegateChanges("delegate-referant");
        delegateChanges("delegate-name");
        Fixture unknownDelegate = new Fixture(1, 1); ((SrgStack) unknownDelegate.input.get("itemStack")).delegate = new UnknownDelegate(); reject(unknownDelegate);
        System.out.println("NeiFurnacePreviewTest: " + checks + " checks passed");
    }
    private static void rawStackChanges() throws Exception {
        Fixture count = new Fixture(1, 1); count.access.late = () -> ((SrgStack) count.output.get("itemStack")).field_77994_a++; reject(count);
        Fixture damage = new Fixture(1, 1); damage.access.late = () -> ((SrgStack) damage.recipe.get("result")).field_77991_e++; reject(damage);
        Fixture tag = new Fixture(1, 1); tag.access.late = () -> ((SrgStack) ((List<?>) tag.recipe.get("ingredients")).get(0)).field_77990_d = new Object(); reject(tag);
        Fixture item = new Fixture(1, 1); item.access.late = () -> ((SrgStack) item.input.get("itemStack")).field_151002_e = new Object(); reject(item);
        Fixture initialTag = new Fixture(1, 1); ((SrgStack) initialTag.input.get("itemStack")).field_77990_d = new Object(); reject(initialTag);
    }
    private static void unknownCollections() throws Exception {
        Fixture list = new Fixture(1, 1); list.math.put("items", new UnknownList(Arrays.asList(list.root, list.leaf))); reject(list);
        Fixture nested = new Fixture(1, 1); nested.children.put(nested.root, new UnknownList(Collections.singletonList(nested.leaf))); reject(nested);
        Fixture map = new Fixture(1, 1); UnknownMap custom = new UnknownMap(); custom.putAll(map.children); map.math.put("childrenOf", custom); reject(map);
    }
    private static void normalizedRecipeResult() throws Exception {
        Fixture normalized = new Fixture(3, 2);
        ((SrgStack) normalized.recipe.get("result")).field_77994_a = 0;
        Map<?, ?> row = step(normalized.preview());
        check(row.get("outputPerRun").equals(2L) && row.get("runs").equals(2L), "RecipeId归一化零Count不是实际产率");
        Fixture changed = new Fixture(1, 1);
        ((SrgStack) changed.recipe.get("result")).field_77994_a = 0;
        changed.access.late = () -> ((SrgStack) changed.recipe.get("result")).field_77994_a = 1;
        reject(changed);
    }
    private static void delegateChanges(String kind) throws Exception {
        Fixture changed = new Fixture(1, 1);
        SrgStack stack = (SrgStack) changed.output.get("itemStack");
        changed.access.late = () -> {
            if (kind.equals("delegate-replace")) { stack.delegate = new TestDelegate(new Object()); }
            else if (kind.equals("delegate-name")) { ((TestDelegate) stack.delegate).name = "changed-item"; }
            else { ((TestDelegate) stack.delegate).referant = new Object(); }
        };
        reject(changed);
    }
    private static Map<?, ?> step(Map<String, Object> result) { return (Map<?, ?>) ((List<?>) result.get("steps")).get(0); }
    @SuppressWarnings("unchecked")
    private static void mutationRejected(Map<String, Object> result, String where, Object ignored) {
        try {
            if (where.equals("top")) { result.put("executable", true); }
            else if (where.equals("steps")) { ((List<Object>) result.get("steps")).clear(); }
            else if (where.equals("roots")) { ((List<Object>) result.get("roots")).clear(); }
            else if (where.equals("inputs")) { ((Map<Object, Object>) step(result).get("inputsPerRun")).clear(); }
            else if (where.equals("row")) { ((Map<Object, Object>) step(result)).put("target", 99L); }
            else { ((List<Object>) step(result).get("dependencies")).add(99); }
            throw new AssertionError("返回结构可以修改：" + where);
        } catch (UnsupportedOperationException expected) { checks++; }
    }
    private static void rejectOld(Fixture f) throws Exception {
        try { f.adapter.captureFields(f.screen, "old"); throw new AssertionError("旧工作台入口接受炉子"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void reject(Fixture f) throws Exception {
        try { f.preview(); throw new AssertionError("不支持或变化的炉树被接受"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } checks++; }
    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) { result.put((String) pairs[i], pairs[i + 1]); }
        return result;
    }
    private static Map<String, Object> recipe(String key) {
        SrgStack result = new SrgStack(); result.field_77994_a = 0;
        return map("key", key, "handlerName", "codechicken.nei.recipe.FurnaceRecipeHandler", "ingredients", Collections.singletonList(new SrgStack()), "result", result);
    }
    private static Map<String, Object> node(Object ingredient, Object preferred, long amount, long multiplier) {
        return map("ingrItem", ingredient, "prefItem", preferred, "requestedAmount", amount, "producedAmount", amount,
                "containerAmount", 0L, "ingeritRequestedAmount", 0L, "isFluidDisplay", false, "isContainerItem", false, "multiplier", multiplier);
    }
    static final class Fixture {
        final Fake access = new Fake();
        final NeiPlanAdapter adapter = new NeiPlanAdapter(access);
        final Map<String, Object> recipe = recipe("smelting");
        final Map<String, Object> input = item("ore", 1);
        final Map<String, Object> output;
        final Map<String, Object> materializedOutput;
        final Map<String, Object> root, leaf, math, screen;
        final Map<String, Object> ui = map("useInventorySnapshot", false);
        final Map<Object, List<Object>> children = new IdentityHashMap<Object, List<Object>>();
        Fixture(long target, long yield) {
            long runs = target / yield + (target % yield == 0 ? 0 : 1);
            output = item("ingot", yield); materializedOutput = item("ingot", yield);
            root = node(output, output, target, runs); leaf = node(input, null, runs, runs);
            children.put(root, new ArrayList<Object>(Collections.singletonList(leaf)));
            Map<Object, Object> parents = new IdentityHashMap<Object, Object>(); parents.put(leaf, root);
            math = map("items", Arrays.asList(root, leaf), "rootSlots", Collections.singletonList(root), "childrenOf", children,
                    "parentOf", parents, "initialItems", Collections.emptyList(), "recipeIngredients", Collections.singletonList(input),
                    "recipeResults", Collections.singletonList(materializedOutput));
            screen = map("math", math, "uiState", ui);
        }
        Map<String, Object> item(String identity, long factor) { return map("identity", identity, "recipeId", recipe, "factor", factor, "chance", 10000L,
                "fluidCellAmount", 1, "container", false, "fluid", false, "foreign", false, "itemStack", new SrgStack()); }
        Map<String, Object> preview() throws ReflectiveOperationException { return adapter.captureFurnacePreviewFields(screen); }
    }
    static final class Fake implements NeiPlanAdapter.Access {
        Runnable late;
        int fluidCalls;
        @Override public Object field(Object owner, String name) { return ((Map<?, ?>) owner).get(name); }
        @Override public Object call(Object owner, String name, Object... arguments) {
            Map<?, ?> value = (Map<?, ?>) owner;
            if (name.equals("toJsonObject")) { return value.get("key"); }
            if (name.equals("getHandlerName")) { return value.get("handlerName"); }
            if (name.equals("emptyFactor")) { return ((Number) value.get("factor")).longValue() <= 0; }
            if (name.equals("getAmount")) { return value.get("factor"); }
            if (name.equals("getStackSize")) { return arguments[0]; }
            if (name.equals("isForeignBoxBoundary")) { return ((Map<?, ?>) arguments[0]).get("foreign"); }
            throw new AssertionError(name);
        }
        @Override public Map<String, Object> stack(Object bookmark) { return map("identity", ((Map<?, ?>) bookmark).get("identity")); }
        @Override public boolean fluid(Object bookmark) {
            // 最后一个叶子查询发生在根数量和配方均已读过之后。
            if (++fluidCalls == 6 && late != null) { late.run(); }
            return (Boolean) ((Map<?, ?>) bookmark).get("fluid");
        }
        @Override public boolean rawHasContainer(Object bookmark) { return (Boolean) ((Map<?, ?>) bookmark).get("container"); }
        @Override public Object itemStack(Object bookmark) { return ((Map<?, ?>) bookmark).get("itemStack"); }
        @Override public NeiPlanAdapter.RawStack rawStack(Object stack) throws ReflectiveOperationException {
            return NeiPlanAdapter.rawStackFields(stack, SrgStack.class, Object.class, Object.class, NativeDelegate.class, TestDelegate.class);
        }
    }
    static final class SrgStack {
        private Object field_151002_e = new Object();
        private NativeDelegate delegate = new TestDelegate(field_151002_e);
        private int field_77991_e;
        public int field_77994_a = 1;
        public Object field_77990_d;
    }
    private interface NativeDelegate { }
    private static final class UnknownDelegate implements NativeDelegate { }
    private static final class TestDelegate implements NativeDelegate {
        private Object referant;
        private String name = "test-item";
        private final Class<?> type = Object.class;
        TestDelegate(Object referant) { this.referant = referant; }
    }
    private static final class UnknownList extends ArrayList<Object> {
        private static final long serialVersionUID = 1L;
        UnknownList(java.util.Collection<?> values) { super(values); }
    }
    private static final class UnknownMap extends IdentityHashMap<Object, List<Object>> {
        private static final long serialVersionUID = 1L;
    }
}
