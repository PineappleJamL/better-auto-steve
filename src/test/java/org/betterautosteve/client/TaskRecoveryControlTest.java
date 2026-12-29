package org.betterautosteve.client;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TaskRecoveryControlTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Class<?> type=Class.forName("org.betterautosteve.client.TaskControlClient");
        Method recovery=type.getDeclaredMethod("recoveryReason",Map.class,Map.class,boolean.class);recovery.setAccessible(true);
        Method continuation=type.getDeclaredMethod("continuationReason",StationBindings.class,Map.class,Map.class,boolean.class);continuation.setAccessible(true);
        Map<String,Object> task=new LinkedHashMap<String,Object>();
        task.put("taskId","original");task.put("generation",2L);task.put("source","PERSISTED");task.put("phase","PERSISTED");task.put("sessionState","PRECHECK");
        Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("hostState","READY");state.put("taskRecovery",task);
        check(reason(recovery,state,task,true).isEmpty(),"已验证持久任务可显式恢复核对，不依赖站点候选");
        check(!reason(recovery,state,task,false).isEmpty(),"镜头未退出拒绝恢复");
        state.put("configurationToken","closing");check(!reason(recovery,state,task,true).isEmpty(),"服务端租约closing仍阻止恢复");state.remove("configurationToken");
        Map<String,Object> stale=new LinkedHashMap<String,Object>(task);stale.put("generation",1L);
        check(reason(recovery,state,stale,true).contains("变化"),"旧菜单代次不能跟随新任务自动授权");
        check(!reason(recovery,state,Collections.emptyMap(),true).isEmpty(),"无任务不能伪造恢复");
        task.put("source","ACTIVE");task.put("phase","READY");task.put("sessionState","READY");
        check(!reason(recovery,state,task,true).isEmpty(),"运行中不再restore或resume");
        check(String.valueOf(continuation.invoke(null,null,state,task,true)).contains("配置"),"READY仍需显式恢复匹配布局候选");
        task.put("phase","SCANNING");
        check(!String.valueOf(continuation.invoke(null,null,state,task,true)).isEmpty(),"扫描中不能继续加工");
        task.put("phase","BLOCKED");task.put("sessionState","PRECHECK");
        check(!reason(recovery,state,task,true).isEmpty(),"停止状态须先显式暂停，不把停止直接变运行");
        check(!String.valueOf(continuation.invoke(null,null,state,task,true)).isEmpty(),"缺料停止不能启动自动链");
        task.put("phase","PAUSED");task.put("sessionState","PAUSED");
        check(reason(recovery,state,task,true).isEmpty(),"暂停同任务可显式重扫");
        task.put("source","PERSISTED");task.put("sessionState","COMPLETED");
        check(!reason(recovery,state,task,true).isEmpty(),"已完成持久任务保留结果但不能重复恢复");
        task.put("source","ACTIVE");task.put("phase","READY");task.put("sessionState","READY");
        state.put("runtime",Collections.singletonMap("automaticWorkbench",true));
        check(String.valueOf(continuation.invoke(null,null,state,task,true)).contains("已在"),"自动链运行时不能误显等待再次继续");
        state.put("runtime",Collections.singletonMap("automaticCompletion",true));
        check(String.valueOf(continuation.invoke(null,null,state,task,true)).contains("已在"),"自动存放许可也不能重复授予工作台继续");
        state.put("runtime",Collections.emptyMap());task.put("phase","PAUSED");
        task.put("sessionState","NEEDS_CONFIRMATION");check(!reason(recovery,state,task,true).isEmpty(),"不明状态不靠菜单绕过确认");
        state.put("hostState","BLOCKED");check(!reason(recovery,state,task,true).isEmpty(),"Host失效禁恢复");
        System.out.println("TaskRecoveryControlTest: "+checks+" checks");
    }
    private static String reason(Method method,Map<String,Object> state,Map<String,Object> expected,boolean closed)throws Exception{return String.valueOf(method.invoke(null,state,expected,closed));}
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
