package org.betterautosteve.task;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;
import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Map;

/** 固定旧路线字段语料，防止新版本改写 schema 1..8 的读取契约。 */
public final class SerialRouteSchemaCompatibilityTest {
    private static final String KEY = "fixed-legacy-route-key";
    private static int checks;

    public static void main(String[] args) throws Exception {
        for (int schema = 1; schema <= 8; schema++) {
            SerialRoute route = decode(fixture(schema));
            check(route.worldKey.equals("world") && route.playerUuid.equals("00000000-0000-0000-0000-000000000001"),
                    "schema " + schema + " 保留路线所有者");
            int expectedNodes = schema >= 5 ? (schema == 6 || schema == 8 ? 3 : 2)
                    : schema == 2 || schema == 3 || schema == 4 ? 1 : 0;
            check(route.nodes.size() == expectedNodes,
                    "schema " + schema + " 保留该版本支持的节点字段");
            check(route.catalystBindings.size() == (schema >= 5 ? 1 : 0),
                    "schema " + schema + " 保留该版本催化剂绑定字段");
            if (schema >= 5 && schema < 8) {
                CatalystRouteBindings.Binding binding = route.catalystBindings.get(0);
                check(binding.inputs.equals(java.util.Collections.singletonList("feed"))
                                && "output".equals(binding.collection)
                                && binding.catalystSlots.get("mold").slot == 7,
                        "schema " + schema + " 保留输入、收货节点和物理催化剂槽范围");
            }
            if (schema == 8) {
                CatalystRouteBindings.Binding binding = route.catalystBindings.get(0);
                check(binding.independent() && "setup".equals(binding.setup)
                                && binding.catalystSlots.get("mold").slot == 7,
                        "schema 8 保留独立催化剂节点和物理槽范围");
            }
        }
        publicStoreReadsLegacyCatalystSchemas();
        System.out.println("SerialRouteSchemaCompatibilityTest: " + checks + " checks passed");
    }

    private static void publicStoreReadsLegacyCatalystSchemas() throws Exception {
        for (int schema = 1; schema <= 8; schema++) {
            ExecutionPlan plan = catalystPlan();
            Path directory = Files.createTempDirectory(Paths.get("build"), "legacy-route-read-");
            String routeKey = routeKey(plan);
            Path file = legacyFile(directory, routeKey, schema >= 7);
            try {
                Files.write(file, fixture(schema, routeKey).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                SerialRoute restored = SerialRouteStore.read(directory, plan, "world",
                        "00000000-0000-0000-0000-000000000001", 0);
                check(restored.catalystBindings.size() == (schema >= 5 ? 1 : 0),
                        "公开读取入口保留 schema " + schema + " 的催化剂绑定数量");
                if (schema >= 5) {
                    check(restored.catalystBindings.get(0).catalystSlots.get("mold").toData().equals(
                                    TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 7, 1).toData()),
                            "公开读取入口保留 schema " + schema + " 的完整催化剂物理槽授权");
                }
            } finally {
                Files.deleteIfExists(file);
                Files.deleteIfExists(directory);
            }
        }
    }

    private static ExecutionPlan catalystPlan() {
        ExecutionPlan.Node recipe = new ExecutionPlan.Node(0, "legacy-recipe", "product", 1, 1,
                Collections.singletonMap("raw", 1L), Collections.emptyMap(), Collections.emptyMap(),
                Collections.emptyList(), true, ExecutionPlan.OutputKind.ITEM_COUNT, false,
                Collections.singletonMap("mold", 1L));
        return ExecutionPlan.compile("legacy-catalyst-tree", Collections.singletonList(recipe),
                Collections.singletonList(recipe.id));
    }

    private static SerialRoute decode(String json) throws Exception {
        Method decoder = SerialRouteStore.class.getDeclaredMethod("decode", Map.class, String.class);
        decoder.setAccessible(true);
        Gson parser = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
        Map<String,Object> value = TaskConfiguration.map(parser.fromJson(json, Object.class));
        return (SerialRoute) decoder.invoke(null, value, KEY);
    }

    private static String fixture(int schema) {
        return fixture(schema, KEY);
    }

    private static String fixture(int schema, String key) {
        StringBuilder json = new StringBuilder("{\"schema\":").append(schema)
                .append(",\"key\":\"").append(key).append("\",\"worldKey\":\"world\"")
                .append(",\"playerUuid\":\"00000000-0000-0000-0000-000000000001\"")
                .append(",\"dimension\":0,\"nodes\":").append(nodes(schema))
                .append(",\"receiver\":null,\"receivingSlots\":[]");
        if (schema >= 5) { json.append(",\"catalysts\":").append(catalysts(schema)); }
        if (schema >= 7) { json.append(",\"recipes\":").append(recipes(schema)); }
        return json.append('}').toString();
    }

    private static String nodes(int schema) {
        if (schema >= 5) { return catalystNodes(schema); }
        if (schema == 2) {
            return "[{\"id\":\"circuit\",\"kind\":\"SET_CIRCUIT\",\"identity\":null,"
                    + "\"amount\":4,\"item\":null,\"fluid\":null}]";
        }
        if (schema == 3) {
            return "[{\"id\":\"collect\",\"kind\":\"COLLECT_OUTPUT\",\"identity\":null,"
                    + "\"amount\":0,\"item\":null,\"fluid\":null,\"collection\":"
                    + "{\"resources\":[],\"itemSlots\":[],\"fluidPorts\":[]}}]";
        }
        if (schema == 4) {
            return "[{\"id\":\"craft\",\"kind\":\"CRAFT\",\"identity\":\"0\","
                    + "\"amount\":1,\"item\":null,\"fluid\":null,\"collection\":null}]";
        }
        return "[]";
    }

    private static String catalysts(int schema) {
        String slots = "{\"mold\":{\"worldKey\":\"world\",\"dimension\":0,\"location\":\"BLOCK\","
                + "\"x\":1,\"y\":4,\"z\":0,\"playerUuid\":null,\"adapter\":\"inventory-api\","
                + "\"adapterVersion\":1,\"slot\":7,\"side\":1,\"inventorySlots\":8}}";
        if (schema == 8) {
            return "[{\"recipeNodeId\":0,\"recipeKey\":\"legacy-recipe\",\"slots\":" + slots
                    + ",\"setup\":\"setup\"}]";
        }
        String row = "{\"recipeNodeId\":0,\"recipeKey\":\"legacy-recipe\",\"slots\":" + slots
                + ",\"inputs\":[\"feed\"],\"collection\":\"output\"";
        if (schema >= 6) { row += schema == 6 ? ",\"setup\":\"setup\"" : ",\"setup\":null"; }
        return "[" + row + "}]";
    }

    private static String catalystNodes(int schema) {
        String inputEndpoint = endpoint(5), outputEndpoint = endpoint(6);
        String setup = "{\"id\":\"setup\",\"kind\":\"BIND_CATALYST\",\"identity\":null,"
                + "\"amount\":0,\"item\":null,\"fluid\":null,\"collection\":null}";
        String feed = "{\"id\":\"feed\",\"kind\":\"ITEM_INPUT\",\"identity\":\"raw\","
                + "\"amount\":1,\"item\":" + inputEndpoint + ",\"fluid\":null,\"collection\":null}";
        String output = "{\"id\":\"output\",\"kind\":\"ITEM_OUTPUT\",\"identity\":\"product\","
                + "\"amount\":1,\"item\":" + outputEndpoint + ",\"fluid\":null,\"collection\":null}";
        if (schema == 6 || schema == 8) { return "[" + setup + "," + feed + "," + output + "]"; }
        return "[" + feed + "," + output + "]";
    }

    private static String recipes(int schema) {
        String nodes = schema == 8 ? "[\"setup\",\"feed\",\"output\"]" : "[\"feed\",\"output\"]";
        return "[{\"recipeNodeId\":0,\"recipeKey\":\"legacy-recipe\",\"nodes\":" + nodes
                + ",\"capacities\":{},\"itemOutputs\":{},\"fluidOutputs\":{}}]";
    }

    private static String endpoint(int slot) {
        return "{\"worldKey\":\"world\",\"dimension\":0,\"location\":\"BLOCK\","
                + "\"x\":1,\"y\":4,\"z\":0,\"playerUuid\":null,\"adapter\":\"inventory-api\","
                + "\"adapterVersion\":1,\"slot\":" + slot + ",\"side\":1,\"inventorySlots\":8}";
    }

    private static String routeKey(ExecutionPlan plan) throws Exception {
        Method key = SerialRouteStore.class.getDeclaredMethod("key", ExecutionPlan.class,
                String.class, String.class, int.class);
        key.setAccessible(true);
        return (String) key.invoke(null, plan, "world", "00000000-0000-0000-0000-000000000001", 0);
    }

    private static Path legacyFile(Path directory, String key, boolean recipes) throws Exception {
        Method file = SerialRouteStore.class.getDeclaredMethod(recipes ? "recipeFile" : "file", Path.class, String.class);
        file.setAccessible(true);
        return (Path) file.invoke(null, directory, key);
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
        checks++;
    }
}
