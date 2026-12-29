package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 当前真实NEI结果到原生熔炼页的有界导航契约。 */
public final class DevNeiNavigationActionTest {
    private static int checks;
    private DevNeiNavigationActionTest() {}
    public static void main(String[] arguments) throws Exception {
        Object beforeScreen = new Object();
        Fake fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11));
        DevNeiNavigationAction action = new DevNeiNavigationAction(fake);
        DevNeiNavigationAction.Result result = action.run("minecraft:beef");
        check(fake.opens == 1 && result.registryName.equals("minecraft:beef"), "唯一当前结果原生打开");
        check(result.handlerName.equals(DevNeiNavigationAction.FURNACE_HANDLER), "只返回精确熔炼处理器");
        check(result.damage == 0 && result.delegateStable && result.screenChanged, "身份、delegate与屏幕前后冻结");

        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11));
        fake.afterHandler = "codechicken.nei.recipe.ShapedRecipeHandler";
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 1, "错误handler后不重试");
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11)); fake.afterItem = item("minecraft:porkchop", 0, true, 12).identity;
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 1, "delegate变化或输入身份变化拒绝");
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11)); fake.afterDelegateStable = false;
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 1, "delegate前后不稳定拒绝");

        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11), item("minecraft:beef", 0, true, 12));
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 0, "同身份多结果不猜测");
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11), item("minecraft:beef", 1, true, 12));
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 0, "目标registry多damage不猜测");
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, false, 11));
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 0, "NBT非空拒绝");
        fake = new Fake(beforeScreen); reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 0, "结果缺失拒绝");
        fake = new Fake(beforeScreen, item("minecraft:pork", 0, true, 11));
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 0, "registry不匹配拒绝");
        fake = new Fake(beforeScreen); fake.items = new ArrayList<DevNeiNavigationAction.VisibleItem>();
        for (int i = 0; i < 257; i++) { fake.items.add(item("minecraft:x" + i, 0, true, i)); }
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 0, "当前结果超过256拒绝");
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11)); fake.afterHandler = null;
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); // 未确认handler拒绝
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11));
        fake.afterHandler = null;
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 1, "未知打开结果不重发");
        fake = new Fake(null, item("minecraft:beef", 0, true, 11));
        reject(new DevNeiNavigationAction(fake), "minecraft:beef"); check(fake.opens == 0, "未知当前屏拒绝");
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11));
        reject(new DevNeiNavigationAction(fake), "minecraft:beef", "codechicken.nei.recipe.ShapedRecipeHandler");
        check(fake.opens == 0, "非熔炼handler参数拒绝");
        for (int failure = 1; failure <= 9; failure++) {
            fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11)); fake.failure = failure;
            reject(new DevNeiNavigationAction(fake), "minecraft:beef");
            check(fake.opens == (failure <= 2 ? 0 : 1), "会话和屏幕边界拒绝且无自动重试" + failure);
        }
        fake = new Fake(beforeScreen, item("minecraft:beef", 2, true, 11));
        check(new DevNeiNavigationAction(fake).run("minecraft:beef").damage == 2, "唯一metadata原值保留不改成0");
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11));
        for (int index = 0; index < 255; index++) { fake.items.add(item("minecraft:x" + index, 0, true, index)); }
        check(new DevNeiNavigationAction(fake).run("minecraft:beef").exactHandler && fake.opens == 1, "256项仍有界找到唯一精确目标");
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11));
        reject(new DevNeiNavigationAction(fake), null); reject(new DevNeiNavigationAction(fake), "");
        reject(new DevNeiNavigationAction(fake), String.join("", Collections.nCopies(257, "x")));
        check(fake.opens == 0, "空或超长registry不触原生开页");
        fake = new Fake(beforeScreen, item("minecraft:beef", 0, true, 11)); fake.hidden = true;
        reject(new DevNeiNavigationAction(fake), "minecraft:beef");
        check(fake.opens == 0 && !fake.resultsRead, "隐藏或disabled面板的旧mask不能当当前可见结果扫描");
        String mixer="gt.recipe.mixer";
        fake=new Fake(beforeScreen,item("gregtech:gt.metaitem.02",32559,true,11),item("gregtech:gt.metaitem.02",32558,true,12));
        fake.afterHandler=mixer;
        check(new DevNeiNavigationAction(fake).runGt("gregtech:gt.metaitem.02",32559,mixer).damage==32559&&fake.opens==1,
                "GT只选当前可见精确metadata与指定正规路线，不改树");
        fake=new Fake(beforeScreen,item("gregtech:gt.metaitem.02",32558,true,11));fake.afterHandler=mixer;
        rejectGt(new DevNeiNavigationAction(fake),mixer);check(fake.opens==0,"GT指定metadata未显示不得猜其它物品");
        fake=new Fake(beforeScreen,item("gregtech:gt.metaitem.02",32559,true,11));
        rejectGt(new DevNeiNavigationAction(fake),mixer);check(fake.opens==1,"GT打开后非指定路线不重试");
        fake=new Fake(beforeScreen,item("gregtech:gt.metaitem.02",32559,true,11));
        rejectGt(new DevNeiNavigationAction(fake),"");check(fake.opens==0,"GT空路线不得触发原生打开");
        System.out.println("DevNeiNavigationActionTest: " + checks + " checks passed");
    }
    private static DevNeiNavigationAction.VisibleItem item(String registry, int damage, boolean nbtNull, int delegate) {
        return new DevNeiNavigationAction.VisibleItem(new DevNeiNavigationAction.ItemIdentity(registry, damage, nbtNull), Integer.valueOf(delegate));
    }
    private static void reject(DevNeiNavigationAction action, String registry) throws Exception { reject(action, registry, DevNeiNavigationAction.FURNACE_HANDLER); }
    private static void reject(DevNeiNavigationAction action, String registry, String handler) throws Exception {
        try { action.run(registry, handler); throw new AssertionError("应拒绝导航"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void rejectGt(DevNeiNavigationAction action,String route)throws Exception {
        try{action.runGt("gregtech:gt.metaitem.02",32559,route);throw new AssertionError("应拒绝GT导航");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
    private static final class Fake implements DevNeiNavigationAction.Access {
        final Object before;
        final Object after = new Object();
        final DevNeiNavigationAction.Session session = new DevNeiNavigationAction.Session(new Object(), new Object(), new Object());
        List<DevNeiNavigationAction.VisibleItem> items;
        int opens;
        String afterHandler = DevNeiNavigationAction.FURNACE_HANDLER;
        boolean afterDelegateStable = true;
        int failure;
        boolean resultsRead;
        boolean lateScreenChanged;
        boolean hidden;
        DevNeiNavigationAction.ItemIdentity afterItem;
        Fake(Object before, DevNeiNavigationAction.VisibleItem... values) {
            this.before = before; this.items = new ArrayList<DevNeiNavigationAction.VisibleItem>();
            Collections.addAll(this.items, values);
        }
        @Override public Object currentScreen() { return opens == 0 || failure == 3 ? before : failure == 4 || lateScreenChanged ? new Object() : after; }
        @Override public DevNeiNavigationAction.Session session() {
            if (opens > 0 && failure == 9) { lateScreenChanged = true; }
            return failure == 1 || failure == 2 && resultsRead || opens > 0 && failure == 5 ? new DevNeiNavigationAction.Session(null, null, null) : session;
        }
        @Override public List<DevNeiNavigationAction.VisibleItem> visibleItems() { resultsRead = true; return items; }
        @Override public boolean visibleNow() { return !hidden; }
        @Override public DevNeiNavigationAction.OpenResult open(Object screen, DevNeiNavigationAction.VisibleItem item, String handler) {
            opens++;
            if (failure == 7) { return null; }
            return new DevNeiNavigationAction.OpenResult(failure == 3 ? before : after, afterHandler,
                    afterItem == null ? item.identity : afterItem, afterDelegateStable,
                    failure == 6 ? new DevNeiNavigationAction.Session(new Object(), new Object(), new Object()) : session);
        }
        @Override public boolean unchanged(DevNeiNavigationAction.VisibleItem item) { return failure != 8; }
    }
}
