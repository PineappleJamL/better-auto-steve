package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 未知处理器多输入完整树必须按物化事实认证，不能退回炉单输入门。 */
public final class NeiGenericMachineSelectionTest {
    private static int checks;
    @SuppressWarnings("unchecked")
    public static void main(String[] args)throws Exception {
        stockOnlyProjectionPreservesOutputCandidates();
        Fixture f=new Fixture();List<?> selected=f.capture();
        check(selected.size()==1,"未知handler的双输入机器路线被保留");
        Object value=selected.get(0);
        check(field(value,"inputsPerRun").equals(map("dust",2L,"plate",3L)),"完整多输入数量向量");
        check(field(value,"output").equals("gear")&&field(value,"outputPerRun").equals(2L),"物化主产物与产率保留");
        check(field(value,"target").equals(3L)&&field(value,"runs").equals(2L)&&field(value,"surplus").equals(1L),"目标与份数余量不覆盖");
        check(field(value,"snapshotId").equals("generic-snapshot"),"快照ID保持");
        Fixture chain=new Fixture();chain.addDependency();List<?> linked=chain.capture();
        check(linked.size()==2&&field(linked.get(0),"nodeId").equals(1)&&field(linked.get(1),"nodeId").equals(0),"完整依赖保持拓扑顺序与原始node身份");
        check(field(linked.get(0),"plan")==field(linked.get(1),"plan")&&field(linked.get(1),"dependencies").equals(Collections.singletonList(1)),"每节点共享完整原树与依赖");
        check(field(linked.get(0),"target").equals(4L)&&field(linked.get(0),"outputPerRun").equals(2L),"上游真实需求及产率保持");
        Fixture wiremill=new Fixture();
        String circuit="30:gregtech:gt.integrated_circuit:1:null";
        Map<String,Object> circuitBookmark=wiremill.item(circuit,0);
        circuitBookmark.put("itemStack",wiremill.raw(circuit,0));
        wiremill.recipe.put("handlerName","gt.recipe.wiremill");
        wiremill.actual.put("handlerName","gt.recipe.wiremill");
        wiremill.recipe.put("ingredients",Arrays.asList(wiremill.raw(circuit,0),wiremill.raw("dust",2),wiremill.raw("plate",3)));
        wiremill.math.put("recipeIngredients",Arrays.asList(circuitBookmark,wiremill.a,wiremill.b));
        wiremill.actual.put("ingredients",new Object[]{wiremill.ingredient(circuit,0),wiremill.ingredient("dust",2),wiremill.ingredient("plate",3)});
        NeiPlanAdapter.RouteSelections configured=wiremill.adapter.captureConfigurationRoutesFields(wiremill.screen,"wiremill");
        check(configured.plan.treeSteps.get(0).node.inputsPerRun.equals(map("dust",2L,"plate",3L)),
                "配置入口核对电路号，零消耗电路不进入投料用量");
        check(configured.plan.treeSteps.get(0).node.catalysts.isEmpty(),"编程电路不作为实体催化剂搬运");
        check(Collections.singletonMap(0,1).equals(configured.circuitDefaults),"配置捕获保留已核实的电路编号");
        check(f.adapter.captureConfigurationRoutesFields(f.screen,"no-circuit").circuitDefaults.isEmpty(),
                "无电路条件的配方缺省编号");
        for(int number:new int[]{0,24}){
            String boundary="30:gregtech:gt.integrated_circuit:"+number+":null";
            circuitBookmark.put("itemStack",wiremill.raw(boundary,0));
            wiremill.recipe.put("ingredients",Arrays.asList(wiremill.raw(boundary,0),wiremill.raw("dust",2),wiremill.raw("plate",3)));
            wiremill.actual.put("ingredients",new Object[]{wiremill.ingredient(boundary,0),wiremill.ingredient("dust",2),wiremill.ingredient("plate",3)});
            check(Collections.singletonMap(0,number).equals(
                    wiremill.adapter.captureConfigurationRoutesFields(wiremill.screen,"wiremill-boundary").circuitDefaults),"电路编号支持边界 "+number);
        }
        circuitBookmark.put("itemStack",wiremill.raw(circuit,0));
        wiremill.recipe.put("ingredients",Arrays.asList(wiremill.raw(circuit,0),wiremill.raw("dust",2),wiremill.raw("plate",3)));
        wiremill.actual.put("ingredients",new Object[]{wiremill.ingredient("30:gregtech:gt.integrated_circuit:2:null",0),wiremill.ingredient("dust",2),wiremill.ingredient("plate",3)});
        reject(wiremill);
        wiremill.actual.put("ingredients",new Object[]{wiremill.ingredient(circuit,0),wiremill.ingredient("dust",2),wiremill.ingredient("plate",3)});
        circuitBookmark.put("chance",9999L);reject(wiremill);
        circuitBookmark.put("chance",10000L);
        wiremill.math.put("recipeIngredients",Arrays.asList(wiremill.a,wiremill.b));reject(wiremill);
        omittedVirtualCircuit();
        catalystCapture();
        itemAlternativeConfiguration();
        selectedSlotDoesNotInheritRecipeRepresentative();
        outputAlternativeConfiguration();
        byproductSourceConfiguration();
        matchingDisplayedAlternativeNeedsNoGtMatcher();
        chancedOutputConfiguration();
        sharedFixedAndChanceBranches();
        linkedNativeMachineInput();
        repeatedCandidateBranch();
        for(int kind=0;kind<16;kind++) {
            Fixture bad=new Fixture();
            switch(kind) {
                case 0:bad.recipe.put("ingredients",Collections.singletonList(bad.raw("dust",2)));break;
                case 1:bad.recipe.put("ingredients",Arrays.asList(bad.raw("dust",2),bad.raw("plate",2)));break;
                case 2:bad.recipe.put("result",bad.raw("wrong",0));break;
                case 3:bad.math.put("recipeResults",Arrays.asList(bad.output,bad.item("bonus",1)));break;
                case 4:bad.b.put("fluid",true);break;
                case 5:bad.b.put("container",true);break;
                case 6:bad.b.put("chance",9999L);break;
                case 7:bad.leafB.put("requestedAmount",5L);bad.leafB.put("producedAmount",5L);break;
                case 8:bad.recipe.put("ingredients",Collections.emptyList());break;
                case 9:bad.children.put(bad.root,Arrays.asList(bad.leafA,bad.leafA));break;
                case 10:bad.ui.put("useInventorySnapshot",true);break;
                case 11:bad.access.late=()->bad.recipe.put("handlerName","changed");break;
                case 12:bad.actual.put("results",new Object[]{bad.ingredient("gear",2),bad.ingredient("bonus",1)});break;
                case 13:bad.actual.put("results",new Object[]{bad.ingredient("gear",3)});break;
                case 14:bad.actual.put("ingredients",new Object[]{bad.ingredient("dust",2)});break;
                case 15:bad.access.materialized=null;break;
                default:throw new AssertionError();
            }
            reject(bad);
        }
        Fixture late=new Fixture();late.access.rawLate=()->((Object[])late.actual.get("ingredients"))[0]=late.ingredient("intruder",1);reject(late);
        Fixture chance=new Fixture();((Map<String,Object>)((Object[])chance.actual.get("results"))[0]).put("chance",5000);reject(chance);
        Fixture empty=new Fixture();((Map<String,Object>)((Object[])empty.actual.get("results"))[0]).put("amount",0);reject(empty);
        try{f.adapter.captureFurnaceSelectionsFields(f.screen,"legacy");throw new AssertionError("旧炉入口不可被通用化扩权");}catch(ReflectiveOperationException expected){checks++;}
        try{selected.clear();throw new AssertionError("选择列表须冻结");}catch(UnsupportedOperationException expected){checks++;}
        System.out.println("NeiGenericMachineSelectionTest: "+checks+" checks passed");
    }

    /** 正式第 65 组红合金板只保存了锭的输入书签，配方键仍带零耗电路 1。 */
    private static void omittedVirtualCircuit()throws Exception {
        String circuit="30:gregtech:gt.integrated_circuit:1:null";
        String ingot="23:gregtech:gt.metaitem.01:11308:null",plate="23:gregtech:gt.metaitem.01:17308:null";
        Fixture f=new Fixture();
        f.recipe.put("handlerName","gt.recipe.metalbender");f.actual.put("handlerName",f.recipe.get("handlerName"));
        f.recipe.put("ingredients",Arrays.asList(f.raw(circuit,0),f.raw(ingot,1)));
        f.recipe.put("result",f.raw(plate,0));
        f.a.putAll(f.item(ingot,1));f.output.putAll(f.item(plate,1));
        amounts(f.root,1,1);amounts(f.leafA,1,1);
        f.math.put("items",Arrays.asList(f.root,f.leafA));f.parents.remove(f.leafB);
        f.children.put(f.root,Collections.singletonList(f.leafA));
        f.math.put("recipeIngredients",Collections.singletonList(f.a));
        f.actual.put("results",new Object[]{f.ingredient(plate,1)});
        Map<String,Object> metal=f.ingredient(ingot,1),condition=f.ingredient(circuit,0);
        f.actual.put("ingredients",new Object[]{metal,condition});
        NeiPlanAdapter.RouteSelections selected=f.adapter.captureLogisticsFields(f.screen,"red-alloy").routes;
        check(selected.plan.unavailableRecipes.isEmpty(),"红合金板不能降级成库存依赖 "+selected.plan.unavailableRecipes);
        ExecutionPlan.Node node=selected.plan.treeSteps.get(0).node;
        check(selected.circuitDefaults.equals(Collections.singletonMap(0,1))&&node.catalysts.isEmpty()
                &&node.inputsPerRun.equals(Collections.singletonMap(ingot,1L))&&node.output.equals(plate),
                "原生槽乱序仍保留电路 1，不添加实体电路");
        RecipeTreeSnapshot snapshot=f.adapter.captureTreeSnapshotFields(f.screen,"red-alloy");
        check(snapshot.nodes.get(0).circuitDefault==1&&snapshot.matches(selected.plan),"树和物流共用已核实的电路条件");
        metal.put("items",new Raw[]{f.raw(ingot,1),f.raw("alternate",2)});
        node=f.adapter.captureLogisticsFields(f.screen,"alternatives").routes.plan.treeSteps.get(0).node;
        check(node.verifiedItemAlternatives.get(ingot).contains("alternate")
                &&node.verifiedAlternativeAmounts.get(ingot).get("alternate")==2L,"保留同槽候选及原生数量");
        metal.put("items",new Raw[]{f.raw(ingot,1)});
        condition.put("chance",9000);rejectDuplicate(f,"随机电路不能补回");condition.put("chance",10000);
        condition.put("items",new Raw[]{f.raw(circuit,0),f.raw("other",0)});rejectDuplicate(f,"混合条件不唯一");
        f.actual.put("ingredients",new Object[]{metal,f.ingredient("30:gregtech:gt.integrated_circuit:2:null",0)});
        rejectDuplicate(f,"电路号不符");
        f.actual.put("ingredients",new Object[]{metal});rejectDuplicate(f,"原生电路槽不存在");
        f.actual.put("ingredients",new Object[]{metal,f.ingredient(circuit,0)});
        f.recipe.put("handlerName","other.handler");f.actual.put("handlerName","other.handler");
        rejectDuplicate(f,"非 GT 处理器不能省略电路书签");
        f.recipe.put("handlerName","gt.recipe.metalbender");f.actual.put("handlerName",f.recipe.get("handlerName"));
        for(int n:new int[]{0,1}){
            f.recipe.put("ingredients",Arrays.asList(f.raw("other",n),f.raw(ingot,1)));
            f.actual.put("ingredients",new Object[]{metal,f.ingredient("other",n)});
            rejectDuplicate(f,"不得推断缺失的实体投入或催化剂");
        }
    }

    private static void stockOnlyProjectionPreservesOutputCandidates(){
        ExecutionPlan.Node output=new ExecutionPlan.Node(0,"output-candidates","lens-a",3,1,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,Collections.emptyMap(),
                Collections.emptyMap(),Arrays.asList("lens-a","lens-b"));
        Map<Integer,String> stockOnly=new LinkedHashMap<>();stockOnly.put(1,"dust");
        List<ExecutionPlan.Node> projected=NeiPlanAdapter.projectStockOnlyNodes(Collections.singletonList(output),
                stockOnly,Collections.emptySet());
        check(projected.size()==1&&projected.get(0).dependencies.isEmpty()
                        &&projected.get(0).verifiedOutputAlternatives.equals(Arrays.asList("lens-a","lens-b")),
                "仅现货投影重建节点时保留NEI核验的全部产物候选");
    }
    @SuppressWarnings("unchecked")
    private static void itemAlternativeConfiguration()throws Exception {
        Fixture machine=new Fixture();
        machine.recipe.put("ingredients",Arrays.asList(machine.raw("ore-canonical",2),machine.raw("plate",3)));
        Map<String,Object> part=(Map<String,Object>)((Object[])machine.actual.get("ingredients"))[0];
        part.put("items",new Raw[]{machine.raw("ore-canonical",2),machine.raw("dust",2)});
        machine.access.provenCatalysts=Collections.emptyMap();
        machine.a.put("permutations",map("ore-canonical",machine.raw("ore-canonical",2),
                "dust",machine.raw("dust",2),"bulk-dust",machine.raw("bulk-dust",4)));
        NeiPlanAdapter.RouteSelections selected=machine.adapter.captureConfigurationRoutesFields(machine.screen,"item-alternative");
        check(selected.plan.treeSteps.get(0).node.inputsPerRun.equals(map("dust",2L,"plate",3L))
                        &&selected.plan.treeSteps.get(0).node.verifiedItemAlternatives
                                .equals(Collections.singletonMap("dust",Arrays.asList("dust","bulk-dust","ore-canonical")))
                        &&selected.plan.treeSteps.get(0).node.alternativeItemAmount("dust","bulk-dust")==4L,
                "NEI 同槽 tooltip 候选直接保留树选身份，不要求额外 GT matcher");
        check(machine.access.sourceCalls==0,"同槽 NEI 候选不调用 GT matcher");
        part.put("activeIndex",1);
        check(machine.adapter.captureConfigurationRoutesFields(machine.screen,"rotated").machines.size()==1,
                "轮播到树选候选不改变配方资格");
        machine.access.provenCatalysts=null;
        check(machine.adapter.captureConfigurationRoutesFields(machine.screen,"no-extra-matcher").machines.size()==1,
                "GT 来源 matcher 不可用仍接受已核实的 NEI 同槽候选");
        machine.access.provenCatalysts=Collections.emptyMap();
        part.put("activeIndex",0);
        part.put("items",new Raw[]{machine.raw("ore-canonical",2)});
        machine.a.put("permutations",map("ore-canonical",machine.raw("ore-canonical",2)));
        int sourceCalls=machine.access.sourceCalls;
        assertAlternativeDiagnostic(machine,"machine-item-alternatives");
        check(machine.access.sourceCalls==sourceCalls,"树选原料不在同一槽时不得请求来源证明");
        part.put("items",new Raw[]{machine.raw("ore-canonical",2),machine.raw("dust",1)});
        rejectConfiguration(machine,"候选数量不等不得替代");
        part.put("items",new Raw[]{machine.raw("ore-canonical",2),machine.raw("dust",2)});
        machine.a.put("permutations",map("ore-canonical",machine.raw("ore-canonical",2),"dust",machine.raw("dust",2)));
        machine.recipe.put("ingredients",Arrays.asList(machine.raw("foreign",2),machine.raw("plate",3)));
        rejectConfiguration(machine,"原键代表也必须属于同一原生槽");
        machine.recipe.put("ingredients",Arrays.asList(machine.raw("ore-canonical",2),machine.raw("plate",3)));
        reject(machine);
    }
    private static void selectedSlotDoesNotInheritRecipeRepresentative()throws Exception {
        String key="29:IC2:itemPartIndustrialDiamond:0:null",selected="17:minecraft:diamond:0:null";
        for(String visible:Arrays.asList(key,selected)){
            for(int mode=0;mode<3;mode++){
                Fixture f=new Fixture();
                f.recipe.put("ingredients",Arrays.asList(f.raw(key,2),f.raw("plate",3)));
                f.a.put("identity",selected);f.a.put("itemStack",f.raw(selected,4));
                if(mode==1){f.a.put("permutations",map(selected,f.raw(selected,2)));}
                if(mode==2){f.a.put("permutations",map(selected,f.raw(selected,2),key,f.raw(key,2)));}
                f.actual.put("ingredients",new Object[]{f.ingredient("plate",3),f.ingredient(visible,2)});
                ExecutionPlan plan=f.adapter.captureLogisticsFields(f.screen,"diamond").routes.plan;
                check(plan.unavailableRecipes.isEmpty(),"明确选中的单槽钻石不可被代表物拦截 "+plan.unavailableRecipes);
                ExecutionPlan.Node bound=plan.treeSteps.get(0).node;
                check(bound.inputsPerRun.equals(map(selected,2L,"plate",3L))&&f.access.sourceCalls==0,
                        "按树选单份量绑定，不读取显示总量或 GT 匹配器");
                check(bound.verifiedItemAlternatives.equals(mode==2?Collections.singletonMap(selected,Arrays.asList(selected,key))
                        :Collections.emptyMap()),"只允许同槽明确列出的候选");
                if(mode==1){rejectConfiguration(f,"旧来源诊断仍单独要求代表物对应");}
                f.a.put("permutations",map(selected,f.raw(selected,1)));
                check(f.adapter.captureLogisticsFields(f.screen,"wrong-amount").routes.plan.unavailableRecipes.containsKey(0),
                        "错误单份量不能授权生产");
            }
        }
    }
    private static void assertAlternativeDiagnostic(Fixture fixture,String stage)throws Exception {
        try {
            fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"rejected");
            throw new AssertionError("无效变体必须拒绝");
        } catch (ReflectiveOperationException rejected) {
            String detail=new TreeCaptureDiagnostics().report("打开配置",true,1,"rejected",rejected,0);
            check(detail!=null&&detail.contains("stage="+stage+" node=0 handler=example.any.UnseenMachineHandler")
                    &&detail.contains("declared=[")&&detail.contains("selected=["),"日志能定位拒绝节点和投入差异");
        }
    }
    @SuppressWarnings("unchecked")
    private static void outputAlternativeConfiguration()throws Exception {
        Fixture fixture=new Fixture();
        fixture.access.provenCatalysts=Collections.emptyMap();
        Map<String,Object> output=(Map<String,Object>)((Object[])fixture.actual.get("results"))[0];
        output.put("items",new Raw[]{fixture.raw("gear",2),fixture.raw("gear-variant",2)});
        ExecutionPlan plan=fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"output-alternatives").plan;
        check(plan.treeSteps.get(0).node.verifiedOutputAlternatives.equals(Arrays.asList("gear","gear-variant")),
                "配置捕获只把同一NEI确定产物槽的候选作为产物身份集合");
        int calls=fixture.access.sourceCalls;
        output.put("activeIndex",1);
        ExecutionPlan chosen=fixture.adapter.captureLogisticsFields(fixture.screen,"selected-only").routes.plan;
        check(chosen.unavailableRecipes.isEmpty()&&fixture.access.sourceCalls==calls
                        &&chosen.treeSteps.get(0).node.verifiedOutputAlternatives.equals(Collections.singletonList("gear"))
                        &&chosen.treeSteps.get(0).node.outputItemsPerRun.equals(Collections.singletonMap("gear",2L)),
                "物流只按树选产物收货，轮播不改变授权也不重查 GT");
        output.put("activeIndex",0);
        output.put("items",new Raw[]{fixture.raw("gear",2),fixture.raw("gear-variant",1)});
        check(fixture.adapter.captureLogisticsFields(fixture.screen,"unequal").routes.plan.unavailableRecipes.containsKey(0),
                "不同量的候选不能当作树选产率");
        rejectConfiguration(fixture,"产物候选用量不同不能共用目标计数");
        output.put("items",new Raw[]{fixture.raw("gear",2),fixture.raw("gear-variant",2)});
        output.put("chance",9999L);
        rejectConfiguration(fixture,"概率产物不能伪装成确定候选产物");
    }
    private static void byproductSourceConfiguration()throws Exception {
        Fixture fixture=new Fixture();
        fixture.actual.put("results",new Object[]{fixture.ingredient("gear",2),fixture.ingredient("slag",3)});
        fixture.access.provenCatalysts=Collections.emptyMap();
        fixture.access.nativeItemOutputs=Collections.singletonMap("gear",2L);
        assertAlternativeDiagnostic(fixture,"recipe-source");
        fixture.access.nativeItemOutputs=new LinkedHashMap<>(fixture.access.nativeItemOutputs);
        fixture.access.nativeItemOutputs.put("slag",3L);
        check(fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"byproduct").plan.treeSteps.get(0).node.multipleOutputs,
                "来源核对全部物品产物和实际数量，不得丢弃副产物");
    }
    @SuppressWarnings("unchecked")
    private static void linkedNativeMachineInput()throws Exception {
        Fixture fixture=new Fixture();fixture.addDependency();
        fixture.recipe.put("handlerName","gt.recipe.assembler");fixture.actual.put("handlerName",fixture.recipe.get("handlerName"));
        Map<String,Object> producer=(Map<String,Object>)fixture.leafA.get("prefItem");
        Map<String,Object> producerRecipe=(Map<String,Object>)producer.get("recipeId");
        producer.put("identity","carbon");producer.put("itemStack",fixture.raw("carbon",2));
        producerRecipe.put("result",fixture.raw("carbon",0));
        ((Map<String,Object>)fixture.access.byRecipe.get(producerRecipe)).put("results",new Object[]{fixture.ingredient("carbon",2)});
        Map<String,Object> linkedSlot=fixture.ingredient("dust",2);
        linkedSlot.put("items",new Raw[]{fixture.raw("dust",2),fixture.raw("carbon",2)});
        fixture.actual.put("ingredients",new Object[]{linkedSlot,fixture.ingredient("plate",3)});
        fixture.access.provenCatalysts=Collections.emptyMap();
        ExecutionPlan plan=fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"linked-carbon").plan;
        check(plan.treeSteps.get(1).node.inputsPerRun.equals(map("carbon",2L,"plate",3L))
                &&plan.treeSteps.get(1).node.dependencies.equals(Collections.singletonList(1))&&"dust".equals(fixture.a.get("identity")),
                "按 NEI 连线核对可消耗上游产物，保留书签原选料和依赖");
        check(fixture.access.sourceCalls==2,"同一槽分别核对书签身份和上游产物的原生消耗资格");
        RecipeTreeSnapshot snapshot=fixture.adapter.captureTreeSnapshotFields(fixture.screen,"linked-preview");
        NeiPlanAdapter.RouteSelections current=fixture.adapter.captureLogisticsFields(fixture.screen,"linked-preview").routes;
        check(current.plan.unavailableRecipes.isEmpty()&&snapshot.matches(current.plan),
                "快照与严格计划应按同槽等量的上游产物核对 "+snapshot.configurationTreeMismatch(current.plan));
        check(ConfigurationClient.configurationRoutes(snapshot,null,()->current).machines.size()==2,
                "已认证的机器替代可以打开配置");
        linkedSlot.put("items",new Raw[]{fixture.raw("dust",2)});
        check(!fixture.adapter.captureTreeSnapshotFields(fixture.screen,"lost").matches(current.plan),
                "上游替代资格失效后不能用旧计划通过快照核对");
        linkedSlot.put("items",new Raw[]{fixture.raw("dust",2),fixture.raw("carbon",2)});
        fixture.actual.put("results",new Object[]{fixture.ingredient("gear",2),fixture.ingredient("slag",3)});
        fixture.access.nativeItemOutputs=new LinkedHashMap<>();
        fixture.access.nativeItemOutputs.put("gear",2L);
        fixture.access.nativeItemOutputs.put("slag",3L);
        plan=fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"linked-byproduct").plan;
        check(plan.treeSteps.get(1).node.multipleOutputs&&fixture.access.sourceCalls==4,
                "上游替代和原书签均按完整主副产物向量证明");
        fixture.actual.put("results",new Object[]{fixture.ingredient("gear",2)});
        fixture.access.nativeItemOutputs=null;
        fixture.access.rejectedInput="dust";assertAlternativeDiagnosticForMachineSource(fixture);
        fixture.access.rejectedInput="carbon";assertAlternativeDiagnosticForMachineSource(fixture);
        fixture.access.rejectedInput=null;

        fixture.b.put("factor",2L);amounts(fixture.leafB,4,4);
        fixture.recipe.put("ingredients",Arrays.asList(fixture.raw("dust",2),fixture.raw("plate",2)));
        linkedSlot.put("items",new Raw[]{fixture.raw("dust",2),fixture.raw("plate",2)});
        Map<String,Object> second=fixture.ingredient("plate",2);
        second.put("items",new Raw[]{fixture.raw("plate",2),fixture.raw("carbon",2)});
        fixture.actual.put("ingredients",new Object[]{linkedSlot,second});
        int calls=fixture.access.sourceCalls;
        rejectConfiguration(fixture,"两个向量都能分配，但挪动其它输入槽时须拒绝上游替代");
        check(fixture.access.sourceCalls==calls,"跨槽替代在请求原生来源前拒绝");
    }

    @SuppressWarnings("unchecked")
    private static void repeatedCandidateBranch()throws Exception {
        Fixture f=new Fixture();f.addDependency();
        String circuit="30:gregtech:gt.integrated_circuit:9:null";
        Map<String,Object> condition=f.item(circuit,0);condition.put("itemStack",f.raw(circuit,0));
        f.recipe.put("handlerName","gt.recipe.metalbender");f.actual.put("handlerName",f.recipe.get("handlerName"));
        f.recipe.put("ingredients",Arrays.asList(f.raw("plate",2),f.raw(circuit,0)));
        f.b.put("factor",2L);
        Map<String,Object> slot=f.ingredient("plate",2);
        slot.put("items",new Raw[]{f.raw("plate",2),f.raw("dust",2)});
        f.actual.put("ingredients",new Object[]{slot,f.ingredient(circuit,0)});
        Map<String,Object> base=(Map<String,Object>)((List<?>)f.math.get("recipeIngredients")).get(2);
        Map<String,Object> second=node(base,null,2,2);
        f.leafB.put("prefItem",f.leafA.get("prefItem"));amounts(f.leafB,4,2);
        f.children.put(f.leafB,Collections.singletonList(second));f.parents.put(second,f.leafB);
        f.math.put("items",Arrays.asList(f.root,f.leafA,f.leafB,f.children.get(f.leafA).get(0),second));
        f.math.put("recipeIngredients",Arrays.asList(f.a,condition,f.b,base));
        RecipeTreeSnapshot snapshot=f.adapter.captureTreeSnapshotFields(f.screen,"duplicate");
        NeiPlanAdapter.RouteSelections current=f.adapter.captureLogisticsFields(f.screen,"duplicate").routes;
        check(current.plan.unavailableRecipes.isEmpty()&&snapshot.matches(current.plan),
                "一个原生正槽的两个等量候选不应重复计入 "+snapshot.configurationTreeMismatch(current.plan));
        ExecutionPlan.Node root=current.plan.treeSteps.get(1).node;
        check(root.dependencies.equals(Collections.singletonList(1))&&root.inputsPerRun.equals(map("dust",2L))
                &&current.circuitDefaults.equals(Collections.singletonMap(0,9))&&current.machines.size()==2,
                "只保留一个实际投入和一条上游生产链，零耗电路保持");
        check(snapshot.nodes.size()==5&&f.children.get(f.root).size()==2
                &&ConfigurationClient.configurationRoutes(snapshot,null,()->current)==current,"不修改原树即可进入配置");
        amounts(second,3,3);
        check(!f.adapter.captureTreeSnapshotFields(f.screen,"changed").matches(current.plan),"重复分支深层用量改变仍拒绝");
        rejectDuplicate(f,"深层原料数量错误");
        amounts(second,2,2);
        amounts(f.leafB,3,2);rejectDuplicate(f,"直接分支数量错误");amounts(f.leafB,4,2);
        slot.put("items",new Raw[]{f.raw("plate",2)});rejectDuplicate(f,"原生槽缺少候选");
        check(!f.adapter.captureTreeSnapshotFields(f.screen,"stale").matches(current.plan),"当前槽位缺少候选不能复用旧计划");
        slot.put("items",new Raw[]{f.raw("dust",2)});
        f.a.put("permutations",map("dust",f.raw("dust",2),"plate",f.raw("plate",2)));
        rejectDuplicate(f,"气泡与物化槽冲突时拒绝旧候选");
        f.a.remove("permutations");
        slot.put("items",new Raw[]{f.raw("plate",3),f.raw("dust",2)});rejectDuplicate(f,"同槽候选用量不等");
        f.recipe.put("ingredients",Arrays.asList(f.raw("plate",2),f.raw(circuit,0),f.raw("dust",2)));
        f.actual.put("ingredients",new Object[]{f.ingredient("plate",2),f.ingredient(circuit,0),f.ingredient("dust",2)});
        ExecutionPlan real=f.adapter.captureLogisticsFields(f.screen,"real-slots").routes.plan;
        check(real.treeSteps.size()==3&&real.treeSteps.get(2).node.inputsPerRun.equals(map("dust",4L)),
                "两个真实消耗槽绝不能合并");
    }

    private static void rejectDuplicate(Fixture fixture,String reason)throws Exception {
        try{
            ExecutionPlan plan=fixture.adapter.captureLogisticsFields(fixture.screen,"invalid").routes.plan;
            check(plan.unavailableRecipes.containsKey(0),reason);
        }catch(ReflectiveOperationException expected){checks++;}
    }

    private static void assertAlternativeDiagnosticForMachineSource(Fixture fixture)throws Exception {
        try{
            fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"rejected-linked-source");
            throw new AssertionError("任一身份缺少 GT 来源时须拒绝");
        }catch(ReflectiveOperationException rejected){
            String report=new TreeCaptureDiagnostics().report("打开配置",true,18,"linked",rejected,0);
            check(report!=null&&report.contains("stage=recipe-source node=0 handler=gt.recipe.assembler"),"拒绝定位到机器原生来源");
        }
    }
    @SuppressWarnings("unchecked")
    private static void chancedOutputConfiguration()throws Exception {
        Fixture positive=new Fixture();
        positive.addDependency();
        Map<String,Object> preferred=(Map<String,Object>)positive.leafA.get("prefItem");
        Map<String,Object> recipe=(Map<String,Object>)preferred.get("recipeId");
        Map<String,Object> upstream=(Map<String,Object>)positive.access.byRecipe.get(recipe);
        String representative="19:BiomesOPlenty:logs1:0:null",oak="13:minecraft:log:0:null";
        recipe.put("handlerName","gt.recipe.macerator");upstream.put("handlerName",recipe.get("handlerName"));
        recipe.put("ingredients",Collections.singletonList(positive.raw(representative,1)));
        Map<String,Object> slot=positive.ingredient(representative,1);
        slot.put("items",new Raw[]{positive.raw(representative,1),positive.raw(oak,1),positive.raw(oak,1)});
        upstream.put("ingredients",new Object[]{slot});
        Map<String,Object> logLeaf=(Map<String,Object>)positive.children.get(positive.leafA).get(0);
        Map<String,Object> logBookmark=(Map<String,Object>)logLeaf.get("ingrItem");
        logBookmark.put("identity",oak);logBookmark.put("itemStack",positive.raw(oak,1));
        preferred.put("factor",1L);
        preferred.put("chance",68000L);
        upstream.put("results",new Object[]{positive.ingredient("dust",6),map("items",new Raw[]{positive.raw("dust",1)},
                "activeIndex",0,"amount",1,"chance",8000)});
        amounts(positive.root,63,32);
        amounts(positive.leafA,64,10);
        amounts(positive.leafB,96,32);
        amounts(logLeaf,10,10);
        positive.access.chanceSource=new NeiPlanAdapter.ChanceItemSource(6,7,()->{});

        ExecutionPlan plan=positive.adapter.captureConfigurationRoutesFields(positive.screen,"wood-powder").plan;
        ExecutionPlan.Step powder=plan.treeSteps.get(0);
        check(powder.node.target==64&&powder.node.outputPerRun==6&&powder.node.maximumOutputPerRun==7&&powder.runs==11
                &&powder.node.verifiedChanceOutput&&!powder.node.multipleOutputs,"NEI预计10次只用于校验树，实物64按保底6规划11次");
        check(powder.node.inputsPerRun.equals(Collections.singletonMap(oak,1L)),"重复展示的实际橡木仍只投一根");
        check(plan.treeSteps.get(1).node.target==63&&plan.treeSteps.get(1).node.dependencies.equals(Collections.singletonList(1)),
                "生产目标和当前树节点保持");
        check(positive.access.requestedChanceWeight==68000,"透过完整配置入口核对原生68000加权产物");
        slot.put("items",new Raw[]{positive.raw(representative,1),positive.raw(oak,1),positive.raw(oak,2)});
        rejectConfiguration(positive,"同身份但数量不同的轮播候选必须拒绝");
        slot.put("items",new Raw[]{positive.raw(representative,1),positive.raw(oak,1),positive.raw(oak,1)});
        positive.access.chanceSource=null;
        rejectConfiguration(positive,"概率产物缺少原生保证证明仍拒绝");
        positive.access.requestedChanceWeight=0;
        positive.access.selectedChanceSource=new NeiPlanAdapter.ChanceItemSource(6,7,()->{},
                Collections.singletonMap("dust",6L),Collections.emptyMap(),Collections.singletonMap("dust",7L));
        ExecutionPlan logistic=positive.adapter.captureLogisticsFields(positive.screen,"bounded-chance").routes.plan;
        ExecutionPlan.Step bounded=logistic.treeSteps.get(0);
        check(positive.access.requestedChanceWeight==0&&bounded.node.verifiedChanceOutput&&bounded.node.outputPerRun==6
                &&bounded.node.maximumOutputPerRun==7&&bounded.runs==11
                &&bounded.node.optionalItemsPerRun.equals(Collections.singletonMap("dust",1L)),
                "物流按指定原生槽的保底与上限规划，未计入期望产量");
        Object originalResults=upstream.put("results",new Object[0]);
        ExecutionPlan unresolved=positive.adapter.captureLogisticsFields(positive.screen,"unknown-chance").routes.plan;
        check(unresolved.unavailableRecipes.keySet().equals(Collections.singleton(1))
                &&unresolved.treeSteps.get(0).node.outputItemsPerRun.isEmpty()
                &&!unresolved.treeSteps.get(0).node.verifiedChanceOutput,"未解析概率配方保留现货需求，不承诺产量");
        upstream.put("results",originalResults);
        positive.access.chanceSource=new NeiPlanAdapter.ChanceItemSource(6,7,()->{});
        amounts(positive.leafA,64,11);
        rejectConfiguration(positive,"禁止把保底计划的批次数反写为已经选定的NEI树批次数");

        Fixture zero=new Fixture();
        zero.addDependency();
        Map<String,Object> optional=(Map<String,Object>)zero.leafA.get("prefItem");
        Map<String,Object> optionalRecipe=(Map<String,Object>)zero.access.byRecipe.get(optional.get("recipeId"));
        optional.put("factor",1L);
        optional.put("chance",5000L);
        optionalRecipe.put("results",new Object[]{map("items",new Raw[]{zero.raw("dust",1)},"activeIndex",0,"amount",1,"chance",5000)});
        amounts(zero.leafA,4,8);
        amounts((Map<String,Object>)zero.children.get(zero.leafA).get(0),8,8);
        zero.access.chanceSource=new NeiPlanAdapter.ChanceItemSource(0,1,()->{});
        ExecutionPlan stock=zero.adapter.captureConfigurationRoutesFields(zero.screen,"optional").plan;
        check(stock.treeSteps.size()==1&&stock.treeSteps.get(0).node.dependencies.isEmpty()
                &&stock.treeSteps.get(0).node.inputsPerRun.get("dust")==2L
                &&stock.stockOnlyNodes.equals(Collections.singletonMap(1,"dust")),"零保底产物保留需求与画布节点但移除制作依赖");
        check(zero.children.get(zero.leafA).size()==1&&zero.leafA.get("prefItem")==optional,"未修改原始NEI节点和连线");

        Map<String,Object> randomPart=map("items",new Raw[]{zero.raw("dust",1)},"activeIndex",0,"amount",1,"chance",5000);
        optional.put("chance",10000L);
        optionalRecipe.put("results",new Object[]{randomPart,new LinkedHashMap<>(randomPart)});
        amounts(zero.leafA,4,4);
        Map<String,Object> prunedLeaf=(Map<String,Object>)zero.children.get(zero.leafA).get(0);
        amounts(prunedLeaf,4,4);
        Map<String,Object> absentKey=map("key","absent-producer","handlerName","example.UnavailableMachine",
                "ingredients",Collections.singletonList(zero.raw("ore",1)),"result",zero.raw("base",0));
        Map<String,Object> absentResult=zero.item("base",1),absentInput=zero.item("ore",1);
        absentResult.put("recipeId",absentKey);absentInput.put("recipeId",absentKey);
        prunedLeaf.put("prefItem",absentResult);
        Map<String,Object> oreLeaf=node(absentInput,null,4,4);
        zero.children.put(prunedLeaf,Collections.singletonList(oreLeaf));zero.parents.put(oreLeaf,prunedLeaf);
        List<Object> topology=new ArrayList<>((List<?>)zero.math.get("items"));topology.add(oreLeaf);
        zero.math.put("items",topology);
        List<Object> inputs=new ArrayList<>((List<?>)zero.math.get("recipeIngredients"));inputs.add(absentInput);
        List<Object> outputs=new ArrayList<>((List<?>)zero.math.get("recipeResults"));outputs.add(absentResult);
        zero.math.put("recipeIngredients",inputs);zero.math.put("recipeResults",outputs);
        zero.access.chanceSource=new NeiPlanAdapter.ChanceItemSource(0,2,()->{});
        ExecutionPlan aggregate=zero.adapter.captureConfigurationRoutesFields(zero.screen,"aggregate-zero").plan;
        check(aggregate.treeSteps.size()==1&&aggregate.stockOnlyNodes.equals(Collections.singletonMap(1,"dust"))
                &&zero.access.requestedChanceWeight==10000&&zero.children.get(prunedLeaf).get(0)==oreLeaf,
                "两次50%合计书签100%仍无保底，原树保留无法物化的无用上游");

        Fixture zeroRoot=new Fixture();
        zeroRoot.output.put("factor",1L);
        zeroRoot.output.put("chance",5000L);
        zeroRoot.actual.put("results",new Object[]{map("items",new Raw[]{zeroRoot.raw("gear",1)},"activeIndex",0,"amount",1,"chance",5000)});
        amounts(zeroRoot.root,3,6);amounts(zeroRoot.leafA,12,6);amounts(zeroRoot.leafB,18,6);
        zeroRoot.access.chanceSource=new NeiPlanAdapter.ChanceItemSource(0,1,()->{});
        ExecutionPlan rootStock=zeroRoot.adapter.captureConfigurationRoutesFields(zeroRoot.screen,"stock-only-root").plan;
        check(rootStock.treeSteps.isEmpty()&&rootStock.treeRoots.equals(Collections.singletonList(0))
                &&rootStock.stockOnlyNodes.equals(Collections.singletonMap(0,"gear"))
                &&rootStock.stockOnlyTargets.equals(Collections.singletonMap(0,3L)),"零保底根仅保留原书签的现货目标数量");
    }
    @SuppressWarnings("unchecked")
    private static void sharedFixedAndChanceBranches()throws Exception {
        for(boolean chanceFirst:new boolean[]{false,true}){
            Fixture fixture=new Fixture();
            fixture.addDependency();
            Map<String,Object> fixed=(Map<String,Object>)fixture.leafA.get("prefItem");
            Object key=fixed.get("recipeId");
            Map<String,Object> mixed=(Map<String,Object>)fixture.access.byRecipe.get(key);
            Map<String,Object> optional=new LinkedHashMap<>(fixture.item("plate",1));
            optional.put("recipeId",key);optional.put("chance",5000L);
            fixture.leafB.put("prefItem",optional);
            amounts(fixture.leafB,6,12);
            Map<String,Object> base=(Map<String,Object>)fixture.children.get(fixture.leafA).get(0);
            amounts(base,chanceFirst?0:2,chanceFirst?0:2);
            Object otherBase=node(base.get("ingrItem"),null,chanceFirst?12:10,chanceFirst?12:10);
            fixture.children.put(fixture.leafB,Collections.singletonList(otherBase));
            fixture.parents.put(otherBase,fixture.leafB);
            fixture.children.put(fixture.root,chanceFirst?Arrays.asList(fixture.leafB,fixture.leafA)
                    :Arrays.asList(fixture.leafA,fixture.leafB));
            fixture.math.put("items",chanceFirst?Arrays.asList(fixture.root,fixture.leafB,otherBase,fixture.leafA,base)
                    :Arrays.asList(fixture.root,fixture.leafA,base,fixture.leafB,otherBase));
            fixture.math.put("recipeResults",Arrays.asList(fixture.output,fixed,optional));
            mixed.put("results",new Object[]{fixture.ingredient("dust",2),map("items",new Raw[]{fixture.raw("plate",1)},
                    "activeIndex",0,"amount",1,"chance",5000)});
            fixture.access.mixedSources=true;
            ExecutionPlan plan=fixture.adapter.captureLogisticsFields(fixture.screen,"shared-output").routes.plan;
            int fixedId=chanceFirst?3:1,optionalId=chanceFirst?1:3;
            check(plan.treeSteps.size()==2&&plan.treeSteps.get(0).node.id==fixedId
                    &&plan.treeSteps.get(0).runs==2&&plan.treeSteps.get(1).node.dependencies.equals(Collections.singletonList(fixedId))
                    &&plan.stockOnlyNodes.equals(Collections.singletonMap(optionalId,"plate")),
                    "同一配方在两种树顺序下均只安排固定产物，零保底分支保留现货需求");
            RecipeTreeSnapshot snapshot=fixture.adapter.captureTreeSnapshotFields(fixture.screen,"shared-output");
            check(snapshot.matches(plan),"概率分支按 NEI 加权份数核对原树与配置投影 "+chanceFirst);
        }
    }

    private static void amounts(Map<String,Object> node,long count,long runs){
        node.put("requestedAmount",count);node.put("producedAmount",count);node.put("multiplier",runs);
    }
    @SuppressWarnings("unchecked")
    private static void matchingDisplayedAlternativeNeedsNoGtMatcher()throws Exception {
        Fixture machine=new Fixture();
        String handler="gt.recipe.assembler";
        machine.recipe.put("handlerName",handler);
        machine.actual.put("handlerName",handler);
        Map<String,Object> part=(Map<String,Object>)((Object[])machine.actual.get("ingredients"))[0];
        part.put("items",new Raw[]{machine.raw("dust",2),machine.raw("native-base",2)});
        ExecutionPlan.Node captured=machine.adapter.captureConfigurationRoutesFields(machine.screen,"tooltip-multi-slot")
                .plan.treeSteps.get(0).node;
        check(captured.verifiedItemAlternatives.get("dust").equals(Arrays.asList("dust","native-base"))
                        &&machine.access.sourceCalls==0,
                "NEI 同槽多候选直接授权，不依赖 GT matcher");
        part.put("items",new Raw[]{machine.raw("dust",2)});
        machine.a.put("permutations",map("hidden-native",machine.raw("hidden-native",2),"dust",machine.raw("dust",2)));
        captured=machine.adapter.captureConfigurationRoutesFields(machine.screen,"tooltip-unfiltered").plan.treeSteps.get(0).node;
        check(captured.verifiedItemAlternatives.get("dust").equals(Arrays.asList("dust","hidden-native"))
                        &&machine.access.sourceCalls==0,
                "NEI BookmarkItem.permutations 保留过滤后仍存在于 tooltip 的原生候选");
        machine.recipe.put("ingredients",Arrays.asList(machine.raw("hidden-native",2),machine.raw("plate",3)));
        part.put("items",new Raw[]{machine.raw("hidden-native",2)});
        ExecutionPlan selected=machine.adapter.captureLogisticsFields(machine.screen,"selected-tooltip").routes.plan;
        check(selected.unavailableRecipes.isEmpty()&&selected.treeSteps.get(0).node.inputsPerRun.containsKey("dust"),
                "同槽 tooltip 有树选和配方键时允许物化行只显示代表物");
        machine.a.put("permutations",map("hidden-native",machine.raw("hidden-native",2)));
        check(machine.adapter.captureLogisticsFields(machine.screen,"missing-tooltip").routes.plan.unavailableRecipes.containsKey(0),
                "原生候选不包含树选时不能生产");
    }
    private static void catalystCapture()throws Exception {
        Fixture machine=new Fixture();
        String mold="23:gregtech:gt.metaitem.01:24500:null";
        String lens="23:gregtech:gt.metaitem.01:24501:null";
        machine.recipe.put("handlerName","gt.recipe.laserengraver");
        machine.actual.put("handlerName","gt.recipe.laserengraver");
        Map<String,Object> bookmark=machine.item(mold,0);
        bookmark.put("itemStack",machine.raw(mold,0));
        bookmark.put("permutations",map(lens,machine.raw(lens,0),mold,machine.raw(mold,0)));
        machine.recipe.put("ingredients",Arrays.asList(machine.raw(mold,0),machine.raw("dust",2),machine.raw("plate",3)));
        machine.math.put("recipeIngredients",Arrays.asList(bookmark,machine.a,machine.b));
        Map<String,Object> alternatives=machine.ingredient(mold,0);
        alternatives.put("items", new Raw[]{machine.raw(lens,0),machine.raw(mold,0)});
        machine.actual.put("ingredients",new Object[]{alternatives,machine.ingredient("dust",2),machine.ingredient("plate",3)});
        machine.access.provenCatalysts=Collections.singletonMap(mold,1L);
        NeiPlanAdapter.RouteSelections captured=machine.adapter.captureConfigurationRoutesFields(machine.screen,"catalyst");
        org.betterautosteve.plan.ExecutionPlan.Node node=captured.plan.treeSteps.get(0).node;
        check(node.catalysts.equals(machine.access.provenCatalysts)&&node.inputsPerRun.equals(map("dust",2L,"plate",3L)),
                "物化 NEI 轮播其它候选也保留已选的实体 NC，且不计为消耗");
        check(node.verifiedCatalystAlternatives.equals(Collections.singletonMap(mold,Arrays.asList(mold,lens))),
                "零消耗槽的 NEI 原生候选直接形成催化剂许可，不依赖额外 GT matcher");
        Fixture displayed=new Fixture();
        String declared="23:bartworks:gt.bwMetaGeneratedlens:4:null";
        String selectedLens="23:gregtech:gt.metaitem.01:24500:null";
        displayed.recipe.put("handlerName","gt.recipe.laserengraver");
        displayed.actual.put("handlerName","gt.recipe.laserengraver");
        Map<String,Object> displayedBookmark=displayed.item(selectedLens,0);
        displayedBookmark.put("itemStack",displayed.raw(selectedLens,0));
        displayedBookmark.put("permutations",map(selectedLens,displayed.raw(selectedLens,0)));
        displayed.recipe.put("ingredients",Arrays.asList(displayed.raw(declared,0),displayed.raw("dust",2),displayed.raw("plate",3)));
        displayed.math.put("recipeIngredients",Arrays.asList(displayedBookmark,displayed.a,displayed.b));
        displayed.actual.put("ingredients",new Object[]{displayed.ingredient(selectedLens,0),displayed.ingredient("dust",2),displayed.ingredient("plate",3)});
        displayed.access.provenCatalysts=Collections.singletonMap(selectedLens,1L);
        ExecutionPlan.Node displayedNode=displayed.adapter.captureConfigurationRoutesFields(displayed.screen,"catalyst-displayed-identity")
                .plan.treeSteps.get(0).node;
        check(displayedNode.catalysts.equals(Collections.singletonMap(selectedLens,1L))
                        &&displayedNode.verifiedCatalystAlternatives.isEmpty(),
                "零消耗槽按原生气泡的树选身份绑定，允许配方键代表身份不同");
        machine.access.provenCatalysts=null;
        check(machine.adapter.captureConfigurationRoutesFields(machine.screen,"no-extra-matcher").machines.size()==1,
                "无 GT matcher 时仍按 NEI 同槽 tooltip 候选核对催化剂");
        machine.access.provenCatalysts=Collections.singletonMap(mold,1L);
        alternatives.put("items",new Raw[]{machine.raw(lens,0)});
        rejectConfiguration(machine,"物化槽缺少已选 NC 准确身份时拒绝");
        alternatives.put("items",new Raw[]{machine.raw(mold,1)});
        rejectConfiguration(machine,"非零数量的显示槽不能伪装成 NC");
    }
    private static void rejectConfiguration(Fixture fixture,String message)throws Exception {
        try{fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"rejected");throw new AssertionError(message);}
        catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}
    }
    private static Object field(Object value,String name)throws Exception{return value.getClass().getField(name).get(value);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Fixture f)throws Exception{try{f.capture();throw new AssertionError("必须拒绝残缺/副产物/身份数量漂移");}catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}}
    static final class Fixture {
        final Fake access=new Fake();final NeiPlanAdapter adapter=new NeiPlanAdapter(access);
        final Map<String,Object> recipe=map("key","unknown-machine-route","handlerName","example.any.UnseenMachineHandler","ingredients",Arrays.asList(raw("dust",2),raw("plate",3)),"result",raw("gear",0));
        final Map<String,Object> a=item("dust",2),b=item("plate",3),output=item("gear",2);
        final Map<String,Object> root=node(output,output,3,2),leafA=node(a,null,4,4),leafB=node(b,null,6,6);
        final Map<Object,List<Object>> children=new IdentityHashMap<Object,List<Object>>();
        final Map<Object,Object> parents=new IdentityHashMap<Object,Object>();
        final Map<String,Object> ui=map("useInventorySnapshot",false),math,screen;
        final Map<String,Object> actual;
        Fixture(){children.put(root,new ArrayList<Object>(Arrays.asList(leafA,leafB)));parents.put(leafA,root);parents.put(leafB,root);
            math=map("items",Arrays.asList(root,leafA,leafB),"rootSlots",Collections.singletonList(root),"childrenOf",children,"parentOf",parents,
                    "initialItems",Collections.emptyList(),"recipeIngredients",Arrays.asList(a,b),"recipeResults",Collections.singletonList(output));
            screen=map("math",math,"uiState",ui);actual=map("handlerName",recipe.get("handlerName"),"recipeId",recipe,
                    "ingredients",new Object[]{ingredient("dust",2),ingredient("plate",3)},"results",new Object[]{ingredient("gear",2)});access.materialized=actual;access.byRecipe.put(recipe,actual);}
        Map<String,Object> ingredient(String identity,int count){return map("items",new Raw[]{raw(identity,count)},"activeIndex",0,"amount",count,"chance",10000);}
        Map<String,Object> item(String identity,long factor){return map("identity",identity,"recipeId",recipe,"factor",factor,"chance",10000L,"fluidCellAmount",1,"container",false,"fluid",false,"foreign",false,"itemStack",raw(identity,1));}
        Raw raw(String identity,int count){return new Raw(identity,count);}
        void addDependency(){
            Map<String,Object> upstream=map("key","upstream","handlerName","different.UnregisteredMachine","ingredients",Collections.singletonList(raw("base",1)),"result",raw("dust",0));
            Map<String,Object> base=map("identity","base","recipeId",upstream,"factor",1L,"chance",10000L,"fluidCellAmount",1,"container",false,"fluid",false,"foreign",false,"itemStack",raw("base",1));
            Map<String,Object> dust=map("identity","dust","recipeId",upstream,"factor",2L,"chance",10000L,"fluidCellAmount",1,"container",false,"fluid",false,"foreign",false,"itemStack",raw("dust",1));
            leafA.put("prefItem",dust);leafA.put("multiplier",2L);Map<String,Object> baseLeaf=node(base,null,2,2);
            children.put(leafA,new ArrayList<Object>(Collections.singletonList(baseLeaf)));parents.put(baseLeaf,leafA);
            math.put("items",Arrays.asList(root,leafA,leafB,baseLeaf));math.put("recipeIngredients",Arrays.asList(a,b,base));math.put("recipeResults",Arrays.asList(output,dust));
            access.byRecipe.put(upstream,map("handlerName",upstream.get("handlerName"),"recipeId",upstream,"ingredients",new Object[]{ingredient("base",1)},"results",new Object[]{ingredient("dust",2)}));
        }
        List<?> capture()throws Exception {
            try{Method method=NeiPlanAdapter.class.getDeclaredMethod("captureMachineSelectionsFields",Object.class,String.class);return (List<?>)method.invoke(adapter,screen,"generic-snapshot");}
            catch(NoSuchMethodException missing){throw new AssertionError("通用机器完整树入口缺失，不能仅捕获单输入FurnaceRecipeHandler",missing);}
            catch(InvocationTargetException wrapper){Throwable cause=wrapper.getCause();if(cause instanceof Exception){throw (Exception)cause;}if(cause instanceof Error){throw (Error)cause;}throw new AssertionError(cause);}
        }
    }
    private static final class Fake implements NeiPlanAdapter.Access {
        int fluids,rawCalls,sourceCalls;Runnable late,rawLate;Object materialized;
        Map<String,Long> provenCatalysts;
        Map<String,Long> nativeItemOutputs;
        Map<String,List<String>> provenCatalystAlternatives=Collections.emptyMap();
        Map<String,List<String>> provenItemAlternatives=Collections.emptyMap();
        String rejectedInput;
        NeiPlanAdapter.ChanceItemSource chanceSource;
        NeiPlanAdapter.ChanceItemSource selectedChanceSource;
        boolean mixedSources;
        long requestedChanceWeight;
        List<?> unfilteredInputs=Collections.emptyList();
        final Map<Object,Object> byRecipe=new IdentityHashMap<Object,Object>();
        @Override public List<?> rawGtInputSlots(Object recipe){return unfilteredInputs;}
        public Object materializedRecipe(Object recipe){return materialized==null?null:byRecipe.get(recipe);}
        public Object field(Object owner,String name){return ((Map<?,?>)owner).get(name);}
        public Object call(Object owner,String name,Object...args){Map<?,?> map=(Map<?,?>)owner;
            if(name.equals("toJsonObject")){return map.get("key");}if(name.equals("getHandlerName")){return map.get("handlerName");}
            if(name.equals("getRecipeId")){return map.get("recipeId");}
            if(name.equals("emptyFactor")){return ((Number)map.get("factor")).longValue()<=0;}if(name.equals("getAmount")){
                return ((Number)map.get("factor")).longValue()*((Number)map.get("chance")).longValue()/10000;
            }
            if(name.equals("getStackSize")){return args[0];}if(name.equals("isForeignBoxBoundary")){return ((Map<?,?>)args[0]).get("foreign");}throw new AssertionError(name);}
        public Map<String,Object> stack(Object bookmark){return map("identity",((Map<?,?>)bookmark).get("identity"));}
        public Map<String,Object> rawValue(Object raw){if(++rawCalls==6&&rawLate!=null){rawLate.run();}return map("identity",((Raw)raw).identity,"count",((Raw)raw).stackSize);}
        public boolean fluid(Object bookmark){if(++fluids==8&&late!=null){late.run();}return (Boolean)((Map<?,?>)bookmark).get("fluid");}
        public boolean rawHasContainer(Object bookmark){return (Boolean)((Map<?,?>)bookmark).get("container");}
        public Object itemStack(Object bookmark){return ((Map<?,?>)bookmark).get("itemStack");}
        @Override public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe,Map<String,Long> inputs,
                Map<String,Long> fluids,Map<String,Long> items,Map<String,Long> fluidOutputs,Map<String,Long> catalysts){
            sourceCalls++;
            if(!catalysts.equals(provenCatalysts)||inputs.containsKey(rejectedInput)){return null;}
            return new NeiPlanAdapter.SourceProof(){
                @Override public void verify(){ }
                @Override public Map<String,List<String>> verifiedCatalystAlternatives(){return provenCatalystAlternatives;}
                @Override public Map<String,List<String>> verifiedItemAlternatives(){return provenItemAlternatives;}
            };
        }
        @Override public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe,Map<String,Long> inputs,
                Map<String,Long> fluids,Map<String,Long> items,Map<String,Long> fluidOutputs,Map<String,Long> catalysts,
                Map<String,Long> outputCandidates){
            sourceCalls++;
            if(!catalysts.equals(provenCatalysts)||inputs.containsKey(rejectedInput)
                    ||nativeItemOutputs!=null&&!nativeItemOutputs.equals(items)
                    ||outputCandidates.size()>1&&outputCandidates.values().stream().distinct().count()!=1){return null;}
            List<String> proven=new ArrayList<>(outputCandidates.keySet());
            return new NeiPlanAdapter.SourceProof(){
                @Override public void verify(){ }
                @Override public List<String> verifiedOutputAlternatives(){return proven;}
                @Override public Map<String,List<String>> verifiedCatalystAlternatives(){return provenCatalystAlternatives;}
                @Override public Map<String,List<String>> verifiedItemAlternatives(){return provenItemAlternatives;}
            };
        }
        @Override public NeiPlanAdapter.ChanceItemSource chanceItemRecipeSource(Object recipe,Map<String,Long> inputs,
                Map<String,Long> fluids,String output,long weighted,Map<String,Long> catalysts){
            requestedChanceWeight=weighted;
            return chanceSource;
        }
        @Override public NeiPlanAdapter.ChanceItemSource selectedChanceRecipeSource(Object recipe,Map<String,Long> items,
                Map<String,Long> fluids,String output,long weighted,boolean fluidOutput,Object results){
            if(mixedSources){
                Map<String,Long> minimum=Collections.singletonMap("dust",2L);
                Map<String,Long> maximum=new LinkedHashMap<>(minimum);maximum.put("plate",1L);
                return new NeiPlanAdapter.ChanceItemSource(minimum.getOrDefault(output,0L),maximum.get(output),()->{},
                        minimum,Collections.emptyMap(),maximum);
            }
            return selectedChanceSource;
        }
        public NeiPlanAdapter.RawStack rawStack(Object stack)throws ReflectiveOperationException{return NeiPlanAdapter.rawStackFields(stack,Raw.class,Object.class,Object.class,Delegate.class,ItemDelegate.class);}
    }
    static final class Raw {
        private Object item=new Object();private Delegate delegate=new ItemDelegate(item);private int itemDamage;
        public int stackSize;public Object stackTagCompound;final String identity;
        Raw(String identity,int count){this.identity=identity;stackSize=count;}
    }
    private interface Delegate {}
    private static final class ItemDelegate implements Delegate {private Object referant;private String name="test";private final Class<?> type=Object.class;ItemDelegate(Object item){referant=item;}}
    private static Map<String,Object> node(Object input,Object preferred,long amount,long runs){return map("ingrItem",input,"prefItem",preferred,"requestedAmount",amount,"producedAmount",amount,"containerAmount",0L,"ingeritRequestedAmount",0L,"isFluidDisplay",false,"isContainerItem",false,"multiplier",runs);}
    private static Map<String,Object> map(Object...pairs){Map<String,Object> map=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2){map.put((String)pairs[i],pairs[i+1]);}return map;}
}
