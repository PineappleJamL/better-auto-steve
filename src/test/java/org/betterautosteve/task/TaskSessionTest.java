package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TaskSessionTest {
    private static int checks;
    private TaskSessionTest() {}
    public static void main(String[] args) {
        TaskSession session = session();
        TaskSession batchMismatch = session(); batchMismatch.start(); ready(batchMismatch);
        invalid(new Runnable() { @Override public void run() { batchMismatch.beginBatch(ExecutionPlan.Mode.ALL_REMAINING); } });
        check(batchMismatch.batch() == null && batchMismatch.records().isEmpty(), "模式不符不半创建批次");
        TaskSession badRuns = session(); badRuns.start();
        check(!badRuns.approvePrecheck(badRuns.generation(), "task", "snap", "world", true, true, true,
                ExecutionPlan.Mode.ALL_REMAINING, 1L, TaskSession.Processing.CLEAR), "整批两份不能认证为一份容量");
        invalid(new Runnable() { @Override public void run() { badRuns.beginBatch(ExecutionPlan.Mode.ALL_REMAINING); } });
        batchMismatch.pause(); batchMismatch.resume();
        invalid(new Runnable() { @Override public void run() { batchMismatch.beginBatch(ExecutionPlan.Mode.ONE_RECIPE); } });
        session.start();
        check(session.state() == TaskSession.State.PRECHECK, "启动需要预检");
        check(!session.approvePrecheck(0, "task", "snap", "world", true, true, true, ExecutionPlan.Mode.ONE_RECIPE, 1L, TaskSession.Processing.CLEAR),
                "旧generation不能就绪");
        check(!session.approvePrecheck(session.generation(), "task", "snap", "other", true, true, true,
                ExecutionPlan.Mode.ONE_RECIPE, 1L, TaskSession.Processing.CLEAR), "世界不符不能就绪");
        check(!session.approvePrecheck(session.generation(), "task", "snap", "world", false, true, true,
                ExecutionPlan.Mode.ONE_RECIPE, 1L, TaskSession.Processing.CLEAR), "扫描不完整不能就绪");
        ready(session);
        session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        check(session.batch().runs == 1 && session.batch().inputs.get("ore") == 2L, "逐份仍是完整配方");
        TaskSession.Pending take = session.begin(TaskSession.Kind.TAKE, "ore", 2, 0);
        invalid(new Runnable() { @Override public void run() { session.begin(TaskSession.Kind.TAKE, "ore", 1, 0); } });
        check(!session.confirm("wrong", session.generation(), 2) && session.records().isEmpty(), "错ID不写记录");
        check(session.confirm(take.actionId, session.generation(), 2), "真实增加差量确认取料");
        TaskSession.Pending feed = session.begin(TaskSession.Kind.FEED, "ore", 2, 2);
        check(session.confirm(feed.actionId, session.generation(), 0), "真实减少差量确认投料");
        check(session.state() == TaskSession.State.WAITING_PROCESS, "完整投料后等待真实产物");
        invalid(new Runnable() { @Override public void run() { session.begin(TaskSession.Kind.FEED, "ore", 2, 2); } });
        invalid(new Runnable() { @Override public void run() { session.finishBatch(); } });
        act(session, TaskSession.Kind.COLLECT, "plate", 1, 0, 1);
        check(session.collected() == 1 && session.remainingReturns().get("cell") == 1L, "收货不省略待回收物");
        invalid(new Runnable() { @Override public void run() { session.finishBatch(); } });
        act(session, TaskSession.Kind.RETURN, "cell", 1, 0, 1);
        act(session, TaskSession.Kind.DEPOSIT, "plate", 1, 1, 0);
        act(session, TaskSession.Kind.DEPOSIT, "cell", 1, 1, 0);
        session.finishBatch();
        check(session.stepIndex() == 0 && session.confirmedRuns() == 1 && session.state() == TaskSession.State.PRECHECK,
                "当前步骤整批处理完才允许下一份");
        ready(session, ExecutionPlan.Mode.ALL_REMAINING); session.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);
        check(session.batch().runs == 1, "整批只包含尚未完成份数");
        TaskSession.Pending pending = session.begin(TaskSession.Kind.FEED, "ore", 2, 2);
        long oldGeneration = session.generation(); session.pause(); session.resume();
        check(session.generation() > oldGeneration && session.state() == TaskSession.State.PRECHECK,
                "恢复始终要求新代次预检且保留不明投料");
        check(!session.approvePrecheck(session.generation(), "task", "snap", "world", true, true, true,
                ExecutionPlan.Mode.ONE_RECIPE, 1L, TaskSession.Processing.CLEAR) && session.state() == TaskSession.State.NEEDS_CONFIRMATION,
                "新预检也不能将不明投料变成就绪");
        check(session.pending() == pending && !session.confirm(pending.actionId, oldGeneration, 0), "旧投料不自动重放或确认");
        invalid(new Runnable() { @Override public void run() { session.begin(TaskSession.Kind.FEED, "ore", 2, 2); } });
        TaskSession mismatch = session(); mismatch.start(); ready(mismatch); mismatch.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        TaskSession.Pending wrongDelta = mismatch.begin(TaskSession.Kind.TAKE, "ore", 2, 0);
        check(!mismatch.confirm(wrongDelta.actionId, mismatch.generation(), 1)
                && mismatch.records().isEmpty() && mismatch.state() == TaskSession.State.NEEDS_CONFIRMATION,
                "不明现场差量不半写确认记录");
        TaskSession normalPause = session(); normalPause.start(); long generation = normalPause.generation();
        normalPause.pause(); normalPause.resume();
        check(normalPause.state() == TaskSession.State.PRECHECK && normalPause.generation() > generation,
                "无在途操作的恢复仍须重扫");
        try { session.records().clear(); throw new AssertionError("可变记录"); }
        catch (UnsupportedOperationException expected) { checks++; }
        TaskSession full = new TaskSession(session().plan, "task", "world", 1);
        full.start(); ready(full); full.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        act(full, TaskSession.Kind.TAKE, "ore", 2, 0, 2);
        invalid(new Runnable() { @Override public void run() { full.begin(TaskSession.Kind.FEED, "ore", 2, 2); } });
        check(full.records().size() == 1 && full.pending() == null && full.state() == TaskSession.State.NEEDS_CONFIRMATION,
                "记录上限在实际操作发起前阻断");
        TaskSession unknown = session(); unknown.start(); ready(unknown); unknown.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        TaskSession.Pending unknownAction = unknown.begin(TaskSession.Kind.TAKE, "ore", 2, 0);
        unknown.confirmUnknown(unknownAction.actionId);
        check(unknown.pending() == unknownAction && unknown.records().isEmpty()
                && unknown.state() == TaskSession.State.NEEDS_CONFIRMATION, "无法判定确认保留原动作不写记录");
        TaskSession finished = new TaskSession(ExecutionPlan.compile("snap", Collections.singletonList(
                new ExecutionPlan.Node(0, "recipe", "plate", 1, 1, Collections.singletonMap("ore", 2L),
                        Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true)),
                Collections.singletonList(0)), "task", "world");
        finished.start(); ready(finished, ExecutionPlan.Mode.ALL_REMAINING); finished.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);
        act(finished, TaskSession.Kind.FEED, "ore", 2, 2, 0);
        act(finished, TaskSession.Kind.COLLECT, "plate", 1, 0, 1);
        act(finished, TaskSession.Kind.DEPOSIT, "plate", 1, 1, 0);
        finished.finishBatch();
        check(finished.state() == TaskSession.State.COMPLETED && finished.stepIndex() == 1, "最后步骤处理完成才完成任务");
        ExecutionPlan.Node zero = new ExecutionPlan.Node(0, "zero", "plate", 0, 1,
                Collections.<String, Long>emptyMap(), Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true);
        TaskSession noWork = new TaskSession(ExecutionPlan.compile("snap", Collections.singletonList(zero),
                Collections.singletonList(0)), "task", "world");
        noWork.start(); ready(noWork);
        check(noWork.state() == TaskSession.State.COMPLETED, "零目标计划也必须预检再完成而非卡在空批次");
        crafting();
        System.out.println("TaskSessionTest: " + checks + " checks passed");
    }
    private static void crafting() {
        final TaskSession.Kind craft = TaskSession.Kind.valueOf("CRAFT");
        final TaskSession empty = craftingSession(1); empty.start(); ready(empty); empty.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        invalid(new Runnable() { @Override public void run() { empty.begin(craft, "plate", 1, 0); } });
        check(empty.pending() == null, "未取完整材料不能创建加工意图");
        act(empty, TaskSession.Kind.TAKE, "ore", 2, 0, 2);
        invalid(new Runnable() { @Override public void run() { empty.begin(craft, "ore", 1, 0); } });
        invalid(new Runnable() { @Override public void run() { empty.begin(craft, "plate", 2, 0); } });
        TaskSession.Pending pending = empty.begin(craft, "plate", 1, 3);
        TaskSession recoveredPending = TaskSession.restore(empty.checkpoint(), "world");
        check(recoveredPending.state() == TaskSession.State.NEEDS_CONFIRMATION && recoveredPending.pending().kind == craft,
                "加工pending恢复不发布执行权限");
        check(empty.confirm(pending.actionId, empty.generation(), 4), "完整加工单条差量记录确认");
        check(empty.collected() == 1 && empty.state() == TaskSession.State.WAITING_PROCESS && empty.records().size() == 2,
                "加工确认原子登记完整消耗与收货，不伪装多次搬运");
        invalid(new Runnable() { @Override public void run() { empty.begin(craft, "plate", 1, 4); } });
        TaskSession recovered = TaskSession.restore(empty.checkpoint(), "world");
        check(recovered.collected() == 1 && recovered.records().get(1).action.kind == craft,
                "加工确认可严格重放而不再加工");
        act(empty, TaskSession.Kind.DEPOSIT, "plate", 1, 4, 3); empty.finishBatch();
        check(empty.state() == TaskSession.State.COMPLETED, "加工后仍需真实存放才能完成步骤");
        final TaskSession fed = craftingSession(1); fed.start(); ready(fed); fed.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        act(fed, TaskSession.Kind.TAKE, "ore", 2, 0, 2); act(fed, TaskSession.Kind.FEED, "ore", 1, 2, 1);
        invalid(new Runnable() { @Override public void run() { fed.begin(craft, "plate", 1, 0); } });
        final TaskSession all = craftingSession(2); all.start(); ready(all, ExecutionPlan.Mode.ALL_REMAINING);
        all.beginBatch(ExecutionPlan.Mode.ALL_REMAINING); act(all, TaskSession.Kind.TAKE, "ore", 4, 0, 4);
        invalid(new Runnable() { @Override public void run() { all.begin(craft, "plate", 2, 0); } });
        final TaskSession returns = session(); returns.start(); ready(returns); returns.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        act(returns, TaskSession.Kind.TAKE, "ore", 2, 0, 2);
        invalid(new Runnable() { @Override public void run() { returns.begin(craft, "plate", 1, 0); } });
    }
    private static TaskSession craftingSession(long target) {
        return new TaskSession(ExecutionPlan.compile("snap", Collections.singletonList(new ExecutionPlan.Node(0, "recipe", "plate",
                target, 1, Collections.singletonMap("ore", 2L), Collections.<String, Long>emptyMap(),
                Collections.<Integer>emptyList(), true)), Collections.singletonList(0)), "task", "world");
    }
    private static TaskSession session() {
        Map<String, Long> inputs = new LinkedHashMap<String, Long>(); inputs.put("ore", 2L);
        Map<String, Long> returns = new LinkedHashMap<String, Long>(); returns.put("cell", 1L);
        ExecutionPlan.Node node = new ExecutionPlan.Node(0, "recipe", "plate", 2, 1, inputs, returns,
                Collections.<Integer>emptyList(), true);
        return new TaskSession(ExecutionPlan.compile("snap", Collections.singletonList(node), Collections.singletonList(0)),
                "task", "world");
    }
    private static void ready(TaskSession session) { ready(session, ExecutionPlan.Mode.ONE_RECIPE); }
    private static void ready(TaskSession session, ExecutionPlan.Mode mode) {
        long runs = session.stepIndex() == session.plan.steps.size() ? 0
                : session.plan.steps.get(session.stepIndex()).batch(session.confirmedRuns(), mode).runs;
        check(session.approvePrecheck(session.generation(), "task", "snap", "world", true, true, true,
                mode, runs, TaskSession.Processing.CLEAR), "当前完整预检通过");
    }
    private static void act(TaskSession session, TaskSession.Kind kind, String item, long count, long before, long after) {
        TaskSession.Pending pending = session.begin(kind, item, count, before);
        check(session.confirm(pending.actionId, session.generation(), after), "动作差量已确认");
    }
    private static void invalid(Runnable action) {
        try { action.run(); } catch (IllegalStateException expected) { checks++; return; }
        throw new AssertionError("不安全状态应被拒绝");
    }
    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); } checks++;
    }
}
