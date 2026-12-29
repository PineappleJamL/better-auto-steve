package org.betterautosteve.client;

import org.betterautosteve.client.NeiGenericMachineSelectionTest.Raw;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.plan.ExecutionPlan.Node;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 正式 2.9.1 第 27 组的 105 行原书签和脱敏的配置投影、路线。
 * 世界、玩家、坐标、操作及快照编号均为测试值，保留原配方树内容指纹。重复配方共享书签对象。
 * 存盘文件没有 NEI 物化对象或完整气泡，测试重建字段与最小候选行，不代表实机采集。
 */
public class FormalGroup27Test extends NeiFluidSelectionTest.Fixture {
    private static final Gson JSON = new GsonBuilder().serializeNulls()
            .setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
    private static final Path FIXTURES = Paths.get("src/test/fixtures");
    private final String treeScope;
    private static final String DIAMOND = "17:minecraft:diamond:0:null";
    private static final String NATURA = "17:Natura:barleyFood:4:null";
    private static final String SULFUR = "23:gregtech:gt.metaitem.01:2022:null";
    private static final String LUBRICANT = "9:lubricant:null";
    private static final String WATER = "5:water:null";
    final Map<String, Recipe> recipes = new LinkedHashMap<>();
    private final Map<Object, Map<String, Object>> actual = new IdentityHashMap<>();
    final List<Object> tree = new ArrayList<>();
    final Map<String, String> fluids = new LinkedHashMap<>();
    private final JsonObject saved;
    final ExecutionPlan projection;

    private FormalGroup27Test() throws Exception {
        this(27, 105, 30);
        require(projection.configurationOnly && projection.treeSteps.size() == 35, "现场夹具不完整");
    }

    FormalGroup27Test(int group, int rowCount, int recipeCount) throws Exception {
        this(group, rowCount, recipeCount, true);
    }

    FormalGroup27Test(int group, int rowCount, int recipeCount, boolean loadRoute) throws Exception {
        treeScope = String.format(java.util.Locale.ROOT, "nei-group:00000000-0000-0000-0000-%012d", group);
        String prefix = "formal-group" + group;
        saved = loadRoute ? JsonParser.parseString(new String(Files.readAllBytes(FIXTURES.resolve(prefix + "-route.json")),
                StandardCharsets.UTF_8)).getAsJsonObject() : null;
        projection = loadRoute ? ExecutionPlan.fromData(JSON.fromJson(saved.get("plan"),
                new TypeToken<Map<String, Object>>() { }.getType())) : null;
        List<String> rows = Files.readAllLines(FIXTURES.resolve(prefix + "-bookmarks.jsonl"), StandardCharsets.UTF_8);
        require(rows.size() == rowCount, "现场书签不完整");
        for (String line : rows) {
            JsonObject row = JsonParser.parseString(line).getAsJsonObject();
            require(row.get("groupId").getAsInt() == group, "混入其它书签组");
            JsonObject recipe = row.getAsJsonObject("recipeId");
            recipes.computeIfAbsent(recipe.toString(), ignored -> new Recipe(recipe)).add(row);
        }
        for (Recipe recipe : recipes.values()) { recipe.finish(); }
        require(recipes.size() == recipeCount, "去重后的原配方键数量改变");
    }

    static void require(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }

    private Raw stack(JsonObject item) {
        int count = Integer.parseInt(item.get("Count").getAsString().replace("L", ""));
        boolean fluid = item.has("neiFluidName");
        String name = item.get(fluid ? "neiFluidName" : "strId").getAsString();
        String id = name.length() + ":" + name + ":" + (fluid ? "" : item.get("Damage").getAsInt() + ":") + "null";
        if (fluid) { fluids.put(id, name); }
        return f.raw(id, count);
    }

    @Override public Object materializedRecipe(Object recipe) { return actual.get(recipe); }
    @Override public Object call(Object owner, String name, Object... arguments) throws ReflectiveOperationException {
        if ("getAmount".equals(name) && arguments.length == 0) {
            Map<?, ?> bookmark = (Map<?, ?>) owner;
            return Math.multiplyExact((Long) bookmark.get("factor"), (Long) bookmark.get("multiplier"));
        }
        return delegate.call(owner, name, arguments);
    }
    @Override public String fluidRecipeResultIdentity(Object value) {
        String id = ((Raw) value).identity;
        return fluids.containsKey(id) ? id : null;
    }
    @Override public NeiPlanAdapter.FluidDisplay fluidDisplay(Object value) {
        Raw raw = (Raw) value;
        String fluid = fluids.get(raw.identity);
        return fluid == null ? null : new NeiPlanAdapter.FluidDisplay(fluid, raw.stackSize);
    }
    @Override public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe, Map<String, Long> items,
            Map<String, Long> liquids, Map<String, Long> outputs, Map<String, Long> liquidOutputs,
            Map<String, Long> catalysts, Map<String, Long> outputCandidates) throws ReflectiveOperationException {
        throw new ReflectiveOperationException("物流启动不应重新枚举 GT 同投影配方");
    }

    final class Recipe {
        final Map<String, Object> id = new LinkedHashMap<>();
        final List<Raw> declared = new ArrayList<>();
        final Map<String, Map<String, Object>> inputs = new LinkedHashMap<>(), outputs = new LinkedHashMap<>();
        final List<Object> parts = new ArrayList<>(), results = new ArrayList<>();

        Recipe(JsonObject key) {
            id.put("key", key.toString());
            id.put("handlerName", key.get("handlerName").getAsString());
            key.getAsJsonArray("ingredients").forEach(value -> declared.add(stack(value.getAsJsonObject())));
            id.put("ingredients", declared);
            id.put("result", stack(key.getAsJsonObject("result")));
        }

        void add(JsonObject row) {
            Raw selected = stack(row.getAsJsonObject("item"));
            int factor = row.get("factor").getAsInt();
            Map<String, Object> bookmark = f.item(selected.identity, factor);
            bookmark.put("recipeId", id);
            bookmark.put("fluid", fluids.containsKey(selected.identity));
            bookmark.put("itemStack", selected);
            bookmark.put("multiplier", row.get("multiplier").getAsLong());
            if (row.get("type").getAsInt() == 1) {
                require(outputs.put(selected.identity, bookmark) == null, "重复产物");
                results.add(f.ingredient(selected.identity, factor));
                return;
            }
            require(inputs.put(selected.identity, bookmark) == null, "重复投入");
            // 仅模拟这里存在差异的槽位。原配方键与书签提供身份和用量，二者的槽位关系是测试假设。
            Map<String, Raw> choices = new LinkedHashMap<>();
            Raw representative = representative(selected, factor);
            choices.put(representative.identity, representative);
            choices.put(selected.identity, f.raw(selected.identity, factor));
            // 该书签组 revision 13 的现场配置第 7 节点明确记录了此同槽替代。
            if (NATURA.equals(selected.identity)) { choices.put(SULFUR, f.raw(SULFUR, factor)); }
            bookmark.put("permutations", choices);
            Map<String, Object> part = f.ingredient(representative.identity, representative.stackSize);
            part.put("items", choices.values().toArray());
            parts.add(part);
        }

        private Raw representative(Raw selected, int factor) {
            if (factor == 0) { return f.raw(selected.identity, 0); }
            for (Raw input : declared) { if (input.identity.equals(selected.identity)) { return input; } }
            if (DIAMOND.equals(selected.identity)) { return declared.get(0); }
            if (selected.identity.equals("23:gregtech:gt.metaitem.01:11804:null")
                    || selected.identity.equals("16:minecraft:planks:0:null")) {
                return declared.stream().filter(input -> input.stackSize == factor).findFirst().get();
            }
            if (fluids.containsKey(selected.identity)) {
                return declared.stream().filter(input -> fluids.containsKey(input.identity)).findFirst().get();
            }
            // GT 5.09.54.275 的普通电容、晶体管分别对应 SMD 电容、晶体管。
            require(selected.identity.endsWith(":32718:null") || selected.identity.endsWith(":32717:null"),
                    "未声明的候选映射 " + selected.identity);
            String suffix = selected.identity.endsWith(":32718:null") ? ":32020:null" : ":32018:null";
            return declared.stream().filter(input -> input.identity.endsWith(suffix)).findFirst().get();
        }

        void finish() {
            Map<String, Object> nativeRecipe = new LinkedHashMap<>();
            nativeRecipe.put("handlerName", id.get("handlerName"));
            nativeRecipe.put("recipeId", id);
            nativeRecipe.put("ingredients", parts.toArray());
            nativeRecipe.put("results", results.toArray());
            actual.put(id, nativeRecipe);
        }
    }

    static long factor(Map<String, Object> entry) { return (Long) entry.get("factor"); }

    Object append(Object parent, Map<String, Object> ingredient, Map<String, Object> preferred, long requested) {
        Map<String, Object> node = new LinkedHashMap<>(f.leafA);
        node.put("ingrItem", ingredient);
        node.put("prefItem", preferred);
        node.put("requestedAmount", requested);
        node.put("producedAmount", requested);
        node.put("multiplier", preferred == null ? requested : (requested + factor(preferred) - 1) / factor(preferred));
        node.put("isFluidDisplay", ingredient.get("fluid"));
        tree.add(node);
        if (parent != null) {
            f.parents.put(node, parent);
            f.children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(node);
        }
        return node;
    }

    private void branch(Node savedNode, Object parent, Map<String, Object> incoming, boolean isolated) {
        Recipe recipe = recipes.get(savedNode.recipeKey);
        Map<String, Object> preferred = recipe.outputs.get(savedNode.output);
        require(preferred != null, "书签没有节点 " + savedNode.id + " 的产物");
        Object here = append(parent, incoming == null ? preferred : incoming, preferred,
                isolated ? factor(preferred) : savedNode.target);
        Map<String, Map<String, Object>> pending = new LinkedHashMap<>(recipe.inputs);
        pending.values().removeIf(input -> factor(input) == 0);
        while (!pending.isEmpty()) {
            int index = tree.size();
            Node child = isolated ? null : SerialRecipeConfiguration.recipe(projection, index);
            String identity = isolated ? null : child == null ? projection.stockOnlyNodes.get(index) : child.output;
            // 投影只保存非零叶子。被上一分支余量抵扣的两个叶子按原书签顺序重建。
            if (identity == null) {
                require(isolated || index == 56 || index == 57, "缺少叶子 " + index);
                identity = pending.keySet().iterator().next();
            }
            if (savedNode.id == 18 && LUBRICANT.equals(identity) && pending.containsKey(WATER)) { identity = WATER; }
            Map<String, Object> input = pending.remove(identity);
            require(input != null, "节点 " + savedNode.id + " 输入与树号 " + index + " 不一致");
            if (child != null) {
                require(savedNode.dependencies.contains(index), "意外的上游节点 " + index);
                branch(child, here, input, false);
            } else {
                Map<String, Long> amounts = fluids.containsKey(identity) ? savedNode.fluidInputsMbPerRun : savedNode.inputsPerRun;
                long total = savedNode.id == 18 && WATER.equals(identity) ? 674 : amounts.getOrDefault(identity, 0L);
                append(here, input, null, isolated ? factor(input) : total);
            }
        }
    }

    private ExecutionPlan capture(Node isolated) throws ReflectiveOperationException {
        f.children.clear();
        f.parents.clear();
        tree.clear();
        boolean full = isolated == null;
        branch(full ? SerialRecipeConfiguration.recipe(projection, 0) : isolated, null, null, !full);
        List<Object> inputs = new ArrayList<>(), outputs = new ArrayList<>();
        for (Recipe recipe : full ? recipes.values() : Collections.singleton(recipes.get(isolated.recipeKey))) {
            inputs.addAll(recipe.inputs.values());
            outputs.addAll(recipe.outputs.values());
        }
        f.math.put("items", tree);
        f.math.put("rootSlots", Collections.singletonList(tree.get(0)));
        f.math.put("recipeIngredients", inputs);
        f.math.put("recipeResults", outputs);
        if (full) { require(tree.size() == 65, "树中应有 35 个配方和 30 个叶子"); }
        ExecutionPlan plan = adapter.captureLogisticsFields(f.screen, "group-27").routes.plan;
        require(plan.unavailableRecipes.isEmpty(), "尚未解析 " + plan.unavailableRecipes);
        return plan;
    }

    SerialRoute bind(ExecutionPlan current) throws Exception {
        // 只重建脱敏后的文件键。路线归属、候选和数量均由生产读取器核对。
        JsonObject route = saved.getAsJsonObject("route");
        String world = route.get("worldKey").getAsString(), player = route.get("playerUuid").getAsString();
        int dimension = route.get("dimension").getAsInt();
        Method key = SerialRouteStore.class.getDeclaredMethod("key", ExecutionPlan.class, String.class, String.class, int.class);
        Method scopeKey = SerialRouteStore.class.getDeclaredMethod("scopeKey", String.class, String.class, String.class, int.class);
        key.setAccessible(true);
        scopeKey.setAccessible(true);
        route.addProperty("key", (String) key.invoke(null, projection, world, player, dimension));
        String scope = (String) scopeKey.invoke(null, treeScope, world, player, dimension);
        saved.addProperty("scope", scope);
        Path dir = Files.createTempDirectory(Paths.get("build"), "formal-group-");
        Path file = dir.resolve("serial-bookmark-group-v2-" + scope + ".json");
        byte[] before = JSON.toJson(saved).getBytes(StandardCharsets.UTF_8);
        try {
            Files.write(file, before);
            SerialRoute loaded = SerialRouteStore.readForSupply(dir, current, world, player, dimension, treeScope);
            require(java.util.Arrays.equals(before, Files.readAllBytes(file)), "读取改变了保存的投影");
            return loaded;
        } finally {
            Files.deleteIfExists(file);
            Files.delete(dir);
        }
    }

    private RecipeTreeSnapshot previousSnapshot(RecipeTreeSnapshot current) {
        // 旧配置的 38、47 仅保存了未知产率占位值。单独模拟这两行缺失输出元数据，保留所有树字段。
        return withoutOutputMetadata(current, 38, 47);
    }

    private RecipeTreeSnapshot withoutOutputMetadata(RecipeTreeSnapshot current, int... ids) {
        List<RecipeTreeSnapshot.Node> nodes = new ArrayList<>(current.nodes);
        for (int id : ids) {
            RecipeTreeSnapshot.Node node = nodes.get(id);
            require(node.outputMetadataKnown, "负例要移除已知输出 " + id);
            nodes.set(id, new RecipeTreeSnapshot.Node(id, node.parentId, node.children, node.requestedAmount,
                    node.fluidDisplay, node.inputFluidAmountMb, node.preferredFluidAmountMb, node.recipeKey,
                    node.inputIdentity, node.preferredIdentity, node.catalysts, node.multipleOutputs, false,
                    node.circuitDefault, Collections.emptyMap(), Collections.emptyMap()));
        }
        return current.withOutputMetadata(nodes);
    }

    private void checkSnapshotUpgrade(RecipeTreeSnapshot current, RecipeTreeSnapshot previous, ExecutionPlan plan) {
        require(current.matchesConfigurationPlan(projection), "当期快照应接受旧产率占位 " + current.configurationTreeMismatch(projection));
        require(StationBindings.sameConfigurationTree(projection, plan, current), "旧配置未能在当前快照中恢复");
        require(!previous.matchesConfigurationPlan(current.configurationProjection()), "已知产率不能向未知占位退化");
        RecipeTreeSnapshot degraded = withoutOutputMetadata(current, 31);
        require(!degraded.matchesConfigurationPlan(projection)
                && !StationBindings.sameConfigurationTree(projection, plan, degraded), "恢复旧产率时不可丢掉已知的钻石粉输出");

        // 配方键未变，同一槽位改选工业钻石仍然改变了当前树。
        List<RecipeTreeSnapshot.Node> changed = new ArrayList<>(current.nodes);
        RecipeTreeSnapshot.Node leaf = changed.get(32);
        String industrial = recipes.get(changed.get(31).recipeKey).declared.get(0).identity;
        require(leaf.parentId == 31 && DIAMOND.equals(leaf.inputIdentity) && !DIAMOND.equals(industrial), "钻石候选前提");
        changed.set(32, new RecipeTreeSnapshot.Node(leaf.id, leaf.parentId, leaf.children, leaf.requestedAmount,
                leaf.fluidDisplay, leaf.inputFluidAmountMb, leaf.preferredFluidAmountMb, leaf.recipeKey,
                industrial, leaf.preferredIdentity, leaf.catalysts, leaf.multipleOutputs, leaf.outputMetadataKnown,
                leaf.circuitDefault, leaf.outputItemsPerRun, leaf.outputFluidsMbPerRun));
        RecipeTreeSnapshot reselected = new RecipeTreeSnapshot(current.snapshotId, current.roots, changed);
        require(!reselected.matchesConfigurationPlan(projection)
                && !StationBindings.sameConfigurationTree(projection, plan, reselected), "同槽改选不能沿用旧配置授权");
    }

    private void run() throws Exception {
        List<String> failures = new ArrayList<>();
        for (ExecutionPlan.Step step : projection.treeSteps) {
            Node node = step.node;
            try {
                Node single = capture(node).treeSteps.get(0).node;
                require(single.output.equals(node.output) && single.recipeKey.equals(node.recipeKey), "路线漂移");
                System.out.println("group=27 node=" + node.id + " yield=" + single.outputPerRun + " output=" + single.output);
            } catch (ReflectiveOperationException | RuntimeException | AssertionError error) {
                failures.add("node=" + node.id + " " + error.getMessage());
            }
        }
        if (!failures.isEmpty()) { throw new AssertionError(String.join("\n", failures)); }
        ExecutionPlan plan = capture(null);
        RecipeTreeSnapshot snapshot = adapter.captureTreeSnapshotFields(f.screen, "group-27");
        String mismatch = snapshot.configurationTreeMismatch(plan);
        require(mismatch.isEmpty(), "快照与物流计划不符 " + mismatch);
        require(StationBindings.sameConfigurationTree(snapshot.configurationProjection(), plan, snapshot), "当前配置与物流计划不同树");
        RecipeTreeSnapshot previous = previousSnapshot(snapshot);
        require(previous.matchesConfigurationPlan(projection), "旧配置指纹不符 " + previous.configurationProjection().configurationSnapshotKey);
        RecipeTreeSnapshot withoutUnits = new RecipeTreeSnapshot(previous.snapshotId, previous.roots, previous.nodes);
        require(withoutUnits.matchesConfigurationPlan(projection) && !withoutUnits.matchesConfigurationTree(plan),
                "旧格式可校验原只读投影，但缺少零需求单份量时不能直接复用严格计划");
        require(StationBindings.sameConfigurationTree(projection, plan, previous), "保存路线与物流计划不是同一棵树");
        checkSnapshotUpgrade(snapshot, previous, plan);
        require(!plan.configurationOnly && plan.treeSteps.size() == 35, "完整物流计划必须保留 35 个配方");
        require(SerialRecipeConfiguration.recipe(plan, 31).inputsPerRun.equals(Collections.singletonMap(DIAMOND, 1L)),
                "磨粉回收按书签选中的普通钻石投入一件");
        require(SerialRecipeConfiguration.recipe(plan, 38).outputPerRun == 8
                && SerialRecipeConfiguration.recipe(plan, 47).outputPerRun == 6, "不能使用配置投影的占位产率");
        require(SerialRecipeConfiguration.recipe(plan, 54).inputsPerRun.size() == 1
                && SerialRecipeConfiguration.recipe(plan, 55).inputsPerRun.size() == 2, "零需求分支仍保留单次投入");
        SerialRoute bound = bind(plan);
        require(bound != null && bound.recipes.groups.size() == 35 && bound.nodes.size() == 115,
                "投影转换丢失绑定 " + (bound == null ? "null" : bound.recipes.groups.size() + "/" + bound.nodes.size()));
        require(bound.configurationProblem().isEmpty(), bound.configurationProblem());
        checkStart(plan,bound);
        int inputCount = 0;
        for (SerialRoute.Node operation : bound.nodes) {
            if (!operation.kind.input()) { continue; }
            inputCount++;
            int id = bound.recipes.groupFor(operation.id).recipeNodeId;
            Node node = SerialRecipeConfiguration.recipe(plan, id);
            if (id == 31) {
                String industrial = recipes.get(node.recipeKey).declared.get(0).identity;
                require(node.verifiedAlternativeAmounts.isEmpty()
                        && SerialRecipeCapacity.unverifiedInputs(node, bound.recipes.group(id), operation).contains(industrial),
                        "与钻石等量的工业钻石也须进入本轮物理槽容量核验");
            }
            Map<String, Long> amounts = operation.kind.fluid() ? node.fluidInputsMbPerRun : node.inputsPerRun;
            require(amounts.getOrDefault(operation.identity, -1L) == operation.amount, "单份投入量不符 " + id + " " + operation.identity);
        }
        require(inputCount == 64, "应核对完整的 64 项实际投入量，读到 " + inputCount);
        Node root = SerialRecipeConfiguration.recipe(plan, 0);
        require(root.target == 16 && root.fluidInputsMbPerRun.equals(Collections.singletonMap("10:molten.tin:null", 144L)),
                "根目标与当前锡用量");
        SerialRecipePlan.Result enough = SerialRecipePlan.calculate(plan, bound, Collections.singletonMap(root.output, 16L),
                Collections.emptyMap());
        require(enough.runs.isEmpty() && enough.missing.isEmpty(), "目标现货充足不重复生产");
        SerialRecipePlan.Result empty = SerialRecipePlan.calculate(plan, bound, Collections.emptyMap(), Collections.emptyMap());
        require(!empty.missing.isEmpty() && empty.runs.get(0) == 16L, "空库存应进入缺料计算");
        require(empty.runs.get(20) == 1L && empty.runs.get(51) == 2L
                && !empty.runs.containsKey(54) && !empty.runs.containsKey(55), "副产物和前序余产必须抵扣重复分支");
        require(empty.runs.get(38) == 8L && empty.runs.get(47) == 11L, "两种电路零件按各自单份产率补齐");
        checkSingleDiamond(plan);
        checkStoredCells(capture(null));
        new FormalGroup27Test().checkWaterSelection();
        checkStockAndUnresolvedBranch(plan);
        System.out.println("FormalGroup27Test passed: 35 recipe nodes / 115 route operations / 105 bookmarks");
    }

    private void checkSingleDiamond(ExecutionPlan dual) throws Exception {
        Recipe recipe = recipes.get(SerialRecipeConfiguration.recipe(dual, 31).recipeKey);
        String industrial = recipe.declared.get(0).identity;
        Map<String, Object> bookmark = recipe.inputs.get(DIAMOND);
        bookmark.put("permutations", Collections.singletonMap(DIAMOND, f.raw(DIAMOND, 1)));
        for (String visible : new String[]{industrial, DIAMOND}) {
            actual.get(recipe.id).put("ingredients", new Object[]{f.ingredient(visible, 1)});
            ExecutionPlan single = capture(null);
            Node grinder = SerialRecipeConfiguration.recipe(single, 31);
            require(grinder.inputsPerRun.equals(Collections.singletonMap(DIAMOND, 1L))
                    && grinder.verifiedItemAlternatives.isEmpty(), "单候选不应扩大为配方键代表物");
            SerialRoute route = bind(single);
            checkStart(single, route);
            SerialRecipePlan.Result empty = SerialRecipePlan.calculate(single, route, Collections.emptyMap(), Collections.emptyMap());
            require(!empty.missing.isEmpty() && empty.runs.get(31) == 1L, "普通钻石单候选应进入实际缺料计算");
        }
    }

    // 采用现场导出的逐机容量，不能让不同机器共用测试默认的 4000 mB。
    static void setTankCapacities(SerialRouteWorldPortTest.FakeAccess access,SerialRoute route){
        for(SerialRoute.Node node:route.nodes){
            if(node.collection!=null){
                for(GenericFluidPort.Address at:node.collection.fluidPorts){
                    for(SerialRoute.Resource resource:node.collection.resources){
                        if(!resource.fluid){continue;}
                        SerialRecipeConfiguration.Capacity capacity=route.recipes.groupFor(node.id).capacities.get(
                                SerialRecipeConfiguration.fluidKey(at,resource.identity));
                        if(capacity!=null){access.capacityByPort.put(at.physicalOwnerId(),Math.toIntExact(capacity.tankCapacity));}
                    }
                }
            }
            if(node.kind!=SerialRoute.Kind.FLUID_OUTPUT){continue;}
            SerialRecipeConfiguration.Capacity saved=route.recipes.groupFor(node.id).capacities.get(
                    SerialRecipeConfiguration.fluidKey(node.fluid,node.identity));
            if(saved!=null){access.capacityByPort.put(node.fluid.physicalOwnerId(),Math.toIntExact(saved.tankCapacity));}
        }
    }

    private void checkStart(ExecutionPlan plan, SerialRoute route) throws Exception {
        Map<String,Object> state=new LinkedHashMap<>();
        state.put("hostState","READY");state.put("worldKey",route.worldKey);state.put("episode","test");
        state.put("playerUuid",route.playerUuid);state.put("dimension",route.dimension);
        require(TaskControlClient.hasConfiguredSerialRoute(route,null)
                &&TaskControlClient.serialStartReason(route,state,null,plan).isEmpty(),"分组路线在就绪世界应允许开始");
        ExecutionPlan clicked=TaskControlClient.captureForAction(false,state,
                java.util.Arrays.asList(route.worldKey,"test",route.playerUuid,route.dimension),true,
                (screen,id)->adapter.captureLogisticsFields(screen,id).routes.plan,f.screen,plan,
                ()->{throw new AssertionError("不应暂停");},command->{throw new AssertionError("不应发命令");});
        ExecutionPlan handoff=adapter.captureLogisticsFields(f.screen,clicked.snapshotId).routes.plan;
        require(plan.sameTreeAndScope(clicked)&&TaskControlClient.treeContextReason(clicked,handoff).isEmpty(),
                "预览、点击和关窗复读必须一致");
        clicked.requireSerialOutputCompatibility(null,route);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        setTankCapacities(access,route);
        access.fluidTotals=Collections.emptyMap();access.realFluid=true;access.fluidAmount=0;
        try {
            int outputPorts=0;
            for(SerialRoute.Node node:route.nodes){
                if(node.kind!=SerialRoute.Kind.FLUID_OUTPUT){continue;}
                GenericFluidPort.Observation empty=access.pollFluid(node.fluid,node.identity,false);
                require(empty.address.toData().equals(node.fluid.toData())&&node.identity.equals(empty.checkedFluidIdentity)
                        &&Boolean.FALSE.equals(empty.fillDirection)&&empty.tanks.size()==1&&empty.tanks.get(0).amountMb==0,
                        "盘点应按每个已配置的实际输出口返回空罐");
                outputPorts++;
            }
            require(outputPorts==2,"原树的两个流体输出口都应参与盘点");
            CatalystLedger ledger=new CatalystLedger(access.file.getParent(),route,clicked);
            CatalystRunFile file=new CatalystRunFile(ledger,Runnable::run);
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->1L,route,clicked,"test",null,
                    Collections.emptyList(),file,noMoves());
            SerialRouteRun run=SerialRouteRun.withCatalysts(route,port);
            require(run.running(),"已配置催化剂的路线应进入本轮盘点");
            for(int i=0;i<256&&run.running()&&run.missing()==null;i++){run.tick();}
            require(run.missing()!=null&&access.goalPolls>0&&access.transferAttempts==0&&access.fluidWrites==0,
                    "空背包应在盘点后报告缺料，不能搬运 "+run.status());
            System.out.println("group=27 preview=ready click=consistent handoff=consistent inventory=missing transfers=0");
        } finally { Files.deleteIfExists(access.file.getParent()); }
    }

    private static SerialRouteWorldPort.CatalystOperations noMoves() {
        return new SerialRouteWorldPort.CatalystOperations(){
            @Override public SerialRouteRun.Progress prepare(CatalystRouteBindings.Stage stage,CatalystRunFile checkpoint,
                    SerialRouteWorldPort.CatalystSupply supply){throw new AssertionError("盘点不能装模");}
            @Override public void requireInPlace(CatalystRouteBindings.Stage stage){throw new AssertionError("盘点不能投料");}
            @Override public SerialRouteRun.Progress returnCatalysts(CatalystLedger.Snapshot snapshot,CatalystRunFile checkpoint,
                    SerialRouteWorldPort.CatalystSupply supply){throw new AssertionError("空载不应返还");}
        };
    }

    private void checkWaterSelection() throws Exception {
        Recipe saw = recipes.get(SerialRecipeConfiguration.recipe(projection, 18).recipeKey);
        Map<String, Object> selected = saw.inputs.remove(LUBRICANT);
        selected.put("itemStack", f.raw(WATER, 337));
        selected.put("factor", 337L);
        saw.inputs.put(WATER, selected);
        ExecutionPlan current = capture(null);
        Node switched = SerialRecipeConfiguration.recipe(current, 18);
        require(switched.fluidInputsMbPerRun.equals(Collections.singletonMap(WATER, 337L))
                && switched.alternativeFluidAmount(WATER, LUBRICANT) == 84, "换水后仍须保留润滑油单份量");
        RecipeTreeSnapshot snapshot=adapter.captureTreeSnapshotFields(f.screen,"group-27");
        StationBindings projected=StationBindings.empty(snapshot.configurationProjection(),"world","test",
                "00000000-0000-0000-0000-000000000001",180);
        NeiPlanAdapter.RouteSelections reopened=ConfigurationClient.configurationRoutes(snapshot,projected,
                ()->adapter.captureLogisticsFields(f.screen,"group-27").routes);
        require(!reopened.plan.configurationOnly&&current.sameTreeAndScope(reopened.plan),"重开配置必须核验候选单份量");
        SerialRoute rebound = bind(reopened.plan);
        System.out.println("group=27 selected=water groups=" + rebound.recipes.groups.size() + " steps=" + rebound.nodes.size());
        require(rebound.recipes.groups.size() == 35 && rebound.nodes.size() == 115, "换水丢失原配置");
        SerialRoute.Node step = rebound.nodes.get(57);
        require(WATER.equals(step.identity) && step.amount == 337 && step.kind == SerialRoute.Kind.FLUID_INPUT,
                "第 58 步应保留原输入口并切换到水的每份数量");
        checkStart(current, rebound);
        checkStoredCells(current);
        selected.put("itemStack", f.raw(WATER, 337 * 8));
        selected.put("multiplier", 2L);
        Node resized = SerialRecipeConfiguration.recipe(capture(null), 18);
        require(resized.fluidInputsMbPerRun.equals(switched.fluidInputsMbPerRun)
                && resized.alternativeFluidAmount(WATER, LUBRICANT) == 84,
                "旧八份显示栈调为两份后，水和润滑油仍须分别按 337 和 84 计算");
    }

    private void checkStoredCells(ExecutionPlan plan) throws Exception {
        SerialRoute route = bind(plan);
        SerialRecipeConfiguration.Group group = route.recipes.group(7);
        SerialRoute.Node input = route.nodes.get(17);
        require(group.nodeIds.contains(input.id) && NATURA.equals(input.identity)
                && SerialRecipeCapacity.unverifiedInputs(SerialRecipeConfiguration.recipe(plan, 7), group, input)
                        .equals(Collections.singletonList(SULFUR))
                && SerialRecipePlan.singleMachine(group, route.nodes), "当前同槽硫磺候选未进入启动容量核对");
        // 复现旧盘点只见容器外壳、独立流体仓导致同槽候选未核实的对照。
        Map<String, Long> expected = new LinkedHashMap<>();
        expected.put("14:molten.plastic:null", 6480L);
        expected.put(NATURA, 8L);
        expected.put("6:oxygen:null", 24000L);
        boolean water = WATER.equals(route.nodes.get(57).identity);
        expected.put(WATER, water ? 8711L : 8037L);
        expected.put("8:chlorine:null", 12000L);
        if (!water) { expected.put(LUBRICANT, 168L); }
        expected.put("10:molten.tin:null", 2304L);
        checkWarehouse(plan, route, false, 0, expected);
        // 以同一物品槽的容量模拟启动时的样本核验，实体插入许可仍须实机检查。
        Map<String, SerialRecipeConfiguration.Capacity> caps = new LinkedHashMap<>(group.capacities);
        caps.put(SerialRecipeConfiguration.alternativeItemKey(input.item, NATURA, SULFUR),
                SerialRecipeConfiguration.Capacity.item(64, 64));
        SerialRoute verified = route.withRecipes(route.recipes.withGroup(group.withCapacities(caps)));
        checkWarehouse(plan, verified, true, 0, Collections.emptyMap());
        checkWarehouse(plan, verified, true, 100, Collections.emptyMap());
        checkWarehouse(plan, verified, true, 168, Collections.emptyMap());
    }

    private static void stock(SerialRouteWorldPortTest.FakeAccess access, Endpoint chest, int slot, String item, int count) {
        access.values.put(chest.inventorySlot(54, slot, -1).physicalSlotId(), new Stack(item, count, 64, 64));
    }

    private static void cells(SerialRouteWorldPortTest.FakeAccess access, Endpoint chest, int slot, String liquid, int mb, int count) {
        // 不伪造 NBT 序列化规则，使用测试身份和真实的单件 mB、堆叠数量作为原生读取替身。
        String cell = "IC2:itemFluidCell@0/" + liquid + "/" + mb;
        access.knownCarrierContents.put(cell, new Contents(liquid.length() + ":" + liquid + ":null", mb, true));
        stock(access, chest, slot, cell, count);
    }

    private static void checkWarehouse(ExecutionPlan plan, SerialRoute route, boolean inspect, int added,
            Map<String, Long> expected) throws Exception {
        SerialRouteWorldPortTest.FakeAccess access = new SerialRouteWorldPortTest.FakeAccess();
        setTankCapacities(access,route);
        access.delayWalk=true;
        access.fluidTotals = Collections.emptyMap();access.realFluid = true;access.fluidAmount = 0;access.autoProduce = false;
        Endpoint lower = Endpoint.doubleChest(route.worldKey, route.dimension, 8, 64, 19, 1, 0);
        Endpoint upper = Endpoint.doubleChest(route.worldKey, route.dimension, 8, 65, 19, 1, 0);
        StationBindings stations = StationBindings.empty(plan, route.worldKey, "test", route.playerUuid, route.dimension)
                .putStorageContainer(lower, 54).putStorageContainer(upper, 54);
        // 12 月 21 日 11:01:37 区块快照的两只双箱。上箱为空，润滑油是后续模拟补入的对照。
        int[] damage = {2022,2022,2022,2032,2037,2039,2054,2697,2699,2856,2856,11035,11057,11308};
        for (int i = 0; i < damage.length; i++) { stock(access, lower, i, "23:gregtech:gt.metaitem.01:" + damage[i] + ":null", 64); }
        for (int i = 14; i <= 15; i++) { cells(access, lower, i, "chlorine", 1000, 64); }
        for (int i = 16; i <= 18; i++) { cells(access, lower, i, "oxygen", 1000, 64); }
        cells(access, lower, 19, "hydrogen", 1000, 64);
        cells(access, lower, 20, "molten.tin", 216, 1);
        stock(access, lower, 21, "IC2:itemFluidCell@0/empty", 53);
        cells(access, lower, 22, "molten.plastic", 1000, 63);
        cells(access, lower, 23, "molten.plastic", 864, 1);
        for (int i = 24; i <= 26; i++) { cells(access, lower, i, "water", 1000, 64); }
        cells(access, lower, 27, "molten.plastic", 648, 1);
        cells(access, lower, 28, "molten.tin", 1000, 9);
        stock(access, lower, 29, DIAMOND, 64);
        stock(access, lower, 30, "20:minecraft:gold_ingot:0:null", 64);
        stock(access, lower, 32, SULFUR, 64);
        stock(access, lower, 33, "23:gregtech:gt.metaitem.01:2032:null", 64);
        if (added > 0) { cells(access, upper, 0, "lubricant", added, 1); }
        if (!inspect) { access.knownCarrierContents.clear(); }
        try {
            CatalystLedger ledger = new CatalystLedger(access.file.getParent(), route, plan);
            CatalystRunFile checkpoint=new CatalystRunFile(ledger,Runnable::run);
            SerialRouteWorldPort port = new SerialRouteWorldPort(access, () -> access.sequence, route, plan, "test", stations,
                    Collections.emptyList(), checkpoint, noMoves());
            Boolean met = null;
            for (int i = 0; i < 512 && met == null; i++) { access.sequence++;met = port.goalMet(); }
            require(Boolean.FALSE.equals(met) && access.groupReads >= 2 && access.transferAttempts == 0 && access.fluidWrites == 0,
                    "应检查两只双箱并停在本轮实际搬运前");
            Map<String, Long> missing = new LinkedHashMap<>();
            if (port.preflightMissing() != null) {
                for (Map<String, Object> row : port.preflightMissing().reasonItems) {
                    missing.merge((String)row.get("identity"), (Long)row.get("amount"), Math::addExact);
                }
            }
            require(expected.equals(missing), "第 27 组双箱缺口不符 " + added + " mB " + missing);
            require(!missing.isEmpty() || route.nodes.stream().anyMatch(node -> port.plannedNode(node) != null),
                    "补足润滑油后应选出首批执行节点");
            if(inspect&&added==0){
                java.lang.reflect.Field routeField=SerialRouteWorldPort.class.getDeclaredField("route");
                routeField.setAccessible(true);
                SerialRoute verified=(SerialRoute)routeField.get(port);
                String bound=route.nodes.get(57).identity;
                Map<String,Map<String,Long>> budgets=WATER.equals(bound)?Collections.emptyMap():
                        Collections.singletonMap(bound,Collections.singletonMap(WATER,674L));
                SerialRecipePlan.Batch batch=SerialRecipePlan.batch(plan,verified,18,2,16,Collections.emptyMap(),budgets);
                require(batch.nodes.stream().anyMatch(node->node.id.equals(route.nodes.get(57).id)
                        &&WATER.equals(node.identity)&&node.amount==674),"实际批次未按两份水冻结");
                List<String> ids=new ArrayList<>();
                for(SerialRoute.Node operation:batch.nodes){ids.add(operation.id);}
                SerialRoute.Node first=batch.nodes.get(0);
                int index=0;
                while(!route.nodes.get(index).id.equals(first.id)){index++;}
                CatalystLedger.Snapshot draft=checkpoint.poll().withBatch(18,2,ids,batch.maximumPrimaryItems,
                        batch.machineItemUse,batch.machineFluidUse).withProgress(index,first.kind.input()?first.amount:0,0);
                try{
                    checkpoint.save(draft);
                    require(checkpoint.poll().revision==1,"到站核验的水容量必须被写前记录接受");
                    try{
                        checkpoint.freezeCapacities(verified.recipes);
                        throw new AssertionError("首笔记录落盘后不得替换容量");
                    }catch(IllegalStateException expectedRejection){
                        require(expectedRejection.getMessage().contains("写前记录"),"应在原记录边界拒绝");
                    }
                }finally{Files.deleteIfExists(ledger.file());}
                firstMoldTrip(access,plan,verified,stations,false);
                stock(access,upper,35,"23:gregtech:gt.metaitem.01:32301:null",1);
                firstMoldTrip(access,plan,verified,stations,true);
            }
            System.out.println("group=27 inspect=" + inspect + " lubricantAdded=" + added + " missing=" + missing);
        } finally { Files.deleteIfExists(access.file.getParent()); }
    }

    private static void firstMoldTrip(SerialRouteWorldPortTest.FakeAccess access,ExecutionPlan plan,SerialRoute route,
            StationBindings stations,boolean available)throws Exception {
        String mold="23:gregtech:gt.metaitem.01:32301:null";
        Endpoint machine=route.catalystBindings.get(0).catalystSlots.get(mold);
        SerialRoute.Node inlet=route.nodes.get(1);
        access.fluidTankCapacity=Math.toIntExact(route.recipes.groupFor(inlet.id).capacities.get(
                SerialRecipeConfiguration.fluidKey(inlet.fluid,inlet.identity)).tankCapacity);
        CatalystLedger ledger=new CatalystLedger(access.file.getParent(),route,plan);
        access.catalystLedger=ledger;
        CatalystMachineOperations operations=new CatalystMachineOperations(new CatalystMachineOperations.Machine(){
            @Override public boolean reach(Endpoint endpoint){return access.reach(endpoint);}
            @Override public Stack inspect(Endpoint slot){
                require(access.walk==null&&access.arrived.x==slot.x&&access.arrived.z==slot.z,"不能离站读模具槽");
                return access.values.getOrDefault(slot.physicalSlotId(),new Stack(null,0,64,64));
            }
            @Override public SerialRouteRun.Progress move(CatalystLedger.Debt debt,boolean install,int slot,int amount,
                    CatalystRunFile file)throws Exception {
                require(available&&install&&amount==1&&mold.equals(debt.identity)&&mold.equals(access.bag.get(slot).item)
                        &&access.walk==null&&access.arrived.physicalInventoryId().equals(machine.physicalInventoryId()),
                        "取一件板模后才允许申请装模");
                return SerialRouteRun.Progress.blocked("测试止于原生装模前");
            }
        },ledger);
        try{
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"test",stations,
                    Collections.emptyList(),new CatalystRunFile(ledger,Runnable::run),operations);
            SerialRouteRun run=SerialRouteRun.withCatalysts(route,port);
            for(int tick=0;tick<1024&&run.running();tick++){access.sequence++;run.tick();}
            Map<String,Object> status=run.status();
            require("BLOCKED".equals(status.get("phase"))&&"NONE".equals(status.get("feedState"))
                    &&"gt.recipe.fluidsolidifier".equals(status.get("failureMachine"))
                    &&String.valueOf(status.get("reason")).contains(available?"测试止于原生装模前":"缺少催化剂")
                    &&access.actions.equals(available?Collections.singletonList("TAKE"):Collections.emptyList())
                    &&access.fluidWrites==0&&ledger.read().pending==null,"首批跨站装模失败 "+status);
            System.out.println("group=27 mold="+available+" actions="+access.actions+" stop="+status.get("reason"));
        }finally{Files.deleteIfExists(ledger.file());}
    }

    private void checkStockAndUnresolvedBranch(ExecutionPlan plan) throws Exception {
        Node grinder = SerialRecipeConfiguration.recipe(plan, 31);
        Recipe recipe = recipes.get(grinder.recipeKey);
        // 当前树及输出仍可核实，只有磨粉投入槽临时读不到。先经过玩家开始时的同树核验。
        actual.get(recipe.id).put("ingredients", new Object[0]);
        RecipeTreeSnapshot current = adapter.captureTreeSnapshotFields(f.screen, "group-27-input-missing");
        ExecutionPlan unreadableInput = adapter.captureLogisticsFields(f.screen, "group-27-input-missing").routes.plan;
        require(current.matchesConfigurationPlan(projection)
                && StationBindings.sameConfigurationTree(projection, unreadableInput, current), "缺失投入槽不应改变已核实的树");
        checkStock(grinder, unreadableInput, plan);

        // 整个物化对象缺失时只能单测计划层。已知输出退化的同树核验由 checkSnapshotUpgrade 单独拒绝。
        actual.remove(recipe.id);
        ExecutionPlan unresolved = adapter.captureLogisticsFields(f.screen, "group-27-unresolved").routes.plan;
        checkStock(grinder, unresolved, plan);
    }

    private void checkStock(Node grinder, ExecutionPlan unresolved, ExecutionPlan plan) throws Exception {
        require(unresolved.unavailableRecipes.keySet().equals(Collections.singleton(31)), "仅磨粉回收应待核查");
        SerialRoute bound = bind(unresolved);
        require(bound.nodes.size() == 115, "一个节点无法解析不应清空已绑定路线");
        Map<String, Long> items = new LinkedHashMap<>(), liquids = new LinkedHashMap<>();
        for (String leaf : projection.stockOnlyNodes.values()) {
            (fluids.containsKey(leaf) ? liquids : items).put(leaf, 100000L);
        }
        for (ExecutionPlan.Step step : plan.treeSteps) { items.putAll(step.node.catalysts); }
        items.put(grinder.output, 1L);
        SerialRecipePlan.Result stocked = SerialRecipePlan.calculate(unresolved, bound, items, liquids);
        require(stocked.missing.isEmpty() && stocked.runs.get(0) == 16L && !stocked.runs.containsKey(31),
                "已有一份钻石粉应跳过未解析的磨粉节点");
        items.remove(grinder.output);
        try {
            SerialRecipePlan.calculate(unresolved, bound, items, liquids);
            throw new AssertionError("普通钻石不能替代未核实的磨粉产物");
        } catch (IllegalArgumentException blocked) {
            require(blocked.getMessage().contains("31"), "缺少钻石粉时应定位未解析的第 31 节点");
        }
    }

    static Node capturedRecipe(int id) throws Exception {
        return SerialRecipeConfiguration.recipe(new FormalGroup27Test().capture(null), id);
    }

    public static void main(String[] args) throws Exception { new FormalGroup27Test().run(); }
}
