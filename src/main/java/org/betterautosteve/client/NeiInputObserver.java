package org.betterautosteve.client;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;

/** 使用事件中的键码，避免键已释放时再次轮询导致短按丢失。 */
final class NeiInputObserver implements InvocationHandler {
    interface State {
        int keyCode() throws ReflectiveOperationException;
        boolean repeated() throws ReflectiveOperationException;
    }

    private final State state;
    private final Runnable request;

    NeiInputObserver(State state, Runnable request) { this.state = state; this.request = request; }

    @Override public Object invoke(Object proxy, Method invoked, Object[] args) throws Throwable {
        String name = invoked.getName();
        if (invoked.getDeclaringClass() == Object.class) {
            if ("hashCode".equals(name)) { return System.identityHashCode(proxy); }
            if ("equals".equals(name)) { return proxy == args[0]; }
            return "BetterAutoSteveDiagnosticInputObserver";
        }
        if ("onKeyTyped".equals(name) && args != null && args.length == 3) {
            int code = state.keyCode();
            if (code > 0 && code == ((Number) args[2]).intValue() && !state.repeated()) { request.run(); }
        }
        // 只观察事件，绝不吞掉 NEI 或其他模组的输入。
        return invoked.getReturnType() == boolean.class ? Boolean.FALSE : null;
    }
}
