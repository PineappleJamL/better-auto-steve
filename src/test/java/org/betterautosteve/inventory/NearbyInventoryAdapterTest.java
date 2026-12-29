package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;

public final class NearbyInventoryAdapterTest {
    private static int assertions;
    public static void main(String[] args) throws Exception {
        Fake f = new Fake(); NearbyInventoryAdapter a = new NearbyInventoryAdapter(f, "world");
        TransferReceipt receipt = a.transfer(intent(), "episode", 2);
        check(receipt != null && f.source.count == 7 && f.target.count == 8, "分堆合并守恒");
        check(!a.needsRescan(), "成功不保留未知");
        Fake denied = new Fake(); denied.allowed = false;
        reject(new NearbyInventoryAdapter(denied, "world")); check(denied.writes == 0, "权限拒绝无写入");
        Fake changed = new Fake(); changed.source.count = 11;
        reject(new NearbyInventoryAdapter(changed, "world")); check(changed.writes == 0, "过期观察无写入");
        Fake full = new Fake(); full.limit = 7;
        reject(new NearbyInventoryAdapter(full, "world")); check(full.writes == 0, "容量改变无部分搬运");
        Fake fail = new Fake(); fail.failTarget = true;
        NearbyInventoryAdapter unknown = new NearbyInventoryAdapter(fail, "world");
        reject(unknown); check(fail.source.count == 12 && fail.target.count == 3, "目标未写可严格恢复源");
        check(unknown.needsRescan(), "写失败禁止自动重试"); reject(unknown);
        Fake applied = new Fake(); applied.failAfterTarget = true;
        reject(new NearbyInventoryAdapter(applied, "world"));
        check(applied.source.count == 7 && applied.target.count == 8, "目标写后抛错不重复归还");
        Fake sourceFail = new Fake(); sourceFail.failAfterSource = true;
        reject(new NearbyInventoryAdapter(sourceFail, "world"));
        check(sourceFail.source.count == 12 && sourceFail.target.count == 3, "源写后异常严格恢复");
        Fake badEpisode = new Fake();
        try { new NearbyInventoryAdapter(badEpisode, "world").transfer(intent(), "other", 2); throw new AssertionError(); }
        catch (ReflectiveOperationException expected) { check(badEpisode.writes == 0, "episode变化无写入"); }
        NearbyInventoryAdapter threaded = new NearbyInventoryAdapter(new Fake(), "world");
        final boolean[] rejected = {false}; Thread worker = new Thread(() -> {
            try { threaded.read(source()); } catch (ReflectiveOperationException expected) { rejected[0] = true; }
        }); worker.start(); worker.join(); check(rejected[0], "拒绝跨线程世界访问");
        Fake emptied = new Fake(); NearbyInventoryAdapter emptyAdapter = new NearbyInventoryAdapter(emptied, "world");
        TransferIntent whole = new TransferIntent("task","snapshot",1,"whole",1,"episode",1,TaskSession.Kind.TAKE,
                "stone",12,source(),target(),12,3,64,64,0,0);
        TransferReceipt wholeReceipt = emptyAdapter.transfer(whole,"episode",2);
        check(emptied.source == null && emptied.target.count == 15 && wholeReceipt.sourceItemAfter == null, "整堆移出空槽身份为null");
        Fake unreadable = new Fake(); unreadable.failReadAfterWrites = true;
        NearbyInventoryAdapter lostObservation = new NearbyInventoryAdapter(unreadable,"world"); reject(lostObservation);
        check(unreadable.source.count == 7 && unreadable.target.count == 8 && lostObservation.needsRescan(), "写后读失败不盲回滚");
        System.out.println("NearbyInventoryAdapterTest: " + assertions + " assertions passed");
    }
    private static Endpoint source() { return Endpoint.block("world", 0, 1, 2, 3, "minecraft-chest", 1, 4, -1); }
    private static Endpoint target() { return Endpoint.player("world", 0, "00000000-0000-0000-0000-000000000001", "player-main", 1, 7); }
    private static TransferIntent intent() { return new TransferIntent("task", "snapshot", 1, "action", 1, "episode", 1,
            TaskSession.Kind.TAKE, "stone", 5, source(), target(), 12, 3, 64, 64, 0, 0); }
    private static void reject(NearbyInventoryAdapter adapter) throws Exception {
        try { adapter.transfer(intent(), "episode", 2); throw new AssertionError("应拒绝"); }
        catch (ReflectiveOperationException expected) { assertions++; }
    }
    private static void check(boolean value, String message) { assertions++; if (!value) { throw new AssertionError(message); } }
    private static final class Stack {
        final String item; int count;
        Stack(String item, int count) { this.item = item; this.count = count; }
    }
    private static final class Fake implements NearbyInventoryAdapter.Access {
        Stack source = new Stack("stone",12), target = new Stack("stone",3);
        int writes, limit = 64; boolean allowed = true, failTarget, failAfterTarget, failAfterSource, failReadAfterWrites;
        @Override public Object inventory(Endpoint e) { return e.slot == 4 ? "source" : "target"; }
        @Override public Object stack(Object inv, int slot) throws ReflectiveOperationException { if (failReadAfterWrites && writes > 0) { throw new ReflectiveOperationException("unreadable"); } return "source".equals(inv) ? source : target; }
        @Override public NearbyInventoryAdapter.Item item(Object value) {
            Stack s = (Stack) value; return s == null ? new NearbyInventoryAdapter.Item(null,0,64) : new NearbyInventoryAdapter.Item(s.item,s.count,64);
        }
        @Override public int limit(Object inv, int slot) { return limit; }
        @Override public boolean permitted(Object from, int fromSlot, Object to, int toSlot, Object stack) { return allowed; }
        @Override public Object copy(Object value, int count) { return count == 0 ? null : new Stack(((Stack)value).item,count); }
        @Override public void put(Object inv, int slot, Object value) throws ReflectiveOperationException {
            writes++;
            if ("source".equals(inv)) { source = (Stack)value; if(failAfterSource) { failAfterSource = false; throw new ReflectiveOperationException(); } }
            else { if(failTarget) { throw new ReflectiveOperationException(); } target = (Stack)value; if(failAfterTarget) { throw new ReflectiveOperationException(); } }
        }
        @Override public void dirty(Object from, Object to) { }
    }
}
