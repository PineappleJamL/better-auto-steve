package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;

public final class ActiveTaskRegistryTest {
    private static int checks;
    private ActiveTaskRegistryTest() {}
    public static void main(String[] args) {
        ActiveTaskRegistry registry = new ActiveTaskRegistry();
        check(registry.active() == null, "初始无活动任务");
        TaskSession task = session("one", 1);
        invalid(new Runnable() { @Override public void run() { registry.acquire(task, "other"); } });
        check(task.state() == TaskSession.State.NEW && registry.active() == null, "错误世界不半启动");
        registry.acquire(task, "world");
        check(registry.active() == task && task.state() == TaskSession.State.PRECHECK, "领取所有权并开始预检");
        TaskSession second = session("two", 1);
        invalid(new Runnable() { @Override public void run() { registry.acquire(second, "world"); } });
        check(second.state() == TaskSession.State.NEW, "第二任务不半启动");
        invalid(new Runnable() { @Override public void run() { registry.release(task); } });
        long generation = task.generation(); registry.worldChanged("world");
        check(task.generation() == generation && task.state() == TaskSession.State.PRECHECK, "相同世界不扰动预检");
        ready(task); task.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        TaskSession.Pending pending = task.begin(TaskSession.Kind.FEED, "ore", 2, 2);
        registry.worldChanged(null);
        check(task.state() == TaskSession.State.PAUSED && task.pending() == pending, "退出世界暂停保留在途事实");
        invalid(new Runnable() { @Override public void run() { registry.acquire(second, "world"); } });
        invalid(new Runnable() { @Override public void run() { registry.release(task); } });
        long pausedGeneration = task.generation(); registry.worldChanged("other");
        check(task.generation() == pausedGeneration && task.pending() == pending, "重复切世界不重置暂停记录");
        invalid(new Runnable() { @Override public void run() { registry.resume("other"); } });
        invalid(new Runnable() { @Override public void run() { registry.resume(null); } });
        registry.resume("world");
        check(task.state() == TaskSession.State.PRECHECK && task.generation() > pausedGeneration && task.pending() == pending,
                "回原世界恢复仍须新扫描且不重放在途");
        check(!task.approvePrecheck(task.generation(), "one", "snap", "world", true, true, true,
                ExecutionPlan.Mode.ONE_RECIPE, 1, TaskSession.Processing.CLEAR)
                && task.state() == TaskSession.State.NEEDS_CONFIRMATION, "未知动作不能被完整重扫隐式清除");
        invalid(new Runnable() { @Override public void run() { registry.acquire(second, "world"); } });
        invalid(new Runnable() { @Override public void run() { registry.release(task); } });
        registry.worldChanged("other");
        check(task.state() == TaskSession.State.PAUSED && registry.active() == task, "未知任务跨世界也保留唯一所有权");
        ActiveTaskRegistry completedRegistry = new ActiveTaskRegistry();
        TaskSession complete = session("zero", 0); completedRegistry.acquire(complete, "world");
        check(complete.approvePrecheck(complete.generation(), "zero", "snap", "world", true, true, true,
                ExecutionPlan.Mode.ONE_RECIPE, 0, TaskSession.Processing.CLEAR), "零目标明确预检后完成");
        check(complete.state() == TaskSession.State.COMPLETED, "完成状态");
        invalid(new Runnable() { @Override public void run() { completedRegistry.acquire(second, "world"); } });
        invalid(new Runnable() { @Override public void run() { completedRegistry.release(second); } });
        completedRegistry.worldChanged(null);
        check(completedRegistry.active() == complete && complete.state() == TaskSession.State.COMPLETED, "完成未释放仍占有且不改写完成事实");
        completedRegistry.release(complete);
        check(completedRegistry.active() == null, "显式安全释放所有权");
        completedRegistry.acquire(second, "world");
        check(completedRegistry.active() == second, "释放后才允许下一任务");
        invalid(new Runnable() { @Override public void run() { completedRegistry.release(complete); } });
        invalid(new Runnable() { @Override public void run() { completedRegistry.resume("world"); } });
        ActiveTaskRegistry recoveredRegistry = new ActiveTaskRegistry();
        TaskSession recovered = TaskSession.restore(task.checkpoint(), "world");
        invalid(new Runnable() { @Override public void run() { recoveredRegistry.attachRestored(recovered, "other"); } });
        check(recoveredRegistry.active() == null, "错误世界不领取恢复任务");
        long recoveredGeneration = recovered.generation();
        recoveredRegistry.attachRestored(recovered, "world");
        check(recoveredRegistry.active() == recovered && recovered.generation() == recoveredGeneration
                && recovered.state() == TaskSession.State.NEEDS_CONFIRMATION && recovered.pending() != null,
                "恢复领取不重新start或清除在途阻断");
        invalid(new Runnable() { @Override public void run() { recoveredRegistry.acquire(session("new", 1), "world"); } });
        invalid(new Runnable() { @Override public void run() { recoveredRegistry.attachRestored(recovered, "world"); } });
        ActiveTaskRegistry invalidRegistry = new ActiveTaskRegistry();
        invalid(new Runnable() { @Override public void run() { invalidRegistry.attachRestored(session("new", 1), "world"); } });
        ready(second);
        invalid(new Runnable() { @Override public void run() { invalidRegistry.attachRestored(second, "world"); } });
        TaskSession recoveredPrecheck = TaskSession.restore(session("restore", 1).checkpoint(), "world");
        invalidRegistry.attachRestored(recoveredPrecheck, "world");
        check(invalidRegistry.active().state() == TaskSession.State.PRECHECK, "可领取重新预检的恢复任务");
        System.out.println("ActiveTaskRegistryTest: " + checks + " checks passed");
    }
    private static TaskSession session(String id, int count) {
        ExecutionPlan.Node node = new ExecutionPlan.Node(0, "recipe", "plate", count, 1,
                Collections.singletonMap("ore", 2L), Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true);
        return new TaskSession(ExecutionPlan.compile("snap", Collections.singletonList(node), Collections.singletonList(0)), id, "world");
    }
    private static void ready(TaskSession task) {
        check(task.approvePrecheck(task.generation(), task.taskId, "snap", "world", true, true, true,
                ExecutionPlan.Mode.ONE_RECIPE, 1, TaskSession.Processing.CLEAR), "当前预检通过");
    }
    private static void invalid(Runnable action) {
        try { action.run(); } catch (IllegalStateException expected) { checks++; return; }
        throw new AssertionError("不安全动作应拒绝");
    }
    private static void check(boolean result, String reason) { checks++; if (!result) { throw new AssertionError(reason); } }
}
