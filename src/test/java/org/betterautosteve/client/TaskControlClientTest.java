package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TaskControlClientTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Class<?> type=Class.forName("org.betterautosteve.client.TaskControlClient");
        Method reason=type.getDeclaredMethod("startReason",StationBindings.class,Map.class,boolean.class);reason.setAccessible(true);
        Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("hostState","READY");state.put("runtime",Collections.emptyMap());
        check(String.valueOf(reason.invoke(null,null,state,true)).contains("保存"),"没有持久成功候选不能新启动");
        Method startButtonLabel=type.getDeclaredMethod("startButtonLabel");startButtonLabel.setAccessible(true);
        check("开始自动任务".equals(startButtonLabel.invoke(null)),"树上直接开始自动任务，无中间菜单");
        Method availability=type.getDeclaredMethod("startAvailabilityLines",boolean.class,String.class);availability.setAccessible(true);
        @SuppressWarnings("unchecked") java.util.List<String> noPlan=(java.util.List<String>)availability.invoke(null,false,"没有已保存任务计划；请先配置并保存");
        check(noPlan.size()==4&&noPlan.get(0).contains("没有已保存计划")&&noPlan.get(1).contains("配置合成树")
                &&noPlan.get(2).contains("保存计划")&&noPlan.get(3).contains("缺料即停"),"禁用原因和解除步骤清楚显示");
        @SuppressWarnings("unchecked") java.util.List<String> ready=(java.util.List<String>)availability.invoke(null,true,"");
        check(ready.size()==1&&ready.get(0).contains("扫描物资")&&ready.get(0).contains("缺料即停"),"计划可启动时说明启动后的物资检查");
        @SuppressWarnings("unchecked") java.util.List<String> blocked=(java.util.List<String>)availability.invoke(null,true,"真实世界运行入口尚未就绪");
        check(blocked.size()==1&&blocked.get(0).contains("入口尚未就绪"),"其它阻断原因仍显示原始原因");
        check(String.valueOf(reason.invoke(null,null,state,false)).contains("配置"),"本地关闭前明确提示配置屏障");
        state.put("configurationToken","closing");
        check(String.valueOf(reason.invoke(null,null,state,true)).contains("配置"),"本地关闭不代替服务端撤销租约");
        state.remove("configurationToken");state.put("savedTaskPresent",true);
        check(String.valueOf(reason.invoke(null,null,state,true)).contains("任务"),"旧持久任务不能由新配置覆盖");
        state.put("savedTaskPresent",false);state.put("runtime",Collections.singletonMap("taskId","running"));
        check(String.valueOf(reason.invoke(null,null,state,true)).contains("任务"),"已有内存任务不能重建");
        state.put("hostState","BLOCKED");
        check(!String.valueOf(reason.invoke(null,null,state,true)).isEmpty(),"Host失效不开放启动");
        Method available=type.getDeclaredMethod("layoutAvailable",int.class,int.class,int.class);available.setAccessible(true);
        check(Boolean.TRUE.equals(available.invoke(null,1280,720,2)),"Normal正文和按钮可容纳");
        check(Boolean.TRUE.equals(available.invoke(null,1280,720,1)),"Small使用受管放大仍可容纳");
        check(Boolean.FALSE.equals(available.invoke(null,300,200,2)),"过小窗口拒绝任务菜单，不允许隐藏启动控件");
        check(Boolean.FALSE.equals(available.invoke(null,640,210,1)),"矮窗口不提供被裁切的操作");
        ExecutionPlan plan=ExecutionPlan.compile("tree",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","product",1,1,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
        StationBindings storage=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0)
                .addStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.SOURCE,0,0,10,64,0,1));
        String groupA="nei-group:00000000-0000-0000-0000-000000000001";
        String groupB="nei-group:00000000-0000-0000-0000-000000000002";
        check(TaskControlClient.stationsForScope(storage,groupA,groupB,plan)==null,
                "启动同形 B 时拒绝客户端仍缓存的 A 组仓储");
        check(TaskControlClient.stationsForScope(storage,null,null,plan)==null,
                "启动时两个空身份不能授权旧仓储");
        check(TaskControlClient.stationsForScope(storage,groupA,groupA,plan).storageContainers.get(0).x==10,
                "启动时沿用本组已保存的仓储");
        check(TaskControlClient.strictCaptureEligible(null,false),
                "没有站点绑定索引时仍严格捕获当前树以读取组内串行路线");
        StationBindings configurationStorage=StationBindings.empty(plan.asConfigurationOnly(String.join("",Collections.nCopies(64,"0"))),
                "world","episode","00000000-0000-0000-0000-000000000001",0);
        check(TaskControlClient.strictCaptureEligible(configurationStorage,true),
                "配置投影与当前快照匹配时严格捕获已保存路线");
        check(!TaskControlClient.strictCaptureEligible(configurationStorage,false),
                "现有站点配置与当前树不匹配时不捕获并套用它");
        SerialRoute emptyRoute=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.emptyList())
                .withRecipes(new org.betterautosteve.task.SerialRecipeConfiguration(Collections.emptyList()));
        check(!TaskControlClient.hasConfiguredSerialRoute(emptyRoute,null),
                "临时空串行路线不能覆盖无保存配置阻断");
        SerialRoute emptyNodesWithRecipeGroup=emptyRoute.withRecipes(new org.betterautosteve.task.SerialRecipeConfiguration(
                Collections.singletonList(new org.betterautosteve.task.SerialRecipeConfiguration.Group(0,"recipe",
                        Collections.<String>emptyList(),Collections.<String,org.betterautosteve.task.SerialRecipeConfiguration.Capacity>emptyMap(),
                        Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap()))));
        check(!TaskControlClient.hasConfiguredSerialRoute(emptyNodesWithRecipeGroup,null),
                "只有配方元数据且没有任何串行动作的空路线仍不能启动");
        SerialRoute configuredRoute=emptyRoute.withNodes(Collections.singletonList(new SerialRoute.Node("input",
                SerialRoute.Kind.BIND_CATALYST,null,0,null,null)));
        check(TaskControlClient.hasConfiguredSerialRoute(configuredRoute,null),
                "已保存串行动作可独立于站点绑定索引进入既有启动门禁");
        check(TaskControlClient.hasConfiguredSerialRoute(emptyRoute,storage),
                "已有站点绑定仍沿用原直接执行路线");
        System.out.println("TaskControlClientTest: "+checks+" checks");
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
