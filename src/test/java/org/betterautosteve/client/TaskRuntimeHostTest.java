package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TaskRuntimeHostTest {
    private static int assertions;
    public static void main(String[] args) throws Exception {
        Path base = Files.createTempDirectory(java.nio.file.Paths.get("build"),"host-test-");
        Path instance = Files.createDirectory(base.resolve("test-instance-host"));
        Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        TaskRuntimeHost host = new TaskRuntimeHost(instance);
        try {
            set(host,"clientMovementOwned",true);
            java.lang.reflect.Method approach=TaskRuntimeHost.class.getDeclaredMethod("approachWorkspace",java.util.List.class,String.class);
            approach.setAccessible(true);
            check(Boolean.FALSE.equals(approach.invoke(host,Collections.<TaskConfiguration.Endpoint>emptyList(),"episode")),
                    "暂停后旧输入未释放时不能走近距快路径，也不能开始读取世界");
            set(host,"clientMovementOwned",false);
            java.lang.reflect.Method scope = TaskRuntimeHost.class.getDeclaredMethod("scopeKey",java.util.List.class);scope.setAccessible(true);
            TaskConfiguration.Endpoint first = configuration().bindings.get(0).endpoint;
            String key = (String)scope.invoke(null,Collections.singletonList(first));
            Class<?> request = Class.forName("org.betterautosteve.client.TaskRuntimeHost$WalkRequest");
            java.lang.reflect.Constructor<?> create = request.getDeclaredConstructor(String.class, int.class,
                    java.util.List.class, String.class,double.class,double.class);
            create.setAccessible(true);set(host,"walkRequest",create.newInstance("episode",0,
                    java.util.Collections.singletonList(new int[]{0,4,0}),key,0.0,0.0));
            try { approach.invoke(host,Collections.singletonList(TaskConfiguration.Endpoint.block("world",0,8,1,0,"minecraft-chest",1,0,-1)),"episode");
                throw new AssertionError("旧到达不能用于另一站点");
            } catch (java.lang.reflect.InvocationTargetException expected) {
                check(expected.getCause() instanceof IllegalStateException && expected.getCause().getMessage().contains("其它物理站点"),"站点身份不符在读世界前拒绝");
            }
            set(host,"walkRequest",null);
            WalkingPlayer walker=new WalkingPlayer();
            set(host,"player",walker);
            TaskConfiguration.Endpoint far=TaskConfiguration.Endpoint.inventory("world",0,4096,4,-8192,27,0,-1);
            check(Boolean.FALSE.equals(approach.invoke(host,Collections.singletonList(far),"episode")),
                    "远处站点需真实步行，不能直接读取");
            walker.posX=100.5;
            Object pending=get(host,"walkRequest");
            check(Boolean.FALSE.equals(approach.invoke(host,Collections.singletonList(far),"episode"))
                    &&get(host,"walkRequest")==pending,"离开起点24格后仍等待同一导航许可");
            walker.posX=4092.5;walker.posZ=-8191.5;
            check(Boolean.FALSE.equals(approach.invoke(host,Collections.singletonList(far),"episode")),
                    "仅服务端已近不能跳过客户端到达及释放回执");
            set(host,"walkRequest",null);
            check(Boolean.TRUE.equals(approach.invoke(host,Collections.singletonList(far),"episode")),
                    "自动任务可在远离起点的真实近距站位继续操作");
            walker.worldObj.blocked=true;
            check(Boolean.TRUE.equals(approach.invoke(host,Collections.singletonList(far),"episode"))
                    &&get(host,"walkRequest")==null,"已入距的自动任务不为墙体遮挡重新寻路");
            set(host,"walkRequest",null);
            walker.worldObj.blocked=false;
            walker.theItemInWorldManager.range=3;
            check(Boolean.FALSE.equals(approach.invoke(host,Collections.singletonList(far),"episode")),
                    "玩家实际触及缩短时不沿用旧范围");
            set(host,"walkRequest",null);
            set(host,"player",null);
            final Object actor=new Object(),world=new Object();
            BoundedWalkingNavigator navigation=new BoundedWalkingNavigator(new BoundedWalkingNavigator.Access(){
                public BoundedWalkingNavigator.Context context(){return new BoundedWalkingNavigator.Context(actor,world,0,0.5,4,0.5,true,false);}
                public boolean safe(int x,int y,int z){return true;}
                public void movement(int forward,int strafe){}
            });
            navigation.request(0,0,4,0,"episode");navigation.tick();navigation.tick();
            set(host,"navigator",navigation);set(host,"clientWalkId","walk");
            java.lang.reflect.Method clientTick=TaskRuntimeHost.class.getDeclaredMethod("walkingClientTick");clientTick.setAccessible(true);clientTick.invoke(host);
            check("ARRIVED".equals(navigation.status().get("phase")),"完整扫描期间保留已释放的到达终态，不误报IDLE");
            check(host.enqueuePause() == null,"身份未就绪拒绝命令");
            set(host,"publishedEpisode","episode");
            String id = host.enqueuePause(); check(id != null,"队列允许一条纯命令");
            check(host.enqueuePause() == null,"有界队列拒绝第二条");
            try (java.util.stream.Stream<Path> entries = Files.list(instance)) { check(entries.count() == 1,"客户端排队未接触存档"); }
        } finally { host.close(); }
        check(host.enqueuePause() == null,"关闭入口拒绝命令");
        TaskRuntimeHost finishing = new TaskRuntimeHost(instance);
        try {
            java.lang.reflect.Method finish = TaskRuntimeHost.class.getMethod("enqueueFinishBatch");
            check(finish.invoke(finishing) == null,"批次完成命令在世界身份就绪前拒绝");
            set(finishing,"publishedEpisode","episode");
            check(finish.invoke(finishing) != null,"批次完成只排队到唯一服务端协调器");
            check(finishing.enqueuePause() == null,"批次完成也遵循单命令队列限额");
        } finally { finishing.close(); }
        TaskRuntimeHost automatic = new TaskRuntimeHost(instance);
        try {
            java.lang.reflect.Method enable = TaskRuntimeHost.class.getMethod("enqueueAutomaticCompletion");
            check(enable.invoke(automatic) == null,"自动完成命令不绕过世界身份门控");
            set(automatic,"publishedEpisode","episode");
            check(enable.invoke(automatic) != null,"自动完成只提交有界命令，不在客户端搬运");
            check(enable.invoke(automatic) == null,"自动完成不创建第二条并行命令");
        } finally { automatic.close(); }
        TaskRuntimeHost workbenchAutomatic = new TaskRuntimeHost(instance);
        try {
            java.lang.reflect.Method enable = TaskRuntimeHost.class.getMethod("enqueueAutomaticWorkbench",java.util.List.class,TaskConfiguration.Endpoint.class);
            Object[] selection = {Collections.<WorkbenchSelection>emptyList(),configuration().bindings.get(0).endpoint};
            check(enable.invoke(workbenchAutomatic,selection) == null,"自动工作台不绕过世界身份门控");
            set(workbenchAutomatic,"publishedEpisode","episode");
            check(enable.invoke(workbenchAutomatic,selection) != null,"自动工作台仅排队纯数据候选，不在客户端执行");
            check(enable.invoke(workbenchAutomatic,selection) == null,"自动工作台共享单命令队列");
        } finally { workbenchAutomatic.close(); }
        TaskRuntimeHost saved = new TaskRuntimeHost(instance);
        try {
            set(saved,"publishedEpisode","episode");
            Map<String,Object> state = new LinkedHashMap<String,Object>(); state.put("savedTaskPresent",true);
            set(saved,"published",Collections.unmodifiableMap(state));
            try { saved.enqueueStart(plan(),configuration(),"replacement",ExecutionPlan.Mode.ALL_REMAINING); throw new AssertionError("旧存档必须先恢复"); }
            catch (IllegalStateException expected) { assertions++; }
            state.put("savedTaskPresent",false);
            set(saved,"published",Collections.unmodifiableMap(state));
            ExecutionPlan configurationOnly=plan().asConfigurationOnly(repeat('a',64));
            try { saved.enqueueStart(configurationOnly,configuration(),"preview",ExecutionPlan.Mode.ALL_REMAINING);
                throw new AssertionError("配置展示计划不能进入任务队列"); }
            catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains("仅用于配置"),"TaskRuntimeHost启动入口拒绝只读配置计划");
            }
            try { saved.enqueueSerialStartAfterHandoff(configurationOnly,null,null,"episode");
                throw new AssertionError("配置展示计划不能进入串行任务队列"); }
            catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains("仅用于配置"),"窗口交接启动入口拒绝只读配置计划");
            }
        } finally { saved.close(); }
        TaskRuntimeHost failed = new TaskRuntimeHost(instance);
        try {
            java.lang.reflect.Method failure = TaskRuntimeHost.class.getDeclaredMethod("fail",String.class);
            failure.setAccessible(true); failure.invoke(failed,"identity-failed");
            set(failed,"publishedEpisode","stale-episode");
            check(failed.enqueuePause() == null,"身份失败不可经旧episode重新排队");
            check("CONTEXT_RECOVERY".equals(failed.snapshot().get("hostState"))
                    && String.valueOf(failed.snapshot().get("hostError")).contains("identity-failed")
                    && Boolean.TRUE.equals(get(failed,"contextReloadRequired")),"身份失败保原原因，等待真实身份及文件重核，不冒充入口已恢复");
            check(failed.enqueueResume()==null&&Boolean.TRUE.equals(get(failed,"blocked")),"身份尚未重核时不能通过旧代次放行动作");
        } finally { failed.close(); }
        TaskRuntimeHost departed = new TaskRuntimeHost(instance);
        try {
            set(departed,"server",new Object());
            java.lang.reflect.Method invalidate = TaskRuntimeHost.class.getDeclaredMethod("invalidate"); invalidate.setAccessible(true); invalidate.invoke(departed);
            java.lang.reflect.Method publish = TaskRuntimeHost.class.getDeclaredMethod("publish",Object.class); publish.setAccessible(true); publish.invoke(departed,new Object[]{null});
            check("CONTEXT_RECOVERY".equals(departed.snapshot().get("hostState"))&&departed.enqueueResume()==null,"已绑定玩家暂离进入原处恢复且保持动作阻断");
            check(String.valueOf(departed.snapshot().get("hostError")).contains("原处恢复")
                    && !String.valueOf(departed.snapshot().get("hostError")).contains("重启客户端"),"暂离给原处恢复路径，不恢复旧重启要求");
        } finally { departed.close(); }
        savedWriteVisibility(base,instance);
        configurationGate(instance);
        catalystOnlySaveBoundary();
        configurationConfirmation(instance,false,false);
        configurationConfirmation(instance,true,false);
        configurationConfirmation(instance,false,true);
        TaskRuntimeHost feedback = new TaskRuntimeHost(instance);
        try {
            Object server=new Object();FeedbackPlayer player=new FeedbackPlayer();
            set(feedback,"server",server);set(feedback,"player",player);set(feedback,"world",player.worldObj);
            set(feedback,"owner",Thread.currentThread());set(feedback,"episode","episode");set(feedback,"publishedEpisode","episode");set(feedback,"hostState","READY");
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
            java.lang.reflect.Constructor<?> createFiles=files.getDeclaredConstructor(Path.class,String.class);createFiles.setAccessible(true);
            set(feedback,"ready",createFiles.newInstance(instance,"world"));
            org.betterautosteve.task.TaskRuntime original=pausedFeedbackTask();set(feedback,"runtime",original);
            check(feedback.enqueueAutomaticCompletion()!=null,"前置普通队列已有命令");
            java.lang.reflect.Method stop=TaskRuntimeHost.class.getMethod("stopForMissingFeedback");
            check(stop.invoke(feedback)!=null,"面板失败停止不依赖已满的普通队列");
            check(feedback.enqueueResume()==null,"反馈失效后拒绝新执行命令，不能盲跑");
            java.lang.reflect.Method suspend=TaskRuntimeHost.class.getDeclaredMethod("suspendContext",String.class,boolean.class);suspend.setAccessible(true);
            suspend.invoke(feedback,"状态面板不可用；等待实际绘制成功，任务保持暂停",false);
            java.lang.reflect.Method recover=TaskRuntimeHost.class.getDeclaredMethod("recoverLiveContext",Object.class,Object.class,Object.class);recover.setAccessible(true);
            check("FEEDBACK_UNAVAILABLE".equals(get(feedback,"hostState"))&&original.phase()==org.betterautosteve.task.TaskRuntime.Phase.PAUSED,
                    "真实服务端反馈故障分支暂停原任务，并撤销旧普通队列");
            check(((java.util.concurrent.atomic.AtomicReference<?>)get(feedback,"commands")).get()==null,"反馈故障前尚未执行命令已撤销，不在恢复后消费");
            for(int i=0;i<3;i++){check(Boolean.FALSE.equals(recover.invoke(feedback,server,player,player.worldObj))&&feedback.enqueueResume()==null,"HUD尚未完整draw成功时重复原处核验仍不放行动作");}
            final int[] inputs={0};
            BoundedWalkingNavigator stoppedNav=new BoundedWalkingNavigator(new BoundedWalkingNavigator.Access(){
                public BoundedWalkingNavigator.Context context(){return new BoundedWalkingNavigator.Context(this,this,0,0.5,4,0.5,true,false);}
                public boolean safe(int x,int y,int z){return true;}
                public void movement(int forward,int strafe){if(forward!=0||strafe!=0){inputs[0]++;}}
            });
            set(feedback,"navigator",stoppedNav);
            Class<?> request=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WalkRequest");
            java.lang.reflect.Constructor<?> create=request.getDeclaredConstructor(String.class,int.class,
                    java.util.List.class,String.class,double.class,double.class);create.setAccessible(true);
            set(feedback,"walkRequest",create.newInstance("episode",0,
                    java.util.Collections.singletonList(new int[]{4,4,0}),"stale",0.0,0.0));
            java.lang.reflect.Method client=TaskRuntimeHost.class.getDeclaredMethod("walkingClientTick");client.setAccessible(true);
            for(int i=0;i<3;i++){client.invoke(feedback);}
            check(inputs[0]==0,"面板失效后即使在途服务端重发旧导航，客户端也不按键");
            set(feedback,"walkRequest",null);
            feedback.confirmFeedbackAvailable();
            check(feedback.enqueueResume()==null,"只有反馈成功ACK尚不能跳过真实原处上下文核验");
            check(Boolean.TRUE.equals(recover.invoke(feedback,server,player,player.worldObj)),"HUD完整draw成功ACK后，同一合法上下文可恢复原处入口");
            check(get(feedback,"runtime")==original&&original.phase()==org.betterautosteve.task.TaskRuntime.Phase.PAUSED
                    &&"feedback-task".equals(original.status().get("taskId")),"入口恢复保同一Runtime及任务，仍暂停、不自动续跑");
            check(((java.util.concurrent.atomic.AtomicReference<?>)get(feedback,"commands")).get()==null
                    &&Boolean.FALSE.equals(original.status().get("automaticCompletion")),"反馈恢复不会重建旧命令或自动执行许可");
        } finally { feedback.close(); }
        Path ordinary = Files.createDirectory(base.resolve("ordinary"));
        try (TaskRuntimeHost production = new TaskRuntimeHost(ordinary)) {
            check(production.enqueuePause() == null, "正式实例初始化不跳过世界身份门控");
        }
        try { new TaskRuntimeHost(Files.createFile(base.resolve("not-a-directory"))); throw new AssertionError("游戏实例须为目录"); }
        catch (java.io.IOException expected) { assertions++; }
        System.out.println("TaskRuntimeHostTest: "+assertions+" assertions passed");
    }

    private static void catalystOnlySaveBoundary(){
        String player="00000000-0000-0000-0000-000000000001";
        TaskConfiguration.Endpoint first=TaskConfiguration.Endpoint.inventory("world",0,1,4,0,8,2,1);
        TaskConfiguration.Endpoint second=TaskConfiguration.Endpoint.inventory("world",0,2,4,0,8,2,1);
        SerialRoute.Node node=new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRoute.Node other=new SerialRoute.Node("other",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"recipe",Collections.singletonList(node.id),Collections.emptyMap());
        SerialRecipeConfiguration.Group otherGroup=new SerialRecipeConfiguration.Group(1,"other",Collections.singletonList(other.id),Collections.emptyMap());
        CatalystRouteBindings.Binding originalOther=CatalystRouteBindings.Binding.forSlots(1,"other",Collections.singletonMap("lens",second),other.id);
        CatalystRouteBindings.Binding latestOther=CatalystRouteBindings.Binding.forSlots(1,"other",Collections.singletonMap("lens",second.inventorySlot(8,3,1)),other.id);
        CatalystRouteBindings.Binding newMold=CatalystRouteBindings.Binding.forSlots(0,"recipe",Collections.singletonMap("mold",first),node.id);
        SerialRoute empty=new SerialRoute("world",player,0,Collections.emptyList());
        SerialRoute firstDraft=empty.withNodes(Collections.singletonList(node)).withCatalystBindings(Collections.singletonList(newMold))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        expectCatalystSaveFailure(empty,firstDraft,Collections.emptySet(),"原生催化剂槽确认");
        TaskRuntimeHost.requireCatalystOnlyChange(empty,firstDraft,0,Collections.singleton(first.toData()));
        check(true,"完成原生点选后，可先保存仅含催化剂的新配方分组");
        SerialRoute afterDelete=empty.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group.withNodes(Collections.emptyList()))));
        TaskRuntimeHost.requireCatalystOnlyChange(afterDelete,firstDraft,0,Collections.singleton(first.toData()));
        check(true,"删除唯一催化剂节点后的空分组可再次绑定");
        SerialRoute latest=empty.withNodes(Collections.singletonList(other)).withCatalystBindings(Collections.singletonList(latestOther))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(otherGroup)));
        SerialRoute stale=latest.withNodes(java.util.Arrays.asList(node,other))
                .withRecipes(new SerialRecipeConfiguration(java.util.Arrays.asList(group,otherGroup)))
                .withCatalystBindings(java.util.Arrays.asList(newMold,originalOther));
        expectCatalystSaveFailure(latest,stale,Collections.singleton(first.toData()),"当前配方");
        SerialRoute editable=stale.withCatalystBindings(java.util.Arrays.asList(newMold,latestOther));
        TaskRuntimeHost.requireCatalystOnlyChange(latest,editable,0,Collections.singleton(first.toData()));
        TaskRuntimeHost.requireCatalystOnlyChange(editable,editable,0,Collections.emptySet());
        check(true,"同一修改保留其它组的最新槽位，重复保存既有配置可通过");
    }

    private static void expectCatalystSaveFailure(SerialRoute before,SerialRoute after,java.util.Set<Map<String,Object>> slots,String reason){
        try{
            TaskRuntimeHost.requireCatalystOnlyChange(before,after,0,slots);
            throw new AssertionError("预期拒绝绕过催化剂槽选择或越组保存");
        }catch(IllegalStateException rejected){check(rejected.getMessage().contains(reason),"催化剂单独保存说明边界原因");}
    }
    private static void configurationGate(Path instance) throws Exception {
        java.lang.reflect.Method begin=TaskRuntimeHost.class.getMethod("beginConfiguration");
        java.lang.reflect.Method ready=TaskRuntimeHost.class.getMethod("configurationReady",String.class);
        java.lang.reflect.Method end=TaskRuntimeHost.class.getMethod("endConfiguration",String.class);
        TaskRuntimeHost host=new TaskRuntimeHost(instance);
        try {
            check(begin.invoke(host)==null,"世界未就绪不授予配置租约");
            set(host,"publishedEpisode","episode");set(host,"episode","episode");set(host,"hostState","READY");
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
            java.lang.reflect.Constructor<?> create=files.getDeclaredConstructor(Path.class,String.class);create.setAccessible(true);
            set(host,"ready",create.newInstance(instance,"world"));
            Map<String,Object> snapshot=new LinkedHashMap<String,Object>();snapshot.put("hostState","READY");
            snapshot.put("worldKey","world");snapshot.put("episode","episode");set(host,"published",snapshot);
            check(host.enqueueAutomaticCompletion()!=null,"配置前普通命令队列已占用");
            Class<?> request=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WalkRequest");
            java.lang.reflect.Constructor<?> walk=request.getDeclaredConstructor(String.class,int.class,
                    java.util.List.class,String.class,double.class,double.class);walk.setAccessible(true);
            set(host,"walkRequest",walk.newInstance("episode",0,
                    java.util.Collections.singletonList(new int[]{4,4,0}),"stale",0.0,0.0));
            String token=(String)begin.invoke(host);
            check(token!=null,"配置租约不受普通队列满影响");
            check(get(host,"walkRequest")==null,"申请配置立即撤销导航许可");
            check(begin.invoke(host)==null,"已有配置租约不生成第二个所有者");
            check(host.enqueueResume()==null,"配置接管后普通恢复命令不能进入队列");
            check(Boolean.FALSE.equals(ready.invoke(host,token)),"未有服务端暂停确认不能进入镜头配置");

            java.lang.reflect.Method service=TaskRuntimeHost.class.getDeclaredMethod("serviceConfiguration");service.setAccessible(true);
            set(host,"owner",Thread.currentThread());set(host,"clientMovementOwned",true);
            service.invoke(host);
            check("PAUSED".equals(((org.betterautosteve.task.TaskRuntime)get(host,"runtime")).phase().name()),"服务端配置门闩暂停唯一Runtime");
            check(Boolean.FALSE.equals(ready.invoke(host,token)),"服务端暂停但旧自动按键未释放仍不就绪");

            check(get(host,"commands") instanceof java.util.concurrent.atomic.AtomicReference<?>
                    && ((java.util.concurrent.atomic.AtomicReference<?>)get(host,"commands")).get()==null,"服务端丢弃配置前尚未执行命令");
            set(host,"clientMovementOwned",false);
            check(Boolean.TRUE.equals(ready.invoke(host,token)),"同世界服务端暂停且按键释放才配置就绪");
            check(Boolean.FALSE.equals(end.invoke(host,"old-token")),"旧token不能结束新配置");
            check(Boolean.TRUE.equals(end.invoke(host,token)),"当前token可请求退出配置");
            check(host.enqueueResume()==null,"退出请求仍保留门闩直到服务端安全撤销");
            service.invoke(host);
            check("PAUSED".equals(((org.betterautosteve.task.TaskRuntime)get(host,"runtime")).phase().name()),"退出配置不自动恢复任务");
            check(Boolean.FALSE.equals(ready.invoke(host,token)),"退出的租约不继续授权");
            String next=(String)begin.invoke(host);
            check(next!=null&&!next.equals(token),"新配置使用不同租约");
            check(Boolean.FALSE.equals(end.invoke(host,token)),"上次token不能结束新租约");
            set(host,"publishedEpisode","other-episode");
            check(Boolean.FALSE.equals(ready.invoke(host,next)),"跨世界代次不能借旧ACK配置");
            check(Boolean.FALSE.equals(end.invoke(host,next)),"跨世界旧token不能释放新世界门闩");
        } finally { host.close(); }
        TaskRuntimeHost cancelled=new TaskRuntimeHost(instance);
        try {
            set(cancelled,"publishedEpisode","episode");set(cancelled,"episode","episode");set(cancelled,"hostState","READY");
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
            java.lang.reflect.Constructor<?> create=files.getDeclaredConstructor(Path.class,String.class);create.setAccessible(true);
            set(cancelled,"ready",create.newInstance(instance,"world"));
            Map<String,Object> snapshot=new LinkedHashMap<String,Object>();snapshot.put("hostState","READY");
            snapshot.put("worldKey","world");snapshot.put("episode","episode");set(cancelled,"published",snapshot);
            check(cancelled.enqueueAutomaticCompletion()!=null,"提前取消场景保留一个尚未执行命令");
            String token=(String)begin.invoke(cancelled);
            check(Boolean.TRUE.equals(end.invoke(cancelled,token)),"ACK前也能一次请求取消，不要求界面保留token轮询");
            check(Boolean.TRUE.equals(end.invoke(cancelled,token)),"同一退出请求幂等受理");
            check(cancelled.enqueueResume()==null,"提前取消不立即放行旧队列");
            set(cancelled,"owner",Thread.currentThread());set(cancelled,"clientMovementOwned",true);
            java.lang.reflect.Method service=TaskRuntimeHost.class.getDeclaredMethod("serviceConfiguration");service.setAccessible(true);
            service.invoke(cancelled);
            check(get(cancelled,"configurationLease")!=null,"按键未释放时取消中的门闩保留");
            check(Boolean.FALSE.equals(ready.invoke(cancelled,token)),"取消中的租约不授予镜头配置");
            set(cancelled,"clientMovementOwned",false);service.invoke(cancelled);
            check(get(cancelled,"configurationLease")==null,"暂停且释放后服务端自动完成取消");
            check(((java.util.concurrent.atomic.AtomicReference<?>)get(cancelled,"commands")).get()==null,"取消时旧命令被清空而非执行");
            check(((org.betterautosteve.task.TaskRuntime)get(cancelled,"runtime")).phase()==org.betterautosteve.task.TaskRuntime.Phase.PAUSED,
                    "提前取消后任务仍暂停");
        } finally { cancelled.close(); }
    }
    /** 由真实TaskSession流程生成pending与回执，不直接改phase制造确认状态。 */
    private static void configurationConfirmation(Path instance,boolean fail,boolean pendingOnly) throws Exception {
        final org.betterautosteve.task.TaskRuntime runtime;
        ConfirmationPort port=new ConfirmationPort();runtime=new org.betterautosteve.task.TaskRuntime(port);
        runtime.start(plan(),port.configuration,"confirmation-task","episode",ExecutionPlan.Mode.ONE_RECIPE);
        for(int i=0;i<12 && runtime.phase()!=org.betterautosteve.task.TaskRuntime.Phase.READY;i++){runtime.tick();}
        check(runtime.phase()==org.betterautosteve.task.TaskRuntime.Phase.READY,"真实配置完整扫描后可取料");
        runtime.transfer(org.betterautosteve.task.TaskSession.Kind.TAKE,"in",1,port.source,port.bag);
        check(runtime.phase()==org.betterautosteve.task.TaskRuntime.Phase.WRITE_PENDING && port.moves==0,"真实TAKE先生成未派发pending");
        String before=String.valueOf(runtime.status().get("lastConfirmedResult"));
        port.writing.complete(null);
        if(!pendingOnly){
            runtime.tick();
            check(runtime.phase()==org.betterautosteve.task.TaskRuntime.Phase.WRITE_CONFIRMED && port.moves==1,
                    "pending成功后实际转移并产生独立确认Future");
            check(port.lastWrite.receipts.size()==1 && port.lastWrite.pendingIntent==null,"确认写含真实双端回执且无pending");
            check(before.equals(runtime.status().get("lastConfirmedResult")),"物理回执发生时尚不报告保存成功");
        }
        TaskRuntimeHost host=new TaskRuntimeHost(instance);
        try {
            // 仅替换Host端口连线，TaskRuntime状态完全由公开业务入口推进。
            set(host,"runtime",runtime);set(host,"publishedEpisode","episode");set(host,"episode","episode");
            set(host,"hostState","READY");set(host,"owner",Thread.currentThread());
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
            java.lang.reflect.Constructor<?> create=files.getDeclaredConstructor(Path.class,String.class);create.setAccessible(true);
            set(host,"ready",create.newInstance(instance,"world"));
            Map<String,Object> snapshot=new LinkedHashMap<String,Object>();snapshot.put("hostState","READY");
            snapshot.put("worldKey","world");snapshot.put("episode","episode");set(host,"published",snapshot);
            String token=host.beginConfiguration();check(token!=null,"确认期间配置接管可排队");
            java.lang.reflect.Method service=TaskRuntimeHost.class.getDeclaredMethod("serviceConfiguration");service.setAccessible(true);
            service.invoke(host);
            if(pendingOnly){
                check(runtime.phase()==org.betterautosteve.task.TaskRuntime.Phase.PAUSED && port.moves==0,
                        "真实pending文件已成功但配置接管不推进真实派发");
                check(port.lastWrite.pendingIntent!=null && port.lastWrite.receipts.isEmpty(),"pending仍完整保留用于核对");
            } else {
                check(runtime.phase()==org.betterautosteve.task.TaskRuntime.Phase.WRITE_CONFIRMED && !host.configurationReady(token),
                        "真实确认Future未完成继续等待且不授予配置镜头");
                if(fail){port.writing.completeExceptionally(new java.io.IOException("confirmation disk failure"));}
                else {port.writing.complete(null);}
                service.invoke(host);
                check(runtime.phase()==org.betterautosteve.task.TaskRuntime.Phase.PAUSED && port.moves==1,
                        "确认Future终结后安全暂停且不重发物理动作");
                check(fail==Boolean.TRUE.equals(get(runtime,"confirmedWritePending")),
                        "仅成功确认清除confirmedWritePending，异常保留恢复屏障");
                check(fail ? before.equals(runtime.status().get("lastConfirmedResult"))
                        : String.valueOf(runtime.status().get("lastConfirmedResult")).contains("已取料 1"),
                        "只有确认Future成功才推进用户可见结果");
            }
            check(host.configurationReady(token),"完成安全暂停与释放后门闩才就绪");
            check(host.enqueueResume()==null,"配置期间不能排队恢复或新动作");
            host.endConfiguration(token);service.invoke(host);
            if(fail || pendingOnly){
                runtime.resume("world");
                check(runtime.phase()==org.betterautosteve.task.TaskRuntime.Phase.BLOCKED,
                        "退出配置不能借恢复绕过失败确认或未派发pending");
            }
            check(port.moves==(pendingOnly?0:1),"整个配置流程未多派发动作");
        } finally {host.close();}
    }
    private static final class ConfirmationPort implements org.betterautosteve.task.TaskRuntime.Ports {
        final TaskConfiguration.Endpoint source=TaskConfiguration.Endpoint.block("world",0,0,1,0,"minecraft-chest",1,0,-1);
        final TaskConfiguration.Endpoint bag=TaskConfiguration.Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","vanilla-player",1,0);
        final TaskConfiguration configuration;
        final Map<String,org.betterautosteve.task.TaskRuntime.Slot> slots=new LinkedHashMap<String,org.betterautosteve.task.TaskRuntime.Slot>();
        java.util.concurrent.CompletableFuture<Void> writing;
        org.betterautosteve.task.TaskRuntimeStore.Envelope lastWrite;
        int moves;
        ConfirmationPort(){
            java.util.List<TaskConfiguration.Binding> bindings=new java.util.ArrayList<TaskConfiguration.Binding>();
            TaskConfiguration.Endpoint station=TaskConfiguration.Endpoint.block("world",0,1,1,0,"minecraft-chest",1,0,-1);
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,source));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,source));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,station));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.OUTPUT,station));
            put(source,"in",2);put(station,null,0);
            for(int i=0;i<36;i++){
                TaskConfiguration.Endpoint endpoint=TaskConfiguration.Endpoint.player("world",0,bag.playerUuid,"vanilla-player",1,i);
                bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,endpoint));put(endpoint,null,0);
            }
            configuration=new TaskConfiguration("world",1,bindings);
        }
        public org.betterautosteve.task.TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint){return slots.get(endpoint.physicalSlotId());}
        public java.util.concurrent.Future<Void> write(org.betterautosteve.task.TaskRuntimeStore.Envelope envelope){
            lastWrite=envelope;writing=new java.util.concurrent.CompletableFuture<Void>();return writing;
        }
        public org.betterautosteve.task.TransferReceipt execute(org.betterautosteve.task.TransferIntent intent,String episode,long sequence){
            moves++;put(intent.source,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter);
            put(intent.target,intent.item,intent.targetExpectedAfter);
            return new org.betterautosteve.task.TransferReceipt(intent,episode,sequence,
                    read(intent.source).item,read(intent.source).count,read(intent.target).item,read(intent.target).count);
        }
        void put(TaskConfiguration.Endpoint endpoint,String item,long count){
            slots.put(endpoint.physicalSlotId(),new org.betterautosteve.task.TaskRuntime.Slot(endpoint,item,count,64,64));
        }
    }
    private static Object get(Object object,String name) throws Exception {
        java.lang.reflect.Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(object);
    }
    private static void savedWriteVisibility(Path base,Path instance) throws Exception {
        Path save = Files.createDirectory(base.resolve("save")).toRealPath();
        Files.createDirectories(save.resolve("data/gtnhwalking"));
        Class<?> destinationType = Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
        java.lang.reflect.Constructor<?> destinationConstructor = destinationType.getDeclaredConstructor(Path.class,String.class);
        destinationConstructor.setAccessible(true); Object destination = destinationConstructor.newInstance(save,"world");
        org.betterautosteve.task.TaskRuntimeStore.Envelope envelope = new org.betterautosteve.task.TaskRuntimeStore.Envelope(
                new org.betterautosteve.task.TaskSession(plan(),"task","world").checkpoint(),configuration(),null,
                Collections.<org.betterautosteve.task.TransferReceipt>emptyList());
        Class<?> writerType = Class.forName("org.betterautosteve.client.TaskRuntimeHost$WriteFile");
        java.lang.reflect.Constructor<?> writerConstructor = writerType.getDeclaredConstructor(destinationType,org.betterautosteve.task.TaskRuntimeStore.Envelope.class);
        writerConstructor.setAccessible(true);
        ((java.util.concurrent.Callable<?>)writerConstructor.newInstance(destination,envelope)).call();
        java.lang.reflect.Field savedField = destinationType.getDeclaredField("saved"); savedField.setAccessible(true);
        check(savedField.get(destination) == envelope,"写成功发布最新可恢复存档");
        check(java.lang.reflect.Modifier.isVolatile(savedField.getModifiers()),"存档DTO在worker与server间安全可见");
        TaskRuntimeHost host = new TaskRuntimeHost(instance);
        try {
            set(host,"ready",destination);
            java.lang.reflect.Method publish = TaskRuntimeHost.class.getDeclaredMethod("publish",Object.class); publish.setAccessible(true); publish.invoke(host,new Object[]{null});
            check(Boolean.TRUE.equals(host.snapshot().get("savedTaskPresent")),"新写存档反映在Host快照");
        } finally { host.close(); }
        Files.delete(save.resolve("data/gtnhwalking/task-runtime.json")); Files.createDirectory(save.resolve("data/gtnhwalking/task-runtime.json"));
        org.betterautosteve.task.TaskRuntimeStore.Envelope failedEnvelope = new org.betterautosteve.task.TaskRuntimeStore.Envelope(
                new org.betterautosteve.task.TaskSession(plan(),"other-task","world").checkpoint(),configuration(),null,
                Collections.<org.betterautosteve.task.TransferReceipt>emptyList());
        try { ((java.util.concurrent.Callable<?>)writerConstructor.newInstance(destination,failedEnvelope)).call(); throw new AssertionError("写失败不可发布新DTO"); }
        catch (java.io.IOException expected) { check(savedField.get(destination) == envelope,"失败写保留已成功存档DTO"); }
    }
    private static ExecutionPlan plan() {
        return ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","out",1,1,
                Collections.singletonMap("in",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
    }
    private static String repeat(char value,int count){
        char[] characters=new char[count];java.util.Arrays.fill(characters,value);return new String(characters);
    }
    private static TaskConfiguration configuration() {
        return new TaskConfiguration("world",1,Collections.singletonList(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,
                TaskConfiguration.Endpoint.block("world",0,0,1,0,"minecraft-chest",1,0,-1))));
    }
    private static void set(Object object,String name,Object value) throws Exception {
        java.lang.reflect.Field field = object.getClass().getDeclaredField(name); field.setAccessible(true); field.set(object,value);
    }
    private static org.betterautosteve.task.TaskRuntime pausedFeedbackTask(){
        org.betterautosteve.task.TaskRuntime runtime=new org.betterautosteve.task.TaskRuntime(new org.betterautosteve.task.TaskRuntime.Ports(){
            public org.betterautosteve.task.TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint){throw new AssertionError("上下文恢复不得扫描库存");}
            public java.util.concurrent.Future<Void> write(org.betterautosteve.task.TaskRuntimeStore.Envelope envelope){throw new AssertionError("本夹具无在途文件，不应新写动作");}
            public org.betterautosteve.task.TransferReceipt execute(org.betterautosteve.task.TransferIntent intent,String episode,long sequence){throw new AssertionError("恢复入口不得派发动作");}
        });
        java.util.List<TaskConfiguration.Binding> bindings=new java.util.ArrayList<TaskConfiguration.Binding>(configuration().bindings);
        for(TaskConfiguration.Role role:new TaskConfiguration.Role[]{TaskConfiguration.Role.INPUT,TaskConfiguration.Role.OUTPUT,TaskConfiguration.Role.DEPOSIT}){
            bindings.add(new TaskConfiguration.Binding(0,role,TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-chest",1,role.ordinal(),-1)));
        }
        for(int slot=0;slot<36;slot++){bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,
                TaskConfiguration.Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot)));}
        runtime.start(plan(),new TaskConfiguration("world",1,bindings),"feedback-task","episode",ExecutionPlan.Mode.ONE_RECIPE);
        return runtime;
    }
    public static final class WalkingPlayer {
        public int dimension;
        public double posX=0.5,posY=4,posZ=0.5;
        public final WalkingReachFixture worldObj=new WalkingReachFixture(4096,4,-8192);
        public final WalkingReachFixture theItemInWorldManager=worldObj;
        public float getEyeHeight(){return 1.62F;}
    }
    public static final class FeedbackPlayer {
        public final Object worldObj=new Object();public final FeedbackContainer inventoryContainer=new FeedbackContainer();
        public Object openContainer=inventoryContainer;public final FeedbackInventory inventory=new FeedbackInventory();
    }
    public static final class FeedbackContainer {public int dragEvent;public final java.util.Set<Object> dragSlots=new java.util.HashSet<Object>();}
    public static final class FeedbackInventory {public Object itemStack;}
    private static void check(boolean value,String message) { assertions++; if (!value) { throw new AssertionError(message); } }
}
