package org.betterautosteve.client;

import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.ActiveTaskRegistry;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 直接核Host当前身份和空任务门；不读取库存，不调用真实夹具或世界。 */
public final class GtSteamFixtureHostTest {
    private static int checks;
    private static int writes;
    private GtSteamFixtureHostTest() {}

    public static void main(String[] args) throws Exception {
        for (String edge : new String[] {"idle", "paused", "unready", "noAdapter", "hostState", "thread", "noThread", "runtimeThread",
                "player", "nullExpected", "world", "closed", "blocked", "feedbackUnavailable", "clientMovementOwned",
                "command", "lease", "otherSave", "oldInstance", "saved", "active", "oldEpisode", "missingEpisode",
                "missingPublishedEpisode", "configuredStartPending", "configurationReadPending", "nativeWindowPending", "nativeWindow",
                "walkRequest", "receipt", "workbenchReceipt", "lateWorld", "lateEpisode", "lateCommand", "lateClosed"}) {
            run(edge, null);
        }
        for (TaskRuntime.Phase phase : TaskRuntime.Phase.values()) {
            if (phase != TaskRuntime.Phase.IDLE && phase != TaskRuntime.Phase.PAUSED) { run("phase", phase); }
        }
        System.out.println("GtSteamFixtureHostTest: " + checks + " checks passed");
    }

    private static void run(String edge, TaskRuntime.Phase phase) throws Exception {
        Path root = Files.createTempDirectory(Paths.get("build"), "gt-steam-fixture-host-");
        Path instance = Files.createDirectory(root.resolve("oldInstance".equals(edge) ? "test-instance-4580fd3b" : "test-instance-8ffd7066"));
        Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        writes = 0;
        try (TaskRuntimeHost host = new TaskRuntimeHost(instance)) {
            Player player = new Player();
            set(host, "owner", Thread.currentThread()); set(host, "player", player); set(host, "world", player.worldObj);
            set(host, "hostState", "READY"); set(host, "publishedEpisode", "episode"); set(host, "episode", "episode");
            Object ready = construct("org.betterautosteve.client.TaskRuntimeHost$WorldFiles", new Class<?>[] {Path.class, String.class},
                    instance.toRealPath().resolve("saves/" + ("otherSave".equals(edge) ? "WalkingFurnace" : "WalkingGtSteam")), "world");
            set(host, "ready", ready);
            Class<?> access = Class.forName("org.betterautosteve.inventory.NearbyInventoryAdapter$Access");
            Object proxy = java.lang.reflect.Proxy.newProxyInstance(access.getClassLoader(), new Class<?>[] {access},
                    (target, method, values) -> { throw new AssertionError("Host夹具门不能先读取或改写库存"); });
            Constructor<NearbyInventoryAdapter> adapter = NearbyInventoryAdapter.class.getDeclaredConstructor(access, String.class);
            adapter.setAccessible(true); set(host, "adapter", adapter.newInstance(proxy, "world"));
            // 发布摘要故意一直可用，边界必须核即时字段，不能借过期READY授权写操作。
            set(host, "published", Collections.<String,Object>singletonMap("hostState", "READY"));
            TaskRuntime runtime = (TaskRuntime) get(host, "runtime");
            if ("runtimeThread".equals(edge)) { set(runtime, "owner", new Thread()); }
            if ("paused".equals(edge)) { runtime.pause(); }
            if ("phase".equals(edge)) { set(runtime, "phase", phase); }
            if ("unready".equals(edge)) { set(host, "ready", null); }
            if ("noAdapter".equals(edge)) { set(host, "adapter", null); }
            if ("hostState".equals(edge)) { set(host, "hostState", "WAITING_WORLD"); }
            if ("thread".equals(edge)) { set(host, "owner", new Thread()); }
            if ("noThread".equals(edge)) { set(host, "owner", null); }
            if ("player".equals(edge)) { set(host, "player", new Player()); }
            if ("world".equals(edge)) { set(host, "world", new Object()); }
            for (String flag : new String[] {"closed", "blocked", "feedbackUnavailable", "clientMovementOwned"}) {
                if (flag.equals(edge)) { set(host, flag, true); }
            }
            if ("command".equals(edge)) { host.enqueuePause(); }
            if ("lease".equals(edge)) {
                set(host, "configurationLease", construct("org.betterautosteve.client.TaskRuntimeHost$ConfigurationLease",
                        new Class<?>[] {String.class, String.class}, "episode", "world"));
            }
            if ("saved".equals(edge)) { set(ready, "saved", savedTask()); }
            if ("active".equals(edge)) {
                ((ActiveTaskRegistry) get(runtime, "registry")).acquire(new TaskSession(plan(), "active-task", "world"), "world");
            }
            if ("oldEpisode".equals(edge)) { set(host, "episode", "new-episode"); }
            if ("missingEpisode".equals(edge)) { set(host, "episode", null); }
            if ("missingPublishedEpisode".equals(edge)) { set(host, "publishedEpisode", null); }
            if ("configuredStartPending".equals(edge)) {
                set(host, "configuredStartPending", construct("org.betterautosteve.client.TaskRuntimeHost$ConfiguredStart",
                        new Class<?>[] {String.class, StationBindings.class, List.class, long.class}, "pending-task", null, Collections.emptyList(), 0L));
            }
            ConfigurationRead.Request request = new ConfigurationRead.Request("token", "world", "episode",
                    "00000000-0000-0000-0000-000000000001", "snapshot", 0, 1, 4, 1, 0, false);
            if ("configurationReadPending".equals(edge)) { set(host, "configurationReadPending", request); }
            if ("nativeWindowPending".equals(edge)) {
                set(host, "nativeWindowPending", construct("org.betterautosteve.client.TaskRuntimeHost$NativeWindowRequest",
                        new Class<?>[] {ConfigurationRead.Request.class, long.class}, request, 0L));
            }
            if ("nativeWindow".equals(edge)) {
                NativeConfigurationWindow.Access nativeAccess = (NativeConfigurationWindow.Access) java.lang.reflect.Proxy.newProxyInstance(
                        NativeConfigurationWindow.Access.class.getClassLoader(), new Class<?>[] {NativeConfigurationWindow.Access.class},
                        (target, method, values) -> { throw new AssertionError("夹具门不得触碰原生窗口"); });
                set(host, "nativeWindow", new NativeConfigurationWindow(nativeAccess, player.worldObj, request, 0));
            }
            if ("walkRequest".equals(edge)) {
                set(host, "walkRequest", construct("org.betterautosteve.client.TaskRuntimeHost$WalkRequest",
                        new Class<?>[] {String.class, int.class, java.util.List.class, String.class}, "episode", 0, java.util.Collections.singletonList(new int[]{1,4,1}), "fixture"));
            }
            if ("receipt".equals(edge)) { transferReceipts(runtime).add(transferReceipt()); }
            if ("workbenchReceipt".equals(edge)) { workbenchReceipts(runtime).add(workbenchReceipt()); }
            boolean allowed = "idle".equals(edge) || "paused".equals(edge);
            Map<String,Object> marker = Collections.<String,Object>singletonMap("exactCallback", edge);
            try {
                Map<String,Object> result = host.gtSteamFixture("nullExpected".equals(edge) ? null : player, () -> {
                    check(((java.util.concurrent.locks.ReentrantLock)get(host, "walkLock")).isHeldByCurrentThread(), "夹具回调必须在同一walkLock屏障内"); writes++;
                    if("lateWorld".equals(edge)){set(host,"world",new Object());}
                    if("lateEpisode".equals(edge)){set(host,"episode","new-episode");}
                    if("lateCommand".equals(edge)){host.enqueuePause();}
                    if("lateClosed".equals(edge)){set(host,"closed",true);}
                    return marker;
                });
                check(allowed && writes == 1 && result == marker, "只在当前可信空任务IDLE/PAUSED执行回调：" + edge);
            } catch (IllegalStateException expected) {
                check(edge.startsWith("late")?writes==1:!allowed&&writes==0, "前置拒写或回调后失效必须保留未知不报成功：" + edge);
            }
        }
    }

    public static final class Player { public final Object worldObj = new Object(); }
    @SuppressWarnings("unchecked")
    private static List<TransferReceipt> transferReceipts(TaskRuntime runtime) throws Exception { return (List<TransferReceipt>) get(runtime, "receipts"); }
    @SuppressWarnings("unchecked")
    private static List<WorkbenchTransaction.Receipt> workbenchReceipts(TaskRuntime runtime) throws Exception { return (List<WorkbenchTransaction.Receipt>) get(runtime, "workbenchReceipts"); }
    private static TransferReceipt transferReceipt() {
        TaskConfiguration.Endpoint source = TaskConfiguration.Endpoint.block("world", 0, 1, 4, 1, "vanilla-chest", 1, 0, -1);
        TaskConfiguration.Endpoint target = TaskConfiguration.Endpoint.block("world", 0, 2, 4, 1, "vanilla-chest", 1, 0, -1);
        TransferIntent intent = new TransferIntent("old-task", "snapshot", 1, "old-action", 0, "episode", 0,
                TaskSession.Kind.TAKE, "input", 1, source, target, 1, 0, 64, 64, 0, 0);
        return new TransferReceipt(intent, "episode", 1, null, 0, "input", 1);
    }
    private static WorkbenchTransaction.Receipt workbenchReceipt() {
        List<WorkbenchTransaction.Stack> before = new ArrayList<WorkbenchTransaction.Stack>(), after = new ArrayList<WorkbenchTransaction.Stack>(), gridAfter = new ArrayList<WorkbenchTransaction.Stack>();
        List<Integer> reserved = new ArrayList<Integer>(), grid = new ArrayList<Integer>();
        for (int index = 0; index < 36; index++) {
            before.add(new WorkbenchTransaction.Stack(index < 9 ? "input" : null, index < 9 ? 1 : 0, 64, 64));
            after.add(new WorkbenchTransaction.Stack(index == 9 ? "output" : null, index == 9 ? 1 : 0, 64, 64)); reserved.add(0);
            if (index < 9) { grid.add(index); gridAfter.add(new WorkbenchTransaction.Stack(null, 0, 64, 64)); }
        }
        TaskConfiguration.Endpoint station = TaskConfiguration.Endpoint.block("world", 0, 1, 4, 1, "minecraft-workbench", 1, 0, -1);
        WorkbenchTransaction.Intent intent = new WorkbenchTransaction.Intent("old-task", "snapshot", 1, "old-craft", 0,
                "episode", 0, 0, station, "recipe", grid, before, reserved, "output", 1);
        return new WorkbenchTransaction.Receipt(intent, "episode", 1, after, gridAfter,
                new WorkbenchTransaction.Stack("output", 1, 64, 64), "net.minecraft.inventory.SlotCrafting");
    }
    private static ExecutionPlan plan() {
        ExecutionPlan.Node node = new ExecutionPlan.Node(7, "recipe", "output", 1, 1, Collections.singletonMap("input", 9L),
                Collections.<String,Long>emptyMap(), Collections.<Integer>emptyList(), true);
        return ExecutionPlan.compile("snapshot", Collections.singletonList(node), Collections.singletonList(7));
    }
    private static TaskRuntimeStore.Envelope savedTask() {
        TaskConfiguration config = new TaskConfiguration("world", 0, Collections.singletonList(new TaskConfiguration.Binding(
                7, TaskConfiguration.Role.SOURCE, TaskConfiguration.Endpoint.block("world", 0, 1, 4, 1, "vanilla-chest", 1, 0, -1))));
        return new TaskRuntimeStore.Envelope(new TaskSession(plan(), "saved-task", "world").checkpoint(), config, null, Collections.<TransferReceipt>emptyList());
    }
    private static Object construct(String type, Class<?>[] types, Object... values) throws Exception {
        Constructor<?> constructor = Class.forName(type).getDeclaredConstructor(types); constructor.setAccessible(true); return constructor.newInstance(values);
    }
    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
}
