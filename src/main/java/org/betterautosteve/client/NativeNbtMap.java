package org.betterautosteve.client;

import java.util.HashMap;
import java.util.Map;

/** 只认证原版NBT映射与本整合包精确Hodgepodge替换类。 */
public final class NativeNbtMap {
    private static final String FAST_MAP = "it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap";
    private NativeNbtMap() { }

    public static boolean isSupportedExact(Object value, ClassLoader nbtLoader) {
        if (!(value instanceof Map<?, ?>) || nbtLoader == null) { return false; }
        Class<?> actual = value.getClass();
        if (actual == HashMap.class) { return true; }
        try {
            Class<?> fastMap = Class.forName(FAST_MAP, false, nbtLoader);
            // 允许可信NBT加载器的父加载器提供发行库；不让value自己的加载器认证自己。
            return actual == fastMap && Map.class.isAssignableFrom(fastMap);
        } catch (ClassNotFoundException unavailable) {
            return false;
        }
    }
}
