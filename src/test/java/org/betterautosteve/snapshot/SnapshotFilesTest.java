package org.betterautosteve.snapshot;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

public final class SnapshotFilesTest {
    private SnapshotFilesTest() {}

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("walking-snapshot-test-");
        try {
            Map<String, Object> snapshot = example();
            Path first = SnapshotFiles.write(directory, snapshot, 4096);
            Path second = SnapshotFiles.write(directory, snapshot, 4096);
            check(!first.equals(second), "重复导出不得覆盖上一份快照");
            String content = new String(Files.readAllBytes(first), StandardCharsets.UTF_8);
            JsonObject decoded = JsonParser.parseString(content).getAsJsonObject();
            check(decoded.get("quantity").getAsLong() == 9007199254740993L, "long 数量必须精确保留");
            check("空流体单元".equals(decoded.get("label").getAsString()), "中文使用 UTF-8 保存");
            check(!decoded.get("executable").getAsBoolean(), "诊断快照不能标记可执行");
            long countBefore = count(directory);
            try {
                SnapshotFiles.write(directory, snapshot, 16);
                throw new AssertionError("超出字节预算必须失败");
            } catch (IOException expected) {
                check(count(directory) == countBefore, "失败不能留下残缺快照或临时文件");
            }
            snapshot.put("executable", true);
            rejects(directory, snapshot, "不能保存伪装为可执行计划的诊断快照");
            snapshot.put("executable", false);
            snapshot.put("liveObject", new Object());
            rejects(directory, snapshot, "后台序列化必须拒绝游戏对象");
            snapshot.remove("liveObject");
            snapshot.put("cycle", snapshot);
            rejects(directory, snapshot, "循环引用必须被拒绝");
            System.out.println("SnapshotFilesTest: 8 checks passed");
        } finally {
            try (Stream<Path> files = Files.list(directory)) {
                for (Path file : (Iterable<Path>) files::iterator) { Files.delete(file); }
            }
            Files.delete(directory);
        }
    }

    private static Map<String, Object> example() {
        Map<String, Object> value = new LinkedHashMap<String, Object>();
        value.put("executable", false);
        value.put("label", "空流体单元");
        value.put("quantity", 9007199254740993L);
        return value;
    }

    private static void rejects(Path directory, Map<String, Object> value, String reason) throws IOException {
        long before = count(directory);
        try {
            SnapshotFiles.write(directory, value, 4096);
            throw new AssertionError(reason);
        } catch (IllegalArgumentException expected) {
            check(count(directory) == before, "拒绝的数据不能产生文件");
        }
    }

    private static long count(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) { return files.count(); }
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }
}
