package org.betterautosteve.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** 文件边界契约测试；测试根目录不含游戏或任何既有玩家存档。 */
public final class DevFurnaceBoundaryTest {
    private static final String BOUNDARY = ".gtnhwalking-empty-furnace-boundary";
    private static final String ATTEMPTED = ".gtnhwalking-empty-furnace-attempted";
    private static int checks;
    private static int cases;

    private DevFurnaceBoundaryTest() {}

    public static void main(String[] arguments) throws Exception {
        if (arguments.length == 2 && "reclaim".equals(arguments[0])) {
            try { DevFurnaceBoundary.claim(Paths.get(arguments[1])); }
            catch (IOException expected) { return; }
            throw new AssertionError("重启后的新进程不能再次准备空炉");
        }
        Path root = Files.createTempDirectory(Paths.get("build"), "furnace-boundary-tests-").toRealPath();
        try {
            Path instance = fresh(root);
            rejectObservation(instance, "未尝试过准备的场景不能观察");
            check(!Files.exists(instance.resolve(ATTEMPTED)), "观察不创建准备标记");
            Files.createDirectories(instance.resolve("saves/NEI"));
            DevFurnaceBoundary.claim(instance);
            Path marker = instance.resolve(ATTEMPTED);
            check(Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS), "claim返回前持久标记必须存在");
            check(new String(Files.readAllBytes(marker), StandardCharsets.UTF_8).equals("empty-furnace-attempted-v1\n"), "持久标记保留明确场景版本");
            byte[] original = Files.readAllBytes(marker);
            long modified = Files.getLastModifiedTime(marker).toMillis();
            DevFurnaceBoundary.validateObservation(instance);
            DevFurnaceBoundary.validateObservation(instance);
            check(Arrays.equals(original, Files.readAllBytes(marker)) && modified == Files.getLastModifiedTime(marker).toMillis(), "重复只读观察不覆盖或重写标记");
            rejectClaim(instance, false, "第二次claim不能授权再放空炉");
            check(Arrays.equals(original, Files.readAllBytes(marker)), "重claim不能覆盖持久尝试事实");
            crossProcessReject(instance);

            instance = fresh(root);
            Files.delete(instance.resolve(BOUNDARY));
            rejectClaim(instance, true, "缺少边界拒绝");
            instance = fresh(root);
            write(instance.resolve(BOUNDARY), "empty-furnace-observation-v1\nWalkingFurnace\n1\n");
            rejectClaim(instance, true, "含材料的边界不能授权空炉");
            instance = fresh(root);
            write(instance.resolve(BOUNDARY), "empty-furnace-observation-v1\nWalkingWorkbench\n0\n");
            rejectClaim(instance, true, "旧工作台世界不能冒充空炉场景");
            instance = fresh(root);
            write(instance.resolve(BOUNDARY), "empty-furnace-observation-v1\nWalkingFurnace\n0\nextra");
            rejectClaim(instance, true, "边界附加内容拒绝");
            instance = fresh(root);
            byte[] oversized = new byte[129];
            Arrays.fill(oversized, (byte) 'a');
            Files.write(instance.resolve(BOUNDARY), oversized);
            rejectClaim(instance, true, "过长边界拒绝");
            instance = fresh(root);
            write(instance.resolve(".gtnhwalking-test-instance"), "ordinary-instance");
            rejectClaim(instance, true, "隔离标记不符拒绝");
            instance = fresh(root);
            Files.delete(instance.resolve(".gtnhwalking-test-instance"));
            rejectClaim(instance, true, "缺隔离标记拒绝");
            instance = fresh(root);
            Files.delete(instance.resolve("saves/WalkingFurnace/level.dat"));
            rejectClaim(instance, true, "尚未保存世界拒绝");
            instance = fresh(root);
            Files.delete(instance.resolve("saves/WalkingFurnace/level.dat"));
            Files.createDirectory(instance.resolve("saves/WalkingFurnace/level.dat"));
            rejectClaim(instance, true, "目录不能冒充已保存level.dat");

            for (boolean directory : new boolean[] {false, true}) {
                instance = fresh(root);
                Path wal = instance.resolve("saves/WalkingFurnace/data/gtnhwalking/task-runtime.json");
                Files.createDirectories(wal.getParent());
                if (directory) { Files.createDirectory(wal); } else { write(wal, "malformed-json"); }
                rejectClaim(instance, true, "任何旧WAL路径均拒绝，不解析");
                write(instance.resolve(ATTEMPTED), "empty-furnace-attempted-v1\n");
                rejectObservation(instance, "已存在标记也不能绕过新出现的WAL");
            }
            instance = fresh(root);
            Files.createDirectories(instance.resolve("saves/OldWorld"));
            write(instance.resolve("saves/OldWorld/level.dat"), "old-world");
            rejectClaim(instance, true, "另一真实世界拒绝");
            instance = fresh(root);
            Files.createDirectories(instance.resolve("saves/OldWorld"));
            write(instance.resolve("saves/OldWorld/level.dat_old"), "old-world-backup");
            rejectClaim(instance, true, "另一世界的备份同样拒绝");
            instance = fresh(root);
            Path hiddenWal = instance.resolve("saves/Unknown/data/gtnhwalking/task-runtime.json");
            Files.createDirectories(hiddenWal.getParent());
            write(hiddenWal, "old-wal-without-level");
            rejectClaim(instance, true, "其它存档目录中的WAL同样拒绝");
            instance = fresh(root);
            for (int index = 0; index < 17; index++) { Files.createDirectory(instance.resolve("saves/unknown-" + index)); }
            rejectClaim(instance, true, "存档目录扫描有界");
            instance = fresh(root);
            Files.createDirectory(instance.resolve(ATTEMPTED));
            rejectClaim(instance, false, "既有尝试目录不覆盖");
            rejectObservation(instance, "尝试目录不能授权只读观察");
            instance = fresh(root);
            write(instance.resolve(ATTEMPTED), "interrupted");
            rejectClaim(instance, false, "部分写入事实不能重claim");
            rejectObservation(instance, "部分写入不能授权观察");
            check(new String(Files.readAllBytes(instance.resolve(ATTEMPTED)), StandardCharsets.UTF_8).equals("interrupted"), "失败后保留不完整的真实尝试文件");

            Path wrongName = root.resolve("ordinary-instance");
            Files.move(fresh(root), wrongName);
            rejectClaim(wrongName, true, "非隔离实例命名拒绝");
            symbolicLinks(root);
            System.out.println("DevFurnaceBoundaryTest: " + checks + " checks passed");
        } finally { cleanup(root); }
    }

    private static void symbolicLinks(Path root) throws Exception {
        Path instance = fresh(root);
        Path outside = Files.createDirectory(root.resolve("outside-world"));
        write(outside.resolve("level.dat"), "outside");
        Path world = instance.resolve("saves/WalkingFurnace");
        Files.delete(world.resolve("level.dat"));
        Files.delete(world);
        try { Files.createSymbolicLink(world, outside); }
        catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
            System.out.println("DevFurnaceBoundaryTest: symbolic-link checks not run (host cannot create links)");
            return;
        }
        rejectClaim(instance, true, "链接世界拒绝");
        instance = fresh(root);
        Path wal = instance.resolve("saves/WalkingFurnace/data/gtnhwalking/task-runtime.json");
        Files.createDirectories(wal.getParent());
        Files.createSymbolicLink(wal, root.resolve("missing-wal-target"));
        rejectClaim(instance, true, "悬空WAL链接不视为无WAL");
        instance = fresh(root);
        Files.createSymbolicLink(instance.resolve(ATTEMPTED), root.resolve("missing-attempt-target"));
        rejectClaim(instance, false, "悬空尝试链接不覆盖");
        rejectObservation(instance, "尝试链接拒绝");
    }

    private static void crossProcessReject(Path instance) throws Exception {
        Path java = Paths.get(System.getProperty("java.home"), "bin", "java.exe");
        if (!Files.isRegularFile(java)) { java = Paths.get(System.getProperty("java.home"), "bin", "java"); }
        Process child = new ProcessBuilder(java.toString(), "-ea", "-cp", System.getProperty("java.class.path"),
                DevFurnaceBoundaryTest.class.getName(), "reclaim", instance.toString()).redirectErrorStream(true).inheritIO().start();
        boolean done = child.waitFor(10, TimeUnit.SECONDS);
        if (!done) { child.destroyForcibly(); }
        check(done && child.exitValue() == 0, "新JVM也必须拒绝持久尝试过的空炉场景");
    }

    private static Path fresh(Path root) throws IOException {
        Path instance = Files.createDirectory(root.resolve("test-instance-" + (++cases)));
        write(instance.resolve(".gtnhwalking-test-instance"), "isolated-test-instance-v1\n");
        write(instance.resolve(BOUNDARY), "empty-furnace-observation-v1\nWalkingFurnace\n0\n");
        Files.createDirectories(instance.resolve("saves/WalkingFurnace"));
        write(instance.resolve("saves/WalkingFurnace/level.dat"), "new-world");
        return instance;
    }

    private static void rejectClaim(Path instance, boolean noMarker, String reason) throws Exception {
        try { DevFurnaceBoundary.claim(instance); throw new AssertionError(reason); }
        catch (IOException expected) { checks++; }
        if (noMarker) { check(!Files.exists(instance.resolve(ATTEMPTED), LinkOption.NOFOLLOW_LINKS), "拒绝前置条件不消费尝试：" + reason); }
    }

    private static void rejectObservation(Path instance, String reason) throws Exception {
        try { DevFurnaceBoundary.validateObservation(instance); throw new AssertionError(reason); }
        catch (IOException expected) { checks++; }
    }

    private static void write(Path path, String text) throws IOException { Files.write(path, text.getBytes(StandardCharsets.UTF_8)); }

    private static void check(boolean value, String reason) {
        if (!value) { throw new AssertionError(reason); }
        checks++;
    }

    private static void cleanup(Path root) throws IOException {
        // 只清理本测试独占创建的根目录，深度有限，不跟随链接。
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> entries = Files.walk(root, 8)) { entries.forEach(paths::add); }
        Collections.reverse(paths);
        for (Path path : paths) {
            if (!path.toAbsolutePath().normalize().startsWith(root)) { throw new IOException("测试清理路径越界"); }
            Files.delete(path);
        }
    }
}
