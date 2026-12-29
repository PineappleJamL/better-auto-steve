package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 独立实际预算回归；内存端口仅核唯一协调器与文件屏障，不代表原生炉加工或实机许可。 */
public final class TaskRuntimeMachineBudgetTest {
    private static int checks;
    private TaskRuntimeMachineBudgetTest() {}

    public static void main(String[] args) throws Exception {
        shortageUsesActualQuantity();
        zeroDoesNotCreateActions();
        actualTakeAndFeedKeepPrivateBaseline();
        surplusOutputCapacity();
        ambiguousInputSlotRejected();
        inputCapacityAndPartialFeed();
        wrongMachineShape();
        materialStackLimit();
        splitPrivateSource();
        System.out.println("TaskRuntimeMachineBudgetTest: " + checks + " checks passed");
    }

    private static void shortageUsesActualQuantity() throws Exception {
        Fixture fixture = new Fixture(2, 1, 1);
        fixture.start(); fixture.scan();
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED, "树需1而实际需2时，来源1须明确缺料停止");
        Map<?, ?> missing = (Map<?, ?>)fixture.runtime.status().get("missingMaterials");
        check(Long.valueOf(1).equals(missing.get("ore")), "缺料差额来自实际2减真实来源1");
        check(fixture.port.moves == 0 && fixture.port.writes.isEmpty() && fixture.port.count(chest()) == 1,
                "实际量不足时不先取树建议1、不生成在途意图");
    }

    private static void zeroDoesNotCreateActions() throws Exception {
        Fixture fixture = new Fixture(0, 1, 1);
        fixture.start(); fixture.scan();
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED, "实际0保留非零目标且明确停下");
        check(fixture.runtime.reason().contains("0") || fixture.runtime.reason().contains("零"), "零投料停止原因可见");
        check(fixture.port.moves == 0 && fixture.port.writes.isEmpty() && fixture.port.count(chest()) == 1,
                "零投料不构造count0意图或回执、不消耗原料");
        check(!"COMPLETED".equals(fixture.runtime.status().get("sessionState")), "空实际向量不能冒认目标完成");
        check(fixture.plan.steps.get(0).node.target == 1 && fixture.plan.steps.get(0).node.outputPerRun == 1,
                "实际0不重写树目标与产率");
    }

    private static void actualTakeAndFeedKeepPrivateBaseline() throws Exception {
        Fixture fixture = new Fixture(2, 2, 1);
        fixture.port.put(bag(0), "ore", 3);
        fixture.start(); fixture.scan();
        check(fixture.runtime.phase() == TaskRuntime.Phase.READY, "完整来源2按实际预算通过新鲜预检");
        fixture.runtime.transfer(TaskSession.Kind.TAKE, "ore", 2, chest(), bag(0));
        check(fixture.runtime.phase() == TaskRuntime.Phase.WRITE_PENDING && fixture.port.moves == 0,
                "实际取2先持久pending，不先改库存");
        TaskRuntimeStore.Envelope takePending = fixture.port.latest();
        check(number(takePending.toData(), "runtimeSchema") == 4 && number(takePending.session, "schemaVersion") == 2,
                "实际配置进入新版本运行契约而非旧树预算");
        check(takePending.session.containsKey("machineInputs") && takePending.pendingIntent.count == 2,
                "取料写前日志同时保留实际输入配置与实际动作量2");
        fixture.settle();
        check(fixture.runtime.phase() == TaskRuntime.Phase.READY && fixture.port.count(chest()) == 0
                && fixture.port.count(bag(0)) == 5, "实际取2完整确认，私人原料3保持基线");
        fixture.runtime.transfer(TaskSession.Kind.FEED, "ore", 2, bag(0), input());
        check(fixture.runtime.phase() == TaskRuntime.Phase.WRITE_PENDING && fixture.port.moves == 1,
                "实际投2仍先落盘且没有提前投料");
        TaskRuntimeStore.Envelope feedPending = fixture.port.latest();
        Map<?, ?> action = (Map<?, ?>)feedPending.session.get("pending");
        check(number(action, "inputSlot") == 0 && number(action, "count") == 2,
                "投料pending固定当前物理输入槽0及实际2，不合并或裁剪为树1");
        check(feedPending.pendingIntent.sourceReserved == 3 && feedPending.pendingIntent.count == 2,
                "FEED意图预留私人同身份原料3，仅投本任务取得2");
        check(TaskRuntimeStore.Envelope.fromData(feedPending.toData()).toData().equals(feedPending.toData()),
                "带槽位实际预算pending严格往返，不在恢复时丢掉预算");
        java.nio.file.Path file=java.nio.file.Files.createTempDirectory("actual-machine-budget").resolve("task.json");
        TaskRuntimeStore.write(file,feedPending);
        check(TaskRuntimeStore.read(file).toData().equals(feedPending.toData()),"schema4真实文件严格往返保留逐槽预算、pending和私人预留");
        Map<String, Object> downgraded = new LinkedHashMap<String, Object>(feedPending.toData());
        downgraded.put("runtimeSchema", 1L);
        downgraded.remove("pendingWorkbench"); downgraded.remove("workbenchReceipts"); downgraded.remove("furnaceFacts");
        reject(() -> TaskRuntimeStore.Envelope.fromData(downgraded), "旧运行schema不得接受新实际预算解释");
        Map<String,Object> changedAction = new LinkedHashMap<String,Object>(TaskConfiguration.map(feedPending.session.get("pending")));
        changedAction.put("inputSlot",2L);
        Map<String,Object> changedSession = new LinkedHashMap<String,Object>(feedPending.session);changedSession.put("pending",changedAction);
        Map<String,Object> changedEnvelope = new LinkedHashMap<String,Object>(feedPending.toData());changedEnvelope.put("session",changedSession);
        reject(()->TaskRuntimeStore.Envelope.fromData(changedEnvelope),"不能把投料意图改挂另一物理槽预算");
        fixture.port.complete(); fixture.tick();
        check(fixture.port.moves == 2 && fixture.port.count(bag(0)) == 3 && fixture.port.count(input()) == 2,
                "即时双端回执完整投2且不动私人3");
        check(fixture.runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED,
                "实际FEED后等待自己的持久确认，不将自然加工当完成");
        TaskRuntimeStore.Envelope confirmed = fixture.port.latest();
        check(confirmed.pendingIntent == null && confirmed.receipts.size() == 2
                && confirmed.receipts.get(1).intent.count == 2, "确认文件记真实投2，无零回执或补齐回执");
        check(number(confirmed.session, "confirmedRuns") == 0 && number(confirmed.session, "stepIndex") == 0,
                "实际超量已投不推进树目标完成份数");
        fixture.port.complete(); fixture.tick();
        check(fixture.runtime.phase() == TaskRuntime.Phase.BLOCKED && fixture.port.moves == 2,
                "缺专用自然转换与余料收尾证明时停下，不追加投料或收货");
        TaskRuntime recovered = new TaskRuntime(new Port(2));
        recovered.restore(TaskRuntimeStore.Envelope.fromData(confirmed.toData()), "world", "new-episode",
                ExecutionPlan.Mode.ONE_RECIPE);
        check(recovered.phase() == TaskRuntime.Phase.BLOCKED, "新进程不能由实际预算或原始炉帧重建执行资格");
        check(fixture.plan.steps.get(0).node.target == 1 && fixture.plan.steps.get(0).node.outputPerRun == 1
                && Long.valueOf(1).equals(fixture.plan.steps.get(0).node.inputsPerRun.get("ore")),
                "实际投2全过程保持原树目标1、产率1与单次投入建议1");
    }

    private static void surplusOutputCapacity() throws Exception {
        Fixture legacy = new Fixture(2, 2, 64); tightBag(legacy.port);
        legacy.runtime.start(legacy.plan, legacy.configuration, "legacy-capacity", "episode", ExecutionPlan.Mode.ONE_RECIPE);
        legacy.scan();
        check(legacy.runtime.phase() == TaskRuntime.Phase.READY, "同背包旧树单次产64确实可容纳，容量对照有效");
        Fixture actual = new Fixture(2, 2, 64); tightBag(actual.port);
        actual.start(); actual.scan();
        check(actual.runtime.phase() == TaskRuntime.Phase.BLOCKED && actual.runtime.reason().contains("容量"),
                "实际2可能产128不能沿树64的容量凭据放行");
        check(actual.port.moves == 0 && actual.port.writes.isEmpty(), "超量产物或收尾容量不足在第一笔真实动作前停止");
    }

    private static void ambiguousInputSlotRejected() throws Exception {
        Fixture fixture = new Fixture(2, 2, 1);
        List<Binding> bindings = new ArrayList<Binding>(fixture.configuration.bindings);
        bindings.add(new Binding(0, Role.INPUT, Endpoint.block("world", 0, 2, 4, 0, "minecraft-furnace", 1, 0, 1)));
        TaskConfiguration ambiguous = new TaskConfiguration("world", 1, bindings);
        reject(() -> startActual(fixture.runtime, fixture.plan, ambiguous, fixture.edit),
                "两个不同机器的物理slot0不能共享同一实际槽预算");
        check(fixture.port.moves == 0 && fixture.port.writes.isEmpty(), "槽号歧义在读取或派发前拒绝，无半执行");
    }

    private static void inputCapacityAndPartialFeed() throws Exception {
        Fixture tooLarge=new Fixture(65,64,1);
        Endpoint extra=Endpoint.block("world",0,0,4,0,"minecraft-chest",1,1,-1);
        tooLarge.port.put(extra,"ore",1);
        List<Binding> bindings=new ArrayList<Binding>(tooLarge.configuration.bindings);bindings.add(new Binding(0,Role.SOURCE,extra));
        startActual(tooLarge.runtime,tooLarge.plan,new TaskConfiguration("world",1,bindings),tooLarge.edit);tooLarge.scan();
        check(tooLarge.runtime.phase()==TaskRuntime.Phase.BLOCKED&&tooLarge.runtime.reason().contains("容量")
                &&tooLarge.port.moves==0,"有完整65来源但超出物理输入槽上限时在取料前拒绝");
        Fixture partial=new Fixture(2,2,1);partial.start();partial.scan();
        partial.runtime.transfer(TaskSession.Kind.TAKE,"ore",2,chest(),bag(0));partial.settle();
        int writes=partial.port.writes.size();partial.runtime.transfer(TaskSession.Kind.FEED,"ore",1,bag(0),input());
        check(partial.runtime.phase()==TaskRuntime.Phase.BLOCKED&&partial.port.moves==1
                &&partial.port.writes.size()==writes&&partial.port.count(bag(0))==2,"当前单炉不先分段投1后遗留不可继续的第二份");
    }

    private static void wrongMachineShape() throws Exception {
        Fixture fixture=new Fixture(2,2,1);
        for(boolean wrongSide:new boolean[]{false,true}){
            List<Binding> bindings=new ArrayList<Binding>();
            for(Binding binding:fixture.configuration.bindings){
                if(binding.role==Role.INPUT){
                    bindings.add(new Binding(0,Role.INPUT,Endpoint.block("world",0,1,4,0,
                            wrongSide?"minecraft-furnace":"minecraft-chest",1,0,-1)));
                }else{bindings.add(binding);}
            }
            reject(()->startActual(fixture.runtime,fixture.plan,new TaskConfiguration("world",1,bindings),fixture.edit),
                    "树熔炼标签不能把普通箱或错误输入侧面授予炉容量解释");
        }
        check(fixture.runtime.status().get("taskId")==null&&fixture.port.moves==0,"错误机器形状不占活动任务或读取世界");
    }

    private static void materialStackLimit() throws Exception {
        Fixture fixture=new Fixture(2,1,1);
        Endpoint extra=Endpoint.block("world",0,0,4,0,"minecraft-chest",1,1,-1);
        fixture.port.slots.put(chest().physicalSlotId(),new TaskRuntime.Slot(chest(),"ore",1,64,1));
        fixture.port.slots.put(extra.physicalSlotId(),new TaskRuntime.Slot(extra,"ore",1,64,1));
        List<Binding> bindings=new ArrayList<Binding>(fixture.configuration.bindings);bindings.add(new Binding(0,Role.SOURCE,extra));
        startActual(fixture.runtime,fixture.plan,new TaskConfiguration("world",1,bindings),fixture.edit);fixture.scan();
        check(fixture.runtime.phase()==TaskRuntime.Phase.BLOCKED&&fixture.runtime.reason().contains("容量")
                &&fixture.port.moves==0&&fixture.port.writes.isEmpty(),"材料不可堆叠时不能把空炉槽默认64作为真实投料容量");
    }

    private static void splitPrivateSource() throws Exception {
        Fixture fixture=new Fixture(2,2,1);fixture.port.put(bag(0),"ore",63);
        fixture.start();fixture.scan();
        check(fixture.runtime.phase()==TaskRuntime.Phase.BLOCKED&&fixture.runtime.reason().contains("非私人来源槽容量")
                &&fixture.port.moves==0&&fixture.port.writes.isEmpty()&&fixture.port.count(bag(0))==63,
                "合堆会把任务2分散到私人63两侧时在首取前拒绝，不留下无法单次投料的两份1");
    }

    private static void tightBag(Port port) {
        port.put(bag(0), "ingot", 1);
        for (int slot = 2; slot < 36; slot++) { port.put(bag(slot), "stone", 64); }
    }

    private static void startActual(TaskRuntime runtime, ExecutionPlan plan, TaskConfiguration config,
            MachineInputConfiguration edit) throws Exception {
        Method method;
        try {
            method = TaskRuntime.class.getMethod("start", ExecutionPlan.class, TaskConfiguration.class, String.class,
                    String.class, ExecutionPlan.Mode.class, List.class);
        } catch (NoSuchMethodException missing) {
            throw new AssertionError("TaskRuntime lacks the frozen actual machine-input start contract", missing);
        }
        try { method.invoke(runtime, plan, config, "actual-task", "episode", ExecutionPlan.Mode.ONE_RECIPE,
                    Collections.singletonList(edit)); }
        catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) { throw (Exception)cause; }
            if (cause instanceof Error) { throw (Error)cause; }
            throw new AssertionError(cause);
        }
    }

    private static final class Fixture {
        final ExecutionPlan plan;
        final TaskConfiguration configuration;
        final MachineInputConfiguration edit;
        final Port port;
        final TaskRuntime runtime;
        Fixture(long actual, int source, long yield) {
            plan = plan(yield); configuration = configuration();
            edit = MachineInputConfiguration.empty(plan, 0).assign(0, "ore").quantity(0, actual);
            port = new Port(source); runtime = new TaskRuntime(port);
        }
        void start() throws Exception { startActual(runtime, plan, configuration, edit); }
        void scan() { for (int i = 0; i < 16 && runtime.phase() == TaskRuntime.Phase.SCANNING; i++) { tick(); } }
        void tick() { port.clock++; runtime.observeMachine(port.clock, port.clock, port.clock * 50000000L); runtime.tick(); }
        void settle() { port.complete(); tick(); port.complete(); tick(); }
    }

    private static final class Port implements TaskRuntime.Ports {
        final Map<String, TaskRuntime.Slot> slots = new LinkedHashMap<String, TaskRuntime.Slot>();
        final List<TaskRuntimeStore.Envelope> writes = new ArrayList<TaskRuntimeStore.Envelope>();
        CompletableFuture<Void> pending;
        long clock;
        int moves;
        Port(int source) {
            put(chest(), "ore", source); put(input(), null, 0); put(output(), null, 0);
            for (int slot = 0; slot < 36; slot++) { put(bag(slot), null, 0); }
        }
        void put(Endpoint endpoint, String item, long count) {
            slots.put(endpoint.physicalSlotId(), new TaskRuntime.Slot(endpoint, count == 0 ? null : item, count, 64, 64));
        }
        int count(Endpoint endpoint) { return slots.get(endpoint.physicalSlotId()).count; }
        TaskRuntimeStore.Envelope latest() { return writes.get(writes.size() - 1); }
        void complete() { if (pending == null) { throw new AssertionError("缺少本次持久Future"); } pending.complete(null); }
        @Override public TaskRuntime.Slot read(Endpoint endpoint) {
            TaskRuntime.Slot old = slots.get(endpoint.physicalSlotId());
            if (old == null) { throw new AssertionError("读取未配置的独立测试槽"); }
            return new TaskRuntime.Slot(endpoint, old.item, old.count, old.slotLimit, old.stackLimit);
        }
        @Override public Future<Void> write(TaskRuntimeStore.Envelope envelope) {
            writes.add(envelope); pending = new CompletableFuture<Void>(); return pending;
        }
        @Override public TransferReceipt execute(TransferIntent intent, String episode, long sequence) {
            TaskRuntime.Slot from = read(intent.source), to = read(intent.target);
            if (intent.count > from.count - intent.sourceReserved) { throw new AssertionError("适配器不可转移私人预留"); }
            put(intent.source, from.item, from.count - intent.count); put(intent.target, intent.item, to.count + intent.count); moves++;
            return new TransferReceipt(intent, episode, sequence, read(intent.source).item, count(intent.source),
                    read(intent.target).item, count(intent.target));
        }
        @Override public TransferReceipt feedFurnace(FurnaceFeedTransaction.Request request,String episode,long sequence) {
            return execute(request.transfer,episode,sequence);
        }
        @Override public FurnaceProcessFacts.Frame sampleFurnace(Endpoint station, long serverTick, long worldTick, long nanoTime) {
            TaskRuntime.Slot in = read(input()), out = read(output());
            return new FurnaceProcessFacts.Frame(station, "test-native-lifetime", serverTick, worldTick, nanoTime, Arrays.asList(
                    new WorkbenchTransaction.Stack(in.item, in.count, 64, 64),
                    new WorkbenchTransaction.Stack("coal", 1, 64, 64),
                    new WorkbenchTransaction.Stack(out.item, out.count, 64, 64)), 0, 1600, 0);
        }
    }

    private static ExecutionPlan plan(long yield) {
        String key = "{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}";
        return ExecutionPlan.compile("actual-snapshot", Collections.singletonList(new ExecutionPlan.Node(0, key,
                "ingot", 1, yield, Collections.singletonMap("ore", 1L), Collections.<String, Long>emptyMap(),
                Collections.<Integer>emptyList(), true)), Collections.singletonList(0));
    }
    private static TaskConfiguration configuration() {
        List<Binding> bindings = new ArrayList<Binding>();
        bindings.add(new Binding(0, Role.SOURCE, chest())); bindings.add(new Binding(0, Role.DEPOSIT, chest()));
        bindings.add(new Binding(0, Role.INPUT, input())); bindings.add(new Binding(0, Role.OUTPUT, output()));
        for (int slot = 0; slot < 36; slot++) { bindings.add(new Binding(0, Role.BACKPACK, bag(slot))); }
        return new TaskConfiguration("world", 1, bindings);
    }
    private static Endpoint chest() { return Endpoint.block("world", 0, 0, 4, 0, "minecraft-chest", 1, 0, -1); }
    private static Endpoint input() { return Endpoint.block("world", 0, 1, 4, 0, "minecraft-furnace", 1, 0, 1); }
    private static Endpoint output() { return Endpoint.block("world", 0, 1, 4, 0, "minecraft-furnace", 1, 2, 0); }
    private static Endpoint bag(int slot) { return Endpoint.player("world", 0,
            "00000000-0000-0000-0000-000000000001", "player-main", 1, slot); }
    private static long number(Map<?, ?> data, String key) {
        Object value = data.get(key);
        if (!(value instanceof Number)) { throw new AssertionError("缺少精确数值字段：" + key); }
        return ((Number)value).longValue();
    }
    private interface Operation { void run() throws Exception; }
    private static void reject(Operation action, String message) throws Exception {
        checks++; try { action.run(); } catch (IllegalArgumentException | IllegalStateException expected) { return; }
        throw new AssertionError(message);
    }
    private static void check(boolean value, String message) { checks++; if (!value) { throw new AssertionError(message); } }
}
