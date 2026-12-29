package org.betterautosteve.nei;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 按用户请求读取已物化的 NEI 合成树，不重算配方，也不修改 NEI 对象。 */
public final class NeiSnapshotReader {
    private static final String TREE_SCREEN = "codechicken.nei.bookmark.tree.GuiCraftingTree";
    private static final int MAX_NODES = 512;
    private static final int MAX_RECIPES = 512;
    private static final int MAX_INITIAL_ITEMS = 4096;
    private static final int MAX_RECIPE_INGREDIENTS = 256;
    private static final int MAX_LINKS = 8192;
    private static final int MAX_TEXT_LENGTH = 65536;
    private static final long MAX_TOTAL_TEXT_LENGTH = 4L * 1024L * 1024L;
    private static final long MAX_CAPTURE_NANOS = 50000000L;
    private final NeiAccess access;

    public NeiSnapshotReader() {
        this(new ReflectiveNeiAccess());
    }

    NeiSnapshotReader(NeiAccess access) {
        if (access == null) {
            throw new IllegalArgumentException("access");
        }
        this.access = access;
    }

    /** 必须在客户端线程主动请求；50ms 是一次性诊断的合作上限，不是正式任务的 tick 预算。 */
    public Map<String, Object> capture(Object screen) throws ReflectiveOperationException {
        Class<?> type = screen == null ? null : screen.getClass();
        int depth = 0;
        while (type != null && depth++ < 32) {
            if (TREE_SCREEN.equals(type.getName())) {
                return captureFields(screen);
            }
            type = type.getSuperclass();
        }
        throw new ReflectiveOperationException("请先打开已调整好的 NEI 合成树，再请求诊断导出。");
    }

    // 包内入口仅用于不加载 Minecraft 的契约测试，生产入口仍严格检查 GUI 类型。
    Map<String, Object> captureFields(Object screen) throws ReflectiveOperationException {
        CaptureState state = new CaptureState(access.forCapture());
        Object math = required(state.field(screen, "math"), "math");
        Object grid = required(state.field(screen, "grid"), "grid");
        Object uiState = required(state.field(screen, "uiState"), "uiState");
        List<?> nodes = list(state.field(math, "items"), "nodes", MAX_NODES);
        List<?> roots = list(state.field(math, "rootSlots"), "roots", MAX_NODES);
        List<?> initialItems = list(state.field(math, "initialItems"), "initialItems", MAX_INITIAL_ITEMS);
        Map<?, ?> parents = map(state.field(math, "parentOf"), "parentOf", MAX_NODES);
        Map<?, ?> children = map(state.field(math, "childrenOf"), "childrenOf", MAX_NODES);
        IdentityHashMap<Object, Integer> indexes = new IdentityHashMap<Object, Integer>();
        for (int i = 0; i < nodes.size(); i++) {
            state.check();
            Object node = required(nodes.get(i), "node");
            if (indexes.put(node, i) != null) {
                throw new ReflectiveOperationException("NEI 树包含重复节点对象，无法可靠导出索引。");
            }
        }

        List<Integer> rootIndices = new ArrayList<Integer>();
        IdentityHashMap<Object, Boolean> rootSet = new IdentityHashMap<Object, Boolean>();
        for (Object root : roots) {
            state.check();
            rootSet.put(root, Boolean.TRUE);
            Integer index = indexes.get(root);
            if (index == null) {
                state.issue("UNKNOWN_ROOT: 根节点不在当前节点列表中。");
            } else {
                rootIndices.add(index);
            }
        }

        List<Map<String, Object>> capturedNodes = new ArrayList<Map<String, Object>>();
        int links = 0;
        for (int i = 0; i < nodes.size(); i++) {
            state.check();
            Object node = nodes.get(i);
            Map<String, Object> captured = new LinkedHashMap<String, Object>();
            captured.put("index", i);
            captured.put("root", rootSet.containsKey(node));
            Object parent = parents.get(node);
            Integer parentIndex = indexes.get(parent);
            captured.put("parentIndex", parentIndex);
            if (parent != null && parentIndex == null) {
                state.issue("UNKNOWN_PARENT: 节点 " + i + " 的父节点不在当前列表中。");
            } else if (parent == null && !rootSet.containsKey(node)) {
                state.issue("MISSING_PARENT: 非根节点 " + i + " 缺少父节点。");
            }
            List<Integer> childIndices = new ArrayList<Integer>();
            Object childValue = children.get(node);
            if (childValue != null) {
                List<?> childNodes = list(childValue, "children", MAX_NODES);
                links += childNodes.size();
                if (links > MAX_LINKS) {
                    throw limit("树连接数量", MAX_LINKS);
                }
                for (Object child : childNodes) {
                    state.check();
                    Integer childIndex = indexes.get(child);
                    if (childIndex == null) {
                        state.issue("UNKNOWN_CHILD: 节点 " + i + " 的子节点不在当前列表中。");
                    } else {
                        childIndices.add(childIndex);
                        if (parents.get(child) != node) {
                            state.issue("PARENT_CHILD_MISMATCH: 节点 " + childIndex + " 的连接不一致。");
                        }
                    }
                }
            }
            captured.put("childIndices", childIndices);
            String[] quantities = { "ingeritRequestedAmount", "currentRequestedAmount", "requestedAmount",
                "containerAmount", "producedAmount", "leftAmount", "multiplier" };
            for (String quantity : quantities) {
                captured.put(quantity, number(state.field(node, quantity), quantity));
            }
            // leftAmount 在 NEI 中等于 producedAmount + containerAmount，不解释成剩余需求。
            captured.put("isFluidDisplay", bool(state.field(node, "isFluidDisplay"), "isFluidDisplay"));
            captured.put("isContainerItem", bool(state.field(node, "isContainerItem"), "isContainerItem"));
            captured.put("ingredient", bookmark(state.field(node, "ingrItem"), state));
            captured.put("preferred", bookmark(state.field(node, "prefItem"), state));
            capturedNodes.add(captured);
        }

        List<Map<String, Object>> capturedInitialItems = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < initialItems.size(); i++) {
            state.check();
            Map<String, Object> captured = bookmark(required(initialItems.get(i), "initialItem"), state);
            captured.put("sourceIndex", i);
            // 相同物品的两个堆叠仍代表两份库存，不能按 JSON 去重而丢失数量。
            capturedInitialItems.add(captured);
        }
        if (!state.recipes.isEmpty()) {
            state.issue("RECIPE_DETAILS_DEFERRED: 仅保存已物化配方标识；未查找处理器或生成执行计划。");
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("schemaVersion", 1);
        result.put("kind", "nei-diagnostic-snapshot");
        result.put("executable", false);
        result.put("validForAdaptation", false);
        result.put("sourceScreenClass", screen.getClass().getName());
        result.put("sourceGridClass", grid.getClass().getName());
        result.put("groupId", number(state.field(screen, "groupId"), "groupId"));
        result.put("useInventorySnapshot", bool(state.field(uiState, "useInventorySnapshot"), "useInventorySnapshot"));
        result.put("quantitySemantics", "NEI 原始数量；leftAmount 不是剩余需求；流体量与容器件数分开记录。");
        result.put("roots", rootIndices);
        StringBuilder summary = new StringBuilder();
        for (int i = 0; i < rootIndices.size() && i < 3; i++) {
            int index = rootIndices.get(i);
            if (i > 0) {
                summary.append("；");
            }
            // 显示名可能触发第三方工具提示逻辑，诊断阶段保守使用已捕获的索引和数量。
            summary.append("根节点 #").append(index).append("，树中需求 ")
                .append(capturedNodes.get(index).get("requestedAmount"))
                .append("（NEI 原始单位，待适配）");
        }
        result.put("rootSummary", summary.toString());
        result.put("nodes", capturedNodes);
        result.put("initialItems", capturedInitialItems);
        result.put("recipes", new ArrayList<Map<String, Object>>(state.recipes.values()));
        result.put("validationIssues", state.issues);
        state.check();
        return result;
    }

    private Map<String, Object> bookmark(Object item, CaptureState state) throws ReflectiveOperationException {
        if (item == null) {
            return null;
        }
        state.check();
        // 精确NEI版本的书签JSON只保存当前选定项；候选仅取size，绝不遍历或导出。
        Object permutations = state.field(item, "permutations");
        if (!(permutations instanceof Map<?, ?>)) { throw new ReflectiveOperationException("NEI 字段不是映射：bookmark permutations"); }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("permutationCount", ((Map<?, ?>) permutations).size());
        result.put("variantsCaptured", false);
        result.put("groupId", number(state.field(item, "groupId"), "groupId"));
        Object type = required(state.field(item, "type"), "bookmark type");
        result.put("type", state.text(type instanceof Enum<?> ? ((Enum<?>) type).name() : type.toString()));
        result.put("amount", number(state.invoke(item, "getAmount"), "amount"));
        result.put("stackCount", number(state.invoke(item, "getStackSize"), "stackCount"));
        result.put("multiplier", number(state.field(item, "multiplier"), "multiplier"));
        result.put("factor", number(state.field(item, "factor"), "factor"));
        result.put("fluidCellAmount", number(state.field(item, "fluidCellAmount"), "fluidCellAmount"));
        result.put("chance", number(state.field(item, "chance"), "chance"));
        // 书签JSON会嵌套配方JSON，先检查真实配方材料边界，不能序列化后才拒绝。
        Object recipeId = state.field(item, "recipeId");
        result.put("recipeKey", recipeId == null ? null : recipe(recipeId, state));
        result.put("bookmarkJson", json(item, state));
        result.put("itemStackNbt", state.text(state.access.stackNbt(state.field(item, "itemStack"))));
        state.check();
        return result;
    }

    private String recipe(Object recipeId, CaptureState state) throws ReflectiveOperationException {
        state.check();
        String cachedKey = state.recipeKeys.get(recipeId);
        if (cachedKey != null) {
            return state.text(cachedKey);
        }
        // 精确版本getIngredients会先复制整表；直接读已物化列表大小才能在复制前守住上限。
        list(state.field(recipeId, "ingredients"), "recipe id ingredients", MAX_RECIPE_INGREDIENTS);
        String key = json(recipeId, state);
        state.recipeKeys.put(recipeId, key);
        if (!state.recipes.containsKey(key)) {
            if (state.recipes.size() >= MAX_RECIPES) {
                throw limit("配方数量", MAX_RECIPES);
            }
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("recipeIdJson", key);
            result.put("handlerName", state.text(required(state.invoke(recipeId, "getHandlerName"),
                "handlerName").toString()));
            result.put("shaped", bool(state.invoke(recipeId, "isShapedRecipe"), "isShapedRecipe"));
            // Recipe.of(id) 可能扫描处理器，诊断导出绝不调用它。
            result.put("resolved", false);
            result.put("resolution", "deferred");
            state.recipes.put(key, result);
        }
        return key;
    }

    private static String json(Object value, CaptureState state) throws ReflectiveOperationException {
        state.check();
        return state.text(required(state.invoke(value, "toJsonObject"), "JSON").toString());
    }

    private static Object required(Object value, String name) throws ReflectiveOperationException {
        if (value == null) {
            throw new ReflectiveOperationException("NEI 诊断缺少必要数据：" + name);
        }
        return value;
    }

    private static Long number(Object value, String name) throws ReflectiveOperationException {
        if (!(value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte)) {
            throw new ReflectiveOperationException("NEI 字段不是整数：" + name);
        }
        return ((Number) value).longValue();
    }

    private static Boolean bool(Object value, String name) throws ReflectiveOperationException {
        if (!(value instanceof Boolean)) {
            throw new ReflectiveOperationException("NEI 字段不是布尔值：" + name);
        }
        return (Boolean) value;
    }

    private static List<?> list(Object value, String name, int max) throws ReflectiveOperationException {
        if (!(value instanceof List<?>)) {
            throw new ReflectiveOperationException("NEI 字段不是列表：" + name);
        }
        List<?> result = (List<?>) value;
        if (result.size() > max) {
            throw limit(name, max);
        }
        return result;
    }

    private static Map<?, ?> map(Object value, String name, int max) throws ReflectiveOperationException {
        if (!(value instanceof Map<?, ?>)) {
            throw new ReflectiveOperationException("NEI 字段不是映射：" + name);
        }
        Map<?, ?> result = (Map<?, ?>) value;
        if (result.size() > max) {
            throw limit(name, max);
        }
        return result;
    }

    private static ReflectiveOperationException limit(String name, int max) {
        return new ReflectiveOperationException("NEI 诊断超出" + name + "上限 " + max + "，本次未导出成功。");
    }

    interface NeiAccess {
        String stackNbt(Object stack) throws ReflectiveOperationException;

        default NeiAccess forCapture() {
            return this;
        }
    }

    private static final class ReflectiveNeiAccess implements NeiAccess {
        private Method serializer;

        public NeiAccess forCapture() {
            // Method 只保存在本次 capture 内，Reader 本身不保留游戏 ClassLoader。
            return new ReflectiveNeiAccess();
        }

        public String stackNbt(Object stack) throws ReflectiveOperationException {
            if (stack == null) {
                return null;
            }
            if (serializer == null) {
                ClassLoader loader = stack.getClass().getClassLoader();
                Class<?> stackClass = Class.forName("net.minecraft.item.ItemStack", false, loader);
                Class<?> info = Class.forName("codechicken.nei.recipe.StackInfo", false, loader);
                serializer = info.getMethod("itemStackToNBT", stackClass);
            }
            Object nbt = serializer.invoke(null, stack);
            return nbt == null ? null : nbt.toString();
        }
    }

    private static final class CaptureState {
        private final long startedAt = System.nanoTime();
        private final NeiAccess access;
        private long textLength;
        private final List<String> issues = new ArrayList<String>();
        private final Map<String, Map<String, Object>> recipes =
            new LinkedHashMap<String, Map<String, Object>>();
        private final IdentityHashMap<Object, String> recipeKeys = new IdentityHashMap<Object, String>();
        private final Map<Class<?>, Map<String, Field>> fields = new HashMap<Class<?>, Map<String, Field>>();
        private final Map<Class<?>, Map<String, Method>> methods = new HashMap<Class<?>, Map<String, Method>>();

        private CaptureState(NeiAccess access) {
            this.access = access;
        }

        private Object field(Object owner, String name) throws ReflectiveOperationException {
            required(owner, "字段 " + name + " 的所属对象");
            Class<?> ownerClass = owner.getClass();
            Map<String, Field> byName = fields.get(ownerClass);
            if (byName == null) {
                byName = new HashMap<String, Field>();
                fields.put(ownerClass, byName);
            }
            Field cached = byName.get(name);
            if (cached != null) {
                return cached.get(owner);
            }
            Class<?> type = ownerClass;
            for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
                try {
                    Field field = type.getDeclaredField(name);
                    field.setAccessible(true);
                    byName.put(name, field);
                    return field.get(owner);
                } catch (NoSuchFieldException ignored) {
                    // NEI 的初始库存字段继承自 RecipeChainMath。
                }
            }
            throw new NoSuchFieldException(ownerClass.getName() + "." + name);
        }

        private Object invoke(Object owner, String name) throws ReflectiveOperationException {
            required(owner, "方法 " + name + " 的所属对象");
            Class<?> ownerClass = owner.getClass();
            Map<String, Method> byName = methods.get(ownerClass);
            if (byName == null) {
                byName = new HashMap<String, Method>();
                methods.put(ownerClass, byName);
            }
            Method cached = byName.get(name);
            if (cached != null) {
                return cached.invoke(owner);
            }
            Class<?> type = ownerClass;
            for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
                try {
                    Method method = type.getDeclaredMethod(name);
                    method.setAccessible(true);
                    byName.put(name, method);
                    return method.invoke(owner);
                } catch (NoSuchMethodException ignored) {
                    // 只缓存已验证的零参数 NEI 方法，不枚举第三方接口。
                }
            }
            throw new NoSuchMethodException(ownerClass.getName() + "." + name);
        }

        private void check() throws ReflectiveOperationException {
            if (System.nanoTime() - startedAt > MAX_CAPTURE_NANOS) {
                throw new ReflectiveOperationException("NEI 一次性诊断读取超过 50ms 合作预算，本次未导出成功。");
            }
        }

        private String text(String value) throws ReflectiveOperationException {
            check();
            if (value == null) {
                return null;
            }
            if (value.length() > MAX_TEXT_LENGTH) {
                throw limit("单项文本长度", MAX_TEXT_LENGTH);
            }
            textLength += value.length();
            if (textLength > MAX_TOTAL_TEXT_LENGTH) {
                throw new ReflectiveOperationException("NEI 诊断文本累计超过 4Mi 字符，本次未导出成功。");
            }
            return value;
        }

        private void issue(String message) {
            if (issues.size() < 128) {
                issues.add(message);
            } else if (issues.size() == 128) {
                issues.add("MORE_ISSUES: 其他结构问题已省略。");
            }
        }
    }
}
