package org.betterautosteve.client;

import java.awt.Point;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 两次真实按钮调用的内存边界，不构造原生配方或书签。 */
public final class DevNeiRecipeChainActionTest {
    private static int checks;
    private DevNeiRecipeChainActionTest() {}
    public static void main(String[] arguments) throws Exception {
        Fake fake = new Fake(); DevNeiRecipeTreeAction action = new DevNeiRecipeTreeAction(fake);
        Map<?, ?> first = save(action, fake, 1);
        check(fake.saves == 1 && Integer.valueOf(1).equals(first.get("groupId")), "第一次保存唯一原生组");
        Map<?, ?> second = save(action, fake, 2);
        check(fake.saves == 2 && Integer.valueOf(2).equals(second.get("groupId")), "第二次保存另一唯一原生组");
        Map<?, ?> merged = merge(action, fake);
        check(fake.merged && Integer.valueOf(4).equals(merged.get("bookmarks")), "原生GroupingItem合并两个炉组");
        reject(action, fake, 3); reject(action, fake, 2);
        check(fake.saves == 2, "第三次或重复序号不重发");
        rejectOld(action, fake); check(fake.saves == 2, "链辅助不能再借旧入口保存");

        for (int ordinal : new int[] {-1, 0, 2, 3, Integer.MAX_VALUE}) {
            fake = new Fake(); reject(new DevNeiRecipeTreeAction(fake), fake, ordinal);
            check(fake.saves == 0, "新进程只接受序号1：" + ordinal);
        }
        fake = new Fake(); action = new DevNeiRecipeTreeAction(fake);
        save(action, fake, 1); reject(action, fake, 1); check(fake.saves == 1, "第一次成功后不接受重复第一次");

        for (int failure = 1; failure <= 10; failure++) {
            fake = new Fake(); fake.failure = failure; action = new DevNeiRecipeTreeAction(fake);
            reject(action, fake, 1); fake.failure = 0;
            reject(action, fake, 1); reject(action, fake, 2);
            rejectOld(action, fake);
            check(fake.saves == 1, "原生调用失败或后验失败粘性拒重发：" + failure);
        }
        fake = new Fake(); action = new DevNeiRecipeTreeAction(fake);
        save(action, fake, 1); fake.failure = 2;
        reject(action, fake, 2); fake.failure = 0;
        reject(action, fake, 2); check(fake.saves == 2, "第二次未知调用也不重发");

        for (int changed = 1; changed <= 6; changed++) {
            fake = new Fake(); action = new DevNeiRecipeTreeAction(fake); save(action, fake, 1);
            fake.changed = changed; reject(action, fake, 2);
            check(fake.saves == 1, "第二次只认首存的同网格及完整组快照：" + changed);
        }
        fake = new Fake(); action = new DevNeiRecipeTreeAction(fake); save(action, fake, 1);
        fake.changeOnButtons = true; reject(action, fake, 2);
        check(fake.saves == 1, "第二次按钮回调晚改旧组不能保存");
        fake = new Fake(); fake.furnace = false; reject(new DevNeiRecipeTreeAction(fake), fake, 1);
        check(fake.saves == 0, "链辅助只接受精确原生炉按钮");
        fake = new Fake(); fake.initialCount = 1; reject(new DevNeiRecipeTreeAction(fake), fake, 1);
        check(fake.saves == 0, "第一次仍要求空书签");
        fake = new Fake(); fake.furnaceUntil = 2; reject(new DevNeiRecipeTreeAction(fake), fake, 1);
        check(fake.saves == 0, "最后炉处理器复核前不调用原生保存");
        fake = new Fake(); fake.initialCount = 1; rejectOld(new DevNeiRecipeTreeAction(fake), fake);
        check(fake.saves == 0, "旧入口非空拒绝语义不扩权");
        fake = new Fake(); action = new DevNeiRecipeTreeAction(fake); action.saveFurnace(fake.screen);
        reject(action, fake, 1); check(fake.saves == 1, "旧入口先保存后不能切入双次辅助");
        fake = new Fake(); fake.failure = 2; action = new DevNeiRecipeTreeAction(fake);
        rejectOld(action, fake); fake.failure = 0; reject(action, fake, 1);
        check(fake.saves == 1, "旧入口原生调用未知后也不能借链入口重发");
        for(int problem=1;problem<=6;problem++) {
            fake=new Fake();action=new DevNeiRecipeTreeAction(fake);save(action,fake,1);save(action,fake,2);
            fake.mergeProblem=problem;
            try{action.mergeChainFurnaceGroups(fake.screen);throw new AssertionError("未知合组必须拒");}
            catch(ReflectiveOperationException expected){checks++;}
            fake.mergeProblem=0;
            try{action.mergeChainFurnaceGroups(fake.screen);throw new AssertionError("未知合组不能重发");}
            catch(ReflectiveOperationException expected){checks++;}
            check(fake.merges==1,"原生合组异常或后验失败仅尝试一次");
        }
        fake=new Fake();action=new DevNeiRecipeTreeAction(fake);
        try{action.mergeChainFurnaceGroups(fake.screen);throw new AssertionError("不足两组不能合并");}
        catch(ReflectiveOperationException expected){checks++;}
        check(fake.merges==0,"不完整组零合并调用");
        System.out.println("DevNeiRecipeChainActionTest: " + checks + " checks passed");
    }
    private static Map<?, ?> save(DevNeiRecipeTreeAction action, Fake fake, int ordinal) throws Exception {
        Method method;
        try { method = DevNeiRecipeTreeAction.class.getMethod("saveChainFurnace", Object.class, int.class); }
        catch (NoSuchMethodException missing) { throw new AssertionError("缺少有界双次原生保存入口", missing); }
        try { return (Map<?, ?>) method.invoke(action, fake.screen, ordinal); }
        catch (InvocationTargetException wrapped) {
            Throwable cause = wrapped.getCause();
            if (cause instanceof Exception) { throw (Exception) cause; }
            throw (Error) cause;
        }
    }
    private static void reject(DevNeiRecipeTreeAction action, Fake fake, int ordinal) throws Exception {
        try { save(action, fake, ordinal); throw new AssertionError("该双次原生保存必须拒绝"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void rejectOld(DevNeiRecipeTreeAction action, Fake fake) throws Exception {
        try { action.saveFurnace(fake.screen); throw new AssertionError("旧单次入口必须拒绝"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static Map<?, ?> merge(DevNeiRecipeTreeAction action, Fake fake) throws Exception {
        try { return action.mergeChainFurnaceGroups(fake.screen); }
        catch (ReflectiveOperationException missing) { throw new AssertionError("缺少有界原生合组入口", missing); }
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
    private static final class Fake implements DevNeiRecipeTreeAction.Access {
        final Object screen = new Object(), widget = new Object(), button = new Object(), grid = new Object();
        final Object group0 = new Object(), group1 = new Object(), group2 = new Object(), replacement = new Object();
        boolean furnace = true, changeOnButtons, merged;
        int saves, failure, changed, initialCount, buttonReads, furnaceReads, furnaceUntil = Integer.MAX_VALUE,mergeProblem,merges,postGroupReads;
        boolean mergeVerified;
        @Override public Object currentScreen() { return failure == 10 && saves > 0 || mergeProblem==2&&merged
                || mergeProblem==4&&postGroupReads>0||mergeProblem==6&&mergeVerified ? replacement : screen; }
        @Override public boolean recipeScreen(Object value) { return value == screen; }
        @Override public Point mouse() { return new Point(108, 59); }
        @Override public Object widget(Object value, Point mouse) { return widget; }
        @Override public boolean recipeWidget(Object value) { return value == widget; }
        @Override public Point location(Object value) { return new Point(100, 50); }
        @Override public List<?> buttons(Object value) {
            if (++buttonReads == 4 && changeOnButtons) { changed = 3; }
            return Collections.singletonList(button);
        }
        @Override public boolean favorite(Object value) { return value == button; }
        @Override public boolean enabledVisible(Object value) { return true; }
        @Override public boolean contains(Object value, int x, int y) { return x == 8 && y == 9; }
        @Override public boolean furnaceButton(Object value) { return furnace && ++furnaceReads <= furnaceUntil; }
        @Override public Object grid() { return changed == 1 || failure == 3 && saves > 0 ? replacement : grid; }
        @Override public Map<Integer, DevNeiRecipeTreeAction.Group> groups(Object value) {
            if(merged){postGroupReads++;}
            Map<Integer, DevNeiRecipeTreeAction.Group> result = new LinkedHashMap<Integer, DevNeiRecipeTreeAction.Group>();
            result.put(0, new DevNeiRecipeTreeAction.Group(failure == 8 && saves > 0 || changed == 2 ? replacement : group0, initialCount, false));
            if (saves > 0 && failure != 4) {
                result.put(1, new DevNeiRecipeTreeAction.Group(changed == 3 ? replacement : group1,
                        failure == 5 ? 0 : changed == 4 ? 3 : 2, failure != 6 && changed != 5));
            }
            if (saves > 1 && !merged) { result.put(2, new DevNeiRecipeTreeAction.Group(group2, 2, true)); }
            if (merged) { result.put(1, new DevNeiRecipeTreeAction.Group(mergeProblem==3?replacement:group1, 4, true)); }
            if (saves > 0 && (failure == 7 || changed == 6)) { result.put(3, new DevNeiRecipeTreeAction.Group(replacement, 1, true)); }
            return result;
        }
        @Override public int rowForGroup(Object value, int groupId) { return groupId == 1 ? 0 : groupId == 2 ? 2 : -1; }
        @Override public boolean verifyMerged(Object value) { mergeVerified=true;return mergeProblem!=5; }
        @Override public void mergeGroups(Object value, int targetGroup, int startRow, int endRow) throws ReflectiveOperationException {
            if (targetGroup != 1 || startRow != 0 || endRow != 2) { throw new AssertionError("错误原生局部行"); }
            merged = true;merges++;
            if(mergeProblem==1){throw new ReflectiveOperationException("未知合组结果");}
        }
        @Override public int nextGroupId(Object value) { return failure == 9 && saves > 0 ? 9 : failure == 4 ? 1 : saves + 1; }
        @Override public boolean nativeSave(Object value) throws ReflectiveOperationException {
            saves++;
            if (failure == 2) { throw new ReflectiveOperationException("原生保存结果未知"); }
            return failure != 1;
        }
    }
}
