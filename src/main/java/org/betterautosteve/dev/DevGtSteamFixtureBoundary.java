package org.betterautosteve.dev;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashSet;
import java.util.Set;

/** 新GT蒸汽炉初始夹具的一次性文件边界；不认证路线或授予任务执行。 */
public final class DevGtSteamFixtureBoundary {
    interface AttributeAccess { BasicFileAttributes read(Path path) throws IOException; }
    private static final String ATTEMPT = ".gtnhwalking-gt-steam-fixture-attempted";
    private static final String TREE_ATTEMPT = ".gtnhwalking-gt-steam-tree-attempted";
    private static final String WORLD_ATTEMPT = ".gtnhwalking-gt-steam-world-attempted";
    private static final String[] MARKERS = {".gtnhwalking-test-instance", ".gtnhwalking-gt-steam-boundary", WORLD_ATTEMPT};
    private static final String[] CONTENTS = {"isolated-test-instance-v1", "gt-steam-fixture-v1\nWalkingGtSteam\n", "gt-steam-world-attempted-v1\n"};
    private static final AttributeAccess FILE_ATTRIBUTES = new AttributeAccess() {
        @Override public BasicFileAttributes read(Path path) throws IOException {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        }
    };
    private DevGtSteamFixtureBoundary() {}
    public static void claim(Path instance) throws IOException { claim(instance, FILE_ATTRIBUTES); }
    public static void claimWorldCreation(Path instance) throws IOException { validate(instance, FILE_ATTRIBUTES, false); }
    public static void claimTreeSelection(Path instance)throws IOException { validate(instance,FILE_ATTRIBUTES,false,true); }
    public static void validateTreeSelection(Path instance)throws IOException { validate(instance,FILE_ATTRIBUTES,false,true,false); }
    public static boolean freshInstanceName(String name){return "test-instance-8ffd7066".equals(name);}
    static void claim(Path instance, AttributeAccess attributes) throws IOException { validate(instance, attributes, true); }
    private static void validate(Path instance, AttributeAccess attributes, boolean preparing) throws IOException {validate(instance,attributes,preparing,false);}
    private static void validate(Path instance, AttributeAccess attributes, boolean preparing,boolean selectingTree) throws IOException {validate(instance,attributes,preparing,selectingTree,true);}
    private static void validate(Path instance, AttributeAccess attributes, boolean preparing,boolean selectingTree,boolean claim) throws IOException {
        if (instance == null || attributes == null) { throw new IOException("缺少新炉夹具隔离路径或文件属性接口"); }
        Path root = instance.toAbsolutePath().normalize();
        if (root.getFileName() == null || !freshInstanceName(root.getFileName().toString())) {
            throw new IOException("初始夹具只允许明确标记的新空隔离实例；1ec60873已永久封存");
        }
        directory(root, attributes);
        for (int index = 0; index < (preparing||selectingTree ? MARKERS.length : 2); index++) { text(root.resolve(MARKERS[index]), CONTENTS[index], index == 0, attributes); }
        Path attempted = root.resolve(selectingTree?TREE_ATTEMPT:preparing ? ATTEMPT : WORLD_ATTEMPT);
        if (present(attempted, attributes)) { throw new IOException("夹具准备已经尝试，不重建、不补料"); }
        if(preparing&&present(root.resolve(TREE_ATTEMPT),attributes)){
            text(root.resolve(TREE_ATTEMPT),"gt-steam-tree-attempted-v1\n",false,attributes);
        }
        int count = 0;
        // 单独保留新夹具的写权限边界，不把旧选树/合组许可改成可重复备料许可。
        try (DirectoryStream<Path> children = Files.newDirectoryStream(root)) {
            for (Path child : children) {
                if (++count > 128) { throw new IOException("夹具实例根目录枚举超限"); }
                String name = child.getFileName().toString();
                if ((name.startsWith(".gtnhwalking-") && !allowedMarker(name,preparing)) || "native-start-attempted.json".equals(name)) {
                    throw new IOException("已有其它场景边界或尝试，不授予初始夹具许可");
                }
            }
        }
        Path saves = root.resolve("saves"), world = saves.resolve("WalkingGtSteam");
        directory(saves, attributes);
        if (preparing||selectingTree) { directory(world, attributes); regular(world.resolve("level.dat"), attributes); }
        else if (present(world, attributes)) { throw new IOException("已有目标世界，不重复创建"); }
        count = 0;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(saves)) {
            for (Path child : children) {
                if (++count > 16) { throw new IOException("夹具存档子目录枚举超限"); }
                directory(child, attributes);
                if (!child.equals(world) && (present(child.resolve("level.dat"), attributes)
                        || present(child.resolve("level.dat_old"), attributes))) { throw new IOException("夹具实例含其它保存世界"); }
                Path data = child.resolve("data"), walking = data.resolve("gtnhwalking");
                if (present(data, attributes)) { directory(data, attributes); }
                if (present(walking, attributes)) { directory(walking, attributes); }
                if (present(walking.resolve("task-runtime.json"), attributes)) { throw new IOException("存档子目录已有任务WAL，禁止准备夹具"); }
            }
        }
        // 选树预检不消耗许可；客户端完成真实按钮最后核验后才持久claim。
        if(!claim){return;}
        try (FileChannel channel = FileChannel.open(attempted, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer bytes = ByteBuffer.wrap((selectingTree?"gt-steam-tree-attempted-v1\n":preparing ? "gt-steam-fixture-attempted-v1\n" : "gt-steam-world-attempted-v1\n").getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) { channel.write(bytes); }
            channel.force(true);
        }
    }
    private static boolean allowedMarker(String name,boolean preparing) {
        if(preparing&&TREE_ATTEMPT.equals(name)){return true;}
        for (String marker : MARKERS) { if (marker.equals(name)) { return true; } }
        return false;
    }
    private static boolean present(Path path, AttributeAccess attributes) throws IOException {
        try { attributes.read(path); return true; }
        // 只有明确不存在才表示没有历史；访问拒绝和未知属性必须拒绝整个claim。
        catch (NoSuchFileException absent) { return false; }
    }
    private static void directory(Path path, AttributeAccess attributes) throws IOException {
        BasicFileAttributes value = attributes.read(path);
        if (value == null || !value.isDirectory() || value.isSymbolicLink() || !path.equals(path.toRealPath())) {
            throw new IOException("夹具目录缺失、链接或越界");
        }
    }
    private static void regular(Path path, AttributeAccess attributes) throws IOException {
        BasicFileAttributes value = attributes.read(path);
        if (value == null || !value.isRegularFile() || value.isSymbolicLink() || !path.equals(path.toRealPath())) {
            throw new IOException("夹具前置文件缺失、链接或形状不符");
        }
    }
    private static void text(Path path, String expected, boolean trim, AttributeAccess attributes) throws IOException {
        regular(path, attributes);
        Set<OpenOption> options = new HashSet<OpenOption>(); options.add(StandardOpenOption.READ); options.add(LinkOption.NOFOLLOW_LINKS);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (SeekableByteChannel channel = Files.newByteChannel(path, options)) {
            ByteBuffer buffer = ByteBuffer.allocate(129);
            int calls = 0;
            for (int read; (read = channel.read(buffer)) != -1;) {
                if (++calls > 129) { throw new IOException("夹具边界文本读取次数超限"); }
                if (read == 0) { continue; }
                if (bytes.size() + read > 128) { throw new IOException("夹具边界文本超过128字节"); }
                buffer.flip(); while (buffer.hasRemaining()) { bytes.write(buffer.get()); } buffer.clear();
            }
        }
        String value = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        if (!expected.equals(trim ? value.trim() : value)) { throw new IOException("夹具前置边界内容不符"); }
    }
}
