package org.betterautosteve.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** 只验证专用场景的文件边界，不加载游戏、不接触既有实例。 */
public final class DevSerialWorkbenchBoundaryTest {
    private static final String BOUNDARY = ".gtnhwalking-serial-workbench-boundary";
    private static final String ATTEMPTED = ".gtnhwalking-serial-workbench-attempted";
    private static int checks;
    private static int cases;

    private DevSerialWorkbenchBoundaryTest() {}

    public static void main(String[] arguments) throws Exception {
        if (arguments.length == 2 && "reclaim".equals(arguments[0])) {
            try { DevSerialWorkbenchBoundary.claim(Paths.get(arguments[1])); }
            catch (IOException expected) { return; }
            throw new AssertionError("新进程不能再次获得已经持久记录的准备许可");
        }
        Path root = Files.createTempDirectory(Paths.get("build"), "serial-boundary-tests-").toRealPath();
        try {
            Path instance = fresh(root);
            Files.createDirectories(instance.resolve("saves/NEI"));
            DevSerialWorkbenchBoundary.claim(instance);
            Path marker = instance.resolve(ATTEMPTED);
            check(Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS), "成功返回前必须持久记录尝试");
            byte[] original = Files.readAllBytes(marker);
            reject(instance, false, "同进程第二次拒绝");
            check(java.util.Arrays.equals(original, Files.readAllBytes(marker)), "第二次不得覆盖原尝试事实");
            crossProcessReject(instance);

            instance = fresh(root);
            write(instance.resolve(BOUNDARY), "serial-workbench-fixture-v1\nWalkingWorkbench\n81\n");
            reject(instance, true, "已失效81圆石边界不能授权新控制器材料");

            instance = fresh(root);
            Files.delete(instance.resolve(BOUNDARY));
            reject(instance, true, "未事先保存边界不得准备");
            instance = fresh(root);
            write(instance.resolve(BOUNDARY), "serial-controller-workbench-fixture-v1\nWalkingWorkbench\n18\n");
            reject(instance, true, "错误材料数量边界拒绝");
            instance = fresh(root);
            write(instance.resolve(BOUNDARY), "serial-controller-workbench-fixture-v1\nOtherWorld\n17\n");
            reject(instance, true, "错误世界边界拒绝");
            instance = fresh(root);
            write(instance.resolve(".gtnhwalking-test-instance"), "untrusted-test-instance");
            reject(instance, true, "错误隔离实例标记拒绝");
            instance = fresh(root);
            Files.delete(instance.resolve(".gtnhwalking-test-instance"));
            reject(instance, true, "缺隔离标记拒绝");

            instance = fresh(root);
            Path wal = instance.resolve("saves/WalkingWorkbench/data/gtnhwalking/task-runtime.json");
            Files.createDirectories(wal.getParent());
            write(wal, "not-json");
            reject(instance, true, "畸形旧WAL同样拒绝，不解析后当无任务");
            instance = fresh(root);
            Files.createDirectories(instance.resolve("saves/WalkingWorkbench/data/gtnhwalking/task-runtime.json"));
            reject(instance, true, "目录占据WAL路径同样拒绝");
            instance = fresh(root);
            Files.createDirectories(instance.resolve("saves/OtherWorld"));
            write(instance.resolve("saves/OtherWorld/level.dat"), "old-world");
            reject(instance, true, "同实例含其它真实世界拒绝");
            instance = fresh(root);
            Files.delete(instance.resolve("saves/WalkingWorkbench/level.dat"));
            reject(instance, true, "未创建专用世界拒绝");
            instance = fresh(root);
            Files.delete(instance.resolve("saves/WalkingWorkbench/level.dat"));
            Files.delete(instance.resolve("saves/WalkingWorkbench"));
            reject(instance, true, "缺少专用世界目录拒绝");
            instance = fresh(root);
            Files.createDirectory(instance.resolve(ATTEMPTED));
            reject(instance, false, "已有尝试路径即使为目录也不覆盖");
            check(Files.isDirectory(instance.resolve(ATTEMPTED)), "既有尝试目录保留");

            Path wrongName = root.resolve("ordinary-instance");
            Files.createDirectories(wrongName);
            write(wrongName.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1");
            write(wrongName.resolve(BOUNDARY), boundary());
            Files.createDirectories(wrongName.resolve("saves/WalkingWorkbench"));
            write(wrongName.resolve("saves/WalkingWorkbench/level.dat"), "new-world");
            reject(wrongName, true, "非test-instance前缀拒绝");
            symbolicLinks(root);
            System.out.println("DevSerialWorkbenchBoundaryTest: " + checks + " checks passed");
        } finally { cleanup(root); }
    }

    private static void crossProcessReject(Path instance) throws Exception {
        Path java = Paths.get(System.getProperty("java.home"), "bin", "java.exe");
        if (!Files.isRegularFile(java)) { java = Paths.get(System.getProperty("java.home"), "bin", "java"); }
        Process child = new ProcessBuilder(java.toString(), "-ea", "-cp", System.getProperty("java.class.path"),
                DevSerialWorkbenchBoundaryTest.class.getName(), "reclaim", instance.toString())
                .redirectErrorStream(true).inheritIO().start();
        boolean done = child.waitFor(10, TimeUnit.SECONDS);
        if (!done) { child.destroyForcibly(); }
        check(done && child.exitValue() == 0, "新JVM也必须拒绝已尝试实例");
    }

    private static void symbolicLinks(Path root) throws Exception {
        Path instance = fresh(root);
        Path outside = root.resolve("outside-world");
        Files.createDirectory(outside);
        write(outside.resolve("level.dat"), "outside");
        Path world = instance.resolve("saves/WalkingWorkbench");
        Files.delete(world.resolve("level.dat"));
        Files.delete(world);
        try { Files.createSymbolicLink(world, outside); }
        catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
            System.out.println("DevSerialWorkbenchBoundaryTest: symbolic-link checks not run (host cannot create links)");
            return;
        }
        reject(instance, true, "专用世界符号链接拒绝");
        instance = fresh(root);
        Path wal = instance.resolve("saves/WalkingWorkbench/data/gtnhwalking/task-runtime.json");
        Files.createDirectories(wal.getParent());
        Files.createSymbolicLink(wal, root.resolve("missing-wal-target"));
        reject(instance, true, "悬空WAL链接仍视为旧任务路径并拒绝");
    }

    private static Path fresh(Path root) throws IOException {
        Path instance = Files.createDirectory(root.resolve("test-instance-" + (++cases)));
        write(instance.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1\n");
        write(instance.resolve(BOUNDARY), boundary());
        Files.createDirectories(instance.resolve("saves/WalkingWorkbench"));
        write(instance.resolve("saves/WalkingWorkbench/level.dat"), "new-world");
        return instance;
    }

    private static String boundary() { return "serial-controller-workbench-fixture-v1\nWalkingWorkbench\n17\n"; }

    private static void write(Path path, String text) throws IOException {
        Files.write(path, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void reject(Path instance, boolean noMarker, String reason) throws Exception {
        try { DevSerialWorkbenchBoundary.claim(instance); throw new AssertionError(reason); }
        catch (IOException expected) { checks++; }
        if (noMarker) {
            check(!Files.exists(instance.resolve(ATTEMPTED), LinkOption.NOFOLLOW_LINKS), "拒绝前置条件不能创建尝试标记：" + reason);
        }
    }

    private static void check(boolean value, String reason) {
        if (!value) { throw new AssertionError(reason); }
        checks++;
    }

    private static void cleanup(Path root) throws IOException {
        // 只清理由本测试创建的临时根目录，深度有限，且不跟随任何符号链接。
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> entries = Files.walk(root, 8)) { entries.forEach(paths::add); }
        Collections.reverse(paths);
        for (Path path : paths) {
            if (!path.toAbsolutePath().normalize().startsWith(root)) { throw new IOException("测试清理路径越界"); }
            Files.delete(path);
        }
    }
}
