package org.betterautosteve.client;

import java.util.Map;

/** 固定只读请求的屏幕身份门，不缓存或产生任务许可。 */
final class DevFurnacePreviewAction {
    interface Access {
        Object currentScreen() throws ReflectiveOperationException;
        Map<String, Object> capture(Object screen) throws ReflectiveOperationException;
    }
    private DevFurnacePreviewAction() {}
    static Map<String, Object> capture(Access access) throws ReflectiveOperationException {
        Object screen = access.currentScreen();
        if (screen == null) { throw new ReflectiveOperationException("需要当前真实NEI合成树"); }
        Map<String, Object> result = access.capture(screen);
        // 原生物品查询可能换屏；已离开的树不能再作为当前树成功发布。
        if (access.currentScreen() != screen || result == null || !Boolean.FALSE.equals(result.get("executable"))) {
            throw new ReflectiveOperationException("当前树已变化或结果不是只读熔炼预览");
        }
        return result;
    }
}
