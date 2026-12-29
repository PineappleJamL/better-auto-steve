package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 同一完整树内工作台先产材料、机器再加工；不另造或截断原路线。 */
public final class NeiMixedRouteSelectionsTest {
    private static int checks;
    private NeiMixedRouteSelectionsTest() { }
    @SuppressWarnings("unchecked")
    public static void main(String[] args)throws Exception {
        Fixture f=new Fixture();NeiPlanAdapter.RouteSelections result=f.capture();
        check(result.plan.steps.size()==2&&result.plan.steps.get(0).node.id==1&&result.plan.steps.get(1).node.id==0,"完整原树拓扑保工作台先于机器");
        check(result.workbenches.size()==1&&result.machines.size()==1,"逐节点按实际原处理器分两类，不丢或重复节点");
        WorkbenchSelection workbench=result.workbenches.get(0);GenericMachineSelection machine=result.machines.get(0);
        check(workbench.nodeId==1&&machine.nodeId==0&&machine.plan==result.plan,"机器选择与统一结果共用同一ExecutionPlan");
        check(workbench.target==4&&workbench.outputPerRun==2&&workbench.inputsPerRun.equals(Collections.singletonMap("base",9L)),"工作台保持树请求4/产率2/原料9");
        check(workbench.grid.equals(Collections.nCopies(9,"base")),"九格由原RecipeId与真实物化候选证明");
        f.base.put("permutations",map("base",f.raw("base",1),"foreign",f.raw("foreign",1)));
        check(f.capture().workbenches.get(0).candidates.get(0).equals(Collections.singleton("base")),
                "满九格只授权当前物化格中的真实候选");
        check(machine.target==3&&machine.outputPerRun==2&&machine.dependencies.equals(Collections.singletonList(1)),"机器目标产率及对工作台依赖保留");
        check(f.access.materializations==2,"每次捕获只认证一次机器正规物化");
        check("mixed-snapshot".equals(result.plan.snapshotId)&&result.plan.roots.equals(Collections.singletonList(0)),"唯一快照和根保持");
        try{result.workbenches.clear();throw new AssertionError("workbenches mutable");}catch(UnsupportedOperationException expected){checks++;}
        try{result.machines.clear();throw new AssertionError("machines mutable");}catch(UnsupportedOperationException expected){checks++;}
        for(int kind=0;kind<8;kind++){
            Fixture bad=new Fixture();
            switch(kind){
                case 0:bad.workRecipe.put("handlerName","unknown.Handler");bad.access.workRecipe=bad.workRecipe;break;
                case 1:bad.workRecipe.put("ingredients",Collections.nCopies(8,bad.raw("base",1)));break;
                case 2:((Map<Object,Object>)bad.base.get("permutations")).clear();break;
                case 3:((Map<Object,Object>)bad.base.get("permutations")).put("extra",bad.raw("unselected",1));bad.base.put("itemStack",bad.raw("other",1));break;
                case 4:bad.actual.put("results",new Object[]{bad.part("gear",2),bad.part("bonus",1)});break;
                case 5:bad.baseLeaf.put("isContainerItem",true);break;
                case 6:bad.baseLeaf.put("isFluidDisplay",true);break;
                case 7:bad.access.late=()->((Map<Object,Object>)bad.base.get("permutations")).put("late",bad.raw("intruder",1));break;
                default:throw new AssertionError();
            }
            reject(bad);
        }
        try{f.adapter.captureRouteSelections(f.screen,"not-native");throw new AssertionError("未检查真实屏幕");}catch(ReflectiveOperationException expected){checks++;}
        reopenWithStorage();
        sparseWorkbench();
        shapelessWorkbench();
        reusableTool();
        ordinaryContainerReturn();
        filledWorkbenchContainerUsesPieces();
        filteredRepresentativeWorkbench();
        upstreamWorkbenchAlternative("codechicken.nei.recipe.ShapedRecipeHandler",false);
        upstreamWorkbenchAlternative("codechicken.nei.recipe.ShapelessRecipeHandler",false);
        upstreamWorkbenchAlternative("codechicken.nei.recipe.ShapedRecipeHandler",true);
        System.out.println("NeiMixedRouteSelectionsTest: "+checks+" checks passed");
    }
    @SuppressWarnings("unchecked")
    private static void upstreamWorkbenchAlternative(String producerHandler,boolean shapelessConsumer) throws Exception {
        Fixture fixture=new Fixture();
        fixture.sparse();
        if(shapelessConsumer){
            fixture.workRecipe.put("handlerName","codechicken.nei.recipe.ShapelessRecipeHandler");
            fixture.workActual.put("handlerName",fixture.workRecipe.get("handlerName"));
        }
        String supplied="alternate-base";
        fixture.base.put("permutations",map("base",fixture.raw("base",1),supplied,fixture.raw(supplied,1)));
        Object[] parentParts=(Object[])fixture.workActual.get("ingredients");
        for(Object part:parentParts){
            ((Map<String,Object>)part).put("items",new Raw[]{fixture.raw("base",1),fixture.raw(supplied,1)});
        }
        Map<String,Object> recipe=map("key","{\"handlerName\":\""+producerHandler+"\",\"result\":\"alternate-base\"}","handlerName",producerHandler,
                "ingredients",Collections.singletonList(fixture.raw("log",1)),"result",fixture.raw(supplied,0));
        Map<String,Object> output=fixture.item(supplied,2L,recipe),log=fixture.item("log",1L,recipe);
        log.put("permutations",map("log",fixture.raw("log",1)));
        Map<String,Object> logLeaf=node(log,null,2L,2L);
        fixture.baseLeaf.put("prefItem",output);
        fixture.baseLeaf.put("multiplier",2L);
        fixture.parents.put(logLeaf,fixture.baseLeaf);
        fixture.children.put(fixture.baseLeaf,Collections.singletonList(logLeaf));
        fixture.math.put("items",Arrays.asList(fixture.root,fixture.upstream,fixture.plateLeaf,fixture.baseLeaf,logLeaf));
        fixture.math.put("recipeIngredients",Arrays.asList(fixture.dust,fixture.plate,fixture.base,log));
        fixture.math.put("recipeResults",Arrays.asList(fixture.gear,fixture.workOutput,output));
        Map<String,Object> producerPart=fixture.part("log",1);
        producerPart.put("relx",25);producerPart.put("rely",6);
        fixture.access.substituteRecipe=recipe;
        fixture.access.substituteActual=map("handlerName",recipe.get("handlerName"),"recipeId",recipe,
                "ingredients",new Object[]{producerPart},"results",new Object[]{fixture.part(supplied,2)});

        NeiPlanAdapter.RouteSelections routes=fixture.capture();
        WorkbenchSelection producer=routes.workbenches.get(0),consumer=routes.workbenches.get(1);
        check(supplied.equals(producer.output)&&producer.target==4&&producer.outputPerRun==2,
                "保留NEI所选上游实际产物、4件需求及2件产率");
        check(consumer.inputsPerRun.equals(Collections.singletonMap(supplied,2L))
                        &&Collections.frequency(consumer.grid,supplied)==2
                        &&consumer.target==4&&consumer.outputPerRun==2,
                "下游物品向量与九格采用同一已证明变体，目标和产率照原树");
        check(routes.plan.steps.get(1).node.dependencies.equals(Collections.singletonList(producer.nodeId)),
                "原树父子配方依赖保留");

        reopenPartialTree(fixture,routes,producer,consumer);
        repeatUpstreamProducer(fixture,recipe,output,log);
        ((Map<String,Object>)parentParts[1]).put("items",new Raw[]{fixture.raw("base",1)});
        reject(fixture);
        ((Map<String,Object>)parentParts[1]).put("items",new Raw[]{fixture.raw("base",1),fixture.raw(supplied,1)});
        fixture.base.put("permutations",map("base",fixture.raw("base",1),supplied,fixture.raw(supplied,2)));
        try{fixture.capture();throw new AssertionError("不同单件量的替代必须拒绝");}
        catch(ReflectiveOperationException expected){
            String report=new TreeCaptureDiagnostics().report("test",true,7,"snapshot",expected,0L);
            check(report!=null&&report.contains("stage=substitution node=3 parent=1")
                            &&report.contains("requested=4 produced=4"),
                    "拒绝日志定位原消费边并给出树需求和已选产量");
        }
    }

    @SuppressWarnings("unchecked")
    private static void repeatUpstreamProducer(Fixture fixture,Map<String,Object> recipe,
            Map<String,Object> producerOutput,Map<String,Object> producerInput)throws Exception {
        String supplied=(String)producerOutput.get("identity");
        Map<String,Object> consumerRecipe=map("key","repeat-consumer","handlerName","codechicken.nei.recipe.ShapedRecipeHandler",
                "ingredients",Collections.singletonList(fixture.raw(supplied,1)),"result",fixture.raw("secondary",0));
        Map<String,Object> input=fixture.item(supplied,1L,consumerRecipe),result=fixture.item("secondary",1L,consumerRecipe);
        input.put("permutations",map(supplied,fixture.raw(supplied,1)));
        Map<String,Object> consumer=node(result,result,2L,2L);
        Map<String,Object> producer=node(input,producerOutput,2L,1L),leaf=node(producerInput,null,1L,1L);
        fixture.children.put(consumer,Collections.singletonList(producer));
        fixture.children.put(producer,Collections.singletonList(leaf));
        fixture.parents.put(producer,consumer);
        fixture.parents.put(leaf,producer);
        List<Object> items=new ArrayList<>((List<Object>)fixture.math.get("items"));
        items.addAll(Arrays.asList(consumer,producer,leaf));
        fixture.math.put("items",items);
        fixture.math.put("rootSlots",Arrays.asList(fixture.root,consumer));
        fixture.math.put("recipeIngredients",Arrays.asList(fixture.dust,fixture.plate,fixture.base,producerInput,input));
        fixture.math.put("recipeResults",Arrays.asList(fixture.gear,fixture.workOutput,producerOutput,result));
        Map<String,Object> part=fixture.part(supplied,1);
        part.put("relx",25);part.put("rely",6);
        fixture.access.secondConsumerRecipe=consumerRecipe;
        fixture.access.secondConsumerActual=map("handlerName",consumerRecipe.get("handlerName"),"recipeId",consumerRecipe,
                "ingredients",new Object[]{part},"results",new Object[]{fixture.part("secondary",1)});

        NeiPlanAdapter.RouteSelections route=fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"mixed-snapshot");
        List<Long> producerTargets=new ArrayList<>();
        for(WorkbenchSelection workbench:route.workbenches){if(supplied.equals(workbench.output)){producerTargets.add(workbench.target);}}
        check(producerTargets.equals(Arrays.asList(4L,2L)),
                "两条分支各保留自己的完整批次数，重复生产配方无需合并数量");

        producer.put("requestedAmount",1L);producer.put("producedAmount",1L);
        consumer.put("requestedAmount",1L);consumer.put("producedAmount",1L);consumer.put("multiplier",1L);
        check(fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"surplus").workbenches.stream()
                .anyMatch(choice->choice.output.equals(supplied)&&choice.target==1),"同一配方在第二分支保留一件目标和两件产率");
        reject(fixture);

        // 产率改为三件，第一分支需四件、共做两次。第二分支的一件由余量支付，其原料叶为零。
        producerOutput.put("factor",3L);
        Map<String,Object> actual=(Map<String,Object>)fixture.access.substituteActual;
        actual.put("results",new Object[]{fixture.part(supplied,3)});
        leaf.put("requestedAmount",0L);leaf.put("producedAmount",0L);leaf.put("multiplier",0L);
        check(fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"covered").workbenches.stream()
                .anyMatch(choice->choice.output.equals(supplied)&&choice.target==1&&choice.outputPerRun==3),
                "余量覆盖整次重复需求时仍认证同配方的零需求投入");
        leaf.put("ingrItem",fixture.item((String)producerInput.get("identity"),1L,recipe));
        try{fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"foreign");throw new AssertionError("无关零量叶必须拒绝");}
        catch(ReflectiveOperationException expected){checks++;}
        leaf.put("ingrItem",producerInput);
        leaf.put("requestedAmount",1L);leaf.put("producedAmount",1L);leaf.put("multiplier",1L);
        // 第二分支改需四件，优先用前序两件余产，只需再做一次。
        producer.put("requestedAmount",4L);producer.put("producedAmount",4L);producer.put("multiplier",2L);
        consumer.put("requestedAmount",4L);consumer.put("producedAmount",4L);consumer.put("multiplier",4L);
        check(fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"partial").workbenches.stream()
                .filter(choice->choice.output.equals(supplied)&&choice.target==4&&choice.outputPerRun==3).count()==2,
                "部分余产抵扣只影响该分支的底料需求，两个原树节点各保留目标四件");
        producer.put("multiplier",1L);
        producerOutput.put("factor",2L);actual.put("results",new Object[]{fixture.part(supplied,2)});
        producer.put("requestedAmount",2L);producer.put("producedAmount",2L);
        consumer.put("requestedAmount",2L);consumer.put("producedAmount",2L);consumer.put("multiplier",2L);

        String oldKey=(String)recipe.get("key");
        String registry="gregtech:gt.metatool.01", tool=registry.length()+":"+registry+":22:compound{wear=i0;}";
        recipe.put("key","{\"handlerName\":\""+recipe.get("handlerName")+"\",\"result\":\"repeated-tool\"}");
        List<?> oldIngredients=(List<?>)recipe.get("ingredients");
        recipe.put("ingredients",Arrays.asList(fixture.raw("log",1),fixture.raw(tool,1)));
        Object[] oldParts=(Object[])actual.get("ingredients");
        Map<String,Object> toolPart=fixture.part(tool,1);
        toolPart.put("relx",25);toolPart.put("rely",24);
        actual.put("ingredients",new Object[]{oldParts[0],toolPart});
        Map<String,Object> toolBook=fixture.item(tool,1,recipe);
        toolBook.put("container",true);
        toolBook.put("permutations",map(tool,fixture.raw(tool,1)));
        Object firstProducer=fixture.baseLeaf,firstLeaf=fixture.children.get(firstProducer).get(0);
        Map<String,Object> firstTool=node(toolBook,null,2,2),secondTool=node(toolBook,null,1,1);
        firstTool.put("producedAmount",1L);firstTool.put("isContainerItem",true);
        secondTool.put("producedAmount",0L);secondTool.put("containerAmount",1L);secondTool.put("isContainerItem",true);
        fixture.children.put(firstProducer,Arrays.asList(firstLeaf,firstTool));
        fixture.children.put(producer,Arrays.asList(leaf,secondTool));
        fixture.parents.put(firstTool,firstProducer);fixture.parents.put(secondTool,producer);
        items.add(items.indexOf(firstLeaf)+1,firstTool);
        items.add(secondTool);
        List<?> oldBooks=(List<?>)fixture.math.get("recipeIngredients");
        List<Object> books=new ArrayList<>(oldBooks);books.add(toolBook);
        fixture.math.put("recipeIngredients",books);
        NeiPlanAdapter.RouteSelections tools=fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"repeat-tool");
        check(tools.workbenches.stream().filter(choice->choice.reusableInputs.contains(tool)).count()==2
                &&tools.plan.requiresSerialRoute()&&ExecutionPlan.fromData(tools.plan.toData()).requiresSerialRoute(),
                "两处相同配方保留独立原生格和工具资格，只按串行库存执行");
        reject(fixture);
        producerOutput.put("factor",3L);actual.put("results",new Object[]{fixture.part(supplied,3)});
        producer.put("requestedAmount",1L);producer.put("producedAmount",1L);
        consumer.put("requestedAmount",1L);consumer.put("producedAmount",1L);consumer.put("multiplier",1L);
        for(Map<String,Object> covered:Arrays.asList(leaf,secondTool)){
            covered.put("requestedAmount",0L);covered.put("producedAmount",0L);
            covered.put("multiplier",0L);covered.put("containerAmount",0L);
        }
        check(fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"repeat-tool-covered").workbenches.stream()
                .anyMatch(choice->choice.target==1&&choice.reusableInputs.contains(tool)),
                "余产足够时验证零需求工具叶，保留手改次数可用的完整原配方");
        secondTool.put("containerAmount",1L);
        try{
            fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"bad-tool-counter");
            throw new AssertionError("余产覆盖分支的零需求工具叶不能夹带返还数量");
        }catch(ReflectiveOperationException expected){checks++;}

        recipe.put("key",oldKey);recipe.put("ingredients",oldIngredients);
        actual.put("ingredients",oldParts);actual.put("results",new Object[]{fixture.part(supplied,2)});
        producerOutput.put("factor",2L);
        producer.put("requestedAmount",2L);producer.put("producedAmount",2L);
        consumer.put("requestedAmount",2L);consumer.put("producedAmount",2L);consumer.put("multiplier",2L);
        leaf.put("requestedAmount",1L);leaf.put("producedAmount",1L);leaf.put("multiplier",1L);
        fixture.children.put(firstProducer,Collections.singletonList(firstLeaf));
        fixture.children.put(producer,Collections.singletonList(leaf));
        fixture.parents.remove(firstTool);fixture.parents.remove(secondTool);
        items.remove(firstTool);items.remove(secondTool);
        fixture.math.put("recipeIngredients",oldBooks);
    }
    @SuppressWarnings("unchecked")
    private static void shapelessWorkbench()throws Exception {
        Fixture fixture=new Fixture();
        fixture.sparse();
        fixture.workRecipe.put("handlerName","codechicken.nei.recipe.ShapelessRecipeHandler");
        fixture.workActual.put("handlerName",fixture.workRecipe.get("handlerName"));
        fixture.base.put("permutations",map("base",fixture.raw("base",1),"alternate",fixture.raw("alternate",1)));
        ((Map<String,Object>)((Object[])fixture.workActual.get("ingredients"))[0])
                .put("items",new Raw[]{fixture.raw("base",1),fixture.raw("alternate",1)});
        WorkbenchSelection selected=fixture.capture().workbenches.get(0);
        check(Collections.frequency(selected.grid,"base")==2&&Collections.frequency(selected.grid,null)==7,
                "无序合成按实际每份材料摆放，不依赖图中的有序格");
        check(selected.candidates.get(0).contains("alternate")&&!selected.candidates.get(3).contains("alternate"),
                "无序合成保留旧格次序，仅在该物化格接受的候选中替代");
        fixture.base.put("factor",1L);
        fixture.baseLeaf.put("requestedAmount",2L);fixture.baseLeaf.put("producedAmount",2L);
        Map<String,Object> other=fixture.item("second",1L,fixture.workRecipe),leaf=node(other,null,2L,2L);
        other.put("permutations",map("second",fixture.raw("second",1),"c",fixture.raw("c",1)));
        fixture.workRecipe.put("ingredients",Arrays.asList(fixture.raw("base",1),fixture.raw("second",1)));
        Map<String,Object> first=(Map<String,Object>)((Object[])fixture.workActual.get("ingredients"))[0];
        Map<String,Object> second=(Map<String,Object>)((Object[])fixture.workActual.get("ingredients"))[1];
        first.put("items",new Raw[]{fixture.raw("second",1),fixture.raw("c",1)});
        second.put("items",new Raw[]{fixture.raw("base",1),fixture.raw("alternate",1)});
        fixture.children.put(fixture.upstream,Arrays.asList(fixture.baseLeaf,leaf));fixture.parents.put(leaf,fixture.upstream);
        fixture.math.put("items",Arrays.asList(fixture.root,fixture.upstream,fixture.plateLeaf,fixture.baseLeaf,leaf));
        fixture.math.put("recipeIngredients",Arrays.asList(fixture.dust,fixture.plate,fixture.base,other));
        selected=fixture.capture().workbenches.get(0);
        check("base".equals(selected.grid.get(0))&&selected.candidates.get(0).contains("alternate")
                &&"second".equals(selected.grid.get(3))&&selected.candidates.get(3).contains("c"),
                "无序配方键经NEI排序后，按实际用料匹配相反的原生顺序，并保留旧存档布格");
        fixture.access.workActual=null;
        selected=fixture.capture().workbenches.get(0);
        check(selected.grid.get(3).equals("second")&&selected.candidates.get(3).equals(Collections.singleton("second")),
                "原生未提供物化时，旧无序书签仍可用精确物品绑定");
    }
    private static void filteredRepresentativeWorkbench()throws Exception {
        Fixture fixture=new Fixture();
        fixture.sparse();
        fixture.workRecipe.put("ingredients",Arrays.asList(fixture.raw("hidden",1),fixture.raw("hidden",1)));
        fixture.base.put("permutations",map("base",fixture.raw("base",1),"irrelevant",fixture.raw("irrelevant",1)));
        WorkbenchSelection result=fixture.capture().workbenches.get(0);
        check(result.grid.equals(Arrays.asList("base",null,null,null,null,null,null,"base",null)),
                "材料书签过滤掉原始代表时，已选材料仍可按同一原生有序配方的两格恢复");
        check(result.candidates.get(0).equals(Collections.singleton("base")),"仅保留该格正规原生候选与书签候选的交集");

        Fixture full=new Fixture();
        full.workRecipe.put("ingredients",new ArrayList<Object>(Collections.nCopies(9,full.raw("hidden",1))));
        Object[] positions=(Object[])full.workActual.get("ingredients");
        check(full.capture().workbenches.get(0).grid.equals(Collections.nCopies(9,"base")),
                "满九格在书签候选缺少原始代表时也读取同一配方的物化位置");
        @SuppressWarnings("unchecked") Map<String,Object> unmatched=(Map<String,Object>)positions[1];
        unmatched.put("items",new Raw[]{full.raw("unselected",1)});
        try{full.capture();throw new AssertionError("未获原生该格授权的选定物品必须拒绝");}
        catch(ReflectiveOperationException expected){
            String report=new TreeCaptureDiagnostics().report("config",true,10,"test",expected,1L);
            check(expected.getMessage().contains("原始格没有已证明的实际选定候选")
                    &&report!=null&&report.contains("row=2 column=1"),
                    "失败保留原提示并记录原生行列");
        }
    }
    @SuppressWarnings("unchecked")
    private static void reusableTool()throws Exception {
        Fixture fixture=new Fixture();
        String registry="gregtech:gt.metatool.01";
        String tool=registry.length()+":"+registry+":22:compound{wear=i0;}";
        String worn=registry.length()+":"+registry+":22:compound{wear=i100;}";
        List<Object> declared=(List<Object>)fixture.workRecipe.get("ingredients");
        declared.set(4,fixture.raw(tool,1));
        Map<String,Object> toolPart=(Map<String,Object>)((Object[])fixture.workActual.get("ingredients"))[4];
        toolPart.put("items",new Raw[]{fixture.raw(tool,1)});
        fixture.base.put("factor",8L);
        fixture.baseLeaf.put("requestedAmount",16L);
        fixture.baseLeaf.put("producedAmount",16L);
        Map<String,Object> book=fixture.item(tool,1L,fixture.workRecipe);
        book.put("container",true);
        book.put("permutations",map("new",fixture.raw(tool,1)));
        Map<String,Object> leaf=node(book,null,1L,1L);
        leaf.put("containerAmount",1L);
        leaf.put("isContainerItem",true);
        List<Object> items=new ArrayList<Object>((List<Object>)fixture.math.get("items"));
        items.add(leaf);
        fixture.math.put("items",items);
        List<Object> ingredients=new ArrayList<Object>((List<Object>)fixture.math.get("recipeIngredients"));
        ingredients.add(book);
        fixture.math.put("recipeIngredients",ingredients);
        fixture.children.put(fixture.upstream,Arrays.asList(fixture.baseLeaf,leaf));
        fixture.parents.put(leaf,fixture.upstream);
        WorkbenchSelection selected=fixture.capture().workbenches.get(0);
        check(selected.grid.get(4).equals(tool)&&selected.reusableInputs.contains(tool)
                &&WorkbenchTransaction.matchesIngredient(selected.candidates.get(4),worn),
                "原生树工具数量按耐久折算，磨损后的同类工具仍匹配原配方格");
    }
    @SuppressWarnings("unchecked")
    private static void ordinaryContainerReturn()throws Exception {
        Fixture fixture=new Fixture();fixture.sparse();
        fixture.workRecipe.put("key","{\"handlerName\":\"codechicken.nei.recipe.ShapedRecipeHandler\"}");
        fixture.base.put("container",true);fixture.base.put("fixedReturn","plate");
        fixture.base.put("permutations",map("base",fixture.raw("base",1),"alternate",fixture.raw("alternate",1)));
        for(Object raw:(Object[])fixture.workActual.get("ingredients")){
            ((Map<String,Object>)raw).put("items",new Raw[]{fixture.raw("base",1),fixture.raw("alternate",1)});
        }
        NeiPlanAdapter.RouteSelections captured=fixture.capture();
        WorkbenchSelection producer=captured.workbenches.get(0);
        check(producer.inputsPerRun.equals(Collections.singletonMap("base",2L))
                &&producer.returnsPerRun.equals(Collections.singletonMap("plate",2L))&&producer.reusableInputs.isEmpty(),
                "普通满容器仍按每格消耗，两个空容器作为单次返还冻结");
        check(producer.candidates.get(0).equals(Collections.singleton("base"))&&captured.plan.requiresSerialRoute(),
                "返还来源只允许已核实投入，非串行执行保留返还限制");
        fixture.base.remove("fixedReturn");reject(fixture);
        fixture.base.put("fixedReturn","base");reject(fixture);
        fixture.base.put("fixedReturn","plate");

        // 另一工作台配方需要两份主产物和两只空容器，NEI 的叶子两只全由已选上游返还覆盖。
        String shaped="codechicken.nei.recipe.ShapedRecipeHandler";
        fixture.machineRecipe.put("handlerName",shaped);fixture.actual.put("handlerName",shaped);
        fixture.machineRecipe.put("ingredients",Arrays.asList(fixture.raw("dust",1),fixture.raw("dust",1),
                fixture.raw("plate",1),fixture.raw("plate",1)));
        fixture.dust.put("permutations",map("dust",fixture.raw("dust",1)));
        fixture.plate.put("permutations",map("plate",fixture.raw("plate",1)));fixture.plate.put("factor",2L);
        fixture.root.put("requestedAmount",2L);fixture.root.put("producedAmount",2L);fixture.root.put("multiplier",1L);
        fixture.upstream.put("requestedAmount",2L);fixture.upstream.put("producedAmount",2L);fixture.upstream.put("multiplier",1L);
        fixture.baseLeaf.put("requestedAmount",2L);fixture.baseLeaf.put("producedAmount",2L);fixture.baseLeaf.put("multiplier",2L);
        fixture.plateLeaf.put("requestedAmount",2L);fixture.plateLeaf.put("producedAmount",0L);fixture.plateLeaf.put("containerAmount",2L);
        fixture.plateLeaf.put("multiplier",0L);
        Object[] positioned=new Object[4];
        for(int index=0;index<positioned.length;index++){
            Map<String,Object> part=fixture.part(index<2?"dust":"plate",1);
            part.put("relx",25+18*(index/3));part.put("rely",6+18*(index%3));positioned[index]=part;
        }
        fixture.actual.put("ingredients",positioned);
        NeiPlanAdapter.RouteSelections linked=fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"ordinary-credit");
        check(linked.workbenches.size()==2&&linked.workbenches.get(1).inputsPerRun.get("plate")==2,
                "NEI 空容器抵扣保留消费配方的完整格需求");
        fixture.base.put("fixedReturn","wrong-container");
        try{fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"foreign-credit");
            throw new AssertionError("无确定来源的普通返还抵扣须拒绝");
        }catch(ReflectiveOperationException expected){check(expected.getMessage().contains("抵扣缺少同树确定返还"),"抵扣核对使用完整返还身份");}
    }

    private static void filledWorkbenchContainerUsesPieces()throws Exception {
        Fixture fixture=new Fixture();fixture.sparse();
        fixture.base.put("container",true);fixture.base.put("fixedReturn","empty");
        fixture.base.put("fluidCellAmount",1000);fixture.access.filledAmount=1000;
        fixture.baseLeaf.put("requestedAmount",4000L);fixture.baseLeaf.put("producedAmount",4000L);
        WorkbenchSelection selection=fixture.capture().workbenches.get(0);
        check(selection.inputsPerRun.get("base")==2&&selection.returnsPerRun.get("empty")==2,
                "物理水桶书签按 mB 记录仍只按真实工作台格计件");
        fixture.base.put("multiplier",0L);
        check(fixture.adapter.captureConfigurationRoutesFields(fixture.screen,"zero-buckets")
                .workbenches.get(0).inputsPerRun.get("base")==2,"书签零倍时仍按两只实体桶计件");
        fixture.base.remove("multiplier");
        fixture.baseLeaf.put("requestedAmount",3999L);fixture.baseLeaf.put("producedAmount",3999L);reject(fixture);
        fixture.baseLeaf.put("requestedAmount",4000L);fixture.baseLeaf.put("producedAmount",4000L);
        fixture.access.filledAmount=750;reject(fixture);
        fixture.access.filledAmount=1000;
        fixture.baseLeaf.put("isFluidDisplay",true);reject(fixture);
    }

    @SuppressWarnings("unchecked")
    private static void sparseWorkbench()throws Exception {
        Fixture sparse=new Fixture();sparse.sparse();NeiPlanAdapter.RouteSelections selected=sparse.capture();
        check(selected.workbenches.get(0).grid.equals(Arrays.asList("base",null,null,null,null,null,null,"base",null)),
                "压缩的两项声明由正规物化位置恢复两个非相邻真实格，其余格明确为空");
        check(selected.workbenches.get(0).inputsPerRun.equals(Collections.singletonMap("base",2L))
                &&selected.workbenches.get(0).target==4&&selected.workbenches.get(0).outputPerRun==2,
                "稀疏摆格不改变原树实际材料、目标和产率");
        for(int kind=0;kind<11;kind++){
            Fixture bad=new Fixture();bad.sparse();Object[] parts=(Object[])bad.workActual.get("ingredients");
            Map<String,Object> first=(Map<String,Object>)parts[0],second=(Map<String,Object>)parts[1];
            switch(kind){
                case 0:second.put("relx",25);second.put("rely",6);break;
                case 1:first.put("relx",26);break;
                case 2:first.put("relx",79);break;
                case 3:first.put("rely",-12);break;
                case 4:first.put("amount",2);break;
                case 5:first.put("chance",9999);break;
                case 6:first.put("items",new Raw[]{bad.raw("unselected",1)});break;
                case 7:bad.workActual.put("ingredients",new Object[]{parts[0]});break;
                case 8:bad.workActual.put("results",new Object[]{bad.part("dust",3)});break;
                case 9:bad.access.workActual=null;break;
                case 10:bad.base.put("identity","chosen");bad.base.put("itemStack",bad.raw("chosen",1));bad.base.put("permutations",map("base",bad.raw("base",1),"chosen",bad.raw("chosen",1)));break;
                default:throw new AssertionError();
            }
            reject(bad);
        }
        Fixture late=new Fixture();late.sparse();Map<String,Object> first=(Map<String,Object>)((Object[])late.workActual.get("ingredients"))[0];
        late.access.rawLateTarget=((Raw[])((Map<?,?>)((Object[])late.workActual.get("results"))[0]).get("items"))[0];
        late.access.rawLate=()->first.put("relx",43);reject(late);
    }
    private static void reopenPartialTree(Fixture f,NeiPlanAdapter.RouteSelections routes,
            WorkbenchSelection producer,WorkbenchSelection consumer)throws Exception {
        String player="00000000-0000-0000-0000-000000000001";
        Endpoint table=Endpoint.block("world",0,10,64,19,"minecraft-workbench",1,0,-1);
        StationBindings saved=StationBindings.empty(routes.plan,"world","episode",player,0).putWorkbench(producer,table);
        RecipeTreeSnapshot snapshot=f.adapter.captureTreeSnapshotFields(f.screen,"partial-tree");
        check(!snapshot.matchesConfigurationTree(saved.plan,saved.configurationWorkbenchChoices())
                &&snapshot.matchesConfigurationTree(saved.plan,routes.workbenches),"仅当前消费格可证明替代，上游绑定不能代证");
        NeiPlanAdapter.RouteSelections reopened=ConfigurationClient.configurationRoutes(snapshot,saved,
                ()->f.adapter.captureLogisticsFields(f.screen,snapshot.snapshotId).routes);
        check(!snapshot.matches(saved.plan)&&TaskControlClient.strictCaptureEligible(saved,false),
                "旧严格计划缺少替代证明时须允许重新严格捕获");
        RecipeTreeSnapshot preview=snapshot.withVerifiedWorkbenches(reopened.workbenches);
        check(preview.matches(reopened.plan)&&!snapshot.matches(reopened.plan),
                "预览只使用本次九格，不向原快照写入许可");
        StationBindings projected=StationBindings.empty(snapshot.configurationProjection(),"world","episode",player,0);
        check(projected.forCurrentTarget(reopened.plan,preview).plan==reopened.plan
                &&saved.forCurrentTarget(reopened.plan,preview).workbenches.get(producer.nodeId)==table,
                "只读投影与原严格绑定均能按当前九格恢复");
        check(SerialRouteGraph.craftSteps(reopened.plan,reopened.workbenches).size()==2&&reopened.machines.size()==1,
                "只绑定上游时仍可找到下游工作台及机器");
        WorkbenchSelection refreshed=reopened.workbenches.get(1);
        check(refreshed.nodeId==consumer.nodeId&&refreshed.grid.equals(consumer.grid)
                &&refreshed.candidates.equals(consumer.candidates)&&refreshed.target==consumer.target,
                "重开保留同槽候选、替代投入与原目标");
        StationBindings both=saved.putWorkbench(refreshed,table);
        check(both.workbenches.size()==2&&both.workbenches.get(producer.nodeId)==table&&saved.workbenches.size()==1,
                "保存第二个工作台不替换原绑定");
        SupplyLink link=new SupplyLink(false,"log","log","nei-group:00000000-0000-0000-0000-000000000067","log-source");
        SerialRoute route=new SerialRoute("world",player,0,Collections.emptyList()).withSupplyLinks(Collections.singletonList(link));
        RecipeSupplyLinks links=new RecipeSupplyLinks(reopened.plan,route,reopened.workbenches);
        check(links.linked(links.leaf(SerialRouteGraph.craftStep(reopened.plan,producer.nodeId).node,"log",false)),
                "工作台重开后原料链接仍匹配当前配方");
    }
    private static void reopenWithStorage()throws Exception {
        String player="00000000-0000-0000-0000-000000000001";
        for(String handler:Arrays.asList("ShapedRecipeHandler","ShapelessRecipeHandler")){
            Fixture f=new Fixture();
            String name="codechicken.nei.recipe."+handler;
            f.workRecipe.put("key","{\"handlerName\":\""+name+"\"}");
            f.workRecipe.put("handlerName",name);f.workActual.put("handlerName",name);
            NeiPlanAdapter.RouteSelections current=f.capture();
            RecipeTreeSnapshot snapshot=f.adapter.captureTreeSnapshotFields(f.screen,"open-again");
            StationBindings saved=StationBindings.empty(current.plan,"world","episode",player,0)
                    .putStorageContainer(Endpoint.inventory("world",0,2,64,3,9,0,1),9);
            check(snapshot.matchesConfigurationTree(saved.plan)&&saved.configurationWorkbenchChoices().isEmpty(),
                    "已恢复严格计划但只保存了仓储");
            int[] reads={0};
            NeiPlanAdapter.RouteSelections restored=ConfigurationClient.configurationRoutes(snapshot,saved,()->{
                reads[0]++;return f.adapter.captureLogisticsFields(f.screen,snapshot.snapshotId).routes;
            });
            check(reads[0]==1&&restored.workbenches.size()==1&&restored.workbenches.get(0).nodeId==1
                    &&restored.workbenches.get(0).grid.equals(Collections.nCopies(9,"base"))
                    &&restored.machines.size()==1,"仓储配置不能遮蔽同树未绑定的工作台九格或机器");
            check(saved.storageContainers.size()==1&&saved.workbenches.isEmpty(),"只读识别不新增工作台授权或清除仓库");
            StationBindings bound=saved.putWorkbench(restored.workbenches.get(0),
                    Endpoint.block("world",0,10,64,19,"minecraft-workbench",1,0,-1));
            f.workRecipe.put("ingredients",Collections.nCopies(8,f.raw("base",1)));
            NeiPlanAdapter.RouteSelections invalid=ConfigurationClient.configurationRoutes(snapshot,bound,
                    ()->f.adapter.captureLogisticsFields(f.screen,snapshot.snapshotId).routes);
            check(invalid.workbenches.isEmpty(),"原生九格失效不能复用上次配方");
        }
    }
    private static final class Fixture {
        final Fake access=new Fake();final NeiPlanAdapter adapter=new NeiPlanAdapter(access);
        final Map<String,Object> machineRecipe=map("key","machine-key","handlerName","unknown.machine.Handler","ingredients",Arrays.asList(raw("dust",2),raw("plate",3)),"result",raw("gear",0));
        final Map<String,Object> workRecipe=map("key","work-key","handlerName","codechicken.nei.recipe.ShapedRecipeHandler","ingredients",new ArrayList<Object>(Collections.nCopies(9,raw("base",1))),"result",raw("dust",0));
        final Map<String,Object> dust=item("dust",2,machineRecipe),plate=item("plate",3,machineRecipe),gear=item("gear",2,machineRecipe),
                base=item("base",9,workRecipe),workOutput=item("dust",2,workRecipe);
        final Map<String,Object> root=node(gear,gear,3,2),upstream=node(dust,workOutput,4,2),plateLeaf=node(plate,null,6,6),baseLeaf=node(base,null,18,18);
        final Map<Object,List<Object>> children=new IdentityHashMap<Object,List<Object>>();final Map<Object,Object> parents=new IdentityHashMap<Object,Object>();
        final Map<String,Object> math,screen,actual;Map<String,Object> workActual;
        Fixture(){
            base.put("permutations",map("base",raw("base",1)));
            children.put(root,Arrays.asList(upstream,plateLeaf));children.put(upstream,Collections.singletonList(baseLeaf));
            parents.put(upstream,root);parents.put(plateLeaf,root);parents.put(baseLeaf,upstream);
            math=map("items",Arrays.asList(root,upstream,plateLeaf,baseLeaf),"rootSlots",Collections.singletonList(root),"childrenOf",children,"parentOf",parents,
                    "initialItems",Collections.emptyList(),"recipeIngredients",Arrays.asList(dust,plate,base),"recipeResults",Arrays.asList(gear,workOutput));
            screen=map("math",math,"uiState",map("useInventorySnapshot",false));
            actual=map("handlerName",machineRecipe.get("handlerName"),"recipeId",machineRecipe,"ingredients",new Object[]{part("dust",2),part("plate",3)},"results",new Object[]{part("gear",2)});
            access.actual=actual;access.recipe=machineRecipe;
            Object[] positions=new Object[9];
            for(int index=0;index<9;index++){
                Map<String,Object> part=part("base",1);
                part.put("relx",25+18*(index/3));
                part.put("rely",6+18*(index%3));
                positions[index]=part;
            }
            workActual=map("handlerName",workRecipe.get("handlerName"),"recipeId",workRecipe,
                    "ingredients",positions,"results",new Object[]{part("dust",2)});
            access.workRecipe=workRecipe;access.workActual=workActual;
        }
        void sparse(){
            workRecipe.put("ingredients",Arrays.asList(raw("base",1),raw("base",1)));base.put("factor",2L);
            baseLeaf.put("requestedAmount",4L);baseLeaf.put("producedAmount",4L);baseLeaf.put("multiplier",4L);
            Map<String,Object> first=part("base",1),second=part("base",1);first.put("relx",25);first.put("rely",6);second.put("relx",43);second.put("rely",42);
            workActual=map("handlerName",workRecipe.get("handlerName"),"recipeId",workRecipe,"ingredients",new Object[]{first,second},"results",new Object[]{part("dust",2)});
            access.workRecipe=workRecipe;access.workActual=workActual;
        }
        Raw raw(String identity,int count){return new Raw(identity,count);}
        Map<String,Object> part(String identity,int count){return map("items",new Raw[]{raw(identity,count)},"activeIndex",0,"amount",count,"chance",10000);}
        Map<String,Object> item(String identity,long count,Object recipe){return map("identity",identity,"recipeId",recipe,"factor",count,"chance",10000L,"fluidCellAmount",1,"container",false,"fluid",false,"foreign",false,"itemStack",raw(identity,1));}
        NeiPlanAdapter.RouteSelections capture()throws ReflectiveOperationException{return adapter.captureRouteSelectionsFields(screen,"mixed-snapshot");}
    }
    private static final class Fake implements NeiPlanAdapter.Access {
        Object recipe,actual,workRecipe,workActual,substituteRecipe,substituteActual,secondConsumerRecipe,secondConsumerActual,rawLateTarget;
        int materializations;long filledAmount;Runnable late,rawLate;
        public Object materializedRecipe(Object selected){
            if(selected==secondConsumerRecipe){return secondConsumerActual;}
            if(selected==substituteRecipe){return substituteActual;}
            if(selected==workRecipe){return workActual;}
            if(selected!=recipe){throw new AssertionError("只能物化当前已选路线");}
            materializations++;return actual;
        }
        public Object field(Object owner,String name){return ((Map<?,?>)owner).get(name);}
        public Object call(Object owner,String name,Object...arguments){Map<?,?> value=(Map<?,?>)owner;
            if("toJsonObject".equals(name)){return value.get("key");}if("getHandlerName".equals(name)){return value.get("handlerName");}
            if("getRecipeId".equals(name)){return value.get("recipeId");}if("emptyFactor".equals(name)){return false;}
            if("getAmount".equals(name)){
                long runs=arguments.length>0?(Long)arguments[0]:value.containsKey("multiplier")?(Long)value.get("multiplier"):1L;
                return runs*((Number)value.get("factor")).longValue()*((Number)value.get("fluidCellAmount")).longValue();
            }
            if("getStackSize".equals(name)){long unit=((Number)value.get("fluidCellAmount")).longValue();return ((Number)arguments[0]).longValue()/unit;}
            if("isForeignBoxBoundary".equals(name)){return false;}throw new AssertionError(name);}
        public Map<String,Object> stack(Object bookmark){return map("identity",((Map<?,?>)bookmark).get("identity"));}
        public Map<String,Object> rawValue(Object stack){if(late!=null){Runnable action=late;late=null;action.run();}if(stack==rawLateTarget&&rawLate!=null){Runnable action=rawLate;rawLate=null;action.run();}Raw raw=(Raw)stack;return map("identity",raw.identity,"count",raw.stackSize);}
        public boolean fluid(Object bookmark){return (Boolean)((Map<?,?>)bookmark).get("fluid");}
        public boolean rawHasContainer(Object bookmark){return (Boolean)((Map<?,?>)bookmark).get("container");}
        public String fixedWorkbenchReturn(Object bookmark){return (String)((Map<?,?>)bookmark).get("fixedReturn");}
        public long workbenchContainerAmount(Object stack){return filledAmount;}
        public Object itemStack(Object bookmark){return ((Map<?,?>)bookmark).get("itemStack");}
        public NeiPlanAdapter.RawStack rawStack(Object stack)throws ReflectiveOperationException{return NeiPlanAdapter.rawStackFields(stack,Raw.class,Object.class,Object.class,Delegate.class,ItemDelegate.class);}
    }
    static final class Raw {
        private Object item=new Object();private Delegate delegate=new ItemDelegate(item);private int itemDamage;
        public int stackSize;public Object stackTagCompound;final String identity;
        Raw(String identity,int count){this.identity=identity;stackSize=count;}
    }
    private interface Delegate { }
    private static final class ItemDelegate implements Delegate {private Object referant;private String name="test";private final Class<?> type=Object.class;ItemDelegate(Object item){referant=item;}}
    private static Map<String,Object> node(Object input,Object preferred,long amount,long runs){return map("ingrItem",input,"prefItem",preferred,"requestedAmount",amount,"producedAmount",amount,"containerAmount",0L,"ingeritRequestedAmount",0L,"isFluidDisplay",false,"isContainerItem",false,"multiplier",runs);}
    private static Map<String,Object> map(Object...pairs){Map<String,Object> result=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2){result.put((String)pairs[i],pairs[i+1]);}return result;}
    private static void reject(Fixture fixture)throws Exception {checks++;try{fixture.capture();}catch(ReflectiveOperationException expected){return;}throw new AssertionError("混合树未支持布局/副产物/返还/流体/变化须拒绝");}
    private static void check(boolean valid,String message){checks++;if(!valid){throw new AssertionError(message);}}
}
