package org.betterautosteve.client;

import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.ActiveTaskRegistry;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferReceipt;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 直接检查Host即时字段；发布的旧IDLE摘要不能授权夹具写入。 */
public final class EmptyFurnaceFixtureHostTest {
    private static int checks;
    private static int writes;
    private EmptyFurnaceFixtureHostTest() {}
    public static void main(String[] args) throws Exception {
        if (args.length == 0) { run(false); run(true); }
        else { run(true); }
        System.out.println("EmptyFurnaceFixtureHostTest: " + checks + " checks passed");
    }
    private static void run(boolean material) throws Exception {
        Path instance = Files.createTempDirectory(Paths.get("build"), "fixture-host-").resolve("test-instance-serial");
        Files.createDirectories(instance); Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        for (String edge : new String[] {"unready", "thread", "player", "world", "closed", "blocked", "feedbackUnavailable",
                "clientMovementOwned", "command", "lease", "otherSave", "saved", "active", "phase", "configuredStartPending",
                "oldEpisode", "missingEpisode", "configurationReadPending", "walkRequest", "ok"}) {
            writes = 0;
            try (TaskRuntimeHost host = new TaskRuntimeHost(instance)) {
                Player player = new Player();
                set(host, "owner", Thread.currentThread()); set(host, "player", player); set(host, "world", player.worldObj);
                set(host, "hostState", "READY"); set(host, "publishedEpisode", "episode"); set(host, "episode", "episode");
                Class<?> type = Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
                Constructor<?> create = type.getDeclaredConstructor(Path.class, String.class); create.setAccessible(true);
                set(host, "ready", create.newInstance(instance.toRealPath().resolve("saves/" + ("otherSave".equals(edge) ? "OldWorld" : "WalkingFurnace")), "world"));
                Class<?> access = Class.forName("org.betterautosteve.inventory.NearbyInventoryAdapter$Access");
                Object proxy = java.lang.reflect.Proxy.newProxyInstance(access.getClassLoader(), new Class<?>[] {access},
                        (target, method, values) -> { throw new AssertionError("夹具门不得读取库存"); });
                Constructor<NearbyInventoryAdapter> adapter = NearbyInventoryAdapter.class.getDeclaredConstructor(access, String.class);
                adapter.setAccessible(true); set(host, "adapter", adapter.newInstance(proxy, "world"));
                // 摘要始终是过时的可用状态，必须由当前门拒绝。
                set(host, "published", Collections.<String,Object>singletonMap("hostState", "READY"));
                if ("unready".equals(edge)) { set(host, "ready", null); }
                if ("thread".equals(edge)) { set(host, "owner", new Thread()); }
                if ("player".equals(edge)) { set(host, "player", new Player()); }
                if ("world".equals(edge)) { set(host, "world", new Object()); }
                for (String flag : new String[] {"closed", "blocked", "feedbackUnavailable", "clientMovementOwned"}) {
                    if (flag.equals(edge)) { set(host, flag, true); }
                }
                if ("command".equals(edge)) { host.enqueuePause(); }
                if ("lease".equals(edge)) {
                    Class<?> lease = Class.forName("org.betterautosteve.client.TaskRuntimeHost$ConfigurationLease");
                    Constructor<?> constructor = lease.getDeclaredConstructor(String.class, String.class); constructor.setAccessible(true);
                    set(host, "configurationLease", constructor.newInstance("episode", "world"));
                }
                if ("saved".equals(edge)) { set(get(host, "ready"), "saved", savedTask()); }
                if ("active".equals(edge)) {
                    // 故意保持phase为IDLE，独立证明活动任务所有权也会挡住旧摘要。
                    ActiveTaskRegistry registry = (ActiveTaskRegistry)get(get(host, "runtime"), "registry");
                    registry.acquire(new TaskSession(plan(), "active-task", "world"), "world");
                }
                if ("phase".equals(edge)) { set(get(host, "runtime"), "phase", TaskRuntime.Phase.SCANNING); }
                if ("oldEpisode".equals(edge)) { set(host, "episode", "new-episode"); }
                if ("missingEpisode".equals(edge)) { set(host, "episode", null); }
                if ("configuredStartPending".equals(edge)) {
                    Class<?> pending = Class.forName("org.betterautosteve.client.TaskRuntimeHost$ConfiguredStart");
                    Constructor<?> constructor = pending.getDeclaredConstructor(String.class, StationBindings.class, List.class, long.class);
                    constructor.setAccessible(true);
                    set(host, "configuredStartPending", constructor.newInstance("pending-task", null, Collections.emptyList(), 0L));
                }
                if ("configurationReadPending".equals(edge)) {
                    set(host, "configurationReadPending", new ConfigurationRead.Request("token", "world", "episode",
                            "00000000-0000-0000-0000-000000000001", "snapshot", 0, 1, 4, 1, 0, false));
                }
                if ("walkRequest".equals(edge)) {
                    Class<?> request = Class.forName("org.betterautosteve.client.TaskRuntimeHost$WalkRequest");
                    Constructor<?> constructor = request.getDeclaredConstructor(String.class, int.class, java.util.List.class, String.class);
                    constructor.setAccessible(true);
                    set(host, "walkRequest", constructor.newInstance("episode", 0, java.util.Collections.singletonList(new int[]{1,4,1}), "fixture-scope"));
                }
                try {
                    Map<String,Object> result = !material
                            ? host.emptyFurnaceFixture(player, () -> { writes++; return Collections.emptyMap(); })
                            : host.furnaceMaterialFixture(player, () -> { writes++; return Collections.emptyMap(); });
                    check("ok".equals(edge) && result.isEmpty() && writes == 1, "仅当前可信空闲身份允许一次准备：" + edge);
                } catch (IllegalStateException expected) {
                    check(!"ok".equals(edge) && writes == 0, "边界拒绝须在写世界前：" + edge);
                }
            }
        }
    }
    public static final class Player { public final Object worldObj = new Object(); }
    private static ExecutionPlan plan() {
        ExecutionPlan.Node node = new ExecutionPlan.Node(7, "recipe", "output", 1, 1,
                Collections.singletonMap("input", 9L), Collections.<String,Long>emptyMap(), Collections.<Integer>emptyList(), true);
        return ExecutionPlan.compile("snapshot", Collections.singletonList(node), Collections.singletonList(7));
    }
    private static TaskRuntimeStore.Envelope savedTask() {
        TaskConfiguration configuration = new TaskConfiguration("world", 0, Collections.singletonList(new TaskConfiguration.Binding(
                7, TaskConfiguration.Role.SOURCE, TaskConfiguration.Endpoint.block("world", 0, 1, 4, 1, "vanilla-chest", 1, 0, -1))));
        return new TaskRuntimeStore.Envelope(new TaskSession(plan(), "saved-task", "world").checkpoint(), configuration,
                null, Collections.<TransferReceipt>emptyList());
    }
    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
}
