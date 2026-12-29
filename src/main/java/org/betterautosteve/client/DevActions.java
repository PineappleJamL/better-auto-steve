package org.betterautosteve.client;

import org.betterautosteve.dev.DevFileBridge;
import org.betterautosteve.dev.DevChestFixture;
import org.betterautosteve.dev.DevRuntimeMaterialFixture;
import org.betterautosteve.dev.DevWorkbenchFixture;
import org.betterautosteve.dev.DevSerialWorkbenchFixture;
import org.betterautosteve.dev.DevEmptyFurnaceFixture;
import org.betterautosteve.dev.DevFurnaceMaterialFixture;
import org.betterautosteve.dev.DevFurnaceChainFixture;
import org.betterautosteve.dev.DevGtSteamFixture;
import org.betterautosteve.dev.DevGenericStorageFixture;
import org.betterautosteve.dev.DevFluidLogisticsFixture;
import org.betterautosteve.dev.DevWalkingFixture;
import org.betterautosteve.inventory.OpenChestReader;
import org.betterautosteve.nei.NeiSnapshotReader;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskSession;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URLDecoder;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.logging.log4j.Logger;

/** 隔离测试专用的固定动作，不执行任意反射、脚本或游戏命令。 */
public final class DevActions {
    private final ClientAccess client;
    private final DevFileBridge bridge;
    private final Path instance;
    private final Logger log;
    private final TaskRuntimeHost runtimeHost;
    private final DevRuntimeMaterialFixture runtimeMaterials = new DevRuntimeMaterialFixture();
    private final DevWorkbenchFixture workbenchFixture = new DevWorkbenchFixture();
    private final DevSerialWorkbenchFixture serialWorkbenchFixture = new DevSerialWorkbenchFixture();
    private final DevEmptyFurnaceFixture emptyFurnaceFixture = new DevEmptyFurnaceFixture();
    private final DevFurnaceMaterialFixture furnaceMaterialFixture = new DevFurnaceMaterialFixture();
    private final DevFurnaceChainFixture furnaceChainFixture = new DevFurnaceChainFixture();
    private final DevGtSteamFixture gtSteamFixture = new DevGtSteamFixture();
    private final DevGenericStorageFixture genericStorageFixture = new DevGenericStorageFixture();
    private final DevFluidLogisticsFixture fluidLogisticsFixture = new DevFluidLogisticsFixture();
    private final DevFluidTreeChoiceAction fluidTreeChoice = new DevFluidTreeChoiceAction();
    private final DevNeiRecipeTreeAction nativeRecipeTree = new DevNeiRecipeTreeAction();
    private final DevWalkingFixture walkingFixture = new DevWalkingFixture();
    private final AtomicReference<PeacefulRequest> peaceful = new AtomicReference<PeacefulRequest>();
    private final AtomicReference<ServerObservation> serverObservation = new AtomicReference<ServerObservation>();
    private final AtomicReference<FixturePosition> fixture = new AtomicReference<FixturePosition>();
    private final AtomicReference<ChainFixturePosition> chainFixturePosition=new AtomicReference<ChainFixturePosition>();
    private final AtomicReference<ChainFixturePosition> gtSteamFixturePosition=new AtomicReference<ChainFixturePosition>();
    private final AtomicReference<GenericFixturePosition> genericFixturePosition=new AtomicReference<GenericFixturePosition>();
    private final AtomicReference<FluidFixturePosition> fluidFixturePosition=new AtomicReference<FluidFixturePosition>();
    private Object observationServer;
    private String observationWorldKey;
    private final AtomicLong clientSession = new AtomicLong();
    private WeakReference<Object> observedWorld = new WeakReference<Object>(null);
    private WeakReference<Object> observedPlayer = new WeakReference<Object>(null);
    private volatile Map<String, Object> lastTransferFacts = Collections.emptyMap();
    private volatile FixtureTransferAction unresolvedTransfer;
    private volatile boolean transferNeedsRescan;

    public DevActions(DevFileBridge bridge, Path instance, Logger log, SnapshotClient snapshotClient, TaskRuntimeHost runtimeHost) {
        this.bridge = bridge;
        this.instance = instance;
        this.log = log;
        this.client = snapshotClient.client;
        this.runtimeHost = runtimeHost;
    }

    @SubscribeEvent
    public void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) { return; }
        updateClientSession();
        PeacefulRequest waiting = peaceful.get();
        if (waiting != null && (clientWorldMissing() || System.nanoTime() - waiting.started > 5000000000L)
                && peaceful.compareAndSet(waiting, null)) {
            bridge.fail(waiting.request, "PEACEFUL_UNCONFIRMED", "服务端暂停、世界已关闭或响应超时；未确认世界难度");
        }
        ServerObservation observing = serverObservation.get();
        if (observing != null && (clientWorldMissing() || System.nanoTime() - observing.started > 5000000000L)
                && serverObservation.compareAndSet(observing, null)) {
            bridge.fail(observing.request, "SERVER_OBSERVATION_EXPIRED", "服务端未确认；没有重放请求，请重扫状态");
        }
        DevFileBridge.Request request = bridge.poll();
        if (request == null) { return; }
        try {
            validateArguments(request);
            Map<String, Object> response;
            if ("status".equals(request.action)) {
                response = status();
            } else if ("open_world".equals(request.action)) {
                response = openWorld();
            } else if ("create_workbench_world".equals(request.action)) {
                response = createTestWorld("WalkingWorkbench");
            } else if ("create_furnace_world".equals(request.action)) {
                response = createTestWorld("WalkingFurnace");
            } else if ("create_gt_steam_world".equals(request.action)) {
                if(!org.betterautosteve.dev.DevGtSteamFixtureBoundary.freshInstanceName(instance.getFileName().toString())){throw new IllegalStateException("GT建世界只允许明确标记的新空实例，1ec60873已封存");}
                response = createTestWorld("WalkingGtSteam");
            } else if ("create_generic_storage_world".equals(request.action)) {
                response=createTestWorld("WalkingGenericStorage");
            } else {
                if (client.currentWorld() == null || !client.isSingleplayer()) {
                    throw new IllegalStateException("需要已加载的隔离单人世界");
                }
                if ("hud_scale_small".equals(request.action) || "hud_scale_normal".equals(request.action) || "hud_scale_large".equals(request.action)) {
                    setHudScale("hud_scale_small".equals(request.action)?1:"hud_scale_normal".equals(request.action)?2:3);
                    response = status();
                } else if ("nei_search".equals(request.action)||"nei_open_furnace_recipe".equals(request.action)||"nei_open_gt_recipe".equals(request.action)) {
                    response=neiTool(request);
                } else if ("select_fluid_tree_flour".equals(request.action)) {
                    response=selectFluidTreeFlour();
                } else if ("list_groups".equals(request.action)) {
                    response = groups();
                } else if ("open_tree".equals(request.action)) {
                    openTree(request.args.get("groupId").getAsInt());
                    response = status();
                } else if ("capture_tree".equals(request.action)) {
                    response = new NeiSnapshotReader().capture(client.currentScreen());
                } else if ("scan_inventory".equals(request.action)) {
                    response = new PlayerInventoryReader().capture(client.currentPlayer());
                } else if ("preview_plan".equals(request.action)) {
                    response = previewPlan();
                } else if ("aim_furnace_configuration_chest".equals(request.action) || "aim_furnace_configuration_furnace".equals(request.action)) {
                    response=ConfigurationClient.devAimFurnaceConfiguration(instance,"aim_furnace_configuration_chest".equals(request.action)
                            ?DevFurnaceConfigurationUiAction.Target.CHEST:DevFurnaceConfigurationUiAction.Target.FURNACE);
                } else if("aim_furnace_chain_chest".equals(request.action)||"aim_furnace_chain_furnace".equals(request.action)){
                    ChainFixturePosition known=chainFixturePosition.get();
                    if(known==null||known.server!=integratedServer()||known.epoch!=clientSession.get()){
                        throw new IllegalStateException("本进程没有该真实新链设施，不读取文件猜测端点");
                    }
                    response=ConfigurationClient.devAimChainConfiguration(instance,"aim_furnace_chain_chest".equals(request.action)?known.chest:known.furnace);
                } else if("rotate_configuration_camera".equals(request.action)){
                    float[] rotation=DevConfigurationCameraRotationAction.arguments(request.args);
                    response=ConfigurationClient.devRotateConfigurationCamera(instance,rotation[0],rotation[1],()->
                            DevConfigurationCameraRotationAction.known(transferNeedsRescan,unresolvedTransfer));
                } else if(request.action.startsWith("aim_fluid_logistics_")){
                    FluidFixturePosition known=fluidFixturePosition.get();Object server=integratedServer();
                    if(known==null||known.server!=server||known.epoch!=clientSession.get()
                            ||!org.betterautosteve.dev.DevFluidLogisticsFixtureBoundary.freshInstanceName(instance.getFileName().toString())
                            ||!"WalkingGenericStorage".equals(method(server.getClass(),new Class<?>[0],"getFolderName","func_71270_I").invoke(server))){
                        throw new IllegalStateException("流体点选须本进程同server/epoch新设施缓存");
                    }
                    TaskConfiguration.Endpoint at="aim_fluid_logistics_source".equals(request.action)?known.source
                            :"aim_fluid_logistics_deposit".equals(request.action)?known.deposit
                            :"aim_fluid_logistics_tank".equals(request.action)?known.tank:known.station;
                    response=ConfigurationClient.devAimFluidConfiguration(instance,at);
                } else if("aim_gt_steam_chest".equals(request.action)||"aim_gt_steam_furnace".equals(request.action)){
                    ChainFixturePosition known=gtSteamFixturePosition.get();Object server=integratedServer();
                    String worldName=server==null?null:String.valueOf(method(server.getClass(),new Class<?>[0],"getFolderName","func_71270_I").invoke(server));
                    requireGtAimFixture(known==null?null:known.server,known==null?-1:known.epoch,server,clientSession.get(),instance.getFileName().toString(),worldName);
                    response=ConfigurationClient.devAimGtConfiguration(instance,"aim_gt_steam_chest".equals(request.action)?known.chest:known.furnace);
                } else if("aim_generic_storage_source".equals(request.action)||"aim_generic_storage_deposit".equals(request.action)||"aim_generic_storage_furnace".equals(request.action)){
                    GenericFixturePosition known=genericFixturePosition.get();Object server=integratedServer();
                    String worldName=server==null?null:String.valueOf(method(server.getClass(),new Class<?>[0],"getFolderName","func_71270_I").invoke(server));
                    requireGenericAimFixture(known==null?null:known.server,known==null?-1:known.epoch,server,clientSession.get(),instance.getFileName().toString(),worldName);
                    response=ConfigurationClient.devAimGenericStorageConfiguration(instance,"aim_generic_storage_source".equals(request.action)?known.source
                            :"aim_generic_storage_deposit".equals(request.action)?known.deposit:known.furnace);
                } else if ("preview_furnace_plan".equals(request.action)) {
                    response = DevFurnacePreviewAction.capture(new DevFurnacePreviewAction.Access() {
                        @Override public Object currentScreen() throws ReflectiveOperationException { return client.currentScreen(); }
                        @Override public Map<String, Object> capture(Object screen) throws ReflectiveOperationException {
                            return new NeiPlanAdapter().captureFurnacePreview(screen);
                        }
                    });
                } else if ("save_fluid_recipe_tree".equals(request.action)||"save_gt_steam_recipe_tree".equals(request.action)||"save_generic_storage_recipe_tree".equals(request.action)||"save_current_recipe_tree".equals(request.action) || "save_furnace_recipe_tree".equals(request.action)
                        || "save_furnace_chain_recipe_1".equals(request.action) || "save_furnace_chain_recipe_2".equals(request.action)
                        || "merge_furnace_chain_groups".equals(request.action)) {
                    boolean chain="save_furnace_chain_recipe_1".equals(request.action)||"save_furnace_chain_recipe_2".equals(request.action)
                            || "merge_furnace_chain_groups".equals(request.action);
                    if ("save_furnace_recipe_tree".equals(request.action)||chain) {
                        Object currentServer = integratedServer();
                        String expectedWorld=chain?"WalkingFurnaceChain":"WalkingFurnace";
                        if (currentServer == null || !expectedWorld.equals(method(currentServer.getClass(), new Class<?>[0],
                                "getFolderName", "func_71270_I").invoke(currentServer))) {
                            throw new IllegalStateException("熔炼选树只允许当前专用WalkingFurnace世界");
                        }
                    }
                    Map<String,Object> host = runtimeHost.snapshot();
                    Object state = host.get("runtime");
                    if (!"READY".equals(host.get("hostState")) || !(state instanceof Map<?,?>)
                            || !"IDLE".equals(((Map<?,?>)state).get("phase")) || ((Map<?,?>)state).get("taskId") != null
                            || Boolean.TRUE.equals(host.get("savedTaskPresent")) || Boolean.TRUE.equals(host.get("configuredStartPending"))
                            || host.get("configurationToken") != null) { throw new IllegalStateException("原生选树辅助仅允许专用新世界无任务状态"); }
                    if("save_fluid_recipe_tree".equals(request.action)){
                        if(!org.betterautosteve.dev.DevFluidLogisticsFixtureBoundary.freshInstanceName(instance.getFileName().toString())){throw new IllegalStateException("流体选树须唯一新实例");}
                        Object server=integratedServer(),world=client.currentWorld(),player=client.currentPlayer();long epoch=clientSession.get();
                        requireGenericTreeSession(server,world,player,epoch);
                        response=nativeRecipeTree.save(client.currentScreen());
                        requireGenericTreeSession(server,world,player,epoch);
                    }else response = "save_gt_steam_recipe_tree".equals(request.action)?saveGtSteamRecipeTree():"save_generic_storage_recipe_tree".equals(request.action)?saveGenericStorageRecipeTree():"merge_furnace_chain_groups".equals(request.action)?nativeRecipeTree.mergeChainFurnaceGroups(client.currentScreen())
                            :chain?nativeRecipeTree.saveChainFurnace(client.currentScreen(),"save_furnace_chain_recipe_1".equals(request.action)?1:2)
                            :"save_furnace_recipe_tree".equals(request.action)
                            ? nativeRecipeTree.saveFurnace(client.currentScreen()) : nativeRecipeTree.save(client.currentScreen());
                } else if (request.action.startsWith("runtime_")) {
                    response = runtimeCommand(request);
                } else if ("scan_open_container".equals(request.action) || "prepare_chest_fixture".equals(request.action)
                        || "prepare_walking_fixture".equals(request.action) || "prepare_takeover_walking_fixture".equals(request.action)
                        || "prepare_runtime_material_fixture".equals(request.action)
                        || "prepare_serial_workbench_fixture".equals(request.action)
                        || "prepare_empty_furnace_fixture".equals(request.action) || "observe_empty_furnace_fixture".equals(request.action)
                        || "prepare_furnace_material_fixture".equals(request.action) || "observe_furnace_material_fixture".equals(request.action)
                        || "prepare_furnace_chain_fixture".equals(request.action)
                        || "prepare_gt_steam_fixture".equals(request.action)||"prepare_generic_storage_fixture".equals(request.action)||"prepare_fluid_logistics_fixture".equals(request.action)
                        || "prepare_workbench_fixture".equals(request.action) || "prepare_separated_workbench_fixture".equals(request.action)
                        || "transfer_chest_fixture_roundtrip".equals(request.action)) {
                    queueServerObservation(request);
                    return;
                } else if ("open_chest_fixture".equals(request.action)) {
                    FixturePosition known = fixture.get();
                    Object currentServer = integratedServer();
                    if (known == null || known.server != currentServer || known.epoch != clientSession.get()) {
                        throw new IllegalStateException("当次世界尚无已创建夹具");
                    }
                    response = new ChestOpenAction().open(client.currentPlayer(), client.currentWorld(), minecraft(), known.position);
                } else if ("close_screen".equals(request.action)) {
                    display(null);
                    response = status();
                } else if ("peaceful".equals(request.action)) {
                    setClientPeaceful();
                    Object server = method(minecraft().getClass(), new Class<?>[0], "getIntegratedServer", "func_71401_C")
                            .invoke(minecraft());
                    if (server == null || !peaceful.compareAndSet(null, new PeacefulRequest(request, server))) {
                        throw new IllegalStateException("没有集成服务端或和平设置正在处理");
                    }
                    display(null);
                    return;
                } else { throw new IllegalArgumentException("不支持的测试动作"); }
            }
            bridge.complete(request, response);
        } catch (Exception | LinkageError error) {
            log.warn("隔离测试动作失败：{}", request.action, error);
            bridge.fail(request, "ACTION_FAILED", safeMessage(error));
        }
    }

    @SubscribeEvent
    public void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) { return; }
        observeOnServer();
        PeacefulRequest pending = peaceful.getAndSet(null);
        if (pending == null) { return; }
        DevFileBridge.Request request = pending.request;
        try {
            Class<?> serverType = Class.forName("net.minecraft.server.MinecraftServer");
            Object server = method(serverType, new Class<?>[0], "getServer", "func_71276_C").invoke(null);
            if (server != pending.server || System.nanoTime() - pending.started > 5000000000L) {
                throw new IllegalStateException("集成服务端已改变或请求过期");
            }
            Class<?> difficultyType = Class.forName("net.minecraft.world.EnumDifficulty");
            Object peacefulValue = difficultyType.getField("PEACEFUL").get(null);
            method(serverType, new Class<?>[] {difficultyType}, "setDifficultyForAllWorlds", "func_147139_a")
                    .invoke(server, peacefulValue);
            Map<String, Object> response = new LinkedHashMap<String, Object>();
            response.put("difficulty", "PEACEFUL");
            response.put("appliedOn", "server-thread");
            bridge.complete(request, response);
        } catch (Exception | LinkageError error) {
            bridge.fail(request, "PEACEFUL_FAILED", safeMessage(error));
        }
    }

    private void queueServerObservation(DevFileBridge.Request request) throws ReflectiveOperationException {
        ExecutionPlan fluidPlan="prepare_fluid_logistics_fixture".equals(request.action)
                ?new NeiPlanAdapter().captureConfigurationRoutes(client.currentScreen(),java.util.UUID.randomUUID().toString()).plan:null;
        DevFurnaceMaterialSelection selection = null;
        DevFurnaceMaterialSelection.Access selectionAccess = null;
        DevFurnaceChainSelection chainSelection = null;
        DevFurnaceChainSelection.Access chainAccess = null;
        if("prepare_furnace_chain_fixture".equals(request.action)){
            chainAccess=new DevFurnaceChainSelection.Access(){
                @Override public Object world()throws ReflectiveOperationException{return client.currentWorld();}
                @Override public Object player()throws ReflectiveOperationException{return client.currentPlayer();}
                @Override public Object server()throws ReflectiveOperationException{return integratedServer();}
                @Override public Object screen()throws ReflectiveOperationException{return client.currentScreen();}
                @Override public long epoch(){return clientSession.get();}
                @Override public List<FurnaceSelection> capture(Object screen)throws ReflectiveOperationException{
                    return new NeiPlanAdapter().captureFurnaceSelections(screen);
                }
            };
            chainSelection=DevFurnaceChainSelection.capture(chainAccess);
        }
        if ("prepare_furnace_material_fixture".equals(request.action)||"prepare_gt_steam_fixture".equals(request.action)||"prepare_generic_storage_fixture".equals(request.action)) {
            selectionAccess = new DevFurnaceMaterialSelection.Access() {
                @Override public Object world() throws ReflectiveOperationException { return client.currentWorld(); }
                @Override public Object player() throws ReflectiveOperationException { return client.currentPlayer(); }
                @Override public Object server() throws ReflectiveOperationException { return integratedServer(); }
                @Override public long epoch() { return clientSession.get(); }
                @Override public Object currentScreen() throws ReflectiveOperationException { return client.currentScreen(); }
                @Override public Map<String,Object> capture(Object screen) throws ReflectiveOperationException {
                    return new NeiPlanAdapter().captureFurnacePreview(screen);
                }
            };
            selection = DevFurnaceMaterialSelection.capture(selectionAccess);
        }
        requireNoUnknownFixtureTransfer(request.action,transferNeedsRescan,unresolvedTransfer);
        Object server = integratedServer();
        if (server == null) { throw new IllegalStateException("集成服务端未就绪"); }
        if (observationServer != server) {
            observationServer = server;
            observationWorldKey = java.util.UUID.randomUUID().toString();
        }
        Object player = client.currentPlayer();
        int dimension = ((Number) aliasedField(player.getClass(), "dimension", "field_71093_bK").get(player)).intValue();
        int entityId = ((Number) method(player.getClass(), new Class<?>[0], "getEntityId", "func_145782_y").invoke(player)).intValue();
        String playerId = String.valueOf(method(player.getClass(), new Class<?>[0], "getUniqueID", "func_110124_au").invoke(player));
        Object container = aliasedField(player.getClass(), "openContainer", "field_71070_bA").get(player);
        int window = ((Number) aliasedField(container.getClass(), "windowId", "field_75152_c").get(container)).intValue();
        if ("prepare_chest_fixture".equals(request.action)) { display(null); }
        if ("transfer_chest_fixture_roundtrip".equals(request.action)) {
            FixturePosition known = fixture.get();
            if (known == null || known.server != server || known.epoch != clientSession.get() || known.transferAttempted) {
                throw new IllegalStateException("夹具未绑定或搬运已尝试；未知结果必须先核对，不能重放");
            }
        }
        if (selection != null) { selection.requireCurrent(selectionAccess); }
        if(chainSelection!=null){chainSelection.requireCurrent(chainAccess);}
        String observationKey=fluidPlan==null&&chainSelection==null&&!"prepare_gt_steam_fixture".equals(request.action)&&!"prepare_generic_storage_fixture".equals(request.action)?observationWorldKey:(String)runtimeHost.snapshot().get("worldKey");
        if (!serverObservation.compareAndSet(null, new ServerObservation(request, server, observationKey, playerId,
                window, dimension, entityId, clientSession.get(), selection == null ? null : selection.preview,chainSelection,fluidPlan))) {
            throw new IllegalStateException("服务端观察正在进行");
        }
    }

    private void observeOnServer() {
        ServerObservation work = serverObservation.getAndSet(null);
        if (work == null) { return; }
        try {
            requireNoUnknownFixtureTransfer(work.request.action,transferNeedsRescan,unresolvedTransfer);
            Class<?> serverClass = Class.forName("net.minecraft.server.MinecraftServer");
            Object server = method(serverClass, new Class<?>[0], "getServer", "func_71276_C").invoke(null);
            if (server != work.server || expired(work)) {
                throw new IllegalStateException("服务端身份改变或请求过期");
            }
            Object manager = method(serverClass, new Class<?>[0], "getConfigurationManager", "func_71203_ab").invoke(server);
            List<?> players = (List<?>) aliasedField(manager.getClass(), "playerEntityList", "field_72404_b").get(manager);
            if (players.size() != 1) { throw new IllegalStateException("仅接受唯一单人服务端玩家"); }
            Object player = players.get(0);
            String playerId = String.valueOf(method(player.getClass(), new Class<?>[0], "getUniqueID", "func_110124_au").invoke(player));
            if (!work.playerId.equals(playerId)) { throw new IllegalStateException("服务端玩家身份不符"); }
            int dimension = ((Number) aliasedField(player.getClass(), "dimension", "field_71093_bK").get(player)).intValue();
            int entityId = ((Number) method(player.getClass(), new Class<?>[0], "getEntityId", "func_145782_y").invoke(player)).intValue();
            if (dimension != work.dimension || entityId != work.entityId) { throw new IllegalStateException("玩家维度或生命周期改变"); }
            Map<String, Object> result;
            if("prepare_fluid_logistics_fixture".equals(work.request.action)){
                if(work.fluidPlan==null||work.worldKey==null||!work.worldKey.equals(runtimeHost.snapshot().get("worldKey"))){
                    throw new IllegalStateException("流体初始化缺少当次原生树与Host世界键");
                }
                result=runtimeHost.fluidLogisticsFixture(player,()->fluidLogisticsFixture.prepare(player,work.worldKey,work.fluidPlan,()->{
                    requireNoUnknownFixtureTransfer(work.request.action,transferNeedsRescan,unresolvedTransfer);
                    if(expired(work)||!work.worldKey.equals(runtimeHost.snapshot().get("worldKey"))){throw new ReflectiveOperationException("流体初始化scope已过期");}
                }));
                if(expired(work)){throw new IllegalStateException("流体初始化返回过期，不发布缓存");}
                fluidFixturePosition.set(new FluidFixturePosition(work.server,work.epoch,
                        TaskConfiguration.Endpoint.fromData(pureObjectMap(result.get("source"))),
                        TaskConfiguration.Endpoint.fromData(pureObjectMap(result.get("deposit"))),
                        TaskConfiguration.Endpoint.fromData(pureObjectMap(result.get("station"))),
                        TaskConfiguration.Endpoint.fromData(pureObjectMap(result.get("tank")))));
            }else if("prepare_gt_steam_fixture".equals(work.request.action)){
                if(work.furnaceSelection==null||work.worldKey==null||!work.worldKey.equals(runtimeHost.snapshot().get("worldKey"))){
                    throw new IllegalStateException("当前真实完整牛肉熔炼树或Host世界键缺失");
                }
                if(!"WalkingGtSteam".equals(method(server.getClass(),new Class<?>[0],"getFolderName","func_71270_I").invoke(server))){
                    throw new IllegalStateException("GT初始设施只允许新WalkingGtSteam");
                }
                result=runtimeHost.gtSteamFixture(player,()->{
                    if(expired(work)){throw new IllegalStateException("GT初始设施排队scope已过期");}
                    Map<String,Object> prepared=new LinkedHashMap<String,Object>(gtSteamFixture.prepare(player,work.worldKey,()->{
                        requireNoUnknownFixtureTransfer(work.request.action,transferNeedsRescan,unresolvedTransfer);
                        if(expired(work)||!work.worldKey.equals(runtimeHost.snapshot().get("worldKey"))){throw new ReflectiveOperationException("GT初始化scope已过期");}
                    }));
                    if(expired(work)){throw new IllegalStateException("GT初始设施回调scope已过期，保留尝试");}
                    prepared.put("nativeTreePreview",work.furnaceSelection);return prepared;
                });
                if(expired(work)){throw new IllegalStateException("GT初始设施成功返回时scope过期，不发布镜头缓存");}
                // 只接收本进程已成功返回的设施端点；不从请求、报告或磁盘猜位置。
                gtSteamFixturePosition.set(new ChainFixturePosition(work.server,work.epoch,
                        TaskConfiguration.Endpoint.fromData(pureObjectMap(result.get("chest"))),
                        TaskConfiguration.Endpoint.fromData(pureObjectMap(result.get("station")))));
            }else if("prepare_generic_storage_fixture".equals(work.request.action)){
                if(work.furnaceSelection==null||work.worldKey==null||!work.worldKey.equals(runtimeHost.snapshot().get("worldKey"))
                        ||!"WalkingGenericStorage".equals(method(server.getClass(),new Class<?>[0],"getFolderName","func_71270_I").invoke(server))){
                    throw new IllegalStateException("通用仓储初始设施须当前新世界和完整真实牛肉熔炼树");
                }
                result=runtimeHost.genericStorageFixture(player,()->{
                    if(expired(work)){throw new IllegalStateException("通用仓储预置scope已过期");}
                    Map<String,Object> prepared=new LinkedHashMap<String,Object>(genericStorageFixture.prepare(player,work.worldKey,()->{
                        requireNoUnknownFixtureTransfer(work.request.action,transferNeedsRescan,unresolvedTransfer);
                        if(expired(work)||!work.worldKey.equals(runtimeHost.snapshot().get("worldKey"))){throw new ReflectiveOperationException("通用仓储预置scope已过期");}
                    }));
                    if(expired(work)){throw new IllegalStateException("通用仓储预置返回scope已过期，不发布缓存");}
                    prepared.put("nativeTreePreview",work.furnaceSelection);return prepared;
                });
                if(expired(work)){throw new IllegalStateException("通用仓储预置成功时scope过期，不发布镜头缓存");}
                genericFixturePosition.set(new GenericFixturePosition(work.server,work.epoch,
                        TaskConfiguration.Endpoint.fromData(pureObjectMap(result.get("source"))),
                        TaskConfiguration.Endpoint.fromData(pureObjectMap(result.get("deposit"))),
                        TaskConfiguration.Endpoint.fromData(pureObjectMap(result.get("station")))));
            }else if("prepare_furnace_chain_fixture".equals(work.request.action)){
                if(work.chainSelection==null||work.worldKey==null||!work.worldKey.equals(runtimeHost.snapshot().get("worldKey"))){
                    throw new IllegalStateException("当前完整原生双目标树或世界键缺失");
                }
                result=runtimeHost.furnaceChainFixture(player,()->{
                    Map<String,Object> prepared=new LinkedHashMap<String,Object>(furnaceChainFixture.prepare(player,work.worldKey));
                    prepared.put("nativeSnapshotId",work.chainSelection.plan.snapshotId);
                    prepared.put("nativeRoots",work.chainSelection.plan.roots);
                    chainFixturePosition.set(new ChainFixturePosition(work.server,work.epoch,
                            TaskConfiguration.Endpoint.fromData(pureObjectMap(prepared.get("chest"))),
                            TaskConfiguration.Endpoint.fromData(pureObjectMap(prepared.get("station")))));
                    return prepared;
                });
            } else if ("prepare_furnace_material_fixture".equals(work.request.action) || "observe_furnace_material_fixture".equals(work.request.action)) {
                result = runtimeHost.furnaceMaterialFixture(player, () -> {
                    if ("prepare_furnace_material_fixture".equals(work.request.action)) {
                        if (work.furnaceSelection == null) { throw new IllegalStateException("缺少当前原生树证明，未准备设施材料"); }
                        Map<String,Object> prepared = new LinkedHashMap<String,Object>(furnaceMaterialFixture.prepare(player, work.worldKey));
                        prepared.put("nativeTreePreview", work.furnaceSelection);
                        return prepared;
                    }
                    return furnaceMaterialFixture.observe(player, work.worldKey);
                });
            } else if ("prepare_empty_furnace_fixture".equals(work.request.action) || "observe_empty_furnace_fixture".equals(work.request.action)) {
                result = runtimeHost.emptyFurnaceFixture(player, () -> "prepare_empty_furnace_fixture".equals(work.request.action)
                        ? emptyFurnaceFixture.prepare(player, work.worldKey) : emptyFurnaceFixture.observe(player, work.worldKey));
            } else if ("prepare_serial_workbench_fixture".equals(work.request.action)) {
                result = runtimeHost.prepareSerialWorkbenchFixture(player, () -> serialWorkbenchFixture.prepare(player));
            } else if ("prepare_runtime_material_fixture".equals(work.request.action)) {
                result = runtimeMaterials.prepare(player);
            } else if ("prepare_walking_fixture".equals(work.request.action) || "prepare_takeover_walking_fixture".equals(work.request.action)) {
                Map<String,Object> host=runtimeHost.snapshot();
                Object state=host.get("runtime");
                if (Boolean.TRUE.equals(host.get("savedTaskPresent")) || !(state instanceof Map<?,?>)
                        || !"IDLE".equals(((Map<?,?>)state).get("phase"))) { throw new IllegalStateException("步行场景仅允许全新无任务世界一次准备"); }
                result = "prepare_takeover_walking_fixture".equals(work.request.action)
                        ? walkingFixture.prepareTakeover(player) : walkingFixture.prepare(player);
            } else if ("prepare_workbench_fixture".equals(work.request.action)) {
                result = workbenchFixture.prepare(player);
            } else if ("prepare_separated_workbench_fixture".equals(work.request.action)) {
                Map<String,Object> host=runtimeHost.snapshot();
                Object state=host.get("runtime");
                if (Boolean.TRUE.equals(host.get("savedTaskPresent")) || !(state instanceof Map<?,?>)
                        || !"IDLE".equals(((Map<?,?>)state).get("phase"))) { throw new IllegalStateException("分离场景仅允许全新无任务世界一次准备"); }
                result = workbenchFixture.prepareSeparated(player);
            } else if ("prepare_chest_fixture".equals(work.request.action)) {
                result = new DevChestFixture().prepare(player);
            } else if ("transfer_chest_fixture_roundtrip".equals(work.request.action)) {
                FixturePosition known = fixture.get();
                if (known == null || known.server != server || known.epoch != work.epoch || known.transferAttempted) {
                    throw new IllegalStateException("夹具绑定改变或搬运已尝试；未自动重放");
                }
                known.transferAttempted = true;
                known.transfer = new FixtureTransferAction(player, known.position, () -> !expired(work));
                unresolvedTransfer = known.transfer;
                try {
                    result = known.transfer.roundtrip();
                    lastTransferFacts = known.transfer.status();
                } finally {
                    if (known.transfer != null) {
                        lastTransferFacts = known.transfer.status();
                        if (!known.transfer.hasHeld()) { unresolvedTransfer = null; }
                    }
                }
            } else {
                result = new OpenChestReader().capture(player, work.worldKey, work.window);
            }
            if (expired(work)) { throw new IllegalStateException("结果已过期；未作为当前观察发布，请先重扫且勿盲目重建夹具"); }
            if ("prepare_chest_fixture".equals(work.request.action)) { fixture.set(new FixturePosition(server, work.epoch, result)); }
            result = new LinkedHashMap<String, Object>(result);
            result.put("observedOn", "server-thread");
            bridge.complete(work.request, result);
        } catch (Exception | LinkageError error) {
            if ("transfer_chest_fixture_roundtrip".equals(work.request.action)) { transferNeedsRescan = true; }
            log.warn("隔离服务端观察失败：{}", work.request.action, error);
            bridge.fail(work.request, "SERVER_OBSERVATION_FAILED", safeMessage(error));
        }
    }

    private boolean expired(ServerObservation work) {
        return clientSession.get() != work.epoch || System.nanoTime() - work.started > 5000000000L;
    }
    static void requireNoUnknownFixtureTransfer(String action,boolean needsRescan,Object held) {
        if(("prepare_fluid_logistics_fixture".equals(action)||"prepare_chest_fixture".equals(action)||"prepare_gt_steam_fixture".equals(action)||"prepare_generic_storage_fixture".equals(action))&&(needsRescan||held!=null)){
            throw new IllegalStateException("前次搬运结果不明；保留事实与现场，不能新建夹具覆盖");
        }
    }
    static void requireGtAimFixture(Object cachedServer,long cachedEpoch,Object server,long epoch,String instance,String worldName) {
        if(cachedServer==null||cachedServer!=server||cachedEpoch!=epoch||!org.betterautosteve.dev.DevGtSteamFixtureBoundary.freshInstanceName(instance)||!"WalkingGtSteam".equals(worldName)){
            throw new IllegalStateException("本进程没有同server/epoch的唯一新GT场景设施缓存");
        }
    }

    private Map<String,Object> saveGtSteamRecipeTree()throws ReflectiveOperationException {
        Object server=integratedServer(),world=client.currentWorld(),player=client.currentPlayer();long epoch=clientSession.get();
        requireGtTreeSession(server,world,player,epoch);
        Map<String,Object> result=nativeRecipeTree.saveFurnacePrepared(client.currentScreen(),()->{
            requireGtTreeSession(server,world,player,epoch);
            try{org.betterautosteve.dev.DevGtSteamFixtureBoundary.claimTreeSelection(instance);}
            catch(java.io.IOException error){throw new ReflectiveOperationException("GT原生保存前一次性边界拒绝",error);}
            requireGtTreeSession(server,world,player,epoch);
        });
        requireGtTreeSession(server,world,player,epoch);return result;
    }
    private void requireGtTreeSession(Object expectedServer,Object expectedWorld,Object expectedPlayer,long expectedEpoch)throws ReflectiveOperationException {
        Object server=integratedServer();
        if(server==null||server!=expectedServer||expectedWorld==null||client.currentWorld()!=expectedWorld
                ||expectedPlayer==null||client.currentPlayer()!=expectedPlayer||clientSession.get()!=expectedEpoch
                ||!org.betterautosteve.dev.DevGtSteamFixtureBoundary.freshInstanceName(instance.getFileName().toString())
                ||!"WalkingGtSteam".equals(method(server.getClass(),new Class<?>[0],"getFolderName","func_71270_I").invoke(server))){
            throw new IllegalStateException("GT选树只允许明确新空实例及同玩家/服务端/会话，1ec60873已封存；结果未知不重发");
        }
    }
    private Map<String,Object> saveGenericStorageRecipeTree()throws ReflectiveOperationException {
        Object server=integratedServer(),world=client.currentWorld(),player=client.currentPlayer();long epoch=clientSession.get();
        requireGenericTreeSession(server,world,player,epoch);
        Map<String,Object> result=nativeRecipeTree.saveFurnace(client.currentScreen());
        requireGenericTreeSession(server,world,player,epoch);return result;
    }
    private void requireGenericTreeSession(Object expectedServer,Object expectedWorld,Object expectedPlayer,long expectedEpoch)throws ReflectiveOperationException {
        Object server=integratedServer();
        if(server==null||server!=expectedServer||expectedWorld==null||client.currentWorld()!=expectedWorld
                ||expectedPlayer==null||client.currentPlayer()!=expectedPlayer||clientSession.get()!=expectedEpoch
                ||!instance.getFileName().toString().matches("test-instance-[0-9a-f]{8}")
                ||!"WalkingGenericStorage".equals(method(server.getClass(),new Class<?>[0],"getFolderName","func_71270_I").invoke(server))){
            throw new IllegalStateException("通用仓储选树只允许当前新世界及同玩家/服务端/会话；结果未知不重发");
        }
    }
    static void requireGenericAimFixture(Object cachedServer,long cachedEpoch,Object server,long epoch,String instance,String worldName) {
        if(cachedServer==null||cachedServer!=server||cachedEpoch!=epoch||instance==null||!instance.matches("test-instance-[0-9a-f]{8}")||!"WalkingGenericStorage".equals(worldName)){
            throw new IllegalStateException("本进程没有同server/epoch的新通用仓储设施缓存");
        }
    }
    private static final class GenericFixturePosition {
        final Object server;final long epoch;final TaskConfiguration.Endpoint source,deposit,furnace;
        GenericFixturePosition(Object server,long epoch,TaskConfiguration.Endpoint source,TaskConfiguration.Endpoint deposit,TaskConfiguration.Endpoint furnace){
            this.server=server;this.epoch=epoch;this.source=source;this.deposit=deposit;this.furnace=furnace;
        }
    }
    private static final class FluidFixturePosition {
        final Object server;final long epoch;final TaskConfiguration.Endpoint source,deposit,station,tank;
        FluidFixturePosition(Object server,long epoch,TaskConfiguration.Endpoint source,TaskConfiguration.Endpoint deposit,
                TaskConfiguration.Endpoint station,TaskConfiguration.Endpoint tank){
            this.server=server;this.epoch=epoch;this.source=source;this.deposit=deposit;this.station=station;this.tank=tank;
        }
    }
    private void updateClientSession() {
        try {
            Object world = client.currentWorld();
            Object player = client.currentPlayer();
            if (observedWorld.get() != world || observedPlayer.get() != player) {
                observedWorld = new WeakReference<Object>(world);
                observedPlayer = new WeakReference<Object>(player);
                clientSession.incrementAndGet();
                fixture.set(null);
                chainFixturePosition.set(null);
                gtSteamFixturePosition.set(null);genericFixturePosition.set(null);fluidFixturePosition.set(null);
                if (world == null) { observationServer = null; observationWorldKey = null; }
            }
        } catch (IllegalAccessException error) {
            clientSession.incrementAndGet(); fixture.set(null);gtSteamFixturePosition.set(null);genericFixturePosition.set(null);fluidFixturePosition.set(null);
        }
    }

    private static Object integratedServer() throws ReflectiveOperationException {
        Object minecraft = minecraft();
        return method(minecraft.getClass(), new Class<?>[0], "getIntegratedServer", "func_71401_C").invoke(minecraft);
    }

    private static final class ServerObservation {
        final DevFileBridge.Request request;
        final Object server;
        final String worldKey;
        final String playerId;
        final int window;
        final int dimension;
        final int entityId;
        final long epoch;
        final Map<String,Object> furnaceSelection;
        final DevFurnaceChainSelection chainSelection;
        final ExecutionPlan fluidPlan;
        final long started = System.nanoTime();
        ServerObservation(DevFileBridge.Request request, Object server, String worldKey, String playerId, int window,
                int dimension, int entityId, long epoch, Map<String,Object> furnaceSelection,DevFurnaceChainSelection chainSelection,ExecutionPlan fluidPlan) {
            this.request = request; this.server = server; this.worldKey = worldKey;
            this.playerId = playerId; this.window = window;
            this.dimension = dimension; this.entityId = entityId; this.epoch = epoch;
            this.furnaceSelection = furnaceSelection;
            this.chainSelection=chainSelection;
            this.fluidPlan=fluidPlan;
        }
    }

    private static final class FixturePosition {
        final Object server;
        final long epoch;
        final Map<String, Object> position;
        volatile boolean transferAttempted;
        volatile FixtureTransferAction transfer;
        FixturePosition(Object server, long epoch, Map<String, Object> position) {
            this.server = server;
            this.epoch = epoch;
            this.position = Collections.unmodifiableMap(new LinkedHashMap<String, Object>(position));
        }
    }
    private static Map<String,Object> pureObjectMap(Object value){
        if(!(value instanceof Map<?,?>)){throw new IllegalArgumentException("内部设施端点数据缺失");}
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        for(Map.Entry<?,?> entry:((Map<?,?>)value).entrySet()){
            if(!(entry.getKey() instanceof String)){throw new IllegalArgumentException("内部端点键无效");}
            result.put((String)entry.getKey(),entry.getValue());
        }
        return result;
    }
    private static final class ChainFixturePosition {
        final Object server;final long epoch;final TaskConfiguration.Endpoint chest,furnace;
        ChainFixturePosition(Object server,long epoch,TaskConfiguration.Endpoint chest,TaskConfiguration.Endpoint furnace){
            this.server=server;this.epoch=epoch;this.chest=chest;this.furnace=furnace;
        }
    }

    private boolean clientWorldMissing() {
        try { return client.currentWorld() == null; }
        catch (IllegalAccessException error) { return true; }
    }

    private Map<String, Object> previewPlan() throws ReflectiveOperationException {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("kind", "selected-tree-plan-preview");
        result.put("executable", false);
        result.put("scope", "物化书签数量与依赖预览；尚未验证真实工作台配方、站点、完整库存及取放");
        final ExecutionPlan plan;
        try { plan = new NeiPlanAdapter().capture(client.currentScreen()); }
        catch (ReflectiveOperationException | IllegalArgumentException unsupported) {
            result.put("adapted", false);
            result.put("reason", safeMessage(unsupported));
            return result;
        }
        result.put("adapted", true);
        result.put("snapshotId", plan.snapshotId);
        result.put("roots", plan.roots);
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (ExecutionPlan.Step step : plan.steps) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("node", step.node.id);
            row.put("recipeKey", step.node.recipeKey);
            row.put("output", step.node.output);
            row.put("target", step.node.target);
            row.put("outputPerRun", step.node.outputPerRun);
            row.put("runs", step.runs);
            row.put("surplus", step.surplus);
            row.put("dependencies", step.node.dependencies);
            row.put("inputsPerRun", step.node.inputsPerRun);
            row.put("returnsPerRun", step.node.returnsPerRun);
            rows.add(row);
        }
        result.put("steps", rows);
        return result;
    }

    private static final class PeacefulRequest {
        private final DevFileBridge.Request request;
        private final Object server;
        private final long started = System.nanoTime();
        PeacefulRequest(DevFileBridge.Request request, Object server) { this.request = request; this.server = server; }
    }

    private Map<String, Object> status() throws ReflectiveOperationException {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        Object screen = client.currentScreen();
        result.put("screen", screen == null ? null : screen.getClass().getName());
        result.put("worldLoaded", client.currentWorld() != null);
        result.put("playerPresent", client.currentPlayer() != null);
        result.put("singleplayer", client.isSingleplayer());
        result.put("javaVersion", System.getProperty("java.version"));
        Object player = client.currentPlayer();
        if (player != null) {
            Object container = aliasedField(player.getClass(), "openContainer", "field_71070_bA").get(player);
            result.put("containerClass", container.getClass().getName());
            result.put("windowId", ((Number) aliasedField(container.getClass(), "windowId", "field_75152_c").get(container)).intValue());
        }
        result.put("testMode", true);
        result.put("lastTransfer", lastTransferFacts);
        result.put("transferNeedsRescan", transferNeedsRescan);
        result.put("taskRuntime", runtimeHost.snapshot());
        result.put("statusPanel", TaskStatusPanel.measurements());
        result.put("configuration", ConfigurationClient.observations());
        Object minecraft = minecraft();
        Object settings = aliasedField(minecraft.getClass(), "gameSettings", "field_71474_y").get(minecraft);
        result.put("guiScale",aliasedField(settings.getClass(),"guiScale","field_74335_Z").get(settings));
        Map<String,Object> movement = new LinkedHashMap<String,Object>();
        for (String[] binding : new String[][]{{"forward","keyBindForward","field_74351_w"},{"back","keyBindBack","field_74368_y"},
                {"left","keyBindLeft","field_74370_x"},{"right","keyBindRight","field_74366_z"}}) {
            Object key = aliasedField(settings.getClass(),binding[1],binding[2]).get(settings);
            movement.put(binding[0],aliasedField(key.getClass(),"pressed","field_74513_e").get(key));
        }
        result.put("movementPressed",movement);
        result.put("difficulty", String.valueOf(aliasedField(settings.getClass(), "difficulty", "field_74318_M").get(settings)));
        return result;
    }
    /** 仅隔离验收切换三个原生GUI缩放档位，不触碰任务或模拟操作系统输入。 */
    private void setHudScale(int target) throws ReflectiveOperationException {
        Object game = minecraft(), settings = aliasedField(game.getClass(),"gameSettings","field_71474_y").get(game);
        Class<?> options = Class.forName("net.minecraft.client.settings.GameSettings$Options");
        Object scale = null;
        for(Object option:options.getEnumConstants()){if("GUI_SCALE".equals(((Enum<?>)option).name())){scale=option;break;}}
        if(scale==null){throw new IllegalStateException("原生GUI缩放选项未认证");}
        Field value=aliasedField(settings.getClass(),"guiScale","field_74335_Z");
        if(value.getType()!=Integer.TYPE){throw new IllegalStateException("原生GUI缩放字段形状不符");}
        Method change=method(settings.getClass(),new Class<?>[]{options,int.class},"setOptionValue","func_74306_a");
        for(int i=0;i<4 && value.getInt(settings)!=target;i++){change.invoke(settings,scale,1);}
        if(value.getInt(settings)!=target){throw new IllegalStateException("原生GUI缩放读回不符");}
    }

    private void setClientPeaceful() throws ReflectiveOperationException {
        Object minecraft = minecraft();
        Object settings = aliasedField(minecraft.getClass(), "gameSettings", "field_71474_y").get(minecraft);
        Object value = Class.forName("net.minecraft.world.EnumDifficulty").getField("PEACEFUL").get(null);
        aliasedField(settings.getClass(), "difficulty", "field_74318_M").set(settings, value);
        // 仅隔离测试：后台窗口也需服务端继续tick，且NEI选项重载不能复原旧难度。
        aliasedField(settings.getClass(), "pauseOnLostFocus", "field_82881_y").setBoolean(settings, false);
        method(settings.getClass(), new Class<?>[0], "saveOptions", "func_74303_b").invoke(settings);
    }

    private static Object minecraft() throws ReflectiveOperationException {
        return method(Class.forName("net.minecraft.client.Minecraft"), new Class<?>[0], "getMinecraft", "func_71410_x")
                .invoke(null);
    }

    private Map<String,Object> createTestWorld(String name)throws ReflectiveOperationException {
        if(client.currentWorld()!=null || integratedServer()!=null){throw new IllegalStateException("已有世界不能创建验收世界");}
        if(!"WalkingWorkbench".equals(name) && !"WalkingFurnace".equals(name)&&!"WalkingGtSteam".equals(name)&&!"WalkingGenericStorage".equals(name)){throw new IllegalStateException("未知专用验收世界");}
        Path saves=instance.resolve("saves");
        try {
            Files.createDirectories(saves);
            if(!saves.toRealPath().startsWith(instance.toRealPath()) || Files.isSymbolicLink(saves)){
                throw new IllegalStateException("隔离存档父目录越界");
            }
        }catch(java.io.IOException invalid){throw new ReflectiveOperationException("隔离存档目录无法认证",invalid);}
        if(!name.equals(System.getProperty("gtnhwalking.devWorld"))
                || Files.exists(saves.resolve(name),java.nio.file.LinkOption.NOFOLLOW_LINKS)){
            throw new IllegalStateException("只允许首次创建指定专用隔离世界，不覆盖存档");
        }
        Class<?> settings=Class.forName("net.minecraft.world.WorldSettings");
        Class<?> mode=Class.forName("net.minecraft.world.WorldSettings$GameType");
        Class<?> terrain=Class.forName("net.minecraft.world.WorldType");
        Object survival=aliasedField(mode,"SURVIVAL","SURVIVAL").get(null);
        Object flat=aliasedField(terrain,"FLAT","field_77138_c").get(null);
        Object options=settings.getConstructor(long.class,mode,boolean.class,boolean.class,terrain).newInstance(0L,survival,false,false,flat);
        Class<?> minecraft=Class.forName("net.minecraft.client.Minecraft");
        Object game=method(minecraft,new Class<?>[0],"getMinecraft","func_71410_x").invoke(null);
        method(minecraft,new Class<?>[]{String.class,String.class,settings},"launchIntegratedServer","func_71371_a").invoke(game,name,name,options);
        return status();
    }
    private Map<String, Object> openWorld() throws ReflectiveOperationException {
        if (client.currentWorld() != null) { throw new IllegalStateException("已有世界，不能切换或覆盖"); }
        String worldName;
        try { worldName = URLDecoder.decode(System.getProperty("gtnhwalking.devWorld", ""), "UTF-8"); }
        catch (UnsupportedEncodingException error) { throw new IllegalStateException(error); }
        if (worldName.isEmpty() || worldName.contains("/") || worldName.contains("\\")
                || worldName.equals(".") || worldName.equals("..")) {
            throw new IllegalArgumentException("启动器未配置隔离测试存档名称");
        }
        Path saves = instance.resolve("saves").normalize();
        Path save = saves.resolve(worldName).normalize();
        if (!save.startsWith(saves) || !Files.isRegularFile(save.resolve("level.dat"))) {
            throw new IllegalArgumentException("只允许加载已存在的隔离测试存档");
        }
        Class<?> minecraftType = Class.forName("net.minecraft.client.Minecraft");
        Object minecraft = method(minecraftType, new Class<?>[0], "getMinecraft", "func_71410_x").invoke(null);
        method(minecraftType, new Class<?>[] {String.class, String.class, Class.forName("net.minecraft.world.WorldSettings")},
                "launchIntegratedServer", "func_71371_a").invoke(minecraft, worldName, worldName, null);
        return status();
    }

    private Object grid() throws ReflectiveOperationException {
        Object panel = Class.forName("codechicken.nei.ItemPanels").getField("bookmarkPanel").get(null);
        // 面板首次绘制前 getGrid() 仍可能是空占位；storage保存真正已加载的当前命名空间。
        Object storage = field(panel.getClass(), "storage").get(panel);
        Object grid = storage.getClass().getMethod("getActiveGrid").invoke(storage);
        if (grid == null) { throw new IllegalStateException("NEI书签尚未加载"); }
        return grid;
    }

    private Map<String, Object> groups() throws ReflectiveOperationException {
        Object grid = grid();
        Map<?, ?> groups = (Map<?, ?>) field(grid.getClass(), "groups").get(grid);
        if (groups.size() > 256) { throw new IllegalArgumentException("测试书签组超过256个"); }
        int itemCount = ((Number) grid.getClass().getMethod("size").invoke(grid)).intValue();
        if (itemCount < 0 || itemCount > 4096) { throw new IllegalArgumentException("测试书签项超过4096个"); }
        Map<Integer, Integer> counts = new LinkedHashMap<Integer, Integer>();
        Method getBookmark = grid.getClass().getMethod("getBookmarkItem", int.class);
        for (int index = 0; index < itemCount; index++) {
            Object bookmark = getBookmark.invoke(grid, index);
            int groupId = ((Number) field(bookmark.getClass(), "groupId").get(bookmark)).intValue();
            Integer oldCount = counts.get(groupId);
            counts.put(groupId, oldCount == null ? 1 : oldCount + 1);
        }
        List<Integer> ids = new ArrayList<Integer>();
        for (Object id : groups.keySet()) { ids.add(((Number) id).intValue()); }
        Collections.sort(ids);
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (Integer id : ids) {
            Object group = groups.get(id);
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("groupId", id);
            row.put("crafting", grid.getClass().getMethod("isCraftingMode", int.class).invoke(grid, id));
            row.put("viewMode", String.valueOf(field(group.getClass(), "viewMode").get(group)));
            Integer count = counts.get(id);
            row.put("bookmarks", count == null ? 0 : count);
            rows.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("groups", rows);
        return result;
    }

    private void openTree(int id) throws ReflectiveOperationException {
        Object grid = grid();
        Map<?, ?> groups = (Map<?, ?>) field(grid.getClass(), "groups").get(grid);
        Object group = groups.get(id);
        if (group == null || !Boolean.TRUE.equals(grid.getClass().getMethod("isCraftingMode", int.class).invoke(grid, id))) {
            throw new IllegalArgumentException("指定书签组不存在或未启用合成树");
        }
        int totalItems = ((Number) grid.getClass().getMethod("size").invoke(grid)).intValue();
        if (totalItems < 0 || totalItems > 4096) { throw new IllegalArgumentException("测试书签项超过4096个"); }
        int count = 0;
        Method getBookmark = grid.getClass().getMethod("getBookmarkItem", int.class);
        for (int index = 0; index < totalItems; index++) {
            Object item = getBookmark.invoke(grid, index);
            if (((Number) field(item.getClass(), "groupId").get(item)).intValue() == id) { count++; }
        }
        if (count == 0 || count > 512) { throw new IllegalArgumentException("测试配方组项目数需在1至512之间"); }
        Object player = client.currentPlayer();
        Object inventory = Class.forName("net.minecraft.client.gui.inventory.GuiInventory")
                .getConstructor(Class.forName("net.minecraft.entity.player.EntityPlayer")).newInstance(player);
        display(inventory);
        Class.forName("codechicken.nei.bookmark.tree.GuiCraftingTree")
                .getMethod("openCraftingTreeGui", Class.forName("codechicken.nei.bookmark.BookmarkGrid"), int.class)
                .invoke(null, grid, id);
    }

    private void display(Object screen) throws ReflectiveOperationException {
        Class<?> minecraftType = Class.forName("net.minecraft.client.Minecraft");
        Object minecraft = method(minecraftType, new Class<?>[0], "getMinecraft", "func_71410_x").invoke(null);
        method(minecraftType, new Class<?>[] {Class.forName("net.minecraft.client.gui.GuiScreen")},
                "displayGuiScreen", "func_147108_a").invoke(minecraft, screen);
    }

    private static void validateArguments(DevFileBridge.Request request) {
        JsonObject args = request.args;
        if("nei_open_gt_recipe".equals(request.action)){
            keys(args,"registryName","damage","handlerName");
            for(String key:new String[]{"registryName","handlerName"}){
                if(!args.get(key).isJsonPrimitive()||!args.get(key).getAsJsonPrimitive().isString()){
                    throw new IllegalArgumentException("GT导航身份与路线必须为字符串");
                }
            }
            String registry=args.get("registryName").getAsString(),route=args.get("handlerName").getAsString();
            if(!registry.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||registry.length()>128||!route.matches("gt\\.recipe\\.[a-zA-Z0-9_.-]{1,128}")
                    ||!args.get("damage").isJsonPrimitive()||!args.get("damage").getAsJsonPrimitive().isNumber()
                    ||!args.get("damage").getAsString().matches("[0-9]{1,5}")||args.get("damage").getAsInt()>32767){
                throw new IllegalArgumentException("GT导航须明确正规registry/metadata/route");
            }
            return;
        }
        if("rotate_configuration_camera".equals(request.action)){DevConfigurationCameraRotationAction.arguments(args);return;}
        if("nei_search".equals(request.action)||"nei_open_furnace_recipe".equals(request.action)){
            String key="nei_search".equals(request.action)?"query":"registryName";
            keys(args,key);JsonElement value=args.get(key);
            if(!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString()||value.getAsString().isEmpty()
                    ||value.getAsString().length()>128){throw new IllegalArgumentException("NEI工具需要有界非空字符串");}
            if("registryName".equals(key)&&!value.getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")){
                throw new IllegalArgumentException("registryName格式无效");
            }
            return;
        }
        if ("runtime_start".equals(request.action)) {
            keys(args, "configuration", "mode"); return;
        }
        if ("runtime_transfer".equals(request.action)) {
            keys(args, "kind", "item", "count", "source", "target"); return;
        }
        if ("runtime_restore".equals(request.action)) { keys(args, "mode"); return; }
        if ("runtime_craft".equals(request.action) || "runtime_auto_workbench".equals(request.action)) { keys(args,"station");return; }
        if (!"open_tree".equals(request.action)) {
            if (args.size() != 0) { throw new IllegalArgumentException("该动作不接受参数"); }
            return;
        }
        if (args.size() != 1 || !args.has("groupId")) { throw new IllegalArgumentException("需要明确groupId"); }
        JsonElement value = args.get("groupId");
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                || !value.getAsString().matches("[0-9]{1,5}") || value.getAsInt() > 10000) {
            throw new IllegalArgumentException("groupId必须为0至10000的整数");
        }
    }

    private Map<String,Object> selectFluidTreeFlour()throws Exception {
        final Object server=integratedServer(),world=client.currentWorld(),player=client.currentPlayer(),screen=client.currentScreen();
        final long epoch=clientSession.get();
        DevFluidTreeChoiceAction.Scope scope=()->{
            org.betterautosteve.dev.DevFluidLogisticsFixtureBoundary.validateTreeChoice(instance);
            requireGenericTreeSession(server,world,player,epoch);
            if(client.currentScreen()!=screen||transferNeedsRescan||unresolvedTransfer!=null){throw DevFluidTreeChoiceAction.failure();}
            DevFluidTreeChoiceAction.requireHost(runtimeHost.snapshot());
        };
        scope.require();return fluidTreeChoice.run(new DevFluidTreeChoiceAction.ReflectiveAccess(screen,scope),scope);
    }

    private Map<String,Object> neiTool(DevFileBridge.Request request)throws ReflectiveOperationException {
        Map<String,Object> host=runtimeHost.snapshot();Object runtime=host.get("runtime");
        if(!"READY".equals(host.get("hostState"))||!(runtime instanceof Map<?,?>)
                ||!"IDLE".equals(((Map<?,?>)runtime).get("phase"))||((Map<?,?>)runtime).get("taskId")!=null
                ||Boolean.TRUE.equals(host.get("savedTaskPresent"))||Boolean.TRUE.equals(host.get("configuredStartPending"))
                ||host.get("configurationToken")!=null){throw new IllegalStateException("NEI工具只允许隔离世界无任务、无配置租约");}
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        if("nei_search".equals(request.action)){
            Object screen=client.currentScreen();String type=screen==null?"":screen.getClass().getName();
            if(!"net.minecraft.client.gui.inventory.GuiInventory".equals(type)&&!"codechicken.nei.recipe.GuiCraftingRecipe".equals(type)){
                throw new IllegalStateException("搜索需要当前原生库存或配方界面");
            }
            String query=request.args.get("query").getAsString();
            Class<?> config=Class.forName("codechicken.nei.NEIClientConfig");
            if(!Boolean.TRUE.equals(method(config,new Class<?>[0],"isEnabled").invoke(null))
                    ||!Boolean.FALSE.equals(method(config,new Class<?>[0],"isHidden").invoke(null))){throw new IllegalStateException("NEI未启用或已隐藏");}
            method(config,new Class<?>[]{String.class},"setSearchExpression").invoke(null,query);
            if(client.currentScreen()!=screen||!query.equals(method(config,new Class<?>[0],"getSearchExpression").invoke(null))){
                throw new IllegalStateException("原生搜索后界面或搜索词改变");
            }
            result.put("query",query);result.put("resultsReady",false);
        }else{
            DevNeiNavigationAction.Result opened="nei_open_gt_recipe".equals(request.action)
                    ?new DevNeiNavigationAction().runGt(request.args.get("registryName").getAsString(),request.args.get("damage").getAsInt(),request.args.get("handlerName").getAsString())
                    :new DevNeiNavigationAction().run(request.args.get("registryName").getAsString());
            result.put("registryName",opened.registryName);result.put("damage",opened.damage);result.put("handlerName",opened.handlerName);
            result.put("exactHandler",opened.exactHandler);result.put("delegateStable",opened.delegateStable);result.put("screenChanged",opened.screenChanged);
        }
        result.put("testOnly",true);result.put("inventoryChanged",false);return Collections.unmodifiableMap(result);
    }

    private Map<String, Object> runtimeCommand(DevFileBridge.Request request) throws ReflectiveOperationException {
        JsonObject args = request.args; String command;
        if ("runtime_start".equals(request.action)) {
            ExecutionPlan plan = new NeiPlanAdapter().capture(client.currentScreen());
            TaskConfiguration config = TaskConfiguration.fromData(jsonMap(args.get("configuration")));
            command = runtimeHost.enqueueStart(plan, config, java.util.UUID.randomUUID().toString(),
                    ExecutionPlan.Mode.valueOf(args.get("mode").getAsString()));
            display(null);
        } else if ("runtime_craft".equals(request.action) || "runtime_auto_workbench".equals(request.action)) {
            List<WorkbenchSelection> selected=WorkbenchSelection.capture(client.currentScreen());
            TaskConfiguration.Endpoint station=TaskConfiguration.Endpoint.fromData(jsonMap(args.get("station")));
            command="runtime_auto_workbench".equals(request.action)
                    ? runtimeHost.enqueueAutomaticWorkbench(selected,station) : runtimeHost.enqueueCraft(selected,station);
            display(null);
        } else if ("runtime_transfer".equals(request.action)) {
            Object count = jsonData(args.get("count"));
            if (!(count instanceof Long)) { throw new IllegalArgumentException("count必须为精确整数"); }
            command = runtimeHost.enqueueTransfer(TaskSession.Kind.valueOf(args.get("kind").getAsString()),
                    args.get("item").getAsString(), (Long) count,
                    TaskConfiguration.Endpoint.fromData(jsonMap(args.get("source"))),
                    TaskConfiguration.Endpoint.fromData(jsonMap(args.get("target"))));
        } else if ("runtime_pause".equals(request.action)) { command = runtimeHost.enqueuePause(); }
        else if ("runtime_finish".equals(request.action)) { command = runtimeHost.enqueueFinishBatch(); }
        else if ("runtime_auto_complete".equals(request.action)) { command = runtimeHost.enqueueAutomaticCompletion(); }
        else if ("runtime_resume".equals(request.action)) { command = runtimeHost.enqueueResume(); }
        else if ("runtime_restore".equals(request.action)) {
            command = runtimeHost.enqueueRestore(ExecutionPlan.Mode.valueOf(args.get("mode").getAsString()));
        } else if ("runtime_status".equals(request.action)) { return runtimeHost.snapshot(); }
        else { throw new IllegalArgumentException("不支持的产品运行命令"); }
        if (command == null) { throw new IllegalStateException("产品命令队列忙或世界身份未就绪"); }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("queuedCommandId", command); result.put("dispatched", false);
        return result;
    }
    private static void keys(JsonObject object, String... keys) {
        if (object.size() != keys.length) { throw new IllegalArgumentException("动作字段缺少或未知"); }
        for (String key : keys) { if (!object.has(key)) { throw new IllegalArgumentException("缺少动作字段" + key); } }
    }
    private static Map<String, Object> jsonMap(JsonElement element) {
        if (element == null || !element.isJsonObject()) { throw new IllegalArgumentException("需要严格对象"); }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) { result.put(entry.getKey(), jsonData(entry.getValue())); }
        return result;
    }
    private static Object jsonData(JsonElement element) {
        if (element == null || element.isJsonNull()) { return null; }
        if (element.isJsonObject()) { return jsonMap(element); }
        if (element.isJsonArray()) {
            List<Object> result = new ArrayList<Object>(); for (JsonElement item : element.getAsJsonArray()) { result.add(jsonData(item)); } return result;
        }
        if (element.getAsJsonPrimitive().isString()) { return element.getAsString(); }
        if (element.getAsJsonPrimitive().isBoolean()) { return element.getAsBoolean(); }
        String integer = element.getAsString();
        if (!integer.matches("-?(0|[1-9][0-9]*)")) { throw new IllegalArgumentException("不接受浮点或指数数量"); }
        return Long.valueOf(integer);
    }

    private static String safeMessage(Throwable error) {
        Throwable cause = error.getCause() == null ? error : error.getCause();
        String message = cause.getMessage();
        return message == null ? cause.getClass().getSimpleName() : message.substring(0, Math.min(300, message.length()));
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try { Field found = current.getDeclaredField(name); found.setAccessible(true); return found; }
            catch (NoSuchFieldException ignored) { /* 查找继承字段。 */ }
        }
        throw new NoSuchFieldException(name);
    }

    private static Field aliasedField(Class<?> type, String... names) throws NoSuchFieldException {
        for (String name : names) {
            try { return field(type, name); }
            catch (NoSuchFieldException ignored) { /* 兼容两套命名。 */ }
        }
        throw new NoSuchFieldException(names[0]);
    }

    private static Method method(Class<?> type, Class<?>[] args, String... names) throws NoSuchMethodException {
        for (String name : names) {
            try { return type.getMethod(name, args); }
            catch (NoSuchMethodException ignored) { /* MCP/SRG兼容。 */ }
        }
        throw new NoSuchMethodException(names[0]);
    }
}
