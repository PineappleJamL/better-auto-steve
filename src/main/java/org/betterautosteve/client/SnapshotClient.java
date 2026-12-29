package org.betterautosteve.client;

import org.betterautosteve.BetterAutoSteveMod;
import org.betterautosteve.nei.NeiSnapshotReader;
import org.betterautosteve.snapshot.SnapshotFiles;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.logging.log4j.Logger;

/** 仅响应用户主动导出；不扫描世界、不控制玩家、不写入库存。 */
public final class SnapshotClient {
    final ClientAccess client = new ClientAccess();
    private final Path directory;
    private final Logger log;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicReference<ExportNotice> result = new AtomicReference<ExportNotice>();
    private final ThreadPoolExecutor writer;
    private boolean wasDown;
    private boolean disabled;
    private WeakReference<Object> sessionWorld = new WeakReference<Object>(null);
    private long sessionId;
    private boolean guided;
    private int hintCountdown;
    private String disabledReason;
    private int noticeAttempts = 3;
    private boolean exportQueued;

    public SnapshotClient(Path directory, Logger log, String unavailableReason) throws ReflectiveOperationException {
        this.directory = directory;
        this.log = log;
        disabledReason = unavailableReason;
        disabled = unavailableReason != null;
        writer = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(1), new ThreadFactory() {
                    @Override public Thread newThread(Runnable task) {
                        Thread thread = new Thread(task, "betterautosteve-snapshot-writer");
                        thread.setDaemon(true);
                        return thread;
                    }
                }, new ThreadPoolExecutor.AbortPolicy());
        writer.allowCoreThreadTimeOut(true);
        if (unavailableReason == null) {
            client.observeNeiKeys(new Runnable() {
                @Override public void run() { exportQueued = true; }
            });
        }
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) { return; }
        try {
            if (disabled) { notifyDisabled(); return; }
            ExportNotice completed = result.get();
            if (completed != null && client.currentPlayer() != null && ScreenNotice.available()) {
                String prefix = completed.session == updateSession() ? "" : "之前世界的导出结果，未用于当前世界。";
                if (client.notice(prefix + String.join(" ", completed.lines))) { result.compareAndSet(completed, null); }
            }
            if (--hintCountdown <= 0) {
                hintCountdown = 20;
                updateSession();
                if (completed == null && sessionWorld.get() != null && !guided && ScreenNotice.available()) {
                    guided = client.notice("打开NEI合成树，点击“配置合成树”设置所需步骤；完成会保存配置。"
                            + "树旁“开始自动任务”先核现有物资，只执行已配置范围；配置与诊断导出不会启动任务。");
                }
            }
            boolean down = client.mouseBinding() && client.keyDown();
            boolean pressed = down && !wasDown;
            wasDown = down;
            if (pressed || exportQueued) {
                exportQueued = false;
                exportCurrentTree();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            disabled = true;
            disabledReason = "诊断接口异常，功能已停用；未启动物流。请查看游戏日志与兼容性报告。";
            sessionWorld.clear();
            hintCountdown = 0;
            writer.shutdown();
            log.error("Better Auto Steve诊断接口发生异常，已停用自身以保持游戏运行。", error);
            try { notifyDisabled(); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError notificationError) {
                log.warn("诊断停用提示暂时无法显示，请查看上述错误。", notificationError);
                noticeAttempts = 0;
            }
        }
    }

    private long updateSession() throws IllegalAccessException {
        Object currentWorld = client.currentWorld();
        if (currentWorld != sessionWorld.get()) {
            sessionWorld = new WeakReference<Object>(currentWorld);
            sessionId++;
            guided = false;
        }
        return sessionId;
    }

    private static final class ExportNotice {
        private final long session;
        private final String[] lines;

        ExportNotice(long session, String... lines) { this.session = session; this.lines = lines; }
    }

    private void notifyDisabled() throws ReflectiveOperationException {
        if (noticeAttempts <= 0 || --hintCountdown > 0) { return; }
        hintCountdown = 20;
        if (client.currentPlayer() != null) {
            ScreenNotice.alert(disabledReason);
            noticeAttempts = 0;
        }
    }

    private void exportCurrentTree() throws ReflectiveOperationException {
        Object screen = client.currentScreen();
        if (!isTreeScreen(screen)) {
            client.notice("请先打开要导出的 NEI 合成树；未读取其他书签组。");
            return;
        }
        if (!client.isSingleplayer()) {
            client.notice("此技术验证版仅在单人世界导出诊断快照。");
            return;
        }
        if (result.get() != null) {
            client.notice("上一份导出结果等待显示，显示后可再次导出。");
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            client.notice("正在导出，请稍候。");
            return;
        }
        try {
            final long requestSession = updateSession();
            client.notice("正在读取当前合成树。导出后在屏幕查看结果；不会启动物流。");
            long started = System.nanoTime();
            final Map<String, Object> snapshot = new NeiSnapshotReader().capture(screen);
            final long captureNanos = System.nanoTime() - started;
            snapshot.put("modVersion", "0.1.0-probe");
            snapshot.put("neiVersion", BetterAutoSteveMod.SUPPORTED_NEI);
            snapshot.put("javaVersion", System.getProperty("java.version"));
            snapshot.put("executable", false);
            snapshot.put("captureNanos", captureNanos);
            final int nodes = ((List<?>) snapshot.get("nodes")).size();
            final String summary = String.valueOf(snapshot.get("rootSummary"));
            final boolean usesStock = Boolean.TRUE.equals(snapshot.get("useInventorySnapshot"));
            // capture 已将对象转为纯数据；后台线程不持有或访问 NEI/世界对象。
            writer.execute(new Runnable() {
                @Override public void run() {
                    try {
                        long writeStarted = System.nanoTime();
                        Path file = SnapshotFiles.write(directory, snapshot, SnapshotFiles.MAX_BYTES);
                        long writeNanos = System.nanoTime() - writeStarted;
                        result.set(new ExportNotice(requestSession,
                            "诊断快照已保存：" + nodes + " 个节点；文件 " + file.getFileName() + "。",
                            "根节点诊断信息：" + summary + "。",
                            "NEI库存快照：" + (usesStock ? "已启用，需防止重复抵扣" : "未启用")
                                    + "；流体量和容器件数分别记录。仅诊断，配方适配待验证，尚未启动物流。"
                        ));
                        log.info("合成树诊断快照：{}；nodes={}；capture={}ms；write={}ms", file,
                                nodes, captureNanos / 1000000.0, writeNanos / 1000000.0);
                    } catch (Exception error) {
                        log.error("合成树诊断快照写入失败。", error);
                        result.set(new ExportNotice(requestSession, "快照保存失败，未生成执行任务；详情见游戏日志。"));
                    } finally { busy.set(false); }
                }
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            busy.set(false);
            log.error("当前合成树诊断读取失败，未生成执行任务。", error);
            client.notice("无法读取当前树，可能为接口不兼容、数据未就绪或超过处理上限；"
                    + "未生成执行任务。详情见游戏日志。");
        }
    }

    private static boolean isTreeScreen(Object screen) {
        Class<?> type = screen == null ? null : screen.getClass();
        for (int depth = 0; type != null && depth < 32; depth++, type = type.getSuperclass()) {
            if ("codechicken.nei.bookmark.tree.GuiCraftingTree".equals(type.getName())) { return true; }
        }
        return false;
    }
}
