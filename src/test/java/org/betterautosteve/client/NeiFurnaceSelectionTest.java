package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

public final class NeiFurnaceSelectionTest {
    private static int checks;
    private NeiFurnaceSelectionTest() { }

    public static void main(String[] args) throws Exception {
        NeiFurnacePreviewTest.Fixture basic = fixture(1, 1);
        FurnaceSelection selected = select(basic);
        check(selected.plan.steps.size() == 1 && selected.plan.roots.equals(Collections.singletonList(selected.nodeId)), "仅完整单根加工步骤");
        check(selected.snapshotId.equals(selected.plan.snapshotId) && selected.nodeId == 0, "保留冻结快照和节点身份");
        check(selected.recipeKey.equals("smelting") && selected.output.equals("ingot") && selected.input.equals("ore"), "保留实际路线与输入产物");
        check(selected.target == 1 && selected.outputPerRun == 1 && selected.runs == 1 && selected.surplus == 0, "保留真实数量");
        check(selected.inputsPerRun.equals(Collections.singletonMap("ore", 1L)), "不加入轮播燃料");
        check(selected.plan.steps.get(0).node.returnsPerRun.isEmpty(), "不虚构返还");
        check(!selected.snapshotId.equals(select(fixture(1, 1)).snapshotId), "独立捕获不复用旧快照");
        FurnaceSelection multi = select(fixture(3, 2));
        check(multi.target == 3 && multi.outputPerRun == 2 && multi.runs == 2 && multi.surplus == 1, "归一化结果Count0不覆盖物化产率");
        immutable(selected);
        rejectPublic(basic);
        NeiFurnacePreviewTest.Fixture handler = fixture(1, 1); handler.recipe.put("handlerName", "codechicken.nei.recipe.ShapedRecipeHandler"); reject(handler);
        NeiFurnacePreviewTest.Fixture subclass = fixture(1, 1); subclass.recipe.put("handlerName", "codechicken.nei.recipe.FurnaceRecipeHandler$Other"); reject(subclass);
        NeiFurnacePreviewTest.Fixture returns = fixture(1, 1); returns.input.put("container", true); reject(returns);
        NeiFurnacePreviewTest.Fixture two = fixture(1, 1); two.math.put("recipeIngredients", Arrays.asList(two.input, two.item("fuel", 1))); reject(two);
        NeiFurnacePreviewTest.Fixture amount = fixture(2, 1); amount.leaf.put("requestedAmount", 1L); amount.leaf.put("producedAmount", 1L); reject(amount);
        NeiFurnacePreviewTest.Fixture snapshot = fixture(1, 1); snapshot.ui.put("useInventorySnapshot", true); reject(snapshot);
        NeiFurnacePreviewTest.Fixture late = fixture(1, 1); late.access.late = () -> late.root.put("requestedAmount", 2L); reject(late);
        NeiFurnacePreviewTest.Fixture lateHandler = fixture(1, 1); lateHandler.access.late = () -> lateHandler.recipe.put("handlerName", "other"); reject(lateHandler);
        NeiFurnacePreviewTest.Fixture lateRaw = fixture(1, 1); lateRaw.access.late = () -> ((NeiFurnacePreviewTest.SrgStack) lateRaw.output.get("itemStack")).field_77994_a++; reject(lateRaw);
        NeiFurnacePreviewTest.Fixture lateNbt = fixture(1, 1); lateNbt.access.late = () -> ((NeiFurnacePreviewTest.SrgStack) lateNbt.input.get("itemStack")).field_77990_d = new Object(); reject(lateNbt);
        // 数量入口继续不可执行；旧工作台入口不因新类型捕获而扩权。
        Map<String, Object> preview = fixture(1, 1).preview();
        check(Boolean.FALSE.equals(preview.get("executable")), "预览仍不可执行");
        try { basic.adapter.captureFields(basic.screen, "old"); throw new AssertionError("旧入口接受熔炉"); }
        catch (ReflectiveOperationException expected) { checks++; }
        revalidate();
        System.out.println("NeiFurnaceSelectionTest: " + checks + " checks passed");
    }

    private static void revalidate() throws Exception {
        String snapshotId = "furnace-original-snapshot";
        NeiFurnacePreviewTest.Fixture basic = fixture(1, 1);
        FurnaceSelection first = select(basic, snapshotId);
        FurnaceSelection second = select(basic, snapshotId);
        check(snapshotId.equals(first.snapshotId) && snapshotId.equals(second.plan.snapshotId), "重验保留原快照ID");
        check(first != second && first.plan != second.plan, "重验重新捕获而不复用旧计划");
        check(first.nodeId == second.nodeId && first.plan.roots.equals(second.plan.roots)
                && first.recipeKey.equals(second.recipeKey) && first.input.equals(second.input)
                && first.output.equals(second.output) && first.target == second.target
                && first.outputPerRun == second.outputPerRun && first.runs == second.runs
                && first.surplus == second.surplus && first.inputsPerRun.equals(second.inputsPerRun)
                && first.plan.steps.get(0).node.dependencies.equals(second.plan.steps.get(0).node.dependencies)
                && first.plan.steps.get(0).node.returnsPerRun.equals(second.plan.steps.get(0).node.returnsPerRun), "同一树完整数量和路线一致");
        check(!snapshotId.equals(select(fixture(1, 1)).snapshotId), "普通捕获仍生成新快照");
        FurnaceSelection target = select(fixture(2, 1), snapshotId);
        check(target.target == 2 && target.runs == 2 && target.target != first.target, "重验不缓存或覆盖当前数量");
        FurnaceSelection yield = select(fixture(3, 2), snapshotId);
        check(yield.outputPerRun == 2 && yield.runs == 2 && yield.surplus == 1, "重验保留产率份数余量");
        NeiFurnacePreviewTest.Fixture route = fixture(1, 1); route.recipe.put("key", "other-route");
        check(select(route, snapshotId).recipeKey.equals("other-route"), "路线变化不会被原快照ID掩盖");
        NeiFurnacePreviewTest.Fixture input = fixture(1, 1); input.input.put("identity", "other-input");
        check(select(input, snapshotId).inputsPerRun.equals(Collections.singletonMap("other-input", 1L)), "保留当前完整投入向量");
        NeiFurnacePreviewTest.Fixture output = fixture(1, 1);
        output.output.put("identity", "other-output"); output.materializedOutput.put("identity", "other-output");
        check(select(output, snapshotId).output.equals("other-output"), "保留当前产物身份");
        NeiFurnacePreviewTest.Fixture node = fixture(1, 1); node.math.put("items", Arrays.asList(node.leaf, node.root));
        FurnaceSelection renumbered = select(node, snapshotId);
        check(renumbered.nodeId == 1 && renumbered.plan.roots.equals(Collections.singletonList(1)), "节点和根身份变化保留给完整同树比较");
        NeiFurnacePreviewTest.Fixture late = fixture(1, 1); late.access.late = () -> late.root.put("requestedAmount", 2L); reject(late, snapshotId);
        NeiFurnacePreviewTest.Fixture raw = fixture(1, 1); raw.access.late = () -> ((NeiFurnacePreviewTest.SrgStack) raw.output.get("itemStack")).field_77994_a++; reject(raw, snapshotId);
        NeiFurnacePreviewTest.Fixture recipe = fixture(1, 1); recipe.access.late = () -> recipe.recipe.put("key", "late-route"); reject(recipe, snapshotId);
        NeiFurnacePreviewTest.Fixture handler = fixture(1, 1); handler.recipe.put("handlerName", "codechicken.nei.recipe.ShapedRecipeHandler"); reject(handler, snapshotId);
        NeiFurnacePreviewTest.Fixture two = fixture(1, 1); two.math.put("recipeIngredients", Arrays.asList(two.input, two.item("fuel", 1))); reject(two, snapshotId);
        reject(fixture(1, 1), null); reject(fixture(1, 1), "");
        try { basic.adapter.captureFurnaceSelection(basic.screen, snapshotId); throw new AssertionError("重验接受非原生屏幕"); }
        catch (ReflectiveOperationException expected) { checks++; }
        try { basic.adapter.captureFurnaceSelection(null, snapshotId); throw new AssertionError("重验接受空屏幕"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }

    private static FurnaceSelection select(NeiFurnacePreviewTest.Fixture fixture, String snapshotId) throws ReflectiveOperationException {
        return fixture.adapter.captureFurnaceSelectionFields(fixture.screen, snapshotId);
    }
    private static void reject(NeiFurnacePreviewTest.Fixture fixture, String snapshotId) throws Exception {
        try { select(fixture, snapshotId); throw new AssertionError("重验接受不支持或变化的树"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }

    private static NeiFurnacePreviewTest.Fixture fixture(long target, long yield) { return new NeiFurnacePreviewTest.Fixture(target, yield); }
    private static FurnaceSelection select(NeiFurnacePreviewTest.Fixture fixture) throws ReflectiveOperationException { return fixture.adapter.captureFurnaceSelectionFields(fixture.screen); }
    private static void reject(NeiFurnacePreviewTest.Fixture fixture) throws Exception {
        try { select(fixture); throw new AssertionError("不支持或变化的熔炉树被接受"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void rejectPublic(NeiFurnacePreviewTest.Fixture fixture) throws Exception {
        try { fixture.adapter.captureFurnaceSelection(fixture.screen); throw new AssertionError("非原生屏幕被接受"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void immutable(FurnaceSelection value) {
        try { value.inputsPerRun.put("fuel", 1L); throw new AssertionError("投入可以修改"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { value.plan.steps.clear(); throw new AssertionError("步骤可以修改"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { value.plan.roots.clear(); throw new AssertionError("根节点可以修改"); }
        catch (UnsupportedOperationException expected) { checks++; }
    }
    private static void check(boolean value, String message) { if (!value) { throw new AssertionError(message); } checks++; }
}
