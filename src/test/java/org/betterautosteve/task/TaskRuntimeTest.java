package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

public final class TaskRuntimeTest {
    private static int checks;
    private TaskRuntimeTest() {}
    public static void main(String[] args) {
        Fake port = new Fake(); TaskRuntime runtime = new TaskRuntime(port);
        runtime.tick(); check(port.reads == 0, "空闲零扫描");
        runtime.start(plan(), config(), "task", "episode", ExecutionPlan.Mode.ONE_RECIPE);
        for (int i = 0; i < 8; i++) { runtime.tick(); }
        check(runtime.phase() == TaskRuntime.Phase.READY, "完整扫描和容量后就绪");
        runtime.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0));
        check(port.moves == 0 && port.writes.size() == 1, "pending写成功前不搬运");
        runtime.tick(); check(port.moves == 0, "未完成文件结果不授权");
        port.complete(); runtime.tick();
        check(port.moves == 1 && port.writes.size() == 2, "写前日志后仅一次搬运并写确认");
        runtime.tick(); check(port.moves == 1, "确认未落盘不派发下一次");
        TaskSession recovered = port.writes.get(0).restore("world");
        check(recovered.pending() != null && recovered.state() == TaskSession.State.NEEDS_CONFIRMATION,
                "动作后确认前崩溃保持原pending");
        port.complete(); runtime.tick();
        check(port.moves == 1, "确认写入后不自动重发");
        Fake pausedPort = new Fake(); TaskRuntime paused = new TaskRuntime(pausedPort);
        paused.start(plan(), config(), "paused", "episode", ExecutionPlan.Mode.ONE_RECIPE);
        for (int i = 0; i < 8; i++) { paused.tick(); }
        paused.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0));
        paused.pause(); pausedPort.complete(); paused.tick();
        check(pausedPort.moves == 0, "暂停后的晚到写成功不能搬运");
        Fake failedPort = new Fake(); TaskRuntime failed = new TaskRuntime(failedPort);
        failed.start(plan(), config(), "failed", "episode", ExecutionPlan.Mode.ONE_RECIPE);
        for (int i = 0; i < 8; i++) { failed.tick(); }
        failed.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0));
        failedPort.pending.completeExceptionally(new java.io.IOException("disk")); failed.tick();
        check(failedPort.moves == 0 && failed.phase() == TaskRuntime.Phase.BLOCKED, "磁盘失败不搬运");
        Fake fullPort = new Fake(); fullPort.full = true; TaskRuntime full = new TaskRuntime(fullPort);
        full.start(plan(), config(), "full", "episode", ExecutionPlan.Mode.ONE_RECIPE);
        for (int i = 0; i < 8; i++) { full.tick(); }
        check(full.phase() == TaskRuntime.Phase.BLOCKED && fullPort.moves == 0 && fullPort.writes.isEmpty(),
                "容量整批不足在pending前阻断");
        Fake changedPort = new Fake(); TaskRuntime changed = ready(changedPort, "changed");
        changedPort.full = true;
        changed.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0));
        check(changed.phase() == TaskRuntime.Phase.BLOCKED && changedPort.writes.isEmpty(), "预检后改包在写pending前阻断");
        Fake waitChangedPort = new Fake(); TaskRuntime waitChanged = ready(waitChangedPort, "wait-changed");
        waitChanged.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0));
        waitChangedPort.full = true; waitChangedPort.complete(); waitChanged.tick();
        check(waitChangedPort.moves == 0 && waitChanged.phase() == TaskRuntime.Phase.BLOCKED, "文件等待中改包不真实搬运");
        Fake spreadPort = new Fake(); TaskRuntime spread = ready(spreadPort, "spread");
        spread.transfer(TaskSession.Kind.TAKE, "ore", 1, source(), backpack(1));
        check(spreadPort.writes.isEmpty(), "禁止绕过容量模拟摊散目标槽");
        Fake processingPort = new Fake(); processingPort.processing = true; TaskRuntime processing = ready(processingPort, "processing");
        check(processing.phase() == TaskRuntime.Phase.BLOCKED && processingPort.writes.isEmpty(), "不明加工端非空不得假定CLEAR");
        Fake latePort = new Fake(); TaskRuntime late = ready(latePort, "future");
        latePort.futureReceipt = true; late.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0));
        latePort.complete(); late.tick();
        check(late.phase() == TaskRuntime.Phase.BLOCKED && latePort.writes.size() == 1, "错误未来序号不能确认动作");
        Fake confirmFailedPort = new Fake(); TaskRuntime confirmFailed = ready(confirmFailedPort, "confirm-failed");
        confirmFailed.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0));
        confirmFailedPort.complete(); confirmFailed.tick();
        confirmFailedPort.pending.completeExceptionally(new java.io.IOException("confirmed disk")); confirmFailed.tick();
        check(confirmFailed.phase() == TaskRuntime.Phase.BLOCKED && confirmFailedPort.moves == 1, "确认写失败不重发已搬动作");
        TaskRuntime restored = new TaskRuntime(new Fake());
        restored.restore(port.writes.get(0), "world", "new-episode", ExecutionPlan.Mode.ONE_RECIPE);
        restored.tick(); check(restored.phase() == TaskRuntime.Phase.BLOCKED, "恢复pending无自动派发权限");
        try { new TaskRuntime.Slot(backpack(0), null, -4294967296L, 64, 64); throw new AssertionError("负数量截断"); }
        catch (IllegalArgumentException expected) { checks++; }
        Fake zeroPort = new Fake(); TaskRuntime zero = new TaskRuntime(zeroPort);
        zero.start(plan("plate", 0), config(), "zero", "episode", ExecutionPlan.Mode.ONE_RECIPE);
        scan(zero);
        check(zeroPort.writes.size() == 1 && zero.phase() == TaskRuntime.Phase.WRITE_CONFIRMED, "零目标完成必须先落盘且仅提交一次");
        zeroPort.complete(); zero.tick();
        int completedReads = zeroPort.reads; scan(zero); scan(zero);
        check(zero.phase() == TaskRuntime.Phase.COMPLETED && zeroPort.reads == completedReads && zeroPort.writes.size() == 1,
                "零目标完成落盘后空闲不扫描不重复写");
        Fake resumePort = new Fake(); TaskRuntime resumed = ready(resumePort, "resume-ready");
        resumed.pause(); resumed.resume("world"); scan(resumed);
        check(resumed.phase() == TaskRuntime.Phase.READY && "READY".equals(resumed.status().get("sessionState")),
                "活动批次恢复必须取得新会话预检权限");
        resumed.transfer(TaskSession.Kind.TAKE, "ore", 1, source(), backpack(0));
        settle(resumed, resumePort);
        check(resumePort.moves == 1 && resumed.phase() == TaskRuntime.Phase.READY, "暂停恢复后可真实取料并重新扫描");
        Fake flowPort = new Fake(); TaskRuntime flow = ready(flowPort, "flow");
        flow.transfer(TaskSession.Kind.TAKE, "ore", 1, source(), backpack(0)); settle(flow, flowPort);
        flow.transfer(TaskSession.Kind.TAKE, "ore", 1, source(), backpack(0)); settle(flow, flowPort);
        check(flowPort.count(source()) == 10 && flowPort.count(backpack(0)) == 2 && flowPort.moves == 2,
                "两次部分取料真实更新纯槽数据且守恒");
        flow.transfer(TaskSession.Kind.FEED, "ore", 2, backpack(0), station()); settle(flow, flowPort);
        check(flowPort.count(backpack(0)) == 0 && flowPort.count(station()) == 2 && flowPort.moves == 3
                && "WAITING_PROCESS".equals(flow.status().get("sessionState")), "取料后整份投料更新真实双端并只进入一次等待");
        Fake stationChangedPort = new Fake(); TaskRuntime stationChanged = ready(stationChangedPort, "station-changed");
        stationChanged.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0));
        stationChangedPort.complete(); stationChanged.tick();
        stationChangedPort.put(station(), "ore", 2);
        stationChangedPort.complete(); stationChanged.tick(); scan(stationChanged);
        check(stationChanged.phase() == TaskRuntime.Phase.READY && stationChangedPort.writes.size() == 2,
                "取料确认只核对当前站点，另一站点旧观察不能冒称同时新鲜");
        stationChanged.transfer(TaskSession.Kind.FEED,"ore",2,backpack(0),station());
        check(stationChanged.phase() == TaskRuntime.Phase.BLOCKED && stationChangedPort.moves == 1
                && stationChangedPort.writes.size() == 2, "到投料站新读发现输入端未记录变化，不追加投料");
        Fake privateFeedPort = new Fake(); privateFeedPort.put(backpack(0), "ore", 3);
        TaskRuntime privateFeed = ready(privateFeedPort, "private-feed");
        privateFeed.transfer(TaskSession.Kind.FEED, "ore", 2, backpack(0), station());
        check(privateFeed.phase() == TaskRuntime.Phase.BLOCKED && privateFeedPort.writes.isEmpty()
                && privateFeedPort.count(backpack(0)) == 3, "同类私人物品不能冒充本批材料投料");
        Fake privateDepositPort = new Fake(); privateDepositPort.put(backpack(0), "ore", 64); privateDepositPort.put(backpack(1), "ore", 3);
        TaskRuntime privateDeposit = ready(privateDepositPort, "private-deposit", plan("ore", 1));
        privateDeposit.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(1)); settle(privateDeposit, privateDepositPort);
        privateDeposit.transfer(TaskSession.Kind.FEED, "ore", 2, backpack(1), station()); settle(privateDeposit, privateDepositPort);
        privateDeposit.transfer(TaskSession.Kind.COLLECT, "ore", 1, station(), backpack(1));
        check(privateDeposit.phase() == TaskRuntime.Phase.BLOCKED && privateDepositPort.moves == 2 && privateDepositPort.writes.size() == 4,
                "无加工适配证明不得把同槽未加工输入收作产物");
        Fake directDepositPort = new Fake(); directDepositPort.put(backpack(0), "ore", 3);
        TaskRuntime directDeposit = ready(directDepositPort, "private-direct-deposit", plan("ore", 1));
        directDeposit.transfer(TaskSession.Kind.DEPOSIT, "ore", 1, backpack(0), source());
        check(directDeposit.phase() == TaskRuntime.Phase.BLOCKED && directDepositPort.moves == 0 && directDepositPort.writes.isEmpty()
                && directDepositPort.count(backpack(0)) == 3, "未有合法收货事实不能存放玩家私人物品");
        Fake recoveryPort = copy(port); TaskRuntime recovery = new TaskRuntime(recoveryPort);
        recovery.restore(port.writes.get(1), "world", "recovered-episode", ExecutionPlan.Mode.ONE_RECIPE);
        scan(recovery);
        check(recovery.phase() == TaskRuntime.Phase.READY && recoveryPort.moves == 0 && recoveryPort.writes.isEmpty(),
                "已确认取料恢复必须完整扫描后就绪，不能重放或重新写记录");
        recovery.transfer(TaskSession.Kind.FEED, "ore", 2, backpack(0), station()); settle(recovery, recoveryPort);
        check(recoveryPort.moves == 1 && recoveryPort.count(station()) == 2, "新代次只执行尚未发生的投料");
        Fake changedRecoveryPort = copy(port); changedRecoveryPort.put(backpack(0), "ore", 3);
        TaskRuntime changedRecovery = new TaskRuntime(changedRecoveryPort);
        changedRecovery.restore(port.writes.get(1), "world", "recovered-episode", ExecutionPlan.Mode.ONE_RECIPE); scan(changedRecovery);
        check(changedRecovery.phase() == TaskRuntime.Phase.BLOCKED && changedRecoveryPort.moves == 0, "恢复现场与已确认槽事实不符时阻断");
        Fake mixedPort = new Fake(); mixedPort.put(backpack(0), "ore", 3);
        TaskRuntime mixed = ready(mixedPort, "mixed-private");
        mixed.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0)); settle(mixed, mixedPort);
        Fake privateRecoveryPort = copy(mixedPort); TaskRuntime privateRecovery = new TaskRuntime(privateRecoveryPort);
        privateRecovery.restore(mixedPort.writes.get(1), "world", "recovered-private", ExecutionPlan.Mode.ONE_RECIPE);
        scan(privateRecovery);
        check(privateRecovery.phase() == TaskRuntime.Phase.READY, "混堆私人物品基线可由首个目标前值重建");
        privateRecovery.transfer(TaskSession.Kind.FEED, "ore", 2, backpack(0), station()); settle(privateRecovery, privateRecoveryPort);
        check(privateRecoveryPort.count(backpack(0)) == 3 && privateRecoveryPort.count(station()) == 2,
                "恢复后仅投两件已取材料，保留三件同类私人混堆");
        Fake waitingPort = copy(flowPort); TaskRuntime waiting = new TaskRuntime(waitingPort);
        waiting.restore(flowPort.writes.get(5), "world", "waiting-recovered", ExecutionPlan.Mode.ONE_RECIPE); scan(waiting);
        check(waiting.phase() == TaskRuntime.Phase.READY && "WAITING_PROCESS".equals(waiting.status().get("sessionState"))
                && waitingPort.moves == 0 && waitingPort.writes.isEmpty(), "完整FEED恢复仅等待加工且不重复投料");
        waiting.transfer(TaskSession.Kind.FEED, "ore", 2, backpack(0), station());
        check(waitingPort.moves == 0 && waitingPort.writes.isEmpty(), "完整投料恢复不产生第二次FEED");
        Fake nbtRecoveryPort = copy(port); nbtRecoveryPort.put(backpack(0), "ore{differentNBT}", 2);
        blockedAfterResume(port.writes.get(1), nbtRecoveryPort, "实际同数量不同NBT");
        Fake limitRecoveryPort = copy(port);
        limitRecoveryPort.slots.put(backpack(0).physicalSlotId(), new TaskRuntime.Slot(backpack(0), "ore", 2, 16, 64));
        blockedAfterResume(port.writes.get(1), limitRecoveryPort, "实际槽上限改变");
        Fake unknownProcessPort = copy(port); unknownProcessPort.put(station(), "ore", 1);
        blockedAfterResume(port.writes.get(1), unknownProcessPort, "未记录原版加工端变化");
        Fake sourceChangedRecoveryPort = copy(port); sourceChangedRecoveryPort.put(source(), "ore", 11);
        blockedAfterResume(port.writes.get(1), sourceChangedRecoveryPort, "真实来源数量改变");
        TaskRuntimeStore.Envelope twoTakes = flowPort.writes.get(3);
        TransferReceipt oldSecond = twoTakes.receipts.get(1);
        Map<String,Object> brokenIntent = new LinkedHashMap<String,Object>(oldSecond.intent.toData());
        brokenIntent.put("sourceBefore", 12L);
        TransferIntent broken = TransferIntent.fromData(brokenIntent);
        List<TransferReceipt> brokenReceipts = new ArrayList<TransferReceipt>(twoTakes.receipts);
        brokenReceipts.set(1, new TransferReceipt(broken, oldSecond.episode, oldSecond.serverSequence,
                broken.item, broken.sourceExpectedAfter, broken.item, broken.targetExpectedAfter));
        try {
            new TaskRuntimeStore.Envelope(twoTakes.session, twoTakes.configuration, null, brokenReceipts);
            throw new AssertionError("单条回执守恒但跨动作源链断开不能进入恢复");
        } catch (IllegalArgumentException expected) { checks++; }
        TaskRuntimeStore.Envelope mixedSaved = privateRecoveryPort.writes.get(1);
        TransferReceipt oldFeed = mixedSaved.receipts.get(1);
        Map<String,Object> wrongReserveData = new LinkedHashMap<String,Object>(oldFeed.intent.toData());
        wrongReserveData.put("sourceReserved", 2L);
        TransferIntent wrongReserve = TransferIntent.fromData(wrongReserveData);
        List<TransferReceipt> wrongReservedReceipts = new ArrayList<TransferReceipt>(mixedSaved.receipts);
        wrongReservedReceipts.set(1, new TransferReceipt(wrongReserve, oldFeed.episode, oldFeed.serverSequence,
                oldFeed.sourceItemAfter, oldFeed.sourceAfter, oldFeed.targetItemAfter, oldFeed.targetAfter));
        TaskRuntimeStore.Envelope wrongReserved = new TaskRuntimeStore.Envelope(mixedSaved.session, mixedSaved.configuration, null, wrongReservedReceipts);
        blockedAfterResume(wrongReserved, copy(privateRecoveryPort), "混堆私人预留不等于本批首触基线");
        List<TaskConfiguration.Binding> sourceInputBindings = new ArrayList<TaskConfiguration.Binding>(config().bindings);
        sourceInputBindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.INPUT, source()));
        TaskConfiguration sourceInputAlias = new TaskConfiguration("world", 1, sourceInputBindings);
        TaskRuntimeStore.Envelope sourceOnlyInput = new TaskRuntimeStore.Envelope(port.writes.get(1).session, sourceInputAlias, null, port.writes.get(1).receipts);
        blockedAfterResume(sourceOnlyInput, copy(port), "非空INPUT只有SOURCE历史不能认作本批FEED");
        Fake partialPort = new Fake(); TaskRuntime partial = ready(partialPort, "partial-feed");
        partial.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0)); settle(partial, partialPort);
        partial.transfer(TaskSession.Kind.FEED, "ore", 1, backpack(0), station()); settle(partial, partialPort);
        blockedAfterResume(partialPort.writes.get(3), copy(partialPort), "部分投料保持UNKNOWN恢复锁");
        firstSourceRecoveryRejected();
        playerAliasRecoveryRejected();
        returnExecutionRejected();
        legacyCollectedHistoryRejected();
        multiBatchRecovery();
        System.out.println("TaskRuntimeTest: " + checks + " checks passed");
    }
    private static void blockedAfterResume(TaskRuntimeStore.Envelope saved, Fake port, String reason) {
        TaskRuntime runtime = new TaskRuntime(port);
        runtime.restore(saved, "world", "blocked-recovery", ExecutionPlan.Mode.ONE_RECIPE); scan(runtime);
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED && port.moves == 0 && port.writes.isEmpty(), reason + "恢复阻断");
        runtime.pause(); runtime.resume("world"); scan(runtime);
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED && port.moves == 0 && port.writes.isEmpty(), reason + "不能经暂停恢复绕过");
        try { runtime.transfer(TaskSession.Kind.FEED, "ore", 1, backpack(0), station()); throw new AssertionError("阻断态不应接受投料"); }
        catch (IllegalStateException expected) { checks++; }
        check(port.moves == 0 && port.writes.isEmpty(), reason + "无物理或文件副作用");
    }
    private static void firstSourceRecoveryRejected() {
        TaskSession session = new TaskSession(plan(), "first-source", "world"); session.start(); begin(session);
        Fake port = new Fake(); port.put(backpack(0), "ore", 3);
        List<TransferReceipt> receipts = new ArrayList<TransferReceipt>();
        record(session, port, receipts, TaskSession.Kind.FEED, 2, backpack(0), station(), 0);
        TaskRuntimeStore.Envelope saved = new TaskRuntimeStore.Envelope(session.checkpoint(), config(), null, receipts);
        blockedAfterResume(saved, copy(port), "玩家槽首触为源没有私人基线");
    }
    private static void playerAliasRecoveryRejected() {
        for (TaskSession.Kind kind : new TaskSession.Kind[] {TaskSession.Kind.TAKE, TaskSession.Kind.COLLECT, TaskSession.Kind.RETURN}) {
            ExecutionPlan plan = kind == TaskSession.Kind.RETURN
                    ? ExecutionPlan.compile("returns-snapshot", Collections.singletonList(new ExecutionPlan.Node(0, "return-recipe", "plate", 1, 1,
                            Collections.singletonMap("ore", 2L), Collections.singletonMap("ore", 1L), Collections.<Integer>emptyList(), true)), Collections.singletonList(0))
                    : kind == TaskSession.Kind.COLLECT ? plan("ore", 1) : plan();
            TaskSession session = new TaskSession(plan, "player-alias-" + kind.name(), "world"); session.start(); begin(session);
            Fake port = new Fake(); port.put(backpack(1), "ore", 2);
            List<TransferReceipt> receipts = new ArrayList<TransferReceipt>();
            if (kind != TaskSession.Kind.TAKE) {
                record(session, port, receipts, TaskSession.Kind.TAKE, 2, source(), backpack(0), 0);
                record(session, port, receipts, TaskSession.Kind.FEED, 2, backpack(0), station(), 0);
            }
            record(session, port, receipts, kind, 1, backpack(1), backpack(0), 0);
            List<TaskConfiguration.Binding> bindings = new ArrayList<TaskConfiguration.Binding>(config().bindings);
            TaskConfiguration.Role role = kind == TaskSession.Kind.TAKE ? TaskConfiguration.Role.SOURCE
                    : kind == TaskSession.Kind.COLLECT ? TaskConfiguration.Role.OUTPUT : TaskConfiguration.Role.RETURN;
            bindings.add(new TaskConfiguration.Binding(0, role, backpack(1)));
            TaskConfiguration aliases = new TaskConfiguration("world", 1, bindings);
            TaskRuntimeStore.Envelope saved = new TaskRuntimeStore.Envelope(session.checkpoint(), aliases, null, receipts);
            blockedAfterResume(saved, copy(port), kind.name() + "角色别名不能绕过PLAYER源私人基线");
        }
    }
    private static void multiBatchRecovery() {
        ExecutionPlan plan = ExecutionPlan.compile("multi-snapshot", Collections.singletonList(new ExecutionPlan.Node(0, "identity-recipe", "ore", 3, 1,
                Collections.singletonMap("ore", 1L), Collections.<String,Long>emptyMap(), Collections.<Integer>emptyList(), true)), Collections.singletonList(0));
        TaskSession session = new TaskSession(plan, "multi", "world"); session.start();
        Fake history = new Fake(); history.put(backpack(0), "ore", 3);
        List<TransferReceipt> receipts = new ArrayList<TransferReceipt>();
        for (int batch = 0; batch < 2; batch++) {
            begin(session);
            record(session, history, receipts, TaskSession.Kind.TAKE, 1, source(), backpack(0), 0);
            record(session, history, receipts, TaskSession.Kind.FEED, 1, backpack(0), station(), 3);
            record(session, history, receipts, TaskSession.Kind.COLLECT, 1, station(), backpack(0), 0);
            record(session, history, receipts, TaskSession.Kind.DEPOSIT, 1, backpack(0), source(), 3);
            session.finishBatch();
        }
        begin(session); record(session, history, receipts, TaskSession.Kind.TAKE, 1, source(), backpack(0), 0);
        check(session.activeBatchFirstRecord() == 8, "多批同槽当前批次边界来自已验证BatchLog");
        TaskRuntimeStore.Envelope saved = new TaskRuntimeStore.Envelope(session.checkpoint(), config(), null, receipts);
        Fake actual = copy(history); TaskRuntime runtime = new TaskRuntime(actual);
        runtime.restore(saved, "world", "multi-recovered", ExecutionPlan.Mode.ONE_RECIPE); scan(runtime);
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED && actual.moves == 0 && actual.writes.isEmpty(),
                "多批纯日志含历史COLLECT但无加工证明，不能授予产品执行权限");
        runtime.pause(); runtime.resume("world"); scan(runtime);
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED && actual.moves == 0 && actual.writes.isEmpty(),
                "多批历史加工缺证据不能经暂停恢复绕过");
    }
    private static void returnExecutionRejected() {
        ExecutionPlan plan = ExecutionPlan.compile("return-execution", Collections.singletonList(new ExecutionPlan.Node(0, "return-recipe", "plate", 1, 1,
                Collections.singletonMap("ore", 2L), Collections.singletonMap("ore", 1L), Collections.<Integer>emptyList(), true)), Collections.singletonList(0));
        List<TaskConfiguration.Binding> bindings = new ArrayList<TaskConfiguration.Binding>(config().bindings);
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.RETURN, station()));
        Fake port = new Fake(); TaskRuntime runtime = new TaskRuntime(port);
        runtime.start(plan, new TaskConfiguration("world", 1, bindings), "return-unsupported", "episode", ExecutionPlan.Mode.ONE_RECIPE); scan(runtime);
        runtime.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), backpack(0)); settle(runtime, port);
        runtime.transfer(TaskSession.Kind.FEED, "ore", 2, backpack(0), station()); settle(runtime, port);
        runtime.transfer(TaskSession.Kind.RETURN, "ore", 1, station(), backpack(0));
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED && port.moves == 2 && port.writes.size() == 4,
                "无加工适配证明不能把未消耗输入冒充返还物");
    }
    private static void legacyCollectedHistoryRejected() {
        // 仅构造旧纯状态日志，刻意不经产品执行器；这些日志并不证明实际加工发生。
        TaskSession session = new TaskSession(plan("ore", 1), "legacy-collected", "world"); session.start(); begin(session);
        Fake port = new Fake(); port.put(backpack(0), "ore", 3);
        List<TransferReceipt> receipts = new ArrayList<TransferReceipt>();
        record(session, port, receipts, TaskSession.Kind.TAKE, 2, source(), backpack(0), 0);
        record(session, port, receipts, TaskSession.Kind.FEED, 2, backpack(0), station(), 3);
        record(session, port, receipts, TaskSession.Kind.COLLECT, 1, station(), backpack(0), 0);
        TaskRuntimeStore.Envelope saved = new TaskRuntimeStore.Envelope(session.checkpoint(), config(), null, receipts);
        check(saved.receipts.size() == 3, "Store仍能严格保留旧纯COLLECT日志用于人工核对");
        blockedAfterResume(saved, copy(port), "旧收货日志没有加工证明");
        record(session, port, receipts, TaskSession.Kind.DEPOSIT, 1, backpack(0), source(), 3);
        TaskRuntimeStore.Envelope deposited = new TaskRuntimeStore.Envelope(session.checkpoint(), config(), null, receipts);
        blockedAfterResume(deposited, copy(port), "旧收货存放日志不能单靠守恒冒充加工完成");
    }
    private static void begin(TaskSession session) {
        if (!session.approvePrecheck(session.generation(), session.taskId, session.plan.snapshotId, session.worldKey,
                true, true, true, ExecutionPlan.Mode.ONE_RECIPE, 1, TaskSession.Processing.CLEAR)) { throw new AssertionError("纯日志批次无法预检"); }
        session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
    }
    private static void record(TaskSession session, Fake port, List<TransferReceipt> receipts, TaskSession.Kind kind, long count,
            TaskConfiguration.Endpoint source, TaskConfiguration.Endpoint target, long reserved) {
        TaskRuntime.Slot from = port.read(source), to = port.read(target);
        boolean decreases = kind == TaskSession.Kind.FEED || kind == TaskSession.Kind.DEPOSIT;
        TaskSession.Pending pending = session.begin(kind, "ore", count, decreases ? from.count : to.count);
        long sequence = receipts.size() * 2L + 1;
        TransferIntent intent = new TransferIntent(session.taskId, session.plan.snapshotId, session.generation(), pending.actionId,
                1, "history-episode", sequence, kind, "ore", count, source, target, from.count, to.count, 64, 64, reserved, 0);
        TransferReceipt receipt = port.execute(intent, "history-episode", sequence + 1);
        if (!session.confirm(pending.actionId, pending.generation, decreases ? receipt.sourceAfter : receipt.targetAfter)) {
            throw new AssertionError("纯日志确认失败");
        }
        receipts.add(receipt);
    }
    private static Fake copy(Fake source) { Fake result = new Fake(); result.slots.clear(); result.slots.putAll(source.slots); return result; }
    private static TaskRuntime ready(Fake port, String task) {
        return ready(port, task, plan());
    }
    private static TaskRuntime ready(Fake port, String task, ExecutionPlan plan) {
        TaskRuntime runtime = new TaskRuntime(port); runtime.start(plan, config(), task, "episode", ExecutionPlan.Mode.ONE_RECIPE);
        scan(runtime); return runtime;
    }
    private static void scan(TaskRuntime runtime) { for (int i = 0; i < 8; i++) { runtime.tick(); } }
    private static void settle(TaskRuntime runtime, Fake port) {
        check(runtime.phase() == TaskRuntime.Phase.WRITE_PENDING, "合法动作先提交pending");
        port.complete(); runtime.tick();
        check(runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED, "真实双端转移后等待确认落盘");
        port.complete(); runtime.tick(); scan(runtime);
        check(runtime.phase() == TaskRuntime.Phase.READY, "确认落盘和完整新扫描后才重新就绪");
    }
    private static ExecutionPlan plan() {
        return plan("plate", 1);
    }
    private static ExecutionPlan plan(String output, long target) {
        return ExecutionPlan.compile("snap", Collections.singletonList(new ExecutionPlan.Node(0, "recipe", output, target, 1,
                Collections.singletonMap("ore", 2L), Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true)),
                Collections.singletonList(0));
    }
    private static TaskConfiguration.Endpoint source() {
        return TaskConfiguration.Endpoint.block("world", 0, 0, 4, 0, "vanilla-chest", 1, 0, -1);
    }
    private static TaskConfiguration.Endpoint backpack(int slot) {
        return TaskConfiguration.Endpoint.player("world", 0, "00000000-0000-0000-0000-000000000001", "vanilla-player", 1, slot);
    }
    private static TaskConfiguration.Endpoint station() {
        return TaskConfiguration.Endpoint.block("world", 0, 1, 4, 0, "minecraft-chest", 1, 0, -1);
    }
    private static TaskConfiguration config() {
        List<TaskConfiguration.Binding> bindings = new ArrayList<TaskConfiguration.Binding>();
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.SOURCE, source()));
        TaskConfiguration.Endpoint station = station();
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.INPUT, station));
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.OUTPUT, station));
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.DEPOSIT, source()));
        for (int i = 0; i < 36; i++) { bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.BACKPACK, backpack(i))); }
        return new TaskConfiguration("world", 1, bindings);
    }
    private static final class Fake implements TaskRuntime.Ports {
        int reads; int moves; boolean full; boolean processing; boolean futureReceipt;
        final List<TaskRuntimeStore.Envelope> writes = new ArrayList<TaskRuntimeStore.Envelope>();
        final Map<String, TaskRuntime.Slot> slots = new LinkedHashMap<String, TaskRuntime.Slot>();
        CompletableFuture<Void> pending;
        Fake() {
            put(source(), "ore", 12); put(station(), null, 0);
            for (int i = 0; i < 36; i++) { put(backpack(i), null, 0); }
        }
        @Override public TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint) {
            reads++;
            boolean occupied = full && endpoint.location == TaskConfiguration.Location.PLAYER || processing && endpoint.x == 1;
            if (occupied) { return new TaskRuntime.Slot(endpoint, "private", 64, 64, 64); }
            return slots.get(endpoint.physicalSlotId());
        }
        @Override public Future<Void> write(TaskRuntimeStore.Envelope envelope) {
            writes.add(envelope); pending = new CompletableFuture<Void>(); return pending;
        }
        @Override public TransferReceipt execute(TransferIntent intent, String episode, long sequence) {
            TaskRuntime.Slot from = read(intent.source), to = read(intent.target);
            if (!intent.item.equals(from.item) || from.count != intent.sourceBefore || to.count != intent.targetBefore
                    || to.item != null && !intent.item.equals(to.item)) { throw new AssertionError("真实双端与意图不符"); }
            put(intent.source, intent.sourceExpectedAfter == 0 ? null : from.item, from.count - intent.count);
            put(intent.target, from.item, to.count + intent.count);
            moves++;
            TaskRuntime.Slot actualSource = read(intent.source), actualTarget = read(intent.target);
            return new TransferReceipt(intent, episode, sequence + (futureReceipt ? 1 : 0), actualSource.item, actualSource.count,
                    actualTarget.item, actualTarget.count);
        }
        void put(TaskConfiguration.Endpoint endpoint, String identity, long count) {
            slots.put(endpoint.physicalSlotId(), new TaskRuntime.Slot(endpoint, identity, count, 64, 64));
        }
        int count(TaskConfiguration.Endpoint endpoint) { return slots.get(endpoint.physicalSlotId()).count; }
        void complete() { pending.complete(null); }
    }
    private static void check(boolean value, String message) { if (!value) { throw new AssertionError(message); } checks++; }
}
