package org.betterautosteve.client;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DevNeiRecipeTreeActionTest {
    private static int checks;
    private DevNeiRecipeTreeActionTest() {}
    public static void main(String[] arguments) throws Exception {
        Object owner = new Object();
        DevNeiRecipeTreeAction.requireNativeContainer(new KnownContainer(owner), owner, KnownContainer.class, BaseContainer.class);
        check(true, "本版已知匿名容器直接继承基类且属于当前屏幕，不能按基类精确相等误拒");
        rejectContainer(new BaseContainer(), owner);
        rejectContainer(new OtherContainer(owner), owner);
        rejectContainer(new KnownContainer(new Object()), owner);
        rejectContainer(null, owner);
        Fake fake = new Fake(); DevNeiRecipeTreeAction action = new DevNeiRecipeTreeAction(fake);
        Map<String, Object> result = action.save(fake.screen);
        check(fake.saves == 1 && Integer.valueOf(1).equals(result.get("groupId")), "当前命中按钮只保存一次新组");
        check(Boolean.TRUE.equals(result.get("saveNativeRecipeTree")) && Boolean.TRUE.equals(result.get("testOnly")), "只报告原生树保存证据");
        check(fake.localX == 8 && fake.localY == 9 && fake.location.equals(new Point(100, 50)), "使用widget局部命中且不改坐标");
        reject(action, fake); check(fake.saves == 1, "成功后不重发");
        fake = new Fake(); fake.recipe = false; reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "非配方屏拒绝");
        fake = new Fake(); fake.current = new Object(); reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "非当前屏拒绝");
        fake = new Fake(); fake.widgetType = false; reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "非RecipeWidget拒绝");
        fake = new Fake(); fake.enabled = false; reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "隐藏或禁用按钮拒绝");
        fake = new Fake(); fake.hit = false; reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "未命中拒绝");
        fake = new Fake(); fake.buttonList.add(fake.button); reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "重复命中不猜按钮");
        fake = new Fake(); fake.buttonList = new ArrayList<Object>(Collections.nCopies(33, fake.button)); reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "按钮上限32");
        fake = new Fake(); fake.existingCount = 1; reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "已有非空书签拒绝");
        fake = new Fake(); fake.next = 0; reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "下一组ID非法拒绝");
        for (int changed = 1; changed <= 4; changed++) {
            fake = new Fake(); fake.changed = changed; reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "调用前身份变化拒绝" + changed);
        }
        fake = new Fake(); fake.changeGridDuringSecondButtons = true;
        reject(new DevNeiRecipeTreeAction(fake), fake); check(fake.saves == 0, "按钮回调更换网格后不保存");
        for (int failed = 1; failed <= 9; failed++) {
            fake = new Fake(); fake.failed = failed; action = new DevNeiRecipeTreeAction(fake);
            reject(action, fake); reject(action, fake); check(fake.saves == 1, "保存失败或后验不符封闭" + failed);
        }
        fake = new Fake(); action = new DevNeiRecipeTreeAction(fake);
        try { action.saveFurnace(fake.screen); throw new AssertionError("非熔炼收藏不能消费新熔炼选树许可"); }
        catch (ReflectiveOperationException expected) { checks++; }
        check(fake.saves == 0, "新熔炼入口必须在原生保存前拒绝其它处理器");
        fake = new Fake(); fake.furnace = true;
        check(new DevNeiRecipeTreeAction(fake).saveFurnace(fake.screen).get("groupId").equals(1) && fake.saves == 1,
                "精确熔炉按钮仍仅保存一次原生树");
        for (int last = 1; last <= 2; last++) {
            fake = new Fake(); fake.furnace = true; fake.furnaceUntil = last;
            try { new DevNeiRecipeTreeAction(fake).saveFurnace(fake.screen); throw new AssertionError("晚换处理器须拒"); }
            catch (ReflectiveOperationException expected) { checks++; }
            check(fake.saves == 0, "所有原生调用前复核处理器" + last);
        }
        final Fake prepared=new Fake();prepared.furnace=true;prepared.furnaceUntil=100;prepared.hit=false;
        final int[] claims={0};
        new DevNeiRecipeTreeAction(prepared).saveFurnacePrepared(prepared.screen,()->{claims[0]++;check(prepared.saves==0,"持久claim先于nativeSave");});
        check(claims[0]==1&&prepared.saves==1,"唯一真实页无鼠标命中仍只claim和原生保存一次");
        final Fake absent=new Fake();absent.furnace=true;absent.furnaceUntil=100;absent.emptyPage=true;
        try{new DevNeiRecipeTreeAction(absent).saveFurnacePrepared(absent.screen,()->claims[0]++);throw new AssertionError("空配方页须拒");}
        catch(ReflectiveOperationException expected){checks++;}
        check(claims[0]==1&&absent.saves==0,"未找到真实按钮时零claim零原生保存");
        final Fake multiple=new Fake();multiple.furnace=true;multiple.furnaceUntil=100;multiple.multiplePage=true;
        try{new DevNeiRecipeTreeAction(multiple).saveFurnacePrepared(multiple.screen,()->claims[0]++);throw new AssertionError("多配方页不能猜选");}
        catch(ReflectiveOperationException expected){checks++;}
        check(claims[0]==1&&multiple.saves==0,"多候选拒绝不消费TREE");
        final Fake claimFailure=new Fake();claimFailure.furnace=true;claimFailure.furnaceUntil=100;
        try{new DevNeiRecipeTreeAction(claimFailure).saveFurnacePrepared(claimFailure.screen,()->{throw new ReflectiveOperationException("claim failed");});throw new AssertionError("claim失败须拒绝");}
        catch(ReflectiveOperationException expected){checks++;}
        check(claimFailure.saves==0,"claim失败不能调用nativeSave");
        System.out.println("DevNeiRecipeTreeActionTest: " + checks + " checks passed");
    }
    private static class BaseContainer {}
    private static final class KnownContainer extends BaseContainer {
        final Object this$0;
        KnownContainer(Object owner) { this$0 = owner; }
    }
    private static final class OtherContainer extends BaseContainer {
        final Object this$0;
        OtherContainer(Object owner) { this$0 = owner; }
    }
    private static void rejectContainer(Object value, Object owner) throws Exception {
        try {
            DevNeiRecipeTreeAction.requireNativeContainer(value, owner, KnownContainer.class, BaseContainer.class);
            throw new AssertionError("未知容器或旧屏幕所有者须拒绝");
        } catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void reject(DevNeiRecipeTreeAction action, Fake fake) throws Exception {
        try { action.save(fake.screen); throw new AssertionError("应拒绝原生树保存"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
    private static final class Fake implements DevNeiRecipeTreeAction.Access {
        final Object screen = new Object(), widget = new Object(), button = new Object(), grid = new Object(), emptyGroup = new Object(), newGroup = new Object();
        Object current = screen;
        boolean furnace,emptyPage,multiplePage;
        @Override public List<?> visibleWidgets(Object value){return emptyPage?Collections.emptyList():multiplePage?java.util.Arrays.asList(widget,widget):Collections.singletonList(widget);}
        int furnaceReads, furnaceUntil = 3;
        @Override public boolean furnaceButton(Object value) { return furnace && ++furnaceReads <= furnaceUntil; }
        Point location = new Point(100, 50);
        List<Object> buttonList = new ArrayList<Object>(Collections.singletonList(button));
        boolean recipe = true, widgetType = true, enabled = true, hit = true, changeGridDuringSecondButtons;
        int saves, localX, localY, existingCount, changed, failed, gridReads, widgetReads, buttonReads, screenReads, next = 1;
        @Override public Object currentScreen() { screenReads++; return changed == 1 && screenReads > 1 ? new Object() : current; }
        @Override public boolean recipeScreen(Object value) { return recipe && value == screen; }
        @Override public Point mouse() { return new Point(108, 59); }
        @Override public Object widget(Object screen, Point mouse) { widgetReads++; return changed == 2 && widgetReads > 1 ? new Object() : widget; }
        @Override public boolean recipeWidget(Object value) { return widgetType && value == widget; }
        @Override public Point location(Object value) { return new Point(location); }
        @Override public List<?> buttons(Object value) {
            buttonReads++; return changed == 3 && buttonReads > 1 ? Collections.singletonList(new Object()) : buttonList;
        }
        @Override public boolean favorite(Object value) { return value == button; }
        @Override public boolean enabledVisible(Object value) { return enabled; }
        @Override public boolean contains(Object value, int x, int y) { localX = x; localY = y; return hit && x == 8 && y == 9; }
        @Override public Object grid() { gridReads++; return changed == 4 && gridReads > 1 || failed == 3 && saves > 0
                || changeGridDuringSecondButtons && buttonReads > 1 ? new Object() : grid; }
        @Override public Map<Integer, DevNeiRecipeTreeAction.Group> groups(Object value) {
            Map<Integer, DevNeiRecipeTreeAction.Group> groups = new LinkedHashMap<Integer, DevNeiRecipeTreeAction.Group>();
            groups.put(0, new DevNeiRecipeTreeAction.Group(saves > 0 && failed == 8 ? new Object() : emptyGroup, existingCount, false));
            if (saves > 0 && failed != 4) { groups.put(1, new DevNeiRecipeTreeAction.Group(newGroup, failed == 5 ? 0 : 3, failed != 6)); }
            if (saves > 0 && failed == 7) { groups.put(2, new DevNeiRecipeTreeAction.Group(new Object(), 1, true)); }
            return groups;
        }
        @Override public int nextGroupId(Object value) { return saves > 0 && failed != 4 ? failed == 9 ? 3 : 2 : next; }
        @Override public boolean nativeSave(Object value) throws ReflectiveOperationException {
            saves++; if (failed == 2) { throw new ReflectiveOperationException("原生保存异常"); } return failed != 1;
        }
    }
}
