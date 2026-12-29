package org.betterautosteve.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** 仅创建独占临时文件，不读取或修改游戏实例和玩家存档。 */
public final class DevFurnaceMaterialBoundaryTest {
    private static final String BOUNDARY = ".gtnhwalking-furnace-material-boundary";
    private static final String ATTEMPTED = ".gtnhwalking-furnace-material-attempted";
    private static int checks;
    private static int cases;

    private DevFurnaceMaterialBoundaryTest() {}

    public static void main(String[] arguments) throws Exception {
        if (arguments.length == 2 && "reclaim".equals(arguments[0])) {
            try { DevFurnaceMaterialBoundary.claim(Paths.get(arguments[1])); }
            catch (IOException expected) { return; }
            throw new AssertionError("新进程不得重复取得设施材料准备许可");
        }
        Path root = Files.createTempDirectory(Paths.get("build"), "furnace-material-boundary-tests-").toRealPath();
        try {
            Path instance = fresh(root);
            Files.createDirectories(instance.resolve("saves/NEI"));
            DevFurnaceMaterialBoundary.claim(instance);
            Path marker = instance.resolve(ATTEMPTED);
            check(Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS), "返回前必须保留尝试事实");
            byte[] original = Files.readAllBytes(marker);
            check(new String(original, StandardCharsets.UTF_8).equals("furnace-material-attempted-v1\n"), "记录精确设施材料尝试场景");
            long modified = Files.getLastModifiedTime(marker).toMillis();
            DevFurnaceMaterialBoundary.validateObservation(instance);
            check(Arrays.equals(original, Files.readAllBytes(marker))
                    && modified == Files.getLastModifiedTime(marker).toMillis(), "观察不得修改尝试事实");
            reject(instance, false, "重复材料准备许可拒绝");
            check(Arrays.equals(original, Files.readAllBytes(marker))
                    && modified == Files.getLastModifiedTime(marker).toMillis(), "重复调用不得覆盖尝试事实");
            crossProcessReject(instance);

            instance = fresh(root);
            rejectObservation(instance, "未取得准备尝试不能观察");
            check(!Files.exists(instance.resolve(ATTEMPTED)), "观察不能自行创建准备尝试");
            write(instance.resolve(ATTEMPTED), "partial");
            rejectObservation(instance, "部分尝试文件不能授予观察许可");
            for (String prerequisite : new String[] {".gtnhwalking-furnace-tree-boundary", ".gtnhwalking-furnace-tree-attempted"}) {
                instance = fresh(root); Files.delete(instance.resolve(prerequisite));
                reject(instance, true, "必须具有原生树保存前置事实");
                instance = fresh(root); write(instance.resolve(prerequisite), "wrong");
                reject(instance, true, "原生树前置事实必须精确匹配");
            }
            for (String invalid : new String[] {
                    "furnace-material-fixture-v1\nWalkingFurnace\nminecraft:beef=2\nminecraft:coal=1\n",
                    "furnace-material-fixture-v1\nWalkingFurnace\nminecraft:beef=1\nminecraft:coal=2\n",
                    "furnace-material-fixture-v1\nWalkingFurnace\nminecraft:beef=1\nminecraft:coal=1\nextra"}) {
                instance = fresh(root); write(instance.resolve(BOUNDARY), invalid);
                reject(instance, true, "固定材料和独立预置燃料的边界不能扩大");
            }

            instance = fresh(root); Files.delete(instance.resolve(BOUNDARY));
            reject(instance, true, "缺少边界拒绝");
            instance = fresh(root); write(instance.resolve(BOUNDARY), "furnace-material-fixture-v1\nWalkingWorkbench\nminecraft:beef=1\nminecraft:coal=1\n");
            reject(instance, true, "错误专用世界拒绝");
            instance = fresh(root); write(instance.resolve(BOUNDARY), "furnace-material-fixture-v1\nWalkingFurnace\nminecraft:beef=1\nminecraft:coal=1\nextra");
            reject(instance, true, "附加边界内容拒绝");
            instance = fresh(root); Files.write(instance.resolve(BOUNDARY), new byte[129]);
            reject(instance, true, "边界长度有界");
            instance = fresh(root); write(instance.resolve(".gtnhwalking-test-instance"), "ordinary");
            reject(instance, true, "非隔离标记拒绝");
            instance = fresh(root); Files.delete(instance.resolve("saves/WalkingFurnace/level.dat"));
            reject(instance, true, "未保存世界拒绝");
            instance = fresh(root); Files.delete(instance.resolve("saves/WalkingFurnace/level.dat"));
            Files.createDirectory(instance.resolve("saves/WalkingFurnace/level.dat"));
            reject(instance, true, "目录不能冒充存档文件");
            for (String level : new String[] {"level.dat", "level.dat_old"}) {
                instance = fresh(root); Files.createDirectory(instance.resolve("saves/OtherWorld"));
                write(instance.resolve("saves/OtherWorld").resolve(level), "old-world");
                reject(instance, true, "其它世界及旧备份拒绝");
            }
            for (String folder : new String[] {"WalkingFurnace", "NEI", "Unknown"}) {
                for (boolean directory : new boolean[] {false, true}) {
                    instance = fresh(root);
                    Path wal = instance.resolve("saves/" + folder + "/data/gtnhwalking/task-runtime.json");
                    Files.createDirectories(wal.getParent());
                    if (directory) { Files.createDirectory(wal); } else { write(wal, "malformed"); }
                    reject(instance, true, "任意子目录的WAL路径拒绝，不解析畸形内容");
                }
            }
            for (String file : new String[] {"data", "data/gtnhwalking"}) {
                instance = fresh(root); Path malformed = instance.resolve("saves/WalkingFurnace/" + file);
                Files.createDirectories(malformed.getParent()); write(malformed, "file-not-directory");
                reject(instance, true, "WAL父路径畸形拒绝");
            }
            for (String old : new String[] {".gtnhwalking-empty-furnace-attempted", ".gtnhwalking-empty-furnace-boundary",
                    ".gtnhwalking-serial-workbench-attempted", ".gtnhwalking-serial-workbench-boundary",
                    ".gtnhwalking-native-tree-boundary", ".gtnhwalking-workbench-attempted",
                    "native-start-attempted.json"}) {
                instance = fresh(root); write(instance.resolve(old), "old-scene");
                reject(instance, true, "旧场景标记不授予新材料许可");
            }
            instance = fresh(root);
            for (int index = 0; index < 17; index++) { Files.createDirectory(instance.resolve("saves/extra-" + index)); }
            reject(instance, true, "存档枚举数量有界");
            instance = fresh(root); Files.createDirectory(instance.resolve(ATTEMPTED));
            reject(instance, false, "尝试目录不覆盖");
            instance = fresh(root); write(instance.resolve(ATTEMPTED), "partial");
            reject(instance, false, "中断尝试不重发");
            check(new String(Files.readAllBytes(instance.resolve(ATTEMPTED)), StandardCharsets.UTF_8).equals("partial"), "保留中断尝试原文");
            Path wrong = root.resolve("ordinary-instance"); Files.move(fresh(root), wrong);
            reject(wrong, true, "不正确实例命名拒绝");
            try { DevFurnaceMaterialBoundary.claim(null); throw new AssertionError("空路径拒绝"); }
            catch (IOException expected) { checks++; }
            uncertainAttributes(root);
            instance = fresh(root); DevFurnaceMaterialBoundary.claim(instance);
            Files.delete(instance.resolve(".gtnhwalking-furnace-tree-attempted"));
            rejectObservation(instance, "观察仍须重新核对原生树前置事实");
            instance = fresh(root); DevFurnaceMaterialBoundary.claim(instance);
            Files.createDirectories(instance.resolve("saves/NEI/data/gtnhwalking"));
            write(instance.resolve("saves/NEI/data/gtnhwalking/task-runtime.json"), "do-not-read");
            rejectObservation(instance, "观察不允许存在WAL");
            symbolicLinks(root);
            System.out.println("DevFurnaceMaterialBoundaryTest: " + checks + " checks passed");
        } finally { cleanup(root); }
    }

    private static void uncertainAttributes(Path root) throws Exception {
        for (String probe : new String[] {".gtnhwalking-empty-furnace-attempted", "saves/NEI/level.dat",
                "saves/WalkingFurnace/data", "saves/WalkingFurnace/data/gtnhwalking",
                "saves/WalkingFurnace/data/gtnhwalking/task-runtime.json"}) {
            final Path instance = fresh(root);
            Files.createDirectory(instance.resolve("saves/NEI"));
            final Path denied = instance.resolve(probe);
            rejectProbe(instance, denied, true);
        }
        Path instance = fresh(root);
        rejectProbe(instance, instance.resolve("saves/WalkingFurnace/data/gtnhwalking/task-runtime.json"), false);
    }

    private static void rejectProbe(final Path instance, final Path denied, final boolean accessDenied) throws Exception {
        try {
            DevFurnaceMaterialBoundary.claim(instance, new DevFurnaceMaterialBoundary.AttributeAccess() {
                @Override public void read(Path path) throws IOException {
                    if (path.equals(denied)) {
                        if (accessDenied) { throw new AccessDeniedException(path.toString()); }
                        throw new IOException("无法确认文件属性");
                    }
                    Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                }
            });
            throw new AssertionError("未知属性不得当作路径不存在：" + denied);
        } catch (IOException expected) { checks++; }
        check(!Files.exists(instance.resolve(ATTEMPTED), LinkOption.NOFOLLOW_LINKS), "属性未知拒绝不创建尝试事实");
    }

    private static void symbolicLinks(Path root) throws Exception {
        Path instance = fresh(root);
        Path outside = Files.createDirectory(root.resolve("outside-world")); write(outside.resolve("level.dat"), "outside");
        Path world = instance.resolve("saves/WalkingFurnace"); Files.delete(world.resolve("level.dat")); Files.delete(world);
        try { Files.createSymbolicLink(world, outside); }
        catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
            System.out.println("DevFurnaceMaterialBoundaryTest: symbolic-link checks not run (host cannot create links)");
            return;
        }
        reject(instance, true, "链接世界不得越界");
        instance = fresh(root); Path link = root.resolve("test-instance-link"); Files.createSymbolicLink(link, instance);
        reject(link, true, "链接根目录拒绝");
        instance = fresh(root); Path wal = instance.resolve("saves/NEI/data/gtnhwalking/task-runtime.json");
        Files.createDirectories(wal.getParent()); Files.createSymbolicLink(wal, root.resolve("missing-wal"));
        reject(instance, true, "悬空WAL链接拒绝");
        instance = fresh(root); Files.createSymbolicLink(instance.resolve(ATTEMPTED), root.resolve("missing-attempt"));
        reject(instance, false, "悬空尝试链接不覆盖");
        instance = fresh(root); Path level = instance.resolve("saves/WalkingFurnace/level.dat");
        Files.delete(level); Files.createSymbolicLink(level, outside.resolve("level.dat"));
        reject(instance, true, "level.dat链接不授权");
        instance = fresh(root); Files.createSymbolicLink(instance.resolve("saves/WalkingFurnace/data"), outside);
        reject(instance, true, "data链接不得越界");
        instance = fresh(root); Files.createDirectory(instance.resolve("saves/WalkingFurnace/data"));
        Files.createSymbolicLink(instance.resolve("saves/WalkingFurnace/data/gtnhwalking"), outside);
        reject(instance, true, "walking数据目录链接不得越界");
    }

    private static void crossProcessReject(Path instance) throws Exception {
        Path java = Paths.get(System.getProperty("java.home"), "bin", "java.exe");
        if (!Files.isRegularFile(java)) { java = Paths.get(System.getProperty("java.home"), "bin", "java"); }
        Process child = new ProcessBuilder(java.toString(), "-ea", "-cp", System.getProperty("java.class.path"),
                DevFurnaceMaterialBoundaryTest.class.getName(), "reclaim", instance.toString()).redirectErrorStream(true).inheritIO().start();
        boolean done = child.waitFor(10, TimeUnit.SECONDS);
        if (!done) { child.destroyForcibly(); }
        check(done && child.exitValue() == 0, "新JVM不得覆盖持久材料尝试事实");
    }

    private static Path fresh(Path root) throws IOException {
        Path instance = Files.createDirectory(root.resolve("test-instance-" + (++cases)));
        write(instance.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1\n");
        write(instance.resolve(BOUNDARY), "furnace-material-fixture-v1\nWalkingFurnace\nminecraft:beef=1\nminecraft:coal=1\n");
        write(instance.resolve(".gtnhwalking-furnace-tree-boundary"), "furnace-native-recipe-tree-v1\nWalkingFurnace\n");
        write(instance.resolve(".gtnhwalking-furnace-tree-attempted"), "furnace-native-recipe-tree-attempted-v1\n");
        Files.createDirectories(instance.resolve("saves/WalkingFurnace"));
        write(instance.resolve("saves/WalkingFurnace/level.dat"), "new-world");
        return instance;
    }

    private static void reject(Path instance, boolean noMarker, String reason) throws Exception {
        try { DevFurnaceMaterialBoundary.claim(instance); throw new AssertionError(reason); }
        catch (IOException expected) { checks++; }
        if (noMarker) { check(!Files.exists(instance.resolve(ATTEMPTED), LinkOption.NOFOLLOW_LINKS), "前置拒绝不消费尝试：" + reason); }
    }
    private static void rejectObservation(Path instance, String reason) throws Exception {
        try { DevFurnaceMaterialBoundary.validateObservation(instance); throw new AssertionError(reason); }
        catch (IOException expected) { checks++; }
    }
    private static void write(Path path, String text) throws IOException { Files.write(path, text.getBytes(StandardCharsets.UTF_8)); }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
    private static void cleanup(Path root) throws IOException {
        // 测试只删除自身创建的有界根，不跟随链接，也不访问任何真实实例。
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> entries = Files.walk(root, 8)) { entries.forEach(paths::add); }
        Collections.reverse(paths);
        for (Path path : paths) {
            if (!path.toAbsolutePath().normalize().startsWith(root)) { throw new IOException("测试清理路径越界"); }
            Files.delete(path);
        }
    }
}
