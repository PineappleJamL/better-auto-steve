package org.betterautosteve.dev;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;

/** 已原生选树的新熔炉场景所用的独立一次性设施材料边界。 */
public final class DevFurnaceMaterialBoundary {
    private static final String ATTEMPTED = ".gtnhwalking-furnace-material-attempted";
    private static final String ATTEMPT_TEXT = "furnace-material-attempted-v1\n";
    private static final String[] OLD_SCENES = {
        ".gtnhwalking-empty-furnace-attempted", ".gtnhwalking-empty-furnace-boundary",
        ".gtnhwalking-serial-workbench-attempted", ".gtnhwalking-serial-workbench-boundary",
        ".gtnhwalking-native-tree-boundary", ".gtnhwalking-workbench-attempted", "native-start-attempted.json"
    };
    interface AttributeAccess { void read(Path path) throws IOException; }
    private static final AttributeAccess FILE_ATTRIBUTES = new AttributeAccess() {
        @Override public void read(Path path) throws IOException {
            Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        }
    };

    private DevFurnaceMaterialBoundary() {}

    public static void claim(Path instance) throws IOException {
        claim(instance, FILE_ATTRIBUTES);
    }

    static void claim(Path instance, AttributeAccess attributes) throws IOException {
        Path root = validate(instance, attributes);
        // 独立尝试先于任何服务端设施或库存写入；中断与失败都不删除重试。
        try (FileChannel channel = FileChannel.open(root.resolve(ATTEMPTED),
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer bytes = ByteBuffer.wrap(ATTEMPT_TEXT.getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) { channel.write(bytes); }
            // 文件force不等价于断电时目录元数据也已持久化。
            channel.force(true);
        }
    }

    public static void validateObservation(Path instance) throws IOException {
        requireText(validate(instance, FILE_ATTRIBUTES).resolve(ATTEMPTED), ATTEMPT_TEXT, false);
    }

    private static Path validate(Path instance, AttributeAccess attributes) throws IOException {
        if (instance == null) { throw new IOException("缺少熔炉材料隔离目录"); }
        Path root = instance.toAbsolutePath().normalize();
        if (root.getFileName() == null || !root.getFileName().toString().startsWith("test-instance-")
                || !root.equals(root.toRealPath())) { throw new IOException("材料场景必须使用真实隔离实例目录"); }
        directory(root);
        requireText(root.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1", true);
        requireText(root.resolve(".gtnhwalking-furnace-tree-boundary"),
                "furnace-native-recipe-tree-v1\nWalkingFurnace\n", false);
        requireText(root.resolve(".gtnhwalking-furnace-tree-attempted"),
                "furnace-native-recipe-tree-attempted-v1\n", false);
        // 煤是明确的一件独立设施预置，绝不改写或冒充NEI树材料。
        requireText(root.resolve(".gtnhwalking-furnace-material-boundary"),
                "furnace-material-fixture-v1\nWalkingFurnace\nminecraft:beef=1\nminecraft:coal=1\n", false);
        for (String old : OLD_SCENES) {
            if (present(root.resolve(old), attributes)) { throw new IOException("旧场景不能取得熔炉材料许可"); }
        }
        Path saves = root.resolve("saves"), world = saves.resolve("WalkingFurnace");
        directory(saves); directory(world);
        requireRegular(world.resolve("level.dat"));
        int entries = 0;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(saves)) {
            for (Path child : children) {
                if (++entries > 16) { throw new IOException("材料场景存档目录数量超限"); }
                directory(child);
                if (!child.equals(world) && (present(child.resolve("level.dat"), attributes)
                        || present(child.resolve("level.dat_old"), attributes))) {
                    throw new IOException("材料隔离实例存在其它世界");
                }
                // 包含NEI在内的每个子目录都检查WAL路径；不解析旧WAL内容。
                Path data = child.resolve("data"), walking = data.resolve("gtnhwalking");
                if (present(data, attributes)) { directory(data); }
                if (present(walking, attributes)) { directory(walking); }
                if (present(walking.resolve("task-runtime.json"), attributes)) {
                    throw new IOException("发现任务WAL路径，禁止准备熔炉材料");
                }
            }
        }
        return root;
    }

    private static boolean present(Path path, AttributeAccess attributes) throws IOException {
        try { attributes.read(path); return true; }
        // 只有明确不存在才允许继续，访问拒绝或未知文件状态均拒绝整次调用。
        catch (NoSuchFileException missing) { return false; }
    }

    private static void directory(Path path) throws IOException {
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) || !path.equals(path.toRealPath())) {
            throw new IOException("材料场景目录缺失、含链接或越界");
        }
    }

    private static void requireRegular(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || !path.equals(path.toRealPath())) {
            throw new IOException("材料场景文件缺失、含链接或类型不符");
        }
    }

    private static void requireText(Path path, String expected, boolean trim) throws IOException {
        requireRegular(path);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = Files.newInputStream(path)) {
            for (int value; (value = input.read()) != -1;) {
                if (bytes.size() >= 128) { throw new IOException("材料场景边界过长"); }
                bytes.write(value);
            }
        }
        String value = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        if (!expected.equals(trim ? value.trim() : value)) { throw new IOException("材料场景边界内容不符"); }
    }
}
