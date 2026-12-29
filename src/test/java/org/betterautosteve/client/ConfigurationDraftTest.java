package org.betterautosteve.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public final class ConfigurationDraftTest {
    private static int checks;
    private static final String PLAYER = "00000000-0000-4000-8000-000000000001";
    private ConfigurationDraftTest() {}
    public static void main(String[] args) throws Exception {
        ConfigurationDraft empty = ConfigurationDraft.empty("世界😀", "episode-a", PLAYER, -1);
        check(empty.markers.isEmpty(), "新草稿为空");
        check(ConfigurationDraft.TITLE.contains("库存未扫描"), "标题不能冒称已扫描");
        ConfigurationDraft.Marker first = marker(1, ConfigurationDraft.Role.SOURCE, -1);
        ConfigurationDraft one = empty.mark(first);
        check(empty.markers.isEmpty() && one.markers.size() == 1, "编辑不能修改原草稿");
        ConfigurationDraft replaced = one.mark(marker(1, ConfigurationDraft.Role.DEPOSIT, 511));
        check(replaced.markers.size() == 1 && replaced.markers.get(0).role == ConfigurationDraft.Role.DEPOSIT,
                "同坐标更新而不产生第二份物理位置");
        check(replaced.markers.get(0).stepNodeId == 511 && one.markers.get(0).stepNodeId == -1, "未绑定与真实节点分开");
        check(replaced.remove(1, 4, -2).markers.isEmpty(), "可删除位置");
        check(replaced.remove(9, 4, -2).markers.size() == 1, "不存在位置删除不误删");
        check(replaced.clear().markers.isEmpty() && replaced.markers.size() == 1, "清空不改原草稿");
        rejects(() -> one.markers.clear(), "公开集合不可变");
        List<ConfigurationDraft.Marker> original = new ArrayList<ConfigurationDraft.Marker>(); original.add(first);
        ConfigurationDraft copied = new ConfigurationDraft("w", "e", PLAYER, -1, original); original.clear();
        check(copied.markers.size() == 1, "构造冻结列表");
        rejects(() -> new ConfigurationDraft("w", "e", PLAYER, -1, Arrays.asList(first, first)), "重复坐标反序列化拒绝");
        rejects(() -> one.mark(new ConfigurationDraft.Marker(ConfigurationDraft.Role.INPUT, 0, 0, 1, 4, -2, 0)), "不能跨维度");
        ConfigurationDraft full = empty;
        for (int i = 0; i < 32; i++) { full = full.mark(marker(i, ConfigurationDraft.Role.INPUT, 0)); }
        final ConfigurationDraft bounded = full;
        check(bounded.mark(marker(1, ConfigurationDraft.Role.OUTPUT, 0)).markers.size() == 32, "满额仍可修改旧标记");
        rejects(() -> bounded.mark(marker(32, ConfigurationDraft.Role.INPUT, 0)), "第33唯一位置拒绝");
        rejects(() -> marker(0, ConfigurationDraft.Role.INPUT, -2), "节点不能小于未绑定值");
        rejects(() -> marker(0, ConfigurationDraft.Role.INPUT, 512), "节点不能越界");
        rejects(() -> marker(0, null, -1), "角色必填");
        rejects(() -> new ConfigurationDraft.Marker(ConfigurationDraft.Role.SOURCE, -1, -1, 0, 0, 0, 6), "命中面越界拒绝");
        rejects(() -> new ConfigurationDraft.Marker(ConfigurationDraft.Role.SOURCE, -1, -1, 0, 0, 0, -2), "命中面负越界拒绝");
        rejects(() -> ConfigurationDraft.empty("", "e", PLAYER, 0), "世界键不能为空");
        rejects(() -> ConfigurationDraft.empty("w", "", PLAYER, 0), "代次不能为空");
        rejects(() -> ConfigurationDraft.empty("w", "e", "bad", 0), "玩家必须规范UUID");
        rejects(() -> ConfigurationDraft.empty("w\ud800", "e", PLAYER, 0), "拒绝损坏Unicode");
        char[] oversized = new char[1025]; Arrays.fill(oversized, 'a');
        rejects(() -> ConfigurationDraft.empty(new String(oversized), "e", PLAYER, 0), "文本长度有界");

        Map<String, Object> data = one.toData();
        check(Boolean.FALSE.equals(data.get("executable")), "草稿明确不可执行");
        ConfigurationDraft decoded = ConfigurationDraft.fromData(data);
        check(decoded.worldKey.equals("世界😀") && decoded.episode.equals("episode-a") && decoded.playerUuid.equals(PLAYER), "身份中文补充字符保留");
        check(decoded.markers.get(0).x == 1 && decoded.markers.get(0).side == 2 && decoded.dimension == -1, "坐标面向保留");
        check(!data.containsKey("inventory") && !data.containsKey("bindings") && !data.containsKey("slots"), "位置数据不授槽位库存权限");
        rejects(() -> data.put("injected", true), "序列化对象不可变");
        Map<String, Object> mutated = mutable(data); mutated.put("schema", 1.0);
        rejects(() -> ConfigurationDraft.fromData(mutated), "schema拒绝浮点截断");
        mutated.put("schema", 2);
        rejects(() -> ConfigurationDraft.fromData(mutated), "未知schema拒绝");
        Map<String, Object> unknown = mutable(data); unknown.put("slots", Arrays.asList(0));
        rejects(() -> ConfigurationDraft.fromData(unknown), "未知字段拒绝");
        Map<String, Object> missing = mutable(data); missing.remove("episode");
        rejects(() -> ConfigurationDraft.fromData(missing), "缺字段拒绝");
        Map<String, Object> executable = mutable(data); executable.put("executable", true);
        rejects(() -> ConfigurationDraft.fromData(executable), "可执行伪装拒绝");
        Map<String, Object> badMarker = mutable(first.toData()); badMarker.put("x", 1.5);
        rejects(() -> ConfigurationDraft.Marker.fromData(badMarker), "坐标浮点拒绝");
        badMarker.put("x", Long.MAX_VALUE);
        rejects(() -> ConfigurationDraft.Marker.fromData(badMarker), "坐标long溢出拒绝");
        Map<String, Object> badRole = mutable(first.toData()); badRole.put("role", "BACKPACK");
        rejects(() -> ConfigurationDraft.Marker.fromData(badRole), "不接受槽位角色BACKPACK");

        Path directory = Files.createTempDirectory(java.nio.file.Paths.get("build"),"walking-config-draft-");
        try {
            Path a = ConfigurationDraft.write(directory, one), b = ConfigurationDraft.write(directory, replaced);
            check(!a.equals(b), "保存新文件不覆盖旧草稿");
            check(a.getFileName().toString().matches("configuration-[0-9a-f-]{36}\\.json"), "文件名只用UUID");
            check(a.getParent().equals(directory.toRealPath()), "保存必须留可信目录");
            String content = new String(Files.readAllBytes(a), StandardCharsets.UTF_8);
            JsonObject json = JsonParser.parseString(content).getAsJsonObject();
            check("世界😀".equals(json.get("worldKey").getAsString()), "UTF8保存中文与补充字符");
            check(!json.get("executable").getAsBoolean(), "磁盘仍不可执行");
            check(json.getAsJsonArray("markers").get(0).getAsJsonObject().get("stepNodeId").getAsInt() == -1, "未绑定标志不丢失");
            check(content.equals(new String(Files.readAllBytes(a), StandardCharsets.UTF_8)), "后续保存不改旧文件");
            try (Stream<Path> files = Files.list(directory)) { check(files.count() == 2, "无残留临时文件"); }
            boolean failed = false;
            try { ConfigurationDraft.write(directory.resolve("missing"), one); } catch (IOException expected) { failed = true; }
            check(failed && !Files.exists(directory.resolve("missing")), "不猜测或创建不可信保存目录");
        } finally {
            try (Stream<Path> files = Files.list(directory)) { for (Path file : (Iterable<Path>) files::iterator) { Files.delete(file); } }
            Files.delete(directory);
        }
        System.out.println("ConfigurationDraftTest: " + checks + " checks passed");
    }
    private static ConfigurationDraft.Marker marker(int x, ConfigurationDraft.Role role, int step) {
        return new ConfigurationDraft.Marker(role, step, -1, x, 4, -2, 2);
    }
    private static Map<String, Object> mutable(Map<String, Object> data) { return new LinkedHashMap<String, Object>(data); }
    private static void check(boolean condition, String message) { checks++; if (!condition) { throw new AssertionError(message); } }
    private static void rejects(Runnable action, String message) {
        boolean rejected = false;
        try { action.run(); } catch (IllegalArgumentException | UnsupportedOperationException expected) { rejected = true; }
        check(rejected, message);
    }
}
