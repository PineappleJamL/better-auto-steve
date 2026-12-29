package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 仅证明原生合组没有改四个原书签的物品、数量和配方字段，不认证路线或授予执行。 */
final class DevNeiBookmarkMergeGuard {
    private final List<Value> fields = new ArrayList<Value>();
    private final List<ListState> lists = new ArrayList<ListState>();
    private final List<MapState> maps = new ArrayList<MapState>();
    private final IdentityHashMap<Object, NeiPlanAdapter.RawStack> stacks = new IdentityHashMap<Object, NeiPlanAdapter.RawStack>();
    private final Object[] items;
    private final int[] groups = new int[4];
    private final Field groupField;

    static DevNeiBookmarkMergeGuard capture(Object[] items) throws ReflectiveOperationException {
        if (items == null || items.length != 4 || items[0] == null) { throw failure("必须提供四个原书签"); }
        ClassLoader loader = items[0].getClass().getClassLoader();
        return captureFields(items, Class.forName("codechicken.nei.bookmark.BookmarkItem", false, loader),
                Class.forName("codechicken.nei.recipe.Recipe$RecipeId", false, loader),
                Class.forName("codechicken.nei.bookmark.BookmarkItem$BookmarkItemType", false, loader),
                Class.forName("net.minecraft.item.ItemStack", false, loader), Class.forName("net.minecraft.item.Item", false, loader),
                Class.forName("net.minecraft.nbt.NBTTagCompound", false, loader),
                Class.forName("cpw.mods.fml.common.registry.RegistryDelegate", false, loader),
                Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate", false, loader));
    }

    /** 测试注入精确字段类；不生成或替代任何net.minecraft对象。 */
    static DevNeiBookmarkMergeGuard captureFields(Object[] items, Class<?> bookmarkType, Class<?> recipeType, Class<?> typeType,
            Class<?> stackType, Class<?> itemType, Class<?> tagType, Class<?> delegateType, Class<?> delegateClass)
            throws ReflectiveOperationException {
        return new DevNeiBookmarkMergeGuard(items, bookmarkType, recipeType, typeType,
                stackType, itemType, tagType, delegateType, delegateClass);
    }

    private DevNeiBookmarkMergeGuard(Object[] source, Class<?> bookmarkType, Class<?> recipeType, Class<?> typeType,
            Class<?> stackType, Class<?> itemType, Class<?> tagType, Class<?> delegateType, Class<?> delegateClass)
            throws ReflectiveOperationException {
        if (source == null || source.length != 4) { throw failure("必须提供四个原书签"); }
        items = source.clone();
        groupField = field(bookmarkType, "groupId", int.class);
        IdentityHashMap<Object, Boolean> seenItems = new IdentityHashMap<Object, Boolean>();
        IdentityHashMap<Object, Boolean> seenRecipes = new IdentityHashMap<Object, Boolean>();
        int first = 0, second = 0;
        for (int index = 0; index < items.length; index++) {
            Object bookmark = items[index];
            if (bookmark == null || bookmark.getClass() != bookmarkType || seenItems.put(bookmark, true) != null) {
                throw failure("书签类型未认证或原对象重复");
            }
            groups[index] = groupField.getInt(bookmark);
            if (groups[index] == 1) { first++; } else if (groups[index] == 2) { second++; }
            else { throw failure("只接受原生组1和组2"); }
            Object stack = read(bookmark, bookmarkType, "itemStack", stackType);
            freezeStack(stack, stackType, itemType, tagType, delegateType, delegateClass);
            Object recipe = read(bookmark, bookmarkType, "recipeId", recipeType);
            if (recipe == null || recipe.getClass() != recipeType) { throw failure("配方键类型未认证"); }
            Object type = read(bookmark, bookmarkType, "type", typeType);
            if (type == null || type.getClass() != typeType) { throw failure("书签用途类型未认证"); }
            for (String name : new String[] {"multiplier", "factor", "chance"}) { read(bookmark, bookmarkType, name, long.class); }
            read(bookmark, bookmarkType, "fluidCellAmount", int.class);
            Object permutations = read(bookmark, bookmarkType, "permutations", Map.class);
            if (permutations != null) {
                MapState state = new MapState(permutations); maps.add(state);
                for (Object value : state.values) { freezeStack(value, stackType, itemType, tagType, delegateType, delegateClass); }
            }
            if (seenRecipes.put(recipe, true) == null) {
                Object handler = read(recipe, recipeType, "handlerName", String.class);
                if (handler == null) { throw failure("配方处理器名称缺失"); }
                Object ingredients = read(recipe, recipeType, "ingredients", List.class);
                ListState state = new ListState(ingredients); lists.add(state);
                for (Object ingredient : state.values) { freezeStack(ingredient, stackType, itemType, tagType, delegateType, delegateClass); }
                freezeStack(read(recipe, recipeType, "result", stackType), stackType, itemType, tagType, delegateType, delegateClass);
            }
        }
        if (first != 2 || second != 2) { throw failure("两个原生组必须各有两项"); }
        // 全部直接字段已先冻结；此处和动作末检均不调用Item、NBT、配方或书签数量查询。
        requireUnchanged(false);
    }

    void requireUnchanged(boolean merged) throws ReflectiveOperationException {
        for (int index = 0; index < items.length; index++) {
            if (groupField.getInt(items[index]) != (merged ? 1 : groups[index])) { throw failure("书签所属组变化不符"); }
        }
        for (Value value : fields) { if (!value.unchanged()) { throw failure("书签或配方直接字段已变化"); } }
        for (ListState list : lists) { if (!list.unchanged()) { throw failure("配方原料列表结构已变化"); } }
        for (MapState map : maps) { if (!map.unchanged()) { throw failure("书签替代物映射结构已变化"); } }
        for (NeiPlanAdapter.RawStack stack : stacks.values()) { if (!stack.unchanged()) { throw failure("书签或配方原生栈已变化"); } }
    }

    private Object read(Object owner, Class<?> exactType, String name, Class<?> valueType) throws ReflectiveOperationException {
        Field raw = field(exactType, name, valueType); Object value = raw.get(owner);
        fields.add(new Value(owner, raw, value)); return value;
    }
    private void freezeStack(Object stack, Class<?> stackType, Class<?> itemType, Class<?> tagType,
            Class<?> delegateType, Class<?> delegateClass) throws ReflectiveOperationException {
        NeiPlanAdapter.RawStack old = stacks.get(stack);
        if (old != null) { if (!old.unchanged()) { throw failure("冻结期间物品已变化"); } return; }
        stacks.put(stack, NeiPlanAdapter.rawStackFields(stack, stackType, itemType, tagType, delegateType, delegateClass));
    }
    private static Field field(Class<?> owner, String name, Class<?> expectedType) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != expectedType || Modifier.isStatic(field.getModifiers())) { throw failure("直接字段类型或归属不符"); }
        field.setAccessible(true); return field;
    }
    private static ReflectiveOperationException failure(String reason) { return new ReflectiveOperationException("原生书签合组拒绝：" + reason); }

    private static final class Value {
        final Object owner, value; final Field field;
        Value(Object owner, Field field, Object value) { this.owner = owner; this.field = field; this.value = value; }
        boolean unchanged() throws IllegalAccessException {
            Object actual = field.get(owner);
            // primitive只会装箱为JDK值；引用一律身份相等，不运行未知equals。
            return field.getType().isPrimitive() ? value.equals(actual) : value == actual;
        }
    }
    private static final class ListState {
        final List<?> original; final Object[] values;
        ListState(Object value) throws ReflectiveOperationException {
            if (!(value instanceof List<?>)) { throw failure("配方原料列表缺失"); }
            Class<?> type = value.getClass();
            if (type != ArrayList.class && type != Arrays.asList().getClass() && type != Collections.emptyList().getClass()
                    && type != Collections.singletonList(null).getClass()) { throw failure("配方列表实现未认证"); }
            original = (List<?>) value;
            if (original.size() > 16) { throw failure("配方原料列表超过16项"); }
            values = original.toArray();
        }
        boolean unchanged() {
            if (original.size() != values.length) { return false; }
            for (int index = 0; index < values.length; index++) { if (original.get(index) != values[index]) { return false; } }
            return true;
        }
    }
    private static final class MapState {
        final Map<?, ?> original; final Object[] keys, values;
        MapState(Object value) throws ReflectiveOperationException {
            if (!(value instanceof Map<?, ?>)) { throw failure("替代物映射缺失"); }
            Class<?> type = value.getClass();
            if (type != HashMap.class && type != LinkedHashMap.class && type != IdentityHashMap.class
                    && type != Collections.emptyMap().getClass() && type != Collections.singletonMap(null, null).getClass()) {
                throw failure("替代物映射实现未认证");
            }
            original = (Map<?, ?>) value;
            if (original.size() > 16) { throw failure("替代物映射超过16项"); }
            keys = new Object[original.size()]; values = new Object[keys.length]; int index = 0;
            for (Map.Entry<?, ?> entry : original.entrySet()) {
                if (!(entry.getKey() instanceof String)) { throw failure("替代物映射键未认证"); }
                keys[index] = entry.getKey(); values[index] = entry.getValue(); index++;
            }
        }
        boolean unchanged() {
            if (original.size() != keys.length) { return false; }
            for (Map.Entry<?, ?> entry : original.entrySet()) {
                int found = -1;
                for (int index = 0; index < keys.length; index++) { if (entry.getKey() == keys[index]) { found = index; break; } }
                if (found < 0 || entry.getValue() != values[found]) { return false; }
            }
            return true;
        }
    }
}