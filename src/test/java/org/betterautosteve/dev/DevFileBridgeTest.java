package org.betterautosteve.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

/** 文件协议测试只使用临时目录，不加载游戏或启动器。 */
public final class DevFileBridgeTest {
    private static int passed;

    private DevFileBridgeTest() {}

    public static void main(String[] arguments) throws Exception {
        Path directory = Files.createTempDirectory("walking-dev-bridge-");
        try {
            try (DevFileBridge bridge = new DevFileBridge(directory)) {
                check(bridge.poll() == null, "无请求时立即返回");
                send(directory, "{\"id\":\"first_1\",\"action\":\"status\"}");
                DevFileBridge.Request first = awaitRequest(bridge);
                check("first_1".equals(first.id) && "status".equals(first.action), "请求身份与动作保持");
                check(first.args.size() == 0, "省略参数产生空对象");
                check(bridge.poll() == null, "请求只递送一次");
                send(directory, "{\"id\":\"second-2\",\"action\":\"open_tree\",\"args\":{\"groupId\":7}}");
                Thread.sleep(180);
                check(bridge.poll() == null, "繁忙时不覆盖当前请求");
                bridge.complete(first, Collections.<String, Object>singletonMap("label", "空流体单元"));
                JsonObject response = awaitResponse(directory, "first_1");
                check(response.get("ok").getAsBoolean(), "成功响应可读取");
                check("空流体单元".equals(response.getAsJsonObject("result").get("label").getAsString()), "UTF-8结果保持");
                DevFileBridge.Request second = awaitRequest(bridge);
                check("second-2".equals(second.id) && second.args.get("groupId").getAsInt() == 7,
                    "下一请求保留独立身份与纯参数");
                bridge.complete(first, Collections.<String, Object>singletonMap("wrong", true));
                bridge.fail(second, "TEST_FAILURE", "示例失败");
                response = awaitResponse(directory, "second-2");
                check(!response.get("ok").getAsBoolean(), "失败响应保留正确请求id");
                check("TEST_FAILURE".equals(response.getAsJsonObject("error").get("code").getAsString()), "错误码保持");

                send(directory, "{\"id\":\"inventory\",\"action\":\"scan_inventory\"}");
                DevFileBridge.Request inventory = awaitRequest(bridge);
                check("scan_inventory".equals(inventory.action), "主背包扫描是固定白名单动作");
                bridge.complete(inventory, Collections.<String, Object>singletonMap("slots", 36));
                check(awaitResponse(directory, "inventory").get("ok").getAsBoolean(), "背包扫描结果经文件桥返回");
                send(directory, "{\"id\":\"plan_preview\",\"action\":\"preview_plan\"}");
                DevFileBridge.Request preview = awaitRequest(bridge);
                check("preview_plan".equals(preview.action), "计划预览不使用任意脚本入口");
                bridge.complete(preview, Collections.<String, Object>singletonMap("executable", false));
                check(!awaitResponse(directory, "plan_preview").getAsJsonObject("result")
                        .get("executable").getAsBoolean(), "预览不会变成可执行授权");
                for (String action : new String[] {"scan_open_container", "prepare_chest_fixture", "open_chest_fixture", "transfer_chest_fixture_roundtrip", "create_workbench_world", "prepare_workbench_fixture", "runtime_craft", "runtime_finish", "runtime_auto_complete", "runtime_auto_workbench"}) {
                    send(directory, "{\"id\":\"" + action + "\",\"action\":\"" + action + "\"}");
                    DevFileBridge.Request chest = awaitRequest(bridge);
                    check(action.equals(chest.action), "箱子验收仅使用固定动作");
                    bridge.complete(chest, Collections.<String, Object>singletonMap("executable", false));
                    check(awaitResponse(directory, action).get("ok").getAsBoolean(), "固定箱子动作结果匹配");
                }

                rejects(directory, bridge, "{\"id\":\"bad_action\",\"action\":\"eval\"}", "bad_action", "UNKNOWN_ACTION");
                rejects(directory, bridge, "{\"id\":\"../escape\",\"action\":\"status\"}", "../escape", "INVALID_ID");
                rejects(directory, bridge, "{\"id\":\"unknown\",\"action\":\"status\",\"shell\":\"x\"}", "unknown", "UNKNOWN_FIELD");
                rejects(directory, bridge, "{\"id\":\"duplicate\",\"id\":\"twice\",\"action\":\"status\"}", null, "INVALID_REQUEST");
                rejects(directory, bridge, "{\"id\":\"array_args\",\"action\":\"status\",\"args\":[]}", "array_args", "INVALID_REQUEST");
                rejects(directory, bridge, "{\"id\":\"deep\",\"action\":\"status\",\"args\":{\"x\":[[[[[[[[[0]]]]]]]]]}}", null, "INVALID_REQUEST");
                StringBuilder oversized = new StringBuilder("{\"id\":\"large\",\"action\":\"status\",\"args\":{\"text\":\"");
                for (int i = 0; i < 17000; i++) { oversized.append('x'); }
                oversized.append("\"}}");
                rejects(directory, bridge, oversized.toString(), null, "REQUEST_TOO_LARGE");

                send(directory, "{\"id\":\"large_result\",\"action\":\"capture_tree\"}");
                DevFileBridge.Request large = awaitRequest(bridge);
                char[] letters = new char[4 * 1024 * 1024];
                java.util.Arrays.fill(letters, 'x');
                bridge.complete(large, Collections.<String, Object>singletonMap("text", new String(letters)));
                response = awaitResponse(directory, "large_result");
                check("RESPONSE_TOO_LARGE".equals(response.getAsJsonObject("error").get("code").getAsString()),
                    "超大结果转为明确错误");
                try (Stream<Path> files = Files.list(directory)) {
                    check(!files.anyMatch(path -> path.getFileName().toString().endsWith(".tmp")), "原子响应不留残缺临时文件");
                }

                send(directory, "{\"id\":\"recover\",\"action\":\"list_groups\"}");
                DevFileBridge.Request recovered = awaitRequest(bridge);
                Map<String, Object> result = new LinkedHashMap<String, Object>();
                result.put("exact", 9007199254740993L);
                bridge.complete(recovered, result);
                response = awaitResponse(directory, "recover");
                check(response.getAsJsonObject("result").get("exact").getAsLong() == 9007199254740993L,
                    "错误后可继续，long保持精确");

                send(directory, "{\"id\":\"live_result\",\"action\":\"status\"}");
                DevFileBridge.Request live = awaitRequest(bridge);
                bridge.complete(live, Collections.<String, Object>singletonMap("live", new Object()));
                response = awaitResponse(directory, "live_result");
                check("INVALID_RESULT".equals(response.getAsJsonObject("error").get("code").getAsString()),
                    "结果拒绝未脱离游戏的对象");
            }
            Files.write(directory.resolve("processing.json"),
                "{\"id\":\"interrupted\",\"action\":\"open_world\"}".getBytes(StandardCharsets.UTF_8));
            try (DevFileBridge restarted = new DevFileBridge(directory)) {
                JsonObject response = awaitResponse(directory, "interrupted");
                check("INTERRUPTED".equals(response.getAsJsonObject("error").get("code").getAsString()),
                    "桥接重启不自动重放旧操作");
                check(restarted.poll() == null, "中断请求不再次进入客户端");
            }
            System.out.println("DevFileBridgeTest: " + passed + " checks passed");
        } finally {
            try (Stream<Path> files = Files.list(directory)) {
                for (Path path : (Iterable<Path>) files::iterator) { Files.deleteIfExists(path); }
            }
            Files.deleteIfExists(directory);
        }
    }

    private static void rejects(Path directory, DevFileBridge bridge, String json, String id, String code)
            throws Exception {
        Files.deleteIfExists(directory.resolve("response.json"));
        send(directory, json);
        JsonObject response = awaitResponse(directory, id);
        check(!response.get("ok").getAsBoolean()
                && code.equals(response.getAsJsonObject("error").get("code").getAsString()), "拒绝 " + code);
        check(bridge.poll() == null, "无效请求不进入客户端 " + code);
    }

    private static void send(Path directory, String json) throws IOException {
        Path temporary = directory.resolve("request-test.tmp");
        Files.write(temporary, json.getBytes(StandardCharsets.UTF_8));
        Files.move(temporary, directory.resolve("request.json"), StandardCopyOption.REPLACE_EXISTING);
    }

    private static DevFileBridge.Request awaitRequest(DevFileBridge bridge) throws Exception {
        long deadline = System.nanoTime() + 3000000000L;
        do {
            DevFileBridge.Request request = bridge.poll();
            if (request != null) { return request; }
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("等待请求超时");
    }

    private static JsonObject awaitResponse(Path directory, String id) throws Exception {
        long deadline = System.nanoTime() + 3000000000L;
        do {
            Path file = directory.resolve("response.json");
            if (Files.isRegularFile(file)) {
                JsonObject response = JsonParser.parseString(new String(Files.readAllBytes(file),
                    StandardCharsets.UTF_8)).getAsJsonObject();
                if (id == null || (!response.get("id").isJsonNull() && id.equals(response.get("id").getAsString()))) {
                    return response;
                }
            }
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("等待响应超时：" + id);
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
        passed++;
    }
}
