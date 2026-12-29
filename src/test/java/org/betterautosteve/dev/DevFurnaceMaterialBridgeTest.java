package org.betterautosteve.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

/** 真实文件传输只递交持久claim后的固定动作，不启动游戏。 */
public final class DevFurnaceMaterialBridgeTest {
    private static int checks;
    private DevFurnaceMaterialBridgeTest() {}
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Paths.get("build"), "furnace-transport-");
        Path instance = Files.createDirectory(root.resolve("test-instance-furnace-transport"));
        write(instance.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1");
        write(instance.resolve(".gtnhwalking-furnace-material-boundary"), "furnace-material-fixture-v1\nWalkingFurnace\nminecraft:beef=1\nminecraft:coal=1\n");
        write(instance.resolve(".gtnhwalking-furnace-tree-boundary"), "furnace-native-recipe-tree-v1\nWalkingFurnace\n");
        write(instance.resolve(".gtnhwalking-furnace-tree-attempted"), "furnace-native-recipe-tree-attempted-v1\n");
        Files.createDirectories(instance.resolve("saves/WalkingFurnace"));
        write(instance.resolve("saves/WalkingFurnace/level.dat"), "new");
        Path directory = Files.createDirectory(instance.resolve("dev-bridge"));
        try (DevFileBridge bridge = new DevFileBridge(directory)) {
            sendAction(directory, "observe-missing", "observe_furnace_material_fixture", "{}");
            check(!response(directory, "observe-missing").get("ok").getAsBoolean() && bridge.poll() == null,
                    "未取得准备许可不能观察未知炉子");
            send(directory, "args", "{\"x\":0}");
            JsonObject response = response(directory, "args");
            check(!response.get("ok").getAsBoolean() && bridge.poll() == null, "参数拒绝不递交游戏");
            check(!Files.exists(instance.resolve(".gtnhwalking-furnace-material-attempted")), "参数错误不消耗准备");
            send(directory, "first", "{}");
            DevFileBridge.Request request = null;
            long deadline = System.nanoTime() + 3000000000L;
            while (request == null && System.nanoTime() < deadline) { request = bridge.poll(); Thread.sleep(10); }
            check(request != null && "prepare_furnace_material_fixture".equals(request.action), "固定动作派发");
            check(Files.isRegularFile(instance.resolve(".gtnhwalking-furnace-material-attempted")), "派发前已落盘");
            bridge.complete(request, Collections.<String,Object>emptyMap()); response(directory, "first");
            send(directory, "again", "{}");
            response = response(directory, "again");
            check(!response.get("ok").getAsBoolean() && bridge.poll() == null, "第二次零派发");
            check("FURNACE_MATERIAL_REJECTED".equals(response.getAsJsonObject("error").get("code").getAsString()),
                    "有效请求的准备边界拒绝不能误报无效JSON");
            byte[] marker = Files.readAllBytes(instance.resolve(".gtnhwalking-furnace-material-attempted"));
            for (int index = 0; index < 2; index++) {
                String id = "observe-" + index;
                sendAction(directory, id, "observe_furnace_material_fixture", "{}");
                request = null; deadline = System.nanoTime() + 3000000000L;
                while (request == null && System.nanoTime() < deadline) { request = bridge.poll(); Thread.sleep(10); }
                check(request != null && "observe_furnace_material_fixture".equals(request.action), "只读观察可重复派发");
                bridge.complete(request, Collections.<String,Object>emptyMap()); response(directory, id);
            }
            check(java.util.Arrays.equals(marker, Files.readAllBytes(instance.resolve(".gtnhwalking-furnace-material-attempted"))),
                    "重复观察不覆盖准备尝试事实");
            sendAction(directory, "observe-args", "observe_furnace_material_fixture", "{\"x\":1}");
            check(!response(directory, "observe-args").get("ok").getAsBoolean() && bridge.poll() == null,
                    "观察拒绝外部坐标");
            Path wal = instance.resolve("saves/WalkingFurnace/data/gtnhwalking/task-runtime.json");
            Files.createDirectories(wal.getParent()); write(wal, "invalid");
            sendAction(directory, "observe-wal", "observe_furnace_material_fixture", "{}");
            check(!response(directory, "observe-wal").get("ok").getAsBoolean() && bridge.poll() == null,
                    "观察同样不进入旧任务现场");
        }
        System.out.println("DevFurnaceMaterialBridgeTest: " + checks + " checks passed");
    }
    private static void send(Path directory, String id, String arguments) throws Exception {
        sendAction(directory, id, "prepare_furnace_material_fixture", arguments);
    }
    private static void sendAction(Path directory, String id, String action, String arguments) throws Exception {
        write(directory.resolve("request.json"), "{\"id\":\"" + id + "\",\"action\":\"" + action + "\",\"args\":" + arguments + "}");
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
