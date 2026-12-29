package org.betterautosteve.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

/** 真实文件传输只递交持久claim后的固定动作，不启动游戏。 */
public final class DevSerialWorkbenchBridgeTest {
    private static int checks;
    private DevSerialWorkbenchBridgeTest() {}
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Paths.get("build"), "serial-transport-");
        Path instance = Files.createDirectory(root.resolve("test-instance-transport"));
        write(instance.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1");
        write(instance.resolve(".gtnhwalking-serial-workbench-boundary"), "serial-controller-workbench-fixture-v1\nWalkingWorkbench\n17\n");
        Files.createDirectories(instance.resolve("saves/WalkingWorkbench"));
        write(instance.resolve("saves/WalkingWorkbench/level.dat"), "new");
        Path directory = Files.createDirectory(instance.resolve("dev-bridge"));
        try (DevFileBridge bridge = new DevFileBridge(directory)) {
            send(directory, "args", "{\"x\":0}");
            JsonObject response = response(directory, "args");
            check(!response.get("ok").getAsBoolean() && bridge.poll() == null, "参数拒绝不递交游戏");
            check(!Files.exists(instance.resolve(".gtnhwalking-serial-workbench-attempted")), "参数错误不消耗准备");
            send(directory, "first", "{}");
            DevFileBridge.Request request = null;
            long deadline = System.nanoTime() + 3000000000L;
            while (request == null && System.nanoTime() < deadline) { request = bridge.poll(); Thread.sleep(10); }
            check(request != null && "prepare_serial_workbench_fixture".equals(request.action), "固定动作派发");
            check(Files.isRegularFile(instance.resolve(".gtnhwalking-serial-workbench-attempted")), "派发前已落盘");
            bridge.complete(request, Collections.<String,Object>emptyMap()); response(directory, "first");
            send(directory, "again", "{}");
            response = response(directory, "again");
            check(!response.get("ok").getAsBoolean() && bridge.poll() == null, "第二次零派发");
            check("SERIAL_FIXTURE_REJECTED".equals(response.getAsJsonObject("error").get("code").getAsString()),
                    "有效请求的准备边界拒绝不能误报无效JSON");
            write(directory.resolve("request.json"), "{\"id\":\"native-missing\",\"action\":\"save_current_recipe_tree\",\"args\":{}}");
            response = response(directory, "native-missing");
            check("NATIVE_TREE_REJECTED".equals(response.getAsJsonObject("error").get("code").getAsString()) && bridge.poll() == null,
                    "原生选树须有独立明确边界，不能借材料许可");
            write(instance.resolve(".gtnhwalking-native-tree-boundary"), "native-recipe-tree-selection-v1\nWalkingWorkbench\n");
            write(directory.resolve("request.json"), "{\"id\":\"native-args\",\"action\":\"save_current_recipe_tree\",\"args\":{\"group\":1}}");
            response = response(directory, "native-args");
            check(!response.get("ok").getAsBoolean() && bridge.poll() == null, "原生选树不接受外部配方或组参数");
            write(directory.resolve("request.json"), "{\"id\":\"native-valid\",\"action\":\"save_current_recipe_tree\",\"args\":{}}");
            request = null; deadline = System.nanoTime() + 3000000000L;
            while (request == null && System.nanoTime() < deadline) { request = bridge.poll(); Thread.sleep(10); }
            check(request != null && "save_current_recipe_tree".equals(request.action), "明确边界只递交固定无参原生动作");
            bridge.complete(request, Collections.<String,Object>emptyMap()); response(directory, "native-valid");
        }
        System.out.println("DevSerialWorkbenchBridgeTest: " + checks + " checks passed");
    }
    private static void send(Path directory, String id, String arguments) throws Exception {
        write(directory.resolve("request.json"), "{\"id\":\"" + id + "\",\"action\":\"prepare_serial_workbench_fixture\",\"args\":" + arguments + "}");
    }
    private static JsonObject response(Path directory, String id) throws Exception {
        long deadline = System.nanoTime() + 3000000000L;
        while (System.nanoTime() < deadline) {
            Path path = directory.resolve("response.json");
            if (Files.isRegularFile(path)) {
                JsonObject result = JsonParser.parseString(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).getAsJsonObject();
                if (id.equals(result.get("id").getAsString())) { return result; }
            }
            Thread.sleep(10);
        }
        throw new AssertionError("文件桥未返回结果：" + id);
    }
    private static void write(Path path, String text) throws Exception { Files.write(path, text.getBytes(StandardCharsets.UTF_8)); }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
}
