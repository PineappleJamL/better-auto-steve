package org.betterautosteve.dev;

import java.util.Map;

public final class DevWorkbenchFixtureTest {
    private static int checks;
    private DevWorkbenchFixtureTest() {}
    public static void main(String[] arguments) throws Exception {
        Fake fake = new Fake(); DevWorkbenchFixture fixture = new DevWorkbenchFixture(fake);
        Map<String, Object> result = fixture.prepare(new Object());
        check(fake.placed == 1 && Boolean.TRUE.equals(result.get("workbenchFixture"))
                && "server".equals(result.get("observedOn")), "只放真实工作台返回服务端证据");
        check(fake.distance <= 12.25 && result.get("dimension").equals(0), "触及距离和维度");
        reject(fixture); check(fake.placed == 1, "成功后one-shot不再写");
        fake = new Fake(); fake.loaded = false; reject(new DevWorkbenchFixture(fake));
        check(fake.reads == 0 && fake.placed == 0 && fake.exists <= 147 * 3, "未加载不读块搜索有界");
        fake = new Fake(); fake.air = false; reject(new DevWorkbenchFixture(fake)); check(fake.placed == 0, "不覆盖");
        fake = new Fake(); fake.support = false; reject(new DevWorkbenchFixture(fake)); check(fake.placed == 0, "无支撑拒绝");
        fake = new Fake(); fake.entities = false; reject(new DevWorkbenchFixture(fake)); check(fake.placed == 0, "实体碰撞拒绝");
        fake = new Fake(); fake.remote = true; reject(new DevWorkbenchFixture(fake)); check(fake.exists == 0, "客户端不扫描");
        fake = new Fake(); fake.placeOk = false; fixture = new DevWorkbenchFixture(fake); reject(fixture); reject(fixture);
        check(fake.placed == 1, "放置失败也锁住one-shot");
        fake = new Fake(); fake.matches = false; fixture = new DevWorkbenchFixture(fake); reject(fixture); reject(fixture);
        check(fake.placed == 1, "读回不符不重建不删除");
        fake = new Fake(); fake.eye = 100; reject(new DevWorkbenchFixture(fake)); check(fake.exists == 0, "超距离不读世界");
        fake = new Fake(); fake.race = true; reject(new DevWorkbenchFixture(fake)); check(fake.placed == 0, "写前复核变化拒绝");
        fake = new Fake(); fake.air = false; fixture = new DevWorkbenchFixture(fake); reject(fixture); fake.air = true; reject(fixture);
        check(fake.placed == 0, "无安全位置失败同样锁住尝试");
        java.lang.reflect.Method separated = DevWorkbenchFixture.class.getMethod("prepareSeparated", Object.class);
        fake = new Fake(); fixture = new DevWorkbenchFixture(fake);
        result = separated(fixture, separated);
        check(fake.placed == 1 && Boolean.TRUE.equals(result.get("separatedFixture")), "分离站点只准备工作台");
        check(((Number)result.get("x")).intValue() >= 20 && ((Number)result.get("x")).intValue() <= 22
                && ((Number)result.get("y")).intValue() == 64 && fake.distance > 49,
                "工作台在原角色东侧12至14格平层，不能共同触及");
        reject(fixture); check(fake.placed == 1, "分离准备后不能切换附近夹具再放一个");
        fake = new Fake(); fake.loaded = false; fixture = new DevWorkbenchFixture(fake); rejectSeparated(fixture, separated);
        check(fake.placed == 0 && fake.reads == 0 && fake.exists <= 15 * 3, "分离搜索先检查加载且至多15候选");
        fake.loaded = true; rejectSeparated(fixture, separated); check(fake.placed == 0, "分离失败锁住不可补做");
        fake = new Fake(); fake.air = false; rejectSeparated(new DevWorkbenchFixture(fake), separated);
        check(fake.placed == 0, "分离准备不清障不覆盖");
        fake = new Fake(); fake.race = true; rejectSeparated(new DevWorkbenchFixture(fake), separated);
        check(fake.placed == 0, "分离工作台也在写前复核");
        System.out.println("DevWorkbenchFixtureTest: " + checks + " checks passed");
    }
    @SuppressWarnings("unchecked")
    private static Map<String, Object> separated(DevWorkbenchFixture fixture, java.lang.reflect.Method method) throws Exception {
        try { return (Map<String, Object>)method.invoke(fixture, new Object()); }
        catch (java.lang.reflect.InvocationTargetException error) {
            if (error.getCause() instanceof ReflectiveOperationException) { throw (ReflectiveOperationException)error.getCause(); }
            throw error;
        }
    }
    private static void rejectSeparated(DevWorkbenchFixture fixture, java.lang.reflect.Method method) throws Exception {
        try { separated(fixture, method); throw new AssertionError("分离准备应拒绝"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void reject(DevWorkbenchFixture fixture) throws Exception {
        try { fixture.prepare(new Object()); throw new AssertionError("应拒绝"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
    private static final class Fake implements DevWorkbenchFixture.Access {
        boolean remote, loaded = true, air = true, support = true, entities = true, placeOk = true, matches = true, race;
        int placed, exists, reads, safeReads; double eye = 65.62, distance;
        @Override public Object world(Object player) { return this; }
        @Override public boolean remote(Object world) { return remote; }
        @Override public int dimension(Object world) { return 0; }
        @Override public double[] position(Object player) { return new double[] {8.5, 64, 8.5, 8.5, eye, 8.5}; }
        @Override public boolean exists(Object world, int x, int y, int z) { exists++; return loaded; }
        @Override public boolean air(Object world, int x, int y, int z) { reads++; return air && (!race || ++safeReads <= 2); }
        @Override public boolean support(Object world, int x, int y, int z) { reads++; return support && y == 63; }
        @Override public boolean entityFree(Object world, int x, int y, int z) { reads++; return entities; }
        @Override public boolean place(Object world, int x, int y, int z) {
            placed++; distance = (x - 8) * (x - 8) + (y + 0.5 - eye) * (y + 0.5 - eye) + (z - 8) * (z - 8); return placeOk;
        }
        @Override public boolean workbench(Object world, int x, int y, int z) { return matches; }
    }
}
