package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class TaskRuntimeContinuationTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        TaskRuntimeWorkbenchTest.Fake port=new TaskRuntimeWorkbenchTest.Fake();
        TaskRuntime runtime=TaskRuntimeWorkbenchTest.loaded(port,5);
        TaskConfiguration configuration=config();ExecutionPlan candidate=plan("new-snapshot","recipe",5);
        Map<String,Object> before=runtime.status();
        verify(runtime,candidate,configuration);
        check(runtime.status().equals(before),"验证新快照的等价冻结路线不修改任务、进度或自动授权");
        Map<String,Object> summary=summary(runtime);
        check(summary.size()==11&&summary.get("taskId").equals("task")&&summary.get("snapshotId").equals("snap"),"摘要来自已有任务，不使用候选快照");
        check(((Number)summary.get("bindingRevision")).longValue()==1&&((Number)summary.get("confirmedRuns")).longValue()==0
                &&((Number)summary.get("totalRuns")).longValue()==5&&((Number)summary.get("target")).longValue()==5,"摘要包含原修订及确认进度和完整目标");
        try{summary.clear();throw new AssertionError("摘要可变");}catch(UnsupportedOperationException expected){checks++;}
        check(summary(new TaskRuntime(new TaskRuntimeWorkbenchTest.Fake())).isEmpty(),"空Runtime没有虚构任务摘要");
        reject(()->verify(runtime,plan("different","recipe",6),configuration),"不能改变原目标");
        reject(()->verify(runtime,plan("different","other-recipe",5),configuration),"不能替换原配方");
        reject(()->verify(runtime,variant("other-output",5,1,2,Collections.<String,Long>emptyMap()),configuration),"不能替换产物身份");
        reject(()->verify(runtime,variant("plate",5,2,2,Collections.<String,Long>emptyMap()),configuration),"不能替换单份产率");
        reject(()->verify(runtime,variant("plate",5,1,3,Collections.<String,Long>emptyMap()),configuration),"不能替换原材料数量");
        reject(()->verify(runtime,variant("plate",5,1,2,Collections.singletonMap("tool",1L)),configuration),"不能新增或删减返还要求");
        reject(()->verify(runtime,null,configuration),"空路线不能继续");
        reject(()->verify(runtime,candidate,new TaskConfiguration("world",2,configuration.bindings)),"配置修订必须相同");
        List<TaskConfiguration.Binding> changed=new ArrayList<TaskConfiguration.Binding>(configuration.bindings);
        changed.set(0,new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,TaskConfiguration.Endpoint.block("world",0,3,4,0,"minecraft-chest",1,0,-1)));
        reject(()->verify(runtime,candidate,new TaskConfiguration("world",1,changed)),"用户选槽范围不能覆盖已有任务");
        check(runtime.status().equals(before),"不匹配候选拒绝后原任务保持不变");
        authorize(runtime);check(Boolean.TRUE.equals(runtime.status().get("automaticWorkbench")),"原授权可明确启用");
        reject(()->verify(runtime,candidate,configuration),"自动链已运行时不能用同代次旧点击再次授权");
        runtime.pause();check(!Boolean.TRUE.equals(runtime.status().get("automaticWorkbench")),"暂停撤销自动许可");
        check("PAUSED".equals(summary(runtime).get("phase"))&&"PAUSED".equals(summary(runtime).get("sessionState")),"摘要显示真实暂停状态");
        reject(()->verify(runtime,candidate,configuration),"暂停时不能继续自动执行");
        runtime.resume("world");
        reject(()->verify(runtime,candidate,configuration),"恢复开始扫描但未完整新读时不能继续");
        TaskRuntimeWorkbenchTest.scan(runtime);verify(runtime,candidate,configuration);
        check(!Boolean.TRUE.equals(runtime.status().get("automaticWorkbench")),"扫描READY不会继承或自行创建自动许可");

        TaskRuntimeWorkbenchTest.Fake pendingPort=new TaskRuntimeWorkbenchTest.Fake();
        TaskRuntime pending=TaskRuntimeWorkbenchTest.loaded(pendingPort,5);TaskRuntimeWorkbenchTest.craft(pending,5);
        reject(()->verify(pending,candidate,configuration),"pending写在途不能继续");
        TaskRuntimeStore.Envelope savedPending=pendingPort.writes.get(2);
        pendingPort.complete();pending.tick();
        reject(()->verify(pending,candidate,configuration),"确认写在途不能继续");
        TaskRuntimeStore.Envelope confirmed=pendingPort.writes.get(3);
        pendingPort.complete();pending.tick();TaskRuntimeWorkbenchTest.scan(pending);
        TaskRuntimeWorkbenchTest.Fake restoredPort=copy(pendingPort);TaskRuntime restored=new TaskRuntime(restoredPort);
        restored.restore(confirmed,"world","restart",ExecutionPlan.Mode.ONE_RECIPE);
        reject(()->verify(restored,candidate,configuration),"历史恢复未新扫前不能继续");
        TaskRuntimeWorkbenchTest.scan(restored);verify(restored,candidate,configuration);
        check(restoredPort.crafts==0&&!Boolean.TRUE.equals(restored.status().get("automaticWorkbench")),"已加工历史核对不重发且不自动授权");
        authorize(restored);check(Boolean.TRUE.equals(restored.status().get("automaticWorkbench")),"同一冻结候选可显式重新授权已加工批次");
        for(int tick=0;tick<40&&restored.phase()!=TaskRuntime.Phase.BLOCKED;tick++){
            if(restoredPort.writing!=null&&!restoredPort.writing.isDone()){restoredPort.complete();}restored.tick();
        }
        check(restoredPort.crafts==0&&restoredPort.count(TaskRuntimeWorkbenchTest.source())==1,"已加工恢复显式继续只存放一次，不重取或重加工");
        check(((Number)restored.status().get("completedBatches")).longValue()==1&&restored.phase()==TaskRuntime.Phase.BLOCKED,"已恢复批次确认完成后下一批缺料停止");
        restored.pause();check(restoredPort.crafts==0,"重新暂停没有重发加工");
        TaskRuntime unresolved=new TaskRuntime(copy(pendingPort));unresolved.restore(savedPending,"world","restart",ExecutionPlan.Mode.ONE_RECIPE);
        reject(()->verify(unresolved,candidate,configuration),"恢复未闭合pending不提供继续许可");
        unresolved.pause();unresolved.resume("world");TaskRuntimeWorkbenchTest.scan(unresolved);
        reject(()->verify(unresolved,candidate,configuration),"暂停恢复不能洗掉pending阻断");

        TaskRuntimeWorkbenchTest.Fake shortagePort=new TaskRuntimeWorkbenchTest.Fake();shortagePort.put(TaskRuntimeWorkbenchTest.source(),null,0);
        TaskRuntime shortage=new TaskRuntime(shortagePort);shortage.start(candidate,configuration,"shortage","episode",ExecutionPlan.Mode.ONE_RECIPE);
        TaskRuntimeWorkbenchTest.scan(shortage);reject(()->verify(shortage,candidate,configuration),"确认缺料不能继续自动执行");
        check(shortagePort.crafts==0&&shortagePort.writes.isEmpty()&&!Boolean.TRUE.equals(shortage.status().get("automaticWorkbench")),"缺料无新增动作或写入");
        TaskRuntimeWorkbenchTest.Fake allPort=new TaskRuntimeWorkbenchTest.Fake();allPort.put(TaskRuntimeWorkbenchTest.source(),"ore",10);
        TaskRuntime all=new TaskRuntime(allPort);all.start(candidate,configuration,"all-mode","episode",ExecutionPlan.Mode.ALL_REMAINING);
        TaskRuntimeWorkbenchTest.scan(all);check(all.phase()==TaskRuntime.Phase.READY,"整批任务原预检可完成");
        reject(()->verify(all,candidate,configuration),"逐份自动继续入口不能静默切换已有整批任务模式");
        TaskRuntimeWorkbenchTest.Fake donePort=new TaskRuntimeWorkbenchTest.Fake();TaskRuntime done=TaskRuntimeWorkbenchTest.loaded(donePort);
        TaskRuntimeWorkbenchTest.craft(done);donePort.complete();done.tick();donePort.complete();done.tick();TaskRuntimeWorkbenchTest.scan(done);
        done.transfer(TaskSession.Kind.DEPOSIT,"plate",1,TaskRuntimeWorkbenchTest.bag(0),TaskRuntimeWorkbenchTest.source());
        donePort.complete();done.tick();donePort.complete();done.tick();TaskRuntimeWorkbenchTest.scan(done);done.finishBatch();
        for(int tick=0;tick<40&&done.phase()!=TaskRuntime.Phase.COMPLETED;tick++){
            if(donePort.writing!=null&&!donePort.writing.isDone()){donePort.complete();}done.tick();
        }
        check(done.phase()==TaskRuntime.Phase.COMPLETED,"真实工作台完整一份加工存放与完成已确认落盘");
        Map<String,Object> completed=summary(done);
        check("COMPLETED".equals(completed.get("sessionState"))&&"plate".equals(completed.get("output"))
                &&((Number)completed.get("target")).longValue()==1&&((Number)completed.get("totalRuns")).longValue()==1
                &&((Number)completed.get("confirmedRuns")).longValue()==1&&((Number)completed.get("stepIndex")).intValue()==1,
                "已完成任务摘要保留最后真实目标与1/1进度，不显示虚假0/0且不改真实步骤索引");
        System.out.println("TaskRuntimeContinuationTest: "+checks+" checks");
    }
    private static ExecutionPlan plan(String snapshot,String recipe,int target){
        return ExecutionPlan.compile(snapshot,Collections.singletonList(new ExecutionPlan.Node(0,recipe,"plate",target,1,
                Collections.singletonMap("ore",2L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
    }
    private static ExecutionPlan variant(String output,int target,int yield,int input,Map<String,Long> returns){
        return ExecutionPlan.compile("variant",Collections.singletonList(new ExecutionPlan.Node(0,"recipe",output,target,yield,
                Collections.singletonMap("ore",Long.valueOf(input)),returns,Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
    }
    private static TaskConfiguration config()throws Exception {
        java.lang.reflect.Method method=TaskRuntimeWorkbenchTest.class.getDeclaredMethod("config");method.setAccessible(true);return (TaskConfiguration)method.invoke(null);
    }
    private static List<String> grid(){List<String> grid=new ArrayList<String>(Collections.nCopies(9,(String)null));grid.set(0,"ore");grid.set(1,"ore");return grid;}
    private static void authorize(TaskRuntime runtime){runtime.enableAutomaticWorkbench("recipe","plate",5,1,Collections.singletonMap("ore",2L),grid(),
            TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1));}
    private static TaskRuntimeWorkbenchTest.Fake copy(TaskRuntimeWorkbenchTest.Fake source){TaskRuntimeWorkbenchTest.Fake result=new TaskRuntimeWorkbenchTest.Fake();result.slots.clear();result.slots.putAll(source.slots);return result;}
    private static void verify(TaskRuntime runtime,ExecutionPlan candidate,TaskConfiguration configuration)throws Exception {invoke(TaskRuntime.class.getMethod("verifyContinuation",ExecutionPlan.class,TaskConfiguration.class),runtime,candidate,configuration);}
    @SuppressWarnings("unchecked") private static Map<String,Object> summary(TaskRuntime runtime)throws Exception {return (Map<String,Object>)invoke(TaskRuntime.class.getMethod("recoverySummary"),runtime);}
    private static Object invoke(java.lang.reflect.Method method,Object target,Object...arguments)throws Exception {try{return method.invoke(target,arguments);}catch(InvocationTargetException error){if(error.getCause() instanceof Exception){throw (Exception)error.getCause();}throw error;}}
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String reason)throws Exception {try{action.run();throw new AssertionError(reason);}catch(IllegalStateException|IllegalArgumentException expected){checks++;}}
    private static void check(boolean condition,String reason){checks++;if(!condition){throw new AssertionError(reason);}}
}
