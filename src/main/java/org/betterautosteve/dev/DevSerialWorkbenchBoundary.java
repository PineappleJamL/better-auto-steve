package org.betterautosteve.dev;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** 新串行工作台验收的持久一次性边界；仅文件线程调用。 */
public final class DevSerialWorkbenchBoundary {
    private DevSerialWorkbenchBoundary() {}
    public static void claim(Path instance) throws IOException {
        Path root = validate(instance, ".gtnhwalking-serial-workbench-boundary",
                "serial-controller-workbench-fixture-v1\nWalkingWorkbench\n17\n");
        // 先CREATE_NEW再force；崩溃、写失败、服务端拒绝或部分放置均保留尝试事实。
        try (FileChannel channel = FileChannel.open(root.resolve(".gtnhwalking-serial-workbench-attempted"),
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer bytes = ByteBuffer.wrap("serial-workbench-fixture-attempted-v1\n".getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) { channel.write(bytes); }
            channel.force(true);
        }
    }
    /** 只放行新场景原生NEI选树；不消费或授予材料准备许可。 */
    public static void validateTreeSelection(Path instance) throws IOException {
        validate(instance, ".gtnhwalking-native-tree-boundary", "native-recipe-tree-selection-v1\nWalkingWorkbench\n");
    }
    private static Path validate(Path instance, String boundary, String content) throws IOException {
        Path root = instance.toAbsolutePath().normalize();
        if (!root.getFileName().toString().startsWith("test-instance-") || !root.equals(root.toRealPath())) {
            throw new IOException("串行场景必须使用新的真实隔离实例目录");
        }
        requireText(root.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1", true);
        requireText(root.resolve(boundary), content, false);
        Path saves = root.resolve("saves"), world = saves.resolve("WalkingWorkbench");
        directory(saves); directory(world);
        if (!Files.isRegularFile(world.resolve("level.dat"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("专用世界尚未保存，不准备材料");
        }
        // 不解析旧WAL：目录、畸形文件和悬空链接都不能被当作无任务。
        Path data = world.resolve("data"), walking = data.resolve("gtnhwalking");
        if (Files.exists(data, LinkOption.NOFOLLOW_LINKS)) { directory(data); }
        if (Files.exists(walking, LinkOption.NOFOLLOW_LINKS)) { directory(walking); }
        if (Files.exists(walking.resolve("task-runtime.json"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("发现旧任务WAL，禁止准备串行场景");
        }
        int entries = 0;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(saves)) {
            for (Path child : children) {
                if (++entries > 16 || Files.isSymbolicLink(child)
                        || !child.equals(world) && Files.exists(child.resolve("level.dat"), LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("专用实例存在其它世界或不明存档目录");
                }
            }
        }
        return root;
    }
    private static void directory(Path path) throws IOException {
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) || !path.equals(path.toRealPath())) {
            throw new IOException("串行场景目录含链接或越界");
        }
    }
    private static void requireText(Path path, String expected, boolean trim) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("缺少明确场景边界"); }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = Files.newInputStream(path)) {
            for (int value; (value = input.read()) != -1;) {
                if (bytes.size() >= 128) { throw new IOException("场景边界过长"); }
                bytes.write(value);
            }
        }
        String value = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        if (!expected.equals(trim ? value.trim() : value)) { throw new IOException("场景边界内容不符"); }
    }
}
