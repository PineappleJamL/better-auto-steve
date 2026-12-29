package org.betterautosteve.task;

/**
 * 单个客户端协调器持有的全局任务所有权；只处理纯状态，不访问世界。
 * 暂停、未知及完成未释放均保留占有；本类不替代完整现场扫描与容量预检。
 */
public final class ActiveTaskRegistry {
    private TaskSession active;

    public TaskSession active() { return active; }

    public void acquire(TaskSession candidate, String currentWorldKey) {
        require(active == null, "已有活动任务，不能替换");
        require(candidate != null && candidate.state() == TaskSession.State.NEW, "只能领取未启动任务");
        require(candidate.worldKey.equals(currentWorldKey), "任务不属于当前世界");
        candidate.start();
        active = candidate;
    }

    /** 恢复对象只能领取所有权，不再次启动，也不继承旧的 READY 权限。 */
    public void attachRestored(TaskSession recovered, String currentWorldKey) {
        require(active == null, "已有活动任务，不能替换");
        require(recovered != null && recovered.worldKey.equals(currentWorldKey), "恢复任务不属于当前世界");
        require(recovered.state() == TaskSession.State.PRECHECK
                || recovered.state() == TaskSession.State.NEEDS_CONFIRMATION, "恢复任务必须等待新预检或核对");
        active = recovered;
    }

    /** null 表示退出世界；回到原世界也不会自动恢复。 */
    public void worldChanged(String currentWorldKey) {
        if (active == null || active.worldKey.equals(currentWorldKey)
                || active.state() == TaskSession.State.PAUSED || active.state() == TaskSession.State.COMPLETED) { return; }
        active.pause();
    }

    public void resume(String currentWorldKey) {
        require(active != null && active.worldKey.equals(currentWorldKey), "只能在原世界恢复活动任务");
        require(active.state() == TaskSession.State.PAUSED, "活动任务未暂停");
        // resume 增加代次并回到 PRECHECK，不将旧观察或未知 pending 转成成功。
        active.resume();
    }

    void releaseReadOnlyPrecheck(TaskSession expected) {
        require(active!=null&&active==expected&&active.state()==TaskSession.State.PRECHECK
                &&active.records().isEmpty()&&active.batch()==null&&active.pending()==null,"预检已有任务事实，不能直接释放");
        active=null;
    }

    public void release(TaskSession expected) {
        require(active != null && active == expected, "释放对象不是当前活动任务");
        require(active.state() == TaskSession.State.COMPLETED && active.pending() == null, "任务尚未安全完成");
        active = null;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) { throw new IllegalStateException(reason); }
    }
}
