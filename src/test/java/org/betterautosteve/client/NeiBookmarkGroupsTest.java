package org.betterautosteve.client;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class NeiBookmarkGroupsTest {
    private static final File BOOK = new File("bookmarks.ini");
    private static int checks;

    public static void main(String[] args) throws Exception {
        Object pages = new Object(), nativeGroup = new Object(), originalOutput = new Object();
        Config config = new Config();
        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        NeiBookmarkGroups.Group original = group(nativeGroup, 1, 20, "original", originalOutput);
        identity.refresh(pages, config, BOOK, list(original));
        check(identity.legacyEligible(original), "启动时已存在且唯一的原树可以认领");
        String scope = identity.enroll(original);
        check(scope.equals(identity.supplyScope(pages,BOOK,nativeGroup,Collections.singletonList(originalOutput))),
                "确认原结果锚点仍在才允许核实补料");
        check(identity.supplyScope(pages,BOOK,nativeGroup,Collections.singletonList(new Object()))==null,
                "浏览中未刷新时普通组清空重建也不能沿用旧权限");
        saveLocalIndex(config,scope);

        NeiBookmarkGroups.Group edited = group(nativeGroup, 1, 20, "edited", originalOutput);
        identity.refresh(pages, config, BOOK, list(edited));
        check(scope.equals(identity.scope(nativeGroup)), "修改配方保留原生组身份");
        NeiBookmarkGroups.Group moved = group(nativeGroup, 0, 1, "edited", originalOutput);
        identity.refresh(pages, config, BOOK, list(moved));
        check(scope.equals(identity.scope(nativeGroup)), "原生组跨页并重分配编号时保留身份");

        NeiBookmarkGroups restart = new NeiBookmarkGroups();
        Object restartPages = new Object();
        Object reloadedGroup = new Object();
        NeiBookmarkGroups.Group reloaded = group(reloadedGroup, 0, 1, "edited", new Object());
        restart.refresh(restartPages, config, BOOK, list(reloaded));
        check(scope.equals(restart.scope(reloadedGroup)), "正常重启时书签快照恢复组身份");
        java.util.Set<String> snapshot = restart.activeScopes();
        check(snapshot.contains(scope), "本轮可从仍存在的已配置组识别旧件");

        NeiBookmarkGroups.Group recreated = group(new Object(), 0, 1, "edited", new Object());
        restart.refresh(restartPages, config, BOOK, list(recreated));
        check(restart.scope(recreated.nativeGroup) == null && !restart.legacyEligible(recreated),
                "原位置同内容的新组不能得到旧身份或认领旧档");
        check(!scope.equals(restart.enroll(recreated)), "新组获得自己的身份");
        check(!restart.activeScopes().contains(scope) && snapshot.contains(scope), "删除重建不沿用旧许可，各轮快照独立");

        Object defaultObject = new Object(), defaultOutput = new Object(), defaultPages = new Object();
        Config defaultConfig = new Config();
        NeiBookmarkGroups defaultIdentity = new NeiBookmarkGroups();
        NeiBookmarkGroups.Group before = group(defaultObject, 0, 0, "default", defaultOutput);
        defaultIdentity.refresh(defaultPages, defaultConfig, BOOK, list(before));
        String defaultScope = defaultIdentity.enroll(before);
        NeiBookmarkGroups.Group withSibling = group(defaultObject, 0, 0, "new input", defaultOutput);
        defaultIdentity.refresh(defaultPages, defaultConfig, BOOK, list(withSibling));
        check(defaultScope.equals(defaultIdentity.scope(defaultObject)), "默认组保留原结果时可编辑分支");
        NeiBookmarkGroups.Group reset = group(defaultObject, 0, 0, "new input", new Object());
        defaultIdentity.refresh(defaultPages, defaultConfig, BOOK, list(reset));
        check(defaultIdentity.scope(defaultObject) == null, "默认组清空重建即使复用组对象也不能串绑");

        Config duplicateConfig = new Config();
        NeiBookmarkGroups duplicate = new NeiBookmarkGroups();
        Object duplicatePages = new Object();
        NeiBookmarkGroups.Group otherAmount = new NeiBookmarkGroups.Group(new Object(), 0, 4, "target twice",
                "original", Collections.singletonList(new Object()));
        duplicate.refresh(duplicatePages, duplicateConfig, BOOK, Arrays.asList(original, otherAmount));
        check(!duplicate.legacyEligible(original), "已存在同形组时不能猜旧路线归属");
        duplicate.refresh(duplicatePages, duplicateConfig, BOOK, list(otherAmount));
        check(!duplicate.legacyEligible(otherAmount), "删去原组后，另一数量的同形组也不能认领");

        Config changedConfig = new Config();
        NeiBookmarkGroups source = new NeiBookmarkGroups();
        source.refresh(new Object(), changedConfig, BOOK, list(original));
        source.enroll(original);
        String initialIndex = changedConfig.getString("gtnhwalkingBookmarkGroups");
        NeiBookmarkGroups differentBook = new NeiBookmarkGroups();
        differentBook.refresh(new Object(), changedConfig, BOOK, Arrays.asList(
                group(new Object(), 0, 3, "unexpected", new Object()), original));
        check(differentBook.scope(nativeGroup) == null, "重启后书签快照不符时不恢复位置对应");
        check(initialIndex.equals(changedConfig.getString("gtnhwalkingBookmarkGroups")),
                "无法确认时保留原索引证据");
        check(!differentBook.legacyEligible(original), "快照不符时也不能认领旧版路线");
        differentBook.enroll(original);
        check(initialIndex.equals(changedConfig.getString("gtnhwalkingBookmarkGroupsPrevious")),
                "新配置持久化前单独保留未能恢复的旧索引");
        sameShapeScopesSurviveRestart();
        identicalCopyCannotAbsorbScope();
        cloneRowsCannotReplaceOriginalRowsInPlace();
        legacyAmbiguitySurvivesRestart();
        defaultGroupCanResumeRegroupingAfterRestart();
        ambiguousDefaultGroupDoesNotResumeAfterRestart();
        System.out.println("NeiBookmarkGroupsTest: " + checks + " checks passed");
    }

    private static void sameShapeScopesSurviveRestart() throws Exception {
        Config config = new Config();
        NeiBookmarkGroups before = new NeiBookmarkGroups();
        NeiBookmarkGroups.Group first = group(new Object(), 0, 20, "same", new Object());
        NeiBookmarkGroups.Group second = group(new Object(), 1, 20, "same", new Object());
        NeiBookmarkGroups.Group copy = group(new Object(), 0, 21, "same", new Object());
        before.refresh(new Object(), config, BOOK, Arrays.asList(first, second, copy));
        String firstScope = before.enroll(first);
        String secondScope = before.enroll(second);
        NeiBookmarkGroups after = new NeiBookmarkGroups();
        NeiBookmarkGroups.Group reloadedFirst = group(new Object(), 0, 20, "same", new Object());
        NeiBookmarkGroups.Group reloadedSecond = group(new Object(), 1, 20, "same", new Object());
        NeiBookmarkGroups.Group reloadedCopy = group(new Object(), 0, 21, "same", new Object());
        after.refresh(new Object(), config, BOOK, Arrays.asList(reloadedSecond, reloadedCopy, reloadedFirst));
        check(firstScope.equals(after.scope(reloadedFirst.nativeGroup)) && secondScope.equals(after.scope(reloadedSecond.nativeGroup)),
                "两棵同形树重启仍分别读回原页组身份");
        check(after.scope(reloadedCopy.nativeGroup) == null, "同页另一组的未登记副本重启后仍无绑定");
    }

    private static void cloneRowsCannotReplaceOriginalRowsInPlace() throws Exception {
        Config config = new Config();
        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        Object pages = new Object(), owner = new Object(), result = new Object(), copy = new Object();
        NeiBookmarkGroups.Group original = group(owner, 0, 22, "same", result);
        identity.refresh(pages, config, BOOK, list(original));
        String scope = identity.enroll(original);
        identity.refresh(pages, config, BOOK, list(new NeiBookmarkGroups.Group(owner, 0, 22, "merged", "merged",
                Arrays.asList(result, copy), Arrays.asList("same", "same"))));
        check(scope.equals(identity.scope(owner)), "合并后仍有原结果时保留原身份");
        identity.refresh(pages, config, BOOK, list(group(owner, 0, 22, "same", copy)));
        check(identity.scope(owner) == null, "同一原生组仅剩副本行时撤销原身份");
    }

    private static void identicalCopyCannotAbsorbScope() throws Exception {
        Config config = new Config();
        Object pages = new Object(), firstObject = new Object(), copyObject = new Object();
        Object firstResult = new Object(), copyResult = new Object();
        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        NeiBookmarkGroups.Group first = group(firstObject, 0, 20, "same", firstResult);
        NeiBookmarkGroups.Group copy = group(copyObject, 0, 21, "same", copyResult);
        identity.refresh(pages, config, BOOK, Arrays.asList(first, copy));
        identity.enroll(first);
        NeiBookmarkGroups.Group combined = new NeiBookmarkGroups.Group(copyObject, 0, 21, "combined", "combined",
                Arrays.asList(firstResult, copyResult));
        identity.refresh(pages, config, BOOK, list(combined));
        check(identity.scope(copyObject) == null, "已存在的同形副本不能接管原组身份");
        identity.refresh(pages, config, BOOK, list(copy));
        check(identity.scope(copyObject) == null, "移除原生结果后副本仍无旧绑定");
    }

    private static void legacyAmbiguitySurvivesRestart() throws Exception {
        Config config = new Config();
        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        NeiBookmarkGroups.Group first = group(new Object(), 0, 20, "same", new Object());
        NeiBookmarkGroups.Group second = group(new Object(), 0, 21, "same", new Object());
        Object pages = new Object();
        identity.refresh(pages, config, BOOK, Arrays.asList(first, second));
        identity.refresh(pages, config, BOOK, list(second));
        NeiBookmarkGroups restarted = new NeiBookmarkGroups();
        NeiBookmarkGroups.Group remaining = group(new Object(), 0, 21, "same", new Object());
        restarted.refresh(new Object(), config, BOOK, list(remaining));
        check(!restarted.legacyEligible(remaining), "删掉同形树之一再重启，旧配置归属仍然不明");
    }

    private static void defaultGroupCanResumeRegroupingAfterRestart() throws Exception {
        Config config = new Config();
        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        Object pages = new Object(), result = new Object();
        NeiBookmarkGroups.Group first = group(new Object(), 0, 20, "same", result);
        identity.refresh(pages, config, BOOK, list(first));
        String scope = identity.enroll(first);
        NeiBookmarkGroups.Group ungrouped = group(new Object(), 0, 0, "same", result);
        identity.refresh(pages, config, BOOK, list(ungrouped));
        try {
            identity.enroll(ungrouped);
            throw new AssertionError("默认组不能二次认领暂存的已配置条目");
        } catch (ReflectiveOperationException expected) {
            check(identity.scope(ungrouped.nativeGroup) == null, "拒绝认领后默认组仍无路线");
        }
        NeiBookmarkGroups restarted = new NeiBookmarkGroups();
        Object restartedPages = new Object(), recoveredResult = new Object(), defaultObject = new Object();
        restarted.refresh(restartedPages, config, BOOK, list(group(defaultObject, 0, 0, "same", recoveredResult)));
        check(restarted.scope(defaultObject) == null, "重启后的默认组不能以原路线执行");
        Object regrouped = new Object();
        restarted.refresh(restartedPages, config, BOOK, list(group(regrouped, 0, 22, "same", recoveredResult)));
        check(scope.equals(restarted.scope(regrouped)), "重启后用相同结果重新分组可恢复原组身份");
    }

    private static void ambiguousDefaultGroupDoesNotResumeAfterRestart() throws Exception {
        Config config = new Config();
        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        Object pages = new Object(), firstResult = new Object(), secondResult = new Object();
        NeiBookmarkGroups.Group first = group(new Object(), 0, 20, "same", firstResult);
        NeiBookmarkGroups.Group second = group(new Object(), 0, 21, "same", secondResult);
        identity.refresh(pages, config, BOOK, Arrays.asList(first, second));
        identity.enroll(first);
        identity.enroll(second);
        Object defaultGroup = new Object();
        identity.refresh(pages, config, BOOK, list(new NeiBookmarkGroups.Group(defaultGroup, 0, 0, "ambiguous", "ambiguous",
                Arrays.asList(firstResult, secondResult), Arrays.asList("same", "same"))));
        NeiBookmarkGroups after = new NeiBookmarkGroups();
        Object reloadedFirst = new Object(), reloadedSecond = new Object(), afterPages = new Object();
        after.refresh(afterPages, config, BOOK, list(new NeiBookmarkGroups.Group(new Object(), 0, 0, "ambiguous", "ambiguous",
                Arrays.asList(reloadedFirst, reloadedSecond), Arrays.asList("same", "same"))));
        Object newGroup = new Object();
        after.refresh(afterPages, config, BOOK, list(group(newGroup, 0, 22, "same", reloadedFirst)));
        check(after.scope(newGroup) == null, "默认组中同形结果归属不明时停止跨重启继承");
    }

    private static void saveLocalIndex(Config legacy,String expected)throws Exception {
        java.nio.file.Path dir=java.nio.file.Files.createTempDirectory(java.nio.file.Paths.get("build"),"bookmark-local-");
        java.nio.file.Path first=java.nio.file.Files.createDirectory(dir.resolve("first"));
        java.nio.file.Path copy=java.nio.file.Files.createDirectory(dir.resolve("copy"));
        java.nio.file.Path fresh=java.nio.file.Files.createDirectory(dir.resolve("fresh"));
        java.nio.file.Files.write(first.resolve(".imported"),new byte[]{1});
        NeiBookmarkGroups identity=new NeiBookmarkGroups();
        Object pages=new Object(),nativeGroup=new Object();
        NeiBookmarkGroups.Group live=group(nativeGroup,1,20,"original",new Object());
        identity.bind(SaveBookmarkIndex.load(first),Runnable::run);
        identity.refresh(pages,legacy,BOOK,list(live));
        check(expected.equals(identity.scope(nativeGroup)),"旧档从原生索引认领既有书签组");
        SaveBookmarkIndex.copy(first,copy);
        Config empty=new Config();
        identity.bind(SaveBookmarkIndex.load(copy),Runnable::run);
        Object unrelated=new Object();
        NeiBookmarkGroups.Group added=group(unrelated,1,21,"unrelated",new Object());
        identity.refresh(pages,empty,new File("copy/bookmarks.ini"),Arrays.asList(live,added));
        check(expected.equals(identity.scope(nativeGroup)),"副本不依赖存档外的 NEI.dat 或原绝对路径");
        check(identity.scope(unrelated)==null,"副本新增无关书签组不能冒认旧路线");
        identity.bind(SaveBookmarkIndex.load(fresh),Runnable::run);
        identity.refresh(pages,legacy,BOOK,list(live));
        check(identity.scope(nativeGroup)==null,"新档不能复用同名旧档的书签组索引");
        String alternative=identity.enroll(live);
        check(!expected.equals(alternative),"新档独立认领");
        identity.bind(SaveBookmarkIndex.load(copy),Runnable::run);
        identity.refresh(pages,legacy,BOOK,list(live));
        check(expected.equals(identity.scope(nativeGroup)),"原生书签对象未变时切档也要重载存档索引");
        identity.bind(SaveBookmarkIndex.load(fresh),Runnable::run);
        identity.refresh(pages,empty,BOOK,list(live));
        check(alternative.equals(identity.scope(nativeGroup)),"切回后恢复新档自己的组");
        java.util.List<Runnable> delayed=new java.util.ArrayList<>();
        SaveBookmarkIndex old=SaveBookmarkIndex.load(fresh);
        old.save("stale",delayed::add);
        java.nio.file.Files.move(fresh,dir.resolve("retired"));
        java.nio.file.Files.createDirectory(fresh);
        SaveBookmarkIndex.load(fresh);
        delayed.get(0).run();
        check(!java.nio.file.Files.exists(fresh.resolve("bookmark-index.json")),"同一路径换档后拒绝原档的迟到索引");
        try{old.requireCurrent();throw new AssertionError("迟到的旧仓储写入未拦截");}
        catch(java.io.IOException expectedFailure){checks++;}
    }

    private static NeiBookmarkGroups.Group group(Object object, int page, int id, String digest, Object output) {
        return new NeiBookmarkGroups.Group(object, page, id, digest, digest, Collections.singletonList(output));
    }

    private static List<NeiBookmarkGroups.Group> list(NeiBookmarkGroups.Group group) {
        return Collections.singletonList(group);
    }

    private static void check(boolean result, String reason) {
        checks++;
        if (!result) { throw new AssertionError(reason); }
    }

    public static final class Config {
        private final java.util.Map<String, String> entries = new java.util.HashMap<>();
        public String getString(String key) { return entries.getOrDefault(key, ""); }
        public void setString(String key, String value) { entries.put(key, value); }
    }
}
