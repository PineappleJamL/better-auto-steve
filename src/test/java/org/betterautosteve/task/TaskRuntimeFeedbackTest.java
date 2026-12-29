package org.betterautosteve.task;

/** 用户看到的成功必须晚于确认写成功，不能把物理回执直接称为已完成。 */
public final class TaskRuntimeFeedbackTest {
    private static int checks;
    private TaskRuntimeFeedbackTest() { }
    public static void main(String[] args) {
        TaskRuntimeWorkbenchTest.Fake port = new TaskRuntimeWorkbenchTest.Fake();
        TaskRuntime runtime = TaskRuntimeWorkbenchTest.loaded(port,5);
        String taken = String.valueOf(runtime.status().get("lastConfirmedResult"));
        check(taken.contains("取料") && taken.contains("2"),"确认成功后发布真实取料数量");
        TaskRuntimeWorkbenchTest.craft(runtime,5);
        check(String.valueOf(runtime.status().get("currentAction")).contains("合成")
                && String.valueOf(runtime.status().get("currentTarget")).contains("1,4,0"),"发布当前动作和真实工作台目标");
        check(taken.equals(runtime.status().get("lastConfirmedResult")),"写前等待不改变最近确认结果");
        port.complete();runtime.tick();
        check(port.crafts==1 && taken.equals(runtime.status().get("lastConfirmedResult")),"原生加工已发生但确认写未成功，不能提前报成功");
        port.complete();runtime.tick();
        check(String.valueOf(runtime.status().get("lastConfirmedResult")).contains("合成"),"确认写成功才显示合成结果");
        runtime.pause();
        check(String.valueOf(runtime.status().get("currentAction")).contains("暂停")
                && String.valueOf(runtime.status().get("lastConfirmedResult")).contains("合成"),"暂停保留最近确认事实");
        port = new TaskRuntimeWorkbenchTest.Fake();runtime=TaskRuntimeWorkbenchTest.loaded(port,5);
        taken=String.valueOf(runtime.status().get("lastConfirmedResult"));
        TaskRuntimeWorkbenchTest.craft(runtime,5);port.complete();runtime.tick();
        port.writing.completeExceptionally(new IllegalStateException("disk"));runtime.tick();
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED && taken.equals(runtime.status().get("lastConfirmedResult")),"确认写失败仍不发布新成功结果");
        for(int failure=0;failure<3;failure++){
            port=new TaskRuntimeWorkbenchTest.Fake();runtime=deposited(port);
            String deposited=String.valueOf(runtime.status().get("lastConfirmedResult"));
            if(failure>0){port.failWrite=7;port.nullWrite=failure==2;}
            runtime.finishBatch();
            check(((Number)runtime.status().get("completedBatches")).longValue()==0 && deposited.equals(runtime.status().get("lastConfirmedResult")),
                    "本地完成写未成功时结果和份数都不推进");
            if(failure==0){port.writing.completeExceptionally(new IllegalStateException("disk"));runtime.tick();}
            runtime.pause();runtime.resume("world");
            check(runtime.phase()==TaskRuntime.Phase.BLOCKED && ((Number)runtime.status().get("completedBatches")).longValue()==0,
                    "完成确认异步失败或同步throw/null不能恢复绕过进度屏障");
        }
        port=new TaskRuntimeWorkbenchTest.Fake();runtime=deposited(port);runtime.finishBatch();
        port.complete();runtime.tick();
        check(((Number)runtime.status().get("completedBatches")).longValue()==1
                && ((Number)runtime.status().get("targetBatches")).longValue()==5
                && String.valueOf(runtime.status().get("lastConfirmedResult")).contains("本批已完成"),"完成确认后才推进1/5及最近结果");
        TaskRuntime recovered=new TaskRuntime(port);
        recovered.restore(port.writes.get(6),"world","restart",org.betterautosteve.plan.ExecutionPlan.Mode.ONE_RECIPE);
        TaskRuntimeWorkbenchTest.scan(recovered);
        check(((Number)recovered.status().get("completedBatches")).longValue()==1 && ((Number)recovered.status().get("targetBatches")).longValue()==5,
                "恢复仍显示已持久完成1/5，不能归零或声称五份完成");
        System.out.println("TaskRuntimeFeedbackTest: "+checks+" checks passed");
    }
    private static TaskRuntime deposited(TaskRuntimeWorkbenchTest.Fake port){
        TaskRuntime runtime=TaskRuntimeWorkbenchTest.loaded(port,5);TaskRuntimeWorkbenchTest.craft(runtime,5);
        port.complete();runtime.tick();port.complete();runtime.tick();
        runtime.transfer(TaskSession.Kind.DEPOSIT,"plate",1,TaskRuntimeWorkbenchTest.bag(0),TaskRuntimeWorkbenchTest.source());
        port.complete();runtime.tick();port.complete();runtime.tick();return runtime;
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
