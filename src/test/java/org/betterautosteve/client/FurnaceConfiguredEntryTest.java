package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 炉配置进入独立库存物流入口，真实Host身份未就绪仍拒绝；未访问游戏或已有验收存档。 */
public final class FurnaceConfiguredEntryTest {
    private static int checks;
    private FurnaceConfiguredEntryTest() {}
    public static void main(String[] args)throws Exception {
        StationBindings bindings=bindings(); bindings.executionConfiguration();
        Map<String,Object> state=new LinkedHashMap<String,Object>();
        state.put("hostState","READY");state.put("configurationToken",null);state.put("savedTaskPresent",false);
        state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid",bindings.playerUuid);state.put("dimension",0);
        Map<String,Object> runtime=new LinkedHashMap<String,Object>();runtime.put("taskId",null);state.put("runtime",runtime);
        check(TaskControlClient.startReason(bindings,state,true).isEmpty(),"完整炉配置可显式开始物流，不要求机器状态模型");
        Map<String,Object> expected=new LinkedHashMap<String,Object>();
        expected.put("source","ACTIVE");expected.put("phase","READY");expected.put("sessionState","READY");expected.put("bindingRevision",bindings.revision);
        state.put("taskRecovery",expected);
        check(TaskControlClient.continuationReason(bindings,state,expected,true).isEmpty(),"同身份显式继续独立物流，不借工作台许可");
        Path directory=Files.createTempDirectory(Paths.get("build"),"test-instance-furnace-entry-");
        Files.createFile(directory.resolve(".gtnhwalking-test-instance"));
        try(TaskRuntimeHost host=new TaskRuntimeHost(directory)){
            reject(()->host.enqueueConfiguredStart(bindings));
            reject(()->host.enqueueConfiguredContinuation(bindings,expected));
            Field commands=TaskRuntimeHost.class.getDeclaredField("commands");commands.setAccessible(true);
            check(((java.util.concurrent.atomic.AtomicReference<?>)commands.get(host)).get()==null,"拒绝之前未入队任务命令");
            Field pending=TaskRuntimeHost.class.getDeclaredField("configuredStartPending");pending.setAccessible(true);
            check(pending.get(host)==null,"身份未就绪未创建待授权任务");
        }
        System.out.println("FurnaceConfiguredEntryTest: "+checks+" checks passed");
    }
    private static StationBindings bindings(){
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",1,1,
                Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(node),Collections.singletonList(0));
        StationBindings bindings=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0)
                .putFurnace(FurnaceSelection.fromCapturedPlan(plan),TaskConfiguration.Endpoint.block("world",0,1,4,3,"minecraft-furnace",1,0,-1));
        ConfigurationDraft.Marker chest=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,2,4,3,1);
        return bindings.replaceSlots(0,TaskConfiguration.Role.SOURCE,chest,Collections.singletonList(0))
                .replaceSlots(0,TaskConfiguration.Role.DEPOSIT,chest,Collections.singletonList(0));
    }
    private interface Action {void run();}
    private static void reject(Action action){
        try{action.run();throw new AssertionError("未就绪Host不得接受新任务");}
        catch(IllegalArgumentException|IllegalStateException expected){check(expected.getMessage()!=null&&!expected.getMessage().contains("机器执行尚未开放"),"Host按真实身份或恢复摘要拒绝，不依赖旧加工状态门");}
    }
    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
}
