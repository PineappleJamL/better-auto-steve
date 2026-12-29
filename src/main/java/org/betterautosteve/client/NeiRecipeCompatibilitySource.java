package org.betterautosteve.client;

import com.google.gson.Gson;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只读枚举 NEI 两个正规 handler 注册表；不可见的模组私有注册源会记入覆盖缺口。 */
final class NeiRecipeCompatibilitySource implements RecipeCompatibilityScan.Source {
    private static final int MAX_FAILURE_CAUSE_NODES = 16;
    private static final String NEI = "codechicken.nei.recipe.";
    private static final String GT = "gregtech.nei.GTNEIDefaultHandler";
    private static final String GT_RECIPE = "gregtech.api.util.GTRecipe";
    private static final String GT_RECIPE_ALT = "gregtech.api.util.GTRecipe$GTRecipe_WithAlt";
    private static final int MAX_HANDLERS = 512, MAX_RECIPES = 1_000_000, MAX_PARTS = 4096, MAX_ALTERNATIVES = 128;
    private static final Gson JSON = new Gson();

    private final Thread clientThread = Thread.currentThread();
    private final NeiPlanAdapter.Access access;
    private Method recipeIdOf, recipeOf;
    private final List<Handler> handlers = new ArrayList<Handler>();
    private final List<GtMap> gtMaps = new ArrayList<GtMap>();
    private final IdentityHashMap<Object,Support> supportByRecipe = new IdentityHashMap<Object,Support>();
    private final Map<String,Integer> recipeKeyCounts = new LinkedHashMap<String,Integer>();
    private int handlerIndex, recipeIndex;
    private int mapIndex;
    private int indexHandler,indexRecipe;
    private long indexed;
    private boolean indexComplete;
    private boolean indexReliable = true;
    private long total, scanned;
    private boolean initialized;

    NeiRecipeCompatibilitySource() throws ReflectiveOperationException {
        Class<?> type = Class.forName(NeiPlanAdapter.class.getName() + "$ReflectiveAccess");
        java.lang.reflect.Constructor<?> constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        access = (NeiPlanAdapter.Access) constructor.newInstance();
    }

    @Override public long total() throws Exception {
        requireClientThread();
        initialize();
        return total;
    }

    @Override public long workTotal() throws Exception { initialize();return total + handlerRecipeTotal(); }
    @Override public long workDone() { return indexed + scanned; }

    @Override public RecipeCompatibilityScan.Record next() throws Exception {
        requireClientThread();
        initialize();
        if (!indexComplete) {
            while (indexHandler < handlers.size()) {
                Handler current = handlers.get(indexHandler);
                if (indexRecipe >= current.count) { indexHandler++;indexRecipe = 0;continue; }
                int currentIndex = indexRecipe++;
                try {
                    Object id = recipeIdOf.invoke(null, current.value, currentIndex);
                    String key = invoke(id, "toJsonObject").toString();
                    recipeKeyCounts.merge(key, 1, Math::addExact);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    current.indexFailures.set(currentIndex);
                    indexReliable = false;
                }
                indexed++;
                return RecipeCompatibilityScan.Record.progress();
            }
            indexComplete = true;
        }
        while (handlerIndex < handlers.size()) {
            Handler current = handlers.get(handlerIndex);
            if (recipeIndex >= current.count) { handlerIndex++;recipeIndex = 0;continue; }
            int index = recipeIndex++;
            Map<String,Object> row = recipe(current, index);
            scanned++;
            return record(row);
        }
        while (mapIndex < gtMaps.size()) {
            GtMap map = gtMaps.get(mapIndex);
            if (map.read >= map.expected) { map.verifyComplete();mapIndex++;continue; }
            if (!map.iterator.hasNext()) { throw new IllegalStateException("GT 配方表在扫描期间缩短：" + map.name); }
            Object recipe = map.iterator.next();
            if (recipe == null) { throw new IllegalStateException("GT 配方表包含空配方：" + map.name); }
            int index = map.read++;
            Map<String,Object> row;
            try { row = gtMapRecipe(map, recipe, index); }
            catch (Throwable error) {
                if (error instanceof ThreadDeath) { throw (ThreadDeath) error; }
                if (error instanceof VirtualMachineError) { throw (VirtualMachineError) error; }
                row = new LinkedHashMap<String,Object>();row.put("type", "recipe");row.put("sourceScope", "GT_RECIPE_MAP");
                row.put("recipeMap", map.name);row.put("index", index);row.put("handlerClass", recipe.getClass().getName());
                row.put("category", "UNKNOWN_CLASSIFICATION");row.put("classificationFlags", Collections.emptyList());
                row.put("support", "UNKNOWN");row.put("reason", safeText(error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()), 4096));
                Map<String,Object> evidence = new LinkedHashMap<String,Object>();
                safeEvidence(evidence, "rawItems", () -> rawArray(read(recipe, "mInputs")));
                safeEvidence(evidence, "rawItemOutputs", () -> rawArray(read(recipe, "mOutputs")));
                safeEvidence(evidence, "rawFluids", () -> rawFluidArray(read(recipe, "mFluidInputs")));
                safeEvidence(evidence, "rawFluidOutputs", () -> rawFluidArray(read(recipe, "mFluidOutputs")));
                evidence.put("readFailureClass", error.getClass().getName());row.put("rawEvidence", evidence);
            }
            scanned++;
            return record(row);
        }
        return null;
    }

    private long handlerRecipeTotal() {
        long count = 0;for (Handler handler : handlers) { count += handler.count; }return count;
    }

    static RecipeCompatibilityScan.Record record(Map<String,Object> row) {
        String json = JSON.toJson(row);
        if (tooLarge(json)) {
            Map<String,Object> compact = new LinkedHashMap<String,Object>();
            for (Map.Entry<String,Object> entry : row.entrySet()) {
                String key = entry.getKey();
                if (!"rawEvidence".equals(key) && !"inputItems".equals(key) && !"inputFluidsMb".equals(key)
                        && !"outputItems".equals(key) && !"outputFluidsMb".equals(key)) {
                    compact.put(key, entry.getValue());
                }
            }
            Object raw = row.get("rawEvidence");
            String evidenceJson = JSON.toJson(raw == null ? row : raw);
            Map<String,Object> truncated = new LinkedHashMap<String,Object>();
            truncated.put("truncated", true);truncated.put("originalCharacters", evidenceJson.length());
            truncated.put("jsonPrefix", evidenceJson.substring(0, Math.min(8192, evidenceJson.length())));
            compact.put("rawEvidence", truncated);compact.put("recordTruncated", true);
            json = JSON.toJson(compact);
            if (tooLarge(json)) {
                throw new IllegalArgumentException("配方报告固定字段超过1MiB");
            }
        }
        return new RecipeCompatibilityScan.Record(json, String.valueOf(row.get("category")),
                String.valueOf(row.get("support")));
    }

    static boolean uniqueProofAllowed(boolean indexReliable, int keyCount) {
        return indexReliable && keyCount == 1;
    }

    static boolean uniqueProofAllowedForHandler(boolean currentIndexFailed, int keyCount) {
        return !currentIndexFailed && keyCount == 1;
    }

    static boolean recipeKeyResolutionAllowsProof(boolean currentIndexFailed, int keyCount,
            boolean resolvedSourceMatches) {
        return !currentIndexFailed && (keyCount == 1
                || keyCount > 1 && resolvedSourceMatches);
    }

    private static boolean tooLarge(String json) {
        return json.length() > RecipeCompatibilityScan.Record.MAX_CHARS
                || RecipeCompatibilityScan.Record.utf8Length(json) > RecipeCompatibilityScan.Record.MAX_BYTES;
    }

    @Override public String coverageJson() {
        Map<String,Object> coverage = new LinkedHashMap<String,Object>();
        coverage.put("completeness", "PARTIAL");
        coverage.put("enumerated", new String[]{"NEI craftinghandlers", "NEI serialCraftingHandlers", "GT RecipeMap.ALL_RECIPE_MAPS"});
        coverage.put("handlerCount", handlers.size());coverage.put("gtRecipeMapCount", gtMaps.size());
        coverage.put("knownGaps", new String[]{"非 NEI handler 且不属于 GT RecipeMap 的模组内部配方源没有统一枚举 API",
                "NEI 只读取注册实例当前公开的条目。EMPTY_PROTOTYPE 不代表该处理器没有配方，COUNT_UNAVAILABLE 表示数量读取失败",
                "同一 GT 配方可能同时出现在 NEI 与 GT RecipeMap 记录中，按 sourceScope 分开计数"});
        List<Map<String,Object>> handlerCounts = new ArrayList<Map<String,Object>>();
        for (Handler handler : handlers) {
            Map<String,Object> item = new LinkedHashMap<String,Object>();item.put("id", handler.id);item.put("registry", handler.registry);
            item.put("class", handler.value.getClass().getName());
            if (!"COUNT_UNAVAILABLE".equals(handler.gap)) { item.put("recipes", handler.count); }
            if (!handler.gap.isEmpty()) { item.put("gap", handler.gap); }
            if (!handler.failure.isEmpty()) { item.put("failure", handler.failure); }
            handlerCounts.add(item);
        }
        coverage.put("handlers", handlerCounts);
        List<String> categories = new ArrayList<String>();
        try {
            Class<?> categoryType = Class.forName("gregtech.api.recipe.RecipeCategory", false, modClassLoader("gregtech"));
            Object registry = categoryType.getField("ALL_RECIPE_CATEGORIES").get(null);
            if (registry instanceof Map<?,?> && ((Map<?,?>) registry).size() <= 4096) {
                for (Object key : ((Map<?,?>) registry).keySet()) { categories.add(safeText(key, 512)); }
                Collections.sort(categories);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            categories.add("<category registry unavailable: " + unavailable.getClass().getSimpleName() + ">");
        }
        coverage.put("gtRecipeCategories", categories);
        List<Map<String,Object>> mapCounts = new ArrayList<Map<String,Object>>();
        for (GtMap map : gtMaps) {
            Map<String,Object> item = new LinkedHashMap<String,Object>();item.put("name", map.name);item.put("recipes", map.expected);mapCounts.add(item);
        }
        coverage.put("gtRecipeMaps", mapCounts);
        return JSON.toJson(coverage);
    }

    private void initialize() throws Exception {
        if (initialized) { return; }
        initialized = true;
        ClassLoader neiLoader = neiClassLoader(Thread.currentThread().getContextClassLoader());
        Class<?> gui = loadNeiClass("GuiCraftingRecipe", neiLoader);
        Class<?> handlerType = loadNeiClass("IRecipeHandler", neiLoader);
        Class<?> infoType = loadNeiClass("GuiRecipeTab", neiLoader);
        recipeIdOf = loadNeiClass("Recipe$RecipeId", neiLoader).getMethod("of", handlerType, int.class);
        recipeOf = loadNeiClass("Recipe", neiLoader).getMethod("of", handlerType, int.class);
        registerHandlers(gui, handlerType, infoType);
        registerGtMaps(Class.forName("gregtech.api.recipe.RecipeMap", false, modClassLoader("gregtech")));
    }

    void registerHandlers(Class<?> gui, Class<?> handlerType, Class<?> infoType) throws ReflectiveOperationException {
        Method handlerInfo = infoType.getMethod("getHandlerInfo", handlerType);
        Method handlerId = handlerType.getMethod("getHandlerId");
        Method recipeTitle = handlerType.getMethod("getRecipeName");
        Method numRecipes = handlerType.getMethod("numRecipes");
        IdentityHashMap<Object,Boolean> seen = new IdentityHashMap<Object,Boolean>();
        IdentityHashMap<Object,Boolean> seenPrototypes = new IdentityHashMap<Object,Boolean>();
        for (String registry : new String[]{"craftinghandlers", "serialCraftingHandlers"}) {
            Object value = gui.getField(registry).get(null);
            List<?> entries = boundedList(value, MAX_HANDLERS);
            for (Object prototype : entries) {
                if (prototype == null || !handlerType.isInstance(prototype)) { continue; }
                if (seenPrototypes.put(prototype, Boolean.TRUE) != null) { continue; }
                Object handler = prototype;
                String factoryFailure = "";
                if (handlerCount(prototype) == 0) {
                    Method factory = recipeFactory(prototype);
                    if (factory != null) {
                        try {
                            String query = "all";
                            if (GT.equals(prototype.getClass().getName())) {
                                Object map = read(prototype, "recipeMap");
                                Object name = read(map, "unlocalizedName");
                                if (name instanceof String && !((String) name).isEmpty()) { query = (String) name; }
                            }
                            Object expanded = factory.invoke(prototype, query, (Object) new Object[0]);
                            if (expanded != null && handlerType.isInstance(expanded)) { handler = expanded; }
                        } catch (ReflectiveOperationException | LinkageError unavailable) {
                            factoryFailure = handlerFailure(unavailable);
                        }
                    }
                }
                if (seen.put(handler, Boolean.TRUE) != null) { continue; }
                if (handlers.size() >= MAX_HANDLERS) { throw new IllegalStateException("NEI handler 数超过512项预算"); }
                int count;
                try {
                    count = ((Number) numRecipes.invoke(handler)).intValue();
                } catch (InvocationTargetException | LinkageError unavailable) {
                    handlers.add(new Handler(handler, 0, registry, "", "", "", "", "COUNT_UNAVAILABLE",
                            handlerFailure(unavailable)));
                    indexReliable = false;
                    continue;
                }
                if (count < 0 || count > MAX_RECIPES || total + count > MAX_RECIPES) {
                    throw new IllegalStateException("NEI 配方数量缺失或超过1000000项预算：" + handler.getClass().getName());
                }
                String id = "", name = "", mod = "", recipeName = "", failure = "";
                try {
                    id = safeText(handlerId.invoke(handler), 512);
                    if (count > 0) {
                        Object info = handlerInfo.invoke(null, handler);
                        name = info == null ? "" : safeText(invoke(info, "getHandlerName"), 512);
                        mod = info == null ? "" : safeText(invoke(info, "getModName"), 512);
                        recipeName = safeText(recipeTitle.invoke(handler), 512);
                    }
                } catch (InvocationTargetException | LinkageError unavailable) {
                    failure = handlerFailure(unavailable);
                }
                if (!factoryFailure.isEmpty()) { failure = factoryFailure; }
                String gap = count == 0 ? (factoryFailure.isEmpty() ? "EMPTY_PROTOTYPE" : "FACTORY_UNAVAILABLE")
                        : failure.isEmpty() ? "" : "METADATA_UNAVAILABLE";
                if (count == 0 || !factoryFailure.isEmpty()) { indexReliable = false; }
                handlers.add(new Handler(handler, count, registry, id, name, mod, recipeName, gap, failure));
                total += count;
            }
        }
    }

    private static String handlerFailure(Throwable error) {
        Throwable cause = error instanceof InvocationTargetException ? error.getCause() : error;
        if (cause instanceof ThreadDeath) { throw (ThreadDeath) cause; }
        if (cause instanceof VirtualMachineError) { throw (VirtualMachineError) cause; }
        return safeText(cause.getClass().getName() + ": " + cause.getMessage(), 256);
    }

    private static int handlerCount(Object handler) {
        try {
            Method method = handler.getClass().getMethod("numRecipes");
            return ((Number) method.invoke(handler)).intValue();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return 0;
        }
    }

    private static Method recipeFactory(Object handler) {
        try { return handler.getClass().getMethod("getRecipeHandler", String.class, Object[].class); }
        catch (ReflectiveOperationException absent) { return null; }
    }

    void registerGtMaps(Class<?> mapType) throws ReflectiveOperationException {
        Object mapRegistry = mapType.getField("ALL_RECIPE_MAPS").get(null);
        if (!(mapRegistry instanceof Map<?,?>) || ((Map<?,?>) mapRegistry).size() > 2048) {
            throw new IllegalStateException("GT RecipeMap 注册表缺失或超过2048项预算");
        }
        List<Map.Entry<?,?>> entries = new ArrayList<Map.Entry<?,?>>();
        for (Map.Entry<?,?> entry : ((Map<?,?>) mapRegistry).entrySet()) { entries.add(entry); }
        entries.sort(Comparator.comparing(entry -> String.valueOf(entry.getKey())));
        for (Map.Entry<?,?> entry : entries) {
            if (!(entry.getKey() instanceof String) || entry.getValue() == null || entry.getValue().getClass() != mapType) {
                throw new IllegalStateException("GT RecipeMap 注册项类型未知");
            }
            String name = (String) entry.getKey();
            Object collection = invoke(entry.getValue(), "getAllRecipes");
            // GT 的默认后端返回只读视图，ChiselBackend 返回 ArrayList。只使用 Collection 的只读操作。
            if (!(collection instanceof Collection<?>)) {
                throw new IllegalStateException("GT 配方表未返回集合：" + name);
            }
            Collection<?> recipes = (Collection<?>) collection;
            int expected = recipes.size();
            if (expected < 0 || total + expected > MAX_RECIPES) {
                throw new IllegalStateException("GT RecipeMap 配方数量无效或总数超过1000000项预算：" + name);
            }
            gtMaps.add(new GtMap(name, recipes, expected));
            total += expected;
        }
    }

    private static ClassLoader modClassLoader(String modId) {
        ModContainer container = Loader.instance().getIndexedModList().get(modId);
        if (container == null || container.getMod() == null) {
            throw new IllegalStateException("扫描来源模组未加载：" + modId);
        }
        ClassLoader loader = container.getMod().getClass().getClassLoader();
        if (loader == null) { throw new IllegalStateException("扫描来源模组没有可用类加载器：" + modId); }
        return loader;
    }

    static ClassLoader neiClassLoader(ClassLoader contextLoader) {
        if (contextLoader == null) { throw new IllegalStateException("NEI 没有可用的 LaunchWrapper 类加载器"); }
        try {
            Class<?> launch = Class.forName("net.minecraft.launchwrapper.Launch", false, contextLoader);
            Object loader = launch.getField("classLoader").get(null);
            if (loader instanceof ClassLoader) { return (ClassLoader) loader; }
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            // Unit tests and some launchers expose NEI directly through the context loader.
        }
        return contextLoader;
    }

    static Class<?> loadNeiClass(String simpleName, ClassLoader loader) throws ClassNotFoundException {
        return Class.forName(NEI + simpleName, false, loader);
    }

    private Map<String,Object> recipe(Handler handler, int index) throws Exception {
        Map<String,Object> row = new LinkedHashMap<String,Object>();
        row.put("type", "recipe");row.put("sourceRegistry", handler.registry);row.put("handlerClass", handler.value.getClass().getName());
        row.put("handlerId", handler.id);row.put("handlerName", handler.name);row.put("mod", handler.mod);row.put("recipeName", handler.recipeName);
        row.put("index", index);
        List<String> flags = new ArrayList<String>();
        Map<String,Object> evidence = new LinkedHashMap<String,Object>();
        String category = "NEI_DISPLAY_OR_MOD_HANDLER";
        String support = "UNKNOWN";
        String reason = "未由助手的配方来源捕获器证明";
        Object id = null;
        Object projection = null;
        Object gtSource = null;
        List<?> ingredients = null, results = null;
        Map<String,Long> items = new LinkedHashMap<String,Long>(), fluids = new LinkedHashMap<String,Long>();
        Map<String,Long> outputs = new LinkedHashMap<String,Long>(), fluidOutputs = new LinkedHashMap<String,Long>();
        Map<String,Long> catalysts = new LinkedHashMap<String,Long>();
        try {
            id = recipeIdOf.invoke(null, handler.value, index);
            Object idJson = invoke(id, "toJsonObject");
            row.put("recipeKey", safeText(idJson, 65536));
            projection = recipeOf.invoke(null, handler.value, index);
            ingredients = boundedList(invoke(projection, "getIngredients"), MAX_PARTS);
            results = boundedList(invoke(projection, "getResults"), MAX_PARTS);
            rawParts(ingredients, true, items, fluids, catalysts, false);
            rawParts(results, false, outputs, fluidOutputs, new LinkedHashMap<String,Long>(), false);
            evidence.put("recipeKeyJson", idJson.toString());

            if (GT.equals(handler.value.getClass().getName())) {
                Object cached = boundedList(read(handler.value, "arecipes"), MAX_RECIPES).get(index);
                gtSource = read(cached, "mRecipe");
                if (gtSource == null) { throw new IllegalStateException("GT 缓存缺少原始配方对象"); }
                boolean fake = bool(gtSource, "mFakeRecipe"), hidden = bool(gtSource, "mHidden"), enabled = bool(gtSource, "mEnabled");
                if (fake) { flags.add("FAKE"); }
                if (hidden) { flags.add("HIDDEN"); }
                if (!enabled) { flags.add("DISABLED"); }
                row.put("gtRecipeCategory", gtCategory(gtSource));
                category = fake ? "FAKE" : hidden ? "HIDDEN" : !enabled ? "DISABLED" : "GT_EXECUTABLE_CANDIDATE";
            }

            int keyCount = recipeKeyCounts.getOrDefault(String.valueOf(row.get("recipeKey")), 0);
            if (hasProbabilities(ingredients) || hasProbabilities(results)) {
                proveChancedRecipe(id,handler,index,gtSource,results,items,fluids,fluidOutputs,catalysts);
                support = "SUPPORTED";
                reason = "GT 概率物品产出通过专用来源核验";
            } else if (handler.indexFailures.get(index)) {
                support = "UNKNOWN";
                reason = "建立 NEI 配方唯一性索引失败，无法安全证明来源";
            } else {
                boolean keyProofAllowed = uniqueProofAllowedForHandler(false, keyCount);
                boolean gtSourceResolution = keyCount > 1 && gtSource != null
                        && GT.equals(handler.value.getClass().getName());
                if (!keyProofAllowed && gtSourceResolution) {
                    Object resolvedSource = resolvedGtRecipeForKey(id, handler);
                    keyProofAllowed = recipeKeyResolutionAllowsProof(false, keyCount, resolvedSource == gtSource);
                }
                if (!keyProofAllowed) {
                    support = "UNKNOWN";
                    reason = keyCount > 1 ? (gtSourceResolution
                            ? "重复配方键未解析到当前 GT 原始配方对象，无法证明来源一致"
                            : "重复配方键的当前来源尚未适配唯一性证明")
                            : "NEI配方键索引不完整，无法安全证明来源唯一";
                } else {
                    NeiFluidRecipeSource.Proof proof = NeiFluidRecipeSource.captureSingleHandlerRecipe(
                            id, access, items, fluids, outputs, fluidOutputs, catalysts, handler.value, index);
                    proof.verify();
                    support = "SUPPORTED";
                    reason = "当前发行的 NEI/GT 来源捕获器核对通过";
                }
            }
        } catch (Throwable failure) {
            if (failure instanceof ThreadDeath) { throw (ThreadDeath) failure; }
            if (failure instanceof VirtualMachineError) { throw (VirtualMachineError) failure; }
            Throwable root = rootCause(failure);
            support = definiteUnsupported(root.getMessage()) ? "UNSUPPORTED" : "UNKNOWN";
            reason = support + ": " + failureDescription(failure);
            if (support.equals("UNKNOWN")) { evidence.put("captureFailureClass", root.getClass().getName()); }
            try { if (id != null) { evidence.put("recipeKeyJson", invoke(id, "toJsonObject").toString()); } }
            catch (Throwable ignored) { evidence.put("recipeKeyUnavailable", true); }
            if (projection == null) { evidence.put("rawHandlerData", rawHandlerData(handler, index)); }
        }
        row.put("category", category);row.put("classificationFlags", flags);row.put("support", support);row.put("reason", reason);
        if (gtSource != null) { supportByRecipe.put(gtSource, new Support(support, reason, category, flags)); }
        if (!"SUPPORTED".equals(support)) {
            if (ingredients != null && results != null) {
                final List<?> capturedIngredients = ingredients, capturedResults = results;
                Map<String,Long> rawItems = new LinkedHashMap<String,Long>(),rawFluids = new LinkedHashMap<String,Long>();
                Map<String,Long> rawOutputs = new LinkedHashMap<String,Long>(),rawFluidOutputs = new LinkedHashMap<String,Long>();
                Map<String,Long> rawCatalysts = new LinkedHashMap<String,Long>();
                safeEvidence(evidence, "ingredients", () -> rawParts(capturedIngredients, true, rawItems, rawFluids, rawCatalysts, true));
                safeEvidence(evidence, "results", () -> rawParts(capturedResults, false, rawOutputs, rawFluidOutputs,
                        new LinkedHashMap<String,Long>(), true));
                evidence.put("recipeKeyJson", safeText(evidence.get("recipeKeyJson"), 65536));
            }
            if (gtSource != null) {
                final Object capturedGtSource = gtSource;
                evidence.put("rawHandlerRecipeClass", capturedGtSource.getClass().getName());
                safeEvidence(evidence, "rawItems", () -> rawArray(read(capturedGtSource, "mInputs")));
                safeEvidence(evidence, "rawItemOutputs", () -> rawArray(read(capturedGtSource, "mOutputs")));
                safeEvidence(evidence, "rawFluids", () -> rawFluidArray(read(capturedGtSource, "mFluidInputs")));
                safeEvidence(evidence, "rawFluidOutputs", () -> rawFluidArray(read(capturedGtSource, "mFluidOutputs")));
                safeEvidence(evidence, "gtDetails", () -> rawGtDetails(capturedGtSource));
            } else if (projection == null) { evidence.put("rawHandlerData", rawHandlerData(handler, index)); }
            row.put("rawEvidence", evidence);
        }
        else {
            row.put("inputItems", items);row.put("inputFluidsMb", fluids);row.put("outputItems", outputs);row.put("outputFluidsMb", fluidOutputs);
        }
        return row;
    }

    private Object resolvedGtRecipeForKey(Object id, Handler handler) throws ReflectiveOperationException {
        ClassLoader loader = handler.value.getClass().getClassLoader();
        Class<?> recipeIdType = Class.forName(NEI + "Recipe$RecipeId", false, loader);
        if (id == null || id.getClass() != recipeIdType) { throw new ReflectiveOperationException("NEI配方键类型未知"); }
        Class<?> referenceType = Class.forName(NEI + "RecipeHandlerRef", false, loader);
        Object reference = referenceType.getMethod("of", recipeIdType).invoke(null, id);
        if (reference == null) { return null; }
        if (reference.getClass() != referenceType) { throw new ReflectiveOperationException("NEI配方引用类型未知"); }
        Object resolvedHandler = referenceType.getField("handler").get(reference);
        if (resolvedHandler == null || resolvedHandler.getClass() != handler.value.getClass()) { return null; }
        int index = referenceType.getField("recipeIndex").getInt(reference);
        Object cache = read(resolvedHandler, "arecipes");
        if (index < 0 || !(cache instanceof List<?>) || cache.getClass() != ArrayList.class
                || index >= ((List<?>) cache).size()
                || ((Number) resolvedHandler.getClass().getMethod("numRecipes").invoke(resolvedHandler)).intValue()
                        != ((List<?>) cache).size()) { return null; }
        Object cachedRecipe = ((List<?>) cache).get(index);
        if (cachedRecipe == null || !"gregtech.nei.GTNEIDefaultHandler$CachedDefaultRecipe".equals(cachedRecipe.getClass().getName())) {
            throw new ReflectiveOperationException("NEI引用的GT缓存类型未知");
        }
        Object source = read(cachedRecipe, "mRecipe");
        if (source == null || !(GT_RECIPE.equals(source.getClass().getName())
                || GT_RECIPE_ALT.equals(source.getClass().getName()))) {
            throw new ReflectiveOperationException("NEI引用的GT原始配方类型未知");
        }
        return source;
    }

    private Map<String,Object> gtMapRecipe(GtMap map, Object recipe, int index) throws Exception {
        Map<String,Object> row = new LinkedHashMap<String,Object>();
        row.put("type", "recipe");row.put("sourceScope", "GT_RECIPE_MAP");row.put("recipeMap", map.name);
        row.put("index", index);row.put("handlerClass", recipe.getClass().getName());
        List<String> flags = new ArrayList<String>();
        boolean fake = bool(recipe, "mFakeRecipe"), hidden = bool(recipe, "mHidden"), enabled = bool(recipe, "mEnabled");
        if (fake) { flags.add("FAKE"); }
        if (hidden) { flags.add("HIDDEN"); }
        if (!enabled) { flags.add("DISABLED"); }
        String category = fake ? "FAKE" : hidden ? "HIDDEN" : !enabled ? "DISABLED" : "GT_EXECUTABLE_CANDIDATE";
        Support known = supportByRecipe.get(recipe);
        String support = known == null ? "UNKNOWN" : known.state;
        String reason = known == null ? "该 GT 配方未找到已枚举 NEI 投影，无法执行现有捕获器证明" : known.reason;
        row.put("category", category);row.put("classificationFlags", flags);row.put("support", support);row.put("reason", reason);
        row.put("gtRecipeCategory", gtCategory(recipe));
        if (!"SUPPORTED".equals(support)) {
            Map<String,Object> evidence = new LinkedHashMap<String,Object>();
            evidence.put("rawItems", rawArray(read(recipe, "mInputs")));
            evidence.put("rawItemOutputs", rawArray(read(recipe, "mOutputs")));
            evidence.put("rawFluids", rawFluidArray(read(recipe, "mFluidInputs")));
            evidence.put("rawFluidOutputs", rawFluidArray(read(recipe, "mFluidOutputs")));
            evidence.put("gtDetails", rawGtDetails(recipe));
            row.put("rawEvidence", evidence);
        }
        return row;
    }

    private void proveChancedRecipe(Object id,Handler handler,int index,Object gtSource,List<?> results,
            Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> fluidOutputs,Map<String,Long> catalysts)
            throws Exception {
        if(!GT.equals(handler.value.getClass().getName())||gtSource==null||bool(gtSource,"mFakeRecipe")){
            throw new ReflectiveOperationException("当前概率配方处理器或假配方不支持概率物品兼容");
        }
        if(!fluids.isEmpty()||!fluidOutputs.isEmpty()||!catalysts.isEmpty()){
            throw new ReflectiveOperationException("概率物品产出不支持流体或特殊输入条件");
        }
        String output=null;
        long weighted=0;
        if(results.isEmpty()||results.size()>64){throw new ReflectiveOperationException("概率产物槽数量超出范围，不支持此布局");}
        for(Object part:results){
            long amount=number(invoke(part,"getAmount")),chance=number(invoke(part,"getChance"));
            if(amount<1||chance<1||chance>10000){throw new ReflectiveOperationException("概率产物数量或概率无效");}
            Object stack=invoke(part,"getItemStack");
            if(access.fluidDisplay(stack)!=null){throw new ReflectiveOperationException("概率物品产出不支持流体产物");}
            Object identity=access.recipeRawValue(stack).get("identity");
            if(!(identity instanceof String)||((String)identity).isEmpty()){
                throw new ReflectiveOperationException("概率产物物品身份无效");
            }
            if(output!=null&&!output.equals(identity)){
                throw new ReflectiveOperationException("概率物品兼容不支持多个产物身份");
            }
            output=(String)identity;
            weighted=Math.addExact(weighted,Math.multiplyExact(amount,chance));
        }
        if(output==null||weighted<1){throw new ReflectiveOperationException("概率物品产物为空");}
        NeiFluidRecipeSource.captureSingleHandlerChancedItem(
                id,access,items,fluids,output,weighted,catalysts,handler.value,index);
    }

    private Object rawObject(Object value, int depth, IdentityHashMap<Object,Boolean> seen) throws Exception {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) { return value; }
        if (depth > 6) { return Collections.singletonMap("truncated", "depth"); }
        if (seen.put(value, Boolean.TRUE) != null) { return Collections.singletonMap("cycle", value.getClass().getName()); }
        String className = value.getClass().getName();
        if (className.equals("net.minecraft.item.ItemStack")) { return access.recipeRawValue(value); }
        if (className.equals("net.minecraftforge.fluids.FluidStack")) {
            Object single = Array.newInstance(value.getClass(), 1);Array.set(single, 0, value);return rawFluidArray(single);
        }
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);if (length > MAX_ALTERNATIVES) { return Collections.singletonMap("truncated", length); }
            List<Object> items = new ArrayList<Object>(length);
            for (int i = 0; i < length; i++) { items.add(rawObject(Array.get(value, i), depth + 1, seen)); }
            return items;
        }
        if (value instanceof Collection<?>) {
            Collection<?> collection = (Collection<?>) value;
            if (collection.size() > MAX_ALTERNATIVES) { return Collections.singletonMap("truncated", collection.size()); }
            List<Object> items = new ArrayList<Object>(collection.size());
            for (Object item : collection) { items.add(rawObject(item, depth + 1, seen)); }
            return items;
        }
        if (value instanceof Map<?,?>) {
            Map<?,?> map = (Map<?,?>) value;
            if (map.size() > MAX_ALTERNATIVES) { return Collections.singletonMap("truncated", map.size()); }
            Map<String,Object> items = new LinkedHashMap<String,Object>();
            for (Map.Entry<?,?> entry : map.entrySet()) {
                items.put(safeText(entry.getKey(), 512), rawObject(entry.getValue(), depth + 1, seen));
            }
            return items;
        }
        Map<String,Object> fields = new LinkedHashMap<String,Object>();fields.put("class", className);
        int count = 0;
        for (Class<?> type = value.getClass(); type != null && type != Object.class && count < 64; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (count >= 64) { break; }
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) { continue; }
                try {
                    field.setAccessible(true);Object child = field.get(value);
                    if (child == null || child instanceof String || child instanceof Number || child instanceof Boolean
                            || child.getClass().isArray() || child instanceof Collection<?> || child instanceof Map<?,?>
                            || child.getClass().getName().equals("net.minecraft.item.ItemStack")
                            || child.getClass().getName().equals("net.minecraftforge.fluids.FluidStack")) {
                        fields.put(field.getName(), rawObject(child, depth + 1, seen));count++;
                    }
                } catch (ReflectiveOperationException | RuntimeException inaccessible) {
                    fields.put(field.getName() + "ReadFailure", inaccessible.getClass().getSimpleName());count++;
                }
            }
        }
        if (count >= 64) { fields.put("truncated", "field-budget"); }
        return fields;
    }

    private List<Map<String,Object>> rawParts(List<?> parts, boolean input, Map<String,Long> items, Map<String,Long> fluids,
            Map<String,Long> catalysts,boolean includeEvidence) throws Exception {
        List<Map<String,Object>> result = new ArrayList<Map<String,Object>>();
        for (Object part : parts) {
            Map<String,Object> item = new LinkedHashMap<String,Object>();
            int amount = number(invoke(part, "getAmount"));
            int chance = number(invoke(part, "getChance"));
            if (amount < 0) { throw new IllegalStateException("NEI 数量不能为负"); }
            if (chance < 0 || chance > 10000) { throw new IllegalStateException("NEI 概率超出0..10000范围"); }
            if (includeEvidence) {
                List<?> permutations = boundedList(invoke(part, "getPermutations"), MAX_ALTERNATIVES);
                List<Map<String,Object>> stacks = new ArrayList<Map<String,Object>>();
                for (Object stack : permutations) { stacks.add(access.recipeRawValue(stack)); }
                item.put("candidates", stacks);
            }
            item.put("amount", amount);item.put("chance", chance);result.add(item);
            Object selected = invoke(part, "getItemStack");
            if (selected == null) { throw new IllegalStateException("NEI 配方成分缺少当前选择"); }
            NeiPlanAdapter.FluidDisplay fluid = access.fluidDisplay(selected);
            if (fluid != null) {
                add(fluids, fluid.identity, fluid.amountMb);
            } else {
                Object rawIdentity = access.recipeRawValue(selected).get("identity");
                if (!(rawIdentity instanceof String)) { throw new IllegalStateException("NEI 物品候选身份缺失"); }
                if (input && amount == 0) { catalysts.put((String) rawIdentity, 1L); }
                else { add(items, (String) rawIdentity, amount); }
            }
        }
        return result;
    }

    private List<Map<String,Object>> rawArray(Object array) throws Exception {
        if (array == null || !array.getClass().isArray() || java.lang.reflect.Array.getLength(array) > MAX_PARTS) {
            throw new IllegalStateException("GT 原始配方数组缺失或超预算");
        }
        List<Map<String,Object>> result = new ArrayList<Map<String,Object>>();
        for (int i = 0; i < java.lang.reflect.Array.getLength(array); i++) {
            Object stack = java.lang.reflect.Array.get(array, i);
            if (stack == null) { result.add(Collections.<String,Object>singletonMap("empty", true));continue; }
            Map<String,Object> raw = new LinkedHashMap<String,Object>(access.recipeRawValue(stack));
            raw.put("count", read(stack, "stackSize", "field_77994_a"));result.add(raw);
        }
        return result;
    }

    private Map<String,Object> gtCategory(Object recipe) {
        Map<String,Object> result = new LinkedHashMap<String,Object>();
        try {
            Object category = optionalRead(recipe, "recipeCategory");
            if (category == null) { return result; }
            result.put("name", read(category, "unlocalizedName"));
            Object owner = optionalRead(category, "ownerMod");
            if (owner != null) {
                try { result.put("ownerModId", invoke(owner, "getModId")); }
                catch (ReflectiveOperationException | RuntimeException ignored) { result.put("ownerModClass", owner.getClass().getName()); }
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            result.put("readFailure", error.getClass().getSimpleName());
        }
        return result;
    }

    private Map<String,Object> rawGtDetails(Object recipe) throws Exception {
        Map<String,Object> details = new LinkedHashMap<String,Object>();
        details.put("inputChances", rawObject(optionalRead(recipe, "mInputChances"), 0, new IdentityHashMap<Object,Boolean>()));
        details.put("outputChances", rawObject(optionalRead(recipe, "mOutputChances"), 0, new IdentityHashMap<Object,Boolean>()));
        details.put("fluidInputChances", rawObject(optionalRead(recipe, "mFluidInputChances"), 0, new IdentityHashMap<Object,Boolean>()));
        details.put("fluidOutputChances", rawObject(optionalRead(recipe, "mFluidOutputChances"), 0, new IdentityHashMap<Object,Boolean>()));
        details.put("alternateFluidInputs", rawFluidMatrix(optionalRead(recipe, "mAltFluidInputs")));
        details.put("oreDictionaryIds", rawObject(optionalRead(recipe, "mOreDictIds"), 0, new IdentityHashMap<Object,Boolean>()));
        details.put("oreDictionaryAlternatives", rawObject(optionalRead(recipe, "mOreDictAlt"), 0, new IdentityHashMap<Object,Boolean>()));
        details.put("specialItems", rawObject(optionalRead(recipe, "mSpecialItems"), 0, new IdentityHashMap<Object,Boolean>()));
        details.put("metadataClass", optionalRead(recipe, "metadataStorage") == null ? "" : optionalRead(recipe, "metadataStorage").getClass().getName());
        details.put("neiDescription", rawObject(optionalRead(recipe, "neiDesc"), 0, new IdentityHashMap<Object,Boolean>()));
        details.put("duration", optionalRead(recipe, "mDuration"));details.put("eut", optionalRead(recipe, "mEUt"));
        details.put("specialValue", optionalRead(recipe, "mSpecialValue"));
        details.put("needsEmptyOutput", optionalRead(recipe, "mNeedsEmptyOutput"));
        details.put("nbtSensitive", optionalRead(recipe, "isNBTSensitive"));
        details.put("canBeBuffered", optionalRead(recipe, "mCanBeBuffered"));
        details.put("recipeCategory", gtCategory(recipe));
        return details;
    }

    private List<List<Map<String,Object>>> rawFluidMatrix(Object matrix) throws Exception {
        if (matrix == null || !matrix.getClass().isArray() || Array.getLength(matrix) > MAX_PARTS) {
            return Collections.emptyList();
        }
        List<List<Map<String,Object>>> rows = new ArrayList<List<Map<String,Object>>>();
        for (int i = 0; i < Array.getLength(matrix); i++) { rows.add(rawFluidArray(Array.get(matrix, i))); }
        return rows;
    }

    private List<Map<String,Object>> rawFluidArray(Object array) throws Exception {
        if (array == null || !array.getClass().isArray() || java.lang.reflect.Array.getLength(array) > MAX_PARTS) {
            throw new IllegalStateException("GT 原始流体数组缺失或超预算");
        }
        List<Map<String,Object>> result = new ArrayList<Map<String,Object>>();
        ClassLoader loader = array.getClass().getClassLoader();
        Class<?> registry = Class.forName("net.minecraftforge.fluids.FluidRegistry", false, loader);
        Method name = registry.getMethod("getFluidName", Class.forName("net.minecraftforge.fluids.Fluid", false, loader));
        for (int i = 0; i < java.lang.reflect.Array.getLength(array); i++) {
            Object stack = java.lang.reflect.Array.get(array, i);
            if (stack == null) { result.add(Collections.<String,Object>singletonMap("empty", true));continue; }
            Object fluid = invoke(stack, "getFluid");
            Object fluidName = name.invoke(null, fluid);
            if (!(fluidName instanceof String)) { throw new IllegalStateException("GT 原始流体身份缺失"); }
            Map<String,Object> row = new LinkedHashMap<String,Object>();
            row.put("identity", fluidName);row.put("amountMb", read(stack, "amount"));
            Object tag = optionalRead(stack, "tag");if (tag != null) { row.put("tag", safeText(tag, 16384)); }
            result.add(row);
        }
        return result;
    }

    private Map<String,Object> rawHandlerData(Handler handler, int index) {
        Map<String,Object> value = new LinkedHashMap<String,Object>();
        try { value.put("inputStacks", rawPositioned(access.call(handler.value, "getIngredientStacks", index))); }
        catch (Throwable failure) { value.put("inputReadFailure", failure.getClass().getSimpleName()); }
        try { value.put("resultStacks", rawPositioned(access.call(handler.value, "getResultStacks", index))); }
        catch (Throwable failure) { value.put("resultReadFailure", failure.getClass().getSimpleName()); }
        return value;
    }

    private List<Map<String,Object>> rawPositioned(Object value) throws Exception {
        List<?> positioned = boundedList(value, MAX_PARTS);
        List<Map<String,Object>> result = new ArrayList<Map<String,Object>>();
        for (Object part : positioned) {
            Map<String,Object> row = new LinkedHashMap<String,Object>();
            row.put("amount", read(part, "amount"));row.put("chance", read(part, "chance"));
            Object candidates = read(part, "items");
            if (!(candidates instanceof Object[]) || ((Object[]) candidates).length > MAX_ALTERNATIVES) {
                row.put("candidatesUnavailable", true);
            } else {
                List<Map<String,Object>> stacks = new ArrayList<Map<String,Object>>();
                for (Object stack : (Object[]) candidates) { if (stack != null) { stacks.add(access.recipeRawValue(stack)); } }
                row.put("candidates", stacks);
            }
            result.add(row);
        }
        return result;
    }

    private static boolean hasProbabilities(List<?> parts) throws Exception {
        for (Object part : parts) { if (number(invoke(part, "getChance")) != 10000) { return true; } }
        return false;
    }

    static boolean definiteUnsupported(String message) {
        if (message == null) { return false; }
        return message.contains("尚无可信") || message.contains("不支持") || message.contains("不允许")
                || message.contains("不符") || message.contains("不一致") || message.contains("不能")
                || message.contains("没有完整可信原配方来源");
    }

    static Throwable rootCause(Throwable error) {
        Throwable current = error;
        for (int depth = 1; depth < MAX_FAILURE_CAUSE_NODES
                && current.getCause() != null && current.getCause() != current; depth++) {
            current = current.getCause();
        }
        return current;
    }

    static String failureDescription(Throwable error) {
        List<Throwable> causes = new ArrayList<Throwable>();
        Throwable current = error;
        for (int depth = 0; current != null && depth < MAX_FAILURE_CAUSE_NODES; depth++) {
            causes.add(current);
            Throwable next = current.getCause();
            if (next == current) { break; }
            current = next;
        }
        StringBuilder description = new StringBuilder();
        for (int index = causes.size() - 1; index >= 0; index--) {
            Throwable cause = causes.get(index);
            if (description.length() > 0) { description.append(" <- "); }
            description.append(cause.getClass().getSimpleName());
            String message = cause.getMessage();
            if (message != null && !message.isEmpty()) { description.append(": ").append(message); }
        }
        return safeText(description.toString(), 4096);
    }

    private static void add(Map<String,Long> target, String identity, long count) {
        if (count < 1) { return; }
        target.merge(identity, count, Math::addExact);
    }

    private static List<?> boundedList(Object value, int maximum) {
        if (!(value instanceof List<?>) || ((List<?>) value).size() > maximum) {
            throw new IllegalStateException("NEI 列表缺失或超过预算");
        }
        return (List<?>) value;
    }

    private static Object read(Object owner, String... names) throws ReflectiveOperationException {
        if (owner == null) { throw new IllegalArgumentException("反射字段所属对象缺失"); }
        for (String name : names) {
            for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
                try { Field field = type.getDeclaredField(name);field.setAccessible(true);return field.get(owner); }
                catch (NoSuchFieldException missing) { /* 仅沿当前发行类继承链查字段。 */ }
            }
        }
        throw new NoSuchFieldException(names[0]);
    }

    private static Object optionalRead(Object owner, String... names) {
        try { return read(owner, names); }
        catch (ReflectiveOperationException | RuntimeException ignored) { return ""; }
    }

    private static Object invoke(Object owner, String name, Object... arguments) throws ReflectiveOperationException {
        if (owner == null) { throw new IllegalArgumentException("反射方法所属对象缺失"); }
        Class<?>[] types = new Class<?>[arguments.length];
        for (int index = 0; index < types.length; index++) { types[index] = arguments[index] instanceof Integer ? int.class : arguments[index].getClass(); }
        Method method = owner.getClass().getMethod(name, types);
        return method.invoke(owner, arguments);
    }

    private static boolean bool(Object owner, String name) throws ReflectiveOperationException {
        Object value = read(owner, name);
        if (!(value instanceof Boolean)) { throw new IllegalStateException("GT 配方标志类型未知：" + name); }
        return ((Boolean) value).booleanValue();
    }

    private static int number(Object value) {
        if (!(value instanceof Number)) { throw new IllegalStateException("NEI 数量字段类型未知"); }
        Number number = (Number) value;
        if (number instanceof Byte || number instanceof Short || number instanceof Integer || number instanceof Long) {
            long integer = number.longValue();
            if (integer < Integer.MIN_VALUE || integer > Integer.MAX_VALUE) { throw new IllegalStateException("NEI 数量超出整数范围"); }
            return (int) integer;
        }
        double decimal = number.doubleValue();
        if (!Double.isFinite(decimal) || decimal != Math.rint(decimal)
                || decimal < Integer.MIN_VALUE || decimal > Integer.MAX_VALUE) {
            throw new IllegalStateException("NEI 数量不是有限整数");
        }
        return (int) decimal;
    }

    private static String safeText(Object value, int maximum) {
        if (value == null) { return ""; }
        String text = value.toString();
        return text.length() <= maximum ? text : text.substring(0, maximum);
    }

    private static void safeEvidence(Map<String,Object> target, String name, EvidenceReader reader) {
        try { target.put(name, reader.read()); }
        catch (Exception | LinkageError error) { target.put(name + "ReadFailure", error.getClass().getSimpleName()); }
    }

    private void requireClientThread() {
        if (Thread.currentThread() != clientThread) { throw new IllegalStateException("配方枚举必须在启动扫描的客户端线程运行"); }
    }

    private static final class Handler {
        final Object value;
        final int count;
        final String registry, id, name, mod, recipeName, gap, failure;
        final BitSet indexFailures = new BitSet();
        Handler(Object value, int count, String registry, String id, String name, String mod, String recipeName,
                String gap, String failure) {
            this.gap = gap;this.failure = failure;
            this.value = value;this.count = count;this.registry = registry;this.id = id;this.name = name;this.mod = mod;this.recipeName = recipeName;
        }
    }

    private static final class GtMap {
        final String name;
        final Collection<?> recipes;
        final int expected;
        final Iterator<?> iterator;
        int read;
        GtMap(String name, Collection<?> recipes, int expected) {
            this.name = name;this.recipes = recipes;this.expected = expected;iterator = recipes.iterator();
        }
        void verifyComplete() {
            if (read != expected || recipes.size() != expected || iterator.hasNext()) {
                throw new IllegalStateException("GT 配方表在扫描期间变化：" + name);
            }
        }
    }

    private static final class Support {
        final String state,reason,category;
        final List<String> flags;
        Support(String state,String reason,String category,List<String> flags) {
            this.state=state;this.reason=reason;this.category=category;this.flags=new ArrayList<String>(flags);
        }
    }

    private interface EvidenceReader { Object read() throws Exception; }
}
