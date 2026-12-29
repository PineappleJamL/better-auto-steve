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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 只读写本入口新建的临时文件，不打开游戏实例、桥或真实存档。 */
public final class DevFurnaceChainFixtureBoundaryTest {
    private static final String ATTEMPT = ".gtnhwalking-furnace-chain-fixture-attempted";
    private static final String[] MARKERS = {".gtnhwalking-test-instance", ".gtnhwalking-furnace-chain-boundary",
        ".gtnhwalking-furnace-chain-tree-attempted-1", ".gtnhwalking-furnace-chain-tree-attempted-2", ".gtnhwalking-furnace-chain-tree-merged"};
    private static final String[] CONTENTS = {"isolated-test-instance-v1\n", "furnace-chain-native-tree-v1\nWalkingFurnaceChain\n",
        "furnace-chain-native-tree-attempted-v1\n1\n", "furnace-chain-native-tree-attempted-v1\n2\n", "furnace-chain-native-tree-merged-v1\n"};
    private static int checks, cases;
    private static Path root;
    private DevFurnaceChainFixtureBoundaryTest() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "reclaim".equals(args[0])) {
            try { DevFurnaceChainFixtureBoundary.claim(Paths.get(args[1])); }
            catch (IOException expected) { return; }
            throw new AssertionError("新进程不能重复取得初始夹具许可");
        }
        root = Files.createTempDirectory(Paths.get("build"), "chain-fixture-boundary-tests-").toRealPath();
        Path instance = fresh();
        byte[][] originals = markerBytes(instance);
        DevFurnaceChainFixtureBoundary.claim(instance);
        Path attempted = instance.resolve(ATTEMPT);
        check(new String(Files.readAllBytes(attempted), StandardCharsets.UTF_8).equals("furnace-chain-fixture-attempted-v1\n"), "成功返回前必须先保留精确一次性尝试");
        byte[] attemptBytes = Files.readAllBytes(attempted);
        long modified = Files.getLastModifiedTime(attempted).toMillis();
        reject(instance, "重复准备不得取得第二份许可");
        check(Arrays.equals(attemptBytes, Files.readAllBytes(attempted)) && modified == Files.getLastModifiedTime(attempted).toMillis(), "重复调用不覆盖尝试文件");
        crossProcessReject(instance);
        checkMarkers(instance, originals);
        for (String value : new String[] {"partial", "", "furnace-chain-fixture-attempted-v1\n"}) {
            instance = fresh(); write(instance.resolve(ATTEMPT), value); reject(instance, "任何既有尝试都拒绝重发");
            check(new String(Files.readAllBytes(instance.resolve(ATTEMPT)), StandardCharsets.UTF_8).equals(value), "原部分尝试字节保持");
        }
        instance = fresh(); Files.createDirectory(instance.resolve(ATTEMPT)); reject(instance, "尝试目录不能覆盖成文件");
        for (int index = 0; index < MARKERS.length; index++) {
            instance = fresh(); Files.delete(instance.resolve(MARKERS[index])); rejectWithoutAttempt(instance, "缺少前置标记拒绝" + index);
            instance = fresh(); write(instance.resolve(MARKERS[index]), "wrong"); rejectWithoutAttempt(instance, "前置标记内容不符拒绝" + index);
        }
        instance = fresh(); Files.write(instance.resolve(MARKERS[1]), new byte[129]); rejectWithoutAttempt(instance, "前置文本读取有界");
        for (String old : new String[] {".gtnhwalking-furnace-tree-boundary", ".gtnhwalking-furnace-material-attempted",
                ".gtnhwalking-empty-furnace-attempted", ".gtnhwalking-unknown-marker", "native-start-attempted.json"}) {
            instance = fresh(); write(instance.resolve(old), "old"); rejectWithoutAttempt(instance, "其它场景标记不继承权限：" + old);
        }
        for (String folder : new String[] {"WalkingFurnaceChain", "NEI", "Unknown"}) {
            for (boolean directory : new boolean[] {false, true}) {
                instance = fresh(); Path wal = instance.resolve("saves/" + folder + "/data/gtnhwalking/task-runtime.json");
                Files.createDirectories(wal.getParent());
                if (directory) { Files.createDirectory(wal); } else { write(wal, "unknown"); }
                rejectWithoutAttempt(instance, "任何存档子目录的WAL路径拒绝");
            }
        }
        for (String name : new String[] {"level.dat", "level.dat_old"}) {
            instance = fresh(); Path other = Files.createDirectories(instance.resolve("saves/Other")); write(other.resolve(name), "old");
            rejectWithoutAttempt(instance, "其它世界及旧存档拒绝");
        }
        instance = fresh(); Files.delete(instance.resolve("saves/WalkingFurnaceChain/level.dat")); rejectWithoutAttempt(instance, "世界尚未保存拒绝");
        instance = fresh(); Files.delete(instance.resolve("saves/WalkingFurnaceChain/level.dat")); Files.createDirectory(instance.resolve("saves/WalkingFurnaceChain/level.dat"));
        rejectWithoutAttempt(instance, "世界文件不能是目录");
        for (String malformed : new String[] {"data", "data/gtnhwalking"}) {
            instance = fresh(); Path path = instance.resolve("saves/WalkingFurnaceChain/" + malformed); Files.createDirectories(path.getParent()); write(path, "wrong");
            rejectWithoutAttempt(instance, "WAL父路径形状错误拒绝");
        }
        instance = fresh(); for (int index = 0; index < 17; index++) { Files.createDirectories(instance.resolve("saves/extra-" + index)); }
        rejectWithoutAttempt(instance, "存档目录枚举有界");
        instance = fresh(); for (int index = 0; index < 129; index++) { write(instance.resolve("ordinary-" + index), "x"); }
        rejectWithoutAttempt(instance, "实例根目录枚举有界");
        instance = fresh(); Path renamed = instance.resolveSibling("test-instance-4580fd3b"); Files.move(instance, renamed);
        rejectWithoutAttempt(renamed, "封存实例名拒绝");
        try { DevFurnaceChainFixtureBoundary.claim(null); throw new AssertionError("空路径必须拒绝"); } catch (IOException expected) { checks++; }
        unknownAttributes(); concurrentOnce(); symbolicLinks();
        System.out.println("DevFurnaceChainFixtureBoundaryTest: " + checks + " checks passed");
    }

    private static void unknownAttributes() throws Exception {
        for (String relative : new String[] {".gtnhwalking-furnace-chain-fixture-attempted", ".gtnhwalking-furnace-chain-tree-merged",
                "saves/NEI/level.dat", "saves/WalkingFurnaceChain/data", "saves/WalkingFurnaceChain/data/gtnhwalking/task-runtime.json"}) {
            final Path instance = fresh(); final Path denied = instance.resolve(relative);
            try {
                DevFurnaceChainFixtureBoundary.claim(instance, new DevFurnaceChainFixtureBoundary.AttributeAccess() {
                    @Override public BasicFileAttributes read(Path path) throws IOException {
                        if (path.equals(denied)) { throw new AccessDeniedException(path.toString()); }
                        return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    }
                }); throw new AssertionError("未知属性不能视为缺失：" + relative);
            } catch (IOException expected) { checks++; }
            check(!Files.exists(instance.resolve(ATTEMPT), LinkOption.NOFOLLOW_LINKS), "未知属性拒绝之前不创建尝试");
        }
    }
    private static void concurrentOnce() throws Exception {
        final Path instance = fresh(); final CountDownLatch ready = new CountDownLatch(8), start = new CountDownLatch(1);
        final AtomicInteger successes = new AtomicInteger(); final List<Throwable> unexpected = java.util.Collections.synchronizedList(new ArrayList<Throwable>());
        List<Thread> threads = new ArrayList<Thread>();
        for (int index = 0; index < 8; index++) {
            Thread thread = new Thread(new Runnable() {
                @Override public void run() {
                    ready.countDown();
                    try { start.await(); DevFurnaceChainFixtureBoundary.claim(instance); successes.incrementAndGet(); }
                    catch (IOException expected) { /* 竞争失败保留获胜者的尝试文件。 */ }
                    catch (Throwable failure) { unexpected.add(failure); }
                }
            }, "chain-fixture-claim-test"); threads.add(thread); thread.start();
        }
        check(ready.await(5, TimeUnit.SECONDS), "竞争线程按期就绪"); start.countDown(); for (Thread thread : threads) { thread.join(5000); check(!thread.isAlive(), "竞争线程有界结束"); }
        check(unexpected.isEmpty() && successes.get() == 1, "CREATE_NEW竞争只允许一个调用成功");
        check(new String(Files.readAllBytes(instance.resolve(ATTEMPT)), StandardCharsets.UTF_8).equals("furnace-chain-fixture-attempted-v1\n"), "竞争后精确标记保持");
    }
    private static void crossProcessReject(Path instance) throws Exception {
        String executable = Paths.get(System.getProperty("java.home"), "bin", "java.exe").toString();
        Process process = new ProcessBuilder(executable, "-ea", "-cp", System.getProperty("java.class.path"),
                DevFurnaceChainFixtureBoundaryTest.class.getName(), "reclaim", instance.toString()).redirectErrorStream(true).start();
        boolean finished = process.waitFor(5, TimeUnit.SECONDS);
        if (!finished) { process.destroyForcibly(); }
        check(finished && process.exitValue() == 0, "新进程同样拒绝已落盘尝试");
    }
    private static void symbolicLinks() throws Exception {
        Path instance = fresh(), outside = Files.createDirectory(root.resolve("outside")), link = root.resolve("test-instance-e9384149");
        try { Files.createSymbolicLink(link, instance); }
        catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
            System.out.println("DevFurnaceChainFixtureBoundaryTest: symbolic-link checks not run (host cannot create links)"); return;
        }
        rejectWithoutAttempt(link, "链接实例拒绝");
        instance = fresh(); Path world = instance.resolve("saves/WalkingFurnaceChain");
        Files.delete(world.resolve("level.dat")); Files.delete(world); write(outside.resolve("level.dat"), "outside"); Files.createSymbolicLink(world, outside);
        rejectWithoutAttempt(instance, "链接世界拒绝");
        instance = fresh(); Files.delete(instance.resolve(MARKERS[4])); Files.createSymbolicLink(instance.resolve(MARKERS[4]), outside.resolve("level.dat"));
        rejectWithoutAttempt(instance, "链接前置边界拒绝");
        instance = fresh(); Files.createSymbolicLink(instance.resolve(ATTEMPT), root.resolve("absent")); reject(instance, "悬空尝试链接拒绝");
        instance = fresh(); Path wal = instance.resolve("saves/NEI/data/gtnhwalking/task-runtime.json"); Files.createDirectories(wal.getParent()); Files.createSymbolicLink(wal, root.resolve("absent-wal"));
        rejectWithoutAttempt(instance, "悬空WAL链接拒绝");
    }
    private static Path fresh() throws IOException {
        Path path = Files.createDirectories(root.resolve("case-" + (++cases)).resolve("test-instance-e9384149"));
        Files.createDirectories(path.resolve("saves/WalkingFurnaceChain")); Files.createDirectories(path.resolve("saves/NEI"));
        write(path.resolve("saves/WalkingFurnaceChain/level.dat"), "new-world");
        for (int index = 0; index < MARKERS.length; index++) { write(path.resolve(MARKERS[index]), CONTENTS[index]); }
        return path;
    }
    private static byte[][] markerBytes(Path instance) throws IOException {
        byte[][] result = new byte[MARKERS.length][]; for (int index = 0; index < MARKERS.length; index++) { result[index] = Files.readAllBytes(instance.resolve(MARKERS[index])); } return result;
    }
    private static void checkMarkers(Path instance, byte[][] expected) throws IOException {
        for (int index = 0; index < MARKERS.length; index++) { check(Arrays.equals(expected[index], Files.readAllBytes(instance.resolve(MARKERS[index]))), "前置成功标记字节不变"); }
    }
    private static void write(Path path, String value) throws IOException { Files.write(path, value.getBytes(StandardCharsets.UTF_8)); }
    private static void reject(Path instance, String reason) throws IOException {
        try { DevFurnaceChainFixtureBoundary.claim(instance); throw new AssertionError(reason); } catch (IOException expected) { checks++; }
    }
    private static void rejectWithoutAttempt(Path instance, String reason) throws IOException {
        reject(instance, reason); check(!Files.exists(instance.resolve(ATTEMPT), LinkOption.NOFOLLOW_LINKS), "拒绝时未创建新尝试：" + reason);
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
}
