package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 树入口只接受当前世界和预览，不依赖详情面板。 */
public final class TaskControlReviewContextTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        int[] attempts={0};
        TaskControlClient client=new TaskControlClient(null,null,()->true,
                (screen,id)->{attempts[0]++;throw new IllegalArgumentException("无法读取");});
        Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid","player");state.put("dimension",0);
        java.util.List<Object> previousContext=java.util.Arrays.asList("world","episode","player",0);
        state.put("episode","other-episode");
        boolean stale=false;
        try{
            TaskControlClient.captureForAction(false,state,previousContext,true,
                    (screen,id)->{throw new AssertionError("不得读取旧世界的树");},new Screen(),null,()->null,command->{});
        }catch(IllegalStateException changed){stale=changed.getMessage().contains("世界");}
        check(stale,"范围栏移除后，换世界仍拒绝过期按钮");
        Screen tree=new Screen();
        set(client,"entryScreen",tree);
        state.put("hostState","READY");
        client.refreshPreview(state);client.rememberSaved(null,"");client.refreshPreview(state);
        check(attempts[0]==1,"后台重复刷新和清空保存配置不重复捕获同一失败树");
        tree.math.items=new Object();client.refreshPreview(state);
        check(attempts[0]==2,"替换树内容后立即重读");
        state.put("episode","next");client.refreshPreview(state);
        check(attempts[0]==3,"同屏幕换世界后立即重读");
        Screen previewScreen=new Screen();int[] strictAttempts={0},snapshotAttempts={0};
        TaskControlClient previewClient=new TaskControlClient(null,null,()->true,
                (screen,id)->{strictAttempts[0]++;return plan(id,"plate");});
        set(previewClient,"entryScreen",previewScreen);
        ConfigurationClient.TreeSavedLoadGate savedRead=new ConfigurationClient.TreeSavedLoadGate();
        check(savedRead.begin(previewScreen,previewScreen.math,previewScreen.math.items,state,0),"当前配置尚在读取");
        previewClient.setSavedReadGate(savedRead);
        previewClient.setSnapshotCapture((screen,id)->{snapshotAttempts[0]++;throw new IllegalStateException("模拟快照失效");});
        SerialRoute previous=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,
                Collections.singletonList(SerialRoute.Node.craft("old-step",0,1,null)));
        set(previewClient,"serialRoute",previous);set(previewClient,"serialPlan",plan("old","ingot"));
        set(previewClient,"serialTreeScope","old-group");set(previewClient,"serialContext","old-context");
        set(previewClient,"serialLoading",java.util.concurrent.CompletableFuture.completedFuture(previous));
        set(previewClient,"serialError","旧树错误");
        previewClient.resetEntry(previewScreen);
        check(get(previewClient,"serialRoute")==null&&get(previewClient,"serialLoading")==null
                &&"".equals(get(previewClient,"serialError")),"新树首帧先清除旧路线、待处理回调和错误");
        set(previewClient,"serialRoute",previous);set(previewClient,"serialPlan",plan("old","ingot"));
        set(previewClient,"serialTreeScope","old-group");set(previewClient,"serialContext","old-context");
        set(previewClient,"serialLoading",java.util.concurrent.CompletableFuture.completedFuture(previous));
        previewClient.rememberSaved(null,"");
        previewClient.refreshPreview(state);
        previewClient.refreshPreview(state);
        check(get(previewClient,"serialRoute")==null&&get(previewClient,"serialPlan")==null
                &&get(previewClient,"serialTreeScope")==null&&get(previewClient,"serialLoading")==null
                &&"".equals(get(previewClient,"serialContext")),"上一树仅有串行配置时，读新树期间不展示旧步骤或接收旧回调");
        check(snapshotAttempts[0]==0&&strictAttempts[0]==0&&get(previewClient,"treePlan")==null,
                "恢复配置期间不抢跑空配置预览和严格解析");
        savedRead.completed();
        previewClient.refreshPreview(state);
        check(snapshotAttempts[0]==1,"未找到配置也要恢复预览并尝试读取快照");
        savedRead.reset();savedRead.begin(previewScreen,previewScreen.math,previewScreen.math.items,state,0);
        state.put("episode","new-world");previewClient.refreshPreview(state);
        check(snapshotAttempts[0]==2,"前一世界的读取不能阻止当前树预览");
        savedRead.reset();savedRead.begin(previewScreen,previewScreen.math,previewScreen.math.items,state,0);
        TaskControlClient running=new TaskControlClient(null,null,()->true,(screen,id)->plan(id,"plate"));
        running.setSavedReadGate(savedRead);set(running,"entryScreen",previewScreen);set(running,"serialRoute",previous);
        state.put("serialRouteRunning",true);running.refreshPreview(state);
        check(get(running,"serialRoute")==previous&&!Boolean.TRUE.equals(get(running,"waitingForSavedRead")),
                "真实任务执行中仍可使用停止路径，不等待新配置读取");
        System.out.println("TaskControlReviewContextTest: "+checks+" checks");
    }
    private static final class Screen { final MathState math=new MathState(); }
    private static final class MathState { Object items=new Object(); }
    private static ExecutionPlan plan(String snapshot,String output){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe",output,1,1,Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyList(),true);
        return ExecutionPlan.compile(snapshot,Collections.singletonList(recipe),Collections.singletonList(0));
    }
    private static Object get(Object target,String name)throws Exception {Field field=TaskControlClient.class.getDeclaredField(name);field.setAccessible(true);return field.get(target);}
    private static void set(Object target,String name,Object value)throws Exception {Field field=TaskControlClient.class.getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
