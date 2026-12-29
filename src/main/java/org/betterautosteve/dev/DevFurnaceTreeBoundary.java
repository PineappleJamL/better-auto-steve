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

/** 新熔炼场景原生选树的一次性文件边界，不授予加工或备料权限。 */
public final class DevFurnaceTreeBoundary {
    private static final String ATTEMPTED = ".gtnhwalking-furnace-tree-attempted";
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

    private DevFurnaceTreeBoundary() {}

    public static void claim(Path instance) throws IOException {
        claim(instance, FILE_ATTRIBUTES);
    }

    static void claim(Path instance, AttributeAccess attributes) throws IOException {
        Path root = validate(instance, attributes);
        // 先持久保留唯一尝试，再交给游戏线程调用原生保存；失败或中断均不清除重发。
        try (FileChannel channel = FileChannel.open(root.resolve(ATTEMPTED),
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer bytes = ByteBuffer.wrap("furnace-native-recipe-tree-attempted-v1\n".getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) { channel.write(bytes); }
            // force只提供该文件的写入屏障，不宣称断电时目录元数据也已持久。
            channel.force(true);
        }
    }

    private static Path validate(Path instance, AttributeAccess attributes) throws IOException {
        if (instance == null) { throw new IOException("缺少熔炼选树隔离目录"); }
        Path root = instance.toAbsolutePath().normalize();
        if (root.getFileName() == null || !root.getFileName().toString().startsWith("test-instance-")
                || !root.equals(root.toRealPath())) { throw new IOException("选树必须使用真实的新隔离实例目录"); }
        directory(root);
        requireText(root.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1", true);
        requireText(root.resolve(".gtnhwalking-furnace-tree-boundary"),
                "furnace-native-recipe-tree-v1\nWalkingFurnace\n", false);
        for (String old : OLD_SCENES) {
            if (present(root.resolve(old), attributes)) {
                throw new IOException("旧场景边界或尝试事实不能取得熔炼选树许可");
            }
        }
        Path saves = root.resolve("saves"), world = saves.resolve("WalkingFurnace");
        directory(saves); directory(world);
        if (!Files.isRegularFile(world.resolve("level.dat"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("专用熔炼世界尚未保存");
        }
        int entries = 0;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(saves)) {
            for (Path child : children) {
                if (++entries > 16) { throw new IOException("选树场景存档目录数量超限"); }
                directory(child);
                if (!child.equals(world) && (present(child.resolve("level.dat"), attributes)
                        || present(child.resolve("level.dat_old"), attributes))) {
                    throw new IOException("隔离选树实例存在其它世界");
                }
                // NEI等无level.dat的目录也不得藏旧WAL；畸形路径、悬空链接一律拒绝。
                Path data = child.resolve("data"), walking = data.resolve("gtnhwalking");
                if (present(data, attributes)) { directory(data); }
                if (present(walking, attributes)) { directory(walking); }
                if (present(walking.resolve("task-runtime.json"), attributes)) {
                    throw new IOException("发现任务WAL路径，禁止原生熔炼选树");
                }
            }
        }
        return root;
    }

    private static boolean present(Path path, AttributeAccess attributes) throws IOException {
        try { attributes.read(path); return true; }
        // 只有明确的不存在才放行；访问拒绝和其它未知状态必须沿调用栈拒绝整次claim。
        catch (NoSuchFileException missing) { return false; }
    }

    private static void directory(Path path) throws IOException {
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) || !path.equals(path.toRealPath())) {
            throw new IOException("选树场景目录缺失、含链接或越界");
        }
    }

    private static void requireText(Path path, String expected, boolean trim) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("缺少明确熔炼选树文件边界"); }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = Files.newInputStream(path)) {
            for (int value; (value = input.read()) != -1;) {
                if (bytes.size() >= 128) { throw new IOException("选树场景边界过长"); }
                bytes.write(value);
            }
        }
        String value = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        if (!expected.equals(trim ? value.trim() : value)) { throw new IOException("选树场景边界内容不符"); }
    }
}
