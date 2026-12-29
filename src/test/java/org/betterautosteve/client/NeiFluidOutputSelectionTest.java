package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Arrays;
import java.util.LinkedHashMap;

/** 流体日常配置仍须取得完整路线与来源证明，旧物品捕获入口不扩权。 */
public final class NeiFluidOutputSelectionTest {
    private static final String WATER = "5:water:null";
    private static final String STEAM = "5:steam:null";
    private static final String HYDROGEN = "8:hydrogen:null";
    private static int checks;
    private NeiFluidOutputSelectionTest() { }
    public static void main(String[] args) throws Exception {
        Fixture phantomItem = new Fixture();
        phantomItem.nativeItemOutputs = Collections.singletonMap(WATER, 1000L);
        reject(phantomItem::captureDaily);
        check(phantomItem.proofs == 1 && phantomItem.verified == 0, "流体显示不能补成原生物品产物通过来源证明");
        Fixture good = new Fixture();
        GenericMachineSelection selected = good.capture().get(0);
        check(selected.outputKind == ExecutionPlan.OutputKind.FLUID_MB && selected.requiresFluidConfiguration,
                "无流体投入的流体产物仍须独立流体配置");
        check(selected.output.equals(WATER) && selected.target == 1500 && selected.outputPerRun == 1000
                && selected.runs == 2 && selected.surplus == 500, "原mB目标产率及余量保持");
        check(selected.fluidInputsMbPerRun.isEmpty() && selected.inputsPerRun.get("dust") == 2L,
                "流体产物不混进物品投入或流体投入");
        check(good.proofs == 1 && good.verified == 1, "输出亦须完整来源捕获及最终验证");
        check(ExecutionPlan.fromData(selected.plan.toData()).sameTreeAndScope(selected.plan), "捕获流体输出可严格往返");
        Fixture resized=new Fixture();
        resized.f.output.put("multiplier",2L);
        resized.savedWater=8000;
        RecipeTreeSnapshot snapshot=resized.adapter.captureTreeSnapshotFields(resized.f.screen,"scaled-output");
        GenericMachineSelection reduced=resized.capture().get(0);
        check(snapshot.nodes.get(0).preferredFluidAmountMb==1000&&snapshot.nodes.get(0).inputFluidAmountMb==1000
                &&reduced.target==1500&&reduced.outputPerRun==1000&&reduced.runs==2&&reduced.surplus==500,
                "流体产物的旧八份显示量不改变单份产率和两份取整");
        RecipeTreeSnapshot.Node root=snapshot.nodes.get(0);
        List<RecipeTreeSnapshot.Node> legacy=new java.util.ArrayList<>(snapshot.nodes);
        legacy.set(0,new RecipeTreeSnapshot.Node(0,-1,root.children,root.requestedAmount,true,8000,8000,root.recipeKey,
                WATER,WATER,root.catalysts,false,false,root.circuitDefault));
        ExecutionPlan previous=snapshot.withOutputMetadata(legacy).configurationProjection();
        check(snapshot.matchesConfigurationPlan(previous),"旧只读配置保留整组显示量时仍可核对原指纹");
        legacy.set(0,new RecipeTreeSnapshot.Node(0,-1,root.children,root.requestedAmount,true,7000,7000,root.recipeKey,
                WATER,WATER,root.catalysts,false,false,root.circuitDefault));
        check(!snapshot.matchesConfigurationPlan(snapshot.withOutputMetadata(legacy).configurationProjection()),
                "不得借用不属于当前书签的旧显示量");
        resized.f.recipe.put("handlerName","example.machine");
        resized.f.actual.put("handlerName","example.machine");
        RecipeTreeSnapshot displayed=resized.adapter.captureTreeSnapshotFields(resized.f.screen,"non-gt-output");
        root=displayed.nodes.get(0);
        legacy=new java.util.ArrayList<>(displayed.nodes);
        legacy.set(0,new RecipeTreeSnapshot.Node(0,-1,root.children,root.requestedAmount,true,8000,8000,root.recipeKey,
                WATER,WATER,root.catalysts,false,true,root.circuitDefault,Collections.emptyMap(),Collections.singletonMap(WATER,8000L)));
        check(root.outputFluidsMbPerRun.equals(Collections.singletonMap(WATER,1000L))
                &&displayed.matchesConfigurationPlan(displayed.withOutputMetadata(legacy).configurationProjection()),
                "非 GT 书签旧配置的显示产出总量只用于还原原指纹");
        NeiPlanAdapter.RouteSelections daily=good.adapter.captureConfigurationRoutesFields(good.f.screen,"daily");
        check(daily.plan.steps.get(0).node.outputKind==ExecutionPlan.OutputKind.FLUID_MB,"日常配置保留可信流体产物单位");
        reject(() -> good.adapter.captureMachineSelectionsFields(good.f.screen, "legacy"));
        Fixture free=new Fixture();free.noInputs();
        GenericMachineSelection fluidOnly=free.capture().get(0);
        check(fluidOnly.inputsPerRun.isEmpty()&&fluidOnly.fluidInputsMbPerRun.isEmpty()&&fluidOnly.outputKind==ExecutionPlan.OutputKind.FLUID_MB,
                "完整来源证明允许没有投入的流体产物机器");
        check(free.proofs==1&&free.verified==1,"无投入流体产物仍经历原配方证明及最终验证");
        check(free.adapter.captureConfigurationRoutesFields(free.f.screen,"free-daily").plan.steps.size()==1,"无投入流体产物可进入日常配置");
        byproductConfiguration();
        hiddenFluidInItemTree();
        for (int kind = 0; kind < 10; kind++) {
            Fixture bad = new Fixture();
            switch (kind) {
                case 0: bad.f.root.put("isFluidDisplay", false); break;
                case 1: bad.f.output.put("factor", 999L); break;
                case 2: bad.f.output.put("fluidCellAmount", 1000); break;
                case 3: bad.f.output.put("chance", 9999L); break;
                case 4: bad.f.actual.put("results", new Object[]{bad.f.ingredient(WATER, 999)}); break;
                case 5: bad.f.recipe.put("result", bad.f.raw("gear", 0)); break;
                case 6: bad.f.actual.put("results", new Object[]{bad.f.ingredient(WATER, 1000), bad.f.ingredient("gear", 1)}); break;
                case 7: bad.known = false; break;
                case 8: bad.late = () -> bad.f.output.put("factor", 999L); break;
                case 9: bad.valid = false; break;
                default: throw new AssertionError();
            }
            try { reject(bad::capture); } catch (AssertionError failure) { throw new AssertionError("mutation=" + kind, failure); }
        }
        Fixture dependency = new Fixture(); dependency.f.addDependency();
        List<GenericMachineSelection> chain = dependency.capture();
        check(chain.size() == 2 && chain.get(1).dependencies.equals(Collections.singletonList(1)), "流体目标保留物品加工依赖");
        Fixture fluidChain = new Fixture(); fluidChain.fluidDependency();
        List<GenericMachineSelection> two = fluidChain.capture();
        check(two.size() == 2 && two.get(0).outputKind == ExecutionPlan.OutputKind.FLUID_MB
                && two.get(1).dependencies.equals(Collections.singletonList(2)), "流体加工依赖在目标之前且保留原节点编号");
        check(two.get(0).target == 1000 && two.get(0).outputPerRun == 500
                && two.get(1).fluidInputsMbPerRun.equals(Collections.singletonMap(STEAM, 500L)), "上游需求和下游单份mB不混用");
        check(fluidChain.proofs == 2 && fluidChain.verified == 2, "每个流体加工节点均须独立来源证明");
        Fixture oldSource = new Fixture(); oldSource.legacyOnly = true; reject(oldSource::capture);
        System.out.println("NeiFluidOutputSelectionTest: " + checks + " checks passed");
    }
    private static void byproductConfiguration() throws Exception {
        Fixture multi = new Fixture();
        multi.fluidDependency();
        multi.hydrogenByproduct = true;
        multi.f.actual.put("results", new Object[]{multi.f.ingredient(HYDROGEN, 250), multi.f.ingredient(WATER, 1000)});
        multi.f.recipe.put("result", multi.f.raw(HYDROGEN, 0));
        NeiPlanAdapter.RouteSelections routes=multi.adapter.captureConfigurationRoutesFields(multi.f.screen,"daily");
        ExecutionPlan plan=routes.plan;
        check(plan.steps.size()==2 && plan.roots.equals(Collections.singletonList(0)), "隐藏副产物不变成额外树目标");
        check(plan.steps.get(1).node.output.equals(WATER) && plan.steps.get(1).node.outputPerRun==1000,
                "以树选中的第二项产物作为目标及产率");
        check(plan.requiresSerialRoute() && ExecutionPlan.fromData(plan.toData()).sameTreeAndScope(plan), "串行限制持久化");
        for(SerialRoute.Kind kind:Arrays.asList(SerialRoute.Kind.FLUID_INPUT,SerialRoute.Kind.FLUID_OUTPUT)){
            check(hasCandidate(routes,kind,HYDROGEN,250),"流体投入和收取均可看见未展开的必出氢气及单份量");
            check(hasCandidate(routes,kind,WATER,1000)&&hasCandidate(routes,kind,STEAM,500),"流体页保留树目标及投入");
        }
        ExecutionPlan restored=ExecutionPlan.fromData(plan.toData());
        check(Long.valueOf(250L).equals(restored.steps.get(1).node.outputFluidsMbPerRun.get(HYDROGEN))
                &&restored.steps.stream().noneMatch(step->HYDROGEN.equals(step.node.output)),
                "保留氢气副产物单份量，不新增收货目标");
        reject(() -> new org.betterautosteve.task.TaskSession(plan, "task", "world"));
        reject(multi::capture);
        multi.valid = false;
        reject(multi::captureDaily);
        multi.valid = true;
        multi.f.actual.put("results", new Object[]{multi.f.ingredient(HYDROGEN, 250), multi.f.ingredient(WATER, 999)});
        reject(multi::captureDaily);
    }
    private static void hiddenFluidInItemTree() throws Exception {
        Fixture mixed=new Fixture(false);
        Map<String,Object> byproduct=mixed.f.ingredient(HYDROGEN,250);
        mixed.f.actual.put("results",new Object[]{mixed.f.ingredient("slag",3),byproduct,mixed.f.ingredient("gear",2)});
        mixed.f.recipe.put("result",mixed.f.raw(HYDROGEN,0));
        NeiPlanAdapter.RouteSelections routes=mixed.adapter.captureConfigurationRoutesFields(mixed.f.screen,"items");
        check(routes.plan.steps.get(0).node.output.equals("gear"),"物品树保留已选的产物");
        for(SerialRoute.Kind kind:Arrays.asList(SerialRoute.Kind.ITEM_INPUT,SerialRoute.Kind.ITEM_OUTPUT)){
            check(hasCandidate(routes,kind,"gear",2)&&hasCandidate(routes,kind,"slag",3)&&hasCandidate(routes,kind,"dust",2),
                    "物品页包含原料、主产物与未展开的必出物品副产物");
            check(!hasCandidate(routes,kind,HYDROGEN,250),"物品页不混入流体");
        }
        check(hasCandidate(routes,SerialRoute.Kind.FLUID_OUTPUT,HYDROGEN,250),"只展开物品时仍有同配方的必出流体候选");
        check(!hasCandidate(routes,SerialRoute.Kind.FLUID_INPUT,"slag",3),"流体页不混入物品");
        Map<String,Object> fluidBookmark=mixed.f.item(HYDROGEN,250);
        fluidBookmark.put("fluid",true);
        mixed.f.math.put("recipeResults",Arrays.asList(mixed.f.output,fluidBookmark));
        NeiPlanAdapter.RouteSelections materialized=mixed.adapter.captureConfigurationRoutesFields(mixed.f.screen,"items");
        check(ConfigurationClient.matchingMachineOutputs(routes.machineOutputs,materialized.machineOutputs),"同配方只改变额外产物的物化表示，候选一致");
        mixed.f.actual.put("results",new Object[]{mixed.f.ingredient("slag",4),byproduct,mixed.f.ingredient("gear",2)});
        NeiPlanAdapter.RouteSelections changed=mixed.adapter.captureConfigurationRoutesFields(mixed.f.screen,"items");
        check(!routes.plan.sameTreeAndScope(changed.plan)&&changed.plan.steps.get(0).node.output.equals("gear")
                &&!ConfigurationClient.matchingMachineOutputs(routes.machineOutputs,changed.machineOutputs),
                "后台重建时能辨别主目标不变但副产物量已变化");
        byproduct.put("chance",9999);
        reject(mixed::captureDaily);
    }
    private static boolean hasCandidate(NeiPlanAdapter.RouteSelections routes,SerialRoute.Kind kind,String identity,long amount){
        for(SerialRouteGraph.Candidate candidate:SerialRouteGraph.treeCandidates(routes.plan,kind,routes.machineOutputs)){
            if(candidate.identity.equals(identity)&&candidate.amount==amount){return true;}
        }
        return false;
    }
    private interface Capture { Object run() throws Exception; }
    private static void reject(Capture capture) throws Exception {
        try { capture.run(); } catch (ReflectiveOperationException | IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("必须拒绝流体输出残缺、来源未知、旧配置或晚变");
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
    private static final class Fixture implements NeiPlanAdapter.Access {
        final NeiGenericMachineSelectionTest.Fixture f = new NeiGenericMachineSelectionTest.Fixture();
        final NeiPlanAdapter.Access delegate = (NeiPlanAdapter.Access) (Object) f.access;
        final NeiPlanAdapter adapter = new NeiPlanAdapter(this);
        boolean known = true, valid = true;
        boolean legacyOnly, rootFluidInput, hydrogenByproduct;
        Map<String,Long> nativeItemOutputs;
        final boolean fluidRoot;
        Object upstreamRecipe, upstreamActual;
        int proofs, verified, savedWater;
        Runnable late;
        Fixture() {this(true);}
        Fixture(boolean fluidRoot) {
            this.fluidRoot=fluidRoot;
            if(!fluidRoot){return;}
            f.output.put("identity", WATER); f.output.put("fluid", true); f.output.put("factor", 1000L);
            f.output.put("itemStack", f.raw(WATER, 1));
            f.root.put("isFluidDisplay", true); f.root.put("requestedAmount", 1500L); f.root.put("producedAmount", 1500L);
            f.actual.put("results", new Object[]{f.ingredient(WATER, 1000)}); f.recipe.put("result", f.raw(WATER, 0));
        }
        void noInputs(){
            f.children.put(f.root,Collections.emptyList());f.parents.clear();
            f.math.put("items",Collections.singletonList(f.root));f.math.put("recipeIngredients",Collections.emptyList());
            f.recipe.put("ingredients",Collections.emptyList());f.actual.put("ingredients",new Object[0]);
        }
        void fluidDependency() {
            rootFluidInput = true;
            Map<String, Object> upstream = new LinkedHashMap<String, Object>(f.recipe);
            upstream.put("key", "steam-recipe"); upstream.put("ingredients", Collections.singletonList(f.raw("base", 1)));
            upstream.put("result", f.raw(STEAM, 0)); upstreamRecipe = upstream;
            Map<String, Object> steam = f.item(STEAM, 500); steam.put("recipeId", upstream); steam.put("fluid", true);
            Map<String, Object> base = f.item("base", 1); base.put("recipeId", upstream);
            f.b.put("identity", STEAM); f.b.put("itemStack", f.raw(STEAM, 1)); f.b.put("fluid", true); f.b.put("factor", 500L);
            f.leafB.put("prefItem", steam); f.leafB.put("requestedAmount", 1000L); f.leafB.put("producedAmount", 1000L);
            f.leafB.put("isFluidDisplay", true); f.leafB.put("multiplier", 2L);
            Map<String, Object> baseLeaf = new LinkedHashMap<String, Object>(f.leafA);
            baseLeaf.put("ingrItem", base); baseLeaf.put("requestedAmount", 2L); baseLeaf.put("producedAmount", 2L);
            f.children.put(f.leafB, Collections.singletonList(baseLeaf)); f.parents.put(baseLeaf, f.leafB);
            f.math.put("items", Arrays.asList(f.root, f.leafA, f.leafB, baseLeaf));
            f.math.put("recipeIngredients", Arrays.asList(f.a, f.b, base)); f.math.put("recipeResults", Arrays.asList(f.output, steam));
            f.recipe.put("ingredients", Arrays.asList(f.raw("dust", 2), f.raw(STEAM, 1)));
            f.actual.put("ingredients", new Object[]{f.ingredient("dust", 2), f.ingredient(STEAM, 500)});
            Map<String, Object> actual = new LinkedHashMap<String, Object>(f.actual);
            actual.put("recipeId", upstream); actual.put("ingredients", new Object[]{f.ingredient("base", 1)});
            actual.put("results", new Object[]{f.ingredient(STEAM, 500)}); upstreamActual = actual;
        }
        List<GenericMachineSelection> capture() throws Exception { return adapter.captureFluidMachineSelectionsFields(f.screen, "fluid-output"); }
        ExecutionPlan captureDaily() throws Exception { return adapter.captureConfigurationRoutesFields(f.screen, "daily").plan; }
        public long nanoTime() { return 0; }
        public Object field(Object owner, String name) throws ReflectiveOperationException { return delegate.field(owner, name); }
        public Object call(Object owner, String name, Object... args) throws ReflectiveOperationException {
            if(owner==f.output&&"getAmount".equals(name)&&args.length==0&&f.output.containsKey("multiplier")){
                return Math.multiplyExact((Long)f.output.get("factor"),(Long)f.output.get("multiplier"));
            }
            return delegate.call(owner, name, args);
        }
        public Map<String, Object> stack(Object bookmark) throws ReflectiveOperationException { return delegate.stack(bookmark); }
        public boolean fluid(Object bookmark) throws ReflectiveOperationException { return delegate.fluid(bookmark); }
        public boolean rawHasContainer(Object bookmark) throws ReflectiveOperationException { return delegate.rawHasContainer(bookmark); }
        public Object itemStack(Object bookmark) throws ReflectiveOperationException { return delegate.itemStack(bookmark); }
        public Object materializedRecipe(Object recipe) throws ReflectiveOperationException {
            Object actual = recipe == upstreamRecipe ? upstreamActual : delegate.materializedRecipe(recipe);
            if (late != null) { late.run(); }
            return actual;
        }
        public Map<String, Object> rawValue(Object raw) throws ReflectiveOperationException { return delegate.rawValue(raw); }
        public NeiPlanAdapter.RawStack rawStack(Object raw) throws ReflectiveOperationException {
            if(raw==f.recipe.get("result")||upstreamRecipe!=null&&raw==((Map<?, ?>)upstreamRecipe).get("result")){
                throw new ReflectiveOperationException("零量配方键只能通过专用冻结入口");
            }
            return delegate.rawStack(raw);
        }
        public NeiPlanAdapter.RawStack rawRecipeResultStack(Object raw) throws ReflectiveOperationException { return delegate.rawStack(raw); }
        public NeiPlanAdapter.RawStack rawWorkbenchStack(Object raw) throws ReflectiveOperationException {
            if(fluidDisplay(raw)!=null){throw new ReflectiveOperationException("工作台栈读取拒绝流体元数据");}
            return delegate.rawStack(raw);
        }
        public NeiPlanAdapter.FluidDisplay fluidDisplay(Object raw) {
            if(savedWater>0&&raw==f.output.get("itemStack")){return new NeiPlanAdapter.FluidDisplay("water",savedWater);}
            String identity = ((NeiGenericMachineSelectionTest.Raw) raw).identity;
            if (WATER.equals(identity)) { return new NeiPlanAdapter.FluidDisplay("water", 1000); }
            if (HYDROGEN.equals(identity)) { return new NeiPlanAdapter.FluidDisplay("hydrogen", 250); }
            return STEAM.equals(identity) ? new NeiPlanAdapter.FluidDisplay("steam", 500) : null;
        }
        public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe, Map<String, Long> items, Map<String, Long> fluids,
                Map<String, Long> outputs) { return () -> { }; }
        public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe, Map<String, Long> items, Map<String, Long> fluids,
                Map<String, Long> outputs, Map<String, Long> fluidOutputs) throws ReflectiveOperationException {
            if (legacyOnly) { return NeiPlanAdapter.Access.super.fluidRecipeSource(recipe, items, fluids, outputs, fluidOutputs); }
            proofs++;
            if (nativeItemOutputs != null && !nativeItemOutputs.equals(outputs)) { return null; }
            if (recipe == f.recipe&&fluidRoot) {
                Map<String, Long> expected = new LinkedHashMap<>();
                expected.put(WATER, 1000L);
                if (hydrogenByproduct) { expected.put(HYDROGEN, 250L); }
                check((rootFluidInput ? fluids.equals(Collections.singletonMap(STEAM, 500L)) : fluids.isEmpty())
                        && outputs.isEmpty() && fluidOutputs.equals(expected),
                        "来源证明分离物品和流体输出向量");
            }
            if (!known) { return null; }
            return () -> { verified++; if (!valid) { throw new ReflectiveOperationException("来源变化"); } };
        }
    }
}
