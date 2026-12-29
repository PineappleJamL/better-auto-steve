package org.betterautosteve.dev;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DevSerialWorkbenchFixtureTest {
    private static final String[] IDENTITIES = {
        "21:minecraft:wooden_slab:0:null", "15:minecraft:chest:0:null",
        "23:gregtech:gt.metaitem.01:17306:null", "47:ProjRed|Integration:projectred.integration.gate:26:null",
        "23:gregtech:gt.metaitem.01:17804:null", "20:dreamcraft:CircuitMV:0:null", "23:gregtech:gt.metaitem.01:17500:null"
    };
    private static final int[] COUNTS = {8, 1, 2, 2, 2, 1, 1};
    private static int checks;
    private DevSerialWorkbenchFixtureTest() {}
    public static void main(String[] arguments) throws Exception {
        Fake fake = new Fake();
        DevSerialWorkbenchFixture fixture = new DevSerialWorkbenchFixture(fake);
        Map<String, Object> result = fixture.prepare(fake);
        check(fake.placed == 3 && fake.seeded == 7 && fake.dirty == 1, "只创建一箱两台并种七个固定槽");
        check(Boolean.TRUE.equals(result.get("all27SlotsVerified")) && Integer.valueOf(17).equals(result.get("totalMaterialCount")), "17叶料及27槽读回");
        check(Boolean.TRUE.equals(result.get("serialWorkbenchFixture")) && "server-thread".equals(result.get("observedOn")), "标明隔离服务端证据");
        check(!result.get("chest").equals(result.get("benchA")) && !result.get("benchA").equals(result.get("benchB"))
                && !result.get("chest").equals(result.get("benchB")), "箱与两工作台坐标互异");
        Object rawMaterials = result.get("materials");
        check(rawMaterials instanceof List<?> && ((List<?>) rawMaterials).size() == 7, "七种材料逐槽纯数据结果");
        for (int i = 0; i < 7; i++) {
            Map<?, ?> material = (Map<?, ?>) ((List<?>) rawMaterials).get(i);
            check(fake.counts[i] == COUNTS[i] && Integer.valueOf(i).equals(material.get("slot"))
                    && IDENTITIES[i].equals(material.get("identity")) && Integer.valueOf(COUNTS[i]).equals(material.get("count")), "固定材料身份数量槽位" + i);
        }
        check(!result.containsKey("totalCobblestone") && !result.containsKey("seedIdentity"), "不保留旧圆石变体字段");
        try { ((List<?>) rawMaterials).clear(); throw new AssertionError("材料列表必须不可变"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { ((Map<?, ?>) ((List<?>) rawMaterials).get(0)).clear(); throw new AssertionError("材料行必须不可变"); }
        catch (UnsupportedOperationException expected) { checks++; }
        for (int i = 7; i < 27; i++) { check(fake.counts[i] == 0, "其余槽保持空"); }
        reject(fixture, fake); check(fake.placed == 3 && fake.seeded == 7, "第二次调用零新增写入");

        fake = new Fake(); fake.loaded = false; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        check(fake.reads == 0 && fake.placed == 0 && fake.exists <= 49 * 7, "未知区块先拒绝且候选最多49");
        fake.loaded = true; reject(fixture, fake); check(fake.placed == 0, "未知失败后不补做");
        fake = new Fake(); fake.neighbor = true; reject(new DevSerialWorkbenchFixture(fake), fake); check(fake.placed == 0, "邻箱拒绝不造双箱");
        fake = new Fake(); fake.support = false; reject(new DevSerialWorkbenchFixture(fake), fake); check(fake.placed == 0, "非白名单支撑拒绝");
        fake = new Fake(); fake.entities = false; reject(new DevSerialWorkbenchFixture(fake), fake); check(fake.placed == 0, "实体占位拒绝");
        fake = new Fake(); fake.air = false; reject(new DevSerialWorkbenchFixture(fake), fake); check(fake.placed == 0, "非空气不清障");
        fake = new Fake(); fake.remote = true; reject(new DevSerialWorkbenchFixture(fake), fake); check(fake.exists == 0 && fake.placed == 0, "客户端不读世界");
        fake = new Fake(); fake.badPosition = true; reject(new DevSerialWorkbenchFixture(fake), fake); check(fake.exists == 0, "无效坐标不扫描");
        fake = new Fake(); fake.moveOnSecondPosition = true; reject(new DevSerialWorkbenchFixture(fake), fake); check(fake.placed == 0, "选齐后玩家变化拒绝首写");
        fake = new Fake(); fake.raceBeforeWrite = true; reject(new DevSerialWorkbenchFixture(fake), fake); check(fake.placed == 0, "全选后候选变化拒绝首写");
        for (int failure = 1; failure <= 3; failure++) {
            fake = new Fake(); fake.failPlacement = failure; fixture = new DevSerialWorkbenchFixture(fake);
            reject(fixture, fake); int writes = fake.placed; reject(fixture, fake);
            check(writes == failure && fake.placed == writes && fake.seeded == 0, "第" + failure + "处放置失败封闭且不种料");
        }
        fake = new Fake(); fake.benchMismatch = true; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        int writes = fake.placed; reject(fixture, fake); check(fake.placed == writes && fake.seeded == 0, "工作台读回错不重建");
        fake = new Fake(); fake.initialOccupied = true; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        check(fake.seeded == 0 && fake.counts[5] == 1, "新箱非空不覆盖");
        fake = new Fake(); fake.seedSecondThrows = true; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        writes = fake.placed; int seeds = fake.seeded; reject(fixture, fake);
        check(fake.placed == writes && fake.seeded == seeds && fake.counts[0] == 8 && fake.counts[1] == 0, "第二槽异常保留部分事实且不补种");
        fake = new Fake(); fake.seedSeventhThrows = true; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        writes = fake.placed; seeds = fake.seeded; reject(fixture, fake);
        check(fake.placed == writes && fake.seeded == seeds && fake.seeded == 7 && fake.counts[5] == 1 && fake.counts[6] == 0, "第七槽异常保留前六种材料且不补种");
        fake = new Fake(); fake.finalMismatch = true; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        writes = fake.placed; seeds = fake.seeded; reject(fixture, fake);
        check(fake.placed == writes && fake.seeded == seeds, "最终数量不符不报告成功或重试");
        fake = new Fake(); fake.chestChanges = true; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        check(fake.seeded == 0, "种料前箱物理对象改变拒绝");
        fake = new Fake(); fake.secondSlotOccupiedAfterFirstSeed = true; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        check(fake.seeded == 1 && fake.counts[1] == 1, "首槽回调占用第二槽时不覆盖");
        fake = new Fake(); fake.finalIdentityMismatch = true; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        check(fake.seeded == 7, "数量正确但身份变化仍拒绝");
        fake = new Fake(); fake.seventhSlotOccupiedAfterFirstSeed = true; fixture = new DevSerialWorkbenchFixture(fake); reject(fixture, fake);
        writes = fake.placed; seeds = fake.seeded; reject(fixture, fake);
        check(fake.placed == writes && fake.seeded == seeds && seeds == 6 && fake.counts[6] == 1, "回调占用第七槽时封闭且不覆盖");
        System.out.println("DevSerialWorkbenchFixtureTest: " + checks + " checks passed");
    }
    private static void reject(DevSerialWorkbenchFixture fixture, Fake fake) throws Exception {
        try { fixture.prepare(fake); throw new AssertionError("应拒绝串行夹具"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
    private static final class Fake implements DevSerialWorkbenchFixture.Access {
        boolean loaded = true, air = true, support = true, entities = true, remote, neighbor, badPosition,
                moveOnSecondPosition, raceBeforeWrite, benchMismatch, initialOccupied, seedSecondThrows, finalMismatch, chestChanges,
                secondSlotOccupiedAfterFirstSeed, finalIdentityMismatch, seedSeventhThrows, seventhSlotOccupiedAfterFirstSeed;
        int reads, exists, placed, seeded, dirty, positionReads, safeCandidates, chestReads, failPlacement;
        int[] counts = new int[27];
        Map<String, String> blocks = new LinkedHashMap<String, String>();
        @Override public Object world(Object player) { return this; }
        @Override public boolean remote(Object world) { return remote; }
        @Override public int dimension(Object world) { return 0; }
        @Override public double[] position(Object player) {
            positionReads++; double x = badPosition ? Double.NaN : moveOnSecondPosition && positionReads > 1 ? 9.5 : 8.5;
            return new double[] {x, 64, 8.5, x, 65.62, 8.5};
        }
        @Override public boolean exists(Object world, int x, int y, int z) { exists++; return loaded; }
        @Override public boolean air(Object world, int x, int y, int z) {
            reads++; return air && !blocks.containsKey(key(x, y, z));
        }
        @Override public boolean support(Object world, int x, int y, int z) { reads++; return support && y == 63; }
        @Override public boolean entityFree(Object world, int x, int y, int z) {
            reads++; safeCandidates++; return entities && (!raceBeforeWrite || safeCandidates <= 3);
        }
        @Override public boolean chest(Object world, int x, int y, int z) { reads++; return neighbor || "chest".equals(blocks.get(key(x, y, z))); }
        @Override public boolean placeChest(Object world, int x, int y, int z) {
            placed++; if (placed == failPlacement) { return false; } blocks.put(key(x, y, z), "chest");
            if (initialOccupied) { counts[5] = 1; } return true;
        }
        @Override public boolean placeWorkbench(Object world, int x, int y, int z) {
            placed++; if (placed == failPlacement) { return false; } blocks.put(key(x, y, z), "bench"); return true;
        }
        @Override public boolean workbench(Object world, int x, int y, int z) { reads++; return !benchMismatch && "bench".equals(blocks.get(key(x, y, z))); }
        @Override public Object exactChest(Object world, int x, int y, int z) {
            reads++; chestReads++; return chestChanges && chestReads > 1 ? new Object() : this;
        }
        @Override public Map<String, Object> stack(Object chest, int slot) {
            Map<String, Object> stack = new LinkedHashMap<String, Object>(); int count = counts[slot];
            if (finalMismatch && seeded == 7 && slot == 6) { count--; }
            stack.put("identity", count == 0 ? null : finalIdentityMismatch && seeded == 7 && slot == 6 ? "wrong:0:null"
                    : slot < IDENTITIES.length ? IDENTITIES[slot] : "unexpected:0:null");
            stack.put("count", count); return stack;
        }
        @Override public void seed(Object chest, int slot) throws ReflectiveOperationException {
            seeded++; if (slot == 1 && seedSecondThrows) { throw new ReflectiveOperationException("第二槽异常"); }
            if (slot == 6 && seedSeventhThrows) { throw new ReflectiveOperationException("第七槽异常"); }
            counts[slot] = COUNTS[slot];
            if (slot == 0 && secondSlotOccupiedAfterFirstSeed) { counts[1] = 1; }
            if (slot == 0 && seventhSlotOccupiedAfterFirstSeed) { counts[6] = 1; }
        }
        @Override public void dirty(Object chest) { dirty++; }
        private static String key(int x, int y, int z) { return Arrays.toString(new int[] {x, y, z}); }
    }
}
