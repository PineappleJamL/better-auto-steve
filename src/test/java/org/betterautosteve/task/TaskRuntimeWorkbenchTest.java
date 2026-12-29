package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** 验证唯一协调器的加工授权；Fake仅提供游戏端事实，不替代真实隔离验收。 */
public final class TaskRuntimeWorkbenchTest {
    private static int checks;
    private TaskRuntimeWorkbenchTest() {}
    public static void main(String[] arguments) {
        Fake port = new Fake(); TaskRuntime runtime = loaded(port);
        check(port.stationReads == 0 && port.validations > 0, "工作台只走站点认证，不伪装箱槽读取");
        craft(runtime);
        check(runtime.phase() == TaskRuntime.Phase.WRITE_PENDING && port.crafts == 0
                && port.writes.get(2).pendingWorkbench != null, "加工意图落盘前不调用原生加工");
        runtime.tick(); check(port.crafts == 0, "等待写成功期间加工保持零次");
        TaskRuntimeStore.Envelope pending = port.writes.get(2);
        port.complete(); runtime.tick();
        check(port.crafts == 1 && runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED
                && port.writes.size() == 4, "pending成功后只加工一次并写多槽确认");
        runtime.tick(); check(port.crafts == 1, "确认未落盘不再次加工");
        TaskRuntimeStore.Envelope confirmed = port.writes.get(3);
        port.complete(); runtime.tick(); scan(runtime);
        check(runtime.phase() == TaskRuntime.Phase.READY && "WAITING_PROCESS".equals(runtime.status().get("sessionState")),
                "加工确认落盘与新扫描后重新就绪且不追加投料");
        check(((Number) runtime.status().get("workbenchReceiptCount")).intValue() == 1
                && port.count(bag(0)) == 1 && "plate".equals(port.read(bag(0)).item), "独立加工回执计数与真实背包结果一致");
        TaskRuntime pendingRestore = new TaskRuntime(copy(port));
        pendingRestore.restore(pending, "world", "restart", ExecutionPlan.Mode.ONE_RECIPE); scan(pendingRestore);
        check(pendingRestore.phase() == TaskRuntime.Phase.BLOCKED, "加工pending恢复保守阻断不自动重发");
        pendingRestore.pause(); pendingRestore.resume("world"); scan(pendingRestore);
        check(pendingRestore.phase() == TaskRuntime.Phase.BLOCKED, "暂停恢复不能绕过未闭合加工");
        Fake recoveredPort = copy(port); TaskRuntime restored = new TaskRuntime(recoveredPort);
        restored.restore(confirmed, "world", "restart", ExecutionPlan.Mode.ONE_RECIPE); scan(restored);
        check(restored.phase() == TaskRuntime.Phase.READY && recoveredPort.crafts == 0,
                "完整加工现场匹配后恢复但不重发加工");
        restored.transfer(TaskSession.Kind.DEPOSIT, "plate", 1, bag(0), source());
        recoveredPort.complete(); restored.tick(); recoveredPort.complete(); restored.tick(); scan(restored);
        check(restored.phase() == TaskRuntime.Phase.READY && recoveredPort.count(source()) == 1,
                "恢复产物保留任务归属并允许合法存放");
        TaskRuntime deposited = new TaskRuntime(copy(recoveredPort));
        deposited.restore(recoveredPort.writes.get(1), "world", "third", ExecutionPlan.Mode.ONE_RECIPE); scan(deposited);
        check(deposited.phase() == TaskRuntime.Phase.READY, "TAKE加工DEPOSIT混合历史按动作顺序恢复");
        Fake altered = copy(port); altered.put(bag(1), "private", 1);
        TaskRuntime changedRestore = new TaskRuntime(altered);
        changedRestore.restore(confirmed, "world", "changed", ExecutionPlan.Mode.ONE_RECIPE); scan(changedRestore);
        check(changedRestore.phase() == TaskRuntime.Phase.BLOCKED, "加工完整36槽现场变化也阻断恢复");

        Fake pausedPort = new Fake(); TaskRuntime paused = loaded(pausedPort); craft(paused);
        paused.pause(); pausedPort.complete(); scan(paused);
        check(paused.phase() == TaskRuntime.Phase.PAUSED && pausedPort.crafts == 0, "暂停后晚到pending写成功不能加工");
        Fake changedPort = new Fake(); TaskRuntime changed = loaded(changedPort); craft(changed);
        changedPort.put(bag(0), "ore", 3); changedPort.complete(); changed.tick();
        check(changed.phase() == TaskRuntime.Phase.BLOCKED && changedPort.crafts == 0, "文件等待中改包在原生加工前阻断");
        Fake earlyPort = new Fake(); TaskRuntime early = ready(earlyPort); craft(early);
        check(early.phase() == TaskRuntime.Phase.BLOCKED && earlyPort.writes.isEmpty(), "材料未取齐不写加工pending");
        Fake wrongPort = new Fake(); TaskRuntime wrong = loaded(wrongPort);
        wrong.craft("other", "plate", 1, 1, inputs(), grid(), station());
        check(wrong.phase() == TaskRuntime.Phase.BLOCKED && wrongPort.writes.size() == 2, "其他选定路线不能覆盖冻结路线");
        Fake privatePort = new Fake(); privatePort.put(bag(0), "ore", 3); TaskRuntime privateTask = loaded(privatePort);
        craft(privateTask); privatePort.complete(); privateTask.tick(); privatePort.complete(); privateTask.tick(); scan(privateTask);
        check(privateTask.phase() == TaskRuntime.Phase.READY && privatePort.count(bag(0)) == 3
                && "ore".equals(privatePort.read(bag(0)).item) && "plate".equals(privatePort.read(bag(1)).item),
                "同堆私人预留保留，只消费任务取入的两件");
        Fake privateRecoveredPort = copy(privatePort); TaskRuntime privateRecovered = new TaskRuntime(privateRecoveredPort);
        privateRecovered.restore(privatePort.writes.get(3), "world", "private-restart", ExecutionPlan.Mode.ONE_RECIPE); scan(privateRecovered);
        check(privateRecovered.phase() == TaskRuntime.Phase.READY, "混堆私人材料加工后恢复保留本批基线");
        privateRecovered.transfer(TaskSession.Kind.DEPOSIT, "plate", 1, bag(1), source());
        privateRecoveredPort.complete(); privateRecovered.tick(); privateRecoveredPort.complete(); privateRecovered.tick(); scan(privateRecovered);
        check(privateRecovered.phase() == TaskRuntime.Phase.READY && privateRecoveredPort.count(bag(0)) == 3,
                "加工恢复后存放新产物不动混堆私人材料");
        for (boolean nullResult : new boolean[] {false, true}) {
            Fake failedTransferPort = new Fake(); failedTransferPort.failWrite = 2; failedTransferPort.nullWrite = nullResult;
            TaskRuntime failedTransfer = ready(failedTransferPort);
            failedTransfer.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), bag(0));
            failedTransferPort.complete(); failedTransfer.tick();
            check(failedTransfer.phase() == TaskRuntime.Phase.BLOCKED, "搬运确认同步写失败阻断");
            failedTransfer.pause(); failedTransfer.resume("world"); scan(failedTransfer);
            check(failedTransfer.phase() == TaskRuntime.Phase.BLOCKED, "搬运确认同步写失败不能暂停恢复绕过");
            Fake failedCraftPort = new Fake(); TaskRuntime failedCraft = loaded(failedCraftPort);
            failedCraftPort.failWrite = 4; failedCraftPort.nullWrite = nullResult; craft(failedCraft);
            failedCraftPort.complete(); failedCraft.tick();
            check(failedCraft.phase() == TaskRuntime.Phase.BLOCKED && failedCraftPort.crafts == 1, "加工确认同步写失败不重发");
            failedCraft.pause(); failedCraft.resume("world"); scan(failedCraft);
            check(failedCraft.phase() == TaskRuntime.Phase.BLOCKED && failedCraftPort.crafts == 1, "加工确认同步写失败不能暂停恢复绕过");
        }
        System.out.println("TaskRuntimeWorkbenchTest: " + checks + " checks passed");
    }
    static TaskRuntime loaded(Fake port) { return loaded(port, 1); }
    static TaskRuntime loaded(Fake port, int target) {
        TaskRuntime runtime = ready(port, target);
        runtime.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), bag(0));
        check(runtime.phase() == TaskRuntime.Phase.WRITE_PENDING, "取料先写pending");
        port.complete(); runtime.tick(); port.complete(); runtime.tick(); scan(runtime);
        check(runtime.phase() == TaskRuntime.Phase.READY, "真实完整材料取齐后可加工");
        return runtime;
    }
    private static TaskRuntime ready(Fake port) { return ready(port, 1); }
    private static TaskRuntime ready(Fake port, int target) {
        TaskRuntime runtime = new TaskRuntime(port); runtime.start(plan(target), config(), "task", "episode", ExecutionPlan.Mode.ONE_RECIPE);
        scan(runtime); check(runtime.phase() == TaskRuntime.Phase.READY, "完整工作台配置预检就绪"); return runtime;
    }
    static void craft(TaskRuntime runtime) { craft(runtime, 1); }
    static void craft(TaskRuntime runtime, int target) { runtime.craft("recipe", "plate", target, 1, inputs(), grid(), station()); }
    static void scan(TaskRuntime runtime) { for (int i = 0; i < 8; i++) { runtime.tick(); } }
    private static Map<String, Long> inputs() { return Collections.singletonMap("ore", 2L); }
    private static List<String> grid() {
        List<String> result = new ArrayList<String>(Collections.nCopies(9, (String) null)); result.set(0, "ore"); result.set(1, "ore"); return result;
    }
    private static ExecutionPlan plan(int target) {
        return ExecutionPlan.compile("snap", Collections.singletonList(new ExecutionPlan.Node(0, "recipe", "plate", target, 1,
                inputs(), Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true)), Collections.singletonList(0));
    }
    static TaskConfiguration.Endpoint source() { return TaskConfiguration.Endpoint.block("world", 0, 0, 4, 0, "minecraft-chest", 1, 0, -1); }
    private static TaskConfiguration.Endpoint station() { return TaskConfiguration.Endpoint.block("world", 0, 1, 4, 0, "minecraft-workbench", 1, 0, -1); }
    static TaskConfiguration.Endpoint bag(int slot) { return TaskConfiguration.Endpoint.player("world", 0,
            "00000000-0000-0000-0000-000000000001", "player-main", 1, slot); }
    private static TaskConfiguration config() {
        List<TaskConfiguration.Binding> bindings = new ArrayList<TaskConfiguration.Binding>();
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.SOURCE, source()));
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.INPUT, station()));
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.OUTPUT, station()));
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.DEPOSIT, source()));
        for (int i = 0; i < 36; i++) { bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.BACKPACK, bag(i))); }
        return new TaskConfiguration("world", 1, bindings);
    }
    private static Fake copy(Fake source) { Fake result = new Fake(); result.slots.clear(); result.slots.putAll(source.slots); return result; }
    static final class Fake implements TaskRuntime.Ports {
        final Map<String, TaskRuntime.Slot> slots = new LinkedHashMap<String, TaskRuntime.Slot>();
        final List<TaskRuntimeStore.Envelope> writes = new ArrayList<TaskRuntimeStore.Envelope>();
        CompletableFuture<Void> writing; int failWrite; boolean nullWrite; int crafts; int validations; int stationReads;
        Fake() { put(source(), "ore", 2); for (int i = 0; i < 36; i++) { put(bag(i), null, 0); } }
        void put(TaskConfiguration.Endpoint endpoint, String item, int count) { slots.put(endpoint.physicalSlotId(), new TaskRuntime.Slot(endpoint, item, count, 64, 64)); }
        int count(TaskConfiguration.Endpoint endpoint) { return slots.get(endpoint.physicalSlotId()).count; }
        void complete() { writing.complete(null); }
        @Override public TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint) {
            if ("minecraft-workbench".equals(endpoint.adapter)) { stationReads++; throw new AssertionError("无库存工作台不能读箱API"); }
            return slots.get(endpoint.physicalSlotId());
        }
        @Override public Future<Void> write(TaskRuntimeStore.Envelope envelope) {
            writes.add(envelope);
            if (writes.size() == failWrite) { if (nullWrite) { return null; } throw new IllegalStateException("disk synchronous"); }
            writing = new CompletableFuture<Void>(); return writing;
        }
        @Override public void validateWorkbench(TaskConfiguration.Endpoint endpoint) {
            if (!endpoint.toData().equals(station().toData())) { throw new AssertionError("工作台站点不符"); } validations++;
        }
        @Override public TransferReceipt execute(TransferIntent intent, String episode, long sequence) {
            TaskRuntime.Slot before = read(intent.source), target = read(intent.target);
            put(intent.source, before.count == intent.count ? null : before.item, (int) (before.count - intent.count));
            put(intent.target, before.item, (int) (target.count + intent.count));
            TaskRuntime.Slot from = read(intent.source), to = read(intent.target);
            return new TransferReceipt(intent, episode, sequence, from.item, from.count, to.item, to.count);
        }
        @Override public WorkbenchTransaction.Receipt craft(WorkbenchTransaction.Intent intent, String episode, long sequence) {
            crafts++;
            for (Integer slot : intent.grid) {
                if (slot < 0) { continue; }
                TaskRuntime.Slot value = read(bag(slot)); put(bag(slot), value.count == 1 ? null : value.item, value.count - 1);
            }
            for (int slot = 0; slot < 36; slot++) {
                TaskRuntime.Slot value = read(bag(slot));
                if (value.item == null || intent.output.equals(value.item)) { put(bag(slot), intent.output, value.count + (int) intent.outputCount); break; }
            }
            List<WorkbenchTransaction.Stack> after = new ArrayList<WorkbenchTransaction.Stack>();
            for (int slot = 0; slot < 36; slot++) { TaskRuntime.Slot actual = read(bag(slot)); after.add(stack(actual.item, actual.count)); }
            return new WorkbenchTransaction.Receipt(intent, episode, sequence, after,
                    Collections.nCopies(9, stack(null, 0)), stack(intent.output, (int) intent.outputCount), "net.minecraft.inventory.SlotCrafting");
        }
        private static WorkbenchTransaction.Stack stack(String item, int count) { return new WorkbenchTransaction.Stack(item, count, 64, 64); }
    }
    private static void check(boolean value, String message) { if (!value) { throw new AssertionError(message); } checks++; }
}
