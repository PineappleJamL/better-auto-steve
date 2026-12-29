package org.betterautosteve.inventory;

/** 真实数量和双投影槽互不等价；拆取一件只产生一次原生扣料。 */
public final class DeepStorageSlotTest {
    private DeepStorageSlotTest() { }
    public static void main(String[] args) throws Exception {
        Barrel barrel = new Barrel();
        if (DeepStorageSlot.barrel(barrel, 0) != null) throw new AssertionError("输入投影不算物资");
        DeepStorageSlot before = DeepStorageSlot.barrel(barrel, 1);
        if (before.count != 128 || before.prototype != barrel.store.item) throw new AssertionError("保存真实总数");
        if (before.take(barrel, 1, 1) != barrel.store.item || barrel.store.takes != 1) throw new AssertionError("原生减量一次");
        DeepStorageSlot after = DeepStorageSlot.barrel(barrel, 1);
        if (after.count != 127 || !DeepStorageSlot.samePosition(before, after)) throw new AssertionError("扣料后仍为同一底层桶");
        barrel.store = new Store();
        if (DeepStorageSlot.samePosition(before, DeepStorageSlot.barrel(barrel, 1))) throw new AssertionError("替换后不可沿用旧证据");
        barrel.store.count = 0;
        if (DeepStorageSlot.barrel(barrel, 1).count != 0) throw new AssertionError("锁定空桶的样本不算数量");
        barrel.store.creative = true;
        if (DeepStorageSlot.barrel(barrel, 1) != null) throw new AssertionError("无限库存没有有限扣料证据");
        barrel.store.creative = false; barrel.coreUpgrades.hasEnder = true;
        if (DeepStorageSlot.barrel(barrel, 1) != null) throw new AssertionError("共享桶不按本地库存扣取");
        System.out.println("DeepStorageSlotTest: 8 checks passed");
    }
    public static final class Barrel {
        public Store store = new Store();
        public final Upgrades coreUpgrades = new Upgrades();
        public boolean getLinked() { return false; }
        public Store getStorage() { return store; }
    }
    public static final class Upgrades { public boolean hasEnder; }
    public static final class Store {
        Object item = new Object();
        int count = 128, takes;
        boolean creative, failDebit;
        public boolean isCreative() { return creative; }
        public Object getStackInSlot(int slot) { return item; }
        public int getAmount() { return count; }
        public Object getItem() { return item; }
        public Object getStack(int n) { if(!failDebit) count -= n; takes++; return item; }
    }
}
