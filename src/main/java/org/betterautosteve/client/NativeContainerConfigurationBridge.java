package org.betterautosteve.client;

/** 生成子类跨ClassLoader调用的公共入口；任何路径都不回落到原生库存输入。 */
public final class NativeContainerConfigurationBridge {
    interface Handler {
        boolean valid(Object manager) throws Exception;
        void mouse() throws Exception;
        void keyboard() throws Exception;
        void failed(Throwable error);
    }
    private static volatile Binding current;
    private NativeContainerConfigurationBridge() { }

    static void attach(Object manager, Handler handler) {
        if (manager == null || handler == null) { throw new IllegalArgumentException("缺少独占输入会话"); }
        Binding old = current;
        if (old != null && old.thread != Thread.currentThread()) { throw new IllegalStateException("输入会话线程不符"); }
        current = new Binding(manager, handler);
    }
    static void detach(Object manager) {
        Binding value = current;
        if (value != null && value.manager == manager && value.thread == Thread.currentThread()) { current = null; }
    }
    public static boolean mouse(Object manager) { dispatch(manager, true); return true; }
    public static void keyboard(Object manager) { dispatch(manager, false); }

    private static void dispatch(Object manager, boolean mouse) {
        Binding value = current;
        // resize前或关闭后的旧子类仍只能吞事件，不能借缺少会话去调用super。
        if (value == null || value.manager != manager || value.thread != Thread.currentThread()) { return; }
        try {
            if (!value.handler.valid(manager)) { throw new IllegalStateException("原生配置窗口身份已失效"); }
            if (mouse) { value.handler.mouse(); } else { value.handler.keyboard(); }
        } catch (Exception | LinkageError error) {
            try { value.handler.failed(error); }
            catch (RuntimeException | LinkageError ignored) { /* 关闭失败仍保留输入屏障。 */ }
        }
    }
    private static final class Binding {
        final Object manager; final Handler handler; final Thread thread = Thread.currentThread();
        Binding(Object manager, Handler handler) { this.manager = manager; this.handler = handler; }
    }
}
