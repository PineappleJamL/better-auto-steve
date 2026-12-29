package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 链接页面可以合并同料搜索，执行须重新核实当前消费槽、用量与本地生产分支。 */
public final class SupplyMaterialTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000012";
    private static final TaskConfiguration.Endpoint SLOT=TaskConfiguration.Endpoint.inventory("w",0,1,4,0,8,1,1);
    private static final TaskConfiguration.Endpoint OUT=TaskConfiguration.Endpoint.inventory("w",0,1,4,0,8,2,1);
    private static final GenericFluidPort.Address TANK=new GenericFluidPort.Address("w",0,1,4,2,1);
    private static int checks;

    private SupplyMaterialTest(){}
    public static void main(String[] args)throws Exception{
        nativeAmounts();
        localProductionOnlyAppliesToItsOwnBranch();
        repeatedMaterialHasDistinctConsumers();
        sameConsumerWithPartialLocalProduction();
        workbenchCandidates();
        System.out.println("SupplyMaterialTest: "+checks+" checks passed");
    }

    private static void nativeAmounts(){
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"parent","board",2,1,one("diamond",1),Collections.emptyMap(),
                one("water",1000),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),
                1,false,Collections.singletonMap("diamond",Arrays.asList("diamond","industrial")),
                Collections.singletonMap("diamond",one("industrial",2)),Collections.singletonList("board"),
                Collections.emptyMap(),Collections.singletonMap("water",Arrays.asList("water","distilled")),
                Collections.singletonMap("water",one("distilled",500)));
        ExecutionPlan plan=ExecutionPlan.compile("test",Collections.singletonList(root),Collections.singletonList(0));
        List<SerialRoute.Node> operations=Arrays.asList(
                new SerialRoute.Node("item",SerialRoute.Kind.ITEM_INPUT,"diamond",1,SLOT,null),
                new SerialRoute.Node("liquid",SerialRoute.Kind.FLUID_INPUT,"water",1000,null,TANK),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"board",1,OUT,null));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(SLOT,"diamond"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(OUT,"board"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.alternativeItemKey(SLOT,"diamond","industrial"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.fluidKey(TANK,"water"),SerialRecipeConfiguration.Capacity.fluid(2000));
        capacities.put(SerialRecipeConfiguration.alternativeFluidKey(TANK,"water","distilled"),SerialRecipeConfiguration.Capacity.fluid(500));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"parent",Arrays.asList("item","liquid","out"),capacities);
        SerialRoute route=new SerialRoute("w",PLAYER,0,operations).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRouteRun underway=new SerialRouteRun(route,new SerialRouteRun.Ports(){
            public ExecutionPlan recipePlan(){return plan;}
            public Boolean goalMet(){return false;}
            public SerialRoute.Node plannedNode(SerialRoute.Node node){
                return node.id.equals("item")?new SerialRoute.Node("item",SerialRoute.Kind.ITEM_INPUT,"industrial",2,SLOT,null):node;
            }
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){
                return remaining==2?SerialRouteRun.Progress.verified(1):SerialRouteRun.Progress.shortage(1);
            }
            public SerialRouteRun.Progress finishRound(){throw new AssertionError("尚未收货");}
        });
        underway.tick();underway.tick();underway.tick();
        check(underway.missing()!=null&&"industrial".equals(underway.missing().identity),"批次中途缺的是已冻结候选");
        SupplyMaterial frozen=SupplyMaterial.missing(plan,route,underway.missing()).get(0);
        check("diamond".equals(frozen.identity)&&frozen.outputs.equals(one("industrial",1)),
                "中途仍按原绑定查授权，只补已冻结的实际候选");
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,one("industrial",1),one("distilled",499));
        check(result.missing.size()==2,"预检必须保留两项独立缺口");
        SerialRecipePlan.Missing first=result.missing.get(0);
        List<Map<String,Object>> rows=Arrays.asList(SupplyMaterial.preflightRow(plan,route,result,first,0),
                SupplyMaterial.preflightRow(plan,route,result,result.missing.get(1),1));
        SerialRouteRun.Missing need=SerialRouteRun.Missing.preflightDetails(first.identity,first.fluid,first.amount,first.required,0,rows);
        List<SupplyMaterial> materials=SupplyMaterial.missing(plan,route,need);
        check(materials.size()==2&&"diamond".equals(materials.get(0).identity)&&"water".equals(materials.get(1).identity),
                "多缺口按本次缺口顺序保留");
        check(materials.get(0).outputs.get("industrial")==3&&materials.get(0).outputs.get("diamond")==2,
                "2 份工业钻石需 4 件，扣除已核实未占用的 1 件");
        check(materials.get(1).outputs.get("distilled")==501&&materials.get(1).outputs.get("water")==2000,
                "2 份蒸馏水需 1000 mB，扣除未占用 499 mB，不能拼入主选");
        check(SupplyMaterial.at(plan,route,42,"diamond",false).recipeId==-1,"未物化叶子按身份和单位查询");
        check(SupplyMaterial.at(plan,route,42,"diamond",true)==null,"同名不同单位不匹配");
        check(SupplyMaterial.at(plan,route,0,"board",false)==null,"本树最终目标不是一项补料");
        RecipeSupplyLinks complete=new RecipeSupplyLinks(plan,route,Collections.emptyList());
        check(complete.leaf(root,"diamond",false).outputs.get("industrial")==2
                &&complete.leaf(root,"water",true).outputs.get("distilled")==500,
                "链接保留已核实物品和流体候选的单份量");
        SerialRecipeConfiguration.SlotCandidates itemOnly=new SerialRecipeConfiguration.SlotCandidates(0,"item",true,false,SLOT,null,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"diamond",1,"NEI",true)));
        SerialRecipeConfiguration.SlotCandidates liquidOnly=new SerialRecipeConfiguration.SlotCandidates(0,"liquid",true,true,null,TANK,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(true,"water",1000,"NEI",true)));
        SerialRoute explicit=route.withRecipes(route.recipes.withSlotCandidates(Arrays.asList(itemOnly,liquidOnly)));
        check(SerialRecipePlan.calculate(plan,explicit,one("industrial",4),one("distilled",1000)).missing.size()==2,
                "逐槽只许主选时替代现货不抵扣");
        RecipeSupplyLinks restricted=new RecipeSupplyLinks(plan,explicit,Collections.emptyList());
        check(restricted.leaf(root,"diamond",false).outputs.equals(one("diamond",1))
                &&restricted.leaf(root,"water",true).outputs.equals(one("water",1000)),
                "即使有容量，链接也不接受逐槽候选之外的物品和流体");
        Map<String,SerialRecipeConfiguration.Capacity> alternate=new LinkedHashMap<>(capacities);
        alternate.remove(SerialRecipeConfiguration.itemKey(SLOT,"diamond"));
        alternate.remove(SerialRecipeConfiguration.fluidKey(TANK,"water"));
        SerialRoute alternateOnly=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group.withCapacities(alternate))));
        List<SupplyMaterial> limited=SupplyMaterial.all(plan,alternateOnly);
        check(limited.get(0).outputs.equals(one("industrial",2))&&limited.get(1).outputs.equals(one("distilled",500)),
                "仅替代有容量时，整树链接和仓储检索不接受无法投入的主选");
        capacities.remove(SerialRecipeConfiguration.alternativeItemKey(SLOT,"diamond","industrial"));
        SerialRoute narrow=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group.withCapacities(capacities))));
        check(SupplyMaterial.missing(plan,narrow,need).get(0).outputs.equals(one("diamond",2)),
                "预检后授权缩小不得沿用旧候选");
        capacities.remove(SerialRecipeConfiguration.alternativeFluidKey(TANK,"water","distilled"));
        SerialRoute primary=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group.withCapacities(capacities))));
        List<SupplyMaterial> primaryOnly=SupplyMaterial.forConsumer(plan,primary,root,Collections.emptyList());
        check(primaryOnly.get(0).outputs.equals(one("diamond",1))&&primaryOnly.get(1).outputs.equals(one("water",1000)),
                "候选没有容量时已备料的使用方也不能批量改为该候选");
        SerialRouteRun.Missing partial=SerialRouteRun.Missing.preflightDetails("water",true,1001,2000,1,Collections.emptyList());
        check(SupplyMaterial.missing(plan,route,partial).get(0).outputs.get("distilled")==1000,
                "未满一份的主选余量不能用于合并替代品");
        SerialRouteRun.Missing overflow=SerialRouteRun.Missing.preflightDetails("diamond",false,Long.MAX_VALUE,
                Long.MAX_VALUE,0,Collections.emptyList());
        check(SupplyMaterial.missing(plan,route,overflow).get(0).outputs.equals(one("diamond",Long.MAX_VALUE)),
                "候选乘法溢出不影响合法主选");
    }

    private static void localProductionOnlyAppliesToItsOwnBranch(){
        ExecutionPlan.Node first=recipe(0,"first","chip","wire",Collections.singletonList(1));
        ExecutionPlan.Node second=recipe(2,"second","motor","wire",Collections.singletonList(3));
        ExecutionPlan plan=ExecutionPlan.compile("two-roots",Arrays.asList(first,recipe(1,"wire1","wire","copper",Collections.emptyList()),
                second,recipe(3,"wire2","wire","copper",Collections.emptyList())),Arrays.asList(0,2));
        List<SerialRoute.Node> nodes=Arrays.asList(new SerialRoute.Node("local",SerialRoute.Kind.ITEM_OUTPUT,"wire",1,OUT,null),
                new SerialRoute.Node("in1",SerialRoute.Kind.ITEM_INPUT,"wire",1,SLOT,null),
                new SerialRoute.Node("in2",SerialRoute.Kind.ITEM_INPUT,"wire",1,SLOT,null));
        SerialRoute route=new SerialRoute("w",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                group(0,"first","in1"),group(1,"wire1","local"),group(2,"second","in2"))));
        check(SupplyMaterial.all(plan,route).size()==3,"保留两个同料生产节点，共享原料只显示一行");
        check(SupplyMaterial.at(plan,route,1,"wire",false).configured,"第一支已有独立生产");
        check(!SupplyMaterial.at(plan,route,3,"wire",false).configured,"第二支可共享链接");
        check(SupplyMaterial.missing(plan,route,SerialRouteRun.Missing.preflightDetails("wire",false,1,1,1,
                Collections.emptyList())).get(0).configured,"配置锁定按消费分支核验");
        check(!SupplyMaterial.missing(plan,route,SerialRouteRun.Missing.preflightDetails("wire",false,1,1,2,
                Collections.emptyList())).get(0).configured,"其他分支不得阻断当前未配置节点");
    }

    private static SerialRecipeConfiguration.Group group(int id,String recipe,String node){
        return new SerialRecipeConfiguration.Group(id,recipe,Collections.singletonList(node),Collections.emptyMap());
    }

    private static void repeatedMaterialHasDistinctConsumers(){
        ExecutionPlan.Node flexible=new ExecutionPlan.Node(0,"flex","chip",2,1,one("diamond",1),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                Collections.singletonMap("diamond",Arrays.asList("diamond","industrial")),Collections.emptyMap());
        ExecutionPlan.Node strict=recipe(1,"strict","motor","diamond",Collections.emptyList());
        ExecutionPlan plan=ExecutionPlan.compile("two-inputs",Arrays.asList(flexible,strict),Arrays.asList(0,1));
        List<SerialRoute.Node> operations=Arrays.asList(
                new SerialRoute.Node("flex",SerialRoute.Kind.ITEM_INPUT,"diamond",1,SLOT,null),
                new SerialRoute.Node("strict",SerialRoute.Kind.ITEM_INPUT,"diamond",1,SLOT,null));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(SLOT,"diamond"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.alternativeItemKey(SLOT,"diamond","industrial"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("w",PLAYER,0,operations).withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                group(0,"flex","flex").withCapacities(capacities),group(1,"strict","strict").withCapacities(capacities))));
        SerialRecipePlan.Result shortage=SerialRecipePlan.calculate(plan,route,Collections.emptyMap(),Collections.emptyMap());
        check(SupplyMaterial.forConsumer(plan,route,strict,Collections.emptyList()).get(0).outputs.equals(one("diamond",1))
                &&SupplyMaterial.forConsumer(plan,route,flexible,Collections.emptyList()).get(0).outputs.containsKey("industrial"),
                "同料不同配方时严格叶不得显示其他配方的同槽候选可用");
        check(shortage.missing.size()==1&&shortage.missing.get(0).amount==3,"保留原缺口总量");
        check(shortage.supplyMissing.size()==2&&shortage.supplyMissing.get(0).amount==2
                &&"flex".equals(shortage.supplyMissing.get(0).routeNodeId)&&"strict".equals(shortage.supplyMissing.get(1).routeNodeId),
                "两条消费路径必须分开折算，不能为只接收普通钻石的节点制作工业钻石");
        SerialRouteRun.Missing step=SerialRouteRun.Missing.preflightDetails("diamond",false,2,2,0,Collections.emptyList());
        check(SupplyMaterial.missing(plan,route,step).get(0).outputs.get("industrial")==2,"仅柔性消费节点需要两件");
        step=SerialRouteRun.Missing.preflightDetails("diamond",false,1,1,1,Collections.emptyList());
        check(SupplyMaterial.missing(plan,route,step).get(0).outputs.equals(one("diamond",1)),"严格分支不继承候选");
    }
    private static ExecutionPlan.Node recipe(int id,String key,String output,String input,List<Integer> children){
        return new ExecutionPlan.Node(id,key,output,1,1,one(input,1),Collections.emptyMap(),children,true);
    }

    private static void sameConsumerWithPartialLocalProduction(){
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"root","motor",1,1,one("wire",2),Collections.emptyMap(),
                Arrays.asList(1,2),true);
        ExecutionPlan plan=ExecutionPlan.compile("same-consumer",Arrays.asList(root,recipe(1,"wire1","wire","copper",Collections.emptyList()),
                recipe(2,"wire2","wire","copper",Collections.emptyList())),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(new SerialRoute.Node("wire",SerialRoute.Kind.ITEM_INPUT,"wire",2,SLOT,null),
                new SerialRoute.Node("local",SerialRoute.Kind.ITEM_OUTPUT,"wire",1,OUT,null));
        SerialRoute route=new SerialRoute("w",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                group(0,"root","wire"),group(1,"wire1","local"))));
        SerialRouteRun.Missing need=SerialRouteRun.Missing.preflightDetails("wire",false,1,2,0,Collections.emptyList());
        SupplyMaterial material=SupplyMaterial.missing(plan,route,need).get(0);
        check(material.recipeId==2&&!material.configured,"同一配方的已配置分支已分配，补料必须定位至未配置分支");
        ExecutionPlan only=ExecutionPlan.compile("only",Collections.singletonList(recipe(0,"root","motor","wire",Collections.emptyList())),
                Collections.singletonList(0),Collections.singletonMap(1,"wire"));
        check(SupplyMaterial.all(only,route).isEmpty()&&SupplyMaterial.missing(only,route,need).get(0).outputs.isEmpty(),
                "严格计划中的仅现货材料不自动调用任务");
    }
    private static void workbenchCandidates()throws Exception{
        ExecutionPlan.Node root=recipe(0,"workbench","drawer","oak",Collections.emptyList());
        ExecutionPlan plan=ExecutionPlan.compile("workbench-test",Collections.singletonList(root),Collections.singletonList(0));
        TaskConfiguration.Endpoint bench=TaskConfiguration.Endpoint.block("w",0,1,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("w",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,1,bench)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(0,"workbench","craft"))));
        WorkbenchSelection.Material wood=new WorkbenchSelection.Material("oak",Arrays.asList("oak","birch","spruce"),"oak");
        WorkbenchSelection grid=WorkbenchSelection.select(root,Arrays.asList("oak",null,null,null,null,null,null,null,null),
                Collections.singletonList(wood),Collections.nCopies(9,new java.util.LinkedHashSet<>(Arrays.asList("oak","birch"))));
        List<WorkbenchSelection> choices=Collections.singletonList(grid);
        Map<String,Long> materials=SupplyMaterial.all(plan,route,choices).get(0).outputs;
        check(materials.containsKey("birch")&&!materials.containsKey("spruce"),"工作台只接收该原生格已证实的候选");
        SerialRouteRun.Missing need=SerialRouteRun.Missing.preflightDetails("oak",false,3,4,0,Collections.emptyList());
        check(SupplyMaterial.missing(plan,route,need,choices).get(0).outputs.get("birch")==3,"工作台补料按实际缺件数调用");
    }
    private static Map<String,Long> one(String id,long n){return Collections.singletonMap(id,n);}
    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
}
