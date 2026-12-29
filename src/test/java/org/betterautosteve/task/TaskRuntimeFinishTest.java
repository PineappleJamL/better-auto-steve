package org.betterautosteve.task;

/** 批次推进必须等待真实存放事实及文件确认，不能越过写屏障。 */
public final class TaskRuntimeFinishTest {
    private static int checks;
    private TaskRuntimeFinishTest() {}
    public static void main(String[] arguments) {
        TaskRuntimeWorkbenchTest.Fake port = new TaskRuntimeWorkbenchTest.Fake();
        TaskRuntime runtime = processed(port);
        finish(runtime);
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED && port.writes.size() == 4, "未存放全部产物不能完成批次");
        port = new TaskRuntimeWorkbenchTest.Fake(); runtime = deposited(port);
        finish(runtime);
        check(runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED && port.writes.size() == 7, "全部存放后先写批次完成事实");
        runtime.tick();
        check(runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED, "完成写入未确认不能宣称完成");
        runtime.pause(); runtime.resume("world");
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED, "暂停恢复不能绕过完成写屏障");
        port = new TaskRuntimeWorkbenchTest.Fake(); runtime = deposited(port); finish(runtime);
        port.complete(); runtime.tick();
        check(runtime.phase() == TaskRuntime.Phase.COMPLETED, "完成文件成功后才完成唯一任务");
        TaskRuntime restored = new TaskRuntime(port);
        restored.restore(port.writes.get(6), "world", "completed-restart", org.betterautosteve.plan.ExecutionPlan.Mode.ONE_RECIPE);
        TaskRuntimeWorkbenchTest.scan(restored);
        port.complete(); restored.tick();
        check(restored.phase() == TaskRuntime.Phase.COMPLETED, "完成任务恢复不越界读取下一步骤");
        port = new TaskRuntimeWorkbenchTest.Fake(); runtime = deposited(port);
        port.put(TaskRuntimeWorkbenchTest.bag(2), "changed", 1); finish(runtime);
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED && port.writes.size() == 6, "完成前完整现场变化阻断推进");
        port = new TaskRuntimeWorkbenchTest.Fake(); runtime = deposited(port); finish(runtime);
        port.writing.completeExceptionally(new IllegalStateException("disk")); runtime.tick();
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED, "完成写失败不宣称完成");
        runtime.pause(); runtime.resume("world");
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED, "写失败保持屏障不可暂停恢复绕过");
        port = new TaskRuntimeWorkbenchTest.Fake(); runtime = TaskRuntimeWorkbenchTest.loaded(port, 5);
        TaskRuntimeWorkbenchTest.craft(runtime, 5);
        port.complete(); runtime.tick(); port.complete(); runtime.tick(); TaskRuntimeWorkbenchTest.scan(runtime);
        runtime.transfer(TaskSession.Kind.DEPOSIT, "plate", 1, TaskRuntimeWorkbenchTest.bag(0), TaskRuntimeWorkbenchTest.source());
        port.complete(); runtime.tick(); port.complete(); runtime.tick(); TaskRuntimeWorkbenchTest.scan(runtime);
        finish(runtime); runtime.tick();
        check(runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED
                && ((Number) port.writes.get(6).session.get("confirmedRuns")).longValue() == 1,
                "五份目标只完成一份，完成确认前不开始下一批");
        boolean refused = false;
        try { runtime.transfer(TaskSession.Kind.TAKE, "ore", 2, TaskRuntimeWorkbenchTest.source(), TaskRuntimeWorkbenchTest.bag(0)); }
        catch (IllegalStateException expected) { refused = true; }
        check(refused && port.writes.size() == 7, "完成写未确认不允许下一批取料");
        port.complete(); runtime.tick(); TaskRuntimeWorkbenchTest.scan(runtime);
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED
                && "PRECHECK".equals(runtime.status().get("sessionState")) && port.writes.size() == 7,
                "一份落盘后才预检下一份，材料不足停止且不伪造完成五份：" + runtime.status() + " writes=" + port.writes.size());
        TaskRuntime nextBatchRestore = new TaskRuntime(port);
        nextBatchRestore.restore(port.writes.get(6), "world", "next-batch-restart", org.betterautosteve.plan.ExecutionPlan.Mode.ONE_RECIPE);
        TaskRuntimeWorkbenchTest.scan(nextBatchRestore);
        check(nextBatchRestore.phase() == TaskRuntime.Phase.BLOCKED && port.writes.size() == 7
                && "PRECHECK".equals(nextBatchRestore.status().get("sessionState")),
                "一份完成记录重启后仍须补足下一份，不重扣已完成批次取料");
        System.out.println("TaskRuntimeFinishTest: " + checks + " checks passed");
    }
    private static void finish(TaskRuntime runtime) {
        runtime.finishBatch();
        for (int i=0;i<30 && runtime.phase()==TaskRuntime.Phase.SCANNING;i++) { runtime.tick(); }
    }
    private static TaskRuntime processed(TaskRuntimeWorkbenchTest.Fake port) {
        TaskRuntime runtime = TaskRuntimeWorkbenchTest.loaded(port); TaskRuntimeWorkbenchTest.craft(runtime);
        port.complete(); runtime.tick(); port.complete(); runtime.tick(); TaskRuntimeWorkbenchTest.scan(runtime);
        return runtime;
    }
    private static TaskRuntime deposited(TaskRuntimeWorkbenchTest.Fake port) {
        TaskRuntime runtime = processed(port);
        runtime.transfer(TaskSession.Kind.DEPOSIT, "plate", 1, TaskRuntimeWorkbenchTest.bag(0), TaskRuntimeWorkbenchTest.source());
        port.complete(); runtime.tick(); port.complete(); runtime.tick(); TaskRuntimeWorkbenchTest.scan(runtime);
        check(runtime.phase() == TaskRuntime.Phase.READY, "真实存放确认后就绪"); return runtime;
    }
    private static void check(boolean result, String message) { if (!result) { throw new AssertionError(message); } checks++; }
}
