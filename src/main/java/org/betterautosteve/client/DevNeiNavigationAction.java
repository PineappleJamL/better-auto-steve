package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** 从当前NEI物品结果打开精确原生处理器页面；不创建配方或物品。 */
public final class DevNeiNavigationAction {
    public static final String FURNACE_HANDLER = "codechicken.nei.recipe.FurnaceRecipeHandler";
    private static final int MAX_VISIBLE_ITEMS = 256;
    private final Access access;

    public DevNeiNavigationAction() { this(new ReflectiveAccess()); }
    DevNeiNavigationAction(Access access) {
        if (access == null) { throw new IllegalArgumentException("缺少NEI导航接口"); }
        this.access = access;
    }

    public Result run(String registryName) throws ReflectiveOperationException {
        return run(registryName, FURNACE_HANDLER);
    }

    public Result run(String registryName, String handlerName) throws ReflectiveOperationException {
        if (!FURNACE_HANDLER.equals(handlerName)) { throw failure("只允许精确原生熔炼处理器"); }
        return runSelected(registryName,null,handlerName);
    }

    /** 仅从当前可见物品精确metadata进入指定GT原生路线，不创建或保存树。 */
    public Result runGt(String registryName,int damage,String route) throws ReflectiveOperationException {
        if(damage<0||damage>32767||route==null||route.isEmpty()||route.length()>256||!route.startsWith("gt.recipe.")){
            throw failure("GT导航需要明确metadata与有界正规路线名");
        }
        return runSelected(registryName,Integer.valueOf(damage),route);
    }

    private Result runSelected(String registryName,Integer damage,String handlerName) throws ReflectiveOperationException {
        if (registryName == null || registryName.length() == 0 || registryName.length() > 256) {
            throw failure("registryName为空或超长");
        }
        Object beforeScreen = access.currentScreen();
        Session beforeSession = access.session();
        if (beforeScreen == null || beforeSession == null || !beforeSession.complete()) {
            throw failure("当前世界、玩家或服务器会话未知");
        }
        if (!access.visibleNow()) { throw failure("当前NEI物品面板未显示或不可交互"); }
        List<VisibleItem> visible = access.visibleItems();
        if (visible == null || visible.size() > MAX_VISIBLE_ITEMS) { throw failure("当前NEI结果缺失或超过256项"); }
        VisibleItem selected = null;
        for (VisibleItem item : visible) {
            if (item == null || item.identity == null || item.identity.registryName == null || item.handle == null) { throw failure("当前NEI结果身份缺失"); }
            if (!registryName.equals(item.identity.registryName)) { continue; }
            if(damage!=null&&damage.intValue()!=item.identity.damage){continue;}
            if (selected != null) { throw failure("当前NEI结果含多个同registry物品"); }
            selected = item;
        }
        if (selected == null || !selected.identity.nbtNull) { throw failure("当前结果没有唯一NBT为空物品"); }
        if (!access.visibleNow()) { throw failure("读取结果后NEI物品面板已隐藏"); }
        if (access.currentScreen() != beforeScreen || !beforeSession.same(access.session())) { throw failure("读取结果期间当前会话已变化"); }
        OpenResult opened = access.open(beforeScreen, selected, handlerName);
        if (opened == null || opened.screenAfter == null || opened.screenAfter == beforeScreen
                || opened.sessionAfter == null || !beforeSession.same(opened.sessionAfter)
                || !handlerName.equals(opened.handlerName) || opened.afterIdentity == null
                || !selected.identity.same(opened.afterIdentity) || !opened.delegateStable) {
            throw failure("原生打开后屏幕、会话、handler或物品身份变化");
        }
        if (access.currentScreen() != opened.screenAfter) { throw failure("当前屏幕在后验期间再次变化"); }
        Session afterSession = access.session();
        if (afterSession == null || !beforeSession.same(afterSession)) { throw failure("世界、玩家或服务器在后验期间变化"); }
        if (access.currentScreen() != opened.screenAfter) { throw failure("会话后验期间当前屏幕再次变化"); }
        if (!access.unchanged(selected)) { throw failure("后验期间原生输入字段或NEI结果已变化"); }
        return new Result(selected.identity.registryName, selected.identity.damage, handlerName, true, true, true);
    }

    private static ReflectiveOperationException failure(String reason) {
        return new ReflectiveOperationException("NEI导航：" + reason);
    }

    public static final class Result {
        public final String registryName;
        public final int damage;
        public final String handlerName;
        public final boolean exactHandler;
        public final boolean delegateStable;
        public final boolean screenChanged;
        Result(String registryName, int damage, String handlerName, boolean exactHandler, boolean delegateStable, boolean screenChanged) {
            this.registryName = registryName; this.damage = damage; this.handlerName = handlerName;
            this.exactHandler = exactHandler; this.delegateStable = delegateStable; this.screenChanged = screenChanged;
        }
    }

    static final class ItemIdentity {
        final String registryName;
        final int damage;
        final boolean nbtNull;
        ItemIdentity(String registryName, int damage, boolean nbtNull) {
            this.registryName = registryName; this.damage = damage; this.nbtNull = nbtNull;
        }
        boolean same(ItemIdentity other) {
            return other != null && damage == other.damage && nbtNull == other.nbtNull
                    && registryName.equals(other.registryName);
        }
    }

    static final class VisibleItem {
        final ItemIdentity identity;
        final Object handle;
        VisibleItem(ItemIdentity identity, Object handle) { this.identity = identity; this.handle = handle; }
    }

    static final class Session {
        final Object world, player, server;
        Session(Object world, Object player, Object server) { this.world = world; this.player = player; this.server = server; }
        boolean complete() { return world != null && player != null && server != null; }
        boolean same(Session other) { return other != null && world == other.world && player == other.player && server == other.server; }
    }

    static final class OpenResult {
        final Object screenAfter;
        final String handlerName;
        final ItemIdentity afterIdentity;
        final boolean delegateStable;
        final Session sessionAfter;
        OpenResult(Object screenAfter, String handlerName, ItemIdentity afterIdentity, boolean delegateStable, Session sessionAfter) {
            this.screenAfter = screenAfter; this.handlerName = handlerName; this.afterIdentity = afterIdentity;
            this.delegateStable = delegateStable; this.sessionAfter = sessionAfter;
        }
    }

    interface Access {
        Object currentScreen() throws ReflectiveOperationException;
        Session session() throws ReflectiveOperationException;
        List<VisibleItem> visibleItems() throws ReflectiveOperationException;
        OpenResult open(Object screen, VisibleItem item, String handlerName) throws ReflectiveOperationException;
        default boolean visibleNow() throws ReflectiveOperationException { return false; }
        default boolean unchanged(VisibleItem item) throws ReflectiveOperationException { return true; }
    }

    private static final class ReflectiveAccess implements Access {
        private Object panel, grid, nativeList;
        private Object[] stacks;
        private final List<NeiPlanAdapter.RawStack> guards = new ArrayList<NeiPlanAdapter.RawStack>();
        @Override public boolean visibleNow() throws ReflectiveOperationException {
            Class<?> config = Class.forName("codechicken.nei.NEIClientConfig");
            if (!Boolean.TRUE.equals(invoke(config, "isEnabled", new Class<?>[0]))
                    || !Boolean.FALSE.equals(invoke(config, "isHidden", new Class<?>[0]))) { return false; }
            Object currentPanel = field(Class.forName("codechicken.nei.ItemPanels"), "itemPanel");
            if (currentPanel == null || currentPanel.getClass() != Class.forName("codechicken.nei.ItemPanel")) { return false; }
            Class<?> layout = Class.forName("codechicken.nei.LayoutManager");
            // O隐藏和其它INEIGuiHandler隐藏都可能保留旧mask；只认当前绘制及控制集合的原对象。
            return containsIdentity(field(layout, "drawWidgets"), currentPanel)
                    && containsIdentity(field(layout, "controlWidgets"), currentPanel);
        }
        private static boolean containsIdentity(Object set, Object target) {
            if (set == null || set.getClass() != TreeSet.class || ((TreeSet<?>) set).size() > 256) { return false; }
            int found = 0;
            for (Object item : (TreeSet<?>) set) { if (item == target) { found++; } }
            return found == 1;
        }
        @Override public Object currentScreen() throws ReflectiveOperationException {
            return field(minecraft(), "currentScreen", "field_71462_r");
        }
        @Override public Session session() throws ReflectiveOperationException {
            Object minecraft = minecraft();
            return new Session(field(minecraft, "theWorld", "field_71441_e"), field(minecraft, "thePlayer", "field_71439_g"),
                    call(minecraft, new Class<?>[0], "getIntegratedServer", "func_71401_C"));
        }
        @Override public List<VisibleItem> visibleItems() throws ReflectiveOperationException {
            Object screen = currentScreen();
            String screenName = screen == null ? "" : screen.getClass().getName();
            if (!"net.minecraft.client.gui.inventory.GuiInventory".equals(screenName)
                    && !"codechicken.nei.recipe.GuiCraftingRecipe".equals(screenName)) { throw failure("当前屏幕未经认证"); }
            panel = field(Class.forName("codechicken.nei.ItemPanels"), "itemPanel");
            if (panel == null || panel.getClass() != Class.forName("codechicken.nei.ItemPanel")) { throw failure("当前物品面板类型未知"); }
            grid = invoke(panel, "getGrid", new Class<?>[0]);
            if (grid == null || grid.getClass() != Class.forName("codechicken.nei.ItemsPanelGrid")) { throw failure("当前物品网格类型未知"); }
            nativeList = invoke(grid, "getItems", new Class<?>[0]);
            if (nativeList == null || nativeList.getClass() != ArrayList.class) { throw failure("NEI物品结果缺失或集合未知"); }
            List<?> raw = (List<?>) nativeList;
            if (raw.size() > MAX_VISIBLE_ITEMS) { throw failure("NEI物品结果超过256项"); }
            stacks = raw.toArray(); guards.clear();
            for (Object stack : stacks) { guards.add(raw(stack)); }
            List<VisibleItem> result = new ArrayList<VisibleItem>(raw.size());
            for (int index = 0; index < stacks.length; index++) {
                // 原生可见mask为空则不把另一页或被遮挡结果当作当前可点击物品。
                if (invoke(grid, "getItemRect", new Class<?>[] {int.class}, index) != null) {
                    result.add(new VisibleItem(freeze(stacks[index]), stacks[index]));
                }
            }
            return Collections.unmodifiableList(result);
        }
        @Override public OpenResult open(Object screen, VisibleItem item, String handlerName) throws ReflectiveOperationException {
            Object stack = item.handle;
            Session beforeSession = session();
            ItemIdentity before = freeze(stack);
            if (!before.same(item.identity) || !visibleNow() || currentScreen() != screen || !unchanged(item)) { throw failure("打开前物品或屏幕已变化"); }
            Class<?> crafting = Class.forName("codechicken.nei.recipe.GuiCraftingRecipe");
            if (!Boolean.TRUE.equals(invoke(crafting, "openRecipeGui", new Class<?>[] {String.class, Object[].class}, "item", new Object[] {stack}))) {
                throw failure("NEI原生配方页未打开");
            }
            Object after = currentScreen();
            if (after == null || after.getClass() != crafting) { throw failure("当前屏幕不是精确GuiCraftingRecipe"); }
            Object handlersValue = field(after, "currenthandlers");
            if (handlersValue == null || handlersValue.getClass() != ArrayList.class) { throw failure("当前物品查询处理器集合未知"); }
            List<?> handlers = (List<?>) handlersValue;
            if (handlers.size() > 256) { throw failure("当前物品查询处理器超过256项"); }
            Object[] handlerSnapshot = handlers.toArray();
            Object target = null;
            for (Object handler : handlerSnapshot) {
                if (handler != null && handlerMatches(handler,handlerName)) {
                    if (target != null) { throw failure("当前查询有多个指定原生处理器"); }
                    target = handler;
                }
            }
            if (target == null) { throw failure("当前物品没有指定原生路线"); }
            for (int count = 0; count < handlerSnapshot.length; count++) {
                if (currentScreen() != after || !beforeSession.same(session()) || field(after, "currenthandlers") != handlersValue
                        || handlers.size() != handlerSnapshot.length) { throw failure("切换页时原生会话或处理器集合变化"); }
                for (int index = 0; index < handlerSnapshot.length; index++) {
                    if (handlers.get(index) != handlerSnapshot[index]) { throw failure("切换页时处理器身份变化"); }
                }
                if (invoke(after, "getHandler", new Class<?>[0]) == target) { break; }
                invoke(after, "nextType", new Class<?>[0]);
            }
            if (invoke(after, "getHandler", new Class<?>[0]) != target) { throw failure("未切换到指定原生处理器"); }
            if (currentScreen() != after || !beforeSession.same(session()) || field(after, "currenthandlers") != handlersValue
                    || handlers.size() != handlerSnapshot.length) { throw failure("页切换后会话或处理器集合变化"); }
            for (int index = 0; index < handlerSnapshot.length; index++) {
                if (handlers.get(index) != handlerSnapshot[index]) { throw failure("页切换后处理器身份变化"); }
            }
            String actualHandler = String.valueOf(call(after, new Class<?>[0], "getHandlerName"));
            ItemIdentity afterIdentity = freeze(stack);
            return new OpenResult(after, actualHandler, afterIdentity, unchanged(item), session());
        }
        private static boolean handlerMatches(Object handler,String expected)throws ReflectiveOperationException {
            if(FURNACE_HANDLER.equals(expected)){return handler.getClass().getName().equals(expected);}
            if(handler.getClass()!=Class.forName("gregtech.nei.GTNEIDefaultHandler")){return false;}
            Object info=invoke(Class.forName("codechicken.nei.recipe.GuiRecipeTab"),"getHandlerInfo",
                    new Class<?>[]{Class.forName("codechicken.nei.recipe.IRecipeHandler")},handler);
            return info!=null&&expected.equals(invoke(info,"getHandlerName",new Class<?>[0]));
        }
        private static ItemIdentity freeze(Object stack) throws ReflectiveOperationException {
            Object delegate = field(stack, "delegate");
            Object name = field(delegate, "name");
            if (!(name instanceof String) || ((String) name).length() == 0) { throw failure("物品registryName未知"); }
            Object damage = field(stack, "itemDamage", "field_77991_e");
            Object tag = field(stack, "stackTagCompound", "field_77990_d");
            if (!(damage instanceof Integer)) { throw failure("物品damage类型未知"); }
            return new ItemIdentity((String) name, (Integer) damage, tag == null);
        }
        private static Object minecraft() throws ReflectiveOperationException {
            return call(Class.forName("net.minecraft.client.Minecraft"), new Class<?>[0], "getMinecraft", "func_71410_x");
        }
        @Override public boolean unchanged(VisibleItem item) throws ReflectiveOperationException {
            if (field(Class.forName("codechicken.nei.ItemPanels"), "itemPanel") != panel || field(panel, "grid") != grid
                    || field(grid, "realItems") != nativeList || ((List<?>) nativeList).size() != stacks.length) { return false; }
            for (int index = 0; index < stacks.length; index++) {
                if (((List<?>) nativeList).get(index) != stacks[index] || !guards.get(index).unchanged()) { return false; }
            }
            return true;
        }
        private static NeiPlanAdapter.RawStack raw(Object stack) throws ReflectiveOperationException {
            return NeiPlanAdapter.rawStackFields(stack, Class.forName("net.minecraft.item.ItemStack"), Class.forName("net.minecraft.item.Item"),
                    Class.forName("net.minecraft.nbt.NBTTagCompound"), Class.forName("cpw.mods.fml.common.registry.RegistryDelegate"),
                    Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate"));
        }
        private static Object field(Object target, String... names) throws ReflectiveOperationException {
            Class<?> type = target instanceof Class<?> ? (Class<?>) target : target.getClass();
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                for (String name : names) {
                    try { Field field = current.getDeclaredField(name); field.setAccessible(true); return field.get(target instanceof Class<?> ? null : target); }
                    catch (NoSuchFieldException absent) { }
                }
            }
            throw failure("原生字段缺失");
        }
        private static Object call(Object target, Class<?>[] types, String... names) throws ReflectiveOperationException {
            for (String name : names) {
                try { return invoke(target, name, types); }
                catch (NoSuchMethodException absent) { /* 仅尝试精确MCP/SRG名称。 */ }
            }
            throw failure("原生方法缺失");
        }
        private static Object invoke(Object target, String name, Class<?>[] types, Object... arguments) throws ReflectiveOperationException {
            Class<?> source = target instanceof Class<?> ? (Class<?>) target : target.getClass();
            for (Class<?> current = source; current != null; current = current.getSuperclass()) {
                try { Method method = current.getDeclaredMethod(name, types); method.setAccessible(true); return method.invoke(target instanceof Class<?> ? null : target, arguments); }
                catch (NoSuchMethodException absent) { }
            }
            throw new NoSuchMethodException(name);
        }
    }
}
