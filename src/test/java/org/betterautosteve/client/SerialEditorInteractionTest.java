package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 调用真实页面状态转换，核对未解析文本、顺序预览及持久确认之间的边界。 */
public final class SerialEditorInteractionTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        // 复用隔离的 NEI 书签结构，按玩家实际选中的组验证保存范围。
        Method fixture=ConfigurationGraphEditingTest.class.getDeclaredMethod("bookmarkFixture");
        fixture.setAccessible(true);
        try(java.net.URLClassLoader loader=(java.net.URLClassLoader)fixture.invoke(null)){
            loader.loadClass(SerialEditorInteractionTest.class.getName()).getMethod("runInFixture").invoke(null);
        }
    }
    public static void runInFixture()throws Exception {
        ConfigurationClient client=allocate(ConfigurationClient.class);
        String player="00000000-0000-0000-0000-000000000001";
        Endpoint at=Endpoint.inventory("world",0,1,64,2,4,1,2);
        SerialRoute.Node a=new SerialRoute.Node("a",SerialRoute.Kind.ITEM_INPUT,"ore",4,at,null);
        SerialRoute.Node b=new SerialRoute.Node("b",SerialRoute.Kind.ITEM_OUTPUT,"ingot",1,at,null);
        SerialRoute saved=new SerialRoute("world",player,0,Arrays.asList(a,b));
        set(client,"serialRoute",saved);set(client,"serialDraft",a);set(client,"graphSelected","operation:a");
        set(client,"serialAmountText","");set(client,"serialAfterSave","");set(client,"serialDestination","");
        set(client,"selectedSlots",new java.util.LinkedHashSet<Integer>());
        set(client,"treeMachineOutputs",Collections.emptyMap());set(client,"serialRecipeId",-1);
        set(client,"serialSaveError","");set(client,"serialPendingDeleteId","");
        call(client,"requestSerialDestination",new Class<?>[]{String.class},"route");
        check(get(client,"serialDraft")==null
                &&get(client,"serialRoute")==saved,"未完成输入返回时直接丢弃草稿，不弹窗也不改已保存路线");
        set(client,"serialDraft",a);set(client,"graphSelected","operation:a");set(client,"serialAmountText","4");
        set(client,"notice","正在正规关闭原生窗口；本页修改将取消");
        call(client,"requestSerialDestination",new Class<?>[]{String.class},"route");
        check(((String)get(client,"notice")).contains("已取消编辑")&&get(client,"serialDraft")==null,
                "取消原生物品多选后关闭提示不能留在列表");
        set(client,"serialDraft",a);set(client,"graphSelected","operation:a");set(client,"serialAmountText","");
        call(client,"moveSerialStep",new Class<?>[]{int.class},1);
        check(get(client,"serialOrderDraft")==null,"脏字段禁止排序");
        set(client,"serialAmountText","4");
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","ingot",1,1,Collections.singletonMap("ore",4L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(0));
        StationBindings bindings=StationBindings.empty(plan,"world","episode",player,0);
        TaskRuntimeHost host=allocate(TaskRuntimeHost.class);
        Map<String,Object> identity=new LinkedHashMap<String,Object>();identity.put("worldKey","world");identity.put("episode","episode");identity.put("playerUuid",player);identity.put("dimension",0);
        set(host,"published",identity);set(client,"host",host);set(client,"bindings",bindings);
        set(client,"graphScreen",new Object());set(client,"serialLoadAttempted",true);
        ConfigurationGraphEditingTest.attachSave(host,Paths.get("build/unused-editor-test"));
        Object screen=Class.forName("codechicken.nei.bookmark.tree.CraftingTreeState").getConstructor().newInstance();
        NeiTreeBridge bridge=allocate(NeiTreeBridge.class);set(bridge,"screen",screen);set(client,"tree",bridge);
        String scope=NeiSupplyCatalog.openGroup(screen).scope;set(client,"serialTreeScope",scope);
        check(scope!=null&&scope.equals(NeiSupplyCatalog.treeScope(screen)),"保存前核实当前 NEI 书签组");
        set(host,"walkLock",new java.util.concurrent.locks.ReentrantLock());
        set(host,"episode","episode");set(host,"publishedEpisode","episode");set(host,"player",new Player(player));
        java.lang.reflect.Constructor<?> constructor=Class.forName(TaskRuntimeHost.class.getName()+"$ConfigurationLease")
                .getDeclaredConstructor(String.class,String.class);
        constructor.setAccessible(true);Object lease=constructor.newInstance("episode","world");
        set(host,"configurationLease",lease);
        SerialRoute grouped=saved.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0,"recipe",Arrays.asList("a","b"),Collections.emptyMap()))));
        set(client,"serialRoute",grouped);set(client,"serialRecipeId",0);
        call(client,"moveSerialStep",new Class<?>[]{int.class},1);
        SerialRoute preview=(SerialRoute)get(client,"serialOrderDraft");
        check(preview.nodes.get(0)==b&&get(client,"serialRoute")==grouped,"箭头点击立即生成待保存顺序，持久确认前沿用旧路线");
        check(((SerialRoute)call(client,"serialDisplayRoute",new Class<?>[0])).nodes.get(0)==a,
                "顺序写入失败时画面仍显示旧的已保存顺序");
        check(get(client,"serialFailedRoute")==preview&&((String)get(client,"serialSaveError")).contains("租约未就绪")
                &&((String)get(client,"serialSaveError")).contains("重试保存"),"租约未就绪时保留精确顺序并显示重试状态");
        LogisticsConfigurationGraph orderGraph=LogisticsConfigurationGraph.from(bindings).withSerialOperations(saved);
        ConfigurationGraphLayout orderLayout=ConfigurationGraphLayout.create(orderGraph,320,360,1,true);
        set(client,"graphLayout",orderLayout);set(client,"graph",orderGraph);
        ConfigurationGraphPanel.View orderView=(ConfigurationGraphPanel.View)call(client,"graphView",new Class<?>[0]);
        check(orderView.controls.stream().noneMatch(control->control.id==7005),"路线页不显示取消排序按钮");
        check(orderView.controls.stream().noneMatch(control->control.route),
                "排序重试不另占底部整行按钮");
        check(orderView.lines.stream().anyMatch(line->line.contains("再次点击原方向重试")),
                "排序失败在状态行说明可再次点击卡片原方向");
        ConfigurationGraphLayout.Rect selectedDown=orderLayout.moveDownRect(orderGraph.nodes.get(0));
        ConfigurationGraphLayout.Rect otherDown=orderLayout.moveDownRect(orderGraph.nodes.get(1));
        ConfigurationGraphLayout.Hit selectedHit=orderLayout.hit(selectedDown.x+1,selectedDown.y+1);
        ConfigurationGraphLayout.Hit otherHit=orderLayout.hit(otherDown.x+1,otherDown.y+1);
        check(selectedHit.kind==ConfigurationGraphLayout.HitKind.MOVE_DOWN
                &&otherHit.kind==ConfigurationGraphLayout.HitKind.NONE,
                "排序失败后仍由原卡片上的箭头执行同一重试："+selectedHit.kind+"/"+otherHit.kind+
                "@"+selectedDown.x+","+selectedDown.y+" "+otherDown.x+","+otherDown.y+" "+orderGraph.nodes.get(0).id+"/"+orderGraph.nodes.get(1).id);
        call(client,"moveSerialStep",new Class<?>[]{int.class},1);
        preview=(SerialRoute)get(client,"serialOrderDraft");
        check(preview.nodes.get(0)==b&&get(client,"serialFailedRoute")==preview,
                "再次点击同一方向只重试一步，不从未保存的顺序继续移动");
        Path orderDirectory=Files.createTempDirectory("serial-order-interaction-");
        ThreadPoolExecutor orderWriter=new ThreadPoolExecutor(1,1,1,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1));
        Path stations=ConfigurationGraphEditingTest.attachSave(host,orderDirectory);set(host,"files",orderWriter);
        set(host,"configurationAcknowledged",get(lease,"token"));
        try{
            call(client,"editorAction",new Class<?>[]{int.class},7004);
            SerialRoute persisted=finishWrite(client,host);
            check(get(client,"serialRoute")==grouped&&get(client,"serialOrderDraft")==preview,
                    "顺序文件写入完成前不发布新路线");
            call(client,"tickSerialRoute",new Class<?>[0]);
            SerialRoute savedOrder=(SerialRoute)get(client,"serialRoute");
            check(savedOrder.nodes.equals(preview.nodes)&&get(client,"serialOrderDraft")==null,
                    "重试保存确认后立即发布顺序并清除草稿");
            SerialRoute disk=org.betterautosteve.task.SerialRouteStore.read(
                    stations,plan,"world",player,0,scope);
            check(disk!=null&&disk.nodes.size()==2&&"b".equals(disk.nodes.get(0).id)&&"a".equals(disk.nodes.get(1).id)
                    &&persisted.nodes.size()==2,
                    "即时排序的持久路线与界面顺序一致");
        }finally{
            orderWriter.shutdownNow();
            deleteTree(orderDirectory);
        }
        set(client,"serialRecipeId",-1);
        set(client,"serialRoute",saved);set(client,"serialDraft",a);set(client,"graphSelected","operation:a");
        set(client,"serialAmountText","4");set(client,"serialOrderDraft",null);set(client,"serialFailedRoute",null);

        SerialRoute.Node changed=new SerialRoute.Node("a",a.kind,a.identity,9,at,null);
        SerialRoute next=saved.withNodes(Arrays.asList(changed,b));
        set(client,"serialDraft",changed);set(client,"serialAmountText","9");
        CompletableFuture<SerialRoute> write=new CompletableFuture<SerialRoute>();
        set(client,"serialSaving",write);set(client,"serialSavingRoute",next);
        call(client,"tickSerialRoute",new Class<?>[0]);
        check(get(client,"serialRoute")==saved,"落盘尚未确认前仍是原路线");
        write.complete(next);call(client,"tickSerialRoute",new Class<?>[0]);
        check(get(client,"serialRoute")==next&&"9".equals(get(client,"serialAmountText")),"确认完成才更新路线");
        set(client,"serialRoute",saved);set(client,"serialRecoveryExpected",next);
        set(client,"serialRecovery",CompletableFuture.completedFuture(saved));set(client,"serialSaveError","未保存");
        call(client,"tickSerialRoute",new Class<?>[0]);
        check(get(client,"serialRoute")==saved&&get(client,"serialDraft")==changed&&"9".equals(get(client,"serialAmountText")),"失败读回旧版保留完整草稿");
        check(!Boolean.TRUE.equals(get(client,"serialConflict")),"读回原版本可重试");
        set(client,"serialRecoveryExpected",next);set(client,"serialRecovery",CompletableFuture.completedFuture(next));
        call(client,"tickSerialRoute",new Class<?>[0]);
        check(get(client,"serialRoute")==next&&"".equals(get(client,"serialSaveError")),"结果不确定但落盘成功可读回确认");
        set(client,"serialRoute",saved);set(client,"serialAmountText","11");set(client,"graphDetail",true);
        set(client,"serialAfterSave","route");set(client,"serialConflict",true);
        set(client,"serialRecoveryExpected",next);set(client,"serialRecovery",CompletableFuture.completedFuture(next));
        call(client,"tickSerialRoute",new Class<?>[0]);
        check(get(client,"serialRoute")==next&&get(client,"serialDraft")==changed&&"11".equals(get(client,"serialAmountText"))
                &&Boolean.TRUE.equals(get(client,"graphDetail"))&&"".equals(get(client,"serialAfterSave")),"异步核对旧提交只更新基准，保留等待期间的新编辑");
        check(!SerialEditorDraft.differsFromSubmitted(changed,changed,"009")
                &&SerialEditorDraft.differsFromSubmitted(changed,changed,""),"数量前导零与落盘值等价，清空数量仍属于新编辑");
        set(client,"serialRoute",saved);set(client,"serialDraft",changed);set(client,"serialAmountText","9");
        set(client,"serialAfterSave","route");set(client,"serialRecoveryExpected",saved);
        set(client,"serialRecovery",CompletableFuture.completedFuture(saved));
        set(client,"serialSubmittedDraft",changed);set(client,"serialSubmittedAmount","9");
        call(client,"tickSerialRoute",new Class<?>[0]);
        check(get(client,"serialDraft")==null&&get(client,"serialRoute")==saved&&!Boolean.TRUE.equals(get(client,"graphDetail")),
                "分摊后认证数量和编辑时不同，读回匹配认证结果仍应返回列表");
        set(client,"serialRoute",saved);set(client,"serialDraft",changed);set(client,"serialAmountText","9");
        set(host,"published",Collections.emptyMap());
        call(client,"saveSerialNode",new Class<?>[]{SerialRoute.class},next);
        check(get(client,"serialDraft")==changed&&get(client,"serialSaving")==null&&((String)get(client,"serialSaveError")).contains("未保存"),
                "上下文失效时保留编辑并提示，不能静默丢失提交");
        set(host,"published",identity);
        saveReturnsToRouteOverview(client, bindings, next, changed);
        set(host,"configurationAcknowledged",null);
        deleteOtherCardWithoutPrompt(client, bindings, saved, next, changed);
        set(host,"configurationAcknowledged",get(lease,"token"));set(client,"serialRecipeId",0);
        deleteRouteCardAndSelectNeighbor(client,host,bindings,grouped,player);
        deleteRetryAndRecovery(client,host,bindings,grouped);
        circuitSelection(client,host,bindings,player);
        workbenchSelection(client,host,bindings,player);
        catalystTreeCheck(client,host,bindings,player);
        set(client,"serialRecipeId",-1);

        ConfigurationClient.TreeEntryPlacement placement=ConfigurationClient.TreeEntryPlacement.stacked(160,140,
                Collections.singletonList(new int[]{0,0,160,28}),34,100);
        check(placement!=null&&placement.taskY==placement.y+20,"顶栏被占时双入口换两行");
        check(ConfigurationClient.TreeEntryPlacement.stacked(80,140,Collections.emptyList(),34,100)==null,"极窄窗口不能创建屏外隐藏入口");
        String longName="1. "+String.join("",Collections.nCopies(40,"长名称"))+" ×2147483647mB";
        String fit=SerialRouteStatus.fitQuantity(longName,120,text->text.length()*6);
        check(fit.endsWith("×2147483647mB")&&fit.length()*6<=120,"长名称缩略保留完整数量单位");
        Map<String,Object> stopped=new LinkedHashMap<String,Object>();
        stopped.put("phase","PAUSED");stopped.put("running",false);stopped.put("reviewIndex",1);stopped.put("nodeCount",4);
        stopped.put("reviewNodeKind","ITEM_OUTPUT");stopped.put("reviewNodeIdentity","unknown-item");stopped.put("reviewNodeAmount",7);
        stopped.put("reason","已停止本轮");
        String feedback=String.join("/",SerialRouteStatus.lines(stopped));
        check(feedback.contains("2/4")&&feedback.contains("7 件")&&feedback.contains("已停止"),"停止后保留原节点目标用于核对");
        sharedOutputEditing(client,player,at);
        leaveWithoutSavingIncompleteDraft(client,player);
        System.out.println("SerialEditorInteractionTest: "+checks+" checks");
    }
    public static final class Player {
        public int dimension;
        private final java.util.UUID id;
        Player(String id){this.id=java.util.UUID.fromString(id);}
        public java.util.UUID getUniqueID(){return id;}
    }
    private static SerialRoute finishWrite(ConfigurationClient client,TaskRuntimeHost host)throws Exception {
        @SuppressWarnings("unchecked") java.util.concurrent.Future<SerialRoute> write=(java.util.concurrent.Future<SerialRoute>)get(client,"serialSaving");
        check(write!=null,"保存必须进入服务端认证："+get(client,"serialSaveError"));
        call(host,"serviceSerialRecipeSave",new Class<?>[0]);
        SerialRoute persisted=write.get(10,TimeUnit.SECONDS);
        ((java.util.concurrent.Future<?>)get(get(host,"serialRecipeSave"),"writing")).get(10,TimeUnit.SECONDS);
        call(host,"serviceSerialRecipeSave",new Class<?>[0]);
        return persisted;
    }
    private static void saveReturnsToRouteOverview(ConfigurationClient client,StationBindings bindings,SerialRoute next,SerialRoute.Node changed)throws Exception {
        set(client,"selectedSlots",new java.util.LinkedHashSet<Integer>());
        set(client,"graphSelected","operation:a");
        set(client,"graphDetail",true);set(client,"serialDraft",changed);
        set(client,"graph",LogisticsConfigurationGraph.from(bindings).withSerialOperations(next));
        set(client,"serialAfterSave","route");
        set(client,"serialSaving",CompletableFuture.completedFuture(next));set(client,"serialSavingRoute",next);
        call(client,"tickSerialRoute",new Class<?>[0]);
        check(get(client,"serialRoute")==next&&get(client,"serialDraft")==null&&!Boolean.TRUE.equals(get(client,"graphDetail"))
                &&get(client,"graphScreen")!=null&&"operation:a".equals(get(client,"graphSelected")),
                "确认落盘回配置路线总览，并选中刚保存的步骤");
    }
    private static void deleteOtherCardWithoutPrompt(ConfigurationClient client,StationBindings bindings,SerialRoute saved,
            SerialRoute next,SerialRoute.Node changed)throws Exception {
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(bindings).withSerialOperations(saved);
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,320,360,1,true);
        set(client,"graph",graph);set(client,"graphLayout",layout);
        set(client,"serialRoute",saved);set(client,"serialDraft",saved.nodes.get(0));set(client,"serialAmountText","4");
        set(client,"graphSelected","operation:a");set(client,"graphDetail",false);set(client,"serialOrderDraft",null);
        ConfigurationGraphLayout.Rect directRemove=layout.deleteRect(graph.node("operation:b"));
        check(directRemove.width>=20&&directRemove.height>=20,"路线卡片删除命中区足够明显且容易点击");
        check(layout.hit(directRemove.x+directRemove.width-1,directRemove.y+directRemove.height-1).kind==ConfigurationGraphLayout.HitKind.DELETE,
                "删除按钮边缘仍命中独立删除操作");
        TreeConfigurationFlow flow=new TreeConfigurationFlow();flow.open(new Object());flow.ready();flow.graph(get(client,"graphScreen"));
        set(client,"treeFlow",flow);
        set(client,"serialRoute",next);set(client,"serialDraft",changed);set(client,"serialAmountText","9");
        set(client,"serialConflict",true);set(client,"serialFailedRoute",next);set(client,"serialSaveError","磁盘配置已变化");
        call(client,"requestGraphDelete",new Class<?>[]{String.class},"operation:a");
        ConfigurationGraphPanel.View conflict=(ConfigurationGraphPanel.View)call(client,"graphView",new Class<?>[0]);
        check(get(client,"serialRoute")==next
                &&get(client,"serialFailedRoute")==next&&get(client,"serialSaving")==null
                &&conflict.controls.stream().anyMatch(control->control.id==7013&&control.enabled),
                "冲突时保留核对入口，红叉不弹窗、不覆盖路线");
        call(client,"requestSerialDestination",new Class<?>[]{String.class},"route");
        ConfigurationGraphPanel.View returned=(ConfigurationGraphPanel.View)call(client,"graphView",new Class<?>[0]);
        check(get(client,"serialDraft")==null&&get(client,"serialFailedRoute")==next
                &&returned.controls.stream().anyMatch(control->control.id==7013&&control.route&&control.enabled),
                "冲突返回节点列表后仍能重新核对，不能留下无法恢复的冲突锁");
        call(client,"requestSerialDestination",new Class<?>[]{String.class},"add");
        check(!Boolean.TRUE.equals(get(client,"graphAdding"))&&get(client,"serialFailedRoute")==next,
                "未核对的提交不能被新草稿覆盖");
        set(client,"serialConflict",false);set(client,"serialFailedRoute",null);set(client,"serialSaveError","");
        call(client,"dispatchGraphMouse",new Class<?>[]{double.class,double.class,int.class,boolean.class,int.class},
                directRemove.x+1,directRemove.y+1,0,true,0);
        SerialRoute deletion=(SerialRoute)get(client,"serialFailedRoute");
        check(get(client,"serialRoute")==next&&deletion.nodes.equals(Collections.singletonList(changed)),
                "删除确认只提交被点击节点，租约未确认时保留原路线和准确重试目标");
        check("operation:a".equals(get(client,"graphSelected"))&&"operation:b".equals(get(client,"serialPendingDeleteId")),
                "租约未确认不提前切换选中步骤，保留被删除节点身份");
        ConfigurationGraphPanel.View failedDelete=(ConfigurationGraphPanel.View)call(client,"graphView",new Class<?>[0]);
        check(failedDelete.controls.stream().anyMatch(control->control.id==7014&&"重试删除".equals(control.label)&&control.enabled)
                &&failedDelete.controls.stream().noneMatch(control->control.id==7012),"删除失败提供唯一明确的删除重试入口");
        check(((String)get(client,"serialSaveError")).contains("重试保存"),"保存被拒绝有可操作提示");
    }
    private static void deleteRouteCardAndSelectNeighbor(ConfigurationClient client,TaskRuntimeHost host,
            StationBindings bindings,SerialRoute route,String player)throws Exception {
        Path directory=Files.createTempDirectory("serial-card-delete-");
        ThreadPoolExecutor writer=new ThreadPoolExecutor(1,1,1,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1));
        try{
            Path stations=ConfigurationGraphEditingTest.attachSave(host,directory);set(host,"files",writer);
            set(client,"bindings",bindings);set(client,"serialRoute",route);set(client,"serialDraft",route.nodes.get(0));
            set(client,"serialAmountText","4");set(client,"serialOrderDraft",null);set(client,"serialFailedRoute",null);
            set(client,"serialSaveError","");set(client,"serialConflict",false);set(client,"serialSaving",null);
            set(client,"serialRecovery",null);set(client,"serialLoading",null);
            set(client,"serialPendingDeleteId","");set(client,"serialDeleteBaseRoute",null);set(client,"serialFailedOrder",false);
            set(client,"graph",LogisticsConfigurationGraph.from(bindings).withSerialOperations(route));
            set(client,"graphLayout",ConfigurationGraphLayout.create(
                    LogisticsConfigurationGraph.from(bindings).withSerialOperations(route),320,360,1,true));
            set(client,"graphSelected","operation:a");set(client,"graphDetail",false);
            call(client,"requestGraphDelete",new Class<?>[]{String.class},"operation:a");
            check(get(client,"serialRoute")==route
                    &&get(client,"serialSaving")!=null,"点一次红叉立即提交，确认落盘前保留原路线");
            SerialRoute persisted=finishWrite(client,host);
            check(get(client,"serialRoute")==route,"路线删除写入确认前保留原路线");
            check("operation:a".equals(get(client,"graphSelected")),"删除写入确认前保留原选中步骤");
            call(client,"tickSerialRoute",new Class<?>[0]);
            SerialRoute result=(SerialRoute)get(client,"serialRoute");
            check(result.nodes.size()==1&&"b".equals(result.nodes.get(0).id)
                    &&"operation:b".equals(get(client,"graphSelected"))&&!Boolean.TRUE.equals(get(client,"graphDetail")),
                    "确认删除后移除目标步骤并选中相邻步骤");
            check("".equals(get(client,"serialPendingDeleteId"))&&get(client,"serialDeleteBaseRoute")==null,
                    "确认删除成功后清除旧删除上下文");
            SerialRoute disk=org.betterautosteve.task.SerialRouteStore.read(
                    stations,bindings.plan,"world",player,0,(String)get(client,"serialTreeScope"));
            check(disk!=null&&disk.nodes.size()==1&&"b".equals(disk.nodes.get(0).id)&&persisted.nodes.size()==1,
                    "删除确认与磁盘路线一致");
        }finally{
            writer.shutdownNow();deleteTree(directory);
        }
    }
    private static void deleteRetryAndRecovery(ConfigurationClient client,TaskRuntimeHost host,
            StationBindings bindings,SerialRoute route)throws Exception {
        Path directory=Files.createTempDirectory("serial-delete-retry-");
        ThreadPoolExecutor writer=new ThreadPoolExecutor(1,1,1,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1));
        ThreadPoolExecutor rejected=new ThreadPoolExecutor(0,1,1,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1));
        rejected.shutdown();
        try{
            Path stations=ConfigurationGraphEditingTest.attachSave(host,directory);set(host,"files",rejected);
            org.betterautosteve.task.SerialRouteStore.write(stations,
                    bindings.plan,route,(String)get(client,"serialTreeScope"));
            set(client,"serialRoute",route);set(client,"serialDraft",null);set(client,"serialAmountText","");
            set(client,"serialAfterSave","");set(client,"serialFailedRoute",null);set(client,"serialSaveError","");
            set(client,"graphSelected","operation:b");set(client,"graphDetail",false);
            set(client,"graph",LogisticsConfigurationGraph.from(bindings).withSerialOperations(route));
            call(client,"requestGraphDelete",new Class<?>[]{String.class},"operation:b");
            call(host,"serviceSerialRecipeSave",new Class<?>[0]);
            check(((java.util.concurrent.CompletableFuture<?>)get(client,"serialSaving")).isCompletedExceptionally(),"文件队列拒绝必须反馈写入失败");
            set(host,"files",writer);
            call(client,"tickSerialRoute",new Class<?>[0]);
            SerialRoute restored=(SerialRoute)((java.util.concurrent.Future<?>)get(client,"serialRecovery")).get(10,TimeUnit.SECONDS);
            check(SerialEditorDraft.sameRoute(route,restored),"文件队列拒绝后必须读回原路线才能重试");
            call(client,"tickSerialRoute",new Class<?>[0]);
            SerialRoute expected=(SerialRoute)get(client,"serialFailedRoute");
            check(expected.nodes.size()==1&&"a".equals(expected.nodes.get(0).id)
                    &&"operation:b".equals(get(client,"graphSelected")),"删除末尾失败保留原选中项和精确待保存路线");
            set(client,"bindings",bindings);set(client,"serialDestination","");
            call(client,"requestSerialDestination",new Class<?>[]{String.class},"tree");
            check("operation:b".equals(get(client,"serialPendingDeleteId"))&&"".equals(get(client,"serialDestination"))
                    &&get(client,"serialRoute")==route,"待删除结果未解决时按返回不清除删除上下文");
            ConfigurationGraphLayout layout=(ConfigurationGraphLayout)get(client,"graphLayout");
            ConfigurationGraphPanel.View failure=(ConfigurationGraphPanel.View)call(client,"graphView",new Class<?>[0]);
            int retryIndex=0;
            while(failure.controls.get(retryIndex).id!=7014){retryIndex++;}
            ConfigurationGraphLayout.Rect retry=ConfigurationGraphPanel.controlRect(layout,failure,retryIndex);
            check(layout.compact&&ConfigurationGraphPanel.controlAt(layout,failure,retry.x+1,retry.y+1)==7014,
                    "窄窗路线页的删除重试按钮可直接命中");
            call(client,"dispatchGraphMouse",new Class<?>[]{double.class,double.class,int.class,boolean.class,int.class},
                    retry.x+1,retry.y+1,0,true,0);
            SerialRoute persisted=finishWrite(client,host);
            check(get(client,"serialRoute")==route&&"operation:b".equals(get(client,"graphSelected")),"删除重试落盘后仍等客户端确认");
            call(client,"tickSerialRoute",new Class<?>[0]);
            check(get(client,"serialRoute")==persisted&&SerialEditorDraft.sameRoute(persisted,expected)&&"operation:a".equals(get(client,"graphSelected"))
                    &&"".equals(get(client,"serialPendingDeleteId")),"删除末尾重试确认后选中前一步并清除删除状态");

            // 写入失败并不证明未落盘；读回原文件才可重试，读回新文件则直接确认。
            set(client,"serialRoute",route);set(client,"serialDraft",null);set(client,"serialAmountText","");
            set(client,"graphSelected","operation:b");set(client,"graphDetail",false);
            set(client,"serialPendingDeleteId","operation:b");set(client,"serialDeleteBaseRoute",route);
            set(client,"serialFailedRoute",expected);set(client,"serialRecoveryExpected",expected);
            set(client,"serialRecovery",CompletableFuture.completedFuture(route));
            call(client,"tickSerialRoute",new Class<?>[0]);
            check(get(client,"serialRoute")==route&&"operation:b".equals(get(client,"graphSelected"))
                    &&get(client,"serialFailedRoute")==expected&&!Boolean.TRUE.equals(get(client,"serialConflict")),
                    "读回旧路线保留删除目标及选择，允许重试");
            set(client,"serialRecoveryExpected",expected);set(client,"serialRecovery",CompletableFuture.completedFuture(expected));
            call(client,"tickSerialRoute",new Class<?>[0]);
            check(get(client,"serialRoute")==expected&&"operation:a".equals(get(client,"graphSelected"))
                    &&get(client,"serialFailedRoute")==null,"读回已删除路线确认成功，不再派发写入");

            SerialRoute empty=expected.withNodes(Collections.emptyList());
            set(client,"serialDraft",null);set(client,"serialAmountText","");
            set(client,"serialPendingDeleteId","operation:a");set(client,"serialDeleteBaseRoute",expected);
            set(client,"serialRecoveryExpected",empty);set(client,"serialRecovery",CompletableFuture.completedFuture(empty));
            call(client,"tickSerialRoute",new Class<?>[0]);
            check(get(client,"serialRoute")==empty&&"".equals(get(client,"graphSelected"))&&get(client,"serialDraft")==null,
                    "删除唯一节点后回到空路线，不引用已删除步骤");

            set(client,"serialPendingDeleteId","operation:a");set(client,"serialDeleteBaseRoute",expected);
            call(client,"cancelGraphDraft",new Class<?>[0]);
            check("".equals(get(client,"serialPendingDeleteId"))&&get(client,"serialDeleteBaseRoute")==null,
                    "取消编辑清除旧删除上下文，后续保存不冒充删除");

            set(client,"serialPendingDeleteId","operation:b");set(client,"serialDeleteBaseRoute",route);
            set(client,"serialFailedRoute",expected);set(client,"serialRecoveryExpected",expected);
            set(client,"serialConflict",true);set(client,"serialSaveError","磁盘配置已变化");
            set(client,"serialRoute",route);set(client,"serialSaving",null);
            set(client,"serialRecovery",CompletableFuture.completedFuture(route));
            check(Boolean.TRUE.equals(call(client,"allowSerialDeleteExit",new Class<?>[]{String.class},"tree")),
                    "现有返回路径可放弃冲突删除");
            check("".equals(get(client,"serialPendingDeleteId"))&&get(client,"serialDeleteBaseRoute")==null
                    &&get(client,"serialFailedRoute")==null&&!Boolean.TRUE.equals(get(client,"serialConflict"))
                    &&get(client,"serialRecovery")==null&&get(client,"serialRecoveryExpected")==null
                    &&get(client,"serialRoute")==route&&get(client,"serialSaving")==null,
                    "放弃冲突删除只清理待删状态，不写入并保留当前路线供重新打开核对");
        }finally{writer.shutdownNow();deleteTree(directory);}
    }
    private static void workbenchSelection(ConfigurationClient client,TaskRuntimeHost host,StationBindings original,String player)throws Exception {
        Path directory=Files.createTempDirectory("serial-workbench-selection-");
        ThreadPoolExecutor writer=new ThreadPoolExecutor(1,1,1,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1));
        try{
            Path stations=ConfigurationGraphEditingTest.attachSave(host,directory);set(host,"files",writer);
            validTree((NeiTreeBridge)get(client,"tree"));
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"craft","plate",7,2,Collections.singletonMap("ore",1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("picker",Collections.singletonList(recipe),Collections.singletonList(0));
            set(client,"bindings",StationBindings.empty(plan,"world","episode",player,0));
            WorkbenchSelection choice=WorkbenchSelection.select(recipe,Arrays.asList("ore",null,null,null,null,null,null,null,null),
                    Collections.singletonList(new WorkbenchSelection.Material("ore",Collections.singletonList("ore"),"ore")));
            set(client,"workbenchChoices",Collections.singletonList(choice));
            SerialRoute route=new SerialRoute("world",player,0,Collections.emptyList()).withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
            set(client,"serialRoute",route);set(client,"serialRecipeId",0);set(client,"serialFailedSubmission",null);
            Endpoint table=Endpoint.block("world",0,2,64,3,"minecraft-workbench",1,0,-1);
            for(String outcome:Arrays.asList("取消","核验失败","成功")){
                TreeConfigurationFlow flow=SerialRecipeUiTest.pickerSession(client,new SerialRecipeUiTest.PickerScreen(),player);
                call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.CRAFT);
                SerialRoute.Node draft=(SerialRoute.Node)get(client,"serialDraft");
                check(flow.phase()==TreeConfigurationFlow.Phase.WORLD&&draft.craftRecipeNodeId()==0&&draft.amount==1
                        &&get(client,"serialSaving")==null,"新增工作台直接选机，保留当前配方与单次用量");
                check("左键选择 3×3 合成方块，Esc 取消".equals(get(client,"notice")),
                        "新增合成节点提示可选 3×3 合成方块和取消方式");
                flow.close();
                if(!"成功".equals(outcome)){
                    if("取消".equals(outcome)){call(client,"cancelSerialPick",new Class<?>[0]);}
                    else{call(client,"finishSerialEndpoint",new Class<?>[]{String.class},"工作台核验失败");}
                    check(get(client,"serialDraft")==draft&&get(client,"serialFailedSubmission")==null
                            &&Boolean.TRUE.equals(get(client,"graphDetail")),"工作台保留编辑且不提交 "+outcome);
                    set(client,"graphFailure","");
                    continue;
                }
                set(client,"serialDraft",SerialRoute.Node.craft(draft.id,0,1,table));
                call(client,"finishSerialEndpoint",new Class<?>[]{String.class},"");
            }
            SerialRoute saved=finishWrite(client,host);call(client,"tickSerialRoute",new Class<?>[0]);
            SerialRoute disk=org.betterautosteve.task.SerialRouteStore.read(
                    stations,plan,"world",player,0,(String)get(client,"serialTreeScope"));
            check(SerialEditorDraft.sameRoute(saved,disk)&&disk.nodes.size()==1,"工作台只写入一个节点");
            SerialRoute.Node node=saved.nodes.get(0);
            check(table.toData().equals(node.item.toData()),"合成方块保留已核验的站点坐标与兼容工作台协议，不增加库存授权");
            check(node.kind.craft()&&node.amount==1&&node.item.x==2&&get(client,"serialDraft")==null
                    &&Integer.valueOf(0).equals(get(client,"serialRecipeId")),"工作台自动保存成功回原配方步骤列表");
            LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from((StationBindings)get(client,"bindings")).withSerialOperations(saved);
            TreeConfigurationFlow flow=SerialRecipeUiTest.pickerSession(client,new SerialRecipeUiTest.PickerScreen(),player);
            call(client,"selectGraphNodeNow",new Class<?>[]{LogisticsConfigurationGraph.Node.class},graph.node("operation:"+node.id));
            check(flow.phase()==TreeConfigurationFlow.Phase.GRAPH,"已有工作台打开详情不跳选机");
            call(client,"serialAction",new Class<?>[]{int.class},40);
            flow.close();
            Endpoint other=Endpoint.block("world",0,8,64,3,"minecraft-workbench",1,0,-1);
            SerialRoute.Node changed=SerialRoute.Node.craft(node.id,0,1,other);
            set(client,"serialDraft",changed);
            call(client,"finishSerialEndpoint",new Class<?>[]{String.class},"");
            check(get(client,"serialSaving")==null&&get(client,"serialDraft")==changed&&get(client,"serialRoute")==saved,
                    "已有工作台重选仍需手动保存");
        }finally{set(client,"bindings",original);set(client,"workbenchChoices",Collections.emptyList());writer.shutdownNow();deleteTree(directory);}
    }
    private static void catalystTreeCheck(ConfigurationClient client,TaskRuntimeHost host,StationBindings original,String player)throws Exception {
        Path directory=Files.createTempDirectory("serial-catalyst-selection-");
        ThreadPoolExecutor writer=new ThreadPoolExecutor(1,1,1,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1));
        try{
            Path stations=ConfigurationGraphEditingTest.attachSave(host,directory);set(host,"files",writer);
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","plate",2,1,Collections.singletonMap("ore",1L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                    false,Collections.singletonMap("mold",1L));
            ExecutionPlan plan=ExecutionPlan.compile("picker",Collections.singletonList(recipe),Collections.singletonList(0));
            set(client,"bindings",StationBindings.empty(plan,"world","episode",player,0));
            SerialRoute route=new SerialRoute("world",player,0,Collections.emptyList())
                    .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
            SerialRoute.Node setup=new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
            Endpoint slot=Endpoint.inventory("world",0,1,64,2,4,1,2);
            CatalystEditorDraft draft=new CatalystEditorDraft(route,plan,setup.id);
            draft.chooseRecipe(recipe);draft.beginSlotSelection(new int[]{0,1,64,2,2});draft.confirmSlot("mold",slot);
            set(client,"serialRoute",route);set(client,"serialDraft",setup);set(client,"catalystDraft",draft);
            set(client,"serialRecipeId",0);set(client,"graphDetail",true);set(client,"graphSelected","operation:setup");
            call(get(host,"configurationLease"),"rememberCatalystSlot",new Class<?>[]{String.class,Endpoint.class},plan.snapshotId,slot);
            NeiTreeBridge bridge=(NeiTreeBridge)get(client,"tree");
            set(bridge,"inputFailed",true);set(bridge,"inputFailure","树输入失效");
            call(client,"catalystAction",new Class<?>[]{int.class},42);
            check(get(client,"serialSaving")==null&&get(host,"serialRecipeSave")==null&&get(client,"catalystDraft")==draft
                    &&((String)get(client,"serialSaveError")).contains("合成树"),"同一书签组内原树失效不能派发旧催化剂绑定");
            validTree(bridge);
            call(client,"catalystAction",new Class<?>[]{int.class},42);
            SerialRoute saved=finishWrite(client,host);call(client,"tickSerialRoute",new Class<?>[0]);
            SerialRoute disk=org.betterautosteve.task.SerialRouteStore.read(
                    stations,plan,"world",player,0,(String)get(client,"serialTreeScope"));
            check(SerialEditorDraft.sameRoute(saved,disk)&&disk.catalystBindings.get(0).catalystSlots.get("mold").slot==1
                    &&get(client,"serialDraft")==null,"核验通过后只保存原生确认的催化剂槽，落盘后返回");
        }finally{set(client,"bindings",original);writer.shutdownNow();deleteTree(directory);}
    }
    private static void validTree(NeiTreeBridge bridge)throws Exception {
        // 模拟原树身份核验通过，沿真实租约及文件队列验证重试。
        set(bridge,"inputFailed",false);set(bridge,"inputFailure","");
        set(bridge,"items",Collections.emptyList());set(bridge,"capturedItems",Collections.emptyList());
        set(bridge,"access",java.lang.reflect.Proxy.newProxyInstance(NeiTreeBridge.Access.class.getClassLoader(),
                new Class<?>[]{NeiTreeBridge.Access.class},(proxy,method,args)->{
                    if("tree".equals(method.getName())||"inputReady".equals(method.getName())){return true;}
                    if("field".equals(method.getName())){return get(bridge,(String)args[1]);}
                    throw new AssertionError(method);
                }));
    }
    private static void circuitSelection(ConfigurationClient client,TaskRuntimeHost host,StationBindings bindings,String player)throws Exception {
        Path directory=Files.createTempDirectory("serial-circuit-selection-");
        ThreadPoolExecutor writer=new ThreadPoolExecutor(1,1,1,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1));
        try{
            Path stations=ConfigurationGraphEditingTest.attachSave(host,directory);set(host,"files",writer);
            ((TreeConfigurationFlow)get(client,"treeFlow")).close();
            SerialRoute route=new SerialRoute("world",player,0,Collections.emptyList())
                    .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
            set(client,"serialRoute",route);set(client,"serialRecipeId",0);set(client,"serialRecipePicker",false);
            set(client,"workbenchChoices",Collections.emptyList());
            Endpoint target=Endpoint.block("world",0,1,4,2,"gt-virtual-circuit",1,0,-1);
            validTree((NeiTreeBridge)get(client,"tree"));
            for(String outcome:Arrays.asList("无默认","取消","失败","换树","成功")){
                set(client,"treeCircuitDefaults","无默认".equals(outcome)?Collections.emptyMap():Collections.singletonMap(0,0));
                set(client,"serialFailedSubmission",null);set(client,"graphFailure","");
                TreeConfigurationFlow flow=SerialRecipeUiTest.pickerSession(client,new SerialRecipeUiTest.PickerScreen(),player);
                call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.SET_CIRCUIT);
                SerialRoute.Node draft=(SerialRoute.Node)get(client,"serialDraft");
                if("取消".equals(outcome)||"失败".equals(outcome)||"无默认".equals(outcome)){
                    flow.close();
                    if("取消".equals(outcome)){call(client,"cancelSerialPick",new Class<?>[0]);}
                    if("失败".equals(outcome)){call(client,"finishSerialEndpoint",new Class<?>[]{String.class},"方块核验失败");}
                    check(get(client,"serialFailedSubmission")==null&&get(client,"serialDraft")==draft,"未确认前不保存 "+outcome);
                    flow.open(new Object());flow.ready();
                    set(client,"serialAmountText","9");
                    call(client,"serialAction",new Class<?>[]{int.class},40);
                }
                flow.close();
                set(client,"serialDraft",new SerialRoute.Node(draft.id,draft.kind,null,draft.amount,target,null));
                if("换树".equals(outcome)){
                    set(get(client,"tree"),"inputFailed",true);set(get(client,"tree"),"inputFailure","树失效");
                }
                call(client,"finishSerialEndpoint",new Class<?>[]{String.class},"");
                if("换树".equals(outcome)){
                    check(get(client,"serialSaving")==null&&get(host,"serialRecipeSave")==null
                            &&((String)get(client,"serialSaveError")).contains("合成树"),"同组换树不提交默认电路");
                    validTree((NeiTreeBridge)get(client,"tree"));
                }else if(!"成功".equals(outcome)){
                    check(get(client,"serialSaving")==null&&get(client,"serialFailedSubmission")==null,
                            "编辑页手动选机不触发自动保存 "+outcome);
                }
            }
            SerialRoute.Node picked=(SerialRoute.Node)get(client,"serialDraft");
            check(get(client,"serialSaving")!=null&&get(client,"serialRoute")==route&&"route".equals(get(client,"serialAfterSave")),
                    "默认编号 0 核验后直接送审，落盘前原路线不变");
            ConfigurationGraphPanel.View pending=(ConfigurationGraphPanel.View)call(client,"graphView",new Class<?>[0]);
            check(!Boolean.TRUE.equals(get(client,"graphDetail"))&&pending.controls.isEmpty(),"写入期间不闪现编辑页和保存按钮");
            route=finishWrite(client,host);
            call(client,"tickSerialRoute",new Class<?>[0]);
            check(get(client,"serialRoute")==route&&route.nodes.get(0).amount==0&&get(client,"serialDraft")==null
                    &&!Boolean.TRUE.equals(get(client,"graphDetail"))&&Integer.valueOf(0).equals(get(client,"serialRecipeId")),
                    "零号电路落盘后直接返回当前配方列表");
            Endpoint replaced=Endpoint.block("world",0,3,4,2,"gt-virtual-circuit",1,0,-1);
            SerialRoute.Node edit=new SerialRoute.Node(picked.id,picked.kind,null,0,replaced,null);
            set(client,"serialDraft",edit);set(client,"graphDetail",true);
            for(String text:Arrays.asList("","25","9999999999")){
                set(client,"serialAmountText",text);set(client,"serialFailedSubmission",null);
                call(client,"finishSerialEndpoint",new Class<?>[]{String.class},"");
                check(get(client,"serialFailedSubmission")==null&&get(client,"serialDraft")==edit&&get(client,"serialRoute")==route,
                        "空白或无效编号保留编辑，不能按旧编号保存 "+text);
            }
            set(client,"serialAmountText","12");
            call(client,"serialAction",new Class<?>[]{int.class},42);
            route=finishWrite(client,host);call(client,"tickSerialRoute",new Class<?>[0]);
            check(route.nodes.size()==1&&route.nodes.get(0).amount==12&&route.nodes.get(0).item.x==3,
                    "先选方块再填编号仍可点保存节点");
            set(client,"serialDraft",picked);set(client,"serialAmountText","24");set(client,"graphDetail",true);
            call(client,"finishSerialEndpoint",new Class<?>[]{String.class},"");
            check(get(client,"serialSaving")==null,"既有电路更换机器也不自动保存");
            call(client,"serialAction",new Class<?>[]{int.class},42);
            route=finishWrite(client,host);call(client,"tickSerialRoute",new Class<?>[0]);
            SerialRoute disk=org.betterautosteve.task.SerialRouteStore.read(
                    stations,bindings.plan,"world",player,0,(String)get(client,"serialTreeScope"));
            check(SerialEditorDraft.sameRoute(route,disk)&&disk.nodes.size()==1&&disk.nodes.get(0).amount==24
                    &&disk.nodes.get(0).item.x==1&&get(client,"serialDraft")==null,
                    "更换方块按先手填的当前编号 24 更新原节点，不能回写默认 0");
        }finally{writer.shutdownNow();deleteTree(directory);}
    }
    private static void sharedOutputEditing(ConfigurationClient client,String player,Endpoint at)throws Exception {
        SerialRoute.Node group=SerialRoute.Node.collection("shared",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"ingot",5)),Collections.singletonList(at),Collections.emptyList()));
        SerialRoute route=new SerialRoute("world",player,0,Collections.singletonList(group));
        set(client,"serialRoute",route);set(client,"serialDraft",group);set(client,"graphSelected","operation:shared");
        call(client,"serialAction",new Class<?>[]{int.class},8200);
        check(get(client,"serialDraft")==group&&get(client,"serialCollectionRoot")==null,"旧资源编辑入口不再进入手填数量");
        call(client,"serialAction",new Class<?>[]{int.class},8300);
        SerialRoute.Node edited=(SerialRoute.Node)get(client,"serialDraft");
        check(edited.collection.resources.isEmpty()&&group.collection.resources.get(0).amount==5,"移除资源只更新共用收货草稿");
        set(client,"serialCollectionRoot",edited);
        call(client,"requestSerialDestination",new Class<?>[]{String.class},"route");
        check(get(client,"serialDraft")==null&&get(client,"serialCollectionRoot")==null
                &&get(client,"serialRoute")==route&&get(client,"serialSaving")==null,
                "未选完共用收货位置时直接放弃整份编辑，返回节点列表");
        set(client,"serialDraft",edited);set(client,"graphSelected","operation:shared");
        SerialRoute.Node removed=SerialCollectionEditor.togglePosition(edited,at,null);
        check(removed.collection.itemSlots.isEmpty()&&edited.collection.itemSlots.size()==1,"再次点选取消物品槽位，原草稿不变");
        java.util.List<SerialRoute.Resource> resources=new java.util.ArrayList<>();
        java.util.List<Endpoint> slots=new java.util.ArrayList<>();
        for(int i=0;i<32;i++){resources.add(new SerialRoute.Resource(false,"resource-"+i,1));}
        for(int i=0;i<64;i++){slots.add(Endpoint.inventory("world",0,1,64,2,64,i,2));}
        SerialRoute.Node full=SerialRoute.Node.collection("shared",new SerialRoute.CollectionOutput(resources,slots,Collections.emptyList()));
        set(client,"serialDraft",full);set(client,"serialSaveError", "");
        java.util.List<String> lines=new java.util.ArrayList<>();
        java.util.List<ConfigurationGraphPanel.Control> controls=new java.util.ArrayList<>();
        String problem=(String)call(client,"serialNodeSaveProblem",new Class<?>[0]);
        call(client,"collectionControls",new Class<?>[]{java.util.List.class,Map.class,java.util.List.class,boolean.class,String.class},
                lines,new LinkedHashMap<>(),controls,true,problem);
        ConfigurationGraphPanel.View view=new ConfigurationGraphPanel.View(lines,controls,null);
        check(view.controls.size()==101&&view.controls.stream().anyMatch(control->"保存节点".equals(control.label)),"最大配置可打开并手动保存");
    }
    private static void leaveWithoutSavingIncompleteDraft(ConfigurationClient client,String player)throws Exception {
        SerialRoute.Node saved=new SerialRoute.Node("saved",SerialRoute.Kind.FLUID_OUTPUT,"water",1000,
                null,new GenericFluidPort.Address("world",0,1,64,2,0));
        SerialRoute route=new SerialRoute("world",player,0,Collections.singletonList(saved));
        SerialRoute.Node unbound=new SerialRoute.Node("draft",SerialRoute.Kind.FLUID_OUTPUT,"water",1000,null,null);
        set(client,"serialRoute",route);
        set(client,"serialDraft",unbound);
        set(client,"graphSelected","operation:draft");
        set(client,"serialAmountText","1000");
        set(client,"notice","新节点未保存");
        set(client,"graphDetail",true);
        ConfigurationGraphPanel.View detail=(ConfigurationGraphPanel.View)call(client,"graphView",new Class<?>[0]);
        check("请先绑定流体接口".equals(detail.footerStatus)&&detail.controls.stream()
                .noneMatch(control->"保存节点".equals(control.label)),"缺接口时显示原因，不要求额外确认");
        call(client,"requestSerialDestination",new Class<?>[]{String.class},"route");
        check(get(client,"serialSaving")==null
                &&get(client,"serialFailedRoute")==null&&get(client,"serialRoute")==route&&get(client,"serialDraft")==null
                &&!Boolean.TRUE.equals(get(client,"graphDetail")),"未绑定接口直接返回原路线，不提交、不确认");
        set(client,"serialDraft",saved);set(client,"graphSelected","operation:saved");set(client,"serialAmountText","1200");
        call(client,"requestSerialDestination",new Class<?>[]{String.class},"route");
        check(get(client,"serialDraft")==null
                &&get(client,"serialRoute")==route&&"operation:saved".equals(get(client,"graphSelected")),
                "放弃未提交的编辑，原节点仍选中");
    }
    private static Object call(Object target,String name,Class<?>[] types,Object... args)throws Exception {
        Method method=target.getClass().getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(target,args);
    }
    private static void set(Object target,String name,Object value)throws Exception {Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);f.set(target,value);}
    private static Object get(Object target,String name)throws Exception {Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    private static <T>T allocate(Class<T> type)throws Exception {
        Class<?> unsafeType=Class.forName("sun.misc.Unsafe");Field f=unsafeType.getDeclaredField("theUnsafe");f.setAccessible(true);
        return type.cast(unsafeType.getMethod("allocateInstance",Class.class).invoke(f.get(null),type));
    }
    private static void deleteTree(Path root)throws IOException {
        if(!Files.exists(root)){return;}
        try(java.util.stream.Stream<Path> paths=Files.walk(root)){
            java.util.Iterator<Path> ordered=paths.sorted(Comparator.reverseOrder()).iterator();
            while(ordered.hasNext()){Files.deleteIfExists(ordered.next());}
        }
    }
    private static void check(boolean ok,String message){checks++;if(!ok){throw new AssertionError(message);}}
}
