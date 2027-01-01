package org.betterautosteve;

import org.betterautosteve.client.SnapshotClient;
import org.betterautosteve.client.ScreenNotice;
import org.betterautosteve.client.DevActions;
import org.betterautosteve.client.TaskRuntimeHost;
import org.betterautosteve.client.ConfigurationClient;
import org.betterautosteve.client.OriginalTreeReview;
import org.betterautosteve.client.RecipeCompatibilityScanClient;
import org.betterautosteve.dev.DevFileBridge;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.Mod.EventHandler;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import org.apache.logging.log4j.Logger;
import net.minecraftforge.common.MinecraftForge;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.client.RemoteProtocolClient;

@Mod(modid = "betterautosteve", name = "Better Auto Steve",
        version = "0.1.2", acceptedMinecraftVersions = "[1.7.10]",
        acceptableRemoteVersions = "*", dependencies = "after:NotEnoughItems")
public final class BetterAutoSteveMod {
    public static final String SUPPORTED_NEI = "2.8.175-GTNH";
    private Logger log;
    private Path directory;
    private TaskRuntimeHost runtimeHost;
    private ConfigurationClient configurationClient;
    private RecipeCompatibilityScanClient recipeCompatibilityScan;

    @EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        log = event.getModLog();
        try{org.betterautosteve.network.TreeInventorySync.initialize();}
        catch(RuntimeException|LinkageError error){log.warn("合成树背包同步不可用，保留原生点击保护",error);}
        directory = event.getModConfigurationDirectory().toPath().resolve("gtnhwalking").resolve("snapshots");
        try {
            RemoteProtocol.initialize();
            if(event.getSide().isServer()){org.betterautosteve.network.RemoteStockServer.initialize();}
            else{RemoteProtocolClient.initialize();}
        } catch (RuntimeException | LinkageError error) {
            log.warn("双端协议不可用，联机任务已禁用，单人模式保留", error);
        }
    }

    @EventHandler
    public void init(FMLInitializationEvent event) {
        if (!event.getSide().isClient()) { return; }
        ModContainer nei = Loader.instance().getIndexedModList().get("NotEnoughItems");
        String unavailableReason = null;
        if (nei == null || !SUPPORTED_NEI.equals(nei.getVersion())) {
            unavailableReason = "诊断接口未启用：需要 NEI " + SUPPORTED_NEI + "，当前为 "
                    + (nei == null ? "未安装" : nei.getVersion()) + "。请查看日志与兼容性报告。";
            log.warn("Better Auto Steve诊断接口未启用：需要 NEI {}，实际为 {}。", SUPPORTED_NEI,
                    nei == null ? "未安装" : nei.getVersion());
        }
        try {
            MinecraftForge.EVENT_BUS.register(new ScreenNotice());
            SnapshotClient snapshotClient = new SnapshotClient(directory, log, unavailableReason);
            FMLCommonHandler.instance().bus().register(snapshotClient);
            if (unavailableReason == null) {
                enableClientRuntime(snapshotClient);
                log.info("Better Auto Steve已加载。当前合成树可导出到：{}", directory);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            // 诊断插件接口不匹配时停用自身，避免影响整合包启动。
            log.error("Better Auto Steve客户端接口不兼容，诊断功能已停用。", error);
        }
    }

    private boolean enableClientRuntime(SnapshotClient snapshotClient) {
        try {
            Path instance = directory.toAbsolutePath().getParent().getParent().getParent().toRealPath();
            final DevFileBridge bridge = developmentBridgeAllowed(instance, Boolean.getBoolean("gtnhwalking.devBridge"))
                    ? new DevFileBridge(instance.resolve("dev-bridge")) : null;
            try {
                configureOriginalTreeReview(instance);
                recipeCompatibilityScan = new RecipeCompatibilityScanClient(instance, log);
                FMLCommonHandler.instance().bus().register(recipeCompatibilityScan);
                try { recipeCompatibilityScan.registerCommand(); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    log.error("配方扫描聊天命令注册失败", error);
                }
                runtimeHost = new TaskRuntimeHost(instance);
                FMLCommonHandler.instance().bus().register(runtimeHost);
                try {
                    configurationClient=new ConfigurationClient(runtimeHost,instance,log);
                    FMLCommonHandler.instance().bus().register(configurationClient);
                    MinecraftForge.EVENT_BUS.register(configurationClient);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    runtimeHost.stopForMissingFeedback();
                    ScreenNotice.alert("任务反馈界面未启用，自动执行已停用。请检查游戏日志。");
                    log.warn("任务反馈界面未启用，自动执行已停用。",error);
                }
                // 测试桥调用Mod唯一产品协调器，不创建第二套夹具执行器。
                if (bridge != null) {
                    FMLCommonHandler.instance().bus().register(new DevActions(bridge, instance, log, snapshotClient, runtimeHost));
                }
                Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
                    @Override public void run() { if(bridge!=null){bridge.close();} if(configurationClient!=null){configurationClient.close();} if (runtimeHost != null) { runtimeHost.close(); } }
                }, "betterautosteve-client-runtime-shutdown"));
                log.info("单人世界配置与执行入口已初始化；测试桥：{}。", bridge == null ? "关闭" : instance.resolve("dev-bridge"));
                return true;
            } catch (RuntimeException | LinkageError error) {
                if (bridge != null) { bridge.close(); }
                throw error;
            }
        } catch (IOException | RuntimeException | LinkageError error) {
            log.error("配置与执行入口无法启用，常规诊断功能不受影响。", error);
            return false;
        }
    }

    private void configureOriginalTreeReview(Path instance){
        String bookmarkSha256=System.getProperty("gtnhwalking.originalTreeBookmarkSha256","");
        if(!bookmarkSha256.matches("[0-9A-F]{64}")||!developmentBridgeAllowed(instance,true)){return;}
        try{
            FMLCommonHandler.instance().bus().register(new OriginalTreeReview(directory.resolve("original-tree-review"),
                    instance.resolve("saves/NEI/global/bookmarks.ini"),log,bookmarkSha256));
        }catch(ReflectiveOperationException|RuntimeException|LinkageError failure){
            log.warn("无法启用隔离原树采集",failure);
        }
    }

    static boolean developmentBridgeAllowed(Path instance, boolean requested) {
        if (!requested || instance.getFileName() == null || !instance.getFileName().toString().startsWith("test-instance-")) {
            return false;
        }
        Path marker = instance.resolve(".gtnhwalking-test-instance");
        try {
            return Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) && Files.size(marker) <= 64
                    && "isolated-test-instance-v1".equals(new String(Files.readAllBytes(marker), StandardCharsets.UTF_8).trim());
        } catch (IOException error) {
            return false;
        }
    }
}
