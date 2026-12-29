package org.betterautosteve.plan;

import org.betterautosteve.task.TaskSession;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ExecutionPlanTest {
    private static int checks;
    private ExecutionPlanTest() {}

    public static void main(String[] args) {
        sharedSurplusRequiresSerialRoute();
        chanceYieldAndStockOnlyNodes();
        physicalCatalystsStayOutsideConsumption();
        verifiedCatalystAlternatives();
        verifiedFluidAlternatives();
        verifiedMachineInputAlternatives();
        verifiedOutputCandidates();
        serialRouteRejectsUnimplementedOutputCandidates();
        List<Integer> dependencies = new ArrayList<Integer>(Collections.singletonList(1));
        ExecutionPlan.Node goal = node(0, 3, 4, dependencies);
        ExecutionPlan.Node material = node(1, 2, 1, Collections.<Integer>emptyList());
        ExecutionPlan plan = ExecutionPlan.compile("tree-a", Arrays.asList(goal, material), Collections.singletonList(0));
        ExecutionPlan pending = plan.withUnavailableRecipes(Collections.singletonMap(1, "未取得原生槽"));
        check(!pending.sameTreeAndScope(plan) && pending.sameTreeAndScope(ExecutionPlan.fromData(pending.toData())),
                "未解析的节点不能在交接或读写时丢失原因");
        invalid(pending::requireAutomaticExecution);
        invalid(() -> plan.withUnavailableRecipes(Collections.singletonMap(99, "未知节点")));
        invalid(() -> pending.withUnavailableRecipes(Collections.emptyMap()));

        dependencies.clear();
        check(plan.steps.get(0).node.id == 1 && plan.steps.get(1).node.id == 0, "依赖先于目标且快照独立");
        ExecutionPlan.Step step = plan.steps.get(1);
        check(step.runs == 1 && step.produced == 4 && step.surplus == 1, "多产量向上取整保留余量");
        ExecutionPlan.Batch batch = step.batch(0, ExecutionPlan.Mode.ONE_RECIPE);
        check(batch.runs == 1 && batch.inputs.get("ore") == 2L && batch.returns.get("cell") == 1L,
                "逐份是完整配方且包含真实返还规格");
        ExecutionPlan large = ExecutionPlan.compile("large", Collections.singletonList(
                node(0, 5000000001L, 4, Collections.<Integer>emptyList())), Collections.singletonList(0));
        ExecutionPlan.Step many = large.steps.get(0);
        check(many.runs == 1250000001L && many.node.target == 5000000001L, "long需求不乘父节点不截断");
        check(many.batch(1, ExecutionPlan.Mode.ALL_REMAINING).inputs.get("ore") == 2500000000L,
                "整批仅计算未完成份数");
        check(many.batch(many.runs, ExecutionPlan.Mode.ONE_RECIPE).runs == 0, "已完成不再投料");
        ExecutionPlan shared = ExecutionPlan.compile("shared", Arrays.asList(goal, material,
                node(2, 1, 1, Collections.singletonList(1))), Arrays.asList(0, 2));
        check(shared.steps.size() == 3, "共享依赖只执行一个步骤");
        invalid(new Runnable() { @Override public void run() {
            ExecutionPlan.compile("roots", Collections.singletonList(material), Arrays.asList(1, 1));
        }});
        invalid(new Runnable() { @Override public void run() {
            ExecutionPlan.compile("input-overflow", Collections.singletonList(new ExecutionPlan.Node(0, "r", "o", 2, 1,
                    quantities("ore", Long.MAX_VALUE), quantities("cell", 1), Collections.<Integer>emptyList(), true)),
                    Collections.singletonList(0));
        }});
        invalid(new Runnable() { @Override public void run() {
            ExecutionPlan.compile("return-overflow", Collections.singletonList(new ExecutionPlan.Node(0, "r", "o", 2, 1,
                    quantities("ore", 1), quantities("cell", Long.MAX_VALUE), Collections.<Integer>emptyList(), true)),
                    Collections.singletonList(0));
        }});
        invalid(new Runnable() { @Override public void run() {
            ExecutionPlan.compile("cycle", Arrays.asList(node(0, 1, 1, Collections.singletonList(1)),
                    node(1, 1, 1, Collections.singletonList(0))), Collections.singletonList(0));
        }});
        invalid(new Runnable() { @Override public void run() {
            ExecutionPlan.compile("missing", Collections.singletonList(goal), Collections.singletonList(0));
        }});
        invalid(new Runnable() { @Override public void run() {
            ExecutionPlan.compile("duplicate", Arrays.asList(goal, goal), Collections.singletonList(0));
        }});
        invalid(new Runnable() { @Override public void run() {
            ExecutionPlan.compile("orphan", Arrays.asList(node(0, 1, 1, Collections.<Integer>emptyList()), material),
                    Collections.singletonList(0));
        }});
        invalid(new Runnable() { @Override public void run() {
            ExecutionPlan.compile("overflow", Collections.singletonList(node(0, Long.MAX_VALUE, 2,
                    Collections.<Integer>emptyList())), Collections.singletonList(0));
        }});
        invalid(new Runnable() { @Override public void run() { many.batch(-1, ExecutionPlan.Mode.ONE_RECIPE); }});
        invalid(new Runnable() { @Override public void run() {
            new ExecutionPlan.Node(0, "recipe", "out", 1, 1, quantities("ore", 1),
                    Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), false);
        }});
        try { batch.inputs.put("ore", 0L); throw new AssertionError("可变批次"); }
        catch (UnsupportedOperationException expected) { checks++; }
        fluidOutputModel();
        orderedConfiguredScope();
        orderedSessionPersistsPartialCollection();
        System.out.println("ExecutionPlanTest: " + checks + " checks passed");
    }

    private static void serialRouteRejectsUnimplementedOutputCandidates(){
        ExecutionPlan.Node candidate=new ExecutionPlan.Node(0,"serial-output-candidates","lens-a",3,1,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,Collections.emptyMap(),
                Collections.emptyMap(),Arrays.asList("lens-a","lens-b"));
        ExecutionPlan plan=ExecutionPlan.compile("serial-output-candidates",Collections.singletonList(candidate),Collections.singletonList(0));
        invalid(plan::requireSerialOutputCompatibility);
        plan.requireSerialOutputCompatibility(Collections.<Integer>emptySet());checks++;
        invalid(()->plan.requireSerialOutputCompatibility(Collections.singleton(0)));
        ExecutionPlan legacy=ExecutionPlan.compile("serial-single-output",Collections.singletonList(
                new ExecutionPlan.Node(0,"serial-single-output","lens-a",1,1,Collections.emptyMap(),Collections.emptyMap(),
                        Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
        legacy.requireSerialOutputCompatibility();checks++;
    }

    private static void chanceYieldAndStockOnlyNodes() {
        ExecutionPlan.Node wood=new ExecutionPlan.Node(4,"macerator","wood",13,6,
                quantities("log",1),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),7,true);
        Map<Integer,String> stock=Collections.singletonMap(7,"log");
        ExecutionPlan plan=ExecutionPlan.compile("chance",Collections.singletonList(wood),Collections.singletonList(4),stock);
        ExecutionPlan restored=ExecutionPlan.fromData(plan.selectConfiguredNodes(Collections.singletonList(4)).toData());
        check(plan.treeSteps.get(0).runs==3&&restored.steps.get(0).node.maximumOutputPerRun==7
                        &&restored.steps.get(0).node.variableOutput&&restored.stockOnlyItem("log")
                        &&restored.stockOnlyNodes.equals(stock),"保底、峰值和仅现货节点随冻结范围往返");
        invalid(plan::requireAutomaticExecution);
        invalid(()->ExecutionPlan.compile("chance",Collections.singletonList(wood),Collections.singletonList(4),Collections.singletonMap(4,"log")));
        invalid(()->ExecutionPlan.compile("chance",Collections.singletonList(wood),Collections.singletonList(4),Collections.singletonMap(7,"foreign")));
        invalid(()->new ExecutionPlan.Node(4,"macerator","wood",13,6,quantities("log",1),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),5,true));
        ExecutionPlan stockGoal=ExecutionPlan.compile("stock-goal",Collections.emptyList(),Collections.singletonList(7),stock,
                Collections.singletonMap(7,13L));
        check(stockGoal.hasOnlyStockTargets()&&ExecutionPlan.fromData(stockGoal.toData()).sameTreeAndScope(stockGoal),
                "仅现货根目标可冻结原数量及身份，不作为可执行配方");
        invalid(()->ExecutionPlan.compile("bad-stock-goal",Collections.singletonList(wood),Collections.singletonList(4),stock,
                Collections.singletonMap(7,13L)));
        ExecutionPlan.Node fluidConsumer=new ExecutionPlan.Node(4,"chemical-reactor","product",1,1,
                Collections.emptyMap(),Collections.emptyMap(),quantities("water",1000),Collections.emptyList(),true);
        invalid(()->ExecutionPlan.compile("fluid-stock-is-not-an-item-permission",Collections.singletonList(fluidConsumer),
                Collections.singletonList(4),Collections.singletonMap(7,"water")));
    }

    private static void physicalCatalystsStayOutsideConsumption() {
        ExecutionPlan.Node press=new ExecutionPlan.Node(0,"press","output",8,4,quantities("plate",1),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,quantities("mold",1));
        ExecutionPlan plan=ExecutionPlan.compile("catalyst",Collections.singletonList(press),Collections.singletonList(0));
        ExecutionPlan restored=ExecutionPlan.fromData(plan.toData());
        check(restored.sameTreeAndScope(plan)&&restored.hasPhysicalCatalysts()
                &&restored.steps.get(0).node.catalysts.equals(quantities("mold",1)),
                "实体催化剂随完整树保存，身份和件数须一致");
        check(restored.steps.get(0).node.verifiedCatalystAlternatives.isEmpty()
                        &&!((Map<?,?>)((List<?>)restored.toData().get("nodes")).get(0)).containsKey("verifiedCatalystAlternatives"),
                "旧催化剂档案原样往返且不新增候选许可");
        ExecutionPlan.Batch batch=restored.steps.get(0).batch(0,ExecutionPlan.Mode.ALL_REMAINING);
        check(batch.runs==2&&batch.inputs.equals(quantities("plate",2))&&batch.returns.isEmpty(),
                "模具不计入每次投入或产物返还");
        invalid(restored::requireAutomaticExecution);
        ExecutionPlan.Node other=new ExecutionPlan.Node(0,"press","output",8,4,quantities("plate",1),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,quantities("other-mold",1));
        check(!plan.sameTreeAndScope(ExecutionPlan.compile("catalyst",Collections.singletonList(other),Collections.singletonList(0))),
                "催化剂改变时禁止沿用旧树许可");
    }

    private static void verifiedFluidAlternatives(){
        ExecutionPlan.Node exact=new ExecutionPlan.Node(0,"wash","out",1,1,Collections.emptyMap(),
                Collections.emptyMap(),quantities("water",1000),Collections.emptyList(),true);
        ExecutionPlan old=ExecutionPlan.compile("wash",Collections.singletonList(exact),Collections.singletonList(0));
        Map<String,Object> data=new LinkedHashMap<>(old.toData()),raw=new LinkedHashMap<>();
        ((Map<?,?>)((List<?>)data.get("nodes")).get(0)).forEach((key,value)->raw.put((String)key,value));
        data.put("nodes",Collections.singletonList(raw));
        String field="verifiedFluidAlternatives";
        check(!raw.containsKey(field),"旧精确配方不扩大流体许可");
        raw.put(field,Collections.singletonMap("water",Arrays.asList("water","distilled")));
        ExecutionPlan with=ExecutionPlan.fromData(data);
        check(!with.sameTreeAndScope(old)&&with.toData().equals(data),"完整流体候选参与路线核验且可持久化");
        String amounts="verifiedFluidAlternativeAmounts";
        raw.put(amounts,Collections.singletonMap("water",quantities("distilled",500)));
        ExecutionPlan measured=ExecutionPlan.fromData(data);
        check(!measured.sameTreeAndScope(with)&&measured.toData().equals(data),"不同候选的原生每份 mB 参与完整树核验");
        for(String invalid:Arrays.asList("water","other")){
            raw.put(amounts,Collections.singletonMap("water",quantities(invalid,500)));
            invalid(()->ExecutionPlan.fromData(data));
        }
        raw.remove(amounts);
        raw.put(field,Collections.singletonMap("water",Arrays.asList("distilled","water")));
        invalid(()->ExecutionPlan.fromData(data));
        raw.put(field,Collections.singletonMap("lava",Arrays.asList("lava","water")));
        invalid(()->ExecutionPlan.fromData(data));
        raw.put(field,Collections.singletonMap("water",Arrays.asList("water","water")));
        invalid(()->ExecutionPlan.fromData(data));
        raw.put(field,Collections.emptyMap());
        invalid(()->ExecutionPlan.fromData(data));
    }

    private static void verifiedCatalystAlternatives() {
        List<String> candidates=new ArrayList<>(Arrays.asList("mold","mold-nbt-b"));
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"press","output",8,4,quantities("plate",1),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,quantities("mold",1),4,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList("output"),Collections.singletonMap("mold",candidates));
        candidates.clear();
        ExecutionPlan plan=ExecutionPlan.compile("catalyst-alternatives",Collections.singletonList(node),Collections.singletonList(0));
        ExecutionPlan restored=ExecutionPlan.fromData(plan.toData());
        check(restored.sameTreeAndScope(plan)&&restored.steps.get(0).node.verifiedCatalystAlternatives
                        .get("mold").equals(Arrays.asList("mold","mold-nbt-b")),
                "实体催化剂候选及原身份随计划持久化");
        try{node.verifiedCatalystAlternatives.get("mold").clear();throw new AssertionError("催化剂候选不可修改");}
        catch(UnsupportedOperationException expected){checks++;}
        Map<String,Object> malformed=new LinkedHashMap<>(plan.toData());
        Map<String,Object> rawNode=new LinkedHashMap<>();
        ((Map<?,?>)((List<?>)malformed.get("nodes")).get(0)).forEach((key,value)->rawNode.put((String)key,value));
        malformed.put("nodes",Collections.singletonList(rawNode));
        rawNode.put("verifiedCatalystAlternatives",Collections.singletonMap("mold",Arrays.asList("mold","plate")));
        invalid(()->ExecutionPlan.fromData(malformed));
        rawNode.remove("verifiedCatalystAlternatives");
        rawNode.put("verifiedItemAlternatives",Collections.singletonMap("plate",Arrays.asList("plate","mold")));
        invalid(()->ExecutionPlan.fromData(malformed));
        rawNode.put("verifiedItemAlternatives",Collections.singletonMap("plate",Arrays.asList("plate","shared")));
        rawNode.put("verifiedCatalystAlternatives",Collections.singletonMap("mold",Arrays.asList("mold","shared")));
        invalid(()->ExecutionPlan.fromData(malformed));
        rawNode.remove("verifiedItemAlternatives");
        rawNode.put("verifiedCatalystAlternatives",Collections.emptyMap());
        invalid(()->ExecutionPlan.fromData(malformed));
        rawNode.put("verifiedCatalystAlternatives",Collections.singletonMap("plate",Arrays.asList("plate","other")));
        invalid(()->ExecutionPlan.fromData(malformed));
        rawNode.put("verifiedCatalystAlternatives",Collections.singletonMap("mold",Arrays.asList("mold","other")));
        rawNode.put("catalysts",quantities("mold",2));
        invalid(()->ExecutionPlan.fromData(malformed));
        check(!ExecutionPlan.compile("catalyst-legacy",Collections.singletonList(new ExecutionPlan.Node(0,"press","output",8,4,
                        quantities("plate",1),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                        ExecutionPlan.OutputKind.ITEM_COUNT,false,quantities("mold",1))),Collections.singletonList(0))
                        .sameTreeAndScope(plan),"旧催化剂计划不获得候选许可");
        invalid(()->new ExecutionPlan.Node(0,"press","output",8,4,quantities("plate",1),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                quantities("mold",1),4,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("output"),
                Collections.singletonMap("mold",Arrays.asList("mold-nbt-b"))));
        invalid(()->new ExecutionPlan.Node(0,"press","output",8,4,quantities("plate",1),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                quantities("mold",1),4,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("output"),
                Collections.singletonMap("mold",Arrays.asList("mold","mold"))));
    }

    private static void verifiedMachineInputAlternatives() {
        List<String> candidates=new ArrayList<>(Arrays.asList("oak","spruce","birch"));
        Map<String,List<String>> alternatives=new LinkedHashMap<>();
        alternatives.put("spruce",candidates);
        ExecutionPlan.Node selected=machineWithAlternatives(alternatives);
        candidates.clear();alternatives.clear();
        check(selected.verifiedItemAlternatives.get("spruce").equals(Arrays.asList("oak","spruce","birch")),
                "机器替代品冻结树选优先顺序和每个实际身份");
        try { selected.verifiedItemAlternatives.get("spruce").clear();throw new AssertionError("候选顺序可以被修改"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { selected.verifiedItemAlternatives.clear();throw new AssertionError("已核实替代投入可以被修改"); }
        catch (UnsupportedOperationException expected) { checks++; }

        ExecutionPlan full=ExecutionPlan.compile("alternatives",Collections.singletonList(selected),Collections.singletonList(0));
        ExecutionPlan scoped=full.selectOrderedConfiguredNodes(Collections.singletonList(0));
        ExecutionPlan restored=ExecutionPlan.fromData(scoped.toData());
        check(restored.sameTreeAndScope(scoped)&&restored.toData().equals(scoped.toData()),
                "完整与局部范围往返保留机器替代授权");
        ExecutionPlan legacy=ExecutionPlan.compile("legacy",Collections.singletonList(machineWithAlternatives(Collections.emptyMap())),
                Collections.singletonList(0));
        check(ExecutionPlan.fromData(legacy.toData()).steps.get(0).node.verifiedItemAlternatives.isEmpty()
                &&!legacy.sameTreeAndScope(full),"旧精确物品授权不会自动允许替代");
        ExecutionPlan reordered=ExecutionPlan.compile("reordered",Collections.singletonList(machineWithAlternatives(
                Collections.singletonMap("spruce",Arrays.asList("spruce","oak","birch")))),Collections.singletonList(0));
        check(!reordered.sameTreeAndScope(full),"树选优先顺序变化使旧范围不再等同");
        check(full.steps.get(0).batch(0,ExecutionPlan.Mode.ONE_RECIPE).inputs.equals(quantities("spruce",4)),
                "替代元数据不改变绑定投入份数");

        invalid(()->machineWithAlternatives(Collections.singletonMap("ore",Arrays.asList("ore","oak"))));
        invalid(()->machineWithAlternatives(Collections.singletonMap("spruce",Arrays.asList("oak","birch"))));
        invalid(()->machineWithAlternatives(Collections.singletonMap("spruce",Arrays.asList("spruce","spruce"))));
        invalid(()->machineWithAlternatives(Collections.singletonMap("spruce",Arrays.asList("spruce",null))));
        invalid(()->machineWithAlternatives(Collections.singletonMap("spruce",Collections.singletonList("spruce"))));
        List<String> excess=new ArrayList<>(Collections.singletonList("spruce"));
        for(int i=1;i<=4096;i++){excess.add("candidate-"+i);}
        invalid(()->machineWithAlternatives(Collections.singletonMap("spruce",excess)));
        char[] text=new char[65530];Arrays.fill(text,'a');
        String identityPrefix=new String(text);
        List<String> oversized=new ArrayList<>(Collections.singletonList("spruce"));
        for(int i=0;i<65;i++){oversized.add(identityPrefix+i);}
        ExecutionPlan.Node large=machineWithAlternatives(Collections.singletonMap("spruce",oversized));
        invalid(()->ExecutionPlan.compile("alternatives-text-budget",Collections.singletonList(large),Collections.singletonList(0)));

        Map<String,Object> malformed=new LinkedHashMap<>(full.toData());
        Map<String,Object> malformedNode=new LinkedHashMap<>();
        for(Map.Entry<?,?> entry:((Map<?,?>)((List<?>)malformed.get("nodes")).get(0)).entrySet()){
            malformedNode.put((String)entry.getKey(),entry.getValue());
        }
        malformed.put("nodes",Collections.singletonList(malformedNode));
        malformedNode.put("verifiedItemAlternatives",Collections.emptyMap());
        invalid(()->ExecutionPlan.fromData(malformed));
        malformedNode.put("verifiedItemAlternatives",Collections.singletonMap("spruce",Arrays.asList("spruce",1L)));
        invalid(()->ExecutionPlan.fromData(malformed));
        malformedNode.put("verifiedItemAlternatives",Collections.singletonMap("spruce","oak"));
        invalid(()->ExecutionPlan.fromData(malformed));
    }

    private static ExecutionPlan.Node machineWithAlternatives(Map<String,List<String>> alternatives) {
        return new ExecutionPlan.Node(0,"pulverizer","dust",8,4,quantities("spruce",4),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),4,false,alternatives);
    }

    private static void verifiedOutputCandidates(){
        List<String> candidates=new ArrayList<>(Arrays.asList("lens-silica","lens-quartz"));
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"gt.recipe.assembler","lens-silica",8,2,
                quantities("plate",1),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),2,false,Collections.emptyMap(),
                Collections.emptyMap(),candidates);
        candidates.clear();
        ExecutionPlan plan=ExecutionPlan.compile("output-candidates",Collections.singletonList(node),Collections.singletonList(0));
        invalid(plan::requireAutomaticExecution);
        ExecutionPlan roundTrip=ExecutionPlan.fromData(plan.toData());
        check(node.verifiedOutputAlternatives.equals(Arrays.asList("lens-silica","lens-quartz"))
                        &&roundTrip.steps.get(0).node.verifiedOutputAlternatives.equals(node.verifiedOutputAlternatives),
                "已验证产物候选不可变并随执行树往返保存");
        check(!ExecutionPlan.compile("legacy-output",Collections.singletonList(new ExecutionPlan.Node(0,"r","lens-silica",8,2,
                        quantities("plate",1),Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0))
                        .sameTreeAndScope(plan),"旧单身份产物许可不等同于候选许可");
        invalid(()->new ExecutionPlan.Node(0,"r","lens-silica",8,2,quantities("plate",1),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),2,false,Collections.emptyMap(),Collections.emptyMap(),Arrays.asList("other","lens-silica")));
        invalid(()->new ExecutionPlan.Node(0,"r","water",8,1000,Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB,false,
                Collections.emptyMap(),1000,false,Collections.emptyMap(),Collections.emptyMap(),Arrays.asList("water","lava")));
        Map<String,Object> malformed=new LinkedHashMap<>(plan.toData());
        Map<String,Object> malformedNode=new LinkedHashMap<>();
        ((Map<?,?>)((List<?>)malformed.get("nodes")).get(0)).forEach((key,value)->malformedNode.put((String)key,value));
        malformed.put("nodes",Collections.singletonList(malformedNode));
        malformedNode.put("verifiedOutputAlternatives",Arrays.asList("lens-silica","lens-silica"));
        invalid(()->ExecutionPlan.fromData(malformed));
    }

    private static void orderedConfiguredScope() {
        ExecutionPlan.Node first = node(0, 2, 1, Collections.emptyList());
        ExecutionPlan.Node hidden = node(1, 2, 1, Collections.singletonList(0));
        ExecutionPlan.Node goal = node(2, 5, 2, Collections.singletonList(1));
        ExecutionPlan.Node independent = node(3, 4, 2, Collections.emptyList());
        ExecutionPlan original = ExecutionPlan.compile("ordered-tree", Arrays.asList(first, hidden, goal, independent),
                Arrays.asList(2, 3));
        List<Integer> selected = Arrays.asList(3, 0, 2);
        ExecutionPlan reordered = original.selectOrderedConfiguredNodes(selected);
        check(reordered.configuredNodeIds.equals(selected) && reordered.orderedConfiguredNodes(), "冻结玩家设置的步骤顺序");
        check(reordered.steps.get(0).node.id == 3 && reordered.steps.get(2).node.target == 5, "重排后的运行索引保留原始配方与目标");
        check(reordered.treeSteps.equals(original.treeSteps) && reordered.roots.equals(Arrays.asList(3, 0, 2)), "原树和范围内目标仍完整可查");
        check(ExecutionPlan.fromData(reordered.toData()).sameTreeAndScope(reordered), "完整执行档案往返保留玩家顺序");
        ExecutionPlan legacy = original.selectConfiguredNodes(selected);
        check(!legacy.orderedConfiguredNodes() && legacy.configuredNodeIds.equals(Arrays.asList(0, 2, 3)), "旧执行格式继续按原树筛选");
        Map<String, Object> legacyInversion = new LinkedHashMap<String, Object>(legacy.toData());
        legacyInversion.put("configuredNodeIds", Arrays.asList(3L, 0L, 2L));
        invalid(() -> ExecutionPlan.fromData(legacyInversion));
        Map<String, Object> mixedScope = new LinkedHashMap<String, Object>(reordered.toData());
        mixedScope.put("configuredNodeIds", Arrays.asList(0L, 2L, 3L));
        invalid(() -> ExecutionPlan.fromData(mixedScope));
        invalid(() -> original.selectOrderedConfiguredNodes(Arrays.asList(2, 1)));
        invalid(() -> original.selectOrderedConfiguredNodes(Arrays.asList(2, 0)));
        invalid(() -> original.selectOrderedConfiguredNodes(Arrays.asList(0, 0)));
        invalid(() -> original.selectOrderedConfiguredNodes(Arrays.asList(0, 99)));
        invalid(() -> original.selectOrderedConfiguredNodes(Collections.emptyList()));
    }

    private static void orderedSessionPersistsPartialCollection() {
        ExecutionPlan.Node originalFirst = new ExecutionPlan.Node(0, "first", "first-output", 2, 2,
                Collections.emptyMap(), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan.Node playerFirst = new ExecutionPlan.Node(1, "second", "second-output", 2, 2,
                Collections.emptyMap(), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan order = ExecutionPlan.compile("serial", Arrays.asList(originalFirst, playerFirst), Arrays.asList(0, 1))
                .selectOrderedConfiguredNodes(Arrays.asList(1, 0));
        TaskSession session = TaskSession.logistics(order, "task", "world", Collections.emptyList());
        session.start();
        approveSerialBatch(session);
        session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        collect(session, playerFirst.output, 0, 1);

        TaskSession restored = TaskSession.restore(session.checkpoint(), "world");
        check(restored.plan.sameTreeAndScope(order) && restored.stepIndex() == 0 && restored.remainingOutput() == 1,
                "部分收货后恢复时仍停在玩家排在首位的节点");
        approveSerialBatch(restored);
        try {
            restored.begin(TaskSession.Kind.COLLECT, originalFirst.output, 1, 0);
            throw new AssertionError("前一节点尚未收齐，不得提前收取下一节点");
        } catch (IllegalStateException expected) {
            checks++;
        }
        collect(restored, playerFirst.output, 1, 2);
        TaskSession.Pending stow = restored.begin(TaskSession.Kind.DEPOSIT, playerFirst.output, 2, 2);
        check(restored.confirm(stow.actionId, restored.generation(), 0), "已确认当前节点产物存放");
        restored.finishBatch();
        TaskSession after = TaskSession.restore(restored.checkpoint(), "world");
        check(after.stepIndex() == 1 && after.plan.steps.get(after.stepIndex()).node.id == 0,
                "完成记录恢复后只推进到玩家排在第二位的节点");
    }

    private static void approveSerialBatch(TaskSession session) {
        check(session.approvePrecheck(session.generation(), "task", "serial", "world", true, true, true,
                ExecutionPlan.Mode.ONE_RECIPE, 1, TaskSession.Processing.CLEAR), "当前串行批次预检通过");
    }

    private static void collect(TaskSession session, String item, long before, long after) {
        TaskSession.Pending action = session.begin(TaskSession.Kind.COLLECT, item, 1, before);
        check(session.confirm(action.actionId, session.generation(), after), "记录当前产物的实际收货量");
    }

    private static void sharedSurplusRequiresSerialRoute() {
        ExecutionPlan.Node root = node(0, 1, 1, Arrays.asList(1, 2));
        ExecutionPlan.Node exact = new ExecutionPlan.Node(1, "same", "sticks", 4, 4, quantities("wood", 1),
                Collections.emptyMap(), Collections.emptyList(), true);
        for (long target : new long[]{0, 1, 4}) {
            ExecutionPlan.Node other = new ExecutionPlan.Node(2, "same", "sticks", target, 4, quantities("wood", 1),
                    Collections.emptyMap(), Collections.emptyList(), true);
            ExecutionPlan plan = ExecutionPlan.compile("repeated", Arrays.asList(root, exact, other), Collections.singletonList(0));
            ExecutionPlan restored = ExecutionPlan.fromData(plan.selectConfiguredNodes(Collections.singletonList(0)).toData());
            check(restored.requiresSerialRoute() == (target != 4), "跨分支余产及其零需求在还原范围后仍须按库存核算");
            if (target != 4) { invalid(restored::requireAutomaticExecution); }
            else { restored.requireAutomaticExecution(); }
        }
    }

    private static void fluidOutputModel() {
        ExecutionPlan.Node item = new ExecutionPlan.Node(0, "recipe", "same-identity", 1500, 1000,
                quantities("ore", 1), Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true);
        ExecutionPlan.Node fluid = new ExecutionPlan.Node(0, "recipe", "same-identity", 1500, 1000,
                quantities("ore", 1), Collections.<String, Long>emptyMap(), Collections.<String, Long>emptyMap(),
                Collections.<Integer>emptyList(), true, ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan itemPlan = ExecutionPlan.compile("units", Collections.singletonList(item), Collections.singletonList(0));
        ExecutionPlan fluidPlan = ExecutionPlan.compile("units", Collections.singletonList(fluid), Collections.singletonList(0));
        check(item.outputKind == ExecutionPlan.OutputKind.ITEM_COUNT, "旧构造器保持物品件数语义");
        check(!itemPlan.sameTreeAndScope(fluidPlan), "同名同数量的物品与流体不能互认同树");
        check(fluidPlan.steps.get(0).runs == 2 && fluidPlan.steps.get(0).surplus == 500,
                "流体按毫桶和原产率计算份数及余量");
        check(fluidPlan.steps.get(0).batch(0, ExecutionPlan.Mode.ONE_RECIPE).outputKind == ExecutionPlan.OutputKind.FLUID_MB,
                "批次保留输出单位");
        check(ExecutionPlan.fromData(fluidPlan.toData()).sameTreeAndScope(fluidPlan), "流体计划完整往返保留单位");
        check(ExecutionPlan.fromData(itemPlan.toData()).toData().equals(itemPlan.toData()), "旧物品计划数据格式保持不变");
        check(!((Map<?, ?>) ((List<?>) itemPlan.toData().get("nodes")).get(0)).containsKey("outputKind"),
                "旧物品存档不添加类型字段");
        Map<String, Object> invalidPlan = new LinkedHashMap<String, Object>(fluidPlan.toData());
        Map<String, Object> invalidNode = new LinkedHashMap<String, Object>();
        Object raw = ((List<?>) invalidPlan.get("nodes")).get(0);
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet()) { invalidNode.put((String) entry.getKey(), entry.getValue()); }
        invalidNode.put("outputKind", "UNKNOWN");
        invalidPlan.put("nodes", Collections.singletonList(invalidNode));
        invalid(() -> ExecutionPlan.fromData(invalidPlan));
        invalidNode.put("outputKind", null);
        invalid(() -> ExecutionPlan.fromData(invalidPlan));
        invalid(() -> new org.betterautosteve.task.TaskSession(fluidPlan, "task", "world"));
        invalid(() -> org.betterautosteve.task.TaskSession.logistics(fluidPlan, "task", "world", Collections.emptyList()));
        invalid(() -> org.betterautosteve.task.TaskSession.carrierLogistics(fluidPlan, "task", "world", Collections.emptyList()));
        invalid(() -> new ExecutionPlan.Node(0, "r", "water", 1, 1, Collections.<String, Long>emptyMap(),
                Collections.<String, Long>emptyMap(), Collections.<String, Long>emptyMap(),
                Collections.<Integer>emptyList(), true, null));
        // 未配置节点同样属于冻结原树，不能在旧会话持久化时丢失流体类型。
        ExecutionPlan mixed = ExecutionPlan.compile("mixed", Arrays.asList(item,
                new ExecutionPlan.Node(1, "fluid-recipe", "water", 1000, 1000, quantities("ore", 1),
                        Collections.<String, Long>emptyMap(), Collections.<String, Long>emptyMap(),
                        Collections.<Integer>emptyList(), true, ExecutionPlan.OutputKind.FLUID_MB)), Arrays.asList(0, 1));
        invalid(() -> new org.betterautosteve.task.TaskSession(mixed.selectConfiguredNodes(Collections.singletonList(0)), "task", "world"));
        ExecutionPlan scoped = mixed.selectConfiguredNodes(Collections.singletonList(0));
        ExecutionPlan restored = ExecutionPlan.fromData(scoped.toData());
        check(restored.sameTreeAndScope(scoped) && restored.treeSteps.get(1).node.outputKind == ExecutionPlan.OutputKind.FLUID_MB,
                "局部范围往返仍保留未执行流体节点的类型");
        invalid(() -> new org.betterautosteve.task.TaskSession(restored, "task", "world"));
        invalid(() -> ExecutionPlan.compile("overflow-fluid", Collections.singletonList(
                new ExecutionPlan.Node(0, "r", "water", Long.MAX_VALUE, 2, Collections.<String, Long>emptyMap(),
                        Collections.<String, Long>emptyMap(), Collections.<String, Long>emptyMap(),
                        Collections.<Integer>emptyList(), true, ExecutionPlan.OutputKind.FLUID_MB)), Collections.singletonList(0)));
    }

    private static ExecutionPlan.Node node(int id, long target, long yield, List<Integer> dependencies) {
        return new ExecutionPlan.Node(id, "selected-recipe-" + id, "output-" + id, target, yield,
                quantities("ore", 2), quantities("cell", 1), dependencies, true);
    }

    private static Map<String, Long> quantities(String item, long count) {
        Map<String, Long> result = new LinkedHashMap<String, Long>();
        result.put(item, count);
        return result;
    }

    private static void invalid(Runnable task) {
        try { task.run(); } catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("应拒绝不可靠计划");
    }

    private static void check(boolean value, String message) {
        if (!value) { throw new AssertionError(message); }
        checks++;
    }
}
