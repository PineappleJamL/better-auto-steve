package org.betterautosteve.client;

public final class NativeContainerConfigurationBridgeTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Object manager = new Object(); Fake handler = new Fake();
        NativeContainerConfigurationBridge.attach(manager, handler);
        for (int button = -1; button <= 15; button++) {
            for (int state = 0; state < 4; state++) {
                check(NativeContainerConfigurationBridge.mouse(manager), "移动/滚轮/各键按放拖动始终消费");
            }
        }
        check(handler.mouse == 68, "有效事件仅交给助手");
        for (int key = 0; key < 256; key++) { NativeContainerConfigurationBridge.keyboard(manager); }
        check(handler.keyboard == 256, "所有原始键仅交给助手");
        handler.valid = false;
        check(NativeContainerConfigurationBridge.mouse(manager), "过期事件仍消费");
        NativeContainerConfigurationBridge.keyboard(manager);
        check(handler.mouse == 68 && handler.keyboard == 256 && handler.failures == 2, "过期不解码且请求关闭");
        handler.valid = true; handler.throwInput = true;
        check(NativeContainerConfigurationBridge.mouse(manager), "助手异常不能回落原输入");
        NativeContainerConfigurationBridge.keyboard(manager);
        check(handler.failures == 4, "输入异常均请求关闭");
        handler.throwFailure = true;
        check(NativeContainerConfigurationBridge.mouse(manager), "关闭回调异常仍吞事件");
        NativeContainerConfigurationBridge.keyboard(manager);
        NativeContainerConfigurationBridge.detach(new Object());
        check(NativeContainerConfigurationBridge.mouse(new Object()), "迟到或未知自有manager永不放行");
        NativeContainerConfigurationBridge.detach(manager);
        check(NativeContainerConfigurationBridge.mouse(manager), "已退出manager迟到事件仍消费");
        NativeContainerConfigurationBridge.keyboard(manager);
        Fake next = new Fake(); NativeContainerConfigurationBridge.attach(manager, next);
        Thread other = new Thread(() -> NativeContainerConfigurationBridge.mouse(manager));
        other.start(); other.join();
        check(next.mouse == 0 && next.failures == 0, "非owner线程不访问GUI回调");
        NativeContainerConfigurationBridge.detach(manager);
        System.out.println("NativeContainerConfigurationBridgeTest: " + checks + " checks");
    }
    private static void check(boolean value, String reason) { checks++; if (!value) { throw new AssertionError(reason); } }
    private static final class Fake implements NativeContainerConfigurationBridge.Handler {
        boolean valid = true, throwInput, throwFailure; int mouse, keyboard, failures;
        public boolean valid(Object manager) { return valid; }
        public void mouse() { if (throwInput) { throw new IllegalStateException("mouse"); } mouse++; }
        public void keyboard() { if (throwInput) { throw new IllegalStateException("keyboard"); } keyboard++; }
        public void failed(Throwable error) { failures++; if (throwFailure) { throw new IllegalStateException("close"); } }
    }
}
