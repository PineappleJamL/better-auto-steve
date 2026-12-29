package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;

/** 仅验证真实协调器对完整共享来源范围的扫描和择槽；内存Port不代表原生机器或实机许可。 */
public final class TaskRuntimeSharedStorageTest {
    private static int checks;
    private TaskRuntimeSharedStorageTest() {}

    public static void main(String[] args) {
        legacyScopeDoesNotExpand();
        arrivalAndFullScan();
        automaticSlotSelection();
        changedAfterScan();
        changedWhilePending();
        serialFinishBarrier();
        System.out.println("TaskRuntimeSharedStorageTest: " + checks + " checks passed");
    }

    private static void legacyScopeDoesNotExpand() {
        Fixture legacy = new Fixture(false, 1);
        legacy.scan();
        check(legacy.runtime.phase() == TaskRuntime.Phase.BLOCKED && legacy.port.delegate.writes.isEmpty()
                        && legacy.port.delegate.count(chest(26)) == 9,
                "旧仅slot0授权仍不能发现26槽材料，不静默升级为整箱来源");
        check(((Map<?, ?>)legacy.runtime.status().get("missingMaterials")).get("ore").equals(9L),
                "旧来源槽未有材料明确缺料，不能把未授权26槽计入供应");
    }

    private static void arrivalAndFullScan() {
        Fixture fixture = new Fixture(false, 27);
        fixture.port.arrived = false;
        for (int tick = 0; tick < 8; tick++) { fixture.runtime.tick(); }
        check(fixture.runtime.phase() == TaskRuntime.Phase.SCANNING && fixture.port.blockReads == 0
                        && fixture.port.delegate.writes.isEmpty(), "未到站不读取任何外部槽、不生成写前意图");
        check(fixture.port.bagReads == 36, "未到站仅固定真实随身背包的私人基线");
        fixture.port.arrived = true;
        fixture.scan();
        check(fixture.runtime.phase() == TaskRuntime.Phase.READY, "到站真实扫描后发现slot26材料并就绪");
        check(fixture.port.chestScanReads == 27 && fixture.port.scannedChestSlots.size() == 27,
                "完整来源逐槽扫描27格，不能只扫曾经有材料的0槽");
        check(fixture.port.scannedPhysical.size() == 64 && fixture.port.scannedBagSlots.size() == 36,
                "扫描包含完整27箱槽、36背包与工作台站点，共64物理端点");
        check(fixture.port.delegate.writes.isEmpty() && fixture.port.transfers.isEmpty(), "扫描本身不取料或写加工事实");
    }

    private static void automaticSlotSelection() {
        Fixture fixture = new Fixture(false, 27);
        fixture.scan(); fixture.enable(); fixture.drive();
        check(fixture.runtime.phase() == TaskRuntime.Phase.COMPLETED && fixture.port.delegate.crafts == 1,
                "材料换到26槽仍由唯一协调器自动取齐和加工");
        TransferIntent take = firstTake(fixture.port);
        check(take.source.toData().equals(chest(26).toData()) && take.count == 9,
                "实际取料意图选择当前有材料的26槽而非旧固定0槽");
        check(fixture.port.delegate.count(chest(26)) == 0 && fixture.port.delegate.count(chest(0)) == 9,
                "原料实际消耗，真实内存Port产物存到原配置去向，非以扫描预测确认");
    }

    private static void changedAfterScan() {
        Fixture fixture = new Fixture(false, 27);
        fixture.scan(); fixture.enable();
        fixture.port.delegate.put(chest(26), null, 0);
        fixture.port.delegate.put(chest(25), "ore", 9);
        fixture.runtime.tick();
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.delegate.writes.isEmpty()
                        && fixture.port.transfers.isEmpty(), "扫描后外部换槽触发近距重读差异，不用旧观察取料或生成WAL");
        check(fixture.port.delegate.count(chest(25)) == 9 && fixture.port.delegate.crafts == 0,
                "未知移动保留现场，不悄悄改选新槽或补投");
    }

    private static void changedWhilePending() {
        Fixture fixture = new Fixture(false, 27);
        fixture.scan(); fixture.enable(); fixture.runtime.tick();
        check(fixture.runtime.phase() == TaskRuntime.Phase.WRITE_PENDING && fixture.port.delegate.writes.size() == 1,
                "自动取料先写pending意图，实际库存尚未改变");
        fixture.port.delegate.put(chest(26), null, 0);
        fixture.port.delegate.put(chest(25), "ore", 9);
        fixture.port.complete(); fixture.runtime.tick();
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.transfers.isEmpty()
                        && fixture.port.delegate.crafts == 0, "pending持久确认后仍新读全站点，外部换槽不能执行旧意图");
        check(fixture.port.delegate.writes.size() == 1 && fixture.port.delegate.count(chest(25)) == 9,
                "未知pending不伪造成功回执、不再写第二次取料或移动新槽物品");
    }

    private static void serialFinishBarrier() {
        Fixture fixture = new Fixture(true, 27);
        check(fixture.configuration.bindingsFor(0, TaskConfiguration.Role.SOURCE).size() == 27
                        && fixture.configuration.bindingsFor(1, TaskConfiguration.Role.SOURCE).size() == 27
                        && fixture.configuration.endpoints().size() == 64,
                "两个节点共用27来源槽，角色不丢失且只形成64物理扫描端点");
        fixture.scan();
        check(fixture.port.chestScanReads == 27 && fixture.port.scannedPhysical.size() == 64,
                "同池多节点首轮不按节点重复扫描箱槽");
        fixture.enable(); fixture.untilFirstFinish();
        check(fixture.port.aCrafts == 1 && fixture.port.bActions == 0 && !fixture.port.firstFinishConfirmed,
                "A加工与存放完成但finish Future未确认前B零动作");
        int reads = fixture.port.blockReads + fixture.port.bagReads;
        int scans = fixture.port.scanStarts;
        int writes = fixture.port.delegate.writes.size();
        for (int tick = 0; tick < 8; tick++) { fixture.runtime.tick(); }
        check(fixture.port.blockReads + fixture.port.bagReads == reads && fixture.port.scanStarts == scans
                        && fixture.port.delegate.writes.size() == writes && fixture.port.bActions == 0,
                "等待A完成Future期间无后继读取、重扫、取料或重复写入");
        fixture.port.complete(); fixture.runtime.tick();
        check(fixture.runtime.phase() == TaskRuntime.Phase.SCANNING && fixture.port.bActions == 0,
                "A完成确认后B先进入新扫描，不沿用旧共享箱观察");
        fixture.drive();
        check(fixture.runtime.phase() == TaskRuntime.Phase.COMPLETED && fixture.port.aCrafts == 1
                        && fixture.port.bCrafts == 1 && fixture.port.secondScanPhysical.size() == 64,
                "B重新完整扫描共享物理范围后各节点加工一次并完成原树");
        check(fixture.port.delegate.count(chest(0)) == 0 && fixture.port.delegate.count(chest(1)) == 1
                        && fixture.port.delegate.count(chest(26)) == 0,
                "中间品只从共享池计数一次，原料到中间品到最终品守恒");
        check(fixture.port.transfers.get(0).source.slot == 26,
                "多节点链同样从新鲜27槽范围选择26槽原料");
    }

    private static TransferIntent firstTake(Port port) {
        for (TransferIntent intent : port.transfers) {
            if (intent.kind == TaskSession.Kind.TAKE) { return intent; }
        }
        throw new AssertionError("缺少真实内存Port已执行取料意图");
    }
    private static TaskConfiguration.Endpoint chest(int slot) {
        return TaskConfiguration.Endpoint.block("world", 0, 0, 4, 0, "minecraft-chest", 1, slot, -1);
    }
    private static TaskConfiguration.Endpoint station() {
        return TaskConfiguration.Endpoint.block("world", 0, 1, 4, 0, "minecraft-workbench", 1, 0, -1);
    }
    private static TaskConfiguration.Endpoint bag(int slot) { return TaskRuntimeWorkbenchTest.bag(slot); }
    private static ExecutionPlan plan(boolean serial) {
        ExecutionPlan.Node first = new ExecutionPlan.Node(0, "first", "middle", 9, 9,
                Collections.singletonMap("ore", 9L), Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true);
        if (!serial) { return ExecutionPlan.compile("shared-storage", Collections.singletonList(first), Collections.singletonList(0)); }
        ExecutionPlan.Node second = new ExecutionPlan.Node(1, "second", "final", 1, 1,
                Collections.singletonMap("middle", 9L), Collections.<String, Long>emptyMap(), Collections.singletonList(0), true);
        return ExecutionPlan.compile("shared-storage", Arrays.asList(first, second), Collections.singletonList(1));
    }
    private static TaskConfiguration configuration(ExecutionPlan plan, int sources) {
        List<TaskConfiguration.Binding> bindings = new ArrayList<TaskConfiguration.Binding>();
        for (ExecutionPlan.Step step : plan.steps) {
            int node = step.node.id;
            for (int slot = 0; slot < sources; slot++) { bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.SOURCE, chest(slot))); }
            bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.DEPOSIT, chest(node)));
            bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.INPUT, station()));
            bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.OUTPUT, station()));
            for (int slot = 0; slot < 36; slot++) { bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.BACKPACK, bag(slot))); }
        }
        return new TaskConfiguration("world", 1, bindings);
    }
    private static final class Fixture {
        final Port port = new Port();
        final TaskRuntime runtime = new TaskRuntime(port);
        final ExecutionPlan plan;
        final TaskConfiguration configuration;
        Fixture(boolean serial, int sources) {
            plan = plan(serial); configuration = configuration(plan, sources); port.runtime = runtime;
            for (int slot = 0; slot < 27; slot++) { port.delegate.put(chest(slot), null, 0); }
            port.delegate.put(chest(26), "ore", 9);
            runtime.start(plan, configuration, "shared-storage-task", "episode", ExecutionPlan.Mode.ONE_RECIPE);
        }
        void scan() {
            for (int tick = 0; tick < 40 && runtime.phase() == TaskRuntime.Phase.SCANNING; tick++) { runtime.tick(); }
        }
        void enable() {
            List<TaskRuntime.WorkbenchPermit> permits = new ArrayList<TaskRuntime.WorkbenchPermit>();
            for (ExecutionPlan.Step step : plan.steps) {
                ExecutionPlan.Node node = step.node;
                permits.add(new TaskRuntime.WorkbenchPermit(node.id, node.recipeKey, node.output, node.target,
                        node.outputPerRun, node.inputsPerRun, Collections.nCopies(9, node.id == 0 ? "ore" : "middle"), station()));
            }
            runtime.enableAutomaticWorkbenches(permits);
        }
        void drive() {
            for (int tick = 0; tick < 600 && runtime.phase() != TaskRuntime.Phase.BLOCKED
                    && runtime.phase() != TaskRuntime.Phase.COMPLETED; tick++) { advance(); }
        }
        void advance() {
            if (runtime.phase() == TaskRuntime.Phase.WRITE_PENDING || runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED) { port.complete(); }
            runtime.tick();
        }
        void untilFirstFinish() {
            for (int tick = 0; tick < 600; tick++) {
                if (runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED && port.latest() != null
                        && ((Number)port.latest().session.get("stepIndex")).intValue() == 1) { return; }
                if (runtime.phase() == TaskRuntime.Phase.BLOCKED) { throw new AssertionError(runtime.reason()); }
                advance();
            }
            throw new AssertionError("A完成持久确认边界未到达");
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final TaskRuntimeWorkbenchTest.Fake delegate = new TaskRuntimeWorkbenchTest.Fake();
        final List<TransferIntent> transfers = new ArrayList<TransferIntent>();
        final Set<Integer> scannedChestSlots = new HashSet<Integer>(), scannedBagSlots = new HashSet<Integer>();
        final Set<String> scannedPhysical = new HashSet<String>(), secondScanPhysical = new HashSet<String>();
        TaskRuntime runtime;
        boolean arrived = true, firstFinishConfirmed;
        int blockReads, bagReads, chestScanReads, scanStarts, aCrafts, bCrafts, bActions;
        TaskRuntimeStore.Envelope latest() { return delegate.writes.isEmpty() ? null : delegate.writes.get(delegate.writes.size() - 1); }
        void complete() {
            delegate.complete();
            if (((Number)latest().session.get("stepIndex")).intValue() == 1) { firstFinishConfirmed = true; }
        }
        @Override public void validateWorkspace(List<TaskConfiguration.Endpoint> endpoints, String episode) { scanStarts++; }
        @Override public boolean prepareWorkspace(List<TaskConfiguration.Endpoint> endpoints, String episode) { return arrived; }
        @Override public TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint) {
            if (endpoint.location == TaskConfiguration.Location.BLOCK) {
                if (!arrived) { throw new AssertionError("未到站读取了远处共享箱"); }
                blockReads++;
            } else { bagReads++; }
            observe(endpoint);
            return delegate.read(endpoint);
        }
        private void observe(TaskConfiguration.Endpoint endpoint) {
            if (runtime.phase() != TaskRuntime.Phase.SCANNING) { return; }
            if (Integer.valueOf(1).equals(runtime.status().get("stepIndex"))) { secondScanPhysical.add(endpoint.physicalSlotId()); return; }
            scannedPhysical.add(endpoint.physicalSlotId());
            if (endpoint.location == TaskConfiguration.Location.PLAYER) { scannedBagSlots.add(endpoint.slot); }
            else if ("minecraft-chest".equals(endpoint.adapter)) { scannedChestSlots.add(endpoint.slot); chestScanReads++; }
        }
        @Override public void validateWorkbench(TaskConfiguration.Endpoint endpoint) { observe(endpoint); delegate.validateWorkbench(endpoint); }
        @Override public Future<Void> write(TaskRuntimeStore.Envelope envelope) { return delegate.write(envelope); }
        @Override public TransferReceipt execute(TransferIntent intent, String episode, long sequence) {
            if (Integer.valueOf(1).equals(runtime.status().get("stepIndex"))) { beforeSecondAction(); bActions++; }
            transfers.add(intent); return delegate.execute(intent, episode, sequence);
        }
        @Override public WorkbenchTransaction.Receipt craft(WorkbenchTransaction.Intent intent, String episode, long sequence) {
            if (intent.stepIndex == 0) { aCrafts++; } else { beforeSecondAction(); bActions++; bCrafts++; }
            return delegate.craft(intent, episode, sequence);
        }
        private void beforeSecondAction() {
            check(firstFinishConfirmed && secondScanPhysical.size() == 64,
                    "B的每个实际动作都要求A完成Future确认且新完整物理范围扫描");
        }
    }
    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
        checks++;
    }
}
