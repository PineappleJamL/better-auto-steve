package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class NeiTreeBridgeTest {
    private static int checks;

    public static void main(String[] args) throws Throwable {
        scopeUsesNativeInputWithoutEditing();
        bindFluidOutput();
        bindFluidInput();
        NativeBindingAccess nativeDefaults = new NativeBindingAccess();
        check(nativeDefaults.unhash(-100) == -234881124, "精确NEI默认解hash会损坏负鼠标键码");
        NativeBinding defaultLeft = (NativeBinding)NeiTreeBridge.registerLeftBinding(nativeDefaults);
        check(defaultLeft.code == -100 && nativeDefaults.writes == 1, "首次精确损坏默认只经公开setter修复左键");
        check(NeiTreeBridge.registerLeftBinding(nativeDefaults) == defaultLeft && nativeDefaults.writes == 1,
                "已经注册的键位不会再次写入");
        defaultLeft.code = 19;
        check(NeiTreeBridge.registerLeftBinding(nativeDefaults) == defaultLeft && defaultLeft.code == 19 && nativeDefaults.writes == 1,
                "用户后改键不被默认修复覆盖");
        FakeAccess access = new FakeAccess();
        access.x = 0; access.y = 1440; access.pressed = false;
        int[] nativeFrame = NeiTreeBridge.nativeMouseFrame(new Screen(), 0, false, access);
        check(nativeFrame[0] == 855 && nativeFrame[1] == 463 && nativeFrame[2] == 0 && nativeFrame[3] == 1,
                "原生NEI左键上下文和坐标不被旧LWJGL空事件0/1440/松开覆盖");
        access.x = 20; access.y = 40; access.pressed = true;
        final boolean[] enabled = {true};
        final int[] callbacks = {0};
        final int[] wheelCallbacks = {0};
        NeiTreeBridge bridge = new NeiTreeBridge(new NeiTreeBridge.Listener() {
            @Override public boolean enabled(Object screen) { return enabled[0]; }
            @Override public boolean click(int x, int y) { callbacks[0]++; return x >= 200; }
            @Override public boolean scroll(int x, int y, int delta) { wheelCallbacks[0]++; return x >= 200; }
        }, access);
        Screen screen = new Screen();
        bridge.blockInput(screen);
        check(access.press(screen)&&callbacks[0]==0,"窗口确认前消费原树输入，不要求先获得配置或库存权限");
        bridge.unblockInput(new Screen());check(access.press(screen),"其它界面不能解除当前原树输入屏障");
        bridge.unblockInput(screen);check(!access.press(screen),"本次确认结束后仅解除自有原树输入屏障");
        Item first = new Item(new Bookmark("same", "first"), new Bookmark("same", "first"));
        Item leaf = new Item(new Bookmark("input", "first"), null);
        Item second = new Item(new Bookmark("same", "second"), new Bookmark("same", "second"));
        screen.math.items.addAll(Arrays.asList(first, leaf, second));
        screen.math.parentOf.put(leaf, first);
        screen.canvas.pointByNode.put(first, new java.awt.Point(0, 20));
        screen.canvas.pointByNode.put(leaf, new java.awt.Point(36, 20));
        screen.canvas.pointByNode.put(second, new java.awt.Point(200, 20));
        screen.canvas.hit = first;
        ExecutionPlan.Node one = node(0, "first");
        ExecutionPlan.Node two = node(2, "second");
        ExecutionPlan plan = ExecutionPlan.compile("snapshot", Arrays.asList(one, two), Arrays.asList(0, 2));
        access.inputReady = false;
        boolean unreadyRejected = false;
        try { bridge.bind(screen, plan); }
        catch (ReflectiveOperationException expected) { unreadyRejected = expected.getMessage().contains("Controls"); }
        check(unreadyRejected, "初始化后用户改键或NEI未绑定左键时明确拒绝启用并指出Controls");
        access.inputReady = true;
        bridge.bind(screen, plan);
        int diagnosticReads = access.diagnosticReads;
        check(bridge.inputPath().contains("own=0/1"), "绑定时缓存实际原生输入路径与自身handler位置");
        check(bridge.inputPath().contains("FakeScreen") && access.diagnosticReads == diagnosticReads,
                "发布诊断不逐帧重扫类层级或handler列表");
        check(bridge.screen() == screen && bridge.valid(screen), "保存精确树身份");
        Screen other = new Screen();
        check(screen.prevGui != null, "单纯绑定树不改变 NEI 原生返回目标");
        try {
            bridge.detachClosedParent(other);
            throw new AssertionError("不能改写另一棵树的返回目标");
        } catch (ReflectiveOperationException expected) {
            check(other.prevGui != null && screen.prevGui != null, "外来树和本树均保留原父页");
        }
        bridge.detachClosedParent(screen);
        bridge.detachClosedParent(screen);
        check(screen.prevGui == null && other.prevGui != null && bridge.valid(screen),
                "关闭交接后原树仍可用，Esc 和背包键共用的 prevGui 已脱离失效父页");
        check(bridge.canvasBottom() == 276, "返回原生画布真实下边界");
        screen.canvas.camera.widgetH = 180;
        check(bridge.canvasBottom() == 206 && screen.canvas.camera.widgetH == 180, "统计面板扣除后只读画布底边且不改视口");
        screen.canvas.camera.widgetH = 250;
        check(bridge.hit(20, 40).nodeId == 0 && !bridge.hit(20, 40).leaf, "第一个配方节点");
        screen.canvas.hit = second;
        check(bridge.hit(20, 40).nodeId == 2, "同物品不同配方保持各自节点身份");
        screen.canvas.hit = leaf;
        NeiTreeBridge.Hit source = bridge.hit(20, 40);
        check(source.nodeId == 0 && source.leaf && "input".equals(source.ingredientIdentity), "叶子只映射直接父加工步骤的来源");
        screen.canvas.badge = first;
        check(bridge.hit(20, 40) == null, "徽章命中留给原生NEI");
        check(bridge.recipeBadge(20, 40), "单独识别原生删除配方徽章供冻结配置消费");
        check(!bridge.recipeBadge(2, 2), "画布外不误判配方删除徽章");
        screen.canvas.badge = null;
        screen.canvas.arrow = first;
        check(bridge.hit(20, 40) == null, "折叠箭头留给原生NEI");
        check(!bridge.recipeBadge(20, 40), "折叠箭头不误判成配方删除徽章");
        screen.canvas.arrow = null;
        check(bridge.hit(2, 2) == null, "顶部工具栏不能命中画布节点");

        List<NeiTreeBridge.NodePoint> initialPoints = bridge.points();
        check(initialPoints.size() == 3, "只为映射且可见的节点发布屏幕坐标");
        NeiTreeBridge.NodePoint initialLeaf = point(initialPoints, 0, true);
        check(initialLeaf.x == 49 && initialLeaf.y == 46, "原材料叶子与配方节点保持独立标记位置");
        check(initialLeaf.size == 18, "正常缩放发布18像素图标尺寸");
        screen.canvas.pointByNode.remove(leaf);
        check(bridge.points().size() == 2, "折叠后不在布局中的节点不发布状态");
        screen.canvas.pointByNode.put(leaf, new java.awt.Point(36, 20));
        screen.canvas.camera.scrollX = 10;
        screen.canvas.camera.scrollY = 3;
        screen.canvas.camera.zoomLevel = 2;
        List<NeiTreeBridge.NodePoint> zoomedPoints = bridge.points();
        check(zoomedPoints.size() == 1, "画布边缘裁切图标不发布越界标记");
        NeiTreeBridge.NodePoint zoomedLeaf = zoomedPoints.get(0);
        check(zoomedLeaf.leaf && zoomedLeaf.nodeId == 0 && zoomedLeaf.x == 65 && zoomedLeaf.y == 60,
                "精确按原生translate再scale计算滚动缩放后坐标");
        check(zoomedLeaf.size == 36, "缩放后的标记与边框使用实际图标尺寸");
        bridge.reserve(80);
        check(bridge.points().isEmpty(), "缩窄视口后不向侧栏内发布节点坐标");
        bridge.reserve(140);
        check(bridge.points().size() == 1, "调整保留边界后仅恢复完整处于画布内的标记");
        bridge.restore();
        screen.canvas.camera.scrollX = 0;
        screen.canvas.camera.scrollY = 0;
        screen.canvas.camera.zoomLevel = 1;

        bridge.reserve(200);
        check(screen.canvas.camera.widgetW == 187, "右侧面板保留区域");
        check(bridge.canvasBottom() == 276, "侧栏宽度保留不影响画布底边");
        bridge.reserve(200);
        check(screen.canvas.camera.widgetW == 187, "重复绘制不重复缩窄画布");
        bridge.reserve(250);
        check(screen.canvas.camera.widgetW == 237, "面板收窄从原始画布计算");
        bridge.restore();
        check(screen.canvas.camera.widgetW == 400, "退出恢复原始画布");
        bridge.reserve(200);
        screen.canvas.camera.widgetW = 350;
        bridge.restore();
        check(screen.canvas.camera.widgetW == 350, "不覆盖NEI后来重建的视口");
        bridge.reserve(180);
        screen.canvas.camera.widgetW = 320;
        bridge.reserve(180);
        bridge.restore();
        check(screen.canvas.camera.widgetW == 320, "NEI重建后更新原始视口基线");

        enabled[0] = false;
        check(!access.press(screen) && callbacks[0] == 0, "禁用时不回调或消费原生点击");
        enabled[0] = true;
        access.button = 1;
        check(!access.press(screen) && callbacks[0] == 0, "右键不消费");
        access.button = 0;
        access.modified = true;
        check(!access.press(screen) && callbacks[0] == 0, "修饰键留给原生行为");
        check(bridge.lastInput().contains("mouse=[20, 40, 0, 1, 1]") && bridge.lastInput().contains("filtered=true"),
                "修饰键过滤也记录鼠标坐标/按钮/按下/修饰状态");
        access.modified = false;
        access.pressed = false;
        check(!access.press(screen) && callbacks[0] == 0, "释放不当成按下动作");
        access.pressed = true;
        access.x = 250;
        check(access.press(screen) && callbacks[0] == 1, "面板区域即使命中节点为空也交给Listener");
        check(bridge.lastInput().contains("sameScreen=true") && bridge.lastInput().contains("handled=true"), "原生入口诊断记录同树及Listener消费结果");
        access.x = 20;
        check(!access.press(screen) && callbacks[0] == 2, "Listener拒绝时保留原生分派");
        int readsBeforeKeyboard = access.mouseReads, callbacksBeforeKeyboard = callbacks[0];
        access.mouseContext = false;
        access.x = 250;
        check(!access.press(screen) && access.mouseReads == readsBeforeKeyboard && callbacks[0] == callbacksBeforeKeyboard,
                "键盘hotkey回调不能读取或重放上次左键按下事件");
        access.mouseContext = true;
        access.x = 20;
        check(!access.press(new Screen()) && callbacks[0] == 2, "其他树实例不回调");
        check(bridge.lastInput().contains("sameScreen=false"), "其它树来源在门控之前可诊断");
        check(access.wheel(screen, 250, 50, 1) && wheelCallbacks[0] == 1, "面板内滚轮由Listener消费，不穿透原树缩放");
        check(!access.wheel(screen, 20, 50, -1) && wheelCallbacks[0] == 2, "画布内滚轮保留原生缩放平移");
        enabled[0] = false;
        check(!access.wheel(screen, 250, 50, 1) && wheelCallbacks[0] == 2, "禁用时滚轮不回调或消费");
        enabled[0] = true;
        check(!access.wheel(new Screen(), 250, 50, 1) && wheelCallbacks[0] == 2, "其他树实例的滚轮不消费");
        check(access.objectMethod("equals", new Object[]{access.proxy}).equals(Boolean.TRUE), "Proxy相等只认自己");
        check(access.objectMethod("equals", new Object[]{new Object()}).equals(Boolean.FALSE), "Proxy与其他对象不相等");
        check(access.objectMethod("hashCode", null) instanceof Integer, "Proxy哈希有正确类型");
        check(access.objectMethod("toString", null) instanceof String, "Proxy描述有正确类型");
        check(!access.otherBoolean(), "不拥有的boolean回调默认false");

        List<Object> previousItems = screen.math.items;
        screen.math.items = new ArrayList<Object>(previousItems);
        check(!bridge.valid(screen) && bridge.hit(20, 40) == null && bridge.points().isEmpty(), "替换节点列表后拒绝旧映射及状态标记");
        int callbacksBeforeInvalid = callbacks[0], wheelBeforeInvalid = wheelCallbacks[0];
        check(access.press(screen) && callbacks[0] == callbacksBeforeInvalid, "已启用树失效时消费当前左键且不冒充客户端成功选择");
        check(access.wheel(screen, 250, 50, 1) && wheelCallbacks[0] == wheelBeforeInvalid, "已启用树失效时消费滚轮且不穿透原生");
        enabled[0] = false;
        check(!access.press(screen) && !access.wheel(screen, 250, 50, 1), "失效但未启用的树不全局吞输入");
        enabled[0] = true;
        screen.canvas.badge = first;
        check(!bridge.recipeBadge(20, 40), "绑定失效不使用旧画布删除徽章");
        screen.canvas.badge = null;
        screen.math.items = previousItems;
        screen.math.items.set(0, second);
        check(!bridge.valid(screen), "列表原地替换对象后拒绝旧映射");
        screen.math.items.set(0, first);
        MathState oldMath = screen.math;
        screen.math = new MathState();
        check(!bridge.valid(screen), "替换math后拒绝旧映射");
        screen.math = oldMath;

        screen.math.parentOf.put(leaf, second);
        bridge.bind(screen, plan);
        screen.canvas.hit = leaf;
        check(bridge.hit(20, 40) == null, "叶子消费配方与父配方不符不猜祖先");
        screen.math.parentOf.put(leaf, first);
        leaf.ingrItem = new Bookmark("unknown", "first");
        bridge.bind(screen, plan);
        check(bridge.hit(20, 40) == null, "不属于父投入向量的叶子拒绝");
        leaf.ingrItem = new Bookmark("input", "first");
        screen.math.items.set(0, new Item(new Bookmark("same", "wrong"), new Bookmark("same", "wrong")));
        screen.math.parentOf.put(leaf, screen.math.items.get(0));
        boolean mismatchedPlan = false;
        try { bridge.bind(screen, plan); }
        catch (ReflectiveOperationException expected) { mismatchedPlan = true; }
        check(mismatchedPlan && bridge.screen() == null, "父加工节点与冻结计划不符时拒绝整份绑定并清除旧映射");
        screen.math.items.set(0, first);
        screen.math.parentOf.put(leaf, first);
        bridge.bind(screen, plan);
        bridge.reserve(200);
        access.failMouse = true;
        check(access.press(screen) && !bridge.valid(screen), "已确认启用的自有树发生输入故障时消费当次，禁止穿透原生路线操作");
        check(bridge.inputFailure().contains("NoSuchFieldException") && bridge.inputFailure().contains("mouse"), "输入故障保留精确根因类型和消息");
        check(bridge.lastInput().contains("failure=NoSuchFieldException") && bridge.lastInput().contains("handled=true"), "异常诊断保留该次消费决定");
        check(bridge.earlyCallbacks() > 0 && bridge.scopedCallbacks() > 0, "原生早期与自有树启用回调分开记录");
        access.failMouse = false;
        boolean failureRetained = false;
        try { bridge.bind(screen, plan); }
        catch (ReflectiveOperationException expected) { failureRetained = expected.getMessage().contains("输入接线已失败"); }
        check(failureRetained && !bridge.valid(screen), "普通语义rebind不能清除已记录的输入故障");
        bridge.close();
        check(screen.canvas.camera.widgetW == 320 && access.removed, "close恢复自有视口并注销handler");
        check(bridge.screen() == null && !bridge.valid(screen), "close释放树强引用");
        check(!access.press(screen), "close后回调不能消费");
        System.out.println("NeiTreeBridgeTest: " + checks + " checks");
    }
    private static void scopeUsesNativeInputWithoutEditing()throws Throwable {
        FakeAccess access=new FakeAccess();
        Screen scope=new Screen();
        access.x=20;access.y=40;access.pressed=true;
        try(NeiTreeBridge bridge=new NeiTreeBridge(new NeiTreeBridge.Listener(){
            @Override public boolean enabled(Object screen){return false;}
            @Override public boolean click(int x,int y){throw new AssertionError("未编辑时不拦截 NEI 点击");}
        },access)){
            check(bridge.inputFailure().isEmpty()&&!access.press(scope),"原目标栏点击交还 NEI");
            access.x=397;
            check(!access.press(scope),"原范围按钮不占据点击区域");
            access.modified=true;
            check(!access.press(scope),"原范围按钮不吞掉带修饰键的点击");
            check(!access.wheel(scope,20,40,-1)&&!access.wheel(scope,397,40,1),"移除范围栏后双向滚轮均交给原树");
        }
    }

    private static void bindFluidOutput() throws Exception {
        FakeAccess access = new FakeAccess();
        Screen screen = new Screen();
        Bookmark display = new Bookmark("nei:fluid_display", "recipe");
        Item target = new Item(display, display);
        screen.math.items.add(target);
        screen.canvas.hit = target;
        ExecutionPlan.Node output = new ExecutionPlan.Node(0, "recipe", "5:water:null", 1000, 1000,
                Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap(), Collections.emptyList(),
                true, ExecutionPlan.OutputKind.FLUID_MB, true);
        ExecutionPlan plan = ExecutionPlan.compile("fluid", Collections.singletonList(output), Collections.singletonList(0));
        try (NeiTreeBridge bridge = new NeiTreeBridge(new NeiTreeBridge.Listener() {
            @Override public boolean enabled(Object value) { return value == screen; }
            @Override public boolean click(int x, int y) { return false; }
        }, access)) {
            access.displayedFluids.put(display, "8:hydrogen:null");
            try {
                bridge.bind(screen, plan);
                throw new AssertionError("同显示物品的另一种流体不能绑定到冻结目标");
            } catch (ReflectiveOperationException expected) {
                check(bridge.screen() == null, "错误流体拒绝绑定");
            }
            access.displayedFluids.put(display, "5:water:null");
            bridge.bind(screen, plan);
            NeiTreeBridge.Hit hit = bridge.hit(20, 40);
            check(hit != null && !hit.leaf && hit.nodeId == 0 && output.output.equals(hit.ingredientIdentity),
                    "多产物配方的流体产物经真实树桥绑定并可选中");
        }
    }

    private static void bindFluidInput() throws Exception {
        FakeAccess access = new FakeAccess();
        Screen screen = new Screen();
        Bookmark output = new Bookmark("output", "recipe");
        Bookmark fluid = new Bookmark("display-fluid", "recipe");
        Item root = new Item(output, output);
        Item leaf = new Item(fluid, null, true);
        screen.math.items.add(root);screen.math.items.add(leaf);screen.math.parentOf.put(leaf, root);screen.canvas.hit = leaf;
        access.displayedFluids.put(fluid, "5:water:null");
        ExecutionPlan.Node recipe = new ExecutionPlan.Node(0, "recipe", "output", 1, 1,
                Collections.emptyMap(), Collections.emptyMap(), Collections.singletonMap("5:water:null", 1000L),
                Collections.emptyList(), true);
        ExecutionPlan plan = ExecutionPlan.compile("fluid-input", Collections.singletonList(recipe), Collections.singletonList(0));
        try (NeiTreeBridge bridge = new NeiTreeBridge(new NeiTreeBridge.Listener() {
            @Override public boolean enabled(Object value) { return value == screen; }
            @Override public boolean click(int x, int y) { return false; }
        }, access)) {
            bridge.bind(screen, plan);
            NeiTreeBridge.Hit hit = bridge.hit(20, 40);
            check(hit != null && hit.leaf && hit.nodeId == 0 && "5:water:null".equals(hit.ingredientIdentity),
                    "流体投入叶按流体身份进入树配置，而不是漏掉物品投入映射 hit="+(hit==null?"null":hit.nodeId+":"+hit.leaf+":"+hit.ingredientIdentity));
        }
    }

    private static ExecutionPlan.Node node(int id, String key) {
        return new ExecutionPlan.Node(id, key, "same", 1, 1, Collections.singletonMap("input", 1L),
                Collections.<String,Long>emptyMap(), Collections.<Integer>emptyList(), true);
    }
    private static NeiTreeBridge.NodePoint point(List<NeiTreeBridge.NodePoint> points, int id, boolean leaf) {
        for (NeiTreeBridge.NodePoint point : points) { if (point.nodeId == id && point.leaf == leaf) { return point; } }
        throw new AssertionError("缺少节点坐标");
    }
    private static void check(boolean value, String reason) { checks++; if (!value) { throw new AssertionError(reason); } }

    public interface Input {
        boolean onHotkeyPressed(Object screen);
        boolean mouseClicked(Object screen, int x, int y, int button);
        boolean mouseScrolled(Object screen, int x, int y, int delta);
    }
    static final class Bookmark {
        final String identity;
        final Recipe recipeId;
        Bookmark(String identity, String recipe) { this.identity = identity; recipeId = new Recipe(recipe); }
    }
    static final class Recipe {
        final String key;
        Recipe(String key) { this.key = key; }
        public String toJsonObject() { return key; }
    }
    static final class Item {
        Bookmark ingrItem;
        final Bookmark prefItem;
        final boolean isFluidDisplay;
        Item(Bookmark ingredient, Bookmark preferred) { this(ingredient,preferred,false); }
        Item(Bookmark ingredient, Bookmark preferred, boolean fluid) { ingrItem = ingredient; prefItem = preferred; isFluidDisplay=fluid; }
    }
    static final class MathState {
        List<Object> items = new ArrayList<Object>();
        final Map<Object,Object> parentOf = new IdentityHashMap<Object,Object>();
    }
    static final class Camera {
        int widgetX = 13, widgetY = 26, widgetW = 400, widgetH = 250;
        float scrollX, scrollY, zoomLevel = 1;
    }
    static final class Canvas {
        final Camera camera = new Camera();
        final Map<Object,java.awt.Point> pointByNode = new IdentityHashMap<Object,java.awt.Point>();
        Object hit, badge, arrow;
        public boolean isInWidget(int x, int y) {
            return x >= camera.widgetX && y >= camera.widgetY && x < camera.widgetX + camera.widgetW && y < camera.widgetY + camera.widgetH;
        }
        public Object getNodeMouseOver(java.awt.geom.Point2D point) { return hit; }
        public Object getHandlerBadgeMouseOver(java.awt.geom.Point2D point) { return badge; }
        public Object getCollapseArrowMouseOver(java.awt.geom.Point2D point) { return arrow; }
        public void setViewport(int x, int y, int width, int height) {
            camera.widgetX = x; camera.widgetY = y; camera.widgetW = width; camera.widgetH = height;
        }
    }
    static final class Screen {
        private Object prevGui = new Object();
        MathState math = new MathState();
        final Canvas canvas = new Canvas();
        private java.awt.geom.Point2D getMousePosition() { return new java.awt.geom.Point2D.Double(855.25, 463.75); }
    }
    static final class FakeAccess implements NeiTreeBridge.Access {
        final Map<Object,String> displayedFluids = new IdentityHashMap<Object,String>();
        InvocationHandler handler;
        final Object proxy = new Object();
        boolean removed, pressed = true, modified, failMouse, inputReady = true, mouseContext = true;
        int x = 20, y = 40, button;
        int diagnosticReads;
        int mouseReads;
        @Override public boolean inputReady() { return inputReady; }
        @Override public boolean mouseContext() { return mouseContext; }
        @Override public String inputPath(Object screen) { diagnosticReads++; return "mouse=FakeScreen; own=0/1"; }
        @Override public boolean tree(Object screen) { return screen instanceof Screen; }
        @Override public Object field(Object owner, String name) throws ReflectiveOperationException {
            java.lang.reflect.Field value = owner.getClass().getDeclaredField(name); value.setAccessible(true); return value.get(owner);
        }
        @Override public Object call(Object owner, String name, Class<?>[] types, Object... arguments) throws ReflectiveOperationException {
            Method value = owner.getClass().getDeclaredMethod(name, types); value.setAccessible(true); return value.invoke(owner, arguments);
        }
        @Override public String identity(Object bookmark) { return ((Bookmark)bookmark).identity; }
        @Override public String fluidIdentity(Object bookmark) { return displayedFluids.get(bookmark); }
        @Override public int[] mouse(Object screen) throws ReflectiveOperationException {
            mouseReads++;
            if (failMouse) { throw new NoSuchFieldException("mouse"); }
            return new int[]{x, y, button, pressed ? 1 : 0, modified ? 1 : 0};
        }
        @Override public Object install(InvocationHandler value) { handler = value; return proxy; }
        @Override public void remove(Object value) { removed = value == proxy; }
        boolean press(Object screen) throws Throwable {
            return (Boolean)handler.invoke(proxy, Input.class.getMethod("onHotkeyPressed", Object.class), new Object[]{screen});
        }
        boolean wheel(Object screen, int x, int y, int delta) throws Throwable {
            return (Boolean)handler.invoke(proxy, Input.class.getMethod("mouseScrolled", Object.class, int.class, int.class, int.class),
                    new Object[]{screen, x, y, delta});
        }
        Object objectMethod(String name, Object[] args) throws Throwable {
            Class<?>[] types = "equals".equals(name) ? new Class<?>[]{Object.class} : new Class<?>[0];
            return handler.invoke(proxy, Object.class.getMethod(name, types), args);
        }
        boolean otherBoolean() throws Throwable {
            return (Boolean)handler.invoke(proxy, Input.class.getMethod("mouseClicked", Object.class, int.class, int.class, int.class),
                    new Object[]{new Screen(), 20, 40, 0});
        }
    }
    static final class NativeBinding { int code; NativeBinding(int code) { this.code = code; } }
    static final class NativeBindingAccess implements NeiTreeBridge.BindingAccess {
        NativeBinding existing;
        int writes;
        @Override public Object existing() { return existing; }
        @Override public Object register(int code) { existing = new NativeBinding(unhash(code)); return existing; }
        @Override public int code(Object binding) { return ((NativeBinding)binding).code; }
        @Override public void code(Object binding, int code) { ((NativeBinding)binding).code = code; writes++; }
        @Override public int unhash(int code) { return code & -234881025; }
    }
}
