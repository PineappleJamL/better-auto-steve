package org.betterautosteve.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import org.betterautosteve.network.TreeInventorySync;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.GtSteamFurnaceInventory;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.client.GuiIngameForge;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import org.apache.logging.log4j.Logger;

/** 原生配置入口：独立位置草稿，不接触运行任务配置或任何库存。 */
public final class ConfigurationClient implements AutoCloseable {
    private static volatile java.lang.ref.WeakReference<ConfigurationClient> latest=new java.lang.ref.WeakReference<ConfigurationClient>(null);
    private volatile Map<String,Object> published=Collections.emptyMap();
    private final TaskRuntimeHost host;
    private final ConfigurationCamera camera;
    private final ConfigurationSession session;
    private final NativeUi ui;
    private final ConfigurationKeys keys;
    private final TaskControlClient taskControls;
    private final InputFailures inputFailures=new InputFailures();
    private ConfigurationContainerHandoff treeHandoff;
    private ConfigurationContainerHandoff.Ticket treeHandoffTicket;
    private ConfigurationContainerHandoff returnedTreeHandoff;
    private PendingConfigurationEntry configurationEntry;
    private Object openingReviewScreen;
    private Integer pendingReviewRecipeId;
    private SerialRoute.Node reviewedInputSlot;
    private Object blockedEntryScreen;
    private String bookmarkEpisode;
    private NeiSupplyCatalog.BookmarkObserver bookmarkObserver;
    private final BookmarkBadges bookmarkBadges=new BookmarkBadges();
    private final BookmarkBadgeRenderer badgeRenderer=new BookmarkBadgeRenderer();
    private final Logger log;
    private final Path directory;
    private final ThreadPoolExecutor files=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(2),action->{Thread thread=new Thread(action,"betterautosteve-position-draft");thread.setDaemon(true);return thread;},
            new ThreadPoolExecutor.AbortPolicy());
    private ConfigurationDraft draft,baseline;
    private Object menu;
    private ConfigurationMenuLayout menuLayout;
    private List<Object> menuButtons=Collections.emptyList();
    private Future<Path> saving;
    private ConfigurationDraft savingDraft;
    private String notice="",savedName="";
    private int selected;
    private boolean closed;
    private int refresh;
    private long inputActions;
    private String lastInputAction="NONE";
    private int observedConfigureKey,observedMarkKey;
    private List<String> hudLines=Collections.emptyList(),menuLines=Collections.emptyList();
    private List<String> protocolHud=Collections.emptyList();
    private boolean protocolRenderFailed;
    private enum Page { POSITIONS, NODE, STORAGE, SLOTS, WORKBENCH, FURNACE, FLUID }
    private boolean retryReadCommit,readCommitFailed;
    private ConfigurationRead.Result objectCapabilities;
    private ConfigurationDraft.Marker capabilitiesMarker;
    private Page page=Page.POSITIONS;
    private StationBindings bindings,bindingBaseline;
    private List<WorkbenchSelection> workbenchChoices=Collections.emptyList();
    private List<FurnaceSelection> furnaceChoices=Collections.emptyList();
    private List<GenericMachineSelection> machineChoices=Collections.emptyList();
    private Map<Integer,NeiPlanAdapter.MachineOutputs> treeMachineOutputs=Collections.emptyMap();
    private String serialTreeScope;
    private boolean serialLegacyEligible;
    private Map<Integer,Integer> treeCircuitDefaults=Collections.emptyMap();
    private int nodeIndex,roleIndex,detailSlot,inventoryPage,fluidIndex;
    private static final String[] ROLES={"材料来源","成品去向","工作台","其它机器输入（待适配）","其它机器输出（待适配）","返还位置（待适配）"};
    private final Set<Integer> selectedSlots=new LinkedHashSet<Integer>();
    private ConfigurationRead.Request readRequest;
    private ConfigurationRead.Result readResult;
    private boolean saveAfterRead;
    private boolean showGrid;
    private Future<Path> bindingSaving;
    private StationBindings savingBindings;
    private String bindingSavingToken;
    private Future<StationBindings.Latest> restoring;
    private long restoringStartedNanos;
    private Future<StationBindings.Latest> treeSavedLoading;
    private long treeSavedLoadStartedNanos;
    private Object treeSavedScreen;
    private Object treeSavedMath;
    private RecipeTreeSnapshot treeSavedSnapshot;
    private String treeSavedScope;
    private StationBindings treeSavedExpected;
    private StationBindings.Latest treeSavedProjectionFallback;
    private NeiPlanAdapter.ConfigurationCapture treeSavedStrictCapture;
    private final TreeSavedLoadGate treeSavedGate=new TreeSavedLoadGate();
    private boolean autoRestorePending;
    private boolean persistenceFailed;
    private StationBindings restoringAgainst;
    private String restoringToken;
    private Object restoringMenu;
    private ConfigurationDraft restoringDraft;
    private Object importScreen,importButton;
    private StationBindings cachedBindings;
    private Map<String,Object> cachedBindingData;
    private final TreePickHint pickHint=new TreePickHint();
    private final TreeConfigurationFlow treeFlow=new TreeConfigurationFlow();
    private NeiTreeBridge tree;
    private TreeConfigurationLayout treeLayout;
    private TreeConfigurationRenderer treeRenderer;
    private long treeReadGeneration;
    private boolean treeLeaf;
    private String treeIngredient="";
    private StationBindings treeStatusBindings,treeStatusBaseline;
    private Map<Integer,String> treeStates=Collections.emptyMap();
    private Map<Integer,String> treeSummaries=Collections.emptyMap();
    private long treeDrawSamples,treeDrawNanos,treeDrawMaxNanos;
    private long treeRebindCount;
    private long treeConsumedClicks,treeNodeClicks,treeBadgeClicks;
    private String treeLastClick="NONE";
    private NativeContainerConfigurationClient nativeWindow;
    private SerialNativeSlotPicker nativeSerialPicker;
    private TaskConfiguration.Endpoint nativeSerialSelection;
    private NativeMachineEditor nativeEditor;
    private NativeFluidMachineEditor nativeFluidEditor;
    private final TaskRunInputLock taskRunInput;
    private boolean runFeedbackFailed;
    private NativeFluidConfigurationSave nativeFluidSave;
    private StationBindings sourceDiscoveryOriginal;
    private ConfigurationRead.Result sourceInventoryRead;
    private NativeMachineConfigurationPanel nativePanel;
    private ConfigurationRead.Request nativeRequest;
    private StationBindings nativeBindings;
    private FurnaceSelection nativeChoice;
    private GenericMachineSelection nativeMachineChoice;
    private ConfigurationDraft.Marker nativeMarker;
    private long nativeGeneration;
    private boolean nativeClosing,nativeSave;
    private String nativeFailure="";
    private boolean nativeExit;
    private boolean nativeOpenPending;
    private boolean manualOpenPressed;
    private WorldConfigurationPanel objectPanel;
    private WorldConfigurationPanel.View objectView;
    private WorldConfigurationPanel.Layout objectLayout,overviewLayout;
    private WorldConfigurationOverlay worldOverlay;
    private WorldConfigurationOverlay.Scene worldScene;
    private StationBindings objectMenuBindings,sceneBindings;
    private ConfigurationDraft.Marker objectMenuMarker,sceneMarker;
    private long objectMenuGeneration;
    private int objectMenuNode,sceneNode=-1;
    private boolean objectPurposeChosen;
    private String selectedObjectLabel="已选对象";
    // 新图按完成的垂直切片接入；全套模式和自动面接通前不替换正式入口。
    private final boolean logisticsGraphEnabled=true;
    private Object graphScreen;
    private StationBindings graphBindings;
    private LogisticsConfigurationGraph graph;
    private ConfigurationGraphLayout graphLayout;
    private ConfigurationGraphPanel graphPanel;
    private ConfigurationGraphPanel.View graphView;
    private String graphSelected="";
    private boolean graphDetail;
    private Map<String,ConfigurationGraphPanel.NodeVisual> graphNodeVisuals=Collections.emptyMap();
    private Method graphDrawStack;
    private boolean graphAdding,graphDragging,graphDetailScrollDragging;
    private StorageProfileMenu profileMenu;
    private StorageProfiles profileLibrary;
    private Future<StorageProfileOperation> profileIo;
    private StationBindings profileOwner;
    private String profileToken,profileScope;
    private ConfigurationDraft profileOriginalDraft;
    private int profileOriginalSelected;
    private String graphMovingNode;
    private double graphMoveStart,graphMoveStartY;
    private int graphWidth,graphHeight,graphScale,graphReturnTicks;
    private double graphMouseX,graphMouseY;
    private double graphDetailScrollOffset;
    private LogisticsConfigurationGraph.Kind graphDraftKind;
    private String graphBindingNodeId;
    private int graphDraftRecipe=-1,graphRecipePage;
    private boolean graphPicking;
    private String graphFailure="";
    private int graphFailureScroll;
    private int graphDetailScroll;
    private static final int SERIAL_PICK=40,SERIAL_AMOUNT=41,SERIAL_DONE=42,SERIAL_CANCEL=43,
            SERIAL_RESOURCES=44,SERIAL_PREVIOUS=45,SERIAL_NEXT=46,SERIAL_SLOT_PREVIOUS=47,SERIAL_SLOT_NEXT=48,
            SERIAL_CATALOG=49,SERIAL_SIDE_START=60,SERIAL_RESOURCE_START=3000,SERIAL_SLOT_START=4000,SERIAL_PAGE_SIZE=6;
    private SerialRoute serialRoute,serialGraphRoute,serialSavingRoute,serialFailedSubmission;
    private Future<SerialRoute> serialLoading;
    private Future<SerialRoute> serialSaving;
    private int serialRecipeId=-1,serialPreviewRecipe=-1;
    private NeiRecipeTreePicker serialTreePicker;
    private RecipeSupplyLinks recipeLinks;
    private NeiConfigurationShortcuts neiConfigurationShortcuts;
    private NativeConfigurationPreInput recipeViewInput;
    private ConfigurationContainerHandoff recipeViewHandoff;
    private Object recipeViewRoot,recipeViewPage;
    private SerialRoute serialTreeTooltipRoute;
    private int serialTreeTooltipRecipe=-2;
    private Object serialTreeTooltipStack;
    private SupplyMaterial serialTreeTooltipMaterial;
    private List<String> serialTreeTooltipLines=Collections.emptyList();
    private boolean serialRecipePicker=true,serialCapacityRebind;
    private ExecutionPlan serialQuantityPlan;
    private SerialRoute serialQuantityRoute;
    private Map<Integer,Long> serialQuantityRuns=Collections.emptyMap();
    private Map<Integer,String> serialBatchPreviews=Collections.emptyMap();
    private static final int MACHINE_OUTPUT_PRODUCT_START=12000;
    private boolean serialLoadAttempted,serialPicking,serialResources,serialAmountFocused,serialReceiverDetail;
    private SerialRoute.Node serialDraft,serialSubmittedDraft;
    private String serialSubmittedAmount;
    private SerialItemInputDraft pendingInputs;
    private CatalystEditorDraft catalystDraft;
    private String catalystSlotIdentity;
    private SerialRoute.Node serialCollectionRoot;
    private static final int COLLECT_RESOURCES=8100,COLLECT_SLOT=8102,COLLECT_PORT=8103,
            COLLECT_DELETE_RESOURCE=8300,COLLECT_DELETE_SLOT=8400,COLLECT_DELETE_PORT=8500;
    private List<String> serialCandidates=Collections.emptyList();
    private int serialCandidateRecipeId=-1;
    private List<ExecutionPlan.Step> serialCraftSteps=Collections.emptyList();
    private Object serialResourceSample;
    private int serialResourcePage,serialSlotPage,serialSide;
    private String serialAmountText="";
    private boolean serialAmountReplace;
    private ConfigurationRead.Result serialSlots;
    private NativeOutputItemPicker serialItemCatalog;
    private SerialItemSamples serialSamples;
    private BoundedWalkingNavigator pickNavigator;
    private int[] approachTarget;
    private List<int[]> approachStands;
    private Object approachTile;
    private String approachToken;
    private final Thread clientThread=Thread.currentThread();
    private int[] requiredPlayerTarget;
    private SerialLayoutSlotPicker remoteSlotPicker;
    private Object remoteSlotTile;
    private ConfigurationRead.Request remoteSlotRead;
    private static final int ORDER_SAVE=7004,ORDER_CANCEL=7005,
            STEP_UP=7006,STEP_DOWN=7007,RESELECT_SLOT=7011;
    private SerialRoute serialOrderDraft;
    private String serialSaveError="",serialSaveFailure="",serialDestination="",serialAfterSave="",pendingReviewNodeId="";
    private boolean serialSavingOrder,serialFailedOrder;
    private int serialCursor;
    private SerialRoute.Node serialPickBaseline;
    // 只在新增后直接进入的这一次选机有效，回编辑重选不再自动提交。
    private SerialRoute.Node defaultPick;
    private SerialRoute serialPreviewRoute,serialPreviewBase;
    private SerialRoute.Node serialPreviewNode;
    private String serialLimitIdentity="";
    private int serialLimit;
    private boolean serialEndpointNeedsReview;
    private Future<SerialRoute> serialRecovery;
    private SerialRoute serialRecoveryExpected;
    private boolean serialConflict,serialRecoveringOrder;
    private SerialRoute serialFailedRoute;
    private String serialPendingDeleteId="";
    private SerialRoute serialDeleteBaseRoute;
    private final List<SerialViewBookmark> serialBookmarks=new ArrayList<SerialViewBookmark>();
    private static final class SerialViewBookmark {
        final StationBindings context;final String selected;final ConfigurationGraphLayout layout;
        SerialViewBookmark(StationBindings context,String selected,ConfigurationGraphLayout layout){
            this.context=context;this.selected=selected;this.layout=layout;
        }
        boolean matches(StationBindings value){return context.worldKey.equals(value.worldKey)&&context.playerUuid.equals(value.playerUuid)
                &&context.dimension==value.dimension&&StationBindings.sameConfigurationTree(context.plan,value.plan);}
    }

    private final TreeCaptureDiagnostics treeCaptureDiagnostics = new TreeCaptureDiagnostics();

    private NeiPlanAdapter.RouteSelections captureTreeRoutes(Object screen, String snapshotId, String entry, boolean manual)
            throws ReflectiveOperationException {
        return captureTreeCapture(screen,snapshotId,entry,manual).routes;
    }

    private RecipeTreeSnapshot captureTreeSnapshot(Object screen,String snapshotId)throws ReflectiveOperationException {
        Object[] identity=nativeIdentity();Map<String,Object> state=host.snapshot();
        RecipeTreeSnapshot snapshot=new NeiPlanAdapter().captureTreeSnapshot(screen,snapshotId);
        requireNativeIdentity(identity,state);return snapshot;
    }

    private NeiPlanAdapter.ConfigurationCapture captureTreeCapture(Object screen,String snapshotId,String entry,boolean manual)
            throws ReflectiveOperationException {
        long started=System.nanoTime();
        try {
            return new NeiPlanAdapter().captureLogisticsFields(screen,snapshotId);
        } catch (ReflectiveOperationException rejected) {
            if (TreeCaptureDiagnostics.hasDetail(rejected)) {
                int group = -1;
                try { group = NativeUi.field(screen.getClass(), "groupId").getInt(screen); }
                catch (ReflectiveOperationException | RuntimeException ignored) { /* 日志取证失败不改变路线拒绝。 */ }
                String detail = treeCaptureDiagnostics.report(entry, manual, group, snapshotId, rejected, System.nanoTime());
                if (detail != null) { log.warn(detail); }
            }
            throw rejected;
        } finally {
            tracePerformance("NEI路线捕获:"+entry,started);
        }
    }

    private void tracePerformance(String stage,long started){
        tracePerformance(stage,started,8000000L);
    }
    private void tracePerformance(String stage,long started,long thresholdNanos){
        long elapsed=System.nanoTime()-started;
        if(elapsed>=thresholdNanos){log.info("event=config_performance stage={} elapsedNs={} thread={}",stage,elapsed,Thread.currentThread().getName());}
    }

    public ConfigurationClient(TaskRuntimeHost host,Path instance,Logger log) throws ReflectiveOperationException {
        this.host=host;this.log=log;directory=instance.resolve("config").resolve("gtnhwalking").resolve("positions");
        camera=new ConfigurationCamera();ui=new NativeUi();
        taskRunInput=new TaskRunInputLock(host,ui);
        keys=new ConfigurationKeys(new ConfigurationKeys.Access(){
            public int code(ConfigurationKeys.Action action){return ui.code(action==ConfigurationKeys.Action.CONFIGURE?ui.configure:ui.mark);}
            public int takePresses(ConfigurationKeys.Action action){return ui.takePresses(action==ConfigurationKeys.Action.CONFIGURE?ui.configure:ui.mark);}
            public boolean down(ConfigurationKeys.Action action){return ui.down(action==ConfigurationKeys.Action.CONFIGURE?ui.configure:ui.mark);}
        });
        session=new ConfigurationSession(new ConfigurationSession.Ports(){
            public String begin(){return treeFlow.active()?host.beginTreeConfiguration():host.beginConfiguration();}
            public boolean ready(String token){return host.configurationReady(token);}
            public void prepare()throws Exception{
                if(treeHandoff!=null){
                    if(!treeHandoff.valid(treeHandoffTicket)){throw new IllegalStateException("原窗口关闭后客户端身份或界面变化；未启用配置");}
                    treeHandoff=null;treeHandoffTicket=null;
                }
            }
            public Object openCamera()throws Exception{return camera.open();}
            public Object failedCamera(){return camera.pendingCleanup();}
            public boolean validCamera(Object value)throws Exception{return camera.valid((ConfigurationCamera.Lease)value);}
            public void closeCamera(Object value)throws Exception{camera.close((ConfigurationCamera.Lease)value);}
            public void end(String token){host.endConfiguration(token);}
        });
        taskControls=new TaskControlClient(host,ui,()->session.phase()==ConfigurationSession.Phase.CLOSED&&session.camera()==null,
                (source,snapshotId)->{
                    Object[] identity=nativeIdentity();Map<String,Object> state=host.snapshot();
                    ExecutionPlan current=captureTreeRoutes(source,snapshotId,"任务预览",false).plan;
                    requireNativeIdentity(identity,state);return current;
                });
        taskControls.setSavedReadGate(treeSavedGate);
        taskControls.setSnapshotCapture(this::captureTreeSnapshot);
        taskControls.setCraftCapture((source,snapshotId)->{
            Object[] identity=nativeIdentity();Map<String,Object> state=host.snapshot();
            NeiPlanAdapter.RouteSelections routes=captureTreeRoutes(source,snapshotId,"确认合成配方",false);
            requireNativeIdentity(identity,state);
            return routes;
        });
        taskRunInput.setRouteReview(this::reviewSerialRoute);
        taskRunInput.setSupplyBookmarkSource(taskControls::reviewSource);
        // 在FML初始化阶段注册，使游戏后续正常加载用户键位；不能等到首次点树时才注册。
        tree=createTreeBridge();
        latest=new java.lang.ref.WeakReference<ConfigurationClient>(this);
    }
    private NeiTreeBridge createTreeBridge()throws ReflectiveOperationException {
        return new NeiTreeBridge(new NeiTreeBridge.Listener(){
            public boolean enabled(Object source){return treeFlow.phase()==TreeConfigurationFlow.Phase.TREE&&treeFlow.canEdit(source)&&session.editing();}
            public boolean click(int x,int y){try{boolean consumed=treeClick(x,y);if(consumed){treeConsumedClicks++;}return consumed;}catch(Exception|LinkageError failure){fail(failure);return true;}}
            public boolean scroll(int x,int y,int delta){return overviewLayout!=null&&x>=overviewLayout.left&&x<overviewLayout.width&&y>=overviewLayout.top&&y<overviewLayout.top+overviewLayout.panelHeight*overviewLayout.zoom;}
            public void blockedInput(boolean mouse)throws ReflectiveOperationException {
                if(!mouse&&((Number)Class.forName("org.lwjgl.input.Keyboard").getMethod("getEventKey").invoke(null)).intValue()==1){
                    if(configurationEntry!=null){
                        if(configurationEntry.review!=null){host.dismissBindings(configurationEntry.review);}
                        releaseConfigurationEntry(configurationEntry);configurationEntry=null;
                    }
                    taskControls.cancelPendingEntry();notice="已取消窗口确认；未开始任务";ui.chat(notice);
                }
            }
        });
    }
    public static Map<String,Object> observations(){ConfigurationClient value=latest.get();return value==null?Collections.<String,Object>emptyMap():value.published;}
    static final class InputFailures {
        private String failed;
        boolean retry(String signature){if(signature.equals(failed)){return false;}failed=null;return true;}
        void failed(String signature){failed=signature;}
    }
    private void readInput(Map<String,Object> state) {
        String signature="unavailable";
        ConfigurationKeys.Action action;
        try {
            if(importScreen!=null&&ui.screen()!=importScreen){importScreen=null;importButton=null;}
            observedConfigureKey=ui.code(ui.configure);observedMarkKey=ui.code(ui.mark);
            signature=observedConfigureKey+":"+observedMarkKey;
            if(!inputFailures.retry(signature)){keys.invalidate();return;}
            String world=string(state,"worldKey"),episode=string(state,"episode"),player=string(state,"playerUuid");
            String identity=world==null||episode==null||player==null?null:world+":"+episode+":"+player+":"+state.get("dimension");
            action=keys.tick(identity,ui.screen()!=null);
        }catch(Exception | LinkageError error){
            // ui.code/screen也可能在Keys之前失败；不能让同码恢复重放故障期间积压的按下计数。
            keys.invalidate();
            if(inputFailures.retry(signature)){inputFailures.failed(signature);fail(error);}
            return;
        }
        // 草稿上限、保存和镜头等业务失败不能污染按键签名，否则合法绑定将永久失效。
        try{dispatchInput(action);}catch(Exception | LinkageError error){keys.invalidate();fail(error);}
        // 输入失效不提前返回主tick：原镜头清理/确认文件观察仍必须执行。
    }
    private void dispatchInput(ConfigurationKeys.Action action)throws Exception {
            if(action==ConfigurationKeys.Action.NONE){return;}
            if(readRequest!=null&&readResult==null||restoring!=null){return;}
            inputActions++;lastInputAction=action.name();
            if(treeFlow.active()){
                if(treeFlow.phase()==TreeConfigurationFlow.Phase.WORLD){
                    if(action==ConfigurationKeys.Action.MARK){mark();}
                    else if(action==ConfigurationKeys.Action.CONFIGURE){
                        treeFlow.returned();
                        if(serialPicking){cancelSerialPick();}
                        else if(profileOriginalDraft!=null){returnToProfile();}
                        else if(graphScreen!=null){cancelGraphDraft();showGraph();}
                        else{resumeTree();}
                    }
                }
                return;
            }
            if(action==ConfigurationKeys.Action.CONFIGURE) {
                if(session.phase()==ConfigurationSession.Phase.CAMERA||session.phase()==ConfigurationSession.Phase.PLAYER){showMenu();}
                else if(session.phase()==ConfigurationSession.Phase.CLOSED){begin();}
            } else if(session.phase()==ConfigurationSession.Phase.CAMERA||session.phase()==ConfigurationSession.Phase.PLAYER){mark();}
    }
    @SubscribeEvent(priority=cpw.mods.fml.common.eventhandler.EventPriority.HIGHEST)
    public void mouse(MouseEvent event) {
        Object screen;
        try{screen=ui.screen();if(TaskRunInputLock.owns(screen)||configurationEntry!=null&&configurationEntry.screen==screen||taskControls.pendingEntry(screen)){event.setCanceled(true);return;}}
        catch(ReflectiveOperationException error){fail(error);return;}
        // 配置世界点选只标记准星方块，不向角色发送攻击或使用动作。
        boolean containerWorld=session.phase()==ConfigurationSession.Phase.CONTAINER&&screen==null;
        boolean playerWorld=playerConfigurationWorld(session.phase(),treeFlow.phase(),screen);
        boolean playerSelection=playerSelectionWorld(session.phase(),treeFlow.phase(),screen);
        if((session.phase()==ConfigurationSession.Phase.CAMERA||containerWorld||playerWorld)&&menu==null&&event.button>=0&&event.button<=2){
            if(containerWorld&&event.button==1){
                try{if(manualMachineClick(event.buttonstate)){return;}}
                catch(ReflectiveOperationException error){event.setCanceled(true);fail(error);return;}
            }
            event.setCanceled(true);
            if(playerSelection&&event.button==0&&event.buttonstate){
                try{mark();}catch(Exception|LinkageError error){fail(error);}
            }
        }
    }
    static boolean playerConfigurationWorld(ConfigurationSession.Phase mode,TreeConfigurationFlow.Phase treePhase,Object screen){
        // 关系图和原生窗口交接期间也拦截世界输入，旧位置选择则允许角色左键标记。
        return mode==ConfigurationSession.Phase.PLAYER&&screen==null;
    }
    static boolean playerSelectionWorld(ConfigurationSession.Phase mode,TreeConfigurationFlow.Phase treePhase,Object screen){
        return playerConfigurationWorld(mode,treePhase,screen)
                &&(treePhase==TreeConfigurationFlow.Phase.WORLD||treePhase==TreeConfigurationFlow.Phase.CLOSED);
    }
    private boolean manualMachineClick(boolean pressed)throws ReflectiveOperationException {
        if(host.remoteSession()){return false;}
        if(!pressed&&manualOpenPressed){return true;}
        if(manualOpenPressed||nativeMachineChoice==null&&nativeSerialPicker==null||!nativeContext()||nativeClosing){return false;}
        NativeConfigurationWindow.Ticket ticket=host.nativeConfigurationWindow(nativeRequest.token);
        if(ticket==null||ticket.state!=NativeConfigurationWindow.State.WAITING){return false;}
        Object hit=NativeUi.field(ui.minecraft.getClass(),"objectMouseOver","field_71476_x").get(ui.minecraft);
        if(hit==null){return false;}
        Object type=NativeUi.field(hit.getClass(),"typeOfHit","field_72313_a").get(hit);
        manualOpenPressed=type instanceof Enum<?> &&"BLOCK".equals(((Enum<?>)type).name())
                &&NativeUi.field(hit.getClass(),"blockX","field_72311_b").getInt(hit)==nativeRequest.x
                &&NativeUi.field(hit.getClass(),"blockY","field_72312_c").getInt(hit)==nativeRequest.y
                &&NativeUi.field(hit.getClass(),"blockZ","field_72309_d").getInt(hit)==nativeRequest.z;
        return manualOpenPressed;
    }
    private Object resumingTree;
    private volatile java.lang.ref.WeakReference<Object> syncHandler=new java.lang.ref.WeakReference<>(null);
    private volatile java.lang.ref.WeakReference<TreeWindowTransactions> treeClicks=new java.lang.ref.WeakReference<>(null);

    @SuppressWarnings("rawtypes")
    @SubscribeEvent public void treeChannel(cpw.mods.fml.common.network.FMLNetworkEvent.CustomPacketRegistrationEvent event){
        if(!event.side.isClient()||!event.registrations.contains(TreeInventorySync.CHANNEL)){return;}
        try{
            Object handler=event.getClass().getField("handler").get(event);
            if("REGISTER".equals(event.operation)){syncHandler=new java.lang.ref.WeakReference<>(handler);}
            else if(syncHandler.get()==handler){syncHandler.clear();}
        }catch(ReflectiveOperationException error){log.warn("无法确认背包同步通道",error);}
    }
    private void recoverTreeClicks(){
        TreeWindowTransactions tracker=treeClicks.get();
        if(tracker==null||!tracker.recovering()||!tracker.due()){return;}
        try{
            Object player=ui.player.get(ui.minecraft);
            Object screen=ui.screen();
            Object inventory=ConfigurationContainerHandoff.idleInventory(player,screen);
            if(inventory==null||TaskRunInputLock.active()||tracker!=TreeWindowTransactions.current(ui.minecraft)
                    ||Boolean.TRUE.equals(RemoteWindow.read(ui.minecraft,"isGamePaused","func_147113_T"))){
                tracker.cancelSync();return;
            }
            Object handler=RemoteWindow.read(ui.minecraft,"getNetHandler","func_147114_u");
            if(handler!=syncHandler.get()&&!(Boolean)ui.singleplayer.invoke(ui.minecraft)){tracker.unsupported();return;}
            short action=(Short)NativeContainerConfigurationClient.field(inventory,"transactionID","field_75150_e");
            int dimension=(Integer)NativeContainerConfigurationClient.field(player,"dimension","field_71093_bK");
            long token=tracker.recover(inventory,action);
            if(token!=0){TreeInventorySync.request(token,dimension);}
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            tracker.cancelSync();log.warn("未能核实背包同步，保留合成树点击保护",error);
        }
    }
    @SubscribeEvent public void connected(cpw.mods.fml.common.network.FMLNetworkEvent.ClientConnectedToServerEvent event){
        try{
            TreeWindowTransactions tracker=TreeWindowTransactions.attach(event.getClass().getField("manager").get(event));
            treeClicks=new java.lang.ref.WeakReference<>(tracker);
            TreeInventorySync.client(TreeWindowTransactions::received);
        }
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){log.warn("无法监听原生窗口点击回执",error);}
    }
    @SubscribeEvent(priority=cpw.mods.fml.common.eventhandler.EventPriority.HIGHEST)
    public void enteringTree(net.minecraftforge.client.event.GuiOpenEvent event){
        Object target;
        try{target=event.getClass().getField("gui").get(event);}
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){log.warn("无法识别目标界面",error);return;}
        if(!NeiTreeBridge.isTreeScreen(target)||target==resumingTree){return;}
        try{
            if(session.phase()!=ConfigurationSession.Phase.CLOSED||saving!=null||bindingSaving!=null
                    ||serialSaving!=null||profileIo!=null||configurationEntry!=null||taskControls.pendingEntry(ui.screen())){
                throw new IllegalStateException("请先完成或取消当前编辑，等待保存或窗口确认");
            }
            TreeWindowTransactions transactions=TreeWindowTransactions.current(ui.minecraft);
            ConfigurationContainerHandoff.beforeTree(ui.minecraft,ui.screen(),transactions);
            ConfigurationContainerHandoff.rememberTree(ui.minecraft,target,transactions);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            event.setCanceled(true);notice="合成树未打开："+rootMessage(error);ScreenNotice.show(notice);
        }
    }
    private void begin() throws Exception {
        long performanceStarted=System.nanoTime();
        if(saving!=null||bindingSaving!=null){notice="草稿仍在保存，请稍候";ui.chat(notice);return;}
        if(!(Boolean)ui.singleplayer.invoke(ui.minecraft)&&!host.remoteSession()){notice="配置世界身份尚未就绪";ui.chat(notice);return;}
        Map<String,Object> state=host.snapshot();
        String world=string(state,"worldKey"),episode=string(state,"episode"),player=string(state,"playerUuid");
        if(world==null||episode==null||player==null||!(state.get("dimension") instanceof Number)){notice="真实世界身份尚未就绪";ui.chat(notice);return;}
        int dimension=((Number)state.get("dimension")).intValue();
        draft=ConfigurationDraft.empty(world,episode,player,dimension);baseline=draft;bindingBaseline=bindings;selected=0;savedName="";clearRead();
        session.open(world,episode,player,dimension,false);notice=session.reason();
        if(session.phase()==ConfigurationSession.Phase.CLOSED){ui.chat(notice);}
        tracePerformance("配置入口准备",performanceStarted);
    }
    @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
        if(event.phase!=TickEvent.Phase.END||closed){return;}
        recoverTreeClicks();
        try {
            if(returnedTreeHandoff!=null){
                try{if(returnedTreeHandoff.finishTreeReturn(ui.screen())){returnedTreeHandoff=null;}}
                catch(ReflectiveOperationException|RuntimeException|LinkageError error){
                    returnedTreeHandoff=null;log.warn("原合成树退出时无法确认本地容器；未重试关闭",error);
                }
            }
            Map<String,Object> taskState=host.snapshot();
            protocolHud=protocolHud(protocolHud,Boolean.TRUE.equals(taskState.get("remote")),RemoteProtocolClient.status());
            refreshBookmarkIdentity(taskState);
            treeSavedGate.observeContext(taskState);
            try{taskRunInput.tick(taskState);}
            catch(ReflectiveOperationException|RuntimeException|LinkageError error){
                taskRunInput.failed(error);
                host.enqueuePause(string(taskState,"episode"),taskState.get("serialSupplyRunId"));
                throw error;
            }
            serviceConfigurationEntry();
            if(bindings!=null&&!bindingContext(host.snapshot())){bindings=null;bindingBaseline=null;workbenchChoices=Collections.emptyList();furnaceChoices=Collections.emptyList();machineChoices=Collections.emptyList();clearRead();}
            readInput(host.snapshot());
            if(session.phase()!=ConfigurationSession.Phase.CLOSED){
                if(treeHandoff!=null&&!treeHandoff.valid(treeHandoffTicket)){session.close();notice="等待原窗口关闭时界面或玩家变化；配置未开始，不重复关闭";}
                Map<String,Object> state=host.snapshot();ConfigurationSession.Phase previous=session.phase();
                session.tick(string(state,"worldKey"),string(state,"episode"),string(state,"playerUuid"),
                        state.get("dimension") instanceof Number?((Number)state.get("dimension")).intValue():Integer.MIN_VALUE);
                if(previous!=session.phase()){
                    notice=session.reason();
                    if(session.phase()==ConfigurationSession.Phase.CLOSING
                            ||session.phase()==ConfigurationSession.Phase.CLOSED&&previous!=ConfigurationSession.Phase.CLOSING){ui.chat(notice);}
                }
                if(session.phase()==ConfigurationSession.Phase.CLOSED){if(menu!=null&&ui.screen()==menu){ui.display(null);}menu=null;draft=null;baseline=null;stopTree();}
                else if(menu!=null&&ui.screen()!=menu&&!recoverClosedObjectPanel()){menu=null;page=Page.POSITIONS;clearRead();}
                else if(!treeFlow.active()&&(session.phase()==ConfigurationSession.Phase.CAMERA||session.phase()==ConfigurationSession.Phase.PLAYER)&&menu==null&&ui.screen()!=null){exit();}
            }
            tickNativeWindow();
            tickTree();
            observeTreeSavedConfiguration();
            if(session.phase()==ConfigurationSession.Phase.CLOSED&&refresh%4==0&&NeiTreeBridge.isTreeScreen(ui.screen())){
                try{ensureTreeSavedConfiguration(ui.screen());}
                catch(Exception|LinkageError rejected){notice="本树保存配置未能显示："+rootMessage(rejected)+"；请核对原路线、数量或重新打开配置";taskControls.rememberSaved(null,"");}
            }
            if(saving!=null&&saving.isDone()) {
                Future<Path> result=saving;saving=null;
                try {
                    Path saved=result.get();
                    if(draft!=null&&draft==savingDraft&&session.phase()!=ConfigurationSession.Phase.CLOSED){
                        baseline=draft;savedName=saved.getFileName().toString();notice="位置草稿已保存；库存仍未扫描";
                    }
                }catch(Exception error){if(draft==savingDraft&&session.phase()!=ConfigurationSession.Phase.CLOSED){notice="位置草稿保存失败；未修改任务";ui.chat(notice);}log.warn("位置草稿保存失败",error);}
                finally{savingDraft=null;}
            }
            if(bindingSaving!=null&&bindingSaving.isDone()){
                Future<Path> result=bindingSaving;bindingSaving=null;
                boolean current=bindings==savingBindings&&bindingContext(host.snapshot())&&bindingSavingToken!=null&&bindingSavingToken.equals(session.token())&&session.editing();
                try{Path path=result.get();if(current){bindingBaseline=bindings;baseline=draft;persistenceFailed=false;notice="配置已保存；可继续选对象，结束后在原树开始自动任务";savedName=path.getFileName().toString();taskControls.rememberSaved(bindings,savedName,serialTreeScope);}}
                catch(Exception error){if(current){persistenceFailed=true;notice="配置保存失败："+rootMessage(error)+"；原保存保留，请重试保存或取消此修改";}log.warn("计划配置保存失败",error);}
                finally{savingBindings=null;bindingSavingToken=null;}
                if(current&&graphScreen!=null){showGraph();}
                else if(current&&treeFlow.active()&&treeFlow.phase()==TreeConfigurationFlow.Phase.OBJECT){showObjectPanel();}
            }
            if(restoring!=null&&restoring.isDone()){
                Future<StationBindings.Latest> result=restoring;restoring=null;
                long restoreStarted=restoringStartedNanos;
                boolean current=bindings==restoringAgainst&&draft==restoringDraft&&ownedEditor(restoringMenu)&&bindingContext(host.snapshot())&&restoringToken!=null&&restoringToken.equals(session.token())&&session.editing();
                try{
                    StationBindings.Latest loaded=result.get();
                    if(current&&loaded==null){notice="本树暂无保存配置；点选对象开始配置，已有任务不会自动启动";}
                    if(current&&loaded!=null){
                        ConfigurationDraft restoredDraft=restoreDraftMarkers(draft,loaded.bindings);
                        bindings=loaded.bindings;bindingBaseline=bindings;taskControls.rememberSaved(bindings,loaded.name,serialTreeScope);
                        // 匹配计划的树编辑保留节点、用途与材料提示，不能只重置节点而留下旧材料上下文。
                        if(!treeFlow.active()){nodeIndex=0;roleIndex=0;}clearRead();
                        ConfigurationDraft.Marker retained=marker();draft=retainSelection(restoredDraft,retained);baseline=draft;selected=0;if(retained!=null){selected=selectionIndex(draft,new int[]{retained.dimension,retained.x,retained.y,retained.z});}savedName=loaded.name;notice="已显示本树保存配置；对象有效性与库存执行前重新检查";page=treeFlow.active()?Page.NODE:Page.POSITIONS;
                        if(treeFlow.active()){treeFlow.select();objectPurposeChosen=false;restoreSelectedSlots();}rebuildMenu();
                    }
                }catch(Exception error){if(current){notice="保存配置未能显示："+rootMessage(error)+"；请检查原路线、数量或重新配置失效项";}log.warn("配置恢复失败",error);}
                finally{restoringAgainst=null;restoringToken=null;restoringMenu=null;restoringDraft=null;tracePerformance("已保存配置异步读取",restoreStarted);}
            }
            observeRead();
            observeProfiles();
            tickSerialRoute();
            taskControls.tick(event);
            Object activeScreen=ui.screen();
            Object waitingScreen=configurationEntry==null?taskControls.pendingEntry(activeScreen)?activeScreen:null:configurationEntry.screen;
            if(blockedEntryScreen!=waitingScreen){
                if(blockedEntryScreen!=null){tree.unblockInput(blockedEntryScreen);}
                blockedEntryScreen=waitingScreen;if(waitingScreen!=null){tree.blockInput(waitingScreen);}
            }
            if(++refresh%4==0&&session.phase()!=ConfigurationSession.Phase.CLOSED){hudLines=lines(false);menuLines=lines(true);ui.trimmed.clear();}
            Map<String,Object> state=new java.util.LinkedHashMap<String,Object>();state.put("phase",session.phase().name());state.put("reason",session.reason());state.put("notice",notice);
            state.put("menu",menu!=null);state.put("draft",draft==null?null:draft.toData());state.put("saving",saving!=null);state.put("savedFile",savedName);
            state.put("inputActions",inputActions);state.put("lastInputAction",lastInputAction);
            state.put("configureKeyCode",observedConfigureKey);state.put("markKeyCode",observedMarkKey);
            if(cachedBindings!=bindings){cachedBindings=bindings;cachedBindingData=bindings==null?null:bindings.toData();}
            state.put("page",page.name());state.put("stationBindings",cachedBindingData);
            state.put("nativeConfiguration",nativeObservations());
            state.put("taskControl",taskControls.observations());
            state.put("treeConfiguration",treeFlow.phase().name());state.put("selectedNodeId",bindings==null?null:node().id);
            state.put("selectedRole",roleLabel());state.put("treeSelectionGeneration",treeFlow.generation());
            state.put("selectedSlots",Collections.unmodifiableList(new ArrayList<Integer>(selectedSlots)));
            state.put("selectedPosition",marker()==null?null:java.util.Arrays.asList(marker().x,marker().y,marker().z));
            state.put("treeDrawSamples",treeDrawSamples);state.put("treeDrawTotalNanos",treeDrawNanos);state.put("treeDrawMaxNanos",treeDrawMaxNanos);
            state.put("treeRebindCount",treeRebindCount);
            state.put("treeConsumedClicks",treeConsumedClicks);state.put("treeNodeClicks",treeNodeClicks);state.put("treeBadgeClicks",treeBadgeClicks);state.put("treeLastClick",treeLastClick);
            state.put("treeEarlyCallbacks",tree.earlyCallbacks());state.put("treeScopedCallbacks",tree.scopedCallbacks());
            state.put("treeInputFailure",tree.inputFailure());state.put("treeInputEvent",tree.lastInput());state.put("treeInputPath",tree.inputPath());
            state.put("configurationRead",readResult==null?null:readResult.error.isEmpty()?(!readResult.configurationEndpoints.isEmpty()?"STRUCTURE_"+readResult.configurationEndpoints.size()+"_SLOTS":!readResult.inventorySlots.isEmpty()?"INVENTORY_"+readResult.inventorySlots.size()+"_SLOTS":readResult.furnace!=null?"FURNACE_3_SLOTS":readResult.workbenchValidated?"WORKBENCH_VALIDATED":"CHEST_27_SLOTS"):readResult.error);
            published=Collections.unmodifiableMap(state);
        }catch(Exception | LinkageError error){fail(error);}
    }

    private void refreshBookmarkIdentity(Map<String,Object> state)throws ReflectiveOperationException {
        if(!"READY".equals(state.get("hostState"))){bookmarkEpisode=null;bookmarkObserver=null;if(bookmarkBadges!=null){bookmarkBadges.clear();}return;}
        String episode=string(state,"episode");
        Object screen=ui.screen();
        long started=System.nanoTime();
        try{
            String world=string(state,"worldKey");
            SaveBookmarkIndex index=host.bookmarkIndex(world);
            NeiSupplyCatalog.bindBookmarks(index,files);
            if(bookmarkObserver==null||!java.util.Objects.equals(bookmarkEpisode,episode)){
                bookmarkObserver=new NeiSupplyCatalog.BookmarkObserver();
                bookmarkEpisode=episode;
                if(badgeRenderer!=null){
                    badgeRenderer.install(ui,row->NeiSupplyCatalog.configured(row,bookmarkBadges),
                            gui->!closed&&bookmarkObserver!=null&&bookmarkBadges.active(gui)
                                    &&!TaskRunInputLock.owns(gui)&&nativeRequest==null&&!treeFlow.active()&&gui!=graphScreen);
                }
            }
            bookmarkObserver.tick(screen);
            if(state.get("dimension") instanceof Number){
                bookmarkBadges.tick(index,episode,world,string(state,"playerUuid"),((Number)state.get("dimension")).intValue(),
                        host.stationDirectory(world),screen,files);
            }else{bookmarkBadges.clear();}
        }
        catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            if(bookmarkBadges!=null){bookmarkBadges.clear();}
            log.trace("NEI 书签组身份暂不可用",unavailable);
        }finally{
            if(System.nanoTime()-started>=8000000L){
                tracePerformance("NEI书签身份刷新_"+(screen==null?"世界":screen.getClass().getSimpleName()),started);
            }
        }
    }
    static ConfigurationDraft markStoragePosition(ConfigurationDraft draft,boolean temporary,int[] hit){
        // 连续点选仅需一个临时位置，不占用书签草稿的 32 个标记。
        return (temporary?draft.clear():draft).mark(new ConfigurationDraft.Marker(
                ConfigurationDraft.Role.UNASSIGNED,-1,hit[0],hit[1],hit[2],hit[3],hit[4]));
    }
    private void mark() throws Exception {mark(null);}
    private void pickWarning(String brief,boolean separate)throws ReflectiveOperationException {
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.WORLD){pickHint.warn(treeFlow,refresh,brief);}
        else if(separate){ui.chat(notice);}
    }
    private void mark(int[] expectedHit) throws Exception {
        if(saving!=null){notice="正在保存，请等待结果后再标记";pickWarning("正在保存，请稍候",true);return;}
        boolean playerPick=session.phase()==ConfigurationSession.Phase.PLAYER;
        int[] hit=playerPick?playerWorldHit():camera.pick(lease());
        if(expectedHit!=null&&!java.util.Arrays.equals(expectedHit,hit)){throw new IllegalStateException("产品二次射线命中已变化；未标记");}
        if(hit==null){notice=playerPick?"请用角色视角对准已加载的目标方块，左键选择":"不可标记：未命中已加载的可配置站点，或存在遮挡";pickWarning("请对准方块",true);return;}
        if(playerPick){
            if(!samePlayerTarget(requiredPlayerTarget,hit)){notice="请对准原绑定的机器，Esc 取消";pickWarning("请对准原绑定的机器",false);return;}
            if(!canReachBlock(hit[1],hit[2],hit[3])){
                notice="请再走近一点，左键选择方块，Esc 取消";pickWarning("请走近方块",false);return;
            }
        }
        if(serialPicking&&treeFlow.phase()==TreeConfigurationFlow.Phase.WORLD){
            requiredPlayerTarget=null;
            treeFlow.returned();treeFlow.select();clearRead();
            if(serialDraft.kind.catalyst()){
                if(catalystSlotIdentity==null){pickCatalystMachine(hit);}
                else{continueCatalystSlots(catalystDraft.slotSelectionPosition());}
            }else{requestSerialEndpoint(hit);}
            return;
        }
        if(graphBindingNodeId!=null&&graphDraftKind==LogisticsConfigurationGraph.Kind.STORAGE&&graph.nodes.stream().anyMatch(node->
                node.kind==LogisticsConfigurationGraph.Kind.STORAGE&&node.endpoint!=null
                &&node.endpoint.dimension==hit[0]&&node.endpoint.x==hit[1]&&node.endpoint.y==hit[2]&&node.endpoint.z==hit[3])){
            notice="这个容器已经配置为仓储，请选择另一个容器";
            pickWarning("已配置仓储，请换一个容器",true);
            return;
        }
        draft=markStoragePosition(draft,profileOriginalDraft!=null,hit);
        selected=selectionIndex(draft,hit);selectedObjectLabel=worldObjectLabel(hit);notice="位置已标记；角色/节点待配置，槽位与库存未知";
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.WORLD){
            treeFlow.returned();treeFlow.select();clearRead();nativeOpenPending=false;
            if(graphScreen!=null){
                roleIndex=graphDraftKind==LogisticsConfigurationGraph.Kind.STORAGE?0:2;
                objectPurposeChosen=true;page=graphDraftKind==LogisticsConfigurationGraph.Kind.STORAGE?Page.STORAGE:
                        graphDraftKind==LogisticsConfigurationGraph.Kind.CRAFTING?Page.WORKBENCH:Page.NODE;
                if(graphDraftKind==LogisticsConfigurationGraph.Kind.STORAGE){
                    sourceDiscoveryOriginal=profileOriginalDraft==null?bindings:profileMenu.draft();
                    sourceInventoryRead=null;requestRead(ConfigurationRead.Kind.INVENTORY,false);
                }else{requestRead(graphDraftKind==LogisticsConfigurationGraph.Kind.CRAFTING?ConfigurationRead.Kind.WORKBENCH:ConfigurationRead.Kind.INVENTORY,graphDraftKind==LogisticsConfigurationGraph.Kind.STORAGE);}
                return;
            }
            objectPurposeChosen=false;page=Page.NODE;objectCapabilities=null;capabilitiesMarker=marker();notice="正在识别对象用途；未移动物品";requestRead(ConfigurationRead.Kind.CAPABILITIES,false);
        }
    }
    static boolean samePlayerTarget(int[] required,int[] hit){
        return hit!=null&&(required==null||required[0]==hit[0]&&required[1]==hit[1]&&required[2]==hit[2]&&required[3]==hit[3]);
    }
    private int[] playerWorldHit()throws ReflectiveOperationException {
        if(!session.editing()||(treeFlow.phase()!=TreeConfigurationFlow.Phase.WORLD&&treeFlow.phase()!=TreeConfigurationFlow.Phase.CLOSED)
                ||ui.screen()!=null||!host.configurationReady(session.token())){return null;}
        Object game=ui.minecraft;
        Map<String,Object> state=host.snapshot();
        int dimension=bindings!=null?bindings.dimension:draft==null?Integer.MIN_VALUE:draft.dimension;
        String expectedPlayer=bindings!=null?bindings.playerUuid:draft==null?null:draft.playerUuid;
        if(dimension==Integer.MIN_VALUE||expectedPlayer==null||!expectedPlayer.equals(state.get("playerUuid"))||!worldMatches(state)){return null;}
        return nativeBlockHit(ui.world.get(game),ui.player.get(game),ui.renderView.get(game),ui.inGameFocus.getBoolean(game),
                ui.mouseOver.get(game),dimension);
    }
    private boolean worldMatches(Map<String,Object> state){
        return bindings!=null?bindingContext(state):draft!=null&&draft.worldKey.equals(state.get("worldKey"))
                &&draft.episode.equals(state.get("episode"))&&draft.playerUuid.equals(state.get("playerUuid"))
                &&Integer.valueOf(draft.dimension).equals(state.get("dimension"));
    }
    static int[] nativeBlockHit(Object world,Object player,Object view,boolean focused,Object hit,int dimension)throws ReflectiveOperationException {
        if(!focused||hit==null||!playerView(world,player,view,dimension)){return null;}
        Object type=NativeUi.field(hit.getClass(),"typeOfHit","field_72313_a").get(hit);
        if(!(type instanceof Enum<?>)||!"BLOCK".equals(((Enum<?>)type).name())){return null;}
        int x=NativeUi.field(hit.getClass(),"blockX","field_72311_b").getInt(hit);
        int y=NativeUi.field(hit.getClass(),"blockY","field_72312_c").getInt(hit);
        int z=NativeUi.field(hit.getClass(),"blockZ","field_72309_d").getInt(hit);
        int side=NativeUi.field(hit.getClass(),"sideHit","field_72310_e").getInt(hit);
        if(side<0||side>5||y<0||y>255||!Boolean.TRUE.equals(NativeUi.method(world.getClass(),
                new Class<?>[]{int.class,int.class,int.class},"blockExists","func_72899_e").invoke(world,x,y,z))){return null;}
        return new int[]{dimension,x,y,z,side};
    }
    private static boolean playerView(Object world,Object player,Object view,int dimension)throws ReflectiveOperationException {
        return player!=null&&world!=null&&view==player
                &&NativeUi.field(player.getClass(),"worldObj","field_70170_p").get(player)==world
                &&NativeUi.field(player.getClass(),"dimension","field_71093_bK").getInt(player)==dimension;
    }
    private double[] nativePlayerPosition()throws ReflectiveOperationException {
        Object player=ui.player.get(ui.minecraft);
        if(player==null){throw new IllegalStateException("角色不在当前世界");}
        return new double[]{NativeUi.field(player.getClass(),"posX","field_70165_t").getDouble(player),
                NativeUi.field(player.getClass(),"posY","field_70163_u").getDouble(player),
                NativeUi.field(player.getClass(),"posZ","field_70161_v").getDouble(player)};
    }
    /** 方块展示读取当前客户端已经加载的对象。 */
    private String worldObjectLabel(int[] hit){
        return GameDisplayNames.block(clientWorld(),hit[1],hit[2],hit[3]).name;
    }
    private Object clientWorld(){
        if(ui==null){return null;}
        try{return NativeUi.field(ui.minecraft.getClass(),"theWorld","field_71441_e").get(ui.minecraft);}
        catch(ReflectiveOperationException|RuntimeException unavailable){return null;}
    }
    static int selectionIndex(ConfigurationDraft draft,int[] hit){for(int i=0;i<draft.markers.size();i++){ConfigurationDraft.Marker item=draft.markers.get(i);if(item.dimension==hit[0]&&item.x==hit[1]&&item.y==hit[2]&&item.z==hit[3]){return i;}}throw new IllegalArgumentException("标记不在草稿中");}
    /** 固定开发辅助只驱动真实镜头→mark→只读页面；任何绑定仍由用户原生选槽与确认。 */
    static Map<String,Object> devAimFurnaceConfiguration(Path instance,DevFurnaceConfigurationUiAction.Target target)throws Exception {
        ConfigurationClient current=latest.get();
        if(current==null||!current.directory.getParent().getParent().getParent().equals(instance.toAbsolutePath().normalize())
                ||current.bindings==null||current.furnaceChoices.size()!=1||!current.sameTreePlan(current.tree.screen())){
            throw new IllegalStateException("固定熔炉配置辅助没有当前原生树或独占配置");
        }
        FurnaceSelection selected=current.furnaceChoice();
        if(selected==null||!"14:minecraft:beef:0:null".equals(selected.input)||!"21:minecraft:cooked_beef:0:null".equals(selected.output)
                ||selected.target!=1||selected.runs!=1||selected.outputPerRun!=1){throw new IllegalStateException("固定辅助只用于原生牛肉一份检查点");}
        return DevFurnaceConfigurationUiAction.run(target,new DevFurnaceConfigurationUiAction.Ports(){
            public DevFurnaceConfigurationUiAction.Context context()throws Exception{return current.devFurnaceContext(instance);}
            public double[] cameraEye(Object expectedCamera)throws Exception {
                requireCamera(expectedCamera);double[] position=current.camera.cameraPosition(current.lease());
                position[1]+=((Number)NativeUi.method(expectedCamera.getClass(),new Class<?>[0],"getEyeHeight","func_70047_e").invoke(expectedCamera)).doubleValue();
                return position;
            }
            private void requireCamera(Object expectedCamera)throws Exception {
                DevFurnaceConfigurationUiAction.Context now=context();
                if(!now.ready||now.camera!=expectedCamera||expectedCamera==now.player
                        ||expectedCamera.getClass()!=Class.forName("com.caedis.freecam.camera.CameraEntity")){
                    throw new IllegalStateException("当前独占镜头已失效；未写玩家视角");
                }
            }
            public void rotateCamera(Object expectedCamera,float yaw,float pitch)throws Exception {
                requireCamera(expectedCamera);NativeUi.field(expectedCamera.getClass(),"rotationYaw","field_70177_z").setFloat(expectedCamera,yaw);
                requireCamera(expectedCamera);NativeUi.field(expectedCamera.getClass(),"rotationPitch","field_70125_A").setFloat(expectedCamera,pitch);
            }
            public int[] pick()throws Exception {return current.camera.pick(current.lease());}
            public void mark(int[] expectedHit)throws Exception {current.mark(expectedHit);}
        });
    }
    static Map<String,Object> devRotateConfigurationCamera(Path instance,float yaw,float pitch,Runnable known)throws Exception {
        ConfigurationClient current=latest.get();Path normalized=instance==null?null:instance.toAbsolutePath().normalize();
        if(current==null||known==null||normalized==null
                ||!current.directory.getParent().getParent().getParent().equals(normalized)){
            throw new IllegalStateException("配置镜头工具不属于当前隔离实例");
        }
        return DevConfigurationCameraRotationAction.run(yaw,pitch,new DevConfigurationCameraRotationAction.Ports(){
            public DevFurnaceConfigurationUiAction.Context context()throws Exception {
                known.run();
                DevConfigurationCameraRotationAction.instance(normalized);
                if(current.nativeRequest!=null||current.nativeOpenPending){throw new IllegalStateException("不是批准的空闲隔离配置镜头");}
                DevFurnaceConfigurationUiAction.Context result=current.devFurnaceContext(normalized);
                DevConfigurationCameraRotationAction.requireHost(current.host.snapshot(),result.token);
                return result;
            }
            private void requireCamera(Object expected)throws Exception {
                DevFurnaceConfigurationUiAction.Context now=context();
                if(!now.ready||now.camera!=expected||expected==now.player
                        ||expected.getClass()!=Class.forName("com.caedis.freecam.camera.CameraEntity")){
                    throw new IllegalStateException("配置Freecam不再独占；未写真实玩家");
                }
            }
            public double[] playerPosition(Object expected)throws Exception {
                if(context().player!=expected){throw new IllegalStateException("真实玩家身份改变");}
                return current.camera.playerPosition(current.lease());
            }
            public float[] cameraRotation(Object expected)throws Exception {
                requireCamera(expected);
                return new float[]{NativeUi.field(expected.getClass(),"rotationYaw","field_70177_z").getFloat(expected),
                        NativeUi.field(expected.getClass(),"rotationPitch","field_70125_A").getFloat(expected)};
            }
            public void rotateCamera(Object expected,float yaw,float pitch)throws Exception {
                requireCamera(expected);NativeUi.field(expected.getClass(),"rotationYaw","field_70177_z").setFloat(expected,yaw);
                requireCamera(expected);NativeUi.field(expected.getClass(),"rotationPitch","field_70125_A").setFloat(expected,pitch);
            }
        });
    }
    private DevFurnaceConfigurationUiAction.Context devFurnaceContext(Path instance)throws Exception {
        Object[] identity=nativeIdentity();Map<String,Object> state=host.snapshot();
        Object render=NativeUi.field(ui.minecraft.getClass(),"renderViewEntity","field_71451_h").get(ui.minecraft);
        Object raw=state.get("runtime");Map<?,?> runtime=raw instanceof Map<?,?>?(Map<?,?>)raw:Collections.emptyMap();
        boolean ready=!closed&&bindings!=null&&bindingContext(state)&&session.phase()==ConfigurationSession.Phase.CAMERA
                &&camera.valid(lease())&&host.configurationReady(session.token())&&treeFlow.phase()==TreeConfigurationFlow.Phase.WORLD
                &&ui.screen()==null&&readRequest==null&&saving==null&&bindingSaving==null&&restoring==null
                &&"READY".equals(state.get("hostState"))&&runtime.get("taskId")==null&&"PAUSED".equals(runtime.get("phase"))
                &&Boolean.FALSE.equals(state.get("savedTaskPresent"))&&!Boolean.TRUE.equals(state.get("configuredStartPending"));
        String world=String.valueOf(NativeUi.method(identity[2].getClass(),new Class<?>[0],"getFolderName","func_71270_I").invoke(identity[2]));
        DevFurnaceConfigurationUiAction.Target role=roleIndex==0||roleIndex==1?DevFurnaceConfigurationUiAction.Target.CHEST
                :roleIndex==2?DevFurnaceConfigurationUiAction.Target.FURNACE:null;
        return new DevFurnaceConfigurationUiAction.Context(identity[0],identity[1],identity[2],render,lease(),instance.getFileName().toString(),world,
                string(state,"worldKey"),string(state,"episode"),session.token(),bindings==null?null:bindings.plan.snapshotId,
                ((Number)NativeUi.field(identity[1].getClass(),"dimension","field_71093_bK").get(identity[1])).intValue(),bindings==null?-1:bindings.revision,role,ready,
                NativeUi.field(identity[1].getClass(),"rotationYaw","field_70177_z").getFloat(identity[1]),
                NativeUi.field(identity[1].getClass(),"rotationPitch","field_70125_A").getFloat(identity[1]));
    }
    /** 新场景只接收服务端实际预置返回的内部端点，仍经产品真实射线和槽位确认。 */
    static Map<String,Object> devAimChainConfiguration(Path instance,TaskConfiguration.Endpoint target)throws Exception {
        return devAimFixtureConfiguration(instance,target,false);
    }
    static Map<String,Object> devAimGtConfiguration(Path instance,TaskConfiguration.Endpoint target)throws Exception {
        if(!org.betterautosteve.dev.DevGtSteamFixtureBoundary.freshInstanceName(instance.getFileName().toString())){
            throw new IllegalStateException("GT点选只允许批准的新隔离实例");
        }
        return devAimFixtureConfiguration(instance,target,true);
    }
    static Map<String,Object> devAimGenericStorageConfiguration(Path instance,TaskConfiguration.Endpoint target)throws Exception {
        return devAimFixtureConfiguration(instance,target,false,true);
    }
    static Map<String,Object> devAimFluidConfiguration(Path instance,TaskConfiguration.Endpoint target)throws Exception {
        if(!org.betterautosteve.dev.DevFluidLogisticsFixtureBoundary.freshInstanceName(instance.getFileName().toString())){throw new IllegalStateException("流体点选只允许唯一新实例");}
        return devAimFixtureConfiguration(instance,target,false,false,true);
    }
    private static Map<String,Object> devAimFixtureConfiguration(Path instance,TaskConfiguration.Endpoint target,boolean gt)throws Exception {
        return devAimFixtureConfiguration(instance,target,gt,false);
    }
    private static Map<String,Object> devAimFixtureConfiguration(Path instance,TaskConfiguration.Endpoint target,boolean gt,boolean generic)throws Exception {
        return devAimFixtureConfiguration(instance,target,gt,generic,false);
    }
    private static Map<String,Object> devAimFixtureConfiguration(Path instance,TaskConfiguration.Endpoint target,boolean gt,boolean generic,boolean fluid)throws Exception {
        ConfigurationClient current=latest.get();
        if(current==null||!current.directory.getParent().getParent().getParent().equals(instance.toAbsolutePath().normalize())
                ||current.bindings==null||(fluid?current.machineChoices.size()!=1:current.furnaceChoices.size()!=((gt||generic)?1:2))
                ||!current.sameTreePlan(current.tree.screen())){
            throw new IllegalStateException("初始设施点选需要当前完整原生树和独占配置");
        }
        DevFurnaceConfigurationUiAction.Ports ports=new DevFurnaceConfigurationUiAction.Ports(){
            public DevFurnaceConfigurationUiAction.Context context()throws Exception{return current.devFurnaceContext(instance);}
            private void requireCamera(Object expected)throws Exception{
                DevFurnaceConfigurationUiAction.Context now=context();
                if(!now.ready||now.camera!=expected||expected==now.player
                        ||expected.getClass()!=Class.forName("com.caedis.freecam.camera.CameraEntity")){
                    throw new IllegalStateException("配置镜头身份失效，未写玩家视角");
                }
            }
            public double[] cameraEye(Object expected)throws Exception{
                requireCamera(expected);double[] position=current.camera.cameraPosition(current.lease());
                position[1]+=((Number)NativeUi.method(expected.getClass(),new Class<?>[0],"getEyeHeight","func_70047_e").invoke(expected)).doubleValue();
                return position;
            }
            public void rotateCamera(Object expected,float yaw,float pitch)throws Exception{
                requireCamera(expected);NativeUi.field(expected.getClass(),"rotationYaw","field_70177_z").setFloat(expected,yaw);
                requireCamera(expected);NativeUi.field(expected.getClass(),"rotationPitch","field_70125_A").setFloat(expected,pitch);
            }
            public int[] pick()throws Exception{return current.camera.pick(current.lease());}
            public void mark(int[] expected)throws Exception{current.mark(expected);}
        };
        return fluid?DevFurnaceChainConfigurationUiAction.runFluid(target,ports):generic?DevFurnaceChainConfigurationUiAction.runGeneric(target,ports):gt?DevFurnaceChainConfigurationUiAction.runGt(target,ports):DevFurnaceChainConfigurationUiAction.run(target,ports);
    }
    private ConfigurationCamera.Lease lease(){return (ConfigurationCamera.Lease)session.camera();}
    private void showMenu()throws Exception {page=Page.POSITIONS;rebuildMenu();}
    private boolean nativeContext() {
        return nativeRequest!=null&&bindings==nativeBindings&&bindingContext(host.snapshot())&&session.phase()==ConfigurationSession.Phase.CONTAINER
                &&nativeRequest.token.equals(session.token())&&nativeRequest.snapshotId.equals(bindings.plan.snapshotId)&&nativeRequest.revision==bindings.revision
                &&treeFlow.phase()==TreeConfigurationFlow.Phase.CONTAINER&&treeFlow.generation()==nativeGeneration&&host.configurationReady(nativeRequest.token);
    }
    private void openNativeMachine()throws Exception {
        if(nativeRequest!=null||!treeFlow.canEdit(tree.screen())||ui.screen()!=null&&ui.screen()!=tree.screen()&&!ownsObjectPanel()&&!graphCurrent()
                ||!machineRoute()||marker()==null||!sameTreePlan(tree.screen())){
            notice="原生机器配置尚未就绪";return;
        }
        if(graphScreen!=null){
            ConfigurationDraft.Marker target=marker();
            if(!canReachBlock(target.x,target.y,target.z)){notice="请靠近并确保机器无遮挡，再配置槽位";return;}
        }
        if(ownsObjectPanel()||graphCurrent()){ui.display(null);menu=null;}
        ConfigurationDraft.Marker at=marker();StationBindings frozen=bindings;FurnaceSelection choice=furnaceChoice();
        Object actualTile=nativeMachineTile(at);ConfigurationRead.Kind physicalKind=nativeMachineKind(actualTile);
        boolean existingGeneric=bindings.genericMachines.containsKey(node().id);
        ConfigurationRead.Kind nativeKind=nativeRouteKind(physicalKind,choice,existingGeneric,machineChoice()!=null,bindings.furnaces.containsKey(node().id));
        log.info("原生机器配置路由 node={} choice={} physical={} native={} tile={} existingGeneric={}",
                node().id,choice==null?"none":Integer.toString(choice.nodeId),physicalKind,nativeKind,actualTile.getClass().getName(),existingGeneric);
        GenericMachineSelection generic=nativeKind==ConfigurationRead.Kind.INVENTORY?machineChoice():null;
        if(nativeKind==ConfigurationRead.Kind.INVENTORY&&generic==null){
            notice="当前路线缺少机器原生配方证据，请打开已选配方后重新导入";
            if(graphScreen!=null){showGraph();}else{showObjectPanel();}return;
        }
        ensureNativeWindow();
        TaskConfiguration.Endpoint station=nativeFurnaceStation(at,frozen,nativeKind);
        nativeEditor=generic==null?nativeMachineEditor(bindings,choice,station):null;
        nativeFluidEditor=fluidEditor(bindings,node(),at);
        openNativeWindow(at,frozen,choice,generic,nativeKind,generic==null?-1:at.side,generic!=null&&graphScreen!=null,null);
    }
    private static TaskConfiguration.Endpoint nativeFurnaceStation(ConfigurationDraft.Marker at,StationBindings frozen,ConfigurationRead.Kind kind){
        return TaskConfiguration.Endpoint.block(frozen.worldKey,frozen.dimension,at.x,at.y,at.z,
                kind==ConfigurationRead.Kind.GT_STEAM_FURNACE?GtSteamFurnaceInventory.ADAPTER:FurnaceReader.ADAPTER,1,0,-1);
    }
    private void ensureNativeWindow()throws ReflectiveOperationException {
        if(nativeWindow==null){
            nativeWindow=new NativeContainerConfigurationClient(ui,new NativeContainerConfigurationClient.Owner(){
                public boolean current(){return nativeContext()&&!nativeClosing;}
                public NativeConfigurationWindow.Ticket ticket(){return nativeRequest==null?null:host.nativeConfigurationWindow(nativeRequest.token);}
                public boolean collectionPicker(){return nativeSerialPicker!=null&&nativeSerialPicker.collection()!=null;}
                public boolean multiInput(){return nativeSerialPicker!=null&&nativeSerialPicker.inputs()!=null;}
                public void mouse(int x,int y,int button,boolean down,int wheel)throws Exception {
                    if(multiInput()){nativePanelAction(nativeSerialPicker.mouse(x,y,button,down,wheel,ticket()));return;}
                    if(nativePanel!=null){nativePanelAction(nativePanel.mouse(x,y,button,down,wheel));}
                }
                public void keyboard(int key,char character,boolean down)throws Exception {
                    if(collectionPicker()&&key==1&&down){closeNativeMachine(true);return;}
                    if(multiInput()&&key==1&&down){closeNativeMachine(false);return;}
                    if(nativeSerialPicker!=null&&down&&ui.slotKeyMatches(key)){nativePanelAction(nativeSerialPicker.bindHovered(ticket()));}
                    else if(nativePanel!=null){nativePanelAction(nativePanel.keyboard(key,character,down));}else if(key==1&&down){closeNativeMachine(false);}}
                public void slotClick(Object nativeSlot)throws Exception {
                    if(nativeSerialPicker!=null){nativePanelAction(nativeSerialPicker.bindSlot(nativeSlot,ticket()));}
                }
                public void fluidClick(Object tank)throws Exception {
                    if(nativeSerialPicker!=null){nativePanelAction(nativeSerialPicker.bindTank(tank));}
                }
                public void failed(String reason){nativeFailure=reason;nativeClosing=true;if(nativeRequest!=null){host.closeNativeConfigurationWindow(nativeRequest.token);}notice="原生配置已停止："+reason;}
            });
        }
    }
    private void openNativeWindow(ConfigurationDraft.Marker at,StationBindings frozen,FurnaceSelection choice,GenericMachineSelection generic,
            ConfigurationRead.Kind nativeKind,int side,boolean automatic,SerialNativeSlotPicker serialPicker)throws Exception {
        if(!treeFlow.canEdit(tree.screen())){throw new IllegalStateException("当前不能打开原生机器");}
        Object treeContainer=NativeUi.field(Class.forName("net.minecraft.client.gui.inventory.GuiContainer"),"inventorySlots","field_147002_h").get(tree.screen());
        ConfigurationRead.Request request=serialPicker!=null&&serialPicker.catalyst()?ConfigurationRead.Request.nativeCatalystConfiguration(session.token(),
                frozen.worldKey,frozen.episode,frozen.playerUuid,frozen.plan.snapshotId,frozen.dimension,at.x,at.y,at.z,frozen.revision,side):
                nativeKind==ConfigurationRead.Kind.FLUID&&serialCollectionRoot!=null?collectionFluidRequest(frozen,at.x,at.y,at.z,side,true):
                nativeKind==ConfigurationRead.Kind.FLUID?ConfigurationRead.Request.nativeFluidWindow(session.token(),frozen.worldKey,
                frozen.episode,frozen.playerUuid,frozen.plan.snapshotId,frozen.dimension,at.x,at.y,at.z,frozen.revision,side,serialDraft.identity,serialDraft.kind.input()):
                serialPicker==null?new ConfigurationRead.Request(session.token(),frozen.worldKey,frozen.episode,frozen.playerUuid,frozen.plan.snapshotId,
                frozen.dimension,at.x,at.y,at.z,frozen.revision,nativeKind,side,null,false,automatic):
                ConfigurationRead.Request.nativeSlotWindow(session.token(),frozen.worldKey,frozen.episode,frozen.playerUuid,frozen.plan.snapshotId,
                    frozen.dimension,at.x,at.y,at.z,frozen.revision,nativeKind,side,automatic,serialPicker.doubleChest());
        tree.restore();ui.display(null);session.suspendCamera();treeFlow.container();
        nativeGeneration=treeFlow.generation();nativeBindings=frozen;nativeChoice=choice;nativeMachineChoice=generic;nativeMarker=at;
        nativeRequest=request;
        nativeClosing=false;nativeSave=false;nativeExit=false;manualOpenPressed=false;nativeFailure="";nativePanel=null;
        if(serialPicker!=null&&serialCollectionRoot!=null){serialPicker.editCollection(serialCollectionRoot);}
        nativeSerialPicker=serialPicker;
        boolean accepted=false;
        try {
            nativeWindow.arm(nativeRequest,nativeGeneration,treeContainer);
            if(generic==null&&serialPicker==null){
                TaskConfiguration.Endpoint station=nativeFurnaceStation(at,frozen,nativeKind);
                nativePanel=new NativeMachineConfigurationPanel(ui,nativeWindow,nativeEditor,ConfigurationClient::itemLabel,
                        StationBindings.furnaceInputSlot(station),StationBindings.furnaceOutputSlot(station),nativeFluidEditor);
            }
            accepted=host.requestNativeConfigurationWindow(nativeRequest,nativeGeneration);
            if(!accepted){throw new IllegalStateException("原生窗口请求未受理；未打开机器");}
            clearRead();notice="正在打开原生机器窗口";
        }catch(Exception|LinkageError error){
            nativeFailure=rootMessage(error);nativeClosing=true;
            if(accepted){host.closeNativeConfigurationWindow(nativeRequest.token);}
            // 未受理开窗时没有服务端窗口需要等待，可直接归还本次客户端注册。
            if(!accepted){
                nativeWindow.close();nativeRequest=null;nativePanel=null;nativeSerialPicker=null;nativeEditor=null;nativeMachineChoice=null;session.resumeCamera();treeFlow.returned();if(graphScreen!=null){showGraph();}else{resumeTree();}
            }
            throw error;
        }
    }
    /** 物理原生窗口与当前配方节点分别认证；已有通用绑定不隐式迁移保存权限。 */
    static ConfigurationRead.Kind nativeRouteKind(ConfigurationRead.Kind physical,FurnaceSelection choice,boolean existingGeneric,boolean genericAvailable,boolean legacyBound){
        if(physical==null){throw new IllegalArgumentException("缺少实际机器窗口类型");}
        if(choice==null||existingGeneric){return ConfigurationRead.Kind.INVENTORY;}
        if(physical==ConfigurationRead.Kind.GT_STEAM_FURNACE&&genericAvailable&&!legacyBound){return ConfigurationRead.Kind.INVENTORY;}
        return physical;
    }
    private TaskConfiguration.Endpoint genericMachineEndpoint(NativeConfigurationWindow.Ticket ticket,int side){
        return TaskConfiguration.Endpoint.inventory(nativeRequest.worldKey,nativeRequest.dimension,nativeRequest.x,nativeRequest.y,
                nativeRequest.z,ticket.machineSlotCount,0,side);
    }
    private static Set<Integer> allSideSlots(Map<Integer,List<Integer>> sides){
        Set<Integer> union=new java.util.TreeSet<Integer>();for(List<Integer> slots:sides.values()){union.addAll(slots);}return union;
    }
    private void prepareGenericEditor(NativeConfigurationWindow.Ticket ticket)throws ReflectiveOperationException {
        if(node().inputsPerRun.isEmpty()&&node().outputKind==ExecutionPlan.OutputKind.FLUID_MB){
            // 纯流体机器不借空物品槽生成输入或输出授权。
            nativeEditor=new NativeMachineEditor(org.betterautosteve.task.MachineInputConfiguration.empty(bindings.plan,node().id),
                    Collections.<Integer>emptySet(),Collections.<Integer>emptyList(),Collections.<Integer>emptyList());
            nativePanel=new NativeMachineConfigurationPanel(ui,nativeWindow,nativeEditor,ConfigurationClient::itemLabel,-1,-1,nativeFluidEditor);
            return;
        }
        TaskConfiguration.Endpoint endpoint=genericMachineEndpoint(ticket,nativeRequest.side);
        Set<Integer> displayed=new LinkedHashSet<Integer>();
        for(NativeConfigurationWindow.SlotMapping slot:ticket.slots){
            if(!slot.playerInventory&&slot.physicalSlot>=0){displayed.add(slot.physicalSlot);}
        }
        Map<Integer,List<Integer>> visible=new java.util.LinkedHashMap<Integer,List<Integer>>();
        for(Map.Entry<Integer,List<Integer>> side:ticket.accessibleSides.entrySet()){
            List<Integer> slots=new ArrayList<Integer>(side.getValue());slots.retainAll(displayed);
            if(!slots.isEmpty()){visible.put(side.getKey(),Collections.unmodifiableList(slots));}
        }
        if(visible.isEmpty()){throw new IllegalStateException("机器窗口没有可配置的原生槽");}
        int nodeId=nativeMachineChoice.nodeId;
        TaskConfiguration.Endpoint savedInput=bindings.genericMachines.get(nodeId);
        boolean existing=savedInput!=null&&endpoint.physicalInventoryId().equals(savedInput.physicalInventoryId())
                &&endpoint.inventorySlots==savedInput.inventorySlots;
        int defaultSide=visible.containsKey(endpoint.side)?endpoint.side:visible.keySet().iterator().next();
        int inputSide=existing&&visible.containsKey(savedInput.side)?savedInput.side:defaultSide;
        int outputSide=existing&&visible.containsKey(bindings.genericMachineOutputs.get(nodeId).side)?bindings.genericMachineOutputs.get(nodeId).side:defaultSide;
        if(!visible.containsKey(inputSide)||!visible.containsKey(outputSide)){
            throw new IllegalStateException("原配置访问面已无可配置原生槽");
        }
        Set<Integer> union=new java.util.TreeSet<Integer>();for(List<Integer> slots:visible.values()){union.addAll(slots);}
        List<Integer> editable=graphScreen!=null?new ArrayList<Integer>(union):visible.get(inputSide);
        nativeEditor=new NativeMachineEditor(existing?bindings.machineInput(nodeId)
                :org.betterautosteve.task.MachineInputConfiguration.empty(bindings.plan,nodeId),
                existing?bindings.machineOutputSlots(nodeId):Collections.<Integer>emptySet(),editable,graphScreen!=null?editable:visible.get(outputSide));
        if(graphScreen!=null){nativeEditor.automaticAccessSides(visible,inputSide,outputSide);
            nativeEditor.outputSelection(existing?bindings.machineOutputIdentity(nodeId):nativeMachineChoice.output,existing?bindings.machineOutputRange(nodeId):SlotSelectionRange.specified());}
        else{nativeEditor.accessSides(visible,inputSide,outputSide);}
        if(nativeMachineChoice.inputsPerRun.isEmpty()){nativeEditor.outputMode(true);}
        if(node().outputKind==ExecutionPlan.OutputKind.FLUID_MB){nativeEditor.outputSelection(node().output,null);nativeEditor.outputMode(false);}
        nativePanel=new NativeMachineConfigurationPanel(ui,nativeWindow,nativeEditor,ConfigurationClient::itemLabel,-1,-1,nativeFluidEditor);
    }
    static NativeFluidMachineEditor fluidEditor(StationBindings value,ExecutionPlan.Node node,ConfigurationDraft.Marker marker){
        if(node.fluidInputsMbPerRun.isEmpty()&&node.outputKind!=ExecutionPlan.OutputKind.FLUID_MB){return null;}
        Map<String,Integer> inputs=new LinkedHashMap<String,Integer>();Integer output=null;
        for(TaskConfiguration.FluidBinding binding:value.fluidBindings){if(binding.stepNodeId==node.id&&binding.address.dimension==marker.dimension
                &&binding.address.x==marker.x&&binding.address.y==marker.y&&binding.address.z==marker.z){
            if(binding.role==TaskConfiguration.Role.INPUT&&node.fluidInputsMbPerRun.containsKey(binding.fluidIdentity)){
                inputs.put(binding.fluidIdentity,binding.address.side);
            }
            if(binding.role==TaskConfiguration.Role.OUTPUT&&node.outputKind==ExecutionPlan.OutputKind.FLUID_MB
                    &&node.output.equals(binding.fluidIdentity)){output=binding.address.side;}
        }}
        return new NativeFluidMachineEditor(node,inputs,output);
    }
    static NativeMachineEditor nativeMachineEditor(StationBindings value,FurnaceSelection choice,TaskConfiguration.Endpoint station) {
        if(value==null||choice==null||station==null||!value.worldKey.equals(station.worldKey)||value.dimension!=station.dimension
                ||station.location!=TaskConfiguration.Location.BLOCK||station.playerUuid!=null||station.adapterVersion!=1||station.slot!=0||station.side!=-1
                ||!FurnaceReader.ADAPTER.equals(station.adapter)&&!GtSteamFurnaceInventory.ADAPTER.equals(station.adapter)){
            throw new IllegalArgumentException("原生编辑须是当前世界明确认证的整机站点");
        }
        TaskConfiguration.Endpoint existing=value.furnaces.get(choice.nodeId);
        boolean same=existing!=null&&station.toData().equals(existing.toData());
        NativeMachineEditor editor=new NativeMachineEditor(same?value.machineInput(choice.nodeId):org.betterautosteve.task.MachineInputConfiguration.empty(value.plan,choice.nodeId),
                same?value.machineOutputSlots(choice.nodeId):Collections.<Integer>emptySet(),
                Collections.singletonList(StationBindings.furnaceInputSlot(station)),Collections.singletonList(StationBindings.furnaceOutputSlot(station)));
        editor.outputSelection(same?value.machineOutputIdentity(choice.nodeId):choice.output,same?value.machineOutputRange(choice.nodeId):SlotSelectionRange.specified());
        return editor;
    }
    private Object nativeMachineTile(ConfigurationDraft.Marker at)throws ReflectiveOperationException {
        Object world=NativeUi.field(ui.minecraft.getClass(),"theWorld","field_71441_e").get(ui.minecraft);
        if(world==null||!Boolean.TRUE.equals(NativeUi.method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"blockExists","func_72899_e").invoke(world,at.x,at.y,at.z))){
            throw new IllegalStateException("原生机器所在区块尚未加载");
        }
        return NativeUi.method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(world,at.x,at.y,at.z);
    }
    static ConfigurationRead.Kind nativeMachineKind(Object tile)throws ReflectiveOperationException {
        if(tile==null){throw new IllegalArgumentException("选择位置没有已认证机器");}
        if(tile.getClass()==Class.forName("net.minecraft.tileentity.TileEntityFurnace")){return ConfigurationRead.Kind.FURNACE;}
        // 只选择精确发行中的同一GT类型；服务端随后重新认证owner、权限及完整物理库存。
        if(!tile.getClass().getName().equals("gregtech.api.metatileentity.BaseMetaTileEntity")
                ||tile.getClass()!=Class.forName("gregtech.api.metatileentity.BaseMetaTileEntity")){
            if(Class.forName("net.minecraft.inventory.IInventory").isInstance(tile)){return ConfigurationRead.Kind.INVENTORY;}
            throw new IllegalArgumentException("当前机器未提供可配置的物品库存接口");
        }
        Object meta=NativeUi.method(tile.getClass(),new Class<?>[0],"getMetaTileEntity").invoke(tile);
        if(meta==null||meta.getClass()!=Class.forName("gregtech.common.tileentities.machines.steam.MTESteamFurnaceBronze")
                ||((Number)NativeUi.method(tile.getClass(),new Class<?>[0],"getMetaTileID").invoke(tile)).intValue()!=103
                ||NativeUi.method(meta.getClass(),new Class<?>[0],"getBaseMetaTileEntity").invoke(meta)!=tile){
            return ConfigurationRead.Kind.INVENTORY;
        }
        return ConfigurationRead.Kind.GT_STEAM_FURNACE;
    }
    private void nativePanelAction(int action)throws Exception {if(action==1){closeNativeMachine(true);}else if(action==2){closeNativeMachine(false);}}
    private void closeNativeMachine(boolean save)throws Exception {
        if(nativeRequest==null){return;}
        if(save&&nativeSerialPicker!=null&&nativeSerialPicker.catalyst()){
            if(!nativeContext()||!host.closeNativeCatalystConfiguration(host.nativeConfigurationWindow(nativeRequest.token),
                    nativeSerialPicker.selectedCatalyst())){notice="槽位确认已失效，请重新选择";return;}
            nativeSave=true;nativeClosing=true;
            notice="正在确认催化剂槽";
            return;
        }
        if(save&&nativeSerialPicker!=null){
            if(!nativeContext()){return;}
            if(nativeSerialPicker.collection()!=null){
                if(!nativeSerialPicker.verifiedCollection(host.nativeConfigurationWindow(nativeRequest.token))){
                    nativeFailure="收货位置已变化，请重新选择";closeNativeMachine(false);return;
                }
            }else if(nativeRequest.kind==ConfigurationRead.Kind.FLUID){
                if(!nativeWindow.isPhysicalTank(nativeSerialPicker.selectedTank())){return;}
            }else{
                nativeSerialSelection=nativeSerialPicker.selection(host.nativeConfigurationWindow(nativeRequest.token));
                if(nativeSerialSelection==null){return;}
            }
        }else if(save&&(!nativeContext()||nativeEditor==null||nativeFluidEditor!=null&&!nativeFluidEditor.validate())){
            notice="数量、流体端口或当前机器身份未确认，未保存";return;
        }
        boolean collecting=nativeSerialPicker!=null&&nativeSerialPicker.collection()!=null;
        // 未点液格或已取消时，只关闭窗口，不向服务端请求新增流体授权。
        boolean confirm=save&&(!collecting||nativeRequest.kind!=ConfigurationRead.Kind.FLUID||nativeSerialPicker.selectedTank()!=null);
        nativeSave=save;nativeClosing=true;
        if(collecting&&confirm&&nativeRequest.kind!=ConfigurationRead.Kind.FLUID){
            host.closeNativeConfigurationWindow(nativeRequest.token,true,nativeSerialPicker.addedCollectionSlots());
        }else{host.closeNativeConfigurationWindow(nativeRequest.token,confirm);}
        // 联机保存必须先由同一窗口复核并关闭，不能提前销毁待确认的原生槽位。
        if(!host.remoteSession()){nativeWindow.closeNative();}
        if(collecting&&save){notice="正在核对收货位置，关闭后继续点选";return;}
        notice=save?"正在确认双端窗口关闭，再保存本页设置":"正在正规关闭原生窗口；本页修改将取消";
    }
    private void tickNativeWindow()throws Exception {
        if(nativeOpenPending){nativeOpenPending=false;openNativeMachine();}
        if(nativeRequest==null){return;}
        boolean context=nativeContext();NativeConfigurationWindow.Ticket ticket=host.nativeConfigurationWindow(nativeRequest.token);
        if(!context&&!nativeRequest.matches(host.snapshot())){
            // 旧服务器的断线不会再回传 CLOSED。这里只注销本地输入处理器，不关闭新服的窗口。
            nativeWindow.close();nativeRequest=null;nativeBindings=null;nativeMarker=null;nativeSerialPicker=null;
            nativePanel=null;nativeEditor=null;nativeFluidEditor=null;nativeSerialSelection=null;
            nativeChoice=null;nativeMachineChoice=null;
            return;
        }
        if(!context){nativeExit=true;nativeSave=false;if(!nativeClosing){closeNativeMachine(false);}}
        if(ticket!=null&&(!ticket.request.id.equals(nativeRequest.id)||ticket.generation!=nativeGeneration)){nativeFailure="原生窗口确认属于旧请求";nativeSave=false;closeNativeMachine(false);return;}
        if(!host.remoteSession()&&ticket!=null&&ticket.state==NativeConfigurationWindow.State.WAITING&&!nativeClosing
                &&nativeWindow.screen()==null&&!"请右键打开刚选中的机器".equals(notice)){
            notice="请右键打开刚选中的机器";ui.chat(notice);
        }
        if(ticket!=null&&ticket.state==NativeConfigurationWindow.State.FAILED){nativeFailure=ticket.error;nativeSave=false;if(!nativeClosing){closeNativeMachine(false);}}
        if(ticket!=null&&ticket.state==NativeConfigurationWindow.State.CLOSED){
            if(!ticket.error.isEmpty()){nativeFailure=ticket.error;nativeSave=false;}
            boolean unrelated=(nativeMachineChoice!=null||nativeSerialPicker!=null)&&nativeWindow.screen()==null&&ui.screen()!=null;
            if(!unrelated&&!nativeWindow.clientClosed()){nativeWindow.closeNative();return;}
            boolean save=nativeSave&&context&&nativeFailure.isEmpty();
            if(nativeSerialPicker!=null){finishNativeSerialSlot(save,unrelated);return;}
            StationBindings candidate=bindings;
            if(save){
                try {
                    if(nativeMachineChoice!=null&&(!node().inputsPerRun.isEmpty()||node().outputKind==ExecutionPlan.OutputKind.ITEM_COUNT)){
                        int inputSide=nativeEditor.inputSide(),outputSide=nativeEditor.outputSide();
                        List<Integer> inputAccessible=nativeRequest.automaticInventory?new ArrayList<Integer>(allSideSlots(ticket.accessibleSides)):ticket.accessibleSides.get(inputSide);
                        List<Integer> outputAccessible=nativeRequest.automaticInventory?inputAccessible:ticket.accessibleSides.get(outputSide);
                        candidate=bindings.putMachineConfiguration(nativeMachineChoice,genericMachineEndpoint(ticket,inputSide),
                                genericMachineEndpoint(ticket,outputSide),ticket.machineSlotCount,inputAccessible,
                                outputAccessible,nativeEditor.input(),nativeEditor.outputs());
                        if(nativeRequest.automaticInventory){candidate=candidate.withAutomaticAccess(nativeMachineChoice.nodeId,TaskConfiguration.Role.INPUT,genericMachineEndpoint(ticket,inputSide),ticket.accessibleSides)
                                .withAutomaticAccess(nativeMachineChoice.nodeId,TaskConfiguration.Role.OUTPUT,genericMachineEndpoint(ticket,outputSide),ticket.accessibleSides);}
                    }else if(nativeMachineChoice==null){
                        TaskConfiguration.Endpoint endpoint=TaskConfiguration.Endpoint.block(nativeBindings.worldKey,nativeBindings.dimension,nativeMarker.x,nativeMarker.y,nativeMarker.z,
                                nativeRequest.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE?GtSteamFurnaceInventory.ADAPTER:FurnaceReader.ADAPTER,1,0,-1);
                        candidate=bindings.putFurnaceConfiguration(nativeChoice,endpoint,nativeEditor.input(),nativeEditor.outputs());
                    }
                    if(node().outputKind==ExecutionPlan.OutputKind.ITEM_COUNT&&nativeEditor.outputRange()!=null){candidate=candidate.putMachineOutputSelection(node().id,nativeEditor.outputIdentity(),nativeEditor.outputRange());}
                }catch(IllegalArgumentException invalid){candidate=bindings;nativeFailure=invalid.getMessage();save=false;}
            }
            NativeFluidConfigurationSave fluidSave=save&&nativeFluidEditor!=null?new NativeFluidConfigurationSave(bindings,candidate,node().id,nativeMarker,nativeFluidEditor):null;
            nativeWindow.close();if(fluidSave==null){bindings=candidate;}nativeRequest=null;nativePanel=null;nativeEditor=null;nativeFluidEditor=null;nativeBindings=null;nativeChoice=null;nativeMachineChoice=null;nativeMarker=null;
            if(graphScreen!=null){
                graphDraftKind=null;graphDraftRecipe=-1;
                if(save&&fluidSave==null){bindings=completeGraphBinding(bindings,LogisticsConfigurationGraph.recipeId(node().id));}
                else if(!save){graphBindingNodeId=null;}
            }
            notice=save?"正在保存本次设置；任务未启动":nativeFailure.isEmpty()?"已取消本页修改；原绑定保留":"原生配置未保存："+nativeFailure;
            if(unrelated){String failure=notice;exit();notice=failure;ui.chat(failure);return;}
            if(nativeExit||session.phase()!=ConfigurationSession.Phase.CONTAINER){exit();return;}
            session.resumeCamera();treeFlow.returned();page=Page.NODE;restoreSelectedSlots();objectPurposeChosen=false;
            if(fluidSave!=null){nativeFluidSave=fluidSave;requestNativeFluidSave();return;}
            if(save){saveBindings();}
            if(graphScreen!=null){graphReturnTicks=3;}else{treeFlow.resumeObject();}return;
        }
        if(!nativeClosing&&nativeWindow.screen()!=null){
            if(ui.screen()!=nativeWindow.screen()){closeNativeMachine(false);return;}
            try{
                if(nativeWindow.ready()&&nativeMachineChoice!=null&&nativePanel==null){prepareGenericEditor(ticket);}
            }catch(Exception|LinkageError error){nativeFailure=rootMessage(error);closeNativeMachine(false);}
        }
    }
    private void finishNativeSerialSlot(boolean save,boolean unrelated)throws Exception {
        TaskConfiguration.Endpoint endpoint=nativeSerialSelection;
        NativeConfigurationWindow.Ticket ticket=host.nativeConfigurationWindow(nativeRequest.token);
        GenericFluidPort.Address fluid=save&&ticket!=null?ticket.confirmedFluid:null;
        SerialNativeSlotPicker picker=nativeSerialPicker;
        boolean catalyst=picker.catalyst();
        SerialItemInputDraft inputs=nativeSerialPicker.inputs();
        String catalystIdentity=catalystSlotIdentity;
        catalystSlotIdentity=null;
        if(catalyst){endpoint=save&&ticket!=null?ticket.confirmedCatalystSlot:null;}
        nativeWindow.close();nativeRequest=null;nativeBindings=null;nativeMarker=null;nativeSerialPicker=null;nativeSerialSelection=null;
        if(nativeExit||session.phase()!=ConfigurationSession.Phase.CONTAINER||unrelated){exit();return;}
        session.resumeCamera();treeFlow.returned();graphReturnTicks=3;
        if(catalyst){
            if(catalystDraft==null||serialDraft==null||!serialDraft.kind.catalyst()){
                graphFailure="催化剂节点已变化，请重新选择";graphFailureScroll=0;return;
            }
            if(!save||endpoint==null||catalystIdentity==null){
                catalystDraft.cancelSlotSelection();
                defaultPick=null;serialPickBaseline=null;
                if(!save&&nativeFailure.isEmpty()){notice="已取消催化剂选槽";return;}
                graphFailure=nativeFailure.isEmpty()?"未收到催化剂槽确认，请重新选槽。":nativeFailure;graphFailureScroll=0;
                return;
            }
            try{catalystSlotIdentity=catalystDraft.confirmSlot(catalystIdentity,endpoint);}
            catch(IllegalArgumentException invalid){
                catalystDraft.cancelSlotSelection();defaultPick=null;serialPickBaseline=null;
                graphFailure=invalid.getMessage();graphFailureScroll=0;return;
            }
            if(catalystSlotIdentity!=null){notice="正在打开下一种催化剂的选槽窗口";return;}
            finishNodePick("催化剂槽位已核对，节点未保存");
            return;
        }
        if(save&&picker.collection()!=null){
            try{
                serialCollectionRoot=picker.confirmedCollection(ticket);
            }catch(IllegalArgumentException invalid){
                returnCollectionEditor();graphFailure=rootMessage(invalid);graphFailureScroll=0;return;
            }
            if(serialCollectionRoot!=picker.initialCollection()){serialEndpointNeedsReview=false;serialCapacityRebind=true;}
            continueCollectionPick();return;
        }
        if(!save&&nativeFailure.isEmpty()){
            if(serialCollectionRoot!=null){returnCollectionEditor();}
            else{requestSerialDestination("route");}
            return;
        }
        if(!save||endpoint==null&&fluid==null){
            if(serialCollectionRoot!=null){returnCollectionEditor();}
            graphFailure=nativeFailure.isEmpty()?"未收到槽位确认，请重新选槽。":nativeFailure;graphFailureScroll=0;
            return;
        }
        if(inputs!=null){completeItemInputs(inputs);return;}
        completeSerialPosition(endpoint,fluid);
        if(serialPicking){graphReturnTicks=0;}
    }
    private Map<String,Object> nativeObservations() {
        Map<String,Object> data=new java.util.LinkedHashMap<String,Object>();
        data.put("active",nativeRequest!=null);data.put("closing",nativeClosing&&nativeRequest!=null);data.put("failure",nativeFailure);
        data.put("requestId",nativeRequest==null?null:nativeRequest.id);data.put("generation",nativeGeneration);
        data.put("input",nativeEditor==null?null:nativeEditor.input().toData());data.put("outputs",nativeEditor==null?null:new ArrayList<Integer>(nativeEditor.outputs()));
        data.put("loads",nativeWindow==null?0:nativeWindow.loads);data.put("mouseEvents",nativeWindow==null?0:nativeWindow.mouseEvents);data.put("keyboardEvents",nativeWindow==null?0:nativeWindow.keyboardEvents);
        NativeConfigurationWindow.Ticket ticket=nativeRequest==null?null:host.nativeConfigurationWindow(nativeRequest.token);
        data.put("serverState",ticket==null?null:ticket.state.name());data.put("windowId",ticket==null?null:ticket.windowId);data.put("machineSlots",ticket==null?null:ticket.machineSlotCount);
        if(nativeRequest!=null&&nativeWindow!=null){try{data.put("client",nativeWindow.observations());}catch(ReflectiveOperationException error){data.put("clientError",rootMessage(error));}}
        return Collections.unmodifiableMap(data);
    }
    /** 只有当前独占对象屏幕及其冻结输入上下文可以派发用途动作。 */
    private boolean ownsObjectPanelUnchecked(){return menu!=null&&treeFlow.phase()==TreeConfigurationFlow.Phase.OBJECT;}
    private boolean ownsObjectPanel()throws ReflectiveOperationException {return ownsObjectPanelUnchecked()&&ui.screen()==menu;}
    /** 普通GuiScreen的Esc先关页；在丢弃编辑上下文前完成产品的取消/等待语义。 */
    private boolean recoverClosedObjectPanel()throws Exception {
        // 同一客户端tick刚由session.tick核过世界、Host租约和镜头；CLOSING不能重开旧页。
        if(!session.editing()||!ownsObjectPanelUnchecked()||ui.screen()!=null||bindings==null||objectMenuBindings!=bindings
                ||objectMenuMarker!=marker()||objectMenuGeneration!=treeFlow.generation()||objectMenuNode!=node().id){return false;}
        if(saving!=null||bindingSaving!=null||restoring!=null||persistenceFailed){
            notice=persistenceFailed?"配置未保存；请重试保存或取消未保存修改":"配置仍在保存或读取；请等待本次结果后返回";
            ui.display(menu);return true;
        }
        if(objectPurposeChosen){
            clearRead();objectPurposeChosen=false;page=Page.NODE;notice="已取消当前未完成编辑；先前保存配置保留";showObjectPanel();
        }else{finishTreeConfiguration();}
        return true;
    }
    private boolean objectInputCurrent(){return objectMenuBindings==bindings&&objectMenuMarker==marker()
            &&objectMenuGeneration==treeFlow.generation()&&objectMenuNode==node().id
            &&session.editing()&&bindingContext(host.snapshot())&&host.configurationReady(session.token());}
    private void enterWorldSelection()throws Exception {
        session.usePlayer();
        if(page==Page.FLUID){roleIndex=0;}
        clearRead();nativeOpenPending=false;objectPurposeChosen=false;page=Page.NODE;
        treeFlow.select();treeFlow.world();menu=null;menuButtons=Collections.emptyList();tree.restore();ui.display(null);
        notice="左键点选对象，再选择用途；配置键查看计划";
    }
    private void showObjectPanel()throws Exception {
        long performanceStarted=System.nanoTime();
        if(!treeFlow.active()||!bindingContext(host.snapshot())){return;}
        if(marker()==null){resumeTree();return;}
        if(!sameTreePlan(tree.screen())){exit();notice="路线或数量已变化，请重新导入";return;}
        Object current=ui.screen();
        if(current!=null&&current!=menu&&current!=tree.screen()){exit();return;}
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.TREE){treeFlow.object();}
        if(treeFlow.phase()!=TreeConfigurationFlow.Phase.OBJECT){return;}
        if(objectPanel==null){objectPanel=new WorldConfigurationPanel(ui);}
        objectMenuBindings=bindings;objectMenuMarker=marker();objectMenuGeneration=treeFlow.generation();objectMenuNode=node().id;
        menu=ui.screenType.getConstructor().newInstance();menuLayout=null;menuButtons=Collections.emptyList();ui.display(menu);
        tracePerformance("对象配置页面构建",performanceStarted);
    }
    private WorldConfigurationPanel.View objectView(){
        List<WorldConfigurationPanel.Action> actions=new ArrayList<WorldConfigurationPanel.Action>();
        Set<WorldConfigurationPanel.Action> enabled=java.util.EnumSet.noneOf(WorldConfigurationPanel.Action.class);
        List<WorldConfigurationPanel.Slot> slots=new ArrayList<WorldConfigurationPanel.Slot>();
        List<String> relations=new ArrayList<String>();ConfigurationDraft.Marker at=marker();
        relations.add("用途："+(objectPurposeChosen?roleLabel():"请选择")+(storageContains(bindings,at)?" · 共享仓储已配置":""));
        TaskConfiguration.Endpoint station=scopedEndpoint(bindings,node().id,2);
        relations.add("加工站："+endpointLabel(station)+" · 共享仓储 "+bindings.storageCount()+" 处");
        boolean details=objectPurposeChosen&&page==Page.SLOTS;
        if(objectPurposeChosen&&page==Page.FLUID){
            relations.clear();String fluid=currentFluid();
            relations.add(fluidLabel(fluid)+" · "+recipeRateLabel(bindings.plan,node().fluidInputsMbPerRun.get(fluid),"mB"));
            relations.add("自动判断访问面 · "+(roleIndex==3?"计划共享来源":"当前节点投入"));
            relations.add(fluidBound()?"此连接已配置":"此连接尚未配置");
            actions.addAll(detailActions(true,node().fluidInputsMbPerRun.size()));enabled.addAll(actions);
            if(!fluidReadReady()){enabled.remove(WorldConfigurationPanel.Action.CONFIRM);}
            if(!fluidBound()){enabled.remove(WorldConfigurationPanel.Action.REMOVE_FLUID);}
        }else if(details){
            int start=inventoryPage*18,end=Math.min(start+18,inventorySize());
            for(int index=start;index<end;index++){
                if(!readResult.configurationEndpoints.isEmpty()){
                    slots.add(new WorldConfigurationPanel.Slot(readResult.configurationEndpoints.get(index).slot,null,0,false));
                }else if(readResult.inventorySlots.isEmpty()){
                    NearbyInventoryAdapter.Observation slot=readResult.slots.get(index);slots.add(new WorldConfigurationPanel.Slot(slot.endpoint.slot,slot.item,slot.count));
                }else{
                    org.betterautosteve.task.TaskRuntime.Slot slot=readResult.inventorySlots.get(index);slots.add(new WorldConfigurationPanel.Slot(slot.endpoint.slot,slot.item,slot.count));
                }
            }
            actions.addAll(detailActions(false,inventorySize()));enabled.addAll(actions);
            if(inventoryPage==0){enabled.remove(WorldConfigurationPanel.Action.PREVIOUS_PAGE);}
            if(end>=inventorySize()){enabled.remove(WorldConfigurationPanel.Action.NEXT_PAGE);}
            if(readResult==null||!readResult.error.isEmpty()||selectedSlots.isEmpty()&&scopedBindingCount()==0){enabled.remove(WorldConfigurationPanel.Action.CONFIRM);}
        }else{
            if(storageContains(bindings,at)){actions.add(WorldConfigurationPanel.Action.REMOVE_STORAGE);}
            if(capability("inventory")){
                if(!storageContains(bindings,at)){actions.add(WorldConfigurationPanel.Action.STORAGE);}
            }
            if(stationChoice()&&(machineRoute()?capability("inventory"):capability("workbench"))){actions.add(WorldConfigurationPanel.Action.MACHINE);}
            if(!node().fluidInputsMbPerRun.isEmpty()&&capability("fluid")&&at!=null){
                actions.add(WorldConfigurationPanel.Action.FLUID_SOURCE);
            }
            if(actions.size()<5&&(objectCapabilities==null||objectCapabilities.capabilities.isEmpty()||!objectCapabilities.capabilityReasons.isEmpty())){actions.add(WorldConfigurationPanel.Action.RECHECK);}
            actions.add(WorldConfigurationPanel.Action.CHOOSE_OTHER);
            actions.add(persistenceFailed?WorldConfigurationPanel.Action.RETRY_SAVE:WorldConfigurationPanel.Action.OVERVIEW);
            actions.add(WorldConfigurationPanel.Action.CLOSE);enabled.addAll(actions);
        }
        if(objectPurposeChosen&&(readResult==null||!readResult.error.isEmpty()||readCommitFailed)){
            // 用途失败时只保留当前编辑与恢复入口，不叠加全部新用途而重复按钮或超出八项预算。
            if(!details&&page!=Page.FLUID){
                actions.clear();enabled.clear();
                Collections.addAll(actions,WorldConfigurationPanel.Action.BACK_OBJECT,WorldConfigurationPanel.Action.CHOOSE_OTHER,WorldConfigurationPanel.Action.CLOSE);
                enabled.addAll(actions);
            }
            if(!actions.contains(WorldConfigurationPanel.Action.RECHECK)){actions.add(0,WorldConfigurationPanel.Action.RECHECK);}
            enabled.add(WorldConfigurationPanel.Action.RECHECK);
        }
        if(persistenceFailed){actions.clear();Collections.addAll(actions,WorldConfigurationPanel.Action.RETRY_SAVE,WorldConfigurationPanel.Action.DISCARD_EDIT);enabled.clear();enabled.addAll(actions);}
        Map<WorldConfigurationPanel.Action,String> reasons=new java.util.EnumMap<WorldConfigurationPanel.Action,String>(WorldConfigurationPanel.Action.class);
        reasons.put(WorldConfigurationPanel.Action.CONFIRM,readResult==null||!readResult.error.isEmpty()?"近距检查未通过；请重新检查并处理实际原因":page==Page.FLUID?"未找到允许当前流体方向的接口；请检查机器访问权限": "请选择至少一个实际收货槽；或取消返回对象");
        reasons.put(WorldConfigurationPanel.Action.REMOVE_FLUID,"当前没有此流体连接，无需移除");
        reasons.put(WorldConfigurationPanel.Action.PREVIOUS_PAGE,"已在第一页");reasons.put(WorldConfigurationPanel.Action.NEXT_PAGE,"已在最后一页");
        List<String> detail=new ArrayList<String>();detail.add("当前节点 "+node().id+" · 修订 "+bindings.revision);detail.add("产物："+itemLabel(node().output));
        detail.add("访问面："+sideLabel(at==null?-1:at.side));detail.add("所选物理槽："+selectedSlots);
        if(objectCapabilities!=null&&capabilitiesMarker==at){for(Map.Entry<String,String> reason:objectCapabilities.capabilityReasons.entrySet()){detail.add(reason.getKey()+"："+reason.getValue());}}
        detail.add(notice);
        if(saving!=null||bindingSaving!=null||restoring!=null){enabled.clear();for(WorldConfigurationPanel.Action action:actions){reasons.put(action,"配置仍在保存或读取；请等待本次结果");}}
        return new WorldConfigurationPanel.View(at==null?"尚未选对象":selectedObjectLabel+" ("+at.x+", "+at.y+", "+at.z+")",node().output,itemLabel(node().output)+" ×"+node().target,
                page==Page.FLUID&&objectPurposeChosen?"完成后保存 · 悬停查看详情":details?"收货槽位 · 第 "+(inventoryPage+1)+" / "+Math.max(1,(inventorySize()+17)/18)+" 页":
                "按实际接口选择用途 · 悬停查看详情",relations,notice,actions,enabled,slots,selectedSlots,detail,reasons);
    }
    private boolean capability(String name){return objectCapabilities!=null&&capabilitiesMarker==marker()&&objectCapabilities.capabilities.contains(name);}
    static String capabilitiesNotice(ConfigurationRead.Result result){
        if(!result.error.isEmpty()){return readFailureNotice(result.error);}
        StringBuilder text=new StringBuilder(result.capabilities.isEmpty()?"尚未识别出可用用途":"已识别对象用途；请选择用途");
        for(Map.Entry<String,String> reason:result.capabilityReasons.entrySet()){
            text.append("；").append("inventory".equals(reason.getKey())?"物品":"fluid".equals(reason.getKey())?"流体":"工作台").append("：").append(reason.getValue());
        }
        if(!result.capabilityReasons.isEmpty()){text.append("；可重新检查，或另选对象");}
        return text.toString();
    }
    static List<WorldConfigurationPanel.Action> detailActions(boolean fluid,int size){
        List<WorldConfigurationPanel.Action> actions=new ArrayList<WorldConfigurationPanel.Action>();
        actions.add(WorldConfigurationPanel.Action.CONFIRM);
        if(fluid){actions.add(WorldConfigurationPanel.Action.REMOVE_FLUID);if(size>1){actions.add(WorldConfigurationPanel.Action.PREVIOUS_FLUID);actions.add(WorldConfigurationPanel.Action.NEXT_FLUID);}}
        else if(size>18){actions.add(WorldConfigurationPanel.Action.PREVIOUS_PAGE);actions.add(WorldConfigurationPanel.Action.NEXT_PAGE);}
        actions.add(WorldConfigurationPanel.Action.BACK_OBJECT);actions.add(WorldConfigurationPanel.Action.CLOSE);
        return actions;
    }
    static String readFailureNotice(String reason){return "检查失败："+reason+"；对象和编辑已保留，可在原处重新检查";}
    private static String endpointLabel(TaskConfiguration.Endpoint at){return at==null?"未连接":"("+at.x+", "+at.y+", "+at.z+")";}
    private void objectAction(int id)throws Exception {
        if(!sameTreePlan(tree.screen())){exit();return;}
        if(id>=2000){
            int slot=id-2000;boolean visible=false;for(WorldConfigurationPanel.Slot shown:objectView.slots){if(shown.physical==slot){visible=true;break;}}
            if(!visible||page!=Page.SLOTS||readResult==null||!readResult.error.isEmpty()||!readMatches(readResult.request)){return;}
            if(!readResult.inventorySlots.isEmpty()&&!readResult.inventoryAccessible.contains(slot)){notice="该槽在所选访问面不可操作";return;}
            if(!selectedSlots.remove(slot)){selectedSlots.add(slot);}showObjectPanel();return;
        }
        if(id<0||id>=WorldConfigurationPanel.Action.values().length){return;}
        WorldConfigurationPanel.Action action=WorldConfigurationPanel.Action.values()[id];
        switch(action){
            case FLUID_SOURCE:case FLUID_INPUT:
                if(node().fluidInputsMbPerRun.isEmpty()){return;}
                if(marker()==null){notice="请先选择流体来源对象";showObjectPanel();return;}
                treeFlow.select();clearRead();objectPurposeChosen=true;page=Page.FLUID;roleIndex=action==WorldConfigurationPanel.Action.FLUID_SOURCE?3:4;
                requestRead(false);return;
            case PREVIOUS_FLUID:case NEXT_FLUID:
                if(page!=Page.FLUID||node().fluidInputsMbPerRun.isEmpty()){return;}
                treeFlow.select();fluidIndex=Math.floorMod(fluidIndex+(action==WorldConfigurationPanel.Action.NEXT_FLUID?1:-1),node().fluidInputsMbPerRun.size());
                clearRead();requestRead(false);return;
            case REMOVE_FLUID:
                if(page==Page.FLUID&&fluidBound()){
                    bindings=bindings.removeFluidPort(node().id,fluidRole(),currentFluid(),fluidAddress());
                    clearRead();objectPurposeChosen=false;roleIndex=0;page=Page.NODE;notice="正在保存流体连接移除";saveBindings();showObjectPanel();
                }return;
            case STORAGE:case MACHINE:
                treeFlow.select();clearRead();nativeOpenPending=false;objectPurposeChosen=true;
                roleIndex=action==WorldConfigurationPanel.Action.STORAGE?0:2;
                page=rolePage();restoreSelectedSlots();
                if(action==WorldConfigurationPanel.Action.MACHINE&&machineRoute()){openNativeMachine();if(treeFlow.phase()==TreeConfigurationFlow.Phase.OBJECT){showObjectPanel();}return;}
                requestRead(true);if(treeFlow.phase()==TreeConfigurationFlow.Phase.OBJECT){showObjectPanel();}return;
            case CONFIRM:requestRead(true);return;
            case REMOVE_STORAGE:treeFlow.select();roleIndex=0;removeStorage();objectPurposeChosen=false;showObjectPanel();return;
            case PREVIOUS_PAGE:inventoryPage=Math.max(0,inventoryPage-1);showObjectPanel();return;
            case NEXT_PAGE:inventoryPage=Math.min(Math.max(0,(inventorySize()-1)/18),inventoryPage+1);showObjectPanel();return;
            case CHOOSE_OTHER:enterWorldSelection();return;
            case OVERVIEW:if(page==Page.FLUID){roleIndex=0;}clearRead();nativeOpenPending=false;objectPurposeChosen=false;treeFlow.overview();menu=null;ui.display(null);page=Page.NODE;resumeTree();return;
            case SAVE_PLAN:saveBindings();return;
            case RESTORE_PLAN:restoreBindings();return;
            case BACK_OBJECT:clearRead();objectPurposeChosen=false;page=Page.NODE;showObjectPanel();return;
            case RECHECK:requestRead(objectPurposeChosen?readKind():ConfigurationRead.Kind.CAPABILITIES,objectPurposeChosen&&retryReadCommit);return;
            case RETRY_SAVE:saveBindings();return;
            case DISCARD_EDIT:discardUnsaved();return;
            case CLOSE:finishTreeConfiguration();return;
            default:return;
        }
    }
    @SubscribeEvent public void worldRelations(RenderWorldLastEvent event){
        if(!treeFlow.active()||bindings==null||!session.editing()){return;}
        try{
            if(!bindingContext(host.snapshot())||!host.configurationReady(session.token())){return;}
            double[] renderOrigin;
            if(session.phase()==ConfigurationSession.Phase.PLAYER){
                Object game=ui.minecraft,player=ui.player.get(game);
                if(!playerView(ui.world.get(game),player,ui.renderView.get(game),bindings.dimension)){return;}
                renderOrigin=ConfigurationCamera.renderPosition(player,event.partialTicks);
            }else{
                if(!camera.valid(lease())){return;}
                renderOrigin=camera.cameraPosition(lease(),event.partialTicks);
            }
            if(worldOverlay==null){worldOverlay=new WorldConfigurationOverlay();}
            if(worldScene==null||sceneBindings!=bindings||sceneMarker!=marker()||sceneNode!=node().id){
                worldScene=WorldConfigurationOverlay.capture(bindings,node().id,marker());sceneBindings=bindings;sceneMarker=marker();sceneNode=node().id;
            }
            worldOverlay.draw(worldScene,renderOrigin,bindings.dimension);
        }catch(Exception|LinkageError error){fail(error);}
    }
    private void rebuildMenu()throws Exception {if(readRequest!=null&&readResult==null){return;}if(graphScreen!=null){showGraph();return;}if(treeFlow.active()){showObjectPanel();return;}menuLines=lines(true);menu=ui.screenType.getConstructor().newInstance();ui.display(menu);}
    @SubscribeEvent public void init(GuiScreenEvent.InitGuiEvent.Post event) {
        try {
            if(taskControls.init(event)){return;}
            Object screen=ui.eventGui.get(event);
            if(graphScreen!=null&&screen==graphScreen){refreshGraphLayout();return;}
            if(nativeWindow!=null&&nativeWindow.owns(screen)){return;}
            if(treeFlow.owns(screen)){
                if(!sameTreePlan(screen)){throw new IllegalStateException("树重建时路线或数量已变化");}
                tree.bind(screen,bindings.plan);installImport(event,screen);return;
            }
            if(menu==null||screen!=menu){installImport(event,screen);return;}
            Object raw=event.getClass().getField("buttonList").get(event);
            if(!(raw instanceof List<?>)){throw new IllegalStateException("原生按钮清单不可用");}
            if(treeFlow.phase()==TreeConfigurationFlow.Phase.OBJECT){
                objectView=objectView();objectLayout=WorldConfigurationPanel.create(ui.width(menu),ui.height(menu),ui.scaleFactor(),objectView);
                List<Object> buttons=new ArrayList<Object>();
                for(WorldConfigurationPanel.Button spec:objectLayout.buttons){Object button=ui.button(spec.id,spec.x,spec.y,spec.width,spec.height,spec.label);ui.buttonEnabled.setBoolean(button,spec.enabled);buttons.add(button);}
                ((List<?>)raw).clear();for(Object button:buttons){List.class.getMethod("add",Object.class).invoke(raw,button);}
                menuButtons=Collections.unmodifiableList(buttons);return;
            }
            String[] labels=pageLabels();
            ConfigurationMenuLayout layout=ConfigurationMenuLayout.page(ui.width(menu),ui.height(menu),ui.scaleFactor(),labels,page==Page.SLOTS);
            List<Object> buttons=new ArrayList<Object>();
            for(int id=0;id<labels.length;id++){Object button=ui.button(id,layout.x(id),layout.y(id),layout.width(id)*layout.zoom,layout.height(id)*layout.zoom,layout.label(id));ui.buttonEnabled.setBoolean(button,buttonEnabled(id));buttons.add(button);}
            ((List<?>)raw).clear();
            for(Object button:buttons){List.class.getMethod("add",Object.class).invoke(raw,button);}
            menuLayout=layout;menuButtons=Collections.unmodifiableList(buttons);
        }catch(Exception | LinkageError error){fail(error);}
    }
    @SubscribeEvent public void background(GuiScreenEvent.DrawScreenEvent.Pre event) {
        try{
            // ChromaticTooltips 先在 Post 绘制已登记的提示；运行页须提前绘制并保留 Post。
            Object screen=ui.eventGui.get(event);
            if(TaskRunInputLock.owns(screen)){
                try{
                    if(taskRunInput.draw(screen)){
                        if(runFeedbackFailed){host.confirmFeedbackAvailable();runFeedbackFailed=false;}
                        return;
                    }
                }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
                    taskRunInput.failed(error);
                    if(!runFeedbackFailed){host.stopForMissingFeedback();ScreenNotice.alert("运行反馈无法显示，任务已停止。请检查游戏日志。");log.warn("运行反馈无法显示，任务已停止",error);}
                    runFeedbackFailed=true;
                    return;
                }
            }
            if(taskControls.background(event)){return;}
            if(ui.eventGui.get(event)==graphScreen){
                event.setCanceled(true);refreshGraphLayout();
                if(serialRecipePicker&&serialRoute!=null&&graphFailure.isEmpty()){
                    drawSerialRecipeTree();return;
                }
                graphView=graphView();
                boolean samplePage=serialSamples!=null&&graphFailure.isEmpty();
                boolean remoteSlots=remoteSlotPicker!=null&&graphFailure.isEmpty();
                graphPanel.draw(graphScreen,graph,graphLayout,graphSelected,graphView,notice,graphAdding,graphMovingNode,
                        samplePage||remoteSlots||profileMenu!=null?-1:event.mouseX,
                        samplePage||remoteSlots||profileMenu!=null?-1:event.mouseY,
                        this::drawGraphResource,this::drawGraphStack);
                if(profileMenu!=null){profileMenu.draw(ui,graphLayout,event.mouseX,event.mouseY);}
                if(remoteSlots){
                    try{graphPanel.drawRemoteSlots(graphLayout,remoteSlotPicker,remoteSlotRead!=null,event.mouseX,event.mouseY);}
                    catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                        remoteSlotFailure("该方块的只读选槽界面无法显示");
                    }
                }
                if(samplePage){
                    try{graphPanel.drawSamples(graphScreen,tree.screen(),graphLayout,serialSamples,event.mouseX,event.mouseY,this::drawGraphResource);}
                    catch(ReflectiveOperationException|RuntimeException|LinkageError changed){serialSamples.error("资源显示失败："+rootMessage(changed));}
                }
                if(graphFailure!=null&&!graphFailure.isEmpty()){
                    String title=serialDraft!=null&&serialDraft.kind.catalyst()?"催化剂配置未完成":"容器配置未完成";
                    graphFailureScroll=graphPanel.drawFailure(graphLayout,title,graphFailure,graphFailureScroll,event.mouseX,event.mouseY);
                }return;
            }
            if(treeFlow.owns(ui.eventGui.get(event))){
                if(objectPanel==null){objectPanel=new WorldConfigurationPanel(ui);}
                overviewLayout=WorldConfigurationPanel.createOverview(ui.width(tree.screen()),ui.height(tree.screen()),ui.scaleFactor(),overviewView());
                tree.reserve(Math.max(0,overviewLayout.left-8));
                return;
            }
            if(menu==null||ui.eventGui.get(event)!=menu){return;}
            if(ownsObjectPanel()){
                event.setCanceled(true);objectView=objectView();objectPanel.draw(objectLayout,objectView,event.mouseX,event.mouseY);return;
            }
            if(menuLayout!=null){
                event.setCanceled(true);
                ui.background.invoke(menu);
                String hint="";
                for(int id=0;id<menuButtons.size();id++){
                    if(!"-".equals(menuLayout.label(id))&&menuLayout.contains(id,event.mouseX,event.mouseY)&&!ui.buttonEnabled.getBoolean(menuButtons.get(id))){
                        hint=menuDisabledReason(id);break;
                    }
                }
                ui.paintMenu(menuLines,menuLayout,menuButtons,event.mouseX,event.mouseY,hint);
            }
        }
        catch(Exception | LinkageError error){fail(error);}
    }
    @SubscribeEvent public void action(GuiScreenEvent.ActionPerformedEvent.Pre event) {
        try {
            if(taskControls.action(event)){
                Object source=ui.eventGui.get(event);
                if(taskControls.pendingEntry(source)){tree.blockInput(source);blockedEntryScreen=source;}
                return;
            }
            Object eventButton=event.getClass().getField("button").get(event);
            if(ui.eventGui.get(event)==importScreen&&eventButton==importButton){event.setCanceled(true);if(treeFlow.active()){finishTreeConfiguration();}else{importPlan(importScreen);}return;}
            if(menu==null||ui.eventGui.get(event)!=menu){return;}
            event.setCanceled(true);Object button=eventButton;
            int id=((Number)ui.buttonId.get(button)).intValue();
            if(saving!=null||bindingSaving!=null||restoring!=null){notice="配置仍在读写，请等待结果";return;}
            if(treeFlow.phase()==TreeConfigurationFlow.Phase.OBJECT){
                if(ownsObjectPanel()&&menuButtons.contains(button)&&ui.buttonEnabled.getBoolean(button)&&objectInputCurrent()){objectAction(id);}return;
            }
            if(page!=Page.POSITIONS){pageAction(id);menuLines=lines(true);return;}
            if(id==0){save();}else if(id==1){draft=baseline;bindings=bindingBaseline;selected=0;clearRead();notice="已取消未保存修改；任务未改变";}
            else if(id==2){ui.display(null);menu=null;}
            else if(id==3){exit();}
            else if(id==4){selected=Math.max(0,selected-1);}else if(id==5){selected=Math.min(Math.max(0,draft.markers.size()-1),selected+1);}
            else if(id==6){clearRead();page=Page.NODE;rebuildMenu();}
            else if(id==7){saveBindings();}
        }catch(Exception | LinkageError error){fail(error);}
    }
    private void save() {
        if(draft==null||draft.markers.isEmpty()){notice="没有位置标记可保存";return;}
        if(saving!=null){notice="正在保存，请稍候";return;}
        final ConfigurationDraft frozen=draft;final Path target=directory;
        savingDraft=frozen;notice="正在保存位置草稿…";
        saving=files.submit(()->{Files.createDirectories(target);return ConfigurationDraft.write(target,frozen);});
    }

    private boolean bindingContext(Map<String,Object> state){
        return bindings!=null&&bindings.worldKey.equals(state.get("worldKey"))&&bindings.episode.equals(state.get("episode"))
                &&bindings.playerUuid.equals(state.get("playerUuid"))&&Integer.valueOf(bindings.dimension).equals(state.get("dimension"));
    }
    private void clearRead(){nativeFluidSave=null;sourceDiscoveryOriginal=null;sourceInventoryRead=null;readRequest=null;readResult=null;saveAfterRead=false;retryReadCommit=false;readCommitFailed=false;selectedSlots.clear();inventoryPage=0;}
    private int inventorySize(){return readResult==null?0:readResult.inventorySize();}
    private List<NearbyInventoryAdapter.Observation> displayedInventory(){
        if(readResult==null||!readResult.error.isEmpty()||!readResult.configurationEndpoints.isEmpty()){return Collections.emptyList();}
        if(readResult.inventorySlots.isEmpty()){return readResult.slots;}
        List<NearbyInventoryAdapter.Observation> values=new ArrayList<NearbyInventoryAdapter.Observation>();
        int start=InventorySlotPage.page(inventoryPage,inventorySize())*27;
        for(int i=start;i<Math.min(start+27,inventorySize());i++){values.add(NearbyInventoryAdapter.Observation.configuration(readResult.inventorySlots.get(i)));}
        return Collections.unmodifiableList(values);
    }
    private void changeInventoryPage(int delta)throws Exception{inventoryPage=InventorySlotPage.page(inventoryPage+delta,inventorySize());rebuildMenu();}
    static boolean storageContains(StationBindings value,ConfigurationDraft.Marker at){
        if(value==null||at==null||value.dimension!=at.dimension){return false;}
        for(TaskConfiguration.Endpoint container:value.storageContainers){if(container.includesBlock(at.x,at.y,at.z)){return true;}}
        for(org.betterautosteve.inventory.GenericFluidPort.Address store:value.fluidStores()){
            if(store.x==at.x&&store.y==at.y&&store.z==at.z){return true;}
        }
        for(TaskConfiguration.FluidBinding source:value.fluidBindings){
            if(source.role==TaskConfiguration.Role.SOURCE&&source.address.x==at.x&&source.address.y==at.y&&source.address.z==at.z){return true;}
        }
        return false;
    }
    static List<String> storageLines(StationBindings value,ConfigurationDraft.Marker at){
        List<String> lines=new ArrayList<String>();
        if(value==null){lines.add("请先导入当前合成树");return lines;}
        boolean shared=value.sharedStorage||value.storageCount()>0;
        lines.add(shared?"计划共享池："+value.storageCount()+" 个容器":"旧来源槽保留；尚未启用共享池");
        lines.add(at==null?"尚未选择仓储容器":storageContains(value,at)?"当前容器已在共享池":"当前容器尚未加入");
        lines.add("助手自动检索材料，无需选择来源槽");
        lines.add(shared?"所有配方共享；执行前重新扫描":"加入后改用共享池，替换旧来源槽");
        return Collections.unmodifiableList(lines);
    }
    static boolean storageReadReady(ConfigurationRead.Request expected,ConfigurationRead.Result result,StationBindings value,
            ConfigurationDraft.Marker at,String token,Map<String,Object> state){
        if(result!=null&&(!result.configurationEndpoints.isEmpty()||!result.inventorySlots.isEmpty())){
            return result.error.isEmpty()&&matchingRead(expected,result.request,value,at,token,state,ConfigurationRead.Kind.INVENTORY)
                    &&result.request.side==at.side&&result.furnace==null&&result.gtInventory==null&&!result.workbenchValidated;
        }
        if(result==null||!result.error.isEmpty()||result.slots.size()!=27||result.furnace!=null||result.workbenchValidated
                ||!matchingRead(expected,result.request,value,at,token,state,ConfigurationRead.Kind.CHEST)){return false;}
        for(int slot=0;slot<27;slot++){
            TaskConfiguration.Endpoint endpoint=result.slots.get(slot).endpoint;
            if(endpoint==null||endpoint.location!=TaskConfiguration.Location.BLOCK||!value.worldKey.equals(endpoint.worldKey)
                    ||endpoint.dimension!=at.dimension||endpoint.x!=at.x||endpoint.y!=at.y||endpoint.z!=at.z
                    ||!NearbyInventoryAdapter.CHEST.equals(endpoint.adapter)||endpoint.adapterVersion!=1||endpoint.slot!=slot
                    ||endpoint.side!=-1||endpoint.playerUuid!=null){return false;}
        }
        return true;
    }
    private boolean storageReadReady(){return roleIndex==0&&page==Page.STORAGE
            &&storageReadReady(readRequest,readResult,bindings,marker(),session.token(),host.snapshot());}
    private void removeStorage(){
        if(roleIndex!=0||!storageContains(bindings,marker())){notice="当前容器不在共享池，未修改配置";return;}
        bindings=bindings.removeStorageContainer(marker());clearRead();
        notice="正在保存仓储移除；同箱去向保留";if(treeFlow.active()){saveBindings();};
    }
    private ExecutionPlan.Node node(){return bindings.plan.steps.get(nodeIndex).node;}
    private ConfigurationDraft.Marker marker(){return draft==null||draft.markers.isEmpty()||selected<0?null:draft.markers.get(Math.min(selected,draft.markers.size()-1));}
    private WorkbenchSelection choice(){for(WorkbenchSelection item:workbenchChoices){if(item.nodeId==node().id){return item;}}return null;}
    private FurnaceSelection furnaceChoice(){for(FurnaceSelection item:furnaceChoices){if(item.nodeId==node().id){return item;}}return null;}
    private GenericMachineSelection machineChoice(){for(GenericMachineSelection item:machineChoices){if(item.nodeId==node().id){return item;}}return null;}
    private boolean machineRoute(){return furnaceChoice()!=null||machineChoice()!=null;}
    private String roleLabel(){return page==Page.FLUID?(roleIndex==3?"计划共享流体来源":"当前节点流体投入"):roleIndex==0?"计划共享仓储":roleIndex==2&&bindings!=null&&machineRoute()?(furnaceChoice()!=null?"熔炉":"机器"):ROLES[roleIndex];}
    private Page rolePage(){
        if(roleIndex==0){return Page.STORAGE;}
        if(roleIndex!=2){return Page.SLOTS;}
        return furnaceChoice()!=null?Page.FURNACE:machineChoice()!=null?Page.NODE:Page.WORKBENCH;
    }
    private boolean stationChoice(){return choice()!=null||machineRoute();}
    private ConfigurationRead.Kind readKind(){return page==Page.FLUID?ConfigurationRead.Kind.FLUID:page==Page.FURNACE?ConfigurationRead.Kind.FURNACE:page==Page.WORKBENCH?ConfigurationRead.Kind.WORKBENCH:ConfigurationRead.Kind.INVENTORY;}
    private String currentFluid(){return fluidIdentity(node(),fluidIndex);}
    static String fluidIdentity(ExecutionPlan.Node node,int index){
        if(node==null||node.fluidInputsMbPerRun.isEmpty()){throw new IllegalArgumentException("当前节点没有NEI流体投入");}
        return new ArrayList<String>(node.fluidInputsMbPerRun.keySet()).get(Math.floorMod(index,node.fluidInputsMbPerRun.size()));
    }
    static String fluidLabel(String identity){return GameDisplayNames.fluid(identity).name;}
    private TaskConfiguration.Role fluidRole(){return roleIndex==3?TaskConfiguration.Role.SOURCE:TaskConfiguration.Role.INPUT;}
    private org.betterautosteve.inventory.GenericFluidPort.Address fluidAddress(){
        ConfigurationDraft.Marker at=marker();
        for(TaskConfiguration.FluidBinding binding:bindings.fluidBindings){if(binding.stepNodeId==node().id&&binding.role==fluidRole()
                &&binding.fluidIdentity.equals(currentFluid())&&binding.address.dimension==at.dimension&&binding.address.x==at.x
                &&binding.address.y==at.y&&binding.address.z==at.z){return binding.address;}}
        return new org.betterautosteve.inventory.GenericFluidPort.Address(bindings.worldKey,at.dimension,at.x,at.y,at.z,Math.max(0,at.side));
    }
    static boolean fluidDirectionReady(org.betterautosteve.inventory.GenericFluidPort.Observation observation,String identity,boolean fill){
        return observation!=null&&!observation.tanks.isEmpty()&&identity!=null&&identity.equals(observation.checkedFluidIdentity)
                &&observation.fillDirection!=null&&observation.fillDirection.booleanValue()==fill&&Boolean.TRUE.equals(observation.directionAllowed);
    }
    private boolean fluidReadReady(){return page==Page.FLUID&&readResult!=null&&readResult.error.isEmpty()&&readResult.fluid!=null
            &&fluidDirectionReady(readResult.fluid,currentFluid(),fluidRole()!=TaskConfiguration.Role.SOURCE)&&readMatches(readResult.request);}
    private boolean fluidBound(){
        if(marker()==null||node().fluidInputsMbPerRun.isEmpty()){return false;}
        for(TaskConfiguration.FluidBinding binding:bindings.fluidBindings){if(binding.stepNodeId==node().id&&binding.role==fluidRole()
                &&binding.fluidIdentity.equals(currentFluid())&&binding.address.dimension==marker().dimension&&binding.address.x==marker().x
                &&binding.address.y==marker().y&&binding.address.z==marker().z){return true;}}
        return false;
    }
    static String sideLabel(int side){return side>=0&&side<6?new String[]{"底面","顶面","北面","南面","西面","东面"}[side]:"尚未选定";}
    private String[] pageLabels(){
        if(page==Page.NODE){return new String[]{"上一节点","下一节点","上一角色","下一角色",bindings!=null&&marker()==null?"恢复最近配置":"读取并配置","返回位置"};}
        if(page==Page.WORKBENCH){return new String[]{"核验工作台","保存站点","返回节点","退出并返回角色",showGrid?"返回核验摘要":"查看九格布局","返回位置"};}
        if(page==Page.STORAGE){return new String[]{"重新读取容器","加入共享仓储","移除当前仓储","返回节点","退出配置"};}
        if(page==Page.FURNACE){return new String[]{"输入0｜顶面","燃料1｜只读","产物2｜底面","清空选槽","重新读取","确认当前绑定","返回节点","退出配置"};}
        if(page==Page.SLOTS){
            String[] labels=new String[35];for(int i=0;i<27;i++){int slot=InventorySlotPage.physical(i,inventoryPage,inventorySize());labels[i]=slot<0?"-":String.format(java.util.Locale.ROOT,"%s%02d",selectedSlots.contains(slot)?"+":"",slot+1);}
            String[] actions={"全选可见槽","清空选择","重新读取",selectedSlots.isEmpty()&&scopedBindingCount()>0?"移除此处绑定":"保存绑定","返回节点","退出并返回角色","上一页","下一页"};
            System.arraycopy(actions,0,labels,27,actions.length);
            return InventorySlotPage.pages(inventorySize())<=1?java.util.Arrays.copyOf(labels,33):labels;
        }
        return new String[]{"保存位置草稿","取消本次修改","返回世界","退出并返回角色","上一位置","下一位置","配置节点与槽位","保存计划配置"};
    }
    private String menuDisabledReason(int id){
        if(bindings==null){return "请先从当前 NEI 合成树进入配置";}
        if(page==Page.NODE){return "请先选用与该配方匹配的角色和站点";}
        if(page==Page.WORKBENCH){return "请先走近并核验工作台";}
        if(page==Page.FURNACE){return id==1?"燃料由玩家管理":id==5?"请核验并选中输入槽和产物槽":"请先走近并读取熔炉";}
        if(page==Page.STORAGE){
            if(marker()==null){return "请先选择容器";}
            if(id==2){return "当前容器未加入共享仓储";}
            return storageContains(bindings,marker())?"已加入共享仓储":"请走近并重新读取容器";
        }
        if(id==33||id==34){return id==33?"已是第一页":"已是最后一页";}
        if(inventorySize()==0){return "请先走近并读取容器";}
        return id==30?"请先选择槽位":"该位置没有可用槽位";
    }
    private boolean buttonEnabled(int id){
        if(page==Page.NODE){return id==5||bindings!=null&&(id!=4||marker()==null||roleIndex<=2&&(roleIndex!=2||stationChoice()));}
        if(page==Page.FURNACE){return id>=6||id==4||id!=1&&furnaceReadReady()&&(id!=5||furnaceSlotsReady(selectedSlots));}
        if(page==Page.STORAGE){return id==0?marker()!=null:id==1?storageReadReady()&&!storageContains(bindings,marker()):id==2?storageContains(bindings,marker()):true;}
        if(page==Page.SLOTS){boolean ready=readResult!=null&&readResult.error.isEmpty()&&inventorySize()>0;return id>=33?ready&&(id==33?inventoryPage>0:inventoryPage+1<InventorySlotPage.pages(inventorySize())):id==29||id>=31||ready&&(id<27?InventorySlotPage.physical(id,inventoryPage,inventorySize())>=0:id!=30||!selectedSlots.isEmpty()||scopedBindingCount()>0);}
        if(page==Page.WORKBENCH){return id!=1||readResult!=null&&readResult.error.isEmpty()&&readResult.workbenchValidated;}
        return true;
    }
    private int scopedBindingCount(){
        if(bindings==null||marker()==null){return 0;}ConfigurationDraft.Marker at=marker();int count=0;
        TaskConfiguration.Role role=roleIndex==0?TaskConfiguration.Role.SOURCE:TaskConfiguration.Role.DEPOSIT;
        for(TaskConfiguration.Binding binding:bindings.bindings){TaskConfiguration.Endpoint endpoint=binding.endpoint;if(binding.stepNodeId==node().id&&binding.role==role&&endpoint.x==at.x&&endpoint.y==at.y&&endpoint.z==at.z){count++;}}
        return count;
    }
    private List<String> bindingLines(){
        List<String> text=new ArrayList<String>();text.add(page==Page.SLOTS?"容器槽位选择（+ 表示已选）":page==Page.WORKBENCH?"工作台站点（不是持久库存槽）":"冻结计划：节点与角色");
        if(bindings==null){text.add("请先在真实NEI树点击“导入助手计划”");text.add("沿用树中全部路线与数量，不另设目标");text.add("本页不会启动或恢复任务");text.add("返回位置后退出镜头，再打开NEI树");text.add(notice);return text;}
        ExecutionPlan.Node current=node();
        String outputUnit=current.outputKind==ExecutionPlan.OutputKind.FLUID_MB?" mB":" 件";
        text.add("节点 "+current.id+"｜目标 "+current.target+outputUnit+"｜"+recipeRateLabel(bindings.plan,current.outputPerRun,outputUnit.trim()));
        if(roleIndex==0){text.addAll(storageLines(bindings,marker()));text.add(notice);return text;}
        if(page==Page.WORKBENCH&&showGrid&&choice()!=null){
            text.add("NEI选定布局简写；完整身份保留于冻结计划");
            for(int row=0;row<3;row++){String line="";for(int col=0;col<3;col++){if(col>0){line+=" | ";}line+=itemLabel(choice().grid.get(row*3+col));}text.add(line);}
            return text;
        }
        if(page==Page.SLOTS){
            text.add(ROLES[roleIndex]+"｜已选 "+selectedSlots.size()+" / "+inventorySize()+"｜页 "+(inventoryPage+1)+"/"+InventorySlotPage.pages(inventorySize()));
            text.add(notice);
            String slot="尚未读取：真实角色需走近，镜头位置无权限";
            if(readResult!=null&&readResult.error.isEmpty()&&inventorySize()>detailSlot){
                if(!readResult.configurationEndpoints.isEmpty()){slot="物理槽 "+readResult.configurationEndpoints.get(detailSlot).slot+"｜库存未读取";}
                else if(!readResult.inventorySlots.isEmpty()){org.betterautosteve.task.TaskRuntime.Slot item=readResult.inventorySlots.get(detailSlot);slot="槽 "+(detailSlot+1)+" × "+item.count+"｜"+(item.item==null?"空":item.item);}
                else{NearbyInventoryAdapter.Observation item=readResult.slots.get(detailSlot);slot="槽 "+(detailSlot+1)+" × "+item.count+"｜"+(item.item==null?"空":item.item);}
            }
            text.add(slot);text.add("同槽多角色只计一份库存；保存前重新近距核验");
        }else{
            text.add("产物："+itemLabel(current.output));
            text.add("角色："+roleLabel()+"｜工作台 "+bindings.workbenches.size()+" / 熔炉 "+bindings.furnaces.size());
            ConfigurationDraft.Marker at=marker();text.add(at==null?"尚无位置标记":("真实位置：("+at.x+", "+at.y+", "+at.z+")"));
            text.add(notice);
        }
        return text;
    }
    private void pageAction(int id)throws Exception {
        if(page==Page.NODE){
            if(id==5){page=Page.POSITIONS;clearRead();rebuildMenu();return;}
            if(bindings==null){notice="请先在真实NEI树导入计划";return;}
            clearRead();
            if(id==0){nodeIndex=Math.floorMod(nodeIndex-1,bindings.plan.steps.size());}
            if(id==1){nodeIndex=(nodeIndex+1)%bindings.plan.steps.size();}
            if(id==2){roleIndex=roleIndex==2?0:Math.floorMod(roleIndex-1,ROLES.length);}
            if(id==3){roleIndex=roleIndex==0?2:(roleIndex+1)%ROLES.length;}
            if(id==4){
                if(marker()==null){restoreBindings();return;}
                if(roleIndex!=0&&roleIndex!=2){notice="此角色不能创建物品绑定";return;}
                if(roleIndex==2&&!stationChoice()){notice="当前节点加工站尚未认证";return;}
                page=rolePage();showGrid=false;
                requestRead(false);
            }
            rebuildMenu();return;
        }
        if(page==Page.STORAGE){
            if(id==4){exit();return;}
            if(id==3){page=Page.NODE;clearRead();rebuildMenu();return;}
            if(id==0){requestRead(false);return;}
            if(id==2){removeStorage();rebuildMenu();return;}
            if(id==1){if(storageReadReady()&&!storageContains(bindings,marker())){requestRead(true);}else{notice="请先选择未加入的容器并近距核验";}return;}
            return;
        }
        if(page==Page.FURNACE){
            if(id==7){exit();return;}
            if(id==6){page=Page.NODE;clearRead();rebuildMenu();return;}
            if(id==4){requestRead(false);return;}
            if(id==5){if(!furnaceSlotsReady(selectedSlots)||!furnaceReadReady()){notice="请先近距读取并显式选择输入0与产物2";}else{requestRead(true);}return;}
            if(!furnaceReadReady()){notice="等待有效近距整炉读取后再选槽";return;}
            if(id==1){notice="燃料为设施条件，本助手不选择或补充燃料";return;}
            if(id==0||id==2){toggleFurnaceSlot(selectedSlots,id);}
            if(id==3){selectedSlots.clear();}
            rebuildMenu();return;
        }
        if(page==Page.SLOTS){
            if(id==33||id==34){changeInventoryPage(id==33?-1:1);return;}
            if(id==32){exit();return;}
            if(id==31){page=Page.NODE;clearRead();rebuildMenu();return;}
            if(roleIndex==0){notice="来源按整容器配置，无需选择槽位";return;}
            if(id==29){requestRead(false);return;}
            if(id==30){if(selectedSlots.isEmpty()&&scopedBindingCount()==0){notice="请先选择实际槽位";}else{requestRead(true);}return;}
            if(readResult==null||!readResult.error.isEmpty()||inventorySize()==0){notice="等待有效近距读取后再选槽";return;}
            if(id<27){int physical=InventorySlotPage.physical(id,inventoryPage,inventorySize());if(physical>=0){detailSlot=physical;
                if(!readResult.inventorySlots.isEmpty()&&!readResult.inventoryAccessible.contains(physical)){notice="该物理槽在所选访问面不可操作";return;}
                if(!selectedSlots.remove(physical)){selectedSlots.add(physical);}
            }}
            if(id==27){if(readResult.inventorySlots.isEmpty()){for(int slot=0;slot<inventorySize();slot++){selectedSlots.add(slot);}}else{selectedSlots.addAll(readResult.inventoryAccessible);}}
            if(id==28){selectedSlots.clear();}
            rebuildMenu();return;
        }
        if(id==0||id==1){showGrid=false;requestRead(id==1);rebuildMenu();}
        else if(id==2){page=Page.NODE;clearRead();rebuildMenu();}
        else if(id==3){exit();}else if(id==4){showGrid=!showGrid;rebuildMenu();}
        else if(id==5){page=Page.POSITIONS;clearRead();rebuildMenu();}
    }
    private void requestRead(boolean commit)throws Exception {requestRead(readKind(),commit);}
    static Set<String> requiredSourceFluids(ExecutionPlan plan){
        Set<String> identities=new LinkedHashSet<String>();
        for(ExecutionPlan.Step step:plan.steps){
            identities.addAll(step.node.fluidInputsMbPerRun.keySet());
            step.node.verifiedFluidAlternatives.values().forEach(identities::addAll);
        }
        return Collections.unmodifiableSet(identities);
    }
    private void requestSourceDiscovery()throws Exception {
        ConfigurationDraft.Marker at=marker();
        readRequest=ConfigurationRead.Request.fluidStore(session.token(),bindings.worldKey,bindings.episode,bindings.playerUuid,bindings.plan.snapshotId,
                at.dimension,at.x,at.y,at.z,sourceDiscoveryOriginal.revision);
        readResult=null;treeReadGeneration=treeFlow.generation();treeFlow.reading();menu=null;ui.display(null);
        notice="正在识别容器实际可取出的流体；未移动物品或流体";
        if(!host.requestConfigurationRead(readRequest)){sourceDiscoveryFailure("来源自动识别未受理");}
    }
    private void sourceDiscoveryFailure(String failure)throws Exception {
        clearRead();if(treeFlow.phase()==TreeConfigurationFlow.Phase.READING){treeFlow.returned();}
        notice=failure+"；本次来源未保存，原配置保留";graphPickFailure(notice);if(graphScreen!=null){showGraph();}
    }
    private void requestNativeFluidSave()throws Exception {
        readRequest=nativeFluidSave.nextRequest(session.token());readResult=null;
        treeReadGeneration=treeFlow.generation();treeFlow.reading();menu=null;ui.display(null);
        notice="正在自动核验流体输入与输出；两页配置尚未保存";
        if(!host.requestConfigurationRead(readRequest)){finishNativeFluidSave("流体核验未受理；两页修改均未保存");}
    }
    private void finishNativeFluidSave(String failure)throws Exception {
        graphBindingNodeId=null;nativeFluidSave=null;clearRead();if(treeFlow.phase()==TreeConfigurationFlow.Phase.READING){treeFlow.returned();}notice=failure;
        if(!treeFlow.active()||!session.editing()){return;}
        if(graphScreen!=null){graphFailure=failure;showGraph();}else{treeFlow.resumeObject();showObjectPanel();}
    }
    private void requestRead(ConfigurationRead.Kind kind,boolean commit)throws Exception {
        if(!bindingContext(host.snapshot())||marker()==null||session.token()==null){notice="配置身份已失效，请重新进入";return;}
        if(readRequest!=null&&readResult==null){notice="上次读取尚未确认，请稍候";return;}
        ConfigurationDraft.Marker at=marker();
        readRequest=new ConfigurationRead.Request(session.token(),bindings.worldKey,bindings.episode,bindings.playerUuid,bindings.plan.snapshotId,
                bindings.dimension,at.x,at.y,at.z,sourceDiscoveryOriginal==null?bindings.revision:sourceDiscoveryOriginal.revision,
                kind,kind==ConfigurationRead.Kind.INVENTORY||kind==ConfigurationRead.Kind.FLUID||kind==ConfigurationRead.Kind.CAPABILITIES?at.side:-1,
                kind==ConfigurationRead.Kind.FLUID?currentFluid():null,kind==ConfigurationRead.Kind.FLUID&&fluidRole()!=TaskConfiguration.Role.SOURCE,
                graphScreen!=null&&kind==ConfigurationRead.Kind.INVENTORY,kind==ConfigurationRead.Kind.FLUID);
        readResult=null;saveAfterRead=commit;retryReadCommit=commit;readCommitFailed=false;notice="正在由真实角色近距核验；未移动物品";
        if(!host.requestConfigurationRead(readRequest)){
            notice="读取未受理：控制权未就绪或队列忙";saveAfterRead=false;readRequest=null;
            if(graphPickFailure("读取未受理：控制权未就绪或队列忙")){return;}
            if(graphScreen!=null){showGraph();}
            else if(treeFlow.active()&&treeFlow.canEdit(tree.screen())){showObjectPanel();}
            return;
        }
        if(treeFlow.active()){treeReadGeneration=treeFlow.generation();treeFlow.reading();}
        // 普通GuiScreen会暂停单人服务端；只在已受理的只读请求期间收起，再由结果恢复原页。
        // 配置租约继续阻止执行与角色自动移动，不能改暂停标志或借用聊天/库存界面。
        menu=null;ui.display(null);
    }
    private void observeRead()throws Exception {
        if(serialPicking&&readRequest!=null){observeSerialEndpoint();return;}
        if(sourceDiscoveryOriginal!=null){
            StationBindings expected=profileOriginalDraft==null?bindings:profileMenu.draft();
            if(readRequest==null||expected!=sourceDiscoveryOriginal||!bindingContext(host.snapshot())||!session.editing()){sourceDiscoveryFailure("来源上下文已变化");return;}
            ConfigurationRead.Result result=host.configurationRead(session.token());
            if((result==null||!result.request.id.equals(readRequest.id))&&readRequest.expired(System.nanoTime())){sourceDiscoveryFailure("来源读取超时");return;}
            if(result==null||!result.request.id.equals(readRequest.id)){return;}
            if(!treeFlow.readMatches(tree.screen(),treeReadGeneration)||ui.screen()!=null){sourceDiscoveryFailure("来源读取已中断");return;}
            treeFlow.returned();
            if(result.request.kind==ConfigurationRead.Kind.INVENTORY){sourceInventoryRead=result;requestSourceDiscovery();return;}
            try{
                StationBindings candidate=SourceConfigurationSave.apply(sourceDiscoveryOriginal,sourceInventoryRead,result);
                if(profileOriginalDraft!=null){
                    profileMenu.picked(candidate.storageOnly());
                    clearRead();draft=profileOriginalDraft;selected=profileOriginalSelected;
                    treeFlow.select();treeFlow.world();return;
                }
                bindings=candidate;
            }
            catch(IllegalArgumentException|IllegalStateException invalid){sourceDiscoveryFailure(rootMessage(invalid));return;}
            String sourceId=sourceInventoryRead.inventoryAbsent||sourceInventoryRead.inventoryAccessible.isEmpty()
                    ?LogisticsConfigurationGraph.fluidSourceId(result.fluidStore)
                    :"storage:"+sourceInventoryRead.inventoryEndpoint(0).physicalInventoryId();
            bindings=completeGraphBinding(bindings,sourceId);clearRead();graphPicking=false;graphDraftKind=null;graphDraftRecipe=-1;objectPurposeChosen=false;page=Page.NODE;
            notice="已识别匹配来源，正在保存；任务未启动";saveBindings();showGraph();return;
        }
        if(nativeFluidSave!=null){
            if(readRequest==null||bindings!=nativeFluidSave.original()||!bindingContext(host.snapshot())||!session.editing()){
                finishNativeFluidSave("配置上下文已变化；两页修改均未保存");return;
            }
            ConfigurationRead.Result result=host.configurationRead(session.token());
            if((result==null||!result.request.id.equals(readRequest.id))&&readRequest.expired(System.nanoTime())){finishNativeFluidSave("流体核验超时；两页修改均未保存");return;}
            if(result==null||!result.request.id.equals(readRequest.id)){return;}
            if(!treeFlow.readMatches(tree.screen(),treeReadGeneration)||ui.screen()!=null){finishNativeFluidSave("流体核验被中断；两页修改均未保存");return;}
            try{nativeFluidSave.accept(result);}catch(IllegalArgumentException|IllegalStateException invalid){finishNativeFluidSave("流体端口未通过核验；两页修改均未保存："+rootMessage(invalid));return;}
            treeFlow.returned();
            if(!nativeFluidSave.complete()){requestNativeFluidSave();return;}
            bindings=completeGraphBinding(nativeFluidSave.result(),LogisticsConfigurationGraph.recipeId(node().id));nativeFluidSave=null;clearRead();notice="正在一起保存物品与流体配置；任务未启动";saveBindings();
            if(graphScreen!=null){graphReturnTicks=3;}else{treeFlow.resumeObject();}return;
        }
        // 已展示的观察只作选槽参考；不反复轮询或扫描，提交绑定必定发起另一份新读取。
        if(readRequest==null||readResult!=null||!session.editing()){return;}
        ConfigurationRead.Result result=host.configurationRead(session.token());
        if(result==null&&readRequest.expired(System.nanoTime())){result=ConfigurationRead.Result.failed(readRequest,"读取等待超过5秒；未自动重试");}
        if(result==null||result==readResult||!readMatches(result.request)){return;}
        if(treeFlow.active()&&!treeFlow.readMatches(tree.screen(),treeReadGeneration)){clearRead();return;}
        if(ui.screen()!=null){exit();return;}
        if(treeFlow.active()){treeFlow.returned();}
        readResult=result;
        if(result.request.kind==ConfigurationRead.Kind.CAPABILITIES){objectCapabilities=result;capabilitiesMarker=marker();notice=capabilitiesNotice(result);rebuildMenu();return;}
        if(!result.error.isEmpty()){
            saveAfterRead=false;notice=readFailureNotice(result.error);
            if(graphPickFailure(result.error)){return;}
            rebuildMenu();return;
        }
        notice=!result.configurationEndpoints.isEmpty()?"已读取槽位结构；库存与容量将在执行时就近核验":page==Page.FLUID?(result.fluid==null||result.fluid.tanks.isEmpty()?"该面没有可配置的流体端口信息":!currentFluid().equals(result.fluid.checkedFluidIdentity)?"计划流体已变化；结果仅供查看，需重新核验":!Boolean.TRUE.equals(result.fluid.directionAllowed)?(fluidRole()==TaskConfiguration.Role.SOURCE?"此面不能抽出所选流体；请选择可抽出的一面":"此面不能注入所选流体；请选择可注入的一面"):(fluidRole()==TaskConfiguration.Role.SOURCE?"此面可抽出所选流体；完成后保存来源":"此面可注入所选流体；完成后保存投入")):
                page==Page.STORAGE?"近距核验通过；尚未加入共享仓储":result.furnace!=null?"已读取三槽；请显式选择输入0与产物2":result.workbenchValidated?"真实近距工作台核验通过；尚未绑定":"近距读取"+inventorySize()+"槽成功；+表示已选";
        if(saveAfterRead){
            try{
            if(page==Page.FLUID&&fluidReadReady()){
                bindings=bindings.putFluidPort(node().id,fluidRole(),currentFluid(),result.fluid.address);
            }else if(page==Page.STORAGE&&storageReadReady()){
                StationBindings candidate=result.configurationEndpoints.isEmpty()&&result.inventorySlots.isEmpty()?bindings.addStorageContainer(marker()):bindings.putStorageContainer(result.inventoryEndpoint(0),inventorySize(),result.inventoryAccessible);
                if(result.request.automaticInventory){candidate=candidate.withAutomaticAccess(-1,TaskConfiguration.Role.SOURCE,result.inventoryEndpoint(0),result.inventorySides);}
                bindings=candidate;
            }else if(page==Page.WORKBENCH&&result.workbenchValidated){
                ConfigurationDraft.Marker at=marker();bindings=bindings.putWorkbench(choice(),TaskConfiguration.Endpoint.block(bindings.worldKey,bindings.dimension,at.x,at.y,at.z,WorkbenchAdapter.WORKBENCH,1,0,-1));
            }else if(page==Page.FURNACE&&furnaceReadReady()&&furnaceSlotsReady(selectedSlots)&&furnaceChoice()!=null){
                ConfigurationDraft.Marker at=marker();
                bindings=bindings.putFurnace(furnaceChoice(),TaskConfiguration.Endpoint.block(bindings.worldKey,bindings.dimension,at.x,at.y,at.z,FurnaceReader.ADAPTER,1,0,-1));
            }else if(page==Page.SLOTS&&inventorySize()>0){
                bindings=result.configurationEndpoints.isEmpty()&&result.inventorySlots.isEmpty()?bindings.replaceSlots(node().id,TaskConfiguration.Role.DEPOSIT,marker(),new ArrayList<Integer>(selectedSlots))
                        :bindings.replaceSlots(node().id,TaskConfiguration.Role.DEPOSIT,result.inventoryEndpoint(0),inventorySize(),result.inventoryAccessible,new ArrayList<Integer>(selectedSlots));
            }else{notice="完成条件未满足；"+notice+"；请处理原因后重新检查";saveAfterRead=false;readCommitFailed=true;if(graphPickFailure(notice)){return;}rebuildMenu();return;}
            }catch(IllegalArgumentException invalid){saveAfterRead=false;readCommitFailed=true;notice="本次用途未保存："+rootMessage(invalid)+"；对象和编辑保留，请修正后重新检查";if(graphPickFailure(rootMessage(invalid))){return;}rebuildMenu();return;}
            if(page==Page.FLUID){roleIndex=0;}
            restoreSelectedSlots();objectPurposeChosen=false;notice="正在保存本次用途；保存不会启动任务";page=Page.NODE;saveAfterRead=false;
            if(graphScreen!=null){selectSavedGraphObject(result);bindings=completeGraphBinding(bindings,graphSelected);graphPicking=false;graphDraftKind=null;graphDraftRecipe=-1;}
            if(treeFlow.active()){saveBindings();}rebuildMenu();
        }else{graphPicking=false;rebuildMenu();}
    }
    /** 点选或提交失败回到原图明确提示；未知容器不成为已保存配置。 */
    private boolean graphPickFailure(String reason)throws Exception {
        if(graphScreen==null||!graphPicking){return false;}
        String advice=reason.contains("预算超限")?"本次读取超过50ms合作预算；这是读取耗时问题，无需为此靠近容器。"
                :"请让实际角色靠近容器并检查访问权限，再重新选择。";
        String failure="容器配置未完成："+reason+"。未保存本次选择，先前配置保留。"+advice;
        if(profileOriginalDraft!=null){returnToProfile();profileMenu.error(reason);return true;}
        cancelGraphDraft();restoreGraphSelection();graphFailure=failure;graphFailureScroll=0;notice=failure;
        showGraph();if(log!=null){log.info("event=graph_selection_failure reason={}",failure);}return true;
    }
    private void selectSavedGraphObject(ConfigurationRead.Result result){
        if(graphDraftKind==LogisticsConfigurationGraph.Kind.STORAGE&&(!result.configurationEndpoints.isEmpty()||!result.inventorySlots.isEmpty())){
            graphSelected="storage:"+result.inventoryEndpoint(0).physicalInventoryId();
        }else{graphSelected=LogisticsConfigurationGraph.recipeId(node().id);}
        graphDetailScroll=0;
    }
    private boolean readMatches(ConfigurationRead.Request request){return matchingRead(readRequest,request,bindings,marker(),session.token(),host.snapshot(),!objectPurposeChosen&&page==Page.NODE&&readRequest!=null&&readRequest.kind==ConfigurationRead.Kind.CAPABILITIES?ConfigurationRead.Kind.CAPABILITIES:readKind());}
    static boolean matchingRead(ConfigurationRead.Request expected,ConfigurationRead.Request request,StationBindings bindings,
            ConfigurationDraft.Marker at,String token,Map<String,Object> state,boolean workbench){
        return matchingRead(expected,request,bindings,at,token,state,workbench?ConfigurationRead.Kind.WORKBENCH:ConfigurationRead.Kind.CHEST);
    }
    static boolean matchingRead(ConfigurationRead.Request expected,ConfigurationRead.Request request,StationBindings bindings,
            ConfigurationDraft.Marker at,String token,Map<String,Object> state,ConfigurationRead.Kind kind){
        return request!=null&&bindings!=null&&at!=null&&expected!=null&&request.id.equals(expected.id)&&request.token.equals(token)
                &&request.snapshotId.equals(bindings.plan.snapshotId)&&request.revision==bindings.revision&&request.x==at.x&&request.y==at.y&&request.z==at.z
                &&request.dimension==at.dimension&&request.matches(state)&&request.kind==kind&&expected.kind==kind
                &&request.side==expected.side&&(request.automaticFluid||kind!=ConfigurationRead.Kind.INVENTORY&&kind!=ConfigurationRead.Kind.FLUID&&kind!=ConfigurationRead.Kind.CAPABILITIES||request.side==at.side);
    }
    private boolean furnaceReadReady(){return readResult!=null&&readResult.error.isEmpty()&&readResult.furnace!=null&&readMatches(readResult.request);}
    static boolean furnaceSlotsReady(Set<Integer> slots){return slots!=null&&slots.size()==2&&slots.contains(0)&&slots.contains(2);}
    static void toggleFurnaceSlot(Set<Integer> slots,int slot){if(slot==0||slot==2){if(!slots.remove(slot)){slots.add(slot);}}}
    static boolean canSaveBindings(StationBindings value){
        // 删除最后范围也是可保存编辑；空白未编辑计划仍不能保存。
        return value!=null&&(value.revision>0||!value.bindings.isEmpty()||!value.workbenches.isEmpty()||value.hasLogisticsMachines());
    }
    private void discardUnsaved()throws Exception {
        if(bindingSaving!=null){notice="配置仍在保存，请等待结果";return;}
        ConfigurationDraft.Marker retained=marker();bindings=bindingBaseline;draft=retainSelection(baseline,retained);
        if(retained!=null){selected=selectionIndex(draft,new int[]{retained.dimension,retained.x,retained.y,retained.z});}
        persistenceFailed=false;clearRead();objectPurposeChosen=false;page=Page.NODE;
        notice="已取消本次未保存修改；先前已保存配置保留";if(marker()!=null){showObjectPanel();}else{resumeTree();}
    }
    private void saveBindings(){
        long performanceStarted=System.nanoTime();
        if(!canSaveBindings(bindings)){notice="先导入计划并配置实际槽位或工作台";return;}
        if(!bindingContext(host.snapshot())){notice="世界或玩家已变化，不能保存旧配置";return;}
        if(bindingSaving!=null){notice="配置仍在保存，请稍候";return;}
        final String scope=serialTreeScope;
        if(treeFlow.active()){
            try{
                if(scope==null||!scope.equals(NeiSupplyCatalog.treeScope(tree.screen()))){
                    notice="当前书签组已变化，请返回原树重新配置";return;
                }
            }catch(ReflectiveOperationException unavailable){notice="无法确认当前书签组；仓储配置未保存";return;}
        }
        final StationBindings frozen=bindings;final Path target=host.stationDirectory(frozen.worldKey);
        final SaveBookmarkIndex owner=host.bookmarkIndex(frozen.worldKey);
        savingBindings=frozen;bindingSavingToken=session.token();notice="正在保存计划配置…";
        tracePerformance("配置保存准备",performanceStarted);
        bindingSaving=files.submit(()->{
            long writeStarted=System.nanoTime();
            try{
                synchronized(SaveBookmarkIndex.class){
                    if(owner!=host.bookmarkIndex(frozen.worldKey)){throw new java.io.IOException("存档已切换，仓储未保存");}
                    if(owner!=null){owner.requireCurrent();}
                    Files.createDirectories(target);
                    return scope==null?StationBindings.write(target,frozen):StationBindings.write(target,frozen,scope);
                }
            }
            finally{tracePerformance("配置文件写入",writeStarted);}
        });
    }

    /** 只恢复同世界、同玩家和当前显式NEI计划的配置，不读取或信任旧库存观察。 */
    private void restoreBindings(){
        if(bindings==null||!bindingContext(host.snapshot())||session.token()==null){notice="请先显式导入当前NEI计划";return;}
        final StationBindings expected=bindings;final List<WorkbenchSelection> choices=workbenchChoices;
        final List<FurnaceSelection> machines=furnaceChoices;
        final List<GenericMachineSelection> generic=machineChoices;
        final Path folder=host.stationDirectory(expected.worldKey);restoringAgainst=expected;restoringToken=session.token();restoringMenu=graphScreen!=null?graphScreen:ownsObjectPanelUnchecked()?menu:treeFlow.active()?tree.screen():menu;restoringDraft=draft;notice="正在核对最近保存的同计划配置…";
        final String scope=serialTreeScope;
        if(treeFlow.active()&&scope==null){notice="无法确认当前书签组；仓储配置未读取";return;}
        restoringStartedNanos=System.nanoTime();
        restoring=files.submit(()->readSavedConfiguration(folder,expected,choices,machines,generic,scope));
    }
    static ConfigurationDraft retainSelection(ConfigurationDraft restored,ConfigurationDraft.Marker selected){
        return selected==null?restored:restored.mark(selected);
    }
    static ConfigurationDraft restoreDraftMarkers(ConfigurationDraft draft,StationBindings saved){
        for(TaskConfiguration.Binding binding:saved.bindings){
            // 历史接收位置仅供旧任务恢复，避免占用当前关系图的位置标记。
            if(binding.role!=TaskConfiguration.Role.SOURCE){continue;}
            draft=markEndpoint(draft,binding.endpoint);
        }
        for(TaskConfiguration.Endpoint station:saved.workbenches.values()){draft=markEndpoint(draft,station);}
        for(TaskConfiguration.Endpoint station:saved.furnaces.values()){draft=markEndpoint(draft,station);}
        for(TaskConfiguration.Endpoint station:saved.genericMachines.values()){draft=markEndpoint(draft,station);}
        for(TaskConfiguration.Endpoint storage:saved.storageContainers){draft=markEndpoint(draft,storage);}
        for(org.betterautosteve.inventory.GenericFluidPort.Address at:saved.fluidStores()){
            draft=draft.mark(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,at.dimension,at.x,at.y,at.z,at.side));
        }
        for(TaskConfiguration.FluidBinding binding:saved.fluidBindings){org.betterautosteve.inventory.GenericFluidPort.Address at=binding.address;
            draft=draft.mark(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,at.dimension,at.x,at.y,at.z,at.side));
        }
        return draft;
    }
    private static ConfigurationDraft markEndpoint(ConfigurationDraft draft,TaskConfiguration.Endpoint endpoint){
        return draft.mark(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,endpoint.dimension,endpoint.x,endpoint.y,endpoint.z,endpoint.side));
    }
    private static String rootMessage(Throwable error){while(error.getCause()!=null){error=error.getCause();}return String.valueOf(error.getMessage());}
    static GameDisplayNames.Display resourceDisplay(String identity){
        return GameDisplayNames.resource(identity);
    }
    static String itemLabel(String identity){return resourceDisplay(identity).name;}
    static String recipeRateLabel(ExecutionPlan plan,long amount,String unit){
        return plan.configurationOnly?"配方用量待核验":"每份 "+amount+unit;
    }
    static String recipeAmountLabel(ExecutionPlan plan,long amount,String unit){
        return plan.configurationOnly?"数量待核验":"×"+amount+unit;
    }
    private void drawGraphResource(String identity,int x,int y)throws ReflectiveOperationException {
        drawGraphStack(resourceDisplay(identity).stack,x,y);
    }
    private void drawGraphStack(Object stack,int x,int y)throws ReflectiveOperationException {
        if(stack==null){return;}
        try{
            if(graphDrawStack==null){
                Class<?> stackType=Class.forName("net.minecraft.item.ItemStack");
                graphDrawStack=Class.forName("codechicken.nei.guihook.GuiContainerManager")
                        .getMethod("drawItem",int.class,int.class,stackType,boolean.class,String.class);
            }
            graphDrawStack.invoke(null,x,y,stack,false,"");
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){ui.text("?",x+3,y+3,10);}
    }
    private boolean ownedEditor(Object source)throws ReflectiveOperationException {
        return source!=null&&ui.screen()==source&&(treeFlow.canEdit(source)||menu==source);
    }
    private boolean graphCurrent()throws ReflectiveOperationException {
        return graphScreen!=null&&ui.screen()==graphScreen&&treeFlow.phase()==TreeConfigurationFlow.Phase.GRAPH
                &&session.editing()&&bindingContext(host.snapshot())&&host.configurationReady(session.token());
    }
    private void showGraph()throws Exception {
        long performanceStarted=System.nanoTime();
        if(!treeFlow.active()||!bindingContext(host.snapshot())){return;}
        if(graphScreen==null){
            graphScreen=ConfigurationGraphScreenClass.constructor(ui.screenType,ConfigurationGraphInputBridge.class).newInstance();
            graphPanel=new ConfigurationGraphPanel(ui);
        }
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.TREE){treeFlow.graph(graphScreen);}
        if(treeFlow.phase()!=TreeConfigurationFlow.Phase.GRAPH){return;}
        menu=null;tree.restore();
        if(ui.screen()!=graphScreen){
            graphNodeVisuals=Collections.emptyMap();
            ConfigurationGraphInputBridge.attach(graphScreen,new ConfigurationGraphInputBridge.Handler(){
                public boolean accepts(Object screen)throws Exception{return screen==graphScreen&&ui.screen()==screen;}
                public boolean valid(Object screen)throws Exception{return screen==graphScreen&&graphCurrent();}
                public void mouse()throws Exception{graphMouse();}
                public void keyboard()throws Exception{graphKeyboard();}
                public void failed(Throwable error){fail(error);}
            });
        }
        refreshGraphLayout();
        if(ui.screen()!=graphScreen){ui.display(graphScreen);}
        tracePerformance("配置图页面构建",performanceStarted);
    }
    private void refreshGraphLayout()throws ReflectiveOperationException {
        int width=ui.width(graphScreen),height=ui.height(graphScreen),scale=ui.scaleFactor();
        SerialRoute displayRoute=serialDisplayRoute();
        boolean changed=graphBindings!=bindings||serialGraphRoute!=displayRoute;
        if(changed){
            LogisticsConfigurationGraph base=LogisticsConfigurationGraph.from(bindings);
            if(serialRoute!=null&&serialRoute.recipes!=null){base=base.sharedStorageOnly();}
            graph=base.withSerialOperations(displayRoute,serialRoute!=null&&serialRoute.recipes!=null?serialRecipeId:-1);
            graphBindings=bindings;serialGraphRoute=displayRoute;
        }
        if(changed||graphNodeVisuals==null||graphNodeVisuals.isEmpty()&&!graph.nodes.isEmpty()){
            Object world=clientWorld();
            Map<String,ConfigurationGraphPanel.NodeVisual> visuals=new LinkedHashMap<String,ConfigurationGraphPanel.NodeVisual>();
            for(LogisticsConfigurationGraph.Node node:graph.nodes){
                TaskConfiguration.Endpoint at=node.endpoint;
                SerialRoute.Node operation=SerialRouteGraph.node(displayRoute,node.id);
                String summary=serialSummary(node,operation);
                if(at==null){
                    visuals.put(node.id,new ConfigurationGraphPanel.NodeVisual(unboundGraphLabel(node),null,summary));
                    continue;
                }
                GameDisplayNames.Display display=GameDisplayNames.block(world,at.x,at.y,at.z);
                visuals.put(node.id,new ConfigurationGraphPanel.NodeVisual(display.name,display.stack,summary));
            }
            graphNodeVisuals=Collections.unmodifiableMap(visuals);
        }
        boolean footer=serialRoute!=null&&(notice!=null&&!notice.isEmpty()
                ||serialFailedRoute!=null&&(serialConflict||serialDeleteBaseRoute!=null));
        if(graphLayout==null||changed||width!=graphWidth||height!=graphHeight||scale!=graphScale
                ||footer!=(graphLayout.routeFooterRect.height>0)){
            ConfigurationGraphLayout previous=graphLayout;
            graphWidth=width;graphHeight=height;graphScale=scale;graphLayout=ConfigurationGraphLayout.create(graph,width,height,scale,serialRoute!=null,footer);
            if(previous!=null){graphLayout.retainViewport(previous);}
            // 缩放会移动命中区域，保留已选资源并取消按旧坐标进行的拖动。
            if(serialSamples!=null){
                serialSamples.stopCandidateScroll();
                serialSamples.release(false);
                if(serialSamples.backpackOpen()&&SerialItemSamples.area(graphLayout).height<224){serialSamples.toggleBackpack();}
            }
            graphMovingNode=null;graphDragging=false;graphDetailScrollDragging=false;
        }
    }
    private ConfigurationGraphPanel.View graphView(){
        List<String> lines=new ArrayList<String>();List<ConfigurationGraphPanel.Control> controls=new ArrayList<ConfigurationGraphPanel.Control>();
        Map<Integer,String> lineIcons=new LinkedHashMap<Integer,String>();
        List<String> grid=null;String footerStatus="";boolean idle=graphIoIdle();
        boolean deleting=serialDeleteBaseRoute!=null;
        if(serialConflict&&serialFailedRoute!=null){
            if(!compactGraphDetail()){controls.add(ConfigurationGraphPanel.Control.route(7013,"重新核对保存结果",idle));}
            else{controls.add(new ConfigurationGraphPanel.Control(7013,"重新核对保存结果",idle));}
        }
        if(!serialSaveError.isEmpty()&&serialDraft==null&&!deleting){
            lines.add(serialSaveError);
            if(serialFailedRoute!=null&&serialOrderDraft==null&&!serialConflict){controls.add(new ConfigurationGraphPanel.Control(7012,"重试保存",idle));}
        }
        if(deleting&&serialFailedRoute!=null){
            lines.add(serialSaveError.isEmpty()?"删除尚未保存；原路线仍保留":serialSaveError);
            if(!serialConflict&&serialSaving==null){controls.add(ConfigurationGraphPanel.Control.route(7014,"重试删除",idle));}
        }
        if(persistenceFailed){
            lines.add("配置未保存；先前保存仍保留");controls.add(new ConfigurationGraphPanel.Control(16,"重试保存",idle));
            controls.add(new ConfigurationGraphPanel.Control(17,"取消未保存修改",idle));
        }else if(serialReceiverDetail){
            serialReceiverControls(lines,controls,idle);
        }else if(serialSaving!=null&&!graphDetail&&serialDraft!=null){
            lines.add("正在保存…");
        }else if(serialDraft!=null){
            String problem=serialCollectionRoot==null?serialNodeSaveProblem():serialQuantityProblem();
            footerStatus=serialSaving!=null?"正在保存…":!serialSaveError.isEmpty()?serialSaveError:
                    !problem.isEmpty()?problem:serialDirty()?"有未保存修改":"已保存";
            LogisticsConfigurationGraph.Node selectedNode=graph==null?null:graph.node(graphSelected);
            if(selectedNode!=null&&!selectedNode.orderWarning.isEmpty()){lines.add(selectedNode.orderWarning);}
            serialControls(lines,lineIcons,controls,idle,problem);
        }else if(graphDraftKind!=null){
            lines.add(ConfigurationGraphPanel.kind(graphDraftKind)+" · "+endpointLabel(markerEndpoint()));
            if(graphDraftRecipe<0&&graphDraftKind!=LogisticsConfigurationGraph.Kind.STORAGE){
                lines.add("选择当前树中负责的配方步骤");int start=graphRecipePage*6;
                for(int i=start;i<Math.min(start+6,bindings.plan.steps.size());i++){
                    ExecutionPlan.Node recipe=bindings.plan.steps.get(i).node;
                    if(graphDraftKind==LogisticsConfigurationGraph.Kind.MACHINE&&!graphMachineRecipe(recipe.id)
                            ||graphDraftKind==LogisticsConfigurationGraph.Kind.CRAFTING&&!graphCraftRecipe(recipe.id)){continue;}
                    controls.add(new ConfigurationGraphPanel.Control(1000+i,itemLabel(recipe.output)+(graphRecipeAvailable(recipe.id)?"":" · 已绑定"),idle&&graphRecipeAvailable(recipe.id),recipe.output).disabledReason(idle?"此配方已绑定":""));
                }
                if(bindings.plan.steps.size()>6){controls.add(new ConfigurationGraphPanel.Control(18,"上一页配方",idle&&graphRecipePage>0).disabledReason(idle?"已是第一页":""));controls.add(new ConfigurationGraphPanel.Control(19,"下一页配方",idle&&(graphRecipePage+1)*6<bindings.plan.steps.size()).disabledReason(idle?"已是最后一页":""));}
            }else{
                lineIcons.put(lines.size(),node().output);lines.add("产物 "+itemLabel(node().output));
                if(graphDraftKind==LogisticsConfigurationGraph.Kind.MACHINE){controls.add(new ConfigurationGraphPanel.Control(10,"配置机器槽位",idle));}
                else if(graphDraftKind==LogisticsConfigurationGraph.Kind.CRAFTING){
                    WorkbenchSelection selectedChoice=choice();grid=selectedChoice==null?null:selectedChoice.grid;
                    lines.add(readResult!=null&&readResult.workbenchValidated?"合成网格按NEI原配方":"合成容器尚未核验");
                    controls.add(new ConfigurationGraphPanel.Control(12,"完成",idle&&readResult!=null&&readResult.workbenchValidated).disabledReason(idle?"合成容器尚未核验":""));
                }
            }
            controls.add(new ConfigurationGraphPanel.Control(13,"取消",idle));
        }else{
            LogisticsConfigurationGraph.Node selectedNode=graph.node(graphSelected);
            if(selectedNode==null){
                if(serialRoute==null){
                    lines.add(graph.nodes.isEmpty()?"点击「新增」配置对象":"点击左侧对象或连接检查配置");
                    if(!graph.nodes.isEmpty()){lines.add("拖动空白平移，滚轮缩放");}
                }
            }
            else{
                ConfigurationGraphPanel.NodeVisual visual=graphNodeVisuals==null?null:graphNodeVisuals.get(selectedNode.id);
                lines.add(visual==null?ConfigurationGraphPanel.kind(selectedNode.kind):visual.displayName);
                if(!selectedNode.output.isEmpty()){
                    int outputStart=lines.size();
                    ExecutionPlan.Node selectedRecipe=node();
                    Set<String> selectedProducts=selectedOutputProducts(selectedRecipe);
                    appendOutputCandidateLines(lines,lineIcons,selectedRecipe,selectedProducts);
                    if(selectedNode.kind==LogisticsConfigurationGraph.Kind.MACHINE){
                        int outputOffset=0;
                        for(int line=outputStart;line<lines.size();line++){
                            String identity=lineIcons.get(line);if(identity==null){continue;}
                            boolean main=selectedRecipe.output.equals(identity);
                            boolean selectedProduct=selectedProducts.contains(identity);
                            boolean fluidProduct=selectedRecipe.outputFluidsMbPerRun.containsKey(identity);
                            boolean rangeReady=false;
                            try{rangeReady=bindings.machineOutputRange(selectedRecipe.id)!=null;}
                            catch(IllegalArgumentException unavailable){/* 机器尚未完成真实槽位配置。 */}
                            controls.add(new ConfigurationGraphPanel.Control(MACHINE_OUTPUT_PRODUCT_START+outputOffset,
                                    fluidProduct?"需配置流体接口":selectedProduct?(main?"主产物已选择":"取消收货检测"):"选择收货检测",
                                    idle&&!main&&!fluidProduct&&rangeReady).disabledReason(!idle?"":fluidProduct?"请先绑定流体接口":main?"主产物必须检测":"请先配置输出范围").onLine(line));
                            outputOffset++;
                        }
                    }
                }
                lines.add(endpointLabel(selectedNode.endpoint));if(graph.shared(selectedNode)){lines.add("与图中其他用途共用实际对象");}
                if(selectedNode.missing){
                    lines.add("尚未绑定容器");
                    controls.add(new ConfigurationGraphPanel.Control(23,"选择容器",idle));
                }else if(selectedNode.kind==LogisticsConfigurationGraph.Kind.MACHINE){
                    if(node().outputKind==ExecutionPlan.OutputKind.FLUID_MB){
                        boolean output=false;for(TaskConfiguration.FluidBinding binding:bindings.fluidBindings){output|=binding.stepNodeId==node().id&&binding.role==TaskConfiguration.Role.OUTPUT;}
                        lines.add(output?"流体输出已配置 · 产物留在背包":"流体输出尚未配置");
                    }else{
                    lines.add("输出检测槽："+bindings.machineOutputSlots(selectedNode.recipeNodeId));
                    String detection=bindings.machineOutputIdentity(selectedNode.recipeNodeId);
                    lineIcons.put(lines.size(),detection);lines.add("检测物品："+itemLabel(detection));
                    SlotSelectionRange outputRange=bindings.machineOutputRange(selectedNode.recipeNodeId);
                    lines.add(outputRange==null?"输出范围未配置":outputRange.mode==SlotSelectionRange.Mode.ALL?"输出范围：全部":outputRange.selected.isEmpty()?"输出范围：指定为空，使用全部":"输出范围：指定槽位");
                    if(!bindings.machineOutputIdentity(selectedNode.recipeNodeId).equals(selectedNode.output)){lines.add("仅观察该检测物品，不搬走；原配方目标仍保持");}
                    }
                    for(Map.Entry<String,Long> input:node().inputsPerRun.entrySet()){
                        lineIcons.put(lines.size(),input.getKey());lines.add("投入 "+itemLabel(input.getKey())+" "+recipeAmountLabel(bindings.plan,input.getValue(),""));
                    }
                    for(Map.Entry<String,Long> input:node().fluidInputsMbPerRun.entrySet()){
                        lineIcons.put(lines.size(),input.getKey());lines.add("投入 "+fluidLabel(input.getKey())+" · "+recipeAmountLabel(bindings.plan,input.getValue(),"mB"));
                    }
                    controls.add(new ConfigurationGraphPanel.Control(10,"配置机器槽位",idle));controls.add(new ConfigurationGraphPanel.Control(11,"更换机器",idle));
                }else if(selectedNode.kind==LogisticsConfigurationGraph.Kind.CRAFTING){
                    WorkbenchSelection selectedChoice=choice();grid=selectedChoice==null?null:selectedChoice.grid;
                    controls.add(new ConfigurationGraphPanel.Control(11,"更换合成容器",idle));
                }
            }
        }
        if(serialFailedOrder&&serialOrderDraft!=null&&serialSaving==null&&!serialConflict){
            lines.add("顺序未保存；再次点击原方向重试");
        }else if(serialOrderDraft!=null&&serialSavingOrder){
            lines.add("正在保存顺序…");
        }
        if(serialRoute!=null&&serialRoute.recipes!=null&&serialDraft==null&&!serialReceiverDetail){
            if(serialRecipeId>=0){
                SerialRecipeConfiguration.Group group=serialRoute.recipes.group(serialRecipeId);
                ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(bindings.plan,serialRecipeId);
                if(recipe!=null){
                    long times=serialPreviewRuns().getOrDefault(recipe.id,0L);
                    lines.add("本树预计 "+times+" 次完整配方 · 开始时先扣现货");
                    lines.add(serialBatchPreviews.getOrDefault(recipe.id,"绑定完整投收位置后显示容量批次"));
                }
                if(group==null||group.nodeIds.isEmpty()){lines.add("此配方未配置制作步骤；不足时可查找自动补料任务");}
            }
        }
        Map<String,ConfigurationGraphPanel.NodeVisual> visuals=graphNodeVisuals==null?Collections.emptyMap():graphNodeVisuals;
        boolean detail=compactGraphDetail();
        String context=serialContext();
        ConfigurationGraphPanel.View result=new ConfigurationGraphPanel.View(lines,controls,grid,graphDetailScroll,detail,visuals,lineIcons,context,footerStatus);
        if(graphLayout!=null){
            int scroll=Math.min(graphDetailScroll,ConfigurationGraphPanel.scrollMax(graphLayout,result));
            if(scroll!=graphDetailScroll){graphDetailScroll=scroll;result=new ConfigurationGraphPanel.View(lines,controls,grid,scroll,detail,visuals,lineIcons,context,footerStatus);}
        }
        return result;
    }

    /** 配置页只读展示当前 NEI 已明确的全部产物；新增副产物默认未选择，不扩大旧授权。 */
    static void appendOutputCandidateLines(List<String> lines,Map<Integer,String> lineIcons,ExecutionPlan.Node node){
        Set<String> selected=new java.util.LinkedHashSet<String>();
        if(node!=null){selected.add(node.output);}
        appendOutputCandidateLines(lines,lineIcons,node,selected);
    }
    static void appendOutputCandidateLines(List<String> lines,Map<Integer,String> lineIcons,ExecutionPlan.Node node,Set<String> selected){
        if(node==null){return;}
        Set<String> checked=selected==null?Collections.<String>emptySet():selected;
        Map<String,Long> items=new LinkedHashMap<String,Long>(node.outputItemsPerRun);
        Map<String,Long> fluids=new LinkedHashMap<String,Long>(node.outputFluidsMbPerRun);
        if(node.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT&&!items.containsKey(node.output)){items.put(node.output,node.outputPerRun);}
        if(node.outputKind==ExecutionPlan.OutputKind.FLUID_MB&&!fluids.containsKey(node.output)){fluids.put(node.output,node.outputPerRun);}
        for(Map.Entry<String,Long> entry:items.entrySet()){
            String identity=entry.getKey();lineIcons.put(lines.size(),identity);
            lines.add((checked.contains(identity)?"已选择":"未选择")+" 物品产物 "+itemLabel(identity)+" ×"+entry.getValue());
        }
        for(Map.Entry<String,Long> entry:fluids.entrySet()){
            String identity=entry.getKey();lineIcons.put(lines.size(),identity);
            lines.add((checked.contains(identity)?"已选择":"未选择")+" 流体产物 "+fluidLabel(identity)+" · "+entry.getValue()+" mB");
        }
    }
    private Set<String> selectedOutputProducts(ExecutionPlan.Node node){
        Set<String> selectedProducts=new java.util.LinkedHashSet<String>();selectedProducts.add(node.output);
        if(bindings!=null){selectedProducts.addAll(bindings.machineOutputProductRanges(node.id).keySet());}
        return selectedProducts;
    }
    private List<String> outputCandidateIdentities(ExecutionPlan.Node node){
        Set<String> candidates=new java.util.LinkedHashSet<String>();
        candidates.addAll(node.outputItemsPerRun.keySet());candidates.addAll(node.outputFluidsMbPerRun.keySet());
        if(node.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT||node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){candidates.add(node.output);}
        return new ArrayList<String>(candidates);
    }
    private boolean graphMachineRecipe(int id){for(GenericMachineSelection selectedChoice:machineChoices){if(selectedChoice.nodeId==id){return true;}}return false;}
    private String serialContext(){
        if(serialRoute==null){return "";}
        ExecutionPlan.Node current=SerialRecipeConfiguration.recipe(bindings.plan,serialRecipeId);
        if(current!=null){return "配方 "+(current.id+1)+" · "+itemLabel(current.output)+" · "+serialRecipeMachine(current)
                +" · 目标 "+current.target+(current.outputKind==ExecutionPlan.OutputKind.FLUID_MB?" mB":" 件");}
        for(ExecutionPlan.Step step:bindings.plan.treeSteps){if(bindings.plan.treeRoots.contains(step.node.id)){
            ExecutionPlan.Node goal=step.node;
            return "目标："+(goal.outputKind==ExecutionPlan.OutputKind.FLUID_MB?fluidLabel(goal.output):itemLabel(goal.output))
                    +"，"+goal.target+(goal.outputKind==ExecutionPlan.OutputKind.FLUID_MB?"mB":"件")+" · 已保存"+serialRoute.nodes.size()+"步";
        }}return "已保存路线 "+serialRoute.nodes.size()+"步";
    }
    private void ensureSerialTreePicker()throws Exception {
        if(serialTreePicker!=null&&serialTreePicker.valid()&&recipeLinks!=null
                &&recipeLinks.route==serialRoute&&recipeLinks.plan==bindings.plan){return;}
        closeSerialTreePicker();
        if(!tree.valid(tree.screen())||!sameTreePlan(tree.screen())){throw new IllegalStateException("合成树已变化，请重新进入配置");}
        serialTreePicker=new NeiRecipeTreePicker(tree.screen(),bindings.plan,ui,treeCircuitDefaults);
        recipeLinks=new RecipeSupplyLinks(bindings.plan,serialRoute,workbenchChoices);
        serialTreePicker.bindMaterials(recipeLinks);
        searchRecipeLinks(false,null);
        serialTreeTooltipRoute=null;serialTreeTooltipRecipe=-2;serialTreeTooltipStack=null;serialTreeTooltipLines=Collections.emptyList();
    }
    private void closeSerialTreePicker()throws ReflectiveOperationException {
        if(recipeLinks!=null){recipeLinks.close();recipeLinks=null;}
        if(serialTreePicker==null){return;}
        try{serialTreePicker.close();}finally{serialTreePicker=null;}
    }
    private void searchRecipeLinks(boolean manage,SupplyMaterial focus){
        try{
            if(manage){serialTreePicker.cancelDrag();}
            recipeLinks.start(host.stationDirectory(bindings.worldKey),files,bindings.episode,serialTreeScope,manage,focus);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){recipeLinksFailed(error);}
    }
    private void recipeLinksFailed(Throwable error){
        recipeLinks.close();
        recipeLinks.error="任务链接未核验："+rootMessage(error);
        serialTreeTooltipRoute=null;
        log.warn("检索配置页任务链接失败",error);
    }
    private void recipeLinkAction(String action){
        if("cancel".equals(action)){
            boolean interrupted=recipeLinks.editor()==null;
            recipeLinks.close();serialTreeTooltipRoute=null;
            if(interrupted){searchRecipeLinks(false,null);}
            return;
        }
        if(!"save".equals(action)||recipeLinks.editor()==null){return;}
        try{
            if(serialConflict||recipeLinks.route!=serialRoute||recipeLinks.plan!=bindings.plan
                    ||!serialTreePicker.valid()||!sameTreePlan(tree.screen())){
                throw new IllegalStateException("原树或已保存配置变化，请重新进入配置");
            }
            SupplyLinkEditor editor=recipeLinks.editor();
            SerialRoute next=SupplyLink.apply(serialRoute,bindings.plan,editor.links(),editor.cleared());
            if(SerialEditorDraft.sameRoute(next,serialRoute)){recipeLinks.close();return;}
            if(!saveSerialRoute(next)||serialSaving==null){
                throw new IllegalStateException(serialSaveError.isEmpty()?"配置仍在读写，请稍后再试":serialSaveError);
            }
        }catch(ReflectiveOperationException|RuntimeException invalid){
            serialSaveError="任务链接未保存："+rootMessage(invalid);
        }
    }
    private NeiConfigurationShortcuts.Action recipeTreeKey(int code)throws ReflectiveOperationException {
        if(neiConfigurationShortcuts==null){neiConfigurationShortcuts=new NeiConfigurationShortcuts();}
        return neiConfigurationShortcuts.key(code);
    }
    private boolean recipeTreeShortcut(NeiConfigurationShortcuts.Action action,java.awt.geom.Point2D pointer)throws Exception {
        if(action==null){return false;}
        ensureSerialTreePicker();
        if(action==NeiConfigurationShortcuts.Action.SEARCH){serialTreePicker.focusSearch();return true;}
        Object stack=serialTreePicker.itemAt(pointer);
        if(stack==null){return false;}
        if(action==NeiConfigurationShortcuts.Action.RECIPE||action==NeiConfigurationShortcuts.Action.USAGE){
            serialTreePicker.cancelDrag();
            openRecipeView(action,stack);
        }else{neiConfigurationShortcuts.show(action,stack);}
        return true;
    }
    private void openRecipeView(NeiConfigurationShortcuts.Action action,Object stack)throws Exception {
        if(recipeViewInput!=null){closeRecipeViewInput();}
        recipeViewHandoff=new ConfigurationContainerHandoff(ui.minecraft);
        recipeViewHandoff.beginRecipeView(graphScreen);
        recipeViewInput=NativeConfigurationPreInput.open(new NativeConfigurationPreInput.Owner(){
            private NeiConfigurationShortcuts.DetailInput event;
            private Throwable inputFailure;
            public boolean owns(Object gui){
                try{
                    if(recipeViewRoot==null||ui.screen()!=gui||!neiConfigurationShortcuts.owns(gui,recipeViewRoot,graphScreen)){return false;}
                    recipeViewPage=gui;return true;
                }
                catch(ReflectiveOperationException|RuntimeException|LinkageError error){failed(error);return false;}
            }
            public boolean claims(boolean mouse){
                inputFailure=null;
                try{
                    Object settings=ui.settings.get(ui.minecraft);
                    Object inventory=NativeUi.field(settings.getClass(),"keyBindInventory","field_151445_Q").get(settings);
                    Object screen=ui.screen();
                    event=neiConfigurationShortcuts.detailInput(mouse,ui.code(inventory),screen,ui);
                    return event!=NeiConfigurationShortcuts.DetailInput.NORMAL;
                }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
                    inputFailure=error;return true;
                }
            }
            public void input(boolean mouse)throws ReflectiveOperationException {
                if(inputFailure!=null){throw new IllegalStateException("无法核对 NEI 配方页输入",inputFailure);}
                if(event==NeiConfigurationShortcuts.DetailInput.RETURN){returnFromRecipeView(graphScreen);}
                if(event==NeiConfigurationShortcuts.DetailInput.BACK){returnFromRecipeView(neiConfigurationShortcuts.previousPage(recipeViewPage));}
                if(event==NeiConfigurationShortcuts.DetailInput.SEARCH_TEXT){neiConfigurationShortcuts.typeInDetailSearch();}
            }
            public void failed(Throwable error){fail(error);}
        });
        try{
            if(neiConfigurationShortcuts.show(action,stack)){
                recipeViewRoot=neiConfigurationShortcuts.initialPage(ui.screen(),graphScreen);
                if(recipeViewRoot==null){throw new IllegalStateException("NEI 当前详情不属于此配置树");}
                recipeViewPage=recipeViewRoot;
            }
        }finally{if(recipeViewRoot==null){closeRecipeViewInput();}}
    }
    private void returnFromRecipeView(Object target)throws ReflectiveOperationException {
        if(target==graphScreen){
            ConfigurationContainerHandoff handoff=recipeViewHandoff;recipeViewHandoff=null;
            if(handoff!=null){handoff.finishRecipeView(recipeViewPage);}
            if(ui.screen()!=graphScreen){ui.display(graphScreen);}
        }else if(neiConfigurationShortcuts.owns(target,recipeViewRoot,graphScreen)){ui.display(target);}
    }
    private void closeRecipeViewInput()throws ReflectiveOperationException {
        if(recipeViewInput!=null){recipeViewInput.close();recipeViewInput=null;}
        recipeViewRoot=null;recipeViewPage=null;recipeViewHandoff=null;
    }
    private void drawSerialRecipeTree()throws Exception {
        ensureSerialTreePicker();
        java.awt.geom.Point2D mouse=recipeTreePointer();
        if(!Boolean.TRUE.equals(Class.forName("org.lwjglx.input.Mouse").getMethod("isButtonDown",int.class).invoke(null,0))){serialTreePicker.releaseDraggingButton();}
        int x=(int)Math.floor(mouse.getX()),y=(int)Math.floor(mouse.getY());
        if(recipeLinks.editor()!=null){
            ui.background.invoke(graphScreen);
            if(!graphIoIdle()||!serialSaveError.isEmpty()){
                recipeLinks.editor().feedback(serialSaveError.isEmpty()?"正在保存任务链接…":serialSaveError);
            }
            recipeLinks.editor().draw(ui,graphScreen,ui.width(graphScreen),ui.height(graphScreen),x,y);
            return;
        }
        graphPanel.drawRecipeTreeFrame(graphScreen,graphLayout,x,y);
        serialTreePicker.draw(serialRoute,mouse,ConfigurationGraphPanel.recipeTreeCanvasRect(graphLayout));
        if(recipeLinks.managing()){
            graphPanel.drawRecipeLinksStatus(graphLayout,"正在检索可链接的自动任务…  Esc 取消");
            return;
        }
        graphPanel.drawRecipeLinksStatus(graphLayout,recipeLinks.error);
        int selectedRecipe=serialTreePicker.hoveredStockOnly()?-2:serialTreePicker.hoveredRecipeNodeId();
        Object hovered=serialTreePicker.hoveredItemStack();
        graphPanel.drawRecipeTreeTooltip(graphScreen,recipeTreeTooltip(selectedRecipe,hovered),x,y);
        serialTreePicker.drawSearch(ConfigurationGraphPanel.recipeTreeSearchRect(graphLayout));
    }
    private List<String> recipeTreeTooltip(int selectedRecipe,Object hovered){
        SupplyMaterial material=serialTreePicker.hoveredMaterial();
        if(serialTreeTooltipRoute==serialRoute&&serialTreeTooltipRecipe==selectedRecipe&&serialTreeTooltipStack==hovered
                &&serialTreeTooltipMaterial==material){return serialTreeTooltipLines;}
        List<String> lines=new ArrayList<>();
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(bindings.plan,selectedRecipe);
        if(recipe!=null){
            SerialRecipeConfiguration.Group group=serialRoute.recipes.group(recipe.id);
            int count=group==null?0:group.nodeIds.size();
            // 原生悬停框高度有限，容量异常明细优先于长配方名称和操作说明。
            if(serialTreePicker.hasCapacityIssues(recipe.id)){
                lines.add("#"+(recipe.id+1)+" "+serialTreePicker.frameHint(recipe.id));
                serialTreePicker.capacityHints(recipe.id,lines);
            }
            lines.add("#"+(recipe.id+1)+" "+itemLabel(recipe.output)+" · "+serialRecipeMachine(recipe));
            if(recipeLinks.linked(material)){lines.add("使用任务链接 · 先解除链接才能配置生产步骤");}
            else{
                lines.add(count==0?"未配置 · 左键配置这个配方":"已配置 "+count+" 步 · 左键查看/编辑");
                if(!serialTreePicker.hasCapacityIssues(recipe.id)){lines.add(serialTreePicker.frameHint(recipe.id));}
            }
            if(recipe.verifiedChanceOutput){lines.add("每次保底 "+recipe.outputPerRun+" 件");}
            lines.add(serialRecipeMaterials(bindings.plan,recipe));
        }else if(hovered!=null){
            lines.add(GameDisplayNames.stack(hovered).name);
            if(material==null){lines.add(selectedRecipe==-2?"仅从现货供应":"此节点不可选择");}
        }
        recipeLinks.appendHints(material,lines);
        serialTreeTooltipRoute=serialRoute;serialTreeTooltipRecipe=selectedRecipe;serialTreeTooltipStack=hovered;
        serialTreeTooltipMaterial=material;
        serialTreeTooltipLines=Collections.unmodifiableList(lines);return serialTreeTooltipLines;
    }
    private java.awt.geom.Point2D recipeTreePointer()throws ReflectiveOperationException {
        Class<?> mouse=Class.forName("org.lwjglx.input.Mouse");
        int x=((Number)mouse.getMethod("getX").invoke(null)).intValue(),y=((Number)mouse.getMethod("getY").invoke(null)).intValue();
        return NeiRecipeTreePicker.coordinates(x,y,ui.width(graphScreen),ui.height(graphScreen),
                ui.displayWidth.getInt(ui.minecraft),ui.displayHeight.getInt(ui.minecraft));
    }
    static String serialRecipeMachine(ExecutionPlan.Node recipe){
        try{
            com.google.gson.JsonElement value=com.google.gson.JsonParser.parseString(recipe.recipeKey);
            if(value.isJsonObject()){
                com.google.gson.JsonObject object=value.getAsJsonObject();
                for(String key:new String[]{"handlerName","handler"}){
                    if(object.has(key)&&object.get(key).isJsonPrimitive()){
                        String name=object.get(key).getAsString();
                        try{
                            Object translated=NativeUi.method(Class.forName("net.minecraft.util.StatCollector"),new Class<?>[]{String.class},
                                    "translateToLocal","func_74838_a").invoke(null,name);
                            if(translated instanceof String&&!((String)translated).isEmpty()){return (String)translated;}
                        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){/* 离线或缺少翻译时保留真实 NEI 机器类型。 */}
                        return name;
                    }
                }
            }
        }catch(RuntimeException invalid){/* 测试或旧配方键不含显示字段时，仍保留完整节点区分。 */}
        return recipe.recipeKey.length()>48?recipe.recipeKey.substring(0,48):recipe.recipeKey;
    }
    private static String serialRecipeMaterials(ExecutionPlan plan,ExecutionPlan.Node recipe){
        java.util.StringJoiner values=new java.util.StringJoiner("，","材料：","");
        recipe.inputsPerRun.forEach((item,count)->values.add(itemLabel(item)+" "+recipeAmountLabel(plan,count,"")));
        recipe.fluidInputsMbPerRun.forEach((fluid,count)->values.add(fluidLabel(fluid)+" "+recipeAmountLabel(plan,count,"mB")));
        return values.toString();
    }
    private void selectSerialRecipeNode(int recipeNodeId)throws ReflectiveOperationException {
        if(SerialRecipeConfiguration.recipe(bindings.plan,recipeNodeId)==null){return;}
        closeSerialTreePicker();closeCompactGraphDetail();serialRecipeId=recipeNodeId;
        serialRecipePicker=false;serialPreviewBase=null;graphBindings=null;graphDetailScroll=0;
        notice="";
    }
    private void addSerialCapacitySample(Map<String,Object> samples,String identity)throws ReflectiveOperationException {
        if(samples.containsKey(identity)){return;}
        Object sample=NeiPlanAdapter.configurationSample(tree.screen(),identity);
        if(sample==null){sample=NeiSupplyCatalog.sample(tree.screen(),identity);}
        if(sample==null){throw new IllegalStateException("当前 NEI 配方缺少完整物品样本："+identity);}
        samples.put(identity,NeiPlanAdapter.copySingleStack(sample));
    }
    private String serialAutomaticQuantity(SerialRoute.Node operation){
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(bindings.plan,serialRecipeId);
        if(recipe==null||operation.identity==null){return "数量：选择资源后按配方自动计算";}
        if(bindings.plan.configurationOnly){return "本树配方用量待核验";}
        long perRun=SerialRecipeEditor.amount(bindings.plan,serialRecipeId,operation.kind,operation.identity);
        NeiPlanAdapter.MachineOutputs outputs=treeMachineOutputs.get(serialRecipeId);
        if(!operation.kind.input()&&outputs!=null){perRun=(operation.kind.fluid()?outputs.fluids:outputs.items).getOrDefault(operation.identity,perRun);}
        String unit=operation.kind.fluid()?" mB":" 件";
        try{return "本树需求 "+Math.multiplyExact(serialPreviewRuns().getOrDefault(recipe.id,0L),perRun)+unit+" · 每配方 "+perRun+unit;}
        catch(ArithmeticException overflow){return "本树数量超出可计算范围";}
    }
    private Map<Integer,Long> serialPreviewRuns(){
        if(serialQuantityPlan!=bindings.plan||serialQuantityRoute!=serialRoute){
            serialQuantityPlan=bindings.plan;serialQuantityRoute=serialRoute;
            serialQuantityRuns=SerialRecipePlan.previewRuns(bindings.plan);
            Map<Integer,String> previews=new LinkedHashMap<>();
            if(serialRoute!=null&&serialRoute.recipes!=null){
                for(SerialRecipeConfiguration.Group group:serialRoute.recipes.groups){
                    long total=serialQuantityRuns.getOrDefault(group.recipeNodeId,0L);if(total==0){continue;}
                    try{
                        long maximum=SerialRecipePlan.batch(bindings.plan,serialRoute,group.recipeNodeId,total).runs;
                        long rounds=total/maximum+(total%maximum==0?0:1),last=total%maximum==0?maximum:total%maximum;
                        previews.put(group.recipeNodeId,"容量批次：每轮最多 "+maximum+" 次 · 共 "+rounds+" 轮 · 末轮 "+last+" 次");
                    }catch(IllegalArgumentException|IllegalStateException incomplete){previews.put(group.recipeNodeId,"容量批次："+rootMessage(incomplete));}
                }
            }
            serialBatchPreviews=Collections.unmodifiableMap(previews);
        }
        return serialQuantityRuns;
    }
    private boolean graphCraftRecipe(int id){for(WorkbenchSelection selectedChoice:workbenchChoices){if(selectedChoice.nodeId==id){return true;}}return false;}
    private TaskConfiguration.Endpoint markerEndpoint(){ConfigurationDraft.Marker at=marker();return at==null?null:TaskConfiguration.Endpoint.block(bindings.worldKey,at.dimension,at.x,at.y,at.z,"inventory-api",1,0,at.side);}
    private void graphMouse()throws Exception {
        int[] input=readGraphMouseInput();
        int rawX=input[0],rawY=input[1];
        double x=rawX*(double)ui.width(graphScreen)/ui.displayWidth.getInt(ui.minecraft),y=ui.height(graphScreen)-rawY*(double)ui.height(graphScreen)/ui.displayHeight.getInt(ui.minecraft)-1;
        int button=input[2],wheel=input[3];boolean down=input[4]!=0;refreshGraphLayout();
        if(serialRecipePicker&&serialRoute!=null&&graphFailure.isEmpty()){
            java.awt.geom.Point2D point=NeiRecipeTreePicker.coordinates(rawX,rawY,ui.width(graphScreen),ui.height(graphScreen),
                    ui.displayWidth.getInt(ui.minecraft),ui.displayHeight.getInt(ui.minecraft));
            x=point.getX();y=point.getY();
        }
        dispatchGraphMouse(x,y,button,down,wheel);
    }
    /** 读取当前回调已有事件，不推进队列；供实际图形输入与发行后端回归共用。 */
    static int[] readGraphMouseInput()throws ReflectiveOperationException {
        // 本发行实际事件队列由LaunchClassLoader中的lwjglx维护；旧org.lwjgl门面可读到另一加载器的空事件。
        Class<?> mouse=Class.forName("org.lwjglx.input.Mouse");
        int rawX=((Number)mouse.getMethod("getEventX").invoke(null)).intValue(),rawY=((Number)mouse.getMethod("getEventY").invoke(null)).intValue();
        int button=((Number)mouse.getMethod("getEventButton").invoke(null)).intValue(),wheel=((Number)mouse.getMethod("getEventDWheel").invoke(null)).intValue();
        boolean down=Boolean.TRUE.equals(mouse.getMethod("getEventButtonState").invoke(null));
        return new int[]{rawX,rawY,button,wheel,down?1:0};
    }
    private boolean compactGraphDetail(){
        return graphLayout!=null&&graphLayout.compact&&(serialReceiverDetail
                ||graphDraftKind!=null||persistenceFailed||graphDetail&&(serialDraft!=null||graph.node(graphSelected)!=null));
    }
    private void closeCompactGraphDetail(){
        cancelGraphDraft();graphDetail=false;graphSelected="";selected=-1;
    }
    private void dispatchGraphMouse(double x,double y,int button,boolean down,int wheel)throws Exception {
        if(graphFailure!=null&&!graphFailure.isEmpty()){
            if(wheel!=0){graphFailureScroll=Math.max(0,Math.min(graphFailure.length(),graphFailureScroll+(wheel>0?-1:1)));}
            if(button==0&&down&&ConfigurationGraphPanel.failureCloseRect(graphLayout).contains(x,y)){graphFailure="";graphFailureScroll=0;}
            return;
        }
        if(profileIo!=null){return;}
        if(profileMenu!=null){profileAction(profileMenu.mouse(graphLayout,x,y,button,down,wheel));return;}
        if(serialRecipePicker&&serialRoute!=null){
            if(!graphIoIdle()){if(serialTreePicker!=null){serialTreePicker.cancelDrag();}return;}
            ensureSerialTreePicker();
            if(recipeLinks.managing()){
                if(recipeLinks.editor()!=null){recipeLinkAction(recipeLinks.editor().mouse((int)x,(int)y,button,down,wheel));}
                return;
            }
            if(button==0&&down&&ConfigurationGraphPanel.recipeLinksRect(graphLayout).contains(x,y)){
                searchRecipeLinks(true,null);return;
            }
            if(button==0&&down&&ConfigurationGraphPanel.recipeTreeReturnRect(graphLayout).contains(x,y)){
                serialTreePicker.cancelDrag();requestSerialDestination("tree");return;
            }
            if(serialTreePicker.searchMouse(x,y,button,down,wheel,ConfigurationGraphPanel.recipeTreeSearchRect(graphLayout))){return;}
            if(button>=0&&down&&recipeTreeShortcut(recipeTreeKey(button-100),new java.awt.geom.Point2D.Double(x,y))){return;}
            if(button==1&&down){
                SupplyMaterial row=serialTreePicker.materialAt(new java.awt.geom.Point2D.Double(x,y));
                if(recipeLinks.linked(row)){searchRecipeLinks(true,row);}
                return;
            }
            boolean shift=false,control=false;
            if(wheel!=0){
                Class<?> keyboard=Class.forName("org.lwjglx.input.Keyboard");
                java.lang.reflect.Method pressed=keyboard.getMethod("isKeyDown",int.class);
                shift=Boolean.TRUE.equals(pressed.invoke(null,42))||Boolean.TRUE.equals(pressed.invoke(null,54));
                control=Boolean.TRUE.equals(pressed.invoke(null,29))||Boolean.TRUE.equals(pressed.invoke(null,157));
            }
            int recipe=serialTreePicker.mouse(x,y,button,down,wheel,shift,control);
            if(recipe>=0){
                SupplyMaterial row=recipeLinks.recipe(recipe);
                if(recipeLinks.linked(row)){searchRecipeLinks(true,row);}
                else{selectSerialRecipeNode(recipe);}
            }
            return;
        }
        if(serialSamples!=null){
            try{
                serialSampleMouse(x,y,button,down,wheel);
            }
            catch(ReflectiveOperationException|RuntimeException|LinkageError invalid){
                if(serialSamples==null){throw invalid;}
                serialSamples.error("资源无法选择："+rootMessage(invalid));
            }
            return;
        }
        if(remoteSlotPicker!=null){
            SerialLayoutSlotPicker.Layout layout=new SerialLayoutSlotPicker.Layout(graphLayout.screenWidth,graphLayout.screenHeight,remoteSlotPicker.shape);
            if(remoteSlotRead!=null){
                if(layout.available&&button==0&&down&&layout.cancel.contains(x,y)){closeRemoteSlots(false);}
                return;
            }
            int action=remoteSlotPicker.mouse(layout,x,y,button,down,wheel);
            if(action!=SerialNativeSlotPicker.NONE){closeRemoteSlots(action==SerialNativeSlotPicker.DONE);}
            return;
        }
        if(graphDetailScrollDragging){
            if(button==0&&!down){graphDetailScrollDragging=false;return;}
            if(button<0){graphView=graphView();graphDetailScroll=ConfigurationGraphPanel.detailScrollAt(
                    graphLayout,graphView,y,graphDetailScrollOffset);return;}
        }
        if(graphMovingNode!=null){
            if(button==0&&!down){
                String id=graphMovingNode;graphMovingNode=null;
                if(Math.abs(x-graphMoveStart)<4&&Math.abs(y-graphMoveStartY)<4){
                    ConfigurationGraphLayout.Hit release=graphLayout.hit(x,y);
                    if(release.kind==ConfigurationGraphLayout.HitKind.NODE&&id.equals(release.id)){selectGraphNode(graph.node(id));}
                }else if(graphIoIdle()){
                    int column=graphLayout.dropColumn(id,x,y);
                    List<String> order=graph.move(id,column);
                    if(!order.equals(graph.nodeIds())){
                        if(SerialRouteGraph.node(serialRoute,id)!=null){
                            if(serialDirty()){notice="先保存或取消当前节点编辑";return;}
                            SerialRoute reordered=SerialRouteGraph.reorder(serialRoute,order);
                            saveSerialOrderChange(reordered);
                            return;
                        }
                        order.removeIf(key->key.startsWith(SerialRouteGraph.PREFIX));
                        StationBindings proposed=bindings.withGraphOrder(order);
                        try{proposed.validateBackpackOrder();}
                        catch(IllegalArgumentException invalid){
                            graphFailure=invalid.getMessage();graphFailureScroll=0;
                            return;
                        }
                        bindings=proposed;
                        saveBindings();
                    }
                }
            }
            return;
        }
        if(wheel!=0&&!graphAdding){
            if((!graphLayout.compact||compactGraphDetail())&&graphLayout.detailRect.contains(x,y)){graphView=graphView();graphDetailScroll=Math.max(0,Math.min(ConfigurationGraphPanel.scrollMax(graphLayout,graphView),graphDetailScroll+(wheel>0?-24:24)));}
            else{graphLayout.zoomAt(x,y,wheel);}
        }
        if(button==0&&!down){graphDragging=false;}
        if(graphDragging&&button<0&&!compactGraphDetail()){graphLayout.pan(x-graphMouseX,y-graphMouseY);}
        graphMouseX=x;graphMouseY=y;
        if(button==1&&down&&graphIoIdle()&&!graphAdding&&serialDraft!=null&&serialDraft.kind.collection()){
            int action=ConfigurationGraphPanel.inlineActionAt(graphLayout,graphView(),x,y);
            if(action>=COLLECT_DELETE_RESOURCE&&action<COLLECT_DELETE_PORT+64){collectionAction(action);}
            return;
        }
        if(button!=0||!down){return;}
        if(!graphIoIdle()){notice="配置仍在读写，请等待本次结果";return;}
        if((!graphLayout.compact||compactGraphDetail())&&graphLayout.detailRect.contains(x,y)){
            graphView=graphView();ConfigurationGraphLayout.Rect track=ConfigurationGraphPanel.detailScrollTrack(graphLayout,graphView);
            if(track.contains(x,y)){
                ConfigurationGraphLayout.Rect thumb=ConfigurationGraphPanel.detailScrollThumb(graphLayout,graphView);
                graphDetailScrollDragging=true;graphDetailScrollOffset=thumb.contains(x,y)?y-thumb.y:thumb.height/2;
                graphDetailScroll=ConfigurationGraphPanel.detailScrollAt(graphLayout,graphView,y,graphDetailScrollOffset);return;
            }
        }
        if(serialDeleteBaseRoute!=null&&!graphLayout.returnRect.contains(x,y)){
            graphView=graphView();
            int control=ConfigurationGraphPanel.controlAt(graphLayout,graphView,x,y);
            if(control==7013||control==7014){editorAction(control);}
            return;
        }
        if(graphAdding){
            LogisticsConfigurationGraph.Kind kind=ConfigurationGraphPanel.addKindAt(graphLayout,x,y);
            graphAdding=false;
            if(kind!=null){
                if(kind.operation()){addSerialOperation(SerialRoute.Kind.valueOf(kind.name()));}
                else{addUnboundGraphNode(kind);}
            }
            return;
        }
        if(graphLayout.returnRect.contains(x,y)){
            if(!graphLayout.serial&&compactGraphDetail()){closeCompactGraphDetail();}
            else{requestSerialDestination(graphLayout.serial&&compactGraphDetail()?"route":serialRoute!=null&&serialRoute.recipes!=null?"recipes":"tree");}
            return;
        }
        if(!compactGraphDetail()&&graphLayout.addRect.contains(x,y)){requestSerialDestination("add");return;}
        if(graphLayout.serial&&!compactGraphDetail()&&graphLayout.receiverRect.contains(x,y)){requestSerialDestination("storage");return;}
        graphView=graphView();int control=ConfigurationGraphPanel.controlAt(graphLayout,graphView,x,y);if(control>=0){graphAction(control);return;}
        if(compactGraphDetail()){return;}
        ConfigurationGraphLayout.Hit hit=graphLayout.hit(x,y);
        if(hit.kind==ConfigurationGraphLayout.HitKind.MOVE_UP||hit.kind==ConfigurationGraphLayout.HitKind.MOVE_DOWN){
            graphSelected=hit.id;moveSerialStep(hit.kind==ConfigurationGraphLayout.HitKind.MOVE_UP?-1:1);return;
        }
        if(hit.kind==ConfigurationGraphLayout.HitKind.DELETE){requestGraphDelete(hit.id);return;}
        if(hit.kind==ConfigurationGraphLayout.HitKind.EDGE){for(LogisticsConfigurationGraph.Edge edge:graph.edges){if(edge.id.equals(hit.id)){selectGraphNode(graph.node(edge.to));return;}}}
        if(hit.kind==ConfigurationGraphLayout.HitKind.NODE){
            if(graphLayout.serial){selectGraphNode(graph.node(hit.id));}
            else{graphMovingNode=hit.id;graphMoveStart=x;graphMoveStartY=y;}
            return;
        }
        if(hit.kind==ConfigurationGraphLayout.HitKind.DRAG){
            if(serialDirty()){notice="先保存或取消当前节点编辑";return;}
            graphMovingNode=hit.id;graphMoveStart=x;graphMoveStartY=y;return;
        }
        if(graphLayout.graphRect.contains(x,y)){graphDragging=true;}
    }
    private boolean consumeGraphFailureKey(int key){
        if(graphFailure==null||graphFailure.isEmpty()){return false;}
        if(key==1){graphFailure="";graphFailureScroll=0;}
        return true;
    }
    private void graphKeyboard()throws Exception {
        Class<?> keyboard=Class.forName("org.lwjglx.input.Keyboard");
        if(!Boolean.TRUE.equals(keyboard.getMethod("getEventKeyState").invoke(null))){return;}
        int key=((Number)keyboard.getMethod("getEventKey").invoke(null)).intValue();
        if(ui.fullscreenKey(key,true)||consumeGraphFailureKey(key)||profileIo!=null){return;}
        if(profileMenu!=null){
            char ch=key==1?0:(Character)keyboard.getMethod("getEventCharacter").invoke(null);
            profileAction(profileMenu.key(key,ch));return;
        }
        if(serialSaving!=null){notice="正在保存，请等待本次结果";return;}
        if(serialRecipePicker&&serialRoute!=null){
            if(recipeLinks!=null&&recipeLinks.managing()){
                if(key==1&&graphIoIdle()){recipeLinkAction(recipeLinks.editor()==null?"cancel":recipeLinks.editor().escape());}
                return;
            }
            if(graphIoIdle()&&graphFailure.isEmpty()){
                if(serialTreePicker!=null&&serialTreePicker.searchKey((Character)keyboard.getMethod("getEventCharacter").invoke(null),key,
                        Boolean.TRUE.equals(keyboard.getMethod("isKeyDown",int.class).invoke(null,42))
                                ||Boolean.TRUE.equals(keyboard.getMethod("isKeyDown",int.class).invoke(null,54)))){return;}
                if(key!=1&&!Boolean.TRUE.equals(ui.repeatEvent.invoke(null))&&recipeTreeShortcut(recipeTreeKey(key),recipeTreePointer())){return;}
            }
            if(key==1){requestSerialDestination("tree");}return;
        }
        if(remoteSlotPicker!=null){if(key==1){closeRemoteSlots(false);}return;}
        if(serialSamples!=null){
            char character=(Character)keyboard.getMethod("getEventCharacter").invoke(null);
            if(key==1){cancelSerialSamples();}
            else{serialSamples.searchKey(key,character);}
            return;
        }
        if(serialItemCatalog!=null){
            char character=(Character)keyboard.getMethod("getEventCharacter").invoke(null);
            if(serialItemCatalog.key(key,character)){serialItemCatalog=null;}
            graphDetailScroll=0;
            return;
        }
        if(serialAmountFocused&&serialDraft!=null&&serialDraft.kind.circuit()&&serialOrderDraft==null&&key!=1){
            char character=(Character)keyboard.getMethod("getEventCharacter").invoke(null);
            if(key==28||key==156){serialAmountFocused=false;}
            else if(key==30&&(Boolean.TRUE.equals(keyboard.getMethod("isKeyDown",int.class).invoke(null,29))
                    ||Boolean.TRUE.equals(keyboard.getMethod("isKeyDown",int.class).invoke(null,157)))){serialAmountReplace=true;}
            else if(key==203){serialCursor=Math.max(0,serialCursor-1);serialAmountReplace=false;}
            else if(key==205){serialCursor=Math.min(serialAmountText.length(),serialCursor+1);serialAmountReplace=false;}
            else if(key==199){serialCursor=0;serialAmountReplace=false;}
            else if(key==207){serialCursor=serialAmountText.length();serialAmountReplace=false;}
            else if(key==14||key==211){
                if(serialAmountReplace){serialAmountText="";}
                else if(key==14&&serialCursor>0){serialAmountText=serialAmountText.substring(0,serialCursor-1)+serialAmountText.substring(serialCursor);serialCursor--;}
                else if(key==211&&serialCursor<serialAmountText.length()){serialAmountText=serialAmountText.substring(0,serialCursor)+serialAmountText.substring(serialCursor+1);}
                serialCursor=Math.min(serialCursor,serialAmountText.length());
                serialAmountReplace=false;
            }
            else if(character>='0'&&character<='9'&&(serialAmountReplace||serialAmountText.length()<10)){
                if(serialAmountReplace){serialAmountText=Character.toString(character);serialCursor=1;}
                else{serialAmountText=serialAmountText.substring(0,serialCursor)+character+serialAmountText.substring(serialCursor);serialCursor++;}
                serialAmountReplace=false;
            }
            return;
        }
        if(key!=1){return;}
        if(!graphIoIdle()){notice="配置仍在读写，请等待本次结果";return;}
        if(graphMovingNode!=null){graphMovingNode=null;return;}
        if(serialCollectionRoot!=null){requestSerialDestination("route");return;}
        if(serialDraft!=null&&(serialResources||serialSlots!=null)){
            serialAction(SERIAL_CANCEL);return;
        }
        if(serialDraft!=null||serialReceiverDetail){requestSerialDestination("route");return;}
        if(graphAdding){graphAdding=false;return;}if(compactGraphDetail()){closeCompactGraphDetail();return;}if(graphDraftKind!=null){cancelGraphDraft();restoreGraphSelection();return;}requestSerialDestination(serialRoute!=null&&serialRoute.recipes!=null?"recipes":"tree");
    }
    private String unboundGraphLabel(LogisticsConfigurationGraph.Node node){
        for(int index=0;index<bindings.unboundNodes.size();index++){
            if(bindings.unboundNodes.get(index).id.equals(node.id)){
                return bindings.unboundNodes.get(index).label(index);
            }
        }
        return ConfigurationGraphPanel.kind(node.kind);
    }
    private void addUnboundGraphNode(LogisticsConfigurationGraph.Kind kind)throws Exception {
        long performanceStarted=System.nanoTime();
        cancelGraphDraft();
        treeFlow.select();
        bindings=bindings.addUnboundNode(StationBindings.UnboundKind.valueOf(kind.name()));
        graphSelected=bindings.unboundNodes.get(bindings.unboundNodes.size()-1).id;
        graphDetail=true;
        selected=-1;
        saveBindings();
        tracePerformance("添加配置节点",performanceStarted);
    }
    private boolean graphIoIdle(){
        return profileIo==null&&bindingSaving==null&&restoring==null&&saving==null&&serialLoading==null&&serialSaving==null&&serialRecovery==null;
    }
    private SerialRoute serialDisplayRoute(){
        // 排序的待写副本仅供重试；画面编号继续以已确认路线为准。
        SerialRoute base=serialRoute;
        if(base==null){return null;}
        SerialRoute.Node shown=serialCollectionRoot==null?serialDraft:serialCollectionRoot;
        if(serialPreviewBase!=base||serialPreviewNode!=shown||serialPreviewRecipe!=serialRecipeId){
            serialPreviewBase=base;serialPreviewNode=shown;
            serialPreviewRecipe=serialRecipeId;
            serialPreviewRoute=base.recipes==null?base:SerialRecipeEditor.visible(base,serialRecipeId,shown);
        }
        return serialPreviewRoute;
    }
    private boolean serialDirty(){
        if(serialDraft!=null&&serialDraft.kind==SerialRoute.Kind.ITEM_INPUT&&serialRoute!=null&&serialRoute.recipes!=null){return pendingInputs!=null;}
        if(catalystDraft!=null){return SerialRouteGraph.node(serialRoute,graphSelected)==null||catalystDraft.dirty;}
        return serialCollectionRoot!=null||SerialEditorDraft.dirty(SerialRouteGraph.node(serialRoute,graphSelected),serialDraft,serialAmountText);
    }
    private boolean allowSerialDeleteExit(String destination){
        if(serialDeleteBaseRoute==null){return true;}
        if("tree".equals(destination)&&serialConflict){
            // Esc和现有返回都结束本次配置；丢弃不确定的删除意图，重开时由磁盘读取最新路线。
            serialPendingDeleteId="";serialDeleteBaseRoute=null;serialFailedRoute=null;
            serialRecovery=null;serialRecoveryExpected=null;serialRecoveringOrder=false;serialConflict=false;serialSaveError="";
            return true;
        }
        notice=serialConflict?"删除结果尚未核对；请先重新核对保存结果":"删除尚未保存；请先重试删除后再离开路线";
        return false;
    }
    private void requestSerialDestination(String destination)throws Exception {
        if(!graphIoIdle()){notice="正在保存，请等待本次结果";return;}
        // 冲突时允许回列表核对；离开列表则结束这次配置，下次重新读盘，不能复用旧基准。
        if(serialConflict){
            if("recipes".equals(destination)){destination="tree";}
            if(!"tree".equals(destination)&&!"route".equals(destination)){notice=serialSaveError;return;}
        }
        if(!allowSerialDeleteExit(destination)){return;}
        if(serialCollectionRoot!=null){returnCollectionEditor();}
        serialDestination=destination;
        if(serialConflict){notice="保存结果未确认，请重新核对保存结果或退出配置后重新打开";}
        else if(serialDraft!=null){notice=serialDiscardNotice(SerialRouteGraph.node(serialRoute,graphSelected));}
        completeSerialDestination();
    }
    private void completeSerialDestination()throws Exception {
        String destination=serialDestination;serialDestination="";
        if("tree".equals(destination)){closeSerialTreePicker();cancelGraphDraft();finishTreeConfiguration();}
        else if("recipes".equals(destination)){closeCompactGraphDetail();serialRecipePicker=true;}
        else if("route".equals(destination)){
            String savedSelection=SerialRouteGraph.node(serialRoute,graphSelected)==null?"":graphSelected;
            closeCompactGraphDetail();graphSelected=savedSelection;
        }
        else if("add".equals(destination)){cancelGraphDraft();graphAdding=true;}
        else if("storage".equals(destination)){openProfiles();}
        else if("collection".equals(destination)){serialCapacityRebind=false;graphDetail=true;}
        else if(destination.startsWith("node:")){
            selectGraphNodeNow(graph.node(destination.substring(5)));
            if(serialDraft!=null&&directItemInput(serialDraft.kind,SerialRecipeConfiguration.recipe(bindings.plan,serialCandidateRecipeId))){
                startSerialPick();
            }
        }
    }
    private boolean profileContext()throws ReflectiveOperationException {
        return profileOwner==bindings&&bindingContext(host.snapshot())&&session.editing()&&profileToken.equals(session.token())
                &&profileScope.equals(serialTreeScope)&&profileScope.equals(NeiSupplyCatalog.treeScope(tree.screen()))
                &&graphCurrent();
    }
    private void openProfiles()throws Exception {
        if(!bindingContext(host.snapshot())||serialTreeScope==null||persistenceFailed||serialFailedRoute!=null){
            notice="请先核对当前书签及未保存的配置";return;
        }
        profileOwner=bindings;profileScope=serialTreeScope;profileToken=session.token();
        if(!profileContext()){closeProfiles();notice="书签或配置权限已变化，请重新打开";return;}
        cancelGraphDraft();graphDragging=false;graphDetailScrollDragging=false;
        profileIo=host.storageProfiles(bindings,profileScope,null,null,false);
        notice="正在读取仓储配置…";
    }
    private void closeProfiles(){
        if(profileMenu!=null){profileMenu.blurName();}
        profileMenu=null;profileLibrary=null;profileOwner=null;profileScope=null;profileToken=null;
    }
    private void profileAction(String action)throws Exception {
        if(action.isEmpty()){profileMenu.focusName(ui);return;}
        if("close".equals(action)){closeProfiles();return;}
        if(!profileContext()){profileMenu.error("书签或配置权限已变化，请重新打开");return;}
        if("single".equals(action)){closeProfiles();addUnboundGraphNode(LogisticsConfigurationGraph.Kind.STORAGE);return;}
        if("pick".equals(action)){
            profileMenu.blurName();profileOriginalDraft=draft;profileOriginalSelected=selected;
            startGraphSelection(LogisticsConfigurationGraph.Kind.STORAGE,false);return;
        }
        if("save".equals(action)||"convert".equals(action)){
            profileIo=host.storageProfiles(bindings,profileScope,profileLibrary,profileMenu.library(),"convert".equals(action));
            notice="正在保存仓储配置…";
        }
    }
    private void returnToProfile()throws Exception {
        draft=profileOriginalDraft;selected=profileOriginalSelected;profileOriginalDraft=null;
        cancelGraphDraft();notice="已返回仓储编辑，点击完成才会保存";showGraph();profileMenu.focusName(ui);
    }
    private void observeProfiles()throws Exception {
        if(profileIo==null||!profileIo.isDone()){return;}
        Future<StorageProfileOperation> completed=profileIo;profileIo=null;
        if(!profileContext()){closeProfiles();notice="当前书签或配置权限已变化，请重新打开核对仓储";return;}
        try{
            StorageProfileOperation result=completed.get();
            if(result.converted!=null){
                bindings=result.independent;bindingBaseline=bindings;profileOwner=bindings;
                savedName=result.converted.getFileName().toString();
                taskControls.rememberSaved(bindings,savedName,profileScope);
                graphSelected="";graphDetail=false;selected=-1;
            }
            profileLibrary=result.library;
            if(profileMenu==null){profileMenu=new StorageProfileMenu(profileLibrary,profileScope,bindings,NeiSupplyCatalog.activeScopes(profileScope));}
            else{profileMenu.saved(profileLibrary,bindings);}
            notice="本书签引用 "+profileLibrary.selected(profileScope).size()+" 套仓储配置，独立仓储 "+bindings.storageCount()+" 处";
        }catch(java.util.concurrent.ExecutionException error){
            notice="仓储配置操作失败："+rootMessage(error);
            if(profileMenu!=null){profileMenu.error(notice);}
            else{closeProfiles();graphFailure=notice;graphFailureScroll=0;}
            log.warn("仓储配置读写失败",error);
        }
    }
    private void requestGraphDelete(String id)throws Exception {
        if(!graphIoIdle()||serialDeleteBaseRoute!=null){notice="正在核对上次保存结果，请稍后再删除";return;}
        if(serialConflict||serialFailedRoute!=null||persistenceFailed){
            notice="先核对或重试上次保存，再删除节点";return;
        }
        if(serialOrderDraft!=null||serialCollectionRoot!=null){notice="先完成当前编辑，再删除节点";return;}
        LogisticsConfigurationGraph.Node value=graph.node(id);
        if(value==null){return;}
        if(value.kind.operation()&&SerialRouteGraph.node(serialRoute,id)==null){
            // 未落盘的新卡片只撤销当前草稿，不能借用同配方另一个节点的删除权限。
            if(serialDraft!=null&&id.equals(SerialRouteGraph.PREFIX+serialDraft.id)){closeCompactGraphDetail();}
            return;
        }
        deleteGraphNode(value);
    }
    private void moveSerialStep(int delta){
        if(serialDirty()){notice="先保存或取消当前节点编辑";return;}
        if(serialRoute==null){return;}
        saveSerialOrderChange(serialRoute.recipes==null?SerialEditorDraft.move(serialRoute,graphSelected,delta):
                SerialRecipeEditor.move(serialRoute,graphSelected.substring(SerialRouteGraph.PREFIX.length()),delta));
    }
    private void saveSerialOrderChange(SerialRoute next){
        if(next==null||next==serialRoute||serialConflict||serialDeleteBaseRoute!=null||!graphIoIdle()){return;}
        serialOrderDraft=next;
        serialFailedOrder=false;
        serialFailedRoute=null;
        serialSaveError="";
        serialSavingOrder=true;
        if(!saveSerialRoute(next)){
            serialOrderDraft=null;serialSavingOrder=false;serialFailedOrder=false;return;
        }
        if(serialSaving==null){
            serialSavingOrder=false;serialFailedOrder=true;
            notice=serialSaveError.isEmpty()?"顺序保存失败；点击方向按钮或重试保存顺序":serialSaveError;
        }else{notice="正在保存顺序…";}
    }
    private String serialQuantityProblem(){
        if(serialDraft==null){return "";}
        if(serialDraft.kind.catalyst()){return catalystDraft==null?"请配置催化剂":catalystDraft.problem();}
        if(serialDraft.kind.collection()){return serialDraft.ready()?"":"请添加资源与数量，并绑定对应的物品槽位／流体端口";}
        if(serialRoute!=null&&serialRoute.recipes!=null&&!serialDraft.kind.circuit()){
            if(serialDraft.kind.input()){
                return SerialRecipeEditor.amount(bindings.plan,serialRecipeId,serialDraft.kind,serialDraft.identity)>0?"":"请选择本配方的资源";
            }
            return serialDraft.kind.craft()||serialDraft.identity!=null&&serialDraft.amount>0?"":"请选择本配方的资源";
        }
        if(serialCollectionRoot!=null){return SerialEditorDraft.quantityProblem(serialDraft,serialAmountText,Integer.MAX_VALUE);}
        int limit=Integer.MAX_VALUE;
        if(!serialDraft.kind.fluid()&&!serialDraft.kind.circuit()&&!serialDraft.kind.craft()){
            try{limit=serialItemLimit(serialDraft.identity);}
            catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return "请先选择可核对的物品样本";}
        }
        return SerialEditorDraft.quantityProblem(serialDraft,serialAmountText,limit);
    }
    /** 自动提交和手动保存共用同一套必填项检查。 */
    private String serialNodeSaveProblem(){
        SerialRoute.Node node=serialDraft;
        if(node==null){return "没有可保存的节点";}
        if(node.kind==SerialRoute.Kind.ITEM_INPUT){return node.item==null?"请先绑定输入端":"";}
        if(node.kind.catalyst()){return serialQuantityProblem();}
        if(node.kind.collection()){return serialQuantityProblem();}
        if(node.kind.craft()){
            Integer recipeId=node.craftRecipeNodeId();
            if(recipeId==null){return "请先绑定配方";}
            if(SerialRouteGraph.craftStep(bindings.plan,recipeId)==null||!graphCraftRecipe(recipeId)){return "已绑定配方不可用，请重新绑定配方";}
            if(node.item==null){return "请先绑定工作台";}
            return serialQuantityProblem();
        }
        if(serialEndpointNeedsReview){return "资源已更换，请重新核验槽位";}
        if(!node.kind.circuit()&&node.identity==null){return "请先选择资源";}
        String quantityProblem=serialQuantityProblem();
        if(!quantityProblem.isEmpty()){return quantityProblem;}
        if(node.kind.fluid()&&node.fluid==null){return "请先绑定流体接口";}
        if(!node.kind.fluid()&&node.item==null){return node.kind.circuit()?"请先选择功能方块":"请先绑定物品槽位";}
        return "";
    }
    private boolean editorAction(int id)throws Exception {
        if(id==7013&&serialFailedRoute!=null){
            try{
                serialRecoveryExpected=serialFailedRoute;
                serialRecoveringOrder=serialFailedOrder;
                serialRecovery=host.readSerialRoute(bindings.plan,bindings.worldKey,bindings.playerUuid,bindings.dimension,serialTreeScope);
                notice="正在核对保存结果，不重复提交";
            }catch(java.util.concurrent.RejectedExecutionException busy){notice="读取队列正忙，草稿保留，请重试核对";}
            return true;
        }
        if(id==7014&&serialDeleteBaseRoute!=null&&serialFailedRoute!=null){
            serialSavingOrder=false;saveSerialRoute(serialFailedSubmission==null?serialFailedRoute:serialFailedSubmission);return true;
        }
        if(id==7012&&serialFailedRoute!=null){serialSavingOrder=serialFailedOrder;saveSerialRoute(serialFailedSubmission==null?serialFailedRoute:serialFailedSubmission);return true;}
        if(id==ORDER_SAVE){saveSerialOrder();return true;}
        if(id==ORDER_CANCEL){serialOrderDraft=null;serialFailedOrder=false;serialSaveError="";serialAfterSave="";return true;}
        if(id==STEP_UP||id==STEP_DOWN){moveSerialStep(id==STEP_UP?-1:1);return true;}
        if(id==RESELECT_SLOT){
            if(serialDraft!=null&&serialDraft.item!=null){
                TaskConfiguration.Endpoint at=serialDraft.item;serialPickBaseline=serialDraft;serialPicking=true;
                beginPlayerReselection(new int[]{at.dimension,at.x,at.y,at.z,at.side});
            }return true;
        }
        return false;
    }
    private BindingReview pendingBindingReport,editingReport;
    private int editingIssue;
    private void tickSerialRoute()throws Exception {
        if(graphScreen==null||bindings==null||!bindingContext(host.snapshot())){return;}
        boolean saved=false,newerEdit=false;
        if(serialRecovery!=null&&serialRecovery.isDone()){
            try{
                SerialRoute disk=serialRecovery.get();
                if(bookmarkBadges!=null){bookmarkBadges.saved(serialTreeScope,bindings.plan,disk);}
                if(SerialEditorDraft.sameRoute(disk,serialRecoveryExpected)){
                    SerialRoute.Node savedNode=SerialRouteGraph.node(disk,graphSelected);
                    // 认证会重新分摊数量。只有提交后玩家又改过草稿才需要留在编辑页。
                    boolean changed=serialSubmittedDraft==null
                            ?SerialEditorDraft.differsFromSubmitted(savedNode,serialDraft,serialAmountText)
                            :serialDraft!=null&&(serialDraft!=serialSubmittedDraft||!java.util.Objects.equals(serialAmountText,serialSubmittedAmount));
                    boolean newerDraft=catalystDraft!=null&&catalystDraft.differsFrom(disk)||serialCollectionRoot!=null||serialEndpointNeedsReview
                            ||changed;
                    serialConflict=false;serialRoute=disk;serialSaveError="";serialSaveFailure="";serialFailedRoute=null;notice="已读回核对：配置已保存";
                    if(serialRecoveringOrder){serialOrderDraft=null;serialFailedOrder=false;}
                    if(newerDraft){
                        newerEdit=true;
                        // 上次保存已落盘，但等待核对期间产生的新修改仍归当前编辑器所有。
                        serialAfterSave="";notice="已核对上次保存；当前修改未保存";
                    }else if(serialDraft!=null&&savedNode!=null){
                        pendingInputs=null;serialDraft=savedNode;serialAmountText=serialQuantityText(savedNode);
                        if(catalystDraft!=null){catalystDraft=new CatalystEditorDraft(disk,bindings.plan,savedNode.id);}
                    }
                    if(serialDeleteBaseRoute!=null){completeSerialDeleteSelection(disk);}
                    saved=true;
                }else if(!SerialEditorDraft.sameRoute(disk,serialRoute)&&!(disk==null&&serialRoute.nodes.isEmpty()&&serialRoute.supplyLinks.isEmpty())){
                    serialConflict=true;serialSaveError=serialSaveFailure+"；磁盘配置已变化，草稿保留，请取消本次编辑后重新打开核对";
                }else if(serialDraft==null&&serialSubmittedDraft!=null&&!serialRecoveringOrder&&serialDeleteBaseRoute==null){
                    serialConflict=false;serialFailedRoute=null;serialSaveError="";notice="已核对原配置，未完成编辑已放弃";
                }else{serialConflict=false;serialSaveError=serialSaveFailure+"；原配置保留，可重试保存";}
            }catch(Exception error){serialConflict=true;serialSaveError=serialSaveFailure+"；无法核对结果："+rootMessage(error)+"；草稿保留，不重复提交";}
            finally{serialRecovery=null;serialRecoveryExpected=null;serialRecoveringOrder=false;notice=serialSaveError.isEmpty()?notice:serialSaveError;}
        }
        if(serialSaving!=null&&serialSaving.isDone()){
            try{
                serialRoute=serialSaving.get();
                if(bookmarkBadges!=null){bookmarkBadges.saved(serialTreeScope,bindings.plan,serialRoute);}
                pendingInputs=null;serialSaveError="";serialSaveFailure="";serialFailedRoute=null;notice=serialSavingOrder?"顺序已保存":serialDeleteBaseRoute==null?"节点已保存":"节点已删除";
                if(!serialSavingOrder&&serialDeleteBaseRoute==null){
                    String unverified=SerialRecipeCapacity.unverifiedAlternative(bindings.plan,serialRoute,serialRecipeId);
                    if(!unverified.isEmpty()){notice+="，"+unverified;}
                }
                if(serialSavingOrder){serialOrderDraft=null;serialFailedOrder=false;}
                if(serialDraft!=null){
                    serialDraft=SerialRouteGraph.node(serialRoute,graphSelected);
                    if(serialDraft!=null){serialAmountText=serialQuantityText(serialDraft);}
                    if(catalystDraft!=null&&serialDraft!=null){catalystDraft=new CatalystEditorDraft(serialRoute,bindings.plan,serialDraft.id);}
                }
                if(serialDeleteBaseRoute!=null){completeSerialDeleteSelection(serialRoute);}
                saved=true;
            }catch(Exception error){
                serialSaveFailure="保存失败："+rootMessage(error);
                serialSaveError=serialSaveFailure+"；正在核对落盘结果";

                if(!serialSavingOrder&&serialDeleteBaseRoute==null&&serialDraft!=null){graphDetail=true;}
                serialRecoveryExpected=serialSavingRoute;serialRecoveringOrder=serialSavingOrder;
                Throwable saveFailure=error;
                while(saveFailure.getCause()!=null&&!(saveFailure instanceof TaskRuntimeHost.SerialRecipeSaveException)){saveFailure=saveFailure.getCause();}
                if(saveFailure instanceof TaskRuntimeHost.SerialRecipeSaveException){
                    serialRecoveryExpected=((TaskRuntimeHost.SerialRecipeSaveException)saveFailure).certified;
                }
                serialFailedSubmission=serialSavingRoute;serialFailedRoute=serialRecoveryExpected;notice=serialSaveError;
                if(serialSavingOrder){serialFailedOrder=true;}
                try{serialRecovery=host.readSerialRoute(bindings.plan,bindings.worldKey,bindings.playerUuid,bindings.dimension,serialTreeScope);}
                catch(RuntimeException unavailable){serialConflict=true;serialSaveError=serialSaveFailure+"；无法核对结果，草稿保留，不重复提交";}
            }
            finally{serialSaving=null;serialSavingRoute=null;serialSavingOrder=false;}
        }
        if(saved){serialSubmittedDraft=null;serialSubmittedAmount=null;}
        if(saved&&editingReport!=null&&!newerEdit){
            // 只在落盘成功后退出并发起只读复核。不得经过启动或继续任务入口。
            boolean queued=host.recheckBindings(editingReport,editingIssue,serialTreeScope,serialRoute);
            exit();
            ui.chat(queued?"节点已保存，正在复核机器与端口":"节点已保存，原任务已变化，请手动重新开始任务核对");
            return;
        }
        if(saved&&recipeLinks!=null&&recipeLinks.managing()){
            closeSerialTreePicker();graphBindings=null;serialPreviewBase=null;
            notice="任务链接已保存";
        }
        if(recipeLinks!=null&&serialRecipePicker&&graphIoIdle()&&ui.screen()==graphScreen){
            try{if(recipeLinks.poll()){serialTreeTooltipRoute=null;}}
            catch(Exception|LinkageError error){recipeLinksFailed(error);}
        }
        // 落盘成功或读回确认成功后才跳转，保存失败的草稿仍留在原页。
        if(saved&&!serialAfterSave.isEmpty()){
            serialDestination=serialAfterSave;serialAfterSave="";completeSerialDestination();
        }
        if(serialLoading!=null&&serialLoading.isDone()){
            try{
                serialRoute=serialLoading.get();
                if(bookmarkBadges!=null){bookmarkBadges.saved(serialTreeScope,bindings.plan,serialRoute);}
                if(serialRoute==null){serialRoute=new SerialRoute(bindings.worldKey,bindings.playerUuid,bindings.dimension,Collections.emptyList())
                        .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));}
                else if(serialRoute.recipes==null){serialRoute=serialRoute.withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));}
                serialRecipeId=-1;serialRecipePicker=true;
                SerialViewBookmark bookmark=null;
                if(serialBookmarks!=null){for(SerialViewBookmark value:serialBookmarks){if(value.matches(bindings)){bookmark=value;break;}}}
                // 普通配置入口恢复路线上的选择，但只有明确的失败节点入口才打开详情。
                String reviewId=SerialRouteGraph.PREFIX+pendingReviewNodeId;
                SerialRoute.Node reviewNode=SerialRouteGraph.node(serialRoute,reviewId);
                SerialRecipeConfiguration.Group owner=serialRoute.recipes.groupFor(pendingReviewNodeId);
                if(reviewNode!=null&&owner!=null){
                    reviewId=SerialRouteGraph.PREFIX+SerialRecipeConfiguration.inputHead(reviewNode,owner);
                }
                Integer problem=pendingReviewRecipeId;
                if(problem==null&&!pendingReviewNodeId.isEmpty()&&reviewNode==null){
                    closeCompactGraphDetail();
                    throw new IllegalStateException("问题步骤已变化，请从路线总览重新核对");
                }
                if(problem!=null){
                    // 配方编号只在原树里有意义。读回时再次核对分组和步骤，拒绝旧编号落到别的配方。
                    SerialRecipeConfiguration.Group group=serialRoute.recipes.group(problem);
                    ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(bindings.plan,problem);
                    if(group==null||group.nodeIds.isEmpty()||recipe==null||!recipe.recipeKey.equals(group.recipeKey)
                            ||!pendingReviewNodeId.isEmpty()&&(owner!=group||reviewNode==null||SerialRouteGraph.node(serialRoute,reviewId)==null)){
                        closeCompactGraphDetail();
                        throw new IllegalStateException("问题配方或绑定已变化，请从配方列表重新核对");
                    }
                    if(pendingBindingReport!=null&&!pendingBindingReport.matchesRoute(editingIssue,serialTreeScope,serialRoute)){
                        throw new IllegalStateException("原任务节点配置已变化，请重新检查");
                    }
                    selectSerialRecipeNode(problem);
                }
                if(SerialRouteGraph.node(serialRoute,reviewId)!=null){
                    SerialRecipeConfiguration.Group reviewGroup=owner;
                    if(reviewGroup!=null){serialRecipeId=reviewGroup.recipeNodeId;serialRecipePicker=false;}
                    selectGraphNodeNow(LogisticsConfigurationGraph.from(bindings).withSerialOperations(serialRoute).node(reviewId));
                    if(reviewNode!=null&&reviewNode.kind==SerialRoute.Kind.ITEM_INPUT&&reviewNode.item!=null){
                        // 多物品槽共用一个输入端详情。定位仍保留本次失败的实际成员槽。
                        reviewedInputSlot=reviewNode;
                    }
                    if(pendingBindingReport!=null){
                        BindingScan.Issue issue=pendingBindingReport.issues.get(editingIssue);
                        if(serialDraft==null||!issue.nodeId.equals(serialDraft.id)||issue.recipeId!=serialRecipeId){
                            throw new IllegalStateException("原绑定节点已变化，请重新检查");
                        }
                        if(issue.implicit){
                            catalystDraft=CatalystEditorDraft.implicit(serialRoute,bindings.plan,issue.nodeId);
                            serialDraft=new SerialRoute.Node(issue.nodeId,SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
                        }
                        editingReport=pendingBindingReport;
                    }
                }else if(problem==null){
                    closeCompactGraphDetail();
                    if(bookmark!=null&&SerialRouteGraph.node(serialRoute,bookmark.selected)!=null){graphSelected=bookmark.selected;}
                }
                if(problem==null&&bookmark!=null&&graphLayout!=null&&bookmark.layout!=null){graphLayout.retainViewport(bookmark.layout);}
            }catch(Exception error){graphFailure="无法读取操作配置："+rootMessage(error);graphFailureScroll=0;}
            finally{
                if(pendingBindingReport!=null&&editingReport==null){host.dismissBindings(pendingBindingReport);}
                pendingBindingReport=null;serialLoading=null;pendingReviewNodeId="";pendingReviewRecipeId=null;
            }
        }
        if(!serialLoadAttempted&&restoring==null&&bindingSaving==null&&saving==null&&graphCurrent()){
            StationBindings captured=bindings;
            try{serialLoading=host.openSerialConfiguration(captured.plan,captured.worldKey,captured.playerUuid,captured.dimension,
                    serialTreeScope,serialLegacyEligible);}
            catch(java.util.concurrent.RejectedExecutionException busy){return;}
            serialLoadAttempted=true;
        }
    }
    private boolean saveSerialRoute(SerialRoute next){
        if(next==null||serialConflict||!graphIoIdle()||serialRoute==null||!bindingContext(host.snapshot())){serialSavingOrder=false;return false;}
        ExecutionPlan plan=bindings.plan;
        serialFailedSubmission=next;serialSaveFailure="";
        try{
            if(serialTreeScope==null||!serialTreeScope.equals(NeiSupplyCatalog.treeScope(tree.screen()))){
                throw new IllegalStateException("书签页组已变化，请从原树重新进入配置");
            }
            Map<String,Object> samples=new LinkedHashMap<>();
            boolean catalystOnly=!serialSavingOrder&&serialDeleteBaseRoute==null&&serialDraft!=null&&serialDraft.kind.catalyst();
            int editedRecipe=serialSavingOrder||serialDeleteBaseRoute!=null||serialReceiverDetail||serialDraft==null?-1:serialRecipeId;
            // 原生关窗和世界点选的回执不能单凭书签组相同就提交。
            if((catalystOnly||defaultPick!=null)&&!ensureCurrentTree()){
                throw new IllegalStateException("合成树已变化或不可用，请重新进入配置");
            }
            if(editingReport!=null){
                BindingScan.Issue row=editingReport.issues.get(editingIssue);
                if(editedRecipe!=row.recipeId||serialDraft==null||!row.nodeId.equals(serialDraft.id)){
                    host.dismissBindings(editingReport);editingReport=null;
                }
            }
            boolean implicit=catalystOnly&&catalystDraft!=null&&catalystDraft.isImplicit();
            if(implicit&&editingReport==null){throw new IllegalStateException("旧模具修复入口已失效");}
            if(catalystOnly&&!implicit){
                editedRecipe=CatalystEditorDraft.submittedRecipe(next,serialDraft.id,editedRecipe);
            }
            SerialRecipeCapacity cursor=SerialRecipeCapacity.forEdit(plan,catalystOnly?next:serialRoute,next,editedRecipe,
                    serialCapacityRebind&&editedRecipe>=0&&!catalystOnly?serialDraft:null,workbenchChoices);
            if(implicit){cursor.repairImplicit(serialRoute);}
            else if(editingReport!=null){cursor.repairOnly(serialRoute);}
            for(Map.Entry<String,Boolean> sample:cursor.sampleRequirements().entrySet()){
                String identity=sample.getKey();
                if(sample.getValue()){addSerialCapacitySample(samples,identity);continue;}
                Object alternative=SerialRecipeCapacity.alternativeSample(identity);
                if(alternative==null){
                    Object treeSample=NeiPlanAdapter.configurationSample(tree.screen(),identity);
                    if(treeSample!=null&&!NeiPlanAdapter.configurationSampleHasContainer(treeSample)){
                        alternative=NeiPlanAdapter.copySingleStack(treeSample);
                    }
                }
                if(alternative!=null){samples.put(identity,alternative);}
            }
            serialSaving=host.saveSerialRecipeRoute(plan,cursor,samples,editedRecipe,catalystOnly,serialTreeScope);
            serialSavingRoute=next;
            serialSubmittedDraft=serialDraft;serialSubmittedAmount=serialAmountText;
            serialSaveError="";notice="正在保存…";
        }catch(ReflectiveOperationException|RuntimeException busy){
            serialFailedRoute=next;serialSaveError="未保存："+rootMessage(busy)+"；可重试保存";notice=serialSaveError;
        }
        return true;
    }
    private void saveSerialNode(SerialRoute next){
        saveSerialNode(next,"route");
    }
    private void saveSerialNode(SerialRoute next,String destination){
        if(next.recipes!=null){
            if(serialDraft==null){throw new IllegalStateException("没有可保存的节点");}
            boolean catalystOnly=serialDraft.kind.catalyst();
            boolean circuit=serialDraft.kind.circuit();
            // 只登记当前编辑的节点及本次展开的输入槽，旧路线里未分组的步骤不属于这次选择。
            List<SerialRoute.Node> edited=serialDraft.kind==SerialRoute.Kind.ITEM_INPUT&&pendingInputs!=null
                    ?pendingInputs.nodes():Collections.singletonList(serialDraft);
            List<String> added=new ArrayList<>();
            for(SerialRoute.Node node:edited){
                SerialRecipeConfiguration.Group owner=next.recipes.groupFor(node.id);
                if(owner==null){added.add(node.id);}
                else if(owner.recipeNodeId!=serialRecipeId){throw new IllegalArgumentException("步骤已属于其它配方");}
            }
            boolean retainOutputs=catalystOnly||circuit&&next.recipes.group(serialRecipeId)!=null;
            next=SerialRecipeEditor.associate(bindings.plan,next,serialRecipeId,added,retainOutputs?Collections.emptyMap():treeMachineOutputs);
            if(!catalystOnly&&!circuit){next=SerialRecipeConfiguration.normalize(bindings.plan,next,serialRecipeId);}
            if(!catalystOnly&&serialCapacityRebind){
                SerialRoute.Node previous=serialDraft.kind.collection()?SerialRouteGraph.node(serialRoute,graphSelected):null;
                next=SerialRecipeEditor.rebind(next,serialRecipeId,serialDraft,previous);
            }
        }
        // 文件队列拒绝后仍允许从原草稿重试，并继续玩家刚才选择的去向。
        if(saveSerialRoute(next)){
            if(serialAfterSave.isEmpty()||"collection".equals(destination)){serialAfterSave=destination;}
            if(serialSaving==null){graphDetail=true;}
        }else{
            graphDetail=true;
            if(!serialConflict){serialSaveError="未保存：配置上下文已变化或正在读写，请核对后重试";}
            notice=serialSaveError;
        }
    }
    private void saveSerialOrder(){
        if(serialOrderDraft==null){return;}
        SerialRoute next=SerialEditorDraft.orderOnto(serialRoute,serialOrderDraft);
        serialSavingOrder=true;
        saveSerialRoute(next);
    }
    private void addSerialOperation(SerialRoute.Kind kind)throws Exception {
        if(serialRoute==null){notice="操作配置不可用，请重新打开配置图";return;}
        if(serialRecipeId<0){serialRecipePicker=true;return;}
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(bindings.plan,serialRecipeId);
        if(SerialRecipeEditor.linked(bindings.plan,serialRoute,recipe,workbenchChoices)){
            graphFailure="请先返回配方列表，解除本材料的任务链接";graphFailureScroll=0;return;
        }
        if(kind.catalyst()&&!CatalystEditorDraft.supports(recipe)){
            graphFailure="当前 NEI 配方没有可绑定的实体催化剂";graphFailureScroll=0;return;
        }
        cancelGraphDraft();treeFlow.select();
        try{
            String id=java.util.UUID.randomUUID().toString();
            SerialRoute.Node node;
            if(kind.collection()){node=SerialRoute.Node.collection(id,new SerialRoute.CollectionOutput(Collections.emptyList(),Collections.emptyList(),Collections.emptyList()));}
            else if(kind.craft()){node=SerialRoute.Node.craft(id,serialRecipeId,1,null);}
            else if(kind.circuit()){
                node=new SerialRoute.Node(id,kind,null,treeCircuitDefaults.getOrDefault(serialRecipeId,-1),null,null);
            }else{node=new SerialRoute.Node(id,kind,null,0,null,null);}
            serialDraft=node;graphSelected=SerialRouteGraph.PREFIX+node.id;graphDetail=true;
            if(kind.catalyst()){
                catalystDraft=new CatalystEditorDraft(serialRoute,bindings.plan,node.id);
                catalystDraft.chooseRecipe(recipe);
            }
            serialAmountText=serialQuantityText(node);serialCursor=serialAmountText.length();
            serialCandidateRecipeId=serialRecipeId;
            serialCandidates=SerialRecipeEditor.candidateIdentities(bindings.plan,serialCandidateRecipeId,kind,treeMachineOutputs);notice="新节点未保存";
            if(kind.collection()||kind==SerialRoute.Kind.FLUID_INPUT||kind==SerialRoute.Kind.ITEM_OUTPUT||kind==SerialRoute.Kind.FLUID_OUTPUT){
                openSerialSamples(node);
            }else if(directItemInput(kind,recipe)){
                startSerialPick();
            }else if(kind.catalyst()||kind.craft()&&graphCraftRecipe(serialRecipeId)
                    ||kind.circuit()&&node.amount>=0&&node.amount<=SerialRoute.MAX_CIRCUIT_SETTING){
                startSerialPick();
                defaultPick=node;
            }
        }catch(IllegalArgumentException limit){graphFailure=rootMessage(limit);graphFailureScroll=0;}
    }
    private static boolean directItemInput(SerialRoute.Kind kind,ExecutionPlan.Node recipe){
        return kind==SerialRoute.Kind.ITEM_INPUT&&recipe!=null&&!recipe.inputsPerRun.isEmpty();
    }
    private void serialReceiverControls(List<String> lines,List<ConfigurationGraphPanel.Control> controls,boolean idle){
        lines.add("成品存放");
        boolean usable=idle&&serialRoute!=null;
        TaskConfiguration.Endpoint receiver=serialRoute==null?null:serialRoute.receiver;
        if(receiver!=null){lines.add(endpointLabel(receiver)+" · "+serialSideLabel(receiver.side));}
        if(serialSlots!=null){
            appendSerialFaces(controls,idle);
            List<Integer> available=serialSlots.inventorySides.getOrDefault(serialSide,Collections.emptyList());
            lines.add("使用这一面可存放的 "+available.size()+" 个槽位");
            controls.add(new ConfigurationGraphPanel.Control(SERIAL_DONE,"完成",usable&&!available.isEmpty()).disabledReason(usable?"该面没有可存放槽位":""));
        }
        controls.add(new ConfigurationGraphPanel.Control(SERIAL_PICK,receiver==null?"选择存放容器":"更换存放容器",usable));
        controls.add(new ConfigurationGraphPanel.Control(SERIAL_CANCEL,"返回配置图",idle));
    }
    private void serialReceiverAction(int id)throws Exception {
        if(id==SERIAL_CANCEL){closeCompactGraphDetail();}
        else if(id==SERIAL_PICK){startSerialPick();}
        else if(serialSlots!=null&&id>=SERIAL_SIDE_START&&id<SERIAL_SIDE_START+7){
            serialSide=id-SERIAL_SIDE_START-1;graphDetailScroll=0;
        }else if(serialSlots!=null&&id==SERIAL_DONE){
            List<Integer> available=serialSlots.inventorySides.getOrDefault(serialSide,Collections.emptyList());
            if(available.isEmpty()){return;}
            TaskConfiguration.Endpoint any=SerialRouteGraph.itemSlot(serialSlots,available.get(0),serialSide);
            if(any==null){return;}
            TaskConfiguration.Endpoint anchor=any.inventorySlot(any.inventorySlots,0,any.side);
            try{
                saveSerialRoute(serialRoute.withReceiver(anchor,available));serialSlots=null;graphDetailScroll=0;
            }catch(IllegalArgumentException invalid){notice="存放容器未保存："+rootMessage(invalid);}
        }
    }
    private void returnCollectionEditor(){
        serialDraft=serialCollectionRoot;
        serialCollectionRoot=null;
        serialResources=false;serialSlots=null;serialItemCatalog=null;serialAmountText="";serialCursor=0;
        serialSamples=null;clearRemoteSlots();
        serialAmountFocused=false;serialPickBaseline=null;serialSaveError="";graphDetailScroll=0;
    }
    private void completeSerialPosition(TaskConfiguration.Endpoint item,GenericFluidPort.Address fluid)throws Exception {
        serialPickBaseline=null;serialEndpointNeedsReview=false;serialCapacityRebind=true;
        if(serialCollectionRoot!=null){completeCollectionPosition(item,fluid);return;}
        SerialRoute.Node operation=serialDraft;
        serialDraft=new SerialRoute.Node(operation.id,operation.kind,operation.identity,operation.amount,item,fluid);
        serialAction(SERIAL_DONE);
    }
    private void completeCollectionPosition(TaskConfiguration.Endpoint item,org.betterautosteve.inventory.GenericFluidPort.Address fluid)throws Exception {
        if(serialCollectionRoot==null){return;}
        if(fluid!=null&&!SerialCollectionEditor.containsPosition(serialCollectionRoot,null,fluid)
                &&serialCollectionRoot.collection.fluidPorts.stream().anyMatch(at->at.physicalOwnerId().equals(fluid.physicalOwnerId()))){
            continueCollectionPick();
            notice="该方块已绑定其他访问面，未追加端口。Esc 返回编辑后可移除原位置";
            return;
        }
        try{
            serialCollectionRoot=SerialCollectionEditor.togglePosition(serialCollectionRoot,item,fluid);
        }catch(IllegalArgumentException invalid){
            returnCollectionEditor();serialSaveError=rootMessage(invalid);return;
        }
        continueCollectionPick();
    }
    private void continueCollectionPick()throws Exception {
        // 保持本轮点选类型，直到玩家在世界按 Esc。下一台不能继承上一台的临时绑定。
        SerialRoute.Node operation=serialDraft;
        serialDraft=new SerialRoute.Node(operation.id,operation.kind,operation.identity,0,null,null);
        graphReturnTicks=0;
        startSerialPick();
    }
    private int serialStepNumber(){
        SerialRoute.Node shown=serialCollectionRoot==null?serialDraft:serialCollectionRoot;
        return serialDisplayRoute().nodes.indexOf(shown)+1;
    }
    private void collectionControls(List<String> lines,Map<Integer,String> icons,List<ConfigurationGraphPanel.Control> controls,boolean idle,String problem){
        SerialRoute.Node operation=serialDraft;
        SerialRoute.CollectionOutput group=operation.collection;
        SerialRoute shown=serialDisplayRoute();int position=shown==null?-1:shown.nodes.indexOf(operation);
        lines.add("第"+(position+1)+"/"+(shown==null?0:shown.nodes.size())+"步 · 共用收货");
        int resourceHeading=lines.size();
        lines.add("资源与数量");
        controls.add(new ConfigurationGraphPanel.Control(COLLECT_RESOURCES,"选择资源",idle).onLine(resourceHeading));
        if(group.resources.isEmpty()){lines.add("待添加收货资源");}
        for(int i=0;i<group.resources.size();i++){
            SerialRoute.Resource resource=group.resources.get(i);
            String name=resource.fluid?fluidLabel(resource.identity):itemLabel(resource.identity);
            icons.put(lines.size(),resource.identity);lines.add((resource.fluid?"流体 ":"物品 ")+name);
            lines.add(serialAutomaticQuantity(new SerialRoute.Node(operation.id,resource.fluid?SerialRoute.Kind.FLUID_OUTPUT:SerialRoute.Kind.ITEM_OUTPUT,
                    resource.identity,resource.amount,null,null)));
            controls.add(new ConfigurationGraphPanel.Control(COLLECT_DELETE_RESOURCE+i,"移除",idle).onLine(lines.size()-2));
        }
        int endpointHeading=lines.size();
        lines.add("绑定位置");
        boolean canBind=idle&&group.itemSlots.size()+group.fluidPorts.size()<64;
        controls.add(new ConfigurationGraphPanel.Control(COLLECT_SLOT,"添加物品槽位",canBind).disabledReason(idle?"最多绑定 64 个位置":"").onLine(endpointHeading));
        boolean hasFluid=group.resources.stream().anyMatch(row->row.fluid);
        controls.add(new ConfigurationGraphPanel.Control(COLLECT_PORT,"添加流体端口",canBind&&hasFluid)
                .disabledReason(!idle?"":!hasFluid?"请先选择流体资源":"最多绑定 64 个位置").onLine(endpointHeading));
        if(group.itemSlots.isEmpty()&&group.fluidPorts.isEmpty()){lines.add("待绑定收货位置");}
        for(int i=0;i<group.itemSlots.size();i++){
            TaskConfiguration.Endpoint slot=group.itemSlots.get(i);
            lines.add("物品槽位："+endpointLabel(slot)+" · 槽 "+slot.slot);
            controls.add(new ConfigurationGraphPanel.Control(COLLECT_DELETE_SLOT+i,"移除",idle).onLine(lines.size()-1));
        }
        for(int i=0;i<group.fluidPorts.size();i++){
            org.betterautosteve.inventory.GenericFluidPort.Address address=group.fluidPorts.get(i);
            lines.add("流体端口："+address.x+" / "+address.y+" / "+address.z+" · "+serialSideLabel(address.side));
            controls.add(new ConfigurationGraphPanel.Control(COLLECT_DELETE_PORT+i,"移除",idle).onLine(lines.size()-1));
        }
        if(serialDirty()&&problem.isEmpty()||!serialSaveError.isEmpty()||serialSaving!=null){
            nodeSaveControls(controls,idle,idle&&!serialConflict&&problem.isEmpty());
        }else{controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_CANCEL,"取消编辑",idle));}
    }
    private void nodeSaveControls(List<ConfigurationGraphPanel.Control> controls,boolean idle,boolean savable){
        controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_CANCEL,"取消编辑",idle));
        controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_DONE,serialSaving!=null?"正在保存…":serialSaveError.isEmpty()?"保存节点":"重试保存",savable));
    }
    private void selectionControls(List<ConfigurationGraphPanel.Control> controls,boolean idle,String problem){
        controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_CANCEL,"返回",idle));
        if(!serialSaveError.isEmpty()&&!serialConflict&&problem.isEmpty()){
            controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_DONE,"重试保存",idle));
        }
    }
    private void beginCollectionPosition(int id)throws Exception {
        SerialRoute.CollectionOutput group=serialDraft.collection;
        if(group.itemSlots.size()+group.fluidPorts.size()>=64){serialSaveError="最多绑定 64 个位置，请先移除一个位置";return;}
        String fluid=id==COLLECT_PORT?group.resources.stream().filter(row->row.fluid).map(row->row.identity).findFirst().orElse(null):null;
        if(id==COLLECT_PORT&&fluid==null){serialSaveError="请先选择流体资源";return;}
        serialCollectionRoot=serialDraft;
        serialDraft=new SerialRoute.Node(serialDraft.id,id==COLLECT_PORT?SerialRoute.Kind.FLUID_OUTPUT:SerialRoute.Kind.ITEM_OUTPUT,fluid,0,null,null);
        startSerialPick();
    }
    private void collectNextPosition()throws Exception {
        SerialRoute.CollectionOutput group=serialDraft.collection;
        if(group.itemSlots.isEmpty()&&group.resources.stream().anyMatch(row->!row.fluid)){beginCollectionPosition(COLLECT_SLOT);}
        else if(group.fluidPorts.isEmpty()&&group.resources.stream().anyMatch(row->row.fluid)){beginCollectionPosition(COLLECT_PORT);}
        else{finishCollectionSelection();}
    }
    private void finishCollectionSelection(){
        if(!serialDraft.ready()){
            notice=serialNodeSaveProblem();return;
        }
        SerialRoute.Node saved=SerialRouteGraph.node(serialRoute,graphSelected);
        if(saved!=null&&SerialCollectionEditor.same(saved.collection,serialDraft.collection)){
            serialCapacityRebind=false;notice="收货配置未更改";return;
        }
        saveCollectionNode("collection");
    }
    private void saveCollectionNode(String destination){
        if(rejectIncompleteSerialNode()){return;}
        try{saveSerialNode(SerialRouteGraph.replace(serialRoute,SerialRouteGraph.node(serialRoute,graphSelected),serialDraft),destination);}
        catch(IllegalArgumentException|IllegalStateException invalid){serialSaveError="未保存："+rootMessage(invalid);}
    }
    private void collectionAction(int id)throws Exception {
        SerialRoute.Node operation=serialDraft;SerialRoute.CollectionOutput group=operation.collection;
        if(id==SERIAL_CANCEL){requestSerialDestination("route");return;}
        if(serialConflict||!graphIoIdle()){return;}
        if(id==COLLECT_RESOURCES){openSerialSamples(operation);return;}
        if(id==COLLECT_SLOT||id==COLLECT_PORT){beginCollectionPosition(id);return;}
        if(id>=COLLECT_DELETE_RESOURCE&&id<COLLECT_DELETE_RESOURCE+group.resources.size()){serialDraft=SerialCollectionEditor.resource(operation,id-COLLECT_DELETE_RESOURCE,null);}
        else if(id>=COLLECT_DELETE_SLOT&&id<COLLECT_DELETE_SLOT+group.itemSlots.size()){serialDraft=SerialCollectionEditor.removePosition(operation,false,id-COLLECT_DELETE_SLOT);}
        else if(id>=COLLECT_DELETE_PORT&&id<COLLECT_DELETE_PORT+group.fluidPorts.size()){serialDraft=SerialCollectionEditor.removePosition(operation,true,id-COLLECT_DELETE_PORT);}
        if(id!=SERIAL_DONE){serialSaveError="";return;}
        saveCollectionNode("route");
    }
    private void appendSerialFaces(List<ConfigurationGraphPanel.Control> controls,boolean idle){
        for(Integer side:serialSlots.inventorySides.keySet()){
            controls.add(new ConfigurationGraphPanel.Control(SERIAL_SIDE_START+side+1,serialSideLabel(side),idle&&side!=serialSide).disabledReason(idle?"当前已选访问面":""));
        }
    }
    private void serialControls(List<String> lines,Map<Integer,String> icons,List<ConfigurationGraphPanel.Control> controls,boolean idle,String problem){
        idle=idle&&serialOrderDraft==null;
        SerialRoute.Node operation=serialDraft;
        if(!operation.kind.craft()){
            idle=idle&&!serialConflict;
        }
        if(operation.kind.collection()){collectionControls(lines,icons,controls,idle,problem);return;}
        boolean fluid=operation.kind.fluid();
        SerialRoute shown=serialDisplayRoute();
        lines.add("第"+serialStepNumber()+"/"+shown.nodes.size()+"步 · "+(serialCollectionRoot==null?ConfigurationGraphPanel.kind(LogisticsConfigurationGraph.Kind.valueOf(operation.kind.name())):"共用收货"));
        if(serialOrderDraft!=null){lines.add(serialFailedOrder?"顺序保存失败，请重试后再编辑节点":"正在保存顺序，请等待结果");}
        boolean savable=idle&&!serialConflict&&problem.isEmpty();
        if(operation.kind==SerialRoute.Kind.ITEM_INPUT){
            ConfigurationGraphPanel.NodeVisual machine=graphNodeVisuals==null?null:graphNodeVisuals.get(graphSelected);
            if(reviewedInputSlot!=null){
                TaskConfiguration.Endpoint failed=reviewedInputSlot.item;
                String resource=reviewedInputSlot.identity==null?"":" · "+itemLabel(reviewedInputSlot.identity);
                lines.add("出错输入槽 "+failed.slot+" · "+endpointLabel(failed)+resource);
            }
            if(operation.item==null){lines.add("尚未绑定机器");}
            else{
                if(machine!=null){icons.put(lines.size(),graphSelected);}
                lines.add(machine==null?endpointLabel(operation.item):machine.displayName);
                for(Map.Entry<String,Long> entry:inputTotals(operation).entrySet()){
                    icons.put(lines.size(),entry.getKey());
                    lines.add(itemLabel(entry.getKey())+" ×"+entry.getValue()+" 件");
                    lines.add(serialAutomaticQuantity(new SerialRoute.Node(operation.id,operation.kind,entry.getKey(),entry.getValue(),operation.item,null)));
                }
            }
            controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_PICK,"绑定输入端",idle&&!serialConflict).disabledReason(serialConflict?"请先核对保存结果":""));
            if(pendingInputs!=null&&!serialSaveError.isEmpty()&&!serialConflict){
                controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_DONE,"重试保存",idle));
            }
            return;
        }
        if(operation.kind.catalyst()){
            catalystControls(lines,icons,controls,idle,problem);
            return;
        }
        if(operation.kind.craft()){
            craftControls(lines,icons,controls,idle,savable);
            return;
        }
        if(operation.kind.circuit()){
            int amountLine=lines.size();
            lines.add("电路编号 (0 至 "+SerialRoute.MAX_CIRCUIT_SETTING+")");
            controls.add(new ConfigurationGraphPanel.Control(SERIAL_AMOUNT,
                    serialFieldText(),idle,true).onLine(amountLine));
            int endpointLine=lines.size();
            lines.add("功能方块 · "+(operation.item==null?"待选择":endpointLabel(operation.item)));
            controls.add(new ConfigurationGraphPanel.Control(SERIAL_PICK,operation.item==null?"选择功能方块":"更换功能方块",idle).onLine(endpointLine));
            nodeSaveControls(controls,idle,savable);
            return;
        }
        int resourceLine=lines.size();
        if(operation.identity!=null){icons.put(resourceLine,operation.identity);}
        lines.add(operation.identity==null?"资源 · 待选择":"资源 · "+(fluid?fluidLabel(operation.identity):itemLabel(operation.identity)));
        int amountLine=lines.size();
        lines.add(serialAutomaticQuantity(operation));
        int endpointLine=lines.size();
        String endpoint="待选择";
        if(operation.item!=null){
            ConfigurationGraphPanel.NodeVisual visual=graphNodeVisuals==null?null:graphNodeVisuals.get(graphSelected);
            endpoint=(visual==null?"":visual.displayName+" · ")+endpointLabel(operation.item)+" · 槽 "+operation.item.slot;
        }
        if(operation.fluid!=null){
            endpoint="维度 "+operation.fluid.dimension+" · "+operation.fluid.x+" / "+operation.fluid.y+" / "+operation.fluid.z
                    +" · "+serialSideLabel(operation.fluid.side);
        }
        lines.add("绑定位置 · "+(serialEndpointNeedsReview?"待重新核验 · ":"")+endpoint);
        if(serialSlots!=null){
            appendSerialFaces(controls,idle);
            List<Integer> available=serialSlots.inventorySides.getOrDefault(serialSide,Collections.emptyList());
            int start=serialSlotPage*SERIAL_PAGE_SIZE;
            for(int i=start;i<Math.min(start+SERIAL_PAGE_SIZE,available.size());i++){
                controls.add(new ConfigurationGraphPanel.Control(SERIAL_SLOT_START+i-start,"槽 "+available.get(i),idle));
            }
            if(start>0){controls.add(new ConfigurationGraphPanel.Control(SERIAL_SLOT_PREVIOUS,"上一页槽位",idle));}
            if(start+SERIAL_PAGE_SIZE<available.size()){controls.add(new ConfigurationGraphPanel.Control(SERIAL_SLOT_NEXT,"下一页槽位",idle));}
            controls.add(new ConfigurationGraphPanel.Control(SERIAL_PICK,"重新选择容器",idle));
        }else if(serialItemCatalog!=null){
            lines.add("搜索 "+(serialItemCatalog.query().isEmpty()?(fluid?"输入流体名称":"输入物品名称"):serialItemCatalog.query()+"▏"));
            try{
                serialItemCatalog.scan();
                for(int cell=0;cell<8;cell++){
                    NativeOutputItemPicker.Entry entry=serialItemCatalog.row(cell);
                    if(entry==null){break;}
                    controls.add(new ConfigurationGraphPanel.Control(SERIAL_RESOURCE_START+cell,entry.name,idle,
                            fluid?(String)entry.stack:null,fluid?null:entry.stack));
                }
                if(!serialItemCatalog.complete()){lines.add("搜索中…");}
                if(serialItemCatalog.page()>0){controls.add(new ConfigurationGraphPanel.Control(SERIAL_PREVIOUS,"上一页",idle));}
                if(serialItemCatalog.page()+1<serialItemCatalog.pages()){controls.add(new ConfigurationGraphPanel.Control(SERIAL_NEXT,"下一页",idle));}
            }catch(ReflectiveOperationException|RuntimeException|LinkageError changed){lines.add("资源列表暂不可用，请返回后重试");}
        }else if(serialResources){
            int start=serialResourcePage*SERIAL_PAGE_SIZE;
            for(int i=start;i<Math.min(start+SERIAL_PAGE_SIZE,serialCandidates.size());i++){
                String identity=serialCandidates.get(i);
                controls.add(new ConfigurationGraphPanel.Control(SERIAL_RESOURCE_START+i-start,fluid?fluidLabel(identity):itemLabel(identity),idle,identity));
            }
            if(serialCandidates.isEmpty()){lines.add("当前合成树没有此类资源");}
            if(start>0){controls.add(new ConfigurationGraphPanel.Control(SERIAL_PREVIOUS,"上一页资源",idle));}
            if(start+SERIAL_PAGE_SIZE<serialCandidates.size()){controls.add(new ConfigurationGraphPanel.Control(SERIAL_NEXT,"下一页资源",idle));}
        }else{
            controls.add(new ConfigurationGraphPanel.Control(SERIAL_RESOURCES,operation.identity==null?"选择资源":"更换资源",idle).onLine(resourceLine));
            if(!fluid&&operation.item!=null){controls.add(new ConfigurationGraphPanel.Control(RESELECT_SLOT,"重新选槽",idle).onLine(endpointLine));}
            controls.add(new ConfigurationGraphPanel.Control(SERIAL_PICK,
                    operation.item==null&&operation.fluid==null?"选择方块":"更换方块",idle&&(!fluid||operation.identity!=null)).disabledReason(idle?"请先选择流体":"").onLine(endpointLine));
            if(!operation.kind.input()){lines.add("按同批完整配方次数精确收货，收齐才进入下一步");}
            if(fluid){lines.add(operation.identity==null?"先选流体，才能核验接口":"访问面自动核验");}
            selectionControls(controls,idle,problem);
            return;
        }
        controls.add(new ConfigurationGraphPanel.Control(SERIAL_CANCEL,serialItemCatalog!=null?"返回树候选":
                serialResources||serialSlots!=null?"返回操作":"取消编辑",idle));
    }
    private static String serialSideLabel(int side){
        return side<0?"库存接口":new String[]{"底面","顶面","北面","南面","西面","东面"}[side];
    }
    private String serialFieldText(){
        int cursor=Math.max(0,Math.min(serialAmountText.length(),serialCursor));
        return serialAmountFocused?serialAmountText.substring(0,cursor)+"▏"+serialAmountText.substring(cursor):serialAmountText;
    }
    private void craftControls(List<String> lines,Map<Integer,String> icons,List<ConfigurationGraphPanel.Control> controls,
            boolean idle,boolean savable){
        if(serialResources){
            lines.add("选择当前 NEI 合成树中的工作台配方");
            int start=serialResourcePage*SERIAL_PAGE_SIZE;
            for(int i=start;i<Math.min(start+SERIAL_PAGE_SIZE,serialCraftSteps.size());i++){
                ExecutionPlan.Step step=serialCraftSteps.get(i);
                String label="树节点 "+(step.node.id+1)+" · "+itemLabel(step.node.output)+" · "+step.runs+" 次";
                controls.add(new ConfigurationGraphPanel.Control(SERIAL_RESOURCE_START+i-start,label,idle,step.node.output));
            }
            if(serialCraftSteps.isEmpty()){lines.add("当前树没有可绑定的工作台配方");}
            if(start>0){controls.add(new ConfigurationGraphPanel.Control(SERIAL_PREVIOUS,"上一页配方",idle));}
            if(start+SERIAL_PAGE_SIZE<serialCraftSteps.size()){controls.add(new ConfigurationGraphPanel.Control(SERIAL_NEXT,"下一页配方",idle));}
            controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_CANCEL,"返回节点",idle));
            return;
        }
        ExecutionPlan.Step recipe=SerialRouteGraph.craftStep(bindings.plan,serialDraft.craftRecipeNodeId());
        int recipeLine=lines.size();
        if(recipe!=null){icons.put(recipeLine,recipe.node.output);}
        lines.add(recipe==null?"配方 · 待绑定":"配方 · "+itemLabel(recipe.node.output)+"（树节点 "+(recipe.node.id+1)+"）");
        int workbenchLine=lines.size();
        lines.add("工作台 · "+(serialDraft.item==null?"待绑定":endpointLabel(serialDraft.item)));
        controls.add(new ConfigurationGraphPanel.Control(SERIAL_PICK,"绑定工作台",idle).onLine(workbenchLine));
        int amountLine=lines.size();
        lines.add(recipe==null?"次数按所选配方自动计算":bindings.plan.configurationOnly?"本树配方次数待核验":
                "本树合成 "+serialPreviewRuns().getOrDefault(recipe.node.id,0L)+" 次 · 每配方 1 次");
        controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_CANCEL,"取消编辑",idle));
        controls.add(ConfigurationGraphPanel.Control.footer(SERIAL_DONE,serialSaving!=null?"正在保存…":serialSaveError.isEmpty()?"保存节点":"重试保存",savable));
    }
    private void craftAction(int id)throws Exception {
        if(id==SERIAL_RESOURCES&&serialRoute!=null&&serialRoute.recipes!=null){return;}
        if(id!=SERIAL_AMOUNT){serialAmountFocused=false;}
        if(serialResources&&id!=SERIAL_DONE){
            int pageStart=serialResourcePage*SERIAL_PAGE_SIZE;
            int offset=id-SERIAL_RESOURCE_START;
            if(id==SERIAL_CANCEL){
                serialResources=false;serialCraftSteps=Collections.emptyList();
            }else if(id==SERIAL_PREVIOUS&&serialResourcePage>0){serialResourcePage--;}
            else if(id==SERIAL_NEXT&&pageStart+SERIAL_PAGE_SIZE<serialCraftSteps.size()){serialResourcePage++;}
            else if(offset>=0&&offset<SERIAL_PAGE_SIZE&&pageStart+offset<serialCraftSteps.size()){
                bindCraftRecipe(serialCraftSteps.get(pageStart+offset));
            }
            graphDetailScroll=0;
            return;
        }
        if(id==SERIAL_RESOURCES){
            serialCraftSteps=SerialRouteGraph.craftSteps(bindings.plan,workbenchChoices);
            serialResources=true;serialResourcePage=0;graphDetailScroll=0;
        }else if(id==SERIAL_PICK){startSerialPick();}
        else if(id==SERIAL_AMOUNT){return;}
        else if(id==SERIAL_CANCEL){cancelSerialNode();}
        else if(id==SERIAL_DONE&&!rejectIncompleteSerialNode()){
            try{
                SerialRoute.Node next=SerialRoute.Node.craft(serialDraft.id,serialDraft.craftRecipeNodeId(),Long.parseLong(serialAmountText),serialDraft.item);
                saveSerialNode(SerialRouteGraph.replace(serialRoute,SerialRouteGraph.node(serialRoute,graphSelected),next));
            }catch(IllegalArgumentException invalid){serialSaveError="未保存："+rootMessage(invalid);}
        }
    }
    private void bindCraftRecipe(ExecutionPlan.Step recipe){
        serialDraft=SerialRoute.Node.craft(serialDraft.id,recipe.node.id,1,serialDraft.item);
        serialAmountText="1";serialCursor=1;
        serialResources=false;serialCraftSteps=Collections.emptyList();serialSaveError="";
        notice="配方已绑定，节点未保存";
    }
    private void catalystControls(List<String> lines,Map<Integer,String> icons,List<ConfigurationGraphPanel.Control> controls,
            boolean idle,String problem){
        CatalystEditorDraft edit=catalystDraft;
        if(edit.recipe!=null){
            boolean fluid=edit.recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
            if(!fluid){icons.put(lines.size(),edit.recipe.output);}
            lines.add((fluid?fluidLabel(edit.recipe.output):itemLabel(edit.recipe.output))+" · 树节点 "+(edit.recipe.id+1));
        }
        int machineLine=lines.size();
        TaskConfiguration.Endpoint machine=edit.machine();
        lines.add("机器 · "+(machine==null?"待选择":endpointLabel(machine)));
        controls.add(new ConfigurationGraphPanel.Control(SERIAL_PICK,machine==null?"选择机器并选槽":"重选机器和槽位",
                idle&&CatalystEditorDraft.supports(edit.recipe)).disabledReason(idle?"请先选择含催化剂的配方":"").onLine(machineLine));
        if(edit.recipe!=null){
            for(Map.Entry<String,Long> required:edit.recipe.catalysts.entrySet()){
                int row=lines.size();String identity=required.getKey();icons.put(row,identity);
                TaskConfiguration.Endpoint slot=edit.slots.get(identity);
                lines.add(itemLabel(identity)+" ×"+required.getValue()+(slot==null?" · 待选槽":" · 槽 "+slot.slot));
            }
        }
        nodeSaveControls(controls,idle,idle&&!serialConflict&&problem.isEmpty());
    }

    private void catalystAction(int id)throws Exception {
        CatalystEditorDraft edit=catalystDraft;
        if(id==SERIAL_PICK&&CatalystEditorDraft.supports(edit.recipe)){catalystSlotIdentity=null;startSerialPick();}
        else if(id==SERIAL_CANCEL){requestSerialDestination("route");}
        else if(id==SERIAL_DONE&&!rejectIncompleteSerialNode()){
            try{
                SerialRoute next=edit.apply(serialRoute,serialDraft);
                if(next!=serialRoute){
                    if(edit.isImplicit()){saveSerialRoute(next);}
                    else{saveSerialNode(next);}
                }
                else{
                    notice="催化剂绑定未更改";
                    serialDestination="route";
                    completeSerialDestination();
                }
            }
            catch(IllegalArgumentException|IllegalStateException invalid){serialSaveError="未保存："+rootMessage(invalid);}
        }
    }

    private void serialAction(int id)throws Exception {
        if(serialDraft!=null&&serialDraft.kind==SerialRoute.Kind.ITEM_INPUT){
            if(id==SERIAL_PICK){startSerialPick();}
            else if(id==SERIAL_DONE&&pendingInputs!=null){completeItemInputs(pendingInputs);}
            else if(id==SERIAL_CANCEL){requestSerialDestination("route");}
            return;
        }
        if(id==SERIAL_AMOUNT&&(serialDraft==null||!serialDraft.kind.circuit())){return;}
        if(id==SERIAL_CATALOG){return;}
        if(serialDraft!=null&&serialDraft.kind.catalyst()){
            catalystAction(id);
            return;
        }
        if(serialOrderDraft!=null){notice="先保存或取消排序，再编辑节点";return;}
        if(serialDraft!=null&&serialDraft.kind.collection()){collectionAction(id);return;}
        if(serialDraft!=null&&serialDraft.kind.craft()){craftAction(id);return;}
        if(serialCollectionRoot!=null&&id==SERIAL_CANCEL&&serialItemCatalog==null){requestSerialDestination("route");return;}
        SerialRoute.Node operation=serialDraft;
        if(id!=SERIAL_AMOUNT){serialAmountFocused=false;}
        if(serialItemCatalog!=null){
            if(id==SERIAL_CANCEL){serialItemCatalog=null;graphDetailScroll=0;}
            else if(id==SERIAL_PREVIOUS||id==SERIAL_NEXT){serialItemCatalog.page(serialItemCatalog.page()+(id==SERIAL_PREVIOUS?-1:1));graphDetailScroll=0;}
            else if(id>=SERIAL_RESOURCE_START&&id<SERIAL_RESOURCE_START+8){
                try{
                    String identity=serialItemCatalog.choose(id-SERIAL_RESOURCE_START);
                    if(identity!=null){chooseSerialResource(identity);serialItemCatalog=null;completeSerialResource();}
                }catch(ReflectiveOperationException|RuntimeException|LinkageError changed){notice="资源无法选择，请返回后重试";}
            }
            return;
        }
        if(id==SERIAL_CANCEL){
            if(operation.kind.circuit()){cancelSerialNode();}
            else{requestSerialDestination("route");}
        }else if(id==SERIAL_RESOURCES){
            openSerialSamples(operation);
        }
        else if(id==SERIAL_PREVIOUS||id==SERIAL_NEXT){serialResourcePage+=id==SERIAL_PREVIOUS?-1:1;graphDetailScroll=0;}
        else if(id==SERIAL_SLOT_PREVIOUS||id==SERIAL_SLOT_NEXT){serialSlotPage+=id==SERIAL_SLOT_PREVIOUS?-1:1;graphDetailScroll=0;}
        else if(id>=SERIAL_RESOURCE_START&&id<SERIAL_RESOURCE_START+SERIAL_PAGE_SIZE&&serialResources){
            String identity=serialCandidates.get(serialResourcePage*SERIAL_PAGE_SIZE+id-SERIAL_RESOURCE_START);
            SerialRouteGraph.Candidate candidate=SerialRecipeEditor.candidate(bindings.plan,serialCandidateRecipeId,
                    operation.kind,treeMachineOutputs,identity);
            if(candidate==null){notice="当前配方的资源数量无法核验，请返回重试";return;}
            chooseSerialResource(identity,candidate);
            completeSerialResource();
        }else if(serialSlots!=null&&id>=SERIAL_SIDE_START&&id<SERIAL_SIDE_START+7){
            serialSide=id-SERIAL_SIDE_START-1;serialSlotPage=0;graphDetailScroll=0;
        }else if(serialSlots!=null&&id>=SERIAL_SLOT_START&&id<SERIAL_SLOT_START+SERIAL_PAGE_SIZE){
            List<Integer> slots=serialSlots.inventorySides.get(serialSide);
            int slot=slots.get(serialSlotPage*SERIAL_PAGE_SIZE+id-SERIAL_SLOT_START);
            TaskConfiguration.Endpoint endpoint=SerialRouteGraph.itemSlot(serialSlots,slot,serialSide);
            if(endpoint==null){return;}
            serialSlots=null;graphDetailScroll=0;
            completeSerialPosition(endpoint,null);
        }else if(id==SERIAL_PICK){startSerialPick();}
        else if(id==SERIAL_AMOUNT){serialAmountFocused=true;serialAmountReplace=true;serialCursor=serialAmountText.length();}
        else if(id==SERIAL_DONE){
            if(rejectIncompleteSerialNode()){return;}
            try{
                long amount=operation.kind.input()?SerialRecipeEditor.amount(bindings.plan,serialRecipeId,operation.kind,operation.identity)
                        :Long.parseLong(serialAmountText);
                if(operation.kind.input()&&amount<1){throw new IllegalArgumentException("当前配方没有该材料");}
                SerialRoute.Node next=new SerialRoute.Node(operation.id,operation.kind,operation.identity,amount,operation.item,operation.fluid);
                SerialRoute changed=SerialRouteGraph.replace(serialRoute,SerialRouteGraph.node(serialRoute,graphSelected),next);
                saveSerialNode(changed);
            }catch(IllegalArgumentException|IllegalStateException invalid){serialSaveError="未保存："+rootMessage(invalid);}
        }
    }
    private boolean rejectIncompleteSerialNode(){
        String problem=serialNodeSaveProblem();
        if(problem.isEmpty()){return false;}
        serialSaveError="未保存："+problem;
        return true;
    }
    private void cancelSerialNode(){
        SerialRoute.Node saved=SerialRouteGraph.node(serialRoute,graphSelected);
        cancelGraphDraft();
        if(saved!=null&&!graphLayout.compact){selectGraphNodeNow(graph.node(SerialRouteGraph.PREFIX+saved.id));}
        else{graphDetail=false;}
        notice=serialDiscardNotice(saved);
    }
    private static String serialDiscardNotice(SerialRoute.Node saved){
        return saved==null?"已放弃新节点；路线未更改":"已取消编辑；已保存节点未更改";
    }
    private static String serialQuantityText(SerialRoute.Node node){
        return SerialEditorDraft.quantity(node);
    }
    private Map<String,Long> inputTotals(SerialRoute.Node operation){
        List<SerialRoute.Node> slots=pendingInputs!=null&&operation==serialDraft
                ?pendingInputs.nodes():SerialItemInputDraft.members(serialRoute,operation);
        Map<String,Long> totals=new LinkedHashMap<>();
        for(SerialRoute.Node slot:slots){
            if(slot.identity!=null){totals.merge(slot.identity,slot.amount,Long::sum);}
        }
        return totals;
    }
    private SerialItemInputDraft itemInputs(){
        if(pendingInputs!=null){return pendingInputs;}
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(bindings.plan,serialRecipeId);
        if(recipe==null||recipe.inputsPerRun.isEmpty()){throw new IllegalArgumentException("当前配方没有物品输入");}
        return new SerialItemInputDraft(serialRoute,serialRecipeId,serialDraft,recipe.inputsPerRun);
    }
    private void completeItemInputs(SerialItemInputDraft inputs){
        pendingInputs=inputs;
        serialEndpointNeedsReview=false;
        serialDraft=inputs.nodes().get(0);
        serialAmountText=serialQuantityText(serialDraft);
        serialCapacityRebind=true;
        serialPickBaseline=null;
        try{
            saveSerialNode(inputs.apply(serialRoute));
        }catch(IllegalArgumentException|IllegalStateException invalid){
            serialSaveError="未保存："+rootMessage(invalid);
            graphDetail=true;
        }
    }
    private String serialSummary(LogisticsConfigurationGraph.Node node,SerialRoute.Node operation){
        if(operation==null||operation.kind.collection()){return "";}
        if(operation.kind==SerialRoute.Kind.ITEM_INPUT){
            Map<String,Long> totals=inputTotals(operation);
            if(totals.isEmpty()){return "待绑定输入端";}
            return totals.size()==1?itemLabel(operation.identity)+" ×"+totals.get(operation.identity)+" 件":totals.size()+" 种物品";
        }
        if(operation.kind.catalyst()){
            CatalystRouteBindings.Binding binding=CatalystEditorDraft.binding(serialRoute,operation.id);
            ExecutionPlan.Node recipe=binding==null?null:SerialRecipeConfiguration.recipe(bindings.plan,binding.recipeNodeId);
            return recipe==null?"待绑定催化剂":recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB?fluidLabel(recipe.output):itemLabel(recipe.output);
        }
        if(operation.kind.circuit()){return "编号 "+serialQuantityText(operation);}
        if(operation.kind.craft()){
            return node.output.isEmpty()?"待绑定配方":itemLabel(node.output)+" · "+serialQuantityText(operation)+" 次";
        }
        if(operation.identity==null){return "未选择资源";}
        if(operation.kind.input()&&operation.amount==0){return fluidLabel(operation.identity)+" · 自动分配";}
        return (operation.kind.fluid()?fluidLabel(operation.identity):itemLabel(operation.identity))
                +" ×"+serialQuantityText(operation)+(operation.kind.fluid()?" mB":" 件");
    }
    private void openSerialSamples(SerialRoute.Node operation){
        try{
            boolean multi=operation.kind.collection();
            List<SerialRouteGraph.Candidate> choices=SerialRecipeEditor.candidates(bindings.plan,serialCandidateRecipeId,
                    multi?SerialRoute.Kind.ITEM_OUTPUT:operation.kind,treeMachineOutputs);
            List<SerialRouteGraph.Candidate> fluids=multi?SerialRecipeEditor.candidates(bindings.plan,serialCandidateRecipeId,
                    SerialRoute.Kind.FLUID_OUTPUT,treeMachineOutputs):Collections.emptyList();
            choices.addAll(fluids);
            SerialItemSamples samples=new SerialItemSamples(ui,bindings.playerUuid,operation.identity,operation.kind.fluid(),choices);
            if(multi){samples.preselect(fluids,operation.collection);}
            samples.contextTitle("第"+serialStepNumber()+"步 · "+(multi?"共用收货":
                    ConfigurationGraphPanel.kind(LogisticsConfigurationGraph.Kind.valueOf(operation.kind.name()))));
            samples.amountPreview(serialAmountText);
            serialSamples=samples;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){notice="资源样本暂不可用："+rootMessage(unavailable);}
    }
    private void cancelSerialSamples()throws Exception {
        if(serialSamples.multi()){serialSamples=null;}
        else{requestSerialDestination("route");}
    }
    private void applyCollectionSamples()throws Exception {
        serialDraft=serialSamples.apply(serialDraft,serialCandidateRecipeId);
        serialSamples=null;serialSaveError="";graphDetailScroll=0;
        collectNextPosition();
    }
    private void serialSampleMouse(double x,double y,int button,boolean down,int wheel)throws Exception{
        SerialItemSamples samples=serialSamples;
        SerialItemSamples.Layout layout=new SerialItemSamples.Layout(SerialItemSamples.area(graphLayout),graphLayout.uiScale,false);
        if(!layout.available){samples.stopCandidateScroll();return;}
        if(samples.draggingCandidateScroll()){
            if(button==0&&!down){samples.stopCandidateScroll();}
            else{samples.dragCandidateScroll(layout,y);}
            return;
        }
        if(wheel!=0){if(layout.inCandidateArea(x,y)){samples.scrollCandidates(wheel>0?-1:1);}return;}
        if(!down||button!=0&&button!=1){return;}
        samples.error("");samples.focusSearch(layout.search().contains(x,y));
        if(button==1){
            if(samples.multi()){
                for(int cell=0;cell<SerialItemSamples.VISIBLE_CANDIDATES;cell++){
                    if(layout.candidate(cell).contains(x,y)&&samples.candidateAt(cell)!=null){samples.toggle(samples.candidateAt(cell),true);break;}
                }
            }
            return;
        }
        if(layout.cancel().contains(x,y)){cancelSerialSamples();return;}
        if(samples.multi()&&layout.confirm().contains(x,y)){
            if(samples.count()==0){samples.error("请至少选择一种资源");return;}
            applyCollectionSamples();return;
        }
        if(samples.lastCandidateRow()>0&&layout.candidateTrack().contains(x,y)){samples.startCandidateScroll(layout,y);return;}
        for(int cell=0;cell<SerialItemSamples.VISIBLE_CANDIDATES;cell++){
            if(!layout.candidate(cell).contains(x,y)){continue;}
            SerialRouteGraph.Candidate candidate=samples.candidateAt(cell);
            if(candidate==null){return;}
            if(samples.multi()){
                samples.toggle(candidate,false);
                return;
            }
            chooseSerialResource(candidate.identity,candidate);
            serialSamples=null;
            completeSerialResource();
            return;
        }
    }
    private void completeSerialResource()throws Exception {
        if(serialDraft.item==null&&serialDraft.fluid==null||serialEndpointNeedsReview){startSerialPick();}
        else{serialAction(SERIAL_DONE);}
    }
    private void chooseSerialResource(String identity)throws ReflectiveOperationException {
        chooseSerialResource(identity,null);
    }
    private void chooseSerialResource(String identity,SerialRouteGraph.Candidate candidate)throws ReflectiveOperationException {
        SerialRoute.Node operation=serialDraft;
        boolean changed=!identity.equals(operation.identity);
        if(!changed&&(!operation.kind.input()||candidate==null)){
            if(operation.kind.input()){serialAmountText=serialQuantityText(operation);serialCursor=serialAmountText.length();}
            serialResources=false;graphDetailScroll=0;return;
        }
        if(serialRoute!=null&&serialRoute.recipes!=null&&(candidate==null||candidate.recipeId!=serialCandidateRecipeId
                ||!identity.equals(candidate.identity))){
            throw new IllegalArgumentException("请选择当前 NEI 配方的候选资源");
        }
        long amount=candidate==null?1:candidate.amount;
        serialDraft=new SerialRoute.Node(operation.id,operation.kind,identity,amount,operation.item,changed?null:operation.fluid);
        if(changed&&operation.item!=null){serialEndpointNeedsReview=true;}
        serialAmountText=Long.toString(amount);
        serialCursor=serialAmountText.length();
        notice="已选当前配方资源；数量自动计算，节点未保存";
        serialResources=false;graphDetailScroll=0;
    }
    private int serialItemLimit(String identity)throws ReflectiveOperationException {
        if(identity==null){throw new IllegalArgumentException("请先选物品样本");}
        if(identity.equals(serialLimitIdentity)&&serialLimit>0){return serialLimit;}
        PlayerInventoryReader reader=new PlayerInventoryReader();
        Object sample=serialResourceSample;
        if(sample==null||!identity.equals(reader.captureStack(sample).get("identity"))){sample=NeiPlanAdapter.configurationSample(tree.screen(),identity);}
        if(sample==null){throw new IllegalArgumentException("无法核实当前 NEI 配方物品的堆叠上限，请重新打开合成树");}
        serialResourceSample=sample;
        serialLimit=((Number)reader.captureStack(sample).get("stackLimit")).intValue();serialLimitIdentity=identity;
        return serialLimit;
    }
    private void startSerialPick()throws Exception {
        defaultPick=null;
        serialPickBaseline=serialDraft;serialSlots=null;serialResources=false;serialPicking=true;
        requiredPlayerTarget=null;
        session.usePlayer();
        treeFlow.select();treeFlow.world();tree.restore();ui.display(null);
        if(serialDraft.kind.catalyst()){notice="走到催化剂机器前，左键选择，Esc 取消";return;}
        if(serialDraft.kind==SerialRoute.Kind.ITEM_INPUT){notice="左键选择输入机器，Esc 取消";return;}
        if(serialCollectionRoot!=null){
            SerialRoute.CollectionOutput group=serialCollectionRoot.collection;
            notice="第"+serialStepNumber()+"步 · 左键选择"+(serialDraft.kind.fluid()?"流体输出方块":"物品槽所在方块")
                    +" · 已选 "+group.itemSlots.size()+" 槽、"+group.fluidPorts.size()+" 端口 · Esc 结束多选";
            return;
        }
        if(!serialReceiverDetail&&serialDraft.kind.craft()){notice="左键选择 3×3 合成方块，Esc 取消";return;}
        String detail=serialDraft.kind.input()?serialAutomaticQuantity(serialDraft):"×"+serialAmountText;
        notice="第"+serialStepNumber()+"步 · "+
                (serialDraft.identity==null?"编程电路":serialDraft.kind.fluid()?fluidLabel(serialDraft.identity):itemLabel(serialDraft.identity))
                +" "+detail+"；走近后左键选择，Esc 取消";
    }
    private double clientEyeHeight()throws ReflectiveOperationException {
        Object player=ui.player.get(ui.minecraft);
        Object box=NativeUi.field(player.getClass(),"boundingBox","field_70121_D").get(player);
        return NativeUi.field(player.getClass(),"posY","field_70163_u").getDouble(player)
                -NativeUi.field(box.getClass(),"minY","field_72338_b").getDouble(box);
    }
    private TaskConfiguration.Endpoint approachWorkbench(int[] at){
        return TaskConfiguration.Endpoint.block(bindings.worldKey,at[0],at[1],at[2],at[3],"configuration",1,0,-1);
    }
    private void requestSerialEndpoint(int[] at)throws Exception {
        if(approachTarget!=null){return;}
        boolean craft=!serialReceiverDetail&&serialDraft.kind.craft();
        Object workbench=craft?selectedWorkbench(at):null;
        if(craft&&workbench==null){finishSerialEndpoint("请选择已加载且支持的 3×3 合成方块");return;}
        if(craft){
            if(!canReachBlock(at[1],at[2],at[3])){
                List<int[]> stands;
                try{
                    double[] pos=nativePlayerPosition();
                    double eyes=clientEyeHeight();
                    stands=CommonWorkspace.candidates(Collections.singletonList(approachWorkbench(at)),at[0],pos[0],pos[1]-eyes,pos[2],
                            InteractionReach.clientRange(ui.minecraft),eyes,true);
                }catch(IllegalArgumentException|IllegalStateException unreachable){
                    finishSerialEndpoint("无法走近所选工作台："+rootMessage(unreachable));return;
                }
                if(pickNavigator==null){
                    pickNavigator=BoundedWalkingNavigator.forConfiguration(this::approachActive,
                            host.configurationDoors(()->approachToken));
                }
                session.suspendCamera();approachTarget=at.clone();approachTile=workbench;approachToken=session.token();
                approachStands=stands;
                notice="正在走近所选工作台，Esc 取消";
                return;
            }
        }else if(!serialReceiverDetail&&!canReachBlock(at[1],at[2],at[3])){
            beginPlayerReselection(at);
            return;
        }
        readSerialEndpoint(at);
    }
    private void pickCatalystMachine(int[] at)throws Exception {
        try{catalystSlotIdentity=catalystDraft.beginSlotSelection(at);}
        catch(IllegalArgumentException|IllegalStateException invalid){finishSerialEndpoint(rootMessage(invalid));return;}
        continueCatalystSlots(at);
    }
    private void continueCatalystSlots()throws Exception {
        treeFlow.select();tree.restore();ui.display(null);
        continueCatalystSlots(catalystDraft.slotSelectionPosition());
    }
    private void continueCatalystSlots(int[] at)throws Exception {
        serialPickBaseline=serialDraft;serialPicking=true;
        try{
            if(at==null){throw new IllegalStateException("催化剂选槽已失去机器点选确认");}
            requestSerialEndpoint(at);
        }
        catch(Exception|LinkageError error){
            if(nativeRequest!=null||!session.editing()){throw error;}
            catalystDraft.cancelSlotSelection();catalystSlotIdentity=null;
            finishSerialEndpoint(rootMessage(error));
        }
    }
    private void beginPlayerReselection(int[] at)throws Exception {
        session.usePlayer();requiredPlayerTarget=at.clone();
        treeFlow.select();treeFlow.world();tree.restore();ui.display(null);
        notice="走到原绑定的机器前，左键选择，Esc 取消";
    }
    private ConfigurationRead.Request collectionFluidRequest(StationBindings frozen,int x,int y,int z,int side,boolean nativeWindow){
        Set<String> fluids=new LinkedHashSet<>();
        for(SerialRoute.Resource resource:serialCollectionRoot.collection.resources){if(resource.fluid){fluids.add(resource.identity);}}
        return ConfigurationRead.Request.collectionFluid(session.token(),frozen.worldKey,frozen.episode,frozen.playerUuid,
                frozen.plan.snapshotId,frozen.dimension,x,y,z,frozen.revision,side,fluids,nativeWindow);
    }
    private void readSerialEndpoint(int[] at)throws Exception {
        if(serialDraft!=null&&serialDraft.kind.catalyst()){
            ConfigurationDraft.Marker marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,
                    at[0],at[1],at[2],at[3],at[4]);
            serialPicking=false;clearRead();ensureNativeWindow();
            String title="绑定催化剂 · "+itemLabel(catalystSlotIdentity)+" ×"+catalystDraft.recipe.catalysts.get(catalystSlotIdentity);
            SerialNativeSlotPicker picker=new SerialNativeSlotPicker(ui,nativeWindow,title);
            openNativeWindow(marker,bindings,null,null,ConfigurationRead.Kind.INVENTORY,at[4],true,picker);
            return;
        }
        boolean fluid=!serialReceiverDetail&&serialDraft.kind.fluid();
        boolean circuit=!serialReceiverDetail&&serialDraft.kind.circuit();
        boolean craft=!serialReceiverDetail&&serialDraft.kind.craft();
        if(fluid){
            if(serialDraft.identity==null){finishSerialEndpoint("请先选择流体资源");return;}
            ConfigurationDraft.Marker marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,at[0],at[1],at[2],at[3],at[4]);
            Object tile=nativeMachineTile(marker);
            if(NativeFluidSlot.target(tile,serialDraft.kind.input())!=null){
                serialPicking=false;clearRead();ensureNativeWindow();
                String title="第"+serialStepNumber()+"步 · "+(serialCollectionRoot!=null?"共用收货 · 绑定流体输出格":
                        (serialDraft.kind.input()?"流体输入":"流体输出")+" · "+fluidLabel(serialDraft.identity)+" "
                                +(serialDraft.kind.input()?serialAutomaticQuantity(serialDraft):serialAmountText+" mB"));
                SerialNativeSlotPicker picker=new SerialNativeSlotPicker(ui,nativeWindow,null,null,serialDraft.kind.input(),title);
                openNativeWindow(marker,bindings,null,null,ConfigurationRead.Kind.FLUID,at[4],false,picker);return;
            }
        }
        ConfigurationRead.Kind kind=craft?ConfigurationRead.Kind.WORKBENCH:circuit?ConfigurationRead.Kind.CIRCUIT:fluid?ConfigurationRead.Kind.FLUID:ConfigurationRead.Kind.INVENTORY;
        readRequest=fluid&&serialCollectionRoot!=null?collectionFluidRequest(bindings,at[1],at[2],at[3],at[4],false):
                !fluid&&!circuit&&!craft&&!serialReceiverDetail?
                ConfigurationRead.Request.serialInventoryLayout(session.token(),bindings.worldKey,bindings.episode,bindings.playerUuid,
                        bindings.plan.snapshotId,at[0],at[1],at[2],at[3],bindings.revision,at[4]):
                new ConfigurationRead.Request(session.token(),bindings.worldKey,bindings.episode,bindings.playerUuid,bindings.plan.snapshotId,
                        at[0],at[1],at[2],at[3],bindings.revision,kind,circuit||craft?-1:at[4],
                        fluid?serialDraft.identity:null,fluid&&serialDraft.kind.input(),!fluid&&!circuit&&!craft,fluid);
        if(!host.requestConfigurationRead(readRequest)){finishSerialEndpoint(craft?"暂时无法核对工作台，请重新绑定":circuit?"暂时无法核对功能方块，点击选择功能方块重试":"暂时无法核对容器，点击选择容器重试");return;}
        treeReadGeneration=treeFlow.generation();treeFlow.reading();
        notice=craft?"正在核对 3×3 合成方块…":circuit?"正在核对虚拟电路配置能力…":"正在核对容器…";
    }
    private Object selectedWorkbench(int[] at)throws ReflectiveOperationException {
        Object world=clientWorld();
        Class<?>[] coordinates={int.class,int.class,int.class};
        if(world==null||!Boolean.TRUE.equals(NativeUi.method(world.getClass(),coordinates,"blockExists","func_72899_e").invoke(world,at[1],at[2],at[3]))){return null;}
        Object block=NativeUi.method(world.getClass(),coordinates,"getBlock","func_147439_a").invoke(world,at[1],at[2],at[3]);
        // 客户端只筛选方块类型。服务端仍在到站后核实九宫格、权限和实际触及范围。
        return WorkbenchAdapter.isCraftingBlock(block,world,at[1],at[2],at[3])?block:null;
    }
    @SubscribeEvent(priority=cpw.mods.fml.common.eventhandler.EventPriority.HIGHEST)
    public void walkToPickedMachine(TickEvent.ClientTickEvent event){
        if(pickNavigator==null){return;}
        try{
            if(approachTarget==null){
                if(Boolean.TRUE.equals(pickNavigator.status().get("ownsForward"))){pickNavigator.cancel("已取消选机");}
                return;
            }
            Object screen=ui.screen();
            if(screen!=null&&"net.minecraft.client.gui.GuiIngameMenu".equals(screen.getClass().getName())){
                stopApproach();ui.display(null);resumeAfterApproach();cancelSerialPick();return;
            }
            if(!approachActive()){throw new IllegalStateException("选机的世界、玩家或配置已变化");}
            if(screen!=null){
                throw new IllegalStateException("选机期间打开了其它界面");
            }
            if(event.phase==TickEvent.Phase.END){pickNavigator.prepareLegacyElevatorInput();return;}
            int[] at=approachTarget;
            if(selectedWorkbench(at)!=approachTile){throw new IllegalStateException("走近期间所选工作台已变化");}
            if(approachStands!=null){
                if(Boolean.TRUE.equals(Class.forName("org.lwjglx.input.Mouse").getMethod("isButtonDown",int.class).invoke(null,0))){return;}
                pickNavigator.requestForBlocks(at[0],approachStands,bindings.episode,Collections.singletonList(approachWorkbench(at)),
                        InteractionReach.clientRange(ui.minecraft),clientEyeHeight());
                approachStands=null;
            }
            Map<String,Object> state=host.snapshot();
            Object pos=state.get("serverPosition"),seq=state.get("serverObservationSequence");
            if(pos instanceof List<?> &&((List<?>)pos).size()==3&&seq instanceof Number){
                List<?> xyz=(List<?>)pos;
                pickNavigator.observeServerPosition(bindings.episode,at[0],((Number)seq).longValue(),((Number)xyz.get(0)).doubleValue(),
                        ((Number)xyz.get(1)).doubleValue(),((Number)xyz.get(2)).doubleValue());
            }
            pickNavigator.tick();
            Map<String,Object> status=pickNavigator.status();
            if("BLOCKED".equals(status.get("phase"))){throw new IllegalStateException(String.valueOf(status.get("reason")));}
            if("ARRIVED".equals(status.get("phase"))&&!Boolean.TRUE.equals(status.get("ownsForward"))){
                stopApproach();resumeAfterApproach();readSerialEndpoint(at);
            }
        }catch(Exception|LinkageError failure){approachFailed(failure);}
    }
    @SubscribeEvent(priority=cpw.mods.fml.common.eventhandler.EventPriority.LOWEST)
    public void releasePickElevatorInput(TickEvent.ClientTickEvent event){
        if(event.phase==TickEvent.Phase.END&&pickNavigator!=null){pickNavigator.releaseElevatorPulse();}
    }
    private boolean approachActive(){
        return !closed&&approachTarget!=null&&approachToken!=null&&approachToken.equals(session.token())
                &&session.phase()==ConfigurationSession.Phase.CONTAINER&&serialPicking
                &&host.configurationReady(approachToken)&&bindingContext(host.snapshot());
    }
    private void approachFailed(Throwable failure){
        if(nativeRequest!=null){fail(failure);return;}
        try{
            stopApproach();
            if(ui.screen()==null&&bindingContext(host.snapshot())&&host.configurationReady(session.token())
                    &&(session.phase()==ConfigurationSession.Phase.CONTAINER||session.phase()==ConfigurationSession.Phase.CAMERA||session.phase()==ConfigurationSession.Phase.PLAYER)){
                if(session.phase()==ConfigurationSession.Phase.CONTAINER){resumeAfterApproach();}
                cancelSerialPick();graphFailure=rootMessage(failure);graphFailureScroll=0;
            }else{session.close();notice="走向工作台中止："+rootMessage(failure);ui.chat(notice);}
        }catch(Exception|LinkageError cleanup){fail(cleanup);}
    }
    private void stopApproach(){
        if(pickNavigator!=null){pickNavigator.cancel("配置导航结束");}
        approachTarget=null;approachStands=null;approachToken=null;approachTile=null;
    }
    private void resumeAfterApproach()throws Exception {
        if(ui.screen()!=null){throw new IllegalStateException("选机结束时其它界面仍开启");}
        session.resumeCamera();
    }
    private void observeSerialEndpoint()throws Exception {
        ConfigurationRead.Result result=host.configurationRead(session.token());
        if(result==null||!readRequest.id.equals(result.request.id)){
            if(readRequest.expired(System.nanoTime())){finishSerialEndpoint(readRequest.workbench?"核对工作台超时，请重试":
                    !serialReceiverDetail&&serialDraft.kind.circuit()?"核对功能方块超时，请重试":"核对容器超时，请重试");}
            return;
        }
        if(!treeFlow.readMatches(tree.screen(),treeReadGeneration)||ui.screen()!=null){exit();return;}
        if(!result.error.isEmpty()){finishSerialEndpoint(result.error);return;}
        SerialRoute.Node operation=serialDraft;
        if(!serialReceiverDetail&&operation.kind.craft()){
            if(!result.workbenchValidated){finishSerialEndpoint("所选工作台未通过核对，请重新绑定");return;}
            ConfigurationRead.Request seen=result.request;
            TaskConfiguration.Endpoint endpoint=TaskConfiguration.Endpoint.block(seen.worldKey,seen.dimension,seen.x,seen.y,seen.z,WorkbenchAdapter.WORKBENCH,1,0,-1);
            serialDraft=SerialRoute.Node.craft(operation.id,operation.craftRecipeNodeId(),operation.amount,endpoint);
        }else if(!serialReceiverDetail&&operation.kind.circuit()){
            if(result.circuitObservation==null){finishSerialEndpoint("该功能方块不支持虚拟电路配置");return;}
            // 选点只核实配置能力，不读取现值作为默认编号，也不打开物品槽页。
            ConfigurationRead.Request seen=result.request;
            TaskConfiguration.Endpoint endpoint=TaskConfiguration.Endpoint.block(seen.worldKey,seen.dimension,seen.x,seen.y,seen.z,"gt-virtual-circuit",1,0,-1);
            serialDraft=new SerialRoute.Node(operation.id,operation.kind,null,operation.amount,endpoint,null);
        }else if(!serialReceiverDetail&&operation.kind.fluid()){
            if(result.fluid==null||!Boolean.TRUE.equals(result.fluid.directionAllowed)||result.fluid.tanks.isEmpty()){
                finishSerialEndpoint("该方块无可用的所选流体接口，请重新选择方块");return;
            }
            serialDraft=new SerialRoute.Node(operation.id,operation.kind,operation.identity,operation.amount,null,result.fluid.address);
        }else{
            if(result.inventorySides.isEmpty()){finishSerialEndpoint("容器没有可选择的物品槽");return;}
            if(!serialReceiverDetail){
                    if(result.nativeInventoryReach){openNativeSerialSlot(result);}
                    else{finishSerialEndpoint("角色已离开机器的可操作范围，请走近后重新选择");}
                return;
            }
            serialSlots=result;serialSide=result.inventorySides.containsKey(result.request.side)?result.request.side:result.inventorySides.keySet().iterator().next();
            serialSlotPage=0;
        }
        finishSerialEndpoint("");
    }
    private boolean canReachBlock(int x,int y,int z)throws ReflectiveOperationException {
        return InteractionReach.canSeeClient(ui.minecraft,ui.player.get(ui.minecraft),x,y,z);
    }
    private void openRemoteSerialSlot(ConfigurationRead.Result result)throws Exception {
        ConfigurationRead.Request request=result.request;
        Object tile;
        try{
            tile=nativeMachineTile(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,
                    request.dimension,request.x,request.y,request.z,request.side));
            if(result.remoteSlotShape==null||result.remoteSlotShape!=SerialLayoutSlotPicker.Shape.identify(tile,result.inventorySize())){
                finishSerialEndpoint("当前方块的原生槽位布局尚未支持远处选槽");return;
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            finishSerialEndpoint("方块已变化或未加载，请重新选择");return;
        }
        ConfigurationGraphPanel.NodeVisual visual=graphNodeVisuals==null?null:graphNodeVisuals.get(graphSelected);
        String title=result.remoteSlotShape==SerialLayoutSlotPicker.Shape.ULV_INPUT_BUS?"ULV 输入总线":
                result.remoteSlotShape==SerialLayoutSlotPicker.Shape.FURNACE?"熔炉":"箱子";
        if(visual!=null&&serialDraft.item!=null&&serialDraft.item.x==request.x&&serialDraft.item.y==request.y&&serialDraft.item.z==request.z){
            title=visual.displayName;
        }
        SerialLayoutSlotPicker picker=new SerialLayoutSlotPicker(result,result.remoteSlotShape,title,serialDraft.kind.input(),serialDraft.item);
        if(serialDraft.kind==SerialRoute.Kind.ITEM_INPUT){picker.editInputs(itemInputs(),this::drawGraphResource);}
        if(!picker.hasEligibleSlot()){finishSerialEndpoint("当前用途没有可绑定的原生物品槽");return;}
        remoteSlotPicker=picker;
        remoteSlotTile=tile;
        finishSerialEndpoint("");
    }
    private void closeRemoteSlots(boolean confirm)throws Exception {
        if(!confirm){clearRemoteSlots();cancelSerialPick();return;}
        if(remoteSlotRead!=null||remoteSlotPicker.selected()==null){return;}
        TaskConfiguration.Endpoint slot=remoteSlotPicker.selected();
        ConfigurationRead.Request request=ConfigurationRead.Request.serialInventoryLayout(session.token(),bindings.worldKey,bindings.episode,
                bindings.playerUuid,bindings.plan.snapshotId,slot.dimension,slot.x,slot.y,slot.z,bindings.revision,slot.side);
        if(host.requestConfigurationRead(request)){remoteSlotRead=request;}
        else{remoteSlotFailure("暂时无法重新核对槽位，请重试");}
    }
    private void observeRemoteSlot()throws Exception {
        ConfigurationRead.Request request=remoteSlotRead;
        ConfigurationRead.Result verified=host.configurationRead(request.token);
        if(verified==null||!request.id.equals(verified.request.id)){
            if(request.expired(System.nanoTime())){remoteSlotFailure("核对槽位超时，请重试");}
            return;
        }
        if(!verified.error.isEmpty()){remoteSlotFailure(verified.error);return;}
        SerialLayoutSlotPicker picker=remoteSlotPicker;
        TaskConfiguration.Endpoint endpoint=picker.verifiedSelection(verified);
        if(endpoint==null){
            remoteSlotFailure("槽位结构或访问面已变化，请重新选择");return;
        }
        try{
            Object tile=nativeMachineTile(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,
                    endpoint.dimension,endpoint.x,endpoint.y,endpoint.z,endpoint.side));
            if(tile!=remoteSlotTile||SerialLayoutSlotPicker.Shape.identify(tile,verified.inventorySize())!=picker.shape){
                throw new IllegalStateException("方块已变化");
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            remoteSlotFailure("方块已变化或未加载，请重新选择");return;
        }
        clearRemoteSlots();
        if(picker.inputs()!=null){completeItemInputs(picker.inputs());return;}
        completeSerialPosition(endpoint,null);
    }
    private void remoteSlotFailure(String reason)throws Exception {
        clearRemoteSlots();finishSerialEndpoint(reason);
    }
    private void clearRemoteSlots(){
        remoteSlotPicker=null;remoteSlotRead=null;remoteSlotTile=null;
    }
    private void openNativeSerialSlot(ConfigurationRead.Result result)throws Exception {
        serialPicking=false;clearRead();treeFlow.returned();graphDetailScroll=0;
        try{
            ConfigurationRead.Request seen=result.request;
            ConfigurationDraft.Marker at=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,seen.dimension,seen.x,seen.y,seen.z,seen.side);
            Object tile=nativeMachineTile(at);
            if(tile==null){throw new IllegalStateException("选择的容器已不在原位");}
            ConfigurationRead.Kind kind=tile.getClass()==Class.forName("net.minecraft.tileentity.TileEntityChest")?ConfigurationRead.Kind.CHEST:
                    tile.getClass()==Class.forName("net.minecraft.tileentity.TileEntityFurnace")?ConfigurationRead.Kind.FURNACE:ConfigurationRead.Kind.INVENTORY;
            ensureNativeWindow();
            String title="第"+serialStepNumber()+"步 · "+(serialCollectionRoot!=null?"共用收货 · 绑定物品槽位":
                    serialDraft.kind.input()?"物品输入 · 按配方自动分配":"物品输出 · "
                            +(serialDraft.identity==null?"未选择资源":itemLabel(serialDraft.identity))+" ×"+serialAmountText+"件");
            SerialNativeSlotPicker picker=new SerialNativeSlotPicker(ui,nativeWindow,result,serialDraft.item,serialDraft.kind.input(),title);
            if(serialDraft.kind==SerialRoute.Kind.ITEM_INPUT){picker.editInputs(itemInputs(),this::drawGraphResource);}
            openNativeWindow(at,bindings,null,null,kind,kind==ConfigurationRead.Kind.INVENTORY?seen.side:-1,
                    kind==ConfigurationRead.Kind.INVENTORY,picker);
        }catch(Exception|LinkageError error){
            if(nativeRequest!=null){throw error;}
            if(serialCollectionRoot!=null){returnCollectionEditor();}
            graphFailure=rootMessage(error);graphFailureScroll=0;showGraph();
        }
    }
    private void finishNodePick(String manualNotice)throws Exception {
        boolean automatic=defaultPick!=null&&defaultPick==serialPickBaseline&&defaultPick.id.equals(serialDraft.id)
                &&serialCandidateRecipeId==serialRecipeId;
        serialPickBaseline=null;
        try{
            if(!automatic){notice=manualNotice;return;}
            serialAction(SERIAL_DONE);
            // 等待写入时只显示步骤和进度，草稿直到写入或读回确认后才释放。
            if(serialSaving!=null){graphDetail=false;}
        }finally{defaultPick=null;}
    }
    private void finishSerialEndpoint(String error)throws Exception {
        requiredPlayerTarget=null;
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.READING||treeFlow.phase()==TreeConfigurationFlow.Phase.WORLD){treeFlow.returned();}
        serialPicking=false;clearRead();graphDetailScroll=0;
        if(!error.isEmpty()){
            defaultPick=null;serialPickBaseline=null;
            if(serialCollectionRoot!=null){returnCollectionEditor();}
            graphFailure=error;graphFailureScroll=0;
        }
        else if(!serialReceiverDetail&&serialDraft!=null&&serialDraft.kind.fluid()&&serialDraft.fluid!=null){
            completeSerialPosition(null,serialDraft.fluid);
            if(serialPicking){return;}
        }
        else if(!serialReceiverDetail&&serialDraft!=null&&(serialDraft.kind.craft()||serialDraft.kind.circuit())){
            finishNodePick(serialDraft.kind.craft()?"工作台已绑定，节点未保存":"已核对虚拟电路配置能力，节点未保存");
        }else{notice="已核对容器接口";}
        showGraph();
    }
    private void cancelSerialPick()throws Exception {
        returnFromSerialPick(false);
    }
    private void returnFromSerialPick(boolean finishCollection)throws Exception {
        defaultPick=null;requiredPlayerTarget=null;
        if(serialPickBaseline!=null){serialDraft=serialPickBaseline;}serialPickBaseline=null;
        clearRead();serialPicking=false;
        if(catalystDraft!=null){catalystDraft.cancelSlotSelection();}
        catalystSlotIdentity=null;
        notice=!serialReceiverDetail&&serialDraft!=null&&serialDraft.kind.craft()?"已取消工作台点选":
                !serialReceiverDetail&&serialDraft!=null&&serialDraft.kind.circuit()?"已取消功能方块点选":
                catalystDraft!=null?"已取消催化剂选槽":"已取消容器点选";
        if(serialCollectionRoot!=null){
            returnCollectionEditor();
            if(finishCollection){finishCollectionSelection();}
            else{notice="已保留收货位置，节点未保存";}
        }
        else if(!serialReceiverDetail&&serialDraft!=null&&!serialDraft.kind.craft()&&!serialDraft.kind.circuit()&&!serialDraft.kind.catalyst()){
            requestSerialDestination("route");
        }
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.WORLD||treeFlow.phase()==TreeConfigurationFlow.Phase.READING){treeFlow.returned();}
        showGraph();
    }
    private StationBindings completeGraphBinding(StationBindings candidate,String selectedId){
        if(graphBindingNodeId!=null){
            List<String> order=new ArrayList<String>(candidate.graphOrder);
            int index=order.indexOf(graphBindingNodeId);
            if(index>=0){
                order.remove(selectedId);
                order.set(order.indexOf(graphBindingNodeId),selectedId);
            }
            candidate=candidate.removeUnboundNode(graphBindingNodeId).withGraphOrder(order);
        }
        graphBindingNodeId=null;
        graphSelected=selectedId;
        return candidate;
    }
    private boolean graphRecipeAvailable(int id){
        return graphBindingNodeId==null||!bindings.backpackConfiguredNodeIds().contains(id);
    }
    private void selectGraphNode(LogisticsConfigurationGraph.Node value)throws Exception {
        if(value==null){return;}
        if(value.id.equals(graphSelected)&&serialDraft!=null){graphDetail=true;return;}
        requestSerialDestination("node:"+value.id);
    }
    private void selectGraphNodeNow(LogisticsConfigurationGraph.Node value){
        long performanceStarted=System.nanoTime();
        if(value==null){return;}cancelGraphDraft();treeFlow.select();graphSelected=value.id;graphDetail=true;
        SerialRoute.Node operation=SerialRouteGraph.node(serialRoute,value.id);
        if(operation!=null){
            serialDraft=operation;
            if(operation.kind.catalyst()){catalystDraft=new CatalystEditorDraft(serialRoute,bindings.plan,operation.id);}
            SerialRecipeConfiguration.Group group=serialRoute==null||serialRoute.recipes==null?null:serialRoute.recipes.groupFor(operation.id);
            serialCandidateRecipeId=group==null?serialRecipeId:group.recipeNodeId;
            serialCandidates=SerialRecipeEditor.candidateIdentities(bindings.plan,serialCandidateRecipeId,operation.kind,treeMachineOutputs);
            serialAmountText=serialQuantityText(operation);
            serialCursor=serialAmountText.length();
            tracePerformance("切换路线节点",performanceStarted);return;
        }
        if(value.recipeNodeId>=0){selectGraphRecipe(value.recipeNodeId);}
        roleIndex=value.kind==LogisticsConfigurationGraph.Kind.STORAGE?0:2;
        if(value.endpoint!=null){draft=markEndpoint(draft,value.endpoint);selected=selectionIndex(draft,new int[]{value.endpoint.dimension,value.endpoint.x,value.endpoint.y,value.endpoint.z});}
        else{selected=-1;}
        tracePerformance("切换图节点",performanceStarted);
    }
    private void selectGraphRecipe(int id){for(int i=0;i<bindings.plan.steps.size();i++){if(bindings.plan.steps.get(i).node.id==id){nodeIndex=i;return;}}throw new IllegalArgumentException("图节点不属于当前树");}
    private void cancelGraphDraft(){
        reviewedInputSlot=null;
        if(editingReport!=null){host.dismissBindings(editingReport);editingReport=null;}
        pendingInputs=null;
        if(!serialConflict){serialSaveError="";serialFailedRoute=null;}
        serialAfterSave="";
        serialPendingDeleteId="";serialDeleteBaseRoute=null;
        graphBindingNodeId=null;clearRead();graphDraftKind=null;graphDraftRecipe=-1;graphPicking=false;graphAdding=false;objectPurposeChosen=false;page=Page.NODE;graphDetailScroll=0;
        serialDraft=null;serialSlots=null;serialPicking=false;serialResources=false;serialAmountFocused=false;serialReceiverDetail=false;serialCapacityRebind=false;
        catalystDraft=null;catalystSlotIdentity=null;
        serialCollectionRoot=null;
        serialItemCatalog=null;
        serialCandidates=Collections.emptyList();serialCandidateRecipeId=-1;serialCraftSteps=Collections.emptyList();serialResourceSample=null;serialAmountText="";serialResourcePage=0;serialSlotPage=0;serialSamples=null;
        clearRemoteSlots();
        defaultPick=null;serialPickBaseline=null;serialCursor=0;
        serialEndpointNeedsReview=false;
        serialLimitIdentity="";serialLimit=0;
    }
    private void restoreGraphSelection(){
        LogisticsConfigurationGraph.Node value=graph.node(graphSelected);
        if(value!=null&&value.recipeNodeId>=0){selectGraphRecipe(value.recipeNodeId);}
        if(value!=null&&value.endpoint!=null){draft=markEndpoint(draft,value.endpoint);selected=selectionIndex(draft,new int[]{value.endpoint.dimension,value.endpoint.x,value.endpoint.y,value.endpoint.z});}
        else{selected=-1;}
    }
    private void startGraphSelection(LogisticsConfigurationGraph.Kind kind,boolean retained)throws Exception {
        cancelGraphDraft();graphDraftKind=kind;graphDraftRecipe=retained?node().id:-1;graphRecipePage=0;graphPicking=true;
        session.usePlayer();
        treeFlow.select();treeFlow.world();tree.restore();ui.display(null);notice="左键选择"+ConfigurationGraphPanel.kind(kind)+"，Esc 取消";
    }
    private void graphAction(int id)throws Exception {
        if(editorAction(id)){return;}
        if(serialReceiverDetail){serialReceiverAction(id);return;}
        if(serialDraft!=null){serialAction(id);return;}
        LogisticsConfigurationGraph.Node selectedNode=graph.node(graphSelected);
        if(id>=MACHINE_OUTPUT_PRODUCT_START&&id<MACHINE_OUTPUT_PRODUCT_START+128){
            if(selectedNode==null||selectedNode.kind!=LogisticsConfigurationGraph.Kind.MACHINE){return;}
            ExecutionPlan.Node recipe=node();List<String> candidates=outputCandidateIdentities(recipe);
            int offset=id-MACHINE_OUTPUT_PRODUCT_START;
            if(offset<0||offset>=candidates.size()){return;}
            String identity=candidates.get(offset);
            if(recipe.output.equals(identity)){notice="主产物保持默认选择；不可取消";return;}
            try{
                SlotSelectionRange range=bindings.machineOutputRange(recipe.id);
                if(range==null){notice="请先配置主产物输出检测槽，再选择副产物";return;}
                boolean selectedProduct=bindings.machineOutputProductSelected(recipe.id,identity);
                bindings=selectedProduct?bindings.removeMachineOutputProductSelection(recipe.id,identity):
                        bindings.putMachineOutputProductSelection(recipe.id,identity,range);
                notice=(selectedProduct?"已取消":"已选择")+"副产物检测："+
                        (recipe.outputItemsPerRun.containsKey(identity)?itemLabel(identity):fluidLabel(identity))+
                        "；收货容器尚未独立绑定";
                saveBindings();
            }catch(IllegalArgumentException invalid){notice="副产物选择未保存："+rootMessage(invalid);}
            return;
        }
        if(id>=1000){int index=id-1000;if(index>=bindings.plan.steps.size()||!graphRecipeAvailable(bindings.plan.steps.get(index).node.id)){return;}treeFlow.select();nodeIndex=index;graphDraftRecipe=node().id;clearRead();
            page=graphDraftKind==LogisticsConfigurationGraph.Kind.CRAFTING?Page.WORKBENCH:Page.NODE;
            requestRead(graphDraftKind==LogisticsConfigurationGraph.Kind.CRAFTING?ConfigurationRead.Kind.WORKBENCH:ConfigurationRead.Kind.INVENTORY,false);return;}
        if(id==10){
            roleIndex=2;
            try{openNativeMachine();}
            catch(Exception error){
                if(nativeRequest!=null||!session.editing()){throw error;}
                notice="机器槽位配置未打开："+rootMessage(error)+"；请处理原因后在原处重试";showGraph();
            }
            return;
        }
        if(id==23&&selectedNode!=null&&selectedNode.missing){
            startGraphSelection(selectedNode.kind,false);
            graphBindingNodeId=selectedNode.id;
            return;
        }
        if(id==11&&selectedNode!=null){startGraphSelection(selectedNode.kind,true);return;}
        if(id==12){requestRead(true);return;}if(id==13){cancelGraphDraft();restoreGraphSelection();return;}
        if(id==16){saveBindings();return;}if(id==17){bindings=bindingBaseline;persistenceFailed=false;cancelGraphDraft();return;}
        if(id==18){graphRecipePage=Math.max(0,graphRecipePage-1);return;}if(id==19){graphRecipePage++;return;}
    }
    private void deleteGraphNode(LogisticsConfigurationGraph.Node value)throws Exception {
        if(value==null){return;}
        if(serialConflict){notice="保存结果尚未核对；先核对后再删除节点";return;}
        SerialRoute.Node operation=SerialRouteGraph.node(serialRoute,value.id);
        cancelGraphDraft();treeFlow.select();
        if(operation!=null){
            SerialRoute next=SerialRouteGraph.replace(serialRoute,operation,null);
            serialPendingDeleteId=value.id;serialDeleteBaseRoute=serialRoute;
            if(saveSerialRoute(next)){graphDetail=false;}
            else{serialPendingDeleteId="";serialDeleteBaseRoute=null;notice="删除未提交；原路线保留，请检查配置状态后重试";}
            return;
        }
        if(value.missing){bindings=bindings.removeUnboundNode(value.id);}
        else if(value.kind==LogisticsConfigurationGraph.Kind.STORAGE){
            bindings=bindings.removeStorageNode(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,
                    value.endpoint.dimension,value.endpoint.x,value.endpoint.y,value.endpoint.z,value.endpoint.side),
                    value.id.startsWith("storage:fluid:"));
        }
        else{bindings=bindings.removeNodeStation(value.recipeNodeId);}
        List<String> order=new ArrayList<String>(bindings.graphOrder);
        if(order.remove(value.id)){bindings=bindings.withGraphOrder(order);}
        saveBindings();
    }
    private void completeSerialDeleteSelection(SerialRoute saved){
        String deleted=serialPendingDeleteId;
        SerialRoute before=serialDeleteBaseRoute;
        serialPendingDeleteId="";serialDeleteBaseRoute=null;
        if(!deleted.equals(graphSelected)){return;}
        // 只有持久成功或读回匹配才切换选择；失败时原节点仍可见、可重试。
        SerialRoute.Node removed=SerialRouteGraph.node(before,deleted);
        List<SerialRoute.Node> prior=before.recipes==null?before.nodes:SerialRecipeEditor.visible(before,serialRecipeId,null).nodes;
        List<SerialRoute.Node> remaining=saved.recipes==null?saved.nodes:SerialRecipeEditor.visible(saved,serialRecipeId,null).nodes;
        int index=removed==null?0:prior.indexOf(removed);
        graphSelected=remaining.isEmpty()?"":SerialRouteGraph.PREFIX+remaining.get(Math.min(Math.max(0,index),remaining.size()-1)).id;
        serialDraft=null;catalystDraft=null;catalystSlotIdentity=null;serialAmountText="";serialCursor=0;graphDetail=false;
    }
    private void stopTree()throws ReflectiveOperationException {
        if(pendingBindingReport!=null){host.dismissBindings(pendingBindingReport);pendingBindingReport=null;}
        if(profileIo!=null){profileIo.cancel(false);}
        profileIo=null;profileOriginalDraft=null;closeProfiles();
        closeRecipeViewInput();
        stopApproach();
        requiredPlayerTarget=null;
        closeSerialTreePicker();
        if(bindings!=null&&graphLayout!=null&&serialBookmarks!=null){
            serialBookmarks.removeIf(value->value.matches(bindings));
            if(serialBookmarks.size()>=8){serialBookmarks.remove(0);}
            serialBookmarks.add(new SerialViewBookmark(bindings,graphSelected,graphLayout));
        }
        treeHandoff=null;treeHandoffTicket=null;
        nativeOpenPending=false;
        if(graphScreen!=null){ConfigurationGraphInputBridge.detach(graphScreen);if(ui.screen()==graphScreen){ui.display(null);}}
        graphBindingNodeId=null;graphScreen=null;graphBindings=null;graphNodeVisuals=Collections.emptyMap();graphDetail=false;graph=null;graphLayout=null;graphView=null;graphSelected="";graphFailure="";graphAdding=false;graphDragging=false;graphMovingNode=null;graphReturnTicks=0;
        graphDraftKind=null;graphDraftRecipe=-1;graphRecipePage=0;graphPicking=false;graphDetailScroll=0;
        cancelGraphDraft();serialGraphRoute=null;serialRoute=null;serialLoadAttempted=false;pendingReviewNodeId="";pendingReviewRecipeId=null;
        serialLoading=null;serialSaving=null;serialSavingRoute=null;serialRecipeId=-1;serialRecipePicker=true;serialPreviewRecipe=-1;
        serialOrderDraft=null;serialPreviewRoute=null;serialPreviewBase=null;serialPreviewNode=null;
        serialSaveError="";serialSaveFailure="";serialDestination="";serialAfterSave="";
        serialSavingOrder=false;serialFailedOrder=false;
        serialRecovery=null;serialRecoveryExpected=null;serialConflict=false;serialRecoveringOrder=false;
        serialFailedRoute=null;serialSubmittedDraft=null;serialSubmittedAmount=null;
        objectView=null;objectLayout=null;objectMenuBindings=null;objectMenuMarker=null;worldScene=null;sceneBindings=null;sceneMarker=null;objectPurposeChosen=false;
        treeFlow.close();treeLayout=null;overviewLayout=null;treeLeaf=false;treeIngredient="";treeMachineOutputs=Collections.emptyMap();
        treeCircuitDefaults=Collections.emptyMap();
        serialTreeScope=null;
        serialLegacyEligible=false;
        if(tree!=null){tree.restore();}
    }
    private boolean ensureCurrentTree()throws ReflectiveOperationException {
        Object source=tree.screen();
        if(tree.valid(source)){return true;}
        if(!tree.inputFailure().isEmpty()||!sameTreePlan(source)){return false;}
        // NEI 可以重建等价的 math，仅在对象变化时严格复核一次并重新绑定。
        tree.bind(source,bindings.plan);treeRebindCount++;
        return true;
    }
    private void tickTree()throws Exception {
        if(!treeFlow.active()){return;}
        if(session.phase()==ConfigurationSession.Phase.CLOSED){stopTree();return;}
        if(approachTarget!=null||treeFlow.phase()==TreeConfigurationFlow.Phase.CONTAINER){return;}
        Object screen=ui.screen();
        if(!ensureCurrentTree()){
            String failure=tree.inputFailure();exit();
            if(failure.isEmpty()){notice="合成树已变化，请重新进入树配置";}
            else{notice="树输入接口不可用，配置已退出；任务仍暂停";log.warn("树输入接线失败：{}",failure);}
            ui.chat(notice);return;
        }
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.RETURNING){
            if(screen!=null){exit();return;}
            if(treeFlow.settleObject()){showObjectPanel();}return;
        }
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.STARTING){
            if(screen!=null){exit();return;}
            if(session.editing()){
                treeFlow.ready();page=Page.NODE;if(logisticsGraphEnabled){showGraph();}else{resumeTree();}
                if(autoRestorePending){autoRestorePending=false;restoreBindings();}
            }
            return;
        }
        if(graphScreen!=null&&treeFlow.phase()==TreeConfigurationFlow.Phase.READING&&screen!=null
                &&"net.minecraft.client.gui.GuiIngameMenu".equals(screen.getClass().getName())){
            treeFlow.returned();treeFlow.select();
            if(profileOriginalDraft!=null){ui.display(null);returnToProfile();return;}
            if(serialPicking){ui.display(null);cancelSerialPick();return;}
            cancelGraphDraft();restoreGraphSelection();notice="已取消尚未提交的编辑；先前保存配置保留";showGraph();return;
        }
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.READING&&host.remoteReading(readRequest)){return;}
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.GRAPH){
            if(recipeViewRoot!=null){
                if(neiConfigurationShortcuts.owns(screen,recipeViewRoot,graphScreen)){recipeViewPage=screen;return;}
                if(screen==graphScreen){returnFromRecipeView(graphScreen);}
                closeRecipeViewInput();
            }
            if(graphReturnTicks>0&&catalystSlotIdentity!=null&&screen!=null
                    &&"net.minecraft.client.gui.GuiIngameMenu".equals(screen.getClass().getName())){
                graphReturnTicks=0;ui.display(null);cancelSerialPick();return;
            }
            if(graphReturnTicks>0&&screen==null){
                if(--graphReturnTicks==0){
                    if(catalystSlotIdentity!=null){continueCatalystSlots();}else{showGraph();}
                }
                return;
            }
            if(screen!=graphScreen){exit();}
            else if(remoteSlotRead!=null&&graphCurrent()){observeRemoteSlot();}
            return;
        }
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.WORLD&&screen!=null&&"net.minecraft.client.gui.GuiIngameMenu".equals(screen.getClass().getName())){
            ui.display(null);treeFlow.returned();
            if(serialPicking){returnFromSerialPick(true);return;}
            if(profileOriginalDraft!=null){returnToProfile();return;}
            notice="已取消世界点选；原绑定保留";if(graphScreen!=null){cancelGraphDraft();restoreGraphSelection();showGraph();}else{resumeTree();}return;
        }
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.OBJECT){if(!ownsObjectPanel()){exit();}return;}
        if(treeFlow.phase()==TreeConfigurationFlow.Phase.TREE){if(screen!=tree.screen()){exit();}}
        else if(screen!=null){exit();}
    }
    private void resumeTree()throws Exception {
        if(!treeFlow.active()||!bindingContext(host.snapshot())){return;}
        Object source=tree.screen();
        if(!sameTreePlan(source)){exit();notice="树路线或数量已变化，请重新进入配置";ui.chat(notice);return;}
        if(ui.screen()!=null&&ui.screen()!=source){exit();return;}
        if(ui.screen()!=source){
            Object search=NativeUi.field(source.getClass(),"searchField").get(source);
            String text=String.valueOf(NativeUi.method(search.getClass(),new Class<?>[0],"getText","func_146179_b").invoke(search));
            boolean focused=Boolean.TRUE.equals(NativeUi.method(search.getClass(),new Class<?>[0],"isFocused","func_146206_l").invoke(search));
            resumingTree=source;
            try{ui.display(source);}finally{resumingTree=null;}
            Object restored=NativeUi.field(source.getClass(),"searchField").get(source);
            NativeUi.method(restored.getClass(),new Class<?>[]{String.class},"setText","func_146180_a").invoke(restored,text);
            NativeUi.method(restored.getClass(),new Class<?>[]{boolean.class},"setFocused","func_146195_b").invoke(restored,focused);
        }
        // 原树init可能重建画布；只有再次核对相同冻结计划后才重新绑定对象。
        if(!tree.valid(source)){if(!sameTreePlan(source)){exit();return;}tree.bind(source,bindings.plan);}
    }
    private boolean sameTreePlan(Object source)throws ReflectiveOperationException {
        Object[] identity=nativeIdentity();Map<String,Object> state=host.snapshot();
        RecipeTreeSnapshot current=captureTreeSnapshot(source,java.util.UUID.randomUUID().toString());
        requireNativeIdentity(identity,state);
        return current.matchesConfigurationTree(bindings.plan,workbenchChoices)
                &&serialTreeScope!=null&&serialTreeScope.equals(NeiSupplyCatalog.treeScope(source));
    }
    static boolean configurationNodeAvailable(ExecutionPlan plan,int nodeId){
        if(plan==null){return false;}
        if(plan.stockOnlyNodes.containsKey(nodeId)||plan.stockOnlyTargets.containsKey(nodeId)){return true;}
        for(ExecutionPlan.Step step:plan.treeSteps){if(step.node.id==nodeId){return true;}}
        return false;
    }
    static boolean matchingMachineOutputs(Map<Integer,NeiPlanAdapter.MachineOutputs> expected,Map<Integer,NeiPlanAdapter.MachineOutputs> actual){
        if(!expected.keySet().equals(actual.keySet())){return false;}
        for(Map.Entry<Integer,NeiPlanAdapter.MachineOutputs> entry:expected.entrySet()){
            NeiPlanAdapter.MachineOutputs before=entry.getValue(),after=actual.get(entry.getKey());
            if(!before.items.equals(after.items)||!before.fluids.equals(after.fluids)){return false;}
        }
        return true;
    }
    static boolean matchingRouteChoices(List<WorkbenchSelection> expectedWorkbench,List<GenericMachineSelection> expectedMachine,
            List<WorkbenchSelection> actualWorkbench,List<GenericMachineSelection> actualMachine){
        if(expectedWorkbench.size()!=actualWorkbench.size()||expectedMachine.size()!=actualMachine.size()){return false;}
        for(int i=0;i<expectedWorkbench.size();i++){
            WorkbenchSelection a=expectedWorkbench.get(i),b=actualWorkbench.get(i);
            if(a.nodeId!=b.nodeId||!a.recipeKey.equals(b.recipeKey)||!a.grid.equals(b.grid)||!a.returnsPerRun.equals(b.returnsPerRun)){return false;}
        }
        for(int i=0;i<expectedMachine.size();i++){
            GenericMachineSelection a=expectedMachine.get(i),b=actualMachine.get(i);
            if(a.nodeId!=b.nodeId||!a.recipeKey.equals(b.recipeKey)){return false;}
        }
        return true;
    }
    /** 逐节点保留同计划合格炉选择；混合树中的其它路线不清除这些选择。 */
    static List<FurnaceSelection> legacyFurnaceChoices(NeiPlanAdapter.RouteSelections routes){
        if(routes.machines.isEmpty()){return Collections.emptyList();}
        List<FurnaceSelection> result=new ArrayList<FurnaceSelection>();
        for(GenericMachineSelection selected:routes.machines){
            try{
                com.google.gson.JsonObject key=com.google.gson.JsonParser.parseString(selected.recipeKey).getAsJsonObject();
                if(!key.has("handlerName")||!"codechicken.nei.recipe.FurnaceRecipeHandler".equals(key.get("handlerName").getAsString())
                        ||selected.requiresFluidConfiguration){continue;}
                result.add(FurnaceSelection.fromCapturedNode(routes.plan,selected.nodeId));
            }catch(IllegalArgumentException|IllegalStateException|com.google.gson.JsonParseException invalid){/* 当前节点不合格，保留同树其它合格炉节点。 */}
        }
        return Collections.unmodifiableList(result);
    }
    static boolean matchingTreePlan(ExecutionPlan expected,ExecutionPlan actual){
        return expected!=null&&actual!=null&&expected.snapshotId.equals(actual.snapshotId)&&expected.sameTreeAndScope(actual);
    }
    private void restoreSelectedSlots(){
        clearRead();if(marker()==null){return;}
        if(roleIndex==0){return;}
        if(roleIndex==2){
            TaskConfiguration.Endpoint station=scopedEndpoint(bindings,node().id,2);ConfigurationDraft.Marker at=marker();
            if(!bindings.furnaces.containsKey(node().id)&&!bindings.genericMachines.containsKey(node().id)){return;}
            if(station!=null&&station.dimension==at.dimension&&station.x==at.x&&station.y==at.y&&station.z==at.z){selectedSlots.addAll(bindings.machineInput(node().id).materials.keySet());selectedSlots.addAll(bindings.machineOutputSlots(node().id));}
            return;
        }
        ConfigurationDraft.Marker at=marker();TaskConfiguration.Role role=roleIndex==0?TaskConfiguration.Role.SOURCE:TaskConfiguration.Role.DEPOSIT;
        for(TaskConfiguration.Binding binding:bindings.bindings){TaskConfiguration.Endpoint e=binding.endpoint;
            if(binding.stepNodeId==node().id&&binding.role==role&&e.dimension==at.dimension&&e.x==at.x&&e.y==at.y&&e.z==at.z){selectedSlots.add(e.slot);}}
    }
    static TaskConfiguration.Endpoint scopedEndpoint(StationBindings value,int nodeId,int role){
        if(role==0&&value.sharedStorage){return value.storageContainers.isEmpty()?null:value.storageContainers.get(0);}
        if(role==2){
            if(value.genericMachines.containsKey(nodeId)){return value.genericMachines.get(nodeId);}
            return value.furnaces.containsKey(nodeId)?value.furnaces.get(nodeId):value.workbenches.get(nodeId);
        }
        TaskConfiguration.Role selectedRole=role==0?TaskConfiguration.Role.SOURCE:TaskConfiguration.Role.DEPOSIT;
        for(TaskConfiguration.Binding binding:value.bindings){if(binding.stepNodeId==nodeId&&binding.role==selectedRole){return binding.endpoint;}}
        return null;
    }
    private void selectScopedMarker(){
        selected=-1;TaskConfiguration.Endpoint endpoint=scopedEndpoint(bindings,node().id,roleIndex);
        if(endpoint==null||draft==null){return;}
        for(int i=0;i<draft.markers.size();i++){ConfigurationDraft.Marker at=draft.markers.get(i);
            if(at.dimension==endpoint.dimension&&at.x==endpoint.x&&at.y==endpoint.y&&at.z==endpoint.z){selected=i;return;}}
    }
    private boolean treeClick(int x,int y)throws Exception {
        if(!treeFlow.canEdit(ui.screen())){return false;}
        if(overviewLayout==null){return false;}
        boolean panel=x>=overviewLayout.left&&x<overviewLayout.left+overviewLayout.panelWidth*overviewLayout.zoom&&y>=overviewLayout.top&&y<overviewLayout.top+overviewLayout.panelHeight*overviewLayout.zoom;
        if(!panel&&tree.recipeBadge(x,y)){treeBadgeClicks++;treeLastClick="FROZEN_RECIPE_BADGE";notice="配方已冻结；退出配置后调整路线";return true;}
        NeiTreeBridge.Hit hit=panel?null:tree.hit(x,y);
        if(!panel&&hit==null){return false;}
        // 只有用户配置动作才重新核整棵树；绘制不扫描配方或世界。
        if(!sameTreePlan(tree.screen())){exit();notice="合成树路线或数量已变化，请重新配置";ui.chat(notice);return true;}
        if(saving!=null||bindingSaving!=null||restoring!=null){notice="配置仍在读写，请等待结果";return true;}
        if(hit!=null){
            if(!configurationNodeAvailable(bindings.plan,hit.nodeId)){
                notice="当前树节点物品身份不可读，未打开节点编辑";ui.chat(notice);return true;
            }
            treeNodeClicks++;treeLastClick="NODE_"+hit.nodeId+(hit.leaf?"_SOURCE":"_RECIPE");
            treeFlow.select();for(int i=0;i<bindings.plan.steps.size();i++){if(bindings.plan.steps.get(i).node.id==hit.nodeId){nodeIndex=i;break;}}
            treeLeaf=hit.leaf;treeIngredient=hit.ingredientIdentity;page=Page.NODE;clearRead();nativeOpenPending=false;objectPurposeChosen=false;
            notice=hit.leaf?"共享仓储对整份计划生效":"已选择当前产物";
            if(marker()!=null){showObjectPanel();}return true;
        }
        for(WorldConfigurationPanel.Button button:overviewLayout.buttons){
            if(button.contains(x,y)&&button.enabled){overviewAction(button.action);break;}
        }
        return true;
    }
    static int treeSlotAt(TreeConfigurationLayout layout,int role,boolean furnace,int x,int y){
        return role==0?-1:furnace?layout.furnaceSlotAt(x,y):layout.slotAt(x,y);
    }
    private void treeAction(int id)throws Exception {
        if(id==4){enterWorldSelection();return;}
        if(id<=3||id==5||id==6||id==7||id==8||id==12){
            if(marker()!=null){objectPurposeChosen=false;page=Page.NODE;showObjectPanel();}else{enterWorldSelection();}return;
        }
        if(id<=2){if(roleIndex==id){return;}treeFlow.select();roleIndex=id;page=Page.NODE;selectScopedMarker();restoreSelectedSlots();notice="用途："+roleLabel();return;}
        if(id==3){notice="在加工站用途配置输入和输出；返还路径尚未接通";return;}
        if(id==13){exit();return;}
        if(id==11){treeFlow.select();draft=baseline;bindings=bindingBaseline;page=Page.NODE;selectScopedMarker();restoreSelectedSlots();notice="已取消未保存修改；任务仍暂停";return;}
        if(id==10){restoreBindings();return;}
        if(id==9){saveBindings();return;}
        if(id==12){page=Page.NODE;clearRead();notice="请选择树节点或用途";return;}
        if(id==4){
            if(roleIndex==2&&!stationChoice()){notice="当前节点加工站尚未认证";return;}
            session.usePlayer();
            treeFlow.world();tree.restore();ui.display(null);notice="左键点选对象（或按标记键）；配置键返回原树";return;
        }
        if(id==5){
            if(marker()==null){notice="请先在世界中选择对象";return;}
            if(roleIndex==2&&machineRoute()){openNativeMachine();return;}
            Page next=rolePage();
            if(page!=next){restoreSelectedSlots();}page=next;requestRead(false);return;
        }
        if(id==6||id==7){if(roleIndex==0){if(id==6){removeStorage();}return;}if(page==Page.FURNACE&&id==7){pageAction(3);return;}if(page!=Page.SLOTS){notice="先读取实际箱子槽位";return;}pageAction(id==6?27:28);return;}
        if(id==8){if(page==Page.STORAGE){pageAction(1);}else if(page==Page.SLOTS){pageAction(30);}else if(page==Page.FURNACE){pageAction(5);}else if(page==Page.WORKBENCH){pageAction(1);}else{notice="先选择世界对象并核验";}}
    }
    private WorldConfigurationPanel.View overviewView(){
        List<WorldConfigurationPanel.Action> actions=new ArrayList<WorldConfigurationPanel.Action>();
        if(bindings.plan.steps.size()>1){Collections.addAll(actions,WorldConfigurationPanel.Action.PREVIOUS_NODE,WorldConfigurationPanel.Action.NEXT_NODE);}
        Collections.addAll(actions,WorldConfigurationPanel.Action.CHOOSE_OTHER,WorldConfigurationPanel.Action.CLOSE);
        if(persistenceFailed){actions.add(WorldConfigurationPanel.Action.RETRY_SAVE);actions.add(WorldConfigurationPanel.Action.DISCARD_EDIT);}
        Set<WorldConfigurationPanel.Action> enabled=java.util.EnumSet.copyOf(actions);
        if(!canSaveBindings(bindings)){enabled.remove(WorldConfigurationPanel.Action.SAVE_PLAN);}
        if(saving!=null||bindingSaving!=null||restoring!=null){enabled.clear();}
        return new WorldConfigurationPanel.View("计划总览",node().output,itemLabel(node().output)+" ×"+node().target,
                "选择产物后，回到世界配置对象",java.util.Arrays.asList(recipeRateLabel(bindings.plan,node().outputPerRun,
                        node().outputKind==ExecutionPlan.OutputKind.FLUID_MB?"mB":"件"),"共享仓储 "+bindings.storageCount()+" 处",nodeSummary(node().id)),notice,
                actions,enabled,Collections.<WorldConfigurationPanel.Slot>emptyList(),Collections.<Integer>emptySet());
    }
    private void overviewAction(WorldConfigurationPanel.Action action)throws Exception {
        switch(action){
            case PREVIOUS_NODE:case NEXT_NODE:
                treeFlow.select();clearRead();nativeOpenPending=false;objectPurposeChosen=false;
                nodeIndex=Math.floorMod(nodeIndex+(action==WorldConfigurationPanel.Action.PREVIOUS_NODE?-1:1),bindings.plan.steps.size());notice="已选择产物 "+itemLabel(node().output);return;
            case CONFIRM:if(marker()==null){enterWorldSelection();}else{showObjectPanel();}return;
            case CHOOSE_OTHER:enterWorldSelection();return;
            case RETRY_SAVE:saveBindings();return;
            case DISCARD_EDIT:discardUnsaved();return;
            case CLOSE:finishTreeConfiguration();return;
            default:return;
        }
    }
    private void drawTree(int mouseX,int mouseY)throws Exception {
        if(overviewLayout==null){return;}
        refreshTreeStates();treeRenderer.nodeMarks(tree.points(),treeStates,node().id,Math.max(0,overviewLayout.left-8));
        objectPanel.draw(overviewLayout,overviewView(),mouseX,mouseY);
    }
    private boolean treeActionReady(int id){
        if(saving!=null||bindingSaving!=null||restoring!=null){return false;}
        boolean read=readResult!=null&&readResult.error.isEmpty();
        if(id==2){return stationChoice();}
        if(id==4){return roleIndex!=2||stationChoice();}
        if(id==5){return marker()!=null;}
        if(id==6||id==7){return roleIndex==0?id==6&&storageContains(bindings,marker()):page==Page.FURNACE?id==7&&furnaceReadReady():page==Page.SLOTS&&read&&inventorySize()>0;}
        if(id==8){return roleIndex==0?storageReadReady()&&!storageContains(bindings,marker()):page==Page.FURNACE?furnaceReadReady()&&furnaceSlotsReady(selectedSlots):page==Page.WORKBENCH?read&&readResult.workbenchValidated:page==Page.SLOTS&&read&&inventorySize()>0&&(!selectedSlots.isEmpty()||scopedBindingCount()>0);}
        if(id==9){return canSaveBindings(bindings);}
        if(id==11){return bindings!=bindingBaseline||draft!=baseline;}
        if(id==12){return page!=Page.NODE;}
        return true;
    }
    private String nodeSummary(int id){
        return treeSummaries.containsKey(id)?treeSummaries.get(id):"配置待核验";
    }
    private void refreshTreeStates(){
        if(treeStatusBindings==bindings&&treeStatusBaseline==bindingBaseline){return;}
        Map<Integer,List<Object>> current=scopeData(bindings),saved=scopeData(bindingBaseline);
        Set<Integer> configured=new java.util.HashSet<Integer>(bindings.backpackConfiguredNodeIds());
        Map<Integer,String> states=new java.util.LinkedHashMap<Integer,String>(),summaries=new java.util.LinkedHashMap<Integer,String>();
        for(ExecutionPlan.Step step:bindings.plan.steps){int id=step.node.id;
            boolean fluidStation=false;for(TaskConfiguration.FluidBinding binding:bindings.fluidBindings){fluidStation|=binding.stepNodeId==id&&binding.role!=TaskConfiguration.Role.SOURCE;}
            boolean machine=bindings.furnaces.containsKey(id)||bindings.genericMachines.containsKey(id)||fluidStation,bench=bindings.workbenches.containsKey(id)||machine;
            boolean input=!machine||new java.util.HashSet<String>(bindings.machineInput(id).materials.values()).equals(step.node.inputsPerRun.keySet());
            boolean output=!machine||step.node.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT&&!bindings.machineOutputSlots(id).isEmpty();
            if(step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){for(TaskConfiguration.FluidBinding binding:bindings.fluidBindings){output|=binding.stepNodeId==id&&binding.role==TaskConfiguration.Role.OUTPUT&&binding.fluidIdentity.equals(step.node.output);}}
            boolean fluid=true;
            for(String identity:step.node.fluidInputsMbPerRun.keySet()){
                boolean fluidSource=false,fluidInput=false;
                for(TaskConfiguration.FluidBinding binding:bindings.fluidBindings){if(binding.stepNodeId==id&&binding.fluidIdentity.equals(identity)){
                    fluidSource|=binding.role==TaskConfiguration.Role.SOURCE;fluidInput|=binding.role==TaskConfiguration.Role.INPUT;
                }}
                fluid&=fluidInput;
            }
            boolean complete=bench&&input&&output&&fluid;
            states.put(id,!configured.contains(id)?"未配置":!current.get(id).equals(saved.get(id))?"未保存":complete?"已配置":"需处理");
            boolean workbenchNode=false;for(WorkbenchSelection selected:workbenchChoices){if(selected.nodeId==id){workbenchNode=true;break;}}
            summaries.put(id,complete?(machine?"输入与输出检测已配置":"已配置，执行前重新核验"):"缺项："+(!bench?(workbenchNode?"工作台 ":"机器 "):"")+(!input?"输入 ":"")+(!output?"输出检测 ":"")+(!fluid?"流体端口":""));
        }
        treeStates=Collections.unmodifiableMap(states);treeSummaries=Collections.unmodifiableMap(summaries);treeStatusBindings=bindings;treeStatusBaseline=bindingBaseline;
    }
    private static Map<Integer,List<Object>> scopeData(StationBindings value){
        Map<Integer,List<Object>> scopes=new java.util.LinkedHashMap<Integer,List<Object>>();if(value==null){return scopes;}
        if(value.sharedStorage||!value.fluidStores().isEmpty()){
            List<Object> pool=new ArrayList<Object>();for(TaskConfiguration.Endpoint container:value.storageContainers){pool.add(container.toData());}
            value.fluidStores().forEach(store->pool.add(store.toData()));
            for(ExecutionPlan.Step step:value.plan.steps){List<Object> scope=new ArrayList<Object>();scope.add("plan-shared-storage");scope.add(pool);scopes.put(step.node.id,scope);}
        }
        for(TaskConfiguration.Binding binding:value.bindings){List<Object> scope=scopes.get(binding.stepNodeId);if(scope==null){scope=new ArrayList<Object>();scopes.put(binding.stepNodeId,scope);}scope.add(binding.toData());}
        for(TaskConfiguration.FluidBinding binding:value.fluidBindings){scopes.computeIfAbsent(binding.stepNodeId,unused->new ArrayList<Object>()).add(binding.toData());}
        for(Map.Entry<Integer,TaskConfiguration.Endpoint> bench:value.workbenches.entrySet()){List<Object> scope=scopes.get(bench.getKey());if(scope==null){scope=new ArrayList<Object>();scopes.put(bench.getKey(),scope);}scope.add(bench.getValue().toData());}
        Map<Integer,TaskConfiguration.Endpoint> machines=new java.util.LinkedHashMap<Integer,TaskConfiguration.Endpoint>(value.furnaces);
        machines.putAll(value.genericMachines);
        for(Map.Entry<Integer,TaskConfiguration.Endpoint> machine:machines.entrySet()){
            List<Object> scope=scopes.computeIfAbsent(machine.getKey(),unused->new ArrayList<Object>());
            scope.add(machine.getValue().toData());scope.add(value.machineInput(machine.getKey()).toData());
            if(value.genericMachineOutputs.containsKey(machine.getKey())){scope.add(value.genericMachineOutputs.get(machine.getKey()).toData());}
            scope.add(new ArrayList<Integer>(value.machineOutputSlots(machine.getKey())));
            scope.add(value.machineOutputIdentity(machine.getKey()));
            SlotSelectionRange range=value.machineOutputRange(machine.getKey());
            scope.add(range==null?"unconfigured":range.mode.name());scope.add(range==null?Collections.emptyList():range.selected);
        }
        return scopes;
    }
    private void installImport(GuiScreenEvent.InitGuiEvent.Post event,Object screen)throws ReflectiveOperationException {
        if(screen==null||!"codechicken.nei.bookmark.tree.GuiCraftingTree".equals(screen.getClass().getName())){return;}
        if(!treeFlow.active()){try{ensureTreeSavedConfiguration(screen);}catch(ReflectiveOperationException|RuntimeException|LinkageError rejected){notice="本树保存配置未能识别："+rootMessage(rejected)+"；请核对路线或重新配置";taskControls.rememberSaved(null,"");}}
        Object raw=event.getClass().getField("buttonList").get(event);if(!(raw instanceof List<?>)){return;}
        if(screen==importScreen&&importButton!=null){List.class.getMethod("remove",Object.class).invoke(raw,importButton);}
        importScreen=null;importButton=null;
        List<?> buttons=(List<?>)raw;taskControls.clearEntry(screen,buttons);
        int width=ui.width(screen);if(width<114||ui.height(screen)<26){return;}
        List<int[]> excluded=new ArrayList<int[]>();
        for(Object existing:buttons){if(ui.buttonVisible.getBoolean(existing)){excluded.add(new int[]{ui.buttonX.getInt(existing),ui.buttonY.getInt(existing),ui.buttonWidthField.getInt(existing),ui.buttonHeight.getInt(existing)});}}
        // 搜索框不属于 buttonList，保留原右边界，在紧凑窗口让出部分宽度。
        Object search=NativeUi.field(screen.getClass(),"searchField").get(screen);
        Field searchX=NativeUi.field(search.getClass(),"xPosition","field_146209_f");
        Field searchWidth=NativeUi.field(search.getClass(),"width","field_146218_h");
        int searchLeft=searchX.getInt(search), originalSearchWidth=searchWidth.getInt(search);
        int[] searchBounds={searchLeft-2,NativeUi.field(search.getClass(),"yPosition","field_146210_g").getInt(search)-2,
                originalSearchWidth+4,NativeUi.field(search.getClass(),"height","field_146219_i").getInt(search)+4};
        excluded.add(searchBounds);
        // NEI 居中绘制实际翻译后的标题，预留真实字宽即可。
        String title=(String)Class.forName("codechicken.nei.NEIClientUtils")
                .getMethod("translate",String.class,Object[].class)
                .invoke(null,"bookmark.tree.title",new Object[0]);
        Object font=ui.font.get(ui.minecraft);
        int titleWidth=((Number)ui.widthText.invoke(font,title)).intValue();
        excluded.add(new int[]{width/2-titleWidth/2-4,0,titleWidth+8,26});
        String label=treeFlow.owns(screen)?"退出":"配置";
        int configurationWidth=((Number)ui.widthText.invoke(font,label)).intValue()+10;
        int taskWidth=Math.max(((Number)ui.widthText.invoke(font,TaskControlClient.startButtonLabel())).intValue(),
                ((Number)ui.widthText.invoke(font,"暂停自动任务")).intValue())+10;
        TreeEntryPlacement placement=TreeEntryPlacement.fit(width,excluded,configurationWidth,taskWidth);
        if(placement==null&&originalSearchWidth>28){
            searchBounds[0]=searchLeft+originalSearchWidth-30;searchBounds[2]=32;
            placement=TreeEntryPlacement.fit(width,excluded,configurationWidth,taskWidth);
            if(placement!=null){
                searchX.setInt(search,searchBounds[0]+2);
                searchWidth.setInt(search,28);
            }
        }
        if(placement==null){placement=TreeEntryPlacement.stacked(width,ui.height(screen),excluded,configurationWidth,taskWidth);}
        if(placement==null){
            notice="NEI 顶栏空间不足，请放大窗口后配置";
            return;
        }
        importScreen=screen;
        importButton=ui.button(21843,placement.configurationX,placement.y,placement.configurationWidth,16,label);
        List.class.getMethod("add",Object.class).invoke(raw,importButton);
        taskControls.installEntry(event,screen,placement.taskX,placement.taskY,taskWidth,16);
    }
    static final class TreeEntryPlacement {
        final int configurationX,configurationWidth,taskX,y,taskY;
        TreeEntryPlacement(int configurationX,int configurationWidth,int taskX,int y){
            this(configurationX,configurationWidth,taskX,y,y);
        }
        TreeEntryPlacement(int configurationX,int configurationWidth,int taskX,int y,int taskY){
            this.configurationX=configurationX;this.configurationWidth=configurationWidth;this.taskX=taskX;this.y=y;this.taskY=taskY;
        }
        static TreeEntryPlacement stacked(int width,int height,List<int[]> excluded,int configurationWidth,int taskWidth){
            // 窄窗按两行保留双入口，仍逐矩形避开原生按钮和搜索框。
            if(width<Math.max(configurationWidth,taskWidth)+16){return null;}
            for(int first=30;first+36<=height-4;first+=20){
                for(int x=8;x+Math.max(configurationWidth,taskWidth)<=width-8;x++){
                    if(freeAt(x,first,configurationWidth,excluded)&&freeAt(x,first+20,taskWidth,excluded)){
                        return new TreeEntryPlacement(x,configurationWidth,x,first,first+20);
                    }
                }
            }
            return null;
        }
        static TreeEntryPlacement fit(int width,List<int[]> excluded,int configurationWidth,int taskWidth){
            int task=freeRight(width,excluded,taskWidth);
            if(task<ConfigurationGraphLayout.SERIAL_RETURN_X+ConfigurationGraphLayout.SERIAL_RETURN_WIDTH){return null;}
            for(int x=8;x+configurationWidth+4<=task;x++){
                if(free(x,configurationWidth,excluded)){return new TreeEntryPlacement(x,configurationWidth,task,8);}
            }
            return null;
        }
        private static int freeRight(int width,List<int[]> excluded,int span){
            for(int x=width-span-8;x>=8;x--){if(free(x,span,excluded)){return x;}}
            return -1;
        }
        private static boolean free(int x,int width,List<int[]> excluded){
            return freeAt(x,8,width,excluded);
        }
        private static boolean freeAt(int x,int y,int width,List<int[]> excluded){
            for(int[] box:excluded){
                if(x<box[0]+box[2]&&x+width>box[0]&&y<box[1]+box[3]&&y+16>box[1]){return false;}
            }
            return true;
        }
    }
    private void importPlan(Object screen){
        importPlan(screen,"",null,null);
    }
    private void importPlan(Object screen,String reviewNodeId,Integer reviewRecipeId,ExecutionPlan reviewPlan){
        if(configurationEntry!=null){taskControls.entryNotice("正在确认原容器可安全关闭，请勿重复点击");return;}
        if(treeSavedLoading!=null||treeSavedGate.configurationReadPending()){
            notice="本树保存配置仍在读取；请稍候再打开配置";taskControls.entryNotice(notice);return;
        }
        try{
            if(saving!=null||bindingSaving!=null||session.phase()!=ConfigurationSession.Phase.CLOSED){throw new IllegalStateException("请先完成或取消当前编辑，等待保存结果");}
            if(ui.screen()!=screen||!NeiTreeBridge.isTreeScreen(screen)){throw new IllegalStateException("当前合成树已经变化");}
            Map<String,Object> state=host.snapshot();String readiness=TaskControlClient.hostReadinessReason(state);
            if(!readiness.isEmpty()){throw new IllegalStateException(readiness);}
            Object[] identity=nativeIdentity();
            Object sourceGroup=NeiSupplyCatalog.nativeTreeGroup(screen);String sourceScope=NeiSupplyCatalog.knownTreeScope(screen);
            if(sourceScope==null){sourceScope=NeiSupplyCatalog.openGroup(screen).scope;}
            RecipeTreeSnapshot snapshot=captureTreeSnapshot(screen,java.util.UUID.randomUUID().toString());
            StationBindings existing=taskControls.savedForConfiguration(snapshot,sourceScope);
            NeiPlanAdapter.RouteSelections routes=reviewPlan==null?configurationRoutes(snapshot,existing,
                    ()->captureTreeRoutes(screen,snapshot.snapshotId,"配置投入用量",true)):
                    captureTreeRoutes(screen,snapshot.snapshotId,"定位问题配方",true);
            if(reviewPlan!=null&&(!reviewPlan.sameTreeAndScope(routes.plan)||!snapshot.matchesConfigurationTree(routes.plan,routes.workbenches))){
                throw new IllegalStateException("问题所在书签组的配方或数量已变化，请重新核对");
            }
            if(!sameEntrySource(sourceGroup,sourceScope,NeiSupplyCatalog.nativeTreeGroup(screen),NeiSupplyCatalog.knownTreeScope(screen))){
                throw new IllegalStateException("捕获期间书签组内容已变化；未启动配置");
            }
            requireNativeIdentity(identity,state);
            ConfigurationContainerHandoff handoff=ConfigurationContainerHandoff.forEntry(ui.minecraft,TreeWindowTransactions.current(ui.minecraft));
            ConfigurationContainerHandoff.ModularOrigin origin=handoff.modularOrigin(screen);
            String request=host.requestTreeEntry(string(state,"worldKey"),string(state,"episode"),string(state,"playerUuid"),
                    ((Number)state.get("dimension")).intValue(),origin,handoff.placeholder(),false);
            if(request==null){throw new IllegalStateException("当前控制权忙或窗口尚未关闭；请查看原处提示");}
            configurationEntry=new PendingConfigurationEntry(screen,snapshot,routes,state,request,reviewNodeId,reviewRecipeId,handoff,sourceGroup,sourceScope);
            tree.blockInput(screen);blockedEntryScreen=screen;
            notice="正在核对原容器、光标和拖拽；未关闭窗口、未移动物品";taskControls.entryNotice(notice);
        }catch(Exception|LinkageError error){notice="配置未开始："+String.valueOf(error.getMessage());taskControls.entryNotice(notice);try{ui.chat(notice);}catch(ReflectiveOperationException ignored){log.warn(notice,error);}}
    }
    private void reviewSerialRoute(String nodeId){
        reviewSerialRoute(nodeId,Collections.emptyMap());
    }
    static boolean sameProblemReview(String nodeId,Map<String,Object> summary,Map<String,Object> current){
        if(summary.get("bindingReview") instanceof BindingReview){
            if(!(summary.get("bindingReviewIndex") instanceof Integer)){return false;}
            current=((BindingReview)summary.get("bindingReview")).selection((Integer)summary.get("bindingReviewIndex"),current);
            if(current==null){return false;}
        }
        Object recipe=summary.get("problemRecipeId");
        if(!TreeSavedLoadGate.ready(current)||!Boolean.FALSE.equals(current.get("serialRouteRunning"))
                ||Boolean.TRUE.equals(current.get("configuredStartPending"))
                ||!(summary.get("chainReviewToken") instanceof String)||"".equals(summary.get("chainReviewToken"))
                ||!summary.containsKey("problemRecipeId")||recipe!=null&&(!(recipe instanceof Integer)||(Integer)recipe<0)
                ||!(summary.get("problemTreeScope") instanceof String)||"".equals(summary.get("problemTreeScope"))
                ||!java.util.Objects.equals(nodeId,summary.get("problemNodeId"))
                ||summary.get("supplyBookmarkSource")!=current.get("supplyBookmarkSource")){return false;}
        for(String key:new String[]{"worldKey","episode","playerUuid","dimension","chainReviewToken",
                "problemTreeScope","problemRecipeId","problemNodeId"}){
            if(!java.util.Objects.equals(summary.get(key),current.get(key))){return false;}
        }
        return true;
    }
    private void reviewSerialRoute(String nodeId,Map<String,Object> summary){
        Object route=summary.get("serialRoute");
        boolean supply=route instanceof Map<?,?>&&Boolean.TRUE.equals(((Map<?,?>)route).get("supplyFailure"));
        try{
            Object source=ui.screen();
            ExecutionPlan expected=null;
            Integer recipeId=null;
            if(summary.containsKey("problemRecipeId")){
                if(source!=null||!sameProblemReview(nodeId,summary,host.supplyUiSnapshot())){
                    throw new IllegalStateException("问题报告已过期");
                }
                String scope=(String)summary.get("problemTreeScope");
                recipeId=(Integer)summary.get("problemRecipeId");
                Object child=summary.get("supplyBookmarkSource");
                if(child==null){
                    expected=taskControls.reviewPlan(scope);
                    source=taskControls.reviewSource();
                }else{
                    supply=true;
                    if(!(child instanceof NeiSupplyCatalog.Candidate)||!scope.equals(((NeiSupplyCatalog.Candidate)child).treeScope)){
                        throw new IllegalStateException("问题来源不属于该补料任务");
                    }
                    NeiSupplyCatalog.Candidate candidate=(NeiSupplyCatalog.Candidate)child;
                    expected=candidate.plan;source=candidate.reviewScreen();
                }
                if(expected==null||source==null||recipeId!=null&&SerialRecipeConfiguration.recipe(expected,recipeId)==null
                        ||!scope.equals(NeiSupplyCatalog.treeScope(source))){
                    throw new IllegalStateException("原书签组或问题配方已变化");
                }
            }else if(supply){
                Object child=summary.get("supplyBookmarkSource");
                Map<String,Object> current=host.supplyUiSnapshot();
                if(!(child instanceof NeiSupplyCatalog.Candidate)||child!=current.get("supplyBookmarkSource")
                        ||!route.equals(current.get("serialRoute"))||!java.util.Objects.equals(summary.get("episode"),current.get("episode"))){
                    throw new IllegalStateException("原补料任务已失效");
                }
                source=((NeiSupplyCatalog.Candidate)child).reviewScreen();
            }else if(source==null||!NeiTreeBridge.isTreeScreen(source)){
                source=taskControls.reviewSource();
            }
            if(source==null){notice="原合成树不可用，请重新打开该树查看路线";ui.chat(notice);return;}
            // display 会同步触发原树初始化。直接进入配置时由正常交接后的恢复读取一次，避免预读挡住定位。
            openingReviewScreen=source;
            try{ui.display(source);}finally{openingReviewScreen=null;}
            if(summary.containsKey("problemRecipeId")&&(!sameProblemReview(nodeId,summary,host.supplyUiSnapshot())
                    ||!summary.get("problemTreeScope").equals(NeiSupplyCatalog.knownTreeScope(source)))){
                throw new IllegalStateException("打开窗口期间问题报告或书签组已变化");
            }
            if(configurationEntry!=null){throw new IllegalStateException("已有配置正在打开");}
            importPlan(source,nodeId==null?"":nodeId,recipeId,expected);
            if(configurationEntry!=null&&summary.get("bindingReview") instanceof BindingReview){
                configurationEntry.review=(BindingReview)summary.get("bindingReview");
                configurationEntry.issue=(Integer)summary.get("bindingReviewIndex");
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            notice=supply?"无法核实原补料书签组，请从当前书签重新打开":"查看路线暂不可用，请从原合成树打开配置";
            log.warn(notice,error);
            try{ui.chat(notice);}catch(ReflectiveOperationException unavailable){log.warn(notice,unavailable);}
        }finally{
            if(summary.get("bindingReview") instanceof BindingReview&&(configurationEntry==null||configurationEntry.review!=summary.get("bindingReview"))){
                host.dismissBindings((BindingReview)summary.get("bindingReview"));
            }
        }
    }
    private void releaseConfigurationEntry(PendingConfigurationEntry pending){
        if(host.revokeTreeContainerClose(pending.request)&&pending.confirmedOrigin){
            try{pending.handoff.detachTaskParent(pending.screen);}
            catch(ReflectiveOperationException|RuntimeException|LinkageError failure){log.warn("无法清除已关闭的原窗口",failure);}
        }
    }
    private void serviceConfigurationEntry()throws ReflectiveOperationException {
        PendingConfigurationEntry pending=configurationEntry;if(pending==null){return;}
        try{
            Map<String,Object> state=host.snapshot();
            if(ui.screen()!=pending.screen||!pending.matches(state)){
                throw new IllegalStateException("合成树、世界或玩家已变化，原请求已撤销");
            }
            Map<String,Object> result=host.treeContainerCloseStatus(pending.request);
            if("WAITING".equals(result.get("state"))){return;}
            if("CONFIRM_ORIGIN".equals(result.get("state"))){
                if(!pending.confirmedOrigin){
                    verifyConfigurationSource(pending);
                    if(!host.confirmModularTreeClose(pending.request,pending.handoff.modularOrigin(pending.screen))){
                        throw new IllegalStateException("原机器窗口已变化；未关闭窗口");
                    }
                    pending.confirmedOrigin=true;
                }
                return;
            }
            if(!"READY".equals(result.get("state"))&&!"CLIENT_CLOSE".equals(result.get("state"))){throw new IllegalStateException(String.valueOf(result.getOrDefault("reason","原窗口确认已失效")));}
            configurationEntry=null;
            importPlanAfterContainerReady(pending,result);
            pendingBindingReport=pending.review;editingIssue=pending.issue;
            pendingReviewNodeId=pending.reviewNodeId;
            pendingReviewRecipeId=pending.reviewRecipeId;
        }catch(Exception|LinkageError error){
            // 导入在服务器确认之后仍可能失败，撤销原请求才能在同一棵树重试。
            configurationEntry=null;
            if(pending.review!=null){host.dismissBindings(pending.review);}
            releaseConfigurationEntry(pending);
            notice="配置未开始："+String.valueOf(error.getMessage());taskControls.entryNotice(notice);ui.chat(notice);
        }
    }
    private static final class PendingConfigurationEntry {
        BindingReview review;
        int issue;
        final Integer reviewRecipeId;
        final Object screen,sourceGroup;final String sourceScope;final NeiPlanAdapter.RouteSelections routes;final ExecutionPlan plan;final Map<String,Object> identity;final String request,reviewNodeId;
        final RecipeTreeSnapshot snapshot;
        final ConfigurationContainerHandoff handoff;
        boolean confirmedOrigin;
        PendingConfigurationEntry(Object screen,RecipeTreeSnapshot snapshot,NeiPlanAdapter.RouteSelections routes,Map<String,Object> identity,String request,String reviewNodeId,Integer reviewRecipeId,
                ConfigurationContainerHandoff handoff,Object sourceGroup,String sourceScope){
            this.reviewRecipeId=reviewRecipeId;
            this.screen=screen;this.snapshot=snapshot;this.routes=routes;this.plan=routes.plan;this.identity=identity;this.request=request;this.reviewNodeId=reviewNodeId;
            this.handoff=handoff;this.sourceGroup=sourceGroup;this.sourceScope=sourceScope;
        }
        boolean matches(Map<String,Object> state){
            for(String key:new String[]{"worldKey","episode","playerUuid","dimension"}){if(identity.get(key)==null||!identity.get(key).equals(state.get(key))){return false;}}
            return "READY".equals(state.get("hostState"));
        }
    }
    private NeiSupplyCatalog.OpenGroup verifyConfigurationSource(PendingConfigurationEntry entry)throws Exception {
        Object screen=entry.screen;
        NeiSupplyCatalog.OpenGroup source=NeiSupplyCatalog.openGroup(screen);
        if(!sameEntrySource(entry.sourceGroup,entry.sourceScope,NeiSupplyCatalog.nativeTreeGroup(screen),source.scope)){
            throw new IllegalStateException("书签组或路线范围在确认期间已变化；未启动配置");
        }
        RecipeTreeSnapshot currentSnapshot=captureTreeSnapshot(screen,java.util.UUID.randomUUID().toString());
        if(!entry.snapshot.sameTree(currentSnapshot)||!currentSnapshot.matchesConfigurationTree(entry.plan,entry.routes.workbenches)){
            throw new IllegalStateException("确认窗口期间合成树节点、数量或配方身份已变化；未关闭原窗口");
        }
        return source;
    }
    private void importPlanAfterContainerReady(PendingConfigurationEntry entry,Map<String,Object> permit) throws Exception {
        Object screen=entry.screen;
        if(saving!=null||bindingSaving!=null||session.phase()!=ConfigurationSession.Phase.CLOSED){throw new IllegalStateException("请先退出配置或等待保存");}
        if(!tree.inputFailure().isEmpty()){tree.close();tree=createTreeBridge();}
        Map<String,Object> state=host.snapshot();String world=string(state,"worldKey"),episode=string(state,"episode"),player=string(state,"playerUuid");
        String readiness=TaskControlClient.hostReadinessReason(state);
        if(!readiness.isEmpty()){throw new IllegalStateException(readiness);}
        if(world==null||episode==null||player==null||!(state.get("dimension") instanceof Integer)){throw new IllegalStateException("当前世界身份正在重新核对；请原处稍候，未开始配置或任务");}
        Object[] identity=nativeIdentity();
        NeiSupplyCatalog.OpenGroup source=verifyConfigurationSource(entry);
        NeiPlanAdapter.RouteSelections routes=entry.routes;
        ExecutionPlan plan=routes.plan;List<WorkbenchSelection> choices=routes.workbenches;
        List<FurnaceSelection> machines=legacyFurnaceChoices(routes);List<GenericMachineSelection> generic=routes.machines;
        requireNativeIdentity(identity,state);
        StationBindings imported=StationBindings.empty(plan,world,episode,player,((Integer)state.get("dimension")).intValue());
        Map<String,Object> current=host.snapshot();if(!world.equals(current.get("worldKey"))||!episode.equals(current.get("episode"))||!player.equals(current.get("playerUuid"))){throw new IllegalStateException("导入时世界身份变化");}
        if(treeRenderer==null){treeRenderer=new TreeConfigurationRenderer(ui);}
        tree.bind(screen,plan);requireNativeIdentity(identity,state);if(ui.screen()!=screen){throw new IllegalStateException("导入时当前树已变化");}
        ConfigurationContainerHandoff handoff=entry.handoff;
        ConfigurationContainerHandoff.Ticket ticket=handoff.closeEntry(screen,permit,host.remoteSession());
        tree.detachClosedParent(screen);
        bindings=imported;bindingBaseline=imported;autoRestorePending=true;persistenceFailed=false;workbenchChoices=choices;furnaceChoices=machines;machineChoices=generic;nodeIndex=0;roleIndex=0;clearRead();
        treeMachineOutputs=routes.machineOutputs;
        serialTreeScope=source.scope;
        serialLegacyEligible=source.legacyEligible;
        treeCircuitDefaults=routes.circuitDefaults;
        treeHandoff=handoff;treeHandoffTicket=ticket;treeFlow.open(screen);begin();
        if(session.phase()==ConfigurationSession.Phase.CLOSED){
            String failure=session.reason();treeHandoff=null;treeHandoffTicket=null;stopTree();displayReturnedTree(screen);
            throw new IllegalStateException(failure);
        }
        notice="正在核对默认容器和控制权，随后显示本树配置";
    }
    interface ConfigurationRouteCapture { NeiPlanAdapter.RouteSelections capture()throws ReflectiveOperationException; }
    static boolean hasWorkbenchRecipe(ExecutionPlan plan){
        return plan.treeSteps.stream().anyMatch(step->WorkbenchTransaction.isStandardRecipeKey(step.node.recipeKey));
    }
    /** 旧投影只含整批展示量。编辑页优先使用这次书签的单份投入和同槽候选。 */
    static NeiPlanAdapter.RouteSelections configurationRoutes(RecipeTreeSnapshot snapshot,StationBindings existing,
            ConfigurationRouteCapture capture)throws ReflectiveOperationException {
        // 保存的站点只含已绑定工作台，不能据此推断当前树的九格和候选。含工作台时从本次 NEI 原树核验。
        if(existing!=null&&!existing.plan.configurationOnly&&snapshot.matchesConfigurationTree(existing.plan)
                &&!hasWorkbenchRecipe(existing.plan)){
            return NeiPlanAdapter.RouteSelections.configurationPlan(existing.plan,existing.configurationWorkbenchChoices(),
                    existing.configurationMachineChoices(),snapshot);
        }
        NeiPlanAdapter.RouteSelections current;
        try{current=capture.capture();}
        catch(ReflectiveOperationException unavailable){
            // 未物化的树仍能查看和配置，其投影不能作为执行用量。
            return NeiPlanAdapter.RouteSelections.configurationProjection(snapshot);
        }
        if(!snapshot.matchesConfigurationTree(current.plan,current.workbenches)){throw new IllegalStateException("核对配方用量期间合成树发生变化");}
        return current;
    }
    static final class ResolvedConfigurationRoutes {
        final NeiPlanAdapter.RouteSelections routes;final boolean reused;
        ResolvedConfigurationRoutes(NeiPlanAdapter.RouteSelections routes,boolean reused){this.routes=routes;this.reused=reused;}
    }
    static ResolvedConfigurationRoutes resolveConfigurationRoutes(NeiPlanAdapter.ConfigurationCapture capture,Object screen,Object math,Object items,
            ExecutionPlan expectedPlan,ConfigurationRouteCapture recapture)throws ReflectiveOperationException {
        boolean reused=capture.verifyAndConsume(screen,math,items);
        NeiPlanAdapter.RouteSelections routes=reused?capture.routes:recapture.capture();
        if(expectedPlan==null||!expectedPlan.sameTreeAndScope(routes.plan)){
            throw new IllegalStateException("确认窗口期间合成树路线或数量变化；未关闭原窗口");
        }
        return new ResolvedConfigurationRoutes(routes,reused);
    }
    static boolean sameEntrySource(Object expectedGroup,String expectedScope,Object currentGroup,String currentScope){
        return expectedGroup==currentGroup&&java.util.Objects.equals(expectedScope,currentScope);
    }
    /** 普通树打开只恢复纯配置展示，不申请配置租约、读取库存或启动任务。 */
    void ensureTreeSavedConfiguration(Object screen)throws ReflectiveOperationException {
        if(screen==openingReviewScreen||configurationEntry!=null&&screen==configurationEntry.screen){return;}
        Map<String,Object> state=host.snapshot();String episode=string(state,"episode");
        treeSavedGate.observeContext(state);
        if(session.phase()!=ConfigurationSession.Phase.CLOSED||treeSavedLoading!=null||!TreeSavedLoadGate.ready(state)){return;}
        Object math=NativeUi.field(screen.getClass(),"math").get(screen),items=NativeUi.field(math.getClass(),"items").get(math);
        // 同一原树已成功加载时，展示轮询不重复扫描整本。实际保存和启动仍完整核验。
        if(bookmarkObserver!=null&&!bookmarkObserver.needsRefresh()
                &&treeSavedGate.loaded(screen,math,items,state)
                &&java.util.Objects.equals(treeSavedScope,NeiSupplyCatalog.knownTreeScope(screen))){return;}
        String scope=NeiSupplyCatalog.treeScope(screen);
        if(!java.util.Objects.equals(treeSavedScope,scope)){
            treeSavedGate.reset();treeSavedScope=scope;treeSavedProjectionFallback=null;treeSavedSnapshot=null;treeSavedStrictCapture=null;
        }
        if(!treeSavedGate.begin(screen,math,items,state,System.nanoTime())){return;}
        taskControls.rememberSaved(null,"");
        try{
            if(scope==null){treeSavedGate.completed();return;}
            Object[] identity=nativeIdentity();
            RecipeTreeSnapshot snapshot=captureTreeSnapshot(screen,java.util.UUID.randomUUID().toString());
            requireNativeIdentity(identity,state);
            NeiPlanAdapter.RouteSelections routes=NeiPlanAdapter.RouteSelections.configurationProjection(snapshot);
            StationBindings expected=StationBindings.empty(routes.plan,string(state,"worldKey"),episode,string(state,"playerUuid"),((Number)state.get("dimension")).intValue());
            scheduleTreeSavedRead(screen,math,items,expected,routes,scope);
            treeSavedSnapshot=snapshot;treeSavedProjectionFallback=null;treeSavedStrictCapture=null;
            // 捕获和提交成功之后才记为当前请求，早到的树不能永久占用“已加载”标记。
            treeSavedScreen=screen;treeSavedMath=math;treeSavedExpected=expected;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError rejected){treeSavedGate.failed(System.nanoTime());throw rejected;}
    }
    private void scheduleTreeSavedRead(Object screen,Object math,Object items,StationBindings expected,
            NeiPlanAdapter.RouteSelections routes,String scope){
        List<FurnaceSelection> furnaces=legacyFurnaceChoices(routes);
        Path folder=host.stationDirectory(expected.worldKey);
        treeSavedLoadStartedNanos=System.nanoTime();
        treeSavedLoading=files.submit(()->StationBindings.readLatest(folder,expected.plan,expected.worldKey,expected.episode,
                expected.playerUuid,expected.dimension,routes.workbenches,furnaces,routes.machines,scope));
        treeSavedScreen=screen;treeSavedMath=math;treeSavedExpected=expected;
    }
    static StationBindings restoredPreview(StationBindings projected,RecipeTreeSnapshot snapshot,
            NeiPlanAdapter.ConfigurationCapture capture,Object screen,Object math,Object items)throws ReflectiveOperationException {
        // 只为本次任务预览复用核对旧配置时的严格解析。凭证失效仍按原路径重新解析。
        if(capture==null||!capture.verifyAndConsume(screen,math,items)
                ||!snapshot.matchesConfigurationPlan(projected.plan)){return projected;}
        RecipeTreeSnapshot verified=snapshot.withVerifiedWorkbenches(capture.routes.workbenches);
        if(!verified.matches(capture.routes.plan)){return projected;}
        try{return projected.forCurrentTarget(capture.routes.plan,verified);}
        catch(IllegalArgumentException mismatch){return projected;}
    }
    private void observeTreeSavedConfiguration()throws ReflectiveOperationException {
        if(treeSavedLoading==null||!treeSavedLoading.isDone()){return;}
        Future<StationBindings.Latest> future=treeSavedLoading;treeSavedLoading=null;
        long loadStarted=treeSavedLoadStartedNanos;
        StationBindings expected=treeSavedExpected;Map<String,Object> state=host.snapshot();
        Object currentScreen=ui.screen(),currentMath=currentScreen==treeSavedScreen?NativeUi.field(treeSavedScreen.getClass(),"math").get(treeSavedScreen):null;
        Object currentItems=currentMath==treeSavedMath?NativeUi.field(currentMath.getClass(),"items").get(currentMath):null;
        if(expected==null||session.phase()!=ConfigurationSession.Phase.CLOSED
                ||!treeSavedGate.current(currentScreen,currentMath,currentItems,state)){
            treeSavedScreen=null;treeSavedSnapshot=null;treeSavedProjectionFallback=null;treeSavedStrictCapture=null;
            treeSavedGate.failed(System.nanoTime());tracePerformance("树配置只读恢复校验",loadStarted);return;
        }
        try{StationBindings.Latest loaded=future.get();
            if(loaded!=null&&expected.plan.configurationOnly&&!loaded.treeMatched&&treeSavedStrictCapture==null){
                treeSavedProjectionFallback=loaded;
                try{
                    Object[] identity=nativeIdentity();
                    RecipeTreeSnapshot snapshot=captureTreeSnapshot(treeSavedScreen,java.util.UUID.randomUUID().toString());
                    if(treeSavedSnapshot==null||!treeSavedSnapshot.sameTree(snapshot)){
                        throw new IllegalStateException("读取保存配置期间合成树节点、数量或配方身份变化");
                    }
                    NeiPlanAdapter.ConfigurationCapture capture=captureTreeCapture(treeSavedScreen,expected.plan.snapshotId,"核对旧保存路线",false);
                    NeiPlanAdapter.RouteSelections routes=capture.routes;
                    if(!snapshot.matchesConfigurationTree(routes.plan,routes.workbenches)){throw new IllegalStateException("旧保存路线与当前树拓扑不匹配");}
                    requireNativeIdentity(identity,state);
                    if(ui.screen()!=treeSavedScreen||NativeUi.field(treeSavedScreen.getClass(),"math").get(treeSavedScreen)!=currentMath
                            ||NativeUi.field(currentMath.getClass(),"items").get(currentMath)!=currentItems
                            ||!treeSavedGate.current(treeSavedScreen,currentMath,currentItems,host.snapshot())
                            ||!treeSavedScope.equals(NeiSupplyCatalog.treeScope(treeSavedScreen))){
                        throw new IllegalStateException("严格路线读取期间当前树或世界已变化");
                    }
                    StationBindings strictExpected=StationBindings.empty(routes.plan,string(state,"worldKey"),string(state,"episode"),
                            string(state,"playerUuid"),((Number)state.get("dimension")).intValue());
                    scheduleTreeSavedRead(treeSavedScreen,currentMath,currentItems,strictExpected,routes,treeSavedScope);
                    treeSavedStrictCapture=capture;
                    return;
                }catch(Exception unavailable){
                    loaded=treeSavedProjectionFallback;treeSavedProjectionFallback=null;
                }
            }else if(treeSavedProjectionFallback!=null){
                if(loaded==null||!loaded.treeMatched){
                    loaded=treeSavedProjectionFallback;
                    expected=StationBindings.empty(loaded.bindings.plan,string(state,"worldKey"),string(state,"episode"),
                            string(state,"playerUuid"),((Number)state.get("dimension")).intValue());
                    treeSavedExpected=expected;
                }
                treeSavedProjectionFallback=null;
            }
            if(loaded!=null){
                Object[] identity=nativeIdentity();
                StationBindings restored;
                if(expected.plan.configurationOnly){
                    RecipeTreeSnapshot snapshot=captureTreeSnapshot(treeSavedScreen,java.util.UUID.randomUUID().toString());
                    if(!snapshot.matchesConfigurationPlan(expected.plan)){throw new IllegalStateException("读取保存配置期间合成树节点、数量或配方身份变化");}
                    restored=restoredPreview(loaded.bindings.forCurrentTarget(snapshot.configurationProjection()),snapshot,
                            treeSavedStrictCapture,treeSavedScreen,currentMath,currentItems);
                }else{
                    ExecutionPlan current=treeSavedStrictCapture!=null&&treeSavedStrictCapture.verifyAndConsume(treeSavedScreen,currentMath,currentItems)
                            ?treeSavedStrictCapture.routes.plan:captureTreeRoutes(treeSavedScreen,expected.plan.snapshotId,"核对保存配置",false).plan;
                    if(!StationBindings.sameConfigurationTree(expected.plan,current)){throw new IllegalStateException("读取保存配置期间合成树路线变化");}
                    restored=loaded.bindings.forCurrentTarget(current);
                }
                requireNativeIdentity(identity,state);
                if(ui.screen()!=treeSavedScreen||NativeUi.field(treeSavedScreen.getClass(),"math").get(treeSavedScreen)!=currentMath
                        ||NativeUi.field(currentMath.getClass(),"items").get(currentMath)!=currentItems
                        ||!treeSavedGate.current(treeSavedScreen,currentMath,currentItems,host.snapshot())
                        ||!treeSavedScope.equals(NeiSupplyCatalog.treeScope(treeSavedScreen))){
                    throw new IllegalStateException("配置捕获完成时当前树或世界已变化");
                }
                taskControls.rememberSaved(restored,loaded.name,treeSavedScope);notice="已显示本树保存配置；执行前检查对象与物资";
            }
            else{taskControls.rememberSaved(null,"");notice="本树尚无匹配保存配置；路线或数量有变化时请重新配置";}
            treeSavedGate.completed();treeSavedSnapshot=null;treeSavedProjectionFallback=null;treeSavedStrictCapture=null;
        }catch(Exception rejected){
            treeSavedSnapshot=null;treeSavedProjectionFallback=null;treeSavedStrictCapture=null;
            treeSavedGate.failed(System.nanoTime());taskControls.rememberSaved(null,"");notice="本树保存配置不可用："+rootMessage(rejected)+"；请核对路线、数量并重新配置失效项";ui.chat(notice);
        }
        finally{tracePerformance("树配置只读恢复校验",loadStarted);}
    }
    /** 同一原树只读一次成功结果；早到失败有界退避，换树或世界后重新认定。 */
    static final class TreeSavedLoadGate {
        private Object screen,math,items;
        private String world,episode,player;
        private Integer dimension;
        private int attempts;
        private boolean pending,done;
        private long retryAfter;
        static boolean ready(Map<String,Object> state){return "READY".equals(state.get("hostState"))
                &&state.get("worldKey") instanceof String&&state.get("episode") instanceof String
                &&state.get("playerUuid") instanceof String&&state.get("dimension") instanceof Integer;}
        void observeContext(Map<String,Object> state){
            if(ready(state)){return;}
            // 候选会随身份缺失被清空；同时撤销成功缓存和在途发布资格，同树恢复后才可重读。
            reset();
        }
        void reset(){
            screen=null;math=null;items=null;world=null;episode=null;player=null;dimension=null;
            attempts=0;pending=false;done=false;retryAfter=0;
        }
        boolean begin(Object nextScreen,Object nextMath,Object nextItems,Map<String,Object> state,long now){
            observeContext(state);
            if(!ready(state)||nextScreen==null||nextMath==null||nextItems==null){return false;}
            if(screen!=nextScreen||math!=nextMath||items!=nextItems||!java.util.Objects.equals(world,state.get("worldKey"))
                    ||!java.util.Objects.equals(episode,state.get("episode"))||!java.util.Objects.equals(player,state.get("playerUuid"))
                    ||!java.util.Objects.equals(dimension,state.get("dimension"))){
                screen=nextScreen;math=nextMath;items=nextItems;world=(String)state.get("worldKey");episode=(String)state.get("episode");
                player=(String)state.get("playerUuid");dimension=(Integer)state.get("dimension");attempts=0;pending=false;done=false;retryAfter=0;
            }
            if(pending||done||now<retryAfter){return false;}
            attempts=Math.min(4,attempts+1);pending=true;return true;
        }
        boolean current(Object currentScreen,Object currentMath,Object currentItems,Map<String,Object> state){
            return pending&&matches(currentScreen,currentMath,currentItems,state);
        }
        boolean loaded(Object currentScreen,Object currentMath,Object currentItems,Map<String,Object> state){
            return done&&matches(currentScreen,currentMath,currentItems,state);
        }
        private boolean matches(Object currentScreen,Object currentMath,Object currentItems,Map<String,Object> state){
            return ready(state)&&screen==currentScreen&&math==currentMath&&items==currentItems
                    &&java.util.Objects.equals(world,state.get("worldKey"))&&java.util.Objects.equals(episode,state.get("episode"))
                    &&java.util.Objects.equals(player,state.get("playerUuid"))&&java.util.Objects.equals(dimension,state.get("dimension"));
        }
        void failed(long now){pending=false;retryAfter=now+(1000000000L<<Math.max(0,attempts-1));}
        void completed(){pending=false;done=true;}
        boolean configurationReadPending(){return pending;}
    }
    static StationBindings.Latest readSavedConfiguration(Path folder,StationBindings expected,List<WorkbenchSelection> choices,
            List<FurnaceSelection> furnaces,List<GenericMachineSelection> machines)throws java.io.IOException {
        if(!Files.exists(folder)){return null;}
        try{return StationBindings.readLatest(folder,expected.plan,expected.worldKey,expected.episode,expected.playerUuid,expected.dimension,choices,furnaces,machines);}
        catch(java.io.IOException rejected){
            if("尚无匹配当前世界、玩家和计划的有效已保存配置".equals(rejected.getMessage())){return null;}
            throw rejected;
        }
    }
    private static StationBindings.Latest readSavedConfiguration(Path folder,StationBindings expected,List<WorkbenchSelection> choices,
            List<FurnaceSelection> furnaces,List<GenericMachineSelection> machines,String scope)throws java.io.IOException {
        if(scope==null){return readSavedConfiguration(folder,expected,choices,furnaces,machines);}
        return StationBindings.readLatest(folder,expected.plan,expected.worldKey,expected.episode,expected.playerUuid,expected.dimension,
                choices,furnaces,machines,scope);
    }
    /** 物品钩子之前冻结当前原生上下文，捕获结束后直接核同对象和Runtime代次。 */
    private Object[] nativeIdentity()throws ReflectiveOperationException {
        Object world=NativeUi.field(ui.minecraft.getClass(),"theWorld","field_71441_e").get(ui.minecraft);
        Object player=NativeUi.field(ui.minecraft.getClass(),"thePlayer","field_71439_g").get(ui.minecraft);
        Object server=host.remoteSession()
                ?NativeUi.method(ui.minecraft.getClass(),new Class<?>[0],"getNetHandler","func_147114_u").invoke(ui.minecraft)
                :NativeUi.method(ui.minecraft.getClass(),new Class<?>[0],"getIntegratedServer","func_71401_C").invoke(ui.minecraft);
        if(world==null||player==null||server==null||NativeUi.field(player.getClass(),"worldObj","field_70170_p").get(player)!=world){throw new IllegalStateException("原生世界身份未就绪");}
        return new Object[]{world,player,server};
    }
    private void requireNativeIdentity(Object[] expected,Map<String,Object> state)throws ReflectiveOperationException {
        Object[] actual=nativeIdentity();Map<String,Object> current=host.snapshot();
        if(expected[0]!=actual[0]||expected[1]!=actual[1]||expected[2]!=actual[2]
                ||!java.util.Objects.equals(state.get("worldKey"),current.get("worldKey"))
                ||!java.util.Objects.equals(state.get("episode"),current.get("episode"))
                ||!java.util.Objects.equals(state.get("playerUuid"),current.get("playerUuid"))
                ||!java.util.Objects.equals(state.get("dimension"),current.get("dimension"))){throw new IllegalStateException("捕获时世界、玩家或代次变化");}
    }
    @SubscribeEvent public void draw(GuiScreenEvent.DrawScreenEvent.Post event) {
        try {
            if(TaskRunInputLock.owns(ui.eventGui.get(event))){return;}
            if(nativeRequest!=null&&nativeWindow!=null&&nativeWindow.owns(ui.eventGui.get(event))){
                if(!nativeClosing&&nativeWindow.drawable()){
                    if(nativeSerialPicker!=null){nativeSerialPicker.draw(event.mouseX,event.mouseY,host.nativeConfigurationWindow(nativeRequest.token),host.remoteSession());}
                    else if(nativePanel!=null){nativePanel.draw(event.mouseX,event.mouseY);}
                }
                return;
            }
            if(taskControls.draw(event,ui.eventGui.get(event)==importScreen?importButton:null)){return;}
            if(treeFlow.owns(ui.eventGui.get(event))){
                long started=System.nanoTime();
                try{drawTree(event.mouseX,event.mouseY);}
                finally{long elapsed=System.nanoTime()-started;treeDrawSamples++;treeDrawNanos+=elapsed;treeDrawMaxNanos=Math.max(treeDrawMaxNanos,elapsed);}
                return;
            }
        }catch(Exception | LinkageError error){fail(error);}
    }
    static List<String> protocolHud(List<String> previous,boolean remote,String protocol){
        String hint=TaskMonitorView.protocolHint(remote,protocol);
        if(hint.isEmpty()){return Collections.emptyList();}
        return previous.contains(hint)?previous:Collections.singletonList(hint);
    }
    @SubscribeEvent public void overlay(RenderGameOverlayEvent.Post event) {
        if(event.type!=RenderGameOverlayEvent.ElementType.ALL||closed||menu!=null){return;}
        boolean standby=session.phase()==ConfigurationSession.Phase.CLOSED;
        if(standby&&protocolHud.isEmpty()){return;}
        try {
            if(!ui.visibleOverlay()){return;}
            int scale=ui.scaleFactor();
            int w=ui.displayWidth.getInt(ui.minecraft),h=ui.displayHeight.getInt(ui.minecraft);
            if(standby){
                ui.paint(protocolHud,8,38,w/scale-16);
                protocolRenderFailed=false;
                return;
            }
            if(treeFlow.active()){
                String hint=pickHint.line(treeFlow,refresh);
                if(profileOriginalDraft!=null&&"左键选方块 · Esc 返回".equals(hint)){
                    hint="左键连续选仓储 · 已选 "+profileMenu.draft().storageCount()+" 处 · Esc 返回编辑";
                }
                if(hint!=null){ui.paintPickHint(hint,(w+scale-1)/scale,(h+scale-1)/scale);}
                return;
            }
            int width=w/scale,height=h/scale;
            ui.paint(hudLines,Math.max(8,width-310),Math.max(8,Math.min(height/2+24,height-hudLines.size()*12-8)),Math.min(300,width-16));
        }catch(Exception | LinkageError error){
            if(!standby){fail(error);return;}
            // 待命提示不持有配置会话，绘制失败不能触发丢弃草稿或关闭窗口。
            if(!protocolRenderFailed){log.warn("联机能力提示暂时无法显示",error);}
            protocolRenderFailed=true;
        }
    }
    private List<String> lines(boolean full)throws Exception {
        if(treeFlow.active()&&!full){return Collections.emptyList();}
        if(full&&page!=Page.POSITIONS){return bindingLines();}
        List<String> text=new ArrayList<String>();text.add(full?(bindings==null?"站点位置草稿（不用于执行）":"站点配置｜NEI计划已导入（不启动任务）"):"角色配置｜自动任务保持暂停");
        if(session.phase()==ConfigurationSession.Phase.CAMERA){
            text.add("实际角色："+position(camera.playerPosition(lease())));
            text.add("配置镜头："+position(camera.cameraPosition(lease())));
        }
        text.add("标记键："+ui.keyName(ui.mark)+"｜配置菜单："+ui.keyName(ui.configure)+"｜Esc 返回");
        if(full&&draft!=null){
            text.add("位置 "+(draft.markers.isEmpty()?0:selected+1)+" / "+draft.markers.size()+"；节点/角色待配置");
            if(!draft.markers.isEmpty()){
                ConfigurationDraft.Marker item=draft.markers.get(Math.min(selected,draft.markers.size()-1));
                text.add("维度 "+item.dimension+"：("+item.x+", "+item.y+", "+item.z+") 面 "+item.side);
            }else{text.add("走近后用角色视角对准目标，左键选择");}
            text.add("槽位与库存未知；保存不会启动或恢复任务");
        }
        text.add(notice);if(full&&!savedName.isEmpty()){text.add("文件："+savedName);}
        return Collections.unmodifiableList(text);
    }
    private static String position(double[] point){return String.format(java.util.Locale.ROOT,"%.1f, %.1f, %.1f",point[0],point[1],point[2]);}
    private static List<Double> asList(double[] point){return Collections.unmodifiableList(java.util.Arrays.asList(point[0],point[1],point[2]));}
    private void exit()throws Exception {if(nativeRequest!=null){nativeExit=true;closeNativeMachine(false);return;}if(menu!=null&&ui.screen()==menu||treeFlow.owns(ui.screen())){ui.display(null);}menu=null;clearRead();stopTree();session.close();notice=session.reason();if(session.phase()!=ConfigurationSession.Phase.CLOSED){ui.chat(notice);}draft=null;baseline=null;}
    private void finishTreeConfiguration()throws Exception {
        if(profileIo!=null||bindingSaving!=null||restoring!=null||serialSaving!=null||serialLoading!=null){notice="配置仍在保存或读取，请等结果后结束";ui.chat(notice);return;}
        if(persistenceFailed){notice="配置未保存；请重试保存或取消本次未保存修改";ui.chat(notice);return;}
        Object source=treeFlow.active()?tree.screen():null;
        if(source!=null&&(!treeFlow.owns(source)||!bindingContext(host.snapshot())||!sameTreePlan(source))){exit();notice="合成树路线或数量已变化，请重新打开本树配置";ui.chat(notice);return;}
        exit();
        if(source!=null&&session.phase()==ConfigurationSession.Phase.CLOSED&&session.camera()==null&&ui.screen()==null){
            displayReturnedTree(source);
        }
    }
    private void displayReturnedTree(Object source)throws ReflectiveOperationException {
        ConfigurationContainerHandoff handoff=new ConfigurationContainerHandoff(ui.minecraft);
        handoff.beginTreeReturn(source);
        returnedTreeHandoff=handoff;
        ui.display(source);
    }
    private void fail(Throwable error){
        taskControls.failed();clearRead();notice="配置已停止："+error.getClass().getSimpleName()+"："+rootMessage(error)+"；任务保持暂停";log.warn(notice,error);
        if(nativeRequest!=null){nativeFailure=rootMessage(error);nativeExit=true;nativeSave=false;nativeClosing=true;host.closeNativeConfigurationWindow(nativeRequest.token);try{nativeWindow.closeNative();}catch(Exception|LinkageError ignored){/* 保留租约等待双端关闭。 */}return;}
        session.close();try{if(menu!=null&&ui.screen()==menu||treeFlow.owns(ui.screen())){ui.display(null);}stopTree();ui.chat(notice);}catch(ReflectiveOperationException ignored){/* 保留停止，不复用失败的界面。 */}menu=null;draft=null;baseline=null;
    }
    private static String string(Map<String,Object> values,String key){Object raw=values.get(key);return raw instanceof String?(String)raw:null;}
    // 设置恢复仅写已借用的字段，进程关闭钩子不通过它调用客户端世界或窗口接口。
    @Override public void close(){
        closed=true;
        try{taskRunInput.restoreFocusSetting();}
        catch(IllegalAccessException error){log.warn("无法恢复失焦暂停设置",error);}
        try{if(Thread.currentThread()==clientThread){stopApproach();closeRecipeViewInput();}}
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){log.warn("无法释放客户端配置输入",error);}
        finally{if(Thread.currentThread()==clientThread&&badgeRenderer!=null){badgeRenderer.close();}files.shutdown();}
    }

    /** 原版GuiScreen配合Forge按钮事件；不生成类、不修改游戏类，也不新增GUI库。 */
    static final class NativeUi {
        final Object minecraft,configure,mark,task,selectSlot;
        final Class<?> screenType;
        final Field world,player,renderView,mouseOver,inGameFocus,fontHeight;
        final Field currentScreen,eventGui,buttonId,font,settings,hideGui,pressTime,screenWidth,screenHeight,displayWidth,displayHeight;
        final Field buttonX,buttonY,buttonWidthField,buttonHeight,buttonVisible,buttonEnabled,buttonLabel,fullscreenBinding;
        final Method display,keyCode,keyboardDown,singleplayer,text,plainText,widthText,background,keyName,push,pop,scaleFactor;
        final Method toggleFullscreen,repeatEvent;
        final ConfigurationMenuMatrix matrices;
        final Method rectangle;
        final java.lang.reflect.Constructor<?> resolutionConstructor,buttonConstructor;
        final Class<?> buttonType;
        final ConfigurationKeyNames keyNames;
        final Map<String,String> trimmed=new java.util.LinkedHashMap<String,String>();
        NativeUi()throws ReflectiveOperationException {
            Class<?> game=Class.forName("net.minecraft.client.Minecraft");minecraft=method(game,new Class<?>[0],"getMinecraft","func_71410_x").invoke(null);
            world=field(game,"theWorld","field_71441_e");player=field(game,"thePlayer","field_71439_g");
            renderView=field(game,"renderViewEntity","field_71451_h");mouseOver=field(game,"objectMouseOver","field_71476_x");
            inGameFocus=field(game,"inGameHasFocus","field_71415_G");
            currentScreen=field(game,"currentScreen","field_71462_r");font=field(game,"fontRenderer","fontRendererObj","field_71466_p");
            screenType=Class.forName("net.minecraft.client.gui.GuiScreen");display=method(game,new Class<?>[]{screenType},"displayGuiScreen","func_147108_a");
            screenWidth=field(screenType,"width","field_146294_l");screenHeight=field(screenType,"height","field_146295_m");
            displayWidth=field(game,"displayWidth","field_71443_c");displayHeight=field(game,"displayHeight","field_71440_d");
            Class<?> resolutionType=Class.forName("net.minecraft.client.gui.ScaledResolution");
            resolutionConstructor=resolutionType.getConstructor(game,int.class,int.class);scaleFactor=method(resolutionType,new Class<?>[0],"getScaleFactor","func_78325_e");
            background=method(screenType,new Class<?>[0],"drawDefaultBackground","func_146276_q_");
            singleplayer=method(game,new Class<?>[0],"isSingleplayer","func_71356_B");
            Class<?> binding=Class.forName("net.minecraft.client.settings.KeyBinding");
            configure=bind(binding,"key.gtnhwalking.configure");mark=bind(binding,"key.gtnhwalking.mark");task=bind(binding,"key.gtnhwalking.task");
            selectSlot=bind(binding,"key.gtnhwalking.selectSlot",66);keyCode=method(binding,new Class<?>[0],"getKeyCode","func_151463_i");
            pressTime=field(binding,"pressTime","field_151474_i");
            keyboardDown=Class.forName("org.lwjgl.input.Keyboard").getMethod("isKeyDown",int.class);
            eventGui=GuiScreenEvent.class.getField("gui");buttonType=Class.forName("net.minecraft.client.gui.GuiButton");buttonId=field(buttonType,"id","field_146127_k");
            buttonX=field(buttonType,"xPosition","field_146128_h");buttonY=field(buttonType,"yPosition","field_146129_i");
            buttonWidthField=field(buttonType,"width","field_146120_f");buttonHeight=field(buttonType,"height","field_146121_g");
            buttonVisible=field(buttonType,"visible","field_146125_m");buttonEnabled=field(buttonType,"enabled","field_146124_l");
            buttonLabel=field(buttonType,"displayString","field_146126_j");
            rectangle=method(Class.forName("net.minecraft.client.gui.Gui"),
                    new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
            buttonConstructor=buttonType.getConstructor(int.class,int.class,int.class,int.class,int.class,String.class);
            Class<?> fonts=Class.forName("net.minecraft.client.gui.FontRenderer");text=method(fonts,new Class<?>[]{String.class,int.class,int.class,int.class},"drawStringWithShadow","func_78261_a");
            fontHeight=field(fonts,"FONT_HEIGHT","field_78288_b");
            Method plain;
            try{plain=method(fonts,new Class<?>[]{String.class,int.class,int.class,int.class},"drawString","func_78276_b");}
            catch(NoSuchMethodException unavailable){plain=text;}
            plainText=plain;
            widthText=method(fonts,new Class<?>[]{String.class},"getStringWidth","func_78256_a");
            Class<?> gameSettings=Class.forName("net.minecraft.client.settings.GameSettings");
            keyName=method(gameSettings,new Class<?>[]{int.class},"getKeyDisplayString","func_74298_c");
            fullscreenBinding=field(gameSettings,"keyBindFullscreen","field_152395_am");
            toggleFullscreen=method(game,new Class<?>[0],"toggleFullscreen","func_71352_k");
            repeatEvent=Class.forName("org.lwjglx.input.Keyboard").getMethod("isRepeatEvent");
            keyNames=new ConfigurationKeyNames();
            settings=field(game,"gameSettings","field_71474_y");hideGui=field(gameSettings,"hideGUI","field_74319_N");
            Class<?> attributes;try{attributes=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMAttribStack");}catch(ClassNotFoundException absent){attributes=Class.forName("org.lwjgl.opengl.GL11");}
            push=attributes.getMethod("glPushAttrib",int.class);pop=attributes.getMethod("glPopAttrib");
            matrices=new ConfigurationMenuMatrix();
        }
        private static Object bind(Class<?> binding,String name)throws ReflectiveOperationException {return bind(binding,name,0);}
        private static Object bind(Class<?> binding,String name,int code)throws ReflectiveOperationException {Object value=binding.getConstructor(String.class,int.class,String.class).newInstance(name,code,"key.categories.gtnhwalking");Class.forName("cpw.mods.fml.client.registry.ClientRegistry").getMethod("registerKeyBinding",binding).invoke(null,value);return value;}
        Object screen()throws IllegalAccessException{return currentScreen.get(minecraft);}
        void display(Object screen)throws ReflectiveOperationException{display.invoke(minecraft,screen);}
        boolean fullscreenKey(int key,boolean down)throws ReflectiveOperationException {
            // 接管了原生键盘入口的界面只转交窗口切换，不把配置按键交回游戏槽位处理。
            if(key<=0||key!=code(fullscreenBinding.get(settings.get(minecraft)))){return false;}
            if(down&&!Boolean.TRUE.equals(repeatEvent.invoke(null))){toggleFullscreen.invoke(minecraft);}
            return true;
        }
        boolean slotKeyMatches(int eventCode)throws ReflectiveOperationException {
            if(eventCode<=0||eventCode!=code(selectSlot)){return false;}
            try{
                Object modifier=selectSlot.getClass().getMethod("controlling$getKeyModifier").invoke(selectSlot);
                return modifier==modifier.getClass().getMethod("getActiveModifier").invoke(null);
            }catch(NoSuchMethodException vanilla){return true;}
        }
        int code(Object binding){try{return ((Number)keyCode.invoke(binding)).intValue();}catch(ReflectiveOperationException error){throw new IllegalStateException("无法读取配置键",error);}}
        int takePresses(Object binding){try{int count=pressTime.getInt(binding);pressTime.setInt(binding,0);return count;}catch(ReflectiveOperationException error){throw new IllegalStateException("无法消费自有按键计数",error);}}
        boolean down(Object binding){int code=code(binding);try{return code>0&&code<256&&Boolean.TRUE.equals(keyboardDown.invoke(null,code));}catch(ReflectiveOperationException error){throw new IllegalStateException("无法读取配置按住状态",error);}}
        String keyName(Object binding)throws ReflectiveOperationException{int code=((Number)keyCode.invoke(binding)).intValue();return code==0?"未绑定":keyNames.display(binding,String.valueOf(keyName.invoke(null,code)));}
        boolean visibleOverlay()throws ReflectiveOperationException{return screen()==null&&!Boolean.TRUE.equals(hideGui.get(settings.get(minecraft)));}
        int width(Object screen)throws ReflectiveOperationException{return screenWidth.getInt(screen);}
        int height(Object screen)throws ReflectiveOperationException{return screenHeight.getInt(screen);}
        int scaleFactor()throws ReflectiveOperationException{return ((Number)scaleFactor.invoke(resolutionConstructor.newInstance(minecraft,displayWidth.getInt(minecraft),displayHeight.getInt(minecraft)))).intValue();}
        Object button(int id,int x,int y,int width,int height,String label)throws ReflectiveOperationException{return buttonConstructor.newInstance(id,x,y,width,height,label);}
        int textWidth(String value)throws ReflectiveOperationException {
            return ((Number)widthText.invoke(font.get(minecraft),value)).intValue();
        }
        void text(String value,int x,int y,int available)throws ReflectiveOperationException {
            drawText(text,value,x,y,available,0xFFFFFF);
        }
        void text(String value,int x,int y,int available,int color)throws ReflectiveOperationException {
            drawText(plainText,value,x,y,available,color);
        }
        private void drawText(Method draw,String value,int x,int y,int available,int color)throws ReflectiveOperationException {
            if(available<=0||value==null||value.isEmpty()){return;}
            Object renderer=font.get(minecraft);String key=available+":"+value,result=trimmed.get(key);
            if(result==null){result=value;int count=0;while(((Number)widthText.invoke(renderer,result)).intValue()>available&&result.length()>1&&count++<512){result=result.substring(0,result.offsetByCodePoints(result.length(),-1));}if(trimmed.size()>=32){trimmed.clear();}trimmed.put(key,result);}
            draw.invoke(renderer,result,x,y,color);
        }
        void paintTreeButton(Method rectangle,Object button,int mouseX,int mouseY)throws ReflectiveOperationException {
            if(button==null||!buttonVisible.getBoolean(button)){return;}
            int x=buttonX.getInt(button),y=buttonY.getInt(button),w=buttonWidthField.getInt(button),h=buttonHeight.getInt(button);
            boolean enabled=buttonEnabled.getBoolean(button),hover=mouseX>=x&&mouseX<x+w&&mouseY>=y&&mouseY<y+h;
            MonitorStyle.bevel(rectangle,x,y,w,h,MonitorStyle.buttonColor(enabled,hover),false);
            String label=(String)buttonLabel.get(button);
            text(label,x+Math.max(3,(w-textWidth(label))/2),y+(h-8)/2,w-6,enabled?MonitorStyle.INK:MonitorStyle.MUTED);
        }
        void paintPickHint(String hint,int width,int height)throws ReflectiveOperationException {
            int x=TreePickHint.left(width,textWidth(hint));
            int y=TreePickHint.top(height,GuiIngameForge.left_height,GuiIngameForge.right_height,fontHeight.getInt(font.get(minecraft)));
            if(x<0||y<0){return;}
            push.invoke(null,0x46101);
            try{
                MonitorStyle.bevel(rectangle,x-4,y-2,textWidth(hint)+8,fontHeight.getInt(font.get(minecraft))+4,MonitorStyle.PANEL,false);
                plainText.invoke(font.get(minecraft),hint,x,y,MonitorStyle.INK);
            }
            finally{pop.invoke(null);}
        }
        void paint(List<String> lines,int x,int y,int available)throws ReflectiveOperationException {
            if(lines.isEmpty()||available<=0){return;}
            push.invoke(null,0x46101);
            try{
                int width=0;
                for(String line:lines){width=Math.min(available,Math.max(width,textWidth(line)));}
                int left=Math.max(0,x-5),top=Math.max(0,y-5);
                MonitorStyle.bevel(rectangle,left,top,width+10,lines.size()*12+7,MonitorStyle.PANEL,false);
                MonitorStyle.bevel(rectangle,left+2,top+2,width+6,lines.size()*12+3,MonitorStyle.LIST,true);
                for(String line:lines){text(line,left+5,top+5,width,MonitorStyle.INK);top+=12;}
            }finally{pop.invoke(null);}
        }
        void paintMenu(List<String> lines,ConfigurationMenuLayout layout,List<Object> buttons,int mx,int my,String hint)throws ReflectiveOperationException {
            push.invoke(null,0x46101);
            try {
                matrices.draw(layout.zoom,()->{
                    int last=layout.count()-1;
                    MonitorStyle.bevel(rectangle,layout.textLeft-5,layout.panelTop,layout.textWidth+10,
                            layout.virtualY(last)+layout.height(last)+5-layout.panelTop,MonitorStyle.PANEL,false);
                    for(int row=0;row<lines.size();row++){
                        text(lines.get(row),layout.textLeft,layout.textY(row),layout.textWidth,row==0?MonitorStyle.BLUE:MonitorStyle.INK);
                    }
                    for(int id=0;id<buttons.size();id++){
                        boolean enabled=buttonEnabled.getBoolean(buttons.get(id));
                        String label=layout.label(id);
                        if("-".equals(label)&&!enabled){continue;}
                        if("燃料1｜只读".equals(label)){
                            text(label,layout.virtualX(id)+5,layout.virtualY(id)+6,layout.width(id)-10,MonitorStyle.MUTED);
                            continue;
                        }
                        layout.paintButton((l,t,r,b,color)->rectangle.invoke(null,l,t,r,b,color),id,enabled,mx,my);
                        int offset=Math.max(2,(layout.width(id)-textWidth(label))/2);
                        text(label,layout.virtualX(id)+offset,layout.virtualY(id)+(layout.height(id)-8)/2,
                                layout.width(id)-offset-2,enabled?MonitorStyle.INK:MonitorStyle.MUTED);
                    }
                    if(!hint.isEmpty()){
                        int y=Math.max(6,my/layout.zoom-22);
                        MonitorStyle.bevel(rectangle,layout.textLeft,y,layout.textWidth,16,MonitorStyle.DARK,true);
                        text(hint,layout.textLeft+4,y+4,layout.textWidth-8,MonitorStyle.WHITE);
                    }
                });
            }finally{pop.invoke(null);}
        }
        void chat(String value)throws ReflectiveOperationException{ScreenNotice.show(value);}
        static Field field(Class<?> type,String...names)throws NoSuchFieldException {for(Class<?> parent=type;parent!=null;parent=parent.getSuperclass()){for(String name:names){try{Field value=parent.getDeclaredField(name);value.setAccessible(true);return value;}catch(NoSuchFieldException ignored){/* 继续匹配映射。 */}}}throw new NoSuchFieldException(names[0]);}
        static Method method(Class<?> type,Class<?>[] arguments,String...names)throws NoSuchMethodException {for(String name:names){try{return type.getMethod(name,arguments);}catch(NoSuchMethodException ignored){/* 继续匹配映射。 */}}throw new NoSuchMethodException(names[0]);}
    }
}
