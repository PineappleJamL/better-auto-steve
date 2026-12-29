package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** 缓存 MCP/SRG 两种名称的入口；游戏对象只在客户端线程访问。 */
final class ClientAccess {
    private final Object minecraft;
    private final Object binding;
    private final Field screen;
    private final Field player;
    private final Field world;
    private final Method getKeyCode;
    private final Method keyboardDown;
    private final Method mouseDown;
    private final Method repeatEvent;
    private final Method singleplayer;

    ClientAccess() throws ReflectiveOperationException {
        Class<?> minecraftClass = Class.forName("net.minecraft.client.Minecraft");
        minecraft = method(minecraftClass, new Class<?>[0], "getMinecraft", "func_71410_x").invoke(null);
        screen = field(minecraftClass, "currentScreen", "field_71462_r");
        player = field(minecraftClass, "thePlayer", "field_71439_g");
        world = field(minecraftClass, "theWorld", "field_71441_e");
        singleplayer = method(minecraftClass, new Class<?>[0], "isSingleplayer", "func_71356_B");
        Class<?> bindingClass = Class.forName("net.minecraft.client.settings.KeyBinding");
        binding = bindingClass.getConstructor(String.class, int.class, String.class)
                .newInstance("key.gtnhwalking.snapshot", 0, "key.categories.gtnhwalking");
        Class.forName("cpw.mods.fml.client.registry.ClientRegistry")
                .getMethod("registerKeyBinding", bindingClass).invoke(null, binding);
        getKeyCode = method(bindingClass, new Class<?>[0], "getKeyCode", "func_151463_i");
        keyboardDown = Class.forName("org.lwjgl.input.Keyboard").getMethod("isKeyDown", int.class);
        repeatEvent = Class.forName("org.lwjgl.input.Keyboard").getMethod("isRepeatEvent");
        mouseDown = Class.forName("org.lwjgl.input.Mouse").getMethod("isButtonDown", int.class);
    }

    Object currentScreen() throws IllegalAccessException { return screen.get(minecraft); }
    Object currentPlayer() throws IllegalAccessException { return player.get(minecraft); }
    Object currentWorld() throws IllegalAccessException { return world.get(minecraft); }
    boolean isSingleplayer() throws ReflectiveOperationException { return (Boolean) singleplayer.invoke(minecraft); }

    void observeNeiKeys(final Runnable request) throws ReflectiveOperationException {
        Class<?> listenerType = Class.forName("codechicken.nei.guihook.IContainerInputHandler");
        Object listener = Proxy.newProxyInstance(listenerType.getClassLoader(), new Class<?>[] {listenerType},
                new NeiInputObserver(new NeiInputObserver.State() {
                    @Override public int keyCode() throws ReflectiveOperationException {
                        return ((Number) getKeyCode.invoke(binding)).intValue();
                    }
                    @Override public boolean repeated() throws ReflectiveOperationException {
                        return (Boolean) repeatEvent.invoke(null);
                    }
                }, request));
        Class.forName("codechicken.nei.guihook.GuiContainerManager")
                .getMethod("addInputHandler", listenerType).invoke(null, listener);
    }

    boolean mouseBinding() throws ReflectiveOperationException {
        return ((Number) getKeyCode.invoke(binding)).intValue() < 0;
    }

    boolean keyDown() throws ReflectiveOperationException {
        int code = ((Number) getKeyCode.invoke(binding)).intValue();
        // 未绑定时不访问输入设备，也不改变其他模组的按键状态。
        if (code == 0) { return false; }
        if (code > 0 && code < 256) { return (Boolean) keyboardDown.invoke(null, code); }
        if (code >= -100 && code < 0) { return (Boolean) mouseDown.invoke(null, code + 100); }
        return false;
    }

    boolean notice(String text) throws IllegalAccessException {
        if (currentPlayer() == null) { return false; }
        return ScreenNotice.show(text);
    }

    private static Field field(Class<?> type, String... names) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (String name : names) {
                try {
                    Field result = current.getDeclaredField(name);
                    result.setAccessible(true);
                    return result;
                } catch (NoSuchFieldException ignored) { /* 继续检查另一套映射。 */ }
            }
        }
        throw new NoSuchFieldException(type.getName() + ": " + names[0]);
    }

    private static Method method(Class<?> type, Class<?>[] arguments, String... names) throws NoSuchMethodException {
        for (String name : names) {
            try { return type.getMethod(name, arguments); }
            catch (NoSuchMethodException ignored) { /* 兼容开发环境与正式游戏的名称。 */ }
        }
        throw new NoSuchMethodException(type.getName() + ": " + names[0]);
    }
}
