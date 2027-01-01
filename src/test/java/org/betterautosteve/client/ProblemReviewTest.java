package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** 汇总界面的节点定位只能消费本轮报告，并在路线读回后复核节点归属。 */
public final class ProblemReviewTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String SCOPE="nei-group:"+PLAYER;
    private static int checks;

    public static void main(String[] args)throws Exception{
        Map<String,Object> state=new LinkedHashMap<>();
        state.put("hostState","READY");state.put("episode","episode");state.put("worldKey","world");
        state.put("playerUuid",PLAYER);state.put("dimension",0);state.put("serialRouteRunning",false);
        state.put("chainReviewToken","request");state.put("problemRecipeId",6);
        state.put("problemTreeScope",SCOPE);state.put("problemNodeId","in");
        check(ConfigurationClient.sameProblemReview("in",state,new LinkedHashMap<>(state)),"同轮主树问题可定位");
        for(String key:Arrays.asList("chainReviewToken","worldKey","episode","playerUuid","dimension",
                "problemRecipeId","problemTreeScope","problemNodeId","serialRouteRunning","hostState","supplyBookmarkSource")){
            Map<String,Object> changed=new LinkedHashMap<>(state);
            changed.put(key,"serialRouteRunning".equals(key)?Boolean.TRUE:"changed");
            check(!ConfigurationClient.sameProblemReview("in",state,changed),"拒绝过期报告 "+key);
        }
        Map<String,Object> overview=new LinkedHashMap<>(state);
        overview.put("problemRecipeId",null);overview.put("problemNodeId",null);
        check(ConfigurationClient.sameProblemReview(null,overview,new LinkedHashMap<>(overview)),"整轮预检失败只打开已核实的原树总览");
        Map<String,Object> pending=new LinkedHashMap<>(state);pending.put("configuredStartPending",true);
        check(!ConfigurationClient.sameProblemReview("in",state,pending),"新的开始请求撤销上轮定位");
        Map<String,Object> report=new LinkedHashMap<>();
        report.put("phase","BLOCKED");report.put("failureTreeScope",SCOPE);
        report.put("failureRecipe",6);report.put("reviewNodeId","in");
        Map<String,Object> terminal=new LinkedHashMap<>(state);
        TaskRuntimeHost.exposeFailureReview(terminal,report,"run-1",null);
        check(ConfigurationClient.sameProblemReview("in",terminal,new LinkedHashMap<>(terminal)),"本轮受阻可直接定位");
        Map<String,Object> nextRun=new LinkedHashMap<>(terminal);
        TaskRuntimeHost.exposeFailureReview(nextRun,report,"run-2",null);
        check(!ConfigurationClient.sameProblemReview("in",terminal,nextRun),"同树同节点的新任务也撤销旧报告");
        report.put("supplyFailure",true);
        Map<String,Object> unverifiedSource=new LinkedHashMap<>();
        TaskRuntimeHost.exposeFailureReview(unverifiedSource,report,"run-3",null);
        check(unverifiedSource.isEmpty(),"补料原树缺失时不回退到主树");
        Map<String,Object> routeOnly=new LinkedHashMap<>(overview);routeOnly.put("problemNodeId","shared-output");
        check(ConfigurationClient.sameProblemReview("shared-output",routeOnly,new LinkedHashMap<>(routeOnly)),"无配方归属的共用收货可定位确切步骤");
        check(!ConfigurationClient.sameProblemReview("other",state,state),"不能伪造同配方另一槽位");
        for(String key:Arrays.asList("chainReviewToken","problemTreeScope")){
            Map<String,Object> empty=new LinkedHashMap<>(state);empty.put(key,"");
            check(!ConfigurationClient.sameProblemReview("in",empty,empty),"缺少定位标识 "+key);
        }
        Map<String,Object> supply=new LinkedHashMap<>(state);
        supply.put("supplyBookmarkSource",allocate(NeiSupplyCatalog.Candidate.class));
        check(ConfigurationClient.sameProblemReview("in",supply,new LinkedHashMap<>(supply)),"同一补料树实例可定位");
        Map<String,Object> other=new LinkedHashMap<>(supply);
        other.put("supplyBookmarkSource",allocate(NeiSupplyCatalog.Candidate.class));
        check(!ConfigurationClient.sameProblemReview("in",supply,other),"补料树重建后拒绝旧回调");
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(6,"acid-recipe","acid",1,1,
                Collections.singletonMap("sulfur",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(6));
        TaskRuntimeHost host=allocate(TaskRuntimeHost.class);
        set(host,"published",state);
        TaskControlClient controls=allocate(TaskControlClient.class);
        set(controls,"host",host);set(controls,"lastStartedTree",new Object());set(controls,"lastStartedPlan",plan);
        set(controls,"lastStartedScope",SCOPE);set(controls,"lastStartedContext",Arrays.asList("world","episode",PLAYER,0));
        check(controls.reviewPlan(SCOPE)==plan&&controls.reviewPlan("other")==null,"主任务不得跳到同名配方的其他书签组");
        state.put("dimension",1);
        check(controls.reviewPlan(SCOPE)==null,"切换维度后取消旧主树定位");
        state.put("dimension",0);
        SerialRoute.Node input=new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"sulfur",1,null,null);
        SerialRoute.Node output=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"acid",1,null,null);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(6,"acid-recipe",Arrays.asList("in","out"),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(input,output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        ConfigurationClient client=allocate(ConfigurationClient.class);
        TreeConfigurationFlow flow=new TreeConfigurationFlow();
        Object screen=new Object();flow.open(new Object());flow.ready();flow.graph(screen);
        set(client,"treeFlow",flow);set(client,"host",host);set(client,"graphScreen",screen);
        set(client,"openingReviewScreen",screen);
        client.ensureTreeSavedConfiguration(screen);
        check(get(client,"treeSavedLoading")==null,"定位窗口初始化不能并发预读配置");
        set(client,"openingReviewScreen",null);
        set(client,"bindings",StationBindings.empty(plan,"world","episode",PLAYER,0));
        set(client,"serialLoadAttempted",true);set(client,"selectedSlots",new LinkedHashSet<Integer>());
        load(client,route,6,"");
        check(Integer.valueOf(6).equals(get(client,"serialRecipeId"))&&Boolean.FALSE.equals(get(client,"serialRecipePicker"))
                &&get(client,"serialDraft")==null,"未给槽位时打开指定配方，不能留在配方列表");
        load(client,route,6,"in");
        check(get(client,"serialDraft")==input&&Boolean.TRUE.equals(get(client,"graphDetail")),"定位确切槽位");
        load(client,route,0,"in");
        check(Boolean.TRUE.equals(get(client,"serialRecipePicker"))&&get(client,"serialDraft")==null,"拒绝其它配方步骤");
        load(client,route,6,"removed");
        check(Boolean.TRUE.equals(get(client,"serialRecipePicker"))&&get(client,"serialDraft")==null,"已移除步骤不能改选其它节点");
        check(get(client,"pendingReviewRecipeId")==null&&"".equals(get(client,"pendingReviewNodeId")),"失败后清空定位请求");
        System.out.println("ProblemReviewTest: "+checks+" checks passed");
    }
    private static void load(ConfigurationClient client,SerialRoute route,int recipeId,String nodeId)throws Exception{
        set(client,"pendingReviewRecipeId",recipeId);set(client,"pendingReviewNodeId",nodeId);
        set(client,"serialLoading",CompletableFuture.completedFuture(route));
        Method tick=ConfigurationClient.class.getDeclaredMethod("tickSerialRoute");tick.setAccessible(true);tick.invoke(client);
    }
    private static <T> T allocate(Class<T> type)throws Exception{
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");
        Field singleton=unsafe.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),type));
    }
    private static Field field(Object target,String key)throws Exception{
        Field f=target.getClass().getDeclaredField(key);f.setAccessible(true);return f;
    }
    private static void set(Object target,String key,Object value)throws Exception{field(target,key).set(target,value);}
    private static Object get(Object target,String key)throws Exception{return field(target,key).get(target);}
    private static void check(boolean actual,String message){if(!actual){throw new AssertionError(message);}checks++;}
}
