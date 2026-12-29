package org.betterautosteve.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

/** 新树保存的文件边界与只读预览分开，不接触游戏。 */
public final class DevFurnaceRecipeBridgeTest {
    private static int checks;
    private DevFurnaceRecipeBridgeTest() {}
    public static void main(String[] args) throws Exception {
        Path instance = Files.createTempDirectory(Paths.get("build"), "test-instance-furnace-tree-bridge-");
        write(instance.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1");
        write(instance.resolve(".gtnhwalking-furnace-tree-boundary"), "furnace-native-recipe-tree-v1\nWalkingFurnace\n");
        Files.createDirectories(instance.resolve("saves/WalkingFurnace"));
        write(instance.resolve("saves/WalkingFurnace/level.dat"), "new");
        Path directory = Files.createDirectory(instance.resolve("dev-bridge"));
        Path attempt = instance.resolve(".gtnhwalking-furnace-tree-attempted");
        try (DevFileBridge bridge = new DevFileBridge(directory)) {
            send(directory, "preview", "preview_furnace_plan", "{}");
            DevFileBridge.Request preview = request(bridge);
            check("preview_furnace_plan".equals(preview.action), "只读预览固定派发");
            check(!Files.exists(attempt), "预览不取得保存树许可");
            bridge.complete(preview, Collections.<String, Object>singletonMap("executable", false));
            check(!response(directory, "preview").getAsJsonObject("result").get("executable").getAsBoolean(), "预览仍不可执行");
            send(directory, "preview-args", "preview_furnace_plan", "{\"recipe\":\"custom\"}");
            check(!response(directory, "preview-args").get("ok").getAsBoolean() && bridge.poll() == null,
                    "只读预览同样拒绝外部路线参数");
            send(directory, "save-args", "save_furnace_recipe_tree", "{\"x\":0}");
            check(!response(directory, "save-args").get("ok").getAsBoolean() && bridge.poll() == null, "保存不接受坐标或路线参数");
            check(!Files.exists(attempt), "错误参数不消费保存许可");
            send(directory, "save", "save_furnace_recipe_tree", "{}");
            DevFileBridge.Request save = request(bridge);
            check("save_furnace_recipe_tree".equals(save.action) && Files.isRegularFile(attempt), "持久claim先于游戏派发");
            byte[] marker = Files.readAllBytes(attempt);
            bridge.fail(save, "TEST_REJECTED", "原生失败也不能重发"); response(directory, "save");
            send(directory, "again", "save_furnace_recipe_tree", "{}");
            JsonObject again = response(directory, "again");
            check(!again.get("ok").getAsBoolean() && bridge.poll() == null, "失败后不重新派发");
            check("FURNACE_TREE_REJECTED".equals(again.getAsJsonObject("error").get("code").getAsString()), "持久边界拒绝有明确错误");
            check(java.util.Arrays.equals(marker, Files.readAllBytes(attempt)), "拒绝不覆盖尝试事实");
            send(directory, "old", "save_current_recipe_tree", "{}");
            check(!response(directory, "old").get("ok").getAsBoolean() && bridge.poll() == null, "旧工作台保存边界不被扩展");
        }
        System.out.println("DevFurnaceRecipeBridgeTest: " + checks + " checks passed");
    }
    private static DevFileBridge.Request request(DevFileBridge bridge) throws Exception {
        long end = System.nanoTime() + 3000000000L;
        while (System.nanoTime() < end) {
            DevFileBridge.Request request = bridge.poll(); if (request != null) { return request; } Thread.sleep(10);
        }
        throw new AssertionError("固定熔炼动作没有派发");
    }
    private static void send(Path directory, String id, String action, String args) throws Exception {
        write(directory.resolve("request.json"), "{\"id\":\"" + id + "\",\"action\":\"" + action + "\",\"args\":" + args + "}");
    }
    private static JsonObject response(Path directory, String id) throws Exception {
        long end = System.nanoTime() + 3000000000L;
        while (System.nanoTime() < end) {
            Path file = directory.resolve("response.json");
            if (Files.isRegularFile(file)) {
                JsonObject value = JsonParser.parseString(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)).getAsJsonObject();
                if (id.equals(value.get("id").getAsString())) { return value; }
            }
            Thread.sleep(10);
        }
        throw new AssertionError("固定熔炼动作没有响应：" + id);
    }
    private static void write(Path path, String text) throws Exception { Files.write(path, text.getBytes(StandardCharsets.UTF_8)); }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
}
