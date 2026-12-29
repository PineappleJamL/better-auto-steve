package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.CatalystRouteBindings.Stage;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CatalystRouteBindingsTest {
    private static int checks;
    private static final String WORLD="world";
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint INPUT=slot(1,5),CATALYST=slot(1,6),OUTPUT=slot(1,7);

    private CatalystRouteBindingsTest() { }

    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("fixtures",Arrays.asList(recipe(0,"mold",false),recipe(1,"lens",true)),
                Arrays.asList(0,1));
        Binding first=binding(0,"mold",CATALYST,Collections.singletonList("feed-a"),"collect-a");
        Binding second=binding(1,"lens",CATALYST,Arrays.asList("feed-b","fluid-b"),"collect-b");
        SerialRoute.Node feedA=input("feed-a",2,INPUT);
        SerialRoute.Node collectA=output("collect-a",4,OUTPUT);
        SerialRoute.Node feedB=input("feed-b",1,INPUT);
        SerialRoute.Node fluidB=new SerialRoute.Node("fluid-b",SerialRoute.Kind.FLUID_INPUT,"fluid",100,null,
                new GenericFluidPort.Address(WORLD,0,1,64,0,2));
        SerialRoute.Node collectB=SerialRoute.Node.collection("collect-b",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"product",2)),Collections.singletonList(OUTPUT),
                Collections.emptyList()));
        SerialRoute route=route(feedA,collectA,feedB,fluidB,collectB);
        Map<String,Stage> resolved=CatalystRouteBindings.resolve(plan,route,Arrays.asList(first,second));
        check(resolved.size()==5&&resolved.get("feed-a")==resolved.get("collect-a")&&resolved.get("feed-a").runs==2,
                "压模步骤按同一完整配方的两次加工关联");
        check(resolved.get("feed-b")==resolved.get("fluid-b")&&resolved.get("fluid-b")==resolved.get("collect-b")
                &&resolved.get("collect-b").recipe.id==1&&resolved.get("collect-b").binding.catalystSlots.get("lens")==CATALYST,
                "同机同产物仍按显式绑定换另一催化剂，物品和流体输入共享后续收取");
        java.nio.file.Path store=java.nio.file.Files.createTempDirectory(java.nio.file.Paths.get("build"),"catalyst-route-");
        repairGroupedLegacy(store);
        SerialRouteStore.write(store,plan,route);
        SerialRoute legacy=SerialRouteStore.read(store,plan,WORLD,PLAYER,0);
        check(legacy.catalystBindings.isEmpty()&&legacy.nodes.size()==5&&"collect-b".equals(legacy.nodes.get(4).id),
                "旧路线可正常读取，不会隐式获得催化剂的原生槽权限");
        SerialRouteStore.write(store,plan,route.withCatalystBindings(Arrays.asList(first,second)));
        SerialRoute reloaded=SerialRouteStore.read(store,plan,WORLD,PLAYER,0);
        Map<String,Stage> loaded=CatalystRouteBindings.resolve(plan,reloaded,reloaded.catalystBindings);
        check(loaded.size()==5&&loaded.get("collect-b").binding.catalystSlots.get("lens").sameInventorySlot(CATALYST)
                &&loaded.get("feed-a").runs==2&&loaded.get("feed-a").binding.setup==null,
                "旧版显式配方绑定保持原样，未自动生成执行节点");

        SerialRoute.Node bindA=new SerialRoute.Node("bind-a",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRoute.Node bindB=new SerialRoute.Node("bind-b",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        Binding orderedA=new Binding(0,first.recipeKey,first.catalystSlots,first.inputs,first.collection,bindA.id);
        Binding orderedB=new Binding(1,second.recipeKey,second.catalystSlots,second.inputs,second.collection,bindB.id);
        List<Binding> ordered=Arrays.asList(orderedA,orderedB);
        SerialRoute explicit=route(bindA,feedA,collectA,bindB,feedB,fluidB,collectB).withCatalystBindings(ordered);
        SerialRouteStore.write(store,plan,explicit);
        SerialRoute configured=SerialRouteStore.read(store,plan,WORLD,PLAYER,0);
        Map<String,Stage> explicitStages=CatalystRouteBindings.resolve(plan,configured,configured.catalystBindings);
        check(configured.catalystBindings.equals(ordered)&&explicitStages.get("bind-a")==explicitStages.get("feed-a")
                &&explicitStages.get("bind-b")==explicitStages.get("collect-b"),"版本 6 保留独立节点序号及配方范围");
        reject(()->CatalystRouteBindings.resolve(plan,route(feedA,collectA,bindA),Collections.singletonList(orderedA)),
                "催化剂节点不能在投料之后");
        reject(()->CatalystRouteBindings.resolve(plan,route(bindA,bindB,feedA,collectA,feedB,fluidB,collectB),ordered),
                "同一物理槽的下一配方不能提前换件");
        reject(()->CatalystRouteBindings.resolve(plan,route(bindA,feedA,collectA),Collections.emptyList()),
                "没有保存配方和槽位的执行节点没有授权");

        reject(() -> CatalystRouteBindings.resolve(plan,route,Arrays.asList(first,first)),"范围重复");
        reject(() -> CatalystRouteBindings.resolve(plan,route,Collections.singletonList(
                binding(0,"mold",INPUT,Collections.singletonList("feed-a"),"collect-a"))),"催化剂槽被投料覆盖");
        reject(() -> CatalystRouteBindings.resolve(plan,route,Collections.singletonList(
                binding(0,"incorrect",CATALYST,Collections.singletonList("feed-a"),"collect-a"))),"改变催化剂身份");
        reject(() -> CatalystRouteBindings.resolve(plan,route,Collections.singletonList(
                new Binding(0,"old-recipe",first.catalystSlots,first.inputs,first.collection))),"过时配方键");
        reject(() -> CatalystRouteBindings.resolve(plan,route(feedA,output("collect-a",4,slot(2,7))),
                Collections.singletonList(first)),"跨机器收货");
        reject(() -> CatalystRouteBindings.resolve(plan,route(input("feed-a",1,INPUT),collectA),
                Collections.singletonList(first)),"数量向量只覆盖一部分加工");
        reject(() -> CatalystRouteBindings.resolve(plan,route(feedA,feedB,collectA),
                Collections.singletonList(first)),"收取与投料之间有未绑定节点");
        reject(() -> CatalystRouteBindings.resolve(plan.selectConfiguredNodes(Collections.singletonList(0)),route,
                Collections.singletonList(second)),"旧范围外配方");
        reject(() -> CatalystRouteBindings.resolve(plan,route(feedA,output("collect-a",3,OUTPUT)),
                Collections.singletonList(first)),"收取目标不能对应完整加工次数");
        reject(() -> CatalystRouteBindings.resolve(plan,route(feedB,collectB),Collections.singletonList(
                binding(1,"lens",CATALYST,Collections.singletonList("feed-b"),"collect-b"))),"缺少必要流体投料");
        reject(() -> CatalystRouteBindings.resolve(plan,route(input("feed-a",2,slot(2,5)),collectA),
                Collections.singletonList(first)),"输入机器物理坐标不符");

        Map<String,Endpoint> slots=new LinkedHashMap<>();
        slots.put("mold",CATALYST);
        slots.put("lens",CATALYST.inventorySlot(CATALYST.inventorySlots,CATALYST.slot,3));
        reject(() -> new Binding(0,"recipe-0",slots,first.inputs,first.collection),"侧面变化不能重复授权同一槽");
        List<String> mutableInputs=new ArrayList<>(first.inputs);
        Map<String,Endpoint> mutableSlots=new LinkedHashMap<>(first.catalystSlots);
        Binding frozen=new Binding(0,first.recipeKey,mutableSlots,mutableInputs,first.collection);
        mutableSlots.clear();mutableInputs.clear();
        check(frozen.inputs.equals(first.inputs)&&frozen.catalystSlots.equals(first.catalystSlots),"保存关系不随编辑数据变更");
        Binding mixedSlots=Binding.forSlots(1,second.recipeKey,second.catalystSlots,bindB.id);
        Map<String,SerialRecipeConfiguration.Capacity> mixedCapacities=new LinkedHashMap<>();
        mixedCapacities.put(SerialRecipeConfiguration.itemKey(INPUT,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
        mixedCapacities.put(SerialRecipeConfiguration.fluidKey(fluidB.fluid,"fluid"),SerialRecipeConfiguration.Capacity.fluid(400));
        mixedCapacities.put(SerialRecipeConfiguration.itemKey(OUTPUT,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group mixedGroup=new SerialRecipeConfiguration.Group(1,second.recipeKey,
                Arrays.asList(bindB.id,feedB.id,fluidB.id,collectB.id),mixedCapacities);
        SerialRoute mixed=route(bindB,feedB,fluidB,collectB).withCatalystBindings(Collections.singletonList(mixedSlots))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(mixedGroup)));
        SerialRecipePlan.Batch mixedBatch=SerialRecipePlan.batch(plan,mixed,1,2);
        check(mixedBatch.nodes.get(1).amount==2&&mixedBatch.nodes.get(2).amount==200
                &&mixedBatch.nodes.get(3).collection.resources.get(0).amount==4,"混合投料和单端点共用收货仍支持独立模具绑定");
        SerialRoute collision=mixed.withCatalystBindings(Collections.singletonList(
                Binding.forSlots(1,second.recipeKey,Collections.singletonMap("lens",INPUT),bindB.id)));
        reject(()->SerialRecipePlan.batch(plan,collision,1,2),"独立保存允许后续添加投料，但执行不可占用同一模具槽");
        independentSolidifier(store);
        System.out.println("CatalystRouteBindingsTest: "+checks+" checks passed");
    }

    private static void repairGroupedLegacy(java.nio.file.Path store)throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("repair",Collections.singletonList(recipe(0,"mold",false)),Collections.singletonList(0));
        String scope="nei-group:"+PLAYER;
        SerialRecipeConfiguration group=new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0,"recipe-0",Arrays.asList("feed","collect"),Collections.emptyMap())));
        for(int i=0;i<=3;i++){
            Binding mold=binding(0,"mold",slot(i>=1?2:1,6),Collections.singletonList("feed"),"collect");
            SerialRoute route=route(input("feed",1,slot(i>=2?2:1,5)),output("collect",2,slot(i>=3?2:1,7)))
                    .withCatalystBindings(Collections.singletonList(mold)).withRecipes(group);
            SerialRouteStore.write(store,plan,route,scope);
            SerialRoute saved=SerialRouteStore.readForSupply(store,plan,WORLD,PLAYER,0,scope);
            check(saved!=null&&saved.catalystBindings.equals(route.catalystBindings),"旧式模具逐步重配可保存并读回");
            if(i==1||i==2){
                check(SerialRecipeConfiguration.catalystStages(plan,saved).isEmpty(),"跨机草稿不能产生催化剂授权");
                reject(()->SerialRecipePlan.batch(plan,saved,0,2),"跨机草稿不能执行");
            }else{
                check(SerialRecipeConfiguration.catalystStages(plan,saved).size()==2,"配齐后恢复原投收范围");
            }
        }
    }

    private static void independentSolidifier(java.nio.file.Path store)throws Exception {
        // 第 18 组配方 26 的原生投入、NC 模具和原树产量。
        String fluid="molten.glass",product="gregtech:gt.metaitem.03@32012",mold="gregtech:gt.metaitem.01@32307";
        String key="gt.recipe.fluidsolidifier";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(26,key,product,2,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap(fluid,144L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.singletonMap(mold,1L));
        ExecutionPlan plan=ExecutionPlan.compile("solidifier-18",Collections.singletonList(recipe),Collections.singletonList(26));
        SerialRoute.Node setup=new SerialRoute.Node("mold",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        Binding slots=Binding.forSlots(26,key,Collections.singletonMap(mold,CATALYST),setup.id);
        SerialRecipeConfiguration.Group draftGroup=new SerialRecipeConfiguration.Group(26,key,Collections.singletonList(setup.id),Collections.emptyMap());
        SerialRoute draft=route(setup).withCatalystBindings(Collections.singletonList(slots))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(draftGroup)));
        java.nio.file.Path path=SerialRouteStore.write(store,plan,draft);
        SerialRoute loaded=SerialRouteStore.read(store,plan,WORLD,PLAYER,0);
        check(loaded.catalystBindings.equals(draft.catalystBindings)&&loaded.configurationProblem().isEmpty(),
                "只有模具节点也能单独保存、重开");
        check(!new String(java.nio.file.Files.readAllBytes(path),java.nio.charset.StandardCharsets.UTF_8).contains("\"inputs\""),
                "独立槽位记录没有虚构投料或收货字段");
        check(SerialRecipeConfiguration.catalystStages(plan,loaded).isEmpty(),"未配投收时不授予执行权限");

        GenericFluidPort.Address port=new GenericFluidPort.Address(WORLD,0,1,64,0,2);
        SerialRoute.Node feed=new SerialRoute.Node("liquid",SerialRoute.Kind.FLUID_INPUT,fluid,144,null,port);
        SerialRoute.Node receive=new SerialRoute.Node("tube",SerialRoute.Kind.ITEM_OUTPUT,product,1,OUTPUT,null);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.fluidKey(port,fluid),SerialRecipeConfiguration.Capacity.fluid(432));
        capacities.put(SerialRecipeConfiguration.itemKey(OUTPUT,product),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group complete=new SerialRecipeConfiguration.Group(26,key,Arrays.asList(setup.id,feed.id,receive.id),capacities);
        SerialRoute ready=loaded.withNodes(Arrays.asList(setup,feed,receive)).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(complete)));
        Stage stage=SerialRecipeConfiguration.catalystStages(plan,ready).get(setup.id);
        check(stage!=null&&stage.binding.inputs.equals(Collections.singletonList(feed.id))&&receive.id.equals(stage.binding.collection),
                "纯流体输入和独立物品输出给出确定的执行范围");
        SerialRecipePlan.Batch batch=SerialRecipePlan.batch(plan,ready,26,2);
        check(batch.nodes.get(1).amount==288&&batch.nodes.get(2).amount==2&&ready.catalystBindings.get(0).independent(),
                "原树两根玻璃管按 288 mB 冻结执行，保存内容仍只有槽位");
        SerialRoute.Node wrong=new SerialRoute.Node(receive.id,receive.kind,product,1,slot(2,7),null);
        SerialRoute mismatch=ready.withNodes(Arrays.asList(setup,feed,wrong));
        reject(()->SerialRecipePlan.batch(plan,mismatch,26,2),"投收与模具跨机时禁止制作");
        SerialRoute.Node extra=new SerialRoute.Node("other-output",receive.kind,product,1,OUTPUT,null);
        SerialRoute ambiguous=ready.withNodes(Arrays.asList(setup,feed,receive,extra))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(complete.withNodes(Arrays.asList(setup.id,feed.id,receive.id,extra.id)))));
        reject(()->SerialRecipePlan.batch(plan,ambiguous,26,2),"重复收货步骤时不能任取一个授权");
    }

    private static Endpoint slot(int x,int index){return Endpoint.inventory(WORLD,0,x,64,0,9,index,1);}
    private static SerialRoute route(SerialRoute.Node... nodes){return new SerialRoute(WORLD,PLAYER,0,Arrays.asList(nodes));}
    private static Binding binding(int id,String catalyst,Endpoint slot,List<String> input,String collection){
        return new Binding(id,"recipe-"+id,Collections.singletonMap(catalyst,slot),input,collection);
    }
    private static SerialRoute.Node input(String id,long count,Endpoint where){
        return new SerialRoute.Node(id,SerialRoute.Kind.ITEM_INPUT,"ore",count,where,null);
    }
    private static SerialRoute.Node output(String id,long count,Endpoint where){
        return new SerialRoute.Node(id,SerialRoute.Kind.ITEM_OUTPUT,"product",count,where,null);
    }
    private static ExecutionPlan.Node recipe(int id,String catalyst,boolean fluid){
        return new ExecutionPlan.Node(id,"recipe-"+id,"product",4,2,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),fluid?Collections.singletonMap("fluid",100L):Collections.emptyMap(),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.singletonMap(catalyst,1L));
    }
    private static void reject(Runnable operation,String reason){
        try{operation.run();throw new AssertionError(reason);}
        catch(IllegalArgumentException expected){checks++;}
    }
    private static void check(boolean pass,String reason){if(!pass){throw new AssertionError(reason);}checks++;}
}
