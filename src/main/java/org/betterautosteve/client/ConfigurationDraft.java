package org.betterautosteve.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 仅保存未知库存的位置标记，不含物理槽位、适配器或任何执行授权。 */
public final class ConfigurationDraft {
    public static final int MAX_MARKERS = 32;
    public static final String TITLE = "站点位置标记（库存未扫描）";
    private static final int MAX_TEXT = 1024;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public enum Role { UNASSIGNED, SOURCE, DEPOSIT, INPUT, OUTPUT, RETURN, WORKBENCH }
    public final String worldKey;
    public final String episode;
    public final String playerUuid;
    public final int dimension;
    public final List<Marker> markers;

    public static final class Marker {
        public final Role role;
        /** -1表示尚未绑定冻结配方；不能据此建立TaskConfiguration绑定。 */
        public final int stepNodeId;
        public final int dimension;
        public final int x, y, z, side;
        public Marker(Role role, int stepNodeId, int dimension, int x, int y, int z, int side) {
            if (role == null || stepNodeId < -1 || stepNodeId > 511 || side < -1 || side > 5) {
                throw new IllegalArgumentException("位置角色、节点或命中面无效");
            }
            this.role = role; this.stepNodeId = stepNodeId; this.dimension = dimension;
            this.x = x; this.y = y; this.z = z; this.side = side;
        }
        private boolean samePosition(Marker other) {
            return dimension == other.dimension && x == other.x && y == other.y && z == other.z;
        }
        public Map<String, Object> toData() {
            return data("role", role.name(), "stepNodeId", stepNodeId, "dimension", dimension,
                    "x", x, "y", y, "z", z, "side", side);
        }
        public static Marker fromData(Map<String, Object> value) {
            fields(value, "role", "stepNodeId", "dimension", "x", "y", "z", "side");
            Role role;
            try { role = Role.valueOf(string(value, "role")); }
            catch (IllegalArgumentException error) { throw new IllegalArgumentException("未知位置角色", error); }
            return new Marker(role, integer(value, "stepNodeId"), integer(value, "dimension"),
                    integer(value, "x"), integer(value, "y"), integer(value, "z"), integer(value, "side"));
        }
    }

    public ConfigurationDraft(String worldKey, String episode, String playerUuid, int dimension, List<Marker> markers) {
        text(worldKey); text(episode); text(playerUuid);
        try {
            if (!UUID.fromString(playerUuid).toString().equals(playerUuid)) { throw new IllegalArgumentException("非规范玩家UUID"); }
        } catch (IllegalArgumentException error) { throw new IllegalArgumentException("玩家UUID无效", error); }
        if (markers == null || markers.size() > MAX_MARKERS) { throw new IllegalArgumentException("位置标记数量无效"); }
        List<Marker> copy = new ArrayList<Marker>();
        for (Marker marker : markers) {
            if (marker == null || marker.dimension != dimension) { throw new IllegalArgumentException("位置不属于草稿维度"); }
            for (Marker previous : copy) {
                if (previous.samePosition(marker)) { throw new IllegalArgumentException("重复物理位置"); }
            }
            copy.add(marker);
        }
        this.worldKey = worldKey; this.episode = episode; this.playerUuid = playerUuid; this.dimension = dimension;
        this.markers = Collections.unmodifiableList(copy);
    }
    public static ConfigurationDraft empty(String worldKey, String episode, String playerUuid, int dimension) {
        return new ConfigurationDraft(worldKey, episode, playerUuid, dimension, Collections.<Marker>emptyList());
    }
    public ConfigurationDraft mark(Marker marker) {
        if (marker == null || marker.dimension != dimension) { throw new IllegalArgumentException("位置不属于草稿维度"); }
        List<Marker> changed = new ArrayList<Marker>(markers);
        for (int i = 0; i < changed.size(); i++) {
            if (changed.get(i).samePosition(marker)) { changed.set(i, marker); return copy(changed); }
        }
        if (changed.size() == MAX_MARKERS) { throw new IllegalArgumentException("最多保留32个位置标记"); }
        changed.add(marker); return copy(changed);
    }
    public ConfigurationDraft remove(int x, int y, int z) {
        List<Marker> changed = new ArrayList<Marker>();
        for (Marker marker : markers) { if (marker.x != x || marker.y != y || marker.z != z) { changed.add(marker); } }
        return copy(changed);
    }
    public ConfigurationDraft clear() { return copy(Collections.<Marker>emptyList()); }
    private ConfigurationDraft copy(List<Marker> changed) { return new ConfigurationDraft(worldKey, episode, playerUuid, dimension, changed); }
    public Map<String, Object> toData() {
        List<Object> positions = new ArrayList<Object>();
        for (Marker marker : markers) { positions.add(marker.toData()); }
        return data("schema", 1, "executable", false, "worldKey", worldKey, "episode", episode,
                "playerUuid", playerUuid, "dimension", dimension, "markers", Collections.unmodifiableList(positions));
    }
    public static ConfigurationDraft fromData(Map<String, Object> value) {
        fields(value, "schema", "executable", "worldKey", "episode", "playerUuid", "dimension", "markers");
        if (integer(value, "schema") != 1 || !Boolean.FALSE.equals(value.get("executable"))) {
            throw new IllegalArgumentException("只接受schema1不可执行位置草稿");
        }
        Object raw = value.get("markers");
        if (!(raw instanceof List<?>) || ((List<?>)raw).size() > MAX_MARKERS) { throw new IllegalArgumentException("位置列表无效"); }
        List<Marker> markers = new ArrayList<Marker>();
        for (Object marker : (List<?>)raw) { markers.add(Marker.fromData(map(marker))); }
        return new ConfigurationDraft(string(value, "worldKey"), string(value, "episode"), string(value, "playerUuid"),
                integer(value, "dimension"), markers);
    }

    /** 调用方提供可信既有目录；只发布完整的新UUID文件，绝不改写运行任务或旧草稿。 */
    public static Path write(Path directory, ConfigurationDraft draft) throws IOException {
        if (directory == null || draft == null) { throw new IllegalArgumentException("缺少可信目录或草稿"); }
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("草稿目录不存在或不是普通目录"); }
        Path parent = directory.toRealPath();
        byte[] encoded = JSON.toJson(draft.toData()).getBytes(StandardCharsets.UTF_8);
        // 固定32项和有界身份文本已限制结构；字节预算再次限制磁盘输出。
        if (encoded.length > 64 * 1024) { throw new IOException("位置草稿超过字节预算"); }
        Path temporary = Files.createTempFile(parent, ".configuration-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(encoded);
                while (buffer.hasRemaining()) { channel.write(buffer); }
                channel.force(true);
            }
            Path destination = parent.resolve("configuration-" + UUID.randomUUID().toString() + ".json");
            // ATOMIC_MOVE规范允许替换已有目标；同目录硬链接仅新建名称，目标存在即失败。
            // 不支持硬链接的文件系统安全失败，不降级为公开半写文件。
            try { Files.createLink(destination, temporary); }
            catch (UnsupportedOperationException error) { throw new IOException("文件系统不支持原子发布新草稿", error); }
            return destination;
        } finally { Files.deleteIfExists(temporary); }
    }

    private static Map<String, Object> data(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) { result.put((String)pairs[i], pairs[i + 1]); }
        return Collections.unmodifiableMap(result);
    }
    private static void fields(Map<String, Object> value, String... fields) {
        Set<String> names = new HashSet<String>(Arrays.asList(fields));
        if (value == null || value.size() != fields.length || !value.keySet().equals(names)) {
            throw new IllegalArgumentException("草稿字段缺失或未知");
        }
    }
    private static Map<String, Object> map(Object value) {
        if (!(value instanceof Map<?, ?>)) { throw new IllegalArgumentException("草稿位置必须为对象"); }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>)value).entrySet()) {
            if (!(entry.getKey() instanceof String)) { throw new IllegalArgumentException("字段必须是字符串"); }
            result.put((String)entry.getKey(), entry.getValue());
        }
        return result;
    }
    private static int integer(Map<String, Object> value, String key) {
        Object raw = value.get(key);
        if (!(raw instanceof Byte || raw instanceof Short || raw instanceof Integer || raw instanceof Long)) {
            throw new IllegalArgumentException("字段必须为精确整数：" + key);
        }
        long number = ((Number)raw).longValue();
        if (number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) { throw new IllegalArgumentException("整数字段越界：" + key); }
        return (int)number;
    }
    private static String string(Map<String, Object> value, String key) {
        Object raw = value.get(key);
        if (!(raw instanceof String)) { throw new IllegalArgumentException("字段必须为字符串：" + key); }
        text((String)raw); return (String)raw;
    }
    private static void text(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_TEXT) { throw new IllegalArgumentException("草稿身份文本长度无效"); }
        for (int i = 0; i < value.length(); i++) {
            char unit = value.charAt(i);
            if (Character.isHighSurrogate(unit)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) { throw new IllegalArgumentException("草稿身份Unicode无效"); }
            } else if (Character.isLowSurrogate(unit)) { throw new IllegalArgumentException("草稿身份Unicode无效"); }
        }
    }
}
