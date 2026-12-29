package org.betterautosteve.client;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 正式配置必须从同一棵树保留工作台依赖及机器的流体来源证明。 */
public final class NeiMixedFluidRoutesTest {
    private NeiMixedFluidRoutesTest() { }

    public static void main(String[] args) throws Exception {
        Fixture good = new Fixture();
        NeiPlanAdapter.RouteSelections routes = good.routes();
        check(routes.workbenches.size() == 1 && routes.machines.size() == 1, "混合树应保留两种节点");
        WorkbenchSelection bench = routes.workbenches.get(0);
        check(bench.nodeId == 1 && bench.target == 4 && bench.outputPerRun == 2
                && "base".equals(bench.grid.get(0)), "工作台格位与批量");
        GenericMachineSelection machine = routes.machines.get(0);
        check(machine.target == 3 && machine.outputPerRun == 2
                && machine.fluidInputsMbPerRun.equals(Collections.singletonMap("5:water:null", 1000L)), "流体机器需求");
        check(routes.plan.steps.get(1).node.dependencies.equals(Collections.singletonList(bench.nodeId))
                && good.sourceChecks == 1, "顺序与来源");
        for (boolean known : new boolean[]{true, false}) {
            Fixture bad = new Fixture();
            bad.sourceKnown = known;
            bad.sourceValid = false;
            try {
                bad.routes();
                throw new AssertionError("来源缺失或迟变须拒绝整棵混合树");
            } catch (ReflectiveOperationException expected) {
                check(bad.sourceChecks == (known ? 1 : 0), "来源终检");
            }
        }
        Fixture ordinary = new Fixture();
        ordinary.useOrdinaryMachine();
        check(ordinary.routes().machines.size() == 2 && ordinary.sourceChecks == 1, "纯物品机器无需流体来源");
        System.out.println("NeiMixedFluidRoutesTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }

    private static final class Fixture extends NeiFluidSelectionTest.Fixture {
        final Map<String,Object> work, actual;
        @SuppressWarnings("unchecked")
        Fixture() throws ReflectiveOperationException {
            f.addDependency();
            Map<String,Object> base = ((List<Map<String,Object>>) f.math.get("recipeIngredients")).get(2);
            work = (Map<String,Object>) base.get("recipeId");
            String handler = "codechicken.nei.recipe.ShapedRecipeHandler";
            work.put("handlerName", handler);
            base.put("permutations", Collections.singletonMap("base", f.raw("base", 1)));
            actual = (Map<String,Object>) delegate.materializedRecipe(work);
            actual.put("handlerName", handler);
            Map<String,Object> part = (Map<String,Object>) ((Object[]) actual.get("ingredients"))[0];
            part.put("relx", 25);
            part.put("rely", 6);
        }

        void useOrdinaryMachine() {
            work.put("handlerName", "example.OrdinaryMachine");
            actual.put("handlerName", "example.OrdinaryMachine");
        }

        @Override public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe, Map<String,Long> items,
                Map<String,Long> fluids, Map<String,Long> outputs) {
            return recipe == f.recipe ? super.fluidRecipeSource(recipe, items, fluids, outputs) : null;
        }

        NeiPlanAdapter.RouteSelections routes() throws ReflectiveOperationException {
            return adapter.captureConfigurationRoutesFields(f.screen, "mixed-fluid");
        }
    }
}
