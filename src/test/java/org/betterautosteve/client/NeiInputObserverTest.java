package org.betterautosteve.client;

import java.lang.reflect.Proxy;

public final class NeiInputObserverTest {
    public interface InputHandler {
        void onKeyTyped(Object screen, char character, int keyCode);
        boolean keyTyped(Object screen, char character, int keyCode);
    }

    private NeiInputObserverTest() {}

    public static void main(String[] args) {
        final int[] binding = {0};
        final boolean[] repeat = {false};
        final int[] requests = {0};
        NeiInputObserver.State state = new NeiInputObserver.State() {
            @Override public int keyCode() { return binding[0]; }
            @Override public boolean repeated() { return repeat[0]; }
        };
        InputHandler listener = (InputHandler) Proxy.newProxyInstance(InputHandler.class.getClassLoader(),
                new Class<?>[] {InputHandler.class}, new NeiInputObserver(state, new Runnable() {
                    @Override public void run() { requests[0]++; }
                }));
        listener.onKeyTyped(new Object(), 'x', 100);
        check(requests[0] == 0, "默认未绑定不触发");
        binding[0] = 100;
        listener.onKeyTyped(new Object(), 'x', 99);
        check(requests[0] == 0, "其他按键不触发");
        listener.onKeyTyped(new Object(), 'x', 100);
        check(requests[0] == 1, "事件已出队的短按无需再查询物理按下状态");
        repeat[0] = true;
        listener.onKeyTyped(new Object(), 'x', 100);
        check(requests[0] == 1, "按住产生的重复事件不重复触发");
        check(!listener.keyTyped(new Object(), 'x', 100), "观察者不吞掉其他模组按键");
        check(listener.equals(listener) && !listener.equals(new Object()), "代理按身份比较");
        check(listener.hashCode() == System.identityHashCode(listener), "集合可稳定存放代理");
        check(listener.toString().contains("DiagnosticInputObserver"), "日志可识别代理");
        System.out.println("NeiInputObserverTest: 8 checks passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }
}
