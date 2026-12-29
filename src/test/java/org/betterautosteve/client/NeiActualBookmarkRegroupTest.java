package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class NeiActualBookmarkRegroupTest {
    private static final File BOOK = new File("nei-board-bookmark-group-21.jsonl");
    private static final Gson JSON = new GsonBuilder().serializeNulls()
            .setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
    private static int checks;

    public static void main(String[] args) throws Exception {
        // 第 20 组来自编辑前备份，第 21 组来自现场保存，按原数量、选料和完整配方键回放。
        List<JsonObject> initialRows = readRows("nei-board-bookmark-group-20.jsonl", 20);
        List<JsonObject> savedRows = readRows(BOOK.getName(), 21);
        List<JsonObject> deleted = new ArrayList<>();
        for (JsonObject row : initialRows) {
            if (isMoltenGlassExtraction(row)) { deleted.add(row); }
        }
        check(deleted.size() == 2, "删除熔融玻璃提取配方应移除它的产物和投入两行");
        check(deleted.stream().anyMatch(row -> row.get("type").getAsInt() == 1 && row.get("factor").getAsInt() == 144),
                "回归使用现场每次 144 mB 的提取配方");

        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        NeiBookmarkGroupsTest.Config config = new NeiBookmarkGroupsTest.Config();
        Object pages = new Object();
        Object configuredObject = new Object();
        NeiBookmarkGroups.Group original = group(configuredObject, 20, initialRows);
        check(original.results.size() == 20, "现场原树有 20 行产物书签");
        identity.refresh(pages, config, BOOK, Collections.singletonList(original));
        String originalScope = identity.enroll(original);
        SavedRoute savedRoute = new SavedRoute(originalScope);

        List<JsonObject> remainingRows = new ArrayList<>(initialRows);
        remainingRows.removeIf(NeiActualBookmarkRegroupTest::isMoltenGlassExtraction);
        check(remainingRows.size() == 61 && remainingRows.stream().anyMatch(NeiActualBookmarkRegroupTest::consumesMoltenGlass),
                "删除提取配方后仍应保留使用熔融玻璃的固化配方");
        identity.refresh(pages, config, BOOK, Collections.singletonList(group(configuredObject, 20, remainingRows)));
        check(originalScope.equals(identity.scope(configuredObject)), "删去提取配方时原组配置身份不变");
        savedRoute.checkRoute(savedRoute.withoutGlass, identity.scope(configuredObject));

        Object defaultObject = new Object();
        List<JsonObject> newRecipeRows = new ArrayList<>();
        for (JsonObject row : savedRows) {
            if (isMoltenGlassExtraction(row)) { newRecipeRows.add(row.deepCopy()); }
        }
        check(newRecipeRows.size() == 2 && sandDamage(deleted) == 0 && sandDamage(newRecipeRows) == 1,
                "按现场操作删除普通沙提取，再补回红沙提取");
        NeiBookmarkGroups.Group defaultGlass = group(defaultObject, 0, newRecipeRows);
        identity.refresh(pages, config, BOOK, Arrays.asList(group(configuredObject, 20, remainingRows), defaultGlass));
        check(identity.scope(defaultObject) == null, "在默认组加入提取配方时，默认组无权读取原组绑定");
        Object regroupedObject = new Object();
        // NEI 重新框选分组，原组和默认组的条目仍是原生旧对象。
        List<JsonObject> readdedRows = new ArrayList<>(remainingRows);
        readdedRows.addAll(newRecipeRows);
        NeiBookmarkGroups.Group readded = group(regroupedObject, 21, readdedRows);
        check(readded.digest.equals(group(new Object(), 21, savedRows).digest), "补回两行后整棵树和第 21 组现场数据一致");
        identity.refresh(pages, config, BOOK, Collections.singletonList(readded));
        check(originalScope.equals(identity.scope(regroupedObject)), "补回熔融玻璃后其他配方继续读取原组配置");
        ExecutionPlan withGlass = savedRoute.addGlass(newRecipeRows);
        savedRoute.checkRoute(withGlass, identity.scope(regroupedObject));

        Object copiedObject = new Object();
        NeiBookmarkGroups.Group copied = group(copiedObject, 22, copyRows(readdedRows));
        identity.refresh(pages, config, BOOK, Arrays.asList(readded, copied));
        check(identity.scope(copiedObject) == null, "复制同形书签不会认领原组配置");
        String copiedScope = identity.enroll(copied);
        check(savedRoute.open(withGlass, copiedScope) == null, "同形副本无权读取原组路线存档");
        identity.refresh(pages, config, BOOK, Collections.singletonList(readded));

        NeiBookmarkGroups fresh = new NeiBookmarkGroups();
        Object restartPages = new Object(), reloadedObject = new Object();
        fresh.refresh(restartPages, config, BOOK, Collections.singletonList(group(reloadedObject, 21, copyRows(savedRows))));
        check(originalScope.equals(fresh.scope(reloadedObject)), "重启后由第 21 组现场书签恢复原配置身份");
        savedRoute.checkRoute(withGlass, fresh.scope(reloadedObject));
        Object reusedNumber = new Object();
        fresh.refresh(restartPages, config, BOOK, Collections.singletonList(group(reusedNumber, 21, copyRows(savedRows))));
        check(fresh.scope(reusedNumber) == null, "同编号同内容新建的独立组也不能读取原配置");
        rejectsMixedRegroup(initialRows, newRecipeRows);
        keepsWoodDustAfterGroupingWithNewRecipe(remainingRows, newRecipeRows, withGlass, savedRoute, false);
        keepsWoodDustAfterGroupingWithNewRecipe(remainingRows, newRecipeRows, withGlass, savedRoute, true);
        System.out.println("NeiActualBookmarkRegroupTest: " + checks + " checks passed");
    }

    private static void keepsWoodDustAfterGroupingWithNewRecipe(List<JsonObject> boardRows, List<JsonObject> glassRows,
            ExecutionPlan editedPlan, SavedRoute savedRoute, boolean keepGlassGroup) throws Exception {
        Object pages = new Object(), board = new Object(), glass = new Object();
        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        NeiBookmarkGroupsTest.Config config = new NeiBookmarkGroupsTest.Config();
        List<JsonObject> boardBookmarks = copyRows(boardRows);
        List<JsonObject> glassBookmarks = copyRows(glassRows);
        NeiBookmarkGroups.Group main = group(board, 22, boardBookmarks);
        identity.refresh(pages, config, BOOK, Collections.singletonList(main));
        String scope = identity.enroll(main);
        SerialRoute original = savedRoute.saveWoodDustOnly(scope);
        identity.refresh(pages, config, BOOK, Arrays.asList(main, group(glass, 23, glassBookmarks)));
        List<JsonObject> combined = new ArrayList<>(boardBookmarks);
        combined.addAll(glassBookmarks);
        Object destination = keepGlassGroup ? glass : new Object();
        int destinationNumber = keepGlassGroup ? 23 : 24;
        identity.refresh(pages, config, BOOK, Collections.singletonList(group(destination, destinationNumber, combined)));
        check(scope.equals(identity.scope(destination)), "书签栏合并新建提取书签后，已配置原组保留身份");
        SerialRoute loaded = savedRoute.open(editedPlan, scope);
        check(loaded != null && loaded.recipes.groups.size() == 1 && loaded.recipes.group(3).nodeIds.equals(original.recipes.group(3).nodeIds)
                        && loaded.nodes.size() == 2 && loaded.nodes.get(0).item.slot == 5
                        && loaded.nodes.get(1).collection.itemSlots.stream().map(slot -> slot.slot).collect(java.util.stream.Collectors.toList())
                                .equals(Arrays.asList(6, 7, 8)),
                "正式配置读取继续使用原木粉投入及三个收货槽");
    }

    private static List<JsonObject> readRows(String name, int group) throws Exception {
        List<JsonObject> rows = new ArrayList<>();
        for (String row : Files.readAllLines(Paths.get("src/test/fixtures", name), StandardCharsets.UTF_8)) {
            rows.add(JsonParser.parseString(row).getAsJsonObject());
        }
        check(rows.size() == 63 && rows.stream().allMatch(row -> row.get("groupId").getAsInt() == group),
                "现场完整书签组应有 63 行");
        return rows;
    }

    private static int sandDamage(List<JsonObject> rows) {
        return rows.stream().filter(row -> row.get("type").getAsInt() == 2)
                .findFirst().orElseThrow(AssertionError::new).getAsJsonObject("item").get("Damage").getAsInt();
    }

    private static void rejectsMixedRegroup(List<JsonObject> originalRows, List<JsonObject> anotherRecipe) throws Exception {
        Object pages = new Object(), first = new Object(), second = new Object(), defaultGroup = new Object();
        NeiBookmarkGroups identity = new NeiBookmarkGroups();
        NeiBookmarkGroupsTest.Config config = new NeiBookmarkGroupsTest.Config();
        List<JsonObject> independentRows = copyRows(anotherRecipe);
        List<JsonObject> additionalRows = copyRows(originalRows.subList(0, 1));
        independentRows.addAll(additionalRows);
        NeiBookmarkGroups.Group a = group(first, 20, originalRows);
        NeiBookmarkGroups.Group b = group(second, 22, independentRows);
        identity.refresh(pages, config, BOOK, Arrays.asList(a, b));
        identity.enroll(a);
        identity.enroll(b);
        List<JsonObject> dissolved = new ArrayList<>(originalRows);
        dissolved.addAll(independentRows);
        identity.refresh(pages, config, BOOK, Collections.singletonList(group(defaultGroup, 0, dissolved)));
        List<JsonObject> mixed = new ArrayList<>(originalRows);
        mixed.addAll(independentRows.subList(0, 2));
        Object destination = new Object();
        identity.refresh(pages, config, BOOK, Arrays.asList(group(defaultGroup, 0, additionalRows), group(destination, 23, mixed)));
        check(identity.scope(destination) == null, "解散两个已配置组后，混入另一组的条目不能继承任一组路线");
    }

    private static final class SavedRoute {
        private static final int GLASS_NODE = 29;
        private static final String GLASS = "12:molten.glass:null";
        private final Path folder = Files.createTempDirectory(Paths.get("build"), "nei-actual-board-regroup-");
        private final String world, player;
        private final String baselineScope;
        private final int dimension;
        private final List<String> operationIds = new ArrayList<>();
        private final ExecutionPlan withoutGlass;

        SavedRoute(String scope) throws Exception {
            baselineScope = scope;
            Path fixture = Paths.get("src/test/fixtures/nei-board-deleted-glass-route.json");
            JsonObject capture = JsonParser.parseString(new String(Files.readAllBytes(fixture), StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, Object> planData = JSON.fromJson(capture.getAsJsonObject("plan"), new TypeToken<Map<String, Object>>() { }.getType());
            withoutGlass = ExecutionPlan.fromData(planData);
            JsonObject routeData = capture.getAsJsonObject("route");
            world = routeData.get("worldKey").getAsString();
            player = routeData.get("playerUuid").getAsString();
            dimension = routeData.get("dimension").getAsInt();
            routeData.getAsJsonArray("nodes").forEach(node -> operationIds.add(node.getAsJsonObject().get("id").getAsString()));

            // 只为脱敏夹具重算文件键，生产加载器负责解码、归属和绑定完整性检查。
            Method key = SerialRouteStore.class.getDeclaredMethod("key", ExecutionPlan.class, String.class, String.class, int.class);
            key.setAccessible(true);
            routeData.addProperty("key", (String) key.invoke(null, withoutGlass, world, player, dimension));
            Method oldScope = SerialRouteStore.class.getDeclaredMethod("oldScopeKey",
                    String.class, ExecutionPlan.class, String.class, String.class, int.class);
            oldScope.setAccessible(true);
            String fileKey = (String) oldScope.invoke(null, scope, withoutGlass, world, player, dimension);
            capture.addProperty("schema", 1);
            capture.addProperty("scope", fileKey);
            Path baseline = folder.resolve("serial-bookmark-group-" + fileKey + ".json");
            Files.write(baseline, JSON.toJson(capture).getBytes(StandardCharsets.UTF_8));
        }

        ExecutionPlan addGlass(List<JsonObject> restoredRows) {
            JsonObject output = restoredRows.stream().filter(row -> row.get("type").getAsInt() == 1).findFirst().orElseThrow(AssertionError::new);
            JsonObject input = restoredRows.stream().filter(row -> row.get("type").getAsInt() == 2).findFirst().orElseThrow(AssertionError::new);
            JsonObject stack = input.getAsJsonObject("item");
            String name = stack.get("strId").getAsString();
            String sand = name.length() + ":" + name + ":" + stack.get("Damage").getAsInt() + ":null";
            long target = 0;
            List<ExecutionPlan.Node> nodes = new ArrayList<>();
            for (ExecutionPlan.Step step : withoutGlass.treeSteps) {
                ExecutionPlan.Node node = step.node;
                if (node.fluidInputsMbPerRun.containsKey(GLASS)) {
                    target += step.runs * node.fluidInputsMbPerRun.get(GLASS);
                    List<Integer> dependencies = new ArrayList<>(node.dependencies);
                    dependencies.add(GLASS_NODE);
                    node = new ExecutionPlan.Node(node.id, node.recipeKey, node.output, node.target, node.outputPerRun,
                            node.inputsPerRun, node.returnsPerRun, node.fluidInputsMbPerRun, dependencies,
                            true, node.outputKind, node.multipleOutputs, node.catalysts);
                }
                nodes.add(node);
            }
            check(target == 288, "现场固化配方需要 288 mB 熔融玻璃");
            nodes.add(new ExecutionPlan.Node(GLASS_NODE, output.get("recipeId").toString(), GLASS, target, output.get("factor").getAsLong(),
                    Collections.singletonMap(sand, input.get("factor").getAsLong()), Collections.emptyMap(),
                    Collections.emptyMap(), Collections.emptyList(), true, ExecutionPlan.OutputKind.FLUID_MB));
            return ExecutionPlan.compile("fixture-board-readded-glass", nodes, withoutGlass.treeRoots);
        }

        SerialRoute open(ExecutionPlan plan, String scope) throws Exception {
            return SerialRouteStore.openConfiguration(folder, plan, world, player, dimension, scope, false);
        }

        SerialRoute saveWoodDustOnly(String scope) throws Exception {
            SerialRoute all = open(withoutGlass, baselineScope);
            SerialRecipeConfiguration.Group grinding = all.recipes.group(3);
            List<SerialRoute.Node> operations = new ArrayList<>();
            for (SerialRoute.Node node : all.nodes) {
                if (grinding.nodeIds.contains(node.id)) { operations.add(node); }
            }
            SerialRoute wood = all.withNodes(operations).withCatalystBindings(Collections.emptyList())
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(grinding)));
            SerialRouteStore.write(folder, withoutGlass, wood, scope);
            return wood;
        }

        void checkRoute(ExecutionPlan plan, String scope) throws Exception {
            SerialRoute route = open(plan, scope);
            check(route != null && route.recipes.groups.size() == 21 && route.nodes.size() == 70,
                    "正式配置入口必须保留现场 21 个已配置配方和 70 条动作");
            List<String> loadedIds = new ArrayList<>();
            route.nodes.forEach(node -> loadedIds.add(node.id));
            check(operationIds.equals(loadedIds) && route.recipes.group(GLASS_NODE) == null,
                    "逐条保留原动作和顺序，重新加入的提取配方待绑定");
        }
    }

    private static boolean isMoltenGlassExtraction(JsonObject row) {
        JsonObject recipe = row.getAsJsonObject("recipeId");
        return "gt.recipe.fluidextractor".equals(recipe.get("handlerName").getAsString())
                && isMoltenGlass(recipe.getAsJsonObject("result"));
    }

    private static boolean consumesMoltenGlass(JsonObject row) {
        return "gt.recipe.fluidsolidifier".equals(row.getAsJsonObject("recipeId").get("handlerName").getAsString())
                && isMoltenGlass(row.getAsJsonObject("item"));
    }

    private static boolean isMoltenGlass(JsonObject stack) {
        return stack.has("neiFluidName") && "molten.glass".equals(stack.get("neiFluidName").getAsString());
    }

    private static List<JsonObject> copyRows(List<JsonObject> rows) {
        List<JsonObject> copies = new ArrayList<>();
        for (JsonObject row : rows) { copies.add(row.deepCopy()); }
        return copies;
    }

    private static NeiBookmarkGroups.Group group(Object owner, int id, List<JsonObject> rows) {
        List<JsonObject> results = new ArrayList<>();
        List<String> amounts = new ArrayList<>(), recipes = new ArrayList<>();
        List<String> resultKeys = new ArrayList<>();
        for (JsonObject row : rows) {
            JsonObject normalized = row.deepCopy();
            normalized.remove("groupId");
            amounts.add(normalized.toString());
            normalized.remove("multiplier");
            recipes.add(normalized.toString());
            if (row.get("type").getAsInt() == 1) {
                results.add(row);
                resultKeys.add(NeiBookmarkGroups.digest(Collections.singletonList(normalized.toString())));
            }
        }
        return new NeiBookmarkGroups.Group(owner, 0, id, NeiBookmarkGroups.digest(amounts), NeiBookmarkGroups.digest(recipes), results, resultKeys);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) { throw new AssertionError(message); }
    }
}
