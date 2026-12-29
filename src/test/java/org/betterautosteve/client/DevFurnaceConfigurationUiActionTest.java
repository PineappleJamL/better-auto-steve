package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Map;

public final class DevFurnaceConfigurationUiActionTest {
    private static int checks;
    private DevFurnaceConfigurationUiActionTest() { }

    public static void main(String[] args) throws Exception {
        Fake furnace = new Fake(DevFurnaceConfigurationUiAction.Target.FURNACE);
        Map<String, Object> result = DevFurnaceConfigurationUiAction.run(furnace.role, furnace);
        check(furnace.rotations == 1 && furnace.picks == 1 && furnace.marks == 1, "单次旋转、真实射线及产品标记，无循环或重试");
        check(furnace.yaw == 90.0f && furnace.pitch == 0.0f, "仅配置镜头转向固定炉中心");
        check(Boolean.TRUE.equals(result.get("marked")) && result.get("target").equals("FURNACE"), "输出仅真实完成路径的纯结果");
        check(result.get("hit").equals(Arrays.asList(0, 25, 4, 425, 5)), "保留真实命中面，不改为动作面");
        check(furnace.playerYaw == 12.0f && furnace.playerPitch == 4.0f, "真实玩家视角不变");
        immutable(result);
        Fake chest = new Fake(DevFurnaceConfigurationUiAction.Target.CHEST);
        chest.eye = new double[] {25.5, 6.5, 424.5};
        DevFurnaceConfigurationUiAction.run(chest.role, chest);
        check(chest.pitch == 90.0f && chest.marks == 1, "正上方箱体只转配置镜头，不移动实体");
        Fake mismatch = new Fake(DevFurnaceConfigurationUiAction.Target.CHEST);
        reject(DevFurnaceConfigurationUiAction.Target.FURNACE, mismatch);
        check(mismatch.rotations == 0, "用途不符不写镜头");
        reject(null, new Fake(DevFurnaceConfigurationUiAction.Target.CHEST));
        reject(null, null);
        reject(DevFurnaceConfigurationUiAction.Target.FURNACE, null);
        Fake missingContext = new Fake(DevFurnaceConfigurationUiAction.Target.FURNACE); missingContext.nullContext = true; reject(missingContext.role, missingContext);
        for (String invalid : new String[] {"instance", "world", "world-object", "worldKey", "episode", "token", "snapshot", "dimension", "revision", "ready", "player", "camera", "lease", "server", "same-camera", "yaw", "pitch"}) {
            Fake fake = new Fake(DevFurnaceConfigurationUiAction.Target.FURNACE); fake.invalid = invalid;
            reject(fake.role, fake); check(fake.rotations == 0 && fake.picks == 0 && fake.marks == 0, "边界失败零后续动作:" + invalid);
        }
        for (double[] eye : new double[][] {null, {}, {1, 2}, {Double.NaN, 4, 425}, {28.5, Double.POSITIVE_INFINITY, 425}, {25.5, 4.5, 425.5}, {100, 4.5, 425.5}}) {
            Fake fake = new Fake(DevFurnaceConfigurationUiAction.Target.FURNACE); fake.eye = eye;
            reject(fake.role, fake); check(fake.rotations == 0 && fake.marks == 0, "位置未知或超射线界限不动作");
        }
        for (int[] hit : new int[][] {null, {}, {0,25,4,425}, {1,25,4,425,5}, {0,24,4,425,5}, {0,25,3,425,5}, {0,25,4,424,5}, {0,25,4,425,-1}, {0,25,4,425,6}}) {
            Fake fake = new Fake(DevFurnaceConfigurationUiAction.Target.FURNACE); fake.hit = hit;
            reject(fake.role, fake); check(fake.rotations == 1 && fake.picks == 1 && fake.marks == 0, "真实射线不命中唯一目标则不标记");
        }
        for (int phase = 1; phase <= 4; phase++) {
            for (String change : new String[] {"world-object", "player-object", "server-object", "camera-object", "lease-object", "token-change", "episode-change", "snapshot-change", "revision-change", "ready-change", "yaw-change", "pitch-change", "role-change"}) {
                Fake fake = new Fake(DevFurnaceConfigurationUiAction.Target.FURNACE); fake.changeAt = phase; fake.change = change;
                if (phase == 4 && change.equals("ready-change")) {
                    check(Boolean.TRUE.equals(DevFurnaceConfigurationUiAction.run(fake.role, fake).get("marked")), "正常标记后允许退出WORLD阶段");
                } else {
                    reject(fake.role, fake); check(fake.marks == (phase == 4 ? 1 : 0) && fake.rotations <= 1 && fake.picks <= 1, "回调后身份变化不谎报成功或重试:" + phase + ":" + change);
                }
            }
        }
        for (String fail : new String[] {"eye", "rotate", "pick", "mark"}) {
            Fake fake = new Fake(DevFurnaceConfigurationUiAction.Target.FURNACE); fake.fail = fail;
            reject(fake.role, fake); check(fake.rotations <= 1 && fake.picks <= 1 && fake.marks <= 1, "异常不重放:" + fail);
        }
        Fake modifiedHit = new Fake(DevFurnaceConfigurationUiAction.Target.FURNACE); modifiedHit.modifyExpectedHit = true;
        check(DevFurnaceConfigurationUiAction.run(modifiedHit.role, modifiedHit).get("hit").equals(Arrays.asList(0,25,4,425,5)), "产品回调收到独立命中副本");
        Fake modifiedSource = new Fake(DevFurnaceConfigurationUiAction.Target.FURNACE); modifiedSource.modifySourceHit = true;
        check(DevFurnaceConfigurationUiAction.run(modifiedSource.role, modifiedSource).get("hit").equals(Arrays.asList(0,25,4,425,5)), "结果不暴露原生回调数组");
        System.out.println("DevFurnaceConfigurationUiActionTest: " + checks + " checks passed");
    }

    @SuppressWarnings("unchecked")
    private static void immutable(Map<String, Object> result) {
        try { result.put("marked", false); throw new AssertionError("结果可变"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { ((java.util.List<Integer>) result.get("hit")).clear(); throw new AssertionError("命中可变"); }
        catch (UnsupportedOperationException expected) { checks++; }
    }
    private static void reject(DevFurnaceConfigurationUiAction.Target target, Fake fake) throws Exception {
        try { DevFurnaceConfigurationUiAction.run(target, fake); throw new AssertionError("辅助接受未知或变化边界"); }
        catch (IllegalStateException expected) { checks++; }
    }
    private static void check(boolean value, String message) { if (!value) { throw new AssertionError(message); } checks++; }

    private static final class Fake implements DevFurnaceConfigurationUiAction.Ports {
        Object world = new Object(), player = new Object(), server = new Object(), camera = new Object(), lease = new Object();
        DevFurnaceConfigurationUiAction.Target role;
        float playerYaw = 12.0f, playerPitch = 4.0f, yaw, pitch;
        String invalid = "", change = "", fail = "";
        int rotations, picks, marks, completed, changeAt;
        double[] eye = {28.5, 4.5, 425.5};
        int[] hit;
        boolean modifyExpectedHit, modifySourceHit, nullContext;
        Fake(DevFurnaceConfigurationUiAction.Target role) { this.role = role; hit = new int[] {0,25,4,role == DevFurnaceConfigurationUiAction.Target.CHEST ? 424 : 425,5}; }
        @Override public DevFurnaceConfigurationUiAction.Context context() {
            if (nullContext) { return null; }
            boolean changed = changeAt > 0 && completed >= changeAt;
            return new DevFurnaceConfigurationUiAction.Context(
                    invalid.equals("world-object") ? null : changed && change.equals("world-object") ? new Object() : world,
                    invalid.equals("player") ? null : changed && change.equals("player-object") ? new Object() : player,
                    invalid.equals("server") ? null : changed && change.equals("server-object") ? new Object() : server,
                    invalid.equals("camera") ? null : invalid.equals("same-camera") ? player : changed && change.equals("camera-object") ? new Object() : camera,
                    invalid.equals("lease") ? null : changed && change.equals("lease-object") ? new Object() : lease,
                    invalid.equals("instance") ? "test-instance-other" : "test-instance-4580fd3b", invalid.equals("world") ? "other" : "WalkingFurnace",
                    invalid.equals("worldKey") ? "" : "stable-world", invalid.equals("episode") ? "" : changed && change.equals("episode-change") ? "new-episode" : "episode",
                    invalid.equals("token") ? "" : changed && change.equals("token-change") ? "new-token" : "token",
                    invalid.equals("snapshot") ? "" : changed && change.equals("snapshot-change") ? "new-snapshot" : "snapshot",
                    invalid.equals("dimension") ? 1 : 0, invalid.equals("revision") ? -1 : changed && change.equals("revision-change") ? 2 : 1,
                    changed && change.equals("role-change") ? DevFurnaceConfigurationUiAction.Target.CHEST : role,
                    !invalid.equals("ready") && !(changed && change.equals("ready-change")),
                    invalid.equals("yaw") ? Float.NaN : changed && change.equals("yaw-change") ? 13.0f : playerYaw,
                    invalid.equals("pitch") ? Float.POSITIVE_INFINITY : changed && change.equals("pitch-change") ? 5.0f : playerPitch);
        }
        @Override public double[] cameraEye(Object expectedCamera) { check(expectedCamera == camera, "眼位读取仅当前镜头"); after("eye"); return eye; }
        @Override public void rotateCamera(Object expectedCamera, float yaw, float pitch) { check(expectedCamera == camera, "旋转仅当前镜头"); rotations++; this.yaw = yaw; this.pitch = pitch; after("rotate"); }
        @Override public int[] pick() { picks++; after("pick"); return hit; }
        @Override public void mark(int[] expectedHit) {
            marks++; check(Arrays.equals(expectedHit, hit), "传入真实射线结果给产品二次核对");
            if (modifyExpectedHit) { expectedHit[1] = -100; }
            if (modifySourceHit) { hit[1] = -100; }
            after("mark");
        }
        private void after(String phase) { completed++; if (fail.equals(phase)) { throw new IllegalStateException("原生路径失败:" + phase); } }
    }
}
