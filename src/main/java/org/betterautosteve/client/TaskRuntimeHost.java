package org.betterautosteve.client;

import org.betterautosteve.inventory.InteractionReach;

import org.betterautosteve.dev.DevGtSteamFixtureBoundary;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.GtSteamFurnaceInventory;
import org.betterautosteve.inventory.FurnaceFeedAdapter;
import org.betterautosteve.inventory.InventoryLogisticsAdapter;
import org.betterautosteve.inventory.InvalidStorageException;
import org.betterautosteve.inventory.NativeBlockAccess;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.inventory.EmptyFluidCarrierMerge;
import org.betterautosteve.inventory.BackpackFluidExchange;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericInventoryPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.StableWorldIdentity;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.FurnaceProcessFacts;
import org.betterautosteve.task.FurnaceFeedTransaction;
import org.betterautosteve.inventory.WorkbenchAdapter;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Mod持有的唯一单人世界服务端运行入口；客户端命令不能直接确认库存。 */
public final class TaskRuntimeHost implements AutoCloseable {
    private static final org.apache.logging.log4j.Logger LOG=org.apache.logging.log4j.LogManager.getLogger(TaskRuntimeHost.class);
    private static final int ARRIVAL_REPLAN_LIMIT=3;
    private final Path instance;
    private TaskRuntime runtime;
    private final AtomicReference<Command> commands = new AtomicReference<Command>();
    private final AtomicReference<Command> stopRequest = new AtomicReference<Command>();
    private final AtomicReference<String> serialInputSignal = new AtomicReference<String>();
    private final AtomicReference<String> serialInputRevoked = new AtomicReference<String>();
    private final ThreadPoolExecutor files = new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(1),new FileThreads(),new ThreadPoolExecutor.AbortPolicy());
    private volatile Map<String,Object> published = Collections.emptyMap();
    private final Object supplyUiLock=new Object();
    private volatile SupplyUiView publishedSupplyUi;
    private volatile String publishedEpisode;
    /** 远程服务器只在客户端线程拥有。单人服务端路径不复用此对象。 */
    private RemoteConfiguration remoteConfiguration;
    private RemoteRun remoteRun;
    // 断线后只允许重试归还旧按键。不可保留旧任务、执行权限或回执。
    private BoundedWalkingNavigator remoteRelease;
    private String remoteServerKey;
    private int remoteDimension;
    private Object remoteClient;
    private Thread owner;
    private Object server;
    private Object player;
    private Object world;
    private NearbyInventoryAdapter adapter;
    private WorkbenchAdapter workbench;
    private FurnaceReader passiveFurnace;
    private FurnaceFeedAdapter furnaceFeed;
    private InventoryLogisticsAdapter logisticsInventory;
    private GenericFluidTransfer fluidTransfer;
    private long serverObservationSequence;
    private Future<WorldFiles> loading;
    private volatile WorldFiles ready;
    private String episode;
    private String hostState = "WAITING_WORLD";
    private String hostError = "";
    private boolean contextRecovery,contextReloadRequired;
    private int contextRetryTicks;
    private Object replacementPlayer,replacementWorld;
    private boolean replacementDurable,runtimeTaskPresent;
    private RetiredContext retiredContext;
    private static final class RetiredContext{
        final TaskRuntime runtime;final WorldFiles files;final Map<String,Object> summary;
        RetiredContext(TaskRuntime runtime,WorldFiles files,Map<String,Object> summary){this.runtime=runtime;this.files=files;this.summary=summary;}
    }
    private String completedCommandId = "";
    private String cancelledCommandId = "";
    private String commandError = "";
    private volatile boolean closed;
    private volatile boolean blocked;
    private volatile boolean feedbackUnavailable;
    private volatile WalkRequest walkRequest;
    private volatile WalkFeedback walkFeedback;
    private final java.util.concurrent.locks.ReentrantLock walkLock = new java.util.concurrent.locks.ReentrantLock();
    private final WalkingDoorRequests walkingDoors=new WalkingDoorRequests();
    private volatile ConfigurationLease configurationLease;
    private SerialRecipeSave serialRecipeSave;
    private String configurationAcknowledged;
    private ConfigurationRead.Request configurationReadPending;
    private ConfigurationRead.Result configurationReadResult;
    private ConfigurationRead.Reader configurationReader;
    private Object configurationReaderPlayer,configurationReaderWorld;
    private Object configurationReaderTile,configurationReaderBlock;
    private NativeWindowRequest nativeWindowPending;
    private NativeConfigurationWindow nativeWindow;
    private volatile NativeConfigurationWindow.Ticket nativeWindowTicket;
    private boolean nativeWindowClosing,nativeWindowSave;
    private int nativeCatalystSelection=-1;
    private List<TaskConfiguration.Endpoint> nativeCollectionSlots=Collections.emptyList();
    private String nativeWindowFailure="";
    private boolean clientMovementOwned;
    private final java.util.concurrent.atomic.AtomicBoolean clientInputRevoked=new java.util.concurrent.atomic.AtomicBoolean(true);
    private BoundedWalkingNavigator navigator;
    private String clientWalkId;
    private double[] workspaceOrigin;
    private ConfiguredStart configuredStartPending;
    private EpochArchive epochArchive;
    private SerialRouteRun serialRun;
    private TaskMonitor monitor;
    private int preflightOrdinal;
    private SerialRouteWorldPort serialPort;
    private volatile CatalystWindowTransfer catalystTransfer;
    private ExecutionPlan serialMainPlan;
    private SerialRoute serialMainRoute;
    private String serialMainScope;
    private Set<String> catalystScopes=Collections.emptySet();
    private ChainSession chain;
    private ChainStorage chainStorage;
    private StationBindings serialStations;
    private Map<String,Object> chainReview=Collections.emptyMap();
    private BindingReview bindingReview;
    private BindingReview.Check bindingRefresh;
    private RemoteBinding remoteRefresh;
    private String bindingWarning="";
    private List<String> bindingNotes=Collections.emptyList();

    private void clearBindingReview(){
        if(remoteRefresh!=null){RemoteProtocolClient.cancel();remoteRefresh=null;}
        bindingReview=null;bindingRefresh=null;bindingWarning="";bindingNotes=Collections.emptyList();
    }
    void dismissBindings(BindingReview report){
        walkLock.lock();
        try{if(report==bindingReview&&bindingRefresh==null){clearBindingReview();}}
        finally{walkLock.unlock();}
    }
    boolean recheckBindings(BindingReview report,int index,String scope,SerialRoute saved){
        walkLock.lock();
        try{
            if(report!=bindingReview||bindingRefresh!=null||!report.current(supplyUiSnapshot())){return false;}
            bindingRefresh=report.afterSave(index,scope,saved);
            return true;
        }finally{walkLock.unlock();}
    }
    private void showBindingWarnings(BindingReview result){
        bindingWarning="";bindingNotes=Collections.emptyList();
        if(!result.issues.isEmpty()){
            BindingScan.Issue first=result.issues.get(0);
            bindingWarning="暂无法核实 "+result.issues.size()+" 项绑定，按需复核。"+first.kind+" "+first.position+" "+first.reason;
            List<String> notes=new ArrayList<>();
            for(BindingScan.Issue row:result.issues){
                String name=row.job.title()+" · 配方 "+(row.recipeId+1)+" · "+row.kind;
                String[] positions=row.position.split("\n"),reasons=row.reason.split("\n");
                notes.add("待核实 "+name);
                for(int i=0;i<positions.length;i++){
                    notes.add(positions[i]+" "+reasons[reasons.length==positions.length?i:0]);
                }
            }
            bindingNotes=Collections.unmodifiableList(notes);
            LOG.info("event=unverified_bindings run="+serialSupplyRunId+" count="+result.issues.size());
        }
    }
    private void pollBindingRefresh(){
        if(bindingRefresh==null||configurationLease!=null||serialOwnsTask()||!defaultContainerReady()){return;}
        try{
            if(remoteSession()&&remoteRefresh==null){remoteRefresh=new RemoteBinding();}
            BindingReview result=remoteRefresh==null?bindingRefresh.poll(new BindingProbe(player,world,ready.worldKey)):
                    remoteRefresh.poll(bindingRefresh);
            if(result==null){return;}
            bindingReview=result;bindingRefresh=null;remoteRefresh=null;
            serialFailure=result.invalid()?"仍有失效节点，请重新配置":"已完成复核，请手动重新开始任务";
        }catch(Exception|LinkageError error){
            LOG.warn("event=binding_recheck_failed",error);
            clearBindingReview();
            serialFailure="配置已保存，端口复核失败，请手动重新开始任务核对";
            bindingWarning=serialFailure;
        }
    }
    private Map<String,SupplyLink> chainChoices=Collections.emptyMap();
    private Map<String,ChainStock.Bag> chainReservations=Collections.emptyMap();
    private Map<String,Map<String,String>> chainCatalysts=Collections.emptyMap();
    private long supplyMutation;
    private final ArrayDeque<SupplyFrame> supplyFrames=new ArrayDeque<>();
    private final Map<String,List<SupplyLink>> supplySelections=new LinkedHashMap<>();
    private final AtomicReference<SupplyInput> supplyInput=new AtomicReference<>();
    private final AtomicReference<SupplyDiscovery> supplyDiscovery=new AtomicReference<>();
    private SupplyRequest supplyRequest;
    private Map<String,Object> supplyTerminal=Collections.emptyMap();
    private Map<String,Object> supplyFailure=Collections.emptyMap();
    private NeiSupplyCatalog.Candidate supplyTerminalTree;
    private volatile String serialSupplyRunId;
    private SerialRouteRun.Missing supplyRetry;
    private SerialRouteRun supplyRetryOwner;
    private SerialRouteRun.Missing skippedNeed;
    private SerialRouteRun skippedOwner;
    private long supplyRetryRound;
    private int suppliesStarted;
    private String clientSupplyToken;
    private NeiSupplyCatalog.Search clientSupplySearch;
    // 本存档一旦使用串行任务，旧运行器只保留历史证据，不再参与调度或恢复许可。
    private boolean serialMode;
    private String serialInputEpisode;
    private String serialFailure="";
    private TreeCloseRequest treeClose;
    private volatile Map<String,Object> treeCloseStatus=Collections.emptyMap();
    private TaskRuntimeStore.Envelope recoveryCachedEnvelope;
    private Map<String,Object> recoveryCachedSummary=Collections.emptyMap();
    private ExecutionPlan recoveryPlanCache;
    private Map<String,Object> recoveryPlanData=Collections.emptyMap();
    private ExecutionPlan persistedPlanCache;

    public TaskRuntimeHost(Path gameDirectory) throws IOException {
        instance = gameDirectory.toRealPath();
        if (!Files.isDirectory(instance)) { throw new IOException("游戏实例路径不是目录"); }
        runtime = createRuntime();
    }

    /** 当前是否为已识别的远程客户端会话。 */
    public boolean remoteSession(){
        return remoteServerKey!=null&&player!=null&&world!=null&&server==null&&"READY".equals(hostState);
    }
    boolean remoteWindowActive(){return remoteRun!=null&&remoteRun.windowActive();}
    static String remoteStartProblem(){
        if(RemoteProtocolClient.ready()){return "";}
        String status=RemoteProtocolClient.status();
        return status.isEmpty()?"联机自动任务需要客户端和服务端安装同版本助手":status;
    }
    private static void requireRemoteProtocol(){
        String problem=remoteStartProblem();
        if(!problem.isEmpty()){throw new IllegalStateException(problem);}
    }
    /** 每个真实服务端生命周期在其owner线程建立独立运行器；不继承旧对象的自动许可。 */
    private TaskRuntime createRuntime(){
        return new TaskRuntime(new TaskRuntime.Ports() {
            @Override public void validateWorkspace(List<TaskConfiguration.Endpoint> endpoints,String runningEpisode) throws Exception {
                ensureReady();
                if (!episode.equals(runningEpisode)) { throw new IllegalStateException("巡回世界代次变化"); }
                if (workspaceOrigin == null) { workspaceOrigin = new double[]{coordinate(player,"posX","field_70165_t"),
                        coordinate(player,"posY","field_70163_u"),coordinate(player,"posZ","field_70161_v")}; }
                CommonWorkspace.validateTour(endpoints,((Number)field(player,"dimension","field_71093_bK")).intValue(),
                        workspaceOrigin[0],workspaceOrigin[1],workspaceOrigin[2]);
            }
            @Override public boolean prepareWorkspace(List<TaskConfiguration.Endpoint> endpoints,String runningEpisode) throws Exception {
                ensureReady(); return approachWorkspace(endpoints,runningEpisode);
            }
            @Override public void cancelMovement() {
                walkLock.lock();try{
                    if(walkRequest!=null){walkingDoors.cancel(walkRequest.id);}
                    walkRequest=null;
                }finally{walkLock.unlock();}
            }
            @Override public TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint) throws Exception {
                if(FurnaceReader.ADAPTER.equals(endpoint.adapter)||GtSteamFurnaceInventory.ADAPTER.equals(endpoint.adapter)||"inventory-api".equals(endpoint.adapter)){
                    ensureReady();return logisticsInventory().read(endpoint);
                }
                ensureReady(); NearbyInventoryAdapter.Observation value = adapter.read(endpoint);
                return new TaskRuntime.Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit);
            }
            @Override public List<TaskRuntime.Slot> readInventory(TaskConfiguration.Endpoint endpoint)throws Exception {
                ensureReady();
                if(!"inventory-api".equals(endpoint.adapter)){return Collections.emptyList();}
                return new org.betterautosteve.inventory.GenericInventoryPort(player,ready.worldKey).readAll(inventoryAnchor(endpoint));
            }
            @Override public FurnaceProcessFacts.Frame sampleFurnace(TaskConfiguration.Endpoint station,long serverTick,long worldTick,long nanoTime)throws Exception {
                ensureReady();
                if(passiveFurnace==null){passiveFurnace=new FurnaceReader(player,ready.worldKey);}
                return FurnaceProcessFacts.Frame.fromObservation(passiveFurnace.captureState(station).toData(),serverTick,worldTick,nanoTime);
            }
            @Override public Future<Void> write(final TaskRuntimeStore.Envelope envelope) {
                ensureReady();
                if (!ready.worldKey.equals(envelope.configuration.worldKey)) { throw new IllegalStateException("文件请求世界不符"); }
                final WorldFiles destination = ready;
                // 闭包仅捕获脱离世界的不可变存档与可信路径；worker绝不接触玩家/方块。
                return files.submit(new WriteFile(destination,envelope));
            }
            @Override public TransferReceipt execute(TransferIntent intent,String runningEpisode,long sequence) throws Exception {
                walkLock.lock();try{
                    if (feedbackUnavailable || configurationLease != null) { throw new IllegalStateException("反馈失效或配置接管，禁止新库存动作"); }
                    ensureReady();
                    return adapter.transfer(intent,runningEpisode,sequence);
                }finally{walkLock.unlock();}
            }
            @Override public TransferReceipt feedFurnace(FurnaceFeedTransaction.Request request,String runningEpisode,long sequence)throws Exception {
                walkLock.lock();try{
                    if(feedbackUnavailable||configurationLease!=null){throw new IllegalStateException("反馈失效或配置接管，禁止新机器投料");}
                    ensureReady();
                    if(furnaceFeed==null){furnaceFeed=new FurnaceFeedAdapter(player,ready.worldKey);}
                    return furnaceFeed.feed(request,runningEpisode,sequence);
                }finally{walkLock.unlock();}
            }
            @Override public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration configuration,
                    List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String runningEpisode,long sequence)throws Exception {
                walkLock.lock();try{
                    if(feedbackUnavailable||configurationLease!=null){throw new IllegalStateException("反馈失效或配置接管，禁止新物流动作");}
                    ensureReady();
                    return logisticsInventory().transfer(intent,configuration,before,reserved,runningEpisode,sequence);
                }finally{walkLock.unlock();}
            }
            @Override public boolean depositAllowed(TransferIntent candidate,TaskConfiguration configuration,
                    List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String runningEpisode)throws Exception {
                walkLock.lock();try{
                    if(feedbackUnavailable||configurationLease!=null||!episode.equals(runningEpisode)){
                        throw new IllegalStateException("反馈、配置控制权或世界代次不允许检查存放位置");
                    }
                    ensureReady();
                    return logisticsInventory().depositAllowed(candidate,configuration,before,reserved,runningEpisode);
                }finally{walkLock.unlock();}
            }
            @Override public boolean transferAllowed(TransferIntent candidate,TaskConfiguration configuration,
                    List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String runningEpisode)throws Exception {
                walkLock.lock();try{
                    if(feedbackUnavailable||configurationLease!=null||!episode.equals(runningEpisode)){
                        throw new IllegalStateException("反馈、配置控制权或世界代次不允许检查自动访问面");
                    }
                    ensureReady();
                    return logisticsInventory().transferAllowed(candidate,configuration,before,reserved,runningEpisode);
                }finally{walkLock.unlock();}
            }
            @Override public void validateWorkbench(TaskConfiguration.Endpoint station)throws Exception {
                ensureReady(); workbench.validate(station);
            }
            @Override public List<WorkbenchTransaction.Stack> preflightWorkbench(WorkbenchTransaction.Intent intent)throws Exception {
                ensureReady();return workbench.preflight(intent);
            }
            @Override public WorkbenchTransaction.Receipt craft(WorkbenchTransaction.Intent intent,String runningEpisode,long sequence)throws Exception {
                walkLock.lock();try{
                    if (feedbackUnavailable || configurationLease != null) { throw new IllegalStateException("反馈失效或配置接管，禁止新加工动作"); }
                    ensureReady();return workbench.craft(intent,runningEpisode,sequence);
                }finally{walkLock.unlock();}
            }
            @Override public WorkbenchTransaction.Stack inspectFluidCarrier(TaskConfiguration.Endpoint source,String fluidIdentity,int amountMb,String runningEpisode)throws Exception {
                walkLock.lock();try{
                    requireFluidAccess(runningEpisode);
                    if(fluidTransfer==null){fluidTransfer=new GenericFluidTransfer(player,ready.worldKey);}
                    return fluidTransfer.inspectCarrier(source,fluidIdentity,amountMb);
                }finally{walkLock.unlock();}
            }
            @Override public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(TaskConfiguration.Endpoint source,String fluidIdentity,int maxMb,String runningEpisode)throws Exception {
                walkLock.lock();try{
                    requireFluidAccess(runningEpisode);
                    if(fluidTransfer==null){fluidTransfer=new GenericFluidTransfer(player,ready.worldKey);}
                    return fluidTransfer.inspectCarrierAmount(source,fluidIdentity,maxMb);
                }finally{walkLock.unlock();}
            }
            @Override public TaskRuntime.FluidCarrierSelection inspectFilledFluidCarrierAmount(TaskConfiguration.Endpoint source,String fluidIdentity,int maxMb,String runningEpisode)throws Exception {
                walkLock.lock();try{
                    requireFluidAccess(runningEpisode);
                    if(fluidTransfer==null){fluidTransfer=new GenericFluidTransfer(player,ready.worldKey);}
                    return fluidTransfer.inspectFilledCarrierAmount(source,fluidIdentity,maxMb);
                }finally{walkLock.unlock();}
            }
            @Override public Map<String,Long> inspectBackpackFluid(TaskConfiguration.Endpoint anchor,List<WorkbenchTransaction.Stack> expected,String runningEpisode)throws Exception {
                walkLock.lock();try{
                    requireFluidAccess(runningEpisode);
                    if(fluidTransfer==null){fluidTransfer=new GenericFluidTransfer(player,ready.worldKey);}
                    return fluidTransfer.inspectBackpackFluid(anchor,expected);
                }finally{walkLock.unlock();}
            }
            @Override public org.betterautosteve.inventory.GenericFluidPort.Observation readFluid(TaskConfiguration.FluidBinding binding,String runningEpisode)throws Exception {
                walkLock.lock();try{
                    requireFluidAccess(runningEpisode);
                    return new org.betterautosteve.inventory.GenericFluidPort(player,ready.worldKey).capture(binding.address);
                }finally{walkLock.unlock();}
            }
            @Override public GenericFluidTransfer.Request prepareFluid(String taskId,String snapshotId,String actionId,
                    String runningEpisode,long generation,long revision,long sequence,TaskConfiguration.FluidBinding binding,
                    GenericFluidTransfer.Direction direction,int carrierSlot,int amountMb,List<Integer> reserved)throws Exception {
                walkLock.lock();try{
                    requireFluidAccess(runningEpisode);
                    if(fluidTransfer==null){fluidTransfer=new GenericFluidTransfer(player,ready.worldKey);}
                    return fluidTransfer.prepare(taskId,snapshotId,actionId,runningEpisode,generation,revision,sequence,
                            binding.stepNodeId,binding.address,direction,carrierSlot,binding.fluidIdentity,amountMb,reserved);
                }finally{walkLock.unlock();}
            }
            @Override public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,
                    GenericFluidTransfer.PendingScope scope)throws Exception {
                walkLock.lock();try{
                    requireFluidAccess(request.episode);
                    if(fluidTransfer==null){throw new IllegalStateException("缺少本会话的流体端口");}
                    return fluidTransfer.execute(request,exact->{
                        requireFluidAccess(request.episode);
                        TaskRuntimeStore.Envelope durable=ready.saved;
                        if(durable==null||durable.pendingFluid==null||durable.pendingFluidResult!=null
                                ||!durable.pendingFluid.toData().equals(exact)){
                            throw new IllegalStateException("已落盘记录未确认当前流体动作");
                        }
                        scope.requireDurablePending(exact);
                    });
                }finally{walkLock.unlock();}
            }
        });
    }
    public Map<String,Object> snapshot() { return published; }
    private void requireFluidAccess(String runningEpisode) {
        ensureReady();
        if(feedbackUnavailable||configurationLease!=null||!runningEpisode.equals(episode)){
            throw new IllegalStateException("流体端口的配置、世界或控制权已失效");
        }
    }
    static TaskConfiguration.Endpoint inventoryAnchor(TaskConfiguration.Endpoint endpoint){
        if(endpoint==null||endpoint.inventorySlots<1||!"inventory-api".equals(endpoint.adapter)||endpoint.adapterVersion!=1
                ||endpoint.location!=TaskConfiguration.Location.BLOCK){throw new IllegalArgumentException("批量库存读取缺少明确当前布局");}
        return endpoint.inventorySlot(endpoint.inventorySlots,0,endpoint.side);
    }
    private InventoryLogisticsAdapter logisticsInventory()throws ReflectiveOperationException {
        ensureReady();
        if(logisticsInventory==null){logisticsInventory=new InventoryLogisticsAdapter(player,ready.worldKey);}
        return logisticsInventory;
    }

    /** 在提交异步任务前锁定该次配置所属存档，切档后不得把旧请求投递给新世界。 */
    private WorldFiles currentFiles(String worldKey){
        WorldFiles current=ready;
        if(current==null||!current.worldKey.equals(worldKey)){
            throw new IllegalStateException("当前存档配置尚未就绪或世界已切换");
        }
        return current;
    }

    Path stationDirectory(String worldKey){
        return currentFiles(worldKey).taskPath.resolveSibling("stations");
    }

    SaveBookmarkIndex bookmarkIndex(String worldKey){
        return currentFiles(worldKey).bookmarks;
    }

    private interface ConfigurationWrite<T> {
        T run(Path folder)throws Exception;
    }

    private <T> Future<T> submitConfiguration(String worldKey,ConfigurationWrite<T> action){
        WorldFiles owner=currentFiles(worldKey);
        return files.submit(()->{
            synchronized(SaveBookmarkIndex.class){
                if(ready!=owner){throw new IOException("存档已切换，配置写入已取消");}
                if(owner.bookmarks!=null){owner.bookmarks.requireCurrent();}
                return action.run(owner.taskPath.resolveSibling("stations"));
            }
        });
    }

    Future<StorageProfileOperation> storageProfiles(StationBindings local,String scope,StorageProfiles before,
            StorageProfiles edited,boolean convert){
        return submitConfiguration(local.worldKey,folder->edited==null
                ?new StorageProfileOperation(StorageProfiles.load(folder,local),local,null)
                :StorageProfileOperation.save(folder,scope,local,before,edited,convert));
    }

    Future<StationBindings> readTaskStorage(ExecutionPlan plan,String world,String episode,String player,
            int dimension,String scope,StationBindings independent){
        return submitConfiguration(world,folder->StorageProfileOperation.resolve(folder,plan,world,episode,player,
                dimension,scope,independent));
    }

    Future<SerialRoute> readSerialRoute(ExecutionPlan plan,String worldKey,String playerUuid,int dimension,String treeScope){
        final Path stations=stationDirectory(worldKey);
        return files.submit(()->SerialRouteStore.readForSupply(stations,plan,worldKey,playerUuid,dimension,treeScope));
    }

    Future<SerialRoute> openSerialConfiguration(ExecutionPlan plan,String worldKey,String playerUuid,int dimension,
            String treeScope,boolean legacyEligible){
        return submitConfiguration(worldKey,stations->{
            SerialRoute loaded=SerialRouteStore.openConfiguration(stations,plan,worldKey,playerUuid,dimension,treeScope,legacyEligible);
            LOG.debug("event=serial_configuration_loaded group="+treeScope+" roots="+plan.treeRoots
                    +" configuredRecipes="+(loaded==null?0:loaded.configuredRecipeCount()));
            return loaded;
        });
    }

    Future<Path> writeSerialRoute(ExecutionPlan plan,SerialRoute route){
        // 与启动时读取共用文件队列，防止关闭配置后看到上一份路线。
        return submitConfiguration(route.worldKey,stations->SerialRouteStore.write(stations,plan,route));
    }

    /** 配置租约内认证新绑定的结构容量，文件确认后才发布带容量的不可变配置。 */
    Future<SerialRoute> saveSerialRecipeRoute(ExecutionPlan plan,SerialRecipeCapacity cursor,Map<String,Object> samples,int editedRecipe,
            boolean catalystOnly,String treeScope){
        SerialRoute route=cursor.submittedRoute();
        if(route.recipes==null&&!catalystOnly&&treeScope==null){
            return submitConfiguration(route.worldKey,folder->{SerialRouteStore.write(folder,plan,route);return route;});
        }
        walkLock.lock();try{
            if(serialRecipeSave!=null||configurationLease==null||!configurationReady(configurationLease.token)){
                throw new IllegalStateException("配置容量认证正忙或租约未就绪");
            }
            SerialRecipeSave request=new SerialRecipeSave(plan,cursor,samples,configurationLease.token,editedRecipe,catalystOnly,treeScope);
            serialRecipeSave=request;return request.result;
        }finally{walkLock.unlock();}
    }
    private static final class SerialRecipeSave {
        final ExecutionPlan plan;final SerialRoute route;final Map<String,Object> samples;final String token;
        final int editedRecipe;
        final boolean catalystOnly;
        final String treeScope;
        Set<Map<String,Object>> verifiedCatalystSlots=Collections.emptySet();
        final java.util.concurrent.CompletableFuture<SerialRoute> result=new java.util.concurrent.CompletableFuture<>();
        final SerialRecipeCapacity cursor;
        SerialRecipeCapacity.Access access;SerialRoute certified;Future<Path> writing;
        SerialRecipeSave(ExecutionPlan plan,SerialRecipeCapacity cursor,Map<String,Object> samples,String token,int editedRecipe,
                boolean catalystOnly,String treeScope){
            this.plan=plan;this.cursor=cursor;this.route=cursor.submittedRoute();this.samples=new LinkedHashMap<>(samples);this.token=token;
            this.editedRecipe=editedRecipe;this.catalystOnly=catalystOnly;this.treeScope=treeScope;
        }
    }
    static final class SerialRecipeSaveException extends Exception {
        private static final long serialVersionUID=1L;
        final transient SerialRoute certified;
        SerialRecipeSaveException(SerialRoute certified,Throwable cause){super(cause.getMessage(),cause);this.certified=certified;}
    }
    private void serviceSerialRecipeSave(){
        SerialRecipeSave request=serialRecipeSave;if(request==null){return;}
        try{
            if(request.writing!=null){
                if(!request.writing.isDone()){return;}
                request.writing.get();request.result.complete(request.certified);serialRecipeSave=null;return;
            }
            if(!configurationReady(request.token)||configurationLease.closing||ready==null
                    ||!ready.worldKey.equals(request.route.worldKey)||!episode.equals(configurationLease.episode)
                    ||!request.route.playerUuid.equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))
                    ||request.route.dimension!=((Number)field(player,"dimension","field_71093_bK")).intValue()){
                throw new IllegalStateException("绑定容量认证的玩家、世界或配置租约已变化");
            }
            if(request.catalystOnly){
                if(!request.samples.isEmpty()||!request.cursor.implicitRepair()&&request.route.catalystBindings.stream()
                        .noneMatch(binding->binding.independent()&&binding.recipeNodeId==request.editedRecipe)){
                    throw new IllegalStateException("催化剂槽位保存缺少当前配方的独立绑定");
                }
                request.certified=request.route;
                Set<Map<String,Object>> slots=configurationLease.catalystSlots.get(request.plan.snapshotId);
                if(slots!=null){request.verifiedCatalystSlots=new java.util.HashSet<>(slots);}
            }else if(request.access==null){
                if(request.route.recipes!=null){request.route.recipes.verify(request.plan,request.route);}
                request.access=new SerialRecipeCapacity.Access(){
                    @Override public SerialRecipeConfiguration.Capacity item(TaskConfiguration.Endpoint endpoint,String identity)throws Exception {
                        return itemCapacity(endpoint,identity,0);
                    }
                    @Override public SerialRecipeConfiguration.Capacity collectionItem(TaskConfiguration.Endpoint endpoint,String identity)throws Exception {
                        return itemCapacity(endpoint,identity,configurationLease.collectionReceipts.slotLimit(request.plan.snapshotId,endpoint));
                    }
                    private SerialRecipeConfiguration.Capacity itemCapacity(TaskConfiguration.Endpoint endpoint,String identity,int confirmedLimit)throws Exception {
                        Object sample=request.samples.get(identity);
                        if(sample==null){throw new IllegalStateException("当前 NEI 配方缺少完整物品样本："+identity);}
                        Map<String,Object> actual=new PlayerInventoryReader().captureStack(sample);
                        if(!identity.equals(actual.get("identity"))||!Integer.valueOf(1).equals(actual.get("count"))){
                            throw new IllegalStateException("绑定物品样本与当前 NEI 完整身份不符");
                        }
                        int slotLimit=confirmedLimit>0?confirmedLimit:remoteConfiguration!=null?remoteConfiguration.slotLimit(endpoint)
                                :GenericInventoryPort.forSerialLayoutConfiguration(player,request.route.worldKey).bindingSlotLimit(endpoint);
                        if(slotLimit<=0){throw new IllegalStateException("请重新选择并核实联机物品槽容量");}
                        return SerialRecipeConfiguration.Capacity.item(((Number)actual.get("stackLimit")).intValue(),slotLimit);
                    }
                    @Override public boolean hasItemSample(String identity)throws Exception {
                        Object sample=request.samples.get(identity);
                        return sample!=null&&!NeiPlanAdapter.configurationSampleHasContainer(sample);
                    }
                    @Override public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address endpoint,String identity,boolean input)throws Exception {
                        return fluidCapacity(endpoint,identity,input,false);
                    }
                    @Override public SerialRecipeConfiguration.Capacity collectionFluid(GenericFluidPort.Address endpoint,String identity)throws Exception {
                        SerialRecipeConfiguration.Capacity saved=configurationLease.collectionReceipts.find(request.plan.snapshotId,endpoint,identity);
                        if(saved!=null){return saved;}
                        try{return fluidCapacity(endpoint,identity,false,false);}
                        catch(ReflectiveOperationException|IllegalStateException unavailable){
                            throw new IllegalStateException("请靠近并重新核验流体端口 ("+endpoint.x+", "+endpoint.y+", "+endpoint.z+") · "+message(unavailable),unavailable);
                        }
                    }
                    @Override public boolean capacityPending(){
                        return remoteConfiguration!=null&&remoteConfiguration.bindingPending();
                    }
                    @Override public SerialRecipeConfiguration.Capacity alternativeFluid(GenericFluidPort.Address endpoint,String identity)throws Exception {
                        return fluidCapacity(endpoint,identity,true,true);
                    }
                    private SerialRecipeConfiguration.Capacity fluidCapacity(GenericFluidPort.Address endpoint,String identity,boolean input,boolean optional)throws Exception {
                        if(remoteConfiguration!=null){
                            return remoteConfiguration.fluidCapacity(endpoint,identity,input,optional,request.token,episode,
                                    request.route.playerUuid,request.plan.snapshotId);
                        }
                        GenericFluidPort.Observation observed=new GenericFluidPort(player,request.route.worldKey).captureBindingCapacity(endpoint,identity,input);
                        if(!Boolean.TRUE.equals(observed.directionAllowed)){
                            if(optional&&Boolean.FALSE.equals(observed.directionAllowed)){return null;}
                            throw new IllegalStateException("流体"+(input?"输入":"输出")+"端口未通过方向核验 · ("
                                    +endpoint.x+", "+endpoint.y+", "+endpoint.z+") 面 "+endpoint.side);
                        }
                        return SerialRecipeConfiguration.Capacity.fluid(SerialRecipeCapacity.tankCapacity(observed));
                    }
                };
            }
            if(!request.catalystOnly){request.certified=request.cursor.poll(request.access);if(request.certified==null){return;}}
            WorldFiles owner=currentFiles(request.route.worldKey);
            request.writing=files.submit(()->{
                try{
                    synchronized(SaveBookmarkIndex.class){
                        if(ready!=owner){throw new IOException("存档已切换，配置写入已取消");}
                        if(owner.bookmarks!=null){owner.bookmarks.requireCurrent();}
                        Path folder=owner.taskPath.resolveSibling("stations");
                        if(request.catalystOnly||request.cursor.repairing()){
                            SerialRoute prior=SerialRouteStore.readForSupply(folder,request.plan,request.route.worldKey,request.route.playerUuid,
                                    request.route.dimension,request.treeScope);
                            request.cursor.verifyRepairBase(prior);
                            if(request.cursor.implicitRepair()){
                                CatalystEditorDraft.verifyImplicit(prior,request.route,request.editedRecipe,request.verifiedCatalystSlots);
                            }else if(request.catalystOnly){
                                if(prior==null||prior.recipes==null){prior=emptySerialRoute(request.route);}
                                requireCatalystOnlyChange(prior,request.route,request.editedRecipe,request.verifiedCatalystSlots);
                                // 普通编辑可同步同配方，失效列表只提交玩家重新选择的节点。
                                request.certified=request.cursor.synchronizeIdenticalRecipes(request.route);
                            }
                        }
                        Path result=SerialRouteStore.write(folder,request.plan,request.certified,request.treeScope);
                        request.result.complete(request.certified);return result;
                    }
                }catch(Exception error){
                    request.result.completeExceptionally(new SerialRecipeSaveException(request.certified,error));throw error;
                }
            });
        }catch(Exception|LinkageError error){
            if(remoteConfiguration!=null){remoteConfiguration.cancelBinding();}
            request.result.completeExceptionally(request.certified==null?error:new SerialRecipeSaveException(request.certified,error));serialRecipeSave=null;
        }
    }

    private static SerialRoute emptySerialRoute(SerialRoute route){
        return new SerialRoute(route.worldKey,route.playerUuid,route.dimension,Collections.emptyList());
    }

    static void requireCatalystOnlyChange(SerialRoute prior,SerialRoute next,int recipeId,Set<Map<String,Object>> verifiedSlots){
        List<CatalystRouteBindings.Binding> changed=new ArrayList<>(next.catalystBindings);
        changed.removeAll(prior.catalystBindings);
        if(changed.isEmpty()&&SerialEditorDraft.sameRoute(prior,next)){return;}
        if(changed.size()!=1||!changed.get(0).independent()||changed.get(0).recipeNodeId!=recipeId){
            throw new IllegalStateException("只允许保存当前配方选中的催化剂节点");
        }
        CatalystRouteBindings.Binding edited=changed.get(0);
        if(!SerialEditorDraft.sameRoute(withoutCatalystNode(prior,edited.setup,recipeId),withoutCatalystNode(next,edited.setup,recipeId))){
            throw new IllegalStateException("保存催化剂时其它配置已经改变，请重新打开配置");
        }
        CatalystRouteBindings.Binding previous=prior.catalystBindings.stream().filter(binding->edited.setup.equals(binding.setup)).findFirst().orElse(null);
        for(Map.Entry<String,TaskConfiguration.Endpoint> slot:edited.catalystSlots.entrySet()){
            TaskConfiguration.Endpoint saved=previous==null?null:previous.catalystSlots.get(slot.getKey());
            Map<String,Object> endpoint=slot.getValue().toData();
            if((saved==null||!endpoint.equals(saved.toData()))&&!verifiedSlots.contains(endpoint)){
                throw new IllegalStateException("缺少当前配置租约中的原生催化剂槽确认，请重新选槽");
            }
        }
    }

    private static SerialRoute withoutCatalystNode(SerialRoute route,String changedId,int recipeId){
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        nodes.removeIf(node->node.kind.catalyst()&&changedId.equals(node.id));
        List<CatalystRouteBindings.Binding> bindings=new ArrayList<>(route.catalystBindings);
        bindings.removeIf(binding->changedId.equals(binding.setup));
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        if(route.recipes!=null){
            for(SerialRecipeConfiguration.Group group:route.recipes.groups){
                List<String> ids=new ArrayList<>(group.nodeIds);
                ids.remove(changedId);
                boolean emptyEditedGroup=group.recipeNodeId==recipeId&&ids.isEmpty()&&group.capacities.isEmpty()
                        &&group.itemOutputs.isEmpty()&&group.fluidOutputs.isEmpty();
                if(!emptyEditedGroup){groups.add(group.withNodes(ids));}
            }
        }
        return route.withNodes(nodes).withCatalystBindings(bindings)
                .withRecipes(groups.isEmpty()?null:new SerialRecipeConfiguration(groups));
    }

    String enqueueSerialStartAfterHandoff(ExecutionPlan plan,SerialRoute route,StationBindings saved,String runningEpisode){
        return enqueueSerialStartAfterHandoff(plan, route, saved, runningEpisode, Collections.emptyList());
    }

    String enqueueSerialStartAfterHandoff(ExecutionPlan plan,SerialRoute route,StationBindings saved,String runningEpisode,
            List<WorkbenchSelection> recipes){
        return enqueueSerialStartAfterHandoff(plan,route,saved,runningEpisode,recipes,null,null);
    }
    String enqueueSerialStartAfterHandoff(ExecutionPlan plan,SerialRoute route,StationBindings saved,String runningEpisode,
            List<WorkbenchSelection> recipes,String scope,String closeRequest){
        if(plan==null){throw new IllegalArgumentException("缺少冻结计划");}
        plan.requireDispatchable();
        Set<String> scopes=NeiSupplyCatalog.activeScopes(scope);
        walkLock.lock();try{
            if(!Boolean.TRUE.equals(published.get("defaultContainerReady"))||treeClose==null
                    ||treeClose.expired()||(treeClose.taskStart||closeRequest!=null)&&!treeClose.id.equals(closeRequest)
                    ||!"READY".equals(treeCloseStatus.get("state"))||!route.worldKey.equals(treeClose.worldKey)
                    ||!route.playerUuid.equals(treeClose.playerUuid)||route.dimension!=treeClose.dimension
                    ||!runningEpisode.equals(treeClose.episode)){
                throw new IllegalStateException("原容器或路线的世界身份尚未得到恢复确认");
            }
            treeClose=null;treeCloseStatus=Collections.emptyMap();
            if(remoteSession()){requireRemoteProtocol();}
            return enqueue(new Command(runningEpisode){@Override void execute(){
                try{
                    if(remoteSession()){
                        startRemoteRoute(plan,route,saved,runningEpisode,recipes,scope);
                        remoteRun.catalystScopes=scopes;
                    }else{
                        startSerialRoute(plan,route,saved,runningEpisode,recipes);
                        catalystScopes=scopes;
                        startChain(scope,saved);
                    }
                }
                catch(RuntimeException error){throw error;}
                catch(Exception error){throw new IllegalStateException(error.getMessage(),error);}
            }},false,true);
        }finally{walkLock.unlock();}
    }

    private void startRemoteRoute(ExecutionPlan plan,SerialRoute route,StationBindings saved,String runningEpisode,
            List<WorkbenchSelection> recipes,String scope)throws Exception {
        plan.requireDispatchable();
        requireRemoteProtocol();
        if(remoteRun!=null&&remoteRun.running()){throw new IllegalStateException("已有联机任务正在运行");}
        if(remoteRun!=null){remoteRun.releasePulse();}
        if(remoteRelease!=null||remoteRun!=null&&remoteRun.hasUnreleasedInput()){
            throw new IllegalStateException("旧移动按键尚未释放");
        }
        if(ready==null||!ready.worldKey.equals(route.worldKey)||!episode.equals(runningEpisode)
                ||!defaultContainerReady()||!route.playerUuid.equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))
                ||((Number)field(player,"dimension","field_71093_bK")).intValue()!=route.dimension){
            throw new IllegalStateException("远程服务器、玩家、维度或任务代次已变化");
        }
        String problem=route.configurationProblem(plan);if(!problem.isEmpty()){throw new IllegalStateException(problem);}
        requireSerialCraftRecipes(route,plan,recipes);
        ChainPreflight.Job root=new ChainPreflight.Job(scope==null?"remote-main":scope,plan,route,null,saved,null);
        clearSupplyState();clearBindingReview();
        remoteRun=new RemoteRun(remoteClient,player,world,stationDirectory(route.worldKey),files,runningEpisode,root,recipes);
        serialInputEpisode=null;
        serialMode=true;serialMainPlan=plan;serialMainRoute=route;serialMainScope=root.scope;serialStations=saved;
        setSerialRunId(remoteRun.id);
    }

    static void requireSerialCraftRecipes(SerialRoute route, ExecutionPlan plan, List<WorkbenchSelection> recipes) {
        for (SerialRoute.Node node : route.nodes) {
            if (!node.kind.craft()) { continue; }
            Integer id = node.craftRecipeNodeId();
            if (id == null || plan.treeSteps.stream().noneMatch(step -> step.node.id == id
                    && recipes.stream().anyMatch(recipe -> recipe.nodeId == id && recipe.recipeKey.equals(step.node.recipeKey)
                            && recipe.output.equals(step.node.output) && recipe.outputPerRun == step.node.outputPerRun
                            && recipe.inputsPerRun.equals(step.node.inputsPerRun)&&recipe.returnsPerRun.equals(step.node.returnsPerRun)))) {
                throw new IllegalStateException("当前 NEI 树缺少已绑定的工作台配方，请重新绑定");
            }
        }
    }

    private void startSerialRoute(ExecutionPlan plan,SerialRoute route,StationBindings saved,String runningEpisode,
            List<WorkbenchSelection> recipes)throws Exception {
        plan.requireSerialOutputCompatibility(serialRecipeScope(plan,route),route);
        ensureReady();
        if(!defaultContainerReady()||!episode.equals(runningEpisode)||!route.worldKey.equals(ready.worldKey)
                ||!route.playerUuid.equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))
                ||((Number)field(player,"dimension","field_71093_bK")).intValue()!=route.dimension||walkRequest!=null||clientMovementOwned){
            throw new IllegalStateException("真实玩家、世界或默认容器变化，未开始操作路线");
        }
        String problem=route.configurationProblem(plan);
        if(!problem.isEmpty()){throw new IllegalStateException(problem);}
        if(catalystTransfer!=null){throw new IllegalStateException("请等催化剂原生窗口安全关闭");}
        requireSerialCraftRecipes(route, plan, recipes);
        if(saved!=null&&(!saved.worldKey.equals(route.worldKey)||!saved.episode.equals(runningEpisode)||saved.dimension!=route.dimension
                ||!saved.playerUuid.equals(route.playerUuid)||!StationBindings.sameConfigurationTree(saved.plan,plan))){
            throw new IllegalStateException("仓储配置和当前树或玩家不符");
        }
        SerialRoute savedRoute=route;
        route=verifyNewAlternativeCapacities(plan,route);
        SerialRouteWorldPort.Access access=serialAccess(runningEpisode,route,plan);
        SerialRouteWorldPort nextPort=newSerialRecipePort(access,route,plan,runningEpisode,saved,null,recipes);
        SerialRouteRun nextRun=route.catalystBindings.isEmpty()?new SerialRouteRun(route,nextPort):SerialRouteRun.withCatalysts(route,nextPort);
        // 再次开始只读取本次树、配置和实物；旧轮动作引用撤销，历史文件原样保留。
        pauseSerialRoute();
        serialMode=true;
        configuredStartPending=null;epochArchive=null;
        serialPort=nextPort;
        serialRun=nextRun;
        serialMainPlan=plan;
        serialMainRoute=savedRoute;
        clearBindingReview();
        setSerialRunId(UUID.randomUUID().toString());
        serialPort.guard=machineGuard();
        serialPort.manageSpace(new BackpackLedger());
        monitor=serialPort.monitor;
        preflightOrdinal=0;
        serialPort.timingContext(serialSupplyRunId,0);
        serialInputEpisode=null;
        runtime.pause();
        workspaceOrigin=null;
        serialFailure="";
    }
    private SerialRouteWorldPort newSerialRecipePort(SerialRouteWorldPort.Access access,SerialRoute route,ExecutionPlan plan,
            String runningEpisode,StationBindings saved,SerialRouteRun.Missing missing,List<WorkbenchSelection> recipes)throws Exception {
        if(route.catalystBindings.isEmpty()){
            return new SerialRouteWorldPort(access,()->serverObservationSequence,route,plan,runningEpisode,saved,missing,recipes);
        }
        WorldFiles destination=ready;
        CatalystLedger ledger=new CatalystLedger(destination.serialPath.getParent(),route,plan);
        CatalystRunFile checkpoint=new CatalystRunFile(ledger,files,()->{destination.validatePath();return null;});
        CatalystMachineOperations.Machine machine=catalystMachine(access,route,plan,runningEpisode);
        return new SerialRouteWorldPort(access,()->serverObservationSequence,route,plan,runningEpisode,saved,missing,recipes,
                checkpoint,new CatalystMachineOperations(machine,ledger));
    }

    private static Set<Integer> serialRecipeScope(ExecutionPlan plan,SerialRoute route){
        if(plan.scoped()){return new java.util.HashSet<>(plan.configuredNodeIds);}
        if(route==null||route.recipes==null){return null;}
        Set<Integer> configured=new java.util.HashSet<>();
        for(SerialRecipeConfiguration.Group group:route.recipes.groups){if(!group.nodeIds.isEmpty()){configured.add(group.recipeNodeId);}}
        return configured;
    }

    /** 从已授权的物理槽读取结构。新候选容量只用于本轮，投料前仍检查实物与侧面。 */
    private SerialRoute verifyNewAlternativeCapacities(ExecutionPlan plan,SerialRoute route)throws ReflectiveOperationException {
        if(route.recipes==null){return route;}
        SerialRecipeConfiguration refreshed=route.recipes;
        for(SerialRecipeConfiguration.Group group:route.recipes.groups){
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
            if(recipe==null||plan.unavailableRecipes.containsKey(recipe.id)||recipe.verifiedItemAlternatives.isEmpty()
                    ||!org.betterautosteve.task.SerialRecipePlan.singleMachine(group,route.nodes)){continue;}
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>(group.capacities);
            for(SerialRoute.Node node:route.nodes){
                if(node.kind!=SerialRoute.Kind.ITEM_INPUT||node.item==null||!group.nodeIds.contains(node.id)){continue;}
                List<String> verified=SerialRecipeCapacity.unverifiedInputs(recipe,group,node);
                String preferred=SerialRecipeConfiguration.itemKey(node.item,node.identity);
                if(!capacities.containsKey(preferred)){
                    List<String> choices=recipe.verifiedItemAlternatives.getOrDefault(node.identity,Collections.emptyList());
                    if(!choices.contains(node.identity)||choices.stream().noneMatch(identity->
                            capacities.containsKey(SerialRecipeConfiguration.itemKey(node.item,identity)))){continue;}
                    verified.add(0,node.identity);
                }
                if(verified.isEmpty()){continue;}
                GenericInventoryPort.LayoutConfiguration layout=GenericInventoryPort.forSerialLayoutConfiguration(player,route.worldKey);
                int limit;
                try{
                    limit=layout.bindingSlotLimit(node.item);
                }catch(ReflectiveOperationException|IllegalArgumentException unavailable){
                    LOG.debug("event=serial_alternative_slot_rejected node="+recipe.id+" slot="+node.item.slot+" reason="+message(unavailable));
                    continue;
                }
                for(String variant:verified){
                    String key=variant.equals(node.identity)?preferred:
                            SerialRecipeConfiguration.alternativeItemKey(node.item,node.identity,variant);
                    if(capacities.containsKey(key)){continue;}
                    Object sample=SerialRecipeCapacity.alternativeSample(variant);
                    if(sample==null){
                        LOG.debug("event=serial_alternative_sample_unavailable node="+recipe.id+" slot="+node.item.slot);
                        continue;
                    }
                    Map<String,Object> actual=new PlayerInventoryReader().captureStack(sample);
                    if(!variant.equals(actual.get("identity"))||!Integer.valueOf(1).equals(actual.get("count"))){continue;}
                    capacities.put(key,SerialRecipeConfiguration.Capacity.item(((Number)actual.get("stackLimit")).intValue(),limit));
                }
            }
            if(!group.capacities.equals(capacities)){refreshed=refreshed.withGroup(group.withCapacities(capacities));}
        }
        return refreshed==route.recipes?route:route.withRecipes(refreshed);
    }

    CatalystWindowTransfer catalystTransfer(){return catalystTransfer;}

    private CatalystMachineOperations.Machine catalystMachine(SerialRouteWorldPort.Access access,SerialRoute route,
            ExecutionPlan plan,String runningEpisode){
        Map<String,CatalystRouteBindings.Stage> stages=SerialRecipeConfiguration.catalystStages(plan,route);
        return new CatalystMachineOperations.Machine(){
            @Override public boolean reach(TaskConfiguration.Endpoint station)throws Exception{return access.reach(station);}
            @Override public WorkbenchTransaction.Stack inspect(TaskConfiguration.Endpoint station)throws Exception{
                requireSerialAccess(runningEpisode);
                return NativeCatalystSlot.inspectStation(player,world,station);
            }
            @Override public SerialRouteRun.Progress move(CatalystLedger.Debt permit,boolean install,int slot,int amount,
                    CatalystRunFile checkpoint)throws Exception{
                if(catalystTransfer==null){
                    requireSerialAccess(runningEpisode);
                    if(!access.reach(permit.slot)){return SerialRouteRun.Progress.busy("正在前往催化剂机器");}
                    CatalystRouteBindings.Stage stage=stages.get(permit.nodeId);
                    if(stage==null||!stage.permits(permit)){
                        throw new IllegalStateException("催化剂搬运槽不属于当前任务");
                    }
                    TaskConfiguration.Endpoint endpoint=permit.slot;
                    if(!approachOpening(endpoint,runningEpisode)){return SerialRouteRun.Progress.busy("正在靠近允许开窗的面");}
                    ConfigurationRead.Request request=ConfigurationRead.Request.nativeSlotWindow(UUID.randomUUID().toString(),
                            route.worldKey,runningEpisode,route.playerUuid,plan.snapshotId,route.dimension,endpoint.x,endpoint.y,
                            endpoint.z,0,ConfigurationRead.Kind.INVENTORY,endpoint.side,true);
                    catalystTransfer=new CatalystWindowTransfer(request,serverObservationSequence,stage,permit,install,slot,amount);
                }
                CatalystWindowTransfer transfer=catalystTransfer;
                if(!transfer.matches(permit,install,slot,amount)){throw new IllegalStateException("已有不同的催化剂动作");}
                SerialRouteRun.Progress progress;
                try{progress=transfer.poll(player,world,()->catalystTransfer==transfer
                        &&catalystAuthorized(runningEpisode),checkpoint,access::reach);}
                catch(CatalystWindowTransfer.BackpackReselect changed){
                    catalystTransfer=null;access.discardReads();throw changed;
                }
                if(progress.finished()){catalystTransfer=null;access.discardReads();}
                return progress;
            }
        };
    }

    private boolean catalystAuthorized(String runningEpisode){
        return Thread.currentThread()==owner&&!blocked&&!feedbackUnavailable&&configurationLease==null
                &&runningEpisode.equals(episode)&&runningEpisode.equals(serialInputEpisode)&&serialOwnsTask()
                &&!runningEpisode.equals(serialInputRevoked.get())&&!stopRequestedFor(runningEpisode)
                &&walkRequest==null&&!clientMovementOwned;
    }

    private void stopCatalystWindow(){
        CatalystWindowTransfer transfer=catalystTransfer;
        if(transfer==null){return;}
        if(!transfer.request.episode.equals(episode)){catalystTransfer=null;return;}
        transfer.closeAfterStop(defaultContainerReady());
        if(transfer.released||!transfer.armed&&defaultContainerReady()&&transfer.clientWindowId==0){
            catalystTransfer=null;
        }
    }

    private SerialRouteWorldPort.Access serialAccess(String runningEpisode,SerialRoute route,ExecutionPlan plan){
        final Path runJournal=ready.serialPath.resolveSibling("serial-route-run-"+UUID.randomUUID().toString()+".json");
        final Set<TaskConfiguration.Endpoint> inputCleanupSlots=new java.util.HashSet<>();
        for(org.betterautosteve.task.SerialInputCleanupPlan.Group group:configuredInputCleanup(route,plan).values()){
            inputCleanupSlots.addAll(group.itemSlots);inputCleanupSlots.addAll(group.catalystSlots);
        }
        return new SerialRouteWorldPort.Access(){
            private InventoryLogisticsAdapter inventory;
            private GenericFluidTransfer fluids;
            private EmptyFluidCarrierMerge emptyCarriers;
            private CarrierExchange exchange;
            private org.betterautosteve.inventory.GtVirtualCircuit circuits;
            private GenericInventoryPort.PlayerRead backpackSearch;
            private List<WorkbenchTransaction.Stack> searchStacks;
            private GenericInventoryPort transportPort;
            private GenericFluidPort fluidPort,remoteFluidPort;
            private InventoryLogisticsAdapter inventory()throws ReflectiveOperationException {
                if(inventory==null){inventory=new InventoryLogisticsAdapter(player,routeWorld());}
                return inventory;
            }
            private String routeWorld(){return ready.worldKey;}
            @Override public int boundSlotLimit(TaskConfiguration.Endpoint endpoint)throws Exception {
                requireSerialAccess(runningEpisode);
                // 布局接口允许远距离配置，到站写入前仍须核对真实触及、访问权限与绑定面。
                new GenericInventoryPort(player,routeWorld()).validateStation(endpoint);
                return GenericInventoryPort.forSerialLayoutConfiguration(player,routeWorld()).bindingSlotLimit(endpoint);
            }
            @Override public void requireStationMutation(TaskConfiguration.Endpoint endpoint){
                requireSerialAccess(runningEpisode);
            }
            @Override public Future<Map<String,TaskConfiguration.Endpoint>> readSavedCatalysts(TaskConfiguration.Endpoint endpoint){
                requireSerialAccess(runningEpisode);
                Path folder=stationDirectory(route.worldKey);
                Set<String> scopes=catalystScopes;
                return files.submit(()->SerialRouteStore.readSavedCatalystReturns(folder,route.playerUuid,endpoint,scopes));
            }
            @Override public TaskRuntime.Slot remoteCatalystSlot(TaskConfiguration.Endpoint endpoint)throws Exception{
                requireSerialAccess(runningEpisode);
                WorkbenchTransaction.Stack stack=NativeCatalystSlot.inspectStation(player,world,endpoint,true);
                requireSerialAccess(runningEpisode);
                return new TaskRuntime.Slot(endpoint,stack.item,stack.count,stack.slotLimit,stack.stackLimit);
            }
            @Override public TaskRuntime.Slot pollCatalystCleanupRead(TaskConfiguration.Endpoint endpoint)throws Exception{
                requireSerialAccess(runningEpisode);
                WorkbenchTransaction.Stack stack=NativeCatalystSlot.inspectStation(player,world,endpoint);
                return new TaskRuntime.Slot(endpoint,stack.item,stack.count,stack.slotLimit,stack.stackLimit);
            }
            @Override public SerialRouteRun.Progress pollNativeInputCleanup(TaskConfiguration.Endpoint endpoint,String identity,int slot,
                    int amount,CatalystRunFile checkpoint,CatalystWindowTransfer.Journal journal,CatalystWindowTransfer.Approach approach,
                    SerialRouteWorldPort.CatalystReturn permit)throws Exception{
                if(catalystTransfer==null){
                    requireSerialAccess(runningEpisode);
                    if(!reach(endpoint)){return SerialRouteRun.Progress.busy("正在前往机器清理输入槽");}
                    TaskConfiguration.Endpoint configured=permit==null?endpoint:permit.configured;
                    if(permit!=null&&(checkpoint==null||!permit.permits(endpoint,identity))
                            ||inputCleanupSlots.stream().noneMatch(saved->saved.toData().equals(configured.toData()))){
                        throw new IllegalStateException("输入槽清理超出本轮路线绑定");
                    }
                    Object tile=new GenericInventoryPort(player,routeWorld()).validateStation(endpoint);
                    Class<?> gt=Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity");
                    Class<?> basic=Class.forName("gregtech.api.metatileentity.implementations.MTEBasicMachine");
                    if(!gt.isInstance(tile)||!basic.isInstance(gt.getMethod("getMetaTileEntity").invoke(tile))){return null;}
                    try{NativeCatalystSlot.inputLayout(tile,endpoint);}
                    catch(IllegalStateException unsupported){return null;}
                    if(!approachOpening(endpoint,runningEpisode)){return SerialRouteRun.Progress.busy("正在靠近允许开窗的面");}
                    ConfigurationRead.Request request=ConfigurationRead.Request.nativeSlotWindow(UUID.randomUUID().toString(),route.worldKey,
                            runningEpisode,route.playerUuid,plan.snapshotId,route.dimension,endpoint.x,endpoint.y,endpoint.z,0,
                            ConfigurationRead.Kind.INVENTORY,endpoint.side,true);
                    catalystTransfer=new CatalystWindowTransfer(request,serverObservationSequence,endpoint,identity,slot,amount);
                }
                CatalystWindowTransfer transfer=catalystTransfer;
                if(!transfer.matchesCleanup(endpoint,identity,slot,amount)){throw new IllegalStateException("原生输入槽已有其它动作");}
                SerialRouteRun.Progress progress;
                try{progress=transfer.pollCleanup(player,world,()->catalystTransfer==transfer&&catalystAuthorized(runningEpisode),checkpoint,journal,approach);}
                catch(CatalystWindowTransfer.BackpackReselect changed){
                    catalystTransfer=null;discardReads();throw changed;
                }
                if(progress.finished()){catalystTransfer=null;discardReads();}
                return progress;
            }
            @Override public TaskConfiguration.Endpoint inventoryOrigin()throws Exception {
                requireSerialAccess(runningEpisode);
                return TaskConfiguration.Endpoint.block(route.worldKey,route.dimension,
                        (int)Math.floor(coordinate(player,"posX","field_70165_t")),
                        (int)Math.floor(coordinate(player,"posY","field_70163_u")),
                        (int)Math.floor(coordinate(player,"posZ","field_70161_v")),"walk-origin",1,0,-1);
            }
            @Override public boolean reach(TaskConfiguration.Endpoint endpoint)throws Exception {
                requireSerialAccess(runningEpisode);
                if(workspaceOrigin==null){workspaceOrigin=new double[]{coordinate(player,"posX","field_70165_t"),
                        coordinate(player,"posY","field_70163_u"),coordinate(player,"posZ","field_70161_v")};}
                List<TaskConfiguration.Endpoint> scope=Collections.singletonList(endpoint);
                CommonWorkspace.validateTour(scope,((Number)field(player,"dimension","field_71093_bK")).intValue(),
                        workspaceOrigin[0],workspaceOrigin[1],workspaceOrigin[2]);
                return approachWorkspace(scope,runningEpisode);
            }
            @Override public void releaseStorageWalk(TaskConfiguration.Endpoint endpoint){
                walkLock.lock();
                try{
                    requireSerialAccess(runningEpisode);
                    WalkRequest request=walkRequest;
                    if(request==null){return;}
                    WalkFeedback feedback=walkFeedback;
                    if(!runningEpisode.equals(request.episode)||!request.scope.equals(scopeKey(Collections.singletonList(endpoint)))
                            ||feedback==null||!request.id.equals(feedback.id)||!"BLOCKED".equals(feedback.state.get("phase"))
                            ||!Boolean.FALSE.equals(feedback.state.get("ownsForward"))||clientMovementOwned){
                        throw new IllegalStateException("仓储导航未确认释放，停止本轮");
                    }
                    walkingDoors.cancel(request.id);walkRequest=null;
                }finally{walkLock.unlock();}
            }
            @Override public TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().read(endpoint);
            }
            @Override public TaskRuntime.Slot pollRead(TaskConfiguration.Endpoint endpoint)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().pollRead(endpoint);
            }
            @Override public List<TaskRuntime.Slot> pollSourceSlots(List<TaskConfiguration.Endpoint> endpoints,String requiredItem)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().pollSourceSlots(endpoints,requiredItem);
            }
            @Override public TaskRuntime.Slot remoteOutputSlot(TaskConfiguration.Endpoint endpoint)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().remoteOutputSlot(endpoint);
            }
            @Override public List<TaskRuntime.Slot> pollRemoteOutputAllowed(List<TaskRuntime.Slot> rows)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().pollRemoteOutputAllowed(rows);
            }
            @Override public List<TaskRuntime.Slot> pollRemoteSourceSlots(List<TaskConfiguration.Endpoint> endpoints)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().remoteStockSlots(endpoints);
            }
            @Override public List<TaskRuntime.Slot> pollRemoteStockAllowed(List<TaskRuntime.Slot> rows)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().pollRemoteStockAllowed(rows,null,null);
            }
            @Override public List<TaskRuntime.Slot> pollRemoteStockAllowed(List<TaskRuntime.Slot> rows,Map<String,Object> samples,
                    Set<String> wanted)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().pollRemoteStockAllowed(rows,samples,wanted);
            }
            @Override public List<TaskRuntime.Slot> pollRemoteStorageStock(List<TaskRuntime.Slot> rows,
                    Map<String,GenericFluidTransfer.Contents> contents)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().pollRemoteStockAllowed(rows,null,null,fluidTransfer(),contents);
            }
            @Override public List<TaskRuntime.Slot> pollCraftStockAllowed(List<TaskRuntime.Slot> rows)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().pollCraftStockAllowed(rows);
            }
            @Override public List<TaskRuntime.Slot> pollStorageStock(List<TaskRuntime.Slot> rows,
                    Map<String,GenericFluidTransfer.Contents> contents)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().pollStorageStock(rows,fluidTransfer(),contents);
            }
            @Override public List<TaskRuntime.Slot> pollCraftStockAllowed(List<TaskRuntime.Slot> rows,Map<String,Object> samples,
                    java.util.Set<String> wanted)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().pollCraftStockAllowed(rows,samples,wanted);
            }
            @Override public List<TaskRuntime.Slot> readReceiving(List<TaskConfiguration.Endpoint> endpoints)throws Exception {
                requireSerialAccess(runningEpisode);
                TaskConfiguration.Endpoint anchor=endpoints.get(0);
                List<TaskRuntime.Slot> result=new java.util.ArrayList<TaskRuntime.Slot>();
                if(anchor.inventorySlots>0&&endpoints.stream().allMatch(endpoint->endpoint.side==anchor.side&&endpoint.inventorySlots==anchor.inventorySlots)){
                    GenericInventoryPort.Layout whole=new GenericInventoryPort(player,ready.worldKey).capture(inventoryAnchor(anchor));
                    for(TaskConfiguration.Endpoint endpoint:endpoints){
                        if(!whole.accessible.contains(endpoint.slot)){throw new IllegalStateException("接收容器访问范围改变，请重新确认槽位");}
                        result.add(whole.slots.get(endpoint.slot));
                    }
                }else{
                    for(TaskConfiguration.Endpoint endpoint:endpoints){result.add(inventory().read(endpoint));}
                }
                return result;
            }
            @Override public List<WorkbenchTransaction.Stack> backpack(List<TaskConfiguration.Endpoint> slots)throws Exception{
                requireSerialAccess(runningEpisode);
                return new GenericInventoryPort(player,ready.worldKey).readPlayer(slots.get(0));
            }
            @Override public List<WorkbenchTransaction.Stack> pollBackpack(List<TaskConfiguration.Endpoint> slots)throws Exception{
                requireSerialAccess(runningEpisode);
                if(searchStacks!=null){requireBackpackCurrent();return searchStacks;}
                if(transportPort==null){transportPort=new GenericInventoryPort(player,ready.worldKey);}
                if(backpackSearch==null){backpackSearch=transportPort.beginBackpackSearch(slots.get(0));}
                try{
                    searchStacks=backpackSearch.poll();
                    return searchStacks;
                }catch(Exception error){discardGoalRead();throw error;}
            }
            @Override public List<WorkbenchTransaction.Stack> goalBackpack(List<TaskConfiguration.Endpoint> slots)throws Exception{
                return pollBackpack(slots);
            }
            @Override public List<WorkbenchTransaction.Stack> freshBackpack(List<TaskConfiguration.Endpoint> slots)throws Exception{
                requireSerialAccess(runningEpisode);
                discardGoalRead();
                if(transportPort==null){transportPort=new GenericInventoryPort(player,ready.worldKey);}
                backpackSearch=transportPort.beginBackpackSearch(slots.get(0));
                try{return searchStacks=backpackSearch.pollFresh();}
                catch(Exception error){discardGoalRead();throw error;}
            }
            @Override public Map<String,Long> freshGoalFluid(TaskConfiguration.Endpoint anchor,List<WorkbenchTransaction.Stack> before,
                    Map<String,GenericFluidTransfer.Contents> contents)throws Exception{
                requireBackpackCurrent();
                return fluidTransfer().inspectFreshBackpackFluid(backpackSearch,anchor,before,contents);
            }
            @Override public void requireBackpackCurrent()throws Exception{
                requireSerialAccess(runningEpisode);
                if(searchStacks!=null){backpackSearch.requireSearchCurrent();}
            }
            @Override public Map<String,Long> pollGoalFluid(TaskConfiguration.Endpoint anchor,List<WorkbenchTransaction.Stack> before)throws Exception{
                return fluidTransfer().pollInspectBackpackFluid(backpackSearch,anchor,before);
            }
            @Override public Map<String,Long> pollGoalFluid(TaskConfiguration.Endpoint anchor,List<WorkbenchTransaction.Stack> before,
                    Map<String,GenericFluidTransfer.Contents> contents)throws Exception {
                return fluidTransfer().pollInspectBackpackFluid(backpackSearch,anchor,before,contents);
            }
            @Override public TaskRuntime.FluidCarrierSelection probeCarrier(GenericFluidTransfer transfer,TaskConfiguration.Endpoint source,
                    String identity,int maximum,boolean filled)throws Exception{
                requireBackpackCurrent();
                return transfer.inspectBackpackCarrier(backpackSearch,source,identity,maximum,filled);
            }
            @Override public int carrierProbesPerStep(){return 8;}
            @Override public void discardGoalRead(){
                if(backpackSearch!=null){backpackSearch.discard();backpackSearch=null;}
                searchStacks=null;
            }
            @Override public void discardStockBag(){
                discardGoalRead();
                if(fluids!=null){fluids.discardRead();}
            }
            @Override public void discardReads(){
                discardStockBag();
                if(inventory!=null){inventory.discardReads();}
                if(fluidPort!=null){fluidPort.discardRead();}
                if(remoteFluidPort!=null){remoteFluidPort.discardRead();}
            }
            @Override public boolean allowed(TransferIntent request,TaskConfiguration scope,List<WorkbenchTransaction.Stack> before,List<Integer> reserved)throws Exception {
                requireSerialAccess(runningEpisode);return inventory().transferAllowed(request,scope,before,reserved,runningEpisode);
            }
            @Override public Boolean pollAllowed(TransferIntent request,TaskConfiguration scope,List<WorkbenchTransaction.Stack> before,List<Integer> reserved)throws Exception {
                requireBackpackCurrent();
                if(request.kind==TaskSession.Kind.DEPOSIT){
                    return inventory().temporaryStorageAllowed(request,scope,before,reserved,runningEpisode,backpackSearch);
                }
                return inventory().transferAllowedFromSearch(request,scope,before,reserved,runningEpisode,backpackSearch);
            }
            @Override public TransferReceipt transfer(TransferIntent request,TaskConfiguration scope,List<WorkbenchTransaction.Stack> before,
                    List<Integer> reserved,long sequence)throws Exception{
                requireSerialAccess(runningEpisode);return inventory().transfer(request,scope,before,reserved,runningEpisode,sequence);
            }
            @Override public TransferReceipt pollTransfer(TransferIntent request,TaskConfiguration scope,List<WorkbenchTransaction.Stack> before,
                    List<Integer> reserved,long sequence)throws Exception{
                requireSerialAccess(runningEpisode);
                if(request.kind==TaskSession.Kind.DEPOSIT){
                    return inventory().pollTemporaryStorage(request,scope,before,reserved,runningEpisode,sequence);
                }
                return inventory().pollTransfer(request,scope,before,reserved,runningEpisode,sequence);
            }
            @Override public GenericFluidPort.Observation fluid(GenericFluidPort.Address address,String identity,boolean fill)throws Exception {
                requireSerialAccess(runningEpisode);return new GenericFluidPort(player,ready.worldKey).capture(address,identity,fill);
            }
            @Override public Map<String,GenericFluidPort.Observation> storedFluids(GenericFluidPort.Address at,GenericFluidPort.StorageSurvey survey)throws Exception {
                requireSerialAccess(runningEpisode);
                Map<String,GenericFluidPort.Observation> result=readStoredFluids(player,world,ready.worldKey,at,survey);
                requireSerialAccess(runningEpisode);
                return result;
            }
            @Override public Map<String,GenericFluidPort.Observation> remoteStoredFluids(GenericFluidPort.Address at,
                    GenericFluidPort.StorageSurvey survey)throws Exception {
                requireSerialAccess(runningEpisode);
                Map<String,GenericFluidPort.Observation> result=readRemoteStoredFluids(player,world,ready.worldKey,at,survey);
                requireSerialAccess(runningEpisode);
                return result;
            }
            private GenericFluidPort remotePort()throws ReflectiveOperationException {
                if(remoteFluidPort==null){remoteFluidPort=GenericFluidPort.forRemoteConfiguredSourceRead(player,ready.worldKey);}
                return remoteFluidPort;
            }
            @Override public GenericFluidPort.Tank remoteInputCleanupTank(GenericFluidPort.Address address,boolean separate)throws Exception {
                requireSerialAccess(runningEpisode);
                GenericFluidPort.Tank tank=remotePort().pollInputCleanupTank(address,separate);
                requireSerialAccess(runningEpisode);
                return tank;
            }
            @Override public GenericFluidPort.Observation remoteBoundInput(GenericFluidPort.Address address,String identity)throws Exception {
                requireSerialAccess(runningEpisode);
                GenericFluidPort.Observation observed=remotePort().pollBoundInput(address,identity);
                requireSerialAccess(runningEpisode);
                return observed;
            }
            @Override public GenericFluidPort.Observation remoteFluid(GenericFluidPort.Address address,String identity,
                    boolean fill)throws Exception {
                requireSerialAccess(runningEpisode);
                GenericFluidPort.Observation observed=remotePort().pollCapture(address,identity,fill);
                requireSerialAccess(runningEpisode);
                return observed;
            }
            @Override public GenericFluidPort.Observation pollFluid(GenericFluidPort.Address address,String identity,boolean fill)throws Exception {
                requireSerialAccess(runningEpisode);
                if(fluidPort==null){fluidPort=new GenericFluidPort(player,ready.worldKey);}
                return fluidPort.pollCapture(address,identity,fill);
            }
            @Override public GenericFluidPort.Observation pollBoundInput(GenericFluidPort.Address address,String identity)throws Exception {
                requireSerialAccess(runningEpisode);
                if(fluidPort==null){fluidPort=new GenericFluidPort(player,ready.worldKey);}
                return fluidPort.pollBoundInput(address,identity);
            }
            @Override public GenericFluidTransfer fluidTransfer()throws Exception {
                requireSerialAccess(runningEpisode);
                if(fluids==null){fluids=new GenericFluidTransfer(player,ready.worldKey);}
                return fluids;
            }
            @Override public CarrierExchange exchange()throws Exception {
                requireSerialAccess(runningEpisode);
                if(exchange!=null){return exchange;}
                BackpackFluidExchange adapter=new BackpackFluidExchange(player,ready.worldKey,fluidTransfer());
                exchange=new CarrierExchange(){
                    @Override public Plan prepare(TaskConfiguration.Endpoint anchor,List<Integer> reserved,
                            List<WorkbenchTransaction.Stack> before,String identity,int sourceSlot,int tailMb)throws Exception {
                        BackpackFluidExchange.Request request=adapter.prepare(anchor,reserved,before,identity,sourceSlot,tailMb);
                        if(request==null){return null;}
                        return new Plan(){
                            public Map<String,Object> request(){return request.toData();}
                            private BackpackFluidExchange.Result result;
                            public List<WorkbenchTransaction.Stack> after(){return result==null?request.after:result.backpackAfter;}
                            public List<WorkbenchTransaction.Stack> operationBefore(){return result==null?null:result.operationBefore;}
                            public Map<String,Object> execute()throws Exception {
                                requireSerialAccess(runningEpisode);
                                result=adapter.execute(request,exact->{
                                    requireSerialAccess(runningEpisode);
                                    if(!request.toData().equals(exact)){throw new IllegalStateException("背包换装与已落盘请求不符");}
                                });
                                if(!result.confirmed){throw new IllegalStateException("背包换装结果未知，禁止重发："+result.evidence.get("reason"));}
                                return result.evidence;
                            }
                        };
                    }
                    @Override public boolean canSplitFill(TaskConfiguration.Endpoint anchor,List<Integer> reserved,
                            List<WorkbenchTransaction.Stack> before,String identity,int emptySlot,int wholeMb,int tailMb)throws Exception {
                        return adapter.canSplitFill(anchor,reserved,before,identity,emptySlot,wholeMb,tailMb);
                    }
                    @Override public boolean acceptsExchange(TaskConfiguration.Endpoint stored,String identity,int amountMb,int tailMb)throws Exception {
                        return adapter.acceptsExchange(stored,identity,amountMb,tailMb);
                    }
                };
                return exchange;
            }
            @Override public EmptyFluidCarrierMerge emptyCarrierMerge()throws Exception {
                requireSerialAccess(runningEpisode);
                if(emptyCarriers==null){emptyCarriers=new EmptyFluidCarrierMerge(player,ready.worldKey);}
                return emptyCarriers;
            }
            @Override public org.betterautosteve.inventory.GtVirtualCircuit circuit()throws Exception {
                requireSerialAccess(runningEpisode);
                if(circuits==null){circuits=new org.betterautosteve.inventory.GtVirtualCircuit(player,ready.worldKey);}
                return circuits;
            }
            @Override public SerialRouteWorldPort.Mutation prepareGridReturn(TaskConfiguration.Endpoint station,
                    List<WorkbenchTransaction.Stack> before)throws Exception{
                requireSerialAccess(runningEpisode);
                WorkbenchAdapter current=workbench;
                WorkbenchAdapter.GridReturn plan=current.planGridReturn(station,before);
                if(plan==null){return null;}
                Map<String,Object> request=plan.request();
                return new SerialRouteWorldPort.Mutation(){
                    public TaskConfiguration.Endpoint station(){return station;}
                    public Map<String,Object> request(){return request;}
                    public Map<String,Object> execute()throws Exception{
                        requireSerialAccess(runningEpisode);
                        if(current!=workbench){throw new IllegalStateException("合成站退料上下文已改变");}
                        return current.returnGrid(plan);
                    }
                };
            }
            @Override public List<WorkbenchTransaction.Stack> workbenchPreflight(WorkbenchTransaction.Intent intent)throws Exception {
                requireSerialAccess(runningEpisode);
                return workbench.preflight(intent);
            }
            @Override public List<WorkbenchTransaction.Stack> previewCraftStock(TaskConfiguration.Endpoint station,
                    List<WorkbenchTransaction.Stack> bag,List<Integer> grid,List<Object> samples,String output,long count)throws Exception {
                requireSerialAccess(runningEpisode);
                return workbench.previewStock(station,bag,grid,samples,output,count);
            }
            @Override public WorkbenchTransaction.Receipt workbenchCraft(WorkbenchTransaction.Intent intent,long sequence)throws Exception {
                requireSerialAccess(runningEpisode);
                return workbench.craftCurrent(intent,runningEpisode,sequence);
            }
            @Override public Future<Void> journal(Map<String,Object> entry){
                // 连同子孙任务的写前意图计数，回执未明时也禁止改派。
                supplyMutation++;
                final WorldFiles destination=ready;
                return files.submit(new WriteSerialFile(destination,runJournal,entry));
            }
        };
    }

    private static Map<String,org.betterautosteve.task.SerialInputCleanupPlan.Group> configuredInputCleanup(SerialRoute route,ExecutionPlan plan){
        SerialRoute physical=route.catalystBindings.isEmpty()?route:SerialRouteWorldPort.resolvedCatalystRoute(route,
                SerialRecipeConfiguration.catalystStages(plan,route));
        return org.betterautosteve.task.SerialInputCleanupPlan.build(physical);
    }

    private static boolean missingFluidHandler(Object player,Object world,GenericFluidPort.Address at,Object tile)
            throws ReflectiveOperationException {
        if(tile!=null&&Class.forName("net.minecraftforge.fluids.IFluidHandler").isInstance(tile)){return false;}
        if(tile==null&&!InvalidStorageException.noTileExpected(world,at.x,at.y,at.z)){return false;}
        if(!NativeBlockAccess.allowed(world,player,Class.forName("net.minecraft.entity.player.EntityPlayer"),at.x,at.y,at.z)
                ||!Boolean.TRUE.equals(coords(world,at.x,at.y,at.z,"blockExists","func_72899_e"))
                ||coords(world,at.x,at.y,at.z,"getTileEntity","func_147438_o")!=tile){
            throw new ReflectiveOperationException("流体仓储权限或目标变化");
        }
        return true;
    }

    static Map<String,GenericFluidPort.Observation> readStoredFluids(Object player,Object world,String worldKey,
            GenericFluidPort.Address at,GenericFluidPort.StorageSurvey survey)throws ReflectiveOperationException{
        if(!worldKey.equals(at.worldKey)||!Boolean.TRUE.equals(coords(world,at.x,at.y,at.z,"blockExists","func_72899_e"))){
            throw new ReflectiveOperationException("流体站点未加载");
        }
        Object tile=coords(world,at.x,at.y,at.z,"getTileEntity","func_147438_o");
        if(missingFluidHandler(player,world,at,tile)){return null;}
        if(tile==null){throw new ReflectiveOperationException("流体站点未加载");}
        GenericFluidPort port=new GenericFluidPort(player,worldKey);
        try{return survey==null?port.captureStoredFluids(at):port.captureStoredFluids(at,survey);}
        catch(InvalidStorageException changed){throw new ReflectiveOperationException("流体仓储读取期间目标变化",changed);}
    }

    private static Map<String,GenericFluidPort.Observation> readRemoteStoredFluids(Object player,Object world,String worldKey,
            GenericFluidPort.Address at,GenericFluidPort.StorageSurvey survey)throws ReflectiveOperationException{
        if(!worldKey.equals(at.worldKey)||!Boolean.TRUE.equals(coords(world,at.x,at.y,at.z,"blockExists","func_72899_e"))){
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("流体仓储区块未加载");
        }
        Object tile=coords(world,at.x,at.y,at.z,"getTileEntity","func_147438_o");
        if(missingFluidHandler(player,world,at,tile)){return null;}
        if(tile==null){throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("流体仓储区块未加载");}
        GenericFluidPort port=GenericFluidPort.forRemoteConfiguredSourceRead(player,worldKey);
        try{return survey==null?port.captureStoredFluids(at):port.captureStoredFluids(at,survey);}
        catch(InvalidStorageException changed){throw new ReflectiveOperationException("流体仓储读取期间目标变化",changed);}
    }

    private void requireSerialAccess(String runningEpisode){
        requireFluidAccess(runningEpisode);
        if(runningEpisode.equals(serialInputRevoked.get())||stopRequestedFor(runningEpisode)){throw new IllegalStateException("玩家已停止本轮，禁止派发下一动作");}
        if(!defaultContainerReady()||!runningEpisode.equals(serialInputEpisode)){throw new IllegalStateException("容器或运行遮罩状态变化，操作路线暂停");}
    }
    void confirmSerialInputLock(Object runningEpisode,Object runId,boolean active){
        synchronized(serialInputSignal){
            if(!(runningEpisode instanceof String)||!runningEpisode.equals(publishedEpisode)
                    ||runId==null||!runId.equals(serialSupplyRunId)){return;}
            if(active){serialInputSignal.set((String)runningEpisode);return;}
            serialInputSignal.set(null);
            serialInputRevoked.set((String)runningEpisode);
        }
    }
    private void setSerialRunId(String runId){
        synchronized(serialInputSignal){
            serialInputSignal.set(null);serialInputRevoked.set(null);
            supplyInput.set(null);
            serialSupplyRunId=runId;
        }
    }
    private void pauseSerialRoute(){
        if(remoteRun!=null&&remoteRun.running()){remoteRun.stop("用户已暂停联机任务",false);}
        if(serialRun!=null){serialRun.pause();}
        if(serialPort!=null){serialPort.discard();serialPort=null;}
        if(Thread.currentThread()==owner){stopCatalystWindow();}
        for(SupplyFrame frame:supplyFrames){frame.run.pause();frame.port.discard();}
        clearSupplyState();
        walkLock.lock();try{
            if(walkRequest!=null){walkingDoors.cancel(walkRequest.id);}
            walkRequest=null;serialInputEpisode=null;
        }finally{walkLock.unlock();}
    }
    private void clearSupplyState(){
        if(chain!=null){chain.cancel();chain=null;}
        chainReview=Collections.emptyMap();chainChoices=Collections.emptyMap();
        checkedJobs=Collections.emptyMap();startedBranches.clear();parallelOrdinal=0;occupiedMachines.clear();serialRecipes.clear();
        clearLinkRead();
        if(parallel!=null){parallel.close();parallel=null;}
        chainCatalysts=Collections.emptyMap();
        chainReservations=Collections.emptyMap();chainStorage=null;serialStations=null;
        supplyFrames.clear();supplySelections.clear();serialMainPlan=null;serialMainScope=null;serialMainRoute=null;suppliesStarted=0;
        catalystScopes=Collections.emptySet();
        supplyDiscovery.set(null);
        if(supplyRequest!=null&&supplyRequest.reading!=null){supplyRequest.reading.cancel(false);}
        if(supplyRequest!=null&&supplyRequest.saving!=null){
            // 已开始的玩家保存按队列顺序完成，撤销尚未开始的旧轮写入。
            if(supplyRequest.commit.compareAndSet(false,true)){supplyRequest.saving.cancel(false);}
        }
        supplyRequest=null;supplyTerminal=Collections.emptyMap();supplyTerminalTree=null;setSerialRunId(null);
        supplyFailure=Collections.emptyMap();
        skippedOwner=null;skippedNeed=null;
        supplyRetry=null;supplyRetryOwner=null;
    }
    private Map<String,ChainPreflight.Job> checkedJobs=Collections.emptyMap();
    private final Set<String> startedBranches=new java.util.HashSet<>();
    private ParallelBatch parallel;
    private ParallelLinks.Pick checkingLink;
    private Future<SerialRoute> linkRead;
    private int parallelOrdinal;
    private SerialRouteWorldPort linkOwner,linkParent;
    private long linkDeadline;
    private final Map<String,String> serialRecipes=new LinkedHashMap<>();
    private final Set<MachineGuard> occupiedMachines=new java.util.LinkedHashSet<>();

    private MachineGuard machineGuard(){
        String ownerEpisode=episode;
        return new MachineGuard(serialSupplyRunId,occupiedMachines,serialRecipes,(route,nodes,ownership,selectedRecipe)->{
            if(!ownerEpisode.equals(episode)||stopRequestedFor(ownerEpisode)||ownerEpisode.equals(serialInputRevoked.get())){
                throw new IllegalStateException("任务已停止，不能切换机器");
            }
            return ownership?MachineIsolation.ownership(world,route.dimension,nodes,route,player)
                    :MachineIsolation.inspect(world,route.dimension,nodes,route,player,new MachineIsolation.Access(),false,selectedRecipe);
        });
    }
    private void offerParallel(SupplyFrame frame,SerialRouteRun current,SerialRouteWorldPort primary)throws Exception{
        SerialRouteWorldPort waiting=parallel==null?primary:parallel.currentPort();
        ParallelLinks.Materials running=parallel==null?new ParallelLinks.Materials():parallel.foreign();
        int id=primary.independentRecipe(waiting,running);
        if(id>=0){
            SerialRoute route=primary.batchRoute();
            ExecutionPlan plan=primary.batchPlan();
            SerialRouteWorldPort port=newSerialRecipePort(serialAccess(episode,route,plan),route,plan,episode,
                    frame==null?serialStations:checkedJobs.containsKey(frame.tree.treeScope)?checkedJobs.get(frame.tree.treeScope).stations:null,
                    null,primary.workbenchSelections());
            port.guard=machineGuard();
            try{
                port.borrowBatch(primary,id,waiting,running);
                beginParallel(current,primary,port,frame==null?null:frame.tree,true,id,primary);
            }catch(RuntimeException|LinkageError failure){port.discard();throw failure;}
            return;
        }
        if(frame==null||checkedJobs.isEmpty()||suppliesStarted>=128||chainStorage==null){return;}
        Set<String> active=new java.util.HashSet<>();
        active.add(serialMainScope);
        for(SupplyFrame f:supplyFrames){active.add(f.tree.treeScope);}
        if(parallel!=null){parallel.scopes(active);}
        // 从当前链接逐层回溯。每层沿用自己的缺口、预留和配置，不能拿栈顶缺口匹配祖先。
        java.util.Iterator<SupplyFrame> frames=supplyFrames.iterator();
        SupplyFrame child=frames.next();
        while(child!=null){
            running.add(child.port,-1);
            SupplyFrame parent=frames.hasNext()?frames.next():null;
            String scope=parent==null?serialMainScope:parent.tree.treeScope;
            String path=parent==null?"":parent.chainPath;
            SerialRoute saved=parent==null?serialMainRoute:parent.saved;
            SerialRouteWorldPort parentPort=parent==null?serialPort:parent.port;
            if(!checkedJobs.containsKey(scope)||saved==null){return;}
            int readyId=parentPort.readyParentRecipe(running,recipe->waiting.guard.available(parentPort.batchRoute(),
                    parentPort.groupNodes(recipe),SerialRecipeConfiguration.recipe(parentPort.batchPlan(),recipe)));
            if(readyId>=0){
                SerialRoute route=parentPort.batchRoute();
                ExecutionPlan plan=parentPort.batchPlan();
                SerialRouteWorldPort port=newSerialRecipePort(serialAccess(episode,route,plan),route,plan,episode,
                        parent==null?serialStations:checkedJobs.get(scope).stations,null,parentPort.workbenchSelections());
                port.guard=machineGuard();
                try{
                    port.prepareParent(parentPort,waiting,readyId);
                    beginParallel(current,primary,port,parent==null?null:parent.tree,false,readyId,parentPort);
                }catch(RuntimeException|LinkageError failure){port.discard();throw failure;}
                return;
            }
            ParallelLinks.Pick next=ParallelLinks.next(scope,path,child.parent.missing(),parentPort::supplyMaterials,
                    supplySelections.getOrDefault(scope,saved.supplyLinks),chainChoices,checkedJobs,active,startedBranches,
                    job->job.source!=null&&ParallelLinks.independent(job,running)&&waiting.guard.separateRoute(job.route));
            if(next!=null){
                SerialRoute route=next.job.route;
                linkRead=readSerialRoute(next.job.plan,route.worldKey,route.playerUuid,route.dimension,next.job.scope);
                checkingLink=next;linkOwner=waiting;linkParent=parentPort;linkDeadline=serverObservationSequence+20;
                return;
            }
            child=parent;
        }
    }
    private void verifyParallelLink(SerialRouteRun current,SerialRouteWorldPort primary){
        ParallelLinks.Pick pick=checkingLink;
        Future<SerialRoute> read=linkRead;
        SerialRouteWorldPort waiting=linkOwner,parent=linkParent;
        clearLinkRead();
        ChainPreflight.Job job=pick.job;
        SerialRouteWorldPort port=null;
        try{
            if(!waiting.canYield()||!SerialRouteStore.sameRoute(job.route,read.get())
                    ||!waiting.guard.separateRoute(job.route)){return;}
            SerialRoute route=verifyNewAlternativeCapacities(job.plan,job.route);
            port=newSerialRecipePort(serialAccess(episode,route,job.plan),route,job.plan,episode,
                    job.stations,pick.goal,job.source.selections.workbenches);
            port.guard=machineGuard();
            port.useStorage(chainStorage);
            port.limitToBatch(waiting);
            port.inheritSupplyStock(parent,chainReservations.get(pick.path));
            port.preferCatalysts(chainCatalysts.get(pick.path+"#"+job.scope));
            beginParallel(current,primary,port,job.source,false,job.target.id,null);
        }catch(Exception|LinkageError rejected){
            if(port!=null){port.discard();}
            LOG.info("event=parallel_link_declined run="+serialSupplyRunId+" reason="+message(rejected));
            return;
        }
        startedBranches.add(pick.path);suppliesStarted++;
        monitor.link(pick.path,port.monitor);
    }
    private void clearLinkRead(){
        if(linkRead!=null&&!linkRead.isDone()){linkRead.cancel(false);}
        linkRead=null;checkingLink=null;linkParent=null;linkOwner=null;
    }
    private void beginParallel(SerialRouteRun current,SerialRouteWorldPort primary,SerialRouteWorldPort port,
            NeiSupplyCatalog.Candidate tree,boolean borrowed,int id,SerialRouteWorldPort origin){
        port.timingContext(serialSupplyRunId,1000+(++parallelOrdinal),origin==null?primary:origin,origin!=null);
        if(parallel==null){parallel=new ParallelBatch(current,primary,port,tree,borrowed,serverObservationSequence);}
        else{parallel.add(port,tree,borrowed,serverObservationSequence);}
        LOG.info("event=parallel_start run="+serialSupplyRunId+" ownerRecipe="+primary.batchId()
                +" recipe="+id+" linked="+(origin==null)+" ordinal="+port.ordinal()+" inFlight="+parallel.size());
    }
    private boolean parallelReleased(){return !clientMovementOwned&&walkRequest==null&&catalystTransfer==null;}
    private void serviceParallel(SupplyFrame frame){
        ParallelBatch active=parallel;
        try{
            boolean done=active.tick(serverObservationSequence,parallelReleased());
            if(active.returnedOrdinal()!=0){
                LOG.info("event=parallel_return run="+serialSupplyRunId+" ordinal="+active.returnedOrdinal()+" inFlight="+active.size());
            }
            if(done){
                active.close();active.primary.resumeReads();parallel=null;
            }else if(parallelReleased()&&active.canOffer(serverObservationSequence)){
                offerParallel(frame,active.owner,active.primary);
            }
        }catch(Exception|LinkageError problem){
            LOG.warn("event=parallel_blocked run="+serialSupplyRunId+" reason="+message(problem));
            Map<String,Object> failure=new LinkedHashMap<>(active.currentRun().status());
            if(!"BLOCKED".equals(failure.get("phase"))){
                SerialRouteWorldPort port=active.currentPort();
                int recipe=port.batchId();
                if(recipe>=0){failure.put("failureRecipe",recipe);failure.putAll(port.batchFailureDetails(recipe,null));}
                else{failure.putAll(port.failureDetails());}
                failure.put("failureStage","切换并行批次");
            }
            failure.put("reason",message(problem));
            NeiSupplyCatalog.Candidate tree=active.servicingOwner?(frame==null?null:frame.tree):active.currentSource();
            failure.putIfAbsent("failureStage","并行批次执行");
            stopSerialWithFailure(failure,tree,serialMainScope,Collections.emptyMap());
        }
    }
    private void serviceSerialRoute(){
        if(serialRun==null){return;}
        if(episode.equals(serialInputRevoked.get())||stopRequestedFor(episode)){pauseSerialRoute();return;}
        String confirmed=serialInputSignal.get();
        if(episode.equals(confirmed)){serialInputEpisode=confirmed;}
        if(configurationLease!=null||feedbackUnavailable){pauseSerialRoute();return;}
        if(serialRun.running()){
            if(!episode.equals(serialInputEpisode)){
                return;
            }
            if(serviceSupplyRequest()){return;}
            SupplyFrame frame=supplyFrames.peek();
            SerialRouteRun current=frame==null?serialRun:frame.run;
            if(frame!=null&&!frame.started&&!current.checkingGoal()){frame.started=true;supplyMutation++;}
            SerialRouteWorldPort ownerPort=frame==null?serialPort:frame.port;
            if(linkRead!=null){
                SerialRouteWorldPort waiting=parallel==null?ownerPort:parallel.currentPort();
                if(waiting!=linkOwner||!waiting.canYield()||!parallelReleased()||serverObservationSequence>linkDeadline){
                    clearLinkRead();
                }else{
                    if(linkRead.isDone()){verifyParallelLink(current,ownerPort);}
                    return;
                }
            }
            if(parallel!=null){serviceParallel(frame);return;}
            current.tick();
            if(current.running()&&current.missing()==null&&walkRequest==null&&!clientMovementOwned
                    &&catalystTransfer==null&&ownerPort.offerBatch()){
                try{offerParallel(frame,current,ownerPort);}
                catch(Exception|LinkageError rejected){
                    LOG.info("event=parallel_declined run="+serialSupplyRunId+" recipe="+ownerPort.batchId()+" reason="+message(rejected));
                }
            }
            if(current.missing()!=null){
                openSupplyRequest(current);
                return;
            }
            if(current==skippedOwner&&!current.checkingGoal()){skippedOwner=null;skippedNeed=null;}
            if(!current.running()){
                Map<String,Object> terminal=current.status();
                if("BLOCKED".equals(terminal.get("phase"))){
                    // 面板会截短长原因；每轮仅在首次阻断时留下完整诊断，避免后续只能猜测。
                    LOG.warn("event=serial_route_blocked reason="+terminal.get("reason")+" action="+terminal.get("failureAction")
                            +" recipe="+terminal.get("failureRecipe")+" reviewIndex="+terminal.get("reviewIndex")
                            +" target="+terminal.get("failureTarget")+" feed="+terminal.get("feedState")+" batchFeed="+terminal.get("batchFeedState")+" feedConfirmed="+terminal.get("feedConfirmed")+" supply="+(frame!=null)
                            +TaskFailureFeedback.dependencyLog(terminal.get("dependency"))
                            +TaskFailureFeedback.fluidInputLog(terminal.get("reasonItems")));
                }
                if(frame!=null){finishSupply(frame,terminal);return;}
                if("BLOCKED".equals(terminal.get("phase"))){
                    stopSerialWithFailure(terminal,null,serialMainScope,Collections.emptyMap());
                }else{pauseSerialRoute();}
            }
        }
    }
    private boolean serialOwnsTask(){
        return serialRun!=null&&serialRun.running()||remoteRun!=null&&remoteRun.running();
    }
    private void clearSettledSerialStatus(){
        if(!serialOwnsTask()){serialRun=null;serialPort=null;serialFailure="";clearSupplyState();clearBindingReview();}
    }

    private void startChain(String scope,StationBindings stations){
        serialMainScope=scope;serialStations=stations;
        if(scope!=null&&serialMainRoute.recipes!=null){
            chain=new ChainSession(stations);
        }
    }

    boolean requestChainReview(String token,int index){
        Map<String,Object> state=supplyUiSnapshot();
        ChainReport report=currentReport(state,token);
        if(report==null||index<0||index>=report.problems.size()||report.problems.get(index).scope==null){return false;}
        return offerSupplyInput(new SupplyInput(token,"review",index,(String)state.get("serialSupplyRunId")));
    }
    boolean respondToChainLinks(String token,boolean save,Map<String,List<SupplyLink>> changes){
        Map<String,Object> state=supplyUiSnapshot();
        if(currentReport(state,token)==null||changes==null||changes.isEmpty()||changes.size()>129){return false;}
        SupplyInput input=new SupplyInput(token,save?"save":"once",-1,(String)state.get("serialSupplyRunId"));
        Map<String,List<SupplyLink>> selections=new LinkedHashMap<>();
        for(Map.Entry<String,List<SupplyLink>> entry:changes.entrySet()){
            if(entry.getKey()==null||entry.getValue()==null||entry.getValue().size()>4096){return false;}
            selections.put(entry.getKey(),Collections.unmodifiableList(new ArrayList<>(entry.getValue())));
        }
        input.selections=Collections.unmodifiableMap(selections);
        return offerSupplyInput(input);
    }
    private ChainReport currentReport(Map<String,Object> state,String token){
        Object value=state.get("serialSupply");
        if(!(value instanceof Map<?,?>)||token==null||serialSupplyRunId==null
                ||!java.util.Objects.equals(serialSupplyRunId,state.get("serialSupplyRunId"))){return null;}
        Map<?,?> prompt=(Map<?,?>)value;
        return token.equals(prompt.get("token"))&&"CHOOSE".equals(prompt.get("phase"))
                &&prompt.get("chainReport") instanceof ChainReport?(ChainReport)prompt.get("chainReport"):null;
    }

    /** 文件队列只接收不含书签画布的冻结快照。逐树比较旧授权，绝不覆盖已变化的配置。 */
    private static final class ChainSave {
        final String scope;
        final ExecutionPlan plan;
        final SerialRoute prior,updated;
        ChainSave(ChainPreflight.Job job,List<SupplyLink> links){
            scope=job.scope;plan=job.plan;prior=job.route;updated=prior.withSupplyLinks(links);
        }
    }

    private final class ChainSession implements ChainPreflight.Access {
        final String token=UUID.randomUUID().toString();
        final StationBindings stations;
        final Map<ChainPreflight.Job,SerialRouteWorldPort> ports=new LinkedHashMap<>();
        final ChainPreflight check;
        final ChainUsageIndex usage;
        int backpackReplans;
        ChainStorageSearch storageSearch;
        BindingReview.Check bindingCheck;
        boolean refreshOnly;
        final java.util.concurrent.atomic.AtomicBoolean commit=new java.util.concurrent.atomic.AtomicBoolean();
        SupplyRequest search;
        ChainReport report;
        Future<?> saving;
        List<ChainSave> writes=Collections.emptyList();
        final RemoteRun remote;
        final RemoteReportStock receipts;
        ChainSession(RemoteRun run){
            remote=run;receipts=run.reportStock();
            RemoteChain catalog=run.catalog();
            ChainPreflight.Job root=catalog.jobs().get(0);
            stations=root.stations;
            usage=new ChainUsageIndex(root,supplySelections,catalog.choices().get(root.scope));
            Map<String,ChainPreflight.Job> jobs=new LinkedHashMap<>();
            for(ChainPreflight.Job job:catalog.jobs()){jobs.putIfAbsent(job.scope,job);}
            usage.include(jobs);
            check=new ChainPreflight(root,this,supplySelections);
            check.unverifiedStorage(catalog.problems());
        }
        ChainSession(StationBindings stations){
            remote=null;receipts=null;
            this.stations=stations;
            ChainPreflight.Job root=new ChainPreflight.Job(serialMainScope,serialMainPlan,serialMainRoute,null,stations,null);
            List<WorkbenchSelection> benches=serialPort.workbenchSelections();
            storageSearch=new ChainStorageSearch(root,supplySelections,benches);
            usage=new ChainUsageIndex(root,supplySelections,benches);
            check=new ChainPreflight(root,this,supplySelections);
            ports.put(root,serialPort);
        }
        String status(){
            if(saving!=null){return "正在保存任务链接，尚未投料";}
            if(report!=null){return "任务链存在缺料或配置问题，尚未投料";}
            if(storageSearch!=null||refreshOnly){return refreshOnly?"正在更新链接任务的共享仓储":"正在核对链接任务的共享仓储，尚未投料";}
            if(bindingCheck!=null){return "正在检查主任务和补料任务的机器与端口，尚未投料";}
            return check.status();
        }
        void publish(Map<String,Object> state){
            if(report!=null){state.put("serialSupply",Collections.unmodifiableMap(prompt()));}
            if(search!=null){
                Map<String,Object> request=new LinkedHashMap<>();
                request.put("token",search.token);request.put("phase","SEARCH");request.put("outputs",search.outputs);
                state.put("chainSearch",Collections.unmodifiableMap(request));
            }
        }
        Map<String,Object> prompt(){
            Map<String,Object> prompt=new LinkedHashMap<>();
            prompt.put("token",token);prompt.put("phase",saving==null?"CHOOSE":"SAVING");prompt.put("choiceCount",0);
            prompt.put("chainPreflight",true);
            if(!report.totals.isEmpty()){
                SupplyMaterial material=report.totals.get(0);
                prompt.put("identity",material.identity);prompt.put("amount",material.amount);prompt.put("fluid",material.fluid);
            }
            prompt.put("reason",status());return prompt;
        }
        @Override public ChainPreflight.Scan poll(ChainPreflight.Job job,ChainStock ledger,long demand)throws Exception{
            if(remote!=null){return receipts.poll(job,ledger,demand);}
            SerialRouteWorldPort port=ports.get(job);
            if(port==null){
                SerialRoute route=verifyNewAlternativeCapacities(job.plan,job.route);
                port=newSerialRecipePort(serialAccess(episode,route,job.plan),route,job.plan,episode,job.stations,null,
                        job.source.selections.workbenches);
                port.useStorage(chainStorage);
                port.shareLocations(serialPort);
                port.timingContext(serialSupplyRunId,++preflightOrdinal);
                ports.put(job,port);
            }
            Map<Integer,Long> demands=Collections.emptyMap();
            if(job.target!=null){
                demands=new LinkedHashMap<>();
                for(int id:job.plan.treeRoots){demands.put(id,id==job.target.id?demand:0L);}
            }
            SerialRecipePlan.Result result;
            try{result=port.pollPreflight(ledger,demands);}
            catch(Exception failure){
                // 撤销旧导航许可不等于输入已经释放。接管、预算和未知失败必须中止整链。
                boolean local=StorageUnavailable.localPreflight(failure);
                walkLock.lock();try{
                    local=local&&!clientMovementOwned&&!closed&&!blocked&&!feedbackUnavailable&&configurationLease==null
                            &&episode!=null&&!episode.equals(serialInputRevoked.get())&&!stopRequestedFor(episode);
                    if(walkRequest!=null){
                        WalkFeedback feedback=walkFeedback;
                        local=local&&!clientInputRevoked.get()&&episode.equals(walkRequest.episode)&&feedback!=null
                                &&walkRequest.id.equals(feedback.id)&&"BLOCKED".equals(feedback.state.get("phase"))
                                &&Boolean.FALSE.equals(feedback.state.get("ownsForward"));
                        walkingDoors.cancel(walkRequest.id);walkRequest=null;
                    }
                }finally{walkLock.unlock();}
                if(local&&port.skipUnavailablePreflight(failure)){return null;}
                if(local||failure instanceof ChainStock.Changed||failure instanceof GenericInventoryPort.BackpackChangedException){
                    throw failure;
                }
                ChainStock.Changed stopped=new ChainStock.Changed(failure.getMessage()==null?message(failure):failure.getMessage());
                stopped.initCause(failure);
                throw stopped;
            }
            return result==null?null:ChainPreflight.Scan.read(job,port,result);
        }
        @Override public long reserve(ChainPreflight.Job job,ChainStock stock,SerialRouteRun.Missing need,String output){
            if(remote!=null){return receipts.reserve(job,stock,need,output);}
            return ports.get(job).reserveAlternative(stock,need,output);
        }
        @Override public void release(ChainPreflight.Job job){
            SerialRouteWorldPort port=ports.remove(job);
            if(port!=null&&job.target!=null){port.discard();}
        }
        @Override public Map<SupplyLink,ChainPreflight.Job> search(ChainPreflight.Job job,List<SupplyMaterial> rows)throws Exception{
            if(remote!=null){
                Map<SupplyLink,ChainPreflight.Job> options=remote.catalog().search(job,rows);
                if(options!=null&&!check.done()){usage.remember(rows,options);}
                return options;
            }
            if(search==null){
                search=new SupplyRequest(serialRun,job.source);
                search.materials=rows;
                Set<String> outputs=new java.util.LinkedHashSet<>();
                for(SupplyMaterial row:rows){if(!row.configured){outputs.addAll(row.outputs.keySet());}}
                search.outputs=Collections.unmodifiableList(new ArrayList<>(outputs));
                return null;
            }
            try{if(!pollSupplySearch(search,true)){return null;}}
            catch(Exception error){search=null;throw error;}
            Map<SupplyLink,ChainPreflight.Job> verified=new LinkedHashMap<>();
            Map<String,List<SupplyMaterial>> byOutput=SupplyLinkSearch.byOutput(rows);
            for(SupplyRoute option:search.options){
                NeiSupplyCatalog.Candidate tree=option.candidate;
                ChainPreflight.Job child=new ChainPreflight.Job(tree.treeScope,tree.plan,option.route,tree,
                        option.stations,option.target);
                for(SupplyMaterial row:byOutput.getOrDefault(option.target.output,Collections.emptyList())){
                    if(row.configured){continue;}
                    SupplyLink link=SupplyLinkSearch.link(row,option.target,tree.treeScope);
                    if(link!=null){verified.putIfAbsent(link,child);}
                }
            }
            if(storageSearch==null&&!check.done()){usage.remember(rows,verified);}
            search=null;
            return verified;
        }
        void cancel(){
            check.cancel();
            if(search!=null&&search.reading!=null){search.reading.cancel(false);}
            if(saving!=null&&commit.compareAndSet(false,true)){saving.cancel(false);}
        }
        private boolean pollBindings(BindingScan.Probe probe)throws Exception{
            BindingReview result=bindingCheck.poll(probe);
            if(result==null){return true;}
            bindingCheck=null;
            bindingWarning="";bindingNotes=Collections.emptyList();
            if(result.invalid()){
                LOG.info("event=invalid_bindings run="+serialSupplyRunId+" issues="+result.issues.size());
                pauseSerialRoute();
                bindingReview=result;
                serialFailure="机器或端口已失效，请重新配置，尚未投料";
                return true;
            }
            showBindingWarnings(result);
            return false;
        }
        boolean service(SupplyInput input)throws Exception{
            if(saving!=null){
                if(!saving.isDone()){return true;}
                saving.get();
                for(ChainSave save:writes){if(save.scope.equals(serialMainScope)){serialMainRoute=save.updated;}}
                restart();
                LOG.info("event=chain_links_recheck run="+serialSupplyRunId+" mode=save groups="+writes.size());
                return true;
            }
            if(report!=null){
                if(input==null||!token.equals(input.token)||!serialSupplyRunId.equals(input.runId)){return true;}
                if("review".equals(input.action)){
                    ChainReport.Problem problem=report.problems.get(input.choice);
                    ChainPreflight.Job job=check.job(problem.scope);
                    if(job==null){throw new IllegalStateException("无法定位原任务书签组");}
                    Map<String,Object> review=new LinkedHashMap<>();
                    review.put("chainReviewToken",token);review.put("problemTreeScope",problem.scope);
                    review.put("problemRecipeId",problem.recipeId<0?null:problem.recipeId);
                    review.put("problemNodeId",problem.nodeId);
                    if(job.source!=null){review.put("supplyBookmarkSource",job.source);}
                    pauseSerialRoute();
                    chainReview=Collections.unmodifiableMap(review);
                }else if(!input.selections.isEmpty()){
                    accept(input);
                }
                return true;
            }
            if(storageSearch!=null){
                // 先核对整条下级链接，不能等某种材料缺料后才把它的仓储加入本轮。
                if(!storageSearch.tick(this)){return true;}
                List<String> discoveryProblems=storageSearch.problems();
                if(refreshOnly&&!discoveryProblems.isEmpty()){throw new IllegalStateException(discoveryProblems.get(0));}
                check.unverifiedStorage(discoveryProblems);
                chainStorage=new ChainStorage(storageSearch.stations(),storageSearch.requiresCarriers());
                storageSearch.excludeMachines(chainStorage);
                if(!refreshOnly){
                    usage.include(storageSearch.jobs());
                    bindingCheck=new BindingReview.Check(episode,storageSearch.jobs().values());
                }
                storageSearch=null;
                if(!refreshOnly){serialPort.useStorage(chainStorage);}
            }
            if(refreshOnly){
                if(!serialPort.pollStorageRefresh(chainStorage)){return true;}
                serialPort.replaceStorageAtShortage(chainStorage);
                for(SupplyFrame frame:supplyFrames){frame.port.replaceStorageAtShortage(chainStorage);}
                chain=null;
                return false;
            }
            if(bindingCheck!=null&&pollBindings(new BindingProbe(player,world,serialMainRoute.worldKey))){return true;}
            try{check.tick();}
            catch(ChainStock.Changed|GenericInventoryPort.BackpackChangedException changed){
                ChainPreflight.Job failed=check.currentJob();
                if(failed==null){throw changed;}
                check.cancel();
                String reason=changed.getMessage();
                if(remote==null&&changed instanceof ChainStock.BagChanged){
                    ChainStock.BagChanged difference=(ChainStock.BagChanged)changed;
                    boolean retry=backpackReplans<3;
                    LOG.info("event=chain_backpack_refresh run="+serialSupplyRunId+" group="+failed.scope
                            +" slot="+difference.slot+" before="+difference.before+" after="+difference.after
                            +" attempt="+(backpackReplans+1)+" result="+(retry?"REPLAN":"STOP"));
                    if(retry){
                        // 已分配的父树和兄弟树依赖旧实物。丢弃整轮试算及预留，不重启执行任务。
                        restart();
                        chain.backpackReplans=backpackReplans+1;
                        return true;
                    }
                    reason="背包库存持续变化，多次重查后仍无法确认材料和可用空间";
                }else if(changed instanceof GenericInventoryPort.BackpackChangedException){
                    GenericInventoryPort.BackpackChangedException difference=(GenericInventoryPort.BackpackChangedException)changed;
                    LOG.info("event=chain_backpack_refresh run="+serialSupplyRunId+" group="+failed.scope
                            +" slot="+difference.slot+" item="+difference.item+" result=STOP");
                    reason="主背包持续变化，多次重查后仍无法取得完整库存";
                }
                ChainReport.Problem invalid=failed.problem(-1,reason,true,Collections.emptyList());
                ChainReport.Group task=new ChainReport.Group(failed.scope,failed.title(),false,Collections.emptyList(),
                        Collections.emptyList(),Collections.emptyMap(),failed.source,Collections.singletonList(invalid),
                        failed.output(),failed.number());
                report=new ChainReport(Collections.emptyList(),Collections.singletonList(task),Collections.singletonList(invalid));
                return true;
            }
            if(!check.done()){return true;}
            if(remote!=null&&!remote.verifyBag(receipts)){
                if(!remote.needsPreflight()){cancel();chain=null;}
                return true;
            }
            if(!check.ready()){
                report=usage.poll(check,this);
                if(report==null){return true;}
            }
            if(backpackReplans>0){
                LOG.info("event=chain_backpack_refresh run="+serialSupplyRunId+" replans="+backpackReplans
                        +" result="+(check.ready()?"READY":"RECHECKED"));
            }
            if(remote==null){monitor.chain(check.monitors(),check.ready()?Collections.emptyList():check.report().totals);}
            else if(report!=null){remote.report(report);}
            if(!check.ready()){
                LOG.info("event=chain_preflight_blocked missing="+report.totals.size()+" problems="+report.problems.size());
                check.logShortages(serialSupplyRunId,LOG::info);
                for(ChainReport.Problem problem:report.problems){
                    LOG.info("event=chain_preflight_problem group="+problem.scope+" recipe="+problem.recipeId
                            +" reason="+problem.reason+" capacityIssues="+problem.issues.size()
                            +TaskFailureFeedback.dependencyLog(problem.dependency));
                }
                return true;
            }
            if(remote!=null){
                remote.verified();
                chain=null;
                return false;
            }
            chainChoices=check.decisions();
            checkedJobs=ParallelLinks.jobs(check,serialMainScope);
            chainReservations=check.reservations();
            chainCatalysts=check.catalysts();
            serialPort.preferCatalysts(chainCatalysts.get("#"+serialMainScope));
            serialPort.trackReservations(chainReservations);
            if(check.visitedChild()){serialPort.resetPreflight();}else{serialPort.reusePreflight();}
            chain=null;
            return false;
        }
        private void restart(){
            if(remote!=null){
                remote.recheck(new ChainPreflight.Job(serialMainScope,serialMainPlan,serialMainRoute,null,stations,null),supplySelections);
                chain=null;
                return;
            }
            serialPort.resetPreflight();chainStorage=null;
            chain=new ChainSession(stations);
        }
        private void accept(SupplyInput input){
            boolean save="save".equals(input.action);
            List<ChainSave> updates=new ArrayList<>();
            Map<String,List<SupplyLink>> selected=new LinkedHashMap<>();
            for(Map.Entry<String,List<SupplyLink>> entry:input.selections.entrySet()){
                String scope=entry.getKey();
                ChainPreflight.Job job=report.usages.isEmpty()?check.job(scope):usage.job(scope);
                if(job==null){throw new IllegalArgumentException("当前任务链没有该书签组");}
                List<SupplyLink> before=supplySelections.getOrDefault(scope,job.route.supplyLinks);
                List<SupplyLink> after=ChainPreflight.merge(report,scope,before,before,entry.getValue());
                selected.put(scope,job.route.withSupplyLinks(after).supplyLinks);
                if(save){
                    List<SupplyLink> durable=ChainPreflight.merge(report,scope,job.route.supplyLinks,before,entry.getValue());
                    updates.add(new ChainSave(job,durable));
                }
            }
            if(!report.usages.isEmpty()){
                usage.verify(selected);
                if(save&&!supplySelections.isEmpty()){
                    Map<String,List<SupplyLink>> durable=new LinkedHashMap<>();
                    for(ChainSave change:updates){durable.put(change.scope,change.updated.supplyLinks);}
                    usage.verify(durable,true);
                }
            }
            supplySelections.putAll(selected);
            if(!save){
                restart();
                LOG.info("event=chain_links_recheck run="+serialSupplyRunId+" mode=once groups="+selected.size());
                return;
            }
            writes=updates;
            java.util.concurrent.atomic.AtomicBoolean gate=commit;
            // 主任务可以只使用下级共享仓储，没有独立站点配置。存档身份来自已核验的主路线。
            saving=submitConfiguration(serialMainRoute.worldKey,folder->{
                if(!gate.compareAndSet(false,true)){return null;}
                List<ExecutionPlan> plans=new ArrayList<>();
                List<SerialRoute> routes=new ArrayList<>();
                List<List<SupplyLink>> links=new ArrayList<>();
                List<String> scopes=new ArrayList<>();
                for(ChainSave change:updates){
                    plans.add(change.plan);routes.add(change.prior);links.add(change.updated.supplyLinks);scopes.add(change.scope);
                }
                SerialRouteStore.saveSupplyLinks(folder,plans,routes,links,scopes);
                return null;
            });
        }
    }

    private static final class SupplyRoute {
        final NeiSupplyCatalog.Candidate candidate;
        final SerialRoute route;
        final StationBindings stations;
        final ExecutionPlan.Node target;
        SupplyRoute(NeiSupplyCatalog.Candidate candidate,SerialRoute route,StationBindings stations,ExecutionPlan.Node target){
            this.candidate=candidate;this.route=route;this.stations=stations;this.target=target;
        }
    }
    private static final class SupplyFrame {
        final SerialRouteRun parent,run;
        final SerialRouteRun.Missing need;
        final long parentRound;
        final NeiSupplyCatalog.Candidate tree;
        final SerialRouteWorldPort port;
        SerialRoute saved;
        long mutation;
        boolean started,alternative;
        String chainPath="";
        Set<SupplyLink> attempted=Collections.emptySet();
        SupplyFrame(SerialRouteRun parent,SerialRouteRun.Missing need,NeiSupplyCatalog.Candidate tree,
                SerialRouteRun run,SerialRouteWorldPort port){
            this.parent=parent;this.need=need;this.tree=tree;this.run=run;this.port=port;
            parentRound=((Number)parent.status().get("rounds")).longValue();
        }
    }
    private static final class SupplyRequest {
        final String token=UUID.randomUUID().toString();
        final SerialRouteRun parent;
        final SerialRouteRun.Missing need;
        final NeiSupplyCatalog.Candidate tree;
        String phase="SEARCH";
        String scope;
        ExecutionPlan plan;
        SerialRoute saved;
        Future<?> saving;
        final java.util.concurrent.atomic.AtomicBoolean commit=new java.util.concurrent.atomic.AtomicBoolean();
        SerialRoute updated;
        List<SupplyLink> selected=Collections.emptyList();
        List<SupplyMaterial> materials=Collections.emptyList();
        List<String> outputs=Collections.emptyList();
        Map<SupplyLink,NeiSupplyCatalog.Candidate> available=Collections.emptyMap();
        final Set<SupplyLink> attempted=new java.util.HashSet<>();
        Future<SupplyMatches> reading;
        List<NeiSupplyCatalog.Candidate> candidates=Collections.emptyList();
        final List<SupplyRoute> options=new ArrayList<>();
        List<NeiSupplyCatalog.Candidate> choicePreviews;
        final Set<Map<String,Object>> confirmedTrees=new java.util.HashSet<>();
        boolean finalBatch=true,sawCandidates,cyclic;
        SupplyRequest(SerialRouteRun parent,NeiSupplyCatalog.Candidate tree){this.parent=parent;this.tree=tree;need=parent.missing();}
        Map<String,Object> view(String state,String reason){
            Map<String,Object> result=new LinkedHashMap<>();
            result.put("token",token);result.put("phase",state);result.put("identity",need.identity);
            result.put("amount",need.amount);result.put("fluid",need.fluid);result.put("nodeIndex",need.nodeIndex);
            result.put("allMissing",need.reasonItems);
            if("SEARCH".equals(state)){result.put("outputs",outputs);}
            result.put("reason",reason);result.put("choiceCount","CHOOSE".equals(state)?options.size():0);
            return Collections.unmodifiableMap(result);
        }
        List<NeiSupplyCatalog.Candidate> previews(){
            if(!"CHOOSE".equals(phase)){return Collections.emptyList();}
            if(choicePreviews==null){
                List<NeiSupplyCatalog.Candidate> previews=new ArrayList<>();
                for(SupplyRoute route:options){previews.add(route.candidate);}
                choicePreviews=Collections.unmodifiableList(previews);
            }
            return choicePreviews;
        }
    }
    private static final class SupplyUiView {
        final Map<String,Object> base,withTrees;
        SupplyUiView(Map<String,Object> base,Map<String,Object> withTrees){this.base=base;this.withTrees=withTrees;}
    }
    Map<String,Object> supplyUiSnapshot(){
        synchronized(supplyUiLock){
            SupplyUiView view=publishedSupplyUi;
            return view!=null&&view.base==published?view.withTrees:published;
        }
    }
    private static final class SupplyInput {
        final String token,action,runId;
        final int choice;
        final List<SupplyLink> links;
        Map<String,List<SupplyLink>> selections=Collections.emptyMap();
        SupplyInput(String token,String action,int choice,String runId){
            this(token,action,choice,runId,Collections.emptyList());
        }
        SupplyInput(String token,String action,int choice,String runId,List<SupplyLink> links){
            this.token=token;this.action=action;this.choice=choice;this.runId=runId;
            this.links=Collections.unmodifiableList(new ArrayList<>(links));
        }
    }
    private static final class SupplyDiscovery {
        final String token,error;
        final List<NeiSupplyCatalog.Candidate> candidates;
        final boolean complete;
        SupplyDiscovery(String token,List<NeiSupplyCatalog.Candidate> candidates,String error,boolean complete){
            this.token=token;this.candidates=candidates;this.error=error;this.complete=complete;
        }
    }
    static final class StoredSupplyRoute {
        final int index;
        final SerialRoute route;
        final StationBindings stations;
        final ExecutionPlan.Node target;
        StoredSupplyRoute(int index,SerialRoute route,StationBindings stations){this(index,route,stations,null);}
        StoredSupplyRoute(int index,SerialRoute route,StationBindings stations,ExecutionPlan.Node target){
            this.index=index;this.route=route;this.stations=stations;this.target=target;
        }
    }
    static final class SupplyMatches {
        final List<StoredSupplyRoute> routes;
        final boolean onlyCyclic;
        SupplyMatches(List<StoredSupplyRoute> routes,boolean cyclic){this.routes=routes;onlyCyclic=routes.isEmpty()&&cyclic;}
    }

    boolean respondToSupplyLinks(String token,boolean save,List<SupplyLink> links){
        Map<String,Object> state=published;
        Object raw=state.get("serialSupply");
        if(!(raw instanceof Map<?,?>)||token==null||links==null||links.size()>4096){return false;}
        Map<?,?> view=(Map<?,?>)raw;
        String runId=(String)state.get("serialSupplyRunId");
        if(!token.equals(view.get("token"))||!"CHOOSE".equals(view.get("phase"))||runId==null
                ||!runId.equals(serialSupplyRunId)){return false;}
        return offerSupplyInput(new SupplyInput(token,save?"save":"once",-1,runId,links));
    }

    boolean respondToSerialSupply(String token,String action,int choice){
        Map<String,Object> state=published;
        Object raw=state.get("serialSupply");
        if(!(raw instanceof Map<?,?>)||token==null||!token.equals(((Map<?,?>)raw).get("token"))){return false;}
        Map<?,?> view=(Map<?,?>)raw;
        String phase=String.valueOf(view.get("phase"));
        if(!"cancel".equals(action)&&!("search".equals(action)&&"CONFIRM".equals(phase))
                &&!("choose".equals(action)&&"CHOOSE".equals(phase)&&choice>=0&&choice<((Number)view.get("choiceCount")).intValue())){return false;}
        SupplyInput input=new SupplyInput(token,action,choice,(String)state.get("serialSupplyRunId"));
        return offerSupplyInput(input);
    }

    private boolean offerSupplyInput(SupplyInput input){
        // 客户端读取提示后可能切到新轮。入队和切代次互斥，旧取消也不能覆盖新轮选择。
        synchronized(serialInputSignal){
            if(input.runId==null||!input.runId.equals(serialSupplyRunId)){return false;}
            if("cancel".equals(input.action)){supplyInput.set(input);return true;}
            return supplyInput.compareAndSet(null,input);
        }
    }

    private void openSupplyRequest(SerialRouteRun current){
        SupplyFrame parent=supplyFrames.peek();
        supplyRequest=new SupplyRequest(current,parent==null?null:parent.tree);
        SerialRouteRun.Missing need=supplyRequest.need;
        if(current==skippedOwner){
            SerialRouteRun.Missing skipped=skippedNeed;
            skippedOwner=null;skippedNeed=null;
            if(need.nodeIndex==skipped.nodeIndex&&need.fluid==skipped.fluid&&need.identity.equals(skipped.identity)){
                unavailableSupply("缺少材料，当前缺口未选择补料任务");return;
            }
        }
        long round=((Number)current.status().get("rounds")).longValue();
        // 同一节点补料后必须重新核对实物；缺口没有缩小就停止，不能反复派发同一生产。
        if(current==supplyRetryOwner&&supplyRetryRound==round&&supplyRetry!=null
                &&need.nodeIndex==supplyRetry.nodeIndex&&need.identity.equals(supplyRetry.identity)&&need.amount>=supplyRetry.amount){
            stopSupply("补料后当前节点的缺口没有减少");return;
        }
        supplyRetry=null;supplyRetryOwner=null;
        try{prepareSupply(supplyRequest,parent);}
        catch(RuntimeException|LinkageError invalid){stopSupply("无法核实缺料候选："+message(invalid));}
    }

    private void prepareSupply(SupplyRequest request,SupplyFrame parent){
        request.plan=parent==null?serialMainPlan:parent.tree.plan;
        request.scope=parent==null?serialMainScope:parent.tree.treeScope;
        request.saved=parent==null?serialMainRoute:parent.saved;
        SerialRouteWorldPort port=parent==null?serialPort:parent.port;
        request.materials=port.supplyMaterials(request.need);
        request.selected=supplySelections.getOrDefault(request.scope,request.saved.supplyLinks);
        if(!chainChoices.isEmpty()){
            List<SupplyLink> verified=new ArrayList<>(request.selected);
            verified.retainAll(chainChoices.values());
            port.monitor.covered(request.materials,verified);
        }
        Set<String> outputs=new java.util.LinkedHashSet<>();
        for(SupplyMaterial row:request.materials){if(!row.configured){outputs.addAll(row.outputs.keySet());}}
        request.outputs=Collections.unmodifiableList(new ArrayList<>(outputs));
        if(outputs.isEmpty()){unavailableSupply("缺少材料，当前节点不允许链接补料");}
        else if(supplyFrames.size()>=16||suppliesStarted>=128){stopSupply("补料已达到本轮的执行上限");}
    }

    private static String supplyKey(SerialRouteRun.Missing missing){return (missing.fluid?"fluid:":"item:")+missing.identity;}

    private boolean serviceSupplyRequest(){
        SupplyInput input=supplyInput.getAndSet(null);
        // 取消属于当前整轮；即使自动单选刚把弹窗切成执行态，也应在子任务首步前受理。
        if(input!=null&&"cancel".equals(input.action)&&serialSupplyRunId!=null&&serialSupplyRunId.equals(input.runId)){
            pauseSerialRoute();return true;
        }
        if(chain!=null){
            try{return chain.service(input);}
            catch(Exception|LinkageError error){
                LOG.warn("event=chain_preflight_failed",error);
                boolean writing=chain.saving!=null||input!=null&&"save".equals(input.action);
                String detail=chain.refreshOnly?"共享仓储更新失败，本轮已停止：":writing?"链接未全部保存，未投料：":"任务链未核实，未投料：";
                ChainPreflight.Job failed=chain.check.currentJob();
                boolean refresh=chain.refreshOnly;
                Map<String,Object> facts=new LinkedHashMap<>();
                SupplyFrame frame=refresh?supplyFrames.peek():null;
                if(refresh){
                    // 仓储更新没有配方动作，投料事实只取正在等待的执行层。
                    SerialRouteWorldPort port=frame==null?serialPort:frame.port;
                    Map<String,String> execution=port==null?Collections.emptyMap():port.failureDetails();
                    facts.put("feedState",execution.getOrDefault("feedState","UNKNOWN"));
                    facts.put("feedConfirmed",execution.get("feedConfirmed"));
                }else{facts.put("feedState","NONE");}
                facts.put("reason",detail+message(error));
                facts.put("failureStage",refresh?"更新共享仓储":writing?"保存补料链接":"预检任务链");
                NeiSupplyCatalog.Candidate source=refresh?(frame==null?null:frame.tree):failed==null?null:failed.source;
                String scope=refresh||failed==null?serialMainScope:failed.scope;
                stopSerialWithFailure(facts,source,scope,Collections.emptyMap());
                return true;
            }
        }
        SupplyRequest request=supplyRequest;
        if(request==null){
            if(input!=null&&"cancel".equals(input.action)&&input.token.equals(supplyTerminal.get("token"))){
                supplyTerminal=Collections.emptyMap();supplyTerminalTree=null;
            }
            return false;
        }
        try{
            if(input!=null&&request.token.equals(input.token)&&serialSupplyRunId.equals(input.runId)){
                if("CHOOSE".equals(request.phase)&&("save".equals(input.action)||"once".equals(input.action))){
                    acceptSupply(request,input);
                    return true;
                }
            }
            if(request.saving!=null){
                if(!request.saving.isDone()){return true;}
                request.saving.get();
                if(supplyFrames.isEmpty()){serialMainRoute=request.updated;}else{supplyFrames.peek().saved=request.updated;}
                recheckSupply(request);return true;
            }
            if(!"SEARCH".equals(request.phase)){return true;}
            if(pollSupplySearch(request,false)){finishSupplySearch(request);}
        }catch(Exception|LinkageError error){stopSupply((request.saving==null?"补料检索失败：":"任务链接保存失败：")+message(error));}
        return true;
    }

    private boolean pollSupplySearch(SupplyRequest request,boolean preflight)throws Exception{
        if(request.reading==null){
            SupplyDiscovery discovery=supplyDiscovery.getAndSet(null);
            if(discovery==null||!request.token.equals(discovery.token)){return false;}
            if(!discovery.error.isEmpty()){throw new IllegalStateException("无法检索 NEI 合成树："+discovery.error);}
            request.finalBatch=discovery.complete;
            if(discovery.candidates.isEmpty()){return request.finalBatch;}
            request.sawCandidates=true;
            final Path folder=stationDirectory(ready.worldKey);
            final String worldKey=ready.worldKey,runningEpisode=episode;
            final String playerId=String.valueOf(call(player,"getUniqueID","func_110124_au"));
            final int dimension=((Number)field(player,"dimension","field_71093_bK")).intValue();
            List<ExecutionPlan> ancestors=new ArrayList<>();
            if(!preflight){ancestors.add(serialMainPlan);}
            if(!preflight){for(SupplyFrame frame:supplyFrames){ancestors.add(frame.tree.plan);}}
            request.candidates=discovery.candidates;
            List<NeiPlanAdapter.RouteSelections> trees=new ArrayList<>();
            List<String> treeScopes=new ArrayList<>();
            for(NeiSupplyCatalog.Candidate candidate:request.candidates){
                trees.add(candidate.selections);
                treeScopes.add(candidate.treeScope);
            }
            // 文件线程只拿配方和缺口数据，原生预览仍留在客户端和本轮请求。
            Set<Map<String,Object>> confirmedTrees=request.confirmedTrees;
            List<SupplyMaterial> materials=request.materials;
            List<String> excluded=new ArrayList<>();
            if(!preflight){excluded.add(serialMainScope);}
            if(!preflight){for(SupplyFrame frame:supplyFrames){excluded.add(frame.tree.treeScope);}}
            request.reading=files.submit(()->readSupplyBatch(folder,trees,materials,ancestors,worldKey,runningEpisode,playerId,
                    dimension,confirmedTrees,treeScopes,excluded));
            return false;
        }
        if(!request.reading.isDone()){return false;}
        SupplyMatches matches=request.reading.get();
        for(StoredSupplyRoute route:matches.routes){
            request.options.add(new SupplyRoute(request.candidates.get(route.index),route.route,route.stations,route.target));
        }
        request.cyclic|=matches.onlyCyclic;
        request.reading=null;request.candidates=Collections.emptyList();
        return request.finalBatch;
    }

    private void finishSupplySearch(SupplyRequest request){
        List<NeiSupplyCatalog.Candidate> trees=new ArrayList<>();
        List<ExecutionPlan.Node> targets=new ArrayList<>();
        for(SupplyRoute option:request.options){
            if(option.target!=null){trees.add(option.candidate);targets.add(option.target);}
        }
        request.available=SupplyLinkSearch.options(request.materials,trees,targets);
        SupplyMaterial current=request.materials.get(0);
        String path=supplyFrames.isEmpty()?"":supplyFrames.peek().chainPath;
        SupplyLink choice=chainChoices.get(path+ChainPreflight.key(request.scope,request.need));
        SupplyLink chosen=choice!=null&&request.selected.contains(choice)
                ?SupplyPriority.first(current,Collections.singletonList(choice),request.available.keySet(),request.attempted):null;
        if(chosen==null){chosen=SupplyPriority.first(current,request.selected,request.available.keySet(),request.attempted);}
        if(chosen!=null){
            for(SupplyRoute option:request.options){
                if(option.candidate==request.available.get(chosen)&&option.target.output.equals(chosen.output)
                        &&option.target.recipeKey.equals(chosen.recipeKey)){
                    request.attempted.add(chosen);
                    beginSupply(option);return;
                }
            }
            throw new IllegalStateException("补料任务与已选目标不一致");
        }
        if(!request.attempted.isEmpty()||SupplyPriority.linked(current,request.selected)){
            unavailableSupply(request.cyclic?"缺少材料，链接存在循环依赖":"缺少材料，当前槽没有可用的已链接任务");return;
        }
        if(!request.options.isEmpty()){
            if(!retryAvailableSupply()){request.phase="CHOOSE";}
            return;
        }
        unavailableSupply(request.cyclic?"补料路线出现循环依赖":request.sawCandidates?"缺少材料，没有可执行的自动任务":"缺少材料，没有最终产物匹配的合成树");
    }

    private void acceptSupply(SupplyRequest request,SupplyInput input){
        boolean save="save".equals(input.action);
        List<SupplyMaterial> changed=SupplyPriority.changed(request.materials,request.selected,input.links);
        request.selected=request.saved.withSupplyLinks(SupplyPriority.merge(changed,request.selected,
                input.links,request.available.keySet())).supplyLinks;
        if(!save){recheckSupply(request);return;}
        request.phase="SAVING";
        request.updated=request.saved.withSupplyLinks(SupplyPriority.merge(changed,request.saved.supplyLinks,
                input.links,request.available.keySet()));
        List<SupplyLink> selected=request.updated.supplyLinks;
        java.util.concurrent.atomic.AtomicBoolean commit=request.commit;
        ExecutionPlan plan=request.plan;
        SerialRoute expected=request.saved;
        String scope=request.scope;
        request.saving=submitConfiguration(request.saved.worldKey,folder->{
            if(!commit.compareAndSet(false,true)){return null;}
            SerialRouteStore.saveSupplyLinks(folder,plan,expected,selected,scope);return null;
        });
    }

    private void recheckSupply(SupplyRequest previous){
        boolean changed=chainStorage!=null&&!previous.selected.equals(
                supplySelections.getOrDefault(previous.scope,previous.saved.supplyLinks));
        supplySelections.put(previous.scope,previous.selected);
        if(!SupplyPriority.linked(previous.materials.get(0),previous.selected)){
            // 真实投料阶段只有当前一个冻结缺口，不能在无授权时重试该步骤。
            if(!previous.need.preflight){unavailableSupply("缺少材料，当前缺口未选择补料任务");return;}
            skippedNeed=previous.need;skippedOwner=previous.parent;
        }
        // 预览期间可能已有外部到货。先恢复父任务核实实物，仍有缺口时才重新查找已选书签。
        SerialRouteWorldPort port=supplyFrames.isEmpty()?serialPort:supplyFrames.peek().port;
        port.monitor.shortage(previous.need.identity,previous.need.fluid,0);
        port.refreshMissingInput();
        previous.parent.retryMissing();
        supplyRequest=null;
        if(changed){
            chain=new ChainSession(serialStations);
            chain.refreshOnly=true;
        }
    }

    private void unavailableSupply(String reason){
        if(!retryAvailableSupply()){stopSupply(chainStorage==null?reason:chainStorage.shortage(reason));}
    }

    private boolean retryAvailableSupply(){
        if(catalystTransfer!=null||walkRequest!=null||clientMovementOwned){return false;}
        // 先验证整条回退路径。没有已授权备用时保留原栈，仍可为缺失的下级材料选择任务。
        SupplyFrame retryFrom=null;
        for(SupplyFrame frame:supplyFrames){
            if(frame.saved==null||frame.run.missing()==null||!SupplyPriority.canRetry(frame.run.missing().preflight,
                    ((Number)frame.run.status().get("rounds")).longValue(),frame.mutation,supplyMutation,frame.started)){return false;}
            if(frame.alternative){retryFrom=frame;break;}
        }
        if(retryFrom==null){return false;}
        SupplyFrame removed;
        do{
            removed=supplyFrames.pop();removed.run.pause();removed.port.discard();
            monitor.abandon(removed.chainPath);
        }while(removed!=retryFrom);
        SupplyFrame parent=supplyFrames.peek();
        supplyRequest=new SupplyRequest(retryFrom.parent,parent==null?null:parent.tree);
        supplyRequest.attempted.addAll(retryFrom.attempted);
        prepareSupply(supplyRequest,parent);
        return true;
    }

    static SupplyMatches readSupplyBatch(Path folder,List<NeiPlanAdapter.RouteSelections> trees,
            List<SupplyMaterial> materials,List<ExecutionPlan> ancestors,String worldKey,String episode,String playerId,
            int dimension,Set<Map<String,Object>> confirmed,List<String> scopes,List<String> excluded){
        List<StoredSupplyRoute> choices=new ArrayList<>();
        boolean cyclic=false;
        for(int i=0;i<trees.size();i++){
            NeiPlanAdapter.RouteSelections tree=trees.get(i);
            String scope=scopes.get(i);
            if(excluded.contains(scope)){cyclic=true;continue;}
            for(ExecutionPlan.Node target:SupplyLinkSearch.roots(tree.plan)){
                boolean fluid=target.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
                if(materials.stream().noneMatch(row->!row.configured&&row.fluid==fluid&&row.outputs.containsKey(target.output))){continue;}
                SupplyMatches matches=readSupplyRoutes(folder,Collections.singletonList(tree),
                        SerialRouteRun.Missing.preflight(target.output,fluid,1,1),ancestors,worldKey,episode,playerId,
                        dimension,confirmed,Collections.singletonList(scope));
                cyclic|=matches.onlyCyclic;
                for(StoredSupplyRoute hit:matches.routes){choices.add(new StoredSupplyRoute(i,hit.route,hit.stations,target));}
            }
        }
        return new SupplyMatches(choices,cyclic);
    }

    static List<Integer> validSupplyRoutes(Path folder,List<NeiPlanAdapter.RouteSelections> candidates,
            String output,boolean fluid,ExecutionPlan parent,String worldKey,String episode,String playerId,int dimension,
            List<String> treeScopes){
        SupplyMatches matches=readSupplyRoutes(folder,candidates,SerialRouteRun.Missing.preflight(output,fluid,1,1),
                Collections.singletonList(parent),worldKey,episode,playerId,dimension,new java.util.HashSet<>(),treeScopes);
        List<Integer> valid=new ArrayList<>();
        for(StoredSupplyRoute choice:matches.routes){valid.add(choice.index);}
        return valid;
    }

    private static SupplyMatches readSupplyRoutes(Path folder,List<NeiPlanAdapter.RouteSelections> candidates,
            SerialRouteRun.Missing need,List<ExecutionPlan> ancestors,String worldKey,String episode,String playerId,int dimension,
            Set<Map<String,Object>> confirmedTrees,List<String> treeScopes){
        List<StoredSupplyRoute> choices=new ArrayList<>();
        boolean cyclic=false;
        for(int index=0;index<candidates.size();index++){
            NeiPlanAdapter.RouteSelections selections=candidates.get(index);
            ExecutionPlan plan=selections.plan;
            ExecutionPlan.Node target=SupplyLinkSearch.roots(plan).stream().filter(node->need.identity.equals(node.output)
                    &&need.fluid==(node.outputKind==ExecutionPlan.OutputKind.FLUID_MB)).findFirst().orElse(null);
            if(target==null){continue;}
            try{
                String treeScope=treeScopes.get(index);
                Map<String,Object> treeKey=new LinkedHashMap<>(StationBindings.configurationIdentity(plan));
                treeKey.put("bookmarkGroup",treeScope);
                treeKey.put("supplyGoal",supplyKey(need));
                if(confirmedTrees.contains(treeKey)){continue;}
                SerialRoute route=SerialRouteStore.readForSupply(folder,plan,worldKey,playerId,dimension,treeScope);
                if(route==null||route.recipes==null||!need.fluid&&plan.stockOnlyTargets.keySet().stream()
                        .anyMatch(id->need.identity.equals(plan.stockOnlyNodes.get(id)))
                        ||!route.configurationProblem(plan).isEmpty()
                        ||!SerialRouteWorldPort.hasGoalOutput(route,need.identity,need.fluid,plan,target.id)){continue;}
                plan.requireSerialOutputCompatibility(serialRecipeScope(plan,route),route);
                requireSerialCraftRecipes(route, plan, selections.workbenches);
                if(ancestors.stream().anyMatch(ancestor->StationBindings.sameConfigurationTree(ancestor,plan))){cyclic=true;continue;}
                StationBindings saved=StationBindings.readIndexed(folder,plan,worldKey,episode,playerId,dimension,
                        selections.workbenches,ConfigurationClient.legacyFurnaceChoices(selections),selections.machines,treeScope);
                saved=StorageProfileOperation.resolve(folder,plan,worldKey,episode,playerId,dimension,treeScope,saved);
                choices.add(new StoredSupplyRoute(index,route,saved));confirmedTrees.add(treeKey);
            }catch(IOException|IllegalArgumentException|IllegalStateException invalid){
                LOG.debug("跳过无法核验的补料路线："+message(invalid));
            }
        }
        return new SupplyMatches(choices,cyclic);
    }

    private void beginSupply(SupplyRoute selected){
        SupplyRequest request=supplyRequest;
        if(selected.candidate.treeScope.equals(serialMainScope)||StationBindings.sameConfigurationTree(serialMainPlan,selected.candidate.plan)
                ||supplyFrames.stream().anyMatch(frame->frame.tree.treeScope.equals(selected.candidate.treeScope))
                ||supplyFrames.stream().anyMatch(frame->StationBindings.sameConfigurationTree(frame.tree.plan,selected.candidate.plan))){
            stopSupply("补料路线出现循环依赖");return;
        }
        if(supplyFrames.size()>=16||suppliesStarted>=128){stopSupply("补料已达到本轮的执行上限");return;}
        if(clientMovementOwned||walkRequest!=null){stopSupply("当前自动移动尚未结束");return;}
        ExecutionPlan plan=selected.candidate.plan;
        try{
            SupplyFrame parent=supplyFrames.peek();
            SerialRouteWorldPort parentPort=parent==null?serialPort:parent.port;
            // 自动链接也可能在异步检索期间收到其它候选，先让父配方重新分配现货。
            if(!parentPort.missingBagCurrent()){recheckSupply(request);return;}
            plan.requireSerialOutputCompatibility(serialRecipeScope(plan,selected.route),selected.route);
            for(org.betterautosteve.task.SerialInputCleanupPlan.Group group:configuredInputCleanup(selected.route,plan).values()){
                if(serialPort.hasUnfinishedInput(group.machineKey)||supplyFrames.stream().anyMatch(frame->frame.port.hasUnfinishedInput(group.machineKey))){
                    stopSupply("补料需要使用尚未收货的机器，请先处理本组投料");return;
                }
            }
            SupplyMaterial row=request.materials.get(0);
            String output=selected.target.output;
            long amount=row.outputs.get(output);
            SerialRouteRun.Missing goal=output.equals(request.need.identity)?request.need:
                    SerialRouteRun.Missing.preflight(output,row.fluid,amount,amount);
            SerialRoute route=verifyNewAlternativeCapacities(plan,selected.route);
            SerialRouteWorldPort port=newSerialRecipePort(serialAccess(episode,route,plan),route,plan,
                    episode,selected.stations,goal,selected.candidate.selections.workbenches);
            String branch=(parent==null?"":parent.chainPath)+ChainPreflight.key(request.scope,request.need);
            if(chainStorage!=null){port.useStorage(chainStorage);}
            port.guard=machineGuard();
            port.inheritSupplyStock(parentPort,chainReservations.get(branch));
            port.preferCatalysts(chainCatalysts.get(branch+"#"+selected.candidate.treeScope));
            SerialRouteRun run=route.catalystBindings.isEmpty()?new SerialRouteRun(route,port):SerialRouteRun.withCatalysts(route,port);
            SupplyFrame frame=new SupplyFrame(request.parent,request.need,selected.candidate,run,port);
            frame.chainPath=branch;
            frame.saved=selected.route;frame.mutation=supplyMutation;frame.attempted=request.attempted;
            frame.alternative=SupplyPriority.first(row,request.selected,request.available.keySet(),request.attempted)!=null;
            supplyFrames.push(frame);startedBranches.add(branch);
            port.timingContext(serialSupplyRunId,suppliesStarted+1);
            monitor.link(branch,port.monitor);
            parentPort.monitor.shortage(request.need.identity,request.need.fluid,0);
            suppliesStarted++;supplyRequest=null;
        }catch(Exception|LinkageError invalid){
            stopSupply("补料任务无法开始："+message(invalid));
            Map<String,Object> child=new LinkedHashMap<>(supplyFailure);
            child.keySet().removeAll(java.util.Arrays.asList("reviewNodeId","reviewIndex","reviewNodeKind",
                    "reviewNodeIdentity","failureTarget","failureMachine","failureSlot","failureAction","failureMaterial",
                    "batchFeedState","reasonItems","materialLabel","dependency"));
            child.put("failureRecipe",selected.target.id);
            child.put("failureProduct",GameDisplayNames.resource(selected.target.output).name);
            child.put("failureStage","准备补料任务");
            supplyFailure=Collections.unmodifiableMap(withFailureTree(child,selected.candidate,selected.candidate.treeScope));
            supplyTerminalTree=selected.candidate;
        }
    }

    private void finishSupply(SupplyFrame frame,Map<String,Object> terminal){
        frame.port.discard();supplyFrames.pop();
        if("BLOCKED".equals(terminal.get("phase"))){
            // 子任务执行失败与检索不到补料树分开。只留下失败摘要和原树引用，撤销整轮执行权。
            Map<String,Object> failure=new LinkedHashMap<>(terminal);
            failure.put("supplyFailure",true);
            stopSerialWithFailure(failure,frame.tree,null,Collections.emptyMap());
            return;
        }
        if(!"COMPLETED".equals(terminal.get("phase"))){
            SupplyFrame parent=supplyFrames.peek();
            supplyRequest=new SupplyRequest(frame.parent,parent==null?null:parent.tree);
            stopSupply("补料任务受阻："+terminal.get("reason"));return;
        }
        SupplyFrame parent=supplyFrames.peek();
        SerialRouteWorldPort parentPort=parent==null?serialPort:parent.port;
        parentPort.refreshMissingInput();
        frame.parent.retryMissing();
        supplyRetry=frame.need;supplyRetryOwner=frame.parent;supplyRetryRound=frame.parentRound;
    }

    private void stopSupply(String reason){
        SupplyRequest request=supplyRequest;
        Map<String,Object> view=request.view("UNAVAILABLE",reason);
        SupplyFrame parent=supplyFrames.peek();
        (parent==null?serialPort:parent.port).monitor.shortage(request.need.identity,request.need.fluid,request.need.amount);
        // 冻结真正缺料的执行层，根树只负责停止。查看配置和材料书签必须指向同一棵树。
        request.parent.stopForMissing(reason);
        Map<String,Object> detail=request.parent.status();
        LOG.warn("event=serial_supply_blocked reason="+reason+ShortageLog.blocked(serialSupplyRunId,request.scope,request.need));
        stopSerialWithFailure(detail,request.tree,request.scope,view);
    }

    private void stopSerialWithFailure(Map<String,Object> report,NeiSupplyCatalog.Candidate tree,String scope,
            Map<String,Object> prompt){
        Map<String,Object> failure=withFailureTree(report,tree,scope);
        failure.put("phase","BLOCKED");failure.put("running",false);
        failure.put("failureReviewToken",java.util.UUID.randomUUID().toString());
        pauseSerialRoute();
        supplyFailure=Collections.unmodifiableMap(failure);supplyTerminalTree=tree;supplyTerminal=prompt;
    }
    private static Map<String,Object> withFailureTree(Map<String,Object> report,NeiSupplyCatalog.Candidate tree,String scope){
        Map<String,Object> failure=new LinkedHashMap<>(report);
        if(tree!=null){
            failure.put("failureTreeScope",tree.treeScope);
            failure.put("failureTree","补料树 · 第 "+tree.id.substring(tree.id.lastIndexOf('/')+1)+" 组");
            failure.put("supplyFailure",true);
        }else{
            boolean supply=Boolean.TRUE.equals(failure.get("supplyFailure"));
            failure.put("failureTreeScope",supply?null:scope);
            failure.put("failureTree",supply?"补料树":"主树");
        }
        return failure;
    }
    static void exposeFailureReview(Map<String,Object> ui,Map<?,?> report,String token,NeiSupplyCatalog.Candidate tree){
        Object scope=report.get("failureTreeScope"),recipe=report.get("failureRecipe"),node=report.get("reviewNodeId");
        if(token==null||token.isEmpty()||!"BLOCKED".equals(report.get("phase"))||!(scope instanceof String)
                ||((String)scope).isEmpty()||tree!=null&&!scope.equals(tree.treeScope)){return;}
        if(tree==null&&Boolean.TRUE.equals(report.get("supplyFailure"))){return;}
        ui.put("chainReviewToken",token);ui.put("problemTreeScope",scope);
        ui.put("problemRecipeId",recipe instanceof Integer&&(Integer)recipe>=0?recipe:null);
        ui.put("problemNodeId",node instanceof String&&!((String)node).isEmpty()?node:null);
        if(tree==null){ui.remove("supplyBookmarkSource");}
        else{ui.put("supplyBookmarkSource",tree);}
    }
    Map<String,Object> furnaceMaterialFixture(Object expectedPlayer, Callable<Map<String,Object>> action) throws Exception {
        return furnaceFixtureIdle(expectedPlayer, action);
    }
    Map<String,Object> emptyFurnaceFixture(Object expectedPlayer, Callable<Map<String,Object>> action) throws Exception {
        return furnaceFixtureIdle(expectedPlayer, action);
    }
    Map<String,Object> furnaceChainFixture(Object expectedPlayer, Callable<Map<String,Object>> action) throws Exception {
        walkLock.lock();try{
            ensureReady();Map<String,Object> state=runtime.status();
            if(closed||blocked||feedbackUnavailable||player!=expectedPlayer||world!=field(expectedPlayer,"worldObj","field_70170_p")
                    ||episode==null||!episode.equals(publishedEpisode)||!ready.save.equals(instance.resolve("saves/WalkingFurnaceChain"))
                    ||!"test-instance-e9384149".equals(instance.getFileName().toString())||ready.saved!=null
                    ||runtime.phase()!=TaskRuntime.Phase.IDLE&&runtime.phase()!=TaskRuntime.Phase.PAUSED
                    ||state.get("taskId")!=null||state.get("pendingActionId")!=null
                    ||!Integer.valueOf(0).equals(state.get("receiptCount"))||!Integer.valueOf(0).equals(state.get("workbenchReceiptCount"))
                    ||commands.get()!=null||configuredStartPending!=null||configurationLease!=null||configurationReadPending!=null
                    ||nativeWindowPending!=null||nativeWindow!=null
                    ||clientMovementOwned||walkRequest!=null){throw new IllegalStateException("双目标初始预置只允许新场景无任务无租约无在途动作");}
            return action.call();
        }finally{walkLock.unlock();}
    }
    Map<String,Object> gtSteamFixture(Object expectedPlayer,Callable<Map<String,Object>> action)throws Exception {
        walkLock.lock();try{
            validateGtSteamFixture(expectedPlayer);
            Object originalWorld=world;String originalEpisode=episode;WorldFiles originalReady=ready;
            Map<String,Object> result=action.call();
            validateGtSteamFixture(expectedPlayer);
            if(world!=originalWorld||ready!=originalReady||!originalEpisode.equals(episode)){
                throw new IllegalStateException("GT初始设施回调期间世界或代次变化，保留尝试且不重发");
            }
            return result;
        }finally{walkLock.unlock();}
    }
    Map<String,Object> genericStorageFixture(Object expectedPlayer,Callable<Map<String,Object>> action)throws Exception {
        walkLock.lock();try{
            validateGenericStorageFixture(expectedPlayer);
            Object originalWorld=world;String originalEpisode=episode;WorldFiles originalReady=ready;
            Map<String,Object> result=action.call();validateGenericStorageFixture(expectedPlayer);
            if(world!=originalWorld||ready!=originalReady||!originalEpisode.equals(episode)){
                throw new IllegalStateException("通用仓储设施期间世界或代次变化，保留尝试且不重发");
            }
            return result;
        }finally{walkLock.unlock();}
    }
    /** 单独限定当次新流体现场，不能借通用初始设施入口重建旧完成世界。 */
    Map<String,Object> fluidLogisticsFixture(Object expectedPlayer,Callable<Map<String,Object>> action)throws Exception {
        walkLock.lock();try{
            if(!org.betterautosteve.dev.DevFluidLogisticsFixtureBoundary.freshInstanceName(instance.getFileName().toString())){throw new IllegalStateException("流体初始设施只允许唯一新实例");}
            return genericStorageFixture(expectedPlayer,action);
        }finally{walkLock.unlock();}
    }
    private void validateGenericStorageFixture(Object expectedPlayer)throws Exception {
        ensureReady();Map<String,Object> state=runtime.status();
        if(closed||blocked||feedbackUnavailable||player!=expectedPlayer||expectedPlayer==null
                ||world!=field(expectedPlayer,"worldObj","field_70170_p")||episode==null||!episode.equals(publishedEpisode)
                ||!ready.save.equals(instance.resolve("saves/WalkingGenericStorage"))||!instance.getFileName().toString().matches("test-instance-[0-9a-f]{8}")
                ||ready.saved!=null||runtime.phase()!=TaskRuntime.Phase.IDLE&&runtime.phase()!=TaskRuntime.Phase.PAUSED
                ||state.get("taskId")!=null||state.get("pendingActionId")!=null||!Integer.valueOf(0).equals(state.get("receiptCount"))
                ||!Integer.valueOf(0).equals(state.get("workbenchReceiptCount"))||commands.get()!=null||configuredStartPending!=null
                ||configurationLease!=null||configurationReadPending!=null||nativeWindowPending!=null||nativeWindow!=null
                ||clientMovementOwned||walkRequest!=null){
            throw new IllegalStateException("通用仓储初始设施仅允许新WalkingGenericStorage空任务、无租约及在途动作");
        }
    }
    private void validateGtSteamFixture(Object expectedPlayer)throws Exception {
        ensureReady();Map<String,Object> state=runtime.status();
        if(closed||blocked||feedbackUnavailable||player!=expectedPlayer||expectedPlayer==null
                ||world!=field(expectedPlayer,"worldObj","field_70170_p")||episode==null||!episode.equals(publishedEpisode)
                ||!ready.save.equals(instance.resolve("saves/WalkingGtSteam"))||!DevGtSteamFixtureBoundary.freshInstanceName(instance.getFileName().toString())
                ||ready.saved!=null||runtime.phase()!=TaskRuntime.Phase.IDLE&&runtime.phase()!=TaskRuntime.Phase.PAUSED
                ||state.get("taskId")!=null||state.get("pendingActionId")!=null||!Integer.valueOf(0).equals(state.get("receiptCount"))
                ||!Integer.valueOf(0).equals(state.get("workbenchReceiptCount"))||commands.get()!=null||configuredStartPending!=null
                ||configurationLease!=null||configurationReadPending!=null||nativeWindowPending!=null||nativeWindow!=null
                ||clientMovementOwned||walkRequest!=null){
            throw new IllegalStateException("GT初始设施仅允许批准的新WalkingGtSteam空任务、无租约及在途动作");
        }
    }
    private Map<String,Object> furnaceFixtureIdle(Object expectedPlayer, Callable<Map<String,Object>> action) throws Exception {
        walkLock.lock();try{
            ensureReady();
            if (closed || blocked || feedbackUnavailable || player != expectedPlayer
                    || world != field(expectedPlayer, "worldObj", "field_70170_p")
                    || episode == null || !episode.equals(publishedEpisode)
                    || !ready.save.equals(instance.resolve("saves/WalkingFurnace"))
                    || ready.saved != null || runtime.phase() != TaskRuntime.Phase.IDLE || runtime.status().get("taskId") != null
                    || commands.get() != null || configuredStartPending != null || configurationLease != null
                    || configurationReadPending != null || clientMovementOwned || walkRequest != null) {
                throw new IllegalStateException("熔炉验收仅允许专用世界空闲身份；任务、配置和移动在途均拒绝");
            }
            // 文件线程先验证专用边界；同锁核当前对象，准备和只读观察都不借旧摘要授权。
            return action.call();
        }finally{walkLock.unlock();}
    }
    Map<String,Object> prepareSerialWorkbenchFixture(Object expectedPlayer, Callable<Map<String,Object>> action) throws Exception {
        walkLock.lock();try{
            ensureReady();
            if (closed || blocked || feedbackUnavailable || player != expectedPlayer
                    || world != field(expectedPlayer, "worldObj", "field_70170_p")
                    || episode == null || !episode.equals(publishedEpisode)
                    || !ready.save.equals(instance.resolve("saves/WalkingWorkbench"))
                    || ready.saved != null || runtime.phase() != TaskRuntime.Phase.IDLE || runtime.status().get("taskId") != null
                    || commands.get() != null || configuredStartPending != null || configurationLease != null
                    || configurationReadPending != null || clientMovementOwned || walkRequest != null) {
                throw new IllegalStateException("串行夹具仅允许专用世界当前空闲身份；任务、配置或移动在途均拒绝");
            }
            // 文件线程已持久claim并拒绝旧WAL；此锁内核对当前对象，阻止客户端排队竞争。
            return action.call();
        }finally{walkLock.unlock();}
    }
    /** 配置接管独立于普通命令队列；返回租约不代表暂停和按键释放已确认。 */
    public String beginConfiguration() {
        return beginConfiguration(false);
    }
    /** 只排队服务端关闭前元数据核验，不关窗口、不清光标、不提供执行许可。 */
    public String requestTreeContainerClose(String worldKey,String runningEpisode,String playerUuid,int dimension){
        return requestTreeContainerClose(worldKey,runningEpisode,playerUuid,dimension,null);
    }
    String requestTreeContainerClose(String worldKey,String runningEpisode,String playerUuid,int dimension,ConfigurationContainerHandoff.ModularOrigin modularOrigin){
        return requestTreeContainerClose(worldKey,runningEpisode,playerUuid,dimension,modularOrigin,false);
    }
    String requestTreeContainerClose(String worldKey,String runningEpisode,String playerUuid,int dimension,
            ConfigurationContainerHandoff.ModularOrigin modularOrigin,boolean taskStart){
        return requestTreeEntry(worldKey,runningEpisode,playerUuid,dimension,modularOrigin,null,taskStart);
    }
    String requestTreeEntry(String worldKey,String runningEpisode,String playerUuid,int dimension,
            ConfigurationContainerHandoff.ModularOrigin modularOrigin,Object placeholder,boolean taskStart){
        walkLock.lock();try{
            if(closed||blocked||feedbackUnavailable||configurationLease!=null||nativeWindow!=null||nativeWindowPending!=null||treeClose!=null
                    ||!"READY".equals(published.get("hostState"))||!java.util.Objects.equals(worldKey,published.get("worldKey"))
                    ||!java.util.Objects.equals(runningEpisode,publishedEpisode)||!java.util.Objects.equals(playerUuid,published.get("playerUuid"))
                    ||!(published.get("dimension") instanceof Number)||dimension!=((Number)published.get("dimension")).intValue()){return null;}
            if(taskStart&&remoteSession()&&!RemoteProtocolClient.ready()){return null;}
            treeClose=new TreeCloseRequest(worldKey,runningEpisode,playerUuid,dimension);
            treeClose.taskStart=taskStart;
            // 占位引用仅由远程会话的客户端线程使用，集成服务端不持有客户端对象。
            if(remoteSession()){treeClose.placeholder=placeholder;}
            treeClose.strict=placeholder!=null||taskStart||modularOrigin!=null;
            treeClose.modularOrigin=modularOrigin;
            treeCloseStatus=treeCloseData(treeClose,"WAITING","等待服务端确认原窗口和空光标；未关闭窗口");
            configuredStartPending=null;epochArchive=null;walkRequest=null;Command stale=commands.getAndSet(null);
            if(stale!=null){completedCommandId=stale.id;commandError="树窗口交接已取消旧执行命令";}
            return treeClose.id;
        }finally{walkLock.unlock();}
    }
    boolean confirmModularTreeClose(String requestId,ConfigurationContainerHandoff.ModularOrigin origin){
        walkLock.lock();try{
            if(treeClose==null||!treeClose.id.equals(requestId)||treeClose.modularOrigin==null||!treeClose.modularOrigin.matches(origin)
                    ||!"CONFIRM_ORIGIN".equals(treeCloseStatus.get("state"))||treeClose.closeApproved||treeClose.expired()){return false;}
            treeClose.closeApproved=true;
            return true;
        }finally{walkLock.unlock();}
    }
    public Map<String,Object> treeContainerCloseStatus(String requestId){Map<String,Object> value=treeCloseStatus;return java.util.Objects.equals(requestId,value.get("requestId"))?value:Collections.<String,Object>emptyMap();}
    public void cancelTreeContainerClose(String requestId){revokeTreeContainerClose(requestId);}
    boolean revokeTreeContainerClose(String requestId){
        walkLock.lock();try{
            if(treeClose!=null&&treeClose.id.equals(requestId)){
                treeCloseStatus=treeCloseData(treeClose,"REJECTED","窗口交接已取消");
                treeClose=null;
            }
            return Boolean.TRUE.equals(treeContainerCloseStatus(requestId).get("closeAttempted"));
        }finally{walkLock.unlock();}
    }
    private static Map<String,Object> treeCloseData(TreeCloseRequest request,String state,String reason){
        Map<String,Object> value=new LinkedHashMap<String,Object>();
        value.put("requestId",request.id);value.put("state",state);value.put("reason",reason);
        if(request.closeAttempted){value.put("closeAttempted",true);}
        if(request.closedModular){
            value.put("closedModularWindow",request.modularOrigin.windowId);
            value.put("closedModularType",request.modularOrigin.type);
            value.put("closedModularNetwork",request.modularOrigin.networkId);
        }
        return Collections.unmodifiableMap(value);
    }
    private boolean serviceTreeContainerClose(){
        TreeCloseRequest request=treeClose;if(request==null){return false;}
        try{
            if(request.expired()){
                throw new IllegalStateException("原容器确认超时；不会重发关闭或启动请求");
            }
            if(closed||blocked||feedbackUnavailable||configurationLease!=null||nativeWindow!=null||nativeWindowPending!=null||ready==null
                    ||!request.worldKey.equals(ready.worldKey)||!request.episode.equals(episode)||owner!=Thread.currentThread()
                    ||player==null||world==null||field(player,"worldObj","field_70170_p")!=world
                    ||!request.playerUuid.equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))||request.dimension!=((Number)field(player,"dimension","field_71093_bK")).intValue()){
                throw new IllegalStateException("原玩家、世界或窗口交接代次已变化；未关闭窗口");}
            if(request.taskStart&&remoteSession()){requireRemoteProtocol();}
            if(!request.suspended){pauseSerialRoute();runtime.pause();request.suspended=true;}
            if(clientMovementOwned){treeCloseStatus=treeCloseData(request,"WAITING","等待自动输入释放；未关闭窗口");return true;}
            if(remoteSession()){
                if(request.placeholder!=null){
                    Object open=field(player,"openContainer","field_71070_bA");
                    if(open==request.placeholder){
                        if(request.restored){throw new IllegalStateException("默认容器恢复后原窗口又发生变化");}
                        treeCloseStatus=treeCloseData(request,"CLIENT_CLOSE","请客户端复核并归还本树占位");
                        return true;
                    }
                    if(!defaultContainerReady()){throw new IllegalStateException("当前容器或光标已变化，未授权关闭");}
                    request.restored=true;
                }
                if(!defaultContainerReady()){treeCloseStatus=treeCloseData(request,"WAITING","等待远程原生窗口关闭并同步默认容器");return true;}
                treeCloseStatus=treeCloseData(request,"READY","远程原生窗口已关闭，等待客户端确认");
                return true;
            }
            Object defaults=field(player,"inventoryContainer","field_71069_bz"),open=field(player,"openContainer","field_71070_bA"),bag=field(player,"inventory","field_71071_by");
            int windowId=open==null?-1:((Number)field(open,"windowId","field_75152_c")).intValue();
            String type=open==null?"":open.getClass().getName();
            if(request.closedModular){
                if(!defaultContainerReady()||!transactionReady(defaults)){
                    throw new IllegalStateException("原窗口关闭后默认容器已变化或仍有操作待确认");
                }
                return true;
            }
            boolean hasOrigin=request.modularOrigin!=null;
            // 普通窗口可能已由原模组收起。只在首次观察即为干净默认容器时接受，禁止改认中途替换的窗口。
            if(hasOrigin&&request.container==null&&open==defaults&&defaultContainerReady()&&transactionReady(defaults)
                    &&!ConfigurationContainerHandoff.MUI2_CONTAINER.equals(request.modularOrigin.type)){
                request.closedModular=true;
                treeCloseStatus=treeCloseData(request,"READY","原容器已经关闭，仅归还本地占位");
                return true;
            }
            boolean matches=hasOrigin?request.modularOrigin.matches(type,windowId):request.strict?open==defaults:
                    "net.minecraft.inventory.ContainerPlayer".equals(type)||"net.minecraft.inventory.ContainerChest".equals(type)
                    ||"net.minecraft.inventory.ContainerFurnace".equals(type);
            if(!matches){
                LOG.warn("event=tree_container_close_refused serverWindowType="+type+" serverWindowId="+windowId
                        +" clientMachineWindowId="+(hasOrigin?request.modularOrigin.windowId:-1)
                        +" clientMachineWindowType="+(hasOrigin?request.modularOrigin.type:"unknown"));
                throw new IllegalStateException("当前原生窗口尚未认证自动关闭；请正常关闭原界面后从背包重新打开合成树");}
            if(defaults==null||bag==null||field(bag,"itemStack","field_70457_g")!=null||!cleanContainer(defaults)||!cleanContainer(open)
                    ||open==defaults&&windowId!=0||open!=defaults&&(windowId<1||windowId>100)){
                throw new IllegalStateException("服务端光标有物品、拖拽未结束或窗口号无效；请放回物品并正常关闭原界面，未关闭窗口");}
            if(!transactionReady(defaults)||open!=defaults&&!transactionReady(open)){
                throw new IllegalStateException("原容器仍有操作等待确认，请完成后再开始任务");
            }
            if(request.container==null){request.container=open;request.windowId=windowId;request.originalPlayer=player;request.originalWorld=world;}
            else if(request.container!=open||request.windowId!=windowId||request.originalPlayer!=player||request.originalWorld!=world){
                throw new IllegalStateException("原窗口或玩家已变化；旧关闭票据作废，不关闭新窗口");}
            if(hasOrigin){
                if(ConfigurationContainerHandoff.MUI2_CONTAINER.equals(type)){
                    ConfigurationContainerHandoff.Mui2Window mui2=ConfigurationContainerHandoff.Mui2Window.capture(open,player,false);
                    if(mui2.networkId!=request.modularOrigin.networkId||request.mui2!=null&&!request.mui2.same(mui2)){
                        throw new IllegalStateException("原 MUI2 同步会话已变化");
                    }
                    request.mui2=mui2;
                }else if(ConfigurationContainerHandoff.MODULAR_CONTAINER.equals(type)){
                    Object context=call(open,"getContext");
                    if(context==null||!"com.gtnewhorizons.modularui.api.screen.ModularUIContext".equals(context.getClass().getName())
                            ||call(context,"getPlayer")!=player||!Boolean.FALSE.equals(call(context,"isClient"))
                            ||!Boolean.FALSE.equals(call(context,"isClientOnly"))){
                        throw new IllegalStateException("原机器窗口的服务端玩家或上下文不匹配");
                    }
                }else if(open==defaults||!Class.forName("net.minecraft.inventory.Container").isInstance(open)){
                    throw new IllegalStateException("窗口来源不属于本次启动");
                }
                if(!request.closeApproved){
                    treeCloseStatus=treeCloseData(request,"CONFIRM_ORIGIN","等待原合成树确认机器窗口；未关闭窗口");
                    return true;
                }
                // 1.7.10 的客户端关闭包不会让服务端按 ID 比较窗口，在同一线程关闭已冻结的引用。
                if(request.mui2!=null){request.closeAttempted=true;request.mui2.close(player);}
                else{
                    Class<?> serverPlayer=Class.forName("net.minecraft.entity.player.EntityPlayerMP");
                    Method close=ConfigurationClient.NativeUi.method(serverPlayer,new Class<?>[0],"closeContainer","func_71128_l");
                    if(player.getClass()!=serverPlayer||close.getDeclaringClass()!=serverPlayer||close.getReturnType()!=void.class){
                        throw new IllegalStateException("服务端原生机器关闭接口未认证");
                    }
                    request.closeAttempted=true;close.invoke(player);
                }
                if(!defaultContainerReady()){throw new IllegalStateException("服务端机器窗口关闭未确认；不会重试");}
                request.closedModular=true;
            }
            treeCloseStatus=treeCloseData(request,"READY",hasOrigin?"原容器已关闭，正在恢复默认容器"
                    :"原窗口与空光标已确认；只允许客户端本次正规关闭，随后仍等默认窗口确认");return true;
        }catch(Exception|LinkageError failure){treeCloseStatus=treeCloseData(request,"REJECTED",message(failure));treeClose=null;return true;}
    }
    private static boolean cleanContainer(Object container)throws ReflectiveOperationException {
        Object slots=container==null?null:field(container,"dragSlots","field_94537_h");return container!=null&&Integer.valueOf(0).equals(field(container,"dragEvent","field_94536_g"))&&slots instanceof java.util.Set<?>&&((java.util.Set<?>)slots).isEmpty();
    }
    /** 1.7.10 原生容器在拒绝交易后等待玩家确认，本轮不越过这个屏障。 */
    private boolean transactionReady(Object container)throws ReflectiveOperationException {
        Method allowed=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.inventory.Container"),
                new Class<?>[]{Class.forName("net.minecraft.entity.player.EntityPlayer")},"getCanCraft","func_75129_b");
        return Boolean.TRUE.equals(allowed.invoke(container,player));
    }
    private static final class TreeCloseRequest{
        final String id=UUID.randomUUID().toString(),worldKey,episode,playerUuid;final int dimension;final long created=System.nanoTime();
        Object container,originalPlayer,originalWorld;int windowId;boolean suspended;
        ConfigurationContainerHandoff.ModularOrigin modularOrigin;
        ConfigurationContainerHandoff.Mui2Window mui2;
        Object placeholder;boolean restored,strict,closeApproved,closeAttempted,closedModular,taskStart;
        boolean expired(){return System.nanoTime()-created>5000000000L;}
        TreeCloseRequest(String worldKey,String episode,String playerUuid,int dimension){this.worldKey=worldKey;this.episode=episode;this.playerUuid=playerUuid;this.dimension=dimension;}
    }
    /** 树可能从箱子界面打开；入口须等待正规关闭包到达默认容器，不能只用暂停ACK。 */
    public String beginTreeConfiguration(){return beginConfiguration(true);}
    private String beginConfiguration(boolean requireDefaultContainer) {
        walkLock.lock();try{
            Map<String,Object> state=published;
            if (closed || blocked || feedbackUnavailable || configurationLease != null || publishedEpisode == null
                    || !"READY".equals(state.get("hostState")) || !publishedEpisode.equals(state.get("episode"))
                    || !(state.get("worldKey") instanceof String)) { return null; }
            treeClose=null;treeCloseStatus=Collections.emptyMap();
            configurationLease=new ConfigurationLease(publishedEpisode,(String)state.get("worldKey"),requireDefaultContainer);
            configuredStartPending=null;
            // 已提交的纯文件归档可以完成，但配置接管永久消费本次新轮次许可。
            epochArchive=null;
            configurationAcknowledged=null;walkingDoors.reset();walkRequest=null;clearConfigurationRead();
            return configurationLease.token;
        }finally{walkLock.unlock();}
    }
    public boolean configurationReady(String token) {
        walkLock.lock();try{
            return configurationMatches(token) && !configurationLease.closing
                    && configurationLease.token.equals(configurationAcknowledged) && !clientMovementOwned && walkRequest == null;
        }finally{walkLock.unlock();}
    }
    /** 退出请求幂等受理；服务端清队列并确认暂停、客户端释放后才撤门闩，任务不自动恢复。 */
    public boolean endConfiguration(String token) {
        walkLock.lock();try{
            if (!configurationMatches(token)) { return false; }
            configurationLease.closing=true;walkingDoors.cancel(token);nativeWindowClosing=true;clearConfigurationRead();return true;
        }finally{walkLock.unlock();}
    }
    private boolean configurationMatches(String token) {
        return !closed && !blocked && !feedbackUnavailable && configurationLease != null
                && configurationLease.token.equals(token) && configurationLease.episode.equals(publishedEpisode)
                && configurationLease.episode.equals(published.get("episode"))
                && configurationLease.worldKey.equals(published.get("worldKey"));
    }
    /** 仅排队不可变配置请求；不复用会被接管门闩清空的任务命令通道。 */
    public boolean requestConfigurationRead(ConfigurationRead.Request request){
        if(request==null){throw new IllegalArgumentException("缺少配置读取请求");}
        walkLock.lock();try{
            if(!configurationMatches(request.token)||configurationLease.closing){return false;}
            String error=null;
            if(!configurationReady(request.token)){error="配置暂停和输入释放尚未确认";}
            else if(!request.matches(published)){error="配置读取世界、玩家或维度已改变";}
            else if(request.expired(System.nanoTime())){error="配置读取请求已超过5秒";}
            else if(configurationReadPending!=null){error="已有配置读取正在等待，请先等待结果";}
            else if(nativeWindowPending!=null||nativeWindow!=null||remoteConfiguration!=null&&remoteConfiguration.active()){error="原生配置窗口尚未关闭，不能开始另一读取";}
            if(error!=null){configurationReadResult=ConfigurationRead.Result.failed(request,error);return false;}
            request.markAccepted();configurationReadPending=request;configurationReadResult=null;return true;
        }finally{walkLock.unlock();}
    }
    /** 只向当前租约发布纯数据；客户端仍须匹配请求ID、快照、修订和选中位置。 */
    public ConfigurationRead.Result configurationRead(String token){
        walkLock.lock();try{
            if(!configurationMatches(token)||configurationLease.closing){return null;}
            ConfigurationRead.Result result=configurationReadResult;
            if(result==null||!token.equals(result.request.token)||!result.request.matches(published)){return null;}
            // 服务端完成不代表客户端及时消费；迟到观察必须显式失败，不能授权稍后的配置提交。
            if(result.error.isEmpty()&&result.request.expired(System.nanoTime())){
                result=ConfigurationRead.Result.failed(result.request,"配置读取结果已超过5秒，请重新读取");configurationReadResult=result;
            }
            return result;
        }finally{walkLock.unlock();}
    }
    private void clearConfigurationRead(){configurationReadPending=null;configurationReadResult=null;configurationReader=null;configurationReaderPlayer=null;configurationReaderWorld=null;configurationReaderTile=null;configurationReaderBlock=null;}
    /** 客户端先建立同步load隔离屏障，再排队正规开窗；所有原生世界访问仍在服务端。 */
    boolean requestNativeConfigurationWindow(ConfigurationRead.Request request,long generation) {
        walkLock.lock();try{
            if(request==null||request.serialInventoryLayout||generation<0||!(nativeConfigurationKind(request.kind)||request.nativeSlotWindow&&request.kind==ConfigurationRead.Kind.FLUID)||!configurationReady(request.token)
                    ||!request.matches(published)||request.expired(System.nanoTime())||nativeWindowPending!=null||nativeWindow!=null
                    ||configurationReadPending!=null||remoteConfiguration!=null&&remoteConfiguration.active()){return false;}
            request.markAccepted();nativeWindowPending=new NativeWindowRequest(request,generation);nativeWindowTicket=null;
            nativeCollectionSlots=Collections.emptyList();
            nativeWindowClosing=false;nativeWindowSave=false;nativeCatalystSelection=-1;nativeWindowFailure="";return true;
        }finally{walkLock.unlock();}
    }
    static boolean nativeConfigurationKind(ConfigurationRead.Kind kind){
        return kind==ConfigurationRead.Kind.CHEST||kind==ConfigurationRead.Kind.FURNACE||kind==ConfigurationRead.Kind.GT_STEAM_FURNACE||kind==ConfigurationRead.Kind.INVENTORY;
    }
    NativeConfigurationWindow.Ticket nativeConfigurationWindow(String token) {
        walkLock.lock();try{
            NativeConfigurationWindow.Ticket ticket=nativeWindowTicket;
            return ticket!=null&&token!=null&&token.equals(ticket.request.token)?ticket:null;
        }finally{walkLock.unlock();}
    }
    void closeNativeConfigurationWindow(String token) {closeNativeConfigurationWindow(token,false);}
    void closeNativeConfigurationWindow(String token,boolean save) {
        closeNativeConfigurationWindow(token,save,Collections.emptyList());
    }
    void closeNativeConfigurationWindow(String token,boolean save,List<TaskConfiguration.Endpoint> slots) {
        walkLock.lock();try{
            if(token!=null&&(nativeWindowPending!=null&&token.equals(nativeWindowPending.request.token)
                    ||nativeWindowTicket!=null&&token.equals(nativeWindowTicket.request.token))){
                nativeCollectionSlots=save?new ArrayList<>(slots):Collections.emptyList();
                nativeWindowClosing=true;nativeWindowSave=save;nativeCatalystSelection=-1;
            }
        }finally{walkLock.unlock();}
    }
    boolean closeNativeCatalystConfiguration(NativeConfigurationWindow.Ticket ticket,int slot){
        walkLock.lock();try{
            if(nativeWindow==null&&(remoteConfiguration==null||!remoteConfiguration.active())||nativeWindowClosing||!NativeConfigurationWindow.acceptsCatalystSelection(
                    nativeWindowTicket,ticket,slot)||!configurationReady(ticket.request.token)){return false;}
            nativeCatalystSelection=slot;nativeWindowSave=true;nativeWindowClosing=true;
            return true;
        }finally{walkLock.unlock();}
    }
    private void serviceNativeConfigurationWindow() {
        if(nativeWindowPending!=null){
            NativeWindowRequest pending=nativeWindowPending;nativeWindowPending=null;
            if(nativeWindowClosing){
                nativeWindowTicket=new NativeConfigurationWindow.Ticket(pending.request,pending.generation,0,
                        pending.request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE?8:pending.request.kind==ConfigurationRead.Kind.FURNACE?3:27,NativeConfigurationWindow.State.CLOSED,"",Collections.<NativeConfigurationWindow.SlotMapping>emptyList());return;
            }
            try {
                if(remoteConfiguration==null){ensureReady();}
                validateConfigurationReader(pending.request);
                if(!configurationReady(pending.request.token)||!pending.request.matches(published)||pending.request.expired(System.nanoTime())){throw new IllegalStateException("原生窗口开窗身份或暂停ACK已失效");}
                if(remoteConfiguration!=null){
                    remoteConfiguration.open(pending.request,pending.generation);
                    nativeWindowTicket=remoteConfiguration.pollWindow();
                    return;
                }
                nativeWindow=new NativeConfigurationWindow(player,world,pending.request,pending.generation);nativeWindow.open();
                nativeWindowTicket=nativeWindow.ticket();
            }catch(Exception|LinkageError error){
                nativeWindowClosing=true;nativeWindowFailure=message(error);
                if(pending.request.catalystConfiguration){
                    LOG.warn("event=catalyst_configuration_open_failed position="+pending.request.x+","+pending.request.y+","+pending.request.z,error);
                    if(error instanceof IllegalStateException&&error.getMessage()!=null){nativeWindowFailure=error.getMessage();}
                }
                nativeWindowTicket=nativeWindow==null?new NativeConfigurationWindow.Ticket(pending.request,pending.generation,0,
                        pending.request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE?8:pending.request.kind==ConfigurationRead.Kind.FURNACE?3:27,NativeConfigurationWindow.State.FAILED,message(error),Collections.<NativeConfigurationWindow.SlotMapping>emptyList()):nativeWindow.ticket();
            }
        }
        boolean remote=remoteConfiguration!=null&&remoteConfiguration.windowActive();
        if(nativeWindow==null&&!remote){
            if(nativeWindowClosing&&nativeWindowTicket!=null&&nativeWindowTicket.state!=NativeConfigurationWindow.State.CLOSED){
                NativeConfigurationWindow.Ticket ticket=nativeWindowTicket;
                nativeWindowTicket=new NativeConfigurationWindow.Ticket(ticket.request,ticket.generation,ticket.windowId,ticket.machineSlotCount,
                        NativeConfigurationWindow.State.CLOSED,nativeWindowFailure,ticket.slots,ticket.accessibleSides,ticket.confirmedFluid,
                        ticket.catalystSlot,ticket.catalystInputs,ticket.confirmedCatalystSlot);
            }
            return;
        }
        try {
            if(nativeWindowClosing||configurationLease==null||configurationLease.closing||!configurationReady(nativeWindowTicket.request.token)){
                boolean save=nativeWindowSave&&configurationReady(nativeWindowTicket.request.token);
                if(remote){
                    remoteConfiguration.close(save,save?nativeCatalystSelection:-1,nativeCollectionSlots);
                    nativeWindowTicket=remoteConfiguration.pollWindow();
                }else{nativeWindow.close(save,save?nativeCatalystSelection:-1);nativeWindowTicket=nativeWindow.ticket();}
            }else{nativeWindowTicket=remote?remoteConfiguration.pollWindow():nativeWindow.tick();}
            if(nativeWindowTicket.state==NativeConfigurationWindow.State.CLOSED){
                NativeConfigurationWindow.Ticket ticket=nativeWindowTicket;
                if(!ticket.error.isEmpty()){nativeWindowFailure=ticket.error;}
                if(nativeWindowSave&&nativeWindowFailure.isEmpty()&&configurationReady(ticket.request.token)){
                    try{
                        if(!nativeCollectionSlots.isEmpty()){
                            configurationLease.collectionReceipts.rememberSlots(ticket,nativeCollectionSlots,point->
                                    remote?remoteConfiguration.slotLimit(point):
                                    GenericInventoryPort.forSerialLayoutConfiguration(player,ticket.request.worldKey).bindingSlotLimit(point));
                        }
                        if(ticket.confirmedFluid!=null){
                            configurationLease.collectionReceipts.remember(ticket.request,remote?remoteConfiguration.confirmedObservation():nativeWindow.confirmedObservation());
                        }
                    }catch(Exception|LinkageError invalid){
                        // 已关窗的失败也要随同一张回执返回，不能让客户端先接到无错的 CLOSED。
                        nativeWindowFailure=message(invalid);
                    }
                }
                nativeCollectionSlots=Collections.emptyList();
                if(ticket.confirmedCatalystSlot!=null&&nativeWindowFailure.isEmpty()&&configurationReady(ticket.request.token)){
                    configurationLease.rememberCatalystSlot(ticket.request.snapshotId,ticket.confirmedCatalystSlot);
                }
                nativeWindowTicket=new NativeConfigurationWindow.Ticket(ticket.request,ticket.generation,ticket.windowId,ticket.machineSlotCount,
                        NativeConfigurationWindow.State.CLOSED,nativeWindowFailure,ticket.slots,ticket.accessibleSides,ticket.confirmedFluid,
                        ticket.catalystSlot,ticket.catalystInputs,ticket.confirmedCatalystSlot);nativeWindow=null;nativeCatalystSelection=-1;
            }
        }catch(Exception|LinkageError error){
            if(!remote){nativeWindowTicket=nativeWindow.ticket();}
            nativeWindowClosing=true;nativeWindowSave=false;nativeCatalystSelection=-1;
            nativeWindowFailure=message(error);
        }
    }
    private void retireNativeConfigurationWindow() {
        walkLock.lock();try{
            nativeWindowClosing=true;nativeWindowPending=null;
            if(nativeWindow!=null&&Thread.currentThread()==owner){
                try{nativeWindow.close();nativeWindowTicket=nativeWindow.ticket();}
                catch(Exception|LinkageError error){try{nativeWindowTicket=nativeWindow.ticket();}catch(RuntimeException ignored){/* owner异常时只保留已发布纯票据。 */}}
            }
            // 生命周期已失效时不再向新世界发布旧窗口；原生断线负责其后关闭，不授权任何重开或任务恢复。
            nativeWindow=null;
        }finally{walkLock.unlock();}
    }
    private static final class NativeWindowRequest {
        final ConfigurationRead.Request request;final long generation;
        NativeWindowRequest(ConfigurationRead.Request request,long generation){this.request=request;this.generation=generation;}
    }
    boolean remoteReading(ConfigurationRead.Request request){
        return request!=null&&remoteConfiguration!=null&&configurationReadPending==request&&remoteConfiguration.reading(request);
    }
    private void serviceConfigurationRead(){
        ConfigurationRead.Request request=configurationReadPending;
        if(request==null){return;}
        try {
            if(remoteConfiguration==null){ensureReady();}
            if(!configurationReady(request.token)||!request.matches(published)||request.expired(System.nanoTime())){
                throw new IllegalStateException("配置读取租约、身份已改变或请求超过5秒");
            }
            final Object originalPlayer=player,originalWorld=world;
            validateConfigurationReader(request);
            if(remoteConfiguration!=null){
                ConfigurationRead.Result result=remoteConfiguration.poll(request);
                if(result==null){return;}
                validateConfigurationReader(request);
                if(result.error.isEmpty()&&result.fluid!=null){configurationLease.collectionReceipts.remember(request,result.fluid);}
                request.markCompleted();configurationReadResult=result;configurationReadPending=null;return;
            }
            if(configurationReader!=null&&(configurationReaderPlayer!=originalPlayer||configurationReaderWorld!=originalWorld)){
                throw new IllegalStateException("配置读取原玩家或世界对象已变化");
            }
            if(configurationReader==null){
            configurationReaderPlayer=originalPlayer;configurationReaderWorld=originalWorld;
            if(request.kind==ConfigurationRead.Kind.CAPABILITIES){
                if(!Boolean.TRUE.equals(coords(world,request.x,request.y,request.z,"blockExists","func_72899_e"))){throw new IllegalStateException("能力核验目标未加载");}
                configurationReaderTile=coords(world,request.x,request.y,request.z,"getTileEntity","func_147438_o");
                configurationReaderBlock=coords(world,request.x,request.y,request.z,"getBlock","func_147439_a");
            }
            configurationReader=ConfigurationRead.beginRead(request,new ConfigurationRead.Access(){
                @Override public Map<String,Object> circuit(TaskConfiguration.Endpoint endpoint)throws Exception {
                    return new org.betterautosteve.inventory.GtVirtualCircuit(originalPlayer,request.worldKey).observe(endpoint);
                }
                @Override public ConfigurationRead.Result inventoryStructure(ConfigurationRead.Request structural,TaskConfiguration.Endpoint endpoint)throws Exception{
                    if(!Boolean.TRUE.equals(coords(originalWorld,endpoint.x,endpoint.y,endpoint.z,"blockExists","func_72899_e"))){
                        throw new IllegalStateException("槽位布局目标未加载");
                    }
                    Object tile=ConfigurationClient.NativeUi.method(originalWorld.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(originalWorld,endpoint.x,endpoint.y,endpoint.z);
                    if(!Class.forName("net.minecraft.inventory.IInventory").isInstance(tile)){return ConfigurationRead.Result.inventoryAbsent(structural);}
                    org.betterautosteve.inventory.GenericInventoryPort.LayoutConfiguration port=structural.serialInventoryLayout
                            ?org.betterautosteve.inventory.GenericInventoryPort.forSerialLayoutConfiguration(originalPlayer,structural.worldKey)
                            :org.betterautosteve.inventory.GenericInventoryPort.forLayoutConfiguration(originalPlayer,structural.worldKey);
                    org.betterautosteve.inventory.GenericInventoryPort.Structure layout=port.captureSelected(endpoint,org.betterautosteve.inventory.VanillaDoubleChest.find(originalWorld,tile,endpoint));
                    if(!structural.serialInventoryLayout){return ConfigurationRead.Result.structure(structural,layout.endpoints,layout.accessible,layout.sides);}
                    SerialLayoutSlotPicker.Shape shape=SerialLayoutSlotPicker.Shape.identify(tile,layout.endpoints.size());
                    if(shape==SerialLayoutSlotPicker.Shape.CHEST&&!singleChestStructure(originalWorld,tile,endpoint)){shape=null;}
                    if(!Boolean.TRUE.equals(coords(originalWorld,endpoint.x,endpoint.y,endpoint.z,"blockExists","func_72899_e"))
                            ||coords(originalWorld,endpoint.x,endpoint.y,endpoint.z,"getTileEntity","func_147438_o")!=tile){
                        throw new IllegalStateException("槽位布局目标已变化");
                    }
                    return ConfigurationRead.Result.structure(structural,layout.endpoints,layout.accessible,layout.sides,shape,
                            InteractionReach.canSee(originalPlayer,layout.endpoints.isEmpty()?endpoint:layout.endpoints.get(0)));
                }
                @Override public List<NearbyInventoryAdapter.Observation> chest(TaskConfiguration.Endpoint endpoint)throws Exception{return adapter.readChest(endpoint);}
                @Override public ConfigurationRead.InventoryLayout inventory(TaskConfiguration.Endpoint endpoint)throws Exception{
                    org.betterautosteve.inventory.GenericInventoryPort.Layout layout=new org.betterautosteve.inventory.GenericInventoryPort(originalPlayer,request.worldKey).capture(endpoint);
                    return new ConfigurationRead.InventoryLayout(layout.slots,layout.accessible);
                }
                @Override public ConfigurationRead.InventoryLayout inventoryAutomatic(TaskConfiguration.Endpoint endpoint)throws Exception{
                    org.betterautosteve.inventory.GenericInventoryPort.Layout layout=new org.betterautosteve.inventory.GenericInventoryPort(originalPlayer,request.worldKey).captureAutomatic(endpoint);
                    return new ConfigurationRead.InventoryLayout(layout.slots,automaticSlots(layout.sides),layout.sides);
                }
                @Override public org.betterautosteve.inventory.GenericFluidPort.Observation fluid(org.betterautosteve.inventory.GenericFluidPort.Address address)throws Exception{
                    org.betterautosteve.inventory.GenericFluidPort port=new org.betterautosteve.inventory.GenericFluidPort(originalPlayer,request.worldKey);
                    // 此无配方身份的显式流体读取用于共享收货组，通用能力面板仍可查看原始罐信息。
                    return request.kind==ConfigurationRead.Kind.FLUID?port.captureCollectionPort(address):port.capture(address);
                }
                @Override public org.betterautosteve.inventory.GenericFluidPort.Observation fluid(org.betterautosteve.inventory.GenericFluidPort.Address address,String identity,boolean fill)throws Exception{
                    return new org.betterautosteve.inventory.GenericFluidPort(originalPlayer,request.worldKey).capture(address,identity,fill);
                }
                @Override public org.betterautosteve.inventory.GenericFluidPort.Observation fluidAutomatic(org.betterautosteve.inventory.GenericFluidPort.Address address,String identity,boolean fill)throws Exception{
                    return request.readAutomaticFluid(new GenericFluidPort(originalPlayer,request.worldKey),address);
                }
                @Override public boolean fluidStore(GenericFluidPort.Address at)throws Exception{
                    return readStoredFluids(originalPlayer,originalWorld,request.worldKey,at,null)!=null;
                }
                @Override public Map<String,org.betterautosteve.inventory.GenericFluidPort.Observation> fluidSources(org.betterautosteve.inventory.GenericFluidPort.Address address,java.util.Set<String> required)throws Exception{
                    // 没有流体接口的物品容器没有流体候选；接口存在后的权限或观察失败仍须完整报告。
                    Object tile=ConfigurationClient.NativeUi.method(originalWorld.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(originalWorld,address.x,address.y,address.z);
                    if(!Class.forName("net.minecraftforge.fluids.IFluidHandler").isInstance(tile)){return Collections.emptyMap();}
                    return new org.betterautosteve.inventory.GenericFluidPort(originalPlayer,request.worldKey).captureSourceAutomatic(address,required);
                }
                @Override public void workbench(TaskConfiguration.Endpoint endpoint)throws Exception{workbench.validate(endpoint);}
                @Override public FurnaceReader.Observation furnace(TaskConfiguration.Endpoint endpoint)throws Exception{
                    return new FurnaceReader(originalPlayer,request.worldKey).captureInventory(endpoint);
                }
                @Override public Map<String,Object> gtFurnace(TaskConfiguration.Endpoint endpoint)throws Exception{
                    return new GtSteamFurnaceInventory(originalPlayer,request.worldKey).captureInventory(endpoint);
                }
            });
            }
            validateCapabilityObject(request);
            ConfigurationRead.Result result=configurationReader.poll();
            validateCapabilityObject(request);
            if(result==null){validateConfigurationReader(request);return;}
            validateConfigurationReader(request);
            if(player!=originalPlayer||world!=originalWorld||!configurationReady(request.token)||request.expired(System.nanoTime())){
                throw new IllegalStateException("配置读取期间身份或租约已失效");
            }
            if(result.error.isEmpty()&&result.fluid!=null){configurationLease.collectionReceipts.remember(request,result.fluid);}
            request.markCompleted();configurationReadResult=result;
            configurationReadPending=null;configurationReader=null;configurationReaderPlayer=null;configurationReaderWorld=null;
        }catch(Exception | LinkageError error){
            if(remoteConfiguration!=null){remoteConfiguration.cancelRead();}
            // 配置观察失败只报告本次错误，不改任务、库存或写前日志，也不撤销配置退出能力。
            request.markCompleted();
            if(configurationMatches(request.token)&&!configurationLease.closing){configurationReadResult=ConfigurationRead.Result.failed(request,message(error));}
            configurationReadPending=null;configurationReader=null;configurationReaderPlayer=null;configurationReaderWorld=null;
        }
    }
    private void validateCapabilityObject(ConfigurationRead.Request request)throws ReflectiveOperationException {
        if(request.kind==ConfigurationRead.Kind.CAPABILITIES
                &&(!Boolean.TRUE.equals(coords(world,request.x,request.y,request.z,"blockExists","func_72899_e"))
                ||configurationReaderTile!=coords(world,request.x,request.y,request.z,"getTileEntity","func_147438_o")
                ||configurationReaderBlock!=coords(world,request.x,request.y,request.z,"getBlock","func_147439_a"))){
            throw new IllegalStateException("能力核验期间目标方块已变化；丢弃整份观察");
        }
    }
    private void validateConfigurationReader(ConfigurationRead.Request request)throws ReflectiveOperationException {
        if(!request.episode.equals(episode)||!request.worldKey.equals(ready.worldKey)||field(player,"worldObj","field_70170_p")!=world
                ||request.dimension!=((Number)field(player,"dimension","field_71093_bK")).intValue()
                ||!request.playerUuid.equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))){
            throw new IllegalStateException("配置读取不属于当前真实玩家和世界");
        }
    }
    static boolean singleChestStructure(Object world,Object tile,TaskConfiguration.Endpoint endpoint)throws ReflectiveOperationException {
        for(int[] offset:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
            int x=endpoint.x+offset[0],z=endpoint.z+offset[1];
            if(!Boolean.TRUE.equals(coords(world,x,endpoint.y,z,"blockExists","func_72899_e"))){return false;}
            Object adjacent=coords(world,x,endpoint.y,z,"getTileEntity","func_147438_o");
            if(adjacent!=null&&adjacent.getClass()==tile.getClass()){return false;}
        }
        return true;
    }
    private static List<Integer> automaticSlots(Map<Integer,List<Integer>> sides){
        java.util.Set<Integer> slots=new java.util.TreeSet<Integer>();for(List<Integer> side:sides.values()){slots.addAll(side);}return new java.util.ArrayList<Integer>(slots);
    }
    /** 服务端与输入/派发共用门闩；只排空已发生动作的确认写，绝不推进WRITE_PENDING到真实动作。 */
    private boolean serviceConfiguration() {
        if (configurationLease == null) {serviceSerialRecipeSave();return false; }
        configuredStartPending=null;
        walkRequest=null;
        Command rejected=commands.getAndSet(null);
        if (rejected != null) { completedCommandId=rejected.id;commandError="配置接管，命令未执行"; }
        if(remoteConfiguration!=null){
            if(configurationLease.closing){remoteConfiguration.cancelRead();}
            if(ready!=null&&configurationLease.episode.equals(episode)&&configurationLease.worldKey.equals(ready.worldKey)
                    &&(configurationLease.closing||!configurationLease.requireDefaultContainer||defaultContainerReady())){
                configurationAcknowledged=configurationLease.token;
            }
        }else if (!serialMode&&runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED) { runtime.tick(); }
        if (remoteConfiguration==null&&(serialMode||runtime.phase() != TaskRuntime.Phase.WRITE_CONFIRMED)) {
            if (runtime.phase() != TaskRuntime.Phase.PAUSED && runtime.phase() != TaskRuntime.Phase.COMPLETED) { runtime.pause(); }
            if (ready != null && configurationLease.episode.equals(episode)
                    && configurationLease.worldKey.equals(ready.worldKey)
                    &&(configurationLease.closing||!configurationLease.requireDefaultContainer||configurationLease.token.equals(configurationAcknowledged)||defaultContainerReady())) {
                configurationAcknowledged=configurationLease.token;
            }
        }
        serviceNativeConfigurationWindow();
        serviceSerialRecipeSave();
        if (configurationLease.closing && nativeWindow==null&&nativeWindowPending==null&&configurationLease.token.equals(configurationAcknowledged)
                && (remoteConfiguration==null||!remoteConfiguration.windowActive())
                && !clientMovementOwned && walkRequest == null) {
            if(remoteConfiguration!=null){remoteConfiguration.abandon();}
            configurationLease=null;configurationAcknowledged=null;clearConfigurationRead();
        }
        else if(nativeWindow==null&&nativeWindowPending==null&&configurationReady(configurationLease.token)){serviceConfigurationRead();}
        return true;
    }
    private static final class ConfigurationLease {
        final String token=UUID.randomUUID().toString();final String episode,worldKey;final boolean requireDefaultContainer;boolean closing;
        final SerialRecipeCapacity.CollectionReceipts collectionReceipts=new SerialRecipeCapacity.CollectionReceipts();
        final Map<String,Set<Map<String,Object>>> catalystSlots=new LinkedHashMap<>();
        ConfigurationLease(String episode,String worldKey) {this(episode,worldKey,false);}
        ConfigurationLease(String episode,String worldKey,boolean requireDefaultContainer) { this.episode=episode;this.worldKey=worldKey;this.requireDefaultContainer=requireDefaultContainer; }
        void rememberCatalystSlot(String snapshotId,TaskConfiguration.Endpoint endpoint){
            Set<Map<String,Object>> slots=catalystSlots.get(snapshotId);
            if(slots==null){catalystSlots.clear();slots=new java.util.LinkedHashSet<>();catalystSlots.put(snapshotId,slots);}
            if(slots.size()>=512){slots.remove(slots.iterator().next());}
            slots.add(endpoint.toData());
        }
    }
    /** 被动确认，不调用closeScreen，不清光标，不改变任何容器。 */
    private boolean defaultContainerReady(){
        try{
            if(player==null||world==null||field(player,"worldObj","field_70170_p")!=world){return false;}
            Object defaults=field(player,"inventoryContainer","field_71069_bz"),bag=field(player,"inventory","field_71071_by");
            Object drag=defaults==null?null:field(defaults,"dragSlots","field_94537_h");
            return defaults!=null&&field(player,"openContainer","field_71070_bA")==defaults&&bag!=null
                    &&field(bag,"itemStack","field_70457_g")==null&&Integer.valueOf(0).equals(field(defaults,"dragEvent","field_94536_g"))
                    &&drag instanceof java.util.Set<?> &&((java.util.Set<?>)drag).isEmpty();
        }catch(ReflectiveOperationException|RuntimeException error){return false;}
    }
    /** 反馈失效是粘性停止，不走可能排满或过期的普通命令队列；确认写仍可完成。 */
    public String stopForMissingFeedback() {
        feedbackUnavailable = true;
        walkLock.lock();try{ walkRequest = null;configuredStartPending=null;clearConfigurationRead(); }finally{walkLock.unlock();}
        return "feedback-stop";
    }
    /** 只有状态面板完整绘制成功才调用；恢复反馈不恢复任务或旧命令。 */
    public void confirmFeedbackAvailable(){feedbackUnavailable=false;}
    /** 客户端只消费纯数据导航命令；世界与库存授权仍在服务端唯一Runtime。 */
    @SubscribeEvent(priority=cpw.mods.fml.common.eventhandler.EventPriority.HIGHEST)
    public void prepareLegacyElevatorInput(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END){return;}
        if(remoteRun!=null&&remoteRun.running()&&remoteRun.hasPulse()){
            if(!remoteSession()||closed||blocked||feedbackUnavailable||configurationLease!=null||episode==null
                    ||episode.equals(serialInputRevoked.get())||stopRequestedFor(episode)
                    ||!episode.equals(serialInputSignal.get())){
                remoteRun.stop("联机输入许可已撤销",false);
            }else{remoteRun.preparePulse();}
            return;
        }
        BoundedWalkingNavigator current=navigator;
        if(current==null||!current.hasElevatorPulse()){return;}
        WalkRequest request=walkRequest;
        // 此门只读粘性取消信号，不等服务端长事务；END前Esc或撤销后不能再借输入。
        if(closed||blocked||feedbackUnavailable||configurationLease!=null||clientInputRevoked.get()
                ||!TaskRunInputLock.automaticInputAllowed()||request==null||!request.id.equals(clientWalkId)
                ||!request.episode.equals(publishedEpisode)||stopRequestedFor(request.episode)
                ||request.episode.equals(serialInputRevoked.get())){
            current.cancel("电梯输入许可已撤销");return;
        }
        current.prepareLegacyElevatorInput();
    }
    @SubscribeEvent(priority=cpw.mods.fml.common.eventhandler.EventPriority.LOWEST)
    public void clientTick(TickEvent.ClientTickEvent event) {
        // END只收回本客户端帧的电梯脉冲；服务端持锁时也不能把一次按键留到下一帧。
        if(event.phase==TickEvent.Phase.END){
            BoundedWalkingNavigator current=navigator;
            if(current!=null){current.releaseElevatorPulse();}
            if(remoteRun!=null){remoteRun.releasePulse();}
            if(remoteRelease!=null){
                remoteRelease.cancel("归还断线前的联机输入");
                if(Boolean.FALSE.equals(remoteRelease.status().get("ownsForward"))){remoteRelease=null;}
            }
            return;
        }
        if (event.phase != TickEvent.Phase.START) { return; }
        serviceRemoteClient();
        supplyClientTick();
        // 服务端完整搬运仍互斥；客户端跳过一次导航更新，不等待事务阻塞整帧。
        if(!walkLock.tryLock()){return;}
        try{ walkingClientTick(); }finally{walkLock.unlock();}
    }
    private void supplyClientTick(){
        Map<String,Object> snapshot=published;
        Object value=snapshot.getOrDefault("chainSearch",snapshot.get("serialSupply"));
        Map<?,?> view=value instanceof Map<?,?>?(Map<?,?>)value:Collections.emptyMap();
        if(!"SEARCH".equals(view.get("phase"))||closed||blocked||feedbackUnavailable
                ||java.util.Objects.equals(publishedEpisode,serialInputRevoked.get())){
            clientSupplyToken=null;clientSupplySearch=null;return;
        }
        String token=(String)view.get("token");
        try{
            if(!token.equals(clientSupplyToken)){
                Set<String> outputs=new java.util.LinkedHashSet<>();
                if(view.get("outputs") instanceof List<?>){
                    for(Object output:(List<?>)view.get("outputs")){outputs.add((String)output);}
                }else{outputs.add((String)view.get("identity"));}
                clientSupplyToken=token;clientSupplySearch=new NeiSupplyCatalog.Search(outputs);
            }
            // 最多缓存一批等待文件核对的候选，避免大量未配置的书签树占住全部原生预览。
            if(clientSupplySearch==null||supplyDiscovery.get()!=null){return;}
            List<NeiSupplyCatalog.Candidate> candidates=clientSupplySearch.poll();
            if(candidates!=null){
                boolean complete=clientSupplySearch.finished();
                supplyDiscovery.set(new SupplyDiscovery(token,candidates,"",complete));
                if(complete){clientSupplySearch=null;}
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            supplyDiscovery.set(new SupplyDiscovery(token,Collections.emptyList(),message(error),true));clientSupplySearch=null;
        }
    }

    /** 远程服没有集成服务端事件。客户端线程建立并维护独立的服务器/账号配置分区。 */
    private void serviceRemoteClient(){
        if(closed){return;}
        try{
            serviceRemoteClient(staticCall("net.minecraft.client.Minecraft","getMinecraft","func_71410_x"));
        }catch(ClassNotFoundException absent){/* 离线测试没有原生客户端。 */}
        catch(Exception|LinkageError error){remoteFailure(error);}
    }
    private void serviceRemoteClient(Object mc){
        if(closed||!walkLock.tryLock()){return;}
        try{
            if(Boolean.TRUE.equals(call(mc,"isSingleplayer","func_71356_B"))){
                leaveRemote("已切换到单人世界");return;
            }
            Object nextPlayer=field(mc,"thePlayer","field_71439_g"),nextWorld=field(mc,"theWorld","field_71441_e");
            if(nextPlayer==null||nextWorld==null||field(nextPlayer,"worldObj","field_70170_p")!=nextWorld){
                leaveRemote("远程服务器连接已断开");return;
            }
            Object data=call(mc,"getCurrentServerData","func_147104_D");
            String address=data==null?null:String.valueOf(field(data,"serverIP","field_78845_b"));
            if(address==null||address.trim().isEmpty()||"null".equalsIgnoreCase(address)){
                leaveRemote("远程服务器地址暂不可用");return;
            }
            String key=RemoteContext.key(address,String.valueOf(call(nextPlayer,"getUniqueID","func_110124_au")));
            int dimension=((Number)field(nextPlayer,"dimension","field_71093_bK")).intValue();
            // 集成端尚未结束时只等待。不能在客户端清掉旧世界在途文件和未确认动作。
            if(server!=null&&!resetStoppedWorld(null)){return;}
            if(remoteServerKey!=null&&(!remoteServerKey.equals(key)||remoteClient!=mc||player!=nextPlayer||world!=nextWorld||remoteDimension!=dimension)){
                stopRemoteContext("远程服务器、玩家或维度已变化");
            }
            if(remoteServerKey==null){
                Path folder=RemoteContext.directory(instance,key);
                WorldFiles loaded=new WorldFiles(instance,key,folder);
                loaded.bookmarks=SaveBookmarkIndex.load(Files.createDirectories(folder.resolve("stations")));
                remoteClient=mc;remoteServerKey=key;remoteDimension=dimension;owner=Thread.currentThread();player=nextPlayer;world=nextWorld;
                episode=UUID.randomUUID().toString();publishedEpisode=episode;
                ready=loaded;runtime=createRuntime();remoteConfiguration=new RemoteConfiguration(mc);
                hostState="READY";hostError="";commandError="";blocked=false;
            }
            RemoteProtocolClient.connect(mc,episode);
            // 控制权尚未交接或配置窗口仍在处理时也必须撤销旧任务，握手恢复不能自动续跑。
            if(remoteRun!=null&&remoteRun.running()&&!RemoteProtocolClient.ready()){
                remoteRun.stop(remoteStartProblem(),false);
            }
            if(feedbackUnavailable){
                if(remoteRun!=null&&remoteRun.running()){remoteRun.stop("状态面板不可用，任务暂停",false);}
                revokeContextAuthority("状态面板不可用，旧命令已取消");
                remoteConfiguration.abandon();
            }else if(!serviceStopRequest()&&!serviceTreeContainerClose()){
                if(configurationLease!=null&&remoteRun!=null&&remoteRun.running()){pauseSerialRoute();}
                if(!serviceConfiguration()){
                    serviceCommand();
                    if(!serviceStopRequest()){serviceRemoteRun();pollBindingRefresh();}
                }
            }
            if(remoteRun!=null&&!remoteRun.running()&&chain!=null){clearSupplyState();}
            publish(player);
        }catch(Exception|LinkageError error){remoteFailure(error);}
        finally{walkLock.unlock();}
    }
    private void serviceRemoteRun(){
        if(remoteRun==null||!remoteRun.running()){return;}
        if(episode.equals(serialInputRevoked.get())||stopRequestedFor(episode)){pauseSerialRoute();return;}
        if(!episode.equals(serialInputSignal.get())){return;}
        try{
            if(remoteRun.needsPreflight()){
                if(chain==null){chain=new ChainSession(remoteRun);}
                SupplyInput input=supplyInput.getAndSet(null);
                if(input!=null&&"cancel".equals(input.action)&&chain.token.equals(input.token)
                        &&remoteRun.id.equals(input.runId)){pauseSerialRoute();return;}
                chain.service(input);
                return;
            }
            remoteRun.tick();
            BindingReview review=remoteRun.takeReview();
            if(review!=null){
                if(review.invalid()){bindingReview=review;}
                else{showBindingWarnings(review);}
            }
        }catch(RemoteScheduleStock.Shortage missing){
            remoteRun.shortage(missing);
            clearSupplyState();
        }catch(Exception|LinkageError error){
            if(chain!=null){
                ChainPreflight.Job failed=chain.check.currentJob();
                remoteRun.stop(RemoteRun.detail(error),true);
                Map<String,Object> facts=new LinkedHashMap<>(remoteRun.status());
                facts.put("failureStage","预检任务链");
                stopSerialWithFailure(facts,failed==null?null:failed.source,
                        failed==null?serialMainScope:failed.scope,Collections.emptyMap());
            }else{
                remoteRun.stop(RemoteRun.detail(error),true);
                clearSupplyState();
            }
        }
    }
    private void remoteFailure(Throwable error){
        if(server!=null||closed){return;}
        stopRemoteContext(message(error));
        hostError=message(error);hostState="CONTEXT_RECOVERY";blocked=true;publish(null);
    }
    private boolean hasRemoteContext(){
        return remoteServerKey!=null||remoteRun!=null||remoteConfiguration!=null;
    }
    private void leaveRemote(String reason){
        if(hasRemoteContext()){stopRemoteContext(reason);publish(null);}
    }
    private void stopRemoteContext(String reason){
        if(!hasRemoteContext()){return;}
        RemoteProtocolClient.disconnect();
        if(remoteRun!=null){
            if(remoteRun.running()){remoteRun.stop(reason,true);}
            if(remoteRun.hasUnreleasedInput()){remoteRelease=remoteRun.detachRelease();}
        }
        if(remoteConfiguration!=null){remoteConfiguration.abandon();}
        revokeContextAuthority(reason);
        if(serialRecipeSave!=null){
            if(serialRecipeSave.writing==null){serialRecipeSave.result.completeExceptionally(new IllegalStateException(reason));}
            else if(!serialRecipeSave.writing.isDone()){serialRecipeSave.writing.cancel(false);}
            serialRecipeSave=null;
        }
        remoteRun=null;remoteConfiguration=null;remoteServerKey=null;remoteClient=null;
        serialRun=null;serialPort=null;serialMode=false;serialInputEpisode=null;serialFailure="";monitor=null;
        clearSupplyState();clearBindingReview();
        treeCloseStatus=Collections.emptyMap();
        adapter=null;workbench=null;passiveFurnace=null;furnaceFeed=null;logisticsInventory=null;fluidTransfer=null;
        workspaceOrigin=null;walkFeedback=null;clientWalkId=null;navigator=null;serverObservationSequence=0;
        recoveryCachedEnvelope=null;recoveryCachedSummary=Collections.emptyMap();recoveryPlanCache=null;persistedPlanCache=null;recoveryPlanData=Collections.emptyMap();
        nativeWindow=null;nativeWindowPending=null;nativeWindowTicket=null;nativeWindowClosing=false;nativeWindowSave=false;
        nativeCollectionSlots=Collections.emptyList();nativeCatalystSelection=-1;nativeWindowFailure="";
        catalystTransfer=null;
        if(loading!=null&&!loading.isDone()){loading.cancel(false);}
        server=null;owner=null;player=null;world=null;ready=null;episode=null;publishedEpisode=null;loading=null;
        replacementDurable=false;runtimeTaskPresent=false;replacementPlayer=null;replacementWorld=null;blocked=false;contextRecovery=false;contextReloadRequired=false;contextRetryTicks=0;
        runtime=createRuntime();hostState="WAITING_WORLD";hostError=reason;published=Collections.emptyMap();publishedSupplyUi=null;
    }
    private void walkingClientTick() {
        WalkRequest request = walkRequest;
        if (closed || blocked || feedbackUnavailable || configurationLease != null || request == null) {
            if (navigator != null && clientWalkId != null) {
                Map<String,Object> terminal=navigator.status();
                if ("ARRIVED".equals(terminal.get("phase")) && Boolean.FALSE.equals(terminal.get("ownsForward"))) {
                    clientMovementOwned=false; clientWalkId=null; return;
                }
                navigator.cancel("运行协调器已停止移动");
                Map<String,Object> released=navigator.status();
                clientMovementOwned=Boolean.TRUE.equals(released.get("ownsForward"));
                walkFeedback=new WalkFeedback(clientWalkId,released);
                // 释放异常时保留所有权，下一客户端tick继续释放，不能遗留前进输入。
                if (!clientMovementOwned) { clientWalkId = null; }
            }
            return;
        }
        try {
            // 同刻位移可能让导航撤销门请求。先保留服务端失败回执，允许释放输入，禁止换站重试。
            if(request.doorFailure==null){request.doorFailure=walkingDoors.failure(request.id);}
            if(request.doorFailure!=null){
                if(navigator!=null){navigator.cancel(request.doorFailure);}
                clientMovementOwned=navigator!=null&&Boolean.TRUE.equals(navigator.status().get("ownsForward"));
                return;
            }
            if (navigator == null) { navigator = new BoundedWalkingNavigator(doorControl(()->clientWalkId,false)); }
            if (!request.id.equals(clientWalkId)) {
                navigator.requestForBlocks(request.dimension,request.goals,request.episode,request.targets,
                        request.reach,request.eyeHeight,request.rangeOriginX,request.rangeOriginZ,!request.rejectedStances.isEmpty(),request.openingFaces);
                clientWalkId = request.id;
            }
            Map<String,Object> observed=published;
            Object position=observed.get("serverPosition"),sequence=observed.get("serverObservationSequence"),observedDimension=observed.get("dimension");
            if(position instanceof List<?> && ((List<?>)position).size()==3 && sequence instanceof Number && observedDimension instanceof Number){
                List<?> coordinates=(List<?>)position;
                if(coordinates.get(0) instanceof Number && coordinates.get(1) instanceof Number && coordinates.get(2) instanceof Number){
                    navigator.observeServerPosition(String.valueOf(observed.get("episode")),((Number)observedDimension).intValue(),((Number)sequence).longValue(),
                            ((Number)coordinates.get(0)).doubleValue(),((Number)coordinates.get(1)).doubleValue(),((Number)coordinates.get(2)).doubleValue());
                }
            }
            navigator.tick();
            Map<String,Object> state=navigator.status();
            clientMovementOwned=Boolean.TRUE.equals(state.get("ownsForward"));
            walkFeedback = new WalkFeedback(request.id,state);
        } catch (Exception | LinkageError error) {
            if (navigator != null) { navigator.cancel("导航接口失败"); }
            clientMovementOwned=navigator!=null && Boolean.TRUE.equals(navigator.status().get("ownsForward"));
            Map<String,Object> failure = new LinkedHashMap<String,Object>();
            failure.put("phase","BLOCKED"); failure.put("reason",message(error));
            walkFeedback = new WalkFeedback(request.id,Collections.unmodifiableMap(failure));
        }
    }
    BoundedWalkingNavigator.DoorControl configurationDoors(java.util.function.Supplier<String> lease){
        return doorControl(lease,true);
    }

    private BoundedWalkingNavigator.DoorControl doorControl(java.util.function.Supplier<String> scope,boolean configuration){
        return new BoundedWalkingNavigator.DoorControl(){
            public boolean open(NativeWalkingDoor.Door door){return pollDoor(door,false);}
            public boolean close(NativeWalkingDoor.Door door){return pollDoor(door,true);}
            private boolean pollDoor(NativeWalkingDoor.Door door,boolean closing){
                walkLock.lock();try{
                    String key=scope.get();
                    String allowed=doorScope(configuration);
                    if(key==null||!key.equals(allowed)){throw new IllegalStateException("通道门的步行许可已撤销");}
                    return closing?walkingDoors.close(key,door):walkingDoors.open(key,door);
                }finally{walkLock.unlock();}
            }
            public void cancel(){
                walkLock.lock();try{walkingDoors.cancel(scope.get());}finally{walkLock.unlock();}
            }
        };
    }

    private String doorScope(boolean configuration){
        if(closed||blocked||feedbackUnavailable){return null;}
        if(configuration){
            ConfigurationLease lease=configurationLease;
            return lease!=null&&!lease.closing&&lease.token.equals(configurationAcknowledged)
                    &&nativeWindow==null&&nativeWindowPending==null?lease.token:null;
        }
        WalkRequest request=walkRequest;
        if(request==null||configurationLease!=null||clientInputRevoked.get()
                ||request.episode.equals(serialInputRevoked.get())||stopRequestedFor(request.episode)){return null;}
        return request.id;
    }
    // 普通到站确认后才读封面。只在合法面还够不到时继续走，不能重发开窗或搬运。
    private boolean approachOpening(TaskConfiguration.Endpoint at,String episode)throws Exception {
        if(!InteractionReach.canReach(player,at)){return false;}
        int faces=RemoteGt.openingFaces(coords(world,at.x,at.y,at.z,"getTileEntity","func_147438_o"));
        if(faces==63||InteractionReach.taskHit(player,at.x,at.y,at.z,side->(faces&(1<<side))!=0)!=null){return true;}
        walkLock.lock();
        try{return approachWorkspaceLocked(Collections.singletonList(at),episode,faces);}
        finally{walkLock.unlock();}
    }
    private boolean approachWorkspace(final List<TaskConfiguration.Endpoint> endpoints,String runningEpisode) throws Exception {
        walkLock.lock();try{ return approachWorkspaceLocked(endpoints,runningEpisode,63); }finally{walkLock.unlock();}
    }
    private boolean approachWorkspaceLocked(final List<TaskConfiguration.Endpoint> endpoints,String runningEpisode,int faces) throws Exception {
        if (feedbackUnavailable || configurationLease != null) { walkRequest = null; throw new IllegalStateException("反馈失效或配置接管，导航已停止"); }
        // 取消和重新扫描与客户端按下/释放串行；不能在旧输入尚未释放时走近距快路径。
        if (walkRequest==null && clientMovementOwned) { return false; }
        String scope = scopeKey(endpoints);
        if (walkRequest != null && !walkRequest.scope.equals(scope)) { throw new IllegalStateException("导航许可属于其它物理站点"); }
        int dimension = ((Number)field(player,"dimension","field_71093_bK")).intValue();
        double px = coordinate(player,"posX","field_70165_t"), py = coordinate(player,"posY","field_70163_u"), pz = coordinate(player,"posZ","field_70161_v");
        if(!CommonWorkspace.validPosition(px,py,pz)){throw new IllegalStateException("玩家位置无效，未扫描或操作站点");}
        if(workspaceOrigin==null){workspaceOrigin=new double[]{px,py,pz};}
        WalkRequest request = walkRequest;
        if (request == null) {
            if (faces==63&&CommonWorkspace.canReach(player,endpoints,dimension)) { return true; }
            double reach=InteractionReach.range(player);
            double eyeHeight=((Number)call(player,"getEyeHeight","func_70047_e")).doubleValue();
            List<int[]> goals=CommonWorkspace.candidates(endpoints,dimension,px,py,pz,reach,eyeHeight,false);
            WalkRequest next=new WalkRequest(runningEpisode,dimension,goals,scope,workspaceOrigin[0],workspaceOrigin[2],
                    endpoints,reach,eyeHeight);
            next.openingFaces=faces;
            walkRequest=next;
            clientInputRevoked.set(false);
            return false;
        }
        if (!request.episode.equals(runningEpisode)||dimension!=request.dimension) {
            throw new IllegalStateException("导航世界代次变化");
        }
        if(request.doorFailure!=null){throw new IllegalStateException("真实步行停止："+request.doorFailure);}
        if(request.retryAt>=0){return retryMovement(request,endpoints,px,py,pz);}
        WalkFeedback feedback = walkFeedback;
        if (feedback == null || !request.id.equals(feedback.id)) { return false; }
        if("BLOCKED".equals(feedback.state.get("phase"))&&Boolean.TRUE.equals(feedback.state.get("movementRetry"))
                &&Boolean.FALSE.equals(feedback.state.get("ownsForward"))&&!clientMovementOwned){
            return retryMovement(request,endpoints,px,py,pz);
        }
        if ("BLOCKED".equals(feedback.state.get("phase")) || "IDLE".equals(feedback.state.get("phase"))) {
            throw new IllegalStateException("真实步行停止："+feedback.state.get("reason")+"；站点="+scope
                    +"；客户端位置="+feedback.state.get("clientPosition")+"；候选站位="+request.goals.size());
        }
        if (!"ARRIVED".equals(feedback.state.get("phase"))) { return false; }
        if (!Boolean.FALSE.equals(feedback.state.get("ownsForward")) || clientMovementOwned) {
            throw new IllegalStateException("到达报告缺少自动输入已释放确认");
        }
        if (!confirmedReach(request,endpoints)) {
            // 客户端先到、服务端位置稍后同步时只等同一许可，不发新导航，更不提前读写。
            if(request.firstArrival<0){request.firstArrival=serverObservationSequence;}
            if(serverObservationSequence-request.firstArrival<3){return false;}
            if(request.rejectedStances.size()>=ARRIVAL_REPLAN_LIMIT){
                throw rejectedArrival(request,"已达到换位重试上限");
            }
            request.pendingRejectedStance=WalkRequest.stance(feedback.state.get("clientPosition"),px,py,pz);
            return retryMovement(request,endpoints,px,py,pz);
        }
        // ARRIVED由客户端释放自动输入后发布，再核对服务端位置，才允许扫描。
        walkRequest = null; return true;
    }
    private boolean confirmedReach(WalkRequest request,List<TaskConfiguration.Endpoint> endpoints)throws Exception {
        if(!CommonWorkspace.canReach(player,endpoints,request.dimension)){return false;}
        if(request.openingFaces==63){return true;}
        TaskConfiguration.Endpoint at=endpoints.get(0);
        return InteractionReach.taskHit(player,at.x,at.y,at.z,side->(request.openingFaces&(1<<side))!=0)!=null;
    }
    // 只有客户端已释放输入、世界和站点许可仍一致时才能进入。等待期复用旧终态，避免每刻重建候选和寻路。
    private boolean retryMovement(WalkRequest request,List<TaskConfiguration.Endpoint> endpoints,
            double px,double py,double pz)throws Exception {
        if(clientMovementOwned||clientInputRevoked.get()||request.episode.equals(serialInputRevoked.get())
                ||stopRequestedFor(request.episode)){throw new IllegalStateException("导航许可已撤销");}
        if(confirmedReach(request,endpoints)){
            walkingDoors.cancel(request.id);walkRequest=null;return true;
        }
        if(request.retryAt<0){
            walkingDoors.cancel(request.id);
            request.retryAt=serverObservationSequence+10;
        }else if(serverObservationSequence>=request.retryAt){
            // 退避期间允许服务端确认原站位。仍未触及时，排除客户端已报告到达的格。
            if(request.pendingRejectedStance!=null){request.rejectedStances.add(request.pendingRejectedStance);}
            double reach=InteractionReach.range(player);
            double eyes=((Number)call(player,"getEyeHeight","func_70047_e")).doubleValue();
            List<int[]> goals=CommonWorkspace.candidates(endpoints,request.dimension,px,py,pz,reach,eyes,false);
            if(!request.rejectedStances.isEmpty()){
                goals.removeIf(point->request.rejectedStances.stream().anyMatch(rejected->java.util.Arrays.equals(rejected,point)));
                if(goals.isEmpty()){throw rejectedArrival(request,"没有剩余候选站位");}
            }
            WalkRequest next=new WalkRequest(request.episode,request.dimension,goals,request.scope,
                    request.rangeOriginX,request.rangeOriginZ,endpoints,reach,eyes);
            next.openingFaces=request.openingFaces;
            next.rejectedStances.addAll(request.rejectedStances);
            next.reapproaching=true;walkRequest=next;
        }
        return false;
    }
    private static IllegalStateException rejectedArrival(WalkRequest request,String detail){
        return new IllegalStateException("服务端未确认到站距离或目标加载状态，"+detail+"；站点="+request.scope);
    }
    private static double coordinate(Object object,String... names) throws ReflectiveOperationException { return ((Number)field(object,names)).doubleValue(); }
    static Object coords(Object object,int x,int y,int z,String... names) throws ReflectiveOperationException {
        for(String name:names){try{return object.getClass().getMethod(name,int.class,int.class,int.class).invoke(object,x,y,z);}
            catch(NoSuchMethodException absent){ /* 本地发行版别名。 */ }}
        throw new NoSuchMethodException(names[0]);
    }
    private static final class WalkRequest {
        String doorFailure;
        int openingFaces=63;
        long firstArrival=-1,retryAt=-1;
        boolean reapproaching;
        int[] pendingRejectedStance;
        final List<int[]> rejectedStances=new ArrayList<>(ARRIVAL_REPLAN_LIMIT);
        static int[] stance(Object feedback,double x,double y,double z){
            if(feedback instanceof List<?>){
                List<?> position=(List<?>)feedback;
                if(position.size()==3&&position.stream().allMatch(Number.class::isInstance)){
                    double clientX=((Number)position.get(0)).doubleValue(),clientY=((Number)position.get(1)).doubleValue(),
                            clientZ=((Number)position.get(2)).doubleValue();
                    if(CommonWorkspace.validPosition(clientX,clientY,clientZ)){x=clientX;y=clientY;z=clientZ;}
                }
            }
            // 仅用于排除客户端已经报告过的落脚格。到站授权仍只接受服务端实查。
            return new int[]{(int)Math.floor(x),(int)Math.floor(y),(int)Math.floor(z)};
        }
        final String id=UUID.randomUUID().toString(),episode,scope;
        final int dimension;
        final List<int[]> goals;
        final double rangeOriginX,rangeOriginZ,reach,eyeHeight;
        final List<TaskConfiguration.Endpoint> targets;
        WalkRequest(String episode,int dimension,List<int[]> goals,String scope,double rangeOriginX,double rangeOriginZ){
            this(episode,dimension,goals,scope,rangeOriginX,rangeOriginZ,Collections.emptyList(),0,0);
        }
        WalkRequest(String episode,int dimension,List<int[]> goals,String scope,double rangeOriginX,double rangeOriginZ,
                List<TaskConfiguration.Endpoint> targets,double reach,double eyeHeight){
            this.targets=Collections.unmodifiableList(new ArrayList<>(targets));this.reach=reach;this.eyeHeight=eyeHeight;
            this.episode=episode;this.dimension=dimension;this.goals=Collections.unmodifiableList(goals);this.scope=scope;
            this.rangeOriginX=rangeOriginX;this.rangeOriginZ=rangeOriginZ;
        }
        WalkRequest(String episode,int dimension,List<int[]> goals,String scope){
            this(episode,dimension,goals,scope,0,0);
        }

    }
    private static String scopeKey(List<TaskConfiguration.Endpoint> endpoints) {
        java.util.Set<String> ids = new java.util.TreeSet<String>();
        for (TaskConfiguration.Endpoint endpoint : endpoints) {
            if (endpoint.location == TaskConfiguration.Location.BLOCK) { ids.add(endpoint.physicalInventoryId()); }
        }
        return ids.toString();
    }
    private static final class WalkFeedback {
        final String id;final Map<String,Object> state;
        WalkFeedback(String id,Map<String,Object> state){this.id=id;this.state=state;}
    }
    /** 日常入口只提交已保存的纯配置；服务端另建任务并从零扫描，不接受配置中的库存事实。 */
    public String enqueueConfiguredStart(final StationBindings input) {return enqueueConfiguredStart(input,false);}
    private String enqueueConfiguredStart(final StationBindings input,final boolean stockAware) {
        return enqueueConfiguredStart(input,stockAware,false);
    }
    private String enqueueConfiguredStart(final StationBindings input,final boolean stockAware,final boolean requireDefault) {
        if(input==null){throw new IllegalArgumentException("尚无已保存计划配置");}
        input.plan.requireAutomaticExecution();
        final boolean backpack=stockAware||fluidPlan(input.plan);
        final StationBindings saved=backpack?input.backpackExecutionBindings():input.executionBindings();
        final boolean logistics=backpack||saved.hasLogisticsMachines();
        final TaskConfiguration config=backpack?saved.backpackConfiguration():saved.hasLogisticsMachines()?saved.logisticsConfiguration():saved.executionConfiguration();
        final List<TaskRuntime.WorkbenchPermit> permits=backpack?saved.backpackWorkbenchPermits():saved.hasMixedRoutes()?saved.mixedWorkbenchPermits()
                :logistics?Collections.<TaskRuntime.WorkbenchPermit>emptyList():saved.workbenchPermits();
        walkLock.lock();try{
            validateConfiguredStartSnapshot(saved);
            return enqueue(new Command(saved.episode){@Override void execute(){
                if(requireDefault&&!defaultContainerReady()){throw new IllegalStateException("原容器未关闭或光标/拖拽变化，未开始任务");}
                validateConfiguredStartServer(saved);
                clearSettledSerialStatus();
                String taskId=UUID.randomUUID().toString();
                if(backpack){startBackpackLogistics(runtime,saved.plan,config,taskId,episode,saved.backpackMachineInputs(),permits);}
                else if(logistics){runtime.startLogistics(saved.plan,config,taskId,episode,ExecutionPlan.Mode.ONE_RECIPE,saved.logisticsInputs(),permits);}
                else{runtime.start(saved.plan,config,taskId,episode,ExecutionPlan.Mode.ONE_RECIPE);}
                configuredStartPending=new ConfiguredStart(taskId,saved,permits,config.bindingRevision,backpack);
            }});
        }finally{walkLock.unlock();}
    }
    static boolean fluidPlan(ExecutionPlan plan){
        return plan!=null&&plan.steps.stream().anyMatch(step->step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB||!step.node.fluidInputsMbPerRun.isEmpty());
    }
    /** 流体产物保留毫桶账本；带流体投入的物品目标可按现货补足。 */
    static void startBackpackLogistics(TaskRuntime target,ExecutionPlan plan,TaskConfiguration config,String taskId,String runningEpisode,
            List<MachineInputConfiguration> inputs,List<TaskRuntime.WorkbenchPermit> permits){
        if(plan.steps.stream().anyMatch(step->step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){target.startConfiguredFluidLogistics(plan,config,taskId,runningEpisode,inputs,permits);}
        else{target.startStockAwareLogistics(plan,config,taskId,runningEpisode,ExecutionPlan.Mode.ONE_RECIPE,inputs,permits);}
    }
    /** 一次点击以当前树和配置建立新的库存决定；只允许先收尾同一现场的已投批次。 */
    public String enqueueAutomaticTask(final StationBindings input,Map<String,Object> expected){
        return enqueueAutomaticTask(input,expected,false);
    }
    public String enqueueAutomaticTaskAfterHandoff(final StationBindings input,Map<String,Object> expected){
        if(!Boolean.TRUE.equals(published.get("defaultContainerReady"))){throw new IllegalStateException("等待原容器关闭确认，未开始任务");}
        walkLock.lock();try{treeClose=null;treeCloseStatus=Collections.emptyMap();}finally{walkLock.unlock();}
        return enqueueAutomaticTask(input,expected,true);
    }
    private String enqueueAutomaticTask(final StationBindings input,Map<String,Object> expected,final boolean requireDefault){
        if(expected==null||expected.isEmpty()){return enqueueConfiguredStart(input,true,requireDefault);}
        if(input==null){throw new IllegalArgumentException("请先完成当前树的配置");}
        // 恢复入口也可能归档原任务并新开一轮，先检查新计划的执行方式。
        input.plan.requireAutomaticExecution();
        final StationBindings candidate=input.backpackExecutionBindings();final Map<String,Object> frozen=freezeRecovery(expected);
        final List<TaskRuntime.WorkbenchPermit> permits=candidate.backpackWorkbenchPermits();
        walkLock.lock();try{
            validateAutomaticSnapshot(candidate,frozen);
            return enqueue(new Command(candidate.episode){@Override void execute(){
                if(requireDefault&&!defaultContainerReady()){throw new IllegalStateException("原容器未关闭或光标/拖拽变化，未恢复任务");}
                validateAutomaticSnapshot(candidate,frozen);validateAutomaticServer(candidate);
                clearSettledSerialStatus();
                if(TaskControlClient.completedTask(frozen)){
                    // 完成记录归属旧树，先原样归档，再按当前树的配置新建任务。
                    if("PERSISTED".equals(frozen.get("source"))){
                        runtime.restoreCompletedForArchive(ready.saved,ready.worldKey,episode,recoveryMode(ready.saved));
                    }else if(!"COMPLETED".equals(runtime.status().get("sessionState"))){
                        throw new IllegalStateException("原任务完成状态已变化，请重新检查");
                    }
                    beginEpochArchive(candidate,permits,true);return;
                }
                if("ACTIVE".equals(frozen.get("source"))&&runtime.canRestartUnpersistedInitialScan(ready.worldKey)
                        &&(ready.saved==null||!runtime.status().get("taskId").equals(ready.saved.session.get("taskId")))){
                    // 新轮初扫失败尚无文件事实；保留旧WAL和历史，只替换纯内存观察及其旧坐标。
                    TaskRuntime fresh=runtime.freshAfterUnpersistedInitialScan(ready.worldKey);
                    startBackpackLogistics(fresh,candidate.plan,candidate.backpackConfiguration(),UUID.randomUUID().toString(),episode,candidate.backpackMachineInputs(),permits);
                    runtime=fresh;hostError="";
                    configuredStartPending=new ConfiguredStart((String)fresh.status().get("taskId"),candidate,permits,candidate.revision,true);
                    return;
                }
                if("PERSISTED".equals(frozen.get("source"))){
                    if(TaskRuntime.unstartedFluidEnvelope(ready.saved,ready.worldKey)){
                        runtime.restoreUnstartedFluidForArchive(ready.saved,ready.worldKey,episode,recoveryMode(ready.saved));
                        beginEpochArchive(candidate,permits,false,true);return;
                    }
                    if(runtime.restoreBoundaryForReplan(ready.saved,ready.worldKey,episode,recoveryMode(ready.saved))){beginEpochArchive(candidate,permits);return;}
                }else if(runtime.canReplanAtBoundary()){
                    beginEpochArchive(candidate,permits);return;
                }else if(runtime.canRefreshUnstartedFluid()){
                    beginEpochArchive(candidate,permits,false,true);return;
                }
                prepareCurrentBatchSettlement(candidate,permits,frozen);
            }});
        }finally{walkLock.unlock();}
    }
    private void prepareCurrentBatchSettlement(StationBindings candidate,List<TaskRuntime.WorkbenchPermit> permits,Map<String,Object> previous){
        boolean persisted="PERSISTED".equals(previous.get("source"));
        TaskSession prior=persisted?ready.saved.restore(ready.worldKey):null;
        ExecutionPlan original=persisted?prior.plan:runtime.recoveryPlan();
        String node=ConfigurationClient.itemLabel((String)previous.get("output"));
        StationBindings settlement;
        try{
            settlement=candidate.forCurrentTarget(original);
            TaskConfiguration current=settlement.backpackConfiguration();
            if(persisted){
                if(!ready.saved.configuration.toData().equals(current.toData())){
                    throw new IllegalStateException("当前站点、访问范围或配置修订已改变");
                }
                runtime.restore(ready.saved,ready.worldKey,episode,recoveryMode(ready.saved));
            }
            runtime.prepareFreshBatchSettlement(current,settlement.backpackMachineInputs(),ready.worldKey);
        }catch(IllegalArgumentException|IllegalStateException rejected){
            throw new IllegalStateException("节点「"+node+"」有在途物料；请检查当前机器及其产物："+message(rejected));
        }
        ConfiguredStart start=new ConfiguredStart((String)runtime.status().get("taskId"),candidate,permits,candidate.revision,true);
        start.settlement=settlement;
        configuredStartPending=start;
    }
    /** 重新规划只在安全批次边界；原WAL先归档确认，再创建同范围新轮次。 */
    private void beginEpochArchive(final StationBindings saved,final List<TaskRuntime.WorkbenchPermit> permits){
        beginEpochArchive(saved,permits,false);
    }
    private void beginEpochArchive(final StationBindings saved,final List<TaskRuntime.WorkbenchPermit> permits,boolean completed){
        beginEpochArchive(saved,permits,completed,false);
    }
    private void beginEpochArchive(final StationBindings saved,final List<TaskRuntime.WorkbenchPermit> permits,boolean completed,boolean untouchedFluid){
        if(epochArchive!=null){throw new IllegalStateException("正在保留原任务记录，请等待");}
        if(!completed&&!untouchedFluid&&!runtime.canReplanAtBoundary()){throw new IllegalStateException("原批已有投入或未确认动作，不建立新轮次");}
        runtime.pause();
        final TaskRuntime original=runtime;final WorldFiles destination=ready;
        final TaskRuntimeStore.Envelope envelope=completed?runtime.completedArchiveEnvelope():untouchedFluid?runtime.unstartedFluidArchiveEnvelope():runtime.archivedBoundaryEnvelope();
        final TaskRuntimeStore.Envelope expected=destination.saved;
        Future<Void> file=files.submit(new ArchiveFile(destination,expected,envelope));
        epochArchive=new EpochArchive(original,saved,permits,file,envelope,completed,untouchedFluid);
    }
    private void serviceEpochArchive(){
        EpochArchive pending=epochArchive;if(pending==null){return;}
        if(closed||blocked||feedbackUnavailable||configurationLease!=null||!pending.saved.episode.equals(episode)){
            epochArchive=null;hostError="新轮次授权已撤销；原任务及归档保留，未开始";return;
        }
        if(!pending.file.isDone()){return;}
        epochArchive=null;
        try{
            pending.file.get();validateAutomaticServer(pending.saved);
            if(runtime!=pending.original||!(pending.completed?runtime.completedArchiveEnvelope():pending.untouchedFluid?runtime.unstartedFluidArchiveEnvelope():runtime.archivedBoundaryEnvelope()).toData().equals(pending.envelope.toData())){
                throw new IllegalStateException("归档期间任务变化；原记录已保留，未开始新轮次");
            }
            StationBindings saved=pending.saved.backpackExecutionBindings();
            TaskRuntime fresh=pending.completed?runtime.freshAfterCompletedArchive():pending.untouchedFluid?runtime.freshAfterUnstartedFluidArchive():runtime.freshAfterArchivedBoundary();
            TaskConfiguration config=saved.backpackConfiguration();
            startBackpackLogistics(fresh,saved.plan,config,UUID.randomUUID().toString(),episode,
                    saved.backpackMachineInputs(),saved.backpackWorkbenchPermits());
            runtime=fresh;hostError="";configuredStartPending=new ConfiguredStart((String)runtime.status().get("taskId"),saved,saved.backpackWorkbenchPermits(),config.bindingRevision,true);
        }catch(Exception|LinkageError error){commandError="原记录保留；新轮次未开始："+message(error);hostError=commandError;}
    }
    private static final class EpochArchive{
        final TaskRuntime original;final StationBindings saved;final List<TaskRuntime.WorkbenchPermit> permits;final Future<Void> file;final TaskRuntimeStore.Envelope envelope;final boolean completed,untouchedFluid;final long created=System.nanoTime();
        EpochArchive(TaskRuntime original,StationBindings saved,List<TaskRuntime.WorkbenchPermit> permits,Future<Void> file,TaskRuntimeStore.Envelope envelope,boolean completed,boolean untouchedFluid){this.original=original;this.saved=saved;this.permits=permits;this.file=file;this.envelope=envelope;this.completed=completed;this.untouchedFluid=untouchedFluid;}
    }
    /** 文件线程只接纯存档DTO，不捕获Host或实时世界。 */
    private static final class ArchiveFile implements Callable<Void>{
        final WorldFiles destination;final TaskRuntimeStore.Envelope expected,envelope;
        ArchiveFile(WorldFiles destination,TaskRuntimeStore.Envelope expected,TaskRuntimeStore.Envelope envelope){this.destination=destination;this.expected=expected;this.envelope=envelope;}
        @Override public Void call()throws Exception{
            destination.validatePath();
            if(expected==null){if(Files.exists(destination.taskPath)){throw new IOException("原任务文件出现变化，未开始新轮次");}}
            else if(!TaskRuntimeStore.read(destination.taskPath).toData().equals(expected.toData())){throw new IOException("原WAL与已确认记录不一致，不建立新轮次");}
            Path history=destination.taskPath.getParent().resolve("history");Files.createDirectories(history);
            if(Files.isSymbolicLink(history)||!history.toRealPath().startsWith(destination.save)){throw new IOException("历史目录越出当前世界");}
            Path archived=history.resolve("task-"+UUID.randomUUID().toString()+".json");
            if(Files.exists(archived)){throw new IOException("历史任务名称已占用");}
            TaskRuntimeStore.write(archived,envelope);
            if(!TaskRuntimeStore.read(archived).toData().equals(envelope.toData())){throw new IOException("原任务归档核验失败");}
            return null;
        }
    }
    private void validateAutomaticSnapshot(StationBindings candidate,Map<String,Object> expected){
        Object current=published.get("taskRecovery");
        if(closed||blocked||feedbackUnavailable||configurationLease!=null||clientMovementOwned||walkRequest!=null
                ||!"READY".equals(published.get("hostState"))||!candidate.episode.equals(publishedEpisode)
                ||!(current instanceof Map<?,?>)||!expected.equals(freezeRecovery(castMap(current)))){
            throw new IllegalStateException("当前树任务或控制权已变化；请重新检查树上状态");
        }
        validateContinuationIdentity(candidate,expected);
        String phase=(String)expected.get("phase");
        if("NEEDS_CONFIRMATION".equals(expected.get("sessionState"))||"WRITE_PENDING".equals(phase)||"WRITE_CONFIRMED".equals(phase)||"WRITE_CHECKPOINT".equals(phase)){
            throw new IllegalStateException("原任务有未知动作或正在保存；不重复发送，请先核对原因");
        }
    }
    private void validateAutomaticServer(StationBindings candidate){
        if(owner!=Thread.currentThread()||ready==null||!"READY".equals(hostState)||!candidate.worldKey.equals(ready.worldKey)||!candidate.episode.equals(episode)
                ||closed||blocked||feedbackUnavailable||configurationLease!=null||clientMovementOwned||walkRequest!=null){
            throw new IllegalStateException("真实世界或服务端控制权已变化，未执行任务");
        }
        try{
            if(player==null||world==null||field(player,"worldObj","field_70170_p")!=world
                    ||!candidate.playerUuid.equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))
                    ||candidate.dimension!=((Number)field(player,"dimension","field_71093_bK")).intValue()){
                throw new IllegalStateException("真实玩家、世界或维度已改变，未执行任务");
            }
        }catch(ReflectiveOperationException error){throw new IllegalStateException("无法核对真实任务身份",error);}
    }
    private void validateConfiguredStartSnapshot(StationBindings saved){
        Map<String,Object> state=published;
        Object task=state.get("runtime");
        if(closed||blocked||feedbackUnavailable||configurationLease!=null||clientMovementOwned||walkRequest!=null
                ||!"READY".equals(state.get("hostState"))||!saved.episode.equals(publishedEpisode)
                ||!saved.episode.equals(state.get("episode"))||!saved.worldKey.equals(state.get("worldKey"))
                ||!saved.playerUuid.equals(state.get("playerUuid"))||!Integer.valueOf(saved.dimension).equals(state.get("dimension"))){
            throw new IllegalStateException("请先退出配置，等待当前世界身份与控制权就绪");
        }
        if(!Boolean.FALSE.equals(state.get("savedTaskPresent"))||!(task instanceof Map<?,?>)||((Map<?,?>)task).get("taskId")!=null){
            throw new IllegalStateException("已有任务或持久记录，不能新建覆盖；请先核对原任务");
        }
    }
    private void validateConfiguredStartServer(StationBindings saved){
        validateConfiguredStartSnapshot(saved);
        validateConfiguredStartIdentity(saved);
        if(ready.saved!=null||runtime.status().get("taskId")!=null){
            throw new IllegalStateException("服务端已有任务或持久记录，启动未执行");
        }
    }
    private void validateConfiguredStartIdentity(StationBindings saved){
        if(owner!=Thread.currentThread()||ready==null||!"READY".equals(hostState)||ready.saved!=null
                ||!saved.worldKey.equals(ready.worldKey)||!saved.episode.equals(episode)){
            throw new IllegalStateException("服务端身份已变化，启动未执行");
        }
        try{
            if(player==null||world==null||field(player,"worldObj","field_70170_p")!=world
                    ||!saved.playerUuid.equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))
                    ||saved.dimension!=((Number)field(player,"dimension","field_71093_bK")).intValue()){
                throw new IllegalStateException("服务端真实玩家、世界或维度已改变，启动未执行");
            }
        }catch(ReflectiveOperationException error){throw new IllegalStateException("服务端真实身份未能核验，启动未执行",error);}
    }
    /** 仅消费本次显式启动的授权；扫描阻塞、暂停或接管后不在另一次READY上复活。 */
    private void serviceConfiguredStart(){
        ConfiguredStart pending=configuredStartPending;
        if(pending==null){return;}
        Map<String,Object> state=runtime.status();
        if(closed||blocked||feedbackUnavailable||configurationLease!=null||!pending.saved.episode.equals(episode)
                ||!pending.saved.episode.equals(publishedEpisode)||!pending.taskId.equals(state.get("taskId"))
                ||pending.revision!=pending.saved.revision){configuredStartPending=null;return;}
        if(pending.settling&&Boolean.TRUE.equals(state.get("needsNewEpoch"))
                &&(runtime.phase()==TaskRuntime.Phase.COMPLETED||runtime.phase()==TaskRuntime.Phase.PAUSED)){
            configuredStartPending=null;beginEpochArchive(pending.saved,pending.permits,runtime.phase()==TaskRuntime.Phase.COMPLETED);return;
        }
        if (pending.settling) {
            if (runtime.phase()==TaskRuntime.Phase.BLOCKED || runtime.phase()==TaskRuntime.Phase.PAUSED) { configuredStartPending=null; }
            return;
        }
        if(runtime.stockDecisionPending()){return;}
        if(runtime.phase()!=TaskRuntime.Phase.SCANNING&&runtime.phase()!=TaskRuntime.Phase.READY){
            configuredStartPending=null;return;
        }
        if(runtime.phase()!=TaskRuntime.Phase.READY){return;}
        // 先消费再授权：即使后续配方或容量核验失败，也不能重试旧启动许可。
        configuredStartPending=null;
        StationBindings authorized=pending.settlement==null?pending.saved:pending.settlement;
        if(pending.continuation){
            validateAutomaticServer(pending.saved);
            boolean backpack=Boolean.TRUE.equals(state.get("backpackOutput"));
            TaskConfiguration config=backpack?authorized.backpackConfiguration():authorized.hasLogisticsMachines()?authorized.logisticsConfiguration():authorized.executionConfiguration();
            if(backpack){runtime.verifyLogisticsContinuation(authorized.plan,config,authorized.backpackMachineInputs());}
            else if(authorized.hasLogisticsMachines()){runtime.verifyLogisticsContinuation(authorized.plan,config,authorized.logisticsInputs());}
            else{runtime.verifyContinuation(authorized.plan,config);}
        }else{validateConfiguredStartIdentity(pending.saved);}
        if(Boolean.TRUE.equals(runtime.status().get("inventoryLogistics"))){
            runtime.enableAutomaticLogistics(pending.settlement==null?pending.permits:authorized.backpackWorkbenchPermits());
            if (runtime.settlingBeforeReplan()) { pending.settling=true;configuredStartPending=pending; }
        }
        else{runtime.enableAutomaticWorkbenches(pending.permits);}
    }
    private static final class ConfiguredStart {
        final String taskId;final StationBindings saved;final List<TaskRuntime.WorkbenchPermit> permits;final long revision;final boolean continuation;
        boolean settling;
        StationBindings settlement;
        ConfiguredStart(String taskId,StationBindings saved,List<TaskRuntime.WorkbenchPermit> permits,long revision){this(taskId,saved,permits,revision,false);}
        ConfiguredStart(String taskId,StationBindings saved,List<TaskRuntime.WorkbenchPermit> permits,long revision,boolean continuation){
            this.taskId=taskId;this.saved=saved;this.permits=permits;this.revision=revision;this.continuation=continuation;
        }
    }
    /** 菜单冻结任务身份；恢复只重新核对原任务，绝不从配置候选新建或自动加工。 */
    public String enqueueTaskRecovery(Map<String,Object> expected) {
        final Map<String,Object> frozen=freezeRecovery(expected);
        walkLock.lock();try{
            validateRecoverySnapshot(frozen,false);
            return enqueue(new Command((String)frozen.get("episode")){@Override void execute(){
                validateRecoveryServer(frozen,false);
                if("ACTIVE".equals(frozen.get("source"))){runtime.resume(ready.worldKey);}
                else{runtime.restore(ready.saved,ready.worldKey,episode,recoveryMode(ready.saved));}
            }});
        }finally{walkLock.unlock();}
    }
    /** 树内恢复必须核对完整原树和保存的执行子集；不采用摘要目标代替范围。 */
    public String enqueueTaskRecovery(final StationBindings input,Map<String,Object> expected) {
        if(input==null){throw new IllegalArgumentException("请先恢复当前树的已保存配置");}
        final StationBindings candidate=fluidPlan(input.plan)?input.backpackExecutionBindings():input.executionBindings();
        final Map<String,Object> frozen=freezeRecovery(expected);
        walkLock.lock();try{
            validateRecoverySnapshot(frozen,false);validateContinuationIdentity(candidate,frozen);
            return enqueue(new Command((String)frozen.get("episode")){@Override void execute(){
                validateRecoveryServer(frozen,false);validateContinuationIdentity(candidate,frozen);
                verifyTreeTask(candidate,frozen);
                if("ACTIVE".equals(frozen.get("source"))){runtime.resume(ready.worldKey);}
                else{runtime.restore(ready.saved,ready.worldKey,episode,recoveryMode(ready.saved));}
            }});
        }finally{walkLock.unlock();}
    }
    public String enqueueConfiguredPause(final StationBindings input,Map<String,Object> expected){
        if(input==null){throw new IllegalArgumentException("请先恢复当前树的已保存配置");}
        final StationBindings candidate=input;final Map<String,Object> frozen=freezeRecovery(expected);
        walkLock.lock();try{
            validateContinuationIdentity(candidate,frozen);
            if(!"ACTIVE".equals(frozen.get("source"))||!sameTaskIdentity(frozen,castMap(published.get("taskRecovery")))){
                throw new IllegalStateException("当前任务已变化，请重新打开本树任务");
            }
            return enqueue(new Command((String)frozen.get("episode")){@Override void execute(){
                if(!sameTaskIdentity(frozen,recoverySummary(runtime.recoverySummary(),published))){throw new IllegalStateException("暂停前任务已变化，请重新核对");}
                if(owner!=Thread.currentThread()||ready==null||!"READY".equals(hostState)||!candidate.episode.equals(episode)
                        ||closed||blocked||feedbackUnavailable||configurationLease!=null){throw new IllegalStateException("当前控制权或世界已变化，暂停未执行");}
                try{
                    if(player==null||world==null||field(player,"worldObj","field_70170_p")!=world
                            ||!candidate.playerUuid.equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))
                            ||candidate.dimension!=((Number)field(player,"dimension","field_71093_bK")).intValue()){
                        throw new IllegalStateException("真实玩家、世界或维度已改变，暂停未执行");
                    }
                }catch(ReflectiveOperationException error){throw new IllegalStateException("暂停前无法核对真实身份",error);}
                validateContinuationIdentity(candidate,frozen);
                runtime.verifyPlanIdentity(candidate.executionPlan());
                if("COMPLETED".equals(runtime.status().get("phase"))||"COMPLETED".equals(runtime.status().get("sessionState"))){
                    throw new IllegalStateException("本树任务已经完成，无需暂停");
                }
                runtime.pause();
            }});
        }finally{walkLock.unlock();}
    }
    /** 原树暂停不依赖后来损坏或丢失的配置候选；原任务范围仍从已发布WAL冻结。 */
    public String enqueueTreePause(final ExecutionPlan tree,Map<String,Object> expected){
        final Map<String,Object> frozen=freezeRecovery(expected);
        walkLock.lock();try{
            final ExecutionPlan original;
            try{original=TaskControlClient.pausePlan(tree,published.get("taskPlan"));}
            catch(IllegalArgumentException rejected){throw new IllegalStateException(rejected.getMessage(),rejected);}
            if(!"ACTIVE".equals(frozen.get("source"))||!sameTaskIdentity(frozen,castMap(published.get("taskRecovery")))){
                throw new IllegalStateException("当前任务已变化，请重新打开原树");
            }
            return enqueue(new Command((String)frozen.get("episode")){@Override void execute(){
                if(!sameTaskIdentity(frozen,recoverySummary(runtime.recoverySummary(),published))||owner!=Thread.currentThread()
                        ||ready==null||!"READY".equals(hostState)||!frozen.get("worldKey").equals(ready.worldKey)
                        ||!frozen.get("episode").equals(episode)||closed||blocked||feedbackUnavailable||configurationLease!=null){
                    throw new IllegalStateException("暂停前任务或控制权已变化，未执行");
                }
                try{
                    if(player==null||world==null||field(player,"worldObj","field_70170_p")!=world
                            ||!frozen.get("playerUuid").equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))
                            ||((Number)frozen.get("dimension")).intValue()!=((Number)field(player,"dimension","field_71093_bK")).intValue()){
                        throw new IllegalStateException("真实玩家、世界或维度已改变，暂停未执行");
                    }
                }catch(ReflectiveOperationException error){throw new IllegalStateException("暂停前无法核对真实身份",error);}
                runtime.verifyPlanIdentity(original);
                if(runtime.phase()==TaskRuntime.Phase.COMPLETED||"COMPLETED".equals(runtime.status().get("sessionState"))){throw new IllegalStateException("原任务已完成，无需暂停");}
                runtime.pause();
            }});
        }finally{walkLock.unlock();}
    }
    private static boolean sameTaskIdentity(Map<String,Object> expected,Map<String,Object> current){
        if(current==null||!"ACTIVE".equals(current.get("source"))){return false;}
        for(String key:new String[]{"taskId","worldKey","episode","playerUuid","dimension"}){
            if(!java.util.Objects.equals(expected.get(key),current.get(key))){return false;}
        }
        return true;
    }
    private void verifyTreeTask(StationBindings candidate,Map<String,Object> frozen){
        if("PERSISTED".equals(frozen.get("source"))){
            TaskSession original=ready.saved.restore(ready.worldKey);
            if(!original.plan.sameTreeAndScope(candidate.plan)){
                throw new IllegalStateException("当前树或配置执行范围与持久任务不同；请打开原树并恢复原配置");
            }
        }else{runtime.verifyPlanIdentity(candidate.plan);}
    }

    /** 新扫描READY之后仍需另一次显式许可；候选只提供匹配布局，不能替换原任务。 */
    public String enqueueConfiguredContinuation(final StationBindings input,Map<String,Object> expected) {
        if(input==null){throw new IllegalArgumentException("请先从NEI恢复与原任务匹配的已保存配置");}
        final boolean fluid=fluidPlan(input.plan);
        final StationBindings candidate=fluid?input.backpackExecutionBindings():input.executionBindings();
        final boolean logistics=candidate.hasLogisticsMachines();
        final TaskConfiguration config=fluid?candidate.backpackConfiguration():logistics?candidate.logisticsConfiguration():candidate.executionConfiguration();
        final List<TaskRuntime.WorkbenchPermit> permits=candidate.hasMixedRoutes()?candidate.mixedWorkbenchPermits()
                :logistics?Collections.<TaskRuntime.WorkbenchPermit>emptyList():candidate.workbenchPermits();
        final Map<String,Object> frozen=freezeRecovery(expected);
        walkLock.lock();try{
            validateRecoverySnapshot(frozen,true);validateContinuationIdentity(candidate,frozen);
            return enqueue(new Command((String)frozen.get("episode")){@Override void execute(){
                validateRecoveryServer(frozen,true);validateContinuationIdentity(candidate,frozen);
                if(logistics){runtime.verifyLogisticsContinuation(candidate.plan,config,fluid?candidate.backpackMachineInputs():candidate.logisticsInputs());runtime.enableAutomaticLogistics(permits);}
                else{runtime.verifyContinuation(candidate.plan,config);runtime.enableAutomaticWorkbenches(permits);}
            }});
        }finally{walkLock.unlock();}
    }
    private void validateContinuationIdentity(StationBindings candidate,Map<String,Object> expected){
        if(!candidate.worldKey.equals(expected.get("worldKey"))||!candidate.episode.equals(expected.get("episode"))
                ||!candidate.playerUuid.equals(expected.get("playerUuid"))||candidate.dimension!=((Number)expected.get("dimension")).intValue()){
            throw new IllegalStateException("候选配置不属于当前真实玩家、世界或代次");
        }
    }
    private void validateRecoverySnapshot(Map<String,Object> expected,boolean continuation){
        Object current=published.get("taskRecovery");
        if(closed||blocked||feedbackUnavailable||configurationLease!=null||clientMovementOwned||walkRequest!=null
                ||!"READY".equals(published.get("hostState"))||!expected.get("episode").equals(publishedEpisode)
                ||!(current instanceof Map<?,?>)||!expected.equals(freezeRecovery(castMap(current)))){
            throw new IllegalStateException("任务或控制权已变化，请关闭菜单后重新核对");
        }
        validateRecoveryPhase(expected,continuation);
    }
    private void validateRecoveryServer(Map<String,Object> expected,boolean continuation){
        validateRecoverySnapshot(expected,continuation);
        if(owner!=Thread.currentThread()||ready==null||!"READY".equals(hostState)||!expected.get("episode").equals(episode)){
            throw new IllegalStateException("服务端真实世界身份未就绪");
        }
        try{
            if(player==null||world==null||field(player,"worldObj","field_70170_p")!=world
                    ||!expected.get("playerUuid").equals(String.valueOf(call(player,"getUniqueID","func_110124_au")))
                    ||((Number)expected.get("dimension")).intValue()!=((Number)field(player,"dimension","field_71093_bK")).intValue()){
                throw new IllegalStateException("真实玩家、世界或维度已改变，原任务未恢复");
            }
        }catch(ReflectiveOperationException error){throw new IllegalStateException("无法核对恢复任务的真实身份",error);}
        if(!expected.equals(recoverySummary(runtime.recoverySummary(),published))){
            throw new IllegalStateException("服务端任务来源、代次或状态已变化，请重新打开菜单");
        }
        if("PERSISTED".equals(expected.get("source"))){
            // 文件只携带配置，不提供新鲜观察；恢复前仍拒绝其他玩家或维度的端点。
            for(TaskConfiguration.Endpoint endpoint:ready.saved.configuration.endpoints()){
                if(!ready.worldKey.equals(endpoint.worldKey)||endpoint.dimension!=((Number)expected.get("dimension")).intValue()
                        ||endpoint.location==TaskConfiguration.Location.PLAYER&&!expected.get("playerUuid").equals(endpoint.playerUuid)){
                    throw new IllegalStateException("持久任务配置不属于当前玩家、世界或维度");
                }
            }
        }
    }
    private static void validateRecoveryPhase(Map<String,Object> expected,boolean continuation){
        if("COMPLETED".equals(expected.get("sessionState"))){throw new IllegalStateException("原任务已完成，无需恢复或继续执行");}
        if(continuation){
            if(!"ACTIVE".equals(expected.get("source"))||!"READY".equals(expected.get("phase"))){
                throw new IllegalStateException("请先恢复并完成新鲜扫描，再显式继续自动执行");
            }
        }else if(!"PERSISTED".equals(expected.get("source"))
                &&!("ACTIVE".equals(expected.get("source"))&&"PAUSED".equals(expected.get("phase"))&&"PAUSED".equals(expected.get("sessionState")))){
            throw new IllegalStateException("仅可恢复持久任务或重新核对已暂停任务");
        }
    }
    private Map<String,Object> recoverySummary(Map<String,Object> active,Map<String,Object> context){
        Map<String,Object> summary;
        if(active.get("taskId")!=null){summary=new LinkedHashMap<String,Object>(active);summary.put("source","ACTIVE");}
        else{
            TaskRuntimeStore.Envelope saved=ready==null?null:ready.saved;
            if(saved==null){return Collections.emptyMap();}
            if(saved!=recoveryCachedEnvelope){recoveryCachedSummary=persistedRecoverySummary(saved);persistedPlanCache=saved.restore(saved.configuration.worldKey).plan;recoveryCachedEnvelope=saved;}
            summary=new LinkedHashMap<String,Object>(recoveryCachedSummary);
        }
        for(String field:new String[]{"episode","worldKey","playerUuid","dimension"}){summary.put(field,context.get(field));}
        if(summary.get("episode")==null||summary.get("worldKey")==null||summary.get("playerUuid")==null||summary.get("dimension")==null){return Collections.emptyMap();}
        return freezeRecovery(summary);
    }
    private static Map<String,Object> persistedRecoverySummary(TaskRuntimeStore.Envelope saved){
        Map<String,Object> session=saved.session;
        org.betterautosteve.task.TaskSession restored=saved.restore(saved.configuration.worldKey);
        ExecutionPlan plan=restored.plan;
        int step=((Number)session.get("stepIndex")).intValue();
        int index=Math.min(step,plan.steps.size()-1);
        ExecutionPlan.Node node=plan.steps.get(index).node;
        long target=node.target,yield=node.outputPerRun;
        Map<String,Object> summary=new LinkedHashMap<String,Object>();summary.put("source","PERSISTED");
        for(String field:new String[]{"taskId","generation","stepIndex","confirmedRuns"}){summary.put(field,session.get(field));}
        summary.put("snapshotId",plan.snapshotId);summary.put("bindingRevision",saved.configuration.bindingRevision);
        long totalRuns=session.containsKey("initialFluidCredit")?restored.runsFor(index):target/yield+(target%yield==0?0:1);
        // 完成时会话游标已越过末步；显示末步真实目标，不用重置后的0冒充任务进度。
        if(step==plan.steps.size()){summary.put("confirmedRuns",totalRuns);}
        summary.put("totalRuns",totalRuns);summary.put("target",target);summary.put("output",node.output);
        summary.put("phase","PERSISTED");summary.put("sessionState",session.get("state"));
        return Collections.unmodifiableMap(summary);
    }
    private static ExecutionPlan.Mode recoveryMode(TaskRuntimeStore.Envelope saved){
        List<?> batches=(List<?>)saved.session.get("batches");
        return batches.isEmpty()?ExecutionPlan.Mode.ONE_RECIPE:ExecutionPlan.Mode.valueOf((String)castMap(batches.get(batches.size()-1)).get("mode"));
    }
    @SuppressWarnings("unchecked") private static Map<String,Object> castMap(Object value){return (Map<String,Object>)value;}
    private static Map<String,Object> freezeRecovery(Map<String,Object> source){
        if(source==null||source.isEmpty()||source.size()!=16){throw new IllegalStateException("缺少明确任务摘要，请重新打开任务控制");}
        Map<String,Object> copied=new LinkedHashMap<String,Object>();
        for(String key:new String[]{"source","taskId","generation","snapshotId","bindingRevision","stepIndex","confirmedRuns","totalRuns","target","output","phase","sessionState","episode","worldKey","playerUuid","dimension"}){
            Object value=source.get(key);
            if(value instanceof Byte||value instanceof Short||value instanceof Integer||value instanceof Long){value=((Number)value).longValue();}
            else if(!(value instanceof String)||((String)value).length()>65536){throw new IllegalStateException("任务摘要字段缺失或类型无效："+key);}
            copied.put(key,value);
        }
        return Collections.unmodifiableMap(copied);
    }
    public String enqueueStart(final ExecutionPlan plan,final TaskConfiguration config,final String taskId,final ExecutionPlan.Mode mode) {
        if (plan == null || config == null || taskId == null || mode == null) { throw new IllegalArgumentException("启动命令缺少冻结计划/配置"); }
        plan.requireDispatchable();
        if (Boolean.TRUE.equals(published.get("savedTaskPresent"))) { throw new IllegalStateException("已有持久任务，必须先恢复核对"); }
        return enqueue(new Command(publishedEpisode) { @Override void execute() {
            if (ready.saved != null) { throw new IllegalStateException("已有持久任务，禁止覆盖旧记录"); }
            if (!ready.worldKey.equals(config.worldKey)) { throw new IllegalStateException("配置不属于当前存档"); }
            runtime.start(plan,config,taskId,episode,mode);
        }});
    }
    public String enqueueTransfer(final TaskSession.Kind kind,final String item,final long count,
            final TaskConfiguration.Endpoint source,final TaskConfiguration.Endpoint target) {
        return enqueue(new Command(publishedEpisode) { @Override void execute() {
            ensureReady();
            runtime.transfer(kind,item,count,source,target);
        }});
    }
    public String enqueuePause() { return enqueuePause(publishedEpisode); }
    String enqueuePause(String expectedEpisode) {
        return enqueuePause(expectedEpisode,serialSupplyRunId);
    }
    String enqueuePause(String expectedEpisode,Object runId) {
        if(expectedEpisode==null||!expectedEpisode.equals(publishedEpisode)){return null;}
        Command stop=new Command(expectedEpisode) {
            @Override boolean currentRun(){return java.util.Objects.equals(runId,serialSupplyRunId);}
            @Override void execute() { if(currentRun()){pauseSerialRoute();runtime.pause();} }
        };
        if(walkLock.tryLock()){
            try{
                if(!stop.currentRun()){return null;}
                String accepted=enqueue(stop,true);
                if(accepted!=null){clientInputRevoked.set(true);}
                return accepted;
            }finally{walkLock.unlock();}
        }
        // 忙碌事务期间只发布纯停止命令；服务端下一动作前受理，客户端Esc不等锁。
        synchronized(serialInputSignal){
            if(closed||blocked||feedbackUnavailable||!stop.currentRun()||!stopRequest.compareAndSet(null,stop)){return null;}
            clientInputRevoked.set(true);
            return stop.id;
        }
    }
    private boolean serviceStopRequest(){
        Command stop=stopRequest.getAndSet(null);
        if(stop==null){return false;}
        if(!java.util.Objects.equals(stop.expectedEpisode,episode)||!stop.currentRun()){
            return false;
        }
        configuredStartPending=null;epochArchive=null;
        Command stale=commands.getAndSet(null);
        cancelledCommandId=stale==null?completedCommandId:stale.id;
        if(stale!=null){completedCommandId=stale.id;commandError="停止请求已取消尚未执行的旧命令";}
        stop.execute();commandError="";
        completedCommandId=stop.id;
        return true;
    }
    private boolean stopRequestedFor(String runningEpisode){
        Command stop=stopRequest.get();return stop!=null&&stop.currentRun()&&java.util.Objects.equals(stop.expectedEpisode,runningEpisode);
    }
    public String enqueueFinishBatch() {
        return enqueue(new Command(publishedEpisode) { @Override void execute() { runtime.finishBatch(); }});
    }
    public String enqueueAutomaticCompletion() {
        return enqueue(new Command(publishedEpisode) { @Override void execute() { runtime.enableAutomaticCompletion(); }});
    }
    public String enqueueAutomaticWorkbench(final List<WorkbenchSelection> choices,final TaskConfiguration.Endpoint station) {
        final List<WorkbenchSelection> frozen=Collections.unmodifiableList(new java.util.ArrayList<WorkbenchSelection>(choices));
        return enqueue(new Command(publishedEpisode) { @Override void execute() {
            Object index=runtime.status().get("stepIndex");
            // 客户端只冻结真实树候选；服务端唯一Runtime核对路线并拥有全部自动动作。
            if (!(index instanceof Integer) || (Integer)index<0 || (Integer)index>=frozen.size()) { throw new IllegalStateException("没有当前步骤摆格"); }
            WorkbenchSelection choice=frozen.get((Integer)index);
            runtime.enableAutomaticWorkbench(choice.recipeKey,choice.output,choice.target,choice.outputPerRun,choice.inputsPerRun,choice.grid,station);
        }});
    }
    public String enqueueCraft(final List<WorkbenchSelection> choices,final TaskConfiguration.Endpoint station) {
        final List<WorkbenchSelection> frozen=Collections.unmodifiableList(new java.util.ArrayList<WorkbenchSelection>(choices));
        return enqueue(new Command(publishedEpisode) { @Override void execute() {
            Object index=runtime.status().get("stepIndex");
            // frozen列表沿NEI当前执行计划的依赖顺序，Runtime仍逐字段核对原冻结计划。
            if(!(index instanceof Integer) || (Integer)index<0 || (Integer)index>=frozen.size()){throw new IllegalStateException("没有当前步骤摆格");}
            WorkbenchSelection choice=frozen.get((Integer)index);
            runtime.craft(choice.recipeKey,choice.output,choice.target,choice.outputPerRun,choice.inputsPerRun,choice.grid,station);
        }});
    }
    public String enqueueResume() { return enqueue(new Command(publishedEpisode) { @Override void execute() { runtime.resume(ready.worldKey); }}); }
    public String enqueueRestore(final ExecutionPlan.Mode mode) {
        if (mode == null) { throw new IllegalArgumentException("恢复缺少批次模式"); }
        return enqueue(new Command(publishedEpisode) { @Override void execute() {
            if (ready.saved == null) { throw new IllegalStateException("当前世界没有运行存档"); }
            runtime.restore(ready.saved,ready.worldKey,episode,mode);
        }});
    }
    private String enqueue(Command command) {
        return enqueue(command,false);
    }
    private String enqueue(Command command,boolean pause) {
        return enqueue(command,pause,false);
    }
    private String enqueue(Command command,boolean pause,boolean serial) {
        walkLock.lock();try{
            if(!serial&&!pause&&hasRemoteContext()){return null;}
            if(!serial&&!pause&&ready!=null&&retiredContext!=null&&retiredContext.files!=null&&retiredContext.files.save.equals(ready.save)&&retiredContext.files.worldKey.equals(ready.worldKey)){
                commandError="此世界保留未获完整持久确认的旧任务；配置可用，执行需先核对原动作，不能重发";return null;
            }
            if(!serial&&!pause&&ready!=null&&!ready.legacyLoadError.isEmpty()){
                commandError=ready.legacyLoadError;return null;
            }
            if(!serial&&!pause&&serialMode){commandError="请从当前合成树开始新的操作路线";return null;}
            if (closed || blocked || feedbackUnavailable || configurationLease != null || command.expectedEpisode == null
                    || !pause&&!serial&&serialOwnsTask()
                    || treeClose!=null || !pause&&!serial&&epochArchive!=null || !commands.compareAndSet(null,command)) { return null; }
            configuredStartPending=null;
            if(pause){epochArchive=null;}
            return command.id;
        }finally{walkLock.unlock();}
    }
    private void serviceCommand(){
        Command command=commands.getAndSet(null);
        if(command!=null){
            commandError="";
            try{if(!episode.equals(command.expectedEpisode)){throw new IllegalStateException("命令世界代次改变");}command.execute();}
            catch(Exception|LinkageError error){commandError=message(error);}completedCommandId=command.id;
        }
    }
    @SubscribeEvent public void serverTick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END||closed){return;}
        try{
            Object currentServer=staticCall("net.minecraft.server.MinecraftServer","getServer","func_71276_C");
            if(server!=null&&server!=currentServer){
                // 旧线程最后一次END不能替新server认领owner；新server的END再核已停旧实例。
                if(currentServer!=null&&owner==Thread.currentThread()){invalidate();publish(player);return;}
                if(!resetStoppedWorld(currentServer)){
                    if(owner==Thread.currentThread()){invalidate();publish(player);}
                    else{walkLock.lock();try{revokeContextAuthority("等待旧服务端与文件结束；旧命令已取消");blocked=true;contextRecovery=true;hostState="CONTEXT_RECOVERY";hostError="等待旧服务端停止、自动输入释放及文件确认；不继承旧执行许可";}finally{walkLock.unlock();}publish(null);}
                    return;
                }
            }
            if(currentServer==null){if(owner==Thread.currentThread()){invalidate();publish(player);}else{publish(null);}return;}
            if(owner==null){owner=Thread.currentThread();runtime=createRuntime();}
            if(owner!=Thread.currentThread()){hostState="CONTEXT_RECOVERY";hostError="等待原服务端结束和文件确认；任务不会自动继续";return;}
            if(Boolean.TRUE.equals(call(currentServer,"isServerStopped","func_71241_aa"))){invalidate();publish(player);return;}
            Object manager=call(currentServer,"getConfigurationManager","func_71203_ab");
            List<?> players=(List<?>)field(manager,"playerEntityList","field_72404_b");
            if(players.size()!=1){invalidate();publish(player);return;}
            Object currentPlayer=players.get(0),currentWorld=field(currentPlayer,"worldObj","field_70170_p");
            if(server==null){
                server=currentServer;player=currentPlayer;world=currentWorld;episode=UUID.randomUUID().toString();
                hostState="LOADING_IDENTITY";submitWorldLoad(currentWorld);
            }else if(server!=currentServer||player!=currentPlayer||world!=currentWorld){
                if(replaceLiveContext(currentServer,currentPlayer,currentWorld)){publish(player);return;}
                publish(player);return;
            }
            if(replacementPlayer!=null){
                if(loading!=null&&!loading.isDone()){publish(player);return;}
                loading=null;replacementPlayer=null;replacementWorld=null;
            }
            if(loading!=null&&loading.isDone()){
                WorldFiles loaded=loading.get();loading=null;
                if(ready!=null&&(!ready.worldKey.equals(loaded.worldKey)||!ready.save.equals(loaded.save)
                        ||!serialMode&&!sameSaved(ready.saved,loaded.saved))){throw new IOException("恢复时原WAL或世界身份已变化；原内存任务保留待核对");}
                adapter=new NearbyInventoryAdapter(player,loaded.worldKey);workbench=new WorkbenchAdapter(player,loaded.worldKey);
                ready=loaded;contextReloadRequired=false;
                if(!contextRecovery){hostState="READY";hostError="";publishedEpisode=episode;blocked=false;}
            }
            if(feedbackUnavailable&&!contextRecovery){suspendContext("状态面板不可用；等待实际绘制成功，任务保持暂停",false);}
            if(contextRecovery){
                // 先收既有文件Future；此服务不访问库存，也不会从WRITE_PENDING派发动作。
                if(!serialMode&&!runtime.serviceContextRecovery()){hostError="等待原动作文件确认；任务保持暂停，不重发";publish(player);return;}
                replacementDurable=serialMode||runtime.contextDurableForReplacement(ready==null?null:ready.saved);
                if(contextReloadRequired){
                    if(loading==null&&++contextRetryTicks>=40&&files.getActiveCount()==0&&files.getQueue().isEmpty()){
                        contextRetryTicks=0;submitWorldLoad(currentWorld);
                    }
                    publish(player);return;
                }
                if(!recoverLiveContext(currentServer,currentPlayer,currentWorld)){publish(player);return;}
                // 本tick仅恢复配置与按钮；即使无任务，也不消费故障前的执行命令。
                publish(player);return;
            }
            if(ready==null||!"READY".equals(hostState)){publish(player);return;}
            if(serverObservationSequence==Long.MAX_VALUE){runtime.machineObservationGap("真实服务端END序号耗尽");fail("机器观察序号耗尽");publish(player);return;}
            serverObservationSequence++;
            walkLock.lock();try{
                if(serviceStopRequest()){publish(player);return;}
                if(catalystTransfer!=null&&!serialOwnsTask()){stopCatalystWindow();}
                if(!serialMode&&runtime.machineObservationActive()){
                    long worldTick=((Number)call(world,"getTotalWorldTime","func_82737_E")).longValue();
                    runtime.observeMachine(serverObservationSequence,worldTick,System.nanoTime());
                }
                if(serviceTreeContainerClose()){publish(player);return;}
                String doorScope=doorScope(configurationLease!=null);
                if(walkingDoors.pending(doorScope)&&defaultContainerReady()){
                    walkingDoors.serverTick(doorScope,player);
                }
                if(configurationLease!=null){serviceSerialRoute();}
                if(!serviceConfiguration()){
                    if(serviceStopRequest()){publish(player);return;}
                    serviceCommand();
                    if(serviceStopRequest()){publish(player);return;}
                    pollBindingRefresh();
                    if(serialOwnsTask()){serviceSerialRoute();}
                    else if(!serialMode){runtime.tick();serviceEpochArchive();serviceConfiguredStart();}
                    else if(!supplyTerminal.isEmpty()){serviceSupplyRequest();}
                }
            }finally{walkLock.unlock();}
            publish(player);
        }catch(Exception|LinkageError error){fail(message(error));}
    }
    private void submitWorldLoad(Object currentWorld)throws ReflectiveOperationException,IOException {
        Object handler=call(currentWorld,"getSaveHandler","func_72860_G"),directory=call(handler,"getWorldDirectory","func_75765_b");
        if(!(directory instanceof File)){throw new IOException("服务端未返回真实存档目录");}
        loading=files.submit(new LoadWorld(((File)directory).toPath(),instance));
    }
    private static boolean sameSaved(TaskRuntimeStore.Envelope left,TaskRuntimeStore.Envelope right){return left==null?right==null:right!=null&&left.toData().equals(right.toData());}
    /** 同一live实体恢复只恢复入口；运行器始终保留原任务/未知动作并停在暂停态。 */
    private boolean recoverLiveContext(Object currentServer,Object currentPlayer,Object currentWorld){
        if(!contextRecovery||contextReloadRequired||owner!=Thread.currentThread()||currentServer!=server||currentPlayer!=player||currentWorld!=world
                ||ready==null||feedbackUnavailable||clientMovementOwned||walkRequest!=null){return false;}
        if(nativeWindow!=null){serviceNativeConfigurationWindow();if(nativeWindow!=null){hostError="等待原独占配置窗口安全关闭；不关闭外来窗口";return false;}}
        if(!defaultContainerReady()){hostError="请先关闭其它容器、放回光标物品并结束拖拽；状态修正后自动恢复配置入口，任务保持暂停";return false;}
        if(!serialMode&&!runtime.serviceContextRecovery()){hostError="等待原动作文件确认；不扫描、不重发，完成后自动恢复配置入口";return false;}
        walkLock.lock();try{blocked=false;contextRecovery=false;hostState="READY";hostError="";commandError="";publishedEpisode=episode;}finally{walkLock.unlock();}
        return true;
    }
    /** 同UUID重生/维度切换可从原WAL建立新上下文；未持久事实仍留在原运行器，不丢弃。 */
    private boolean replaceLiveContext(Object currentServer,Object currentPlayer,Object currentWorld)throws Exception {
        if(currentServer!=server||owner!=Thread.currentThread()||currentPlayer==null||currentWorld==null||ready==null){invalidate();return false;}
        if(!String.valueOf(call(player,"getUniqueID","func_110124_au")).equals(String.valueOf(call(currentPlayer,"getUniqueID","func_110124_au")))
                ||field(currentPlayer,"worldObj","field_70170_p")!=currentWorld){invalidate();hostError="当前玩家身份不同；原任务保留，等待原玩家，不继承执行许可";return false;}
        if(!contextRecovery){suspendContext("玩家实体或维度已变化；正在保留原任务并核验当前世界",false);}
        if(!serialMode&&!runtime.serviceContextRecovery()||clientMovementOwned||feedbackUnavailable){hostError="等待原动作文件、输入释放和反馈确认；不重发、不丢原任务";return false;}
        if(contextReloadRequired){if(++contextRetryTicks<40){return false;}contextRetryTicks=0;contextReloadRequired=false;replacementPlayer=null;replacementWorld=null;}
        if(!serialMode&&!runtime.contextDurableForReplacement(ready.saved)){hostError="原动作尚无完整持久确认；保留内存任务和未知状态，不能切换执行上下文";return false;}
        if(replacementPlayer!=currentPlayer||replacementWorld!=currentWorld){
            if(loading!=null&&!loading.isDone()){hostError="等待先前世界文件核验结束";return false;}
            if(files.getActiveCount()!=0||!files.getQueue().isEmpty()){hostError="等待原世界文件任务结束";return false;}
            replacementPlayer=currentPlayer;replacementWorld=currentWorld;loading=null;submitWorldLoad(currentWorld);return false;
        }
        if(loading==null||!loading.isDone()){return false;}
        WorldFiles loaded=loading.get();loading=null;
        if(!ready.save.equals(loaded.save)||!ready.worldKey.equals(loaded.worldKey)||!serialMode&&!sameSaved(ready.saved,loaded.saved)){
            replacementPlayer=null;replacementWorld=null;throw new IOException("当前世界路径或原WAL与已确认记录不符；未替换原内存任务");
        }
        NearbyInventoryAdapter nextAdapter=new NearbyInventoryAdapter(currentPlayer,loaded.worldKey);WorkbenchAdapter nextWorkbench=new WorkbenchAdapter(currentPlayer,loaded.worldKey);
        installReplacementContext(currentPlayer,currentWorld,loaded,nextAdapter,nextWorkbench);return true;
    }
    private void installReplacementContext(Object currentPlayer,Object currentWorld,WorldFiles loaded,NearbyInventoryAdapter nextAdapter,WorkbenchAdapter nextWorkbench){
        if(owner!=Thread.currentThread()||!contextRecovery||feedbackUnavailable||clientMovementOwned||files.getActiveCount()!=0||!files.getQueue().isEmpty()
                ||!serialMode&&!runtime.contextDurableForReplacement(ready.saved)||replacementPlayer!=currentPlayer||replacementWorld!=currentWorld
                ||nextAdapter==null||nextWorkbench==null||!ready.save.equals(loaded.save)||!ready.worldKey.equals(loaded.worldKey)||!serialMode&&!sameSaved(ready.saved,loaded.saved)){
            throw new IllegalStateException("新玩家世界或文件复核结果已变化；未替换原任务");
        }
        walkLock.lock();try{
            revokeContextAuthority("玩家上下文已更新；旧命令已取消");
            // 原生玩家替换已结束旧实体容器生命周期；不在新实体上关闭旧窗口。
            nativeWindow=null;nativeWindowPending=null;nativeWindowTicket=null;nativeWindowClosing=false;nativeWindowFailure="";
            if(!serialMode){runtime=createRuntime();}
            player=currentPlayer;world=currentWorld;ready=loaded;adapter=nextAdapter;workbench=nextWorkbench;
            serialRun=null;serialPort=null;serialInputEpisode=null;serialFailure="";
            clearSupplyState();clearBindingReview();
            episode=UUID.randomUUID().toString();publishedEpisode=episode;workspaceOrigin=null;passiveFurnace=null;furnaceFeed=null;logisticsInventory=null;fluidTransfer=null;
            recoveryCachedEnvelope=null;recoveryCachedSummary=Collections.emptyMap();recoveryPlanCache=null;persistedPlanCache=null;recoveryPlanData=Collections.emptyMap();
            replacementPlayer=null;replacementWorld=null;contextRecovery=false;contextReloadRequired=false;blocked=false;hostState="READY";hostError="";commandError="";
        }finally{walkLock.unlock();}
    }
    /** 新线程只可废弃已停止世界的引用；纯文件任务未排空前绝不丢弃原运行器。 */
    private boolean resetStoppedWorld(Object nextServer){
        if(server==null||server==nextServer||clientMovementOwned||files.getActiveCount()!=0||!files.getQueue().isEmpty()){return false;}
        try{if(!Boolean.TRUE.equals(call(server,"isServerStopped","func_71241_aa"))){return false;}}
        catch(ReflectiveOperationException|RuntimeException error){hostError="旧服务端停止状态无法确认；保留原任务引用";return false;}
        walkLock.lock();try{
            if(!serialMode&&!replacementDurable&&runtime!=null){
                Map<?,?> previous=published.get("runtime") instanceof Map<?,?>?(Map<?,?>)published.get("runtime"):Collections.emptyMap();
                if(runtimeTaskPresent){
                    if(retiredContext!=null){hostError="已有未持久旧任务保留；不能覆盖另一份未确认内存记录";return false;}
                    Map<String,Object> summary=new LinkedHashMap<String,Object>();for(Map.Entry<?,?> entry:previous.entrySet()){if(entry.getKey() instanceof String){summary.put((String)entry.getKey(),entry.getValue());}}
                    retiredContext=new RetiredContext(runtime,ready,Collections.unmodifiableMap(summary));
                }
            }
            revokeContextAuthority("旧世界已结束；旧命令已取消，等待新世界身份");
            // 已停服务端负责自己的原生容器关闭；不得在新owner线程调用旧世界窗口对象。
            nativeWindow=null;nativeWindowPending=null;nativeWindowTicket=null;nativeWindowClosing=false;nativeWindowFailure="";
            server=null;player=null;world=null;owner=null;runtime=null;ready=null;loading=null;episode=null;publishedEpisode=null;
            serialRun=null;serialPort=null;serialMode=false;serialInputEpisode=null;serialFailure="";
            clearSupplyState();clearBindingReview();
            adapter=null;workbench=null;passiveFurnace=null;furnaceFeed=null;logisticsInventory=null;fluidTransfer=null;
            workspaceOrigin=null;walkFeedback=null;clientWalkId=null;navigator=null;serverObservationSequence=0;
            recoveryCachedEnvelope=null;recoveryCachedSummary=Collections.emptyMap();recoveryPlanCache=null;persistedPlanCache=null;recoveryPlanData=Collections.emptyMap();
            replacementDurable=false;runtimeTaskPresent=false;replacementPlayer=null;replacementWorld=null;blocked=false;contextRecovery=false;contextReloadRequired=false;contextRetryTicks=0;hostState="WAITING_WORLD";hostError="";
            published=Collections.emptyMap();
            publishedSupplyUi=null;
        }finally{walkLock.unlock();}return true;
    }
    private void ensureReady() {
        if (Thread.currentThread() != owner || ready == null || adapter == null || !"READY".equals(hostState)) {
            throw new IllegalStateException("真实存档身份/服务端线程尚未就绪");
        }
    }
    private void revokeContextAuthority(String reason){
        clientInputRevoked.set(true);
        Command stopped=stopRequest.getAndSet(null);if(stopped!=null){completedCommandId=stopped.id;commandError=reason;}
        serialInputSignal.set(null);serialInputRevoked.set(null);
        if(treeClose!=null){treeCloseStatus=treeCloseData(treeClose,"REJECTED",reason);}treeClose=null;
        configurationLease=null;configurationAcknowledged=null;configuredStartPending=null;epochArchive=null;clearConfigurationRead();
        walkingDoors.reset();walkRequest=null;
        nativeWindowPending=null;nativeWindowClosing=true;
        Command stale=commands.getAndSet(null);if(stale!=null){completedCommandId=stale.id;commandError=reason;}
    }
    private void suspendContext(String error,boolean reload){
        boolean first;
        walkLock.lock();try{first=!contextRecovery;revokeContextAuthority(error);blocked=true;contextRecovery=true;contextReloadRequired|=reload;hostError=error;
            hostState=feedbackUnavailable?"FEEDBACK_UNAVAILABLE":"CONTEXT_RECOVERY";}finally{walkLock.unlock();}
        if(first&&owner==Thread.currentThread()&&runtime!=null){pauseSerialRoute();if(!serialMode){runtime.suspendForContextRecovery();}runtimeTaskPresent=runtime.status().get("taskId")!=null;}
    }
    private void invalidate(){
        suspendContext(server==null?"等待玩家世界就绪":"玩家或世界暂不可用；原处恢复后配置入口自动可用，任务保持暂停",false);
        // 保留episode供状态面板绘制成功回报；blocked门仍拒绝全部动作与旧租约。
        if(owner==Thread.currentThread()&&runtime!=null){if(!serialMode){runtime.serviceContextRecovery();}replacementDurable=serialMode||runtime.contextDurableForReplacement(ready==null?null:ready.saved);}
        if(server==null){hostState="WAITING_WORLD";blocked=false;contextRecovery=false;}
    }
    private void fail(String error){
        if(owner!=null&&owner!=Thread.currentThread()){hostState="CONTEXT_RECOVERY";hostError=error;return;}
        suspendContext(error+"；等待真实身份与文件重新核验，任务不自动继续",true);
        replacementPlayer=null;replacementWorld=null;
        if(loading!=null&&loading.isDone()){loading=null;}
        publish(player);
    }
    private void publish(Object currentPlayer) {
        Map<String,Object> runtimeState=owner==Thread.currentThread()&&runtime!=null?runtime.status():Collections.<String,Object>emptyMap();
        if(owner==Thread.currentThread()&&runtime!=null){runtimeTaskPresent=runtimeState.get("taskId")!=null;}
        Map<String,Object> state = new LinkedHashMap<String,Object>();
        state.put("hostState",hostState); state.put("hostError",hostError);
        state.put("worldKey",ready == null ? null : ready.worldKey); state.put("episode",publishedEpisode);
        state.put("completedCommandId",completedCommandId); state.put("commandError",commandError);state.put("cancelledCommandId",cancelledCommandId);
        state.put("savedTaskPresent",ready != null && ready.saved != null);
        state.put("serialRouteRunning",serialOwnsTask());
        state.put("remote",remoteSession()||remoteRun!=null);
        state.put("serialRouteNeedsReview",ready!=null&&ready.serialNeedsReview);
        state.put("serialRouteReviews",ready==null?Collections.emptyList():ready.serialReviews);
        if(chain!=null){chain.publish(state);}
        else if(supplyRequest!=null){state.put("serialSupply",supplyRequest.view(supplyRequest.phase,""));}
        else if(!supplyTerminal.isEmpty()){state.put("serialSupply",supplyTerminal);}
        if(serialSupplyRunId!=null){state.put("serialSupplyRunId",serialSupplyRunId);}
        if(remoteRun!=null||serialRun!=null){
            Map<String,Object> report;
            if(remoteRun!=null){report=new LinkedHashMap<>(supplyFailure.isEmpty()?remoteRun.status():supplyFailure);}
            else{
            SupplyFrame frame=supplyFrames.peek();
            report=new LinkedHashMap<>(supplyFailure.isEmpty()?(frame==null?serialRun:frame.run).status():supplyFailure);
            if(parallel!=null&&!parallel.servicingOwner){report=new LinkedHashMap<>(parallel.currentRun().status());}
            SerialRouteWorldPort reporting=parallel!=null&&!parallel.servicingOwner?parallel.currentPort():frame==null?serialPort:frame.port;
            if(supplyFailure.isEmpty()&&Boolean.TRUE.equals(report.get("running"))&&reporting!=null
                    &&reporting.guard!=null&&reporting.guard.waiting()){
                report.put("reason",reporting.guard.reason());report.put("waiting",true);
            }
            if(supplyFailure.isEmpty()&&Boolean.TRUE.equals(report.get("running"))&&reporting!=null&&!reporting.spaceReason().isEmpty()){
                report.put("reason",reporting.spaceReason());report.put("waiting",reporting.spaceWaiting());
            }
            if(supplyFailure.isEmpty()&&!serialFailure.isEmpty()){report.put("reason",serialFailure);}
            }
            if(chain!=null){report.put("reason",chain.status());}
            state.put("serialRoute",Collections.unmodifiableMap(report));
        }
        state.put("serverObservationSequence",serverObservationSequence);
        state.put("retiredTaskUnconfirmed",retiredContext!=null&&ready!=null&&retiredContext.files!=null&&retiredContext.files.save.equals(ready.save)&&retiredContext.files.worldKey.equals(ready.worldKey));
        state.put("defaultContainerReady",owner==Thread.currentThread()&&defaultContainerReady());
        walkLock.lock();try{
            state.put("configuredStartPending",configuredStartPending!=null||epochArchive!=null);
            state.put("configurationToken",configurationLease == null ? null : configurationLease.token);
            state.put("configurationReady",configurationLease != null && !configurationLease.closing && configurationLease.token.equals(configurationAcknowledged)
                    && configurationLease.episode.equals(publishedEpisode) && !clientMovementOwned && walkRequest == null
                    && !blocked && !closed && !feedbackUnavailable);
        }finally{walkLock.unlock();}
        WalkFeedback feedback=walkFeedback;
        state.put("walking",feedback==null?null:feedback.state);
        WalkRequest activeWalk=walkRequest;
        CatalystWindowTransfer transfer=catalystTransfer;
        if(serialOwnsTask()&&transfer!=null&&transfer.returningToStation()){
            state.put("movementWait",activeWalk==null?"已离开机器，等待重新靠近":"已离开机器，正在重新靠近");
        }else if(activeWalk!=null&&(activeWalk.pendingRejectedStance!=null||!activeWalk.rejectedStances.isEmpty())){
            state.put("movementWait",activeWalk.retryAt>=0?"服务端未确认触及，等待重新靠近":"服务端未确认触及，正在尝试其他站位");
        }else if(activeWalk!=null&&activeWalk.firstArrival>=0&&activeWalk.retryAt<0){
            state.put("movementWait","等待服务端确认到站");
        }else if(activeWalk!=null&&(activeWalk.retryAt>=0||activeWalk.reapproaching)){
            state.put("movementWait",activeWalk.retryAt>=0?"站位变化，等待重新靠近":"站位变化，正在重新靠近");
        }
        try {
            state.put("playerUuid",currentPlayer == null ? null : String.valueOf(call(currentPlayer,"getUniqueID","func_110124_au")));
            state.put("dimension",currentPlayer == null ? null : field(currentPlayer,"dimension","field_71093_bK"));
            state.put("serverPosition",currentPlayer == null ? null : java.util.Arrays.asList(
                    coordinate(currentPlayer,"posX","field_70165_t"),coordinate(currentPlayer,"posY","field_70163_u"),coordinate(currentPlayer,"posZ","field_70161_v")));
            state.put("serverRotation",currentPlayer == null ? null : java.util.Arrays.asList(
                    coordinate(currentPlayer,"rotationYaw","field_70177_z"),coordinate(currentPlayer,"rotationPitch","field_70125_A")));
            state.put("runtime",runtimeState.isEmpty()?null:runtimeState);
            // 保存的READY不代表没有pending；单独发布只读屏障，不改变原摘要身份或WAL。
            TaskRuntimeStore.Envelope saved=ready==null?null:ready.saved;
            state.put("unconfirmedTaskAction",runtimeState.get("taskId")!=null?runtimeState.get("pendingActionId")!=null
                    :saved!=null&&(saved.session.get("pending")!=null||saved.pendingIntent!=null||saved.pendingWorkbench!=null
                    ||saved.pendingFluid!=null||saved.pendingFluidResult!=null));
            state.put("taskRecovery",owner==Thread.currentThread()&&runtime!=null?recoverySummary(runtime.recoverySummary(),state):Collections.emptyMap());
            if(owner==Thread.currentThread()&&runtime!=null){
                ExecutionPlan original=runtime.recoveryPlan();if(original==null){original=persistedPlanCache;}
                if(original!=recoveryPlanCache){recoveryPlanCache=original;recoveryPlanData=original==null?Collections.<String,Object>emptyMap():original.toData();}
                state.put("taskPlan",recoveryPlanData);
            }
        } catch (ReflectiveOperationException error) { state.put("snapshotError",message(error)); }
        Map<String,Object> frozen=Collections.unmodifiableMap(state);
        SupplyUiView ui=supplyView(frozen);
        // 防止一帧只看见诊断数据，误关仍有效的列表或拒绝玩家刚点中的节点。
        synchronized(supplyUiLock){publishedSupplyUi=ui;published=frozen;}
    }
    private SupplyUiView supplyView(Map<String,Object> state){
        if(remoteRun==null&&(serialRun==null||monitor==null)&&supplyRequest==null&&supplyTerminalTree==null&&chainReview.isEmpty()
                &&bindingReview==null&&bindingWarning.isEmpty()&&(chain==null||chain.report==null)){
            return null;
        }
        // 原生 NEI 对象只提供给本地弹窗，诊断、存档和通用状态继续使用纯数据。
        Map<String,Object> ui=new LinkedHashMap<>(state);
        if(remoteRun!=null){ui.put("taskMonitor",remoteRun.snapshot());}
        else if(serialRun!=null&&monitor!=null){
            TaskMonitor.Snapshot view=monitor.snapshot();
            Object movement=state.get("movementWait");
            if(movement instanceof String&&serialOwnsTask()){
                view=new TaskMonitor.Snapshot(view,movement+" · "+view.target,view.machine);
            }
            ui.put("taskMonitor",view);
        }
        ui.putAll(chainReview);
        if(bindingReview!=null&&bindingRefresh==null){ui.put("bindingReview",bindingReview);}
        if(!bindingWarning.isEmpty()){ui.put("bindingWarning",bindingWarning);ui.put("bindingNotes",bindingNotes);}
        if(chain!=null&&chain.report!=null&&chain.saving==null){
            Map<String,Object> prompt=chain.prompt();
            prompt.put("chainReport",chain.report);
            ui.put("serialSupply",Collections.unmodifiableMap(prompt));
        }
        NeiSupplyCatalog.Candidate tree=supplyRequest==null?supplyTerminalTree:supplyRequest.tree;
        if(tree!=null){ui.put("supplyBookmarkSource",tree);}
        Object failure=state.get("serialRoute");
        if(chainReview.isEmpty()&&failure instanceof Map<?,?>){
            Map<?,?> report=(Map<?,?>)failure;
            Object token=report.get("failureReviewToken");
            if(token instanceof String){exposeFailureReview(ui,report,(String)token,supplyTerminalTree);}
            else if(remoteRun!=null){exposeFailureReview(ui,report,remoteRun.id,remoteRun.failureTreeSource());}
        }
        if(supplyRequest!=null&&"CHOOSE".equals(supplyRequest.phase)){
            Map<String,Object> prompt=new LinkedHashMap<>(supplyRequest.view("CHOOSE",""));
            prompt.put("choices",supplyRequest.previews());
            prompt.put("linkMaterials",supplyRequest.materials);
            prompt.put("savedLinks",supplyRequest.selected);
            prompt.put("linkOptions",supplyRequest.available);
            ui.put("serialSupply",Collections.unmodifiableMap(prompt));
        }
        return new SupplyUiView(state,Collections.unmodifiableMap(ui));
    }
    @Override public void close() { closed = true; walkRequest = null; publishedEpisode = null; commands.set(null);walkLock.lock();try{
        if(remoteConfiguration!=null){remoteConfiguration.abandon();remoteConfiguration=null;}
        if(hasRemoteContext()){RemoteProtocolClient.disconnect();}
        remoteRun=null;remoteServerKey=null;remoteClient=null;
        if(serialRecipeSave!=null){
            if(serialRecipeSave.writing==null){serialRecipeSave.result.completeExceptionally(new IllegalStateException("世界已关闭，未保存绑定容量"));}
            serialRecipeSave=null;
        }
        configuredStartPending=null;clearConfigurationRead();clearSupplyState();clearBindingReview();publishedSupplyUi=null;
    }finally{walkLock.unlock();}files.shutdown(); }
    /** 静态文件任务不捕获Host，避免worker间接持有实时世界和玩家。 */
    private static final class FileThreads implements ThreadFactory {
        @Override public Thread newThread(Runnable action) {
            Thread thread = new Thread(action,"betterautosteve-task-files"); thread.setDaemon(true); return thread;
        }
    }
    private static final class WriteFile implements Callable<Void> {
        final WorldFiles destination; final TaskRuntimeStore.Envelope envelope;
        WriteFile(WorldFiles destination,TaskRuntimeStore.Envelope envelope) { this.destination = destination; this.envelope = envelope; }
        @Override public Void call() throws Exception {
            destination.validatePath(); TaskRuntimeStore.write(destination.taskPath,envelope);
            // 仅原子写成功后发布；失败保持上一份已成功DTO，不能报告不存在或伪造新存档。
            destination.saved = envelope; return null;
        }
    }
    private static final class WriteSerialFile implements Callable<Void>{
        final WorldFiles destination;
        final Path path;
        final Map<String,Object> entry;
        WriteSerialFile(WorldFiles destination,Path path,Map<String,Object> entry){this.destination=destination;this.path=path;this.entry=entry;}
        @Override public Void call()throws IOException {
            destination.validatePath();
            if(!path.getParent().equals(destination.serialPath.getParent())||Files.isSymbolicLink(path)){
                throw new IOException("本轮记录路径无效");
            }
            SerialRuntimeJournal.write(path,destination.worldKey,entry);
            destination.rememberSerialEvidence(path,entry);
            return null;
        }
    }
    private static final class LoadWorld implements Callable<WorldFiles> {
        final Path save; final Path permitted;
        LoadWorld(Path save,Path permitted) { this.save = save; this.permitted = permitted; }
        @Override public WorldFiles call() throws Exception {
            Path actual = save.toRealPath(); Path saves = permitted.resolve("saves").toRealPath();
            if (!actual.startsWith(saves) || actual.equals(saves)) { throw new IOException("服务端存档不属于当前实例"); }
            StableWorldIdentity.World local=StableWorldIdentity.open(actual,new SaveConfigurationImport(permitted));
            String key=local.worldKey;
            WorldFiles value = new WorldFiles(actual,key,local.directory); value.validatePath();
            value.bookmarks=SaveBookmarkIndex.load(local.directory.resolve("stations"));
            try{
                value.saved = Files.exists(value.taskPath) ? TaskRuntimeStore.read(value.taskPath) : null;
                if (value.saved != null) { value.saved.restore(key); }
            }catch(IOException|RuntimeException legacyFailure){
                // 旧日志保留供核查，但其损坏或旧版本不能阻止全新的串行任务。
                value.saved=null;value.legacyLoadError="旧任务记录无法读取，旧运行器保持停用："+message(legacyFailure);
            }
            // 仅在后台加载一次旧轮证据，不让每tick绘制扫描磁盘，也不恢复动作。
            try{value.loadSerialEvidence();}
            catch(IOException|RuntimeException evidenceFailure){
                value.serialReviews=Collections.singletonList(SerialRouteReview.unreadable("旧轮记录目录",message(evidenceFailure)));
                value.serialNeedsReview=true;
            }
            return value;
        }
    }
    private abstract static class Command {
        final String id = UUID.randomUUID().toString();
        final String expectedEpisode; final long created = System.nanoTime();
        Command(String episode) { expectedEpisode = episode; }
        boolean currentRun(){return true;}
        abstract void execute();
    }
    private static final class WorldFiles {
        final Path save; final String worldKey; final Path taskPath,serialPath;
        SaveBookmarkIndex bookmarks;
        volatile TaskRuntimeStore.Envelope saved;
        String legacyLoadError="";
        volatile boolean serialNeedsReview;
        volatile List<Map<String,Object>> serialReviews=Collections.emptyList();
        WorldFiles(Path save,String worldKey) {
            this(save,worldKey,save.resolve("data/gtnhwalking"));
        }
        WorldFiles(Path save,String worldKey,Path directory) {
            this.save = save; this.worldKey = worldKey; taskPath = directory.resolve("task-runtime.json");
            serialPath=taskPath.resolveSibling("serial-route-runtime.json");
        }
        void validatePath() throws IOException {
            Path parent = taskPath.getParent();
            if (!parent.toRealPath().startsWith(save) || Files.isSymbolicLink(taskPath)||Files.isSymbolicLink(serialPath)) { throw new IOException("运行存档路径越出原存档"); }
        }
        void rememberSerialEvidence(Path path,Map<String,Object> entry)throws IOException {
            Map<String,Object> summary=SerialRouteReview.summarize(entry,path.getFileName().toString(),Files.getLastModifiedTime(path).toMillis());
            String file=path.getFileName().toString();
            List<Map<String,Object>> next=new ArrayList<>(serialReviews.size()+1);
            boolean inserted=false;
            for(Map<String,Object> row:serialReviews){
                if(!inserted&&(Boolean.TRUE.equals(summary.get("unknown"))||!Boolean.TRUE.equals(row.get("unknown")))){
                    next.add(summary);inserted=true;
                }
                if(!file.equals(row.get("file"))){next.add(row);}
            }
            if(!inserted){next.add(summary);}
            publishReviews(next);
        }
        void loadSerialEvidence()throws IOException {
            if(!Files.isDirectory(serialPath.getParent())){return;}
            List<Map<String,Object>> unknown=new ArrayList<>(),known=new ArrayList<>();
            // 后台逐份核对，每次只保留摘要；目录枚举顺序不代表风险或时间顺序。
            try(java.nio.file.DirectoryStream<Path> entries=Files.newDirectoryStream(serialPath.getParent(),"serial-route-*.json")){
                for(Path entry:entries){
                    String file=entry.getFileName().toString();
                    Map<String,Object> row;
                    try{row=SerialRouteReview.summarize(SerialRuntimeJournal.evidence(entry,worldKey),file,Files.getLastModifiedTime(entry).toMillis());}
                    catch(IOException|RuntimeException error){
                        row=SerialRouteReview.unreadable(file,message(error));
                    }
                    (Boolean.TRUE.equals(row.get("unknown"))?unknown:known).add(row);
                }
            }catch(IOException|java.nio.file.DirectoryIteratorException error){
                unknown.add(SerialRouteReview.unreadable("旧轮记录目录",message(error)));
            }
            java.util.Comparator<Map<String,Object>> newest=java.util.Comparator
                    .comparingLong((Map<String,Object> row)->((Number)row.getOrDefault("time",0L)).longValue()).reversed()
                    .thenComparing(row->String.valueOf(row.get("file")));
            unknown.sort(newest);known.sort(newest);unknown.addAll(known);publishReviews(unknown);
        }
        private void publishReviews(List<Map<String,Object>> rows){
            serialReviews=Collections.unmodifiableList(rows);
            serialNeedsReview=!rows.isEmpty()&&Boolean.TRUE.equals(rows.get(0).get("unknown"));
        }
    }
    private static Object staticCall(String type,String... names) throws ReflectiveOperationException {
        return invoke(Class.forName(type),null,names);
    }
    private static Object call(Object object,String... names) throws ReflectiveOperationException { return invoke(object.getClass(),object,names); }
    private static Object invoke(Class<?> type,Object object,String... names) throws ReflectiveOperationException {
        for (String name : names) { try { Method method = type.getMethod(name); return method.invoke(object); } catch (NoSuchMethodException absent) { /* 本地发行版MCP/SRG别名。 */ } }
        throw new NoSuchMethodException(names[0]);
    }
    private static Object field(Object object,String... names) throws ReflectiveOperationException {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) {
            for (String name : names) { try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(object); } catch (NoSuchFieldException absent) { /* 本地发行版MCP/SRG别名。 */ } }
        }
        throw new NoSuchFieldException(names[0]);
    }
    private static String message(Throwable error) { return error.getClass().getSimpleName()+": "+String.valueOf(error.getMessage()); }
}
