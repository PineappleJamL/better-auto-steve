package org.betterautosteve.client;

import org.betterautosteve.client.NeiGenericMachineSelectionTest.Raw;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.plan.ExecutionPlan.Node;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 2.9.1 压缩箱第 9 页第 33 组原书签。按行顺序和余产重建树，前 32 个节点与现场日志核对。
 * 书签没有保存实时物化格。模拟同一槽允许两种等量黑曜石板、同一凝固机供应两条展示边。
 */
public final class FormalGroup33Test extends FormalGroup27Test {
    private static final String CHEST = "29:avaritiaddons:CompressedChest:0:null";
    private static final String DENSE = "19:IC2:itemDensePlates:7:null";
    private static final String PLATE = "23:gregtech:gt.metaitem.01:11804:null";
    private static final String REPRESENTATIVE = "20:TConstruct:materials:18:null";
    private static final String MOLTEN = "15:molten.obsidian:null";
    private final Map<String,Recipe> producers = new LinkedHashMap<>();
    private final Map<String,Long> surplus = new LinkedHashMap<>();

    private FormalGroup33Test() throws Exception {
        super(33, 107, 31, false);
        List<Object> inputs = new ArrayList<>(), outputs = new ArrayList<>();
        for (Recipe recipe : recipes.values()) {
            String output = recipe.outputs.keySet().iterator().next();
            require(recipe.outputs.size() == 1 && producers.put(output, recipe) == null, "产物路线不唯一");
            inputs.addAll(recipe.inputs.values());
            outputs.addAll(recipe.outputs.values());
            if (output.equals(DENSE)) {
                require(recipe.declared.size() == 2 && recipe.inputs.size() == 3
                        && factor(recipe.inputs.get(PLATE)) == 9 && factor(recipe.inputs.get(REPRESENTATIVE)) == 9,
                        "需要复现单个正消耗槽与两条等量书签");
                // 原书签顺序为 GT 板、电路、代表物。只为物化配方建立两个槽，绝不删除书签行。
                recipe.parts.remove(2);
                recipe.inputs.get(REPRESENTATIVE).put("permutations", recipe.inputs.get(PLATE).get("permutations"));
                recipe.finish();
            } else if (recipe.id.get("handlerName").equals("codechicken.nei.recipe.ShapedRecipeHandler")) {
                recipe.parts.clear();
                for (Raw raw : recipe.declared) {
                    int n = recipe.parts.size();
                    Map<String,Object> cell = f.ingredient(raw.identity, 1);
                    cell.put("relx", 25 + n / 3 * 18);
                    cell.put("rely", 6 + n % 3 * 18);
                    recipe.parts.add(cell);
                }
                recipe.finish();
            }
        }
        f.parents.clear();
        f.children.clear();
        Map<String,Object> goal = producers.get(CHEST).outputs.get(CHEST);
        build(null, goal, (Long) call(goal, "getAmount"));
        f.math.put("items", tree);
        f.math.put("rootSlots", Collections.singletonList(tree.get(0)));
        f.math.put("recipeIngredients", inputs);
        f.math.put("recipeResults", outputs);
    }

    private void build(Object parent, Map<String,Object> input, long need) {
        String item = (String) input.get("identity");
        String selected = item.equals(REPRESENTATIVE) ? PLATE : item;
        Recipe recipe = producers.get(selected);
        if (recipe == null) {
            append(parent, input, null, need);
            return;
        }
        Map<String,Object> output = recipe.outputs.get(selected);
        Object here = append(parent, input, output, need);
        long available = surplus.getOrDefault(selected, 0L);
        long runs = (Math.max(0, need - available) + factor(output) - 1) / factor(output);
        surplus.put(selected, available + runs * factor(output) - need);
        for (Map<String,Object> child : recipe.inputs.values()) {
            if (factor(child) > 0) { build(here, child, factor(child) * runs); }
        }
    }

    private void replay() throws Exception {
        RecipeTreeSnapshot snapshot = adapter.captureTreeSnapshotFields(f.screen, "group-33");
        require(snapshot.nodes.size() == 70 && snapshot.nodes.get(0).requestedAmount == 1, "压缩箱原树规模或目标不符");
        require(snapshot.nodes.get(11).requestedAmount == 2592 && snapshot.nodes.get(14).requestedAmount == 2592
                && snapshot.nodes.get(59).requestedAmount == 1296 && snapshot.nodes.get(62).requestedAmount == 1296
                && snapshot.nodes.get(60).requestedAmount == 5 && snapshot.nodes.get(63).requestedAmount == 4,
                "必须保留展示分支及抽液余产造成的叶子差异");
        NeiPlanAdapter.RouteSelections routes = adapter.captureLogisticsFields(f.screen, "group-33").routes;
        ExecutionPlan plan = routes.plan;
        require(plan.unavailableRecipes.isEmpty(), "压缩箱有未认证配方 " + plan.unavailableRecipes);
        require(snapshot.matchesConfigurationTree(plan, routes.workbenches),
                "原树与严格计划不符 " + snapshot.configurationTreeMismatch(plan));
        require(ConfigurationClient.configurationRoutes(snapshot, null, () -> routes).plan == plan,
                "配置必须使用完整严格计划");
        HashSet<String> captured = new HashSet<>();
        for (ExecutionPlan.Step step : plan.treeSteps) { captured.add(step.node.recipeKey); }
        require(captured.equals(recipes.keySet()) && plan.treeSteps.size() == 39 && routes.machines.size() == 37,
                "折叠展示副本不得丢失真实配方或生成孤立机器");
        require(routes.workbenches.size() == 2, "两张工作台配方都应保留");
        for (WorkbenchSelection table : routes.workbenches) {
            require(table.nodeId == 34 || table.nodeId == 43, "工作台原树编号发生变化");
            List<Raw> cells = recipes.get(table.recipeKey).declared;
            require(cells.size() == 9, "工作台声明应为九格");
            for (int cell = 0; cell < 9; cell++) {
                // NEI 配方声明按列，工作台实际格按行。
                require(cells.get(cell % 3 * 3 + cell / 3).identity.equals(table.grid.get(cell)), "工作台格位错误 " + cell);
            }
        }
        for (int id : new int[]{9, 57}) {
            Node node = SerialRecipeConfiguration.recipe(plan, id);
            require(node.output.equals(DENSE) && node.target == (id == 9 ? 2 : 1)
                    && node.inputsPerRun.equals(Collections.singletonMap(PLATE, 9L))
                    && node.verifiedItemAlternatives.get(PLATE).contains(REPRESENTATIVE)
                    && routes.circuitDefaults.get(id) == 9, "卷板单份用量、候选、电路或原目标不符 " + id);
            require(node.dependencies.equals(Collections.singletonList(id + 1))
                    && SerialRecipeConfiguration.recipe(plan, id + 4) == null
                    && SerialRecipeConfiguration.recipe(plan, id + 5) == null, "展示副本不得参与执行");
            require(SerialRecipeConfiguration.recipe(plan, id + 1).fluidInputsMbPerRun
                    .equals(Collections.singletonMap(MOLTEN, 144L)), "凝固机每份应用 144 mB");
        }
        Map<Integer,Long> runs = SerialRecipePlan.previewRuns(plan);
        require(runs.get(9) == 2 && runs.get(57) == 1 && runs.get(10) == 18 && runs.get(58) == 9
                && runs.get(11) == 9 && runs.get(59) == 5, "应做三块致密板、27 块板、抽液 14 次 " + runs);
        require(!runs.containsKey(20) && !runs.containsKey(21), "真实的重复切割分支仍应抵扣前一批余产");
        require(snapshot.sameTree(adapter.captureTreeSnapshotFields(f.screen, "reread")), "捕获不得改变原始书签树");
        checkChangedLeaf(routes);
        System.out.println("FormalGroup33Test passed: 107 bookmarks, 70 nodes, " + plan.treeSteps.size()
                + " planned recipes, 2 workbenches, 27 plates, 14 extractions");
    }

    @SuppressWarnings("unchecked")
    private void checkChangedLeaf(NeiPlanAdapter.RouteSelections routes) throws Exception {
        // 第二条显示分支被前面余产抵扣后只应请求四块黑曜石，不能仅因它不执行就跳过核对。
        Map<String,Object> leaf = (Map<String,Object>) tree.get(63);
        leaf.put("requestedAmount", 5L);
        leaf.put("producedAmount", 5L);
        leaf.put("multiplier", 5L);
        RecipeTreeSnapshot changed = adapter.captureTreeSnapshotFields(f.screen, "changed");
        require(!changed.matchesConfigurationTree(routes.plan, routes.workbenches), "不能沿用数量已改变的旧计划");
        try {
            adapter.captureLogisticsFields(f.screen, "changed");
            throw new AssertionError("原树重复分支的余产被改动，严格捕获必须拒绝");
        } catch (ReflectiveOperationException expected) {
            require(expected.getMessage().contains("需求向量"), "错误应定位到输入需求 " + expected.getMessage());
        }
    }

    public static void main(String[] args) throws Exception { new FormalGroup33Test().replay(); }
}
