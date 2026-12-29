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

/** 新流体物流初始夹具的一次性文件边界；不认证路线或授予任务执行。 */
public final class DevFluidLogisticsFixtureBoundary {
    interface AttributeAccess { BasicFileAttributes read(Path path) throws IOException; }
    private static final String ATTEMPT = ".gtnhwalking-fluid-logistics-fixture-attempted";
    private static final String TREE_ATTEMPT = ".gtnhwalking-fluid-logistics-tree-attempted";
    private static final String WORLD_ATTEMPT = ".gtnhwalking-generic-storage-world-attempted";
    private static final String[] MARKERS = {".gtnhwalking-test-instance", ".gtnhwalking-generic-storage-boundary", WORLD_ATTEMPT, ".gtnhwalking-fluid-logistics-boundary"};
    private static final String[] CONTENTS = {"isolated-test-instance-v1", "generic-storage-fixture-v1\nWalkingGenericStorage\n", "generic-storage-world-attempted-v1\n", "fluid-logistics-fixture-v1\nWalkingGenericStorage\n"};
    private static final AttributeAccess FILE_ATTRIBUTES = new AttributeAccess() {
        @Override public BasicFileAttributes read(Path path) throws IOException {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        }
    };
    private DevFluidLogisticsFixtureBoundary() {}
    public static boolean freshInstanceName(String name){return "test-instance-d3fefdfa".equals(name);}
    public static void claim(Path instance) throws IOException { claim(instance, FILE_ATTRIBUTES); }
    public static void claimTreeSelection(Path instance) throws IOException { claimTreeSelection(instance,FILE_ATTRIBUTES); }
    /** 只读复核已预置的新流体现场；不创建尝试、不恢复准备许可。 */
    public static void validateAim(Path instance) throws IOException { validateAim(instance,FILE_ATTRIBUTES); }
    static void validateAim(Path instance,AttributeAccess attributes)throws IOException { validateRead(instance,attributes,true); }
    /** 已保存原树、尚未准备设施的只读候选切换门；不创建任何标记。 */
    public static void validateTreeChoice(Path instance)throws IOException { validateTreeChoice(instance,FILE_ATTRIBUTES); }
    static void validateTreeChoice(Path instance,AttributeAccess attributes)throws IOException { validateRead(instance,attributes,false); }
    private static void validateRead(Path instance,AttributeAccess attributes,boolean prepared)throws IOException {
        if(instance==null||attributes==null){throw new IOException("缺少流体现场路径或文件属性接口");}
        Path root=instance.toAbsolutePath().normalize();
        if(root.getFileName()==null||!freshInstanceName(root.getFileName().toString())){throw new IOException("对象点选只允许明确授权的新流体实例");}
        directory(root,attributes);
        for(int i=0;i<MARKERS.length;i++){text(root.resolve(MARKERS[i]),CONTENTS[i],i==0,attributes);}
        if(prepared){text(root.resolve(ATTEMPT),"fluid-logistics-fixture-attempted-v1\n",false,attributes);}
        else if(present(root.resolve(ATTEMPT),attributes)){throw new IOException("候选切换只允许尚未准备设施的原树");}
        if(!prepared||present(root.resolve(TREE_ATTEMPT),attributes)){text(root.resolve(TREE_ATTEMPT),"fluid-logistics-tree-attempted-v1\n",false,attributes);}
        int count=0;
        try(DirectoryStream<Path> children=Files.newDirectoryStream(root)){
            for(Path child:children){
                if(++count>128){throw new IOException("流体现场根目录枚举超限");}
                String name=child.getFileName().toString();
                if(name.startsWith(".gtnhwalking-")&&!ATTEMPT.equals(name)&&!TREE_ATTEMPT.equals(name)&&!allowedMarker(name,false,false)
                        ||"native-start-attempted.json".equals(name)){throw new IOException("流体对象点选拒绝其它场景或已启动尝试");}
                shape(child,attributes);
            }
        }
        Path saves=root.resolve("saves"),world=saves.resolve("WalkingGenericStorage");
        directory(saves,attributes);directory(world,attributes);regular(world.resolve("level.dat"),attributes);
        count=0;
        try(DirectoryStream<Path> children=Files.newDirectoryStream(saves)){
            for(Path child:children){
                if(++count>16){throw new IOException("流体现场存档目录枚举超限");}
                directory(child,attributes);
                if(!child.equals(world)&&(present(child.resolve("level.dat"),attributes)||present(child.resolve("level.dat_old"),attributes))){throw new IOException("流体现场包含其它保存世界");}
                Path data=child.resolve("data"),walking=data.resolve("gtnhwalking");
                if(present(data,attributes)){directory(data,attributes);}
                if(present(walking,attributes)){
                    directory(walking,attributes);int files=0;
                    try(DirectoryStream<Path> configuration=Files.newDirectoryStream(walking)){
                        for(Path file:configuration){if(++files>128){throw new IOException("流体现场配置文件枚举超限");}shape(file,attributes);}
                    }
                }
                if(present(walking.resolve("task-runtime.json"),attributes)){throw new IOException("流体现场已有任务WAL，拒绝测试点选");}
            }
        }
    }
    static void claimTreeSelection(Path instance,AttributeAccess attributes)throws IOException { validate(instance,attributes,false,true); }
    static void claim(Path instance, AttributeAccess attributes) throws IOException { validate(instance, attributes, true); }
    private static void validate(Path instance, AttributeAccess attributes, boolean preparing) throws IOException {validate(instance,attributes,preparing,false);}
    private static void validate(Path instance, AttributeAccess attributes, boolean preparing,boolean selectingTree) throws IOException {
        if (instance == null || attributes == null) { throw new IOException("缺少新炉夹具隔离路径或文件属性接口"); }
        Path root = instance.toAbsolutePath().normalize();
        if (root.getFileName() == null || !freshInstanceName(root.getFileName().toString())) {
            throw new IOException("初始夹具只允许明确授权的新隔离实例");
        }
        directory(root, attributes);
        for (int index = 0; index < MARKERS.length; index++) { text(root.resolve(MARKERS[index]), CONTENTS[index], index == 0, attributes); }
        Path attempted = root.resolve(selectingTree?TREE_ATTEMPT:preparing ? ATTEMPT : WORLD_ATTEMPT);
        if (present(attempted, attributes)) { throw new IOException("夹具准备已经尝试，不重建、不补料"); }
        if(preparing&&present(root.resolve(TREE_ATTEMPT),attributes)){text(root.resolve(TREE_ATTEMPT),"fluid-logistics-tree-attempted-v1\n",false,attributes);}
        if(selectingTree&&present(root.resolve(ATTEMPT),attributes)){text(root.resolve(ATTEMPT),"fluid-logistics-fixture-attempted-v1\n",false,attributes);}
        int count = 0;
        // 单独保留新夹具的写权限边界，不把旧选树/合组许可改成可重复备料许可。
        try (DirectoryStream<Path> children = Files.newDirectoryStream(root)) {
            for (Path child : children) {
                if (++count > 128) { throw new IOException("夹具实例根目录枚举超限"); }
                String name = child.getFileName().toString();
                if ((name.startsWith(".gtnhwalking-") && !allowedMarker(name,preparing,selectingTree)) || "native-start-attempted.json".equals(name)) {
                    throw new IOException("已有其它场景边界或尝试，不授予初始夹具许可");
                }
            }
        }
        Path saves = root.resolve("saves"), world = saves.resolve("WalkingGenericStorage");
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
        // 文件线程先CREATE_NEW/force，客户端和服务端之后仍须认证真实原生树、玩家和空闲任务。
        try (FileChannel channel = FileChannel.open(attempted, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer bytes = ByteBuffer.wrap((selectingTree?"fluid-logistics-tree-attempted-v1\n":preparing ? "fluid-logistics-fixture-attempted-v1\n" : "generic-storage-world-attempted-v1\n").getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) { channel.write(bytes); }
            channel.force(true);
        }
    }
    private static boolean allowedMarker(String name,boolean preparing,boolean selectingTree) {
        if(preparing&&TREE_ATTEMPT.equals(name)||selectingTree&&ATTEMPT.equals(name)){return true;}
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
    private static void shape(Path path,AttributeAccess attributes)throws IOException {
        BasicFileAttributes value=attributes.read(path);
        if(value==null||value.isSymbolicLink()||(!value.isDirectory()&&!value.isRegularFile())||!path.equals(path.toRealPath())){throw new IOException("流体现场含链接或未知文件形状");}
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
