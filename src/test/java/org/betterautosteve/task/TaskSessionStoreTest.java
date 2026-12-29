package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public final class TaskSessionStoreTest {
    private static int checks;
    private TaskSessionStoreTest() {}
    public static void main(String[] args) throws Exception {
        TaskSession task = session(2); task.start(); ready(task, ExecutionPlan.Mode.ONE_RECIPE); task.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        act(task, TaskSession.Kind.FEED, "ore", 2, 2, 0);
        act(task, TaskSession.Kind.COLLECT, "plate", 1, 0, 1);
        TaskSession restored = TaskSession.restore(task.checkpoint(), "world");
        check(restored.state() == TaskSession.State.PRECHECK && restored.generation() > task.generation(), "恢复不发布旧预检权限");
        check(restored.remainingReturns().get("cell") == 1L && restored.collected() == 1, "返还与收货从记录恢复");
        check(restored.records().get(0).action.actionId.equals(task.records().get(0).action.actionId), "确认记录身份保真");
        ready(restored, ExecutionPlan.Mode.ONE_RECIPE);
        act(restored, TaskSession.Kind.RETURN, "cell", 1, 0, 1);
        act(restored, TaskSession.Kind.DEPOSIT, "cell", 1, 1, 0);
        act(restored, TaskSession.Kind.DEPOSIT, "plate", 1, 1, 0); restored.finishBatch();
        check(restored.confirmedRuns() == 1 && restored.stepIndex() == 0, "当前批次完整处理后才推进份数");
        ready(restored, ExecutionPlan.Mode.ALL_REMAINING); restored.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);
        TaskSession.Pending pending = restored.begin(TaskSession.Kind.FEED, "ore", 2, 2);
        restored.pause();
        TaskSession unknown = TaskSession.restore(restored.checkpoint(), "world");
        check(unknown.state() == TaskSession.State.NEEDS_CONFIRMATION && unknown.pending().actionId.equals(pending.actionId), "崩溃保留pending身份并阻断");
        check(!unknown.confirm(pending.actionId, pending.generation, 0), "旧确认不得跨恢复代次");
        invalid(new Runnable() { @Override public void run() { unknown.begin(TaskSession.Kind.FEED, "ore", 2, 2); } });
        invalid(new Runnable() { @Override public void run() { TaskSession.restore(restored.checkpoint(), "other"); } });
        Map<String, Object> cp = task.checkpoint();
        try { cp.clear(); throw new AssertionError("checkpoint可变"); } catch (UnsupportedOperationException expected) { checks++; }
        Map<String, Object> corrupt = copy(cp); corrupt.remove("generation"); rejects(corrupt, "缺字段拒绝");
        corrupt = copy(cp); corrupt.put("stepIndex", 1L); rejects(corrupt, "篡改步骤拒绝");
        corrupt = copy(cp); corrupt.put("confirmedRuns", 1L); rejects(corrupt, "篡改份数拒绝");
        corrupt = copy(cp); corrupt.put("generation", Long.MAX_VALUE); rejects(corrupt, "恢复代次溢出拒绝");
        corrupt = copy(cp); records(corrupt).get(0).put("afterCount", 1L); rejects(corrupt, "错误差量拒绝");
        corrupt = copy(cp); records(corrupt).get(1).put("actionId", records(corrupt).get(0).get("actionId")); rejects(corrupt, "重复动作号拒绝");
        corrupt = copy(cp); records(corrupt).get(1).put("generation", 0L); rejects(corrupt, "动作代次倒退拒绝");
        corrupt = copy(cp); batches(corrupt).get(0).put("finished", true); rejects(corrupt, "遗漏返还存放不能伪造完成");
        corrupt = copy(cp); batches(corrupt).get(0).put("firstRecord", 1L); rejects(corrupt, "批次记录缺口拒绝");
        corrupt = copy(cp); corrupt.put("unknown", 1L); rejects(corrupt, "未知字段拒绝");
        corrupt = copy(cp); corrupt.put("state", "not-a-state"); rejects(corrupt, "未知状态拒绝");
        corrupt = copy(cp); corrupt.put("schemaVersion", 2L); rejects(corrupt, "未知版本拒绝");
        corrupt = copy(cp); corrupt.put("generation", 1.0D); rejects(corrupt, "浮点代次拒绝");
        TaskSession fresh = session(1);
        check(TaskSession.restore(fresh.checkpoint(), "world").state() == TaskSession.State.PRECHECK, "新任务恢复仍需预检");
        Map<String, Object> falseWaiting = copy(fresh.checkpoint()); falseWaiting.put("generation", 1L); falseWaiting.put("state", "WAITING_PROCESS");
        rejects(falseWaiting, "未投料不能伪造等待状态");
        TaskSession partial = twoInputs(); partial.start(); ready(partial, ExecutionPlan.Mode.ONE_RECIPE); partial.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        act(partial, TaskSession.Kind.FEED, "ore", 1, 1, 0);
        check(TaskSession.restore(partial.checkpoint(), "world").state() == TaskSession.State.NEEDS_CONFIRMATION, "部分投料恢复阻断重复投料");
        TaskSession complete = session(0); complete.start(); ready(complete, ExecutionPlan.Mode.ONE_RECIPE);
        check(complete.state() == TaskSession.State.COMPLETED && TaskSession.restore(complete.checkpoint(), "world").state() == TaskSession.State.PRECHECK,
                "完成记录恢复后仍需重新核对");
        for (TaskSession.Kind kind : java.util.Arrays.asList(TaskSession.Kind.TAKE,TaskSession.Kind.FEED,TaskSession.Kind.CRAFT,
                TaskSession.Kind.COLLECT,TaskSession.Kind.RETURN,TaskSession.Kind.DEPOSIT)) {
            TaskSession pendingTask = kind == TaskSession.Kind.CRAFT ? new TaskSession(ExecutionPlan.compile("snap",
                    Collections.singletonList(new ExecutionPlan.Node(0, "recipe", "plate", 1, 1,
                            Collections.singletonMap("ore", 2L), Collections.<String, Long>emptyMap(),
                            Collections.<Integer>emptyList(), true)), Collections.singletonList(0)), "task", "world") : session(1);
            pendingTask.start(); ready(pendingTask, ExecutionPlan.Mode.ONE_RECIPE);
            pendingTask.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
            if (kind == TaskSession.Kind.CRAFT) { act(pendingTask, TaskSession.Kind.TAKE, "ore", 2, 0, 2); }
            if (kind == TaskSession.Kind.COLLECT || kind == TaskSession.Kind.RETURN || kind == TaskSession.Kind.DEPOSIT) {
                act(pendingTask, TaskSession.Kind.FEED, "ore", 2, 2, 0);
            }
            if (kind == TaskSession.Kind.DEPOSIT) { act(pendingTask, TaskSession.Kind.COLLECT, "plate", 1, 0, 1); }
            String item = kind == TaskSession.Kind.TAKE || kind == TaskSession.Kind.FEED ? "ore" : kind == TaskSession.Kind.RETURN ? "cell" : "plate";
            long count = kind == TaskSession.Kind.TAKE || kind == TaskSession.Kind.FEED ? 2 : 1;
            long before = kind == TaskSession.Kind.FEED || kind == TaskSession.Kind.DEPOSIT ? count : 0;
            TaskSession.Pending action = pendingTask.begin(kind, item, count, before);
            TaskSession recovered = TaskSession.restore(pendingTask.checkpoint(), "world");
            check(recovered.state() == TaskSession.State.NEEDS_CONFIRMATION && recovered.pending().actionId.equals(action.actionId)
                    && recovered.pending().kind == kind && recovered.pending().beforeCount == before, "各类pending保真且不重放：" + kind);
            check(!recovered.confirm(action.actionId, recovered.generation(), kind == TaskSession.Kind.FEED || kind == TaskSession.Kind.DEPOSIT ? 0 : count),
                    "即使用恢复后代次也不能补确认旧pending：" + kind);
        }
        TaskSession emptyBatch = session(2); emptyBatch.start(); ready(emptyBatch, ExecutionPlan.Mode.ALL_REMAINING);
        emptyBatch.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);
        TaskSession emptyRestored = TaskSession.restore(emptyBatch.checkpoint(), "world");
        check(emptyRestored.batch().runs == 2 && emptyRestored.state() == TaskSession.State.PRECHECK, "无动作活跃整批也保留模式份数");
        TaskSession allDone = session(1); allDone.start(); ready(allDone, ExecutionPlan.Mode.ONE_RECIPE); allDone.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        act(allDone, TaskSession.Kind.FEED, "ore", 2, 2, 0); act(allDone, TaskSession.Kind.COLLECT, "plate", 1, 0, 1);
        act(allDone, TaskSession.Kind.RETURN, "cell", 1, 0, 1); act(allDone, TaskSession.Kind.DEPOSIT, "cell", 1, 1, 0);
        act(allDone, TaskSession.Kind.DEPOSIT, "plate", 1, 1, 0); allDone.finishBatch();
        TaskSession doneRestored = TaskSession.restore(allDone.checkpoint(), "world");
        check(doneRestored.state() == TaskSession.State.PRECHECK && doneRestored.stepIndex() == 1 && doneRestored.records().size() == 5,
                "非空完成任务重放全部已完成批次但不授权释放");
        ready(doneRestored, ExecutionPlan.Mode.ONE_RECIPE);
        check(doneRestored.state() == TaskSession.State.COMPLETED, "完成任务重扫后才能再确认完成");
        TaskSession twice = TaskSession.restore(TaskSession.restore(restored.checkpoint(), "world").checkpoint(), "world");
        check(twice.pending().actionId.equals(pending.actionId) && twice.records().size() == restored.records().size(), "反复保存恢复不重复累计");
        List<ExecutionPlan.Node> chain = new ArrayList<ExecutionPlan.Node>();
        chain.add(new ExecutionPlan.Node(0, "zero", "plate", 0, 1, Collections.<String, Long>emptyMap(),
                Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true));
        chain.add(new ExecutionPlan.Node(1, "active", "plate", 1, 1, Collections.singletonMap("ore", 2L),
                Collections.<String, Long>emptyMap(), Collections.singletonList(0), true));
        TaskSession chainTask = new TaskSession(ExecutionPlan.compile("snap", chain, Collections.singletonList(1)), "task", "world");
        chainTask.start();
        check(chainTask.approvePrecheck(chainTask.generation(), "task", "snap", "world", true, true, true,
                ExecutionPlan.Mode.ONE_RECIPE, 1, TaskSession.Processing.CLEAR), "零依赖步骤之后正常预检");
        chainTask.beginBatch(ExecutionPlan.Mode.ONE_RECIPE); act(chainTask, TaskSession.Kind.FEED, "ore", 2, 2, 0);
        TaskSession chainRestored = TaskSession.restore(chainTask.checkpoint(), "world");
        check(chainRestored.stepIndex() == 1 && chainRestored.plan.steps.get(0).node.id == 0
                && chainRestored.plan.roots.get(0) == 1, "恢复保留依赖与跳过零目标的精确步骤");
        TaskSession bounded = new TaskSession(ExecutionPlan.compile("snap", Collections.singletonList(new ExecutionPlan.Node(0, "bulk", "plate", 1, 1,
                Collections.singletonMap("ore", (long) TaskSession.MAX_RECORDS), Collections.<String, Long>emptyMap(),
                Collections.<Integer>emptyList(), true)), Collections.singletonList(0)), "task", "world");
        bounded.start(); ready(bounded, ExecutionPlan.Mode.ONE_RECIPE); bounded.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        for (int recordIndex = 0; recordIndex < TaskSession.MAX_RECORDS; recordIndex++) {
            TaskSession.Pending action = bounded.begin(TaskSession.Kind.TAKE, "ore", 1, 0);
            if (!bounded.confirm(action.actionId, bounded.generation(), 1)) { throw new AssertionError("记录上限夹具确认失败"); }
        }
        check(TaskSession.restore(bounded.checkpoint(), "world").records().size() == TaskSession.MAX_RECORDS, "4096条确认记录可完整恢复");
        Map<String, Object> tooMany = copy(bounded.checkpoint()); records(tooMany).add(records(tooMany).get(0));
        rejects(tooMany, "超过4096条记录拒绝");
        Path dir = Files.createTempDirectory("walking-session-test-");
        try {
            Path file = dir.resolve("active.json"); TaskSessionStore.write(file, cp);
            TaskSession fromFile = TaskSession.restore(TaskSessionStore.read(file), "world");
            check(fromFile.records().size() == 2 && fromFile.plan.snapshotId.equals("snap"), "文件往返保存冻结计划与记录");
            TaskSessionStore.write(file, restored.checkpoint());
            check(TaskSession.restore(TaskSessionStore.read(file), "world").pending().actionId.equals(pending.actionId), "原子替换写前pending保真");
            for (int write = 0; write < 256; write++) { TaskSessionStore.write(file, cp); }
            check(TaskSession.restore(TaskSessionStore.read(file), "world").records().size() == 2, "反复替换保持旧存档完整并发布有效检查点");
            byte[] original = Files.readAllBytes(file);
            try { TaskSessionStore.write(file, cp, 16); throw new AssertionError("应超过字节预算"); }
            catch (java.io.IOException expected) { check(java.util.Arrays.equals(original, Files.readAllBytes(file)), "失败写保留原文件"); }
            try (Stream<Path> files = Files.list(dir)) { check(files.count() == 1, "失败临时文件清理"); }
            Map<String, Object> invalidCheckpoint = copy(cp); invalidCheckpoint.put("confirmedRuns", 100L);
            try { TaskSessionStore.write(file, invalidCheckpoint); throw new AssertionError("语义损坏不得发布"); }
            catch (java.io.IOException expected) { check(java.util.Arrays.equals(original, Files.readAllBytes(file)), "损坏检查点不覆盖已有存档"); }
            Map<String, Object> liveObject = copy(cp); liveObject.put("live", new Object());
            try { TaskSessionStore.write(file, liveObject); throw new AssertionError("拒绝游戏对象"); }
            catch (IllegalArgumentException expected) { check(java.util.Arrays.equals(original, Files.readAllBytes(file)), "非纯对象失败保留旧存档"); }
            Map<String, Object> invalidUnicode = copy(cp); invalidUnicode.put("taskId", "bad\uD800");
            try { TaskSessionStore.write(file, invalidUnicode); throw new AssertionError("非法Unicode不得静默替换"); }
            catch (java.io.IOException expected) { check(java.util.Arrays.equals(original, Files.readAllBytes(file)), "非法Unicode保留旧存档"); }
            TaskSession longTask = session(9007199254740993L); TaskSessionStore.write(file, longTask.checkpoint());
            check(TaskSession.restore(TaskSessionStore.read(file), "world").plan.steps.get(0).node.target == 9007199254740993L,
                    "大于2^53的计划long精确保留");
            String json = new String(original, StandardCharsets.UTF_8);
            Files.write(file, json.replaceFirst("\\{", "{\"schemaVersion\":1,").getBytes(StandardCharsets.UTF_8));
            badFile(file, "重复JSON键拒绝");
            Files.write(file, "{\"schemaVersion\":1.0}".getBytes(StandardCharsets.UTF_8)); badFile(file, "非整数JSON拒绝");
            Files.write(file, new byte[TaskSessionStore.MAX_BYTES + 1]); badFile(file, "超限文件拒绝");
            Files.write(file, "{}".getBytes(StandardCharsets.UTF_8)); badFile(file, "残缺文件拒绝");
            Files.write(file, "{\"schemaVersion\":true}".getBytes(StandardCharsets.UTF_8)); badFile(file, "错误JSON类型拒绝");
            Files.write(file, "[]".getBytes(StandardCharsets.UTF_8)); badFile(file, "错误根结构拒绝");
            Files.write(file, (json + " {}").getBytes(StandardCharsets.UTF_8)); badFile(file, "尾随JSON拒绝");
            StringBuilder deep = new StringBuilder(); for (int d = 0; d < 34; d++) { deep.append('['); }
            for (int d = 0; d < 34; d++) { deep.append(']'); }
            Files.write(file, deep.toString().getBytes(StandardCharsets.UTF_8)); badFile(file, "过深结构拒绝");
            Files.write(file, new byte[] {(byte) 0xC3, (byte) 0x28}); badFile(file, "非法UTF8拒绝");
            Files.write(file, json.replace("\"taskId\":\"task\"", "\"taskId\":\"\\uD800\"").getBytes(StandardCharsets.UTF_8));
            badFile(file, "ASCII转义的单独高代理拒绝");
            Files.write(file, json.replace("\"taskId\":\"task\"", "\"taskId\":\"\\uDC00\"").getBytes(StandardCharsets.UTF_8));
            badFile(file, "ASCII转义的单独低代理拒绝");
            Map<String, Object> emoji = copy(cp); emoji.put("taskId", "任务\uD83D\uDE80");
            TaskSessionStore.write(file, emoji);
            check(TaskSession.restore(TaskSessionStore.read(file), "world").taskId.equals("任务\uD83D\uDE80"), "合法emoji代理对往返保真");
        } finally { try (Stream<Path> files = Files.list(dir)) { for (Path p : (Iterable<Path>) files::iterator) { Files.delete(p); } } Files.delete(dir); }
        System.out.println("TaskSessionStoreTest: " + checks + " checks passed");
    }
    private static TaskSession session(long runs) { return make(runs, Collections.singletonMap("ore", 2L)); }
    private static TaskSession twoInputs() { Map<String, Long> inputs = new LinkedHashMap<String, Long>(); inputs.put("ore", 1L); inputs.put("dust", 1L); return make(1, inputs); }
    private static TaskSession make(long runs, Map<String, Long> inputs) {
        return new TaskSession(ExecutionPlan.compile("snap", Collections.singletonList(new ExecutionPlan.Node(0, "recipe", "plate", runs, 1,
                inputs, Collections.singletonMap("cell", 1L), Collections.<Integer>emptyList(), true)), Collections.singletonList(0)), "task", "world");
    }
    private static void ready(TaskSession task, ExecutionPlan.Mode mode) {
        long runs = task.stepIndex() == task.plan.steps.size() ? 0 : task.batch() == null
                ? task.plan.steps.get(task.stepIndex()).batch(task.confirmedRuns(), mode).runs : task.batch().runs;
        check(task.approvePrecheck(task.generation(), "task", "snap", "world", true, true, true, mode, runs, TaskSession.Processing.CLEAR), "纯测试预检");
    }
    private static void act(TaskSession t, TaskSession.Kind k, String item, long count, long before, long after) {
        TaskSession.Pending p = t.begin(k, item, count, before); check(t.confirm(p.actionId, t.generation(), after), "纯测试确认");
    }
    private static void rejects(Map<String, Object> value, String reason) {
        try { TaskSession.restore(value, "world"); } catch (IllegalArgumentException | IllegalStateException expected) { checks++; return; }
        throw new AssertionError(reason);
    }
    private static void badFile(Path file, String reason) throws Exception {
        try { TaskSessionStore.read(file); } catch (java.io.IOException | IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError(reason);
    }
    @SuppressWarnings("unchecked") private static List<Map<String, Object>> records(Map<String, Object> map) { return (List<Map<String, Object>>) map.get("records"); }
    @SuppressWarnings("unchecked") private static List<Map<String, Object>> batches(Map<String, Object> map) { return (List<Map<String, Object>>) map.get("batches"); }
    @SuppressWarnings("unchecked") private static Map<String, Object> copy(Map<String, Object> map) { return (Map<String, Object>) copyValue(map); }
    private static Object copyValue(Object value) {
        if (value instanceof Map<?, ?>) { Map<String, Object> result = new LinkedHashMap<String, Object>(); for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) { result.put((String) e.getKey(), copyValue(e.getValue())); } return result; }
        if (value instanceof List<?>) { List<Object> result = new ArrayList<Object>(); for (Object v : (List<?>) value) { result.add(copyValue(v)); } return result; }
        return value;
    }
    private static void invalid(Runnable action) { try { action.run(); } catch (IllegalStateException expected) { checks++; return; } throw new AssertionError("不安全操作应拒绝"); }
    private static void check(boolean value, String reason) { checks++; if (!value) { throw new AssertionError(reason); } }
}
