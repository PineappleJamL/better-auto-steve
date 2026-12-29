package org.betterautosteve.client;

import org.betterautosteve.client.NeiGenericMachineSelectionTest.Raw;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.plan.ExecutionPlan.Node;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 正式第 51 组的原始书签和脱敏路线。树按保存的父子编号及当前目标重建，未采集实时画布和完整候选。 */
public final class FormalGroup51Test extends FormalGroup27Test {
    private static final String WATER = "5:water:null";

    private FormalGroup51Test() throws Exception {
        super(51, 65, 18);
        require(!projection.configurationOnly && projection.treeSteps.size() == 18, "原配置缺少配方");
    }

    private static Node recipe(ExecutionPlan plan, int id) {
        return SerialRecipeConfiguration.recipe(plan, id);
    }

    @Override public NeiPlanAdapter.FluidDisplay bookmarkDisplay(Object value) {
        Raw raw = (Raw) value;
        String fluid = fluids.get(raw.identity);
        return fluid == null ? null : NeiPlanAdapter.FluidDisplay.bookmark(fluid, raw.stackSize);
    }

    private void appendBranch(Node node, Object parent, Map<String,Object> incoming, long need) {
        require(tree.size() == node.id, "书签投入顺序与原路线编号不符 " + node.id);
        Recipe recipe = recipes.get(node.recipeKey);
        Map<String,Object> output = recipe.outputs.get(node.output);
        Object here = append(parent, incoming == null ? output : incoming, output, need);
        long runs = (need + factor(output) - 1) / factor(output);
        for (Map.Entry<String,Map<String,Object>> entry : recipe.inputs.entrySet()) {
            Map<String,Object> input = entry.getValue();
            if (factor(input) == 0) { continue; }
            long requested = Math.multiplyExact(runs, factor(input));
            if (node.dependencies.contains(tree.size())) {
                Node child = recipe(projection, tree.size());
                require(entry.getKey().equals(child.output), "上游身份与原连接不符");
                appendBranch(child, here, input, requested);
            } else {
                append(here, input, null, requested);
            }
        }
    }

    private void buildTree(Node root, long target) {
        f.parents.clear();
        f.children.clear();
        appendBranch(root, null, null, target);
        List<Object> inputs = new ArrayList<>(), outputs = new ArrayList<>();
        for (Recipe recipe : recipes.values()) {
            inputs.addAll(recipe.inputs.values());
            outputs.addAll(recipe.outputs.values());
        }
        f.math.put("items", tree);
        f.math.put("rootSlots", Collections.singletonList(tree.get(0)));
        f.math.put("recipeIngredients", inputs);
        f.math.put("recipeResults", outputs);
        require(tree.size() == 36, "完整树节点数 " + tree.size());
    }

    private void replay() throws Exception {
        Node root = recipe(projection, 0);
        long target = (Long) call(recipes.get(root.recipeKey).outputs.get(root.output), "getAmount");
        require(target == 8 && root.target == 1, "必须按本次目标读取旧配置");
        buildTree(root, target);
        Recipe saw = recipes.get(recipe(projection, 20).recipeKey);
        Map<String,Object> water = saw.inputs.get(WATER);
        Map<String,Object> material = saw.inputs.get(recipe(projection, 21).output);
        Map<String,Object> chip = saw.outputs.get(recipe(projection, 20).output);
        require(factor(material) == 1 && factor(chip) == 32 && (Long) call(material, "getAmount") == 0
                && (Long) call(chip, "getAmount") == 0, "物品投入和产物同时零倍但单份为 1 和 32");
        require(factor(water) == 270 && (Long) call(water, "getAmount") == 0
                && ((Raw) water.get("itemStack")).stackSize == 0, "水书签保留原始零倍显示");
        Raw nativeWater = saw.declared.stream().filter(raw -> WATER.equals(raw.identity)).findFirst().get();
        require(nativeWater != water.get("itemStack") && nativeWater.stackSize == 270,
                "配方键原始用量与当前书签显示栈应独立");
        RecipeTreeSnapshot snapshot = adapter.captureTreeSnapshotFields(f.screen, "group-51");
        require(WATER.equals(snapshot.nodes.get(30).inputIdentity) && snapshot.nodes.get(30).inputFluidAmountMb == 270
                && snapshot.nodes.get(30).requestedAmount == 270,
                "整树快照应保留 20 号配方水叶子的真实身份和需求量");
        ExecutionPlan plan = adapter.captureLogisticsFields(f.screen, "group-51").routes.plan;
        ExecutionPlan editor = ConfigurationClient.configurationRoutes(snapshot, null,
                () -> adapter.captureLogisticsFields(f.screen, "group-51").routes).plan;
        require(!editor.configurationOnly && editor.sameTreeAndScope(plan), "配置入口不能降级到不完整的数量投影");
        require(plan.unavailableRecipes.isEmpty(), "尚未解析 " + plan.unavailableRecipes);
        require(snapshot.matchesConfigurationTree(plan), "快照与配置不一致 " + snapshot.configurationTreeMismatch(plan));
        require(plan.treeSteps.size() == 18 && recipe(plan, 0).target == 8, "缩放后原目标及全部配方保留");
        Node cut = recipe(plan, 20);
        require(cut.target == 32 && cut.outputPerRun == 32 && cut.inputsPerRun.equals(Collections.singletonMap(
                recipe(plan, 21).output, 1L)), "零倍书签保留物料、产率和当前树需求");
        require(cut.fluidInputsMbPerRun.equals(Collections.singletonMap(WATER, 270L))
                && recipe(plan, 22).fluidInputsMbPerRun.equals(Collections.singletonMap(WATER, 37L)), "两处切割用水量独立");
        SerialRoute route = bind(plan);
        require(route != null && route.recipes.groups.size() == 18 && route.nodes.size() == 62, "绑定丢失");
        require(route.configurationProblem().isEmpty(), route.configurationProblem());
        SerialRoute oldRoute = bind(projection);
        require(oldRoute.catalystBindings.equals(route.catalystBindings), "不得变更原催化剂槽位");
        for (int i = 0; i < route.nodes.size(); i++) {
            SerialRoute.Node current = route.nodes.get(i);
            require(!SerialEditorDraft.dirty(oldRoute.nodes.get(i), current, SerialEditorDraft.quantity(current)),
                    "不应改变原有节点、槽位、资源或端口 " + i);
        }
        for (ExecutionPlan.Step step : plan.treeSteps) {
            Node old = recipe(projection, step.node.id);
            require(old.recipeKey.equals(step.node.recipeKey) && old.dependencies.equals(step.node.dependencies)
                    && old.inputsPerRun.equals(step.node.inputsPerRun)
                    && old.fluidInputsMbPerRun.equals(step.node.fluidInputsMbPerRun)
                    && old.outputPerRun == step.node.outputPerRun && old.output.equals(step.node.output)
                    && oldRoute.recipes.group(step.node.id).nodeIds.equals(route.recipes.group(step.node.id).nodeIds),
                    "整树缩放丢失配置或改变单份数量 " + step.node.id);
        }
        SerialRecipePlan.Result stock = SerialRecipePlan.calculate(plan, route,
                Collections.singletonMap(cut.output, 32L), Collections.emptyMap());
        SerialRecipePlan.Result need = SerialRecipePlan.calculate(plan, route, Collections.emptyMap(), Collections.emptyMap());
        require(stock.runs.getOrDefault(20, 0L) == 0 && need.runs.getOrDefault(20, 0L) == 1, "实物足量跳过、不足恢复");
        // NEI 在重算后只更新书签倍率，显示栈仍可能保留磁盘原值。不能据此改写树或重复放大单份用量。
        water.put("multiplier", 1L);
        material.put("multiplier", 1L);
        chip.put("multiplier", 1L);
        require(snapshot.sameTree(adapter.captureTreeSnapshotFields(f.screen, "reloaded"))
                && plan.sameTreeAndScope(adapter.captureLogisticsFields(f.screen, "reloaded").routes.plan),
                "重算倍率后必须仍是同一棵树和单份用量");
        require(((Raw) water.get("itemStack")).stackSize == 0 && ((Raw) material.get("itemStack")).stackSize == 0
                && ((Raw) chip.get("itemStack")).stackSize == 0, "识别不得修改原书签栈");
        NeiPlanAdapter.ConfigurationCapture frozen = adapter.captureLogisticsFields(f.screen, "frozen");
        StationBindings savedProjection = StationBindings.empty(snapshot.configurationProjection(), "world", "test",
                "00000000-0000-0000-0000-000000000001", 180);
        NeiPlanAdapter.ConfigurationCapture preview = adapter.captureLogisticsFields(f.screen, "preview");
        require(ConfigurationClient.restoredPreview(savedProjection, snapshot, preview, f.screen, f.math, tree).plan
                == preview.routes.plan, "恢复旧配置时复用已通过来源终检的严格路线");
        require(ConfigurationClient.restoredPreview(savedProjection, snapshot, preview, f.screen, f.math, tree)
                == savedProjection, "同一份验证凭证不可跨次复用");
        NeiPlanAdapter.ConfigurationCapture changed = adapter.captureLogisticsFields(f.screen, "changed");
        water.put("factor", 271L);
        require(ConfigurationClient.restoredPreview(savedProjection, snapshot, changed, f.screen, f.math, tree)
                == savedProjection, "读取配置期间书签单份量变化必须放弃旧预览");
        require(!frozen.verifyAndConsume(f.screen, f.math, tree), "交接期间单次量晚变必须使本次捕获失效");
        rejectCut("书签单份量与原生槽不符");
        water.put("factor", 270L);
        water.put("multiplier", -1L);
        rejectCut("负倍率");
        water.put("multiplier", 0L);
        Raw choice = (Raw) ((Map<?,?>) water.get("permutations")).get(WATER);
        choice.stackSize = 0;
        rejectCut("物化候选的零量不能套用书签规则");
        choice.stackSize = 270;
        material.put("multiplier", 0L);
        chip.put("multiplier", 0L);
        // 另外构造整棵树需求均为零的边界，不能以单份量冒充实际需求。
        Map<String,Object> goal = recipes.get(root.recipeKey).outputs.get(root.output);
        goal.put("multiplier", 0L);
        tree.clear();
        f.children.clear();
        f.parents.clear();
        appendBranch(root, null, null, 0L);
        f.math.put("rootSlots", Collections.singletonList(tree.get(0)));
        RecipeTreeSnapshot zero = adapter.captureTreeSnapshotFields(f.screen, "zero");
        ExecutionPlan idle = adapter.captureLogisticsFields(f.screen, "zero").routes.plan;
        require(idle.treeSteps.size() == 18 && idle.unavailableRecipes.isEmpty() && bind(idle).nodes.size() == 62
                && zero.matchesConfigurationTree(idle), "零需求树必须保留完整配置 " + zero.configurationTreeMismatch(idle));
        require(SerialRecipePlan.previewRuns(idle).values().stream().allMatch(n -> n == 0)
                && SerialRecipePlan.calculate(idle, bind(idle), Collections.emptyMap(), Collections.emptyMap())
                        .runs.values().stream().allMatch(n -> n == 0), "零需求不得触发任何一批");
        ExecutionPlan projected = zero.configurationProjection();
        require(projected.configurationOnly && projected.stockOnlyNodes.isEmpty()
                && recipe(projected, 20).inputsPerRun.equals(cut.inputsPerRun)
                && recipe(projected, 20).fluidInputsMbPerRun.equals(cut.fluidInputsMbPerRun),
                "只读配置也应保留单份物品与水，不得新增现货需求");
        water.put("factor", 271L);
        RecipeTreeSnapshot altered = adapter.captureTreeSnapshotFields(f.screen, "altered");
        require(!altered.matchesConfigurationTree(idle) && !altered.matchesConfigurationPlan(projected)
                && !altered.sameTree(zero), "零批次的水单份量变化必须使旧计划失配");
        water.put("factor", 270L);
        material.put("factor", 2L);
        require(!adapter.captureTreeSnapshotFields(f.screen, "item-change").matchesConfigurationTree(idle),
                "零批次子配方的投入件数变化也要重新核对");
        material.put("factor", 1L);
        goal.put("multiplier", 8L);
        rejectCut("正目标不能伪造为零需求");
        System.out.println("group=51 bookmarks=65 nodes=36 recipes=18 steps=62 target=8 water=270+37 stockRuns=0 deficitRuns=1 idleRuns=0");
    }

    private void rejectCut(String reason) throws Exception {
        try {
            ExecutionPlan invalid = adapter.captureLogisticsFields(f.screen, "invalid").routes.plan;
            require(invalid.unavailableRecipes.containsKey(20), reason);
        } catch (ReflectiveOperationException | IllegalArgumentException expected) {
            // 整树校验拒绝或该节点不可执行，均不能带错误数量调度。
        }
    }

    private void resized(long target) throws Exception {
        Node root=recipe(projection,0);
        Recipe assembler=recipes.get(root.recipeKey);
        String tin="10:molten.tin:null";
        Map<String,Object> solder=assembler.inputs.get(tin);
        Raw saved=(Raw)solder.get("itemStack");
        require(saved.stackSize==2304&&factor(solder)==288,"原始熔融锡显示栈是保存时八份总量");
        for(Map<String,Object> row:assembler.inputs.values()){row.put("multiplier",target);}
        assembler.outputs.get(root.output).put("multiplier",target);
        buildTree(root, target);
        ExecutionPlan plan=adapter.captureLogisticsFields(f.screen,"resized").routes.plan;
        RecipeTreeSnapshot snapshot=adapter.captureTreeSnapshotFields(f.screen,"resized");
        require(snapshot.matchesConfigurationTree(plan)&&plan.unavailableRecipes.isEmpty()&&plan.treeSteps.size()==18,
                "缩放后整棵树仍可执行 "+plan.unavailableRecipes);
        require(recipe(plan,0).target==target&&recipe(plan,0).fluidInputsMbPerRun.get(tin)==288L
                &&snapshot.nodes.stream().anyMatch(n->tin.equals(n.inputIdentity)&&n.requestedAmount==288*target
                        &&n.inputFluidAmountMb==288),"显示总量不得覆盖单份量或当前需求");
        SerialRoute route=bind(plan);
        require(route.nodes.size()==62&&SerialRecipePlan.calculate(plan,route,Collections.singletonMap(root.output,target-1),
                Collections.emptyMap()).runs.get(0)==1L,"已备成品只差一件时只生产一份");
        require(saved.stackSize==2304,"不得覆盖书签原始数量");
        System.out.println("group=51 target="+target+" tin="+(288*target)+" saved=2304 perRun=288");
    }

    public static void main(String[] args) throws Exception {
        new FormalGroup51Test().resized(18);
        new FormalGroup51Test().resized(3);
        new FormalGroup51Test().replay();
    }
}
