package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public final class SerialConfigurationEntryTest {
    public static void main(String[] args) throws Exception {
        String player = "00000000-0000-0000-0000-000000000001";
        ExecutionPlan.Node recipe = new ExecutionPlan.Node(0, "recipe", "ingot", 1, 1,
                Collections.singletonMap("ore", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("snapshot", Collections.singletonList(recipe), Collections.singletonList(0));
        StationBindings bindings = StationBindings.empty(plan, "world", "episode", player, 0);
        SerialRoute.Node first = new SerialRoute.Node("a", SerialRoute.Kind.ITEM_INPUT, "ore", 1, null, null);
        SerialRoute.Node second = new SerialRoute.Node("b", SerialRoute.Kind.ITEM_OUTPUT, "ingot", 1, null, null);
        SerialRoute route = new SerialRoute("world", player, 0, Arrays.asList(first, second));
        TaskRuntimeHost host = allocate(TaskRuntimeHost.class);
        Map<String, Object> state = new LinkedHashMap<String, Object>();
        state.put("worldKey", "world");
        state.put("episode", "episode");
        state.put("playerUuid", player);
        state.put("dimension", 0);
        set(host, "published", state);

        ConfigurationClient client = allocate(ConfigurationClient.class);
        Object graphScreen = new Object();
        TreeConfigurationFlow flow = new TreeConfigurationFlow();
        flow.open(new Object());
        flow.ready();
        flow.graph(graphScreen);
        set(client, "treeFlow", flow);
        set(client, "host", host);
        set(client, "bindings", bindings);
        set(client, "graphScreen", graphScreen);
        set(client, "serialLoadAttempted", true);
        set(client, "selectedSlots", new LinkedHashSet<Integer>());

        load(client, route, "");
        SerialRoute loaded = (SerialRoute) get(client, "serialRoute");
        check(loaded != null && loaded.nodes.size() == 2 && loaded.nodes.get(0) == first && loaded.nodes.get(1) == second
                && get(client, "serialDraft") == null
                && !Boolean.TRUE.equals(get(client, "graphDetail")), "普通配置入口显示全部步骤: route="
                        +(loaded==null?"null":loaded.nodes.size())+", draft="+get(client,"serialDraft")
                        +", detail="+get(client,"graphDetail")+", failure="+get(client,"graphFailure"));

        load(client, route, "b");
        check(second == get(client, "serialDraft") && Boolean.TRUE.equals(get(client, "graphDetail"))
                && "".equals(get(client, "pendingReviewNodeId")), "明确查看失败节点仍打开该步骤");

        load(client, route, "deleted");
        check(get(client, "serialDraft") == null && !Boolean.TRUE.equals(get(client, "graphDetail"))
                && "".equals(get(client, "pendingReviewNodeId")), "失败节点已删除时回到路线，不打开任一其它节点");
        System.out.println("SerialConfigurationEntryTest: 3 checks passed");
    }

    private static void load(ConfigurationClient client, SerialRoute route, String review) throws Exception {
        set(client, "pendingReviewNodeId", review);
        set(client, "serialLoading", CompletableFuture.completedFuture(route));
        Method tick = ConfigurationClient.class.getDeclaredMethod("tickSerialRoute");
        tick.setAccessible(true);
        tick.invoke(client);
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        Field singleton = unsafe.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(singleton.get(null), type));
    }

    private static Field field(Object object, String name) throws ReflectiveOperationException {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object get(Object object, String name) throws ReflectiveOperationException {
        return field(object, name).get(object);
    }

    private static void set(Object object, String name, Object value) throws ReflectiveOperationException {
        field(object, name).set(object, value);
    }

    private static void check(boolean valid, String context) {
        if (!valid) { throw new AssertionError(context); }
    }
}
