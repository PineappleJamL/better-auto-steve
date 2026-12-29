package org.betterautosteve.client;

import java.util.Collections;
import java.util.Map;

public final class DevFurnacePreviewActionTest {
    private static int checks;
    private DevFurnacePreviewActionTest() {}
    public static void main(String[] args) throws Exception {
        Fake access = new Fake();
        check(DevFurnacePreviewAction.capture(access) == access.result && access.captures == 1,
                "当前屏幕只显式读取一次，不修改只读结果");
        access = new Fake(); access.screen = null; reject(access);
        check(access.captures == 0, "无屏幕不派发读取");
        access = new Fake(); access.change = true; reject(access);
        check(access.captures == 1, "晚换屏不重读或重试");
        access = new Fake(); access.executable = true; reject(access);
        System.out.println("DevFurnacePreviewActionTest: " + checks + " checks passed");
    }
    private static void reject(Fake access) throws Exception {
        try { DevFurnacePreviewAction.capture(access); }
        catch (ReflectiveOperationException expected) { checks++; return; }
        throw new AssertionError("未知屏幕或执行结果必须拒绝");
    }
    private static void check(boolean value, String reason) {
        if (!value) { throw new AssertionError(reason); } checks++;
    }
    private static final class Fake implements DevFurnacePreviewAction.Access {
        Object screen = new Object();
        boolean change, executable;
        int captures;
        final Map<String, Object> result = Collections.<String, Object>singletonMap("executable", false);
        @Override public Object currentScreen() { return screen; }
        @Override public Map<String, Object> capture(Object expected) {
            if (screen != expected) { throw new AssertionError("错误屏幕"); }
            captures++;
            if (change) { screen = new Object(); }
            return executable ? Collections.<String, Object>singletonMap("executable", true) : result;
        }
    }
}
