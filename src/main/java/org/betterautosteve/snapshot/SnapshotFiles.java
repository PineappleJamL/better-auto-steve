package org.betterautosteve.snapshot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonIOException;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 只接受已脱离游戏对象的诊断数据，文件写入可放到后台执行。 */
public final class SnapshotFiles {
    public static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private SnapshotFiles() {}

    public static Path write(Path directory, Map<String, Object> snapshot, int byteLimit) throws IOException {
        if (byteLimit <= 0 || !Boolean.FALSE.equals(snapshot.get("executable"))) {
            throw new IllegalArgumentException("只允许保存明确标为不可执行的诊断快照");
        }
        Set<Object> parents = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        validate(snapshot, parents, 0, new int[1]);
        Files.createDirectories(directory);
        Path destination = directory.resolve("tree-" + UUID.randomUUID().toString() + ".json");
        Path temporary = Files.createTempFile(directory, ".tree-", ".tmp");
        try {
            try (Writer writer = new OutputStreamWriter(
                    new LimitedOutputStream(Files.newOutputStream(temporary), byteLimit), StandardCharsets.UTF_8)) {
                JSON.toJson(snapshot, writer);
            } catch (JsonIOException error) {
                throw new IOException("诊断快照写入失败或超过大小限制", error);
            }
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, destination);
            }
            return destination;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void validate(Object value, Set<Object> parents, int depth, int[] count) {
        if (depth > 48 || ++count[0] > 200000) {
            throw new IllegalArgumentException("快照结构超过深度或数据项限制");
        }
        if (value == null || value instanceof Boolean || value instanceof Byte || value instanceof Short
                || value instanceof Integer || value instanceof Long) { return; }
        if (value instanceof String) {
            if (((String) value).length() > 65536) { throw new IllegalArgumentException("快照字符串过长"); }
            return;
        }
        if (value instanceof Float || value instanceof Double) {
            double number = ((Number) value).doubleValue();
            if (Double.isInfinite(number) || Double.isNaN(number)) {
                throw new IllegalArgumentException("快照包含非有限数值");
            }
            return;
        }
        if (!(value instanceof Map<?, ?>) && !(value instanceof List<?>)) {
            throw new IllegalArgumentException("快照包含未脱离游戏的对象：" + value.getClass().getName());
        }
        if (!parents.add(value)) { throw new IllegalArgumentException("快照包含循环引用"); }
        if (value instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!(entry.getKey() instanceof String)) { throw new IllegalArgumentException("快照字段名必须是字符串"); }
                validate(entry.getKey(), parents, depth + 1, count);
                validate(entry.getValue(), parents, depth + 1, count);
            }
        } else {
            for (Object item : (List<?>) value) { validate(item, parents, depth + 1, count); }
        }
        parents.remove(value);
    }

    private static final class LimitedOutputStream extends FilterOutputStream {
        private final long limit;
        private long written;

        LimitedOutputStream(OutputStream output, long limit) { super(output); this.limit = limit; }

        @Override
        public void write(int value) throws IOException {
            requireSpace(1);
            out.write(value);
            written++;
        }

        @Override
        public void write(byte[] value, int offset, int length) throws IOException {
            requireSpace(length);
            out.write(value, offset, length);
            written += length;
        }

        private void requireSpace(int length) throws IOException {
            if (written + length > limit) { throw new IOException("诊断快照超过 " + limit + " 字节限制"); }
        }
    }
}
