package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** 自动加载只发布当前原树的纯配置；没有配置租约、库存或游戏输入替身。 */
public final class TreeSavedConfigurationAutoloadTest {
    private static int checks;
    private TreeSavedConfigurationAutoloadTest() { }
    public static void main(String[] args)throws Exception {
        ConfigurationClient.TreeSavedLoadGate gate=new ConfigurationClient.TreeSavedLoadGate();
        Object screen=new Object(),math=new Object(),items=new Object();Map<String,Object> state=state("episode","WAITING_WORLD");
        check(!gate.begin(screen,math,items,state,0),"世界尚未就绪不消费树加载机会");
        state.put("hostState","READY");
        check(gate.begin(screen,math,items,state,0),"同一早到树在世界就绪后自动加载");
        check(gate.configurationReadPending(),"配置入口须等待本树保存配置读取完成");
        check(gate.current(screen,math,items,state),"当前读取可发布纯配置");
        check(!gate.current(new Object(),math,items,state),"旧屏幕迟到结果不能发布");
        check(!gate.current(screen,math,new Object(),state),"items被替换后迟到结果不能发布");
        check(!gate.current(screen,math,items,state("other-episode","READY")),"跨代次迟到结果不能发布");
        check(!gate.begin(screen,math,items,state,1),"读取在途不逐tick重复提交文件请求");
        gate.failed(1);
        check(!gate.begin(screen,math,items,state,1000000000L),"失败后不在下一tick重复读取");
        check(gate.begin(screen,math,items,state,1000000001L),"捕获临时失败不永久标成已加载");
        gate.completed();
        check(!gate.configurationReadPending(),"读取结果发布后允许进入配置");
        check(gate.loaded(screen,math,items,state)&&!gate.loaded(screen,math,new Object(),state)
                &&!gate.loaded(screen,math,items,state("other-episode","READY")),"仅同一树和代次可跳过展示重复核验");
        check(!gate.begin(screen,math,items,state,9000000000L),"同树成功或确无配置结果不轮询磁盘");
        gate.reset();
        check(gate.begin(screen,math,items,state,9000000001L),"保存配置异步发布后重新捕获当前任务树");
        gate.completed();
        check(gate.begin(screen,math,new Object(),state,9000000000L),"原生items身份改变后重新匹配");
        gate.completed();
        Map<String,Object> next=state("next-episode","READY");
        check(gate.begin(screen,math,items,next,9000000000L),"同screen重进世界须加载新episode配置");
        gate.completed();next.put("worldKey","another-world");
        check(gate.begin(screen,math,items,next,9000000000L),"世界身份不同不得沿用上次加载完成标记");
        gate.failed(0);check(gate.begin(screen,math,items,next,1000000000L),"第二次有界重试");
        gate.failed(1000000000L);check(!gate.begin(screen,math,items,next,2000000000L),"第二次失败后退避两秒，不每tick读取");
        check(gate.begin(screen,math,items,next,3000000000L),"第三次退避结束自动重试");
        gate.failed(3000000000L);check(gate.begin(screen,math,items,next,7000000000L),"第三次失败后四秒继续重试");
        gate.failed(7000000000L);check(!gate.begin(screen,math,items,next,14000000000L),"持续失败封顶八秒退避");
        check(gate.begin(screen,math,items,next,15000000000L),"同树问题解除后仍可自动恢复，不永久停试");
        gate.failed(15000000000L);check(gate.begin(new Object(),math,items,next,15000000001L),"换树立即重置退避，无需进入配置页");
        transientContextLoss(screen,math,items);
        persistedConfiguration();
        configurationProjectionRead();
        strictRouteFallbackAfterProjectionMismatch();
        projectedBindingsRequireStrictCurrentTree();
        System.out.println("TreeSavedConfigurationAutoloadTest: "+checks+" checks passed");
    }
    private static void transientContextLoss(Object screen,Object math,Object items){
        ConfigurationClient.TreeSavedLoadGate gate=new ConfigurationClient.TreeSavedLoadGate();
        Map<String,Object> ready=state("same-episode","READY");
        check(gate.begin(screen,math,items,ready,0),"当前树首次读取配置");gate.completed();
        Map<String,Object> unavailable=new HashMap<String,Object>(ready);unavailable.remove("playerUuid");unavailable.remove("dimension");
        gate.observeContext(unavailable);
        check(!gate.begin(screen,math,items,unavailable,1),"身份缺失期间不读取配置");
        check(gate.begin(screen,math,items,ready,2),"按钮候选被身份缺失清空后，同原树同代次自动重载");
        gate.observeContext(state("same-episode","CONTEXT_RECOVERY"));
        check(!gate.current(screen,math,items,ready),"短暂失去就绪状态后同身份迟到结果也不能发布");
        check(gate.begin(screen,math,items,ready,3),"恢复READY后重新严格匹配，不要求换树或进入编辑页");gate.completed();
        check(!gate.begin(screen,math,items,ready,4),"重载成功后仍不逐tick读取磁盘");
    }
    private static void persistedConfiguration()throws Exception {
        Path folder=Files.createTempDirectory("walking-tree-autoload-");
        StationBindings stored=StationLogisticsEntryTest.bindings(1,true);
        StationBindings.write(folder,stored);
        StationBindings expected=StationBindings.empty(stored.plan,"world","after-restart",stored.playerUuid,stored.dimension);
        StationBindings.Latest loaded=ConfigurationClient.readSavedConfiguration(folder,expected,Collections.emptyList(),
                Collections.singletonList(FurnaceSelection.fromCapturedPlan(stored.plan)),Collections.emptyList());
        check(loaded!=null&&"after-restart".equals(loaded.bindings.episode),"磁盘纯配置自动绑定重启后的代次");
        check(loaded.bindings.plan==stored.plan&&loaded.bindings.revision==stored.revision,"自动加载保原路线和修订");
        Map<String,Object> ready=state("after-restart","READY");ready.put("playerUuid",stored.playerUuid);ready.put("dimension",stored.dimension);
        check(TaskControlClient.directReason(loaded.bindings,stored.plan,ready,true,"").isEmpty(),"自动发布配置即可直接开始，不需要打开编辑页");
    }
    private static void configurationProjectionRead()throws Exception {
        Path folder=Files.createTempDirectory("walking-config-projection-");
        String player="00000000-0000-0000-0000-000000000001";
        String recipe="{\"key\":\"furnace\"}";
        ExecutionPlan strict=ExecutionPlan.compile("strict",Collections.singletonList(new ExecutionPlan.Node(0,recipe,"cooked",3,2,
                Collections.singletonMap("raw",4L),Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
        ExecutionPlan projection=ExecutionPlan.compile("configuration",Collections.singletonList(new ExecutionPlan.Node(0,recipe,"cooked",3,1,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0))
                .asConfigurationOnly(repeat('b',64));
        ConfigurationDraft.Marker source=new ConfigurationDraft.Marker(ConfigurationDraft.Role.SOURCE,-1,0,1,4,2,5);
        StationBindings saved=StationBindings.empty(projection,"world","episode",player,0)
                .replaceSlots(0,TaskConfiguration.Role.SOURCE,source,Collections.singletonList(0));
        String scope="nei-group:00000000-0000-0000-0000-000000000001";
        StationBindings.write(folder,saved,scope);
        StationBindings.Latest snapshotRead=StationBindings.readLatest(folder,projection,"world","after-restart",player,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),scope);
        check(snapshotRead!=null&&snapshotRead.treeMatched&&snapshotRead.bindings.bindings.size()==1,
                "同一配置树快照重开后保留已配置来源槽");
        NeiPlanAdapter.RouteSelections reopened=NeiPlanAdapter.RouteSelections.configurationPlan(snapshotRead.bindings.plan,
                snapshotRead.bindings.configurationWorkbenchChoices(),snapshotRead.bindings.configurationMachineChoices());
        check(reopened.plan.configurationOnly&&reopened.plan==snapshotRead.bindings.plan,
                "从配置快照恢复的槽位绑定可重新进入同一配置流程");
        StationBindings.Latest strictRead=StationBindings.readLatest(folder,strict,"world","after-restart",player,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),scope);
        check(strictRead!=null&&!strictRead.treeMatched&&strictRead.bindings.bindings.isEmpty(),
                "配置投影与严格配方数量不同，读取结果明确标记为树身份未匹配");
    }
    private static void strictRouteFallbackAfterProjectionMismatch()throws Exception {
        Path folder=Files.createTempDirectory("walking-strict-route-fallback-");
        StationBindings stored=StationLogisticsEntryTest.bindings(1,true);
        ExecutionPlan.Node recipe=stored.plan.treeSteps.get(0).node;
        RecipeTreeSnapshot snapshot=new RecipeTreeSnapshot("reopened",Collections.singletonList(0),java.util.Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.singletonList(1),recipe.target,false,recipe.recipeKey,null,recipe.output),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),0,false,null,"raw",null)));
        check(snapshot.matchesConfigurationTree(stored.plan),"含零量展示槽的树仍能确认已有严格路线身份");
        StationBindings.write(folder,stored,"nei-group:00000000-0000-0000-0000-000000000001");
        ExecutionPlan projection=snapshot.configurationProjection();
        StationBindings.Latest projected=StationBindings.readLatest(folder,projection,"world","after-restart",
                stored.playerUuid,stored.dimension,Collections.emptyList(),Collections.singletonList(
                        FurnaceSelection.fromCapturedPlan(stored.plan)),Collections.emptyList(),
                "nei-group:00000000-0000-0000-0000-000000000001");
        check(projected!=null&&!projected.treeMatched&&projected.bindings.bindings.isEmpty(),
                "配置投影不兼容旧严格计划时不误恢复旧端点授权");
        StationBindings.Latest strict=StationBindings.readLatest(folder,stored.plan,"world","after-restart",
                stored.playerUuid,stored.dimension,Collections.emptyList(),Collections.singletonList(
                        FurnaceSelection.fromCapturedPlan(stored.plan)),Collections.emptyList(),
                "nei-group:00000000-0000-0000-0000-000000000001");
        check(strict!=null&&strict.treeMatched&&strict.bindings.bindings.size()==stored.bindings.size(),
                "严格回退读取恢复已有路线的物理端点配置");
        Map<String,Object> state=state("after-restart","READY");
        state.put("playerUuid",strict.bindings.playerUuid);
        state.put("dimension",strict.bindings.dimension);
        check(TaskControlClient.directReason(strict.bindings,stored.plan,state,true,"").isEmpty(),
                "恢复的有效严格路线仍通过任务启动检查");
    }
    private static void projectedBindingsRequireStrictCurrentTree()throws Exception {
        StationBindings strict=StationLogisticsEntryTest.bindings(1,true);
        ExecutionPlan projection=strict.plan.asConfigurationOnly(repeat('c',64));
        StationBindings savedProjection=strict.forCurrentTarget(projection);
        Map<String,Object> state=state("episode", "READY");
        state.put("playerUuid",strict.playerUuid);state.put("dimension",strict.dimension);
        check(!TaskControlClient.directReason(savedProjection,projection,state,true,"").isEmpty(),
                "仅配置计划仍不能启动");
        check(TaskControlClient.directReason(savedProjection,strict.plan,state,true,"").isEmpty(),
                "严格捕获与保存配置拓扑相同时允许复用已保存绑定");
        ExecutionPlan changed=ExecutionPlan.compile("changed",Collections.singletonList(new ExecutionPlan.Node(0,
                "different-recipe","product",1,1,Collections.singletonMap("raw",1L),Collections.emptyMap(),
                Collections.emptyList(),true)),Collections.singletonList(0));
        check(!TaskControlClient.directReason(savedProjection,changed,state,true,"").isEmpty(),
                "配置投影不能映射到不同配方的严格树");
        state.put("unconfirmedTaskAction",Boolean.TRUE);
        check(TaskControlClient.directReason(savedProjection,strict.plan,state,true,"").contains("未知搬运"),
                "严格映射不能绕过未知搬运保护");
        state.remove("unconfirmedTaskAction");state.put("retiredTaskUnconfirmed",Boolean.TRUE);
        check(TaskControlClient.directReason(savedProjection,strict.plan,state,true,"").contains("尚未持久确认"),
                "严格映射不能绕过旧任务持久确认保护");
        state.remove("retiredTaskUnconfirmed");
        Map<String,Object> recovery=new HashMap<String,Object>();recovery.put("sessionState","NEEDS_CONFIRMATION");
        state.put("taskRecovery",recovery);
        check(TaskControlClient.directReason(savedProjection,strict.plan,state,true,"").contains("未知搬运"),
                "严格映射不能绕过任务恢复确认保护");
    }
    private static String repeat(char value,int count){char[] result=new char[count];java.util.Arrays.fill(result,value);return new String(result);}
    private static Map<String,Object> state(String episode,String host){Map<String,Object> result=new HashMap<String,Object>();result.put("worldKey","world");result.put("episode",episode);result.put("playerUuid","00000000-0000-0000-0000-000000000001");result.put("dimension",0);result.put("hostState",host);return result;}
    private static void check(boolean value,String why){if(!value){throw new AssertionError(why);}checks++;}
}
