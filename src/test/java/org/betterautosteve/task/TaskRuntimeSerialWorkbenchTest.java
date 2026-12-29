package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** 两节点共用物理箱的真实协调器契约；Port只提供确定的游戏端事实，不替代实机验收。 */
public final class TaskRuntimeSerialWorkbenchTest {
    private static int checks;
    private TaskRuntimeSerialWorkbenchTest() {}

    public static void main(String[] arguments) throws Exception {
        serialBoundary();
        sharedStationBoundary();
        missingSecondPermit();
        wrongSecondStation();
        invalidPermits();
        immutablePermits();
        secondShortage();
        failedFinish();
        synchronousFailedFinish();
        pausedBoundary();
        restoredBoundary();
        changedContinuation();
        System.out.println("TaskRuntimeSerialWorkbenchTest: " + checks + " checks passed");
    }

    private static void serialBoundary() throws Exception {
        Fixture fixture = new Fixture(true, true);
        fixture.enable();
        check(Boolean.TRUE.equals(fixture.runtime.status().get("automaticWorkbench")),
                "完整两节点路线应获得串行许可，不能停在旧单步骤门");
        fixture.untilFirstFinish();
        check(fixture.port.aCrafts == 1 && fixture.port.bActions == 0 && fixture.port.count(middle()) == 8,
                "A已加工且存入共享箱，B在完成确认文件成功前零取料零加工");
        int scansBefore = fixture.port.scanStarts;
        int writesBefore = fixture.port.writes.size();
        for (int tick = 0; tick < 10; tick++) { fixture.runtime.tick(); }
        check(fixture.port.bActions == 0 && fixture.port.scanStarts == scansBefore
                        && fixture.port.writes.size() == writesBefore,
                "A完成Future未结束时不新扫、不派发B，也不重复写完成");
        fixture.port.complete(); fixture.runtime.tick();
        check(fixture.runtime.phase() == TaskRuntime.Phase.SCANNING && fixture.port.bActions == 0,
                "A完成事实持久确认后先进入新扫描，不能直接取B材料");
        fixture.drive();
        check(fixture.runtime.phase() == TaskRuntime.Phase.COMPLETED && fixture.port.aCrafts == 1 && fixture.port.bCrafts == 1,
                "两节点各加工一次并完成原树目标，不重加工前驱");
        check(fixture.port.scanStarts > scansBefore && fixture.port.bScanObserved && fixture.port.bStationObserved,
                "B先经新的完整扫描，再认证自己的独立工作台");
        check(fixture.port.count(ore()) == 0 && fixture.port.count(middle()) == 0
                        && fixture.port.count(binder()) == 0 && fixture.port.count(result()) == 1,
                "共享物理箱中的中间品只计一次，并按九格真实转化守恒");
        check(fixture.port.count(bag(0)) == 2 && "ore".equals(fixture.port.read(bag(0)).item)
                        && fixture.port.count(bag(1)) == 3 && "middle".equals(fixture.port.read(bag(1)).item)
                        && fixture.port.count(bag(2)) == 4 && "final".equals(fixture.port.read(bag(2)).item)
                        && fixture.port.count(bag(3)) == 2 && "binder".equals(fixture.port.read(bag(3)).item),
                "两步同身份私人原料、中间品、成品及辅料均原槽保留");
        TaskRuntimeStore.Envelope last = fixture.port.latest();
        check(((Number) last.session.get("stepIndex")).intValue() == 2
                        && ((List<?>) ((Map<?,?>) last.session.get("plan")).get("nodes")).size() == 2
                        && fixture.plan.steps.get(0).node.target == 8 && fixture.plan.steps.get(1).node.target == 1,
                "持久游标只在完整两步骤后完成，原冻结节点与数量保持");
        check(!Boolean.TRUE.equals(fixture.runtime.status().get("automaticWorkbench")), "最终完成撤销自动许可");
    }

    private static void missingSecondPermit() throws Exception {
        Fixture fixture = new Fixture(true, false);
        fixture.authorize(false, false);
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.writes.isEmpty()
                        && fixture.port.aCrafts == 0 && fixture.port.bActions == 0,
                "缺少B许可须拒绝整条路线，不能先执行A再发现缺项");
    }

    private static void sharedStationBoundary() throws Exception {
        Fixture fixture = new Fixture(true, true, true);
        fixture.enable(); fixture.untilFirstFinish();
        check(fixture.port.aCrafts == 1 && fixture.port.bCrafts == 0 && fixture.port.bActions == 0
                        && fixture.port.bReadCalls == 0 && fixture.port.bWorkspaceScans == 0
                        && fixture.port.bStationValidations == 0,
                "同台A完成Future成功前，按stepIndex识别的B零读取、零扫描、零认证和零动作");
        int reads = fixture.port.readCalls, validations = fixture.port.stationValidations;
        int scans = fixture.port.scanStarts, writes = fixture.port.writes.size();
        for (int tick = 0; tick < 10; tick++) { fixture.runtime.tick(); }
        check(fixture.port.readCalls == reads && fixture.port.stationValidations == validations
                        && fixture.port.scanStarts == scans && fixture.port.writes.size() == writes
                        && fixture.port.bActions == 0,
                "同台A完成Future悬而未决时不读取任何端点、不重复扫描或派发后继");
        fixture.port.complete(); fixture.runtime.tick();
        check(fixture.runtime.phase() == TaskRuntime.Phase.SCANNING && fixture.port.bActions == 0,
                "同台A持久确认后仍先重扫，不能沿用同坐标旧观察直接启动B");
        fixture.drive();
        check(fixture.runtime.phase() == TaskRuntime.Phase.COMPLETED && fixture.port.aCrafts == 1
                        && fixture.port.bCrafts == 1 && fixture.port.bWorkspaceScans > 0
                        && fixture.port.bScanEndpoints.equals(fixture.port.expectedScanEndpoints),
                "同台B重新完整扫描41物理端点后使用自己的九格，最终每节点各加工一次");
        check(fixture.port.count(ore()) == 0 && fixture.port.count(middle()) == 0
                        && fixture.port.count(binder()) == 0 && fixture.port.count(result()) == 1,
                "同台依赖链保持原树8中间品到1成品的转化，不重复计数或重做A");
        check(fixture.port.count(bag(0)) == 2 && "ore".equals(fixture.port.read(bag(0)).item)
                        && fixture.port.count(bag(1)) == 3 && "middle".equals(fixture.port.read(bag(1)).item)
                        && fixture.port.count(bag(2)) == 4 && "final".equals(fixture.port.read(bag(2)).item)
                        && fixture.port.count(bag(3)) == 2 && "binder".equals(fixture.port.read(bag(3)).item),
                "同台切换九格不消耗同身份私人物品");
        check(((Number) fixture.port.latest().session.get("stepIndex")).intValue() == 2
                        && fixture.plan.steps.get(0).node.target == 8 && fixture.plan.steps.get(1).node.target == 1
                        && !Boolean.TRUE.equals(fixture.runtime.status().get("automaticWorkbench")),
                "同台最终持久游标完成原两步数量并撤销许可");
    }

    private static void wrongSecondStation() throws Exception {
        Fixture fixture = new Fixture(true, false);
        fixture.authorize(true, true);
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.writes.isEmpty(),
                "B许可站点与自身绑定不符在A任何动作之前拒绝");
    }

    private static void invalidPermits() throws Exception {
        for (int kind = 0; kind < 3; kind++) {
            Fixture fixture = new Fixture(true, false);
            List<Object> permits = new ArrayList<Object>();
            permits.add(permit(fixture.plan, 0, grid(0), station(0)));
            List<String> secondGrid = grid(1);
            if (kind == 2) { secondGrid.set(0, "ore"); }
            permits.add(kind == 0 ? permits.get(0) : permit(fixture.plan, 1, secondGrid, station(1)));
            if (kind == 1) { permits.add(permits.get(0)); }
            invokePermits(fixture.runtime, permits);
            check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.writes.isEmpty()
                            && fixture.port.aCrafts == 0 && fixture.port.bActions == 0,
                    "重复许可、多余许可或B错误布局均在A动作前整体拒绝：" + kind);
        }
    }

    private static void immutablePermits() throws Exception {
        Fixture fixture = new Fixture(true, true);
        List<String> firstGrid = grid(0), secondGrid = grid(1);
        List<Object> permits = new ArrayList<Object>();
        permits.add(permit(fixture.plan, 0, firstGrid, station(0)));
        permits.add(permit(fixture.plan, 1, secondGrid, station(1)));
        invokePermits(fixture.runtime, permits);
        firstGrid.clear(); secondGrid.set(4, "ore"); permits.clear();
        fixture.drive();
        check(fixture.runtime.phase() == TaskRuntime.Phase.COMPLETED && fixture.port.aCrafts == 1
                        && fixture.port.bCrafts == 1 && fixture.port.count(result()) == 1,
                "调用方事后清空许可列表或更改九格，不改变已捕获的两步许可");
    }

    private static void secondShortage() throws Exception {
        Fixture fixture = new Fixture(false, true); fixture.enable(); fixture.drive();
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.aCrafts == 1
                        && fixture.port.bActions == 0 && fixture.port.count(middle()) == 8,
                "B缺辅料在新批取料前整体停止，已完成A不返工，中间品留共享箱");
        check(((Map<?,?>) fixture.runtime.status().get("missingMaterials")).get("binder").equals(1L)
                        && ((Number) fixture.runtime.status().get("stepIndex")).intValue() == 1,
                "缺料事实明确归于B，游标保留A已完成");
        int writes = fixture.port.writes.size();
        fixture.runtime.pause(); fixture.runtime.resume("world"); fixture.scan();
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.aCrafts == 1
                        && fixture.port.writes.size() == writes, "缺料后暂停恢复不重做A或自动补投B");
    }

    private static void failedFinish() throws Exception {
        Fixture fixture = new Fixture(true, false); fixture.enable(); fixture.untilFirstFinish();
        fixture.port.writing.completeExceptionally(new IllegalStateException("finish disk failed"));
        fixture.runtime.tick();
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.bActions == 0,
                "A完成确认写失败不把内存游标当B执行资格");
        fixture.runtime.pause(); fixture.runtime.resume("world"); fixture.scan();
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.aCrafts == 1
                        && fixture.port.bActions == 0, "完成确认写失败不能用暂停恢复越过");
    }

    private static void synchronousFailedFinish() throws Exception {
        for (boolean nullResult : new boolean[] {false, true}) {
            Fixture fixture = new Fixture(true, false);
            fixture.port.failFirstFinish = true; fixture.port.nullWrite = nullResult;
            fixture.enable(); fixture.drive();
            check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.aCrafts == 1
                            && fixture.port.bActions == 0 && fixture.port.count(middle()) == 8,
                    "A完成同步write抛错或返回null均不授权B：" + nullResult);
            int writes = fixture.port.writes.size();
            fixture.runtime.pause(); fixture.runtime.resume("world"); fixture.scan();
            check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.aCrafts == 1
                            && fixture.port.bActions == 0 && fixture.port.writes.size() == writes,
                    "A完成同步写失败不能通过暂停恢复越过持久屏障：" + nullResult);
        }
    }

    private static void pausedBoundary() throws Exception {
        Fixture fixture = new Fixture(true, false); fixture.enable(); fixture.untilFirstFinish();
        fixture.port.complete(); fixture.runtime.tick();
        fixture.runtime.pause(); fixture.runtime.resume("world"); fixture.scan();
        check(fixture.runtime.phase() == TaskRuntime.Phase.READY && fixture.port.aCrafts == 1
                        && fixture.port.bActions == 0 && !Boolean.TRUE.equals(fixture.runtime.status().get("automaticWorkbench")),
                "A完成后暂停恢复重新扫描，但不继承B执行许可");
        fixture.runtime.verifyContinuation(fixture.plan, fixture.configuration);
        fixture.enable(); fixture.drive();
        check(fixture.runtime.phase() == TaskRuntime.Phase.COMPLETED && fixture.port.aCrafts == 1
                        && fixture.port.bCrafts == 1, "重新显式授权后仅继续B，不回放已完成A");
    }

    private static void restoredBoundary() throws Exception {
        Fixture fixture = new Fixture(true, true); fixture.enable(); fixture.untilFirstFinish();
        TaskRuntimeStore.Envelope saved = fixture.port.latest(); fixture.port.complete(); fixture.runtime.tick();
        Port recoveredPort = fixture.port.copy(); TaskRuntime recovered = new TaskRuntime(recoveredPort); recoveredPort.runtime = recovered;
        recovered.restore(saved, "world", "restart", ExecutionPlan.Mode.ONE_RECIPE);
        scan(recovered);
        check(recovered.phase() == TaskRuntime.Phase.READY && recoveredPort.aCrafts == 0 && recoveredPort.bActions == 0
                        && ((Number) recovered.status().get("stepIndex")).intValue() == 1
                        && !Boolean.TRUE.equals(recovered.status().get("automaticWorkbench")),
                "跨进程恢复重放A历史与新鲜现场，但不重加工A或继承自动许可");
        recovered.verifyContinuation(fixture.plan, fixture.configuration);
        authorize(recovered, fixture.plan, true, false);
        drive(recovered, recoveredPort);
        check(recovered.phase() == TaskRuntime.Phase.COMPLETED && recoveredPort.aCrafts == 0 && recoveredPort.bCrafts == 1,
                "恢复重新授权仅执行B，并保留原已确认加工链");
    }

    private static void changedContinuation() throws Exception {
        Fixture fixture = new Fixture(true, false); fixture.enable(); fixture.untilFirstFinish();
        fixture.port.complete(); fixture.runtime.tick(); fixture.runtime.pause(); fixture.runtime.resume("world"); fixture.scan();
        ExecutionPlan recaptured = ExecutionPlan.compile("recaptured-snapshot", Arrays.asList(fixture.plan.steps.get(0).node,
                fixture.plan.steps.get(1).node), fixture.plan.roots);
        fixture.runtime.verifyContinuation(recaptured, fixture.configuration);
        check(!Boolean.TRUE.equals(fixture.runtime.status().get("automaticWorkbench")) && fixture.port.bActions == 0,
                "新snapshot但完整路线数量配置相同时可核对，核对本身不授予B执行许可");
        ExecutionPlan changed = plan(2);
        try { fixture.runtime.verifyContinuation(changed, fixture.configuration); throw new AssertionError("接受B目标改变"); }
        catch (IllegalStateException expected) { checks++; }
        ExecutionPlan.Node original = fixture.plan.steps.get(0).node;
        ExecutionPlan.Node changedFirst = new ExecutionPlan.Node(original.id, "different-first-recipe", original.output,
                original.target, original.outputPerRun, original.inputsPerRun, original.returnsPerRun, original.dependencies, true);
        ExecutionPlan changedCompleted = ExecutionPlan.compile("changed-completed-A", Arrays.asList(changedFirst,
                fixture.plan.steps.get(1).node), fixture.plan.roots);
        try { fixture.runtime.verifyContinuation(changedCompleted, fixture.configuration); throw new AssertionError("接受已完成A路线改变"); }
        catch (IllegalStateException expected) { checks++; }
        TaskConfiguration changedConfiguration = new TaskConfiguration("world", fixture.configuration.bindingRevision + 1,
                fixture.configuration.bindings);
        try { fixture.runtime.verifyContinuation(recaptured, changedConfiguration); throw new AssertionError("接受配置修订改变"); }
        catch (IllegalStateException expected) { checks++; }
        check(fixture.port.bActions == 0, "继续须匹配完整两节点及原配置，不能只比较当前B或已完成A");
    }

    private static void authorize(TaskRuntime runtime, ExecutionPlan plan, boolean includeSecond, boolean wrongStation) throws Exception {
        authorize(runtime, plan, includeSecond, wrongStation, false);
    }
    private static void authorize(TaskRuntime runtime, ExecutionPlan plan, boolean includeSecond, boolean wrongStation,
            boolean sharedStation) throws Exception {
        try {
            List<Object> permits = new ArrayList<Object>();
            for (int index = 0; index < (includeSecond ? 2 : 1); index++) {
                permits.add(permit(plan, index, grid(index), station(sharedStation || wrongStation && index == 1 ? 0 : index)));
            }
            invokePermits(runtime, permits);
        } catch (ClassNotFoundException absent) {
            // RED使用当前公开入口执行同一候选，证明旧单步门实际拒绝两节点；不是编译失败。
            ExecutionPlan.Node first = plan.steps.get(0).node;
            runtime.enableAutomaticWorkbench(first.recipeKey, first.output, first.target, first.outputPerRun,
                    first.inputsPerRun, grid(0), station(0));
        }
    }

    private static Object permit(ExecutionPlan plan, int index, List<String> selectedGrid,
            TaskConfiguration.Endpoint selectedStation) throws Exception {
        Class<?> type = Class.forName("org.betterautosteve.task.TaskRuntime$WorkbenchPermit");
        Constructor<?> constructor = type.getConstructor(int.class, String.class, String.class, long.class,
                long.class, Map.class, List.class, TaskConfiguration.Endpoint.class);
        ExecutionPlan.Node node = plan.steps.get(index).node;
        return constructor.newInstance(node.id, node.recipeKey, node.output, node.target, node.outputPerRun,
                node.inputsPerRun, selectedGrid, selectedStation);
    }

    private static void invokePermits(TaskRuntime runtime, List<Object> permits) throws Exception {
        try { TaskRuntime.class.getMethod("enableAutomaticWorkbenches", List.class).invoke(runtime, permits); }
        catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Exception) { throw (Exception) cause; }
            if (cause instanceof Error) { throw (Error) cause; }
            throw error;
        }
    }

    private static ExecutionPlan plan(long finalTarget) {
        ExecutionPlan.Node first = new ExecutionPlan.Node(0, "first", "middle", 8, 8,
                Collections.singletonMap("ore", 9L), Collections.<String,Long>emptyMap(), Collections.<Integer>emptyList(), true);
        Map<String,Long> secondInputs = new LinkedHashMap<String,Long>(); secondInputs.put("middle", 8L); secondInputs.put("binder", 1L);
        ExecutionPlan.Node second = new ExecutionPlan.Node(1, "second", "final", finalTarget, 1,
                secondInputs, Collections.<String,Long>emptyMap(), Collections.singletonList(0), true);
        return ExecutionPlan.compile("serial", Arrays.asList(first, second), Collections.singletonList(1));
    }
    private static List<String> grid(int index) {
        List<String> grid = new ArrayList<String>(Collections.nCopies(9, index == 0 ? "ore" : "middle"));
        if (index == 1) { grid.set(4, "binder"); } return grid;
    }
    private static TaskConfiguration.Endpoint chest(int slot) { return TaskConfiguration.Endpoint.block("world", 0, 0, 4, 0, "minecraft-chest", 1, slot, -1); }
    private static TaskConfiguration.Endpoint ore() { return chest(0); }
    private static TaskConfiguration.Endpoint middle() { return chest(1); }
    private static TaskConfiguration.Endpoint binder() { return chest(2); }
    private static TaskConfiguration.Endpoint result() { return chest(3); }
    private static TaskConfiguration.Endpoint station(int index) { return TaskConfiguration.Endpoint.block("world", 0, index + 1, 4, 0, "minecraft-workbench", 1, 0, -1); }
    private static TaskConfiguration.Endpoint bag(int slot) { return TaskRuntimeWorkbenchTest.bag(slot); }
    private static TaskConfiguration configuration(boolean sharedStation) {
        List<TaskConfiguration.Binding> bindings = new ArrayList<TaskConfiguration.Binding>();
        for (int node = 0; node < 2; node++) {
            bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.SOURCE, node == 0 ? ore() : middle()));
            if (node == 1) { bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.SOURCE, binder())); }
            bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.DEPOSIT, node == 0 ? middle() : result()));
            bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.INPUT, station(sharedStation ? 0 : node)));
            bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.OUTPUT, station(sharedStation ? 0 : node)));
            for (int slot = 0; slot < 36; slot++) { bindings.add(new TaskConfiguration.Binding(node, TaskConfiguration.Role.BACKPACK, bag(slot))); }
        }
        return new TaskConfiguration("world", 7, bindings);
    }
    private static void scan(TaskRuntime runtime) { for (int tick = 0; tick < 20; tick++) { runtime.tick(); } }
    private static void drive(TaskRuntime runtime, Port port) {
        for (int tick = 0; tick < 1000 && runtime.phase() != TaskRuntime.Phase.BLOCKED && runtime.phase() != TaskRuntime.Phase.COMPLETED; tick++) {
            if (runtime.phase() == TaskRuntime.Phase.WRITE_PENDING || runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED) { port.complete(); }
            runtime.tick();
        }
    }
    private static final class Fixture {
        final Port port; final TaskRuntime runtime;
        final ExecutionPlan plan = plan(1); final TaskConfiguration configuration;
        Fixture(boolean hasBinder, boolean privateItems) {
            this(hasBinder, privateItems, false);
        }
        Fixture(boolean hasBinder, boolean privateItems, boolean sharedStation) {
            port = new Port(sharedStation); runtime = new TaskRuntime(port); port.runtime = runtime;
            configuration = configuration(sharedStation);
            for (TaskConfiguration.Endpoint endpoint : configuration.endpoints()) { port.expectedScanEndpoints.add(endpoint.physicalSlotId()); }
            port.put(ore(), "ore", 9); port.put(middle(), null, 0); port.put(binder(), hasBinder ? "binder" : null, hasBinder ? 1 : 0); port.put(result(), null, 0);
            if (privateItems) { port.put(bag(0), "ore", 2); port.put(bag(1), "middle", 3); port.put(bag(2), "final", 4); port.put(bag(3), "binder", 2); }
            runtime.start(plan, configuration, "serial-task", "episode", ExecutionPlan.Mode.ONE_RECIPE); scan();
            check(runtime.phase() == TaskRuntime.Phase.READY, "A有完整九格材料并新扫就绪");
            check(configuration.endpoints().size() == (sharedStation ? 41 : 42), "两个步骤的36背包和共享箱槽按实际工作台数量物理去重");
        }
        void enable() throws Exception { authorize(true, false); }
        void authorize(boolean includeSecond, boolean wrongStation) throws Exception { TaskRuntimeSerialWorkbenchTest.authorize(runtime, plan, includeSecond, wrongStation, port.sharedStation); }
        void scan() { TaskRuntimeSerialWorkbenchTest.scan(runtime); }
        void drive() { TaskRuntimeSerialWorkbenchTest.drive(runtime, port); }
        void untilFirstFinish() {
            for (int tick = 0; tick < 1000; tick++) {
                TaskRuntimeStore.Envelope latest = port.latest();
                if (runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED && latest != null
                        && ((Number) latest.session.get("stepIndex")).intValue() == 1) { return; }
                if (runtime.phase() == TaskRuntime.Phase.BLOCKED) { throw new AssertionError("A未到完成持久边界：" + runtime.reason()); }
                if (runtime.phase() == TaskRuntime.Phase.WRITE_PENDING || runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED) { port.complete(); }
                runtime.tick();
            }
            throw new AssertionError("A完成边界超时");
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> slots = new LinkedHashMap<String,TaskRuntime.Slot>();
        final List<TaskRuntimeStore.Envelope> writes = new ArrayList<TaskRuntimeStore.Envelope>();
        CompletableFuture<Void> writing; int aCrafts, bCrafts, bActions, scanStarts, finishScanStarts;
        final boolean sharedStation;
        final Set<String> expectedScanEndpoints = new HashSet<String>(), bScanEndpoints = new HashSet<String>();
        TaskRuntime runtime;
        int readCalls, stationValidations, bReadCalls, bWorkspaceScans, bStationValidations;
        boolean bScanObserved, bStationObserved, firstFinishConfirmed, failFirstFinish, nullWrite;
        Port(boolean sharedStation) { this.sharedStation = sharedStation; for (int slot = 0; slot < 36; slot++) { put(bag(slot), null, 0); } }
        void put(TaskConfiguration.Endpoint endpoint, String item, int count) { slots.put(endpoint.physicalSlotId(), new TaskRuntime.Slot(endpoint, item, count, 64, 64)); }
        int count(TaskConfiguration.Endpoint endpoint) { return slots.get(endpoint.physicalSlotId()).count; }
        TaskRuntimeStore.Envelope latest() { return writes.isEmpty() ? null : writes.get(writes.size() - 1); }
        void complete() {
            if (writing == null) { throw new AssertionError("缺少待写Future"); }
            writing.complete(null);
            if (!firstFinishConfirmed && ((Number) latest().session.get("stepIndex")).intValue() == 1) { firstFinishConfirmed = true; resetBoundaryObservations(); }
        }
        void resetBoundaryObservations() { bScanObserved = false; bStationObserved = false; bScanEndpoints.clear(); finishScanStarts = scanStarts; }
        Port copy() {
            Port copy = new Port(sharedStation); copy.slots.clear(); copy.slots.putAll(slots);
            copy.expectedScanEndpoints.addAll(expectedScanEndpoints);
            copy.firstFinishConfirmed = firstFinishConfirmed; copy.resetBoundaryObservations(); return copy;
        }
        @Override public void validateWorkspace(List<TaskConfiguration.Endpoint> endpoints, String episode) { scanStarts++; if (secondStep()) { bWorkspaceScans++; } }
        @Override public TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint) {
            readCalls++; if (secondStep()) { bReadCalls++; } observeScan(endpoint);
            if ("minecraft-workbench".equals(endpoint.adapter)) { throw new AssertionError("工作台不能伪装持久箱槽"); }
            if (firstFinishConfirmed && scanStarts > finishScanStarts && endpoint.physicalSlotId().equals(middle().physicalSlotId())) { bScanObserved = true; }
            TaskRuntime.Slot value = slots.get(endpoint.physicalSlotId());
            if (value == null) { throw new AssertionError("未配置Port槽"); } return value;
        }
        @Override public Future<Void> write(TaskRuntimeStore.Envelope envelope) {
            writes.add(envelope);
            if (failFirstFinish && ((Number) envelope.session.get("stepIndex")).intValue() == 1) {
                if (nullWrite) { return null; } throw new IllegalStateException("A finish synchronous disk failure");
            }
            writing = new CompletableFuture<Void>(); return writing;
        }
        @Override public void validateWorkbench(TaskConfiguration.Endpoint endpoint) {
            stationValidations++; if (secondStep()) { bStationValidations++; } observeScan(endpoint);
            if (firstFinishConfirmed && secondStep() && scanStarts > finishScanStarts && endpoint.toData().equals(station(sharedStation ? 0 : 1).toData())) { bStationObserved = true; }
            if (!endpoint.toData().equals(station(0).toData()) && !endpoint.toData().equals(station(1).toData())) { throw new AssertionError("未知工作台"); }
        }
        @Override public TransferReceipt execute(TransferIntent intent, String episode, long sequence) {
            if (secondStep()) { beforeBAction(); bActions++; }
            TaskRuntime.Slot source = read(intent.source), target = read(intent.target);
            put(intent.source, source.count == intent.count ? null : source.item, (int) (source.count - intent.count));
            put(intent.target, source.item, (int) (target.count + intent.count));
            return new TransferReceipt(intent, episode, sequence, read(intent.source).item, count(intent.source), read(intent.target).item, count(intent.target));
        }
        @Override public WorkbenchTransaction.Receipt craft(WorkbenchTransaction.Intent intent, String episode, long sequence) {
            int index = intent.stepIndex;
            check(intent.station.toData().equals(station(sharedStation ? 0 : index).toData()), "每个原生加工意图使用本节点工作台");
            for (int cell = 0; cell < 9; cell++) {
                int slot = intent.grid.get(cell);
                check(slot >= 0 && grid(index).get(cell).equals(intent.before.get(slot).item), "每个加工格来自本节点认证布局");
            }
            if (index == 0) { aCrafts++; } else { beforeBAction(); bCrafts++; bActions++; }
            for (Integer slot : intent.grid) { TaskRuntime.Slot value = read(bag(slot)); put(bag(slot), value.count == 1 ? null : value.item, value.count - 1); }
            for (int slot = 0; slot < 36; slot++) {
                TaskRuntime.Slot value = read(bag(slot));
                if (value.item == null || intent.output.equals(value.item)) { put(bag(slot), intent.output, value.count + (int) intent.outputCount); break; }
            }
            List<WorkbenchTransaction.Stack> after = new ArrayList<WorkbenchTransaction.Stack>();
            for (int slot = 0; slot < 36; slot++) { TaskRuntime.Slot value = read(bag(slot)); after.add(stack(value.item, value.count)); }
            return new WorkbenchTransaction.Receipt(intent, episode, sequence, after,
                    Collections.nCopies(9, stack(null, 0)), stack(intent.output, (int) intent.outputCount), "net.minecraft.inventory.SlotCrafting");
        }
        private void beforeBAction() {
            if (bActions == 0) { check(firstFinishConfirmed && scanStarts > finishScanStarts && bScanObserved && bStationObserved,
                    "首个B物理动作必须在A确认后新扫B库存及认证B工作台，A完成前观察不得复用"); }
            if (sharedStation && bActions == 0) { check(bScanEndpoints.equals(expectedScanEndpoints),
                    "同台首个B动作之前全部物理端点含共享工作台必须在新扫描中逐项重读"); }
        }
        private boolean secondStep() { return runtime != null && Integer.valueOf(1).equals(runtime.status().get("stepIndex")); }
        private void observeScan(TaskConfiguration.Endpoint endpoint) {
            // 同台坐标不能区分节点；按协调器游标和本次扫描阶段记录后继观察。
            if (firstFinishConfirmed && secondStep() && scanStarts > finishScanStarts && runtime.phase() == TaskRuntime.Phase.SCANNING) {
                bScanEndpoints.add(endpoint.physicalSlotId());
            }
        }
        private static WorkbenchTransaction.Stack stack(String item, int count) { return new WorkbenchTransaction.Stack(item, count, 64, 64); }
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } checks++; }
}
