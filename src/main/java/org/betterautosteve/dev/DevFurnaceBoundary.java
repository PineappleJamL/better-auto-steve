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
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** 空炉观察验收的持久文件边界；仅文件线程调用，不授予加工权限。 */
public final class DevFurnaceBoundary {
    private static final String ATTEMPTED = ".gtnhwalking-empty-furnace-attempted";
    private static final String ATTEMPT_CONTENT = "empty-furnace-attempted-v1\n";

    private DevFurnaceBoundary() {}

    public static void claim(Path instance) throws IOException {
        Path root = validate(instance);
        // 文件线程先保留尝试事实并force，再允许转交服务端；任何后续失败均不删除或重写。
        try (FileChannel channel = FileChannel.open(root.resolve(ATTEMPTED),
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer bytes = ByteBuffer.wrap(ATTEMPT_CONTENT.getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) { channel.write(bytes); }
            channel.force(true);
        }
    }

    /** 重复观察只验证既有一次性事实，不重新申请放置许可。 */
    public static void validateObservation(Path instance) throws IOException {
        requireText(validate(instance).resolve(ATTEMPTED), ATTEMPT_CONTENT, false);
    }

    private static Path validate(Path instance) throws IOException {
        if (instance == null) { throw new IOException("缺少空炉隔离实例目录"); }
        Path root = instance.toAbsolutePath().normalize();
        if (root.getFileName() == null || !root.getFileName().toString().startsWith("test-instance-")
                || !root.equals(root.toRealPath())) {
            throw new IOException("空炉场景必须使用新的真实隔离实例目录");
        }
        directory(root);
        requireText(root.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1", true);
        requireText(root.resolve(".gtnhwalking-empty-furnace-boundary"),
                "empty-furnace-observation-v1\nWalkingFurnace\n0\n", false);
        Path saves = root.resolve("saves"), world = saves.resolve("WalkingFurnace");
        directory(saves);
        directory(world);
        if (!Files.isRegularFile(world.resolve("level.dat"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("专用空炉世界尚未保存");
        }
        int entries = 0;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(saves)) {
            for (Path child : children) {
                if (++entries > 16) { throw new IOException("空炉场景存档目录数量超限"); }
                directory(child);
                if (!child.equals(world) && (Files.exists(child.resolve("level.dat"), LinkOption.NOFOLLOW_LINKS)
                        || Files.exists(child.resolve("level.dat_old"), LinkOption.NOFOLLOW_LINKS))) {
                    throw new IOException("空炉隔离实例存在其它世界");
                }
                // 即使另一目录缺少level.dat，旧WAL也不能被忽略；畸形文件、目录、悬空链接一律拒绝。
                noWal(child);
            }
        }
        return root;
    }

    private static void noWal(Path world) throws IOException {
        Path data = world.resolve("data"), walking = data.resolve("gtnhwalking");
        if (Files.exists(data, LinkOption.NOFOLLOW_LINKS)) { directory(data); }
        if (Files.exists(walking, LinkOption.NOFOLLOW_LINKS)) { directory(walking); }
        if (Files.exists(walking.resolve("task-runtime.json"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("发现旧任务WAL，禁止空炉验收");
        }
    }

    private static void directory(Path path) throws IOException {
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) || !path.equals(path.toRealPath())) {
            throw new IOException("空炉场景目录缺失、含链接或越界");
        }
    }

    private static void requireText(Path path, String expected, boolean trim) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("缺少明确空炉场景文件边界"); }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = Files.newInputStream(path)) {
            for (int value; (value = input.read()) != -1;) {
                if (bytes.size() >= 128) { throw new IOException("空炉场景边界内容过长"); }
                bytes.write(value);
            }
        }
        String value = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        if (!expected.equals(trim ? value.trim() : value)) { throw new IOException("空炉场景边界内容不符"); }
    }
}
