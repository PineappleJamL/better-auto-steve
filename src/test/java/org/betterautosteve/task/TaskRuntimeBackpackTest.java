package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import static org.betterautosteve.task.TaskRuntimeLogisticsTest.bag;
import static org.betterautosteve.task.TaskRuntimeLogisticsTest.input;
import static org.betterautosteve.task.TaskRuntimeLogisticsTest.output;

public final class TaskRuntimeBackpackTest {
    private TaskRuntimeBackpackTest() {}

    public static void main(String[] args) {
        ExecutionPlan.Node node = new ExecutionPlan.Node(0, "smelt-ore", "ingot", 1, 1,
                Collections.singletonMap("ore", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        List<Integer> selected = Collections.singletonList(0);
        ExecutionPlan plan = ExecutionPlan.compile("snapshot", Collections.singletonList(node), selected)
                .selectConfiguredNodes(selected);
        List<Binding> bindings = new ArrayList<>();
        bindings.add(new Binding(0, Role.INPUT, input()));
        bindings.add(new Binding(0, Role.OUTPUT, output()));
        TaskRuntimeLogisticsTest.Fake port = new TaskRuntimeLogisticsTest.Fake(0);
        for (int slot = 0; slot < 36; slot++) {
            bindings.add(new Binding(0, Role.BACKPACK, bag(slot)));
            port.put(bag(slot), "unrelated", 64);
        }
        // 投入一件后仍有一件矿石占槽，确保缺乏的是取产物空间。
        port.put(bag(0), "ore", 2);
        TaskRuntime runtime = new TaskRuntime(port);
        TaskConfiguration config = new TaskConfiguration("world", 1, bindings).withBackpackOutput();
        MachineInputConfiguration edit = MachineInputConfiguration.empty(plan, 0).assign(0, "ore").quantity(0, 1);
        TaskRuntime interrupted = new TaskRuntime(port);
        interrupted.startStockAwareLogistics(plan, config, "interrupted", "episode", ExecutionPlan.Mode.ONE_RECIPE,
                Collections.singletonList(edit), Collections.emptyList());
        interrupted.pause();
        check(!interrupted.canReplanAtBoundary(), "首次库存检查未完成时重新开始应先检查库存");
        interrupted.recheckConfiguredTask("world");
        tickUntil(interrupted, port, () -> interrupted.phase() == TaskRuntime.Phase.READY);
        check(port.last.restore("world").stockPlan() != null, "中断首次检查后可保存完整库存决定");

        runtime.startStockAwareLogistics(plan, config, "task", "episode", ExecutionPlan.Mode.ONE_RECIPE,
                Collections.singletonList(edit), Collections.emptyList());
        tickUntil(runtime, port, () -> runtime.phase() == TaskRuntime.Phase.READY);
        runtime.enableAutomaticLogistics();
        tickUntil(runtime, port, () -> port.feeds == 1 && port.last.pendingIntent == null
                && runtime.phase() == TaskRuntime.Phase.READY);
        check(port.count(input()) == 1 && port.count(bag(0)) == 1 && port.takes == 0,
                "背包直供一件矿石，无需仓储或接收容器");

        port.put(input(), null, 0);
        port.put(output(), "ingot", 1);
        tickUntil(runtime, port, () -> runtime.phase() == TaskRuntime.Phase.BLOCKED);
        check(runtime.reason().contains("背包物品栏不足"), "收取产物时应显示背包物品栏不足");
        check(port.count(output()) == 1 && port.collects.isEmpty() && port.feeds == 1,
                "背包满时保留机器中的产物和已确认的投料");
        check(!runtime.canReplanAtBoundary(), "尚未收货的投料须继续由原任务记录约束");

        port.put(bag(35), null, 0);
        for (int ticks = 0; ticks < 25; ticks++) { runtime.tick(); }
        check(runtime.phase() == TaskRuntime.Phase.BLOCKED && port.count(output()) == 1,
                "玩家腾位后等待再次点击开始");
        // 等待期间的背包腾位由玩家完成，再次点击开始时才读取新库存。
        runtime.recheckConfiguredTask("world");
        tickUntil(runtime, port, () -> runtime.phase() == TaskRuntime.Phase.READY);
        runtime.enableAutomaticLogistics();
        tickUntil(runtime, port, () -> runtime.phase() == TaskRuntime.Phase.COMPLETED);
        check(port.feeds == 1 && port.takes == 0 && port.count(input()) == 0, "再次开始时不得重复投入矿石");
        check(port.count(output()) == 0 && port.count(bag(35)) == 1
                && "ingot".equals(port.read(bag(35)).item) && port.deposits.isEmpty(),
                "产物只收进实际腾出的背包槽");
        TaskSession saved = TaskRuntimeStore.Envelope.fromData(port.last.toData()).restore("world");
        check(saved.records().size() == 2 && saved.records().get(0).action.kind == TaskSession.Kind.FEED
                && saved.records().get(1).action.kind == TaskSession.Kind.COLLECT,
                "重新核对背包后仍可重放同一份投料和取货记录");
        System.out.println("TaskRuntimeBackpackTest: passed");
    }

    private static void tickUntil(TaskRuntime runtime, TaskRuntimeLogisticsTest.Fake port, BooleanSupplier done) {
        for (int ticks = 0; ticks < 240 && !done.getAsBoolean(); ticks++) {
            if (port.pending != null) { port.pending.complete(null); }
            runtime.tick();
        }
        check(done.getAsBoolean(), "未到达预期状态 " + runtime.phase() + " / " + runtime.reason());
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }
}
