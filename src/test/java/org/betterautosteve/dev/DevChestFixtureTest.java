package org.betterautosteve.dev;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class DevChestFixtureTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Fake fake = new Fake();
        Map<String, Object> result = new DevChestFixture(fake).prepare(new Object());
        check(fake.placed == 1 && fake.seeded == 1 && fake.seedCount == 12, "仅新建箱种入固定夹具");
        check(result.get("seedItem").equals("minecraft:cobblestone") && result.get("count").equals(12), "返回纯数据凭据");
        check(fake.placementDistance <= 12.25 && fake.placementY == 64, "安全地面且眼睛距离不超过3.5");
        fake = new Fake(); fake.remote = true; reject(fake);
        check(fake.existsChecks == 0 && fake.placed == 0, "客户端世界拒绝且不扫描");
        fake = new Fake(); fake.loaded = false; reject(fake);
        check(fake.blockReads == 0 && fake.placed == 0 && fake.existsChecks <= 147 * 7, "未加载不读块不强加载且搜索有界");
        fake = new Fake(); fake.air = false; reject(fake);
        check(fake.placed == 0 && fake.seeded == 0, "不覆盖已有方块或旧箱");
        fake = new Fake(); fake.support = false; reject(fake);
        check(fake.placed == 0, "危险或非实心支撑不能放箱");
        fake = new Fake(); fake.neighborChest = true; reject(fake);
        check(fake.placed == 0, "四邻箱子避免合成双箱");
        fake = new Fake(); fake.eyeY = 100; reject(fake);
        check(fake.placed == 0 && fake.existsChecks == 0, "超距离候选不访问世界块");
        fake = new Fake(); fake.exact = false; reject(fake);
        check(fake.placed == 1 && fake.seeded == 0, "新TE不匹配时不种料不删箱");
        fake = new Fake(); fake.empty = false; reject(fake);
        check(fake.placed == 1 && fake.seeded == 0, "新箱非空不覆盖任何槽");
        fake = new Fake(); fake.placeOk = false; reject(fake);
        check(fake.placed == 1 && fake.seeded == 0, "设置块失败停止不继续创建其他箱");
        fake = new Fake(); fake.race = true; reject(fake);
        check(fake.placed == 0, "创建前复核空气避免覆盖已变化位置");
        fake = new Fake(); fake.entityFree = false; reject(fake);
        check(fake.placed == 0 && fake.seeded == 0, "实体或玩家碰撞时零写入");
        fake = new Fake(); fake.seedMatches = false; reject(fake);
        check(fake.placed == 1 && fake.seeded == 1 && fake.verified == 1, "种料读回不符不报告成功且不继续造箱");
        fake = new Fake(); fake.boundaryOnly = true; reject(fake);
        check(fake.placed == 0, "区块边界候选不能创建箱子");
        fake = new Fake(); fake.baseX = -16; fake.boundaryOnly = true; reject(fake);
        check(fake.placed == 0, "负坐标区块边界同样拒绝");
        System.out.println("DevChestFixtureTest: " + checks + " checks passed");
    }
    private static void reject(Fake fake) throws Exception {
        try { new DevChestFixture(fake).prepare(new Object()); throw new AssertionError("危险夹具被接受"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); } checks++;
    }
    private static final class Fake implements DevChestFixture.Access {
        boolean remote; boolean loaded = true; boolean air = true; boolean support = true;
        boolean neighborChest; boolean exact = true; boolean empty = true; boolean placeOk = true; boolean race;
        boolean entityFree = true; boolean seedMatches = true; int verified;
        boolean boundaryOnly; int baseX;
        double eyeY = 65.62; int existsChecks; int blockReads; int placed; int seeded; int seedCount; int placementY;
        double placementDistance;
        final Set<String> airChecks = new HashSet<String>();
        @Override public Object world(Object player) { return this; }
        @Override public boolean remote(Object world) { return remote; }
        @Override public double[] position(Object player) { return new double[] {baseX + 0.5, 64, 0.5, baseX + 0.5, eyeY, 0.5}; }
        @Override public int dimension(Object world) { return 0; }
        @Override public boolean exists(Object world, int x, int y, int z) { existsChecks++; return loaded; }
        @Override public boolean air(Object world, int x, int y, int z) {
            blockReads++; String key = x + ":" + y + ":" + z;
            return air && (!race || airChecks.add(key));
        }
        @Override public boolean support(Object world, int x, int y, int z) {
            blockReads++;
            return support && y == 63 && (!boundaryOnly || Math.floorMod(x, 16) == 0 || Math.floorMod(x, 16) == 15
                    || Math.floorMod(z, 16) == 0 || Math.floorMod(z, 16) == 15);
        }
        @Override public boolean chest(Object world, int x, int y, int z) { blockReads++; return neighborChest; }
        @Override public boolean entityFree(Object world, int x, int y, int z) { blockReads++; return entityFree; }
        @Override public boolean place(Object world, int x, int y, int z) {
            placed++; placementY = y;
            placementDistance = x * x + (y + 0.5 - eyeY) * (y + 0.5 - eyeY) + z * z;
            return placeOk;
        }
        @Override public Object exactChest(Object world, int x, int y, int z) { return exact ? this : null; }
        @Override public boolean empty(Object chest) { return empty; }
        @Override public void seed(Object chest, int count) { seeded++; seedCount = count; }
        @Override public boolean verifySeed(Object chest, int count) { verified++; return seedMatches && count == 12; }
    }
}
