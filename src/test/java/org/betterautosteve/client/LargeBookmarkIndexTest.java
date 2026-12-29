package org.betterautosteve.client;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

/** 跨页登记、异步合并、复制、重载和锚点变化都经过实际存档索引。 */
public final class LargeBookmarkIndexTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory(Paths.get("build"), "large-bookmarks-");
        Path copy = Files.createDirectory(dir.resolve("copy"));
        File book = dir.resolve("烘焙书签.ini").toFile();
        Object pages = new Object(), config = new Object();
        List<NeiBookmarkGroups.Group> live = groups();
        List<String> scopes = new ArrayList<>();
        List<Runnable> pending = new ArrayList<>();
        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        identity.bind(SaveBookmarkIndex.load(dir), pending::add);
        identity.refresh(pages, config, book, live);
        long start = System.nanoTime();
        for (NeiBookmarkGroups.Group group : live) { scopes.add(identity.enroll(group)); }
        long enrolled = System.nanoTime() - start;
        check(new HashSet<>(scopes).size() == live.size(), "跨页登记身份必须唯一");
        check(pending.size() == 1, "连续登记应合并待写入索引");
        pending.remove(0).run();
        identity.checkStorage();
        long size = Files.size(dir.resolve("bookmark-index.json"));
        check(size > 65535, "必须跨过旧文件长度限制");
        identity.refresh(pages, config, book, live);
        check(pending.isEmpty(), "同一批原生组重排不应重写索引");
        SaveBookmarkIndex.copy(dir, copy);
        identity.bind(SaveBookmarkIndex.load(copy), Runnable::run);
        List<NeiBookmarkGroups.Group> restored = groups();
        identity.refresh(pages, config, book, restored);
        for (int i = 0; i < restored.size(); i++) {
            check(scopes.get(i).equals(identity.scope(restored.get(i).nativeGroup)), "复制后身份错位 " + i);
        }
        NeiBookmarkGroups.Group last = restored.remove(restored.size() - 1);
        identity.refresh(pages, config, book, restored);
        check(identity.scope(last.nativeGroup) == null, "删除后旧身份不再可用");
        identity.bind(SaveBookmarkIndex.load(copy), command -> { throw new RejectedExecutionException(); });
        identity.refresh(pages, config, book, restored);
        restored.add(last);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                identity.refresh(pages, config, book, restored);
                throw new AssertionError("未写入的书签变更不能命中刷新缓存");
            } catch (RejectedExecutionException expected) {
                check(identity.scope(last.nativeGroup) == null, "恢复已删除的位置不能借用旧身份");
            }
        }
        Path fresh = Files.createDirectory(dir.resolve("fresh"));
        identity.bind(SaveBookmarkIndex.load(fresh), command -> { throw new RejectedExecutionException(); });
        identity.refresh(pages, config, book, restored);
        try {
            identity.enroll(last);
            throw new AssertionError("队列拒绝不能视为登记成功");
        } catch (RejectedExecutionException expected) {
            check(identity.scope(last.nativeGroup) == null, "写入未受理时不能泄露新身份");
        }
        // 旧 NEI.dat 仍使用单个 writeUTF，不能让超限内容损坏原生配置。
        NeiBookmarkGroups legacy = new NeiBookmarkGroups();
        NeiBookmarkGroupsTest.Config nbt = new NeiBookmarkGroupsTest.Config();
        File longName = new File(String.join("", Collections.nCopies(22000, "组")));
        legacy.refresh(pages, nbt, longName, Collections.singletonList(last));
        try {
            legacy.enroll(last);
            throw new AssertionError("原生 NBT 单字符串超限未被拦截");
        } catch (ReflectiveOperationException expected) {
            check(legacy.scope(last.nativeGroup) == null && nbt.getString("gtnhwalkingBookmarkGroups").isEmpty(),
                    "原生 NBT 拒绝后不应发布无效身份或写入原生配置");
        }
        System.out.println("LargeBookmarkIndexTest groups=" + scopes.size() + " bytes=" + size
                + " enrollMs=" + enrolled / 1_000_000.0);
    }

    private static List<NeiBookmarkGroups.Group> groups() {
        List<NeiBookmarkGroups.Group> live = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            String key = NeiBookmarkGroups.digest(Collections.singletonList("output-" + i));
            live.add(new NeiBookmarkGroups.Group(new Object(), i / 100, i % 100 + 1, key, key,
                    Collections.singletonList(new Object())));
        }
        return live;
    }

    private static void check(boolean valid, String reason) {
        if (!valid) { throw new AssertionError(reason); }
    }
}
