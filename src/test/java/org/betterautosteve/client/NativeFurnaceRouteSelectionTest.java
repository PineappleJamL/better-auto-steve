package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 炉节点资格逐节点计算，不因同树其它用途被全部清除；不创建或迁移执行授权。 */
public final class NativeFurnaceRouteSelectionTest {
    private static int checks;
    private static final String FURNACE="{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}";
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node smelt=node(0,FURNACE,3,1,Collections.<String,Long>emptyMap()),other=node(1,"{\"handlerName\":\"third.party.Machine\"}",2,1,Collections.<String,Long>emptyMap()),bench=node(2,"{\"handlerName\":\"codechicken.nei.recipe.ShapedRecipeHandler\"}",1,1,Collections.<String,Long>emptyMap());
        ExecutionPlan mixed=ExecutionPlan.compile("mixed",Arrays.asList(smelt,other,bench),Arrays.asList(0,1,2));
        WorkbenchSelection workbench=WorkbenchSelection.select(bench,Arrays.asList("input-2",null,null,null,null,null,null,null,null),
                Collections.singletonList(new WorkbenchSelection.Material("input-2",Collections.singletonList("input-2"),"input-2")));
        List<FurnaceSelection> selected=legacy(routes(mixed,Collections.singletonList(workbench),new LinkedHashSet<Integer>(Arrays.asList(0,1))));
        check(selected.size()==1&&selected.get(0).nodeId==0,"混合工作台和其它机器不清除当前合格炉节点");
        check(selected.get(0).plan==mixed&&selected.get(0).target==3&&selected.get(0).outputPerRun==1&&selected.get(0).runs==3,"保同一原树、目标及产率，不能截成另一加工计划");
        check(ConfigurationClient.nativeRouteKind(ConfigurationRead.Kind.FURNACE,selected.get(0),false,true,false)==ConfigurationRead.Kind.FURNACE,"真实原版炉及当前合格节点优先自动原生FURNACE");
        check(ConfigurationClient.nativeRouteKind(ConfigurationRead.Kind.FURNACE,selected.get(0),true,true,false)==ConfigurationRead.Kind.INVENTORY,"已有通用绑定保留原权限与手改量，不隐式迁到旧炉schema");
        check(ConfigurationClient.nativeRouteKind(ConfigurationRead.Kind.FURNACE,null,false,true,false)==ConfigurationRead.Kind.INVENTORY,"非熔炼节点不能因点真炉获得FURNACE资格");
        check(ConfigurationClient.nativeRouteKind(ConfigurationRead.Kind.INVENTORY,selected.get(0),false,true,false)==ConfigurationRead.Kind.INVENTORY,"其它真实库存继续正规generic，不因配方handler冒充炉");
        check(ConfigurationClient.nativeRouteKind(ConfigurationRead.Kind.GT_STEAM_FURNACE,selected.get(0),false,true,false)==ConfigurationRead.Kind.INVENTORY,"未配置旧GT炉不隐式继承旧专用执行绑定");
        check(ConfigurationClient.nativeRouteKind(ConfigurationRead.Kind.GT_STEAM_FURNACE,selected.get(0),false,true,true)==ConfigurationRead.Kind.GT_STEAM_FURNACE,"已有明确旧炉绑定保原专用路径");
        ExecutionPlan zero=ExecutionPlan.compile("zero",Arrays.asList(node(0,FURNACE,0,1,Collections.<String,Long>emptyMap()),smeltCopy(1)),Arrays.asList(0,1));
        check(legacy(routes(zero,Collections.<WorkbenchSelection>emptyList(),new LinkedHashSet<Integer>(Arrays.asList(0,1)))).size()==1,"零目标节点不获炉资格，仍保其它合法炉");
        ExecutionPlan fluid=ExecutionPlan.compile("fluid",Collections.singletonList(node(0,FURNACE,1,1,Collections.singletonMap("water",1000L))),Collections.singletonList(0));
        check(legacy(routes(fluid,Collections.<WorkbenchSelection>emptyList(),Collections.singleton(0))).isEmpty(),"带流体节点不能冒充普通原版炉资格");
        ExecutionPlan amount=ExecutionPlan.compile("amount",Collections.singletonList(node(0,FURNACE,1,2,Collections.<String,Long>emptyMap())),Collections.singletonList(0));
        check(legacy(routes(amount,Collections.<WorkbenchSelection>emptyList(),Collections.singleton(0))).isEmpty(),"每份两件投入不是原版单input1炉资格");
        ExecutionPlan malformed=ExecutionPlan.compile("malformed",Arrays.asList(node(0,"{",1,1,Collections.<String,Long>emptyMap()),smeltCopy(1)),Arrays.asList(0,1));
        check(legacy(routes(malformed,Collections.<WorkbenchSelection>emptyList(),new LinkedHashSet<Integer>(Arrays.asList(0,1)))).get(0).nodeId==1,"不支持键只拒当前节点，不遮其它合法炉");
        List<FurnaceSelection> pure=legacy(routes(ExecutionPlan.compile("pure",Collections.singletonList(smelt),Collections.singletonList(0)),Collections.<WorkbenchSelection>emptyList(),Collections.singleton(0)));
        check(pure.size()==1&&pure.get(0).nodeId==0,"纯炉静态路径应已有choice；不冒称混合修复证明本次纯炉现场原因");
        System.out.println("NativeFurnaceRouteSelectionTest: "+checks+" checks passed");
    }
    private static ExecutionPlan.Node smeltCopy(int id){return node(id,FURNACE,3,1,Collections.<String,Long>emptyMap());}
    private static ExecutionPlan.Node node(int id,String recipe,long target,long input,Map<String,Long> fluid){return new ExecutionPlan.Node(id,recipe,"output-"+id,target,1,Collections.singletonMap("input-"+id,input),Collections.<String,Long>emptyMap(),fluid,Collections.<Integer>emptyList(),true);}
    private static NeiPlanAdapter.RouteSelections routes(ExecutionPlan plan,List<WorkbenchSelection> benches,Set<Integer> machines)throws Exception{
        Constructor<NeiPlanAdapter.RouteSelections> constructor=NeiPlanAdapter.RouteSelections.class
                .getDeclaredConstructor(ExecutionPlan.class,List.class,Set.class,Map.class,Map.class);
        constructor.setAccessible(true);
        return constructor.newInstance(plan,benches,machines,Collections.emptyMap(),Collections.emptyMap());
    }
    @SuppressWarnings("unchecked") private static List<FurnaceSelection> legacy(NeiPlanAdapter.RouteSelections routes)throws Exception{Method method=ConfigurationClient.class.getDeclaredMethod("legacyFurnaceChoices",NeiPlanAdapter.RouteSelections.class);method.setAccessible(true);return (List<FurnaceSelection>)method.invoke(null,routes);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
