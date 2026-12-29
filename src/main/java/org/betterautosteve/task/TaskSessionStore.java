package org.betterautosteve.task;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.FilterOutputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 有界纯数据存档；调用方负责在真实动作前等待 pending 写入成功。 */
public final class TaskSessionStore {
    public static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_TEXT_CHARS = 1049606;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_VALUES = 200000;
    private TaskSessionStore() {}

    interface Validator { void validate(Map<String, Object> data); }
    private static final Validator SESSION = new Validator() {
        @Override public void validate(Map<String, Object> data) {
            Object world = data.get("worldKey");
            if (!(world instanceof String)) { throw new IllegalArgumentException("任务存档缺少世界身份"); }
            TaskSession.restore(data, (String) world);
        }
    };

    public static void write(Path destination, Map<String, Object> checkpoint) throws IOException {
        write(destination, checkpoint, MAX_BYTES);
    }

    static void write(Path destination, Map<String, Object> checkpoint, int byteLimit) throws IOException {
        writeValidated(destination, checkpoint, byteLimit, SESSION);
    }

    static void writeValidated(Path destination, Map<String, Object> checkpoint, int byteLimit, Validator validator) throws IOException {
        if (byteLimit < 1 || byteLimit > MAX_BYTES || checkpoint == null) { throw new IllegalArgumentException("存档写入边界无效"); }
        Path target = destination.toAbsolutePath();
        Path parent = target.getParent();
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".task-", ".tmp");
        try {
            try (JsonWriter writer = new JsonWriter(new OutputStreamWriter(
                    new LimitedOutputStream(Files.newOutputStream(temporary), byteLimit), StandardCharsets.UTF_8.newEncoder()
                            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)))) {
                Set<Object> parents = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
                writeValue(writer, checkpoint, 0, new int[1], parents);
            }
            // 复读临时文件进行完整语义验证，禁止发布仅结构有效但不可恢复的检查点。
            readValidated(temporary, validator);
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) { channel.force(true); }
            // Windows 文件扫描器可能短暂占用目标文件。只重试原子替换，不降级为非原子覆盖。
            moveAtomicallyWithRetry(temporary, target);
        } finally { Files.deleteIfExists(temporary); }
    }

    /** 仅用于后台已核验的同目录临时文件，短暂占用时仍只尝试原子替换。 */
    public static void moveAtomicallyWithRetry(Path temporary, Path target) throws IOException {
        long delayMillis = 5L;
        for (int attempt = 0; ; attempt++) {
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (java.nio.file.AccessDeniedException denied) {
                if (attempt >= 5) { throw denied; }
                try { Thread.sleep(delayMillis); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    IOException failure = new IOException("等待任务存档原子替换时被中断", interrupted);
                    failure.addSuppressed(denied);
                    throw failure;
                }
                delayMillis *= 2L;
            }
        }
    }

    public static Map<String, Object> read(Path source) throws IOException {
        return readValidated(source, SESSION);
    }

    static Map<String, Object> readValidated(Path source, Validator validator) throws IOException {
        return parseValidated(readBytes(source),value->{validator.validate(value);return value;});
    }

    static byte[] readBytes(Path source) throws IOException {
        if (Files.size(source) > MAX_BYTES) { throw new IOException("任务存档超过大小限制"); }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = Files.newInputStream(source)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (bytes.size() + count > MAX_BYTES) { throw new IOException("任务存档读取时超过大小限制"); }
                bytes.write(buffer, 0, count);
            }
        }
        return bytes.toByteArray();
    }

    static <T> T parseValidated(byte[] bytes,java.util.function.Function<Map<String,Object>,T> verify)throws IOException {
        String json = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.setLenient(false);
            Object value = readValue(reader, 0, new int[1]);
            if (reader.peek() != JsonToken.END_DOCUMENT || !(value instanceof Map<?, ?>)) { throw new IOException("任务存档根结构无效"); }
            return verify.apply(object(value));
        } catch (IllegalArgumentException | IllegalStateException error) {
            throw new IOException("任务存档损坏或不符合执行契约", error);
        }
    }

    private static Object readValue(JsonReader reader, int depth, int[] count) throws IOException {
        budget(depth, count);
        JsonToken token = reader.peek();
        switch (token) {
            case BEGIN_OBJECT:
                reader.beginObject(); Map<String, Object> map = new LinkedHashMap<String, Object>();
                while (reader.hasNext()) {
                    String key = reader.nextName(); text(key); budget(depth + 1, count);
                    if (map.containsKey(key)) { throw new IOException("任务存档包含重复字段"); }
                    map.put(key, readValue(reader, depth + 1, count));
                }
                reader.endObject(); return Collections.unmodifiableMap(map);
            case BEGIN_ARRAY:
                reader.beginArray(); List<Object> list = new ArrayList<Object>();
                while (reader.hasNext()) { list.add(readValue(reader, depth + 1, count)); }
                reader.endArray(); return Collections.unmodifiableList(list);
            case STRING:
                String string = reader.nextString(); text(string); return string;
            case NUMBER:
                String number = reader.nextString();
                if (number.length() > 20 || !number.matches("-?(0|[1-9][0-9]*)")) { throw new IOException("任务存档必须使用精确整数"); }
                return Long.valueOf(number);
            case BOOLEAN: return reader.nextBoolean();
            case NULL: reader.nextNull(); return null;
            default: throw new IOException("任务存档JSON结构无效");
        }
    }

    private static void writeValue(JsonWriter writer, Object value, int depth, int[] count, Set<Object> parents) throws IOException {
        budget(depth, count);
        if (value == null) { writer.nullValue(); return; }
        if (value instanceof String) { text((String) value); writer.value((String) value); return; }
        if (value instanceof Boolean) { writer.value((Boolean) value); return; }
        if (value instanceof Long || value instanceof Integer) { writer.value(((Number) value).longValue()); return; }
        if (!(value instanceof Map<?, ?>) && !(value instanceof List<?>)) { throw new IllegalArgumentException("存档仅允许脱离游戏的纯数据"); }
        if (!parents.add(value)) { throw new IllegalArgumentException("存档包含循环结构"); }
        if (value instanceof Map<?, ?>) {
            writer.beginObject();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!(entry.getKey() instanceof String)) { throw new IllegalArgumentException("存档字段名无效"); }
                String key = (String) entry.getKey(); text(key); budget(depth + 1, count); writer.name(key);
                writeValue(writer, entry.getValue(), depth + 1, count, parents);
            }
            writer.endObject();
        } else {
            writer.beginArray();
            for (Object item : (List<?>) value) { writeValue(writer, item, depth + 1, count, parents); }
            writer.endArray();
        }
        parents.remove(value);
    }

    private static void budget(int depth, int[] count) throws IOException {
        if (depth > MAX_DEPTH || ++count[0] > MAX_VALUES) { throw new IOException("任务存档结构超过预算"); }
    }
    private static void text(String value) throws IOException {
        if (value.length() > MAX_TEXT_CHARS) { throw new IOException("任务存档文本超限"); }
        // JSON转义可以绕过UTF8解码检查；读写两端都拒绝未配对代理，避免读入后无法再保存。
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (++index >= value.length() || !Character.isLowSurrogate(value.charAt(index))) {
                    throw new IOException("任务存档包含未配对Unicode代理");
                }
            } else if (Character.isLowSurrogate(current)) { throw new IOException("任务存档包含未配对Unicode代理"); }
        }
    }
    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Object value) { return (Map<String, Object>) value; }

    private static final class LimitedOutputStream extends FilterOutputStream {
        private final int limit;
        private int written;
        LimitedOutputStream(OutputStream output, int limit) { super(output); this.limit = limit; }
        @Override public void write(int value) throws IOException {
            requireSpace(1); out.write(value); written++;
        }
        @Override public void write(byte[] value, int offset, int length) throws IOException {
            requireSpace(length); out.write(value, offset, length); written += length;
        }
        private void requireSpace(int length) throws IOException {
            if (length > limit - written) { throw new IOException("任务存档超过字节限制"); }
        }
    }
}
