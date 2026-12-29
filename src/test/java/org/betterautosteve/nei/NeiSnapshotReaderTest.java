package org.betterautosteve.nei;

import java.util.ArrayList;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 无需加载 Minecraft 的诊断快照契约测试。 */
public final class NeiSnapshotReaderTest {
    private static int passed;

    public static void main(String[] args) throws Exception {
        capturesOnlySelectedBookmarkWithoutTraversingVariants();
        rejectsInvalidVariantsAndOversizedRecipeBeforeSerialization();
        preservesRawQuantitiesAndFluidUnits();
        preservesInventorySnapshotAndDuplicateStacks();
        preservesRecipeReferencesWithoutResolvingHandlers();
        reportsDeferredRecipeDetailsInsteadOfGuessing();
        rejectsWrongScreensAndMissingFields();
        boundsTheNumberOfNodes();
        boundsInitialStockRecipesAndIndividualData();
        reportsBrokenParentLinks();
        detachesTheSnapshotFromLiveObjects();
        System.out.println("NeiSnapshotReaderTest: " + passed + " checks passed");
    }

    private static void capturesOnlySelectedBookmarkWithoutTraversingVariants() throws Exception {
        for (int count : new int[] {257, 4096}) {
            FakeScreen source = screen();
            FakeBookmark selected = source.math.items.get(0).ingrItem;
            Object candidates = new PoisonVariants(count);
            selected.permutations = candidates;
            Map<String,Object> snapshot = reader(new FakeAccess()).captureFields(source);
            Map<String,Object> captured = record(records(snapshot, "nodes").get(0).get("ingredient"));
            equal(count, captured.get("permutationCount"), "只记录已经物化的候选数量");
            equal(Boolean.FALSE, captured.get("variantsCaptured"), "诊断明确不包含候选内容");
            equal("{\"item\":\"filled-cell\"}", captured.get("bookmarkJson"), "保留原生当前选定书签JSON");
            equal("{id:filled-cell}", captured.get("itemStackNbt"), "保留当前选定物品NBT");
            equal(2000L, captured.get("amount"), "省略候选不能改变原数量");
            equal(2L, captured.get("stackCount"), "省略候选不能改变容器件数");
            check(selected.permutations == candidates && "filled-cell".equals(selected.itemStack), "捕获不改选定项或候选表");
            equal(Boolean.FALSE, snapshot.get("executable"), "省略候选不提供执行授权");
            check(isPlainData(snapshot), "候选表不能泄漏到后台纯数据快照");
        }
    }

    private static void rejectsInvalidVariantsAndOversizedRecipeBeforeSerialization() throws Exception {
        FakeScreen source = screen();
        FakeBookmark selected = source.math.items.get(0).ingrItem;
        selected.permutations = "not-a-map";
        boolean rejected = false;
        try { reader(new FakeAccess()).captureFields(source); }
        catch (ReflectiveOperationException expected) { rejected = expected.getMessage().contains("映射"); }
        check(rejected && selected.serializations == 0, "未知候选结构仍在序列化前拒绝");

        source = screen(); selected = source.math.items.get(0).ingrItem;
        selected.recipeId.ingredients = new AbstractList<String>() {
            @Override public int size() { return 257; }
            @Override public String get(int index) { throw new AssertionError("超限配方材料不得被遍历或复制"); }
        };
        rejected = false;
        try { reader(new FakeAccess()).captureFields(source); }
        catch (ReflectiveOperationException expected) {
            if (expected.getMessage() == null) { throw expected; }
            rejected = expected.getMessage().contains("256");
        }
        check(rejected, "真正配方材料仍保持256上限");
        equal(0, selected.serializations, "超限材料不得先进入书签嵌套JSON序列化");
        equal(0, selected.recipeId.serializations, "超限材料不得先进入配方JSON序列化");
        equal(0, selected.recipeId.ingredientCopies, "超限材料不得先通过getIngredients复制整个列表");
    }

    /** size可读但所有遍历都会失败，证明诊断不枚举候选而非仅截断输出。 */
    private static final class PoisonVariants extends AbstractMap<String,String> {
        private final int count;
        PoisonVariants(int count) { this.count = count; }
        @Override public int size() { return count; }
        @Override public Set<Map.Entry<String,String>> entrySet() { throw new AssertionError("诊断不得遍历候选表"); }
    }

    private static void preservesRawQuantitiesAndFluidUnits() throws Exception {
        Map<String, Object> snapshot = reader(new FakeAccess()).captureFields(screen());
        Map<String, Object> node = records(snapshot, "nodes").get(0);
        equal(5000000000L, node.get("requestedAmount"), "long demand must remain exact");
        equal(9L, node.get("leftAmount"), "leftAmount is raw NEI data, not remaining demand");
        check(!node.containsKey("remainingAmount"), "reader must not invent remaining demand");
        Map<String, Object> bookmark = record(node.get("ingredient"));
        equal(2000L, bookmark.get("amount"), "fluid amount must remain in NEI units");
        equal(2L, bookmark.get("stackCount"), "container count must remain separate");
        equal(1000L, bookmark.get("fluidCellAmount"), "container capacity must be recorded");
        equal(Boolean.FALSE, snapshot.get("executable"), "diagnostic data must not execute");
        equal("nei-diagnostic-snapshot", snapshot.get("kind"), "snapshot kind is explicit");
        equal(Arrays.asList(0), snapshot.get("roots"), "root index schema matches the UI");
        check(snapshot.get("rootSummary").toString().contains("5000000000"),
            "root summary must preserve long demand");
    }

    private static void preservesInventorySnapshotAndDuplicateStacks() throws Exception {
        FakeScreen screen = screen();
        screen.math.initialItems.add(new FakeBookmark(null, "stock", 64L, 64L, 1));
        screen.math.initialItems.add(new FakeBookmark(null, "stock", 64L, 64L, 1));
        Map<String, Object> snapshot = reader(new FakeAccess()).captureFields(screen);
        equal(Boolean.TRUE, snapshot.get("useInventorySnapshot"), "NEI stock toggle must survive");
        equal(2, records(snapshot, "initialItems").size(), "identical stacks must not lose stock");
        screen.uiState.useInventorySnapshot = false;
        snapshot = reader(new FakeAccess()).captureFields(screen);
        equal(Boolean.FALSE, snapshot.get("useInventorySnapshot"), "disabled stock toggle survives");
    }

    private static void preservesRecipeReferencesWithoutResolvingHandlers() throws Exception {
        FakeAccess access = new FakeAccess();
        FakeScreen screen = screen();
        FakeNode child = new FakeNode(new FakeBookmark(screen.math.items.get(0).ingrItem.recipeId,
            "child", 1L, 1L, 1));
        screen.math.items.add(child);
        screen.math.parentOf.put(child, screen.math.items.get(0));
        screen.math.childrenOf.put(screen.math.items.get(0), Arrays.asList(child));
        NeiSnapshotReader snapshotReader = reader(access);
        Map<String, Object> snapshot = snapshotReader.captureFields(screen);
        equal(0, access.lookups, "diagnostic capture must not resolve recipe handlers");
        equal(1, records(snapshot, "recipes").size(), "recipe identity must be deduplicated");
        equal(0, records(snapshot, "nodes").get(1).get("parentIndex"), "parent uses node index");
        equal(Arrays.asList(1), records(snapshot, "nodes").get(0).get("childIndices"),
            "child order survives");
        Map<String, Object> recipe = records(snapshot, "recipes").get(0);
        equal(Boolean.FALSE, recipe.get("resolved"), "materialized ids are not resolved details");
        equal("deferred", recipe.get("resolution"), "expensive recipe lookup is deferred");
        equal(Boolean.FALSE, snapshot.get("validForAdaptation"), "diagnostics need later adaptation");
        equal(1, screen.math.items.get(0).ingrItem.recipeId.serializations,
            "same materialized recipe id must serialize once per capture");
        snapshotReader.captureFields(screen);
        equal(2, screen.math.items.get(0).ingrItem.recipeId.serializations,
            "recipe object cache must be released between captures");
    }

    private static void reportsDeferredRecipeDetailsInsteadOfGuessing() throws Exception {
        FakeAccess access = new FakeAccess();
        Map<String, Object> snapshot = reader(access).captureFields(screen());
        equal(Boolean.FALSE, snapshot.get("validForAdaptation"), "missing recipes block adaptation");
        equal(Boolean.FALSE, records(snapshot, "recipes").get(0).get("resolved"),
            "recipe details must remain unresolved");
        check(!((List<?>) snapshot.get("validationIssues")).isEmpty(), "failure must explain why");
        equal(0, access.lookups, "there must be no hidden handler scan");
    }

    private static void rejectsWrongScreensAndMissingFields() throws Exception {
        boolean wrongScreen = false;
        try {
            reader(new FakeAccess()).capture(screen());
        } catch (ReflectiveOperationException expected) {
            wrongScreen = true;
        }
        check(wrongScreen, "fake screen is not a real NEI GUI");
        boolean missingField = false;
        try {
            reader(new FakeAccess()).captureFields(new Object());
        } catch (NoSuchFieldException expected) {
            missingField = true;
        }
        check(missingField, "missing fields must fail without a guessed default");
    }

    private static void boundsTheNumberOfNodes() throws Exception {
        FakeScreen screen = screen();
        FakeNode node = screen.math.items.get(0);
        screen.math.items.clear();
        for (int i = 0; i < 513; i++) {
            screen.math.items.add(node);
        }
        boolean bounded = false;
        try {
            reader(new FakeAccess()).captureFields(screen);
        } catch (ReflectiveOperationException expected) {
            bounded = expected.getMessage().contains("512");
        }
        check(bounded, "oversized trees must be refused before traversal");
    }

    private static void reportsBrokenParentLinks() throws Exception {
        FakeScreen screen = screen();
        screen.math.parentOf.put(screen.math.items.get(0), new FakeNode(null));
        Map<String, Object> snapshot = reader(new FakeAccess()).captureFields(screen);
        equal(Boolean.FALSE, snapshot.get("validForAdaptation"), "unknown parent blocks adaptation");
        check(snapshot.get("validationIssues").toString().contains("UNKNOWN_PARENT"),
            "unknown parent must have a specific diagnosis");
    }

    private static void boundsInitialStockRecipesAndIndividualData() throws Exception {
        FakeScreen stock = screen();
        for (int i = 0; i < 4097; i++) {
            stock.math.initialItems.add(stock.math.items.get(0).ingrItem);
        }
        expectLimit(stock, "4096");

        FakeScreen recipes = screen();
        for (int i = 0; i < 513; i++) {
            // 用初始物品携带唯一配方，独立验证配方上限，不先触发节点上限。
            recipes.math.initialItems.add(new FakeBookmark(new FakeRecipeId("product" + i),
                "ingredient", 1L, 1L, 1));
        }
        expectLimit(recipes, "512");

        FakeScreen text = screen();
        char[] large = new char[65537];
        Arrays.fill(large, 'x');
        FakeNode node = new FakeNode(new FakeBookmark(null, new String(large), 1L, 1L, 1));
        text.math.items.clear();
        text.math.rootSlots.clear();
        text.math.items.add(node);
        text.math.rootSlots.add(node);
        expectLimit(text, "65536");
    }

    private static void expectLimit(FakeScreen screen, String limit) throws Exception {
        boolean rejected = false;
        try {
            reader(new FakeAccess()).captureFields(screen);
        } catch (ReflectiveOperationException expected) {
            rejected = expected.getMessage().contains(limit);
        }
        check(rejected, "capture must enforce limit " + limit);
    }

    private static void detachesTheSnapshotFromLiveObjects() throws Exception {
        FakeScreen source = screen();
        Map<String, Object> snapshot = reader(new FakeAccess()).captureFields(source);
        source.math.items.clear();
        source.math.rootSlots.clear();
        equal(1, records(snapshot, "nodes").size(), "live mutation cannot change captured nodes");
        check(isPlainData(snapshot), "asynchronous writers must never receive game objects");
    }

    private static boolean isPlainData(Object value) {
        if (value == null || value instanceof String || value instanceof Long
            || value instanceof Integer || value instanceof Boolean) {
            return true;
        }
        if (value instanceof List<?>) {
            for (Object element : (List<?>) value) {
                if (!isPlainData(element)) {
                    return false;
                }
            }
            return true;
        }
        if (value instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!(entry.getKey() instanceof String) || !isPlainData(entry.getValue())) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static NeiSnapshotReader reader(FakeAccess access) {
        return new NeiSnapshotReader(access);
    }

    private static FakeScreen screen() {
        FakeScreen screen = new FakeScreen();
        FakeRecipeId recipeId = new FakeRecipeId();
        FakeNode root = new FakeNode(new FakeBookmark(recipeId, "filled-cell", 2000L, 2L, 1000));
        screen.math.items.add(root);
        screen.math.rootSlots.add(root);
        return screen;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> record(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> records(Map<String, Object> record, String key) {
        return (List<Map<String, Object>>) record.get(key);
    }

    private static void equal(Object expected, Object actual, String message) {
        check(expected.equals(actual), message + ": expected=" + expected + ", actual=" + actual);
    }

    private static void check(boolean result, String message) {
        if (!result) {
            throw new AssertionError(message);
        }
        passed++;
    }

    static final class FakeScreen {
        private final FakeMath math = new FakeMath();
        private final Object grid = new Object();
        private final int groupId = 7;
        private final FakeState uiState = new FakeState();
    }

    static final class FakeState {
        private boolean useInventorySnapshot = true;
    }

    static final class FakeMath {
        private final List<FakeNode> rootSlots = new ArrayList<FakeNode>();
        private final List<FakeNode> items = new ArrayList<FakeNode>();
        private final Map<FakeNode, FakeNode> parentOf = new IdentityHashMap<FakeNode, FakeNode>();
        private final Map<FakeNode, List<FakeNode>> childrenOf =
            new IdentityHashMap<FakeNode, List<FakeNode>>();
        private final List<FakeBookmark> initialItems = new ArrayList<FakeBookmark>();

        public void refresh() {
            throw new AssertionError("reader must never refresh or mutate live NEI state");
        }
    }

    static final class FakeNode {
        private final FakeBookmark ingrItem;
        private final FakeBookmark prefItem = null;
        private final long ingeritRequestedAmount = 0L;
        private final long currentRequestedAmount = 5000000000L;
        private final long requestedAmount = 5000000000L;
        private final long containerAmount = 2L;
        private final long producedAmount = 7L;
        private final long leftAmount = 9L;
        private final long multiplier = 5000000L;
        private final boolean isFluidDisplay = false;
        private final boolean isContainerItem = false;

        FakeNode(FakeBookmark bookmark) {
            ingrItem = bookmark;
        }
    }

    static final class FakeBookmark {
        private final int groupId = 7;
        private Object permutations = Collections.emptyMap();
        private final String itemStack;
        private final FakeRecipeId recipeId;
        private final String type = "INGREDIENT";
        private final long multiplier = 2L;
        private final long factor = 1L;
        private final int fluidCellAmount;
        private final long chance = 10000L;
        private final long amount;
        private final long stackCount;
        private int serializations;

        FakeBookmark(FakeRecipeId recipeId, String stack, long amount, long stackCount, int capacity) {
            this.recipeId = recipeId;
            this.itemStack = stack;
            this.amount = amount;
            this.stackCount = stackCount;
            this.fluidCellAmount = capacity;
        }

        public long getAmount() { return amount; }
        public long getStackSize() { return stackCount; }
        public String toJsonObject() { serializations++; return "{\"item\":\"" + itemStack + "\"}"; }
    }

    static final class FakeRecipeId {
        private final String product;
        private int serializations;
        private int ingredientCopies;
        private List<String> ingredients = Collections.emptyList();
        FakeRecipeId() { this("product"); }
        FakeRecipeId(String product) { this.product = product; }
        public String toJsonObject() {
            serializations++;
            return "{\"handlerName\":\"test\",\"result\":\"" + product + "\"}";
        }
        public String getHandlerName() { return "test"; }
        public boolean isShapedRecipe() { return true; }
        public List<String> getIngredients() { ingredientCopies++; return new ArrayList<String>(ingredients); }
    }

    static final class FakeAccess implements NeiSnapshotReader.NeiAccess {
        private int lookups;

        public Object resolveRecipe(Object recipeId) {
            lookups++;
            throw new AssertionError("diagnostics must never scan recipe handlers");
        }

        public String stackNbt(Object stack) {
            return stack == null ? null : "{id:" + stack + "}";
        }
    }
}
