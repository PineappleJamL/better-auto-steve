package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 唯一熔炉检查点的有界镜头辅助；不传入任意坐标，不创建库存绑定或任务。 */
final class DevFurnaceConfigurationUiAction {
    enum Target {
        CHEST(25, 4, 424), FURNACE(25, 4, 425);
        final int x, y, z;
        Target(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
    }

    interface Ports {
        Context context() throws Exception;
        double[] cameraEye(Object expectedCamera) throws Exception;
        void rotateCamera(Object expectedCamera, float yaw, float pitch) throws Exception;
        int[] pick() throws Exception;
        /** 产品入口须再次真实pick并逐项匹配；未接受标记时抛异常，不得静默成功。 */
        void mark(int[] expectedHit) throws Exception;
    }

    /** 每次回调后重新取得当下身份；ready由产品租约、树阶段和Host空闲门共同决定。 */
    static final class Context {
        final Object world, player, server, camera, lease;
        final String instanceName, worldName, worldKey, episode, token, snapshotId;
        final int dimension;
        final long revision;
        final Target roleTarget;
        final boolean ready;
        final float playerYaw, playerPitch;
        Context(Object world, Object player, Object server, Object camera, Object lease,
                String instanceName, String worldName, String worldKey, String episode, String token,
                String snapshotId, int dimension, long revision, Target roleTarget, boolean ready,
                float playerYaw, float playerPitch) {
            this.world = world; this.player = player; this.server = server; this.camera = camera; this.lease = lease;
            this.instanceName = instanceName; this.worldName = worldName; this.worldKey = worldKey;
            this.episode = episode; this.token = token; this.snapshotId = snapshotId;
            this.dimension = dimension; this.revision = revision; this.roleTarget = roleTarget; this.ready = ready;
            this.playerYaw = playerYaw; this.playerPitch = playerPitch;
        }
    }

    private DevFurnaceConfigurationUiAction() { }

    static Map<String, Object> run(Target target, Ports ports) throws Exception {
        if (target == null || ports == null) { throw rejected(); }
        Context before = ports.context();
        require(before, target, true);
        double[] observedEye = ports.cameraEye(before.camera);
        double[] eye = observedEye == null ? null : observedEye.clone();
        same(before, ports.context(), target);
        if (eye == null || eye.length != 3 || !Double.isFinite(eye[0]) || !Double.isFinite(eye[1])
                || !Double.isFinite(eye[2]) || Math.abs(eye[0]) > 29999984 || Math.abs(eye[2]) > 29999984
                || eye[1] < 0 || eye[1] >= 256) { throw rejected(); }
        double dx = target.x + 0.5 - eye[0], dy = target.y + 0.5 - eye[1], dz = target.z + 0.5 - eye[2];
        double distanceSquared = dx * dx + dy * dy + dz * dz;
        if (distanceSquared < 1.0e-8 || distanceSquared > 16.0 * 16.0) { throw rejected(); }
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        // 仅独占配置镜头转向，既不移动实体，也不写真实玩家视角或模拟命中。
        ports.rotateCamera(before.camera, yaw, pitch);
        same(before, ports.context(), target);
        int[] observedHit = ports.pick();
        int[] hit = observedHit == null ? null : observedHit.clone();
        same(before, ports.context(), target);
        if (hit == null || hit.length != 5 || hit[0] != 0 || hit[1] != target.x || hit[2] != target.y
                || hit[3] != target.z || hit[4] < 0 || hit[4] > 5) { throw rejected(); }
        // 不以开发辅助的射线代替产品确认；产品mark再读取一次并精确匹配同命中。
        ports.mark(hit.clone());
        // 标记会正常离开WORLD阶段，但不能因此漏核真实身份和玩家视角的末尾变化。
        same(before, ports.context(), target, false);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("target", target.name()); result.put("marked", true);
        result.put("hit", Collections.unmodifiableList(Arrays.asList(hit[0], hit[1], hit[2], hit[3], hit[4])));
        result.put("cameraYaw", yaw); result.put("cameraPitch", pitch);
        return Collections.unmodifiableMap(result);
    }

    private static void require(Context value, Target target, boolean requireReady) {
        if (value == null || value.world == null || value.player == null || value.server == null || value.camera == null
                || value.lease == null || value.camera == value.player || requireReady && !value.ready || value.roleTarget != target
                || !"test-instance-4580fd3b".equals(value.instanceName) || !"WalkingFurnace".equals(value.worldName)
                || value.dimension != 0 || value.revision < 0 || !text(value.worldKey) || !text(value.episode)
                || !text(value.token) || !text(value.snapshotId) || !Float.isFinite(value.playerYaw)
                || !Float.isFinite(value.playerPitch)) { throw rejected(); }
    }

    private static void same(Context before, Context now, Target target) {
        same(before, now, target, true);
    }

    private static void same(Context before, Context now, Target target, boolean requireReady) {
        require(now, target, requireReady);
        if (now.world != before.world || now.player != before.player || now.server != before.server
                || now.camera != before.camera || now.lease != before.lease || !now.worldKey.equals(before.worldKey)
                || !now.episode.equals(before.episode) || !now.token.equals(before.token)
                || !now.snapshotId.equals(before.snapshotId) || now.revision != before.revision
                || Float.floatToIntBits(now.playerYaw) != Float.floatToIntBits(before.playerYaw)
                || Float.floatToIntBits(now.playerPitch) != Float.floatToIntBits(before.playerPitch)) { throw rejected(); }
    }

    private static boolean text(String value) { return value != null && !value.isEmpty() && value.length() <= 65536; }
    private static IllegalStateException rejected() { return new IllegalStateException("固定熔炉配置点选条件未知、身份已变化或真实射线未命中；未重试"); }
}
