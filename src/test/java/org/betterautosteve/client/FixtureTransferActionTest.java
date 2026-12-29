package org.betterautosteve.client;

import java.util.LinkedHashMap;
import java.util.Map;

public final class FixtureTransferActionTest {
    private static int assertions;
    public static void main(String[] args) throws Exception {
        Fake f = new Fake();
        Map<String, Object> result = new FixtureTransferAction(f).roundtrip();
        check(Boolean.TRUE.equals(result.get("roundtripConfirmed")), "权威读回往返");
        check(f.chest == 12 && f.bag == 0 && f.moves == 2, "两次真实转移守恒");
        check(Integer.valueOf(2).equals(result.get("confirmedTransfers")), "只记录已确认转移");
        Fake denied = new Fake(); denied.allowed = false;
        reject(denied); check(denied.moves == 0 && denied.chest == 12, "权限拒绝不先取料");
        Fake full = new Fake(); full.limit = 8;
        reject(full); check(full.moves == 0 && full.chest == 12, "整批容量不足无部分搬运");
        Fake invalid = new Fake(); invalid.bag = 1;
        reject(invalid); check(invalid.moves == 0, "私人物品存在拒绝夹具动作");
        Fake fail = new Fake(); fail.failInsert = true;
        reject(fail); check(fail.chest == 12 && fail.bag == 0, "确认目标未写入后归还真实取出堆叠");
        Fake applied = new Fake(); applied.failAfterInsert = true;
        reject(applied); check(applied.chest == 0 && applied.bag == 12, "setter写后抛错不得复制归还");
        Fake extraction = new Fake(); extraction.failExtract = true;
        reject(extraction); check(extraction.chest == 12 && extraction.bag == 0, "decr清槽后抛错仍持有原引用并归还");
        Fake once = new Fake(); FixtureTransferAction oneShot = new FixtureTransferAction(once);
        oneShot.roundtrip();
        try { oneShot.roundtrip(); throw new AssertionError("不得重放"); }
        catch (ReflectiveOperationException expected) { check(once.moves == 2, "成功也只允许一次派发"); }
        Fake changed = new Fake(); changed.change = true;
        reject(changed); check(changed.moves == 0, "预检后身份变化拒绝");
        Fake unreadable = new Fake(); unreadable.failObserve = true;
        reject(unreadable); check(unreadable.chest == 0 && unreadable.bag == 12, "提取后观察失败仍由真实目标持有");
        Fake partial = new Fake(); partial.denyReverse = true;
        FixtureTransferAction interrupted = new FixtureTransferAction(partial);
        try { interrupted.roundtrip(); throw new AssertionError("返程权限变化应暂停"); }
        catch (ReflectiveOperationException expected) {
            check(Integer.valueOf(1).equals(interrupted.status().get("confirmedTransfers")), "返程失败保留去程确认记录");
            check(!interrupted.hasHeld() && partial.bag == 12, "部分完成无易失在途栈");
        }
        Fake paused = new Fake();
        FixtureTransferAction guard = new FixtureTransferAction(paused, () -> paused.moves == 0);
        try { guard.roundtrip(); throw new AssertionError("去程后过期应停止"); }
        catch (ReflectiveOperationException expected) {
            check(paused.moves == 1 && Integer.valueOf(1).equals(guard.status().get("confirmedTransfers")), "暂停保留去程且不开始返程");
        }
        Fake expired = new Fake();
        FixtureTransferAction beforeExtract = new FixtureTransferAction(expired, () -> expired.reads < 2);
        try { beforeExtract.roundtrip(); throw new AssertionError("预检期间过期应停止"); }
        catch (ReflectiveOperationException expected) { check(expired.moves == 0, "提取紧前再次核对代次与期限"); }
        System.out.println("FixtureTransferActionTest: " + assertions + " assertions passed");
    }
    private static void reject(Fake f) throws Exception {
        try { new FixtureTransferAction(f).roundtrip(); throw new AssertionError("应拒绝"); }
        catch (ReflectiveOperationException expected) { assertions++; }
    }
    private static void check(boolean ok, String message) { assertions++; if (!ok) { throw new AssertionError(message); } }
    private static final class Fake implements FixtureTransferAction.Access {
        int chest = 12, bag, moves, limit = 64, reads;
        boolean allowed = true, failInsert, failAfterInsert, failExtract, change, failObserve, denyReverse;
        @Override public FixtureTransferAction.Snapshot observe() throws ReflectiveOperationException {
            reads++;
            if (failObserve && reads > 2) { throw new ReflectiveOperationException("snapshot failed"); }
            String identity = change && reads > 1 ? "changed" : "stone";
            return new FixtureTransferAction.Snapshot(identity, chest, bag, limit, true);
        }
        @Override public boolean permitted(boolean toPlayer) { return allowed && !(denyReverse && !toPlayer && moves > 0); }
        @Override public Object source(boolean toPlayer) { return Integer.valueOf(toPlayer ? chest : bag); }
        @Override public Object extract(boolean toPlayer) throws ReflectiveOperationException {
            moves++;
            if (toPlayer) { chest = 0; } else { bag = 0; }
            if (failExtract) { throw new ReflectiveOperationException("decr applied then failed"); }
            return Integer.valueOf(12);
        }
        @Override public void insert(boolean toPlayer, Object stack) throws ReflectiveOperationException {
            if (toPlayer && failInsert) { throw new ReflectiveOperationException("insert failed"); }
            if (toPlayer) { bag = ((Integer) stack).intValue(); } else { chest = ((Integer) stack).intValue(); }
            if (toPlayer && failAfterInsert) { throw new ReflectiveOperationException("applied then failed"); }
        }
        @Override public Map<String, Object> item(Object stack) {
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("identity", "stone"); data.put("count", stack); return data;
        }
        @Override public void dirty() { }
        @Override public boolean recover(boolean toPlayer, Object stack) {
            if (chest == 12 || bag == 12) { return true; }
            if (chest != 0 || bag != 0) { return false; }
            if (toPlayer) { chest = ((Integer) stack).intValue(); } else { bag = ((Integer) stack).intValue(); }
            return true;
        }
    }
}
