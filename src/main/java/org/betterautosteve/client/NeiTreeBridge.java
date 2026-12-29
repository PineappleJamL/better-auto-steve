package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.awt.geom.Point2D;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** 精确 NEI 树的输入与视口桥；不读库存，不修改路线，也不拥有任务执行权限。 */
final class NeiTreeBridge implements AutoCloseable {
    interface Listener {
        boolean enabled(Object screen);
        boolean click(int x, int y);
        default boolean scroll(int x, int y, int delta) { return false; }
        default void blockedInput(boolean mouse) throws ReflectiveOperationException { }
    }
    interface Access {
        default boolean inputReady() throws ReflectiveOperationException { return true; }
        default boolean mouseContext() throws ReflectiveOperationException { return false; }
        default String inputPath(Object screen) throws ReflectiveOperationException { return ""; }
        boolean tree(Object screen);
        Object field(Object owner, String name) throws ReflectiveOperationException;
        Object call(Object owner, String name, Class<?>[] types, Object... arguments) throws ReflectiveOperationException;
        String identity(Object bookmark) throws ReflectiveOperationException;
        String fluidIdentity(Object bookmark) throws ReflectiveOperationException;
        int[] mouse(Object screen) throws ReflectiveOperationException;
        Object install(InvocationHandler handler) throws ReflectiveOperationException;
        void remove(Object handler) throws ReflectiveOperationException;
    }
    interface BindingAccess {
        Object existing() throws ReflectiveOperationException;
        Object register(int code) throws ReflectiveOperationException;
        int code(Object binding) throws ReflectiveOperationException;
        void code(Object binding, int code) throws ReflectiveOperationException;
        int unhash(int code) throws ReflectiveOperationException;
    }
    static Object registerLeftBinding(BindingAccess access) throws ReflectiveOperationException {
        Object existing = access.existing();
        if (existing != null) { return existing; }
        Object binding = access.register(-100);
        int code = access.code(binding);
        // 仅首次精确默认修复：本地NEI会把负鼠标码误作带修饰键的hash，不覆盖既有用户改键。
        if (code != -100 && code == access.unhash(-100)) { access.code(binding, -100); }
        return binding;
    }
    static int[] nativeMouseFrame(Object source, int nativeButton, boolean modified, Access access) throws ReflectiveOperationException {
        if (nativeButton != 0) { throw failure("当前不是真实左键按下上下文"); }
        Object value = access.call(source, "getMousePosition", NONE);
        if (!(value instanceof Point2D)) { throw failure("原生NEI鼠标坐标类型不符"); }
        Point2D point = (Point2D)value;
        double x = point.getX(), y = point.getY();
        if (!Double.isFinite(x) || !Double.isFinite(y) || x < Integer.MIN_VALUE || x > Integer.MAX_VALUE
                || y < Integer.MIN_VALUE || y > Integer.MAX_VALUE) { throw failure("原生NEI鼠标坐标无效"); }
        return new int[]{(int)Math.floor(x), (int)Math.floor(y), 0, 1, modified ? 1 : 0};
    }
    static final class Hit {
        final int nodeId;
        final boolean leaf;
        final String ingredientIdentity;
        Hit(int id, boolean leaf, String ingredientIdentity) {
            nodeId = id; this.leaf = leaf; this.ingredientIdentity = ingredientIdentity;
        }
    }
    static final class NodePoint {
        final int nodeId;
        final boolean leaf;
        final int x, y, size;
        NodePoint(int id, boolean leaf, int x, int y, int size) {
            nodeId = id; this.leaf = leaf; this.x = x; this.y = y; this.size = size;
        }
    }

    private static final String TREE = "codechicken.nei.bookmark.tree.GuiCraftingTree";
    static boolean isTreeScreen(Object value) {
        return value != null && TREE.equals(value.getClass().getName());
    }
    private static final Class<?>[] NONE = new Class<?>[0];
    private static final Class<?>[] POINT = {Point2D.class};
    private static final Class<?>[] XY = {int.class, int.class};
    private static final Class<?>[] RECT = {int.class, int.class, int.class, int.class};
    private final Access access;
    private final Listener listener;
    private final Object handler;
    private final Map<Object,Hit> hits = new IdentityHashMap<Object,Hit>();
    private Object screen, math, items, canvas, camera,blockedScreen;
    private List<?> capturedItems;
    private int[] originalViewport, appliedViewport;
    private boolean closed, inputFailed;
    private String inputFailure = "";
    private String lastInput = "NONE";
    private String inputPath = "";
    private long earlyCallbacks, scopedCallbacks;

    NeiTreeBridge(Listener listener) throws ReflectiveOperationException { this(listener, new ReflectiveAccess()); }
    NeiTreeBridge(Listener listener, Access access) throws ReflectiveOperationException {
        if (listener == null || access == null) { throw new IllegalArgumentException("树桥监听与接口缺失"); }
        this.listener = listener; this.access = access;
        handler = access.install(new InvocationHandler() {
            @Override public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
                if (method.getDeclaringClass() == Object.class) {
                    if ("equals".equals(method.getName())) { return proxy == arguments[0]; }
                    if ("hashCode".equals(method.getName())) { return System.identityHashCode(proxy); }
                    return "GTNH walking tree input";
                }
                if ("onHotkeyPressed".equals(method.getName()) && arguments != null && arguments.length == 1) {
                    earlyCallbacks++;
                    lastInput = "onHotkeyPressed source=" + (arguments[0] == null ? "null" : arguments[0].getClass().getName())
                            + " sameScreen=" + (screen != null && arguments[0] == screen) + " closed=" + closed;
                    if(!closed&&blockedScreen!=null&&arguments[0]==blockedScreen){
                        try{listener.blockedInput(access.mouseContext());}catch(ReflectiveOperationException|RuntimeException failure){recordInputFailure(failure);}
                        return true;
                    }
                    if (closed || screen == null || arguments[0] != screen) { return false; }
                    boolean enabled = false;
                    try {
                        if (!NeiTreeBridge.this.listener.enabled(arguments[0])) { lastInput += " enabled=false"; return false; }
                        lastInput += " enabled=true";
                        enabled = true; scopedCallbacks++;
                        boolean mouseContext = NeiTreeBridge.this.access.mouseContext();
                        lastInput += " mouseContext=" + mouseContext;
                        if (!mouseContext) { lastInput += " keyboard=true handled=false"; return false; }
                        if (!valid(arguments[0])) { lastInput += " valid=false invalid-consumed=true handled=true"; return true; }
                        int[] mouse = NeiTreeBridge.this.access.mouse(arguments[0]);
                        lastInput += " mouse=" + Arrays.toString(mouse);
                        if (mouse != null && mouse.length == 5 && mouse[2] == 0 && mouse[3] == 1 && mouse[4] == 0) {
                            boolean handled = NeiTreeBridge.this.listener.click(mouse[0], mouse[1]);
                            lastInput += " handled=" + handled;
                            return handled;
                        }
                        lastInput += " filtered=true handled=false";
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                        // 已确认的自有编辑不能在故障时穿透原生路线操作；故障保留供客户端报告。
                        recordInputFailure(unavailable);
                        lastInput += " failure=" + inputFailure + " handled=" + enabled;
                        return enabled;
                    }
                }
                if ("mouseScrolled".equals(method.getName()) && arguments != null && arguments.length == 4
                        && !closed && screen != null && arguments[0] == screen) {
                    boolean enabled = false;
                    try {
                        if (NeiTreeBridge.this.listener.enabled(arguments[0])) {
                            enabled = true;
                            if (!valid(arguments[0])) { lastInput = "mouseScrolled valid=false invalid-consumed=true handled=true"; return true; }
                            return NeiTreeBridge.this.listener.scroll((Integer)arguments[1], (Integer)arguments[2], (Integer)arguments[3]);
                        }
                    } catch (RuntimeException | LinkageError unavailable) {
                        recordInputFailure(unavailable);
                        return enabled;
                    }
                }
                return method.getReturnType() == boolean.class ? Boolean.FALSE : null;
            }
        });
    }

    void blockInput(Object tree)throws ReflectiveOperationException {
        if(closed||!access.tree(tree)){throw failure("窗口确认的原树无效");}blockedScreen=tree;
    }
    void unblockInput(Object tree){if(blockedScreen==tree){blockedScreen=null;}}
    void bind(Object tree, ExecutionPlan plan) throws ReflectiveOperationException {
        if (closed || !access.tree(tree) || plan == null) { throw failure("树或冻结计划无效"); }
        inputPath = access.inputPath(tree);
        if (inputFailed) { throw failure("输入接线已失败，不能以树重新绑定清除故障：" + inputFailure); }
        if (!access.inputReady()) { throw failure("树配置左键未就绪；请在Controls将树节点配置绑定设为鼠标左键"); }
        restore();
        screen = null; math = null; items = null; canvas = null; camera = null; capturedItems = null; hits.clear();
        // 一次用户动作内建立完整映射；绘制只比较已捕获身份，不重复适配整棵树。
        Object nextMath = access.field(tree, "math");
        Object nextItems = access.field(nextMath, "items");
        if (!(nextItems instanceof List<?>) || ((List<?>)nextItems).size() > 512) { throw failure("节点列表缺失或超限"); }
        List<?> nodes = (List<?>)nextItems;
        Object rawParents = access.field(nextMath, "parentOf");
        if (!(rawParents instanceof Map<?,?>) || ((Map<?,?>)rawParents).size() > 512) { throw failure("父节点映射缺失或超限"); }
        Map<?,?> parents = (Map<?,?>)rawParents;
        Map<Object,Integer> indices = new IdentityHashMap<Object,Integer>();
        for (int i = 0; i < nodes.size(); i++) {
            Object node = nodes.get(i);
            if (node == null || indices.put(node, i) != null) { throw failure("空或重复的树节点"); }
        }
        Map<Integer,ExecutionPlan.Node> steps = new HashMap<Integer,ExecutionPlan.Node>();
        for (ExecutionPlan.Step step : plan.steps) { steps.put(step.node.id, step.node); }
        Map<Object,Hit> nextHits = new IdentityHashMap<Object,Hit>();
        Map<Object,ExecutionPlan.Node> verifiedParents = new IdentityHashMap<Object,ExecutionPlan.Node>();
        for (int i = 0; i < nodes.size(); i++) {
            Object node = nodes.get(i), preferred = access.field(node, "prefItem");
            Object recipe = preferred == null ? null : access.field(preferred, "recipeId");
            ExecutionPlan.Node step = steps.get(i);
            if (recipe != null && step != null && step.recipeKey.equals(recipeKey(recipe))) {
                // 流体显示栈的物品身份属于显示器，按导入计划的产出单位核对实际流体。
                String identity = step.outputKind == ExecutionPlan.OutputKind.FLUID_MB
                        ? access.fluidIdentity(preferred) : access.identity(preferred);
                if (step.output.equals(identity)) {
                    nextHits.put(node, new Hit(step.id, false, step.output));
                    verifiedParents.put(node, step);
                }
            }
        }
        if (verifiedParents.size() != steps.size()) { throw failure("树的加工节点与冻结计划不一致"); }
        for (Object node : nodes) {
            Object preferred = access.field(node, "prefItem");
            if (preferred != null && access.field(preferred, "recipeId") != null) { continue; }
            Object parent = parents.get(node);
            ExecutionPlan.Node step = verifiedParents.get(parent);
            if (step == null) { continue; }
            Object ingredient = access.field(node, "ingrItem");
            if (ingredient == null || !step.recipeKey.equals(recipeKey(access.field(ingredient, "recipeId")))) { continue; }
            boolean fluid = Boolean.TRUE.equals(access.field(node, "isFluidDisplay"));
            String identity = fluid ? access.fluidIdentity(ingredient) : access.identity(ingredient);
            if ((fluid ? step.fluidInputsMbPerRun : step.inputsPerRun).containsKey(identity)) {
                nextHits.put(node, new Hit(step.id, true, identity));
            }
        }
        Object nextCanvas = access.field(tree, "canvas"), nextCamera = access.field(nextCanvas, "camera");
        screen = tree; math = nextMath; items = nextItems; canvas = nextCanvas; camera = nextCamera;
        capturedItems = new ArrayList<Object>(nodes); hits.clear(); hits.putAll(nextHits);
    }

    Hit hit(int x, int y) throws ReflectiveOperationException {
        if (!valid(screen) || !(Boolean)access.call(canvas, "isInWidget", XY, x, y)) { return null; }
        Point2D point = new Point2D.Double(x, y);
        if (access.call(canvas, "getHandlerBadgeMouseOver", POINT, point) != null
                || access.call(canvas, "getCollapseArrowMouseOver", POINT, point) != null) { return null; }
        return hits.get(access.call(canvas, "getNodeMouseOver", POINT, point));
    }

    boolean recipeBadge(int x, int y) throws ReflectiveOperationException {
        return valid(screen) && Boolean.TRUE.equals(access.call(canvas, "isInWidget", XY, x, y))
                && access.call(canvas, "getHandlerBadgeMouseOver", POINT, new Point2D.Double(x, y)) != null;
    }

    List<NodePoint> points() throws ReflectiveOperationException {
        if (!valid(screen)) { return Collections.emptyList(); }
        Object raw = access.field(canvas, "pointByNode");
        if (!(raw instanceof Map<?,?>) || ((Map<?,?>)raw).size() > 512) { throw failure("节点坐标布局缺失或超限"); }
        Map<?,?> coordinates = (Map<?,?>)raw;
        int[] viewport = viewport();
        float zoom = decimal("zoomLevel"), scrollX = decimal("scrollX"), scrollY = decimal("scrollY");
        if (zoom <= 0) { throw failure("树缩放无效"); }
        List<NodePoint> result = new ArrayList<NodePoint>();
        for (Object node : capturedItems) {
            Hit mapped = hits.get(node);
            Object point = coordinates.get(node);
            if (mapped == null || point == null) { continue; }
            if (!(point instanceof java.awt.Point)) { throw failure("节点坐标类型不符"); }
            java.awt.Point world = (java.awt.Point)point;
            // 精确Canvas先平移widget-scroll*zoom再缩放；Camera没有toScreenPoint接口。
            double x = viewport[0] + ((double)world.x - scrollX) * zoom;
            double y = viewport[1] + ((double)world.y - scrollY) * zoom;
            double size = 18d * zoom;
            if (x >= viewport[0] && y >= viewport[1] && x + size <= (long)viewport[0] + viewport[2]
                    && y + size <= (long)viewport[1] + viewport[3]) {
                result.add(new NodePoint(mapped.nodeId, mapped.leaf, (int)Math.floor(x), (int)Math.floor(y), (int)Math.ceil(size)));
            }
        }
        return Collections.unmodifiableList(result);
    }

    int canvasBottom() throws ReflectiveOperationException {
        if (!valid(screen)) { throw failure("树身份已变化"); }
        return Math.addExact(integer("widgetY"), integer("widgetH"));
    }

    boolean valid(Object current) {
        if (closed || inputFailed || screen == null || current != screen || !access.tree(current)) { return false; }
        try {
            if (!access.inputReady() || access.field(screen, "math") != math || access.field(math, "items") != items
                    || access.field(screen, "canvas") != canvas || access.field(canvas, "camera") != camera) { return false; }
            List<?> live = (List<?>)items;
            if (live.size() != capturedItems.size()) { return false; }
            for (int i = 0; i < live.size(); i++) { if (live.get(i) != capturedItems.get(i)) { return false; } }
            return true;
        } catch (ReflectiveOperationException | RuntimeException unavailable) { recordInputFailure(unavailable); return false; }
    }

    void reserve(int treeRight) throws ReflectiveOperationException {
        if (!valid(screen)) { throw failure("树身份已变化"); }
        int[] current = viewport();
        if (originalViewport == null || !Arrays.equals(current, appliedViewport)) { originalViewport = current; }
        if (treeRight <= originalViewport[0]) { throw failure("树画布剩余宽度不足"); }
        int width = Math.min(originalViewport[2], treeRight - originalViewport[0]);
        int[] desired = {originalViewport[0], originalViewport[1], width, originalViewport[3]};
        if (!Arrays.equals(current, desired)) { setViewport(desired); }
        appliedViewport = desired;
    }

    void restore() throws ReflectiveOperationException {
        try {
            // NEI 若已经重建自己的视口或换掉画布，不覆盖它后来的布局。
            if (screen != null && originalViewport != null && access.field(screen, "canvas") == canvas
                    && access.field(canvas, "camera") == camera && Arrays.equals(viewport(), appliedViewport)) {
                setViewport(originalViewport);
            }
        } finally { originalViewport = null; appliedViewport = null; }
    }

    Object screen() { return screen; }
    /** 仅在原容器已交接之后断开失效父页。搜索框、改键和容器同步仍走 NEI 原生逻辑。 */
    void detachClosedParent(Object source) throws ReflectiveOperationException {
        if (closed || source != screen || !access.tree(source)) { throw failure("原合成树已变化"); }
        clearParent(source);
    }
    static void detachTaskParent(Object source) throws ReflectiveOperationException {
        if (!isTreeScreen(source)) { throw failure("本次启动的原合成树已变化"); }
        clearParent(source);
    }
    private static void clearParent(Object source) throws ReflectiveOperationException {
        Field previous = source.getClass().getDeclaredField("prevGui");
        int modifiers = previous.getModifiers();
        if (java.lang.reflect.Modifier.isStatic(modifiers) || java.lang.reflect.Modifier.isFinal(modifiers)
                || previous.getType().isPrimitive()) { throw failure("原合成树返回字段不兼容"); }
        previous.setAccessible(true);
        previous.set(source, null);
    }
    String inputFailure() { return inputFailure; }
    String inputPath() { return inputPath; }
    String lastInput() { return lastInput; }
    long earlyCallbacks() { return earlyCallbacks; }
    long scopedCallbacks() { return scopedCallbacks; }
    private void recordInputFailure(Throwable error) {
        inputFailed = true;
        if (!inputFailure.isEmpty()) { return; }
        Throwable cause = error;
        for (int depth = 0; depth < 8 && cause.getCause() != null && cause.getCause() != cause; depth++) { cause = cause.getCause(); }
        String detail = String.valueOf(cause.getMessage());
        inputFailure = cause.getClass().getSimpleName() + ": " + detail.substring(0, Math.min(detail.length(), 240));
    }
    @Override public void close() throws ReflectiveOperationException {
        if (closed) { return; }
        closed = true;
        try { restore(); }
        finally {
            screen = null; math = null; items = null; canvas = null; camera = null; blockedScreen=null;capturedItems = null; hits.clear();
            access.remove(handler);
        }
    }

    private String recipeKey(Object recipe) throws ReflectiveOperationException {
        if (recipe == null) { return null; }
        Object value = access.call(recipe, "toJsonObject", NONE);
        return value == null ? null : value.toString();
    }
    private int[] viewport() throws ReflectiveOperationException {
        return new int[]{integer("widgetX"), integer("widgetY"), integer("widgetW"), integer("widgetH")};
    }
    private int integer(String name) throws ReflectiveOperationException {
        Object value = access.field(camera, name);
        if (!(value instanceof Integer)) { throw failure("视口字段类型不符"); }
        return (Integer)value;
    }
    private float decimal(String name) throws ReflectiveOperationException {
        Object value = access.field(camera, name);
        if (!(value instanceof Float) || !Float.isFinite((Float)value)) { throw failure("相机坐标或缩放类型不符"); }
        return (Float)value;
    }
    private void setViewport(int[] value) throws ReflectiveOperationException {
        access.call(canvas, "setViewport", RECT, value[0], value[1], value[2], value[3]);
    }
    private static ReflectiveOperationException failure(String reason) { return new ReflectiveOperationException("NEI树配置：" + reason); }

    private static final class ReflectiveAccess implements Access {
        private final Map<String,Field> fields = new HashMap<String,Field>();
        private final Map<String,Method> methods = new HashMap<String,Method>();
        private Object nativeHandler;
        private List<?> inputHandlers;
        private Object leftBinding;
        private Class<?> keyManager;
        private Method bindingCode, bindingSetCode;
        private Field clickedButton;
        @Override public boolean mouseContext() throws ReflectiveOperationException {
            // NEI仅在真实鼠标hotkey supplier期间临时设置此上下文；只读，不改全局键状态。
            return clickedButton != null && clickedButton.getInt(null) == 0;
        }
        @Override public boolean inputReady() throws ReflectiveOperationException {
            return leftBinding != null && readBindingCode(leftBinding) == -100
                    && Boolean.TRUE.equals(call(keyManager, "isMouseBound", new Class<?>[]{int.class}, 0));
        }
        @Override public String inputPath(Object source) {
            String declaration = "missing";
            Class<?> type = source.getClass();
            for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
                for (String name : new String[]{"handleMouseInput", "func_146274_d"}) {
                    try { type.getDeclaredMethod(name); declaration = knownInputClass(type) + "." + name; break; }
                    catch (NoSuchMethodException absent) { /* 仅核已知无参输入入口的实际声明层级。 */ }
                }
                if (!"missing".equals(declaration)) { break; }
            }
            String keyState;
            try {
                keyState = "; keyCode=" + (leftBinding == null ? "null" : readBindingCode(leftBinding))
                        + "; isMouseBound0=" + call(keyManager, "isMouseBound", new Class<?>[]{int.class}, 0);
            } catch (ReflectiveOperationException unavailable) { keyState = "; keyState=" + unavailable.getClass().getSimpleName(); }
            int count = inputHandlers == null ? 0 : inputHandlers.size();
            if (count > 512) { return "mouse=" + declaration + keyState + "; inputHandlers>512"; }
            int own = inputHandlers == null ? -1 : inputHandlers.indexOf(nativeHandler);
            String first = count == 0 ? "NONE" : inputHandlerClass(inputHandlers.get(0));
            String last = count == 0 ? "NONE" : inputHandlerClass(inputHandlers.get(count - 1));
            return "mouse=" + declaration + keyState + "; own=" + own + "/" + count + "; first=" + first + "; last=" + last;
        }
        private String inputHandlerClass(Object value) {
            return value == nativeHandler ? "SELF" : value == null ? "null" : knownInputClass(value.getClass());
        }
        private static String knownInputClass(Class<?> type) {
            String name = type.getName();
            return name.startsWith("net.minecraft.client.gui.") || name.startsWith("codechicken.nei.") ? name : "OTHER";
        }
        @Override public boolean tree(Object value) { return value != null && TREE.equals(value.getClass().getName()); }
        @Override public Object field(Object owner, String name) throws ReflectiveOperationException {
            if (owner == null) { throw failure("字段所属对象缺失"); }
            String key = owner.getClass().getName() + ":" + name;
            Field value = fields.get(key);
            if (value == null) {
                Class<?> type = owner.getClass();
                for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
                    try { value = type.getDeclaredField(name); value.setAccessible(true); break; }
                    catch (NoSuchFieldException absent) { /* 只沿已知对象继承链找精确字段。 */ }
                }
                if (value == null) { throw new NoSuchFieldException(name); }
                fields.put(key, value);
            }
            return value.get(owner);
        }
        @Override public Object call(Object owner, String name, Class<?>[] types, Object... arguments) throws ReflectiveOperationException {
            if (owner == null) { throw failure("方法所属对象缺失"); }
            Class<?> ownerType = owner instanceof Class<?> ? (Class<?>)owner : owner.getClass();
            String key = ownerType.getName() + ":" + name + Arrays.toString(types);
            Method method = methods.get(key);
            if (method == null) {
                Class<?> type = ownerType;
                for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
                    try { method = type.getDeclaredMethod(name, types); method.setAccessible(true); break; }
                    catch (NoSuchMethodException absent) { /* 包私有NEI类的public方法也须显式可访问。 */ }
                }
                if (method == null) { throw new NoSuchMethodException(name); }
                methods.put(key, method);
            }
            return method.invoke(owner instanceof Class<?> ? null : owner, arguments);
        }
        @Override public String identity(Object bookmark) throws ReflectiveOperationException {
            Object stack = field(bookmark, "itemStack");
            return NeiPlanAdapter.recipeItemIdentity(stack);
        }
        @Override public String fluidIdentity(Object bookmark) throws ReflectiveOperationException {
            return NeiPlanAdapter.bookmarkFluidIdentity(bookmark);
        }
        @Override public int[] mouse(Object tree) throws ReflectiveOperationException {
            // 调用NEI自己的坐标方法，让lwjgl3ify按真实运行字节码读取同一输入后端。
            Class<?> utils = Class.forName("codechicken.nei.NEIClientUtils", false, tree.getClass().getClassLoader());
            boolean modified = (Boolean)call(utils, "altKey", NONE) || (Boolean)call(utils, "controlKey", NONE)
                    || (Boolean)call(utils, "shiftKey", NONE);
            return nativeMouseFrame(tree, clickedButton.getInt(null), modified, this);
        }
        @Override public Object install(InvocationHandler handler) throws ReflectiveOperationException {
            Class<?> input = Class.forName("codechicken.nei.guihook.IContainerInputHandler");
            Class<?> manager = Class.forName("codechicken.nei.guihook.GuiContainerManager");
            keyManager = Class.forName("codechicken.nei.KeyManager");
            clickedButton = keyManager.getDeclaredField("clickedButton");
            clickedButton.setAccessible(true);
            // 复用NEI早期鼠标分派；正常mouseClicked钩子晚于树自己的路线编辑。
            leftBinding = registerLeftBinding(new BindingAccess() {
                @Override public Object existing() throws ReflectiveOperationException {
                    return call(keyManager, "getKeyBinding", new Class<?>[]{String.class}, "gtnhwalking.tree.select");
                }
                @Override public Object register(int code) throws ReflectiveOperationException {
                    return call(keyManager, "registerKeyBinding", new Class<?>[]{String.class, int.class}, "gtnhwalking.tree.select", code);
                }
                @Override public int code(Object binding) throws ReflectiveOperationException { return readBindingCode(binding); }
                @Override public void code(Object binding, int code) throws ReflectiveOperationException {
                    if (bindingSetCode == null) { bindingSetCode = bindingMethod(binding, new Class<?>[]{int.class}, "setKeyCode", "func_151462_b"); }
                    bindingSetCode.invoke(binding, code);
                }
                @Override public int unhash(int code) throws ReflectiveOperationException {
                    return number(call(Class.forName("codechicken.nei.util.NEIKeyboardUtils"), "unhash", new Class<?>[]{int.class}, code));
                }
            });
            nativeHandler = Proxy.newProxyInstance(input.getClassLoader(), new Class<?>[]{input}, handler);
            Object raw = manager.getField("inputHandlers").get(null);
            if (!(raw instanceof List<?>)) { throw failure("NEI输入处理器列表类型不符"); }
            inputHandlers = (List<?>)raw;
            call(manager, "addInputHandler", new Class<?>[]{input}, nativeHandler);
            return nativeHandler;
        }
        @Override public void remove(Object handler) {
            if (handler == nativeHandler && inputHandlers != null) { inputHandlers.remove(handler); }
            nativeHandler = null; inputHandlers = null; fields.clear(); methods.clear();
            leftBinding = null; keyManager = null; bindingCode = null; bindingSetCode = null; clickedButton = null;
        }
        private int readBindingCode(Object binding) throws ReflectiveOperationException {
            if (bindingCode == null) { bindingCode = bindingMethod(binding, NONE, "getKeyCode", "func_151463_i"); }
            return number(bindingCode.invoke(binding));
        }
        private static Method bindingMethod(Object binding, Class<?>[] types, String named, String mapped) throws NoSuchMethodException {
            try { return binding.getClass().getMethod(named, types); }
            catch (NoSuchMethodException absent) { return binding.getClass().getMethod(mapped, types); }
        }
        private static int number(Object value) throws ReflectiveOperationException {
            if (!(value instanceof Integer)) { throw failure("原生鼠标字段不是整数"); }
            return (Integer)value;
        }
    }
}
