package org.betterautosteve.client;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ChestOpenActionTest {
    private static int checks;
    private ChestOpenActionTest() {}
    public static void main(String[] args) throws Exception {
        Fake fake = new Fake(); ChestOpenAction action = new ChestOpenAction(fake);
        Map<String, Object> fixture = new LinkedHashMap<String, Object>();
        fixture.put("x", 1); fixture.put("y", 64); fixture.put("z", 1); fixture.put("dimension", 0);
        fixture.put("testFixture", true);
        Object player = new Object(); Object world = new Object(); Object minecraft = new Object();
        reject(action, null, world, minecraft, fixture, fake);
        fake.dimension = 1; reject(action, player, world, minecraft, fixture, fake); fake.dimension = 0;
        fake.exists = false; reject(action, player, world, minecraft, fixture, fake); fake.exists = true;
        fake.chest = false; reject(action, player, world, minecraft, fixture, fake); fake.chest = true;
        fake.held = true; reject(action, player, world, minecraft, fixture, fake); fake.held = false;
        fake.cursor = true; reject(action, player, world, minecraft, fixture, fake); fake.cursor = false;
        fake.otherContainer = true; reject(action, player, world, minecraft, fixture, fake); fake.otherContainer = false;
        fake.position = new double[] {99, 64, 0}; reject(action, player, world, minecraft, fixture, fake);
        fake.position = new double[] {0, 64, 0};
        fake.reach = 0.5; reject(action, player, world, minecraft, fixture, fake); fake.reach = 5;
        fake.obstructed = true; reject(action, player, world, minecraft, fixture, fake); fake.obstructed = false;
        fake.neighborMissing = true; reject(action, player, world, minecraft, fixture, fake); fake.neighborMissing = false;
        fixture.put("x", 0); reject(action, player, world, minecraft, fixture, fake); fixture.put("x", 1);
        fixture.put("z", 15); reject(action, player, world, minecraft, fixture, fake); fixture.put("z", 1);
        Map<String, Object> result = action.open(player, world, minecraft, fixture);
        check(fake.clicks == 1 && Boolean.TRUE.equals(result.get("openRequested")), "成功仅发送一次正常右键");
        check(Boolean.FALSE.equals(result.get("executable")) && !result.containsKey("opened"), "请求不是打开成功确认");
        check(fake.side == 4 && fake.hit == fake.rayHit, "使用真实raytrace的面和命中向量");
        System.out.println("ChestOpenActionTest: " + checks + " checks passed");
    }
    private static void reject(ChestOpenAction action, Object player, Object world, Object minecraft,
            Map<String, Object> fixture, Fake fake) throws Exception {
        int before = fake.clicks;
        try { action.open(player, world, minecraft, fixture); }
        catch (ReflectiveOperationException expected) { check(fake.clicks == before, "拒绝不产生右键"); return; }
        throw new AssertionError("不安全右键被接受");
    }
    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); } checks++;
    }
    private static final class Fake implements ChestOpenAction.Access {
        int dimension; boolean exists = true; boolean chest = true; boolean held; boolean cursor; boolean otherContainer;
        boolean obstructed; boolean neighborMissing; double[] position = {0, 64, 0}; double reach = 5; int clicks; int side; Object hit;
        final Object rayHit = new Object();
        @Override public int dimension(Object world) { return dimension; }
        @Override public boolean exists(Object world, int x, int y, int z) {
            return exists && !(neighborMissing && x == 2 && y == 64 && z == 1);
        }
        @Override public boolean chest(Object world, int x, int y, int z) { return chest; }
        @Override public boolean held(Object player) { return held; }
        @Override public boolean cursor(Object player) { return cursor; }
        @Override public boolean otherContainer(Object player) { return otherContainer; }
        @Override public double[] eyes(Object player) { return position; }
        @Override public double reach(Object minecraft) { return reach; }
        @Override public ChestOpenAction.Hit trace(Object world, double[] eyes, double[] center) {
            return new ChestOpenAction.Hit(obstructed ? 99 : 1, 64, 1, 4, rayHit);
        }
        @Override public boolean click(Object player, Object world, Object minecraft, int x, int y, int z,
                ChestOpenAction.Hit hit) { clicks++; side = hit.side; this.hit = hit.vector; return true; }
    }
}
