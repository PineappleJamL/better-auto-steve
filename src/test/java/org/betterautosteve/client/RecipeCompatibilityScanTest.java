package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.lang.reflect.InvocationTargetException;

public final class RecipeCompatibilityScanTest {
    private static int checks;

    public static void main(String[] arguments) throws Exception {
        slicesAndCompletes();
        cancellationIsTerminal();
        reportBackpressureKeepsRecord();
        incompleteRecipeKeyIndexBlocksUniquenessProof();
        failureDescriptionKeepsRootCause();
        recipeReportAllowsLargeRecipeStacks();
        neiClassesUseLaunchWrapperWithoutAnFmlContainer();
        brokenHandlerDoesNotHideOtherSources();
        factoryExpandsEmptyPrototype();
        gtCollectionsAreReadOnlyAndBounded();
        scanCommandIsDiscoverableWithoutTreeUi();
        oversizedEvidenceDoesNotStopScan();
        reportWritesTerminalSummary();
        writerFailureAfterScanCompletionIsObservable();
        clientReportsDelayedWriterFailure();
        failuresAreReported();
        System.out.println("RecipeCompatibilityScanTest: " + checks + " checks passed");
    }

    private static void slicesAndCompletes() throws Exception {
        FakeSource source = new FakeSource(5);
        FakeReport report = new FakeReport();
        RecipeCompatibilityScan scan = new RecipeCompatibilityScan(source, report, 2, Long.MAX_VALUE);
        check(scan.start(), "扫描只允许启动一次");
        check(scan.tick() == 2 && scan.scanned() == 2, "每帧受数量预算限制");
        check(scan.state() == RecipeCompatibilityScan.State.RUNNING, "未扫完保持运行");
        check(scan.tick() == 2 && scan.tick() == 1, "后续帧继续有限读取");
        check(scan.state() == RecipeCompatibilityScan.State.COMPLETE, "最后一条后完成");
        check(report.records.size() == 5 && "COMPLETE".equals(report.status), "报告含全部记录与完成状态");
        check(Long.valueOf(5).equals(report.categoryCounts.get("candidate"))
                && Long.valueOf(5).equals(report.supportCounts.get("SUPPORTED")), "摘要统计成功写入记录的分类和支持状态");
    }

    private static void cancellationIsTerminal() throws Exception {
        FakeSource source = new FakeSource(10);
        FakeReport report = new FakeReport();
        RecipeCompatibilityScan scan = new RecipeCompatibilityScan(source, report, 3, Long.MAX_VALUE);
        scan.start();scan.tick();scan.cancel();
        check(scan.tick() == 0 && scan.state() == RecipeCompatibilityScan.State.CANCELLED, "取消在下一帧终止");
        check(report.records.size() == 3 && "CANCELLED".equals(report.status), "取消报告保留已扫描记录和状态");
        check(!scan.start(), "终态不能复用旧扫描");
    }

    private static void failuresAreReported() throws Exception {
        FakeSource source = new FakeSource(2);source.failureAt = 1;
        FakeReport report = new FakeReport();
        RecipeCompatibilityScan scan = new RecipeCompatibilityScan(source, report, 4, Long.MAX_VALUE);
        scan.start();scan.tick();
        check(scan.state() == RecipeCompatibilityScan.State.FAILED, "来源错误进入失败终态");
        check("FAILED".equals(report.status) && report.error.contains("fixture failure"), "失败原因写入报告终态");
    }

    private static void reportBackpressureKeepsRecord() throws Exception {
        FakeSource source = new FakeSource(2);
        FakeReport report = new FakeReport();report.rejectNext = true;
        RecipeCompatibilityScan scan = new RecipeCompatibilityScan(source, report, 4, Long.MAX_VALUE);
        scan.start();
        check(scan.tick() == 0 && scan.scanned() == 0, "报告队列满时不丢记录且暂停扫描");
        check(scan.tick() == 2 && scan.state() == RecipeCompatibilityScan.State.COMPLETE, "队列恢复后续写同一条记录");
        check(report.records.size() == 2 && report.records.get(0).contains("0"), "回压重试不跳过首条记录");
    }

    private static void oversizedEvidenceDoesNotStopScan() throws Exception {
        java.util.Map<String,Object> row = new LinkedHashMap<String,Object>();
        row.put("type", "recipe");row.put("category", "GT_EXECUTABLE_CANDIDATE");row.put("support", "UNKNOWN");
        row.put("rawEvidence", java.util.Collections.singletonMap("sample", repeat('x', RecipeCompatibilityScan.Record.MAX_CHARS + 32)));
        RecipeCompatibilityScan.Record bounded = NeiRecipeCompatibilitySource.record(row);
        check(bounded.jsonLine.length() <= RecipeCompatibilityScan.Record.MAX_CHARS
                && bounded.jsonLine.contains("\"recordTruncated\":true")
                && bounded.jsonLine.contains("\"truncated\":true"), "超大原始证据保留截断标记且记录有界");
        FakeReport report = new FakeReport();
        RecipeCompatibilityScan.Source source = new RecipeCompatibilityScan.Source() {
            private boolean emitted;
            @Override public long total() { return 1; }
            @Override public RecipeCompatibilityScan.Record next() {
                if (emitted) { return null; }emitted=true;return bounded;
            }
        };
        RecipeCompatibilityScan scan = new RecipeCompatibilityScan(source, report, 4, Long.MAX_VALUE);
        scan.start();scan.tick();
        check(scan.state() == RecipeCompatibilityScan.State.COMPLETE && report.records.size() == 1
                && Long.valueOf(1).equals(report.supportCounts.get("UNKNOWN")), "超大证据只截断单条记录并继续出具分类结论");

        row.put("rawEvidence", java.util.Collections.singletonMap("sample", repeat('配', 400_000)));
        RecipeCompatibilityScan.Record multilingual = NeiRecipeCompatibilitySource.record(row);
        check(RecipeCompatibilityScan.Record.utf8Length(multilingual.jsonLine) <= RecipeCompatibilityScan.Record.MAX_BYTES
                && multilingual.jsonLine.contains("\"recordTruncated\":true"), "多字节原始证据按UTF-8字节预算截断");
    }

    private static void incompleteRecipeKeyIndexBlocksUniquenessProof() {
        check(NeiRecipeCompatibilitySource.uniqueProofAllowed(true, 1), "完整索引且唯一配方键允许来源证明");
        check(!NeiRecipeCompatibilitySource.uniqueProofAllowed(false, 1), "任一配方键索引失败后不得误证其它键唯一");
        check(!NeiRecipeCompatibilitySource.uniqueProofAllowed(true, 2), "重复配方键不得误证唯一");
        check(NeiRecipeCompatibilitySource.uniqueProofAllowedForHandler(false, 1), "其它 handler 的索引失败不拖累当前成功唯一键");
        check(!NeiRecipeCompatibilitySource.uniqueProofAllowedForHandler(true, 1), "当前 handler 的索引失败仍拒绝来源证明");
        check(NeiRecipeCompatibilitySource.recipeKeyResolutionAllowsProof(false, 1, false),
                "唯一键保留现有来源证明路径");
        check(NeiRecipeCompatibilitySource.recipeKeyResolutionAllowsProof(false, 2, true),
                "重复键只允许 NEI 实际解析到的同一 GT 原配方对象");
        check(!NeiRecipeCompatibilitySource.recipeKeyResolutionAllowsProof(false, 2, false),
                "重复键解析到另一 GT 原配方对象或无引用时拒绝");
        check(!NeiRecipeCompatibilitySource.recipeKeyResolutionAllowsProof(true, 2, true),
                "当前键索引失败时仍拒绝来源证明");
        check(!NeiRecipeCompatibilitySource.recipeKeyResolutionAllowsProof(false, 0, true),
                "缺失配方键索引时拒绝来源证明");
    }

    private static void failureDescriptionKeepsRootCause() {
        InvocationTargetException wrapped = new InvocationTargetException(
                new NullPointerException("fixture root failure"));
        String description = NeiRecipeCompatibilitySource.failureDescription(wrapped);
        check(description.contains("InvocationTargetException") && description.contains("NullPointerException")
                && description.contains("fixture root failure"), "反射异常消息为空时仍保留根因类型和详情");
        check(NeiRecipeCompatibilitySource.failureDescription(new IllegalStateException())
                .equals("IllegalStateException"), "无消息异常保留异常类型");
        Throwable deep = new IllegalStateException("深层不支持");
        for (int index = 0; index < 17; index++) { deep = new IllegalStateException("wrapper-" + index, deep); }
        Throwable classified = NeiRecipeCompatibilitySource.rootCause(deep);
        String bounded = NeiRecipeCompatibilitySource.failureDescription(deep);
        check(!NeiRecipeCompatibilitySource.definiteUnsupported(classified.getMessage())
                && !bounded.contains("深层不支持") && bounded.contains(classified.getMessage()),
                "异常分类与摘要使用相同的16节点深度上限");
        Throwable wrappedLong = new IllegalStateException("不支持的原始原因");
        String longMessage = String.join("", Collections.nCopies(300, "x"));
        for (int index = 0; index < 15; index++) { wrappedLong = new IllegalStateException(longMessage, wrappedLong); }
        String longSummary = NeiRecipeCompatibilitySource.failureDescription(wrappedLong);
        check(longSummary.startsWith("IllegalStateException: 不支持的原始原因")
                && NeiRecipeCompatibilitySource.definiteUnsupported(NeiRecipeCompatibilitySource.rootCause(wrappedLong).getMessage()),
                "长包装异常不能截掉用于拒绝分类的根因");
    }

    private static void recipeReportAllowsLargeRecipeStacks() throws Exception {
        PlayerInventoryReader.Access access = new PlayerInventoryReader.Access() {
            @Override public Object inventory(Object value) { return null; }
            @Override public Object[] main(Object value) { return null; }
            @Override public Object cursor(Object value) { return null; }
            @Override public int slotLimit(Object value) { return 64; }
            @Override public int count(Object value) { return 100; }
            @Override public int damage(Object value) { return 0; }
            @Override public int stackLimit(Object value) { return 128; }
            @Override public String name(Object value) { return "fixture:item"; }
            @Override public byte[] tag(Object value) { return null; }
        };
        PlayerInventoryReader reader = new PlayerInventoryReader(access);
        try { reader.captureStack(new Object()); throw new AssertionError("库存规则必须拒绝超64堆叠"); }
        catch (ReflectiveOperationException expected) { checks++; }
        Map<String,Object> recipe = reader.captureRecipeStack(new Object());
        check(Integer.valueOf(100).equals(recipe.get("count")) && Integer.valueOf(128).equals(recipe.get("stackLimit")),
                "配方报告允许合法超背包上限堆叠并保留身份数量");
    }

    private static void neiClassesUseLaunchWrapperWithoutAnFmlContainer() throws Exception {
        ClassLoader contextLoader = RecipeCompatibilityScanTest.class.getClassLoader();
        check(NeiRecipeCompatibilitySource.neiClassLoader(contextLoader) == contextLoader,
                "LaunchWrapper 不可见时回退线程上下文类加载器，不查 FML indexed mod map");
        try {
            NeiRecipeCompatibilitySource.loadNeiClass("missing.RecipeType", contextLoader);
            throw new AssertionError("缺少 NEI 类型必须失败关闭");
        } catch (ClassNotFoundException expected) {
            checks++;
        }
    }

    public interface TestHandler {
        int numRecipes();
        String getHandlerId();
        String getRecipeName();
    }

    private static class TestPrototype implements TestHandler {
        @Override public int numRecipes() { return 1; }
        @Override public String getHandlerId() { return "fixture"; }
        @Override public String getRecipeName() { return "display"; }
    }

    public static final class TestRegistry {
        public static final List<TestHandler> craftinghandlers = java.util.Arrays.asList(
                new TestPrototype() { @Override public int numRecipes() { throw new IllegalStateException("count failure"); } },
                new TestPrototype() { @Override public int numRecipes() { return 0; } },
                new TestPrototype() { @Override public String getRecipeName() { throw new IllegalStateException("title failure"); } });
        public static final List<TestHandler> serialCraftingHandlers = java.util.Arrays.asList(
                craftinghandlers.get(0), new TestPrototype());
        public static Object getHandlerInfo(TestHandler handler) { return null; }
    }

    private static void brokenHandlerDoesNotHideOtherSources() throws Exception {
        NeiRecipeCompatibilitySource source = new NeiRecipeCompatibilitySource();
        source.registerHandlers(TestRegistry.class, TestHandler.class, TestRegistry.class);
        String coverage = source.coverageJson();
        check(coverage.contains("\"handlerCount\":4") && coverage.contains("serialCraftingHandlers"),
                "单个处理器异常后继续读取另一注册表并按实例去重");
        check(coverage.contains("COUNT_UNAVAILABLE") && coverage.contains("count failure")
                && coverage.contains("EMPTY_PROTOTYPE"), "读取数量失败和空原型分别标注");
        check(coverage.contains("METADATA_UNAVAILABLE") && coverage.contains("title failure")
                && coverage.contains("\"recipes\":1"), "展示名失败时保留可读配方");
    }

    public static final class FactoryPrototype implements TestHandler {
        @Override public int numRecipes() { return 0; }
        @Override public String getHandlerId() { return "factory"; }
        @Override public String getRecipeName() { return "prototype"; }
        public TestHandler getRecipeHandler(String query, Object... arguments) {
            return new TestPrototype();
        }
    }

    public static final class FactoryRegistry {
        public static final List<TestHandler> craftinghandlers = java.util.Collections.<TestHandler>singletonList(new FactoryPrototype());
        public static final List<TestHandler> serialCraftingHandlers = java.util.Collections.emptyList();
    }

    private static void factoryExpandsEmptyPrototype() throws Exception {
        NeiRecipeCompatibilitySource source = new NeiRecipeCompatibilitySource();
        source.registerHandlers(FactoryRegistry.class, TestHandler.class, TestRegistry.class);
        String coverage = source.coverageJson();
        check(coverage.contains("\"recipes\":1") && !coverage.contains("FACTORY_UNAVAILABLE"),
                "NEI 空原型通过 getRecipeHandler(all) 展开为真实 handler");
    }

    public static final class TestRecipeMap {
        public static final Map<String,TestRecipeMap> ALL_RECIPE_MAPS = new LinkedHashMap<>();
        private final Object recipes;
        TestRecipeMap(Object recipes) { this.recipes = recipes; }
        public Object getAllRecipes() { return recipes; }
    }

    private static NeiRecipeCompatibilitySource gtSource() throws Exception {
        NeiRecipeCompatibilitySource source = new NeiRecipeCompatibilitySource();
        source.registerGtMaps(TestRecipeMap.class);
        setField(source, "initialized", true);
        return source;
    }

    private static void gtCollectionsAreReadOnlyAndBounded() throws Exception {
        Map<String,TestRecipeMap> maps = TestRecipeMap.ALL_RECIPE_MAPS;
        List<Object> chisel = new ArrayList<>();
        Object entry = new Object();
        chisel.add(entry);
        try {
            maps.put("standard", new TestRecipeMap(java.util.Collections.unmodifiableCollection(chisel)));
            maps.put("chisel", new TestRecipeMap(chisel));
            maps.put("empty", new TestRecipeMap(java.util.Collections.emptyList()));
            FakeReport report = new FakeReport();
            RecipeCompatibilityScan scan = new RecipeCompatibilityScan(gtSource(), report, 1, Long.MAX_VALUE);
            check(scan.start() && scan.total() == 2, "GT 默认包装、Chisel ArrayList 和空表可同时初始化");
            scan.tick();scan.tick();scan.tick();
            check(scan.state() == RecipeCompatibilityScan.State.COMPLETE && report.records.size() == 2
                    && report.records.get(0).contains("\"recipeMap\":\"chisel\"")
                    && report.records.get(1).contains("\"recipeMap\":\"standard\""), "按表名顺序逐帧记录两种集合");
            check(chisel.size() == 1 && chisel.get(0) == entry, "扫描不修改共享配方集合");
            maps.clear();
            maps.put("chisel", new TestRecipeMap(chisel));
            scan = new RecipeCompatibilityScan(gtSource(), new FakeReport(), 1, Long.MAX_VALUE);
            scan.start();scan.tick();chisel.add(new Object());scan.tick();
            check(scan.state() == RecipeCompatibilityScan.State.FAILED && scan.error().contains("chisel"),
                    "扫描期间集合增长不误报完成");
            for (Object bad : new Object[]{null, "invalid", java.util.Collections.nCopies(1_000_001, entry)}) {
                maps.put("chisel", new TestRecipeMap(bad));
                try {
                    gtSource();
                    throw new AssertionError("缺失、非集合和超预算来源必须拒绝");
                } catch (IllegalStateException expected) {
                    check(expected.getMessage().contains("chisel"), "拒绝无效来源时指明表名");
                }
            }
        } finally { maps.clear(); }
    }

    private static void scanCommandIsDiscoverableWithoutTreeUi() throws Exception {
        Path directory=Files.createTempDirectory("gtnh-recipe-scan-command-test");
        RecipeCompatibilityScanClient client=new RecipeCompatibilityScanClient(directory,
                org.apache.logging.log4j.LogManager.getLogger("RecipeCompatibilityScanTest"));
        check(client.execute(new String[0]).contains("/betterautosteve-scan start|cancel|status"), "命令无参数时显示完整用法");
        check(client.execute(new String[]{"unknown"}).contains("用法"), "未知子命令显示用法");
        check(client.execute(new String[]{"status"}).contains("尚未启动"), "聊天命令可查询未启动状态");
        String failed = client.execute(new String[]{"start"});
        client.updateReportStatus();
        check(failed.contains("ClassNotFoundException") && failed.equals(client.execute(new String[]{"status"}))
                && !failed.contains("报告") && !failed.contains("IllegalStateException"),
                "初始化失败时显示原始错误，不显示未启动的报告线程或虚假路径");
        Files.deleteIfExists(directory);
    }

    private static void reportWritesTerminalSummary() throws Exception {
        Path directory = Files.createTempDirectory("gtnh-recipe-report-test");
        JsonLinesRecipeReport report = new JsonLinesRecipeReport(directory);
        report.begin(1, "{\"status\":\"partial\"}");
        check(report.append(new RecipeCompatibilityScan.Record("{\"type\":\"recipe\",\"support\":\"UNKNOWN\"}",
                "DISPLAY", "UNKNOWN")), "报告接受不可变JSON行");
        MapBuilder counts = new MapBuilder();
        report.finish("COMPLETE", 1, 1, "", counts.category("DISPLAY", 1), counts.support("UNKNOWN", 1));
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!report.closed() && System.nanoTime() < deadline) { Thread.sleep(10); }
        check(report.closed() && report.failure().isEmpty(), "异步报告线程正常关闭");
        String content = new String(Files.readAllBytes(report.path()), StandardCharsets.UTF_8);
        check(content.contains("\"type\":\"header\"") && content.contains("\"support\":\"UNKNOWN\"")
                && content.contains("\"coverage\":{\"status\":\"partial\"}")
                && content.contains("\"categoryCounts\":{\"DISPLAY\":1}")
                && content.contains("\"supportCounts\":{\"UNKNOWN\":1}")
                && content.contains("\"status\":\"COMPLETE\""), "JSONL含覆盖、分类统计、头、配方和终态记录");
        Files.deleteIfExists(report.path());Files.deleteIfExists(directory);
    }

    private static void writerFailureAfterScanCompletionIsObservable() throws Exception {
        Path directory = Files.createTempDirectory("gtnh-recipe-report-failure-test");
        Path blocker = directory.resolve("file");Files.write(blocker, new byte[]{1});
        JsonLinesRecipeReport report = new JsonLinesRecipeReport(blocker.resolve("reports"));
        RecipeCompatibilityScan.Source source = new RecipeCompatibilityScan.Source() {
            @Override public long total() { return 0; }
            @Override public RecipeCompatibilityScan.Record next() { return null; }
        };
        RecipeCompatibilityScan scan = new RecipeCompatibilityScan(source, report, 1, Long.MAX_VALUE);
        scan.start();scan.tick();
        check(scan.state() == RecipeCompatibilityScan.State.COMPLETE, "磁盘线程可在扫描状态完成后才报告写失败");
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!report.closed() && System.nanoTime() < deadline) { Thread.sleep(10); }
        check(report.closed() && !report.failure().isEmpty(), "扫描终态后的报告失败仍可由客户端轮询观察");
        Files.deleteIfExists(blocker);Files.deleteIfExists(directory);
    }

    private static void clientReportsDelayedWriterFailure() throws Exception {
        Path directory = Files.createTempDirectory("gtnh-recipe-client-report-test");
        RecipeCompatibilityScanClient client = new RecipeCompatibilityScanClient(directory,
                org.apache.logging.log4j.LogManager.getLogger("RecipeCompatibilityScanTest"));
        FakeReport report = new FakeReport();report.closed=false;
        RecipeCompatibilityScan.Source source = new RecipeCompatibilityScan.Source() {
            @Override public long total() { return 0; }
            @Override public RecipeCompatibilityScan.Record next() { return null; }
        };
        RecipeCompatibilityScan scan = new RecipeCompatibilityScan(source, report, 1, Long.MAX_VALUE);
        scan.start();scan.tick();
        setField(client, "scan", scan);setField(client, "report", report);
        client.updateReportStatus();
        check("扫描完成".equals(getField(client, "message")), "写入仍运行时客户端保留报告写入状态");
        report.failureValue = "late disk failure";report.closed=true;
        client.updateReportStatus();
        check(String.valueOf(getField(client, "message")).contains("报告写入失败：late disk failure")
                && Boolean.TRUE.equals(getField(client, "reportOutcomeLogged")), "终态后异步写失败更新界面并记录一次");
        Files.deleteIfExists(directory);
    }

    private static void setField(Object target,String name,Object value) throws Exception {
        java.lang.reflect.Field field = target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }

    private static Object getField(Object target,String name) throws Exception {
        java.lang.reflect.Field field = target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }

    private static String repeat(char value,int count) {
        char[] chars = new char[count];java.util.Arrays.fill(chars,value);return new String(chars);
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
        checks++;
    }

    private static final class FakeSource implements RecipeCompatibilityScan.Source {
        private final int size;
        private int index;
        private int failureAt = -1;
        FakeSource(int size) { this.size = size; }
        @Override public long total() { return size; }
        @Override public RecipeCompatibilityScan.Record next() {
            if (index == failureAt) { throw new IllegalStateException("fixture failure"); }
            if (index >= size) { return null; }
            return new RecipeCompatibilityScan.Record("{\"index\":" + index++ + "}", "candidate", "SUPPORTED");
        }
    }

    private static final class FakeReport implements RecipeCompatibilityScan.Report {
        private final List<String> records = new ArrayList<String>();
        private String status;
        private String error = "";
        private boolean rejectNext;
        @Override public void begin(long total, String coverageJson) { }
        private Map<String,Long> categoryCounts, supportCounts;
        private String failureValue = "";
        private boolean closed = true;
        @Override public boolean append(RecipeCompatibilityScan.Record record) {
            if (rejectNext) { rejectNext = false;return false; }
            records.add(record.jsonLine);return true;
        }
        @Override public void finish(String status, long scanned, long total, String error,
                java.util.Map<String,Long> categoryCounts, java.util.Map<String,Long> supportCounts) {
            this.status = status;this.error = error;this.categoryCounts=categoryCounts;this.supportCounts=supportCounts;
        }
        @Override public String failure() { return failureValue; }
        @Override public boolean closed() { return closed; }
    }

    private static final class MapBuilder {
        java.util.Map<String,Long> category(String key,long value) {
            java.util.Map<String,Long> result = new java.util.LinkedHashMap<String,Long>();result.put(key,value);return result;
        }
        java.util.Map<String,Long> support(String key,long value) { return category(key,value); }
    }
}
