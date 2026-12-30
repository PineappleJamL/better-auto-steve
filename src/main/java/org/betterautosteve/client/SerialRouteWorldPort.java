package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.inventory.GenericInventoryPort.BackpackChangedException;
import org.betterautosteve.inventory.GenericInventoryPort.FreshReadBudgetException;
import org.betterautosteve.inventory.GenericInventoryPort.InaccessibleStockSideException;
import org.betterautosteve.inventory.EmptyFluidCarrierMerge;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.inventory.InventoryLogisticsAdapter;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.WorkbenchAdapter.ResultMismatchException;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialInputCleanupPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SlotCandidateAllocator;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Future;
import java.util.function.LongSupplier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import static org.betterautosteve.task.SerialRouteRun.Progress;

/** 手动路线只对玩家明确选择的真实槽位和端口派发带回执的动作。 */
final class SerialRouteWorldPort implements SerialRouteRun.CatalystPorts {
    private static final Logger LOG=LogManager.getLogger(SerialRouteWorldPort.class);
    private final SerialRouteTiming timing=new SerialRouteTiming(System::nanoTime,LOG::info);
    private final ShortageLog shortages=new ShortageLog(LOG::info);
    private final Map<SerialRecipePlan.Missing,ShortageLog.Stock> shortageStocks=new java.util.IdentityHashMap<>();
    ShortageLog.Stock shortageStock(SerialRecipePlan.Missing need){return shortageStocks.get(need);}
    void timingContext(String run,int ordinal){timingContext(run,ordinal,null,false);}
    void timingContext(String run,int ordinal,SerialRouteWorldPort owner,boolean borrowed){
        timing.context(run,ordinal,owner==null?null:owner.timing,borrowed);
        shortages.context(run,timing.source());
    }
    @Override public void reportTerminal(String phase){timing.finish(phase);}
    interface Access {
        boolean reach(Endpoint endpoint) throws Exception;
        default Endpoint inventoryOrigin()throws Exception {return null;}
        default void releaseStorageWalk(Endpoint endpoint)throws Exception { }
        TaskRuntime.Slot read(Endpoint endpoint) throws Exception;
        List<TaskRuntime.Slot> readReceiving(List<Endpoint> endpoints) throws Exception;
        List<Stack> backpack(List<Endpoint> bag) throws Exception;
        default List<Stack> goalBackpack(List<Endpoint> bag) throws Exception { return backpack(bag); }
        default List<Stack> freshBackpack(List<Endpoint> bag)throws Exception {return goalBackpack(bag);}
        default Map<String,Long> freshGoalFluid(Endpoint anchor,List<Stack> before,Map<String,Contents> contents)throws Exception {
            return pollGoalFluid(anchor,before,contents);
        }
        default void discardGoalRead() { }
        default void discardStockBag(){discardReads();}
        default void requireBackpackCurrent() throws Exception { }
        default Map<String,Long> pollGoalFluid(Endpoint anchor,List<Stack> before)throws Exception {
            return fluidTransfer().pollInspectBackpackFluid(anchor,before);
        }
        default Map<String,Long> pollGoalFluid(Endpoint anchor,List<Stack> before,
                Map<String,GenericFluidTransfer.Contents> contents)throws Exception {
            return pollGoalFluid(anchor,before);
        }
        default List<TaskRuntime.Slot> pollStorageStock(List<TaskRuntime.Slot> rows,
                Map<String,GenericFluidTransfer.Contents> contents)throws Exception {
            return pollCraftStockAllowed(rows);
        }
        default TaskRuntime.FluidCarrierSelection probeCarrier(GenericFluidTransfer transfer,Endpoint source,
                String identity,int maximum,boolean filled)throws Exception {
            return filled?transfer.inspectFilledCarrierAmount(source,identity,maximum):transfer.inspectCarrierAmount(source,identity,maximum);
        }
        default int carrierProbesPerStep(){return 1;}
        default TaskRuntime.Slot pollRead(Endpoint endpoint)throws Exception {return read(endpoint);}
        default TaskRuntime.Slot remoteOutputSlot(Endpoint point)throws Exception {
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("远端输出权限无法核实");
        }
        default List<TaskRuntime.Slot> pollRemoteOutputAllowed(List<TaskRuntime.Slot> rows)throws Exception {
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("远端输出取出许可无法核实");
        }
        default TaskRuntime.Slot remoteCatalystSlot(Endpoint point)throws Exception {
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("远端催化剂权限无法核实");
        }
        default GenericFluidPort.Observation remoteBoundInput(GenericFluidPort.Address at,String identity)throws Exception {
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("远端输入罐权限无法核实");
        }
        default TaskRuntime.Slot pollCatalystCleanupRead(Endpoint endpoint)throws Exception {return pollRead(endpoint);}
        default Future<Map<String,Endpoint>> readSavedCatalysts(Endpoint endpoint)throws Exception {
            return java.util.concurrent.CompletableFuture.completedFuture(Collections.emptyMap());
        }
        /** null 表示此机器没有可用的原生清槽窗口。接管后继续用同一请求直到确认关闭。 */
        default Progress pollNativeInputCleanup(Endpoint endpoint,String item,int slot,int amount,CatalystRunFile checkpoint,
                CatalystWindowTransfer.Journal journal,CatalystWindowTransfer.Approach approach,CatalystReturn permit)throws Exception {return null;}
        default List<TaskRuntime.Slot> pollSourceSlots(List<Endpoint> endpoints,String requiredItem)throws Exception {return readReceiving(endpoints);}
        default List<TaskRuntime.Slot> pollRemoteSourceSlots(List<Endpoint> endpoints)throws Exception {
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("远端库存读取未接通");
        }
        default List<TaskRuntime.Slot> pollRemoteStockAllowed(List<TaskRuntime.Slot> rows)throws Exception {
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("远端取出权限未接通");
        }
        default List<TaskRuntime.Slot> pollRemoteStockAllowed(List<TaskRuntime.Slot> rows,Map<String,Object> samples,
                java.util.Set<String> wanted)throws Exception {
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("远端工作台材料样本无法核实");
        }
        default List<TaskRuntime.Slot> pollRemoteStorageStock(List<TaskRuntime.Slot> rows,
                Map<String,Contents> contents)throws Exception {return pollRemoteStockAllowed(rows);}
        default List<TaskRuntime.Slot> pollCraftStockAllowed(List<TaskRuntime.Slot> rows)throws Exception {
            throw new IllegalStateException("共享仓储取料许可核对未接通");
        }
        default List<TaskRuntime.Slot> pollCraftStockAllowed(List<TaskRuntime.Slot> rows,Map<String,Object> samples,
                java.util.Set<String> wanted)throws Exception {return pollCraftStockAllowed(rows);}
        default List<Stack> previewCraftStock(Endpoint station,List<Stack> bag,List<Integer> grid,List<Object> samples,
                String output,long count)throws Exception {throw new IllegalStateException("仓储变体预览未接通");}
        default List<Stack> pollBackpack(List<Endpoint> slots)throws Exception {return backpack(slots);}
        default Boolean pollAllowed(TransferIntent intent,TaskConfiguration scope,List<Stack> before,List<Integer> reserved)throws Exception {return allowed(intent,scope,before,reserved);}
        default TransferReceipt pollTransfer(TransferIntent intent,TaskConfiguration scope,List<Stack> before,List<Integer> reserved,long sequence)throws Exception {return transfer(intent,scope,before,reserved,sequence);}
        // null 只表示本次已确认该物品仓没有流体接口，已登记的储罐丢失接口须报错。
        default Map<String,GenericFluidPort.Observation> storedFluids(GenericFluidPort.Address at,GenericFluidPort.StorageSurvey survey)throws Exception {
            throw new IllegalStateException("未接入流体仓储核对");
        }
        default Map<String,GenericFluidPort.Observation> remoteStoredFluids(GenericFluidPort.Address at,
                GenericFluidPort.StorageSurvey survey)throws Exception {return storedFluids(at,survey);}
        default GenericFluidPort.Observation remoteFluid(GenericFluidPort.Address address,String identity,boolean fill)throws Exception {
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("远端流体权限无法核实");
        }
        default GenericFluidPort.Observation pollFluid(GenericFluidPort.Address address,String identity,boolean fill)throws Exception {return fluid(address,identity,fill);}
        default GenericFluidPort.Observation pollBoundInput(GenericFluidPort.Address address,String identity)throws Exception {
            return pollFluid(address,identity,true);
        }
        default void discardReads() {discardGoalRead();}
        boolean allowed(TransferIntent intent,TaskConfiguration scope,List<Stack> before,List<Integer> reserved) throws Exception;
        TransferReceipt transfer(TransferIntent intent,TaskConfiguration scope,List<Stack> before,List<Integer> reserved,long sequence) throws Exception;
        GenericFluidPort.Observation fluid(GenericFluidPort.Address address,String identity,boolean fill) throws Exception;
        GenericFluidTransfer fluidTransfer() throws Exception;
        default GenericFluidPort.Tank remoteInputCleanupTank(GenericFluidPort.Address address,boolean separateOutput)throws Exception {
            throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("远端输入罐取液权限无法核实");
        }
        default GenericFluidPort.Tank pollInputCleanupTank(GenericFluidPort.Address address,boolean separateOutput)throws Exception {
            return fluidTransfer().pollInputCleanupTank(address,separateOutput);
        }
        default CarrierExchange exchange()throws Exception {return null;}
        default EmptyFluidCarrierMerge emptyCarrierMerge() throws Exception { return null; }
        default GtVirtualCircuit circuit() throws Exception { throw new IllegalStateException("虚拟电路执行接口未接通"); }
        default int boundSlotLimit(Endpoint endpoint)throws Exception {return read(endpoint).slotLimit;}
        default void requireStationMutation(Endpoint endpoint)throws Exception { }
        default Mutation prepareGridReturn(Endpoint station,List<Stack> before)throws Exception{return null;}
        default List<Stack> workbenchPreflight(WorkbenchTransaction.Intent intent)throws Exception {
            throw new IllegalStateException("工作台合成接口未接通");
        }
        default WorkbenchTransaction.Receipt workbenchCraft(WorkbenchTransaction.Intent intent,long sequence)throws Exception {
            throw new IllegalStateException("工作台合成接口未接通");
        }
        Future<Void> journal(Map<String,Object> entry) throws Exception;
    }
    interface Mutation {
        // 纯背包整理没有世界站点，不能借用上一动作的目标。
        default Endpoint station(){return null;}
        Map<String,Object> request();
        Map<String,Object> execute() throws Exception;
    }
    interface CatalystOperations {
        Progress prepare(CatalystRouteBindings.Stage stage,CatalystRunFile checkpoint,CatalystSupply supply)throws Exception;
        void requireInPlace(CatalystRouteBindings.Stage stage)throws Exception;
        Progress returnCatalysts(CatalystLedger.Snapshot snapshot,CatalystRunFile checkpoint,CatalystSupply supply)throws Exception;
    }
    interface CatalystSupply {
        default String preferredCatalyst(CatalystRouteBindings.Stage stage,Endpoint endpoint){return null;}
        default void verifyMachine(CatalystRouteBindings.Stage stage)throws Exception {}
        List<Stack> backpack()throws Exception;
        Progress take(String identity,long missing)throws Exception;
        default Progress full(List<Stack> before,Stack returning){
            return Progress.blocked("背包空间不足，无法取回催化剂",Collections.singletonMap(returning.item,(long)returning.count));
        }
        default void confirmed(List<Stack> before,Endpoint machine,String item,int amount,boolean install){}
    }
    private static final class Pending {
        final Mutation mutation;
        final long amount;
        final boolean counts;
        Future<Void> chanceMarker;
        CatalystLedger.Snapshot checkpointAfterMarker;
        Map<String,Object> chanceCancellation;
        List<Stack> exchangeAfter;
        boolean merge,circuit,craft,countsBoundCraft,obsolete,preflight,startsChanceBatch,dispatched;
        String craftedOutput,notAppliedFailure;
        long craftedAmount;
        long started=System.nanoTime();
        Future<Void> file;
        boolean applied,failed,fileWaitRecorded,feed;
        GenericFluidTransfer.Result fluidResult;
        TransferIntent itemResult;
        boolean deposit,storageRejected;
        boolean outputCleanup,gridReturn;
        List<Stack> bagBefore,craftedBag;
        boolean circuitChanged;
        Endpoint automaticClear;
        int collectionResource=-1;
        long countedOutput=-1;
        int pickupGroup=-1;
        Pending(Mutation mutation,long amount,boolean counts){this.mutation=mutation;this.amount=amount;this.counts=counts;}
    }
    private final Access access;
    private final LongSupplier sequence;
    private SerialRoute route;
    private boolean capacitiesFrozen;
    private boolean refreshedFluidCapacity;
    private final ExecutionPlan plan;
    private final CatalystRunFile checkpoint;
    private final CatalystOperations catalystOperations;
    private final Map<String,CatalystRouteBindings.Stage> catalysts;
    private final Map<String,SerialInputCleanupPlan.Group> cleanupGroups;
    private final java.util.Set<String> cleanedGroups=new java.util.HashSet<>();
    // 只记录本批已实际收齐的输出步骤。配方相同的下一批也必须取得自己的回执。
    private final Set<String> confirmedBatchOutputs=new LinkedHashSet<>();
    private final java.util.Set<String> unclearedPriorRound=new java.util.HashSet<>();
    private final Map<String,Integer> routePositions=new LinkedHashMap<>();
    private InputCleanup inputCleanup;
    private static final class InputCleanup {
        int items,catalysts,fluids;
        Endpoint lookupSlot;
        Future<Map<String,Endpoint>> savedCatalysts;
        CatalystReturn returnPermit;
        CatalystRunFile nativeCheckpoint;
        Endpoint nativeEndpoint;
        String nativeItem;
        int nativeBagSlot,nativeAmount;
        List<Stack> catalystBefore;
        String fluidIdentity;
    }
    /** 只由核实旧件绑定的清槽步骤签发。跨面退件不得成为普通输入槽或其它物品的清槽许可。 */
    static final class CatalystReturn {
        final Endpoint configured;
        private final Endpoint original;
        private final String item;
        private CatalystReturn(Endpoint configured,Endpoint original,String item){
            this.configured=configured;this.original=original;this.item=item;
        }
        boolean permits(Endpoint point,String identity){
            return configured.sameInventorySlot(point)&&original.toData().equals(point.toData())&&item.equals(identity);
        }
    }
    private String catalystSourceIdentity;
    private boolean implicitCatalystReady;
    private Map<String,String> catalystPreferences=Collections.emptyMap();
    void preferCatalysts(Map<String,String> preferences){
        catalystPreferences=preferences==null?Collections.emptyMap():preferences;
    }
    Map<String,String> checkedCatalysts(){
        return catalystCheck==null?Collections.emptyMap():Collections.unmodifiableMap(catalystCheck.preferences);
    }
    private final CatalystSupply catalystSupply=new CatalystSupply(){
        @Override public String preferredCatalyst(CatalystRouteBindings.Stage stage,Endpoint endpoint){
            return catalystPreferences.get(CatalystMachineOperations.stageSlot(stage,endpoint));
        }
        @Override public void verifyMachine(CatalystRouteBindings.Stage binding)throws Exception {
            for(Endpoint slot:binding.binding.catalystSlots.values()){verifyChanceMutation(slot,true);}
        }
        @Override public List<Stack> backpack()throws Exception {
            // 这里只在原生搬运开始前计算缺口、选择背包槽。窗口在途及回执等待均不经过这里。
            try{
                List<Stack> current=checkedBag(catalystReadRetries>0);
                access.requireBackpackCurrent();
                catalystReadRetries=0;
                return current;
            }catch(BackpackChangedException|FreshReadBudgetException changed){
                if(pending!=null||fluidPreparation!=null){throw changed;}
                readBag=null;access.discardStockBag();
                if(++catalystReadRetries>MAX_BACKPACK_REFRESH){
                    throw new IllegalStateException(returningCollected?"取回模具前背包持续变化，复核三次仍未稳定，尚未取回模具":
                            "写入前背包或候选槽持续变化，复核三次仍未稳定，本次动作未执行",changed);
                }
                throw new ReadPending();
            }
        }
        @Override public Progress full(List<Stack> before,Stack returning){
            return ledger==null?CatalystSupply.super.full(before,returning)
                    :needSpace(before,returning.item,returning.count,returning.stackLimit,"取回催化剂");
        }
        @Override public void confirmed(List<Stack> before,Endpoint machine,String item,int amount,boolean install){
            if(ledger!=null){ledger.catalyst(before,machine,item,amount,install);}
            LOG.info("event=catalyst_move_confirmed"+timing.source().fields+" task="+taskId+" recipe="+batchId()
                    +" target=("+machine.x+","+machine.y+","+machine.z+") slot="+machine.slot+" side="+machine.side
                    +" item="+TreeCaptureDiagnostics.identity(item)+" count="+amount+" install="+install);
        }
        @Override public Progress take(String identity,long missing)throws Exception {
            if(!identity.equals(catalystSourceIdentity)){
                catalystSourceIdentity=identity;sourceIndex=0;sourceBlockedReason=null;resetSourceObservation();
            }
            return takeSource(identity,missing,checkedBag(),true);
        }
    };
    private final Map<Integer,WorkbenchSelection> recipes=new LinkedHashMap<>();
    private final SerialCraftChain craftChain;
    private final String episode,snapshotId,taskId=UUID.randomUUID().toString();
    private final long revision;
    private final List<Endpoint> bag=new ArrayList<Endpoint>();
    private ChainStorage storage,configuredStorage;
    private final List<List<Endpoint>> sources=new ArrayList<>();
    // 仓储可按原授权取料。机器输出只开放该物理槽已配置的精确身份。
    private final Map<String,Set<String>> outputStock=new LinkedHashMap<>();
    // 未核实来源随每次试算重建。现场回退限定在当前配置的端口。
    private final Set<Integer> remoteFallbackItemGroups=new LinkedHashSet<>();
    private final Set<String> remoteFallbackFluidSources=new LinkedHashSet<>();
    private GenericFluidPort.Address localSurvey;
    private final Set<String> localInputs=new LinkedHashSet<>();
    private int storageGroups;
    private List<TaskRuntime.Slot> sourceRows;
    private int sourceRow;
    private int pickupGroup=-1;
    private Map<String,Long> pickupNeeds;
    private Map<String,Long> pickupTotals;
    private final Map<String,Integer> pickupAlternates=new LinkedHashMap<>();
    private SerialRecipePlan.Batch itemPickupBatch;
    private int pickupReserve;
    private Map<String,Integer> itemLocations=Collections.emptyMap();
    private Map<String,Integer> fluidLocations=Collections.emptyMap();
    private Map<String,DisplacedInput> displacedInputs=Collections.emptyMap();
    private DisplacedInput takingDisplaced;
    private long displacedNeed;
    private int emptyOutputChecks;
    private long nextOutputCheck;
    private final Map<Integer,OutputWait> outputWaits=new LinkedHashMap<>();
    private final List<TaskConfiguration.FluidBinding> fluidSources=new ArrayList<>();
    private final Map<String,Long> itemGoals=new LinkedHashMap<String,Long>(),fluidGoals=new LinkedHashMap<String,Long>();
    private final String appearanceGoal;
    private final List<Integer> noReservation=Collections.nCopies(36,0);
    private Pending pending;
    private final SerialRoundProgress roundProgress=new SerialRoundProgress();
    private List<Stack> roundStartBag;
    private boolean checkCompletedRound;
    private CollectionState collectionState;
    /** 只保存本次巡查确实看见、但不能搬走的匹配实物。缺口须在其它位置收完后再算。 */
    private static final class OutputObstacle {
        final Endpoint endpoint;
        final long available;
        final boolean denied;
        final TaskRuntime.Slot occupied;
        final String cause;
        OutputObstacle(Endpoint endpoint,long available,boolean denied){
            this.endpoint=endpoint;this.available=available;this.denied=denied;
            occupied=null;cause=null;
        }
        OutputObstacle(TaskRuntime.Slot occupied,String cause){
            this.occupied=occupied;this.cause=cause;
            endpoint=occupied.endpoint;available=occupied.count;denied=true;
        }
    }

    /** 仅决定何时尝试取出。观察量不入账，跨端点凑够后仍逐个到站复查。 */
    private static final class OutputWait {
        static final int STALL_TICKS=40;
        final long unit;
        final Map<String,Long> deferred=new LinkedHashMap<>();
        long observed,peak=-1,lastGrowth;
        boolean flushing;
        OutputWait(long unit){this.unit=unit;}
        boolean delay(String endpoint,long amount,long missing,long room,long tick,boolean shared){
            if(flushing){return false;}
            long previous=shared?deferred.getOrDefault(endpoint,0L):0;
            long total=Math.addExact(observed,Math.max(0,amount-previous));
            if(total>peak){peak=total;lastGrowth=tick;}
            if(room<unit||total>=missing||tick-lastGrowth>=STALL_TICKS){
                peak=-1;
                flushing=shared&&!deferred.isEmpty();
                return false;
            }
            if(shared){deferred.put(endpoint,Math.max(previous,amount));observed=total;}
            return true;
        }
        boolean endSweep(boolean blocked){
            // 先收完本轮暂缓的其它合法端点，再判断拒取、容量不足或已收齐。
            flushing=!deferred.isEmpty()&&(flushing||blocked);
            deferred.clear();observed=0;
            return flushing;
        }
    }
    private static final class CollectionState {
        final String nodeId;
        final SerialRoute.CollectionOutput configuration;
        final Set<String> candidatePool;
        final long[] collected;
        final List<int[]> pairs=new ArrayList<>();
        int cursor,visited,activeResource=-1;

        long observedRemaining=-1;
        final Map<Integer,OutputObstacle> obstacles=new LinkedHashMap<>();
        CollectionState(SerialRoute.Node node){this(node,node.collection,Collections.emptySet());}
        CollectionState(SerialRoute.Node node,SerialRoute.CollectionOutput configuration){
            this(node,configuration,Collections.emptySet());
        }
        CollectionState(SerialRoute.Node node,SerialRoute.CollectionOutput configuration,Set<String> candidatePool){
            nodeId=node.id;this.configuration=configuration;this.candidatePool=candidatePool;
            collected=new long[configuration.resources.size()];
            for(int i=0;i<collected.length;i++){
                SerialRoute.Resource resource=configuration.resources.get(i);
                int count=resource.fluid?configuration.fluidPorts.size():configuration.itemSlots.size();
                for(int endpoint=0;endpoint<count;endpoint++){pairs.add(new int[]{i,endpoint});}
            }
        }
        boolean done(){
            if(!candidatePool.isEmpty()){
                long total=0,goal=0;
                for(int i=0;i<collected.length;i++){
                    SerialRoute.Resource resource=configuration.resources.get(i);
                    if(!resource.fluid&&candidatePool.contains(resource.identity)){
                        total=Math.addExact(total,collected[i]);goal=Math.max(goal,resource.amount);
                    }else if(collected[i]<resource.amount){return false;}
                }
                for(int i=0;i<collected.length;i++){
                    SerialRoute.Resource resource=configuration.resources.get(i);
                    if(!resource.fluid&&candidatePool.contains(resource.identity)
                            &&resource.amount!=goal){throw new IllegalStateException("候选产物目标数量不一致");}
                }
                return total>=goal;
            }
            for(int i=0;i<collected.length;i++){if(collected[i]<configuration.resources.get(i).amount){return false;}}
            return true;
        }
        long candidateCollected(int index){
            if(candidatePool.isEmpty()||!candidatePool.contains(configuration.resources.get(index).identity)){return collected[index];}
            long total=0;for(int i=0;i<collected.length;i++){
                SerialRoute.Resource resource=configuration.resources.get(i);
                if(!resource.fluid&&candidatePool.contains(resource.identity)){total=Math.addExact(total,collected[i]);}
            }
            return total;
        }
        void skipBlocked(Endpoint endpoint,long amount,boolean denied){
            obstacles.putIfAbsent(activeResource,new OutputObstacle(endpoint,amount,denied));
            next();
        }
        void next(){cursor=(cursor+1)%pairs.size();visited++;activeResource=-1;observedRemaining=-1;}
    }
    private int sourceIndex,outputCarrierSlot,sourceCandidateSlot=-1,sourceCandidateAmount,sourceInitialMb;
    private String sourceBlockedReason;
    private TaskConfiguration.FluidBinding lastFluidSource,retryFluidSource;
    private boolean parallelFluidRetryUsed;
    private CraftStock craftStock;
    private int craftStockChanges;
    private List<Stack> craftPlanningBag;
    private long craftPlanningTimes;
    private SerialCraftChain.Decision craftDecision;
    private String craftRefill;
    private long craftNeeded;
    private SerialCraftIngredients.VariantGrids craftVariants;
    private boolean variantReserved;
    private WorkbenchSelection stockVariantRecipe;
    private SerialCraftIngredients.VariantGrids stockVariantGrids;
    private List<Object> stockVariantSamples;
    private List<String> selectedVariant;
    private String selectedOutput;
    private List<String> appearanceInputs;
    private String appearanceOutput;
    private boolean variantLacksSpace;
    private final class CraftStock {
        final java.util.Set<String> candidates;
        final WorkbenchSelection sampledRecipe;
        final Map<String,Object> samples=new LinkedHashMap<>();
        final java.util.Set<String> sampleIngredients=new java.util.HashSet<>();
        final java.util.Set<String> singleTakeSources=new java.util.HashSet<>();
        final Map<String,StockSlot> slots=new LinkedHashMap<>();
        final Map<String,Long> amounts=new LinkedHashMap<>();
        final Deque<Integer> deferred=new ArrayDeque<>();
        boolean local;
        int group;
        List<TaskRuntime.Slot> checking;
        boolean inaccessible;

        CraftStock(java.util.Set<String> candidates,WorkbenchSelection sampledRecipe){
            this.candidates=candidates;this.sampledRecipe=sampledRecipe;
            if(sampledRecipe!=null){
                for(java.util.Set<String> cell:sampledRecipe.candidates){sampleIngredients.addAll(cell);}
            }
        }

        boolean resumeDeferred(){
            if(group<sources.size()||deferred.isEmpty()){return false;}
            local=true;group=deferred.removeFirst();return true;
        }
        void advance(){
            checking=null;group=local?sources.size():group+1;local=false;craftDecision=null;
        }

        void add(TaskRuntime.Slot row){
            if(slots.putIfAbsent(row.endpoint.stockSlotId(),new StockSlot(group,row))==null){
                amounts.merge(row.item,availableItems(row),Math::addExact);
            }
        }

        void taken(TransferIntent move) {
            String key=move.source.stockSlotId();
            StockSlot source=slots.get(key);
            if(move.sourceExpectedAfter<=ancestorBag.heldItems(source.row)){slots.remove(key);}
            else{
                TaskRuntime.Slot row=source.row;
                slots.put(key,new StockSlot(source.group,new TaskRuntime.Slot(row.endpoint,row.item,
                        move.sourceExpectedAfter,row.slotLimit,row.stackLimit)));
            }
            amounts.compute(move.item,(item,total)->total==move.count?null:Math.subtractExact(total,move.count));
        }

        void reject(TaskRuntime.Slot row){
            slots.remove(row.endpoint.stockSlotId());
            long free=availableItems(row);
            amounts.compute(row.item,(item,total)->total==free?null:Math.subtractExact(total,free));
            inaccessible=true;
        }
    }
    private static final class StockSlot {
        final int group;
        final TaskRuntime.Slot row;
        StockSlot(int group,TaskRuntime.Slot row){this.group=group;this.row=row;}
    }
    private List<Stack> outputScanBag;
    private List<Stack> inputMergedBag;
    private long outputScanLimit,sourceWholeLimit;
    private CombinationScan combinationScan;
    private FluidBatch fluidBatch;
    private final boolean reuseFluidBatch=Boolean.parseBoolean(System.getProperty("gtnhwalking.reuseFluidBatchPlan","true"));
    private OutputTiming outputTiming;

    private static final class OutputTiming {
        final long started=System.nanoTime();
        long amount,steps,probes,reuses,actions,prepareNanos,executeNanos,writeWaitNanos;
        long preparePolls,backpackWaits,fluidWaits,batchInvalidations;
    }

    /** 剩余顺序只复用计算结果，每次真实动作前仍核对完整背包和端口事实。 */
    private static final class FluidBatch {
        final String nodeId,identity;
        final GenericFluidPort.Address address;
        final Deque<BatchMove> moves=new ArrayDeque<>();
        List<Stack> expectedBag;
        List<GenericFluidPort.Tank> expectedTanks;
        long remaining;

        FluidBatch(SerialRoute.Node node,long remaining,List<SerialFluidCombination.PlannedMove> schedule){
            nodeId=node.id;identity=node.identity;address=node.fluid;this.remaining=remaining;
            for(SerialFluidCombination.PlannedMove move:schedule){
                moves.addLast(new BatchMove(move.slot,move.amount));
            }
        }
    }

    private static final class BatchMove {
        final int slot,amount;
        BatchMove(int slot,int amount){this.slot=slot;this.amount=amount;}
    }

    private static final class CombinationScan {
        final String identity;
        final List<Stack> bag;
        final long amount;
        final boolean input;
        final List<SerialFluidCombination.Carrier> carriers=new ArrayList<>();
        final List<List<SerialFluidCombination.Use>> spaceRejectedPlans=new ArrayList<>();
        int slot,verifiedTails,exchangeIndex,stepIndex;
        final List<SerialFluidCombination.Carrier> sourceChoices=new ArrayList<>();
        int wholeCeiling;
        int exchangeWhole,exchangeTail;
        final List<SerialFluidCombination.Carrier> oversized=new ArrayList<>();
        int overSlot=-1,overAmount,overTail,borrowWhole,borrowTail;
        boolean checkedStores;
        TaskConfiguration.FluidBinding overSource;
        List<SerialFluidCombination.Use> plan;
        SerialFluidCombination.Use next;
        boolean inputResultsKnown=true;
        boolean planned;
        long sourceNeed=-1,fillLimit;
        long pickupLimit=-1;
        TaskConfiguration.FluidBinding probing;
        final List<SerialFluidCombination.Carrier> blockedCarriers=new ArrayList<>();
        final Map<String,Long> keepCarriers=new LinkedHashMap<>();
        final Set<String> splitSources=new LinkedHashSet<>();
        final Map<String,Long> splitCarriers=new LinkedHashMap<>();
        long splitAmount;

        CombinationScan(String identity,List<Stack> bag,long amount,boolean input){
            this.identity=identity;
            this.bag=new ArrayList<>(bag);this.amount=amount;this.input=input;
        }
        boolean acceptsWhole(int amountMb){
            return pickupLimit<0||pickupLimit>0&&pickupLimit%amountMb==0;
        }
    }
    private boolean discarded;
    private String nodeId;
    private long outputRemaining=-1;
    private long outputCollected;
    private String activeOutputIdentity;
    private boolean surplusCollected;
    private boolean incidentalRound;
    private final Map<Integer,Long> incidentalRunsLeft=new LinkedHashMap<>();
    private boolean movedOutput;
    private boolean mergeNeeded;
    private long inputAfterMerge;
    private long lastSlowReport;
    private final Map<List<Object>,Integer> itemSideAttempts=new LinkedHashMap<>();
    private List<Object> itemSideState;
    private List<Stack> itemSideBag;
    private String itemSideIdentity;
    private long itemSideSequence=Long.MIN_VALUE;
    private int goalReadRetries;
    private long goalRetrySequence=Long.MIN_VALUE;
    private boolean goalReadWaiting;
    private List<Stack> goalBag;
    private GtVirtualCircuit circuitAdapter;
    private final Map<String,TaskRuntime.Slot> readSlots=new LinkedHashMap<>();
    private final Map<String,GenericFluidPort.Observation> readFluids=new LinkedHashMap<>();
    private List<Stack> readBag;
    private TransferIntent itemPreparation;
    private Mutation fluidPreparation;
    private int carrierProbes;
    private long carrierProbeStarted;
    private static final class ReadPending extends Exception {
        private static final long serialVersionUID=1L;
    }
    private String stage="node";
    private Endpoint walkingTo,target;
    private String action="";
    // 补料分支与主任务共用本轮投料事实，重新开始则创建独立记录。
    private static final class FeedStatus {
        boolean confirmed;
        final Set<Pending> awaiting=new LinkedHashSet<>();
    }
    TaskMonitor monitor=new TaskMonitor();
    // 同一计划只借出一个已分配预算的批次。主端口停在投料前或最后一笔投料已确认的收货节点。
    MachineGuard guard;
    // 同轮各执行端只共享已确认的背包变化。仓储授权始终取自当前树实际合并后的配置。
    private BackpackLedger ledger;
    private SpaceWait space;
    void manageSpace(BackpackLedger account){
        ledger=account;
        if(storage==null){storage=configuredStorage;}
        if(carrierReservations==null){trackReservations(Collections.emptyMap());}
    }
    boolean spaceWaiting(){
        return space!=null&&space.sleeping&&pending==null&&walkingTo==null&&itemPreparation==null;
    }
    String spaceReason(){return space==null?"":space.reason;}
    private final class SpaceWait {
        final String incoming;
        final long amount;
        final int limit;
        final List<Stack> before;
        boolean fetching;
        String occupied="";
        final Map<String,Long> keepCarriers=new LinkedHashMap<>();
        String reason;
        boolean sleeping=true;
        long retry,nextVisit;
        int group,slot,choice,rotation,backoff=80;
        boolean revisiting;
        int[] order;
        List<Integer> candidates;
        Map<String,Long> movable;
        SpaceWait(String incoming,long amount,int limit,List<Stack> before,String operation){
            this.incoming=incoming;this.amount=amount;this.limit=limit;
            this.before=new ArrayList<>(before);
            reason="背包空间不足，等待腾位（"+operation+"）";
            retry=sequence.getAsLong()+1;
        }
        void pause(){
            reason=storageGroups==0?"背包空间不足，没有共享物品仓储，等待腾位":
                    candidates==null||candidates.isEmpty()?"背包空间不足，没有可安全存放的任务物品，等待腾位":
                    storage!=null&&!storage.shortage("").isEmpty()?"背包空间不足，"+storage.shortage("")+"，等待复查":
                    "背包空间不足，没有可存入并取回的共享仓位，等待腾位";
            reason=occupied+reason;
            describe(null,reason);
            if(order!=null&&order.length>0){
                // 首次找遍已授权仓；待机时背包每 40 刻复核，其余仓分次退避，避免来回巡仓。
                if(!revisiting){rotation=order[order.length-1];}
                revisiting=true;
                if(storageGroups>1||skipped(rotation)){
                    nextVisit=sequence.getAsLong()+backoff;backoff=Math.min(600,backoff*2);
                }
            }
            group=slot=choice=0;order=null;candidates=null;
            sleeping=true;retry=sequence.getAsLong()+40;
            access.discardReads();readBag=null;
        }
    }
    private void invalidateSpaceReads(){
        takingDisplaced=null;
        access.discardReads();readBag=null;readSlots.clear();readFluids.clear();
        sourceIndex=0;sourceBlockedReason=null;resetSourceObservation();
        itemSideAttempts.clear();itemSideBag=null;itemPreparation=null;
        combinationScan=null;fluidBatch=null;outputScanBag=null;outputCarrierSlot=0;
        inputMergedBag=null;nextOutputCheck=Long.MIN_VALUE;
        if(collectionState!=null){collectionState.obstacles.clear();collectionState.visited=0;}
        if(nodeId==null){recipeStock=null;batchCapacity=null;}
        forgetCraftStock();
    }
    private Progress needSpace(List<Stack> before,String incoming,long amount,int limit,String operation){
        if(space==null){
            ledger.observe(before);
            space=new SpaceWait(incoming,amount,limit,before,operation);
            invalidateSpaceReads();outputWaiting=false;yielded=null;
            describe(null,space.reason);
            LOG.info("event=backpack_wait runTask="+taskId+" recipe="+batchId()+" action="+operation);
        }
        return Progress.busy(space.reason);
    }
    private boolean lacksRoom(List<Stack> before,TaskRuntime.Slot row,long amount){
        return ledger!=null&&amount>0&&BackpackSpace.missing(before,Collections.singletonMap(row.item,amount),
                Collections.singletonMap(row.item,row.stackLimit))>0;
    }
    private void protectSpace(Map<String,Long> held,Set<String> keep,List<Stack> actual){
        reservedBag.items.forEach((key,value)->held.merge(key,value,Math::max));
        ancestorBag.items.forEach((key,value)->held.merge(key,value,Math::max));
        if(recipeMissing!=null){supplyBag.items.forEach((key,value)->held.merge(key,value,Math::max));}
        if(supplyGoal!=null&&!supplyGoal.fluid){held.put(supplyGoal.identity,Long.MAX_VALUE);}
        if(requiredInBag!=null){requiredInBag.keySet().forEach(key->held.put(key,Long.MAX_VALUE));}
        if(catalystSourceIdentity!=null){held.put(catalystSourceIdentity,Long.MAX_VALUE);}
        if(recipeBatch!=null){
            Map<String,Long> inputs=new LinkedHashMap<>();
            boolean ahead=nodeId==null;
            for(SerialRoute.Node n:recipeBatch.nodes){
                if(n.id.equals(nodeId)){ahead=true;}
                if(ahead&&n.kind==SerialRoute.Kind.ITEM_INPUT){
                    // 本步要用的不能临时移走。先投其它材料就可腾位时，允许较后的输入过仓。
                    if(n.id.equals(nodeId)||space==null||!space.fetching){inputs.merge(n.identity,n.amount,Math::addExact);}
                    else{keep.add(n.identity);}
                }
            }
            inputs.forEach((key,amount)->held.merge(key,amount,(previous,need)->previous>Long.MAX_VALUE-need?Long.MAX_VALUE:previous+need));
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId);
            recipe.catalysts.keySet().forEach(key->held.put(key,Long.MAX_VALUE));
            recipe.verifiedCatalystAlternatives.values().forEach(ids->ids.forEach(key->held.put(key,Long.MAX_VALUE)));
            if(recipeBatch.nodes.stream().anyMatch(n->n.kind.craft())){
                recipe.inputsPerRun.keySet().forEach(key->held.put(key,Long.MAX_VALUE));
                recipe.verifiedItemAlternatives.values().forEach(ids->ids.forEach(key->held.put(key,Long.MAX_VALUE)));
            }
        }
        if(!recipeRuns.isEmpty()){
            ExecutionPlan.Node next=SerialRecipeConfiguration.recipe(plan,recipeRuns.keySet().iterator().next());
            keep.addAll(next.inputsPerRun.keySet());
        }
        for(Stack stack:actual){
            if(stack.count==0){continue;}
            Contents liquid=carrierStock.contents.get(stack.item);
            if(liquid!=null&&(reservedBag.fluids.containsKey(liquid.identity)||ancestorBag.fluids.containsKey(liquid.identity)
                    ||supplyBag.fluids.containsKey(liquid.identity)||supplyGoal!=null&&supplyGoal.fluid&&supplyGoal.identity.equals(liquid.identity)
                    ||recipeBatch!=null&&recipeBatch.nodes.stream().anyMatch(n->n.kind==SerialRoute.Kind.FLUID_INPUT&&liquid.identity.equals(n.identity)))){
                held.put(stack.item,Long.MAX_VALUE);
            }
        }
    }
    private void chooseSpace(SpaceWait wait,List<Stack> actual){
        ledger.observe(actual);
        Map<String,Long> held=new LinkedHashMap<>(),movable=new LinkedHashMap<>();
        Set<String> keep=new LinkedHashSet<>();
        // 进入补料分支时，尚未执行的兄弟差量已合入该端口的 ancestorBag。
        // 已退出分支的预检快照只供仓槽迁移同步，不能再锁住后来新收的同名物品。
        for(SerialRouteWorldPort port:carrierReservations.active){port.protectSpace(held,keep,actual);}
        // 取液方案已计入本批及父任务的原料预留，只补足保护下限。
        for(SerialRouteWorldPort port:carrierReservations.active){
            if(port.space!=null){port.space.keepCarriers.forEach((item,count)->held.merge(item,count,Math::max));}
        }
        for(Stack stack:actual){
            if(stack.count>0){
                long free=bagAmount(actual,stack.item)-held.getOrDefault(stack.item,0L);
                movable.put(stack.item,Math.min(Math.max(0L,free),ledger.movable(stack.item)));
            }
        }
        wait.movable=movable;
        wait.candidates=new ArrayList<>(BackpackSpace.candidates(actual,movable,held,keep));
        // 其它余料无处可存时，单堆只留一件即可原位装液。只能暂存本轮份额。
        for(int i=0;!wait.keepCarriers.isEmpty()&&i<actual.size();i++){
            Stack stack=actual.get(i);
            if(stack.count>1&&wait.keepCarriers.getOrDefault(stack.item,0L)==1
                    &&bagAmount(actual,stack.item)==stack.count&&movable.getOrDefault(stack.item,0L)>=stack.count-1){
                wait.candidates.add(i);
            }
        }
        // 同种产品只需腾出可合堆的数量。即使和私人原件混在一个槽，也只搬本轮份额。
        if(wait.incoming!=null&&movable.getOrDefault(wait.incoming,0L)>0){
            for(int i=0;i<actual.size();i++){
                if(wait.incoming.equals(actual.get(i).item)&&!wait.candidates.contains(i)){wait.candidates.add(i);}
            }
        }
        if(wait.revisiting){
            wait.rotation=(wait.rotation+1)%storageGroups;
            wait.order=new int[]{wait.rotation};
            if(storage!=null){storage.retryStorage(sources.get(wait.rotation).get(0));}
            return;
        }
        wait.order=SerialRunStock.order(storageGroups,-1);
        runStock.nearby(wait.order,0,storageGroups,i->sources.get(i).get(0),false);
    }
    private boolean storageDestination(Endpoint endpoint){
        if(space==null||space.order==null||space.group>=space.order.length){return false;}
        int index=space.order[space.group];
        List<Endpoint> group=sources.get(index);
        return configuredStorage.canStoreAt(endpoint)&&!skipped(index)&&space.slot<group.size()&&group.get(space.slot).toData().equals(endpoint.toData())
                &&(guard==null||guard.storageAllowed(endpoint.dimension,endpoint.x,endpoint.y,endpoint.z));
    }
    private List<Stack> waitingBag(boolean inspectCarriers)throws Exception {
        List<Stack> current;
        try{
            current=checkedBag();
            access.requireBackpackCurrent();
            if(inspectCarriers&&access.pollGoalFluid(bag.get(0),current,carrierStock.contents)==null){throw new ReadPending();}
        }catch(BackpackChangedException changed){
            if(itemPreparation!=null||pending!=null){throw changed;}
            readBag=null;access.discardStockBag();
            current=checkedBag(true);
            // 满包时常规流体盘点需要多片。失效后与新物品快照共用本刻预算，不能永远只查第一片。
            if(inspectCarriers&&access.freshGoalFluid(bag.get(0),current,carrierStock.contents)==null){throw new ReadPending();}
        }
        return current;
    }

    // 等待期间，私人占位物的更新不改变空位、任务可存数量或候选顺序。
    private boolean sameWaitingSlots(List<Stack> before,List<Stack> actual,String incoming){
        for(int i=0;i<36;i++){
            Stack old=before.get(i),now=actual.get(i);
            if(old.sameValue(now)){continue;}
            if(!unreservedReplacement(old,now)||old.item.equals(incoming)||now.item.equals(incoming)
                    ||old.count!=now.count||old.stackLimit!=now.stackLimit
                    ||ledger!=null&&(ledger.movable(old.item)>0||ledger.movable(now.item)>0)
                    ||carrierStock.contents.containsKey(old.item)||carrierStock.contents.containsKey(now.item)
                    ||carrierStock.committed.containsKey(old.item)||carrierStock.committed.containsKey(now.item)){return false;}
        }
        return true;
    }

    private Progress serviceSpace()throws Exception{
        SpaceWait wait=space;
        if(pending!=null){
            if(!pending.deposit){throw new IllegalStateException("腾位时存在其它未确认搬运");}
            Pending done=pending;
            if(!servicePending(false)){return Progress.busy("正在确认任务物品入仓");}
            if(done.storageRejected){
                // 确认未拆栈的回执已落盘。沿用原候选顺序，但下次必须重新读取实际背包和仓位。
                wait.choice++;invalidateSpaceReads();
                return Progress.busy("当前仓位不能确认存取，继续核对其它可用位置");
            }
            if(!done.obsolete){
                LOG.info("event=backpack_deposit runTask="+taskId+" recipe="+batchId()+" count="+done.itemResult.count);
            }
            space=null;invalidateSpaceReads();
            return Progress.busy("重新核对背包和原操作");
        }
        if(wait.sleeping&&sequence.getAsLong()<wait.retry){return Progress.busy(wait.reason);}
        wait.sleeping=false;
        try{
            List<Stack> actual=waitingBag(wait.candidates==null&&sequence.getAsLong()>=wait.nextVisit
                    &&(fluidTree||configuredStorage.inspectCarriers));
            if(!sameBag(wait.before,actual)&&sameWaitingSlots(wait.before,actual,wait.incoming)){
                ledger.observe(actual);java.util.Collections.copy(wait.before,actual);
            }
            if(!sameBag(wait.before,actual)){
                ledger.observe(actual);space=null;invalidateSpaceReads();
                return Progress.busy("背包已变化，重新核对原操作");
            }
            if(wait.candidates==null&&sequence.getAsLong()<wait.nextVisit){
                wait.sleeping=true;wait.retry=sequence.getAsLong()+40;access.discardReads();readBag=null;
                return Progress.busy(wait.reason);
            }
            if(wait.candidates==null){chooseSpace(wait,actual);}
            if(wait.candidates.isEmpty()||wait.group>=wait.order.length){wait.pause();return Progress.busy(wait.reason);}
            int index=wait.order[wait.group];
            List<Endpoint> group=sources.get(index);
            if(skipped(index)||wait.slot>=group.size()){
                wait.group++;wait.slot=wait.choice=0;return Progress.busy(wait.reason);
            }
            Endpoint dest=group.get(wait.slot);
            if(!storageDestination(dest)){wait.slot++;wait.choice=0;return Progress.busy(wait.reason);}
            wait.reason=wait.occupied+"背包空间不足，正在将任务物品存入共享仓储";
            if(!reachSource(index,dest,wait.reason)){return Progress.busy(wait.reason);}
            TaskRuntime.Slot target;
            try{target=access.pollRead(dest);}
            catch(ReflectiveOperationException failure){unreadableStore(index,failure);return Progress.busy(wait.reason);}
            if(target==null){throw new ReadPending();}
            if(!target.endpoint.toData().equals(dest.toData())){throw new IllegalStateException("存放槽或访问面发生变化");}
            if(storage!=null){storage.confirmedStorage(dest);}
            while(wait.choice<wait.candidates.size()){
                int from=wait.candidates.get(wait.choice);
                Stack stack=actual.get(from);
                if(target.count!=0&&!stack.item.equals(target.item)||target.count>=Math.min(stack.stackLimit,target.slotLimit)){
                    wait.choice++;continue;
                }
                long quantity=Math.min(stack.count,wait.movable.get(stack.item));
                if(stack.item.equals(wait.incoming)){
                    long room=0;
                    for(Stack other:actual){
                        if(other.count==0||other.item.equals(wait.incoming)){
                            room+=Math.max(0,Math.min(wait.limit,other.slotLimit)-other.count);
                        }
                    }
                    quantity=Math.min(quantity,Math.max(1L,wait.amount-room));
                }
                if(move(asSlot(bag.get(from),stack),target,quantity,TaskSession.Kind.DEPOSIT,Role.DEPOSIT,actual,false)){
                    return Progress.busy("正在存放本轮任务物品");
                }
                wait.choice++;return Progress.busy(wait.reason);
            }
            wait.slot++;wait.choice=0;return Progress.busy(wait.reason);
        }catch(ReadPending more){return Progress.busy(wait.reason);}
        catch(BackpackChangedException|InventoryLogisticsAdapter.CandidateChangedException changed){
            if(pending!=null){throw changed;}
            retryBeforeWrite();space=null;invalidateSpaceReads();return Progress.busy("存放前实物改变，重新核对");
        }
    }

    private boolean outputWaiting,oneBatch,roundDone;
    private SerialRecipePlan.Batch yielded;
    private boolean forkReplan;
    private int forkId=-1,parentRecipe=-1,scanOffset;
    int parentRecipe(){return parentRecipe;}
    // 借出的配方保留在原计划中，直到该批真实收齐。下游依赖和同配方均不能越过它。
    private final Map<Integer,SerialRouteWorldPort> loans=new LinkedHashMap<>();
    private final Set<Integer> parentLoans=new LinkedHashSet<>();
    private long offerAfter;
    SerialRoute batchRoute(){return route;}
    ExecutionPlan batchPlan(){return plan;}
    int batchId(){return recipeBatch==null?-1:recipeBatch.recipeNodeId;}
    boolean canYield(){
        return guard!=null&&guard.verified()&&recipeBatch!=null&&!discarded&&pending==null&&walkingTo==null
                &&fluidPreparation==null&&itemPreparation==null&&!mergeNeeded&&inputCleanup==null&&fillSearch==null
                &&(space!=null?spaceWaiting()&&(!batchFeedStarted||confirmedInputs==batchInputs)
                        :guard.waiting()||outputWaiting&&confirmedInputs==batchInputs&&batchInputs>0);
    }
    boolean offerBatch(){
        if(!canYield()||yielded==recipeBatch&&sequence.getAsLong()<offerAfter){return false;}
        yielded=recipeBatch;offerAfter=sequence.getAsLong()+80;
        return true;
    }
    int ordinal(){return timing.source().ordinal;}
    void yieldTiming(){timing.overlap();}
    void resumeReads(){
        if(pending!=null||walkingTo!=null){throw new IllegalStateException("在途搬运不能切换");}
        if(guard!=null&&guard.verified()){guard.verifyAll();}
        timing.resumed();
        readBag=null;readSlots.clear();readFluids.clear();outputScanBag=null;combinationScan=null;fluidBatch=null;
        nextOutputCheck=Long.MIN_VALUE;outputWaiting=false;action="";access.discardReads();
    }
    // 父树缺其它材料时，只允许已在背包中的独立叶配方。实际缺口解除后父树照常重盘。
    private SerialRecipePlan.Result whileMissing;
    private Map<String,Long> requiredInBag;
    int readyParentRecipe(List<ExecutionPlan.Node> running){
        return readyParentRecipe(new ParallelLinks.Materials(running),id->true);
    }
    int readyParentRecipe(ParallelLinks.Materials running,java.util.function.IntPredicate available){
        if(whileMissing==null||recipeMissing==null||recipeBatch!=null||shortageCarried==null){return -1;}
        ParallelLinks.Materials prior=new ParallelLinks.Materials();
        for(int id:parentLoans){prior.add(this,id);}
        for(Map.Entry<Integer,Long> row:whileMissing.runs.entrySet()){
            int id=row.getKey();
            if(parentLoans.contains(id)||whileMissing.shortageProjection.contains(id)){continue;}
            ExecutionPlan.Node node=SerialRecipeConfiguration.recipe(plan,id);
            if(node==null||!node.dependencies.isEmpty()||node.inputsPerRun.isEmpty()||!node.catalysts.isEmpty()
                    ||!node.fluidInputsMbPerRun.isEmpty()||!node.verifiedItemAlternatives.isEmpty()
                    ||node.verifiedChanceOutput||node.multipleOutputs||recipes.containsKey(id)
                    ||whileMissing.slotInputAllocations.containsKey(id)){continue;}
            ParallelLinks.Materials candidate=new ParallelLinks.Materials();
            candidate.add(this,id);
            if(!candidate.separate(running)||!candidate.separate(prior)){continue;}
            boolean ready=true;
            for(Map.Entry<String,Long> input:node.inputsPerRun.entrySet()){
                String key=input.getKey();
                long need=Math.multiplyExact(row.getValue(),input.getValue());
                if(shortageCarried.getOrDefault(key,0L)-reservedBag.items.getOrDefault(key,0L)<need
                        ||whileMissing.missing.stream().anyMatch(m->!m.fluid&&key.equals(m.identity))){ready=false;break;}
            }
            if(ready&&route.recipes.group(id)!=null&&available.test(id)){return id;}
        }
        return -1;
    }
    List<SerialRoute.Node> groupNodes(int id){
        SerialRecipeConfiguration.Group group=route.recipes.group(id);
        List<SerialRoute.Node> nodes=new ArrayList<>();
        for(SerialRoute.Node node:route.nodes){if(group.nodeIds.contains(node.id)){nodes.add(node);}}
        return nodes;
    }
    void prepareParent(SerialRouteWorldPort parent,SerialRouteWorldPort waiting,int id){
        catalystPreferences=parent.catalystPreferences;
        SerialRecipePlan.Result usage=parent.whileMissing;
        if(usage==null||usage.shortageProjection.contains(id)||route!=parent.route||plan!=parent.plan
                ||!waiting.guard.available(route,parent.groupNodes(id),SerialRecipeConfiguration.recipe(plan,id))){
            throw new IllegalStateException("父任务切换条件已变化");
        }
        limitToBatch(waiting);
        if(parent.storage!=null){useStorage(parent.storage);}
        requiredInBag=new LinkedHashMap<>();
        long runs=usage.runs.get(id);
        SerialRecipeConfiguration.recipe(plan,id).inputsPerRun.forEach((key,each)->requiredInBag.put(key,Math.multiplyExact(runs,each)));
        recipeRuns.put(id,runs);
        recipeOutputDemand.put(id,usage.outputDemand.getOrDefault(id,0L));
        copyBudgets(usage.machineItemBudgets,machineItemBudgets);
        reservedBag.copyFrom(parent.reservedBag);ancestorBag.copyFrom(parent.ancestorBag);
        supplyParent=parent;shareLocations(parent);feedStatus=parent.feedStatus;monitor=parent.monitor;
        capacitiesFrozen=true;
        if(!parent.parentLoans.add(id)){throw new IllegalStateException("父任务批次已经借出");}
        parentRecipe=id;
    }
    int independentRecipe(){
        return independentRecipe(this,new ParallelLinks.Materials());
    }
    boolean needsReplan(){return surplusCollected||forkReplan;}
    int independentRecipe(SerialRouteWorldPort waiting,ParallelLinks.Materials foreign){
        if(!waiting.canYield()||needsReplan()||discarded||recipeBatch!=null&&!canYield()){return -1;}
        // 每次至多核查 64 个候选。未命中时继续后一段，仍核对全部前序依赖。
        if(scanOffset>=recipeRuns.size()){scanOffset=0;}
        int index=0;
        // 一次累计前序与所有在途配方的材料，避免每个候选重复遍历整个前缀。
        ParallelLinks.Materials occupied=new ParallelLinks.Materials();
        Set<Integer> required=new LinkedHashSet<>();
        for(int other:loans.keySet()){
            occupied.add(this,other);
            required.addAll(SerialRecipeConfiguration.recipe(plan,other).dependencies);
        }
        if(batchId()>=0){
            occupied.add(this,batchId());
            required.addAll(SerialRecipeConfiguration.recipe(plan,batchId()).dependencies);
        }
        for(Integer id:recipeRuns.keySet()){
            if(++index>scanOffset+64){scanOffset+=64;return -1;}
            if(id==batchId()||loans.containsKey(id)){continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);
            if(recipe==null){return -1;}
            ParallelLinks.Materials candidate=new ParallelLinks.Materials();
            candidate.add(this,id);
            if(index>scanOffset&&!required.contains(id)&&dependenciesReady(recipe)
                    &&candidate.separate(foreign)&&candidate.independent(occupied)&&canRelieve(id)){
                List<SerialRoute.Node> nodes=groupNodes(id);
                if(nodes.stream().anyMatch(n->n.kind.input())&&nodes.stream().noneMatch(n->n.kind.craft())
                        &&waiting.guard.available(route,nodes,recipe)){return id;}
            }
            required.addAll(recipe.dependencies);
            occupied.include(candidate);
        }
        scanOffset=0;
        return -1;
    }
    private boolean canRelieve(int id){
        if(space==null){return true;}
        try{return projectedSpace(buildBatch(id,recipeRuns.get(id)),space.before)>emptySlots(space.before);}
        catch(SerialRouteRun.NodeFailure ignored){return false;}
    }
    private boolean dependenciesReady(ExecutionPlan.Node recipe){
        if(recipe==null||!Collections.disjoint(recipe.dependencies,recipeRuns.keySet())){return false;}
        for(SerialRecipePlan.SlotInputDependency edge:slotInputDependencies){
            if(edge.recipeNodeId==recipe.id&&recipeRuns.containsKey(edge.producerNodeId)){return false;}
        }
        return true;
    }
    boolean readyBefore(int id,Set<Integer> earlier,ParallelLinks.Materials occupied){
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);
        if(!dependenciesReady(recipe)){return false;}
        ParallelLinks.Materials candidate=new ParallelLinks.Materials();
        candidate.add(this,id);
        for(Integer prior:earlier){
            ExecutionPlan.Node previous=SerialRecipeConfiguration.recipe(plan,prior);
            if(previous==null||prior==id||previous.dependencies.contains(id)||recipe.dependencies.contains(prior)){return false;}
        }
        return candidate.independent(occupied);
    }
    void limitToBatch(SerialRouteWorldPort owner){
        owner.guard.verifyOwners();
        guard.join(owner.guard);oneBatch=true;
        if(owner.ledger!=null){shareLocations(owner);}
    }
    void borrowBatch(SerialRouteWorldPort owner,int id){
        borrowBatch(owner,id,owner,new ParallelLinks.Materials());
    }
    void borrowBatch(SerialRouteWorldPort owner,int id,SerialRouteWorldPort waiting,ParallelLinks.Materials foreign){
        catalystPreferences=owner.catalystPreferences;
        if(owner.storage!=null){useStorage(owner.storage);}
        if(owner.plan!=plan||owner.route!=route||id!=owner.independentRecipe(waiting,foreign)||id<0||!recipeRuns.isEmpty()){
            throw new IllegalArgumentException("并行批次不属于当前可执行计划");
        }
        limitToBatch(waiting);
        forkId=id;
        shareLocations(owner);
        feedStatus=owner.feedStatus;monitor=owner.monitor;
        ancestorBag.copyFrom(owner.ancestorBag);reservedBag.copyFrom(owner.reservedBag);
        supplyParent=owner;
        inputFluidCredits=owner.inputFluidCredits;inputFluidIdentities=owner.inputFluidIdentities;
        countedStock=owner.countedStock;countedDrawers=owner.countedDrawers;carrierStock=owner.carrierStock;
        displacedInputs=owner.displacedInputs;
        itemLocations=owner.itemLocations;fluidLocations=owner.fluidLocations;
        recipeRuns.put(id,owner.recipeRuns.get(id));
        if(owner.recipeOutputDemand.containsKey(id)){recipeOutputDemand.put(id,owner.recipeOutputDemand.get(id));}
        if(owner.slotInputAllocations.containsKey(id)){slotInputAllocations.put(id,owner.slotInputAllocations.get(id));}
        slotInputDependencies.addAll(owner.slotInputDependencies);
        for(String key:route.recipes.group(id).nodeIds){
            Map<String,Long> prior=owner.confirmedSlotInputRuns.get(key);
            if(prior!=null){confirmedSlotInputRuns.put(key,new LinkedHashMap<>(prior));}
        }
        copyBudgets(owner.machineItemBudgets,machineItemBudgets);
        copyBudgets(owner.machineFluidBudgets,machineFluidBudgets);
        if(owner.recipeItemBudgets.containsKey(id)){recipeItemBudgets.put(id,new LinkedHashMap<>(owner.recipeItemBudgets.get(id)));}
        capacitiesFrozen=true;
        owner.loans.put(id,this);
    }
    void acceptBatch(SerialRouteWorldPort done){
        int id=done.forkId;
        if(id<0||loans.get(id)!=done||!done.roundDone||!recipeRuns.containsKey(id)||done.plan!=plan||done.route!=route||done.pending!=null){
            throw new IllegalStateException("并行批次尚无完整收货回执");
        }
        // 回写该批真实剩余预算，不能用计划产量提前抵扣。
        if(done.recipeRuns.containsKey(id)){recipeRuns.put(id,done.recipeRuns.get(id));}else{recipeRuns.remove(id);}
        if(done.recipeOutputDemand.containsKey(id)){recipeOutputDemand.put(id,done.recipeOutputDemand.get(id));}
        else{recipeOutputDemand.remove(id);}
        if(done.machineItemBudgets.containsKey(id)){machineItemBudgets.put(id,done.machineItemBudgets.get(id));}
        if(done.machineFluidBudgets.containsKey(id)){machineFluidBudgets.put(id,done.machineFluidBudgets.get(id));}
        confirmedSlotInputRuns.putAll(done.confirmedSlotInputRuns);
        loans.remove(id);
        surplusCollected|=done.forkReplan;
        if(recipeBatch==null&&loans.isEmpty()){advancePlan();}
        done.forkId=-1;yielded=null;
    }

    // 超收后先等所有在途回执，不能清除其它批的预算或按半成品重排。
    private void advancePlan(){
        if(surplusCollected||incidentalRound){
            continuation.clear();recipeRuns.clear();recipeOutputDemand.clear();recipeStock=null;confirmedSlotInputRuns.clear();
        }else if(recipeRuns.isEmpty()&&!continuation.isEmpty()){
            recipeRuns.putAll(continuation.removeFirst());
        }
    }

    private int confirmedInputs,batchInputs;
    private boolean batchFeedStarted,batchFeedConfirmed;
    private int preWriteChanges,catalystReadRetries;
    private boolean returningCollected;
    private void retryBeforeWrite(){
        if(++preWriteChanges>MAX_BACKPACK_REFRESH){throw new IllegalStateException("写入前背包或候选槽持续变化，复核三次仍未稳定，本次动作未执行");}
    }
    private String machineName="";
    private FeedStatus feedStatus=new FeedStatus();

    private void describe(Endpoint endpoint,String operation){
        if(endpoint!=target||!operation.equals(action)){monitor.target(operation,endpoint,nodeId==null?"":machineName);}
        target=endpoint;action=operation;
    }

    private boolean reach(Endpoint endpoint,String operation)throws Exception {
        describe(endpoint,operation);
        if(access.reach(endpoint)){runStock.last=endpoint;return true;}
        timing.walk();
        timing.station(endpoint.x,endpoint.y,endpoint.z,operation);
        walkingTo=endpoint;
        return false;
    }

    // 只有显式仓储读取可跳站。同一方块的机器输入、收货或电路动作仍须到达。
    private Endpoint walkingStore;
    private TaskConfiguration.FluidBinding walkingTank;
    private boolean skipped(int group){
        return storage!=null&&group<storageGroups&&storage.skipped(sources.get(group).get(0));
    }
    private boolean skipped(TaskConfiguration.FluidBinding source){
        return storage!=null&&source.role==Role.SOURCE&&storage.skipped(source);
    }
    private boolean reachSource(int group,Endpoint at,String operation)throws Exception {
        if(storage==null||group>=storageGroups){return reach(at,operation);}
        return visitStorage(at,sources.get(group).get(0),null,operation);
    }
    private boolean visitStorage(Endpoint at,Endpoint item,TaskConfiguration.FluidBinding tank,String operation)throws Exception {
        try{
            if(reach(at,operation)){return true;}
            walkingStore=item;walkingTank=tank;
        }catch(IllegalArgumentException|IllegalStateException failure){
            skipWalk(at,item,tank,failure);
        }
        return false;
    }
    private void skipWalk(Endpoint at,Endpoint item,TaskConfiguration.FluidBinding tank,RuntimeException failure)throws Exception {
        if(item==null&&tank==null||pending!=null||!StorageUnavailable.walking(failure)){throw failure;}
        access.releaseStorageWalk(at);
        unverified(item,tank,failure.getMessage());
    }
    private void unverified(Endpoint item,TaskConfiguration.FluidBinding tank,String reason){
        if(item!=null){storage.unavailable(item,reason);}else{storage.unavailable(tank,reason);}
        access.discardReads();readBag=null;readSlots.clear();readFluids.clear();resetSourceObservation();
        itemPreparation=null;combinationScan=null;outputScanBag=null;outputCarrierSlot=0;
        if(recipeStock!=null&&recipeStock.backpack!=null){
            // 补料取货前原来源消失，不能继续按已失效的原料总量决定是否还要制作。
            recipeStock=null;sourceIndex=0;
        }
    }
    private boolean finishWalk()throws Exception {
        if(walkingTo==null){return true;}
        // 行走途中可能因背包变化而重新选站。原站先确认到达、释放输入并经服务端复核。
        try{
            if(!access.reach(walkingTo)){return false;}
            runStock.last=walkingTo;
        }catch(IllegalArgumentException|IllegalStateException failure){
            skipWalk(walkingTo,walkingStore,walkingTank,failure);
        }
        timing.arrived();
        walkingTo=null;walkingStore=null;walkingTank=null;
        return true;
    }

    @Override public Map<String,String> failureDetails(){
        Map<String,String> facts=failureFacts(machineName(nodeId));
        if(!action.isEmpty()){facts.put("failureAction",action);}
        if(storage!=null){
            String note=storage.shortage("");
            if(!note.isEmpty()){facts.put("unverifiedStorage",note);}
        }
        if(target!=null){facts.put("failureTarget","("+target.x+","+target.y+","+target.z+")");}
        return facts;
    }
    private Map<String,String> failureFacts(String machine){
        Map<String,String> facts=new LinkedHashMap<>();
        facts.put("feedConfirmed",Boolean.toString(feedStatus.confirmed));
        facts.put("feedState",!feedStatus.awaiting.isEmpty()?"UNKNOWN":feedStatus.confirmed?"CONFIRMED":"NONE");
        // 全轮共享已投提醒。只用本执行端当前批次的实物回执判断该批，不把预装原料算成投料。
        if(returningCollected){facts.put("batchFeedState","COLLECTED");}
        else if(route.recipes!=null){
            facts.put("batchFeedState",recipeBatch==null?"NONE":feedStatus.awaiting.contains(pending)?"UNKNOWN":
                    batchFeedConfirmed?"CONFIRMED":"NONE");
        }
        if(!machine.isEmpty()){facts.put("failureMachine",machine);}
        return facts;
    }
    @Override public Map<String,String> batchFailureDetails(int recipeNodeId,SerialRoute.Node node){
        // 预检或首条检查点失败时，最近访问的仓储和上批机器均不是本批的操作地点。
        SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.group(recipeNodeId);
        Map<String,String> facts=failureFacts(machineName(group));
        if(group!=null&&recipeNodeId!=batchId()){facts.put("batchFeedState","NONE");}
        if(group==null){return facts;}
        String products=failureProductPath(group);
        if(!products.isEmpty()){facts.put("failureProduct",products);}
        // 无法定位单步时，只在整组材料入口均指向同一方块时显示坐标。
        String position=null;
        for(String id:group.nodeIds){
            Integer index=routePositions.get(id);
            if(index==null){continue;}
            SerialRoute.Node step=route.nodes.get(index);
            if(node==null?!step.kind.input():!node.id.equals(id)){continue;}
            Endpoint station=step.fluid==null?step.item:fluidPosition(step.fluid);
            if(station==null){continue;}
            String coordinate="("+station.x+","+station.y+","+station.z+")";
            if(position!=null&&!position.equals(coordinate)){return facts;}
            position=coordinate;
        }
        if(position!=null){facts.put("failureTarget",position);}
        return facts;
    }
    private String failureProducts(SerialRecipeConfiguration.Group group){
        Set<String> products=new LinkedHashSet<>();
        for(String identity:group.itemOutputs.keySet()){products.add(resourceLabel(identity));}
        for(String identity:group.fluidOutputs.keySet()){products.add(resourceLabel(identity));}
        for(String id:group.nodeIds){
            Integer index=routePositions.get(id);
            if(index==null){continue;}
            SerialRoute.Node node=route.nodes.get(index);
            if(node.kind==SerialRoute.Kind.ITEM_OUTPUT&&node.identity!=null){
                String name=GameDisplayNames.item(node.identity).name;
                if("未知物品".equals(name)){name=TreeCaptureDiagnostics.identity(node.identity);}
                products.add(name);
            }else if(node.kind==SerialRoute.Kind.FLUID_OUTPUT&&node.identity!=null){
                String name=GameDisplayNames.fluid(node.identity).name;
                if("未知流体".equals(name)){name=TreeCaptureDiagnostics.identity(node.identity);}
                products.add(name);
            }else if(node.collection!=null){
                for(SerialRoute.Resource resource:node.collection.resources){
                    if(!resource.fluid&&node.kind!=SerialRoute.Kind.COLLECT_OUTPUT){continue;}
                    GameDisplayNames.Display display=GameDisplayNames.resource(resource.identity);
                    String name=display.name;
                    if("未知物品".equals(name)||"未知流体".equals(name)){name=TreeCaptureDiagnostics.identity(resource.identity);}
                    products.add(name);
                }
            }
        }
        return String.join("、",products);
    }
    private String failureProductPath(SerialRecipeConfiguration.Group group){
        String current=failureProducts(group);
        if(current.isEmpty()){return "";}
        ExecutionPlan.Step currentStep=null;
        for(ExecutionPlan.Step step:plan.treeSteps){if(step.node.id==group.recipeNodeId){currentStep=step;break;}}
        if(currentStep==null||currentStep.node.dependencies.isEmpty()){return "合成树 → "+current;}
        Set<String> parents=new LinkedHashSet<>();
        for(Integer dependency:currentStep.node.dependencies){
            for(ExecutionPlan.Step step:plan.treeSteps){
                if(step.node.id==dependency){parents.add(resourceLabel(step.node.output));break;}
            }
        }
        return parents.isEmpty()?"合成树 → "+current:"合成树 → "+String.join("、",parents)+" → "+current;
    }
    private String machineName(String id){
        SerialRecipeConfiguration.Group group=route.recipes==null||id==null?null:route.recipes.groupFor(id);
        return machineName(group);
    }
    private static String machineName(SerialRecipeConfiguration.Group group){
        if(group!=null){
            try{
                com.google.gson.JsonObject recipe=com.google.gson.JsonParser.parseString(group.recipeKey).getAsJsonObject();
                if(recipe.has("handlerName")&&recipe.get("handlerName").isJsonPrimitive()){
                    return recipe.get("handlerName").getAsString();
                }
            }catch(RuntimeException ignored){/* 旧配方键可能没有机器名称，仍保留实际站点。 */}
        }
        return "";
    }
    private final SerialRouteRun.Missing supplyGoal;
    private long supplyObserved=-1;
    private final Map<String,SerialRoute.Node> recipeBatchNodes=new LinkedHashMap<>();
    private final Map<Integer,Long> recipeRuns=new LinkedHashMap<>();
    private final Deque<Map<Integer,Long>> continuation=new ArrayDeque<>();
    private final Map<Integer,Long> recipeOutputDemand=new LinkedHashMap<>();
    private final Map<Integer,List<SlotCandidateAllocator.Result>> slotInputAllocations=new LinkedHashMap<>();
    private final List<SerialRecipePlan.SlotInputDependency> slotInputDependencies=new ArrayList<>();
    private final Map<String,String> confirmedSlotInputIdentities=new LinkedHashMap<>();
    private final Map<String,Map<String,Long>> confirmedSlotInputRuns=new LinkedHashMap<>();
    private final Map<String,Set<String>> attemptedSlotCandidates=new LinkedHashMap<>();
    private final Map<Integer,Map<String,Long>> recipeItemBudgets=new LinkedHashMap<>();
    private final Map<Integer,Map<String,Map<String,Long>>> machineItemBudgets=new LinkedHashMap<>();
    private final Map<Integer,Map<String,Map<String,Long>>> machineFluidBudgets=new LinkedHashMap<>();
    private final Map<Integer,Set<Integer>> brokenToolCells=new LinkedHashMap<>();
    private final Map<Integer,Long> confirmedRecipeCrafts=new LinkedHashMap<>();
    private SerialRecipePlan.Batch inspectedOutputBatch;
    private int outputCheckNode,outputCheckPort;
    private final Set<String> clearedBeforeFeed=new LinkedHashSet<>();
    private SerialRecipePlan.Batch recipeBatch;
    private long chanceCollected;
    private boolean chanceBatchCertified;
    private Endpoint heldChanceStation;
    private Endpoint alternativeBatchStation;
    private Endpoint fluidCatalystBatchStation;
    private Map<String,Object> lastChanceReceipt;
    private Future<Void> chanceClearFile;
    private SerialRouteRun.Missing recipeMissing;
    private RecipeStock recipeStock;
    private SerialRunStock runStock=new SerialRunStock();
    private CatalystRunFile.Slots catalystSlots=new CatalystRunFile.Slots();
    private static final class CarrierReservations {
        final Set<SerialRouteWorldPort> active=new LinkedHashSet<>();
        final Set<ChainStock.Bag> later=new LinkedHashSet<>();
    }
    private CarrierReservations carrierReservations;
    void trackReservations(Map<String,ChainStock.Bag> reservations){
        carrierReservations=new CarrierReservations();
        carrierReservations.active.add(this);
        carrierReservations.later.addAll(reservations.values());
        for(ChainStock.Bag branch:reservations.values()){
            if(branch.parentStorage()!=null){carrierReservations.later.add(branch.parentStorage());}
        }
    }
    void shareLocations(SerialRouteWorldPort parent){
        if(episode.equals(parent.episode)&&route.worldKey.equals(parent.route.worldKey)
                &&route.dimension==parent.route.dimension&&route.playerUuid.equals(parent.route.playerUuid)){
            runStock=parent.runStock;ledger=parent.ledger;
            catalystSlots=parent.catalystSlots;
            if(checkpoint!=null){checkpoint.join(catalystSlots);}
            if(parent.carrierReservations!=null){
                carrierReservations=parent.carrierReservations;
                carrierReservations.active.add(this);
            }
        }
    }
    private ChainStock preflight;
    private ChainStock.View preflightSources;
    private Map<Integer,Long> preflightDemands;
    private SerialRecipePlan.Result preflightResult;
    private boolean reusableSample;
    private long sampledAt,repeatUntil=-1;
    private int backpackFailures,refreshSlot=-1;
    private boolean freshBackpack;
    private static final int MAX_BACKPACK_REFRESH=3;
    private final boolean fluidTree;
    private CarrierStock carrierStock=new CarrierStock();
    private final Deque<Integer> newCarrierStores=new ArrayDeque<>();
    private List<TaskRuntime.Slot> checkingCarriers;
    private static final class CarrierStock {
        final Map<String,Contents> contents=new LinkedHashMap<>();
        final Map<String,StockSlot> slots=new LinkedHashMap<>();
        final Map<String,Long> drainable=new LinkedHashMap<>();
        // 整件原料从全树计划继承，只有确认消耗才扣减。已从预留之外取回的载体仍可就地使用。
        final Map<String,Long> committed=new LinkedHashMap<>(),borrowed=new LinkedHashMap<>();
        void consume(String item,long count){
            committed.computeIfPresent(item,(key,left)->Math.max(0L,left-count));
            useCarrier(item,count);
        }
        void useCarrier(String item,long count){
            borrowed.computeIfPresent(item,(key,left)->left<=count?null:left-count);
        }

        void taken(TransferIntent transfer){
            String id=transfer.source.stockSlotId();
            StockSlot source=slots.get(id);
            if(source==null||!source.row.item.equals(transfer.item)){return;}
            long left=Math.min(transfer.sourceExpectedAfter,source.row.count-transfer.count);
            if(left<=0){slots.remove(id);}
            else{slots.put(id,new StockSlot(source.group,new TaskRuntime.Slot(source.row.endpoint,
                    transfer.item,left,source.row.slotLimit,source.row.stackLimit)));}
        }
        int usable(String item,int count,long assigned){
            Long budget=drainable.get(item);
            return budget==null?count:(int)Math.min(count,Math.max(0L,budget-assigned));
        }
    }
    // 同一实物既可能是仓储，也可能是输出。盘点已抵扣的部分不能再次作为本批增量结算。
    private Map<String,Long> inputFluidCredits=new LinkedHashMap<>();
    private Map<String,String> inputFluidIdentities=Collections.emptyMap();
    private final Map<String,Long> retainedByNode=new LinkedHashMap<>();
    private final Map<String,Integer> retainedAmounts=new LinkedHashMap<>();
    private int retainedTankIndex=-1;
    private long settlingCredit;
    private Map<String,Long> countedStock=Collections.emptyMap();
    private Map<String,String> countedDrawers=Collections.emptyMap();
    private long countedAt(Endpoint point,String item){
        String address=point.physicalSlotId();
        return countedStock.getOrDefault(countedDrawers.getOrDefault(address,address)+"|item|"+item,0L);
    }
    private final ChainStock.Bag inheritedSources=new ChainStock.Bag();
    private ChainStock.Bag countedSources=inheritedSources;
    private final Set<String> supplyCarriers=new LinkedHashSet<>();
    private final ChainStock.Bag ancestorBag=new ChainStock.Bag(),supplyBag=new ChainStock.Bag();
    private ChainStock.Bag reservedBag=new ChainStock.Bag();
    private ChainStock.Bag ownStorage;
    private final Map<String,Long> countedMigration=new LinkedHashMap<>();
    private final Map<String,Long> countedItemMigration=new LinkedHashMap<>();
    private SerialRouteWorldPort supplyParent;
    private boolean checkReservedCarriers;
    private Map<String,Long> shortageCarried;
    void inheritSupplyStock(SerialRouteWorldPort parent){
        inheritSupplyStock(parent,null);
    }
    void inheritSupplyStock(SerialRouteWorldPort parent,ChainStock.Bag later){
        supplyParent=parent;
        feedStatus=parent.feedStatus;
        if(parent.carrierReservations==null){parent.trackReservations(Collections.emptyMap());}
        shareLocations(parent);
        if(carrierReservations==null){trackReservations(Collections.emptyMap());}
        if(supplyGoal!=null&&route.recipes!=null&&parent.shortageCarried!=null){
            // 缺口已经扣过父树的仓储和背包。检索链接期间的新到货只能抵扣，不能叠加成新目标。
            supplyRecipeTarget=Math.addExact(supplyGoal.amount,parent.shortageCarried.getOrDefault(supplyGoal.identity,0L));
        }
        ancestorBag.copyFrom(parent.supplyBag);
        if(later!=null){
            if(parent.ownStorage!=later.parentStorage()){
                parent.ownStorage=later.parentStorage();
                parent.recordClaimedMigration();
            }
            ancestorBag.includeBranch(later,parent.countedMigration,parent.countedItemMigration,parent.ancestorBag);
        }
        inheritedSources.copyFrom(parent.countedSources);
    }
    // 只抵消父树最近一次实盘已经计入的同一笔迁移。其它祖先、后续兄弟及盘点之后新移入的仍须保护。
    private void recordClaimedMigration(){
        countedMigration.clear();
        countedItemMigration.clear();
        if(ownStorage==null){return;}
        ownStorage.items.forEach((id,moved)->{
            long claimed=supplyBag.items.getOrDefault(id,0L)-ancestorBag.items.getOrDefault(id,0L);
            if(claimed>0){countedItemMigration.put(id,Math.min(claimed,moved));}
        });
        ownStorage.fluids.forEach((id,moved)->{
            long claimed=supplyBag.fluids.getOrDefault(id,0L)-ancestorBag.fluids.getOrDefault(id,0L);
            if(claimed>0){countedMigration.put(id,Math.min(claimed,moved));}
        });
    }
    private static final class RecipeStock {
        int inputIndex;
        boolean sufficient;
        final Map<String,GenericFluidPort.Tank> rawInputs=new LinkedHashMap<>(),inputs=new LinkedHashMap<>();
        final Set<String> separateInputs=new LinkedHashSet<>();
        final Map<String,String> inputKeys=new LinkedHashMap<>();
        final Map<String,DisplacedInput> displaced=new LinkedHashMap<>();
        Deque<DisplacedInput> toCheck;
        List<SerialRecipeCapacity.FluidCheck> inputChecks;
        final Deque<SerialRecipeCapacity.FluidCheck> checks=new ArrayDeque<>();
        final Set<String> checkedInputs=new LinkedHashSet<>();
        Map<String,Long> carriedFluids;
        // 只用于判断何时值得重新查背包，不能用估计量完成任务或分配库存。
        Map<String,Long> fluidHint;
        boolean coversFluids(Map<String,Long> goals){
            return fluidHint!=null&&goals.entrySet().stream().allMatch(goal->fluidHint.getOrDefault(goal.getKey(),0L)
                    >=goal.getValue()-fluids.getOrDefault(goal.getKey(),0L));
        }
        final CarrierStock carriers=new CarrierStock();
        // 纯物品分支可以顺路为后面的流体分支采样，但不能把内部流体算入自己的可用量。
        final Map<String,Contents> storeContents=new LinkedHashMap<>(),bagContents=new LinkedHashMap<>();
        boolean inspectedBag;
        final Map<String,Long> carrierCounts=new LinkedHashMap<>();
        final Map<String,Long> sharedCarriers=new LinkedHashMap<>();
        final Map<String,Long> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>();
        // 仅用于显示原始盘点量，预留不能篡改实物读数。
        final Map<String,Long> heldItems=new LinkedHashMap<>(),heldFluids=new LinkedHashMap<>(),heldTanks=new LinkedHashMap<>();
        final Map<String,Long> counted=new LinkedHashMap<>();
        final Map<String,Integer> locations=new LinkedHashMap<>();
        final Map<String,Integer> tanks=new LinkedHashMap<>();
        boolean checkedBag,outputsOrdered,partial,preferTank;
        // 仅记录本轮只读盘点中的失败。执行时的到达、取料、投料与收货不能走跳站逻辑。
        final StorageUnavailable.Impact unavailable=new StorageUnavailable.Impact();
        int readingItem=-1,readingTank=-1;
        GenericFluidPort.Observation outputProbe;
        boolean readingCapacity,readingBound;
        // 只在此次只读盘点中保留现场回退决定。分片和导航未完成时不能切换读取路径。
        final Set<String> localMachineReads=new LinkedHashSet<>();
        final Set<Integer> deferredItems=new LinkedHashSet<>();
        // 执行阶段补查未知仓时，只在同一次盘点的重算之间保留已到站仓的原始读数。
        ChainStock localReadings;
        final Map<String,TaskConfiguration.FluidBinding> deferredFluids=new LinkedHashMap<>();
        final Map<Integer,String> deferredInputs=new LinkedHashMap<>();
        GenericFluidPort.Address surveying;
        boolean[] liquidVisits;
        int[] pairedThrough;
        int portStart;
        boolean nextLiquid(){
            if(!outputsOrdered){return pairedThrough!=null&&fluid<pairedThrough[group];}
            return liquidVisits!=null&&fluid<tankOrder.length&&liquidVisits[group-portStart+fluid];
        }
        long supplyNeed;
        int[] itemOrder,tankOrder;
        final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<>();
        final Map<String,String> drawerKeys=new LinkedHashMap<>();
        final ChainStock.Bag observed=new ChainStock.Bag();
        final List<TaskRuntime.Slot> observedItems=new ArrayList<>();
        final List<TaskRuntime.Slot> observedOutputs=new ArrayList<>();
        final Map<String,String> observedFluids=new LinkedHashMap<>();
        String storageKey;
        boolean overlapping;
        int group,fluid;
        void finishSearch(ChainStorage storage){
            sufficient=true;
            partial|=group<itemOrder.length||fluid<tankOrder.length||storage!=null&&storage.nextTank()!=null;
            outputsOrdered=true;
            group=itemOrder.length;fluid=tankOrder.length;
        }
        List<TaskRuntime.Slot> checking;
        List<Stack> backpack;
    }

    SerialRouteWorldPort(Access access,LongSupplier sequence,SerialRoute route,ExecutionPlan plan,String episode,StationBindings saved){
        this(access,sequence,route,plan,episode,saved,null);
    }
    SerialRouteWorldPort(Access access,LongSupplier sequence,SerialRoute route,ExecutionPlan plan,String episode,StationBindings saved,
            SerialRouteRun.Missing supplyGoal){
        this(access,sequence,route,plan,episode,saved,supplyGoal,Collections.emptyList());
    }

    SerialRouteWorldPort(Access access,LongSupplier sequence,SerialRoute route,ExecutionPlan plan,String episode,StationBindings saved,
            SerialRouteRun.Missing supplyGoal,List<WorkbenchSelection> recipes){
        this(access,sequence,route,plan,episode,saved,supplyGoal,recipes,null,null);
    }

    SerialRouteWorldPort(Access access,LongSupplier sequence,SerialRoute route,ExecutionPlan plan,String episode,StationBindings saved,
            List<WorkbenchSelection> recipes,CatalystRunFile checkpoint,CatalystOperations catalystOperations){
        this(access,sequence,route,plan,episode,saved,null,recipes,checkpoint,catalystOperations);
    }

    SerialRouteWorldPort(Access access,LongSupplier sequence,SerialRoute route,ExecutionPlan plan,String episode,StationBindings saved,
            SerialRouteRun.Missing supplyGoal,List<WorkbenchSelection> recipes,CatalystRunFile checkpoint,CatalystOperations catalystOperations){
        this.access=access;this.sequence=sequence;this.route=route;this.episode=episode;snapshotId=plan.snapshotId;
        if(checkpoint==null){
            if(plan.hasPhysicalCatalysts()&&route.recipes==null){throw new IllegalArgumentException(ExecutionPlan.CATALYST_EXECUTION_UNAVAILABLE);}
            catalysts=Collections.emptyMap();
        }else{
            if(catalystOperations==null){throw new IllegalArgumentException("缺少催化剂实体操作端口");}
            catalysts=validateCatalystRoute(route,plan);
        }
        this.checkpoint=checkpoint;this.catalystOperations=catalystOperations;
        if(checkpoint!=null){checkpoint.join(catalystSlots);}
        cleanupGroups=new LinkedHashMap<>(route.recipes==null?SerialInputCleanupPlan.build(resolvedCatalystRoute(route,catalysts)):Collections.emptyMap());
        for(int i=0;i<route.nodes.size();i++){routePositions.put(route.nodes.get(i).id,i);}
        this.plan=plan;
        fluidTree=route.recipes!=null&&plan.treeSteps.stream().anyMatch(step->!step.node.fluidInputsMbPerRun.isEmpty()
                ||step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
        for(WorkbenchSelection recipe:recipes){this.recipes.put(recipe.nodeId,recipe);}
        craftChain=route.nodes.stream().anyMatch(node->node.kind.craft())?new SerialCraftChain(plan,this.recipes):null;
        this.supplyGoal=supplyGoal;
        if(supplyGoal!=null&&!supplyGoal.fluid&&plan.stockOnlyTargets.keySet().stream()
                .anyMatch(id->supplyGoal.identity.equals(plan.stockOnlyNodes.get(id)))){
            throw new IllegalArgumentException("仅从现货供应的目标不能作为自动补料路线");
        }
        revision=saved==null?0:saved.revision;
        if(supplyGoal!=null){
            // 目标是父节点当前仍需的总量，背包中已经够用的部分抵扣本次补料。
            (supplyGoal.fluid?fluidGoals:itemGoals).put(supplyGoal.identity,supplyGoal.remaining);
        }else for(ExecutionPlan.Step step:plan.treeSteps){
            if(plan.treeRoots.contains(step.node.id)&&step.node.target>0){
                Map<String,Long> goals=step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB?fluidGoals:itemGoals;
                goals.merge(step.node.output,step.node.target,Math::addExact);
            }
        }
        for(int slot=0;slot<36;slot++){bag.add(Endpoint.player(route.worldKey,route.dimension,route.playerUuid,NearbyInventoryAdapter.BACKPACK,1,slot));}
        monitor.goals(itemGoals,fluidGoals);
        appearanceGoal=findAppearanceGoal();
        configureSources(new ChainStorage(saved==null?Collections.emptyList():Collections.singletonList(saved)));
    }

    List<WorkbenchSelection> workbenchSelections(){return new ArrayList<>(recipes.values());}
    WorkbenchSelection workbenchSelection(int id){return recipes.get(id);}

    void useStorage(ChainStorage shared){
        if(preflight!=null||recipeStock!=null||pending!=null||recipeBatch!=null||nodeId!=null||!recipeRuns.isEmpty()){
            throw new IllegalStateException("不能在盘点或搬运过程中替换共享仓储");
        }
        shared.requireContext(route.worldKey,episode,route.playerUuid,route.dimension);
        storage=shared;
        configureSources(shared);
    }
    // 仅在玩家改变补料选择且整条调用链已停在缺口时切换。保留原批次、回执及库存预留。
    void replaceStorageAtShortage(ChainStorage shared){
        if(preflight!=null||recipeStock!=null||pending!=null||fluidPreparation!=null||itemPreparation!=null
                ||mergeNeeded||walkingTo!=null){throw new IllegalStateException("已有在途操作，不能切换共享仓储");}
        shared.requireContext(route.worldKey,episode,route.playerUuid,route.dimension);
        Set<String> checked=new LinkedHashSet<>();
        boolean checkCarriers=fluidTree&&recipeBatch!=null;
        if(checkCarriers){
            Set<Integer> outstanding=new LinkedHashSet<>(newCarrierStores);
            for(int i=0;i<storageGroups;i++){
                if(!outstanding.contains(i)&&!skipped(i)){checked.add(ChainStock.storageKey(sources.get(i),true));}
            }
        }
        newCarrierStores.clear();checkingCarriers=null;
        continuation.clear();
        storage=shared;
        configureSources(shared);
        // 旧的组下标可能指向新仓库。只保留同端点、同布局和同面的已核实装液容器。
        Map<String,StockSlot> retained=new LinkedHashMap<>();
        Map<String,String> carrierKeys=new LinkedHashMap<>();
        carrierStock.slots.forEach((key,value)->carrierKeys.put(value.row.endpoint.physicalSlotId(),key));
        for(int i=0;i<storageGroups;i++){
            if(checkCarriers&&!checked.contains(ChainStock.storageKey(sources.get(i),true))){
                newCarrierStores.add(i);
                continue;
            }
            for(Endpoint point:sources.get(i)){
                String key=carrierKeys.get(point.physicalSlotId());
                StockSlot prior=carrierStock.slots.get(key);
                if(prior!=null&&point.toData().equals(prior.row.endpoint.toData())){
                    retained.put(key,new StockSlot(i,prior.row));
                }
            }
        }
        // 移除仓储时也要扣减排液额度。暂时的负值代表尚缺的完整件，新增槽必须先补足它。
        for(Map.Entry<String,StockSlot> entry:carrierStock.slots.entrySet()){
            if(retained.containsKey(entry.getKey())){continue;}
            TaskRuntime.Slot row=entry.getValue().row;
            carrierStock.drainable.computeIfPresent(row.item,(item,left)->Math.subtractExact(left,
                    availableCarriers(row,carrierStock.contents.get(item))));
        }
        carrierStock.slots.clear();carrierStock.slots.putAll(retained);
        itemLocations=new LinkedHashMap<>();fluidLocations=new LinkedHashMap<>();
        pickupGroup=-1;pickupNeeds=null;pickupTotals=null;pickupAlternates.clear();
        fluidPickupSource=0;fluidPickupGoals.clear();combinationScan=null;
        sourceIndex=0;resetSourceObservation();forgetCraftStock();
        access.discardReads();readBag=null;readSlots.clear();readFluids.clear();
    }

    private void configureSources(ChainStorage shared){
        remoteFallbackItemGroups.clear();remoteFallbackFluidSources.clear();
        localSurvey=null;localInputs.clear();
        configuredStorage=shared;shared.excludeMachines(route);
        sources.clear();outputStock.clear();
        sources.addAll(shared.items);
        storageGroups=sources.size();
        fluidOutputs.clear();
        if(route.recipes!=null){includeOutputs(fluidOutputs);}
        refreshTankSources(shared);
    }

    private final Map<String,TaskConfiguration.FluidBinding> fluidOutputs=new LinkedHashMap<>();
    private int surveyVersion;
    private void refreshTankSources(ChainStorage shared){
        surveyVersion=shared.surveyVersion();
        fluidSources.clear();
        Map<String,TaskConfiguration.FluidBinding> fluidEndpoints=new LinkedHashMap<>(shared.fluids);
        fluidOutputs.forEach(fluidEndpoints::putIfAbsent);
        fluidSources.addAll(fluidEndpoints.values());
    }

    private void includeOutputs(Map<String,TaskConfiguration.FluidBinding> fluids){
        Map<String,Endpoint> items=new LinkedHashMap<>();
        for(SerialRoute.Node node:route.nodes){
            SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
            if(group==null||!node.ready()){continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
            if(recipe==null||!recipe.recipeKey.equals(group.recipeKey)){continue;}
            if(node.kind==SerialRoute.Kind.ITEM_OUTPUT){
                for(String identity:outputCandidates(node)){addOutput(items,recipe,node.item,identity);}
            }else if(node.kind==SerialRoute.Kind.FLUID_OUTPUT){
                addFluidOutput(fluids,recipe,node.fluid,node.identity);
            }else if(node.kind.collection()){
                for(SerialRoute.Resource resource:node.collection.resources){
                    if(resource.fluid){
                        for(GenericFluidPort.Address port:node.collection.fluidPorts){
                            addFluidOutput(fluids,recipe,port,resource.identity);
                        }
                    }else{
                        for(Endpoint slot:node.collection.itemSlots){
                            for(String identity:outputCandidates(node,resource.identity)){addOutput(items,recipe,slot,identity);}
                        }
                    }
                }
            }
        }
        // 独立读指定的真实输出槽，不把整台机器当成共享仓储。
        List<Endpoint> ordered=new ArrayList<>(items.values());
        ordered.sort(java.util.Comparator.comparing(slot->Collections.disjoint(outputStock.get(sourceKey(slot)),itemGoals.keySet())));
        for(Endpoint slot:ordered){sources.add(Collections.singletonList(slot));}
    }

    private static String sourceKey(Endpoint slot){return slot.physicalSlotId()+"|"+slot.side;}
    private String outputReadKey(int group){
        List<Endpoint> points=sources.get(group);
        return ChainStock.outputKey(points,outputStock.get(sourceKey(points.get(0))));
    }
    static String tankReadKey(TaskConfiguration.FluidBinding binding){
        return binding.address.physicalOwnerId()+"|fluid|"+binding.fluidIdentity+"|side|"+binding.address.side;
    }
    // 仓储抽液与机器输出核实的范围不同。读证按用途隔离，实物预留仍按物理罐去重。
    static String tankSampleKey(TaskConfiguration.FluidBinding binding){
        return binding.role+"|"+tankReadKey(binding);
    }

    // 临时变更链接时先远读新授权位置。不能核实的位置保留给首次需要它的分支。
    boolean pollStorageRefresh(ChainStorage next)throws Exception{
        requireLive();
        GenericFluidPort.Address at=next.nextTank();
        if(at==null){return true;}
        try{
            next.surveyed(at,access.remoteStoredFluids(at,next.survey),null);
        }catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){
            next.deferSurvey(at);
        }
        return false;
    }

    private boolean survey(RecipeStock stock,GenericFluidPort.Address at)throws Exception{
        stock.surveying=at;
        boolean remote=at!=localSurvey;
        if(!remote&&!reach(fluidPosition(at),"核对流体仓储")){return false;}
        try{
            Map<String,GenericFluidPort.Observation> seen=remote?access.remoteStoredFluids(at,storage.survey)
                    :access.storedFluids(at,storage.survey);
            storage.surveyed(at,seen,preflight);
            if(at==localSurvey){localSurvey=null;}
        }catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){
            if(!remote){throw unavailable;}
            storage.deferSurvey(at);
            stock.partial=true;stock.surveying=null;return false;
        }
        stock.surveying=null;
        return true;
    }

    private boolean usableOutput(ExecutionPlan.Node recipe,String identity,boolean fluid){
        if(recipe.output.equals(identity)&&fluid==(recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){return true;}
        if(plan.unavailableRecipes.containsKey(recipe.id)){return false;}
        return (fluid?recipe.outputFluidsMbPerRun:recipe.outputItemsPerRun).containsKey(identity)
                ||!fluid&&(recipe.verifiedOutputAlternatives.contains(identity)||recipe.returnsPerRun.containsKey(identity));
    }

    private void addOutput(Map<String,Endpoint> items,ExecutionPlan.Node recipe,Endpoint slot,String identity){
        if(!usableOutput(recipe,identity,false)){return;}
        String key=sourceKey(slot);
        items.putIfAbsent(key,slot);
        outputStock.computeIfAbsent(key,ignored->new LinkedHashSet<>()).add(identity);
    }

    private void addFluidOutput(Map<String,TaskConfiguration.FluidBinding> fluids,ExecutionPlan.Node recipe,
            GenericFluidPort.Address port,String identity){
        if(!usableOutput(recipe,identity,true)){return;}
        fluids.putIfAbsent(identity+"|"+port.physicalOwnerId()+":"+port.side,
                new TaskConfiguration.FluidBinding(recipe.id,Role.OUTPUT,identity,port));
    }

    private boolean acceptsSource(int index,String identity){
        return index<storageGroups||outputStock.get(sourceKey(sources.get(index).get(0))).contains(identity);
    }

    private List<TaskRuntime.Slot> pollSource(int index,String identity)throws Exception{
        List<Endpoint> points=sources.get(index);
        if(index<storageGroups){
            try{return access.pollSourceSlots(points,identity);}
            catch(ReflectiveOperationException failure){return unreadableStore(index,failure);}
        }
        Endpoint point=points.get(0);
        return outputRows(index,identity,access.pollRead(point));
    }
    private List<TaskRuntime.Slot> outputRows(int index,String identity,TaskRuntime.Slot row){
        Endpoint point=sources.get(index).get(0);
        if(row==null){return null;}
        if(!point.toData().equals(row.endpoint.toData())){throw new IllegalStateException("已配置输出槽的地址或侧面变化");}
        if(preflight!=null){preflight.checkOutput(row);}
        if(row.count==0||!acceptsSource(index,row.item)||identity!=null&&!identity.equals(row.item)){return Collections.emptyList();}
        return Collections.singletonList(row);
    }

    private List<TaskRuntime.Slot> unreadableStore(int index,ReflectiveOperationException failure)throws ReflectiveOperationException {
        if(storage==null||index>=storageGroups||pending!=null||!StorageUnavailable.reading(failure)){throw failure;}
        unverified(sources.get(index).get(0),null,failure.getMessage());
        return null;
    }
    private GenericFluidPort.Observation inspectOutputTank(RecipeStock stock,TaskConfiguration.FluidBinding binding,
            String action)throws Exception {
        String key="output|"+tankReadKey(binding);
        if(!remoteFallbackFluidSources.contains(tankReadKey(binding))&&!stock.localMachineReads.contains(key)){
            try{
                GenericFluidPort.Observation seen=access.remoteFluid(binding.address,binding.fluidIdentity,false);
                validateOutputCapacity(binding,seen);
                return seen;
            }catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){
                if(preflight!=null&&stock.outputProbe==null){
                    stock.deferredFluids.put(tankReadKey(binding),binding);
                    stock.partial=true;stock.fluid++;return null;
                }
                stock.localMachineReads.add(key);
            }
        }
        return readSourceTank(binding,action,false);
    }
    private void validateOutputCapacity(TaskConfiguration.FluidBinding binding,GenericFluidPort.Observation seen){
        if(seen!=null&&binding.role==Role.OUTPUT){
            // 取异液时身份会换，实体授权仍由原配方和原端口给出。不能借用当前下游的输入容量。
            SerialRecipeConfiguration.Group group=route.recipes.group(binding.stepNodeId);
            SerialRecipeConfiguration.Capacity saved=group.capacities.get(
                    SerialRecipeConfiguration.fluidKey(binding.address,binding.fluidIdentity));
            if(saved==null){
                for(TaskConfiguration.FluidBinding original:fluidOutputs.values()){
                    if(original.stepNodeId==binding.stepNodeId&&original.address==binding.address){
                        saved=group.capacities.get(SerialRecipeConfiguration.fluidKey(binding.address,original.fluidIdentity));
                        break;
                    }
                }
            }
            SerialRecipeCapacity.requireFluid(saved,seen);
        }
    }
    private GenericFluidPort.Observation readSourceTank(TaskConfiguration.FluidBinding binding,String operation,
            boolean cache)throws Exception {
        Endpoint at=fluidPosition(binding.address);
        boolean store=storage!=null&&binding.role==Role.SOURCE;
        if(!(store?visitStorage(at,null,binding,operation):reach(at,operation))){return null;}
        try{
            GenericFluidPort.Observation seen=cache?readFluid(binding.address,binding.fluidIdentity,false)
                    :access.pollFluid(binding.address,binding.fluidIdentity,false);
            validateOutputCapacity(binding,seen);
            return seen;
        }catch(ReflectiveOperationException failure){
            if(!store||pending!=null||!StorageUnavailable.reading(failure)){throw failure;}
            unverified(null,binding,failure.getMessage());
            return null;
        }
    }

    private List<TaskRuntime.Slot> pollAllowedStock(int index,List<TaskRuntime.Slot> rows,CraftStock craft)throws Exception{
        return pollAllowedStock(index,rows,craft,false);
    }
    private List<TaskRuntime.Slot> pollAllowedStock(int index,List<TaskRuntime.Slot> rows,CraftStock craft,boolean remote)throws Exception{
        if(rows.isEmpty()){return Collections.emptyList();}
        List<TaskRuntime.Slot> allowed;
        try{
            allowed=remote?access.pollRemoteOutputAllowed(rows):craft==null||craft.sampledRecipe==null?access.pollCraftStockAllowed(rows)
                    :access.pollCraftStockAllowed(rows,craft.samples,craft.sampleIngredients);
        }catch(ReflectiveOperationException failure){
            if(index<storageGroups){return unreadableStore(index,failure);}
            if(!(failure instanceof InaccessibleStockSideException)){throw failure;}
            allowed=Collections.emptyList();
        }
        if(allowed==null||!allowed.isEmpty()||index<storageGroups){return allowed;}
        // 只有机器输出允许自动选面。每次只重试同一物理槽的一面，库存和许可均由原生接口复核。
        TaskRuntime.Slot row=rows.get(0);
        Endpoint saved=sources.get(index).get(0);
        if(saved.inventorySlots>0&&saved.side>=0){
            int side=row.endpoint.side==saved.side?0:row.endpoint.side+1;
            if(side==saved.side){side++;}
            if(side<6){
                rows.set(0,atSide(row,saved.inventorySlot(saved.inventorySlots,saved.slot,side)));
                return null;
            }
        }
        return allowed;
    }

    // 不改实物观察量、权限或回执，预留只限制当前任务可用的数量。
    // 父任务已按实盘抵扣缺口。整链预留与这批实物可能重叠，同一来源的补料只能用两者以外的新增量。
    private long availableItems(TaskRuntime.Slot row){
        // 借出的同树批次没有独立补料目标，沿用所属任务对已抵扣仓储的限制。
        if(supplyGoal==null&&supplyParent!=null){return supplyParent.availableItems(row);}
        long held=ancestorBag.heldItems(row);
        if(supplyGoal!=null&&(supplyGoal.fluid?supplyCarriers.contains(row.item):supplyGoal.identity.equals(row.item))){
            held=Math.max(held,inheritedSources.heldItems(row));
        }
        return Math.max(0L,row.count-held);
    }
    private int shareableMb(TaskRuntime.Slot row,Contents liquid){
        if(supplyGoal==null&&supplyParent!=null){return supplyParent.shareableMb(row,liquid);}
        // 作为补料目标时，父树已抵扣实物，不能通过整件搬运再次取得那一部分。
        if(supplyGoal==null||liquid==null||supplyGoal.identity.equals(supplyGoal.fluid?liquid.identity:row.item)){return 0;}
        return ancestorBag.shareable(row,liquid);
    }
    private long availableCarriers(TaskRuntime.Slot row,Contents liquid){
        return availableItems(row)+(shareableMb(row,liquid)>0?1:0);
    }
    private Set<ChainStock.Bag> outputReservations(){
        Set<ChainStock.Bag> bags=new LinkedHashSet<>();
        if(carrierReservations!=null){bags.addAll(carrierReservations.later);}
        for(SerialRouteWorldPort port:reservationPorts()){
            bags.add(port.ancestorBag);bags.add(port.reservedBag);bags.add(port.supplyBag);
        }
        return bags;
    }
    private Set<SerialRouteWorldPort> reservationPorts(){
        return carrierReservations==null?Collections.singleton(this):carrierReservations.active;
    }
    private void confirmOutputCleanup(TransferIntent move){
        String slot=move.source.stockSlotId();
        String key=slot+"|item|"+move.item;
        Set<Map<String,Long>> updated=Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Map<SerialRouteWorldPort,Long> goals=new LinkedHashMap<>();
        for(SerialRouteWorldPort port:reservationPorts()){
            if(updated.add(port.countedStock)&&port.countedStock.containsKey(key)){
                port.countedStock.computeIfPresent(key,(k,count)->Math.max(0L,count-move.count));
            }
            if(port.supplyGoal!=null&&!port.supplyGoal.fluid&&move.item.equals(port.supplyGoal.identity)
                    &&port.supplyRecipeTarget>=0){
                goals.put(port,port.heldGoal(slot,move.item));
            }
            port.inheritedSources.removeObserved(slot,move.item,move.sourceExpectedAfter);
            if(port.countedSources!=port.inheritedSources){
                port.countedSources.removeObserved(slot,move.item,move.sourceExpectedAfter);
            }
            port.access.discardGoalRead();
        }
        ChainStock.Bag.relocateItems(outputReservations(),slot,move.item,move.sourceExpectedAfter,move.count);
        // 父树已抵扣和跨分支预留可能重叠。按同一物理槽保护量的净减少调整补料目标。
        goals.forEach((port,prior)->{
            long migrated=Math.min(move.count,prior-port.heldGoal(slot,move.item));
            if(migrated>0){port.supplyRecipeTarget=Math.addExact(port.supplyRecipeTarget,migrated);}
        });
        LOG.info("event=output_cleanup_confirmed task="+taskId+" recipe="+batchId()+" target=("
                +move.source.x+","+move.source.y+","+move.source.z+") slot="+move.source.slot
                +" item="+TreeCaptureDiagnostics.identity(move.item)+" moved="+move.count+" remaining="+move.sourceExpectedAfter);
    }
    private long heldGoal(String slot,String item){
        return Math.max(ancestorBag.heldItem(slot,item),inheritedSources.heldItem(slot,item));
    }
    private void confirmCarrierChanges(Pending completed){
        if(carrierReservations==null||completed.itemResult==null&&completed.fluidResult==null&&completed.exchangeAfter==null){return;}
        TransferIntent move=completed.itemResult;
        if(move!=null&&move.kind==TaskSession.Kind.DEPOSIT){
            for(SerialRouteWorldPort port:carrierReservations.active){
                // 存入方可能只处理物品，不知道整件容器中的流体。由各流体分支到站判断。
                if(!port.fluidTree){continue;}
                for(int i=0;i<port.storageGroups;i++){
                    List<Endpoint> group=port.sources.get(i);
                    if(group.get(0).physicalInventoryId().equals(move.target.physicalInventoryId())
                            &&group.stream().anyMatch(move.target::sameInventorySlot)){
                        // 只登记待复查位置，不凭存入回执假定该面有取出权。
                        StockSlot prior=port.carrierStock.slots.remove(move.target.physicalSlotId());
                        if(prior!=null){
                            TaskRuntime.Slot row=prior.row;
                            long free=port.availableCarriers(row,port.carrierStock.contents.get(row.item));
                            port.carrierStock.drainable.computeIfPresent(row.item,(item,left)->Math.subtractExact(left,free));
                        }
                        // 存入面可能只许写，逐个复查已授权的面，读到的数量仍按物理槽去重。
                        if(!port.newCarrierStores.contains(i)){port.newCarrierStores.add(i);}
                    }
                }
            }
        }
        if(move!=null&&move.kind==TaskSession.Kind.TAKE){
            String slot=move.source.stockSlotId();
            Map<Long,Long> balances=ancestorBag.confirmedTake(slot,move.item,move.sourceExpectedAfter);
            if(!balances.isEmpty()){
                // 各分支有各自的库存视图。一次确认同时更新活动、挂起和未启动的分支，不能只沿父链更新。
                Set<ChainStock.Bag> bags=new LinkedHashSet<>(carrierReservations.later);
                for(SerialRouteWorldPort port:carrierReservations.active){
                    bags.add(port.ancestorBag);bags.add(port.reservedBag);bags.add(port.supplyBag);
                }
                bags.remove(ancestorBag);
                for(ChainStock.Bag other:bags){other.syncTake(slot,move.item,balances);}
            }
        }
        for(SerialRouteWorldPort port:carrierReservations.active){
            if(!port.ancestorBag.fluids.isEmpty()){port.checkReservedCarriers=true;}
        }
    }
    private long availableFluid(GenericFluidPort.Address address,String identity,long observed){
        if(supplyGoal==null&&supplyParent!=null){return supplyParent.availableFluid(address,identity,observed);}
        return availableFluid(ChainStock.inputKey(address,identity,false),identity,observed);
    }
    private long availableFluid(String physical,String identity,long observed){
        long held=ancestorBag.heldFluid(physical);
        if(supplyGoal!=null&&supplyGoal.fluid&&supplyGoal.identity.equals(identity)){
            held=Math.max(held,inheritedSources.heldFluid(physical));
        }
        return Math.max(0L,observed-held);
    }
    private boolean takeFrom(int index,TaskRuntime.Slot from,TaskRuntime.Slot to,long maximum,List<Stack> before)throws Exception{
        return takeFrom(index,from,to,maximum,before,null);
    }
    private boolean takeFrom(int index,TaskRuntime.Slot from,TaskRuntime.Slot to,long maximum,List<Stack> before,
            Contents liquid)throws Exception{
        if(!acceptsSource(index,from.item)){return false;}
        maximum=Math.min(maximum,index<storageGroups&&liquid!=null?availableCarriers(from,liquid):availableItems(from));
        if(maximum<=0){return false;}
        return index<storageGroups?move(from,to,maximum,TaskSession.Kind.TAKE,Role.SOURCE,before,false)
                :move(from,to,maximum,TaskSession.Kind.COLLECT,Role.OUTPUT,before,false);
    }

    static Map<String,CatalystRouteBindings.Stage> validateCatalystRoute(SerialRoute route,ExecutionPlan plan){
        if(route.catalystBindings.isEmpty()||!plan.hasPhysicalCatalysts()){
            throw new IllegalArgumentException("请先配置实体催化剂配方和机器槽");
        }
        if(route.recipes==null&&route.nodes.stream().anyMatch(node->node.kind!=SerialRoute.Kind.ITEM_INPUT&&!node.kind.circuit()&&!node.kind.catalyst()
                &&(!node.kind.collection()||!node.collection.fluidPorts.isEmpty()
                ||node.collection.resources.stream().anyMatch(resource->resource.fluid)))){
            throw new IllegalArgumentException("流体催化剂需要当前 NEI 配方分组；旧路线支持物品投料、物品共用收货和独立电路步骤");
        }
        Map<String,CatalystRouteBindings.Stage> stages=SerialRecipeConfiguration.catalystStages(plan,route);
        for(ExecutionPlan.Step step:plan.steps){
            if(route.recipes==null&&!step.node.catalysts.isEmpty()&&stages.values().stream().noneMatch(stage->stage.recipe.id==step.node.id)){
                throw new IllegalArgumentException("当前树有未绑定的实体催化剂配方");
            }
        }
        return stages;
    }

    static SerialRoute resolvedCatalystRoute(SerialRoute route,Map<String,CatalystRouteBindings.Stage> stages){
        if(route.catalystBindings.isEmpty()){return route;}
        return route.withCatalystBindings(executionCatalystBindings(route.nodes,stages));
    }

    private static List<CatalystRouteBindings.Binding> executionCatalystBindings(List<SerialRoute.Node> nodes,
            Map<String,CatalystRouteBindings.Stage> stages){
        Set<CatalystRouteBindings.Binding> bindings=new LinkedHashSet<>();
        for(SerialRoute.Node node:nodes){
            CatalystRouteBindings.Stage stage=stages.get(node.id);
            if(stage!=null){bindings.add(stage.binding);}
        }
        return new ArrayList<>(bindings);
    }

    @Override public Boolean goalMet() throws Exception {
        if(space!=null){
            if(finishWalk()){serviceSpace();}
            return null;
        }
        if(fillSearch!=null){
            if(finishWalk()){serviceFillCarrier();}
            return null;
        }
        if(oneBatch&&roundDone){return true;}
        if(requiredInBag!=null){
            if(goalReadRetries>0&&goalRetrySequence==sequence.getAsLong()){return null;}
            List<Stack> actual;
            try{
                actual=goalReadRetries==0?access.goalBackpack(bag):access.freshBackpack(bag);
                if(actual==null){return null;}
                access.requireBackpackCurrent();
                goalReadRetries=0;
            }catch(BackpackChangedException|FreshReadBudgetException changed){
                return retryGoalRead(changed);
            }
            for(Map.Entry<String,Long> row:requiredInBag.entrySet()){
                if(bagAmount(actual,row.getKey())-reservedBag.items.getOrDefault(row.getKey(),0L)<row.getValue()){return true;}
            }
            requiredInBag=null;access.discardReads();
        }
        timing.inventory(false);
        Boolean result=checkGoalStock();
        if(result!=null){timing.inventoryDone();}
        if(Boolean.FALSE.equals(result)&&recipeBatch!=null&&guard!=null&&!guard.enter(route,recipeBatch,sequence.getAsLong(),
                SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId))){
            timing.machineWaiting();
            describe(null,guard.reason());
            return null;
        }
        if(result!=null){timing.machineReady();}
        if(Boolean.TRUE.equals(result)&&!oneBatch){monitor.satisfied();}
        return result;
    }
    private Boolean checkGoalStock()throws Exception {
        requireActive();
        if(repeatUntil>=0){
            if(sequence.getAsLong()>repeatUntil){recipeStock=null;access.discardReads();}
            repeatUntil=-1;
        }
        if(!finishWalk()){return null;}
        if(pending==null){describe(null,"核对库存");}
        if(route.recipes!=null){
            try{return recipeGoalMet();}
            catch(ReadPending waiting){return null;}
            catch(BackpackChangedException|FreshReadBudgetException changed){
                // 正式执行前也会重做一次库存判断。不得把写入、回执或已有批次送回盘点重试。
                if(recipeBatch!=null||pending!=null||itemPreparation!=null||fluidPreparation!=null){throw changed;}
                if(checkpoint!=null){
                    CatalystLedger.Snapshot saved=checkpoint.poll();
                    if(saved==null||saved.pending!=null){throw changed;}
                }
                if(!recipeRuns.isEmpty()){
                    // 计划已经扣过预留，只重试尚未派发的批次容量，不重新计算已完成的批次。
                    batchCapacity=null;combinationScan=null;
                    return retryGoalRead(changed);
                }
                if(recipeStock!=null&&refreshStockBag(changed)){return null;}
                throw changed;
            }
        }
        long observed=sequence.getAsLong();
        if((goalReadWaiting||goalReadRetries>0)&&goalRetrySequence==observed){return null;}
        try{
            Boolean result=readGoal();
            if(result==null){goalReadWaiting=true;goalRetrySequence=observed;return null;}
            if(!result&&supplyGoal==null){
                if(checkCompletedRound&&roundProgress.repeated(roundStartBag!=null&&sameBag(roundStartBag,goalBag))){
                    throw new IllegalStateException("第 1 至 "+route.nodes.size()+" 步连续两轮搬运互相抵消，已停止循环；请核对取料和投料位置");
                }
                roundStartBag=new ArrayList<>(goalBag);
            }
            checkCompletedRound=false;
            goalBag=null;
            goalReadWaiting=false;
            goalReadRetries=0;goalRetrySequence=Long.MIN_VALUE;
            return result;
        }catch(BackpackChangedException|FreshReadBudgetException changed){
            return retryGoalRead(changed);
        }catch(org.betterautosteve.inventory.ReadBudgetExceededException exceeded){
            goalBag=null;
            access.discardReads();
            // 目标核对不派发节点；丢弃局部快照，隔tick完整重核，绝不重放搬运或回执。
            if(++goalReadRetries>3){throw exceeded;}
            goalRetrySequence=observed;
            return null;
        }
    }
    @Override public ExecutionPlan recipePlan(){return route.recipes==null?null:plan;}

    @Override public SerialRoute.Node plannedNode(SerialRoute.Node node){
        return route.recipes==null?node:recipeBatchNodes.get(node.id);
    }
    @Override public SerialRouteRun.Missing preflightMissing(){return recipeMissing;}
    List<SupplyMaterial> supplyMaterials(SerialRouteRun.Missing need){
        return SupplyMaterial.missing(plan,route,need,new ArrayList<>(recipes.values()));
    }
    @Override public boolean stockOnlyItem(String identity){return plan.stockOnlyItem(identity);}
    @Override public long requiredOutput(SerialRoute.Node node){return chanceCollection(node)?recipeBatch.guaranteedPrimaryItems:node.pickupThreshold();}
    @Override public String reviewNodeId(int recipeNodeId){
        SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.group(recipeNodeId);
        if(group==null||group.nodeIds.isEmpty()){return null;}
        for(String id:group.nodeIds){
            for(SerialRoute.Node node:route.nodes){if(id.equals(node.id)&&node.kind.input()){return id;}}
        }
        return group.nodeIds.get(0);
    }
    @Override public int reviewNodeIndex(int recipeNodeId){
        String id=reviewNodeId(recipeNodeId);if(id==null){return -1;}
        for(int i=0;i<route.nodes.size();i++){if(route.nodes.get(i).id.equals(id)){return i;}}
        return -1;
    }
    @Override public String reviewNodeId(int recipeNodeId,String identity,boolean input){
        SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.group(recipeNodeId);
        if(group==null||group.nodeIds.isEmpty()){return null;}
        String fallback=null;int candidates=0;
        for(String id:group.nodeIds){
            for(SerialRoute.Node node:route.nodes){
                if(!id.equals(node.id)){continue;}
                boolean output=node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind==SerialRoute.Kind.FLUID_OUTPUT||node.kind.collection();
                boolean direction=input?node.kind.input():output;
                if(!direction){continue;}
                if(identity==null||identity.equals(node.identity)||node.collection!=null&&node.collection.resources.stream()
                        .anyMatch(resource->identity.equals(resource.identity))){fallback=id;candidates++;}
            }
        }
        return candidates==1?fallback:null;
    }
    @Override public int reviewNodeIndex(int recipeNodeId,String identity,boolean input){
        String id=reviewNodeId(recipeNodeId,identity,input);if(id==null){return -1;}
        for(int i=0;i<route.nodes.size();i++){if(route.nodes.get(i).id.equals(id)){return i;}}
        return -1;
    }

    private static final int PREFLIGHT_BATCH_LIMIT=16;
    private static final long PREFLIGHT_BATCH_NS=2_000_000L;

    /** 从普通根端口或只读子端口进入。子任务只覆盖目标数量，不进入取货、清槽或生产阶段。 */
    SerialRecipePlan.Result pollPreflight(ChainStock ledger,Map<Integer,Long> demands)throws Exception {
        timing.inventory(true);
        try{
            // 只合并已完成的只读端口。底层分片、异步权限、导航、重算和背包核实时立即让出。
            long started=System.nanoTime();
            SerialRecipePlan.Result result;
            for(int pass=1;;pass++){
                RecipeStock before=recipeStock;
                int cursor=before==null?0:before.group+before.fluid+before.inputIndex;
                boolean travelling=walkingTo!=null;
                result=checkChainStock(ledger,demands);
                RecipeStock after=recipeStock;
                if(result!=null||travelling||walkingTo!=null||after==null||before!=null&&before!=after
                        ||after.group+after.fluid+after.inputIndex<=cursor||after.backpack!=null
                        ||pass>=PREFLIGHT_BATCH_LIMIT||System.nanoTime()-started>=PREFLIGHT_BATCH_NS){break;}
            }
            if(result!=null){
                timing.inventoryDone();
                timing.finish(result.dependencyFailure!=null?"DEPENDENCY":!result.capacityIssues.isEmpty()?"CAPACITY":!result.unverified.isEmpty()?"UNVERIFIED":
                        !result.supplyMissing.isEmpty()?"MISSING":"READY");
            }
            return result;
        }catch(Exception|LinkageError failure){
            timing.finish("ERROR");
            throw failure;
        }
    }
    private SerialRecipePlan.Result checkChainStock(ChainStock ledger,Map<Integer,Long> demands)throws Exception {
        requireLive();
        if(route.recipes==null||supplyGoal!=null||ledger==null||demands==null||pending!=null||fluidPreparation!=null
                ||!recipeRuns.isEmpty()||nodeId!=null||recipeBatch!=null||capacitiesFrozen){
            throw new IllegalStateException("预检只能使用尚未执行的配方端口");
        }
        if(preflight==null){
            ledger.requireContext(episode,bag.get(0));
            ledger.includeMaterials(plan,recipes.values());
            preflight=ledger;preflightDemands=new LinkedHashMap<>(demands);
            reusableSample=demands.isEmpty()&&ledger.unclaimed();repeatUntil=-1;
        }else if(ledger!=preflight||!demands.equals(preflightDemands)){
            throw new ChainStock.Changed("盘点期间预检目标已变化");
        }
        if(preflightResult!=null){return preflightResult;}
        if(!finishWalk()){return null;}
        if(catalystCheck!=null){
            if(catalystCheck.waiting()){return null;}
            Endpoint slot=catalystCheck.next(id->uncertainPreflight(id,false));
            if(slot!=null){
                TaskRuntime.Slot row=inspectCatalyst(slot);
                if(row!=null){catalystCheck.read(row,ledger,access);}
                return null;
            }
        }
        describe(null,"核对任务链库存");
        try{recipeGoalMet();}
        catch(ReadPending waiting){return null;}
        catch(BackpackChangedException|FreshReadBudgetException changed){
            // 预检尚未派发动作。只撤销背包及其流体观察，不重走已核实的仓储。
            if(!refreshStockBag(changed)){throw changed;}
            return null;
        }
        return preflightResult;
    }

    /** 仅在宿主已确认玩家、世界及控制权未变化、导航许可已释放后推进一次。 */
    boolean skipUnavailablePreflight(Exception failure){
        if(preflight==null||preflightResult!=null||pending!=null||!StorageUnavailable.localRead(failure)){return false;}
        if(walkingTo!=null){
            try{access.releaseStorageWalk(walkingTo);}
            catch(Exception unresolved){
                ChainStock.Changed stopped=new ChainStock.Changed("预检导航未确认释放，停止本轮");
                stopped.initCause(unresolved);throw stopped;
            }
        }
        RecipeStock stock=recipeStock;
        if(skipCatalystReadFailure(failure)){
            // 催化剂读取独立记录原因及进度，不能同时跳过其它来源。
        }else if(stock==null){return false;}
        else if(stock.surveying!=null){
            if(stock.surveying==localSurvey){localSurvey=null;}
            storage.failedSurvey(stock.surveying,failure.getMessage());
            stock.surveying=null;
        }else if(stock.readingItem>=0){
            int group=stock.readingItem;
            Endpoint point=sources.get(group).get(0);
            if(group<storageGroups){
                if(storage!=null){storage.unavailable(point,failure.getMessage());}
                stock.unavailable.store("物品仓储 ("+point.x+","+point.y+","+point.z+") · "+failure.getMessage());
            }else{
                stock.unavailable.output("物品输出 ("+point.x+","+point.y+","+point.z+") 槽 "+point.slot
                        +" · "+failure.getMessage(),outputStock.get(sourceKey(point)));
            }
            stock.checking=null;stock.storageKey=null;stock.overlapping=false;stock.group++;stock.readingItem=-1;
        }else if(stock.readingTank>=0){
            TaskConfiguration.FluidBinding binding=fluidSources.get(stock.readingTank);
            GenericFluidPort.Address at=binding.address;
            boolean store=binding.role==Role.SOURCE;
            if(store&&storage!=null){storage.unavailable(binding,failure.getMessage());}
            stock.unavailable.fluid((store?"流体储罐":"流体输出")+" ("+at.x+","+at.y+","+at.z+") · "
                    +failure.getMessage(),binding.fluidIdentity);
            stock.fluid++;stock.readingTank=-1;stock.outputProbe=null;
        }else if(stock.readingBound){
            SerialRoute.Node input=route.nodes.get(stock.inputIndex++);
            GenericFluidPort.Address at=input.fluid;
            stock.checkedInputs.add(SerialRecipeConfiguration.fluidKey(at,input.identity));
            stock.unavailable.fluid("流体输入 ("+at.x+","+at.y+","+at.z+") · "+failure.getMessage(),input.identity);
            stock.readingBound=false;
        }else if(stock.readingCapacity&&!stock.checks.isEmpty()){
            SerialRecipeCapacity.FluidCheck check=stock.checks.removeFirst();
            GenericFluidPort.Address at=check.endpoint;
            stock.unavailable.problems.add("流体输入容量 ("+at.x+","+at.y+","+at.z+") · "+failure.getMessage());
            stock.readingCapacity=false;
        }else{return false;}
        if(stock!=null){stock.partial=true;}
        reusableSample=false;
        if(walkingTo!=null){timing.arrived();walkingTo=null;walkingStore=null;walkingTank=null;}
        access.discardReads();
        return true;
    }
    List<String> preflightProblems(){
        return recipeStock==null?Collections.emptyList():new ArrayList<>(recipeStock.unavailable.problems);
    }
    boolean uncertainPreflight(String identity,boolean fluid){
        return recipeStock!=null&&recipeStock.unavailable.affects(plan,recipes.values(),identity,fluid);
    }

    private TaskRuntime.Slot inspectCatalyst(Endpoint slot)throws Exception {
        String key="catalyst|"+sourceKey(slot);
        if(!recipeStock.localMachineReads.contains(key)){
            try{return access.remoteCatalystSlot(slot);}
            catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){recipeStock.localMachineReads.add(key);}
        }
        return reach(slot,"核对催化剂槽")?access.pollCatalystCleanupRead(slot):null;
    }
    private CatalystPreflight catalystCheck;
    private boolean skipCatalystReadFailure(Exception failure){
        return catalystCheck!=null&&catalystCheck.skip(failure);
    }
    void addCatalystReport(ChainPreflight.Job job,List<ChainPreflight.Need> needs,List<ChainReport.Problem> problems){
        if(catalystCheck!=null){catalystCheck.report(job,needs,problems);}
    }
    void resetPreflight(){
        if(preflight==null&&repeatUntil<0){return;}
        recipeStock=null;repeatUntil=-1;access.discardReads();clearPreflight();
    }
    private void clearPreflight(){
        shortageStocks.clear();
        freshBackpack=false;backpackFailures=0;
        catalystCheck=null;preflight=null;preflightDemands=null;preflightResult=null;preflightSources=null;reusableSample=false;
    }
    void reusePreflight(){
        if(preflightResult==null||preflightResult.dependencyFailure!=null||!reusableSample||!preflightResult.missing.isEmpty()
                ||!preflightResult.capacityIssues.isEmpty()||!preflightResult.unverified.isEmpty()){
            resetPreflight();return;
        }
        // 只保留当前根任务刚刚完成的原始采样。正式入口仍重做背包快照、候选和批次校验。
        repeatUntil=sampledAt+1;
        clearPreflight();
    }
    List<SerialRouteRun.Missing> preflightNeeds(SerialRecipePlan.Result result){
        List<SerialRouteRun.Missing> needs=new ArrayList<>();
        for(SerialRecipePlan.Missing missing:result.supplyMissing){
            int index=missing.routeNodeId==null?uniqueInputIndex(missing.identity,missing.fluid):routeInputIndex(missing.routeNodeId);
            Map<String,Object> row=SupplyMaterial.preflightRow(plan,route,result,missing,index);
            needs.add(SerialRouteRun.Missing.preflightDetails(missing.identity,missing.fluid,missing.amount,missing.required,
                    index,Collections.singletonList(row)));
        }
        return needs;
    }
    /** 当前槽替代量已按本树剩余现货折减。兄弟树先领走的零头要加回实际待补量。 */
    long reserveAlternative(ChainStock branch,SerialRouteRun.Missing need,String output){
        if(output.equals(need.identity)){return 0;}
        for(Map<String,Object> row:need.reasonItems){
            if(!need.identity.equals(row.get("identity"))||!Integer.valueOf(need.nodeIndex).equals(row.get("nodeIndex"))
                    ||!(row.get("unassigned") instanceof Map<?,?>)){continue;}
            Object spare=((Map<?,?>)row.get("unassigned")).get(output);
            if(spare instanceof Long){return preflightSources.reserve(branch,output,need.fluid,(Long)spare);}
        }
        return 0;
    }

    /** 一次统一现场余额只用于本轮规划；各批次操作仍重新核权限和实物。 */
    private static GenericFluidPort.Tank boundInput(GenericFluidPort.Observation observed,SerialRoute.Node node){
        if(!node.fluid.toData().equals(observed.address.toData())||!node.identity.equals(observed.checkedFluidIdentity)
                ||!Boolean.TRUE.equals(observed.fillDirection)||!Boolean.TRUE.equals(observed.directionAllowed)
                ||observed.directedTank<0||observed.directedTank>=observed.tanks.size()){
            throw new IllegalStateException("不能核实绑定的输入液格、身份或权限");
        }
        return observed.tanks.get(observed.directedTank);
    }

    private GenericFluidPort.Observation inspectInput(RecipeStock stock,GenericFluidPort.Address at,String identity,
            String action)throws Exception {
        String key=at.physicalOwnerId()+"|"+at.side+"|"+identity;
        GenericFluidPort.Observation seen=preflight==null?null:preflight.inputReading(key);
        if(seen!=null){timing.reused(true);reusableSample=false;return seen;}
        if(!localInputs.contains(key)){
            try{seen=access.remoteBoundInput(at,identity);}
            catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){
                if(stock.readingBound&&preflight!=null){
                    stock.deferredInputs.put(stock.inputIndex++,key);
                    stock.readingBound=false;stock.partial=true;return null;
                }
                localInputs.add(key);
            }
        }
        if(localInputs.contains(key)){
            seen=reach(fluidPosition(at),action)?access.pollBoundInput(at,identity):null;
        }
        if(preflight!=null&&seen!=null&&Boolean.TRUE.equals(seen.directionAllowed)){preflight.rememberInput(key,seen);}
        return seen;
    }

    // 输入罐里的液体先按物理位置登记，只有绑定该罐的配方能直接抵扣。
    private boolean pollBoundInputs(RecipeStock stock)throws Exception {
        while(stock.inputIndex<route.nodes.size()){
            SerialRoute.Node node=route.nodes.get(stock.inputIndex);
            if(node.kind!=SerialRoute.Kind.FLUID_INPUT||node.fluid==null||node.identity==null){stock.inputIndex++;continue;}
            SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
            if(group==null||plan.unavailableRecipes.containsKey(group.recipeNodeId)
                    ||plan.scoped()&&!plan.configuredNodeIds.contains(group.recipeNodeId)){stock.inputIndex++;continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
            if(recipe==null||!recipe.recipeKey.equals(group.recipeKey)||!recipe.fluidInputsMbPerRun.containsKey(node.identity)){
                stock.inputIndex++;continue;
            }
            stock.readingBound=preflight!=null;
            GenericFluidPort.Observation seen=inspectInput(stock,node.fluid,node.identity,"核对机器输入罐");
            if(seen==null){return false;}
            stock.readingBound=false;
            if(preflight!=null&&!Boolean.TRUE.equals(seen.directionAllowed)){
                // 拒绝方向不能证明容量或库存。预检仍列出缺料和未核实项。
                stock.inputIndex++;
                return false;
            }
            GenericFluidPort.Tank tank=boundInput(seen,node);
            SerialRecipeConfiguration.Capacity saved=group.capacities.get(fluidInputKey(node.id,node.fluid,node.identity));
            // 旧书签可能只为其它候选记录过容量。实际占液和本批最终选中的入口分别复核。
            if(tank.amountMb>0){
                SerialRecipeConfiguration.Capacity actual=group.capacities.get(fluidInputKey(node.id,node.fluid,tank.identity));
                if(actual!=null){SerialRecipeCapacity.requireFluid(actual,seen);}
            }
            stock.inputIndex++;
            if(tank.amountMb>0){
                boolean separate=seen.tanks.size()>1;
                if(separate){stock.separateInputs.add(node.id);}
                String physical=ChainStock.inputKey(node.fluid,tank.identity,separate);
                stock.inputKeys.put(node.id,physical);
                stock.rawInputs.put(node.id,tank);
                long free=preflight!=null?preflight.availableTank(physical,tank.amountMb)
                        :Math.max(0L,tank.amountMb-ancestorBag.heldFluid(physical));
                if(free>0&&stock.counted.getOrDefault(physical,0L)==0){
                    stock.inputs.put(node.id,tank.available((int)free));
                }
            }
            if(saved==null||tank.amountMb>0&&!node.identity.equals(tank.identity)){
                if(stock.inputChecks==null){stock.inputChecks=SerialRecipeCapacity.missingFluids(plan,route);}
                for(SerialRecipeCapacity.FluidCheck check:stock.inputChecks){
                    if((check.identity.equals(tank.identity)||check.identity.equals(node.identity))
                            &&check.endpoint.toData().equals(node.fluid.toData())
                            &&stock.checkedInputs.add(SerialRecipeConfiguration.fluidKey(check.endpoint,check.identity))){
                        stock.checks.add(check);
                    }
                }
            }
            return false;
        }
        return true;
    }

    private static final class DisplacedInput {
        final GenericFluidPort.Address at;
        final GenericFluidPort.Tank tank;
        final boolean separate;
        final String key;
        DisplacedInput(SerialRoute.Node node,RecipeStock stock){
            at=node.fluid;tank=stock.rawInputs.get(node.id);separate=stock.separateInputs.contains(node.id);
            key=stock.inputKeys.get(node.id);
        }
        GenericFluidTransfer.Direction direction(){
            return separate?GenericFluidTransfer.Direction.SEPARATE_INPUT_TANK_TO_CARRIER
                    :GenericFluidTransfer.Direction.INPUT_TANK_TO_CARRIER;
        }
    }
    // 先汇总同罐各绑定，再核实可取回的异液。可原位使用的液体不能作为其他入口的公共来源。
    private boolean pollDisplacedInputs(RecipeStock stock)throws Exception {
        if(stock.rawInputs.isEmpty()){return true;}
        if(stock.toCheck==null){
            Set<String> local=new LinkedHashSet<>(),outputs=new LinkedHashSet<>();
            Map<String,DisplacedInput> candidates=new LinkedHashMap<>();
            for(SerialRoute.Node node:route.nodes){
                if(node.kind==SerialRoute.Kind.FLUID_OUTPUT&&node.fluid!=null){outputs.add(node.fluid.physicalOwnerId());}
                if(node.collection!=null){node.collection.fluidPorts.forEach(at->outputs.add(at.physicalOwnerId()));}
                GenericFluidPort.Tank tank=stock.rawInputs.get(node.id);
                if(tank==null){continue;}
                // rawInputs 只含本树已按绑定和配方核实的输入。
                SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
                ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
                List<String> alternatives=recipe.verifiedFluidAlternatives.getOrDefault(node.identity,Collections.emptyList());
                String key=stock.inputKeys.get(node.id);
                if(node.identity.equals(tank.identity)||alternatives.contains(tank.identity)){local.add(key);continue;}
                stock.inputs.remove(node.id);
                candidates.putIfAbsent(key,new DisplacedInput(node,stock));
            }
            stock.toCheck=new ArrayDeque<>();
            for(DisplacedInput input:candidates.values()){
                if(local.contains(input.key)||stock.counted.getOrDefault(input.key,0L)>0||!treeFluid(input.tank.identity)){continue;}
                if(!input.separate&&outputs.contains(input.at.physicalOwnerId())){
                    throw new IllegalStateException("同机已绑定流体输出，无法确认独立输入罐，已保留原液");
                }
                stock.toCheck.add(input);
            }
        }
        if(stock.toCheck.isEmpty()){return true;}
        DisplacedInput input=stock.toCheck.getFirst();
        String key="cleanup|"+input.key;
        GenericFluidPort.Tank actual=null;
        if(!stock.localMachineReads.contains(key)){
            try{actual=access.remoteInputCleanupTank(input.at,input.separate);}
            catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){stock.localMachineReads.add(key);}
        }
        if(stock.localMachineReads.contains(key)){
            if(!reach(fluidPosition(input.at),"核对机器输入罐取液权限")){return false;}
            actual=access.pollInputCleanupTank(input.at,input.separate);
        }
        if(actual==null){return false;}
        if(!input.tank.identity.equals(actual.identity)||actual.amountMb!=input.tank.amountMb
                ||actual.capacityMb!=input.tank.capacityMb){
            throw new ChainStock.Changed("盘点期间待取回的输入罐液体已变化，请重新核对");
        }
        long free=preflight!=null?actual.amountMb:availableFluid(input.key,actual.identity,actual.amountMb);
        stock.observed.holdFluid(input.key,actual.amountMb-stock.observed.heldFluid(input.key));
        if(free<actual.amountMb){stock.heldFluids.merge(actual.identity,actual.amountMb-free,Math::addExact);}
        if(free>0){
            stock.counted.put(input.key,free);
            stock.observedFluids.put(input.key,actual.identity);
            stock.fluids.merge(actual.identity,free,Math::addExact);
            stock.displaced.put(input.key,input);
        }
        stock.toCheck.removeFirst();
        return false;
    }

    private Boolean recipeGoalMet()throws Exception {
        carrierProbes=0;carrierProbeStarted=0;
        if(supplyGoal!=null&&fluidPreparation!=null){prepareFluidMove();return null;}
        if(supplyGoal!=null&&pending!=null){
            if(!servicePending(false)){return null;}
            pending=null;recipeStock=null;sourceIndex=0;sourceBlockedReason=null;combinationScan=null;
            resetSourceObservation();access.discardReads();return null;
        }
        if(!recipeRuns.isEmpty()){
            return selectRecipeBatch(null);
        }
        if(recipeStock==null){
            remoteFallbackItemGroups.clear();remoteFallbackFluidSources.clear();localInputs.clear();
            startStockCheck(null);
        }
        RecipeStock stock=recipeStock;
        stock.readingItem=-1;stock.readingTank=-1;stock.readingCapacity=false;
        if(stock.itemOrder==null){
            // 临时更换补料树后没有另一轮整链预检，当前执行端在缺液时接管待核仓储。
            if(preflight==null&&storage!=null&&localSurvey!=null){
                if(!survey(stock,localSurvey)){return null;}
                refreshTankSources(storage);
                return null;
            }
            stock.supplyNeed=supplyGoal==null?0:supplyGoal.amount;
            Endpoint origin=access.inventoryOrigin();
            if(origin!=null){runStock.last=origin;}
            int store=runStock.firstStore(sources,storageGroups,itemGoals.keySet());
            int tank=preflight==null&&itemGoals.isEmpty()&&fluidGoals.size()==1
                    ?runStock.firstTank(fluidSources,fluidGoals.keySet().iterator().next()):-1;
            // 旧液源不够时，紧接着核对本站的物品仓，避免按出发前的位置排出折返路线。
            if(tank>=0&&storageGroups<=256&&fluidSources.size()<=256&&!skipped(fluidSources.get(tank))){
                String at=fluidPosition(fluidSources.get(tank).address).physicalInventoryId();
                for(int i=0;i<storageGroups;i++){
                    if(!skipped(i)&&at.equals(sources.get(i).get(0).physicalInventoryId())){store=i;break;}
                }
            }
            stock.itemOrder=SerialRunStock.order(sources.size(),store);
            // 预检仍须为下级发现可用液源。执行时纯物品分支不为其它树重复走罐。
            boolean inspectTanks=preflight!=null||fluidTree||!fluidGoals.isEmpty()||!fluidOutputs.isEmpty();
            stock.tankOrder=SerialRunStock.order(inspectTanks?fluidSources.size():0,tank);
            stock.preferTank=tank>=0;
            boolean inspect=fluidTree||preflight!=null&&storage!=null&&storage.inspectCarriers;
            stock.portStart=runStock.stores(stock.itemOrder,storageGroups,sources,store,
                    i->skipped(i)||preflight!=null&&preflight.inspected(ChainStock.storageKey(sources.get(i),inspect)),
                    preflight==null?itemGoals.keySet():Collections.emptySet());
            if(preflight==null){
                stock.pairedThrough=SerialRunStock.pairTanks(stock.itemOrder,stock.portStart,stock.tankOrder,
                        sources,fluidSources,this::skipped,tank);
            }
        }
        if(supplyGoal!=null&&!stock.checkedBag&&!recheckSharedTarget&&supplyRecipeTarget>=0){
            List<Stack> carried=freshBackpack?access.freshBackpack(bag):access.goalBackpack(bag);
            if(carried==null){return null;}
            access.requireBackpackCurrent();
            long actual;
            if(supplyGoal.fluid){
                Map<String,Long> contents=freshBackpack?access.freshGoalFluid(bag.get(0),carried,stock.bagContents)
                        :access.pollGoalFluid(bag.get(0),carried,stock.bagContents);
                if(contents==null){return null;}
                actual=contents.getOrDefault(supplyGoal.identity,0L);
            }else{actual=bagAmount(carried,supplyGoal.identity);}
            access.requireBackpackCurrent();
            if(actual>=supplyRecipeTarget){
                if(freshBackpack){confirmStockBag(carried);}
                // 只查背包时不把局部数字覆盖到整树最近一次完整盘点上。
                if(sources.isEmpty()&&(!supplyGoal.fluid||fluidSources.isEmpty())){
                    monitor.observed(supplyGoal.identity,supplyGoal.fluid,actual);
                }
                recipeStock=null;return true;
            }
            // 本刻已做一次完整复核。下一刻再给其它来源和终读使用独立预算。
            boolean yieldAfterRefresh=freshBackpack;
            stock.bagContents.clear();
            stock.supplyNeed=supplyRecipeTarget-actual;
            stock.checkedBag=true;
            access.discardGoalRead();
            if(yieldAfterRefresh){return null;}
        }
        if(!freshBackpack&&!stock.checkedBag&&supplyGoal==null&&(preflight==null||reusableSample)
                &&!itemGoals.isEmpty()&&fluidGoals.isEmpty()&&plan.stockOnlyTargets.isEmpty()){
            List<Stack> carried=access.goalBackpack(bag);
            if(carried==null){return null;}
            access.requireBackpackCurrent();
            stock.checkedBag=true;
            if(itemGoals.entrySet().stream().allMatch(goal->bagAmount(carried,goal.getKey())
                    >=goal.getValue()-stock.items.getOrDefault(goal.getKey(),0L))){
                if(preflight==null){
                    if(!stock.partial&&stock.group==sources.size()){
                        for(String id:itemGoals.keySet()){monitor.observed(id,false,bagAmount(carried,id)+stock.items.getOrDefault(id,0L));}
                    }
                    recipeStock=null;return true;
                }
                stock.finishSearch(storage);stock.backpack=carried;
                stock.carriedFluids=Collections.emptyMap();
            }
        }
        // 纯流体目标没有整件与内部液量的冲突。混合根、跨树预留和指定缺口仍走完整试算。
        if(!freshBackpack&&!stock.checkedBag&&supplyGoal==null&&(preflight==null||reusableSample)
                &&itemGoals.isEmpty()&&!fluidGoals.isEmpty()&&plan.stockOnlyTargets.isEmpty()){
            List<Stack> carried=access.goalBackpack(bag);
            if(carried==null){return null;}
            access.requireBackpackCurrent();
            Map<String,Long> contents=access.pollGoalFluid(bag.get(0),carried,stock.bagContents);
            if(contents==null){return null;}
            stock.inspectedBag=true;
            access.requireBackpackCurrent();
            stock.checkedBag=true;
            stock.fluidHint=contents;
            if(stock.coversFluids(fluidGoals)){
                stock.finishSearch(storage);stock.backpack=carried;stock.carriedFluids=contents;
            }
        }
        // 补料已在本次实查中找到足额可用现货时，直接交给原搬运路径核实。搬完重新读背包。
        if(supplyGoal!=null&&(supplyGoal.fluid?stock.fluids:stock.items).getOrDefault(supplyGoal.identity,0L)>=stock.supplyNeed){
            stock.finishSearch(storage);
        }
        if(!stock.outputsOrdered&&stock.group==stock.portStart&&!stock.nextLiquid()){
            if(stock.fluid>0){
                stock.tankOrder=java.util.Arrays.copyOfRange(stock.tankOrder,stock.fluid,stock.tankOrder.length);
                stock.fluid=0;stock.preferTank=false;
            }
            if(preflight!=null&&storage!=null){
                GenericFluidPort.Address at=stock.surveying;
                if(at==null&&storage.nextTank()!=null){
                    Endpoint origin=access.inventoryOrigin();
                    at=storage.nextTank(origin==null?runStock.last:origin);
                }
                if(at!=null){
                    stock.surveying=at;
                    survey(stock,at);
                    return null;
                }
                stock.partial|=storage.hasDeferredSurveys();
                stock.unavailable.fluidStores(storage.unknownTanks(),plan);
                if(surveyVersion!=storage.surveyVersion()){
                    refreshTankSources(storage);
                    stock.tankOrder=SerialRunStock.order(fluidSources.size(),-1);
                }
            }
            stock.outputsOrdered=true;
            stock.liquidVisits=runStock.ports(stock.itemOrder,stock.portStart,stock.tankOrder,sources,fluidSources,stock.preferTank,
                    i->stock.slots.containsKey(sources.get(i).get(0).physicalSlotId())||preflight!=null&&preflight.inspected(outputReadKey(i)),
                    i->skipped(fluidSources.get(i))||preflight!=null&&preflight.tank(tankSampleKey(fluidSources.get(i)))!=null,
                    i->!Collections.disjoint(outputStock.get(sourceKey(sources.get(i).get(0))),itemGoals.keySet()));
        }
        while(stock.group<sources.size()&&stock.itemOrder[stock.group]>=storageGroups&&!stock.nextLiquid()
                &&stock.slots.containsKey(sources.get(stock.itemOrder[stock.group]).get(0).physicalSlotId())){
            stock.group++;
            if(!stock.outputsOrdered&&stock.group==stock.portStart){return null;}
        }
        if(stock.group<sources.size()&&!stock.nextLiquid()){
            int group=stock.itemOrder[stock.group];
            List<Endpoint> endpoints=sources.get(group);
            if(skipped(group)){
                if(preflight!=null){stock.unavailable.store(storage.problem(endpoints.get(0)));}
                stock.partial=true;
                stock.checking=null;stock.storageKey=null;stock.overlapping=false;stock.group++;return null;
            }
            List<TaskRuntime.Slot> allowed=null;
            boolean inspect=group<storageGroups&&(fluidTree||preflight!=null&&storage!=null&&storage.inspectCarriers);
            Map<String,Contents> readings=stock.storeContents;
            ChainStock samples=preflight;
            if(samples==null&&group<storageGroups&&remoteFallbackItemGroups.contains(group)){
                if(stock.localReadings==null){stock.localReadings=new ChainStock();}
                samples=stock.localReadings;
            }
            if(samples!=null&&stock.storageKey==null){
                stock.storageKey=group<storageGroups?ChainStock.storageKey(endpoints,inspect):outputReadKey(group);
                allowed=samples.storage(stock.storageKey,readings);
                if(allowed!=null){reusableSample=false;timing.reused(false);}
            }
            if(allowed==null){
                boolean output=group>=storageGroups;
                boolean remote=!remoteFallbackItemGroups.contains(group);
                if(remote){
                    try{
                        if(stock.checking==null){
                            List<TaskRuntime.Slot> rows=output?outputRows(group,null,access.remoteOutputSlot(endpoints.get(0)))
                                    :access.pollRemoteSourceSlots(endpoints);
                            if(rows==null){return null;}
                            stock.checking=new ArrayList<>();
                            for(TaskRuntime.Slot row:rows){
                                if(preflight!=null&&!output){preflight.checkOutput(row);}
                                TaskRuntime.Slot prior=stock.slots.get(row.endpoint.stockSlotId());
                                ChainStock.checkReading(prior,row);
                                if(row.count<=0){continue;}
                                if(prior!=null){stock.overlapping=true;}else{stock.checking.add(row);}
                            }
                        }
                        allowed=output?pollAllowedStock(group,stock.checking,null,true):stock.checking.isEmpty()?Collections.emptyList():inspect
                                ?access.pollRemoteStorageStock(stock.checking,readings):access.pollRemoteStockAllowed(stock.checking);
                        if(allowed==null){return null;}
                        if(!stock.overlapping){runStock.observe(endpoints,allowed);}
                        if(stock.storageKey!=null&&!stock.overlapping){preflight.remember(stock.storageKey,allowed,readings);}
                    }catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){
                        if(output&&preflight==null){
                            remoteFallbackItemGroups.add(group);
                            stock.checking=null;stock.storageKey=null;stock.overlapping=false;
                            return null;
                        }
                        stock.deferredItems.add(group);
                        stock.checking=null;stock.storageKey=null;stock.overlapping=false;
                        stock.partial=true;stock.group++;return null;
                    }
                }else{
                    if(preflight!=null){stock.readingItem=group;}
                    if(!reachSource(group,endpoints.get(0),"核对物品库存")){return null;}
                    if(preflight!=null&&storage!=null&&group<storageGroups){
                        GenericFluidPort.Address at=storage.pendingAt(endpoints.get(0));
                        if(at!=null&&at==localSurvey){
                            // 与物品共用本次到站，避免为同一方块重新走一圈。每次最多核对一个流体方块。
                            survey(stock,at);
                            return null;
                        }
                    }
                    if(stock.checking==null){
                        List<TaskRuntime.Slot> rows=pollSource(group,null);if(rows==null){return null;}
                        stock.checking=new ArrayList<>();
                        for(TaskRuntime.Slot row:rows){
                            // 先核对本次实物，空槽或换料也能推翻另一条路径取得的读数。
                            if(preflight!=null&&group<storageGroups){preflight.checkOutput(row);}
                            TaskRuntime.Slot prior=stock.slots.get(row.endpoint.stockSlotId());
                            ChainStock.checkReading(prior,row);
                            if(row.count<=0){continue;}
                            if(prior!=null){stock.overlapping=true;}
                            else{stock.checking.add(row);}
                        }
                    }
                    if(inspect&&!stock.checking.isEmpty()){
                        try{allowed=access.pollStorageStock(stock.checking,readings);}
                        catch(ReflectiveOperationException failure){allowed=unreadableStore(group,failure);}
                    }else{allowed=pollAllowedStock(group,stock.checking,null);}
                    if(allowed==null){return null;}
                    if(!stock.overlapping){runStock.observe(endpoints,allowed);}
                    if(samples!=null&&!stock.overlapping){
                        samples.remember(stock.storageKey,allowed,readings);
                    }
                }
            }
            for(TaskRuntime.Slot row:allowed){
                String key=row.endpoint.stockSlotId();
                TaskRuntime.Slot prior=stock.slots.putIfAbsent(key,row);
                ChainStock.checkReading(prior,row);
                if(prior==null){
                    if(row.endpoint.hasDrawerSource()){stock.drawerKeys.put(row.endpoint.physicalSlotId(),key);}
                    if(preflight!=null){
                        preflight.verifySlot(row);
                        (group<storageGroups?stock.observedItems:stock.observedOutputs).add(row);
                    }
                    // 只追加正差，跨层重见同槽时保留实物上界，不能累加各层读数。
                    stock.observed.observeItem(row.endpoint.stockSlotId(),row.item,row.count-stock.observed.heldItems(row));
                    Contents liquid=group<storageGroups&&fluidTree?stock.storeContents.get(row.item):null;
                    if(supplyGoal!=null&&supplyGoal.fluid&&liquid!=null&&supplyGoal.identity.equals(liquid.identity)){
                        supplyCarriers.add(row.item);
                    }
                    long available=availableItems(row);
                    int shared=liquid==null?0:shareableMb(row,liquid);
                    if(available<row.count){
                        long held=row.count-available;
                        stock.heldItems.merge(row.item,held,Long::sum);
                        if(liquid!=null){stock.heldFluids.merge(liquid.identity,held*liquid.amountMb-shared,Long::sum);}
                    }
                    if(liquid!=null&&(available>0||shared>0)){
                        stock.carriers.slots.put(row.endpoint.stockSlotId(),new StockSlot(group,row));
                        if(shared>0){stock.sharedCarriers.merge(row.item,1L,Math::addExact);}
                        stock.carrierCounts.merge(row.item,available,Math::addExact);
                        stock.fluids.merge(liquid.identity,Math.addExact(Math.multiplyExact((long)liquid.amountMb,available),shared),Math::addExact);
                    }
                    if(available==0){continue;}
                    if(group<storageGroups){stock.locations.putIfAbsent(row.item,group);}
                    stock.items.merge(row.item,available,Math::addExact);
                    if(supplyGoal==null&&itemGoals.containsKey(row.item)){stock.checkedBag=false;}
                    stock.counted.put(row.endpoint.stockSlotId()+"|item|"+row.item,available);
                }
            }
            if(stock.coversFluids(fluidGoals)){stock.checkedBag=false;}
            stock.checking=null;stock.storageKey=null;stock.overlapping=false;stock.group++;return null;
        }
        if(stock.fluid<stock.tankOrder.length){
            int tank=stock.tankOrder[stock.fluid];
            TaskConfiguration.FluidBinding binding=fluidSources.get(tank);
            if(skipped(binding)){
                if(preflight!=null){stock.unavailable.fluid(storage.problem(binding),binding.fluidIdentity);}
                stock.partial=true;stock.fluid++;return null;
            }
            String side=tankReadKey(binding);
            ChainStock samples=preflight;
            if(samples==null&&binding.role==Role.SOURCE&&remoteFallbackFluidSources.contains(side)){
                if(stock.localReadings==null){stock.localReadings=new ChainStock();}
                samples=stock.localReadings;
            }
            GenericFluidPort.Observation cached=samples==null?null:samples.tank(tankSampleKey(binding));
            long amount;
            boolean allowed;
            if(cached!=null){
                // 同一实体在各树保存的容量可能不同。重用实测值，仍须按本树绑定核对。
                validateOutputCapacity(binding,cached);
                amount=matchingFluid(binding.address,binding.fluidIdentity,cached);
                allowed=true;reusableSample=false;timing.reused(true);
            }
            else{
                if(preflight!=null){stock.readingTank=tank;}
                GenericFluidPort.Observation observed=stock.outputProbe;
                String remoteTank=side;
                if(observed==null&&binding.role==Role.SOURCE&&!remoteFallbackFluidSources.contains(remoteTank)){
                    try{observed=access.remoteFluid(binding.address,binding.fluidIdentity,false);}
                    catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){
                        // 已绑定的目标液源能直接减少制作批数，即使原材料足够也须确认实际缺口。
                        if(preflight==null&&fluidGoals.containsKey(binding.fluidIdentity)){
                            remoteFallbackFluidSources.add(remoteTank);
                            return null;
                        }
                        stock.deferredFluids.put(remoteTank,binding);
                        stock.partial=true;stock.fluid++;return null;
                    }
                }else if(observed==null){
                    observed=binding.role==Role.OUTPUT?inspectOutputTank(stock,binding,"核对流体库存")
                            :readSourceTank(binding,"核对流体库存",false);
                }
                if(observed==null){return null;}
                if(binding.role==Role.OUTPUT){
                    GenericFluidPort.Tank visible=observed.tanks.get(observed.directedTank);
                    if(visible.amountMb>0&&!binding.fluidIdentity.equals(visible.identity)&&treeFluid(visible.identity)){
                        // 可用异液只改变这一轮的实物读数。许可必须按实际身份另查，不能沿用目标的 canDrain。
                        stock.outputProbe=observed;
                        binding=new TaskConfiguration.FluidBinding(binding.stepNodeId,Role.OUTPUT,visible.identity,binding.address);
                        GenericFluidPort.Observation actual=inspectOutputTank(stock,binding,"核对输出罐已有流体");
                        if(actual==null){return null;}
                        stock.outputProbe=null;
                        if(!sameOutputTank(binding.address,observed,actual)){
                            throw new IllegalStateException("盘点期间绑定输出罐发生变化，已保留原液");
                        }
                        observed=actual;side=tankReadKey(binding);
                    }
                }
                amount=matchingFluid(binding.address,binding.fluidIdentity,observed);
                allowed=Boolean.TRUE.equals(observed.directionAllowed)&&Boolean.FALSE.equals(observed.fillDirection)
                        &&binding.fluidIdentity.equals(observed.checkedFluidIdentity);
                runStock.tank(binding.address,binding.fluidIdentity,allowed?amount:0);
                if(samples!=null&&allowed){samples.rememberTank(tankSampleKey(binding),observed);}
            }
            // 各侧可能重复展示相同液格。只计已证明可抽的最大单面数量，不相加。
            // 同机各面可能映射独立液格。盘点总量保守去重，结算时还要受该面实际见过的旧量限制。
            String physical=binding.address.physicalOwnerId()+"|fluid|"+binding.fluidIdentity;
            if(allowed){stock.observed.holdFluid(physical,amount-stock.observed.heldFluid(physical));}
            long raw=amount;
            amount=availableFluid(binding.address,binding.fluidIdentity,amount);
            if(allowed&&raw>amount){
                long held=raw-amount,priorHeld=stock.heldTanks.getOrDefault(physical,0L);
                if(held>priorHeld){
                    stock.heldTanks.put(physical,held);
                    stock.heldFluids.merge(binding.fluidIdentity,held-priorHeld,Long::sum);
                }
            }
            stock.counted.put(side,allowed?amount:0L);
            long prior=stock.counted.getOrDefault(physical,0L);
            if(amount>prior&&allowed){
                if(binding.role==Role.SOURCE){stock.tanks.putIfAbsent(binding.fluidIdentity,tank);}
                if(preflight!=null){stock.observedFluids.put(physical,binding.fluidIdentity);}
                stock.fluids.merge(binding.fluidIdentity,amount-prior,Math::addExact);
                if(stock.coversFluids(fluidGoals)){stock.checkedBag=false;}
                stock.counted.put(physical,amount);
            }
            stock.fluid++;return null;
        }
        if(fluidTree&&!stock.sufficient&&(!pollBoundInputs(stock)||!pollDisplacedInputs(stock))){return null;}
        if(stock.backpack==null){
            stock.backpack=freshBackpack?access.freshBackpack(bag):access.goalBackpack(bag);
            if(stock.backpack==null){return null;}
        }
        access.requireBackpackCurrent();
        if(stock.carriedFluids==null){
            // 即使本树只用物品，也须辨认上级移入背包的余液载体，禁止把它当作整件耗材。
            boolean useFluids=fluidTree||!ancestorBag.fluids.isEmpty();
            if(useFluids||preflight!=null&&storage!=null&&storage.inspectCarriers
                    &&stock.backpack.stream().anyMatch(stack->stack.count>0)){
                Map<String,Contents> observed=stock.bagContents;
                Map<String,Long> totals=freshBackpack?access.freshGoalFluid(bag.get(0),stock.backpack,observed)
                        :access.pollGoalFluid(bag.get(0),stock.backpack,observed);
                if(totals==null){return null;}
                stock.inspectedBag=true;
                stock.carriedFluids=useFluids?totals:Collections.emptyMap();
            }else{stock.carriedFluids=Collections.emptyMap();}
        }
        if(freshBackpack){access.requireBackpackCurrent();confirmStockBag(stock.backpack);}
        if(preflight!=null){
            int unrelated=preflight.verifyBag(stock.backpack,stock.inspectedBag?stock.bagContents:null);
            if(unrelated>=0){
                LOG.info("event=backpack_refresh"+timing.source().fields+" task="+taskId+" slot="+unrelated
                        +" item="+TreeCaptureDiagnostics.identity(stock.backpack.get(unrelated).item)+" result=UNRELATED");
            }
        }
        // 重查只替换背包观察。仓储留在独立映射，合并时仍要求同一完整身份的实测液量相同。
        if(fluidTree||!ancestorBag.fluids.isEmpty()){
            stock.carriers.contents.clear();
            stock.carriers.contents.putAll(stock.storeContents);
            stock.bagContents.forEach((item,contents)->contents.record(stock.carriers.contents,item));
        }
        Map<String,Long> carriedFluids=stock.carriedFluids;
        Map<String,Long> items=new LinkedHashMap<>(stock.items),fluids=new LinkedHashMap<>(stock.fluids);
        for(Stack stack:stock.backpack){if(stack.count>0){
            String identity=appearanceGoal!=null&&plainGlove(stack.item)?appearanceGoal:stack.item;
            items.merge(identity,(long)stack.count,Math::addExact);
        }}
        carriedFluids.forEach((identity,count)->fluids.merge(identity,count,Math::addExact));
        Map<String,Long> physicalItems=items,physicalFluids=fluids;
        if(supplyGoal!=null||preflight!=null){
            physicalItems=new LinkedHashMap<>(items);physicalFluids=new LinkedHashMap<>(fluids);
            for(Map.Entry<String,Long> entry:stock.heldItems.entrySet()){physicalItems.merge(entry.getKey(),entry.getValue(),Long::sum);}
            for(Map.Entry<String,Long> entry:stock.heldFluids.entrySet()){physicalFluids.merge(entry.getKey(),entry.getValue(),Long::sum);}
        }else if(!stock.carriers.contents.isEmpty()){
            // 整件占用稍后会扣减可用液量，主任务也要保留未扣减的实物读数。
            physicalFluids=new LinkedHashMap<>(fluids);
        }
        Map<Integer,Long> rootDemands=new LinkedHashMap<>();
        if(preflight!=null){
            if(preflightSources==null){
                preflightSources=new ChainStock.View(preflight);
                for(SerialRoute.Node node:route.nodes){
                    GenericFluidPort.Tank tank=stock.rawInputs.get(node.id);
                    if(tank!=null){
                        preflightSources.inputTank(node.id,node.fluid,tank.identity,tank.amountMb,
                                stock.separateInputs.contains(node.id));
                    }
                }
                // 先用本树已授权的仓储及输出，给没有同一仓储权限的其它分支保留背包。
                for(List<TaskRuntime.Slot> rows:java.util.Arrays.asList(stock.observedItems,stock.observedOutputs)){
                    for(TaskRuntime.Slot row:rows){
                        String slot=row.endpoint.stockSlotId();
                        preflightSources.item(preflight,slot,row.item,row.count,
                                stock.carriers.slots.containsKey(slot)?stock.carriers.contents.get(row.item):null);
                    }
                }
                stock.observedFluids.forEach((physical,identity)->
                        preflightSources.tank(preflight,physical,identity,stock.counted.get(physical)));
                for(int i=0;i<stock.backpack.size();i++){
                    Stack stack=stock.backpack.get(i);
                    if(stack.count==0){continue;}
                    String identity=appearanceGoal!=null&&plainGlove(stack.item)?appearanceGoal:stack.item;
                    preflightSources.backpack(preflight,bag.get(i).physicalSlotId(),identity,stack.count,
                            stock.carriers.contents.get(stack.item));
                }
            }
            items.clear();items.putAll(preflightSources.items);
            fluids.clear();fluids.putAll(preflightSources.fluids);
            rootDemands.putAll(preflightDemands);
        }
        if(preflight==null){
            itemLocations=stock.locations;
            fluidLocations=stock.tanks;
            displacedInputs=stock.displaced;
        }
        if(supplyGoal!=null){
            if(supplyRecipeTarget<0){supplyRecipeTarget=Math.addExact(supplyGoal.amount,
                    supplyGoal.fluid?carriedFluids.getOrDefault(supplyGoal.identity,0L):bagAmount(stock.backpack,supplyGoal.identity));}
            // 父树已抵扣的实物不能再取，但监控仍需报告这个范围的现场总量。
            recheckSharedTarget=(supplyGoal.fluid?stock.heldFluids:stock.heldItems).containsKey(supplyGoal.identity);
            long inBag=supplyGoal.fluid?carriedFluids.getOrDefault(supplyGoal.identity,0L):bagAmount(stock.backpack,supplyGoal.identity);
            long inSource=(supplyGoal.fluid?stock.fluids:stock.items).getOrDefault(supplyGoal.identity,0L);
            if(inBag<supplyRecipeTarget&&inSource>0){
                Progress transfer;
                if(supplyGoal.fluid){
                    long need=Math.min(inSource,supplyRecipeTarget-inBag);
                    transfer=takeStoredCarrier(stock.carriers,supplyGoal.identity,need,stock.backpack,null);
                    if(transfer==null){transfer=takeSupplyFluid(supplyGoal.identity,need,stock.backpack);}
                }else{transfer=takeSource(supplyGoal.identity,Math.min(inSource,supplyRecipeTarget-inBag),stock.backpack);}
                if(transfer.blockage()!=null){throw new IllegalStateException(transfer.blockage());}
                if(transfer.shortage()){throw new IllegalStateException("补料取货前共享仓储库存已变化，请重新开始核对缺口");}
                if(transfer.finished()){throw new IllegalStateException("补料取货尚未得到实物确认");}
                if(pending!=null||fluidPreparation!=null){recipeStock=null;}
                return null;
            }
            // 补料必须把缺口交到玩家背包；子任务私有仓储的旧成品不能直接满足父任务。
            if(supplyGoal.fluid){fluids.put(supplyGoal.identity,inBag);}else{items.put(supplyGoal.identity,inBag);}
            boolean assigned=false;
            for(Integer id:plan.treeRoots){
                ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);
                boolean match=!assigned&&recipe!=null&&supplyGoal.identity.equals(recipe.output)
                        &&supplyGoal.fluid==(recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
                rootDemands.put(id,match?supplyRecipeTarget:0L);if(match){assigned=true;}
            }
        }
        SerialRecipePlan.StockRules rules=new SerialRecipePlan.StockRules(){
            @Override public GenericFluidPort.Tank inputTank(SerialRoute.Node node){return stock.inputs.get(node.id);}
            @Override public Map<String,Long> borrowedCatalysts(ExecutionPlan.Node recipe){
                return catalystCheck==null?recipe.catalysts:catalystCheck.held(recipe);
            }
            @Override public String containedFluid(String item){
                Contents liquid=stock.carriers.contents.get(item);
                return liquid==null?null:liquid.identity;
            }
            @Override public int containedMb(String item){return stock.carriers.contents.get(item).amountMb;}
            @Override public long excludedMb(String item){
                Long free=stock.carriers.drainable.get(item);
                if(free==null){return 0;}
                long total=carrierCount(stock,item);
                return Math.multiplyExact(total-free,containedMb(item));
            }
            @Override public List<SerialRecipePlan.Ingredient> ingredients(int recipeId){
                WorkbenchSelection recipe=recipes.get(recipeId);if(recipe==null){return Collections.emptyList();}
                List<SerialRecipePlan.Ingredient> cells=new ArrayList<>();
                for(int cell=0;cell<recipe.grid.size();cell++){
                    String required=recipe.grid.get(cell);
                    if(required!=null){cells.add(new SerialRecipePlan.Ingredient(required,recipe.candidates.get(cell),recipe.reuses(cell,required)));}
                }
                return cells;
            }
            @Override public List<SerialRecipePlan.Ingredient> selectTools(int id,List<SerialRecipePlan.Ingredient> cells,
                    long runs,Map<String,Long> available){
                return recipes.get(id).selectTools(cells,runs,available,stock.backpack,recipes.values());
            }
            @Override public boolean matches(int recipeId,String required,String actual){
                WorkbenchSelection recipe=recipes.get(recipeId);
                if(recipe==null){return required.equals(actual);}
                for(int cell=0;cell<recipe.grid.size();cell++){
                    if(required.equals(recipe.grid.get(cell))&&WorkbenchTransaction.matchesIngredient(recipe.candidates.get(cell),actual)){return true;}
                }
                return false;
            }
            @Override public boolean reusable(int recipeId,String required,String actual){
                WorkbenchSelection recipe=recipes.get(recipeId);if(recipe==null){return false;}
                for(int cell=0;cell<recipe.grid.size();cell++){
                    if(required.equals(recipe.grid.get(cell))&&recipe.reuses(cell,actual)){return true;}
                }
                return false;
            }
        };
        if(!stock.checks.isEmpty()){
            SerialRecipeCapacity.FluidCheck check=stock.checks.getFirst();
            if(preflight!=null){stock.readingCapacity=true;}
            GenericFluidPort.Observation observed=inspectInput(stock,check.endpoint,check.identity,"核对流体输入容量");
            if(observed==null){return null;}
            SerialRoute updated=check.apply(route,observed);
            if(updated!=route){route=updated;refreshedFluidCapacity=true;}
            stock.checks.removeFirst();
            return null;
        }
        // 容量变化后从同一份实物快照重算，不能复用上一轮试算的容器占用。
        stock.carriers.drainable.clear();
        if(supplyGoal!=null&&!ancestorBag.empty()){
            reservedBag=ancestorBag.limits(stock.backpack,stock.carriers.contents);
            SerialRecipePlan.Result use=SerialRecipePlan.preflightProjection(plan,route,items,fluids,rules,rootDemands);
            reservedBag.exclude(items,false,use,supplyGoal.fluid?null:supplyGoal.identity);
            reservedBag.exclude(fluids,true,use,supplyGoal.fluid?supplyGoal.identity:null);
        }
        SerialRecipePlan.Result calculated;
        long planningStarted=System.nanoTime();
        try{
            calculated=allocateCarriers(stock,items,fluids,rules,rootDemands);
        }catch(SerialRecipePlan.BindingFailure missing){
            if(missing.input&&scheduleFluidChecks(stock,fluids,Collections.singleton(missing.identity),
                    Collections.singleton(missing.recipeNodeId))){return null;}
            if(missing.input&&retryUnverifiedRemoteStores(stock,missing.identity,isFluidInput(missing.recipeNodeId,missing.identity))){return null;}
            if(preflight!=null){throw missing;}
            throw new SerialRouteRun.NodeFailure(missing.recipeNodeId,missing.identity,missing.input,missing);
        }finally{timing.plan(System.nanoTime()-planningStarted);}
        if(preflight!=null&&retryRequiredMachines(stock,calculated)){return null;}
        if(!calculated.runs.isEmpty()&&!capacitiesFrozen&&fluidTree){
            Set<String> shortfalls=new LinkedHashSet<>();
            for(SerialRecipePlan.Missing missing:calculated.missing){if(missing.fluid){shortfalls.add(missing.identity);}}
            if(scheduleFluidChecks(stock,fluids,shortfalls,calculated.runs.keySet())){return null;}
        }
        Map<String,Long> movableFluids=physicalFluids;
        if(!stock.inputs.isEmpty()){
            physicalFluids=new LinkedHashMap<>(physicalFluids);
            Set<String> displayed=new LinkedHashSet<>();
            for(String id:stock.inputs.keySet()){
                GenericFluidPort.Tank tank=stock.rawInputs.get(id);
                if(displayed.add(stock.inputKeys.get(id))){physicalFluids.merge(tank.identity,(long)tank.amountMb,Math::addExact);}
            }
        }
        for(SerialRecipePlan.Missing missing:calculated.supplyMissing){
            if(retryUnverifiedRemoteStores(stock,missing.identity,missing.fluid)){return null;}
        }
        if(catalystCheck!=null&&catalystCheck.missingStock()&&retryItemStore(stock)){return null;}
        shortageStocks.clear();
        if(!calculated.supplyMissing.isEmpty()){
            for(SerialRecipePlan.Missing need:calculated.supplyMissing){
                int index=need.routeNodeId==null?uniqueInputIndex(need.identity,need.fluid):routeInputIndex(need.routeNodeId);
                long physical=(need.fluid?physicalFluids:physicalItems).getOrDefault(need.identity,0L);
                long available=(need.fluid?fluids:items).getOrDefault(need.identity,0L);
                if(preflight!=null){
                    long movable=need.fluid?movableFluids.getOrDefault(need.identity,0L):physical;
                    long shared=(need.fluid?preflightSources.fluids:preflightSources.items).getOrDefault(need.identity,0L);
                    shortageStocks.put(need,new ShortageLog.Stock(timing.source().ordinal,physical,movable,shared,available,stock.partial));
                }
                shortages.record(preflight==null?"execution":"preflight",taskId,route,index,need.identity,need.fluid,
                        need.required,need.amount,physical,available,stock.partial);
            }
        }
        if(preflight!=null){
            if(catalystCheck==null&&!route.catalystBindings.isEmpty()&&!calculated.runs.isEmpty()){
                Map<String,CatalystRouteBindings.Stage> stages=catalysts.isEmpty()
                        ?SerialRecipeConfiguration.catalystStages(plan,route):catalysts;
                if(stages.values().stream().anyMatch(stage->calculated.runs.containsKey(stage.recipe.id))){
                    catalystCheck=new CatalystPreflight(stages,calculated,preflightSources.items);
                    Endpoint origin=access.inventoryOrigin();
                    catalystCheck.orderFrom(origin==null?runStock.last:origin);
                    return null;
                }
            }
            preflightSources.commit(preflight,calculated);
            monitor.project(plan,calculated,physicalItems,physicalFluids,!stock.partial);
            preflightResult=calculated;sampledAt=sequence.getAsLong();
            return true;
        }
        monitor.project(plan,calculated,physicalItems,physicalFluids,!stock.partial);
        countedSources=stock.observed;
        recipeMissing=null;recipeBatchNodes.clear();recipeBatch=null;recipeStock=null;confirmedSlotInputRuns.clear();
        slotInputAllocations.clear();slotInputDependencies.clear();
        continuation.clear();
        supplyBag.copyFrom(ancestorBag);
        int incidental=supplyGoal==null?calculated.incidentalBatches.stream()
                .filter(id->incidentalRunsLeft.getOrDefault(id,1L)>0).findFirst().orElse(-1):-1;
        incidentalRound=incidental>=0;
        whileMissing=calculated.missing.isEmpty()||incidental>=0?null:calculated;
        if(whileMissing!=null){
            SerialRecipePlan.Result use=fluidTree?SerialRecipePlan.preflightProjection(plan,route,items,fluids,rules,rootDemands):calculated;
            supplyBag.claim(use,stock.items,stock.fluids,stock.carrierCounts,stock.carriers.contents,
                    supplyGoal==null?null:supplyGoal.identity,supplyGoal!=null&&supplyGoal.fluid);
            use.inputFluidCredits.forEach((id,amount)->supplyBag.holdFluid(stock.inputKeys.get(id),amount));
            recordClaimedMigration();
            SerialRecipePlan.Missing missing=calculated.supplyMissing.get(0);
            List<Map<String,Object>> allMissing=new ArrayList<>();
            int missingNodeIndex=missing.routeNodeId==null?uniqueInputIndex(missing.identity,missing.fluid)
                    :routeInputIndex(missing.routeNodeId);
            for(SerialRecipePlan.Missing absent:calculated.supplyMissing){
                int nodeIndex=absent.routeNodeId==null?uniqueInputIndex(absent.identity,absent.fluid)
                        :routeInputIndex(absent.routeNodeId);
                Map<String,Object> detail=new LinkedHashMap<>(SupplyMaterial.preflightRow(plan,route,calculated,absent,nodeIndex));
                detail.put("required",absent.required);
                allMissing.add(Collections.unmodifiableMap(detail));
            }
            recipeMissing=SerialRouteRun.Missing.preflightDetails(missing.identity,missing.fluid,missing.amount,missing.required,
                    missingNodeIndex,allMissing);
            // 同一缺口可能选择不同的合法候选，按所选实物自己的单位和原有数量核算。
            shortageCarried=new LinkedHashMap<>();
            shortageCarried.putAll(carriedFluids);
            for(Stack stack:stock.backpack){
                if(stack.count>0){shortageCarried.merge(stack.item,(long)stack.count,Math::addExact);}
            }
            return false;
        }
        countedStock=stock.counted;countedDrawers=stock.drawerKeys;
        carrierStock=stock.carriers;
        carrierStock.committed.putAll(calculated.committedItems);
        newCarrierStores.clear();checkingCarriers=null;
        inputFluidCredits=new LinkedHashMap<>(calculated.inputFluidCredits);
        inputFluidIdentities=calculated.inputFluidIdentities;
        if(incidental>=0){
            incidentalRunsLeft.computeIfAbsent(incidental,calculated.runs::get);
            recipeRuns.put(incidental,calculated.runs.get(incidental));
            LOG.info("event=serial_incidental_output runTask="+taskId+" recipe="+incidental);
        }else{recipeRuns.putAll(calculated.runs);}
        calculated.slotInputAllocations.forEach((id,allocations)->slotInputAllocations.put(id,new ArrayList<>(allocations)));
        slotInputDependencies.addAll(calculated.slotInputDependencies);
        orderSlotCandidateProducersFirst();
        recipeOutputDemand.clear();recipeOutputDemand.putAll(calculated.outputDemand);
        recipeItemBudgets.clear();calculated.recipeItems.forEach((id,amounts)->recipeItemBudgets.put(id,new LinkedHashMap<>(amounts)));
        copyBudgets(calculated.machineItemBudgets,machineItemBudgets);
        copyBudgets(calculated.machineFluidBudgets,machineFluidBudgets);
        confirmedRecipeCrafts.clear();brokenToolCells.clear();
        if(recipeRuns.isEmpty()){return true;}
        calculated.verifyBatches(plan,route,id->{
            FrozenSlotInputBatch frozen=frozenSlotInputBatch(id,recipeRuns.get(id));
            return frozen==null?null:frozen.identities;
        });
        if(incidental<0){continuation.addAll(calculated.continuation);}
        if(!capacitiesFrozen&&refreshedFluidCapacity&&checkpoint!=null){checkpoint.freezeCapacities(route.recipes);}
        capacitiesFrozen=true;
        return selectRecipeBatch(stock);
    }

    // 先按已知库存试算，已满足的分支不再为未知的机器端口走动。
    private boolean retryRequiredMachines(RecipeStock stock,SerialRecipePlan.Result result){
        if(stock.deferredItems.isEmpty()&&stock.deferredFluids.isEmpty()&&stock.deferredInputs.isEmpty()){return false;}
        Set<Integer> active=new LinkedHashSet<>(result.runs.keySet());
        active.addAll(result.unverified.keySet());
        Set<String> items=new LinkedHashSet<>(),fluids=new LinkedHashSet<>();
        for(ExecutionPlan.Step step:plan.treeSteps){
            ExecutionPlan.Node node=step.node;
            if(!active.contains(node.id)){continue;}
            (node.outputKind==ExecutionPlan.OutputKind.FLUID_MB?fluids:items).add(node.output);
            items.addAll(node.verifiedOutputAlternatives);
            items.addAll(node.inputsPerRun.keySet());
            fluids.addAll(node.fluidInputsMbPerRun.keySet());
            node.verifiedItemAlternatives.values().forEach(items::addAll);
            node.verifiedFluidAlternatives.values().forEach(fluids::addAll);
        }
        for(SerialRecipePlan.Missing need:result.supplyMissing){(need.fluid?fluids:items).add(need.identity);}
        boolean retry=false;
        boolean missingLiquid=result.supplyMissing.stream().anyMatch(need->need.fluid);
        for(int group:stock.deferredItems){
            if(group>=storageGroups&&!Collections.disjoint(items,outputStock.get(sourceKey(sources.get(group).get(0))))){
                retry|=remoteFallbackItemGroups.add(group);
            }
        }
        for(Map.Entry<String,TaskConfiguration.FluidBinding> entry:stock.deferredFluids.entrySet()){
            TaskConfiguration.FluidBinding binding=entry.getValue();
            if(binding.role==Role.OUTPUT&&(fluids.contains(binding.fluidIdentity)||missingLiquid)
                    ||fluids.contains(binding.fluidIdentity)&&fluidGoals.containsKey(binding.fluidIdentity)){
                retry|=remoteFallbackFluidSources.add(entry.getKey());
            }
        }
        if(retry){return restartStockCheck();}
        for(Map.Entry<Integer,String> input:stock.deferredInputs.entrySet()){
            // 其它已绑定输入的异液也可能是缺液的唯一可取来源，仍须核实独立液格与抽取许可。
            SerialRoute.Node node=route.nodes.get(input.getKey());
            if(active.contains(route.recipes.groupFor(node.id).recipeNodeId)||missingLiquid){
                retry|=localInputs.add(input.getValue());
            }
        }
        return retry&&restartStockCheck();
    }
    private boolean retryUnverifiedRemoteStores(RecipeStock stock,String identity,boolean fluid){
        if(fluid){
            if(storage!=null){
                localSurvey=storage.resumeDeferredSurvey();
                if(localSurvey!=null){return restartStockCheck();}
            }
            for(Map.Entry<String,TaskConfiguration.FluidBinding> entry:stock.deferredFluids.entrySet()){
                TaskConfiguration.FluidBinding binding=entry.getValue();
                if(binding.role==Role.SOURCE&&fluidSourceRelated(binding.fluidIdentity,identity)
                        &&remoteFallbackFluidSources.add(entry.getKey())){return restartStockCheck();}
            }
        }
        return retryItemStore(stock);
    }
    private boolean retryItemStore(RecipeStock stock){
        // 物品仓也可能存有装液容器。一次只补查一个仓，够用后不再访问剩余未知仓。
        for(int group:stock.deferredItems){
            if(group<storageGroups&&remoteFallbackItemGroups.add(group)){return restartStockCheck();}
        }
        return false;
    }
    private void confirmStockBag(List<Stack> actual){
        LOG.info("event=backpack_refresh"+timing.source().fields+" task="+taskId+" attempt="+backpackFailures
                +" slot="+refreshSlot+" item="+(refreshSlot>=0&&refreshSlot<actual.size()
                        ?TreeCaptureDiagnostics.identity(actual.get(refreshSlot).item):"unknown")+" result=READ_OK");
        freshBackpack=false;backpackFailures=0;refreshSlot=-1;
    }
    private boolean refreshStockBag(ReflectiveOperationException failure){
        if(recipeStock==null||++backpackFailures>MAX_BACKPACK_REFRESH){return false;}
        BackpackChangedException changed=failure instanceof BackpackChangedException?(BackpackChangedException)failure:null;
        LOG.info("event=backpack_refresh"+timing.source().fields+" task="+taskId+" attempt="+backpackFailures
                +(changed==null?" reason=TIME_BUDGET":" slot="+changed.slot+" item="+changed.item)+" result=RETRY");
        // 目标一度足量时可能跳过了部分仓储。不能把跳过的仓位当作已检查。
        if(recipeStock.sufficient){restartStockCheck();}
        else{access.discardStockBag();}
        refreshSlot=changed==null?-1:changed.slot;
        recipeStock.backpack=null;recipeStock.carriedFluids=null;recipeStock.fluidHint=null;
        recipeStock.bagContents.clear();recipeStock.inspectedBag=false;
        recipeStock.checkedBag=false;
        preflightSources=null;
        freshBackpack=true;
        return true;
    }
    private void startStockCheck(ChainStock localReadings){
        recipeStock=new RecipeStock();
        recipeStock.observed.copyFrom(inheritedSources);
        recipeStock.localReadings=localReadings;
        access.discardReads();
    }
    private boolean restartStockCheck(){
        // 现场复核会生成一份新的实物快照，必须一起重建可用量。整链已提交的预留保持不变。
        startStockCheck(recipeStock.localReadings);
        preflightSources=null;catalystCheck=null;
        return true;
    }
    private boolean isFluidInput(int recipeId,String identity){
        for(ExecutionPlan.Step step:plan.treeSteps){
            if(step.node.id==recipeId){return step.node.fluidInputsMbPerRun.containsKey(identity)
                    &&!step.node.inputsPerRun.containsKey(identity);}
        }
        return false;
    }
    private boolean fluidSourceRelated(String source,String requested){
        if(source.equals(requested)){return true;}
        for(ExecutionPlan.Step step:plan.treeSteps){
            List<String> sourceCandidates=step.node.verifiedFluidAlternatives.get(source);
            if(sourceCandidates!=null&&sourceCandidates.contains(requested)){return true;}
            List<String> requestedCandidates=step.node.verifiedFluidAlternatives.get(requested);
            if(requestedCandidates!=null&&requestedCandidates.contains(source)){return true;}
        }
        return false;
    }
    /** 只对本轮所需且缺证的入口到站核验。每个面和流体至多核一次，先主选后备选。 */
    private boolean scheduleFluidChecks(RecipeStock stock,Map<String,Long> fluids,Set<String> shortfalls,
            Set<Integer> active){
        if(capacitiesFrozen||!fluidTree){return false;}
        List<SerialRecipeCapacity.FluidCheck> checks=SerialRecipeCapacity.missingFluids(plan,route,fluids);
        for(SerialRecipeCapacity.FluidCheck check:checks){
            if(!check.required||!check.usedBy(active)||fluids.getOrDefault(check.identity,0L)<1){continue;}
            if(stock.checkedInputs.add(SerialRecipeConfiguration.fluidKey(check.endpoint,check.identity))){stock.checks.add(check);}
        }
        if(!stock.checks.isEmpty()){return true;}
        for(SerialRecipeCapacity.FluidCheck check:checks){
            if(!check.coversShortfall(plan,active,shortfalls)){continue;}
            if(stock.checkedInputs.add(SerialRecipeConfiguration.fluidKey(check.endpoint,check.identity))){stock.checks.add(check);}
        }
        return !stock.checks.isEmpty();
    }
    private long carrierCount(RecipeStock stock,String item){
        return preflight==null?stock.carrierCounts.getOrDefault(item,0L)+stock.sharedCarriers.getOrDefault(item,0L)+bagAmount(stock.backpack,item)
                :preflightSources.carrierCounts.getOrDefault(item,0L);
    }
    private SerialRecipePlan.Result calculateStock(Map<String,Long> items,Map<String,Long> fluids,
            SerialRecipePlan.StockRules rules,Map<Integer,Long> roots){
        if(preflight==null){return SerialRecipePlan.calculate(plan,route,items,fluids,rules,roots);}
        for(int pass=0;pass<8;pass++){
            SerialRecipePlan.Result result=SerialRecipePlan.preflight(plan,route,items,fluids,rules,roots);
            boolean changed=preflightSources.restrictTools(result,items,false);
            if(!preflightSources.restrictTools(result,fluids,true)&&!changed){return result;}
        }
        throw new ChainStock.Changed("本次无法确定跨任务的工具占用，请重新核对");
    }
    private SerialRecipePlan.Result allocateCarriers(RecipeStock stock,Map<String,Long> items,Map<String,Long> fluids,
            SerialRecipePlan.StockRules rules,Map<Integer,Long> roots){
        CarrierStock pool=stock.carriers;
        SerialRecipePlan.Result result=calculateStock(items,fluids,rules,roots);
        if(pool.contents.isEmpty()){return result;}
        // 完整件一经占用就扣除其内部流体。新增的上游需求可能再占用其它整件。
        for(int pass=0;pass<8;pass++){
            boolean changed=false;
            for(Map.Entry<String,Contents> entry:pool.contents.entrySet()){
                String item=entry.getKey();
                long held=result.committedItems.getOrDefault(item,0L);
                if(preflight!=null){held-=preflightSources.reused(result,item,false);}
                if(held==0){continue;}
                Contents liquid=entry.getValue();
                long total=carrierCount(stock,item);
                long available=pool.drainable.getOrDefault(item,total);
                long allowed=Math.max(0L,total-held);
                if(allowed>=available){continue;}
                long debit=Math.multiplyExact(available-allowed,liquid.amountMb);
                fluids.compute(liquid.identity,(key,value)->Math.max(0,(value==null?0:value)-debit));
                pool.drainable.put(item,allowed);changed=true;
            }
            if(!changed){return result;}
            result=calculateStock(items,fluids,rules,roots);
        }
        throw new IllegalArgumentException("容器整件和内部流体的共享用量无法在本次预算内确定");
    }
    private int uniqueInputIndex(String identity,boolean fluid){
        java.util.Set<String> heads=new java.util.LinkedHashSet<>();
        for(int i=0;i<route.nodes.size();i++){
            SerialRoute.Node candidate=route.nodes.get(i);
            if(candidate.kind.input()&&candidate.kind.fluid()==fluid&&identity.equals(candidate.identity)){
                SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.groupFor(candidate.id);
                heads.add(group==null?candidate.id:SerialRecipeConfiguration.inputHead(candidate,group));
            }
        }
        if(heads.size()!=1){return -1;}
        String head=heads.iterator().next();
        for(int i=0;i<route.nodes.size();i++){if(route.nodes.get(i).id.equals(head)){return i;}}
        return -1;
    }
    private int routeInputIndex(String routeNodeId){
        for(int index=0;index<route.nodes.size();index++){
            SerialRoute.Node node=route.nodes.get(index);
            if(routeNodeId.equals(node.id)&&(node.kind.input()||node.kind.craft())){return index;}
        }
        return -1;
    }
    private static void copyBudgets(Map<Integer,Map<String,Map<String,Long>>> source,Map<Integer,Map<String,Map<String,Long>>> target){
        target.clear();
        source.forEach((id,bindings)->{
            Map<String,Map<String,Long>> copy=new LinkedHashMap<>();
            bindings.forEach((identity,actual)->copy.put(identity,new LinkedHashMap<>(actual)));
            target.put(id,copy);
        });
    }
    // 当前批次尚未写入检查点。用独立背包副本顺序扣料，只有整份配方可缩小。
    private long inputCredit(SerialRoute.Node node){
        return node.kind==SerialRoute.Kind.FLUID_INPUT&&node.identity.equals(inputFluidIdentities.get(node.id))
                ?Math.min(node.amount,inputFluidCredits.getOrDefault(node.id,0L)):0L;
    }
    private final class BatchCapacity {
        final List<Stack> original;
        final Map<String,Contents> contents=new LinkedHashMap<>();
        final Map<String,Long> held=new LinkedHashMap<>();
        List<Stack> projected;
        SerialRecipePlan.Batch candidate;
        int cursor,attempts;
        boolean loaded,checkedMerge;
        List<Stack> merged;
        List<TaskRuntime.FluidCarrierSelection> filling;
        final Map<String,Long> keepCarriers=new LinkedHashMap<>();

        BatchCapacity(List<Stack> before,SerialRecipePlan.Batch batch){
            original=new ArrayList<>(before);
            reset(batch);
        }
        void reset(SerialRecipePlan.Batch batch){
            candidate=batch;projected=new ArrayList<>(original);cursor=0;attempts++;
            combinationScan=null;filling=null;keepCarriers.clear();
            held.clear();held.putAll(ancestorBag.items);
            reservedBag.items.forEach((item,count)->held.merge(item,count,Math::max));
            for(SerialRoute.Node node:batch.nodes){
                if(node.kind==SerialRoute.Kind.ITEM_INPUT){held.merge(node.identity,node.amount,Math::addExact);}
            }
        }

        void consumeItem(SerialRoute.Node node){
            long left=node.amount;
            held.put(node.identity,held.get(node.identity)-left);
            if(bagAmount(projected,node.identity)<left+held.get(node.identity)){return;}
            for(int i=0;i<projected.size()&&left>0;i++){
                Stack stack=projected.get(i);
                if(!node.identity.equals(stack.item)){continue;}
                int used=(int)Math.min(left,stack.count);
                projected.set(i,used==stack.count?new Stack(null,0,64,stack.slotLimit)
                        :new Stack(stack.item,stack.count-used,stack.stackLimit,stack.slotLimit));
                left-=used;
            }
        }

        // 库存数、可按量排出的载体和返还空间分别核对。不能拿另一入口的模拟余液探测真实背包。
        boolean ready()throws Exception {
            try{access.requireBackpackCurrent();}
            catch(BackpackChangedException changed){refreshUnrelated(changed);}
            if(!loaded){
                if((goalReadRetries>0?access.freshGoalFluid(bag.get(0),original,contents)
                        :access.pollGoalFluid(bag.get(0),original,contents))==null){return false;}
                if(!ancestorBag.empty()){reservedBag=ancestorBag.limits(original,contents);reset(candidate);}
                loaded=true;
            }
            while(cursor<candidate.nodes.size()){
                SerialRoute.Node node=candidate.nodes.get(cursor);
                if(node.kind==SerialRoute.Kind.ITEM_INPUT){consumeItem(node);}
                if(node.kind==SerialRoute.Kind.FLUID_INPUT){
                    describe(fluidPosition(node.fluid),"核对流体投料");
                    if(!checkedMerge&&emptySlots(projected)==0&&emptySlots(original)==0){
                        EmptyFluidCarrierMerge merger=access.emptyCarrierMerge();
                        if(merger!=null){
                            merged=merger.preview(bag.get(0),noReservation,original);
                            if(merged==null){throw new BackpackChangedException();}
                        }
                        checkedMerge=true;
                    }
                    if(merged!=null&&emptySlots(projected)==0){
                        // 先投的普通物品可能只减少数量。仅复用前序步骤未触及的整组空载体。
                        boolean unchanged=true;
                        for(int i=0;i<36;i++){
                            if(!original.get(i).sameValue(merged.get(i))&&!original.get(i).sameValue(projected.get(i))){
                                unchanged=false;break;
                            }
                        }
                        if(unchanged){
                            for(int i=0;i<36;i++){
                                if(!original.get(i).sameValue(merged.get(i))){projected.set(i,merged.get(i));}
                            }
                        }
                    }
                    try{
                        long missing=node.amount-inputCredit(node);
                        if(missing>0&&!checkInput(missing==node.amount?node:new SerialRoute.Node(
                                node.id,node.kind,node.identity,missing,null,node.fluid))){return false;}
                    }catch(SerialFluidCombination.SearchLimit limit){
                        throw new SerialRouteRun.FluidInputFailure(node.id,Progress.blockedFluidInput(node.identity,
                                node.amount,-1,emptySlots(projected),"LIMIT"));
                    }
                    combinationScan=null;filling=null;keepCarriers.clear();
                }
                cursor++;
                if(carrierSliceDone()&&cursor<candidate.nodes.size()){return false;}
            }
            return true;
        }

        // 分帧试算已消耗的格子、液体及预留不变时，只更新无关占位物。可用空间变化则重新试算。
        void refreshUnrelated(BackpackChangedException changed)throws Exception {
            if(!loaded){throw changed;}
            List<Stack> actual=access.freshBackpack(bag);
            Map<String,Contents> observed=new LinkedHashMap<>();
            if(access.freshGoalFluid(bag.get(0),actual,observed)==null){throw changed;}
            for(int i=0;i<36;i++){
                Stack old=original.get(i),now=actual.get(i);
                if(old.sameValue(now)){continue;}
                if(!unreservedReplacement(old,now)||held.containsKey(old.item)||held.containsKey(now.item)
                        ||contents.containsKey(old.item)||observed.containsKey(now.item)
                        ||!projected.get(i).sameValue(old)||merged!=null&&!merged.get(i).sameValue(old)){throw changed;}
                if(filling!=null&&i<filling.size()){
                    SerialRoute.Node node=candidate.nodes.get(cursor);
                    if(filling.get(i)!=null||probeCarrier(access.fluidTransfer(),i,node.identity,
                            (int)Math.min(Integer.MAX_VALUE,node.amount),false)!=null){throw changed;}
                }
                original.set(i,now);projected.set(i,now);
                if(combinationScan!=null){combinationScan.bag.set(i,now);}
            }
            if(checkedMerge){checkedMerge=false;merged=null;}
            access.requireBackpackCurrent();
        }

        // 只从当前真实背包取单件样本，模拟后的数量仍属于各自槽位，不能重复计入。
        int sampleSlot(int slot){
            Stack value=projected.get(slot);
            if(value.count==0){return -1;}
            if(value.item.equals(original.get(slot).item)){return slot;}
            for(int i=0;i<36;i++){
                Stack sample=original.get(i);
                if(value.item.equals(sample.item)&&sample.stackLimit==value.stackLimit){return i;}
            }
            return -1;
        }

        boolean checkInput(SerialRoute.Node node)throws Exception {
            String fluid=node.identity;
            long amount=node.amount;
            long available=0;
            for(int i=0;i<36;i++){
                Stack stack=projected.get(i);
                if(stack.count==0){continue;}
                Contents liquid=contents.get(stack.item);
                if(liquid!=null&&fluid.equals(liquid.identity)){
                    available=Math.addExact(available,(long)stack.count*liquid.amountMb);
                }
            }
            available=Math.max(0L,available-reservedBag.fluids.getOrDefault(fluid,0L));
            if(available>=amount){
                CombinationScan scan=scanCombination(access.fluidTransfer(),fluid,amount,projected,true);
                if(scan==null){return false;}
                if(scan.plan!=null){
                    if(scan.inputResultsKnown){
                        List<Stack> after=SerialFluidCombination.afterInput(scan.plan,projected);
                        if(after==null){return reject(node,available,"UNKNOWN");}
                        projected=after;
                    }
                    return true;
                }
                // 额外液源不能给已经需要的空壳腾位置。只有规格不合才尝试另一来源。
                String cause=combinationCause(scan);
                // 固定单元总量足够时，等真实背包和授权仓都可核验再决定能否换装。
                if("QUANTITY".equals(cause)&&access.exchange()!=null&&(!scan.oversized.isEmpty()
                        ||scan.carriers.stream().anyMatch(c->c.returnsContainer&&c.amount>1))){return true;}
                if("SPACE".equals(cause)||!tankSource(fluid)&&!hasStoredFluid(fluid)){
                    return reject(node,available,cause);
                }
                if(hasStoredFluid(fluid)){return true;}
                available=0;
            }
            // 仓储整件还没有进入背包，返还物身份须待取到后重新核实。
            // 带标签的试装必须在实际到达液源后复制样本。
            if(hasStoredFluid(fluid)||!tankSource(fluid)||!fluid.endsWith(":null")){return true;}
            if(filling==null){filling=new ArrayList<>();}
            while(filling.size()<36){
                int slot=sampleSlot(filling.size());
                if(slot<0){filling.add(null);continue;}
                filling.add(probeCarrier(access.fluidTransfer(),slot,fluid,(int)Math.min(Integer.MAX_VALUE,amount),false));
                if(carrierSliceDone()){return false;}
            }
            // 各入口依次实际投液，不能预扣未来收货格，也不能假设将来的返还物一定是什么。
            long room=SourceCarrierCapacity.reserve(new ArrayList<>(projected),filling,held,amount-available,keepCarriers);
            if(room==SourceCarrierCapacity.SPACE||room>=0&&room<amount-available){
                // 差额小于固定容器时，还可以整件覆盖该入口，已带的余液留待下一步。
                if((room==0||room==SourceCarrierCapacity.SPACE)&&available>0){
                    long whole=SourceCarrierCapacity.reserve(new ArrayList<>(projected),filling,held,amount,
                            room==0?keepCarriers:null);
                    if(whole==SourceCarrierCapacity.SPACE){room=whole;}
                    else if(whole<0||whole>=amount){return true;}
                }
                // 尚未真实收取的返还物不作缺料证据。
                for(int i=0;i<36;i++){
                    Stack now=projected.get(i);
                    if(now.count>0&&sampleSlot(i)<0){return true;}
                }
                if(room==SourceCarrierCapacity.SPACE){
                    // 合计有货不保证任一罐能装足整件。多罐分装留给到站逐罐探测。
                    if(!tankSource(fluid,amount)){return true;}
                    // 试排已扣除了之前将消耗的原料，腾位则面对尚未消耗的真实背包。
                    keepCarriers.replaceAll((item,count)->count+held.getOrDefault(item,0L)
                            +Math.max(0L,bagAmount(original,item)-bagAmount(projected,item)));
                    return reject(node,available,"SPACE");
                }
                // 单份无法缩批时，到站核实授权仓的可续装载体，不凭背包快照提前判缺。
                return candidate.runs<=1||access.exchange()!=null||reject(node,available+room,"SOURCE");
            }
            return true;
        }

        boolean reject(SerialRoute.Node node,long available,String cause)throws Exception {
            long runs=candidate.runs;
            if(ledger!=null&&runs<=1&&"SPACE".equals(cause)){
                needSpace(original,null,1,1,"为流体返还容器腾位");
                space.keepCarriers.putAll(keepCarriers);
                return false;
            }
            if(runs<=1||attempts>=128){
                throw new SerialRouteRun.FluidInputFailure(node.id,Progress.blockedFluidInput(node.identity,node.amount,
                        available,emptySlots(projected),runs<=1?cause:"LIMIT"));
            }
            // 固定容量容器可能恰好够两份却凑不出一份，按从大到小试，不按单调容量二分。
            reset(buildBatch(candidate.recipeNodeId,runs-1));
            return false;
        }
    }
    private BatchCapacity batchCapacity;
    private boolean limitedPickup;

    private static int emptySlots(List<Stack> before){
        int count=0;
        for(Stack stack:before){if(stack.count==0){count++;}}
        return count;
    }
    private boolean treeFluid(String identity){
        if(fluidGoals.containsKey(identity)){return true;}
        for(ExecutionPlan.Step step:plan.treeSteps){
            if(step.node.fluidInputsMbPerRun.containsKey(identity)||step.node.outputFluidsMbPerRun.containsKey(identity)
                    ||step.node.verifiedFluidAlternatives.values().stream().anyMatch(choices->choices.contains(identity))){return true;}
        }
        return false;
    }

    // 仅允许本轮已在该面实查并可取的异液作为来源。不改保存的配方绑定和储罐许可。
    private TaskConfiguration.FluidBinding actualSource(TaskConfiguration.FluidBinding configured,String identity){
        if(configured.role!=Role.OUTPUT||identity.equals(configured.fluidIdentity)){return configured;}
        String key=configured.address.physicalOwnerId()+"|fluid|"+identity;
        Map<String,Long> stock=recipeStock==null?countedStock:recipeStock.counted;
        if(stock.getOrDefault(key,0L)<=0||stock.getOrDefault(key+"|side|"+configured.address.side,0L)<=0){return configured;}
        TaskConfiguration.FluidBinding active=combinationScan==null?null:combinationScan.probing;
        if(active!=null&&active.address==configured.address&&active.role==Role.OUTPUT
                &&active.stepNodeId==configured.stepNodeId&&identity.equals(active.fluidIdentity)){return active;}
        return new TaskConfiguration.FluidBinding(configured.stepNodeId,Role.OUTPUT,identity,configured.address);
    }
    private boolean tankSource(String identity){
        return tankSource(identity,1);
    }
    private boolean tankSource(String identity,long minimum){
        for(TaskConfiguration.FluidBinding configured:fluidSources){
            TaskConfiguration.FluidBinding source=actualSource(configured,identity);
            if(identity.equals(source.fluidIdentity)&&!skipped(source)
                    &&countedStock.getOrDefault(tankReadKey(source),0L)>=minimum
                    &&countedStock.getOrDefault(source.address.physicalOwnerId()+"|fluid|"+identity,0L)>=minimum){return true;}
        }
        return false;
    }
    private boolean hasStoredFluid(String identity){
        for(StockSlot slot:carrierStock.slots.values()){
            Contents liquid=carrierStock.contents.get(slot.row.item);
            if(liquid!=null&&identity.equals(liquid.identity)&&!skipped(slot.group)&&availableCarriers(slot.row,liquid)>0){return true;}
        }
        return false;
    }
    private static String combinationCause(CombinationScan scan){
        if(!scan.inputResultsKnown){return "UNKNOWN";}
        return SerialFluidCombination.plan(scan.carriers,scan.amount,4096)==null?"QUANTITY":"SPACE";
    }

    private SerialRecipePlan.Batch buildBatch(int id,long runs)throws SerialRouteRun.NodeFailure {
        try{
            FrozenSlotInputBatch frozen=frozenSlotInputBatch(id,runs);
            // 完整计划份数用于校验分槽分配，实际派发仍受本轮机会批剩余预算约束。
            long limit=incidentalRound?incidentalRunsLeft.getOrDefault(id,runs):runs;
            long demand=recipeOutputDemand.getOrDefault(id,0L);
            return frozen==null?SerialRecipePlan.batch(plan,route,id,Math.min(runs,limit),demand,
                    machineItemBudgets.getOrDefault(id,Collections.emptyMap()),machineFluidBudgets.getOrDefault(id,Collections.emptyMap()),
                    inputFluidCredits,inputFluidIdentities)
                    :SerialRecipePlan.batchWithSlotInputs(plan,route,id,Math.min(frozen.runs,limit),demand,frozen.identities);
        }catch(SerialRecipePlan.BindingFailure binding){
            throw new SerialRouteRun.NodeFailure(binding.recipeNodeId,binding.identity,binding.input,binding);
        }catch(Exception invalid){
            throw new SerialRouteRun.NodeFailure(id,invalid);
        }
    }

    // 只给当前已分配、无依赖的完整批次排优先级。负数表示预计缺格，未知布局保留原有调度。
    private int projectedSpace(SerialRecipePlan.Batch batch,List<Stack> actual){
        List<Stack> after=new ArrayList<>(actual);
        Map<String,Long> outputs=new LinkedHashMap<>();
        Map<String,Integer> limits=new LinkedHashMap<>();
        for(SerialRoute.Node n:batch.nodes){
            if(n.kind.circuit()){continue;}
            if(n.kind==SerialRoute.Kind.ITEM_INPUT){
                long left=n.amount;
                if(bagAmount(after,n.identity)-reservedBag.items.getOrDefault(n.identity,0L)<left){return Integer.MIN_VALUE;}
                for(int i=0;i<after.size()&&left>0;i++){
                    Stack stack=after.get(i);
                    if(!n.identity.equals(stack.item)){continue;}
                    int spend=(int)Math.min(stack.count,left);
                    after.set(i,new Stack(stack.count==spend?null:stack.item,stack.count-spend,stack.stackLimit,stack.slotLimit));
                    left-=spend;
                }
            }else if(n.kind==SerialRoute.Kind.ITEM_OUTPUT){
                outputs.merge(n.identity,n.pickupThreshold(),Math::addExact);
                SerialRecipeConfiguration.Capacity saved=boundCapacity(n.item,n.identity);
                if(saved!=null){limits.put(n.identity,(int)saved.stackLimit);}
            }else if(n.kind.collection()){
                for(SerialRoute.Resource resource:n.collection.resources){
                    if(resource.fluid){return Integer.MIN_VALUE;}
                    outputs.merge(resource.identity,resource.amount,Math::addExact);
                }
            }else{return Integer.MIN_VALUE;}
        }
        if(outputs.isEmpty()){return Integer.MIN_VALUE;}
        int missing=BackpackSpace.missing(after,outputs,limits);
        if(missing>0){return -missing;}
        List<Stack> occupied=new ArrayList<>();
        for(Stack stack:after){if(stack.count!=0){occupied.add(stack);}}
        return emptySlots(after)-BackpackSpace.missing(occupied,outputs,limits);
    }
    private void preferConsumption(List<Stack> before)throws Exception{
        if(oneBatch||recipeRuns.size()<2||guard==null||!slotInputDependencies.isEmpty()){return;}
        int first=recipeRuns.keySet().iterator().next();
        SerialRecipePlan.Batch head=buildBatch(first,recipeRuns.get(first));
        int free=emptySlots(before),score=projectedSpace(head,before);
        if(score>=0||score==Integer.MIN_VALUE&&free>0){return;}
        Set<Integer> earlier=new LinkedHashSet<>();
        ParallelLinks.Materials occupied=new ParallelLinks.Materials();
        int selected=-1,probes=0;
        for(int id:recipeRuns.keySet()){
            if(earlier.size()>=32||probes>=4){break;}
            boolean ready=id!=first&&readyBefore(id,earlier,occupied);
            earlier.add(id);
            occupied.add(this,id);
            if(ready){
                SerialRecipePlan.Batch other;
                try{other=buildBatch(id,recipeRuns.get(id));}
                catch(SerialRouteRun.NodeFailure deferred){continue;}
                if(projectedSpace(other,before)>free){
                    probes++;
                    if(guard.safeFirst(route,other.nodes,SerialRecipeConfiguration.recipe(plan,id))){selected=id;break;}
                }
            }
        }
        if(selected>=0){
            Map<Integer,Long> order=new LinkedHashMap<>();
            order.put(selected,recipeRuns.get(selected));order.putAll(recipeRuns);
            recipeRuns.clear();recipeRuns.putAll(order);
            LOG.info("event=backpack_consume_first runTask="+taskId+" recipe="+selected+" deferred="+first);
        }
    }

    private Boolean selectRecipeBatch(RecipeStock fresh)throws Exception {
        if(recipeBatch!=null){return false;}
        if(goalReadRetries>0&&goalRetrySequence==sequence.getAsLong()){return null;}
        List<Stack> before=fresh==null?null:fresh.backpack;
        if(ledger!=null&&batchCapacity==null&&!oneBatch&&recipeRuns.size()>1){
            if(before==null){before=goalReadRetries>0?access.freshBackpack(bag):access.goalBackpack(bag);}
            if(before==null){return null;}
            access.requireBackpackCurrent();
            preferConsumption(before);
        }
        Map.Entry<Integer,Long> next=recipeRuns.entrySet().iterator().next();
        SerialRecipePlan.Batch candidate=batchCapacity==null?buildBatch(next.getKey(),next.getValue()):batchCapacity.candidate;
        limitedPickup=false;
        if(candidate.nodes.stream().anyMatch(node->node.kind==SerialRoute.Kind.FLUID_INPUT)){
            if(batchCapacity==null){
                if(before==null){before=goalReadRetries>0?access.freshBackpack(bag):access.goalBackpack(bag);}
                if(before==null){return null;}
                batchCapacity=new BatchCapacity(before,candidate);
                if(fresh!=null&&fresh.carriedFluids!=null){
                    batchCapacity.contents.putAll(fresh.carriers.contents);
                    batchCapacity.loaded=true;
                }
            }
            if(!batchCapacity.ready()){return null;}
            limitedPickup=batchCapacity.attempts>1;
            batchCapacity=null;combinationScan=null;
        }
        goalReadRetries=0;goalReadWaiting=false;goalRetrySequence=Long.MIN_VALUE;
        recipeBatch=candidate;batchFeedConfirmed=false;
        confirmedSlotInputIdentities.clear();attemptedSlotCandidates.clear();
        ExecutionPlan.Node selectedRecipe=SerialRecipeConfiguration.recipe(plan,next.getKey());
        if(selectedRecipe!=null&&selectedRecipe.verifiedOutputAlternatives.size()>1
                &&hasCandidateDependentConsumer(selectedRecipe)
                &&recipeBatch.runs<next.getValue()){
            // 先收齐一个有界批次，再按真实候选身份重新核整棵下游计划。
            recipeRuns.put(next.getKey(),recipeBatch.runs);
        }
        alternativeBatchStation=null;
        if(recipeBatch.machineItemUse.entrySet().stream().anyMatch(entry->entry.getValue().keySet().stream().anyMatch(actual->!entry.getKey().equals(actual)))){
            alternativeBatchStation=recipeBatch.nodes.stream().filter(node->node.kind==SerialRoute.Kind.ITEM_INPUT)
                    .map(node->node.item).findFirst().orElseThrow(()->new IllegalStateException("替代投料缺少已核对的机器输入槽"));
        }
        chanceCollected=0;chanceBatchCertified=false;surplusCollected=false;forkReplan=false;
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,next.getKey());
        List<CatalystRouteBindings.Binding> selectedBindings=executionCatalystBindings(recipeBatch.nodes,catalysts);
        if(!recipe.catalysts.isEmpty()&&(checkpoint==null||selectedBindings.isEmpty()
                ||recipeBatch.nodes.stream().anyMatch(node->node.kind.craft()))){
            throw new IllegalArgumentException("配方 "+recipe.id+" 缺少可执行的原生机器催化剂绑定");
        }
        fluidCatalystBatchStation=null;
        if(!selectedBindings.isEmpty()&&recipeBatch.nodes.stream().anyMatch(node->node.kind==SerialRoute.Kind.FLUID_INPUT)){
            fluidCatalystBatchStation=selectedBindings.get(0).catalystSlots.values().iterator().next();
            access.requireStationMutation(fluidCatalystBatchStation);
        }
        confirmedInputs=0;batchInputs=0;batchFeedStarted=false;parallelFluidRetryUsed=false;
        for(SerialRoute.Node step:recipeBatch.nodes){if(step.kind.input()){batchInputs++;}}
        recipeBatchNodes.clear();for(SerialRoute.Node node:recipeBatch.nodes){recipeBatchNodes.put(node.id,node);}
        SerialRoute physical=new SerialRoute(route.worldKey,route.playerUuid,route.dimension,recipeBatch.nodes)
                .withCatalystBindings(selectedBindings);
        cleanupGroups.clear();cleanupGroups.putAll(SerialInputCleanupPlan.build(physical));
        return false;
    }
    private void orderSlotCandidateProducersFirst(){
        if(slotInputDependencies.isEmpty()||recipeRuns.size()<2){return;}
        LinkedHashMap<Integer,Long> remaining=new LinkedHashMap<>(recipeRuns),ordered=new LinkedHashMap<>();
        while(!remaining.isEmpty()){
            Integer ready=null;
            for(Integer candidate:remaining.keySet()){
                boolean waiting=false;
                for(SerialRecipePlan.SlotInputDependency dependency:slotInputDependencies){
                    if(dependency.recipeNodeId==candidate&&remaining.containsKey(dependency.producerNodeId)){
                        waiting=true;break;
                    }
                }
                if(!waiting){ready=candidate;break;}
            }
            if(ready==null){throw new IllegalArgumentException("逐槽候选上游依赖存在循环，停止执行");}
            ordered.put(ready,remaining.remove(ready));
        }
        recipeRuns.clear();recipeRuns.putAll(ordered);
    }
    private static final class FrozenSlotInputBatch{
        final long runs;final Map<String,String> identities;
        FrozenSlotInputBatch(long runs,Map<String,String> identities){this.runs=runs;this.identities=identities;}
    }
    private FrozenSlotInputBatch frozenSlotInputBatch(int recipeId,long remainingRuns){
        List<SlotCandidateAllocator.Result> allocations=slotInputAllocations.get(recipeId);
        if(allocations==null||allocations.isEmpty()){return null;}
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeId);
        SerialRecipeConfiguration.Group group=route.recipes.group(recipeId);
        if(recipe==null||group==null
                ||recipe.outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT||recipe.verifiedOutputAlternatives.size()!=1
                ||!recipe.catalysts.isEmpty()||!recipe.returnsPerRun.isEmpty()
                ||!recipe.fluidInputsMbPerRun.isEmpty()||recipes.containsKey(recipeId)){
            return null;
        }
        Map<String,Map<String,Long>> assignedRuns=new LinkedHashMap<>();
        for(SlotCandidateAllocator.Result allocation:allocations){
            allocation.runsBySlot.forEach((slot,uses)->uses.forEach((identity,count)->
                    assignedRuns.computeIfAbsent(slot,ignored->new LinkedHashMap<>()).merge(identity,count,Math::addExact)));
        }
        for(SerialRecipePlan.SlotInputDependency dependency:slotInputDependencies){
            if(dependency.recipeNodeId!=recipeId){continue;}
            SerialRecipeConfiguration.SlotCandidates slot=slotCandidate(recipeId,dependency.routeNodeId);
            if(slot==null||dependency.fluid||!dependency.consumed){return null;}
            SerialRecipeConfiguration.Candidate candidate=candidate(slot,dependency.identity);
            if(candidate==null||dependency.amount%candidate.amount!=0){return null;}
            assignedRuns.computeIfAbsent(slot.routeNodeId,ignored->new LinkedHashMap<>())
                    .merge(dependency.identity,dependency.amount/candidate.amount,Math::addExact);
        }
        Map<String,String> selected=new LinkedHashMap<>();long batchRuns=remainingRuns;long inputCount=0;
        for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
            if(slot.recipeNodeId!=recipeId||!slot.input){continue;}
            inputCount++;
            if(slot.fluid||slot.candidates.isEmpty()){return null;}
            Map<String,Long> uses=new LinkedHashMap<>(assignedRuns.getOrDefault(slot.routeNodeId,Collections.emptyMap()));
            Map<String,Long> completed=confirmedSlotInputRuns.getOrDefault(slot.routeNodeId,Collections.emptyMap());
            for(Map.Entry<String,Long> done:completed.entrySet()){
                long left=uses.getOrDefault(done.getKey(),0L)-done.getValue();
                if(left<0){return null;}
                if(left==0){uses.remove(done.getKey());}else{uses.put(done.getKey(),left);}
            }
            long total=0;for(long count:uses.values()){total=Math.addExact(total,count);}
            if(total!=remainingRuns){return null;}
            String selectedIdentity=null;long selectedRuns=0;
            for(SerialRecipeConfiguration.Candidate value:slot.candidates){
                if(value.fluid||!value.consumed){continue;}
                long available=uses.getOrDefault(value.identity,0L);
                if(available>0){selectedIdentity=value.identity;selectedRuns=available;break;}
            }
            if(selectedIdentity==null||candidate(slot,selectedIdentity)==null){return null;}
            selected.put(slot.routeNodeId,selectedIdentity);
            batchRuns=Math.min(batchRuns,selectedRuns);
        }
        long inputs=0;
        for(String nodeId:group.nodeIds){
            for(SerialRoute.Node node:route.nodes){
                if(!node.id.equals(nodeId)){continue;}
                if(node.kind==SerialRoute.Kind.ITEM_INPUT){inputs++;}
                else if(node.kind==SerialRoute.Kind.FLUID_INPUT||node.kind.craft()){return null;}
                break;
            }
        }
        if(inputs<1||inputs!=selected.size()||inputs!=inputCount||batchRuns<1){return null;}
        return new FrozenSlotInputBatch(batchRuns,selected);
    }
    private SerialRecipeConfiguration.SlotCandidates slotCandidate(int recipeId,String routeNodeId){
        for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
            if(slot.recipeNodeId==recipeId&&slot.input&&slot.routeNodeId.equals(routeNodeId)){return slot;}
        }
        return null;
    }
    private static SerialRecipeConfiguration.Candidate candidate(SerialRecipeConfiguration.SlotCandidates slot,String identity){
        for(SerialRecipeConfiguration.Candidate candidate:slot.candidates){if(candidate.identity.equals(identity)){return candidate;}}
        return null;
    }
    private Progress slotCandidateFallback(SerialRoute.Node node,long remaining,Pending finishing)throws Exception {
        if(route.recipes==null||recipeBatch==null||node.kind!=SerialRoute.Kind.ITEM_INPUT){return null;}
        Map<String,Object> request=finishing.mutation.request();
        if(!TaskSession.Kind.FEED.name().equals(request.get("kind"))){return null;}
        SerialRecipeConfiguration.SlotCandidates slot=null;
        for(SerialRecipeConfiguration.SlotCandidates candidate:route.recipes.slotCandidates){
            if(candidate.recipeNodeId==recipeBatch.recipeNodeId&&candidate.routeNodeId.equals(node.id)&&candidate.input){slot=candidate;break;}
        }
        if(slot==null){return null;}
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId);
        SerialRecipeConfiguration.Group group=route.recipes.group(recipeBatch.recipeNodeId);
        long inputCount=0;
        if(group!=null)for(String nodeId:group.nodeIds){
            for(SerialRoute.Node value:route.nodes){if(value.id.equals(nodeId)&&value.kind==SerialRoute.Kind.ITEM_INPUT){inputCount++;break;}}
        }
        if(plan.treeRoots.size()!=1||plan.treeSteps.size()!=1||!plan.stockOnlyTargets.isEmpty()||inputCount!=1
                ||recipe==null||!recipe.dependencies.isEmpty()||!slot.item.toData().equals(node.item.toData())
                ||!node.item.toData().equals(request.get("target"))
                ||recipeBatch.runs!=recipeRuns.getOrDefault(recipeBatch.recipeNodeId,0L)
                ||frozenSlotInputBatch(recipeBatch.recipeNodeId,recipeBatch.runs)==null){
            return Progress.blocked("候选搬运已确认未应用，但当前计划超出单输入回退范围");
        }
        if(confirmedSlotInputIdentities.containsKey(node.id)){
            return Progress.blocked("候选搬运已确认未应用，但本槽已有成功搬运，必须保持原身份");
        }
        if(remaining!=node.amount||Math.multiplyExact(slotCandidateAmount(slot,node.identity),recipeBatch.runs)!=node.amount){
            return Progress.blocked("候选搬运已确认未应用，但本槽已有部分进度或数量不一致");
        }
        String failed=request.get("item") instanceof String?(String)request.get("item"):null;
        if(failed==null){return Progress.blocked("候选搬运已确认未应用，但原请求身份缺失");}
        int failedIndex=-1;
        for(int i=0;i<slot.candidates.size();i++){
            if(slot.candidates.get(i).identity.equals(failed)){failedIndex=i;break;}
        }
        if(failedIndex<0){return Progress.blocked("候选搬运已确认未应用，但请求身份不属于本槽候选");}
        Set<String> tried=attemptedSlotCandidates.computeIfAbsent(node.id,ignored->new LinkedHashSet<>());
        tried.add(failed);
        List<Stack> observed=checkedBag();
        for(int i=failedIndex+1;i<slot.candidates.size();i++){
            SerialRecipeConfiguration.Candidate candidate=slot.candidates.get(i);
            if(tried.contains(candidate.identity)||candidate.fluid||!candidate.consumed
                    ||candidate.amount!=slotCandidateAmount(slot,node.identity)||bagAmount(observed,candidate.identity)<remaining){continue;}
            Map<String,String> selected=Collections.singletonMap(node.id,candidate.identity);
            SerialRecipePlan.Batch replacement=SerialRecipePlan.batchWithSlotInputs(plan,route,recipeBatch.recipeNodeId,
                    recipeBatch.runs,recipeOutputDemand.getOrDefault(recipeBatch.recipeNodeId,0L),selected);
            if(replacement.runs!=recipeBatch.runs||replacement.nodes.stream().noneMatch(input->input.id.equals(node.id)
                    &&input.kind==SerialRoute.Kind.ITEM_INPUT&&input.amount==remaining&&candidate.identity.equals(input.identity))){continue;}
            tried.add(candidate.identity);recipeBatch=replacement;recipeBatchNodes.clear();
            for(SerialRoute.Node selectedNode:replacement.nodes){recipeBatchNodes.put(selectedNode.id,selectedNode);}
            alternativeBatchStation=replacement.machineItemUse.entrySet().stream()
                    .anyMatch(entry->entry.getValue().keySet().stream().anyMatch(actual->!entry.getKey().equals(actual)))
                    ?replacement.nodes.stream().filter(input->input.kind==SerialRoute.Kind.ITEM_INPUT)
                            .map(input->input.item).findFirst().orElse(null):null;
            SerialRoute physical=new SerialRoute(route.worldKey,route.playerUuid,route.dimension,replacement.nodes);
            cleanupGroups.clear();cleanupGroups.putAll(SerialInputCleanupPlan.build(physical));
            access.discardReads();itemPreparation=null;itemSideAttempts.clear();itemSideBag=null;
            return Progress.busy("本槽候选已确认未搬运，正在按候选顺序尝试下一项");
        }
        return Progress.blocked("本槽候选已确认未搬运，背包无足量且数量兼容的下一候选");
    }
    private static long slotCandidateAmount(SerialRecipeConfiguration.SlotCandidates slot,String identity){
        for(SerialRecipeConfiguration.Candidate candidate:slot.candidates){if(candidate.identity.equals(identity)){return candidate.amount;}}
        return -1;
    }
    private boolean hasCandidateDependentConsumer(ExecutionPlan.Node producer){
        for(ExecutionPlan.Step step:plan.treeSteps){
            ExecutionPlan.Node consumer=step.node;
            if(consumer.id==producer.id||!dependsOn(consumer,producer.id,new java.util.HashSet<Integer>())){continue;}
            Set<String> accepted=new java.util.HashSet<>(consumer.inputsPerRun.keySet());
            consumer.verifiedItemAlternatives.values().forEach(accepted::addAll);
            if(producer.verifiedOutputAlternatives.stream().anyMatch(accepted::contains)){return true;}
        }
        return false;
    }
    private boolean dependsOn(ExecutionPlan.Node consumer,int target,Set<Integer> visited){
        if(!visited.add(consumer.id)){return false;}
        for(Integer dependency:consumer.dependencies){
            if(dependency==target){return true;}
            ExecutionPlan.Node child=SerialRecipeConfiguration.recipe(plan,dependency);
            if(child!=null&&dependsOn(child,target,visited)){return true;}
        }
        return false;
    }
    private boolean chanceCollection(SerialRoute.Node node){
        return recipeBatch!=null&&node!=null&&node.id.equals(recipeBatch.chanceCollectionId);
    }
    private boolean chancePrimaryOutput(SerialRoute.Node node,String identity,boolean fluid){
        return !fluid&&chanceCollection(node)&&SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId).output.equals(identity);
    }
    private long requiredCollectionOutput(SerialRoute.Node node,SerialRoute.Resource row){
        return chancePrimaryOutput(node,row.identity,row.fluid)?recipeBatch.guaranteedPrimaryItems:row.amount;
    }
    private boolean collectionComplete(SerialRoute.Node node,CollectionState group){
        if(!chanceCollection(node)){return group.done();}
        for(int i=0;i<group.collected.length;i++){
            if(group.collected[i]<requiredCollectionOutput(node,group.configuration.resources.get(i))){return false;}
        }
        return true;
    }
    private boolean certifyChanceBatch()throws Exception {
        if(recipeBatch==null||recipeBatch.chanceCollectionId==null||chanceBatchCertified){return true;}
        List<Endpoint> outputs=chanceOutputEndpoints();
        if(outputs.isEmpty()||outputs.get(0)==null){throw new IllegalStateException("保底产物未绑定原生输出槽");}
        Endpoint anchor=outputs.get(0);
        if(!reach(anchor,"核对保底产物槽位")){return false;}
        verifyBoundChanceOutputs(outputs);
        for(SerialRoute.Node node:recipeBatch.nodes){
            if(node.kind.craft()){
                throw new IllegalStateException("保底计件批次含未核实的工作台动作");
            }
            if(node.kind==SerialRoute.Kind.ITEM_INPUT||node.kind.circuit()){
                requireSameChanceMachine(anchor,node.item);
                if(node.kind==SerialRoute.Kind.ITEM_INPUT){access.boundSlotLimit(node.item);}
            }
        }
        chanceBatchCertified=true;
        return true;
    }
    private List<Endpoint> chanceOutputEndpoints(){
        SerialRoute.Node collection=recipeBatchNodes.get(recipeBatch.chanceCollectionId);
        return collection.collection==null?Collections.singletonList(collection.item):collection.collection.itemSlots;
    }
    private void verifyBoundChanceOutputs(List<Endpoint> slots)throws Exception {
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId);
        SerialRecipeConfiguration.Group group=route.recipes.group(recipe.id);
        for(Endpoint slot:slots){
            requireSameChanceMachine(slots.get(0),slot);
            SerialRecipeConfiguration.Capacity saved=group.capacities.get(SerialRecipeConfiguration.itemKey(slot,recipe.output));
            if(saved==null||saved.fluid||saved.slotLimit!=access.boundSlotLimit(slot)){
                throw new IllegalStateException("保底产物的绑定输出槽容量已改变");
            }
        }
    }
    private void verifyChanceMutation(Endpoint point,boolean verifyInputSlot)throws Exception {
        if(recipeBatch==null||recipeBatch.chanceCollectionId==null){return;}
        List<Endpoint> outputs=chanceOutputEndpoints();
        requireSameChanceMachine(outputs.get(0),point);
        verifyBoundChanceOutputs(outputs);
        if(verifyInputSlot){access.boundSlotLimit(point);}
    }
    private static void requireSameChanceMachine(Endpoint machine,Endpoint point){
        if(point==null||point.location!=TaskConfiguration.Location.BLOCK||!machine.worldKey.equals(point.worldKey)
                ||machine.dimension!=point.dimension||machine.x!=point.x||machine.y!=point.y||machine.z!=point.z){
            throw new IllegalStateException("保底配方的投料和收货须全部绑定同一台原生机器");
        }
    }
    private static long bagAmount(List<Stack> bag,String identity){
        long result=0;for(Stack stack:bag){if(identity.equals(stack.item)){result=Math.addExact(result,stack.count);}}return result;
    }
    // 盘点结果只改变检索次序。首选失效后仍逐个核实其余来源，每个来源只出现一次。
    private int sourceAt(int preferred){
        return firstSlot(sourceIndex,preferred);
    }
    private static int firstSlot(int index,int preferred){
        return index>preferred?index:index==0?preferred:index-1;
    }
    private TaskConfiguration.FluidBinding fluidSource(String identity){
        if(retryFluidSource!=null&&identity.equals(retryFluidSource.fluidIdentity)&&!skipped(retryFluidSource)){
            TaskConfiguration.FluidBinding result=retryFluidSource;
            retryFluidSource=null;
            return result;
        }
        int preferred=fluidLocations.getOrDefault(identity,-1);
        for(int i=0;i<32&&sourceIndex<fluidSources.size();i++){
            TaskConfiguration.FluidBinding source=actualSource(fluidSources.get(sourceAt(preferred)),identity);
            if(identity.equals(source.fluidIdentity)&&!skipped(source)){return source;}
            sourceIndex++;
        }
        return null;
    }
    // 清槽尚未经过此机器时，也可按盘点过的实体输入罐取料。每件重新核实剩余量和权限。
    private Progress takeDisplaced(String identity,long missing,List<Stack> before)throws Exception {
        Map<String,Long> balances=recipeStock==null?countedStock:recipeStock.counted;
        if(takingDisplaced==null){
            for(DisplacedInput candidate:displacedInputs.values()){
                if(identity.equals(candidate.tank.identity)&&balances.getOrDefault(candidate.key,0L)>0){
                    takingDisplaced=candidate;displacedNeed=missing;break;
                }
            }
        }
        if(takingDisplaced==null){return null;}
        DisplacedInput input=takingDisplaced;
        if(!identity.equals(input.tank.identity)||displacedInputs.get(input.key)!=input){
            throw new IllegalStateException("待取回的输入罐液体与本步不符，请重新核对");
        }
        if(!reach(fluidPosition(input.at),"取回其他输入罐的材料")){return Progress.busy();}
        GenericFluidPort.Tank actual=access.pollInputCleanupTank(input.at,input.separate);
        if(actual==null){return Progress.busy();}
        long left=balances.getOrDefault(input.key,0L);
        if(!identity.equals(actual.identity)||actual.capacityMb!=input.tank.capacityMb
                ||availableFluid(input.key,identity,actual.amountMb)!=left){
            throw new IllegalStateException("待取回的输入罐存量已变化，请重新核对");
        }
        Progress progress=takeOldLiquid(access.fluidTransfer(),input.at,identity,Math.min(displacedNeed,left),before,
                input.direction(),"取回其他输入罐的材料");
        if(pending!=null||fluidPreparation!=null||fillSearch!=null||space!=null||progress.blockage()!=null){takingDisplaced=null;}
        return progress;
    }
    private Progress takeSupplyFluid(String identity,long missing,List<Stack> before)throws Exception {
        if(sourceIndex>=fluidSources.size()){
            Progress displaced=takeDisplaced(identity,missing,before);
            if(displaced!=null){return displaced;}
            if(combinationScan!=null&&identity.equals(combinationScan.identity)&&combinationScan.amount==missing
                    &&!combinationScan.keepCarriers.isEmpty()&&sameBag(combinationScan.bag,before)){
                return waitForSourceSpace(combinationScan,before);
            }
            if(sourceBlockedReason!=null&&combinationScan!=null){
                Progress fallback=wholeSourceFallback(combinationScan,before);
                if(fallback!=null){return fallback;}
                return obtainFillCarrier(identity,combinationScan.fillLimit,before,"从储罐取补料");
            }
            throw new IllegalStateException("补料储罐已无足够可取流体，请重新开始核对");
        }
        TaskConfiguration.FluidBinding source=fluidSource(identity);
        if(source==null){return Progress.busy();}
        GenericFluidPort.Observation observed=readSourceTank(source,"从储罐取补料",false);if(observed==null){return Progress.busy();}
        long available=sourceAmount(source.address,identity,observed);
        if(available==0){sourceIndex++;return Progress.busy();}
        if(combinationScan==null||!identity.equals(combinationScan.identity)||combinationScan.amount!=missing||!sameBag(combinationScan.bag,before)){
            combinationScan=new CombinationScan(identity,before,missing,true);combinationScan.sourceNeed=missing;
        }
        Boolean prepared=prepareSourceDrain(access.fluidTransfer(),source,identity,available,before,combinationScan);
        if(Boolean.FALSE.equals(prepared)){
            sourceBlockedReason="背包没有兼容容器接收补料储罐中的流体";
            sourceIndex++;
        }
        return Progress.busy();
    }
    private long supplyRecipeTarget=-1;
    private boolean recheckSharedTarget;
    private Boolean retryGoalRead(ReflectiveOperationException changed)throws Exception{
        if(pending!=null||fluidPreparation!=null){throw changed;}
        goalBag=null;access.discardStockBag();
        goalReadWaiting=true;goalRetrySequence=sequence.getAsLong();
        if(++goalReadRetries>MAX_BACKPACK_REFRESH){
            throw new IllegalStateException("写入前背包或候选槽持续变化，复核三次仍未稳定，本次动作未执行",changed);
        }
        return null;
    }
    private Boolean readGoal() throws Exception {
        if(goalBag==null){goalBag=goalReadRetries>0?access.freshBackpack(bag):access.goalBackpack(bag);}
        List<Stack> before=goalBag;
        if(before==null){return null;}
        access.requireBackpackCurrent();
        Map<String,Long> seenItems=new LinkedHashMap<String,Long>();
        for(Stack stack:before){
            if(stack.count==0){continue;}
            String goal=appearanceGoal!=null&&plainGlove(stack.item)?appearanceGoal:stack.item;
            if(itemGoals.containsKey(goal)){seenItems.merge(goal,(long)stack.count,Math::addExact);}
        }
        for(String id:itemGoals.keySet()){monitor.observed(id,false,seenItems.getOrDefault(id,0L));}
        boolean met=satisfies(itemGoals,seenItems);
        if(!met){requireGoalOutput(itemGoals,seenItems,false);}
        if(!fluidGoals.isEmpty()){
            Map<String,Long> seenFluids=goalReadRetries>0?access.freshGoalFluid(bag.get(0),before,new LinkedHashMap<>())
                    :access.pollGoalFluid(bag.get(0),before);
            if(seenFluids==null){return null;}
            for(String id:fluidGoals.keySet()){monitor.observed(id,true,seenFluids.getOrDefault(id,0L));}
            boolean fluidsMet=satisfies(fluidGoals,seenFluids);
            if(!fluidsMet){requireGoalOutput(fluidGoals,seenFluids,true);}
            met=met&&fluidsMet;
            if(supplyGoal!=null){verifySupplyProgress(seenFluids);}
        }
        else if(supplyGoal!=null){verifySupplyProgress(seenItems);}
        return met;
    }

    private void verifySupplyProgress(Map<String,Long> totals) {
        long total=totals.getOrDefault(supplyGoal.identity,0L);
        if(supplyObserved>=0&&total<=supplyObserved&&total<supplyGoal.remaining){
            throw new IllegalStateException("补料路线执行后，背包中的目标材料没有增加");
        }
        supplyObserved=total;
    }

    private static boolean satisfies(Map<String,Long> needed,Map<String,Long> totals){
        for(Map.Entry<String,Long> entry:needed.entrySet()){
            if(totals.getOrDefault(entry.getKey(),0L)<entry.getValue()){return false;}
        }
        return true;
    }
    private void requireGoalOutput(Map<String,Long> needs,Map<String,Long> totals,boolean fluid){
        for(Map.Entry<String,Long> entry:needs.entrySet()){
            if(totals.getOrDefault(entry.getKey(),0L)<entry.getValue()&&!hasGoalOutput(route,entry.getKey(),fluid,plan)){
                throw new IllegalStateException("目前仍缺合成树目标产物，路线中没有对应的收取节点或合成节点");
            }
        }
    }
    static boolean hasGoalOutput(SerialRoute route,String identity,boolean fluid){
        return hasGoalOutput(route,identity,fluid,null);
    }
    static boolean hasGoalOutput(SerialRoute route,String identity,boolean fluid,ExecutionPlan plan){
        return route.nodes.stream().anyMatch(node->matchingOutput(node,identity,fluid,plan));
    }
    static boolean hasGoalOutput(SerialRoute route,String identity,boolean fluid,ExecutionPlan plan,int recipeId){
        SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.group(recipeId);
        return group!=null&&route.nodes.stream().anyMatch(node->group.nodeIds.contains(node.id)&&matchingOutput(node,identity,fluid,plan));
    }
    private static boolean matchingOutput(SerialRoute.Node node,String identity,boolean fluid,ExecutionPlan plan){
        return node.kind.collection()
                ?node.collection.resources.stream().anyMatch(resource->resource.fluid==fluid&&identity.equals(resource.identity))
                :node.kind.craft()? !fluid&&plan!=null&&plan.treeSteps.stream().anyMatch(step->
                        Integer.valueOf(step.node.id).equals(node.craftRecipeNodeId())&&identity.equals(step.node.output))
                :!node.kind.input()&&!node.kind.circuit()&&!node.kind.catalyst()&&node.kind.fluid()==fluid&&identity.equals(node.identity);
    }

    @Override public Progress step(SerialRoute.Node node,long remaining) throws Exception {
        requireActive();
        if(!finishWalk()){return Progress.busy(action);}
        long started=System.nanoTime();stage="node";
        carrierProbes=0;carrierProbeStarted=0;
        boolean waitingRead=false;
        try{
            if(space!=null){return serviceSpace();}
            if(fillSearch!=null){return serviceFillCarrier();}
            if(pending==null&&fluidPreparation==null&&checkpoint==null&&!node.kind.circuit()
                    &&(inputCleanup==null||inputCleanup.nativeEndpoint==null)){requireStepBag(node);}
            Progress progress=advance(node,remaining);
            if(progress.shortage()){
                shortages.record("input",taskId,route,routePositions.getOrDefault(node.id,-1),node.identity,node.kind.fluid(),
                        remaining,progress.missingCount(),-1,-1,false);
                monitor.shortage(node.identity,node.kind.fluid(),progress.missingCount());
            }
            outputWaiting=progress.waitingForOutput();
            timing.waiting(progress);
            return progress;
        }
        catch(ReadPending waiting){waitingRead=true;return Progress.busy();}
        catch(CatalystWindowTransfer.BackpackReselect changed){
            // 原生清槽独立于普通搬运。仅窗口关闭、未点击且旧请求已结算后允许重新选槽。
            if(pending!=null||inputCleanup==null){throw changed;}
            retryBeforeWrite();inputCleanup=null;invalidateSpaceReads();
            return Progress.busy("清理输入前背包槽已变化，正在重新选槽");
        }
        catch(BackpackChangedException changed){
            if(pending!=null){throw changed;}
            retryBeforeWrite();
            reportBatchInvalidation("backpack-guard");
            checkingCarriers=null;
            resetSourceObservation();
            if(node.kind.craft()){forgetCraftStock();}
            // 只重做写前检索；已确认收货的剩余量继续保留。
            access.discardReads();itemPreparation=null;fluidPreparation=null;
            itemSideAttempts.clear();itemSideBag=null;itemSideSequence=Long.MIN_VALUE;
            sourceIndex=0;sourceBlockedReason=null;outputCarrierSlot=0;
            combinationScan=null;fluidBatch=null;outputScanBag=null;inputMergedBag=null;
            if(!collectAll()&&!movedOutput){outputRemaining=-1;}
            return Progress.busy();
        }
        catch(GenericFluidTransfer.CandidateChangedException changed){
            if(pending!=null){throw changed;}
            retryBeforeWrite();
            access.discardReads();fluidPreparation=null;outputCarrierSlot=0;
            combinationScan=null;fluidBatch=null;outputScanBag=null;
            if(!collectAll()&&!movedOutput){outputRemaining=-1;}
            return Progress.busy();
        }
        catch(org.betterautosteve.inventory.InventoryLogisticsAdapter.CandidateChangedException changed){
            if(pending!=null){throw changed;}
            retryBeforeWrite();
            resetSourceObservation();
            if(node.kind.craft()){return changedCraftStock();}
            // 许可前机器自然出料会淘汰旧候选；丢弃只读进度，下一tick按新鲜库存规划。
            access.discardReads();itemPreparation=null;itemSideAttempts.clear();itemSideBag=null;
            if(!collectAll()&&!movedOutput){outputRemaining=-1;}
            return Progress.busy();
        }
        finally{
            if(!waitingRead){readBag=null;readSlots.clear();readFluids.clear();}
            long elapsed=System.nanoTime()-started;
            // 仅记录慢步骤，实机可核对卡顿对应阶段；不用每帧文件写入换取诊断。
            if(elapsed>=25000000L&&started-lastSlowReport>=1000000000L){
                lastSlowReport=started;LOG.warn("event=serial_transfer_slow stage="+stage+" nodeKind="+node.kind+" elapsedNs="+elapsed);
            }
        }
    }
    private Progress advance(SerialRoute.Node node,long remaining) throws Exception {
        requireActive();
        if(outputTiming!=null){outputTiming.steps++;}
        if(fluidPreparation!=null){return prepareFluidMove();}
        if(!node.id.equals(nodeId)){enterNode(node);}
        if(pending!=null){
            stage="pending-confirm-or-execute";
            Pending finishing=pending;
            try{
                if(!servicePending(false)){
                    return finishing.automaticClear==null?Progress.busy():Progress.busy("正在确认自动清空编程电路");
                }
            }catch(ReadPending waiting){throw waiting;}
            catch(Exception failure){
                if(finishing.automaticClear!=null){throw circuitClearFailure(failure);}
                throw failure;
            }
            if(finishing.gridReturn&&!finishing.obsolete){
                // 原物归玩家所有。失效本次选材缓存，按真实背包重选，不抵扣任何合成次数。
                invalidateSpaceReads();
                return Progress.busy("已退回合成站九宫格原物，重新核对合成材料");
            }
            if(!finishing.obsolete&&finishing.exchangeAfter!=null){
                invalidateSpaceReads();
                return Progress.busy("已确认背包换装，重新核对本次投液缺量");
            }
            confirmFluidBatch(finishing);
            // 自有搬运已经逐件落盘确认；旧原生槽守卫必须退役，否则会把自身写槽误判为外部改动并清掉余计划。
            if(finishing.fluidResult!=null||finishing.craft||finishing.collectionResource>=0&&!finishing.obsolete){access.discardGoalRead();}
            combinationScan=null;
            if(finishing.obsolete){
                if(finishing.notAppliedFailure!=null){return Progress.blocked(finishing.notAppliedFailure);}
                Progress fallback=slotCandidateFallback(node,remaining,finishing);
                if(fallback!=null){return fallback;}
                if(node.kind.craft()&&!finishing.craft&&!finishing.gridReturn){return changedCraftStock();}
                if(node.kind.craft()){forgetCraftStock();resetSourceObservation();}
                fluidBatch=null;
                access.discardReads();itemPreparation=null;itemSideAttempts.clear();itemSideBag=null;
                outputCarrierSlot=0;outputScanBag=null;
                if(!collectAll()&&!movedOutput){outputRemaining=-1;}
                return Progress.busy();
            }
            if(supplyGoal==null){
                if(finishing.itemResult!=null){
                    roundProgress.item(finishing.itemResult);
                    if(node.kind==SerialRoute.Kind.ITEM_INPUT&&node.identity.equals(finishing.itemResult.item)
                            &&(finishing.itemResult.kind==TaskSession.Kind.COLLECT||finishing.itemResult.kind==TaskSession.Kind.TAKE
                            ||finishing.itemResult.kind==TaskSession.Kind.FEED)){
                        confirmedSlotInputIdentities.putIfAbsent(node.id,finishing.itemResult.item);
                    }
                }
                else if(finishing.fluidResult!=null){roundProgress.fluid(finishing.fluidResult);}
                else if(finishing.circuitChanged){roundProgress.interrupt();}
                else if(finishing.craft){roundProgress.craft();}
            }
            long increment=finishing.outputCleanup?0:uncountedAmount(finishing,true);
            if(finishing.itemResult!=null&&finishing.itemResult.kind==TaskSession.Kind.TAKE){
                carrierStock.taken(finishing.itemResult);
                if(node.kind==SerialRoute.Kind.FLUID_INPUT){access.discardGoalRead();}
            }
            // 续装和排液都会改变原件的完整身份。不能再从同一旧身份中动用已占用的整件原料。
            if(finishing.fluidResult!=null){
                GenericFluidTransfer.Request request=finishing.fluidResult.request;
                String item=request.backpackBefore.get(request.sourceSlot).item;
                carrierStock.drainable.computeIfPresent(item,(key,left)->Math.max(0L,left-1));
            }
            if(finishing.itemResult!=null&&finishing.counts&&chancePrimaryOutput(node,finishing.itemResult.item,false)){
                chanceCollected=Math.addExact(chanceCollected,increment);
            }
            if(finishing.collectionResource>=0){
                emptyOutputChecks=0;nextOutputCheck=Long.MIN_VALUE;
                CollectionState group=collectionState;
                if(group==null||!group.nodeId.equals(node.id)){throw new IllegalStateException("收货步骤在途结果不属于当前节点");}
                int resource=finishing.collectionResource;long total=Math.addExact(group.collected[resource],increment);
                long required=requiredCollectionOutput(node,group.configuration.resources.get(resource));
                if(finishing.amount<1||(!collectAll()&&total>required)||collectAll()&&finishing.amount>group.observedRemaining){
                    throw new IllegalStateException("收货确认数量超出观察范围");
                }
                // 只有结果文件确认后记账，绝不把请求量或未知效果当作已经收齐。
                group.collected[resource]=total;
                SerialRoute.Resource resourceRow=group.configuration.resources.get(resource);
                String actual=finishing.itemResult==null?resourceRow.identity:finishing.itemResult.item;
                String expected=group.candidatePool.contains(actual)&&recipeBatch!=null
                        ?SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId).output:resourceRow.identity;
                monitor.collected(actual,resourceRow.fluid,increment,expected);
                if(collectAll()){
                    surplusCollected|=total>required;
                    group.observedRemaining-=finishing.amount;
                    if(group.observedRemaining==0){group.next();}
                    return Progress.busy();
                }
                group.next();group.visited=0;group.obstacles.clear();
                return group.done()?Progress.done():Progress.busy();
            }
            if(finishing.automaticClear!=null){
                Endpoint at=finishing.automaticClear;
                guard.confirmedClear(at);
                describe(at,"已清空编程电路");
                monitor.circuitCleared(at);
                LOG.info("event=circuit_cleared task="+taskId+" recipe="+batchId()+" target="+at.physicalInventoryId());
                return Progress.busy("已清空编程电路 ("+at.x+","+at.y+","+at.z+")，继续核对配方");
            }
            if(finishing.circuit){return Progress.done();}
            if(finishing.craft){
                if(route.recipes!=null){
                    WorkbenchTransaction.Intent crafted=WorkbenchTransaction.Intent.fromData(finishing.mutation.request());
                    spendRecipeBudget(crafted.grid,finishing.bagBefore,finishing.craftedBag,recipes.get(Integer.valueOf(node.identity)));
                }
                craftStockChanges=0;
                craftDecision=null;
                craftVariants=null;
                clearStockVariants();
                monitor.collected(finishing.craftedOutput,false,finishing.craftedAmount);
                return finishing.countsBoundCraft?Progress.verified(1)
                        :Progress.busy("已合成中间件 "+TreeCaptureDiagnostics.identity(finishing.craftedOutput));
            }
            if(finishing.merge){return Progress.busy();}
            if(!finishing.counts){
                if(finishing.itemResult!=null&&finishing.itemResult.kind==TaskSession.Kind.COLLECT
                        &&(node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind.collection())){
                    access.discardGoalRead();
                    // 已确认入包的概率副产物才可改变下一轮需求。未发生搬运时没有任何信用。
                    if(recipeBatch!=null){
                        String identity=finishing.itemResult.item;
                        ExecutionPlan.Node owner=SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId);
                        if(owner.optionalItemsPerRun.containsKey(identity)&&plan.stockOnlyItem(identity)){surplusCollected=true;}
                    }
                    // 清槽回执不计产量。仅在尚无部分收货时允许先查其它独立槽，冻结检查点仍按原序等待。
                    if(node.kind==SerialRoute.Kind.ITEM_OUTPUT&&recipeBatch!=null&&checkpoint==null
                            &&finishing.itemResult.source.sameInventorySlot(node.item)&&finishing.itemResult.sourceExpectedAfter==0
                            &&outputRemaining<0&&outputCollected==0&&!movedOutput){
                        return Progress.deferOutput();
                    }
                }
                if(node.kind==SerialRoute.Kind.FLUID_OUTPUT&&recipeBatch!=null&&checkpoint==null
                        &&finishing.fluidResult!=null&&finishing.fluidResult.request.direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER
                        &&node.fluid.toData().equals(finishing.fluidResult.request.address.toData())
                        &&collectionState==null&&outputRemaining<0&&outputCollected==0&&!movedOutput
                        &&finishing.fluidResult.tanksAfter.stream().noneMatch(t->finishing.fluidResult.request.fluidIdentity.equals(t.identity))){
                    return Progress.deferOutput();
                }
                if(node.kind.craft()){
                    if(craftRefill!=null){forgetCraftStock();sourceIndex=0;sourceBlockedReason=null;}
                    else{craftStock.taken(finishing.itemResult);}
                    craftStockChanges=0;
                    access.discardReads();craftDecision=null;
                }
                else{sourceIndex=0;sourceBlockedReason=null;}
                if(node.kind.input()){pickupGroup=finishing.pickupGroup;}
                return Progress.busy();
            }
            if(node.kind.input()){
                batchFeedStarted=true;
                if(recipeBatch!=null&&remaining==finishing.amount){
                    confirmedInputs++;
                    if(confirmedInputs==batchInputs){
                        monitor.fed(recipeBatch,SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId));
                    }
                }
                if(node.kind.fluid()){fluidBatch=null;mergeNeeded=true;inputAfterMerge=finishing.amount;return Progress.busy();}
                return Progress.verified(finishing.amount);
            }
            monitor.collected(finishing.itemResult==null?node.identity:finishing.itemResult.item,node.kind.fluid(),increment);
            movedOutput=true;
            if(finishing.itemResult!=null&&(node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind.collection())){
                activeOutputIdentity=finishing.itemResult.item;
            }
            outputRemaining-=finishing.amount;
            if(collectAll()){
                outputCollected=Math.addExact(outputCollected,increment);
                surplusCollected|=outputCollected>requiredOutput(node);
                if(outputRemaining==0&&outputCollected<requiredOutput(node)){
                    outputRemaining=-1;movedOutput=false;activeOutputIdentity=null;return Progress.waiting();
                }
            }
            if(outputRemaining==0){
                reportOutputTiming();return outputReceived(node);
            }
            return Progress.busy();
        }
        if(mergeNeeded){
            stage="empty-carrier-merge-prepare";
            EmptyFluidCarrierMerge merger=access.emptyCarrierMerge();
            EmptyFluidCarrierMerge.Request request=merger==null?null:merger.prepare(bag.get(0),noReservation);
            if(request==null){
                long amount=inputAfterMerge;
                // 完整背包还在读取时保留本阶段，下一片继续完成满包基线。
                if(amount==0){inputMergedBag=checkedBag();}
                mergeNeeded=false;inputAfterMerge=0;
                if(amount==0){return Progress.busy();}
                inputMergedBag=null;return Progress.verified(amount);
            }
            begin(new Mutation(){
                public Map<String,Object> request(){return request.toData();}
                public Map<String,Object> execute()throws Exception {
                    stage="empty-carrier-merge-execute";
                    EmptyFluidCarrierMerge.Result result;
                    try{result=merger.execute(request,exact->{
                        if(!request.toData().equals(exact)){throw new IllegalStateException("空载体合堆与已落盘请求不符");}
                    });}catch(BackpackChangedException changed){return notApplied(request.toData(),changed);}
                    if(!result.confirmed){throw new IllegalStateException("空载体合堆结果未知，请核对背包，禁止重发");}
                    return result.evidence;
                }
            },0,false);
            pending.merge=true;
            return Progress.busy();
        }
        if(!certifyChanceBatch()){return Progress.busy("正在核对原生保底产量和绑定位置");}
        Endpoint automaticClear=guard==null?null:guard.nextCircuit();
        // 先退回已绑定的旧输入。否则取走占槽物会让 GT 立即消耗旧料，下一步切方就会撞上加工中的机器。
        boolean residue=guard!=null&&guard.cleanupFirst();
        if(residue){
            Progress cleaning=cleanInputsBeforeFeed(node,true);
            if(cleaning!=null){return cleaning;}
        }
        // 输出罐核对可能直接登记抽液。旧电路未清空时先走换方流程，避免登记后再被机器守卫拒绝。
        if(recipeBatch!=null&&batchInputs>0&&!batchFeedStarted&&automaticClear==null){
            Progress occupied=checkOutputsBeforeFeed();
            if(occupied!=null){return occupied;}
        }
        if(!residue){
            Progress cleaning=cleanInputsBeforeFeed(node,false);
            if(cleaning!=null){return cleaning;}
        }
        // 本批的授权残料已处理。虚拟槽逐个确认后仍回到原节点，不推进投料或催化剂进度。
        if(automaticClear!=null){
            try{return circuit(automaticClear,0,true);}
            catch(ReadPending waiting){throw waiting;}
            catch(Exception failure){throw circuitClearFailure(failure);}
        }
        if(checkpoint!=null){
            if(node.kind.input()&&remaining==0){return Progress.done();}
            CatalystRouteBindings.Stage binding=catalysts.get(node.id);
            if(node.kind.catalyst()&&binding==null){throw new IllegalStateException("催化剂节点没有有效绑定");}
            if(binding!=null&&(node.kind.catalyst()||node.kind.input()&&binding.binding.setup==null&&!implicitCatalystReady)){
                // 有窗口在途时先让执行端处理失距释放，写入许可仍须由其核实同一检查点。
                describe(binding.machine,"前往机器检查或安装模具");
                if(guard!=null){guard.beforeWrite(false);guard.remember(binding.recipe.id);}
                Progress prepared=catalystOperations.prepare(binding,checkpoint,catalystSupply);
                if(node.kind.catalyst()||!prepared.finished()){return prepared;}
                // 旧绑定在输入节点内装模。转去仓储后不再抢回机器，实际投料仍核实原槽。
                implicitCatalystReady=true;
                catalystSourceIdentity=null;sourceIndex=0;sourceBlockedReason=null;resetSourceObservation();
            }
            if(!node.kind.circuit()){requireStepBag(node);}
        }
        if(node.kind.catalyst()){throw new IllegalStateException("催化剂执行端未接通");}
        if(collectionState!=null){return collectionOutput(node);}
        if(node.kind.circuit()){return circuit(node.item,(int)node.amount,false);}
        if(node.kind.craft()){return craft(node,remaining);}
        if(node.kind.fluid()){return node.kind.input()?fluidInput(node,remaining):fluidOutput(node);}
        return node.kind.input()?itemInput(node,remaining):itemOutput(node);
    }

    private Progress cleanInputsBeforeFeed(SerialRoute.Node node,boolean allGroups)throws Exception {
        // 多仓残料必须在首笔电路或投料前清理完。只遍历本批已经授权的清理组。
        String cleanupId=node.id;
        if(allGroups){
            for(String id:cleanupGroups.keySet()){
                if(!cleanedGroups.contains(id)){cleanupId=id;break;}
            }
        }
        SerialInputCleanupPlan.Group cleanup=cleanupGroups.get(cleanupId);
        if(cleanup!=null&&!cleanedGroups.contains(cleanupId)){
            if(unclearedPriorRound.contains(cleanup.machineKey)){
                return Progress.blocked(cleanup.hasAmbiguousCollection?"上一组没有确认同机收货（有多台候选机器）":"上一组没有确认同机收货，无法重新清理输入");
            }
            Progress cleaning=clearInputs(cleanup);
            if(!cleaning.finished()){return cleaning;}
            cleanedGroups.add(cleanupId);inputCleanup=null;
            if(allGroups&&cleanedGroups.size()<cleanupGroups.size()){
                return Progress.busy("正在核对本配方其余输入接口");
            }
        }
        return null;
    }

    private void enterNode(SerialRoute.Node node){
        implicitCatalystReady=false;
        outputWaits.clear();
        pickupGroup=-1;pickupNeeds=null;pickupTotals=null;emptyOutputChecks=0;nextOutputCheck=Long.MIN_VALUE;
        action="";target=null;machineName=machineName(node.id);
        preWriteChanges=0;nodeId=node.id;sourceIndex=0;sourceBlockedReason=null;outputRemaining=-1;outputCarrierSlot=0;activeOutputIdentity=null;
        outputCollected=0;
        catalystSourceIdentity=null;
        combinationScan=null;fluidBatch=null;outputTiming=null;outputScanBag=null;movedOutput=false;
        itemSideAttempts.clear();itemSideBag=null;resetSourceObservation();forgetCraftStock();craftStockChanges=0;
        Set<String> candidates=node.kind.collection()?candidateOutputPool(node):Collections.emptySet();
        collectionState=node.kind.collection()?new CollectionState(node,node.collection,candidates):null;
        // 同一共用物品端点的所有身份连续核对。保持资源编号和同槽优先级，回执仍按原资源入账。
        if(collectionState!=null&&collectAll()&&node.collection.fluidPorts.isEmpty()){
            collectionState.pairs.sort(java.util.Comparator.comparingInt(pair->pair[1]));
        }
    }

    private Progress clearInputs(SerialInputCleanupPlan.Group group)throws Exception {
        stage="input-cleanup";
        if(!group.overlappingOutputSlots.isEmpty()){return Progress.blocked("同一物品槽同时绑定输入和收货，无法安全清理");}
        if(inputCleanup==null){inputCleanup=new InputCleanup();}
        InputCleanup cleaning=inputCleanup;
        if(cleaning.nativeEndpoint!=null){
            if(guard!=null){guard.resumeCleanup();}
            // 原生窗口打开或正在释放时，不能借默认容器接口远读。重新靠近后再核对绑定容量。
            Progress progress=access.pollNativeInputCleanup(cleaning.nativeEndpoint,cleaning.nativeItem,cleaning.nativeBagSlot,
                    cleaning.nativeAmount,cleaning.nativeCheckpoint,this::writeCleanupJournal,this::resumeCleanupStation,cleaning.returnPermit);
            if(progress==null){throw new IllegalStateException("原生清槽请求已失去授权");}
            if(progress.finished()){
                if(cleaning.catalystBefore!=null){
                    catalystSupply.confirmed(cleaning.catalystBefore,cleaning.nativeEndpoint,cleaning.nativeItem,cleaning.nativeAmount,false);
                    cleaning.catalystBefore=null;
                }
                cleaning.nativeEndpoint=null;cleaning.returnPermit=null;cleaning.nativeCheckpoint=null;
                access.discardReads();readBag=null;readSlots.clear();
                return Progress.busy("已取回输入槽中的物品");
            }
            return progress;
        }
        Progress progress;
        if(cleaning.items<group.itemSlots.size()){
            progress=clearInputSlot(group.itemSlots.get(cleaning.items),null);
        }else if(cleaning.fluids<group.fluidInputs.size()){
            progress=clearInputTank(group.fluidInputs.get(cleaning.fluids),group.fluidOutputPossible);
        }else if(cleaning.catalysts<group.catalystSlots.size()){
            Endpoint slot=group.catalystSlots.get(cleaning.catalysts);
            CatalystRouteBindings.Stage binding=catalysts.get(group.catalystStarts.get(slot.physicalSlotId()));
            if(binding==null||checkpoint==null){return Progress.blocked("催化剂槽缺少本轮配方绑定");}
            progress=clearInputSlot(slot,binding);
        }else{return Progress.done();}
        return cleaning.items==group.itemSlots.size()&&cleaning.fluids==group.fluidInputs.size()
                &&cleaning.catalysts==group.catalystSlots.size()?Progress.done():progress;
    }

    private boolean resumeCleanupStation(Endpoint endpoint)throws Exception {
        if(!access.reach(endpoint)){return false;}
        verifyChanceMutation(endpoint,true);
        return true;
    }

    private Future<Void> writeCleanupJournal(Map<String,Object> request,Map<String,Object> receipt)throws Exception {
        return access.journal(journal(request,receipt));
    }

    private Progress clearInputSlot(Endpoint endpoint,CatalystRouteBindings.Stage binding)throws Exception {
        // 同一物理槽可能在下一棵树成为普通输入。仍由原账本核实退件，不能走无账本清槽。
        CatalystRunFile recorded=catalystSlots.recorded(endpoint);
        boolean catalyst=binding!=null||recorded!=null;
        if(!reach(endpoint,"清理机器输入槽")){return Progress.busy("正在前往机器清理输入槽");}
        TaskRuntime.Slot from=catalyst?access.pollCatalystCleanupRead(endpoint):readSlot(endpoint);
        if(from==null){throw new ReadPending();}
        InputCleanup cleaning=inputCleanup;
        CatalystReturn permit=null;
        CatalystRunFile journal=recorded==null?checkpoint:recorded;
        int required=1;
        if(catalyst){
            if(!from.endpoint.toData().equals(endpoint.toData())){return Progress.blocked("催化剂槽状态已改变");}
            if(catalystSlots.occupied(endpoint,checkpoint)){return Progress.blocked("催化剂槽仍由另一批次使用");}
            CatalystLedger.Snapshot saved=journal.poll();
            // 轮询可能刚好确认上一笔退件，原账本此时不再持有该槽。下次重新读槽和归属。
            if(saved==null||recorded!=catalystSlots.recorded(endpoint)){return Progress.busy();}
            if(saved.pending!=null){return Progress.blocked("催化剂操作结果未确认");}
            CatalystLedger.Debt matched=null;
            for(CatalystLedger.Debt debt:saved.debts){
                if(!endpoint.sameInventorySlot(debt.slot)){continue;}
                if(!debt.identity.equals(from.item)||from.count<debt.amount){
                    return Progress.blocked("上组催化剂已变化，无法确认取回"
                            +TreeCaptureDiagnostics.slotEvidence(true,endpoint.slot,from.item,from.count),Collections.singletonMap(debt.identity,debt.amount));
                }
                matched=debt;
                required=(int)debt.amount;
                break;
            }
            if(recorded!=null&&matched==null){return Progress.blocked("共用催化剂槽的归还记录已变化");}
            boolean enough=true;
            if(binding!=null&&journal!=checkpoint){
                for(Map.Entry<String,Endpoint> entry:binding.binding.catalystSlots.entrySet()){
                    if(endpoint.sameInventorySlot(entry.getValue())){
                        enough=matched.amount>=binding.recipe.catalysts.get(entry.getKey());
                        break;
                    }
                }
            }
            if(binding!=null&&from.count>0&&enough&&binding.acceptsAt(endpoint.slot,from.item)&&(matched==null||matched.slot.side==endpoint.side)){
                if(journal!=checkpoint){
                    LOG.info("event=catalyst_shared"+timing.source().fields+" task="+taskId+" recipe="+batchId()
                            +" originalFeed="+matched.nodeId+" slot="+endpoint.slot+" item="+TreeCaptureDiagnostics.identity(from.item)
                            +" count="+matched.amount);
                }
                // 不移动预装堆叠。prepare 会在原生槽重新核验并登记实际所需件数。
                cleaning.catalysts++;
                return Progress.busy("正在核对绑定的输入槽");
            }
            // 跨树证据只允许退回旧件。等待文件读取期间每次重查实物，不改变本配方的可用候选。
            Endpoint original=matched!=null?matched.slot:from.count==0?null:
                    CatalystPreflight.boundReturn(catalysts.values(),endpoint,from.item);
            if(from.count>0&&original==null){
                if(cleaning.lookupSlot!=endpoint){
                    cleaning.savedCatalysts=access.readSavedCatalysts(endpoint);
                    cleaning.lookupSlot=endpoint;
                }
                if(!cleaning.savedCatalysts.isDone()){return Progress.busy("正在核对绑定的输入槽");}
                original=cleaning.savedCatalysts.get().get(from.item);
                if(!endpoint.sameInventorySlot(original)){
                    return Progress.blocked("催化剂槽里有未授权取出的物品"
                            +TreeCaptureDiagnostics.slotEvidence(true,endpoint.slot,from.item,from.count),Collections.singletonMap(from.item,(long)from.count));
                }
            }
            if(original!=null&&original.side!=endpoint.side){
                if(!reach(original,"清理机器输入槽")){return Progress.busy("正在前往机器清理输入槽");}
                TaskRuntime.Slot old=access.pollCatalystCleanupRead(original);
                if(old==null){throw new ReadPending();}
                if(!old.endpoint.toData().equals(original.toData())||!from.item.equals(old.item)||from.count!=old.count){
                    return Progress.blocked("催化剂槽状态已改变");
                }
                permit=new CatalystReturn(endpoint,original,from.item);
                endpoint=original;
                from=old;
            }
        }
        if(from.count==0){
            if(catalyst){cleaning.catalysts++;}else{cleaning.items++;}
            return Progress.busy("正在核对绑定的输入槽");
        }
        List<Stack> before=checkedBag();
        int bestSlot=-1,bestAmount=0;
        long room=0;
        for(int slot=0;slot<before.size();slot++){
            Stack target=before.get(slot);
            if(target.count!=0&&!from.item.equals(target.item)){continue;}
            if(catalyst&&target.count!=0&&from.stackLimit!=target.stackLimit){continue;}
            int limit=Math.min(from.stackLimit,target.slotLimit);
            if(target.count!=0){limit=Math.min(limit,target.stackLimit);}
            int amount=Math.min(from.count,limit-target.count);
            if(amount>0){room+=amount;}
            if(amount>bestAmount){bestSlot=slot;bestAmount=amount;}
        }
        Map<String,Long> item=Collections.singletonMap(from.item,(long)from.count);
        int returning=recorded!=null?required:from.count;
        bestAmount=Math.min(bestAmount,returning);
        if(ledger!=null&&(catalyst&&room<returning||bestAmount<required)){
            return needSpace(before,from.item,returning,from.stackLimit,catalyst?"取回催化剂":"清理输入槽");
        }
        if(catalyst&&room<returning){return Progress.blocked("背包空间不足，无法取回催化剂",item);}
        if(bestAmount<required){
            String reason=required>1?"退还原催化剂需一个背包槽，至少能放下 "+required+" 件":"背包空间不足，无法清理输入槽";
            return Progress.blocked(reason,item);
        }
        verifyChanceMutation(endpoint,true);
        if(guard!=null){guard.beforeWrite(false);}
        Progress nativeMove=access.pollNativeInputCleanup(endpoint,from.item,bestSlot,bestAmount,journal,this::writeCleanupJournal,this::resumeCleanupStation,permit);
        if(nativeMove==null){
            if(!catalyst&&move(from,asSlot(bag.get(bestSlot),before.get(bestSlot)),bestAmount,
                    TaskSession.Kind.INPUT_CLEANUP,Role.INPUT,before,false)){
                return Progress.busy("正在取回输入槽中的物品");
            }
            return Progress.blocked("输入槽拒绝取出物品",item);
        }
        if(nativeMove.finished()){
            if(catalyst){catalystSupply.confirmed(before,endpoint,from.item,bestAmount,false);}
            access.discardReads();readBag=null;readSlots.clear();
        }else{
            if(catalyst){cleaning.catalystBefore=new ArrayList<>(before);}
            cleaning.nativeEndpoint=endpoint;cleaning.nativeItem=from.item;cleaning.nativeBagSlot=bestSlot;cleaning.nativeAmount=bestAmount;
            cleaning.returnPermit=permit;
            cleaning.nativeCheckpoint=journal;
        }
        return nativeMove.finished()?Progress.busy("已取回输入槽中的物品"):nativeMove;
    }

    private Progress clearInputTank(SerialRoute.Node node,boolean separateOutput)throws Exception {
        GenericFluidPort.Address endpoint=node.fluid;
        if(!reach(fluidPosition(endpoint),"清理机器输入罐")){return Progress.busy("正在前往机器清理输入罐");}
        InputCleanup cleaning=inputCleanup;
        if(route.recipes!=null&&cleaning.fluidIdentity==null){
            GenericFluidPort.Observation observed=access.pollBoundInput(endpoint,node.identity);
            if(observed==null){throw new ReadPending();}
            GenericFluidPort.Tank contents=boundInput(observed,node);
            SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
            SerialRecipeCapacity.requireFluid(group.capacities.get(fluidInputKey(node.id,endpoint,node.identity)),observed);
            if(contents.amountMb==0||node.identity.equals(contents.identity)){
                if(contents.amountMb>0){
                    String key=ChainStock.inputKey(endpoint,contents.identity,observed.tanks.size()>1);
                    long held=ancestorBag.heldFluid(key);
                    long free=contents.amountMb-held;
                    if(free<0||held>contents.capacityMb-node.amount){
                        return Progress.blocked("扣除其它配方预留量后，输入罐已无法容纳本批用量");
                    }
                    if(guard!=null){guard.retainInputFluid(node,contents.amountMb);}
                    retainedAmounts.put(node.id,contents.amountMb);
                    if(free>0){retainedByNode.put(node.id,Math.min(node.amount,free));}
                }
                cleaning.fluids++;combinationScan=null;
                return Progress.busy("已核对输入罐现货，仅补足缺量");
            }
            if(ancestorBag.heldFluid(ChainStock.inputKey(endpoint,contents.identity,observed.tanks.size()>1))>0){
                return Progress.blocked("输入罐异液已被其它配方预留，不能抽出");
            }
            cleaning.fluidIdentity=contents.identity;
        }
        GenericFluidPort.Tank tank=access.pollInputCleanupTank(endpoint,separateOutput);
        if(tank==null){throw new ReadPending();}
        if(route.recipes!=null){
            SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
            SerialRecipeConfiguration.Capacity saved=group==null?null:group.capacities.get(fluidInputKey(node.id,endpoint,node.identity));
            if(saved==null||!saved.fluid||saved.tankCapacity!=tank.capacityMb){
                throw new IllegalStateException("绑定容量已改变：("+endpoint.x+","+endpoint.y+","+endpoint.z+") 输入罐；实际 "+tank.capacityMb+" mB");
            }
        }
        if(route.recipes==null&&tank.amountMb>0&&node.identity.equals(tank.identity)){
            long held=ancestorBag.heldFluid(ChainStock.inputKey(endpoint,tank.identity,separateOutput));
            if(held>tank.amountMb||held>tank.capacityMb-node.amount){
                return Progress.blocked("输入罐预留量或容量已变化");
            }
            retainedAmounts.put(node.id,tank.amountMb);
            if(tank.amountMb>held){retainedByNode.put(node.id,Math.min(node.amount,tank.amountMb-held));}
            cleaning.fluids++;cleaning.fluidIdentity=null;combinationScan=null;
            return Progress.busy("已核对输入罐现货，仅补足缺量");
        }
        if(route.recipes!=null&&tank.amountMb>0&&!tank.identity.equals(cleaning.fluidIdentity)){
            return Progress.blocked("准备取回时输入罐液体身份改变，请重新核对");
        }
        if(tank.amountMb==0){
            cleaning.fluids++;cleaning.fluidIdentity=null;combinationScan=null;
            return Progress.busy("正在核对绑定的输入罐");
        }
        GenericFluidTransfer transfer=access.fluidTransfer();
        List<Stack> before=checkedBag();
        if(!tank.identity.equals(cleaning.fluidIdentity)){
            cleaning.fluidIdentity=tank.identity;combinationScan=null;
        }
        GenericFluidTransfer.Direction direction=separateOutput?GenericFluidTransfer.Direction.SEPARATE_INPUT_TANK_TO_CARRIER
                :GenericFluidTransfer.Direction.INPUT_TANK_TO_CARRIER;
        return takeOldLiquid(transfer,endpoint,tank.identity,tank.amountMb,before,direction,"取回输入罐液体");
    }

    @Override public CatalystLedger.Snapshot pollCheckpoint()throws Exception {return checkpoint.poll();}
    @Override public void saveCheckpoint(CatalystLedger.Snapshot snapshot){checkpoint.save(snapshot);}
    @Override public CatalystLedger.Snapshot prepareBatch(CatalystLedger.Snapshot snapshot){
        if(route.recipes==null){return snapshot;}
        if(recipeBatch==null){throw new IllegalStateException("尚未确认本次完整配方批次");}
        return snapshot.withBatch(recipeBatch);
    }

    @Override public void beginNode(SerialRoute.Node node){enterNode(node);}

    @Override public Progress returnCatalysts(CatalystLedger.Snapshot snapshot)throws Exception {
        requireActive();
        if(space!=null){return finishWalk()?serviceSpace():Progress.busy(action);}
        returningCollected=snapshot.rounds>0&&!snapshot.debts.isEmpty();
        describe(snapshot.debts.isEmpty()?null:snapshot.debts.get(0).slot,returningCollected?"已收货，正在取回模具":"取回模具");
        if(!snapshot.debts.isEmpty()&&checkpoint.occupied(snapshot.debts.get(0).slot)){
            return Progress.busy("等待共用催化剂批次收货");
        }
        if(guard!=null&&route.recipes!=null&&!snapshot.debts.isEmpty()){
            CatalystRouteBindings.Stage stage=catalysts.get(snapshot.debts.get(0).nodeId);
            if(stage==null){throw new IllegalStateException("无法核实待归还催化剂的机器");}
            if(!guard.returnable(route,stage.recipe)){return Progress.busy("等待机器完成，暂不取回催化剂");}
        }
        try{return catalystOperations.returnCatalysts(snapshot,checkpoint,catalystSupply);}
        catch(ReadPending waiting){return Progress.busy();}
        finally{readBag=null;}
    }

    @Override public List<Map<String,Object>> collectionProgress(){
        CollectionState group=collectionState;if(group==null||!group.nodeId.equals(nodeId)){return Collections.emptyList();}
        List<Map<String,Object>> rows=new ArrayList<>();
        for(int i=0;i<group.collected.length;i++){
            SerialRoute.Resource resource=group.configuration.resources.get(i);Map<String,Object> row=new LinkedHashMap<>();
            row.put("fluid",resource.fluid);row.put("identity",resource.identity);
            row.put("amount",requiredCollectionOutput(recipeBatchNodes.get(nodeId),resource));
            row.put("collected",group.collected[i]);
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }
    private Progress outputReceived(SerialRoute.Node node){
        if(recipeBatch!=null){confirmedBatchOutputs.add(node.id);}
        return Progress.done();
    }

    private Progress blockedCollection(SerialRoute.Node node,String identity,boolean fluid,long missing,OutputObstacle obstacle){
        Endpoint at=obstacle.endpoint;
        describe(at,fluid?"收货（流体）":"收货（物品）");
        String cause=obstacle.denied?"输出位置拒绝取出":fluid?"流体容器或背包空间不足":"背包空间不足";
        String unit=fluid?" mB":" 件";
        String label=fluid?GameDisplayNames.fluidRegistryName(identity):TreeCaptureDiagnostics.identity(identity);
        if(label==null||label.length()>160){label=fluid?"流体":"物品";}
        String location="("+at.x+","+at.y+","+at.z+")"+(fluid?"":" 槽 "+at.slot);
        return Progress.blockedOutput(cause+"，还缺 "+missing+unit+"；"+location+" 留有 "+label+" "+obstacle.available+unit,
                identity,fluid,obstacle.available,missing,obstacle.denied,at.slot);
    }

    private Progress singleOutputObstacle(SerialRoute.Node node,String identity,long available,boolean denied){
        long missing=requiredOutput(node)-outputCollected;
        if(collectAll()&&missing<=0){reportOutputTiming();return outputReceived(node);}
        boolean fluid=node.kind.fluid();
        return blockedCollection(node,identity,fluid,missing,new OutputObstacle(
                fluid?fluidPosition(node.fluid):node.item,available,denied));
    }

    private Progress collectionOutput(SerialRoute.Node node)throws Exception {
        CollectionState group=collectionState;
        if(group==null||!group.configuration.ready()){throw new IllegalStateException("收货步骤尚未配置完整");}
        if(group.visited==0&&sequence.getAsLong()<nextOutputCheck){return Progress.waiting();}
        boolean all=collectAll();
        if(!all&&group.done()){return Progress.done();}
        if(group.visited>=group.pairs.size()){
            group.visited=0;
            boolean flush=false,deferred=false;
            boolean blocked=!group.obstacles.isEmpty();
            for(OutputWait wait:outputWaits.values()){
                deferred|=!wait.deferred.isEmpty();
                flush|=wait.endSweep(blocked);
            }
            if(flush){group.obstacles.clear();return Progress.busy();}
            // 额外库存不能阻止结批，也不能把另一种尚未出现的产物误报成拒取。
            for(Map.Entry<Integer,OutputObstacle> entry:group.obstacles.entrySet()){
                int index=entry.getKey();
                SerialRoute.Resource resource=group.configuration.resources.get(index);
                long missing=requiredCollectionOutput(node,resource)-group.candidateCollected(index);
                if(missing>0){
                    OutputObstacle obstacle=entry.getValue();
                    if(obstacle.occupied!=null){return occupiedOutput(obstacle.occupied,obstacle.cause);}
                    return blockedCollection(node,resource.identity,resource.fluid,missing,obstacle);
                }
            }
            group.obstacles.clear();
            if(collectionComplete(node,group)){return outputReceived(node);}
            return waitingForOutput(deferred);
        }
        int[] pair=group.pairs.get(group.cursor);int index=pair[0];
        SerialRoute.Resource resource=group.configuration.resources.get(index);
        long missing=requiredCollectionOutput(node,resource)-group.candidateCollected(index);
        if(!all&&missing==0){group.next();return Progress.busy();}
        group.activeResource=index;
        if(!resource.fluid){
            Endpoint endpoint=group.configuration.itemSlots.get(pair[1]);
            if(!reach(endpoint,"收货（物品）")){return Progress.busy();}
            TaskRuntime.Slot output=readSlot(endpoint);
            if(!resource.identity.equals(output.item)||output.count==0){
                // 同组副产物和候选由自己的资源行结算，只有组外物品才走不计进度的收取。
                if(group.observedRemaining>0){return Progress.blocked("已开始收取的产物发生变化，请核对当前输出槽");}
                if(output.count>0&&!configuredCollectionOutput(group,endpoint,output.item)){
                    return clearItemOutput(endpoint,output,"共用收货");
                }
                group.next();
                // 最新实查为空时，本轮同一物理槽其余物品也为空。下一轮仍须到站重新读。
                if(all&&output.count==0&&group.configuration.fluidPorts.isEmpty()){
                    while(group.visited<group.pairs.size()&&group.pairs.get(group.cursor)[1]==pair[1]){group.next();}
                }
                return Progress.busy();
            }
            long available=availableItems(output);
            if(available==0){
                if(group.observedRemaining>0){return Progress.blocked("已开始收取的产物发生变化，请核对当前输出槽");}
                return clearItemOutput(endpoint,output,"共用收货");
            }
            if(all&&group.observedRemaining<0&&delayItemOutput(node,output,available,missing)){
                group.next();return Progress.busy();
            }
            if(all){missing=observeCollectionAmount(group,available);}
            List<Stack> before=checkedBag();
            if(lacksRoom(before,output,Math.min(missing,available))&&before.stream().noneMatch(stack->itemOutputSpace(output,stack)>0)){
                return needSpace(before,output.item,Math.min(missing,available),output.stackLimit,"共用收货");
            }
            boolean hasSpace=false;
            int preferred=mergeSlot(output,before,Math.min(missing,available));
            for(int i=0;i<36;i++){
                int slot=firstSlot(i,preferred);
                Stack target=before.get(slot);
                if(itemOutputSpace(output,target)<1){continue;}
                hasSpace=true;
                if(move(output,asSlot(bag.get(slot),target),Math.min(missing,available),TaskSession.Kind.COLLECT,Role.OUTPUT,before,true)){
                    return Progress.busy();
                }
            }
            group.skipBlocked(endpoint,available,hasSpace);return Progress.busy();
        }
        GenericFluidPort.Address endpoint=group.configuration.fluidPorts.get(pair[1]);
        if(!reach(fluidPosition(endpoint),"收货（流体）")){return Progress.busy();}
        GenericFluidPort.Observation observation=readFluid(endpoint,resource.identity,false);
        long available=availableFluid(endpoint,resource.identity,matchingFluid(endpoint,resource.identity,observation));
        if(available==0){
            // GT 的 canDrain 会在空仓或液体不匹配时返回 false，不能据此判断取出权限。
            if(group.observedRemaining>0){return Progress.blocked("已开始收取的流体发生变化，请核对当前端口");}
            Progress other=collectOldOutput(node,endpoint,observation,false);
            if(other!=null){return other;}
            group.next();return Progress.busy();
        }
        if(group.observedRemaining>available){return Progress.blocked("已开始收取的流体数量减少，请核对当前端口");}
        if(!Boolean.TRUE.equals(observation.directionAllowed)){
            group.skipBlocked(fluidPosition(endpoint),available,true);return Progress.busy();
        }
        if(all&&group.observedRemaining<0&&delayFluidOutput(node,resource.identity,observation,available,missing)){
            group.next();return Progress.busy();
        }
        if(all){missing=observeCollectionAmount(group,available);}
        int maximum=(int)Math.min(Integer.MAX_VALUE,Math.min(missing,available));
        List<Stack> before=checkedBag();GenericFluidTransfer transfer=access.fluidTransfer();
        // 优先装完本站可收的份量，避免小容器抢先消耗大容器唯一够量的端口。
        transfer.rememberFillSample(endpoint,resource.identity,false);
        CombinationScan exact=scanCombination(transfer,resource.identity,maximum,before,false);
        if(exact==null){return Progress.busy();}
        combinationScan=null;
        if(exact.plan!=null){
            List<SerialFluidCombination.PlannedMove> schedule=SerialFluidCombination.schedule(exact.plan,before);
            if(schedule!=null&&!schedule.isEmpty()){
                SerialFluidCombination.PlannedMove first=schedule.get(0);
                fluidMove(transfer,endpoint,resource.identity,first.amount,first.slot,false,true);return Progress.busy();
            }
        }
        for(SerialFluidCombination.Carrier carrier:exact.carriers){
            if(canPlaceCollectedFluid(before,carrier.slot,carrier.filledResult)){
                fluidMove(transfer,endpoint,resource.identity,carrier.amount,carrier.slot,false,true);return Progress.busy();
            }
        }
        if(all&&group.collected[index]>=resource.amount){group.next();return Progress.busy();}
        if(ledger!=null&&!exact.carriers.isEmpty()&&emptySlots(before)==0){return waitForFilledCarrier(exact,"共用流体收货");}
        if(all||storageGroups>0){return obtainFillCarrier(resource.identity,maximum,before,"共用流体收货");}
        if(available>=missing){group.skipBlocked(fluidPosition(endpoint),available,false);}
        else{group.next();}
        return Progress.busy();
    }
    private boolean collectAll(){return route.recipes!=null;}

    private boolean delayItemOutput(SerialRoute.Node node,TaskRuntime.Slot slot,long available,long missing){
        String physical=slot.endpoint.physicalSlotId();
        long fresh=uncountedAmount(physical+"|item|"+slot.item,null,available,null);
        long room=Math.min(slot.slotLimit,slot.stackLimit)-slot.count;
        return delayOutput(node,slot.item,false,physical,fresh,missing,room);
    }

    private boolean delayFluidOutput(SerialRoute.Node node,String identity,GenericFluidPort.Observation observation,
            long available,long missing){
        String physical=observation.address.physicalOwnerId(),key=physical+"|fluid|"+identity;
        long fresh=uncountedAmount(key,key+"|side|"+observation.address.side,available,null);
        // 不假定其它液格也可接收下一份。同一物理罐的不同面只按最大可见量估算。
        long room=0;
        if(!observation.partialOutput&&observation.directedTank>=0){
            GenericFluidPort.Tank tank=observation.tanks.get(observation.directedTank);
            room=tank.capacityMb-tank.amountMb;
        }
        return delayOutput(node,identity,true,physical,fresh,missing,room);
    }

    private boolean delayOutput(SerialRoute.Node node,String identity,boolean fluid,String physical,
            long fresh,long missing,long room){
        if(recipeBatch==null){return false;}
        if(chancePrimaryOutput(node,identity,fluid)){missing=recipeBatch.guaranteedPrimaryItems-chanceCollected;}
        if(outputWaits.isEmpty()&&(fresh>=missing||room<=0)){timing.output(false);return false;}
        int index=collectionState==null||!fluid&&collectionState.candidatePool.contains(identity)
                ?-1:collectionState.activeResource;
        OutputWait wait=outputWaits.get(index);
        if(wait==null){
            SerialRecipeConfiguration.Group group=route.recipes.group(recipeBatch.recipeNodeId);
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId);
            long fallback=recipe.output.equals(identity)||!fluid&&recipe.verifiedOutputAlternatives.contains(identity)
                    ?recipe.outputPerRun:recipe.returnsPerRun.getOrDefault(identity,1L);
            wait=new OutputWait((fluid?group.fluidOutputs:group.itemOutputs).getOrDefault(identity,fallback));
            outputWaits.put(index,wait);
        }
        boolean deferred=wait.delay(physical,fresh,missing,room,sequence.getAsLong(),collectionState!=null);
        timing.output(deferred);
        return deferred;
    }

    private static String resourceLabel(String identity){
        GameDisplayNames.Display display=GameDisplayNames.resource(identity);
        if(!"未知物品".equals(display.name)&&!"未知流体".equals(display.name)){return display.name;}
        return TreeCaptureDiagnostics.identity(identity);
    }

    private boolean configuredCollectionOutput(CollectionState state,Endpoint endpoint,String identity){
        boolean authorizedEndpoint=state.configuration.itemSlots.stream()
                .anyMatch(configured->configured.physicalSlotId().equals(endpoint.physicalSlotId()));
        if(!authorizedEndpoint){return false;}
        if(state.candidatePool.contains(identity)){return true;}
        for(SerialRoute.Resource resource:state.configuration.resources){
            if(!resource.fluid&&resource.identity.equals(identity)){return true;}
        }
        return false;
    }

    /** 仅在有实际投料的批次检查其授权输出。分刻走到每个端口；清槽本身不能推进投料节点。 */
    private Progress checkOutputsBeforeFeed()throws Exception {
        if(inspectedOutputBatch!=recipeBatch){
            inspectedOutputBatch=recipeBatch;outputCheckNode=0;outputCheckPort=0;clearedBeforeFeed.clear();
        }
        while(outputCheckNode<recipeBatch.nodes.size()){
            SerialRoute.Node output=recipeBatch.nodes.get(outputCheckNode);
            int itemPorts=output.kind.collection()?output.collection.itemSlots.size():output.kind==SerialRoute.Kind.ITEM_OUTPUT?1:0;
            if(outputCheckPort<itemPorts){
                Endpoint at=output.kind.collection()?output.collection.itemSlots.get(outputCheckPort):output.item;
                if(!reach(at,"投料前核对输出槽")){return Progress.busy(action);}
                TaskRuntime.Slot seen=readSlot(at);
                if(seen.count>0){
                    boolean expected=output.kind.collection()?output.collection.resources.stream()
                            .anyMatch(r->!r.fluid&&r.identity.equals(seen.item)):outputCandidates(output).contains(seen.item);
                    if(!expected||availableItems(seen)==0||seen.count>=Math.min(seen.stackLimit,seen.slotLimit)){
                        Progress cleanup=clearItemOutput(at,seen,"投料前清理输出槽");
                        if(pending!=null){clearedBeforeFeed.add(output.id);}
                        return cleanup;
                    }
                }
                outputCheckPort++;
                return Progress.busy("已核对本批输出槽");
            }
            GenericFluidPort.Address endpoint=null;
            String identity=null;
            if(output.kind==SerialRoute.Kind.FLUID_OUTPUT&&outputCheckPort==0){
                endpoint=output.fluid;identity=output.identity;
            }else if(output.kind.collection()&&outputCheckPort-itemPorts<output.collection.fluidPorts.size()){
                endpoint=output.collection.fluidPorts.get(outputCheckPort-itemPorts);
                for(SerialRoute.Resource resource:output.collection.resources){
                    if(resource.fluid){identity=resource.identity;break;}
                }
            }
            if(identity==null){outputCheckNode++;outputCheckPort=0;continue;}
            if(!reach(fluidPosition(endpoint),"投料前核对输出罐")){return Progress.busy(action);}
            GenericFluidPort.Observation seen=readFluid(endpoint,identity,false);
            Progress cleanup=collectOldOutput(output,endpoint,seen,true);
            if(cleanup!=null){return cleanup;}
            outputCheckPort++;
            return Progress.busy("已核对本批输出罐");
        }
        return null;
    }

    private static boolean sameOutputTank(GenericFluidPort.Address endpoint,GenericFluidPort.Observation seen,
            GenericFluidPort.Observation actual){
        return endpoint.toData().equals(seen.address.toData())&&endpoint.toData().equals(actual.address.toData())
                &&Boolean.FALSE.equals(seen.fillDirection)&&Boolean.FALSE.equals(actual.fillDirection)
                &&actual.directedTank>=0&&actual.directedTank==seen.directedTank&&sameTanks(seen.tanks,actual.tanks);
    }

    /** 查询目标液的 canDrain 不能证明异液可以取出。必须对同一实体输出格的实际液种再核验。 */
    private Progress collectOldOutput(SerialRoute.Node node,GenericFluidPort.Address endpoint,
            GenericFluidPort.Observation seen,boolean beforeFeed)throws Exception {
        if(route.recipes==null){return null;}
        if(!endpoint.toData().equals(seen.address.toData())||!Boolean.FALSE.equals(seen.fillDirection)
                ||seen.directedTank<0||seen.directedTank>=seen.tanks.size()){
            return Progress.blocked("无法核实已绑定的实体输出罐，保留原液");
        }
        GenericFluidPort.Tank tank=seen.tanks.get(seen.directedTank);
        if(tank.amountMb==0){return null;}
        boolean expected=node.kind.collection()?node.collection.resources.stream().anyMatch(r->r.fluid&&tank.identity.equals(r.identity))
                :tank.identity.equals(node.identity);
        // 收货中另一种目标由自己的资源行结算。首次投料前新到的现货也要清走，回执不计本批产量。
        if(expected&&!beforeFeed){return null;}
        long amount=availableFluid(endpoint,tank.identity,tank.amountMb);
        if(expected&&amount==0){return null;}
        if(!expected&&amount<tank.amountMb){
            return Progress.blocked("输出罐中的其他流体仍有预留份额，已保留原液");
        }
        GenericFluidPort.Observation actual=tank.identity.equals(seen.checkedFluidIdentity)?seen:readFluid(endpoint,tank.identity,false);
        if(!sameOutputTank(endpoint,seen,actual)||!tank.identity.equals(actual.checkedFluidIdentity)
                ||!Boolean.TRUE.equals(actual.directionAllowed)){
            return Progress.blocked("无法核实输出端点 "+endpoint.physicalOwnerId()+" 的 "+tank.registryName+" 取出权限，已保留原液");
        }
        return takeOldLiquid(access.fluidTransfer(),endpoint,tank.identity,amount,checkedBag(),
                GenericFluidTransfer.Direction.TANK_TO_CARRIER,"取回输出罐液体");
    }

    private Progress takeOldLiquid(GenericFluidTransfer transfer,GenericFluidPort.Address endpoint,String identity,
            long amount,List<Stack> before,GenericFluidTransfer.Direction direction,String operation)throws Exception {
        transfer.rememberFillSample(endpoint,identity,direction.inputCleanup());
        CombinationScan scan=scanCombination(transfer,identity,amount,before,false);
        if(scan==null){return Progress.busy("正在检查可用的流体容器");}
        List<SerialFluidCombination.PlannedMove> schedule=scan.plan==null?null:SerialFluidCombination.schedule(scan.plan,before);
        if(schedule!=null&&!schedule.isEmpty()){
            SerialFluidCombination.PlannedMove next=schedule.get(0);
            fluidMove(transfer,endpoint,identity,next.amount,next.slot,direction,false);
            return Progress.busy(operation);
        }
        // 整罐暂时装不下时，每件独立写前核验、确认，再按现场剩余量继续。
        for(SerialFluidCombination.Carrier carrier:scan.carriers){
            if(canPlaceCollectedFluid(before,carrier.slot,carrier.filledResult)){
                fluidMove(transfer,endpoint,identity,carrier.amount,carrier.slot,direction,false);
                return Progress.busy(operation);
            }
        }
        if(ledger!=null&&!scan.carriers.isEmpty()&&emptySlots(before)==0){return waitForFilledCarrier(scan,operation);}
        return obtainFillCarrier(identity,amount,before,operation);
    }

    private Set<String> candidateOutputPool(SerialRoute.Node node){
        if(route.recipes==null||node==null||node.collection==null){return Collections.emptySet();}
        SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
        if(group==null||group.itemOutputs.size()<2){return Collections.emptySet();}
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
        if(recipe==null||recipe.outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT
                ||recipe.verifiedOutputAlternatives.size()<2
                ||!group.itemOutputs.keySet().equals(new java.util.HashSet<>(recipe.verifiedOutputAlternatives))){
            return Collections.emptySet();
        }
        Set<String> bound=new java.util.LinkedHashSet<>();
        for(SerialRoute.Resource resource:node.collection.resources){
            if(!resource.fluid&&recipe.verifiedOutputAlternatives.contains(resource.identity)){bound.add(resource.identity);}
        }
        return bound.size()>1&&bound.size()==recipe.verifiedOutputAlternatives.size()
                ?Collections.unmodifiableSet(bound):Collections.emptySet();
    }

    private static long observeCollectionAmount(CollectionState group,long observed){
        if(group.observedRemaining<0){group.observedRemaining=observed;}
        return group.observedRemaining;
    }
    private static int itemOutputSpace(TaskRuntime.Slot output,Stack target){
        if(target.count>0&&!output.item.equals(target.item)){return 0;}
        int stackLimit=target.count==0?output.stackLimit:Math.min(output.stackLimit,target.stackLimit);
        return Math.min(stackLimit,target.slotLimit)-target.count;
    }
    // 只调整既有候选的顺序。合堆一步可收齐时，不先把零头塞进另一个将满的槽。
    private static int mergeSlot(TaskRuntime.Slot output,List<Stack> before,long amount){
        for(int slot=0;slot<before.size();slot++){
            Stack target=before.get(slot);
            if(target.count>0&&itemOutputSpace(output,target)>=amount){return slot;}
        }
        return -1;
    }
    private static boolean canPlaceCollectedFluid(List<Stack> before,int source,Stack result){
        if(before.get(source).count==1){return true;}
        for(Stack target:before){
            if(target.count==0||result!=null&&result.item.equals(target.item)
                    &&target.count<Math.min(target.slotLimit,Math.min(target.stackLimit,result.stackLimit))){return true;}
        }
        return false;
    }

    private Progress circuit(Endpoint endpoint,int setting,boolean automatic)throws Exception {
        String operation=automatic?"自动清空编程电路":"设置编程电路";
        if(!reach(endpoint,operation)){return Progress.busy(operation);}
        if(automatic){guard.beforeClear(endpoint);}
        stage="circuit-prepare";
        GtVirtualCircuit adapter=access.circuit();
        if(circuitAdapter!=null&&circuitAdapter!=adapter){throw new IllegalStateException("编程电路执行上下文已改变");}
        circuitAdapter=adapter;
        GtVirtualCircuit.Request request;
        try{request=adapter.pollPrepare(endpoint,setting);}
        catch(Exception failure){throw new IllegalStateException("编程电路写入前复核失败，未写入："+failure.getMessage(),failure);}
        if(request==null){return Progress.busy(operation);}
        begin(new Mutation(){
            public Endpoint station(){return endpoint;}
            public Map<String,Object> request(){return request.toData();}
            public Map<String,Object> execute()throws Exception {
                stage="circuit-execute";
                verifyChanceMutation(endpoint,false);
                // 文件确认后仍复查本轮授权，撤销和迟到确认不能修改下一轮机器。
                if(access.circuit()!=adapter){throw new IllegalStateException("编程电路执行上下文已改变");}
                GtVirtualCircuit.Result result=adapter.pollExecute(request,exact->{
                    access.circuit();
                    access.requireStationMutation(endpoint);
                    if(!request.toData().equals(exact)){throw new IllegalStateException("电路动作与已落盘请求不符");}
                });
                if(result==null){return null;}
                if(result.notWritten){
                    pending.notAppliedFailure=(automatic?"旧编程电路未清空：":"")+"编程电路写入前复核失败，未写入："+result.evidence.get("reason");
                    return notApplied(request.toData(),new IllegalStateException(pending.notAppliedFailure));
                }
                if(!result.confirmed){throw new IllegalStateException("编程电路结果未确认，停止且禁止重发；请核对机器："+result.evidence.get("reason"));}
                pending.circuitChanged=request.changesSetting();
                return result.evidence;
            }
        },0,false);
        pending.circuit=true;
        if(automatic){pending.automaticClear=endpoint;}
        return Progress.busy(operation);
    }
    private static IllegalStateException circuitClearFailure(Exception failure){
        return new IllegalStateException("旧编程电路未清空："+failure.getMessage(),failure);
    }

    private Progress itemInput(SerialRoute.Node node,long remaining)throws Exception {
        List<Stack> before=checkedBag();
        long available=Math.max(0,bagAmount(before,node.identity)-reservedBag.items.getOrDefault(node.identity,0L));
        if(recipeBatch!=null&&remaining==node.amount&&pickupNeeds==null){batchInputs(node,before);}
        if(available>=remaining&&remaining==node.amount&&prefetchRecipeItems(before)){return Progress.busy();}
        if(available>=remaining&&remaining==node.amount&&recipeBatch!=null&&prefetchRecipeFluids()){return Progress.busy();}
        // 纯物品批次优先整栈投完。背包紧张时保留原有腾格顺序，含流体时遵循载体容量试排。
        int preferred=-1;
        if(available>=remaining&&recipeBatch!=null&&remaining>1&&emptySlots(before)>=pickupReserve
                &&recipeBatch.nodes.stream().noneMatch(step->step.kind.fluid())){
            for(int slot=0;slot<before.size();slot++){
                Stack stack=before.get(slot);
                if(node.identity.equals(stack.item)&&stack.count==remaining){preferred=slot;break;}
            }
        }
        for(int i=0;i<36;i++){
            int slot=firstSlot(i,preferred);
            Stack stack=before.get(slot);
            if(!node.identity.equals(stack.item)||available<remaining){continue;}
            if(!reach(node.item,"物品投料")){return Progress.busy();}
            TaskRuntime.Slot target=readSlot(node.item);
            if(target.count>0&&!node.identity.equals(target.item)){
                return Progress.blocked("输入槽 "+node.item.slot+" 已有不同物品（"+target.count+" 件），无法投入当前材料");
            }
            if(remaining>Math.min(target.slotLimit,stack.stackLimit)-target.count){
                return Progress.blocked("指定槽容量不足，无法投入设置的物品数量");
            }
            if(move(asSlot(bag.get(slot),stack),target,remaining,TaskSession.Kind.FEED,Role.INPUT,before,true)){
                return Progress.busy();
            }
            return Progress.blocked("指定输入槽拒绝投入当前材料");
        }
        long desired=pickupNeeds==null||pickupNeeds.isEmpty()||remaining!=node.amount?remaining
                :pickupGoal(node.identity,pickupSpace(before),available,remaining);
        Progress result=takeSource(node.identity,remaining-available,before,false,desired-available);
        if(result.shortage()){shortageCarried=Collections.singletonMap(node.identity,bagAmount(before,node.identity));}
        return result;
    }

    // 可变产率须先看实收再确定余量。逐槽候选也只预取当前已冻结的连续份数。
    private long pickupRuns(){
        int id=recipeBatch.recipeNodeId;
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);
        if(limitedPickup||!inputFluidCredits.isEmpty()||recipe.variableOutput||recipe.verifiedChanceOutput){return recipeBatch.runs;}
        long runs=recipeRuns.getOrDefault(id,recipeBatch.runs);
        FrozenSlotInputBatch frozen=frozenSlotInputBatch(id,runs);
        return frozen==null?runs:frozen.runs;
    }

    private boolean prefetchRecipeItems(List<Stack> before)throws Exception {
        if(recipeBatch==null){return false;}
        if(pickupNeeds==null){
            if(confirmedInputs!=0){return false;}
            batchInputs(null,before);
        }
        if(pickupNeeds.isEmpty()){return false;}
        if(takeBatchInputs(before)){return true;}
        pickupNeeds=Collections.emptyMap();
        pickupGroup=-1;resetSourceObservation();
        return false;
    }

    private static int pickupOutputSlots(SerialRoute.Node node){
        // 同种产物也可能分成多栈，包含只能单件堆叠的物品。
        return Math.max(node.collection.resources.size(),node.collection.itemSlots.size()+node.collection.fluidPorts.size());
    }

    // 每批只在首次备料时扩大范围。投料仍逐槽执行，不能乘单个槽的分摊量。
    private void batchInputs(SerialRoute.Node node,List<Stack> before){
        pickupNeeds=new LinkedHashMap<>();pickupAlternates.clear();pickupReserve=0;
        boolean first=true;
        for(SerialRoute.Node input:recipeBatch.nodes){
            if(input.kind!=SerialRoute.Kind.ITEM_INPUT){
                if(input.kind.collection()){pickupReserve+=pickupOutputSlots(input);}
                else if(!input.kind.circuit()){pickupReserve++;}
                continue;
            }
            if(node!=null&&pickupNeeds.isEmpty()&&!input.id.equals(node.id)){first=false;continue;}
            pickupNeeds.merge(input.identity,input.amount,Math::addExact);
        }
        if(!first||pickupNeeds.isEmpty()||itemPickupBatch==recipeBatch){return;}
        expandPickup(before);
        preferSingleStore(before);
    }

    private void expandPickup(List<Stack> before){
        boolean continuing=itemPickupBatch!=null&&itemPickupBatch.recipeNodeId==recipeBatch.recipeNodeId;
        itemPickupBatch=recipeBatch;
        if(continuing&&pickupNeeds.entrySet().stream().allMatch(entry->
                bagAmount(before,entry.getKey())-reservedBag.items.getOrDefault(entry.getKey(),0L)>=entry.getValue())){return;}
        long runs=pickupRuns();
        if(runs<=recipeBatch.runs){return;}
        pickupTotals=new LinkedHashMap<>();
        int id=recipeBatch.recipeNodeId;
        Map<String,Map<String,Long>> budgets=machineItemBudgets.getOrDefault(id,Collections.emptyMap());
        if(slotInputAllocations.containsKey(id)){
            pickupNeeds.forEach((item,amount)->pickupTotals.put(item,Math.multiplyExact(amount/recipeBatch.runs,runs)));
        }else{
            SerialRecipeConfiguration.recipe(plan,id).inputsPerRun.forEach((item,amount)->{
                Map<String,Long> actual=budgets.get(item);
                if(actual==null){pickupTotals.merge(item,Math.multiplyExact(amount,runs),Math::addExact);}
                else{actual.forEach((identity,count)->pickupTotals.merge(identity,count,Math::addExact));}
            });
            for(String item:pickupTotals.keySet()){pickupNeeds.putIfAbsent(item,0L);}
        }
    }

    // 盘点量仅作选站提示，不能用于实发。范围过大则保留原顺序，不额外读世界。
    private void preferSingleStore(List<Stack> before){
        if(storageGroups<2||pickupNeeds.size()>16||countedStock.isEmpty()){return;}
        int spare=pickupSpace(before);
        Map<String,Long> needed=new LinkedHashMap<>();
        for(Map.Entry<String,Long> input:pickupNeeds.entrySet()){
            String item=input.getKey();
            long carried=Math.max(0L,bagAmount(before,item)-reservedBag.items.getOrDefault(item,0L));
            long missing=pickupGoal(item,spare,carried,input.getValue())-carried;
            if(missing>0){needed.put(item,missing);}
        }
        // 单种缺口继续先用共享仓可用的净余量，不因整仓数量更大而优先消耗另一个仓。
        if(needed.size()<2){return;}
        int budget=4096;
        int first=itemLocations.getOrDefault(needed.keySet().iterator().next(),-1);
        for(int i=0;i<storageGroups;i++){
            int group=firstSlot(i,first);
            if(skipped(group)){continue;}
            boolean enough=true;
            for(Map.Entry<String,Long> input:needed.entrySet()){
                long left=input.getValue();
                for(Endpoint slot:sources.get(group)){
                    if(--budget<0){return;}
                    left-=countedAt(slot,input.getKey());
                    if(left<=0){break;}
                }
                if(left>0){enough=false;break;}
            }
            if(enough){
                for(String item:needed.keySet()){itemLocations.put(item,group);}
                return;
            }
        }
    }

    private int pickupSpace(List<Stack> before){
        int free=0;
        for(Stack stack:before){if(stack.count==0){free++;}}
        for(Map.Entry<String,Long> entry:pickupNeeds.entrySet()){
            String item=entry.getKey();
            if(entry.getValue()>0&&bagAmount(before,item)-reservedBag.items.getOrDefault(item,0L)<entry.getValue()){free--;}
        }
        return free;
    }

    private long pickupGoal(String item,int spare,long carried,long minimum){
        long current=pickupNeeds.getOrDefault(item,minimum);
        // 背包紧张时先保证本批各材料、流体载体和收货有机会落位。后续批次到时再取。
        if(spare<0){return minimum;}
        if(pickupTotals==null||spare+(carried<current?1:0)<=pickupReserve){return current;}
        return Math.max(current,pickupTotals.getOrDefault(item,0L));
    }

    private boolean takeBatchInputs(List<Stack> before)throws Exception {
        // 先取所在仓的其它材料，再走向已盘点的另一仓。盘点仅用于选站，取前重读、逐笔确认。
        int spare=pickupSpace(before);
        // 先投液的路线每笔都须给装液与空载体返还留位，尤其同种物品需分多栈携带时。
        if(spare<0||recipeBatchNodes.get(nodeId).kind.fluid()&&spare<pickupReserve){return false;}
        for(int pass=0;pass<2;pass++)for(Map.Entry<String,Long> entry:pickupNeeds.entrySet()){
            String item=entry.getKey();
            int index=pickupAlternates.getOrDefault(item,itemLocations.getOrDefault(item,-1));
            if(index<0||index>=storageGroups||skipped(index)||(index==pickupGroup)!=(pass==0)){continue;}
            long carried=Math.max(0L,bagAmount(before,item)-reservedBag.items.getOrDefault(item,0L));
            long missing=pickupGoal(item,spare,carried,entry.getValue())-carried;
            if(missing<=0){continue;}
            if(before.stream().noneMatch(stack->stack.count==0
                    ||item.equals(stack.item)&&stack.count<Math.min(stack.stackLimit,stack.slotLimit))){continue;}
            if(!reachSource(index,sources.get(index).get(0),"前往仓储取料")){return true;}
            if(sourceRows==null){
                try{sourceRows=pollSource(index,item);}
                catch(InventoryLogisticsAdapter.ProjectedSourceException projected){return false;}
                if(sourceRows==null){throw new ReadPending();}
            }
            for(TaskRuntime.Slot row:sourceRows){
                if(!item.equals(row.item)||availableItems(row)==0){continue;}
                long immediate=entry.getValue()-carried;
                if(!takeToBackpack(index,row,immediate>0?immediate:missing,missing,before)){return false;}
                resetSourceObservation();return true;
            }
            // 首仓只够一部分时，继续查本轮确实盘到同料的其他仓。失效后仍由正式取料路径复查。
            resetSourceObservation();
            int next=pickupAlternates.getOrDefault(item,-1)+1;
            for(;next<storageGroups;next++){
                if(next==itemLocations.getOrDefault(item,-1)){continue;}
                if(sources.get(next).stream().anyMatch(slot->
                        countedAt(slot,item)>0)){break;}
            }
            pickupAlternates.put(item,next);
            return true;
        }
        return false;
    }

    private Progress craft(SerialRoute.Node node,long remaining)throws Exception {
        Integer boundRecipe=node.craftRecipeNodeId();
        if(!recipes.containsKey(boundRecipe)){return Progress.blocked("当前 NEI 合成树已无此工作台配方，请重新绑定配方");}
        if(remaining<1){throw new IllegalStateException("合成剩余次数无效");}
        stage="craft-materials";
        List<Stack> before=checkedBag();
        access.requireBackpackCurrent();
        if(craftRefill!=null){
            long missing=craftNeeded-bagAmount(before,craftRefill);
            if(missing>0){
                Progress transfer=takeSource(craftRefill,missing,before);
                return transfer.shortage()?Progress.blocked("补料仓储已变化，无法在保留父任务材料的同时合成"):transfer;
            }
            forgetCraftStock();resetSourceObservation();sourceIndex=0;
        }
        if(stockVariantRecipe!=null){return craftStockVariant(node,remaining,boundRecipe,before);}
        if(craftStock!=null&&craftStock.checking!=null){return scanCraftStock();}
        if(craftDecision==null||craftPlanningBag!=before||craftPlanningTimes!=remaining){
            craftDecision=craftStock==null?craftChain.plan(boundRecipe,remaining,before,Collections.emptySet())
                    :craftChain.planWithStock(boundRecipe,remaining,before,craftStock.amounts);
            craftPlanningBag=before;
            craftPlanningTimes=remaining;
        }
        if(craftStock!=null&&craftStock.group<sources.size()
                &&(craftDecision.craft==null||craftDecision.craft.nodeId!=boundRecipe)){
            return scanCraftStock();
        }
        if(craftDecision.blockage!=null){
            if(craftDecision.inaccessibleStockKey()!=null&&craftStock!=null&&craftStock.resumeDeferred()){return scanCraftStock();}
            stage="craft-shortages";
            String inaccessible=craftStock!=null&&craftStock.inaccessible?"。部分已配置仓储无法核实取料许可":"";
            Map<String,Long> observed=craftStock==null?Collections.emptyMap():craftStock.amounts;
            Map<String,Long> items=new LinkedHashMap<>();
            String reason=craftChain.describeShortage(boundRecipe,remaining,before,observed,craftDecision,items);
            return Progress.blocked(reason+inaccessible,items);
        }
        if(craftDecision.stock!=null){
            WorkbenchSelection requested=craftDecision.stock.recipe;
            craftStock=new CraftStock(craftCandidates(boundRecipe),hasMaterialVariants(requested)?requested:null);
            craftDecision=null;
            return Progress.busy("正在核对共享仓储的合成材料");
        }
        if(!craftDecision.pickups.isEmpty()){
            WorkbenchSelection next=craftDecision.craft;
            if(hasMaterialVariants(next)){return startStockVariants(boundRecipe,next);}
            return takeCraftStock(before);
        }

        stage="craft-prepare";
        WorkbenchSelection recipe=craftDecision.craft;
        String preparing="正在合成 "+TreeCaptureDiagnostics.identity(recipe.output);
        if(!reach(node.item,"前往工作台合成")){return Progress.busy(preparing);}
        if(craftVariants!=null&&(craftVariants.recipe!=recipe||!sameBag(craftVariants.bag,before))){
            craftVariants=null;
            appearanceInputs=null;appearanceOutput=null;
        }
        List<Integer> grid=craftVariants==null?craftDecision.grid:craftVariants.next();
        if(grid==null){
            if(!sources.isEmpty()&&hasMaterialVariants(recipe)){return startStockVariants(boundRecipe,recipe);}
            if(appearanceInputs!=null){return useAppearance(node,remaining,boundRecipe,before,recipe);}
            if(craftVariants.limited()){
                return Progress.blocked("工作台材料变体超过核对上限，尚未找到能产出 "+TreeCaptureDiagnostics.identity(recipe.output)+" 的摆法",
                        Collections.singletonMap(recipe.output,recipe.outputPerRun));
            }
            if(brokenToolCells.containsKey(recipe.nodeId)){return Progress.blocked("工作台工具已损坏，未找到符合剩余用量的摆法");}
            return Progress.blocked(variantReserved?"当前摆法无法完成剩余合成"
                    :"背包中的已核对材料变体无法产出 "+TreeCaptureDiagnostics.identity(recipe.output)+" ×"+recipe.outputPerRun,
                    Collections.singletonMap(recipe.output,recipe.outputPerRun));
        }
        return prepareCraft(node,remaining,boundRecipe,before,recipe,grid,craftVariants!=null);
    }

    private Progress prepareCraft(SerialRoute.Node node,long remaining,int boundRecipe,List<Stack> before,
            WorkbenchSelection recipe,List<Integer> grid,boolean triedVariant)throws Exception {
        Mutation cleanup=access.prepareGridReturn(node.item,before);
        if(cleanup!=null){
            if(!node.item.toData().equals(cleanup.station().toData())){throw new IllegalStateException("合成站退料位置与绑定不符");}
            describe(node.item,"退回合成站九宫格原物");
            begin(new Mutation(){
                public Endpoint station(){return cleanup.station();}
                public Map<String,Object> request(){return cleanup.request();}
                public Map<String,Object> execute()throws Exception{
                    try{return cleanup.execute();}
                    catch(BackpackChangedException changed){return notApplied(cleanup.request(),changed);}
                }
            },0,false);
            return Progress.busy(action);
        }
        if(route.recipes!=null&&!withinRecipeBudget(grid,before,recipe)){
            if(selectedVariant!=null){return changedCraftStock();}
            if(craftVariants==null){craftVariants=new SerialCraftIngredients.VariantGrids(recipe,before,grid);}
            return Progress.busy("正在保留其它配方所需材料并核对允许变体");
        }
        if(!reservedBag.items.isEmpty()){
            for(Map.Entry<String,Long> item:craftConsumption(grid,before,recipe).entrySet()){
                long needed=Math.addExact(item.getValue(),reservedBag.items.getOrDefault(item.getKey(),0L));
                if(needed>bagAmount(before,item.getKey())){
                    craftRefill=item.getKey();craftNeeded=needed;sourceIndex=0;resetSourceObservation();
                    return Progress.busy("正在为工作台补足材料，保留父任务用量");
                }
            }
        }
        String output=selectedOutput==null?recipe.output:selectedOutput;
        String action=UUID.randomUUID().toString();
        long observed=sequence.getAsLong();int stepIndex=routePositions.get(node.id);
        WorkbenchTransaction.Intent probe=new WorkbenchTransaction.Intent(taskId,snapshotId,1,action,revision,episode,observed,
                stepIndex,node.item,recipe.recipeKey,grid,before,noReservation,output,recipe.outputPerRun,
                recipe.grid,Collections.emptyList());
        String checkingVariants="正在核对 "+TreeCaptureDiagnostics.identity(recipe.output)+" 的材料变体";
        List<Stack> returns;
        try{returns=access.workbenchPreflight(probe);}
        catch(org.betterautosteve.inventory.WorkbenchAdapter.BackpackFullException full){
            if(ledger==null){throw full;}
            return needSpace(before,null,1,1,"工作台产物和返还物");
        }
        catch(ResultMismatchException mismatch){
            if(selectedVariant!=null){return changedCraftStock();}
            if(acceptAppearance(boundRecipe,recipe,mismatch.observed)
                    &&craftChain.canFinishAfter(boundRecipe,remaining,recipe,grid,before,
                            craftStock==null?Collections.emptyMap():craftStock.amounts)){
                rememberAppearance(grid,before,mismatch.observed.item);
            }
            if(craftVariants==null){
                craftVariants=new SerialCraftIngredients.VariantGrids(recipe,before,grid);
                variantReserved=false;
            }
            return Progress.busy(checkingVariants);
        }
        for(Map.Entry<String,Long> expected:recipe.returnsPerRun.entrySet()){
            if(guaranteedReturn(returns,expected.getKey())<expected.getValue()){
                return Progress.blocked("原生工作台返还与配方不符，预计 "+TreeCaptureDiagnostics.identity(expected.getKey())
                        +" ×"+expected.getValue(),Collections.singletonMap(expected.getKey(),expected.getValue()));
            }
        }
        boolean toolWillBreak=SerialCraftChain.losesTool(recipe,grid,before,returns);
        if((triedVariant||toolWillBreak)&&!craftChain.canFinishAfter(boundRecipe,remaining,recipe,grid,before,before,
                craftStock==null?Collections.emptyMap():craftStock.amounts,toolWillBreak?returns:null)){
            if(selectedVariant!=null){return changedCraftStock();}
            if(craftVariants==null){craftVariants=new SerialCraftIngredients.VariantGrids(recipe,before,grid);}
            variantReserved=true;
            return Progress.busy(checkingVariants);
        }
        WorkbenchTransaction.Intent request=new WorkbenchTransaction.Intent(taskId,snapshotId,1,action,revision,episode,observed,
                stepIndex,node.item,recipe.recipeKey,grid,before,noReservation,output,recipe.outputPerRun,
                recipe.grid,returns);
        begin(new Mutation(){
            public Endpoint station(){return node.item;}
            public Map<String,Object> request(){return request.toData();}
            public Map<String,Object> execute()throws Exception{
                stage="craft-execute";
                if(route.recipes!=null&&brokenToolCells.containsKey(recipe.nodeId)&&!withinRecipeBudget(grid,before,recipe)){
                    return notApplied(request.toData(),new IllegalStateException("工作台备用工具的预留已变化"));
                }
                WorkbenchTransaction.Receipt receipt;
                try{receipt=access.workbenchCraft(request,sequence.getAsLong());}
                catch(BackpackChangedException changed){return notApplied(request.toData(),changed);}
                if(!receipt.intent.toData().equals(request.toData())){throw new IllegalStateException("工作台合成回执身份不符");}
                pending.bagBefore=receipt.operationBefore;pending.craftedBag=receipt.after;
                return receipt.toData();
            }
        },1,false);
        pending.craft=true;
        pending.countsBoundCraft=recipe.nodeId==boundRecipe;
        pending.craftedOutput=output;
        pending.craftedAmount=recipe.outputPerRun;
        return Progress.busy("正在合成 "+TreeCaptureDiagnostics.identity(recipe.output));
    }
    private static Map<String,Long> craftConsumption(List<Integer> grid,List<Stack> before,WorkbenchSelection recipe){
        Map<String,Long> amounts=new LinkedHashMap<>();
        for(int cell=0;cell<grid.size();cell++){
            int slot=grid.get(cell);if(slot<0){continue;}
            String actual=before.get(slot).item;
            if(!recipe.reuses(cell,actual)){amounts.merge(actual,1L,Math::addExact);}
        }
        return amounts;
    }
    private boolean withinRecipeBudget(List<Integer> grid,List<Stack> before,WorkbenchSelection recipe){
        Map<String,Long> remaining=recipeItemBudgets.get(recipe.nodeId);
        if(remaining==null){return false;}
        Map<String,Long> after=new LinkedHashMap<>(remaining);
        for(Map.Entry<String,Long> amount:craftConsumption(grid,before,recipe).entrySet()){
            String item=amount.getKey();
            long allowed=remaining.getOrDefault(item,0L);
            if(amount.getValue()>allowed){
                // 只有本批回执证实原工具损坏后，才允许同格改用已核实且未被其它步骤占用的一次性工具。
                if(!WorkbenchSelection.singleUseTool(item)){return false;}
                long eligible=0;
                for(int cell:brokenToolCells.getOrDefault(recipe.nodeId,Collections.emptySet())){
                    int slot=grid.get(cell);
                    if(slot>=0&&item.equals(before.get(slot).item)&&recipe.candidates.get(cell).contains(item)){eligible++;}
                }
                if(amount.getValue()-allowed>eligible){return false;}
                allowed=Math.addExact(allowed,spareTools(before,item));
                if(amount.getValue()>allowed){return false;}
                // 当前这份必须确实能拿到。后续多份可逐次取料，已取数量已由 CraftStock.taken 扣除。
                if(craftStock!=null&&before.size()==36){
                    allowed=Math.addExact(allowed,craftStock.amounts.getOrDefault(item,0L));
                }
            }
            after.put(item,allowed-amount.getValue());
        }
        List<SerialRecipePlan.Ingredient> cells=new ArrayList<>();
        for(int cell=0;cell<recipe.grid.size();cell++){
            String required=recipe.grid.get(cell);if(required!=null){cells.add(new SerialRecipePlan.Ingredient(required,
                    recipe.candidates.get(cell),recipe.reuses(cell,before.get(grid.get(cell)).item)));}
        }
        long runs=recipeRuns.getOrDefault(recipe.nodeId,0L)-confirmedRecipeCrafts.getOrDefault(recipe.nodeId,0L)-1;
        return runs>=0&&SerialRecipePlan.canAllocateIngredients(cells,after,runs);
    }
    private long spareTools(List<Stack> bag,String item){
        // 备用件没有原配方的消费额度。另扣尚未启动的分支及独立运行器的占用，共用库存账只扣一次。
        long free=bagAmount(bag,item);
        Set<CarrierStock> counted=Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for(SerialRouteWorldPort port:reservationPorts()){
            if(counted.add(port.carrierStock)){free-=port.carrierStock.committed.getOrDefault(item,0L);}
            if(free<=0){return 0;}
        }
        long held=0;
        if(carrierReservations!=null){
            for(ChainStock.Bag later:carrierReservations.later){
                long count=later.items.getOrDefault(item,0L);
                if(count>=free-held){return 0;}
                held+=count;
            }
        }
        for(SerialRouteWorldPort port:reservationPorts()){held=Math.max(held,port.heldForOthers(item));}
        return Math.max(0L,free-held);
    }
    private static long toolCount(List<Stack> bag,String tool){
        long count=0;
        for(Stack stack:bag){
            if(stack.count>0&&tool.equals(WorkbenchTransaction.toolCandidateKey(stack.item))){count+=stack.count;}
        }
        return count;
    }
    static boolean confirmedToolLoss(List<Integer> grid,List<Stack> before,List<Stack> after,String tool){
        int used=0;
        for(int slot:grid){
            if(slot>=0&&tool.equals(WorkbenchTransaction.toolCandidateKey(before.get(slot).item))){used++;}
        }
        // 同类工具只损坏部分时，背包差量不能证明具体哪一格损坏。
        return used>0&&toolCount(before,tool)-toolCount(after,tool)==used;
    }
    private void spendRecipeBudget(List<Integer> grid,List<Stack> before,List<Stack> after,WorkbenchSelection recipe){
        if(!withinRecipeBudget(grid,before,recipe)){throw new IllegalStateException("已确认工作台消费超出本配方的全树分配");}
        Map<String,Long> budget=recipeItemBudgets.get(recipe.nodeId);
        craftConsumption(grid,before,recipe).forEach((identity,count)->{
            long planned=Math.min(count,budget.getOrDefault(identity,0L));
            budget.put(identity,budget.getOrDefault(identity,0L)-planned);
            if(planned>0){carrierStock.consume(identity,planned);}
        });
        for(int cell=0;cell<grid.size();cell++){
            int slot=grid.get(cell);if(slot<0){continue;}
            String actual=before.get(slot).item,tool=WorkbenchTransaction.toolCandidateKey(actual);
            if(tool!=null&&recipe.reuses(cell,actual)&&confirmedToolLoss(grid,before,after,tool)){
                brokenToolCells.computeIfAbsent(recipe.nodeId,id->new LinkedHashSet<>()).add(cell);
            }
        }
        confirmedRecipeCrafts.merge(recipe.nodeId,1L,Math::addExact);
    }

    private static boolean hasMaterialVariants(WorkbenchSelection recipe){
        for(int cell=0;cell<recipe.grid.size();cell++){
            String item=recipe.grid.get(cell);
            if(item!=null&&recipe.candidates.get(cell).stream().anyMatch(candidate->!item.equals(candidate))){
                return true;
            }
        }
        return false;
    }

    private boolean acceptAppearance(int boundRecipe,WorkbenchSelection recipe,Stack actual){
        return actual!=null&&actual.count==recipe.outputPerRun&&recipe.nodeId==boundRecipe
                &&recipe.output.equals(appearanceGoal)&&!recipe.output.equals(actual.item)&&plainGlove(actual.item);
    }

    private String findAppearanceGoal(){
        if(supplyGoal!=null||itemGoals.keySet().stream().filter(SerialRouteWorldPort::plainGlove).count()!=1
                ||plan.treeSteps.stream().anyMatch(step->step.node.inputsPerRun.keySet().stream()
                        .anyMatch(SerialRouteWorldPort::plainGlove))
                ||route.nodes.stream().anyMatch(node->!node.kind.craft()&&plainGlove(node.identity)
                        ||node.collection!=null&&node.collection.resources.stream().anyMatch(resource->plainGlove(resource.identity)))){
            return null;
        }
        for(SerialRoute.Node node:route.nodes){
            WorkbenchSelection recipe=recipes.get(node.craftRecipeNodeId());
            if(recipe!=null&&plainGlove(recipe.output)&&itemGoals.containsKey(recipe.output)){return recipe.output;}
        }
        return null;
    }

    // Extra Utilities RecipeGlove 的低八位只编码两种羊毛颜色。其它物品和带 NBT 的栈严格核对原身份。
    static boolean plainGlove(String identity){
        String prefix="20:ExtraUtilities:glove:";
        if(identity==null||!identity.startsWith(prefix)||!identity.endsWith(":null")){return false;}
        String damage=identity.substring(prefix.length(),identity.length()-5);
        return damage.matches("0|[1-9][0-9]{0,2}")&&Integer.parseInt(damage)<=255;
    }

    private void rememberAppearance(List<Integer> grid,List<Stack> candidates,String identity){
        if(appearanceInputs!=null){return;}
        appearanceInputs=new ArrayList<>();
        for(int slot:grid){appearanceInputs.add(slot<0?null:candidates.get(slot).item);}
        appearanceOutput=identity;
    }

    private Progress useAppearance(SerialRoute.Node node,long remaining,int boundRecipe,List<Stack> before,
            WorkbenchSelection recipe)throws Exception {
        Map<String,Long> missing=new LinkedHashMap<>();
        List<Integer> grid=bindVariant(before,appearanceInputs,missing);
        if(!missing.isEmpty()&&(craftStock==null||!canCarryVariant(before,missing))){
            if(ledger!=null&&craftStock!=null){return needSpace(before,null,1,1,"工作台取料");}
            return Progress.blocked("背包放不下合成所需材料");
        }
        selectedVariant=appearanceInputs;
        selectedOutput=appearanceOutput;
        if(stockVariantRecipe!=null){return craftStockVariant(node,remaining,boundRecipe,before);}
        return prepareCraft(node,remaining,boundRecipe,before,recipe,grid,true);
    }

    private Progress startStockVariants(int boundRecipe,WorkbenchSelection recipe){
        stockVariantRecipe=recipe;
        if(craftStock==null||craftStock.sampledRecipe!=recipe){craftStock=new CraftStock(craftCandidates(boundRecipe),recipe);}
        return Progress.busy("正在核对共享仓储的合成材料");
    }

    private Progress craftStockVariant(SerialRoute.Node node,long remaining,int boundRecipe,List<Stack> before)throws Exception {
        WorkbenchSelection recipe=stockVariantRecipe;
        if(craftStock.group<sources.size()){return scanCraftStock();}
        if(selectedVariant!=null){
            Map<String,Long> missing=new LinkedHashMap<>();
            List<Integer> grid=bindVariant(before,selectedVariant,missing);
            if(!missing.isEmpty()){
                Map.Entry<String,Long> next=missing.entrySet().iterator().next();
                return takeCraftStock(before,next.getKey(),next.getValue(),next.getValue());
            }
            if(!reach(node.item,"前往工作台合成")){return Progress.busy();}
            if(!craftChain.canFinishAfter(boundRecipe,remaining,recipe,grid,before,craftStock.amounts)){return changedCraftStock();}
            return prepareCraft(node,remaining,boundRecipe,before,recipe,grid,false);
        }
        String checking="正在核对 "+TreeCaptureDiagnostics.identity(recipe.output)+" 的仓储材料变体";
        if(!reach(node.item,"核对工作台配方")){return Progress.busy(checking);}
        if(stockVariantGrids==null||!sameBag(stockVariantGrids.bag.subList(0,36),before)){
            variantLacksSpace=false;
            List<Stack> candidates=new ArrayList<>(before);
            stockVariantSamples=new ArrayList<>();
            Map<String,Long> local=new LinkedHashMap<>();
            for(Stack stack:before){if(stack.count>0){local.merge(stack.item,(long)stack.count,Long::sum);}}
            Map<String,Long> totals=new LinkedHashMap<>(local);
            for(Map.Entry<String,Object> sample:craftStock.samples.entrySet()){
                long count=Math.min(9,craftStock.amounts.getOrDefault(sample.getKey(),0L));
                if(count==0){continue;}
                // 样本只是九宫格候选索引。真实搬运仍按仓储槽的堆叠上限执行。
                candidates.add(new Stack(sample.getKey(),(int)count,64,64));
                stockVariantSamples.add(sample.getValue());
                totals.merge(sample.getKey(),count,Long::sum);
            }
            SerialCraftIngredients.Allocation allocation=SerialCraftIngredients.allocate(recipe,1,totals,local);
            for(int cell=0;cell<recipe.grid.size();cell++){
                if(allocation.missingAt(cell)>0){return unavailableStockVariant(recipe);}
            }
            List<Integer> initial=bindVariant(candidates,allocation.firstItemsFromBackpack(local),new LinkedHashMap<>());
            stockVariantGrids=new SerialCraftIngredients.VariantGrids(recipe,candidates,initial,true);
        }
        List<Integer> grid=stockVariantGrids.next();
        if(grid==null){
            if(appearanceInputs!=null){return useAppearance(node,remaining,boundRecipe,before,recipe);}
            return unavailableStockVariant(recipe);
        }
        // 锁定摆法和取料前先排除与本批预留冲突的格子，继续尝试下一种实物。
        if(route.recipes!=null&&!withinRecipeBudget(grid,stockVariantGrids.bag,recipe)){return Progress.busy(checking);}
        List<Stack> returns;
        try{returns=access.previewCraftStock(node.item,before,grid,stockVariantSamples,recipe.output,recipe.outputPerRun);}
        catch(ResultMismatchException mismatch){
            if(acceptAppearance(boundRecipe,recipe,mismatch.observed)
                    &&craftChain.canFinishAfter(boundRecipe,remaining,recipe,grid,before,stockVariantGrids.bag,craftStock.amounts)){
                List<Stack> fallback;
                try{fallback=access.previewCraftStock(node.item,before,grid,stockVariantSamples,mismatch.observed.item,recipe.outputPerRun);}
                catch(ResultMismatchException unstable){return Progress.busy(checking);}
                if(recipe.returnsPerRun.entrySet().stream().allMatch(entry->guaranteedReturn(fallback,entry.getKey())>=entry.getValue())){
                    List<String> items=new ArrayList<>();
                    for(int slot:grid){items.add(slot<0?null:stockVariantGrids.bag.get(slot).item);}
                    Map<String,Long> missing=new LinkedHashMap<>();
                    bindVariant(before,items,missing);
                    if(canCarryVariant(before,missing)){rememberAppearance(grid,stockVariantGrids.bag,mismatch.observed.item);}
                    else{variantLacksSpace=true;}
                }
            }
            return Progress.busy(checking);
        }
        for(Map.Entry<String,Long> expected:recipe.returnsPerRun.entrySet()){
            if(guaranteedReturn(returns,expected.getKey())<expected.getValue()){return Progress.busy(checking);}
        }
        boolean toolWillBreak=SerialCraftChain.losesTool(recipe,grid,stockVariantGrids.bag,returns);
        if(craftChain.canFinishAfter(boundRecipe,remaining,recipe,grid,before,stockVariantGrids.bag,craftStock.amounts,
                toolWillBreak?returns:null)){
            List<String> items=new ArrayList<>();
            for(int slot:grid){items.add(slot<0?null:stockVariantGrids.bag.get(slot).item);}
            Map<String,Long> missing=new LinkedHashMap<>();
            bindVariant(before,items,missing);
            if(canCarryVariant(before,missing)){selectedVariant=items;}
            else{variantLacksSpace=true;}
        }
        return Progress.busy(checking);
    }

    private boolean canCarryVariant(List<Stack> before,Map<String,Long> missing){
        List<Stack> trial=new ArrayList<>(before);
        for(Map.Entry<String,Long> need:missing.entrySet()){
            long left=need.getValue();
            for(StockSlot source:craftStock.slots.values()){
                if(!need.getKey().equals(source.row.item)){continue;}
                long available=availableItems(source.row);
                for(int slot:variantDestinations(trial)){
                    if(left==0||available==0){break;}
                    Stack target=trial.get(slot);
                    long move=Math.min(Math.min(left,available),craftCapacity(target,source.row));
                    if(move<=0){continue;}
                    trial.set(slot,new Stack(source.row.item,target.count+(int)move,source.row.stackLimit,target.slotLimit));
                    left-=move;available-=move;
                }
                if(left==0){break;}
            }
            if(left>0){return false;}
        }
        return true;
    }

    private static List<Integer> variantDestinations(List<Stack> bag){
        List<Integer> slots=new ArrayList<>(bag.size());
        for(int pass=0;pass<2;pass++){
            for(int slot=0;slot<bag.size();slot++){
                if((bag.get(slot).count==0)==(pass==1)){slots.add(slot);}
            }
        }
        return slots;
    }
    private Progress unavailableStockVariant(WorkbenchSelection recipe){
        if(!variantLacksSpace&&craftStock.resumeDeferred()){
            stockVariantGrids=null;stockVariantSamples=null;
            return Progress.busy("正在核对共享仓储的合成材料");
        }
        if(variantLacksSpace&&ledger!=null&&readBag!=null){return needSpace(readBag,null,1,1,"工作台变体取料");}
        if(variantLacksSpace){return Progress.blocked("背包没有空间取回已匹配目标的材料变体");}
        if(brokenToolCells.containsKey(recipe.nodeId)){return Progress.blocked("工作台工具已损坏，未找到符合剩余用量的摆法");}
        return Progress.blocked("在核对范围内未找到能产出 "+TreeCaptureDiagnostics.identity(recipe.output)
                +" ×"+recipe.outputPerRun+" 且满足后续用料的材料摆法",Collections.singletonMap(recipe.output,recipe.outputPerRun));
    }

    private static List<Integer> bindVariant(List<Stack> bag,List<String> items,Map<String,Long> missing){
        int[] left=new int[bag.size()];
        for(int slot=0;slot<left.length;slot++){left[slot]=bag.get(slot).count;}
        List<Integer> grid=new ArrayList<>(Collections.nCopies(items.size(),-1));
        for(int cell=0;cell<items.size();cell++){
            String item=items.get(cell);
            if(item==null){continue;}
            for(int slot=0;slot<left.length;slot++){
                if(left[slot]>0&&item.equals(bag.get(slot).item)){left[slot]--;grid.set(cell,slot);break;}
            }
            if(grid.get(cell)<0){missing.merge(item,1L,Long::sum);}
        }
        return grid;
    }

    private static long guaranteedReturn(List<Stack> returns,String identity){
        long count=0;
        for(Stack returned:returns){
            if(!identity.equals(returned.item)){continue;}
            Stack alternative=returned.alternativeReturn;
            // 有条件的工具返还只有在两种原生结果都满足时才可作为后续容器库存。
            count+=alternative==null?returned.count:identity.equals(alternative.item)
                    ?Math.min(returned.count,alternative.count):0;
        }
        return count;
    }

    private java.util.Set<String> craftCandidates(int boundRecipe){
        java.util.Set<String> candidates=new java.util.HashSet<>();
        java.util.Set<Integer> upstream=new java.util.HashSet<>();
        upstream.add(boundRecipe);
        // 完整计划按依赖拓扑排序，反向只展开当前绑定的工作台分支。
        for(int index=plan.treeSteps.size()-1;index>=0;index--){
            ExecutionPlan.Node node=plan.treeSteps.get(index).node;
            WorkbenchSelection recipe=recipes.get(node.id);
            if(!upstream.contains(node.id)||recipe==null){continue;}
            for(java.util.Set<String> cell:recipe.candidates){candidates.addAll(cell);}
            for(String item:recipe.grid){if(item!=null){candidates.add(item);}}
            upstream.addAll(node.dependencies);
        }
        return candidates;
    }

    private Progress scanCraftStock()throws Exception {
        stage="craft-stock-check";
        while(craftStock.group>=storageGroups&&craftStock.group<sources.size()
                &&outputStock.get(sourceKey(sources.get(craftStock.group).get(0))).stream()
                    .noneMatch(identity->WorkbenchTransaction.matchesIngredient(craftStock.candidates,identity))){craftStock.group++;}
        if(craftStock.group>=sources.size()){return Progress.busy();}
        String checking="正在核对共享仓储的合成材料";
        if(skipped(craftStock.group)){
            craftStock.inaccessible=true;craftStock.advance();return Progress.busy(checking);
        }
        // 先利用全部可核实的候选。未确认的仓只在仍有缺口时逐个到站，不作空仓处理。
        try{return readCraftStock(checking);}
        catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){
            if(craftStock.local){throw unavailable;}
            craftStock.deferred.addLast(craftStock.group);
            craftStock.advance();return Progress.busy(checking);
        }
    }

    private Progress readCraftStock(String checking)throws Exception {
        List<Endpoint> group=sources.get(craftStock.group);
        boolean output=craftStock.group>=storageGroups;
        if(craftStock.local&&!reachSource(craftStock.group,group.get(0),"核对仓储合成材料")){return Progress.busy(checking);}
        if(craftStock.checking==null){
            List<TaskRuntime.Slot> rows;
            try{
                if(craftStock.local){rows=pollSource(craftStock.group,null);}
                else if(output){rows=outputRows(craftStock.group,null,access.remoteOutputSlot(group.get(0)));}
                else{rows=access.pollRemoteSourceSlots(group);}
            }
            catch(InventoryLogisticsAdapter.ProjectedSourceException projected){
                craftStock.inaccessible=true;craftStock.advance();return Progress.busy(checking);
            }
            if(rows==null){throw new ReadPending();}
            craftStock.checking=new ArrayList<>();
            for(TaskRuntime.Slot row:rows){
                StockSlot prior=craftStock.slots.get(row.endpoint.stockSlotId());
                if(prior!=null){ChainStock.checkReading(prior.row,row);continue;}
                if(availableItems(row)>0
                        &&WorkbenchTransaction.matchesIngredient(craftStock.candidates,row.item)){
                    craftStock.checking.add(row);
                }
            }
        }
        if(!craftStock.checking.isEmpty()){
            List<TaskRuntime.Slot> allowed;
            try{
                if(craftStock.local){allowed=pollAllowedStock(craftStock.group,craftStock.checking,craftStock);}
                else if(output){
                    // 指定输出授权只到单槽。变体需要原生副本，不为取样远读整台机器。
                    if(craftStock.sampledRecipe!=null){
                        throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("工作台变体需到站核实指定输出槽样本");
                    }
                    allowed=pollAllowedStock(craftStock.group,craftStock.checking,null,true);
                }else{
                    allowed=craftStock.sampledRecipe==null?access.pollRemoteStockAllowed(craftStock.checking)
                            :access.pollRemoteStockAllowed(craftStock.checking,craftStock.samples,craftStock.sampleIngredients);
                }
            }
            catch(InventoryLogisticsAdapter.ProjectedSourceException projected){allowed=Collections.emptyList();}
            if(allowed==null){throw new ReadPending();}
            craftStock.inaccessible|=allowed.size()!=craftStock.checking.size();
            for(TaskRuntime.Slot row:allowed){craftStock.add(row);}
        }
        craftStock.advance();
        return Progress.busy(checking);
    }

    private Progress takeCraftStock(List<Stack> before)throws Exception {
        Map.Entry<String,Long> pickup=craftDecision.pickups.entrySet().iterator().next();
        String identity=pickup.getKey();
        long amount=pickup.getValue();
        // 仅剩一种待取料且取一栈后仍有空位时，可顺路补连续合成的净缺口。
        if(craftDecision.pickups.size()==1&&before.stream().filter(stack->stack.count==0).limit(2).count()==2){
            amount=craftDecision.preferredTake.get(identity);
        }
        return takeCraftStock(before,identity,amount,pickup.getValue());
    }
    private Progress takeCraftStock(List<Stack> before,String identity,long amount,long needed)throws Exception {
        for(StockSlot source:craftStock.slots.values()){
            if(!identity.equals(source.row.item)){continue;}
            if(before.stream().noneMatch(slot->craftCapacity(slot,source.row)>0)){continue;}
            String slotId=source.row.endpoint.stockSlotId();
            long intended=craftStock.singleTakeSources.contains(slotId)?1:amount;
            String taking="正在从共享仓储取 "+TreeCaptureDiagnostics.identity(identity);
            if(skipped(source.group)){forgetCraftStock();return Progress.busy(taking);}
            if(!reachSource(source.group,source.row.endpoint,"前往仓储取合成材料")){return Progress.busy(taking);}
            if(sourceRows==null){
                try{sourceRows=pollSource(source.group,identity);}
                catch(InventoryLogisticsAdapter.ProjectedSourceException projected){return changedCraftStock();}
                if(sourceRows==null){throw new ReadPending();}
            }
            TaskRuntime.Slot current=null;
            for(TaskRuntime.Slot row:sourceRows){
                if(row.endpoint.sameInventorySlot(source.row.endpoint)){current=row;break;}
            }
            // 先前观察只证明计划可行，取料仍用现读和原有许可、写前与回执链路。
            if(current==null||!current.endpoint.stockSlotId().equals(source.row.endpoint.stockSlotId())
                    ||!identity.equals(current.item)||current.count!=source.row.count
                    ||current.slotLimit!=source.row.slotLimit||current.stackLimit!=source.row.stackLimit){
                return changedCraftStock();
            }
            List<Integer> destinations=selectedVariant==null?null:variantDestinations(before);
            for(int index=0;index<before.size();index++){
                int slot=destinations==null?index:destinations.get(index);
                Stack stack=before.get(slot);
                if(craftCapacity(stack,current)>0&&takeFrom(source.group,current,asSlot(bag.get(slot),stack),intended,before)){
                    resetSourceObservation();return Progress.busy(taking);
                }
            }
            if(intended>1&&current.count>1){
                craftStock.singleTakeSources.add(slotId);
            }else{
                craftStock.reject(source.row);
                if(selectedVariant!=null){
                    selectedVariant=null;selectedOutput=null;stockVariantGrids=null;
                    appearanceInputs=null;appearanceOutput=null;
                }
            }
            craftDecision=null;
            resetSourceObservation();access.discardReads();
            return Progress.busy("来源拒绝取料，正在重新核对共享仓储");
        }
        if(ledger!=null){return needSpace(before,identity,needed,64,"工作台取料");}
        return Progress.blocked("背包没有可用空间取回下一次合成所需的 "+TreeCaptureDiagnostics.identity(identity)+" ×"+needed);
    }

    private static long craftCapacity(Stack target,TaskRuntime.Slot source){
        if(target.count>0&&!source.item.equals(target.item)){return 0;}
        return Math.min(target.slotLimit, target.count==0?source.stackLimit:Math.min(target.stackLimit,source.stackLimit))-target.count;
    }

    private Progress changedCraftStock(){
        forgetCraftStock();
        resetSourceObservation();access.discardReads();itemPreparation=null;
        if(++craftStockChanges>3){return Progress.blocked("共享仓储库存或取料许可持续变化，请稳定后重试");}
        return Progress.busy("共享仓储材料已变化，正在重新核对");
    }

    private void forgetCraftStock(){
        craftRefill=null;
        craftStock=null;craftDecision=null;craftPlanningBag=null;
        craftVariants=null;
        clearStockVariants();
    }
    private void clearStockVariants(){
        stockVariantRecipe=null;stockVariantGrids=null;stockVariantSamples=null;selectedVariant=null;
        selectedOutput=null;appearanceInputs=null;appearanceOutput=null;
        variantLacksSpace=false;
    }

    private Progress takeSource(String identity,long missing,List<Stack> before)throws Exception {
        return takeSource(identity,missing,before,false);
    }

    private Progress takeSource(String identity,long missing,List<Stack> before,boolean catalyst)throws Exception {
        return takeSource(identity,missing,before,catalyst,missing);
    }

    private Progress takeSource(String identity,long missing,List<Stack> before,boolean catalyst,long desired)throws Exception {
        while(sourceIndex<sources.size()&&!acceptsSource(sourceIndex,identity)){sourceIndex++;}
        if(sourceIndex>=sources.size()){
            if(catalyst){return sourceBlockedReason==null?Progress.shortage(missing):Progress.blocked(sourceBlockedReason,
                    Collections.singletonMap(identity,missing));}
            return sourceBlockedReason!=null?Progress.blocked(sourceBlockedReason):Progress.shortage(missing);
        }
        int index=sourceAt(catalyst?-1:itemLocations.getOrDefault(identity,-1));
        List<Endpoint> group=sources.get(index);
        if(skipped(index)){resetSourceObservation();sourceIndex++;return Progress.busy();}
        if(!reachSource(index,group.get(0),catalyst?"前往仓储取模具":"前往仓储取料")){resetSourceObservation();return Progress.busy();}
        if(sourceRows==null){
            try{sourceRows=pollSource(index,identity);}
            catch(InventoryLogisticsAdapter.ProjectedSourceException projected){
                // 继续查其它已配置来源；只有全部耗尽时才提示显示槽的限制。
                sourceBlockedReason=projected.getMessage();resetSourceObservation();sourceIndex++;return Progress.busy();
            }
            if(sourceRows==null){throw new ReadPending();}
        }
        while(sourceRow<sourceRows.size()){
            TaskRuntime.Slot observed=sourceRows.get(sourceRow);
            if(!identity.equals(observed.item)||availableItems(observed)==0){sourceRow++;continue;}
            if(lacksRoom(before,observed,Math.min(missing,observed.count))&&before.stream().noneMatch(stack->itemOutputSpace(observed,stack)>0)){
                Progress waiting=needSpace(before,identity,missing,observed.stackLimit,catalyst?"取催化剂":"仓储取料");
                space.fetching=!catalyst;
                return waiting;
            }
            if(takeToBackpack(index,observed,missing,desired,before)){
                if(!catalyst&&recipeBatch!=null&&index<storageGroups){itemLocations.put(identity,index);}
                resetSourceObservation();
                return Progress.busy();
            }
            if(sourceBlockedReason==null){sourceBlockedReason="来源有材料，但当前无法取到背包";}
            sourceRow++;
            if(sourceRow<sourceRows.size()){
                // 被拒的槽已经核过；余下授权槽可能在下一刻刚来料，须重新观察。
                sourceRows=null;return Progress.busy();
            }
        }
        resetSourceObservation();sourceIndex++;
        return Progress.busy();
    }

    private void resetSourceObservation(){sourceRows=null;sourceRow=0;}

    private boolean takeToBackpack(int index,TaskRuntime.Slot observed,long missing,long desired,List<Stack> before)throws Exception {
        // 先补同身份的未满栈，再使用空位，给其他材料留出背包空间。
        for(int pass=0;pass<2;pass++){
            for(int slot=0;slot<before.size();slot++){
                // 分帧权限查询必须从上一次未完成的目标继续，不能回到已拒绝的前一个空位。
                if(itemPreparation!=null&&itemPreparation.target.slot!=slot){continue;}
                Stack stack=before.get(slot);
                if(pass==0 ? !observed.item.equals(stack.item) : stack.count!=0){continue;}
                TaskRuntime.Slot target=asSlot(bag.get(slot),stack);
                // 合取失败先在原落点改试当前槽的净缺量，不对所有空格重复申请大额取料。
                boolean combine=index<storageGroups&&desired>missing&&availableItems(observed)>missing
                        &&itemOutputSpace(observed,stack)>missing&&(itemPreparation==null||itemPreparation.count>missing);
                boolean combined=combine&&takeFrom(index,observed,target,desired,before);
                if(combine&&!combined){
                    if(pickupTotals!=null){pickupTotals.remove(observed.item);}
                    desired=missing;
                }
                // 预检只核实单件可取。净缺量被明确拒绝后，在同一授权来源及落点试一件。
                // 分帧查询沿用正在核实的数量，已写前记录或回执不明时不会进入此分支。
                long required=itemPreparation!=null&&itemPreparation.count==1?1:missing;
                boolean taken=combined||takeFrom(index,observed,target,required,before);
                if(!taken&&index<storageGroups&&required>1&&availableItems(observed)>1&&itemOutputSpace(observed,stack)>1){
                    taken=takeFrom(index,observed,target,1,before);
                }
                if(taken){
                    if(pending!=null&&index<storageGroups){pending.pickupGroup=index;}
                    return true;
                }
            }
        }
        return false;
    }

    private Progress waitingForOutput(boolean partial){
        if(partial){timing.output(true);}else{timing.outputEmpty();}
        // 短配方仍逐刻核对。连续空等后至多隔一刻重查，绝不把空结果当作收货凭据。
        if(emptyOutputChecks<8){emptyOutputChecks++;}
        if(emptyOutputChecks==8){nextOutputCheck=sequence.getAsLong()+2;}
        return Progress.waiting();
    }

    private Progress occupiedOutput(TaskRuntime.Slot output,String cause){
        Endpoint at=output.endpoint;
        String reason="输出槽 "+at.slot+" 被 "+resourceLabel(output.item)+" × "+output.count+" 占用，"+cause;
        describe(at,reason);
        return Progress.occupiedOutput(reason,output.item,output.count,at.slot,cause);
    }
    private Progress clearItemOutput(Endpoint endpoint,TaskRuntime.Slot output,String operation)throws Exception {
        if(!endpoint.toData().equals(output.endpoint.toData())){throw new IllegalStateException("收货端点与授权输出槽不一致");}
        String slotId=endpoint.stockSlotId();
        long available=output.count;
        for(ChainStock.Bag view:outputReservations()){
            if(view.hasLiquidClaim(slotId,output.item)){
                return occupiedOutput(output,"容器内液体已预留，无法安全转移");
            }
            if(view.heldItems(output)>available){
                return occupiedOutput(output,"实物少于原预留数量，需重新核对");
            }
        }
        List<Stack> before=checkedBag();
        long capacity=0;
        for(Stack stack:before){capacity=Math.addExact(capacity,Math.max(0,itemOutputSpace(output,stack)));}
        if(ledger==null&&capacity<available){return occupiedOutput(output,"背包空间不足，已保留输出槽内物品");}
        if(capacity==0){
            String occupied="输出槽 "+endpoint.slot+" 被 "+resourceLabel(output.item)+" × "+available+" 占用";
            Progress wait=needSpace(before,output.item,available,output.stackLimit,operation+"，"+occupied);
            space.occupied=occupied+"，";
            return wait;
        }
        boolean otherRecipe=outputStock.getOrDefault(sourceKey(endpoint),Collections.emptySet()).contains(output.item);
        int preferred=mergeSlot(output,before,available);
        for(int i=0;i<before.size();i++){
            int slot=firstSlot(i,preferred);
            Stack target=before.get(slot);
            if(itemOutputSpace(output,target)<1){continue;}
            if(move(output,asSlot(bag.get(slot),target),available,TaskSession.Kind.COLLECT,Role.OUTPUT,before,false)){
                if(pending!=null){pending.outputCleanup=true;}
                return Progress.busy(otherRecipe?"正在收取其他配方的现货":"正在收取输出槽内的其他物品");
            }
        }
        if(collectionState!=null&&collectionState.activeResource>=0){
            collectionState.obstacles.putIfAbsent(collectionState.activeResource,new OutputObstacle(output,"输出位置拒绝取出"));
            collectionState.next();
            return Progress.busy();
        }
        return occupiedOutput(output,"输出位置拒绝取出");
    }

    private Progress itemOutput(SerialRoute.Node node)throws Exception {
        if(sequence.getAsLong()<nextOutputCheck){return Progress.waiting();}
        if(!reach(node.item,"收货（物品）")){return Progress.busy();}
        TaskRuntime.Slot output=readSlot(node.item);
        List<String> allowed=outputCandidates(node);
        long available=availableItems(output);
        if(output.item!=null&&output.count>0&&(!allowed.contains(output.item)||available==0)){
            if(movedOutput){return Progress.blocked("已开始收取的产物发生变化，请核对当前输出槽");}
            return clearItemOutput(node.item,output,"物品收货");
        }
        if(!allowed.contains(output.item)||available==0){
            if(!movedOutput&&outputCollected==0&&checkpoint==null&&clearedBeforeFeed.remove(node.id)){
                return Progress.deferOutput();
            }
            return movedOutput?Progress.blocked("已开始收取的产物发生变化，请核对当前输出槽"):waitingForOutput(false);
        }
        if(activeOutputIdentity!=null&&!activeOutputIdentity.equals(output.item)){
            return Progress.blocked("候选产物身份在本次收货中途变化，请核对当前输出槽");
        }
        if(outputRemaining<0){
            if(!collectAll()&&available<node.pickupThreshold()){return waitingForOutput(true);}
            if(collectAll()&&delayItemOutput(node,output,available,requiredOutput(node)-outputCollected)){return waitingForOutput(true);}
            // 数量门槛只负责启动收取；整批随后按首次已观察数量搬运。
            outputRemaining=checkpoint==null||collectAll()?available:node.pickupThreshold();
        }
        if(movedOutput&&available<outputRemaining){return Progress.blocked("已开始收取的产物数量减少，请核对当前输出槽");}
        List<Stack> before=checkedBag();
        if(lacksRoom(before,output,outputRemaining)&&(!collectAll()||before.stream().noneMatch(stack->itemOutputSpace(output,stack)>0))){
            return needSpace(before,output.item,outputRemaining,output.stackLimit,"物品收货");
        }
        if(!collectAll()){
            long capacity=0;
            for(Stack stack:before){
                capacity+=Math.max(0,itemOutputSpace(output,stack));
            }
            if(capacity<outputRemaining){return Progress.blocked("背包空间不足，无法收取当前槽内的全部匹配产物");}
        }
        boolean hasSpace=false;
        int preferred=mergeSlot(output,before,outputRemaining);
        for(int i=0;i<36;i++){
            int slot=firstSlot(i,preferred);
            Stack stack=before.get(slot);
            // 成品统一留在背包，已有同种物品可按真实容量继续合堆。
            if(itemOutputSpace(output,stack)<1){continue;}
            hasSpace=true;
            if(move(output,asSlot(bag.get(slot),stack),outputRemaining,TaskSession.Kind.COLLECT,Role.OUTPUT,before,true)){return Progress.busy();}
        }
        return singleOutputObstacle(node,output.item,available,hasSpace);
    }

    /** 仓储只搬整件进背包。许可、写前和回执沿用物品取料，不在箱中直接排液。 */
    // 缺料重试直接回到当前节点。只补查换仓时新增或改变的许可，不能重跑本批盘点和投料。
    private Progress checkNewCarrierStore()throws Exception {
        int group=newCarrierStores.getFirst();
        if(!skipped(group)){
            if(!reachSource(group,sources.get(group).get(0),"核对新增仓储的装液容器")){return Progress.busy();}
            if(checkingCarriers==null){
                List<TaskRuntime.Slot> rows=pollSource(group,null);
                if(rows==null){return Progress.busy();}
                checkingCarriers=new ArrayList<>();
                for(TaskRuntime.Slot row:rows){if(row.count>0){checkingCarriers.add(row);}}
            }
            if(!checkingCarriers.isEmpty()){
                List<TaskRuntime.Slot> allowed;
                try{allowed=access.pollStorageStock(checkingCarriers,carrierStock.contents);}
                catch(ReflectiveOperationException failure){allowed=unreadableStore(group,failure);}
                if(allowed==null){return Progress.busy();}
                for(TaskRuntime.Slot row:allowed){
                    Contents liquid=carrierStock.contents.get(row.item);
                    if(liquid==null){continue;}
                    if(supplyGoal!=null&&supplyGoal.fluid&&supplyGoal.identity.equals(liquid.identity)){
                        supplyCarriers.add(row.item);
                    }
                    long free=availableCarriers(row,liquid);
                    if(free>0&&carrierStock.slots.putIfAbsent(row.endpoint.stockSlotId(),new StockSlot(group,row))==null){
                        carrierStock.drainable.computeIfPresent(row.item,(item,left)->Math.addExact(left,free));
                    }
                }
            }
        }
        checkingCarriers=null;newCarrierStores.removeFirst();
        return Progress.busy();
    }

    private Progress takeStoredCarrier(CarrierStock pool,String identity,long amount,List<Stack> before,
            CombinationScan scan)throws Exception {
        return takeStoredCarrier(pool,identity,amount,before,scan,false);
    }

    private Progress takeStoredCarrier(CarrierStock pool,String identity,long amount,List<Stack> before,
            CombinationScan scan,boolean split)throws Exception {
        if(split&&access.exchange()==null){return null;}
        if(pool==carrierStock&&!newCarrierStores.isEmpty()){return checkNewCarrierStore();}
        if(pool.slots.isEmpty()){return null;}
        List<SerialFluidCombination.Carrier> options=new ArrayList<>();
        Map<String,Long> used=new LinkedHashMap<>();
        long carried=0;
        if(scan!=null){
            options.addAll(scan.carriers);
            for(SerialFluidCombination.Carrier carrier:scan.carriers){
                used.merge(before.get(carrier.slot).item,(long)carrier.count,Math::addExact);
                carried=Math.addExact(carried,(long)carrier.count*carrier.amount);
            }
        }
        List<StockSlot> sources=new ArrayList<>();
        for(StockSlot source:pool.slots.values()){
            if(skipped(source.group)){continue;}
            Contents liquid=pool.contents.get(source.row.item);
            if(liquid.identity.equals(identity)&&(split||scan==null||liquid.partial
                    ||liquid.amountMb<=amount&&scan.acceptsWhole(liquid.amountMb))){sources.add(source);}
        }
        if(sources.isEmpty()){return null;}
        sources.sort(java.util.Comparator.comparingInt(source->-pool.contents.get(source.row.item).amountMb));
        int first=options.size();
        int[] allowed=new int[sources.size()];
        Map<Integer,Integer> sizes=new LinkedHashMap<>();
        for(int i=0;i<sources.size();i++){
            TaskRuntime.Slot row=sources.get(i).row;
            Contents liquid=pool.contents.get(row.item);
            int count=pool.usable(row.item,(int)Math.min(64,availableCarriers(row,liquid)),used.getOrDefault(row.item,0L));
            if(count==0){continue;}
            allowed[i]=count;
            used.merge(row.item,(long)count,Math::addExact);
            // 同容量同排液方式只参与一次数量搜索。真正取料仍逐个授权槽操作。
            boolean partial=scan==null||liquid.partial;
            int spec=partial?-liquid.amountMb:liquid.amountMb;
            Integer prior=sizes.putIfAbsent(spec,options.size());
            if(prior==null){
                options.add(new SerialFluidCombination.Carrier(-1-i,count,liquid.amountMb,liquid.amountMb,partial,false));
            }else{
                SerialFluidCombination.Carrier previous=options.get(prior);
                options.set(prior,new SerialFluidCombination.Carrier(previous.slot,Math.min(2304,previous.count+count),
                        liquid.amountMb,liquid.amountMb,partial,false));
            }
        }
        if(sizes.size()>256){return Progress.blocked("同种流体的载体规格超过本次组合核对上限");}
        if(first==options.size()){return null;}
        // 此处仅选取数量。到包后仍按真实载体逐一试排、核余液和空容器空间。
        List<SerialFluidCombination.Use> combination=SerialFluidCombination.plan(options,amount,4096);
        SerialFluidCombination.Carrier chosen=null;
        long need=0;
        if(split){
            // 常规精确来源已耗尽，只取一件能补上实际尾量的整装原料。
            for(int i=first;i<options.size();i++){
                SerialFluidCombination.Carrier candidate=options.get(i);
                if(candidate.amount<=amount-carried||candidate.partial){continue;}
                if(chosen==null||candidate.amount<chosen.amount){chosen=candidate;need=candidate.amount;}
            }
        }else if(combination!=null){
            for(SerialFluidCombination.Use use:combination){
                if(use.carrier.slot<0){chosen=use.carrier;need=use.total;break;}
            }
        }else if(carried<amount){
            // 仓储只够一部分时，余量可由已授权流体端口补足。
            for(int i=first;i<options.size();i++){
                SerialFluidCombination.Carrier option=options.get(i);
                long missing=amount-carried;
                need=option.partial?missing:missing/option.amount*option.amount;
                if(need>0){chosen=option;break;}
            }
        }
        if(chosen==null){return null;}
        StockSlot source=sources.get(-1-chosen.slot);
        if(!reachSource(source.group,source.row.endpoint,"取装液容器")){return Progress.busy();}
        if(sourceRows==null){
            sourceRows=pollSource(source.group,source.row.item);
            if(sourceRows==null){throw new ReadPending();}
        }
        for(TaskRuntime.Slot row:sourceRows){
            if(!row.endpoint.toData().equals(source.row.endpoint.toData())||!row.endpoint.stockSlotId().equals(source.row.endpoint.stockSlotId())
                    ||!source.row.item.equals(row.item)||row.count<1){continue;}
            long pieces=Math.min(allowed[-1-chosen.slot],1+(need-1)/chosen.amount);
            for(int pass=0;pass<2;pass++){
                for(int slot=0;slot<before.size();slot++){
                    Stack target=before.get(slot);
                    if((target.count==0)!=(pass==1)||itemOutputSpace(row,target)<1){continue;}
                    if(takeFrom(source.group,row,asSlot(bag.get(slot),target),pieces,before,pool.contents.get(row.item))){
                        resetSourceObservation();return Progress.busy();
                    }
                }
            }
            resetSourceObservation();
            if(ledger!=null&&before.stream().noneMatch(stack->itemOutputSpace(row,stack)>0)){
                return needSpace(before,row.item,pieces,row.stackLimit,"取装液容器");
            }
            return Progress.blocked("装液容器无法取出，请检查仓储权限和背包空间");
        }
        resetSourceObservation();
        return Progress.blocked("仓储中的装液容器已变化，请重新核对");
    }

    private SerialRecipePlan.Batch fluidPickupBatch;
    private final Deque<Map.Entry<String,Long>> fluidPickupGoals=new ArrayDeque<>();
    private final Map<String,Long> fluidPickupPortLimits=new LinkedHashMap<>();
    private int fluidPickupSource,fluidPickupReserve,fluidPickupChecks;

    // 先保证本批各种液体，再用剩余载体取同配方后续用量。单一液体可以直接装到总目标。
    private void planFluidPickup(List<Stack> before){
        boolean laterBatch=fluidPickupBatch!=null&&fluidPickupBatch.recipeNodeId==recipeBatch.recipeNodeId;
        fluidPickupBatch=recipeBatch;
        fluidPickupGoals.clear();fluidPickupPortLimits.clear();fluidPickupSource=0;fluidPickupReserve=1;fluidPickupChecks=0;
        Map<String,Long> current=new LinkedHashMap<>(),items=new LinkedHashMap<>();
        for(SerialRoute.Node input:recipeBatch.nodes){
            if(input.kind==SerialRoute.Kind.FLUID_INPUT){
                long missing=input.amount-inputCredit(input);
                if(missing==0){continue;}
                current.merge(input.identity,missing,Math::addExact);
                fluidPickupPortLimits.merge(input.identity,missing,SerialRouteWorldPort::commonFluidUnit);
            }else if(input.kind==SerialRoute.Kind.ITEM_INPUT){
                items.merge(input.identity,input.amount,Math::addExact);
            }else if(input.kind.collection()){fluidPickupReserve+=pickupOutputSlots(input);}
            else if(!input.kind.circuit()){fluidPickupReserve++;}
        }
        if(current.isEmpty()||confirmedInputs!=0||!reservedBag.fluids.isEmpty()){return;}
        for(Map.Entry<String,Long> item:items.entrySet()){
            if(bagAmount(before,item.getKey())-reservedBag.items.getOrDefault(item.getKey(),0L)<item.getValue()){return;}
        }
        long runs=pickupRuns();
        if(runs<=recipeBatch.runs){
            if(!items.isEmpty()||current.size()>1||!current.equals(fluidPickupPortLimits)){fluidPickupGoals.addAll(current.entrySet());}
            return;
        }
        Map<String,Long> total=new LinkedHashMap<>();
        int id=recipeBatch.recipeNodeId;
        Map<String,Map<String,Long>> budgets=machineFluidBudgets.getOrDefault(id,Collections.emptyMap());
        SerialRecipeConfiguration.recipe(plan,id).fluidInputsMbPerRun.forEach((bound,amount)->{
            Map<String,Long> actual=budgets.get(bound);
            if(actual==null){total.merge(bound,Math.multiplyExact(amount,runs),Math::addExact);}
            else{actual.forEach((identity,count)->total.merge(identity,count,Math::addExact));}
        });
        if(laterBatch||total.size()>1){fluidPickupGoals.addAll(current.entrySet());}
        if(laterBatch){fluidPickupChecks=current.size();}
        for(Map.Entry<String,Long> goal:total.entrySet()){
            if(goal.getValue()>current.getOrDefault(goal.getKey(),0L)){fluidPickupGoals.add(goal);}
        }
    }

    private static long commonFluidUnit(long a,long b){
        while(b!=0){long rest=a%b;a=b;b=rest;}
        return a;
    }

    private boolean prefetchRecipeFluids()throws Exception {
        if(recipeBatch==null){return false;}
        List<Stack> before=checkedBag();
        if(fluidPickupBatch!=recipeBatch){planFluidPickup(before);}
        if(fluidPickupGoals.isEmpty()){return false;}
        Map.Entry<String,Long> goal=fluidPickupGoals.getFirst();
        String identity=goal.getKey();
        GenericFluidTransfer transfer=access.fluidTransfer();
        CombinationScan scan=scanCombination(transfer,identity,goal.getValue(),before,true,true);
        if(scan==null){return true;}
        // 预取不为凑总量额外带走整桶，固定载体也必须能用于单个入口。
        long need=goal.getValue();
        for(SerialFluidCombination.Carrier carrier:scan.carriers){need=Math.max(0,need-(long)carrier.count*carrier.contained);}
        // 上次受载体容量限制时，优先用完已携带的整批，避免每次腾出一件就折返。
        if(need>0){fluidPickupChecks=0;}
        if(need>0&&before.stream().filter(stack->stack.count==0).count()>fluidPickupReserve){
            scan.sourceNeed=need;
            scan.pickupLimit=fluidPickupPortLimits.getOrDefault(identity,0L);
            Progress stored=takeStoredCarrier(carrierStock,identity,goal.getValue(),before,scan);
            if(stored!=null&&stored.blockage()==null){return true;}
            for(int checked=0;fluidPickupSource<fluidSources.size();checked++){
                if(checked>=32){return true;}
                TaskConfiguration.FluidBinding source=fluidSources.get(fluidPickupSource);
                String key=source.address.physicalOwnerId()+"|fluid|"+identity+"|side|"+source.address.side;
                if(source.role!=Role.SOURCE||!identity.equals(source.fluidIdentity)||skipped(source)||countedStock.getOrDefault(key,0L)<=0){
                    fluidPickupSource++;continue;
                }
                GenericFluidPort.Observation observed=readSourceTank(source,"从储罐取液",true);
                if(observed==null){return true;}
                long available=sourceAmount(source.address,identity,observed);
                if(available>0&&!Boolean.FALSE.equals(prepareSourceDrain(transfer,source,identity,available,before,scan))){return true;}
                fluidPickupSource++;return true;
            }
            // 当前材料的运输空间不足时不再占用其它载体，交回逐入口的精确取投逻辑。
            fluidPickupGoals.clear();
        }else if(need>0){fluidPickupGoals.clear();}
        else{
            fluidPickupGoals.removeFirst();
            if(fluidPickupChecks>0&&--fluidPickupChecks==0){fluidPickupGoals.clear();}
        }
        fluidPickupSource=0;combinationScan=null;outputScanBag=null;outputCarrierSlot=0;resetSourceObservation();
        return !fluidPickupGoals.isEmpty();
    }

    // 原位实物只减少该节点尚需满足的量，不产生搬运、投料回执或新的产量。
    private Progress settleInputCredit(SerialRoute.Node node,long remaining,long credit)throws Exception {
        if(settlingCredit==0&&!batchFeedStarted){
            if(!reach(fluidPosition(node.fluid),"复核输入罐现货")){return Progress.busy(action);}
            GenericFluidPort.Observation current=access.pollBoundInput(node.fluid,node.identity);
            if(current==null){throw new ReadPending();}
            GenericFluidPort.Tank live=boundInput(current,node);
            if(route.recipes!=null){
                SerialRecipeCapacity.requireFluid(route.recipes.groupFor(node.id).capacities.get(
                        fluidInputKey(node.id,node.fluid,node.identity)),current);
            }
            if(!node.identity.equals(live.identity)||live.amountMb!=retainedAmounts.get(node.id)){
                return Progress.blocked("首次投料前输入罐现货已变化，请重新核对");
            }
            if(remaining==credit&&confirmedInputs+1==batchInputs){
                // 全量来自预装液时没有实际注液回调，抵扣前仍须核对本批已装入的催化剂。
                if(guard!=null){guard.beforeWrite(true);}
                try{requireCatalystBeforeFeed();}
                catch(CatalystFeedRejected changed){return Progress.blocked(changed.getMessage());}
            }
        }
        if(checkpoint!=null){
            CatalystLedger.Snapshot saved=checkpoint.poll();
            if(saved==null){return Progress.busy();}
            if(saved.pending!=null||saved.nextNode!=routeInputIndex(node.id)||saved.remaining!=remaining-settlingCredit){
                throw new IllegalStateException("输入罐抵扣与持久批次进度不一致");
            }
            if(settlingCredit==0){
                checkpoint.save(saved.withProgress(saved.nextNode,remaining-credit,saved.rounds));
                settlingCredit=credit;
                return Progress.busy();
            }
            settlingCredit=0;
        }
        retainedByNode.remove(node.id);
        if(remaining==credit&&recipeBatch!=null&&++confirmedInputs==batchInputs){
            batchFeedStarted=true;
            monitor.fed(recipeBatch,SerialRecipeConfiguration.recipe(plan,recipeBatch.recipeNodeId));
        }
        return Progress.verified(credit);
    }

    private List<Integer> exchangeReservations(List<Stack> before){
        Map<String,Long> held=new LinkedHashMap<>();
        List<Integer> result=new ArrayList<>();
        for(Stack stack:before){
            if(stack.count==0){result.add(0);continue;}
            long left=held.computeIfAbsent(stack.item,key->heldFillCarrierCount(key,before));
            int reserve=(int)Math.min(left,stack.count);
            result.add(reserve);held.put(stack.item,left-reserve);
        }
        return result;
    }

    private Progress exchangeInput(CombinationScan scan,List<Stack> before)throws Exception {
        CarrierExchange exchange=access.exchange();
        if(exchange==null){return null;}
        List<SerialFluidCombination.Carrier> options=new ArrayList<>(scan.carriers);
        options.addAll(scan.oversized);
        List<Integer> reserved=exchangeReservations(before);
        while(scan.exchangeIndex<options.size()){
            SerialFluidCombination.Carrier unit=options.get(scan.exchangeIndex++);
            if(unit.amount!=unit.contained||reserved.get(unit.slot)>=before.get(unit.slot).count){continue;}
            int tail=SerialFluidCombination.exchangeTail(options,unit,scan.amount);
            if(tail==0){continue;}
            stage="fluid-exchange-prepare";
            CarrierExchange.Plan plan=exchange.prepare(bag.get(0),reserved,before,scan.identity,unit.slot,tail);
            if(plan!=null){
                begin(new Mutation(){
                    public Map<String,Object> request(){return plan.request();}
                    public Map<String,Object> execute()throws Exception {
                        stage="fluid-exchange-execute";
                        access.exchange();
                        Map<String,Object> receipt;
                        try{receipt=plan.execute();}
                        catch(BackpackChangedException changed){return notApplied(plan.request(),changed);}
                        if(plan.operationBefore()!=null){pending.bagBefore=plan.operationBefore();}
                        pending.exchangeAfter=plan.after();
                        if(receipt==null){throw new IllegalStateException("换装回执未知，保留原请求，禁止重发");}
                        return receipt;
                    }
                },0,false);
                pending.bagBefore=before;pending.exchangeAfter=plan.after();
                return Progress.busy("正在确认背包换装，尾量 "+tail+" mB");
            }
            if(scan.exchangeWhole==0||unit.amount<scan.exchangeWhole){
                scan.exchangeWhole=unit.amount;scan.exchangeTail=tail;
            }
            return Progress.busy();
        }
        if(scan.exchangeWhole==0){return null;}
        if(ledger!=null&&emptySlots(before)==0){
            Progress waiting=needSpace(before,null,1,1,"换装返还容器");
            for(SerialFluidCombination.Carrier unit:options){
                String item=before.get(unit.slot).item;
                space.keepCarriers.put(item,bagAmount(before,item));
            }
            return waiting;
        }
        return seekExchange(scan.identity,scan.exchangeWhole,scan.exchangeTail,before);
    }

    private Progress seekExchange(String identity,int whole,int tail,List<Stack> before)throws Exception {
        fillSearch=new FillSearch(identity,whole,before,"还需精确投入 "+tail+" mB，换装整件");
        fillSearch.tail=tail;
        invalidateSpaceReads();
        describe(null,fillSearch.reason);
        return Progress.busy(fillSearch.reason);
    }

    private Progress fluidInput(SerialRoute.Node node,long remaining)throws Exception {
        long credit=retainedByNode.getOrDefault(node.id,0L);
        if(credit>0&&remaining==node.amount){return settleInputCredit(node,remaining,credit);}
        List<Stack> before=checkedBag();
        if(takingDisplaced!=null){return takeDisplaced(node.identity,remaining,before);}
        if(before.stream().noneMatch(stack->stack.count==0)&&(inputMergedBag==null||!sameBag(inputMergedBag,before))){
            // 旧背包已被可合堆空载体占满时，先腾返还位；不因此记作已注入流体。
            mergeNeeded=true;inputAfterMerge=0;return Progress.busy();
        }
        if(remaining==node.amount&&recipeBatch!=null&&confirmedInputs==0){
            if(fluidPickupBatch!=recipeBatch&&prefetchRecipeItems(before)){return Progress.busy();}
            if(prefetchRecipeFluids()){return Progress.busy();}
        }
        GenericFluidTransfer transfer=access.fluidTransfer();
        long protectedMb=reservedBag.fluids.getOrDefault(node.identity,0L);
        if(protectedMb>0){
            Map<String,Long> carried=access.pollGoalFluid(bag.get(0),before);
            if(carried==null){return Progress.busy();}
            long free=carried.getOrDefault(node.identity,0L)-protectedMb;
            if(free<0){return Progress.blocked("父任务预留的背包流体发生变化，请重新核对");}
            if(free<remaining){
                long missing=remaining-free;
                Progress transferItem=takeStoredCarrier(carrierStock,node.identity,missing,before,null);
                return transferItem!=null?transferItem:takeSupplyFluid(node.identity,missing,before);
            }
        }
        describe(fluidPosition(node.fluid),"核对流体投料");
        CombinationScan scan;
        try{scan=scanCombination(transfer,node.identity,remaining,before,true);}
        catch(SerialFluidCombination.SearchLimit limit){
            return Progress.blockedFluidInput(node.identity,remaining,-1,emptySlots(before),"LIMIT");
        }
        if(scan==null){return Progress.busy();}
        if(scan.plan!=null){
            SerialFluidCombination.Use selection=scan.next;
            if(!reach(fluidPosition(node.fluid),"流体投料")){return Progress.busy();}
            GenericFluidPort.Observation target=readFluid(node.fluid,node.identity,true);
            if(target!=null&&node.fluid.toData().equals(target.address.toData())&&target.directedTank>=0){
                GenericFluidPort.Tank contents=target.tanks.get(target.directedTank);
                if(!batchFeedStarted&&retainedAmounts.containsKey(node.id)){
                    if(contents.amountMb!=retainedAmounts.get(node.id)){
                        return Progress.blocked("补液前输入罐现货已变化，未发送新投料");
                    }
                    retainedTankIndex=target.directedTank;
                }
                if(contents.amountMb>0&&!node.identity.equals(contents.identity)){
                    String wanted=GameDisplayNames.fluidRegistryName(node.identity);
                    return Progress.blocked("输入液格 "+(target.directedTank+1)+" 仍有 "+contents.registryName+" "+contents.amountMb+
                            " mB，无法注入 "+wanted+(contents.registryName.equals(wanted)?"（流体标签不同）":""));
                }
                if((long)contents.capacityMb-contents.amountMb<remaining){return Progress.blocked("输入液格剩余容量不足，无法投入设置的数量");}
            }
            if(target==null||!node.fluid.toData().equals(target.address.toData())||!Boolean.TRUE.equals(target.directionAllowed)){
                return Progress.blocked("指定流体入口拒绝当前材料");
            }
            long free=0;
            for(GenericFluidPort.Tank tank:target.tanks){if(tank.amountMb==0||node.identity.equals(tank.identity)){free+=(long)tank.capacityMb-tank.amountMb;}}
            if(free<remaining){return Progress.blocked("流体入口容量不足，无法投入设置的数量");}
            fluidMove(transfer,node.fluid,node.identity,selection.firstAmount(),selection.carrier.slot,true,true);
            return Progress.busy();
        }
        Progress pickup=takeStoredCarrier(carrierStock,node.identity,remaining,before,scan);
        if(pickup!=null){return pickup;}
        if(sourceIndex>=fluidSources.size()){
            Map<String,Long> totals=access.pollGoalFluid(bag.get(0),before);
            if(totals==null){return Progress.busy();}
            long carried=totals.getOrDefault(node.identity,0L);
            long available=carried;
            // 整件原料虽已预取到背包，其内部流体不能抵扣当前入口的缺量。
            for(Map.Entry<String,Long> limit:carrierStock.drainable.entrySet()){
                Contents liquid=carrierStock.contents.get(limit.getKey());
                if(!node.identity.equals(liquid.identity)){continue;}
                long held=Math.max(0L,bagAmount(before,limit.getKey())-Math.max(0L,limit.getValue()));
                available=Math.max(0L,available-Math.multiplyExact(held,liquid.amountMb));
            }
            if(!scan.keepCarriers.isEmpty()){return waitForSourceSpace(scan,before);}
            if((!scan.oversized.isEmpty()||!scan.carriers.isEmpty())&&"QUANTITY".equals(combinationCause(scan))){
                Progress exchanged=exchangeInput(scan,before);
                if(exchanged!=null){return exchanged;}
            }
            if(available<remaining){
                Progress displaced=takeDisplaced(node.identity,remaining-available,before);
                if(displaced!=null){return displaced;}
                Progress stored=takeStoredCarrier(carrierStock,node.identity,remaining,before,scan,true);
                if(stored!=null){return stored;}
            }
            Progress fallback=wholeSourceFallback(scan,before);
            if(fallback!=null){return fallback;}
            if(available>=remaining){
                String cause=combinationCause(scan);
                if(ledger!=null&&"SPACE".equals(cause)){return needSpace(before,null,1,1,"流体投料返还容器");}
                if("QUANTITY".equals(cause)&&sourceBlockedReason!=null&&scan.fillLimit>0){
                    return obtainFillCarrier(node.identity,scan.fillLimit,before,"从储罐取液");
                }
                return Progress.blockedFluidInput(node.identity,remaining,available,emptySlots(before),cause);
            }
            if(sourceBlockedReason!=null){
                return obtainFillCarrier(node.identity,scan.fillLimit,before,"从储罐取液");
            }
            shortageCarried=Collections.singletonMap(node.identity,carried);
            return Progress.shortage(remaining-available);
        }
        TaskConfiguration.FluidBinding chosen=fluidSource(node.identity);
        if(chosen==null){return Progress.busy();}
        lastFluidSource=chosen;
        GenericFluidPort.Address source=chosen.address;
        GenericFluidPort.Observation observed=readSourceTank(chosen,"从储罐取液",true);
        if(observed==null){return Progress.busy();}
        long available=sourceAmount(source,node.identity,observed);
        if(available>0){
            Boolean prepared=prepareSourceDrain(transfer,chosen,node.identity,available,before,scan);
            if(prepared==null||prepared){return Progress.busy();}
            sourceBlockedReason="来源有流体，但当前载体无法取出";
        }
        sourceIndex++;
        return Progress.busy();
    }

    /** 并行批次流体缺口只允许一次同源新鲜重读，不能重发已确认动作。 */
    boolean retryParallelFluidInput(){
        if(parallelFluidRetryUsed||pending!=null||confirmedInputs>0||lastFluidSource==null){return false;}
        parallelFluidRetryUsed=true;
        retryFluidSource=lastFluidSource;
        sourceIndex=0;sourceBlockedReason=null;resetSourceObservation();
        access.discardReads();
        fluidPreparation=null;combinationScan=null;fluidBatch=null;outputScanBag=null;outputCarrierSlot=0;
        return true;
    }

    private Progress fluidOutput(SerialRoute.Node node)throws Exception {
        if(sequence.getAsLong()<nextOutputCheck){return Progress.waiting();}
        if(!reach(fluidPosition(node.fluid),"收货（流体）")){return Progress.busy();}
        GenericFluidPort.Observation observation=readFluid(node.fluid,node.identity,false);
        if(observation.partialOutput&&node.amount>0){
            // 特殊输出仓可边产边收，按每次落盘的实际回执累计；普通输出仍按原门槛收整份。
            SerialRoute.CollectionOutput target=new SerialRoute.CollectionOutput(
                    Collections.singletonList(new SerialRoute.Resource(true,node.identity,node.amount)),
                    Collections.emptyList(),Collections.singletonList(node.fluid));
            collectionState=new CollectionState(node,target);
            return Progress.busy();
        }
        long observed=availableFluid(node.fluid,node.identity,matchingFluid(node.fluid,node.identity,observation));
        if(observed>0&&!Boolean.TRUE.equals(observation.directionAllowed)){
            return singleOutputObstacle(node,node.identity,observed,true);
        }
        if(observed==0){
            if(movedOutput){return Progress.blocked("已开始收取的流体发生变化，请核对当前端口");}
            Progress other=collectOldOutput(node,node.fluid,observation,false);
            return other==null?waitingForOutput(false):other;
        }
        if(movedOutput&&observed<outputRemaining){return Progress.blocked("已开始收取的流体数量减少，请核对当前端口");}
        if(outputRemaining<0){
            if(!collectAll()&&observed<node.pickupThreshold()){return waitingForOutput(true);}
            if(collectAll()&&delayFluidOutput(node,node.identity,observation,observed,requiredOutput(node)-outputCollected)){
                return waitingForOutput(true);
            }
            outputRemaining=checkpoint==null||collectAll()?observed:node.pickupThreshold();
            if(outputTiming==null){outputTiming=new OutputTiming();}
            outputTiming.amount=observed;
        }
        List<Stack> before=checkedBag();
        GenericFluidTransfer transfer=access.fluidTransfer();
        if(reuseFluidBatch&&fluidBatch!=null){
            if(fluidBatch.nodeId.equals(node.id)&&fluidBatch.identity.equals(node.identity)
                    &&fluidBatch.address.toData().equals(node.fluid.toData())&&fluidBatch.remaining==outputRemaining
                    &&fluidBatch.expectedBag!=null&&sameBag(fluidBatch.expectedBag,before)
                    &&sameTanks(fluidBatch.expectedTanks,observation.tanks)&&!fluidBatch.moves.isEmpty()){
                BatchMove next=fluidBatch.moves.peekFirst();
                outputTiming.reuses++;
                fluidMove(transfer,node.fluid,node.identity,next.amount,next.slot,false,true);
                return Progress.busy();
            }
            reportBatchInvalidation("fresh-facts");fluidBatch=null;
        }
        transfer.rememberFillSample(node.fluid,node.identity,false);
        CombinationScan scan=scanCombination(transfer,node.identity,outputRemaining,before,false);
        if(scan==null){return Progress.busy();}
        if(scan.plan==null){
            // 完整组合失效后只用本次现场重新核验过的单件，已确认的收货量不回退。
            SerialFluidCombination.Carrier largest=null;
            for(SerialFluidCombination.Carrier carrier:scan.carriers){
                if((largest==null||carrier.contained>largest.contained||carrier.contained==largest.contained&&carrier.amount>largest.amount)
                        &&canPlaceCollectedFluid(before,carrier.slot,carrier.filledResult)){largest=carrier;}
            }
            if(largest!=null){
                fluidMove(transfer,node.fluid,node.identity,largest.amount,largest.slot,false,true);
                return Progress.busy();
            }
            if(collectAll()&&outputCollected>=requiredOutput(node)){return singleOutputObstacle(node,node.identity,observed,false);}
            if(ledger!=null&&!scan.carriers.isEmpty()&&emptySlots(before)==0){return waitForFilledCarrier(scan,"流体收货");}
            return obtainFillCarrier(node.identity,outputRemaining,before,"流体收货");
        }
        List<SerialFluidCombination.PlannedMove> schedule=SerialFluidCombination.schedule(scan.plan,before);
        if(schedule==null||schedule.isEmpty()){
            return collectAll()&&outputCollected>=requiredOutput(node)?singleOutputObstacle(node,node.identity,observed,false)
                    :obtainFillCarrier(node.identity,outputRemaining,before,"流体收货");
        }
        SerialFluidCombination.PlannedMove selection=schedule.get(0);
        if(reuseFluidBatch){
            fluidBatch=new FluidBatch(node,outputRemaining,schedule);
            fluidBatch.expectedBag=new ArrayList<>(before);fluidBatch.expectedTanks=new ArrayList<>(observation.tanks);
        }
        fluidMove(transfer,node.fluid,node.identity,selection.amount,selection.slot,false,true);
        return Progress.busy();
    }

    private List<String> outputCandidates(SerialRoute.Node node){
        if(node==null||node.kind.fluid()){return Collections.emptyList();}
        return outputCandidates(node,node.identity);
    }
    private List<String> outputCandidates(SerialRoute.Node node,String identity){
        if(route.recipes==null){return Collections.singletonList(identity);}
        SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
        ExecutionPlan.Node recipe=group==null?null:SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
        if(recipe==null||recipe.outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT||recipe.verifiedOutputAlternatives.size()<2
                ||!group.itemOutputs.keySet().equals(new java.util.HashSet<>(recipe.verifiedOutputAlternatives))
                ||!recipe.verifiedOutputAlternatives.contains(identity)){
            return Collections.singletonList(identity);
        }
        return recipe.verifiedOutputAlternatives;
    }
    private CombinationScan scanCombination(GenericFluidTransfer transfer,String identity,long amount,List<Stack> before,boolean input)throws Exception {
        try{return scanCombination(transfer,identity,amount,before,input,false);}
        catch(SerialFluidCombination.SearchLimit limit){
            CombinationScan scan=combinationScan;
            if(input||scan==null||scan.slot<36){throw limit;}
            // 整组搜索已用尽预算。只交回本次逐槽实测的单件，调用处还要核实放置空间和实际转移。
            scan.plan=null;scan.next=null;scan.planned=true;
            return scan;
        }
    }
    private CombinationScan scanCombination(GenericFluidTransfer transfer,String identity,long amount,List<Stack> before,
            boolean input,boolean pickup)throws Exception {
        if(combinationScan==null||!identity.equals(combinationScan.identity)||combinationScan.amount!=amount||combinationScan.input!=input||!sameBag(combinationScan.bag,before)){
            combinationScan=new CombinationScan(identity,before,amount,input);
        }
        CombinationScan scan=combinationScan;
        int emptySlots=0;
        for(Stack stack:before){if(stack.count==0){emptySlots++;}}
        while(scan.slot<36){
            int slot=scan.slot++;
            Stack stack=before.get(slot);
            if(stack.count==0){continue;}
            if(batchCapacity!=null){
                Contents liquid=batchCapacity.contents.get(stack.item);
                if(liquid==null||!identity.equals(liquid.identity)||batchCapacity.sampleSlot(slot)<0){continue;}
            }
            stage=input?"filled-carrier-probe":"empty-carrier-capacity-probe";
            int count=stack.count;
            if(!input||ancestorBag.items.containsKey(stack.item)){
                long held=input?ancestorBag.items.get(stack.item):heldFillCarrierCount(stack.item,before);
                for(int i=0;i<slot&&held>0;i++){
                    Stack previous=before.get(i);
                    if(stack.item.equals(previous.item)){held-=previous.count;}
                }
                count-=(int)Math.min((long)count,Math.max(0L,held));
                if(count==0){continue;}
            }
            if(input&&carrierStock.drainable.containsKey(stack.item)){
                long assigned=0;
                for(SerialFluidCombination.Carrier carrier:scan.carriers){
                    if(stack.item.equals(before.get(carrier.slot).item)){assigned+=carrier.count;}
                }
                for(SerialFluidCombination.Carrier carrier:scan.oversized){
                    if(stack.item.equals(before.get(carrier.slot).item)){assigned+=carrier.count;}
                }
                count=carrierStock.usable(stack.item,count,assigned);
                if(count==0){continue;}
            }
            TaskRuntime.FluidCarrierSelection selection=probeCarrier(transfer,slot,identity,(int)Math.min(Integer.MAX_VALUE,amount),input);
            // 整件大于当前缺量时保留真实排空证据，不能把整件加入可直接投料的组合。
            if(input&&!pickup&&selection==null&&amount<Integer.MAX_VALUE&&access.exchange()!=null){
                TaskRuntime.FluidCarrierSelection unit=probeCarrier(transfer,slot,identity,Integer.MAX_VALUE,true);
                if(unit!=null&&unit.amountMb>amount&&unit.amountMb==unit.containedAmountMb&&unit.returnsContainer){
                    scan.oversized.add(new SerialFluidCombination.Carrier(slot,count,unit.amountMb,unit.amountMb,false,true));
                }
            }
            if(selection!=null&&selection.amountMb<=amount){
                WorkbenchTransaction.Stack result=input?selection.returnedCarrier:selection.filledAfter;
                // 支持分量排液不代表本次试排的返还物未知，尾量另作精确探测。
                if(input&&!selection.returnedCarrierKnown){scan.inputResultsKnown=false;}
                scan.carriers.add(new SerialFluidCombination.Carrier(slot,count,selection.amountMb,
                        input?selection.containedAmountMb:selection.initialMb,selection.partial,selection.returnsContainer,result,
                        input&&selection.returnedCarrierEmpty));
            }
            if(carrierSliceDone()){return null;}
        }
        // 运输总量不代表任一入口的可投量，真正投液时再按入口逐次核验尾量和返还空间。
        if(pickup){return scan;}
        if(!scan.planned){
            // 投料先用余量少的，收液先补已有同种液体，等量保持背包顺序。
            scan.carriers.sort(java.util.Comparator.comparingInt((SerialFluidCombination.Carrier c)->input&&!c.returnsContainer?1:0)
                    .thenComparingInt(value->input?value.contained:-value.contained));
            scan.plan=input&&!scan.inputResultsKnown?SerialFluidCombination.plan(scan.carriers,amount,emptySlots)
                    :input?SerialFluidCombination.planInputForProbe(scan.carriers,amount,before)
                    :SerialFluidCombination.planQuantities(scan.carriers,amount,before,scan.spaceRejectedPlans);
            scan.planned=true;
        }
        // 动态接口仍须按尾量实测。容量只是上限，不能替代真实的隔离试装或试排。
        while(scan.plan!=null&&scan.verifiedTails<scan.plan.size()){
            SerialFluidCombination.Use use=scan.plan.get(scan.verifiedTails++);
            int tail=use.tailAmount();
            if(tail==0||use.carrier.tailVerified(tail)){continue;}
            TaskRuntime.FluidCarrierSelection exact=probeCarrier(transfer,use.carrier.slot,identity,tail,input);
            boolean accepted=exact!=null&&exact.amountMb==tail;
            use.carrier.recordTail(tail,accepted);
            if(accepted){
                WorkbenchTransaction.Stack result=input?exact.returnedCarrier:exact.filledAfter;
                if(input&&!exact.returnedCarrierKnown){scan.inputResultsKnown=false;}
                if(result!=null){use.carrier.recordTailResult(tail,result,input&&exact.returnedCarrierEmpty);}
            }
            if(!accepted||input){
                scan.plan=input&&!scan.inputResultsKnown?SerialFluidCombination.plan(scan.carriers,amount,emptySlots)
                        :input?SerialFluidCombination.planInputForProbe(scan.carriers,amount,before)
                        :SerialFluidCombination.planQuantities(scan.carriers,amount,before,scan.spaceRejectedPlans);
                scan.verifiedTails=0;
            }
            if(carrierSliceDone()){return null;}
        }
        // 拒绝 1 mB 并不排除特定步长。按本次组合的真实尾量试排后再考虑换装。
        while(input&&scan.plan==null&&scan.stepIndex<scan.carriers.size()){
            int index=scan.stepIndex++;
            SerialFluidCombination.Carrier unit=scan.carriers.get(index);
            if(unit.partial||!unit.returnsContainer||unit.amount!=unit.contained||access.exchange()==null){continue;}
            int tail=SerialFluidCombination.exchangeTail(scan.carriers,unit,amount);
            if(tail==0){continue;}
            TaskRuntime.FluidCarrierSelection exact=probeCarrier(transfer,unit.slot,identity,tail,true);
            if(exact!=null&&exact.amountMb==tail&&exact.returnedCarrierKnown){
                SerialFluidCombination.Carrier step=new SerialFluidCombination.Carrier(unit.slot,unit.count,unit.amount,
                        unit.contained,true,true,unit.filledResult,unit.returnedCarrierEmpty);
                step.recordTail(tail,true);step.recordTailResult(tail,exact.returnedCarrier,exact.returnedCarrierEmpty);
                scan.carriers.set(index,step);scan.planned=false;scan.verifiedTails=0;
                return null;
            }
            if(carrierSliceDone()){return null;}
        }
        if(scan.plan!=null&&scan.next==null){
            if(!input){
                List<SerialFluidCombination.Use> checked=SerialFluidCombination.plan(scan.carriers,amount,before);
                if(checked==null){
                    // 尾量合法不等于整组结果放得下。只排除此数量向量，继续核其它精确尾量。
                    if(scan.spaceRejectedPlans.size()>=8){scan.plan=null;return scan;}
                    scan.spaceRejectedPlans.add(new ArrayList<>(scan.plan));
                    scan.plan=SerialFluidCombination.planQuantities(scan.carriers,amount,before,scan.spaceRejectedPlans);
                    scan.verifiedTails=0;
                    return scan.plan==null?scan:null;
                }
                boolean changed=false;
                for(SerialFluidCombination.Use use:checked){
                    int tail=use.tailAmount();
                    if(tail>0&&!use.carrier.tailVerified(tail)){changed=true;break;}
                }
                scan.plan=checked;
                if(changed){scan.verifiedTails=0;return null;}
            }
            // 精确排布可能先消耗单件，不能重新按背包槽序选回会阻塞后续的动作。
            if(input&&scan.inputResultsKnown){scan.next=scan.plan.get(0);}
            else for(SerialFluidCombination.Use use:scan.plan){
                if(input?use.canStart(emptySlots):use.canStart(before)){scan.next=use;break;}
            }
            if(scan.next==null){throw new IllegalStateException("流体容器组合没有可先执行的转移");}
        }
        return scan;
    }
    private static boolean sameBag(List<Stack> first,List<Stack> second){
        for(int slot=0;slot<36;slot++){
            if(!first.get(slot).sameValue(second.get(slot))){return false;}
        }
        return true;
    }
    private static boolean sameTanks(List<GenericFluidPort.Tank> first,List<GenericFluidPort.Tank> second){
        if(first==null||second==null||first.size()!=second.size()){return false;}
        for(int i=0;i<first.size();i++){
            GenericFluidPort.Tank a=first.get(i),b=second.get(i);
            if(a.amountMb!=b.amountMb||a.capacityMb!=b.capacityMb||!java.util.Objects.equals(a.identity,b.identity)){return false;}
        }
        return true;
    }

    private long sourceAmount(GenericFluidPort.Address address,String identity,GenericFluidPort.Observation observation){
        long amount=availableFluid(address,identity,matchingFluid(address,identity,observation));
        if(!Boolean.FALSE.equals(observation.fillDirection)||!identity.equals(observation.checkedFluidIdentity)){
            throw new IllegalStateException("取液来源的实查方向或液体身份不符");
        }
        return Boolean.TRUE.equals(observation.directionAllowed)?amount:0;
    }
    private static long matchingFluid(GenericFluidPort.Address address,String identity,GenericFluidPort.Observation observation){
        if(observation==null||!address.toData().equals(observation.address.toData())){throw new IllegalStateException("实地流体地址变化");}
        return observation.matchingAmount(identity);
    }

    private FillSearch fillSearch;
    private final class FillSearch {
        final String identity,reason;
        final long amount;
        final List<Stack> before;
        final Set<String> incompatible=new LinkedHashSet<>(),keptSlots=new LinkedHashSet<>();
        final Map<String,Long> keptItems=new LinkedHashMap<>();
        int[] order=SerialRunStock.order(storageGroups,-1);
        int group,row,target,rotation,tail,backoff=80;
        CombinationScan fallback;
        int wholeGroup=-1,wholeAmount;
        String wholeItem;
        boolean retrievingWhole;
        long retry,visit,pieces;
        List<TaskRuntime.Slot> rows;
        boolean allowed;

        FillSearch(String identity,long amount,List<Stack> before,String operation){
            this.identity=identity;this.amount=amount;this.before=new ArrayList<>(before);
            reason=operation+"：等待可装 "+amount+" mB 的空容器或同液未满容器";
            runStock.nearby(order,0,storageGroups,i->sources.get(i).get(0),false);
        }
        void nextGroup(){
            group++;rows=null;allowed=false;row=target=0;pieces=0;
        }
        long spare(TaskRuntime.Slot source){
            // 槽内专属份额先扣。全树整件原料在背包和已核仓储之间只保留一次，同一槽的其他面不能充数。
            long free=availableItems(source);
            String key=source.endpoint.stockSlotId();
            if(free<=0||keptSlots.contains(key)){return 0;}
            String item=source.item;
            long unborrowed=Math.max(0L,bagAmount(before,item)-carrierStock.borrowed.getOrDefault(item,0L));
            long held=Math.max(0L,heldCarrierCount(item)-unborrowed-keptItems.getOrDefault(item,0L));
            if(free>held){return free-held;}
            keptSlots.add(key);keptItems.merge(item,free,Math::addExact);
            return 0;
        }
    }

    private Progress obtainFillCarrier(String identity,long amount,List<Stack> before,String operation)throws Exception {
        fillSearch=new FillSearch(identity,amount,before,operation);
        invalidateSpaceReads();
        describe(null,fillSearch.reason);
        return Progress.busy(fillSearch.reason);
    }

    // 走到仓储后再核对实体、许可和试装结果。等待时只轮询背包，仓储逐个退避复核。
    private Progress serviceFillCarrier()throws Exception {
        FillSearch search=fillSearch;
        Progress waiting=Progress.busy(search.reason);
        if(pending!=null){
            Pending done=pending;
            if(!servicePending(false)){return Progress.busy("正在确认取回流体容器");}
            if(!done.obsolete){
                uncountedAmount(done,true);
                carrierStock.taken(done.itemResult);
                carrierStock.borrowed.merge(done.itemResult.item,done.itemResult.count,Math::addExact);
                if(supplyGoal==null){roundProgress.item(done.itemResult);}
            }
            fillSearch=null;invalidateSpaceReads();
            return Progress.busy("重新核对流体和背包容器");
        }
        long now=sequence.getAsLong();
        if(now<search.retry){return waiting;}
        try{
            List<Stack> actual=waitingBag(false);
            if(!sameBag(search.before,actual)&&sameWaitingSlots(search.before,actual,null)){
                boolean changedCarrier=false;
                for(int i=0;i<36;i++){
                    if(search.before.get(i).sameValue(actual.get(i))){continue;}
                    if(probeCarrier(access.fluidTransfer(),i,search.identity,(int)Math.min(Integer.MAX_VALUE,search.amount),false)!=null
                            ||probeCarrier(access.fluidTransfer(),i,search.identity,Integer.MAX_VALUE,true)!=null){
                        changedCarrier=true;break;
                    }
                }
                if(!changedCarrier){java.util.Collections.copy(search.before,actual);}
            }
            if(!sameBag(search.before,actual)){
                fillSearch=null;invalidateSpaceReads();
                return Progress.busy("背包已变化，重新核对流体容器");
            }
            if(search.group>=search.order.length){
                if(search.wholeGroup>=0&&!search.retrievingWhole){
                    // 一轮精确搜索无解，再回最小整件候选所在的仓重验权限和可取量。
                    search.retrievingWhole=true;search.order=new int[]{search.wholeGroup};search.group=0;
                    search.incompatible.clear();search.keptSlots.clear();search.keptItems.clear();
                    access.discardReads();return waiting;
                }
                if(search.fallback!=null){
                    // 已查完精确载体，再回原授权来源复核。没有新鲜读数前不得超取。
                    combinationScan=search.fallback;combinationScan.checkedStores=true;
                    sourceIndex=fluidSources.size();sourceBlockedReason=search.reason;
                    fillSearch=null;access.discardReads();return waiting;
                }
                readBag=null;access.discardReads();describe(null,search.reason);
                if(search.visit==0){
                    search.visit=now+search.backoff;
                }else if(now>=search.visit&&storageGroups>0){
                    // 每轮重查从零分配，不能累积上轮旧读数。
                    if(search.rotation==0){search.keptSlots.clear();search.keptItems.clear();}
                    search.order=new int[]{search.rotation};
                    if(storage!=null){storage.retryStorage(sources.get(search.rotation).get(0));}
                    search.rotation=(search.rotation+1)%storageGroups;
                    search.group=0;search.incompatible.clear();
                    search.backoff=Math.min(600,search.backoff*2);
                    search.visit=now+search.backoff;
                    return waiting;
                }
                search.retry=now+40;return waiting;
            }
            int group=search.order[search.group];
            if(skipped(group)){search.nextGroup();return waiting;}
            List<Endpoint> points=sources.get(group);
            if(!reachSource(group,points.get(0),"到共享仓储取流体容器")){return waiting;}
            if(search.rows==null){
                List<TaskRuntime.Slot> seen=pollSource(group,null);
                if(seen==null){return waiting;}
                search.rows=new ArrayList<>();
                for(TaskRuntime.Slot row:seen){
                    if(row.count>0&&availableItems(row)>0&&row.endpoint.inventorySlots>0
                            &&!search.incompatible.contains(row.item)){search.rows.add(row);}
                }
            }
            if(!search.allowed){
                List<TaskRuntime.Slot> allowed=pollAllowedStock(group,search.rows,null);
                if(allowed==null){return waiting;}
                search.rows=allowed;search.allowed=true;
            }
            if(search.row>=search.rows.size()){search.nextGroup();return waiting;}
            TaskRuntime.Slot row=search.rows.get(search.row);
            if(search.pieces==0){
                if(points.stream().noneMatch(point->point.toData().equals(row.endpoint.toData()))){
                    throw new IllegalStateException("流体容器来源不在已授权共享仓槽内");
                }
                long available=search.spare(row);
                if(available<=0||search.incompatible.contains(row.item)){search.row++;return waiting;}
                if(search.retrievingWhole&&!row.item.equals(search.wholeItem)){search.row++;return waiting;}
                int maximum=search.retrievingWhole?search.wholeAmount:(int)Math.min(Integer.MAX_VALUE,search.amount);
                TaskRuntime.FluidCarrierSelection candidate=access.fluidTransfer().inspectStoredFillCarrier(
                        row.endpoint,search.identity,maximum);
                if(candidate==null&&!search.retrievingWhole&&search.fallback!=null&&search.fallback.wholeCeiling>maximum){
                    TaskRuntime.FluidCarrierSelection whole=access.fluidTransfer().inspectStoredFillCarrier(
                            row.endpoint,search.identity,search.fallback.wholeCeiling);
                    if(whole!=null&&whole.initialMb==0&&whole.amountMb>maximum&&row.item.equals(whole.empty.item)
                            &&whole.amountMb<=search.fallback.wholeCeiling
                            &&(search.wholeGroup<0||whole.amountMb<search.wholeAmount)){
                        search.wholeGroup=group;search.wholeAmount=whole.amountMb;search.wholeItem=row.item;
                    }
                }
                if(candidate==null){search.incompatible.add(row.item);search.row++;return waiting;}
                if(!row.item.equals(candidate.empty.item)||candidate.amountMb>maximum
                        ||search.retrievingWhole&&(candidate.amountMb!=maximum||candidate.initialMb!=0)){
                    throw new IllegalStateException("共享仓储的流体容器已变化，请重新核对");
                }
                if(search.tail>0&&(candidate.amountMb!=search.amount
                        ||!access.exchange().acceptsExchange(row.endpoint,search.identity,candidate.amountMb,search.tail))){
                    search.incompatible.add(row.item);search.row++;return waiting;
                }
                // 半满原量已是库存，先取一件，重新盘点后才确定剩余需求。
                long needed=candidate.partial?1+(search.amount-1)/candidate.amountMb:search.amount/candidate.amountMb;
                search.pieces=search.retrievingWhole||candidate.initialMb>0?1:Math.min(available,needed);
                if(ledger!=null&&actual.stream().noneMatch(stack->itemOutputSpace(row,stack)>0)){
                    fillSearch=null;
                    return needSpace(actual,row.item,1,row.stackLimit,"取流体容器");
                }
            }
            // 只提交一条普通 TAKE。跨刻许可或回执没有完成前不能换候选。
            while(search.target<72){
                int slot=search.target%36;
                Stack target=actual.get(slot);
                if((target.count==0)==(search.target>=36)&&itemOutputSpace(row,target)>0){
                    if(takeFrom(group,row,asSlot(bag.get(slot),target),search.pieces,actual)){return waiting;}
                    if(search.pieces>1){search.pieces=1;return waiting;}
                    search.target++;return waiting;
                }
                search.target++;
            }
            search.row++;search.pieces=0;search.target=0;return waiting;
        }catch(ReadPending more){return waiting;}
        catch(BackpackChangedException|InventoryLogisticsAdapter.CandidateChangedException changed){
            if(pending!=null){throw changed;}
            retryBeforeWrite();fillSearch=null;invalidateSpaceReads();return waiting;
        }
    }

    private long heldFillCarrierCount(String item,List<Stack> before){
        long held=heldCarrierCount(item);
        long count=bagAmount(before,item);
        Long allowed=carrierStock.drainable.get(item);
        if(allowed!=null){held=Math.max(held,count-allowed);}
        // 已核验借来的额外件不替代原料，避免仓储留足整件后又在背包重复预留。
        long borrowed=carrierStock.borrowed.getOrDefault(item,0L);
        return borrowed==0?held:Math.max(heldForOthers(item),Math.min(held,count-borrowed));
    }

    private long heldForOthers(String item){
        return Math.max(reservedBag.items.getOrDefault(item,0L),ancestorBag.items.getOrDefault(item,0L));
    }

    private long heldCarrierCount(String item){
        long protectedItems=heldForOthers(item);
        long planned=carrierStock.committed.getOrDefault(item,0L);
        if(carrierReservations!=null){
            for(SerialRouteWorldPort port:carrierReservations.active){
                protectedItems=Math.max(protectedItems,port.heldForOthers(item));
                planned=Math.max(planned,port.carrierStock.committed.getOrDefault(item,0L));
            }
        }
        long remainingItems=0;
        if(recipeBatch!=null||route.recipes==null){
            boolean remaining=nodeId==null;
            for(SerialRoute.Node input:recipeBatch==null?route.nodes:recipeBatch.nodes){
                if(input.id.equals(nodeId)){remaining=true;}
                if(remaining&&input.kind==SerialRoute.Kind.ITEM_INPUT&&item.equals(input.identity)){
                    remainingItems=Math.addExact(remainingItems,input.amount);
                }
            }
        }
        return Math.addExact(protectedItems,Math.max(planned,remainingItems));
    }

    private Progress waitForSourceSpace(CombinationScan scan,List<Stack> before){
        Progress waiting=needSpace(before,null,1,1,"流体输入载体");
        space.keepCarriers.putAll(scan.keepCarriers);
        return waiting;
    }

    private Progress waitForFilledCarrier(CombinationScan scan,String operation){
        Progress waiting=needSpace(scan.bag,null,1,1,operation);
        if(!scan.spaceRejectedPlans.isEmpty()){
            SourceCarrierCapacity.keepCarriers(space.keepCarriers,scan.spaceRejectedPlans.get(0),scan.bag);
        }else{
            // 共用收货可先装一件，后续按真实余量再检查。
            space.keepCarriers.put(scan.bag.get(scan.carriers.get(0).slot).item,1L);
        }
        return waiting;
    }

    // 仅在整轮找不到可直接装液的容器后核对。动态载体的尾量仍须实际试装，分刻预算不变。
    private boolean sourceSpaceChecked(GenericFluidTransfer transfer,CombinationScan scan,long available)throws Exception {
        if(scan.blockedCarriers.isEmpty()||!scan.keepCarriers.isEmpty()){return true;}
        if(available<scan.sourceNeed){
            // 按实际试装量顺序扣减每罐和每种载体，同一物理罐不同面不累加。
            if(!scan.splitSources.add(scan.probing.address.physicalOwnerId())){return true;}
            Map<String,Long> prior=new LinkedHashMap<>(scan.splitCarriers);
            for(SerialFluidCombination.Carrier c:scan.blockedCarriers){
                String item=scan.bag.get(c.slot).item;
                long used=prior.getOrDefault(item,0L);
                prior.put(item,Math.max(0,used-c.count));
                long pieces=Math.min(c.count-used,Math.min(available,scan.sourceNeed-scan.splitAmount)/c.amount);
                if(pieces<=0){continue;}
                scan.splitCarriers.merge(item,pieces,Math::addExact);
                scan.splitAmount+=pieces*c.amount;
                available-=pieces*c.amount;
                if(scan.splitAmount==scan.sourceNeed){
                    scan.splitCarriers.forEach((id,count)->scan.keepCarriers.put(id,heldFillCarrierCount(id,scan.bag)+count));
                    break;
                }
            }
            return true;
        }
        while(true){
            List<SerialFluidCombination.Use> uses=SerialFluidCombination.planQuantities(scan.blockedCarriers,scan.sourceNeed,scan.bag);
            if(uses==null){return true;}
            boolean retry=false;
            for(SerialFluidCombination.Use use:uses){
                int tail=use.tailAmount();
                if(tail==0||use.carrier.tailVerified(tail)){continue;}
                if(carrierSliceDone()){return false;}
                TaskRuntime.FluidCarrierSelection exact=probeCarrier(transfer,use.carrier.slot,scan.identity,tail,false);
                boolean accepted=exact!=null&&exact.amountMb==tail&&exact.filledAfter!=null;
                use.carrier.recordTail(tail,accepted);
                if(!accepted){retry=true;break;}
            }
            if(retry){continue;}
            SourceCarrierCapacity.keepCarriers(scan.keepCarriers,uses,scan.bag);
            scan.keepCarriers.replaceAll((item,count)->count+heldFillCarrierCount(item,scan.bag));
            return true;
        }
    }

    // 分刻扫描时保留受阻样本。每种身份只扣一次预留量，避免把同一批容器分配给多个槽。
    private void rememberBlockedCarrier(CombinationScan scan,int slot,long held,boolean whole,
            TaskRuntime.FluidCarrierSelection selection){
        if(ledger==null||scan.pickupLimit>=0||selection.filledAfter==null||!scan.keepCarriers.isEmpty()){return;}
        Stack stack=scan.bag.get(slot);
        if(whole){scan.keepCarriers.put(stack.item,held+1);return;}
        long free=bagAmount(scan.bag,stack.item)-held;
        for(SerialFluidCombination.Carrier c:scan.blockedCarriers){
            if(stack.item.equals(scan.bag.get(c.slot).item)){free-=c.count;}
        }
        if(free>0){scan.blockedCarriers.add(new SerialFluidCombination.Carrier(slot,
                (int)Math.min(free,stack.count),selection.amountMb,selection.initialMb,
                selection.partial,true,selection.filledAfter));}
    }

    private Progress wholeSourceFallback(CombinationScan scan,List<Stack> before)throws Exception {
        // 没有任何可取量时 sourceNeed 仍是未探测标记，不能转成等待容器。
        if(scan.sourceNeed<=0){return null;}
        if(!scan.checkedStores&&storageGroups>0&&scan.wholeCeiling>scan.sourceNeed){
            if(scan.overSlot>=0){scan.wholeCeiling=Math.min(scan.wholeCeiling,scan.overAmount-1);}
            if(scan.borrowWhole>0){scan.wholeCeiling=Math.min(scan.wholeCeiling,scan.borrowWhole-1);}
            Progress waiting=obtainFillCarrier(scan.identity,scan.sourceNeed,before,"从储罐精确取液");
            fillSearch.fallback=scan;
            return waiting;
        }
        if(scan.overSlot<0&&scan.borrowWhole==0){return null;}
        if(scan.overSlot<0){return seekExchange(scan.identity,scan.borrowWhole,scan.borrowTail,before);}
        TaskConfiguration.FluidBinding source=scan.overSource;
        if(skipped(source)){invalidateSpaceReads();return Progress.busy();}
        GenericFluidPort.Observation seen=readSourceTank(source,"复核整件取液及换装余量",false);
        if(seen==null){return Progress.busy();}
        if(sourceAmount(source.address,scan.identity,seen)<scan.overAmount
                ||!access.exchange().canSplitFill(bag.get(0),exchangeReservations(before),before,scan.identity,
                scan.overSlot,scan.overAmount,scan.overTail)){
            invalidateSpaceReads();return Progress.busy("整件取液条件已变化，重新核对");
        }
        fluidMove(access.fluidTransfer(),source.address,scan.identity,scan.overAmount,scan.overSlot,
                GenericFluidTransfer.Direction.TANK_TO_CARRIER,false,source,scan,seen);
        return Progress.busy();
    }

    private Boolean prepareSourceDrain(GenericFluidTransfer transfer,TaskConfiguration.FluidBinding source,String fluid,long available,List<Stack> before,CombinationScan scan)throws Exception {
        GenericFluidPort.Address address=source.address;
        transfer.rememberFillSample(address,fluid,false);
        int emptySlots=emptySlots(before);
        if(scan.sourceNeed<0){
            long need=scan.amount;
            for(SerialFluidCombination.Carrier carrier:scan.carriers){need=Math.max(0,need-(long)carrier.count*carrier.amount);}
            if(need==0){
                // 总量够但固定容器拼不出本步时，补上已有可投组合缺少的那一段。
                List<SerialFluidCombination.Carrier> options=new ArrayList<>(scan.carriers);
                SerialFluidCombination.Carrier addition=new SerialFluidCombination.Carrier(-1,1,(int)Math.min(Integer.MAX_VALUE,scan.amount),0,true,true);
                options.add(addition);
                List<SerialFluidCombination.Use> supplemented=SerialFluidCombination.plan(options,scan.amount,emptySlots);
                need=scan.amount;
                if(supplemented!=null){for(SerialFluidCombination.Use use:supplemented){if(use.carrier==addition){need=use.total;break;}}}
            }
            scan.sourceNeed=need;
        }
        long limit=Math.min(scan.sourceNeed,available);
        scan.fillLimit=Math.max(scan.fillLimit,limit);
        long wholeLimit=source.role==Role.OUTPUT||scan.pickupLimit>=0?limit:Math.min(available,scan.amount);
        if(scan.probing!=source||outputScanBag==null||outputScanLimit!=limit||sourceWholeLimit!=wholeLimit||!sameBag(outputScanBag,before)){
            scan.probing=source;
            outputScanBag=new ArrayList<Stack>(before);outputScanLimit=limit;sourceWholeLimit=wholeLimit;outputCarrierSlot=0;
        }
        // 先逐槽寻找能承接净缺口的载体；只有第一遍无解才尝试本步用得上的固定整件。
        int ordinaryScans=wholeLimit>limit?72:36;
        boolean allowWhole=source.role==Role.SOURCE&&scan.pickupLimit<0&&available>scan.sourceNeed&&access.exchange()!=null;
        if(allowWhole){
            int maximum=(int)Math.min(Integer.MAX_VALUE,available);
            scan.wholeCeiling=Math.max(scan.wholeCeiling,maximum);
        }
        int scans=ordinaryScans+(allowWhole?36:0);
        if(outputCarrierSlot==0){
            sourceCandidateSlot=-1;sourceInitialMb=-1;
            scan.blockedCarriers.clear();scan.sourceChoices.clear();
        }
        while(outputCarrierSlot<scans){
            if(outputCarrierSlot>=36&&sourceCandidateSlot>=0){break;}
            boolean whole=outputCarrierSlot>=36;
            int slot=outputCarrierSlot++%36;
            if(before.get(slot).count==0){continue;}
            Stack stack=before.get(slot);
            long held=heldFillCarrierCount(stack.item,before);
            if(held>0&&bagAmount(before,stack.item)<=held){continue;}
            stage="empty-carrier-probe";
            if(outputCarrierSlot>ordinaryScans){
                // 仅登记后备候选。其它来源仍可精确补液，找到前不会从此罐抽走任何液体。
                TaskRuntime.FluidCarrierSelection unit=probeCarrier(transfer,slot,fluid,(int)Math.min(available,Integer.MAX_VALUE),false);
                if(unit!=null&&unit.initialMb==0&&unit.amountMb>scan.sourceNeed&&unit.amountMb<=available
                        &&(scan.overSlot<0||unit.amountMb<scan.overAmount)&&canPlaceCollectedFluid(before,slot,unit.filledAfter)){
                    int tail=(int)scan.sourceNeed;
                    if(tail>0&&access.exchange().canSplitFill(bag.get(0),exchangeReservations(before),before,fluid,slot,unit.amountMb,tail)){
                        scan.overSource=source;scan.overSlot=slot;scan.overAmount=unit.amountMb;scan.overTail=tail;
                    }else if(tail>0&&(scan.borrowWhole==0||unit.amountMb<scan.borrowWhole)){
                        scan.borrowWhole=unit.amountMb;scan.borrowTail=tail;
                    }
                }
                if(carrierSliceDone()){return null;}
                continue;
            }
            long maximum=whole?wholeLimit:limit;
            TaskRuntime.FluidCarrierSelection selection=probeCarrier(transfer,slot,fluid,(int)Math.min(Integer.MAX_VALUE,maximum),false);
            // 储罐取液可直接并入相同的满载结果堆。未知结果不得借用这个位置。
            if(selection!=null&&selection.amountMb<=maximum&&(selection.partial||scan.acceptsWhole(selection.amountMb))){
                long left=scan.amount-selection.amountMb;
                if(!whole||!selection.partial&&selection.amountMb>limit&&(left==0||SerialFluidCombination.plan(scan.carriers,left,emptySlots)!=null)){
                    if(!canPlaceCollectedFluid(before,slot,selection.filledAfter)){
                        rememberBlockedCarrier(scan,slot,held,whole,selection);
                    }else if(whole){
                        fluidMove(transfer,address,fluid,selection.amountMb,slot,GenericFluidTransfer.Direction.TANK_TO_CARRIER,false,source);
                        outputCarrierSlot=0;
                        return true;
                    }else{
                        long free=bagAmount(before,stack.item)-held;
                        for(SerialFluidCombination.Carrier prior:scan.sourceChoices){
                            if(stack.item.equals(before.get(prior.slot).item)){free-=prior.count;}
                        }
                        if(free>0){
                            scan.sourceChoices.add(new SerialFluidCombination.Carrier(slot,(int)Math.min(stack.count,free),
                                    selection.amountMb,selection.initialMb,selection.partial,true,selection.filledAfter));
                            if(selection.initialMb>sourceInitialMb){
                                sourceCandidateSlot=slot;sourceCandidateAmount=selection.amountMb;sourceInitialMb=selection.initialMb;
                            }
                        }
                    }
                }
            }
            if(carrierSliceDone()){return null;}
        }
        if(sourceCandidateSlot<0&&!sourceSpaceChecked(transfer,scan,available)){return null;}
        if(sourceCandidateSlot>=0&&scan.sourceChoices.size()>1&&sourceCandidateAmount<limit){
            scan.sourceChoices.sort(java.util.Comparator.comparingInt(c->-c.contained));
            List<SerialFluidCombination.Use> exact=SerialFluidCombination.plan(scan.sourceChoices,limit,4096);
            if(exact!=null){
                SerialFluidCombination.Use first=exact.get(0);
                if(first.firstAmount()==first.carrier.amount){
                    sourceCandidateSlot=first.carrier.slot;sourceCandidateAmount=first.firstAmount();
                }
            }
        }
        outputCarrierSlot=0;
        if(sourceCandidateSlot>=0){
            fluidMove(transfer,address,fluid,sourceCandidateAmount,sourceCandidateSlot,GenericFluidTransfer.Direction.TANK_TO_CARRIER,false,source);
            return true;
        }
        return false;
    }
    private TaskRuntime.FluidCarrierSelection probeCarrier(GenericFluidTransfer transfer,int slot,String identity,
            int maximum,boolean filled)throws Exception {
        if(carrierProbes++==0){carrierProbeStarted=System.nanoTime();}
        if(outputTiming!=null){outputTiming.probes++;}
        int sample=batchCapacity!=null&&filled?batchCapacity.sampleSlot(slot):slot;
        return access.probeCarrier(transfer,bag.get(sample),identity,maximum,filled);
    }
    private boolean carrierSliceDone(){
        return carrierProbes>0&&(carrierProbes>=access.carrierProbesPerStep()||System.nanoTime()-carrierProbeStarted>=2000000L);
    }

    private void fluidMove(GenericFluidTransfer transfer,GenericFluidPort.Address address,String identity,int amount,int slot,boolean fill,boolean counts)throws Exception {
        GenericFluidTransfer.Direction direction=fill?GenericFluidTransfer.Direction.CARRIER_TO_TANK:GenericFluidTransfer.Direction.TANK_TO_CARRIER;
        fluidMove(transfer,address,identity,amount,slot,direction,counts);
    }
    private void fluidMove(GenericFluidTransfer transfer,GenericFluidPort.Address address,String identity,int amount,int slot,
            GenericFluidTransfer.Direction direction,boolean counts)throws Exception {
        fluidMove(transfer,address,identity,amount,slot,direction,counts,null);
    }
    private void fluidMove(GenericFluidTransfer transfer,GenericFluidPort.Address address,String identity,int amount,int slot,
            GenericFluidTransfer.Direction direction,boolean counts,TaskConfiguration.FluidBinding source)throws Exception {
        fluidMove(transfer,address,identity,amount,slot,direction,counts,source,null,null);
    }
    private void fluidMove(GenericFluidTransfer transfer,GenericFluidPort.Address address,String identity,int amount,int slot,
            GenericFluidTransfer.Direction direction,boolean counts,TaskConfiguration.FluidBinding source,
            CombinationScan over,GenericFluidPort.Observation seen)throws Exception {
        stage="fluid-prepare";
        List<Stack> planned=readBag;
        List<Integer> reservations=over==null?noReservation:exchangeReservations(over.bag);
        DisplacedInput displaced=direction.inputCleanup()?takingDisplaced:null;
        long expected=displaced==null?0:(recipeStock==null?countedStock:recipeStock.counted).getOrDefault(displaced.key,0L);
        String action=UUID.randomUUID().toString();long observed=sequence.getAsLong();
        Endpoint station=fluidPosition(address);
        fluidPreparation=new Mutation(){
            public Endpoint station(){return station;}
            private GenericFluidTransfer.Request request;
            public Map<String,Object> request(){return request.toData();}
            public Map<String,Object> execute()throws Exception{
                // 已交给流体端独立双读。旧检索失效时先排除换槽，再由新请求核实全部相关槽。
                try{access.requireBackpackCurrent();}
                catch(BackpackChangedException changed){
                    if(planned==null||!planned.get(slot).sameValue(access.freshBackpack(bag).get(slot))){throw changed;}
                    access.discardGoalRead();
                }
                long preparationStarted=System.nanoTime();
                if(outputTiming!=null){outputTiming.preparePolls++;}
                try{request=transfer.pollPrepare(taskId,snapshotId,action,episode,1,revision,observed,0,address,direction,slot,identity,amount,reservations);}
                catch(ReflectiveOperationException failure){
                    if(storage==null||source==null||source.role!=Role.SOURCE||pending!=null
                            ||!StorageUnavailable.reading(failure)){throw failure;}
                    fluidPreparation=null;
                    unverified(null,source,failure.getMessage());
                    return null;
                }finally{if(outputTiming!=null){outputTiming.prepareNanos+=System.nanoTime()-preparationStarted;}}
                if(request==null){return null;}
                final GenericFluidTransfer.Request prepared=request;
                if(planned!=null&&!compatibleFluidPlan(prepared,planned)){throw new BackpackChangedException();}
                if(over!=null&&(!compatibleFluidPlan(prepared,over.bag)||!sameTanks(seen.tanks,prepared.tanksBefore)
                        ||!reservations.equals(exchangeReservations(prepared.backpackBefore))
                        ||sourceAmount(address,identity,seen)<amount||!access.exchange().canSplitFill(bag.get(0),
                        reservations,prepared.backpackBefore,identity,slot,amount,over.overTail))){
                    transfer.discardRead();invalidateSpaceReads();return prepared.toData();
                }
                if(direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK&&!batchFeedStarted&&retainedAmounts.containsKey(nodeId)){
                    GenericFluidPort.Tank actual=retainedTankIndex<0||retainedTankIndex>=prepared.tanksBefore.size()
                            ?null:prepared.tanksBefore.get(retainedTankIndex);
                    if(actual==null||!identity.equals(actual.identity)||actual.amountMb!=retainedAmounts.get(nodeId)){
                        throw new IllegalStateException("补液准备期间输入罐现货已变化，未发送新投料");
                    }
                }
                // 分帧准备可能重新取得一份较少的实物。写前仍须留足其它分支的原槽预留量。
                if(displaced!=null){
                    GenericFluidPort.Tank actual=prepared.tanksBefore.get(0);
                    if(displaced.separate!=(prepared.tanksBefore.size()>1)||!identity.equals(actual.identity)
                            ||actual.capacityMb!=displaced.tank.capacityMb
                            ||availableFluid(displaced.key,identity,actual.amountMb)!=expected||expected<amount){
                        throw new IllegalStateException("待取回的输入罐余量已变化，未提交抽液请求");
                    }
                }
                if(fluidBatch!=null&&(!compatibleFluidPlan(prepared,fluidBatch.expectedBag)
                        ||!sameTanks(fluidBatch.expectedTanks,prepared.tanksBefore))){
                    // 准备尚未写前登记，此时现场偏离整批预期，应先重算剩余组合。
                    reportBatchInvalidation("prepared-facts");fluidBatch=null;combinationScan=null;transfer.discardRead();access.discardReads();
                    return prepared.toData();
                }
                begin(new Mutation(){
                    public Endpoint station(){return station;}
                    public Map<String,Object> request(){return prepared.toData();}
                    public Map<String,Object> execute()throws Exception{
                        stage="fluid-execute";
                        access.fluidTransfer();
                        access.requireStationMutation(fluidPosition(address));
                        boolean feed=counts&&direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK;
                        // 独立注液仓只核当前端口。物品输入槽在实际投料时到站核验。
                        GenericFluidTransfer.Result result;
                        long executionStarted=System.nanoTime();
                        try{result=transfer.execute(prepared,exact->{
                                access.fluidTransfer();
                                access.requireStationMutation(fluidPosition(address));
                                if(guard!=null){guard.checkFluidPort(address);}
                                if(!prepared.toData().equals(exact)){throw new IllegalStateException("流体动作与已落盘请求不符");}
                            },feed&&catalysts.containsKey(nodeId)?SerialRouteWorldPort.this::requireCatalystBeforeFeed:null);
                        }catch(CatalystFeedRejected rejected){
                            return rejectCatalystFeed(rejected);
                        }catch(GenericFluidTransfer.CandidateChangedException changed){
                            return notApplied(prepared.toData(),changed);
                        }finally{if(outputTiming!=null){outputTiming.executeNanos+=System.nanoTime()-executionStarted;}}
                        pending.fluidResult=result;
                        if(result.confirmed&&result.actualMb!=amount){throw new IllegalStateException("流体回执数量与请求不符，请核对现场");}
                        if(outputTiming!=null&&result.confirmed){outputTiming.actions++;}
                        return result.evidence;
                    }
                },amount,counts);
                return prepared.toData();
            }
        };
        prepareFluidMove();
    }
    private boolean compatibleFluidPlan(GenericFluidTransfer.Request request,List<Stack> earlier){
        if(sameBag(earlier,request.backpackBefore)){return true;}
        if(!request.compatibleBackpack(earlier)){return false;}
        for(int i=0;i<36;i++){
            Stack prior=earlier.get(i);
            if(!prior.sameValue(request.backpackBefore.get(i))&&carrierStock.contents.containsKey(prior.item)){return false;}
        }
        if(fluidBatch!=null){
            for(BatchMove move:fluidBatch.moves){
                if(!earlier.get(move.slot).sameValue(request.backpackBefore.get(move.slot))){return false;}
            }
        }
        return true;
    }
    private Progress prepareFluidMove()throws Exception {
        stage="fluid-prepare";
        if(!resumeStation(fluidPreparation)){return Progress.busy(action);}
        if(fluidPreparation.execute()!=null){fluidPreparation=null;}
        return Progress.busy();
    }
    private void confirmFluidBatch(Pending finished){
        if(fluidBatch==null){return;}
        GenericFluidTransfer.Result result=finished.fluidResult;
        BatchMove move=fluidBatch.moves.peekFirst();
        if(result==null||move==null||result.request.direction!=GenericFluidTransfer.Direction.TANK_TO_CARRIER
                ||result.request.sourceSlot!=move.slot||result.actualMb!=move.amount){fluidBatch=null;return;}
        fluidBatch.moves.removeFirst();fluidBatch.remaining-=result.actualMb;
        fluidBatch.expectedBag=new ArrayList<>(result.backpackAfter);
        fluidBatch.expectedTanks=new ArrayList<>(result.tanksAfter);
        if(fluidBatch.moves.isEmpty()){fluidBatch=null;}
    }
    private void reportOutputTiming(){
        if(outputTiming==null){return;}
        OutputTiming timing=outputTiming;
        LOG.info("event=fluid_output_batch_complete task="+taskId+" node="+nodeId+" mode="+(reuseFluidBatch?"reuse":"baseline")
                +" amountMb="+timing.amount+" elapsedNs="+(System.nanoTime()-timing.started)+" steps="+timing.steps
                +" probes="+timing.probes+" reuses="+timing.reuses+" actions="+timing.actions
                +" prepareNs="+timing.prepareNanos+" executeNs="+timing.executeNanos+" journalWaitNs="+timing.writeWaitNanos
                +" preparePolls="+timing.preparePolls+" backpackWaits="+timing.backpackWaits+" fluidWaits="+timing.fluidWaits
                +" batchInvalidations="+timing.batchInvalidations);
        outputTiming=null;
    }
    private void reportBatchInvalidation(String reason){
        if(outputTiming==null||fluidBatch==null){return;}
        outputTiming.batchInvalidations++;
        LOG.info("event=fluid_batch_replanned task="+taskId+" node="+nodeId+" reason="+reason);
    }

    @Override public Progress finishRound()throws Exception {
        requireActive();
        describe(null,"确认本批收货");
        if(pending!=null){if(!servicePending(false)){return Progress.busy();}return Progress.busy();}
        if(recipeBatch!=null){
            // 物理位置只用于端口权限与清理。输入仓和输出仓之间的关系由本次实际配方批次确定。
            for(SerialRoute.Node step:recipeBatch.nodes){
                if((step.kind.collection()||step.kind==SerialRoute.Kind.ITEM_OUTPUT||step.kind==SerialRoute.Kind.FLUID_OUTPUT)
                        &&!confirmedBatchOutputs.contains(step.id)){
                    return Progress.blocked("本批产物尚未完成实物收货确认");
                }
            }
            if(recipeBatch.chanceCollectionId!=null&&chanceCollected<recipeBatch.guaranteedPrimaryItems){
                return Progress.blocked("本批保底产物尚未收齐");
            }
        }
        if(heldChanceStation!=null){
            if(recipeBatch==null||lastChanceReceipt==null){
                return Progress.blocked("本批产物尚未完成实物收货确认");
            }
            if(chanceClearFile==null){
                chanceClearFile=access.journal(journal(null,lastChanceReceipt,null));
                return Progress.busy("正在落盘本批产物收货结果");
            }
            if(!chanceClearFile.isDone()){return Progress.busy("正在落盘本批产物收货结果");}
            chanceClearFile.get();chanceClearFile=null;heldChanceStation=null;lastChanceReceipt=null;
        }
        if(route.recipes==null){
            // 旧的自由路线没有配方分组，不能拿其他步骤的收货放行本机。
            for(String id:cleanedGroups){
                SerialInputCleanupPlan.Group group=cleanupGroups.get(id);
                if(group.completedBy==null){unclearedPriorRound.add(group.machineKey);}
            }
        }
        if(route.recipes!=null&&recipeBatch!=null){
            long rest=recipeRuns.get(recipeBatch.recipeNodeId)-recipeBatch.runs;
            for(SerialRoute.Node input:recipeBatch.nodes){
                if(input.kind!=SerialRoute.Kind.ITEM_INPUT||slotCandidate(recipeBatch.recipeNodeId,input.id)==null){continue;}
                confirmedSlotInputRuns.computeIfAbsent(input.id,ignored->new LinkedHashMap<>())
                        .merge(input.identity,recipeBatch.runs,Math::addExact);
            }
            debitConfirmedMachineInputs(recipeBatch);
            if(incidentalRound){
                incidentalRunsLeft.compute(recipeBatch.recipeNodeId,(id,left)->Math.max(0,left-recipeBatch.runs));
            }
            if(!surplusCollected&&recipeBatch.chanceCollectionId!=null){
                long outstanding=recipeOutputDemand.get(recipeBatch.recipeNodeId)-chanceCollected;
                if(rest>0){recipeOutputDemand.put(recipeBatch.recipeNodeId,outstanding);}
                else{recipeOutputDemand.remove(recipeBatch.recipeNodeId);}
            }
            if(!recipeRuns.isEmpty()){
                if(rest==0){recipeRuns.remove(recipeBatch.recipeNodeId);}else{recipeRuns.put(recipeBatch.recipeNodeId,rest);}
            }
            // 只有本批所有收货均完成并且回执已落盘，才接续确定的下一段。绝不把预计返还加到库存。
            if(loans.isEmpty()){advancePlan();}
            confirmedRecipeCrafts.remove(recipeBatch.recipeNodeId);brokenToolCells.remove(recipeBatch.recipeNodeId);
            roundDone=true;forkReplan=surplusCollected;outputWaiting=false;
            if(checkpoint!=null){checkpoint.finishBatch();}
            if(guard!=null){guard.clear();}
            monitor.batch(recipeBatch.runs,loans.isEmpty()&&parentRecipe<0&&(!oneBatch||forkId<0));
            recipeBatch=null;alternativeBatchStation=null;fluidCatalystBatchStation=null;recipeBatchNodes.clear();
            access.discardReads();
        }
        retainedByNode.clear();retainedAmounts.clear();retainedTankIndex=-1;
        nodeId=null;cleanedGroups.clear();inputCleanup=null;confirmedBatchOutputs.clear();
        checkCompletedRound=true;
        if(supplyGoal!=null){access.discardReads();}
        return Progress.done();
    }

    private void debitConfirmedMachineInputs(SerialRecipePlan.Batch batch){
        for(SerialRoute.Node input:batch.nodes){
            long credit=inputCredit(input);
            if(credit>0){inputFluidCredits.compute(input.id,(id,left)->left==credit?null:left-credit);}
        }
        debitBudget(machineItemBudgets.get(batch.recipeNodeId),batch.machineItemUse);
        debitBudget(machineFluidBudgets.get(batch.recipeNodeId),batch.machineFluidUse);
    }
    private static void debitBudget(Map<String,Map<String,Long>> recipe,Map<String,Map<String,Long>> usage){
        usage.forEach((binding,actualItems)->{
            Map<String,Long> remaining=recipe.get(binding);
            actualItems.forEach((actual,used)->{
                long left=Math.subtractExact(remaining.getOrDefault(actual,0L),used);
                if(left<0){throw new IllegalStateException("已确认的机器实际投料超出本轮库存分配");}
                if(left==0){remaining.remove(actual);}else{remaining.put(actual,left);}
            });
        });
    }

    boolean missingBagCurrent()throws Exception {
        try{access.requireBackpackCurrent();return true;}
        catch(BackpackChangedException changed){return false;}
    }

    void refreshMissingInput(){
        if(pending!=null||fluidPreparation!=null||itemPreparation!=null||mergeNeeded){
            throw new IllegalStateException("待确认的搬运尚未结束，不能切换补料");
        }
        // 剩余投料量留在运行器；补料可能改变背包和附近实物，重新取证。
        fillSearch=null;shortageCarried=null;whileMissing=null;parentLoans.clear();
        access.discardReads();
        roundProgress.interrupt();
        nodeId=null;readBag=null;inputMergedBag=null;
        resetSourceObservation();
        readSlots.clear();readFluids.clear();
        if(route.recipes!=null&&recipeMissing!=null){recipeRuns.clear();recipeOutputDemand.clear();recipeItemBudgets.clear();machineItemBudgets.clear();machineFluidBudgets.clear();confirmedRecipeCrafts.clear();brokenToolCells.clear();confirmedSlotInputRuns.clear();recipeBatchNodes.clear();recipeBatch=null;alternativeBatchStation=null;fluidCatalystBatchStation=null;recipeMissing=null;recipeStock=null;}
    }

    boolean hasUnfinishedInput(String machine){
        int current=routePositions.getOrDefault(nodeId,-1);
        for(Map.Entry<String,SerialInputCleanupPlan.Group> entry:cleanupGroups.entrySet()){
            SerialInputCleanupPlan.Group group=entry.getValue();
            if(group.machineKey.equals(machine)&&(unclearedPriorRound.contains(machine)
                    ||cleanedGroups.contains(entry.getKey())&&(route.recipes!=null||group.completedBy==null
                    ||routePositions.get(group.completedBy)>=current))){return true;}
        }
        return false;
    }

    /** 终止只丢弃本轮执行引用；已提交文件可完成，绝不回放旧实物动作。 */
    void discard(){
        if(forkId>=0&&supplyParent!=null){supplyParent.loans.remove(forkId,this);}
        if(carrierReservations!=null){carrierReservations.active.remove(this);}
        timing.finish("CANCELLED");
        fillSearch=null;discarded=true;
        if(guard!=null){guard.clear();}
        walkingTo=null;
        resetSourceObservation();
        access.discardReads();
        readBag=null;readSlots.clear();readFluids.clear();itemPreparation=null;fluidPreparation=null;
        if(circuitAdapter!=null){circuitAdapter.discard();circuitAdapter=null;}
        goalReadWaiting=false;goalBag=null;goalReadRetries=0;goalRetrySequence=Long.MIN_VALUE;
        if(pending!=null&&pending.startsChanceBatch&&!pending.dispatched){
            // 请求已排队落盘，后续回执也走同一队列。仅撤销从未进入实物接口的首笔投料。
            Map<String,Object> receipt=notApplied(pending.mutation.request(),"本轮在派发首笔投料前停止");
            try{access.journal(journal(null,receipt,null));}
            catch(Exception error){LOG.warn("event=serial_chance_cancel_record reason="+error.getMessage());}
        }
        pending=null;collectionState=null;
        nodeId=null;
        sourceIndex=0;outputCarrierSlot=0;combinationScan=null;fluidBatch=null;outputTiming=null;outputScanBag=null;outputRemaining=-1;movedOutput=false;
        mergeNeeded=false;inputAfterMerge=0;
    }
    private void requireLive(){
        if(discarded){throw new IllegalStateException("本轮已终止，请重新开始任务");}
    }
    private void requireActive(){
        requireLive();
        if(preflight!=null){throw new IllegalStateException("链式盘点尚未结束，不能执行生产");}
    }

    // 文件确认及原生分片之间玩家可能已离开。保留原请求和适配器，既不重新准备，也不重放已确认的结果。
    private boolean resumeStation(Mutation mutation)throws Exception {
        Endpoint station=mutation.station();
        if(station==null){return true;}
        if(walkingTo!=null){
            if(!walkingTo.physicalInventoryId().equals(station.physicalInventoryId())){
                throw new IllegalStateException("在途动作与导航站点不一致");
            }
            return finishWalk();
        }
        return reach(station,action);
    }

    boolean servicePending(boolean stopping)throws Exception {
        if(discarded||pending==null){return true;}
        if(pending.failed){throw new IllegalStateException("动作效果待核对，禁止重新派发");}
        if(pending.chanceMarker!=null){
            if(!pending.chanceMarker.isDone()){return false;}
            pending.chanceMarker.get();pending.chanceMarker=null;
        }
        if(pending.checkpointAfterMarker!=null){
            if(stopping){return false;}
            checkpoint.save(pending.checkpointAfterMarker);
            pending.checkpointAfterMarker=null;
        }
        CatalystLedger.Snapshot saved=null;
        if(checkpoint==null||pending.preflight){
            if(!pending.file.isDone()){return false;}
            pending.file.get();
        }else{
            saved=checkpoint.poll();
            if(saved==null){return false;}
            if(pending.applied?saved.pending!=null:!CatalystLedger.sameRequest(saved.pending,pending.mutation.request())){
                throw new IllegalStateException("当前动作与持久催化剂检查点不一致");
            }
        }
        if(!pending.fileWaitRecorded){
            if(outputTiming!=null){outputTiming.writeWaitNanos+=System.nanoTime()-pending.started;}
            pending.fileWaitRecorded=true;
        }
        if(pending.applied){
            if(pending.chanceCancellation!=null){
                pending.chanceMarker=access.journal(pending.chanceCancellation);
                pending.chanceCancellation=null;
                return false;
            }
            if(pending.fluidResult!=null&&!pending.fluidResult.confirmed){
                throw new IllegalStateException("流体结果待核对，已保留写前记录："+pending.fluidResult.evidence.get("reason"));
            }
            if(pending.feed){
                feedStatus.awaiting.remove(pending);
                if(!pending.obsolete){batchFeedConfirmed=true;feedStatus.confirmed=true;if(guard!=null){guard.confirmedFeed();}}
            }
            if(!pending.obsolete){
                if(pending.exchangeAfter!=null){
                    if(ledger!=null){ledger.confirmed(pending.bagBefore,pending.exchangeAfter);}
                    Set<String> checked=new LinkedHashSet<>();
                    for(Stack stack:pending.bagBefore){
                        if(stack.count==0||!checked.add(stack.item)){continue;}
                        long spent=bagAmount(pending.bagBefore,stack.item)-bagAmount(pending.exchangeAfter,stack.item);
                        if(spent>0){
                            carrierStock.useCarrier(stack.item,spent);
                            carrierStock.drainable.computeIfPresent(stack.item,(key,left)->Math.max(0L,left-spent));
                        }
                    }
                }
                if(ledger!=null){
                    if(pending.itemResult!=null){ledger.confirmed(pending.itemResult,pending.bagBefore);}
                    if(pending.fluidResult!=null){ledger.confirmed(pending.fluidResult.operationBefore,pending.fluidResult.backpackAfter);}
                    if(pending.craft){ledger.crafted(pending.bagBefore,pending.craftedBag,pending.craftedOutput,pending.craftedAmount);}
                }
                if(pending.itemResult!=null){
                    TransferIntent item=pending.itemResult;
                    if(item.kind==TaskSession.Kind.FEED){carrierStock.consume(item.item,item.count);}
                    else if(item.source.playerUuid!=null){carrierStock.useCarrier(item.item,item.count);}
                }
                if(pending.fluidResult!=null){
                    GenericFluidTransfer.Request request=pending.fluidResult.request;
                    carrierStock.useCarrier(request.backpackBefore.get(request.sourceSlot).item,1);
                }
                runStock.confirmed(pending.itemResult,pending.fluidResult);
                if(pending.outputCleanup){confirmOutputCleanup(pending.itemResult);}
                confirmCarrierChanges(pending);
            }
            timing.receipt(pending.obsolete);
            Pending settled=pending;pending=null;
            // 确认未执行的回执落盘后才允许重新规划。新动作只在有真实进展或换节点后重置预算。
            if(!settled.obsolete){preWriteChanges=0;}
            else if(settled.notAppliedFailure==null&&!settled.storageRejected){retryBeforeWrite();}
            return true;
        }
        if(stopping){
            // 分片电路可能已设置、尚在读回；取消只保留原写前记录，不能伪造空回执。
            return false;
        }
        if(!resumeStation(pending.mutation)){return false;}
        // 只有文件线程确认写前记录成功后才派发；暂停前尚未派发的动作在此取消。
        Map<String,Object> receipt=null;
        if(!stopping){
            pending.failed=true;
            if(pending.automaticClear!=null){guard.beforeClear(pending.automaticClear);}
            else if(guard!=null){
                // 清输出也可能启动机器。写前记录等待期间若绑定输入重新出现旧料，不得再放空输出槽。
                boolean releaseOutput=pending.outputCleanup&&recipeBatch!=null&&batchInputs>0&&!batchFeedStarted;
                guard.beforeWrite(pending.feed||pending.circuit||releaseOutput);
            }
            pending.dispatched=true;
            if(pending.feed){feedStatus.awaiting.add(pending);}
            receipt=pending.mutation.execute();
            pending.failed=false;
            // 电路读取分片只保留原在途请求；原生setter由协调器保证最多一次。
            if(receipt==null){return false;}
        }
        // 原生填排后的异常仍属未知；把原请求连同回读证据一起保存，不能释放许可或记作进度。
        Map<String,Object> uncertain=pending.fluidResult!=null&&!pending.fluidResult.confirmed?pending.mutation.request():null;
        boolean cancelChance=pending.startsChanceBatch&&pending.obsolete;
        Endpoint station=cancelChance?null:heldChanceStation;
        pending.failed=true;
        if(checkpoint==null||pending.preflight){pending.file=access.journal(journal(uncertain,receipt,station));}
        else{
            checkpoint.save(settleCheckpoint(saved,pending,receipt));
            if(cancelChance){pending.chanceCancellation=journal(null,receipt,null);}
        }
        if(cancelChance){heldChanceStation=null;}
        if(heldChanceStation!=null&&pending.counts&&(pending.itemResult!=null&&pending.itemResult.kind==TaskSession.Kind.COLLECT
                ||(alternativeBatchStation!=null||fluidCatalystBatchStation!=null)&&pending.fluidResult!=null&&pending.fluidResult.confirmed
                &&pending.fluidResult.request.direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER)){
            lastChanceReceipt=receipt;
        }
        pending.applied=true;
        pending.failed=false;
        pending.started=System.nanoTime();
        pending.fileWaitRecorded=false;
        return false;
    }

    boolean hasPending(){return pending!=null;}

    private void begin(Mutation mutation,long amount,boolean counts)throws Exception {
        Pending next=new Pending(mutation,amount,counts);
        Map<String,Object> request=mutation.request();
        next.deposit="DEPOSIT".equals(request.get("kind"));
        // 腾位用本执行端独立的物流写前文件，不改变催化剂节点、待偿债务或收货进度。
        next.gridReturn="RETURN_CRAFTING_GRID".equals(request.get("kind"));
        next.preflight=next.deposit||next.gridReturn||route.recipes!=null&&nodeId==null;
        if(counts&&collectionState!=null&&collectionState.nodeId.equals(nodeId)){next.collectionResource=collectionState.activeResource;}
        timing.transfer(request.get("kind"),request.get("direction"),counts);
        boolean feed="FEED".equals(request.get("kind"));
        boolean fluidFeed=GenericFluidTransfer.Direction.CARRIER_TO_TANK.name().equals(request.get("direction"));
        next.feed=counts&&(feed||fluidFeed);
        boolean chanceFeed=recipeBatch!=null&&recipeBatch.chanceCollectionId!=null&&next.feed;
        Endpoint heldStation=chanceFeed?chanceOutputEndpoints().get(0):alternativeBatchStation!=null?alternativeBatchStation:fluidCatalystBatchStation;
        next.startsChanceBatch=heldChanceStation==null&&heldStation!=null&&counts&&(feed||fluidFeed);
        if(next.startsChanceBatch){heldChanceStation=heldStation;}
        if(checkpoint==null||next.preflight){next.file=access.journal(journal(request,null));}
        else{
            CatalystLedger.Snapshot saved=checkpoint.poll();
            if(saved==null||saved.nextNode<0||saved.nextNode>=route.nodes.size()
                    ||!route.nodes.get(saved.nextNode).id.equals(nodeId)){
                throw new IllegalStateException("实物操作没有同一节点的持久进度");
            }
            CatalystLedger.Snapshot draft=saved.withPending(request);
            // 两份记录共用一个有界文件队列，等首份确认后再提交下一份。
            if(next.startsChanceBatch){
                next.chanceMarker=access.journal(journal(request,null));
                next.checkpointAfterMarker=draft;
            }else{
                checkpoint.save(draft);
            }
        }
        pending=next;
    }

    private long uncountedAmount(Pending transfer,boolean commit){
        if(countedStock.isEmpty()&&transfer.countedOutput<=0){return transfer.amount;}
        String key;
        String view=null;
        if(transfer.itemResult!=null&&(transfer.itemResult.kind==TaskSession.Kind.COLLECT||transfer.itemResult.kind==TaskSession.Kind.TAKE)){
            key=transfer.itemResult.source.stockSlotId()+"|item|"+transfer.itemResult.item;
        }else if(transfer.fluidResult!=null&&transfer.fluidResult.request.direction.inputCleanup()){
            GenericFluidTransfer.Request fluid=transfer.fluidResult.request;
            key=ChainStock.inputKey(fluid.address,fluid.fluidIdentity,fluid.tanksBefore.size()>1);
        }else if(transfer.fluidResult!=null&&transfer.fluidResult.request.direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER){
            GenericFluidTransfer.Request fluid=transfer.fluidResult.request;
            key=fluid.address.physicalOwnerId()+"|fluid|"+fluid.fluidIdentity;
            view=key+"|side|"+fluid.address.side;
        }else{return transfer.amount;}
        return uncountedAmount(key,view,transfer.amount,commit?transfer:null);
    }

    private long uncountedAmount(String key,String view,long amount,Pending confirmed){
        long prior=countedStock.getOrDefault(key,0L);
        long visible=view==null?prior:countedStock.getOrDefault(view,prior);
        long used=Math.min(Math.min(prior,visible),amount);
        if(confirmed!=null&&confirmed.countedOutput>=0&&confirmed.countedOutput!=used){
            throw new IllegalStateException("收货确认期间已盘点库存发生变化");
        }
        if(confirmed!=null&&used>0){
            countedStock.put(key,prior-used);
            if(view!=null){countedStock.put(view,visible-used);}
        }
        return amount-used;
    }

    private CatalystLedger.Snapshot settleCheckpoint(CatalystLedger.Snapshot saved,Pending finishing,Map<String,Object> receipt){
        CatalystLedger.Snapshot confirmed=saved.confirmed(finishing.mutation.request());
        if(finishing.obsolete||finishing.circuit||finishing.merge||finishing.exchangeAfter!=null){return confirmed;}
        SerialRoute.Node node=plannedNode(route.nodes.get(saved.nextNode));
        if(finishing.craft){
            WorkbenchTransaction.Receipt crafted=WorkbenchTransaction.Receipt.fromSerialData(receipt);
            if(!CatalystLedger.sameRequest(saved.pending,crafted.intent.toData())){throw new IllegalStateException("工作台回执与本轮原请求不同");}
            return finishing.countsBoundCraft?confirmed.withProgress(saved.nextNode,Math.subtractExact(saved.remaining,1),saved.rounds):confirmed;
        }
        if(finishing.fluidResult!=null){
            GenericFluidTransfer.Result fluid=finishing.fluidResult;
            if(!fluid.confirmed||fluid.actualMb!=finishing.amount||!CatalystLedger.sameRequest(saved.pending,fluid.request.toData())){
                throw new IllegalStateException("本轮流体动作结果待核对，保留原请求");
            }
            if(!finishing.counts){return confirmed;}
            if(node.kind==SerialRoute.Kind.FLUID_INPUT&&fluid.request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK){
                return confirmed.withProgress(saved.nextNode,Math.subtractExact(saved.remaining,fluid.actualMb),saved.rounds);
            }
            if(fluid.request.direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER){
                return checkpointOutput(confirmed,node,fluid.request.fluidIdentity,finishing);
            }
            throw new IllegalStateException("流体回执与催化剂路线节点类型不匹配");
        }
        TransferIntent observed=TransferReceipt.fromData(receipt).intent;
        if(finishing.itemResult==null||!CatalystLedger.sameRequest(saved.pending,observed.toData())
                ||observed.count!=finishing.amount){
            throw new IllegalStateException("催化剂路线的物品回执未确认");
        }
        if(!finishing.counts){return confirmed;}
        if(node.kind==SerialRoute.Kind.ITEM_INPUT&&observed.kind==TaskSession.Kind.FEED){
            return confirmed.withProgress(saved.nextNode,Math.subtractExact(saved.remaining,observed.count),saved.rounds);
        }
        if(observed.kind==TaskSession.Kind.COLLECT){
            return checkpointOutput(confirmed,node,observed.item,finishing);
        }
        throw new IllegalStateException("物品回执与催化剂路线节点类型不匹配");
    }
    private CatalystLedger.Snapshot checkpointOutput(CatalystLedger.Snapshot confirmed,SerialRoute.Node node,
            String identity,Pending transfer){
        long counted=transfer.amount-uncountedAmount(transfer,false);
        transfer.countedOutput=counted;
        if(node.collection!=null){
            int index=transfer.collectionResource;
            if(index<0||!node.collection.resources.get(index).identity.equals(identity)){
                throw new IllegalStateException("候选收货回执身份与活动节点不匹配");
            }
            return confirmed.withOutputReceipt(index,node.collection.resources.size(),transfer.amount,counted);
        }
        if(node.kind!=SerialRoute.Kind.ITEM_OUTPUT&&node.kind!=SerialRoute.Kind.FLUID_OUTPUT){
            throw new IllegalStateException("收货回执与催化剂路线节点类型不匹配");
        }
        List<String> candidates=node.kind.fluid()?Collections.singletonList(node.identity):outputCandidates(node);
        int index=candidates.indexOf(identity);
        if(index<0){throw new IllegalStateException("实际产物身份不属于当前 NEI 候选");}
        return confirmed.withOutputReceipt(index,candidates.size(),transfer.amount,counted);
    }

    private Map<String,Object> journal(Map<String,Object> action,Map<String,Object> receipt){
        return journal(action,receipt,heldChanceStation);
    }
    private Map<String,Object> journal(Map<String,Object> action,Map<String,Object> receipt,Endpoint chanceStation){
        Map<String,Object> data=new LinkedHashMap<String,Object>();
        data.put("worldKey",route.worldKey);data.put("player",route.playerUuid);data.put("dimension",route.dimension);
        data.put("task",taskId);data.put("node",nodeId);data.put("action",action);data.put("receipt",receipt);
        data.put("fed",false);
        data.put("cargo",Collections.emptyList());
        if(chanceStation!=null){data.put("chanceStation",chanceStation.toData());}
        return Collections.unmodifiableMap(data);
    }

    private boolean move(TaskRuntime.Slot from,TaskRuntime.Slot to,long maximum,TaskSession.Kind kind,Role role,List<Stack> before,boolean counts)throws Exception {
        if(from.item==null||from.count==0||to.item!=null&&!from.item.equals(to.item)){return false;}
        if(route.recipes!=null){
            TaskRuntime.Slot bound=from.endpoint.playerUuid==null?from:to;
            String original=kind==TaskSession.Kind.FEED?alternativeBinding(from.item):null;
            SerialRecipeConfiguration.Capacity capacity=original==null?boundCapacity(bound.endpoint,from.item)
                    :alternativeCapacity(bound.endpoint,original,from.item);
            if(capacity!=null||original!=null){SerialRecipeCapacity.requireItem(capacity,bound.endpoint,from.item,bound.slotLimit,from.stackLimit);}
        }
        long capacity=Math.min(to.slotLimit,to.count==0?from.stackLimit:Math.min(to.stackLimit,from.stackLimit))-to.count;
        long amount=Math.min(64,Math.min(maximum,Math.min(from.count,capacity)));
        if(amount<1){return false;}
        Endpoint block=from.endpoint.playerUuid==null?from.endpoint:to.endpoint;
        boolean deposit=kind==TaskSession.Kind.DEPOSIT;
        if(deposit&&(ledger==null||role!=Role.DEPOSIT||!storageDestination(block)||from.endpoint.playerUuid==null
                ||ledger.movable(from.item)<amount||space.movable.getOrDefault(from.item,0L)<amount)){
            throw new IllegalStateException("任务暂存超出本轮物品份额或仓储权限");
        }
        List<Integer> reserved=noReservation;
        if(deposit){
            reserved=new ArrayList<>();
            for(Stack stack:before){reserved.add(stack.count);}
            reserved.set(from.endpoint.slot,(int)(from.count-amount));
        }
        final List<Integer> protectedSlots=reserved;
        boolean automatic=role!=Role.SOURCE&&!deposit&&block.inventorySlots>0&&block.side>=0;
        List<Object> sideKey=null;int sideIndex=0;
        if(automatic){
            sideKey=java.util.Arrays.<Object>asList(from.endpoint.toData(),to.endpoint.toData(),from.item,amount,
                    from.count,to.count,from.slotLimit,to.slotLimit,kind,role);
            TaskRuntime.Slot physical=from.endpoint.playerUuid==null?from:to;
            List<Object> state=java.util.Arrays.<Object>asList(block.toData(),physical.item,physical.count,physical.stackLimit,physical.slotLimit,kind);
            if(!state.equals(itemSideState)||itemSideBag==null||!sameBag(itemSideBag,before)){
                itemSideAttempts.clear();itemSideState=state;itemSideBag=new ArrayList<Stack>(before);itemSideIdentity=from.item;
            }
            sideIndex=itemSideAttempts.getOrDefault(sideKey,0);if(sideIndex>=6){return false;}
            // 命中面只定位同一物理槽；一次tick只核一个真实插取许可，拒绝不是可操作面的证明。
            long tick=sequence.getAsLong();
            if(itemSideSequence==tick){if(itemPreparation!=null){throw new ReadPending();}return true;}
            itemSideSequence=tick;
            int side=sideIndex==0?block.side:sideIndex-1;
            if(sideIndex>0&&side>=block.side){side++;}
            block=block.inventorySlot(block.inventorySlots,block.slot,side);
            if(from.endpoint.playerUuid==null){from=atSide(from,block);}else{to=atSide(to,block);}
        }
        List<Binding> bindings=new ArrayList<Binding>();
        for(Endpoint e:bag){bindings.add(new Binding(0,Role.BACKPACK,e));}
        bindings.add(new Binding(0,role,block));
        List<String> acceptedTargetItems=Collections.singletonList(from.item);
        if(kind==TaskSession.Kind.FEED&&route.recipes!=null&&recipeBatch!=null&&nodeId!=null){
            SerialRecipeConfiguration.SlotCandidates slot=slotCandidate(recipeBatch.recipeNodeId,nodeId);
            if(slot!=null&& !slot.fluid&&slot.item.sameInventorySlot(block)){
                SerialRecipeConfiguration.Candidate selected=candidate(slot,from.item);
                if(selected!=null&&selected.consumed){
                    List<String> identities=new ArrayList<String>();
                    for(SerialRecipeConfiguration.Candidate value:slot.candidates){
                        if(value.consumed&&value.amount==selected.amount){identities.add(value.identity);}
                    }
                    if(!identities.isEmpty()&&identities.contains(from.item)){acceptedTargetItems=Collections.unmodifiableList(identities);}
                }
            }
        }
        TaskConfiguration scope=new TaskConfiguration(route.worldKey,revision,bindings);
        TransferIntent candidate=new TransferIntent(taskId,snapshotId,1,UUID.randomUUID().toString(),revision,episode,sequence.getAsLong(),
                kind,from.item,amount,from.endpoint,to.endpoint,from.count,to.count,from.slotLimit,to.slotLimit,deposit?from.count-amount:0,0,
                acceptedTargetItems);
        if(itemPreparation==null){itemPreparation=candidate;}
        TransferIntent request=itemPreparation;
        if(!request.source.toData().equals(candidate.source.toData())||!request.target.toData().equals(candidate.target.toData())
                ||!request.source.stockSlotId().equals(candidate.source.stockSlotId())
                ||request.count!=candidate.count||!request.item.equals(candidate.item)
                ||!request.acceptedTargetItems.equals(candidate.acceptedTargetItems)){
            throw new IllegalStateException("物品分帧准备目标或数量发生变化");
        }
        Boolean permitted;
        try{permitted=access.pollAllowed(request,scope,before,protectedSlots);}
        catch(ReflectiveOperationException failure){
            if(storage==null||role!=Role.SOURCE||kind!=TaskSession.Kind.TAKE||pending!=null
                    ||!StorageUnavailable.reading(failure)){throw failure;}
            unverified(request.source,null,failure.getMessage());
            throw new ReadPending();
        }
        if(permitted==null){throw new ReadPending();}
        itemPreparation=null;
        if(!permitted){
            if(automatic){itemSideAttempts.put(sideKey,sideIndex+1);return sideIndex+1<6;}
            return false;
        }
        itemSideAttempts.clear();itemSideBag=null;
        begin(new Mutation(){
            public Endpoint station(){return request.source.location==TaskConfiguration.Location.BLOCK?request.source:request.target;}
            public Map<String,Object> request(){return request.toData();}
            public Map<String,Object> execute()throws Exception{
                stage="item-execute";
                if(deposit&&(!storageDestination(request.target)||ledger.movable(request.item)<request.count)){
                    throw new IllegalStateException("存放前仓储授权或本轮可存数量已变化");
                }
                if(guard!=null){
                    Endpoint at=request.source.location==TaskConfiguration.Location.BLOCK?request.source:request.target;
                    guard.checkItemPort(at);
                }
                if(counts&&role==Role.INPUT||role==Role.OUTPUT&&(counts||chanceCollection(recipeBatchNodes.get(nodeId)))){
                    Endpoint machine=request.source.location==TaskConfiguration.Location.BLOCK?request.source:request.target;
                    verifyChanceMutation(machine,role==Role.INPUT);
                }
                if(kind==TaskSession.Kind.FEED&&alternativeBatchStation!=null){
                    access.boundSlotLimit(request.target);
                }
                if(counts&&kind==TaskSession.Kind.FEED){
                    try{requireCatalystBeforeFeed();}
                    catch(CatalystFeedRejected rejected){return rejectCatalystFeed(rejected);}
                }
                TransferReceipt receipt;
                try{receipt=access.pollTransfer(request,scope,before,protectedSlots,sequence.getAsLong());}
                catch(InventoryLogisticsAdapter.StorageRejectedException rejected){
                    if(!deposit){throw rejected;}
                    pending.storageRejected=true;
                    return notApplied(request.toData(),rejected);
                }
                catch(InventoryLogisticsAdapter.CandidateChangedException changed){
                    return notApplied(request.toData(),changed);
                }
                if(receipt==null){return null;}
                if(!receipt.intent.toData().equals(request.toData())){throw new IllegalStateException("实地物品回执身份不符");}
                if(ledger!=null&&receipt.operationBefore!=null){pending.bagBefore=receipt.operationBefore;}
                pending.itemResult=request;
                return receipt.toData();
            }
        },amount,counts);
        if(ledger!=null){pending.bagBefore=new ArrayList<>(before);}
        return true;
    }
    private static TaskRuntime.Slot atSide(TaskRuntime.Slot value,Endpoint endpoint){
        if(!value.endpoint.sameInventorySlot(endpoint)){throw new IllegalArgumentException("自动选面不能更换实物槽");}
        return new TaskRuntime.Slot(value.endpoint.inventorySlot(endpoint.inventorySlots,endpoint.slot,endpoint.side),
                value.item,value.count,value.slotLimit,value.stackLimit);
    }
    private Map<String,Object> notApplied(Map<String,Object> request,Exception changed){
        // 仅内核在实物动作前给出的专用信号可撤销；原请求回执落盘前禁止重规划。
        pending.obsolete=true;
        if(pending.feed){feedStatus.awaiting.remove(pending);}
        return notApplied(request,changed.getMessage());
    }
    private void requireCatalystBeforeFeed()throws CatalystFeedRejected {
        CatalystRouteBindings.Stage binding=catalysts.get(nodeId);
        if(binding==null){return;}
        try{
            catalystOperations.requireInPlace(binding);
        }catch(Exception error){
            throw new CatalystFeedRejected(error);
        }
    }
    private Map<String,Object> rejectCatalystFeed(CatalystFeedRejected rejected){
        // 只读模具核验发生在真正投料前；先结算零动作，再停止路线。
        pending.notAppliedFailure=rejected.getMessage();
        return notApplied(pending.mutation.request(),rejected);
    }
    private static final class CatalystFeedRejected extends Exception {
        private static final long serialVersionUID=1L;
        CatalystFeedRejected(Exception error){
            super(error.getMessage()==null||error.getMessage().isEmpty()?"无法核对机器内催化剂，已停止投料":error.getMessage(),error);
        }
    }
    private static Map<String,Object> notApplied(Map<String,Object> request,String reason){
        Map<String,Object> cancelled=new LinkedHashMap<>();
        cancelled.put("status","NOT_APPLIED");cancelled.put("request",request);
        cancelled.put("reason",reason);
        return Collections.unmodifiableMap(cancelled);
    }

    private boolean unreservedReplacement(Stack old,Stack now){
        return old.count>0&&now.count>0&&old.slotLimit==now.slotLimit
                &&!reservedBag.items.containsKey(old.item)&&!reservedBag.items.containsKey(now.item)
                &&!ancestorBag.items.containsKey(old.item)&&!ancestorBag.items.containsKey(now.item);
    }
    private void requireStepBag(SerialRoute.Node node)throws Exception {
        try{access.requireBackpackCurrent();}
        catch(BackpackChangedException changed){
            if(node.kind.craft()&&craftPlanningBag!=null&&itemPreparation==null&&space==null
                    &&fillSearch==null&&!checkReservedCarriers&&node.id.equals(nodeId)){
                List<Stack> actual=access.freshBackpack(bag);
                Set<String> protectedItems=craftCandidates(node.craftRecipeNodeId());
                for(WorkbenchSelection recipe:recipes.values()){
                    protectedItems.add(recipe.output);protectedItems.addAll(recipe.returnsPerRun.keySet());
                }
                for(int i=0;i<36;i++){
                    Stack old=craftPlanningBag.get(i),now=actual.get(i);
                    if(old.sameValue(now)){continue;}
                    if(!unreservedReplacement(old,now)||WorkbenchTransaction.matchesIngredient(protectedItems,old.item)
                            ||WorkbenchTransaction.matchesIngredient(protectedItems,now.item)){throw changed;}
                }
                // 材料和候选槽未变。沿用试摆游标，容量、产物和返还仍用新背包预演。
                access.requireBackpackCurrent();
                if(craftVariants!=null){java.util.Collections.copy(craftVariants.bag,actual);}
                if(stockVariantGrids!=null){java.util.Collections.copy(stockVariantGrids.bag,actual);}
                readBag=actual;return;
            }
            // 已拒绝的面不授予任何权限。仅保留同一物理槽的探测进度，下一面仍以最新实物核验。
            if(itemSideBag!=null&&!itemSideAttempts.isEmpty()&&itemPreparation==null&&combinationScan==null
                    &&space==null&&fillSearch==null&&!checkReservedCarriers&&node.id.equals(nodeId)){
                List<Stack> actual=access.freshBackpack(bag);
                for(int i=0;i<36;i++){
                    Stack old=itemSideBag.get(i),now=actual.get(i);
                    if(old.sameValue(now)){continue;}
                    if(!unreservedReplacement(old,now)||itemSideIdentity.equals(old.item)||itemSideIdentity.equals(now.item)){throw changed;}
                }
                access.requireBackpackCurrent();
                itemSideBag=new ArrayList<>(actual);readBag=actual;return;
            }
            // 一个无关槽每刻更新不应让载体检索永远从第零格开始。仅复用已验证且未变化的候选。
            CombinationScan scan=combinationScan;
            if(scan==null||scan.planned||!node.kind.fluid()||!node.id.equals(nodeId)||!scan.identity.equals(node.identity)
                    ||scan.input!=node.kind.input()||batchCapacity!=null||space!=null||fillSearch!=null
                    ||itemPreparation!=null||checkReservedCarriers||!scan.oversized.isEmpty()){throw changed;}
            List<Stack> actual=access.freshBackpack(bag);
            for(int i=0;i<36;i++){
                Stack old=scan.bag.get(i),now=actual.get(i);
                if(old.sameValue(now)){continue;}
                if(old.count==0||now.count==0||old.slotLimit!=now.slotLimit||carrierStock.contents.containsKey(old.item)
                        ||ancestorBag.items.containsKey(old.item)||ancestorBag.items.containsKey(now.item)){throw changed;}
                for(SerialFluidCombination.Carrier carrier:scan.carriers){
                    String item=scan.bag.get(carrier.slot).item;
                    if(i==carrier.slot||item.equals(old.item)||item.equals(now.item)){throw changed;}
                }
                if(i<scan.slot){
                    if(carrierSliceDone()){throw changed;}
                    GenericFluidTransfer transfer=access.fluidTransfer();
                    int limit=(int)Math.min(Integer.MAX_VALUE,scan.amount);
                    if(probeCarrier(transfer,i,scan.identity,limit,scan.input)!=null){throw changed;}
                    // 与首次扫描一样，固定满容器不能直接分量排液，仍可能先换装再取用。
                    if(scan.input&&limit<Integer.MAX_VALUE&&access.exchange()!=null
                            &&probeCarrier(transfer,i,scan.identity,Integer.MAX_VALUE,true)!=null){throw changed;}
                }
            }
            access.requireBackpackCurrent();
            readBag=actual;
            for(int i=0;i<36;i++){scan.bag.set(i,actual.get(i));}
        }
    }
    private List<Stack> checkedBag()throws Exception {return checkedBag(false);}
    private List<Stack> checkedBag(boolean fresh)throws Exception {
        if(readBag==null){
            try{readBag=fresh?access.freshBackpack(bag):access.pollBackpack(bag);}
            catch(BackpackChangedException changed){
                // 等待路径由 waitingBag 统一重读，避免沿用旧搜索对应的流体分片。
                if(fresh||pending!=null||space!=null||fillSearch!=null||preWriteChanges==0){throw changed;}
                access.discardStockBag();fresh=true;
                readBag=access.freshBackpack(bag);
            }
        }
        if(readBag==null){if(outputTiming!=null){outputTiming.backpackWaits++;}throw new ReadPending();}
        if(checkReservedCarriers){
            // 分量排液会改变物品身份。按实物重建整件保护，防止工作台或后续投料吃掉应归父任务的余液。
            if((fresh?access.freshGoalFluid(bag.get(0),readBag,carrierStock.contents)
                    :access.pollGoalFluid(bag.get(0),readBag,carrierStock.contents))==null){throw new ReadPending();}
            reservedBag=ancestorBag.limits(readBag,carrierStock.contents);
            checkReservedCarriers=false;
        }
        return readBag;
    }
    private TaskRuntime.Slot readSlot(Endpoint endpoint)throws Exception {
        String key=endpoint.physicalSlotId()+"|"+endpoint.side;
        TaskRuntime.Slot result=readSlots.get(key);
        if(result==null){result=access.pollRead(endpoint);if(result==null){throw new ReadPending();}readSlots.put(key,result);}
        if(route.recipes!=null&&nodeId!=null){
            SerialRecipeConfiguration.Group group=route.recipes.groupFor(nodeId);
            if(group!=null){
                String prefix="item:"+endpoint.physicalSlotId()+":";
                for(Map.Entry<String,SerialRecipeConfiguration.Capacity> entry:group.capacities.entrySet()){
                    if(entry.getKey().startsWith(prefix)){
                        String identity=entry.getKey().substring(prefix.length());
                        SerialRecipeCapacity.requireItem(entry.getValue(),endpoint,identity,result.slotLimit,
                                identity.equals(result.item)?result.stackLimit:(int)entry.getValue().stackLimit);
                    }
                }
            }
        }
        return result;
    }
    private GenericFluidPort.Observation readFluid(GenericFluidPort.Address address,String identity,boolean fill)throws Exception {
        String key=address.physicalOwnerId()+"|"+address.side+"|"+identity+"|"+fill;
        GenericFluidPort.Observation result=readFluids.get(key);
        if(result==null){result=access.pollFluid(address,identity,fill);if(result==null){if(outputTiming!=null){outputTiming.fluidWaits++;}throw new ReadPending();}readFluids.put(key,result);}
        if(route.recipes!=null&&nodeId!=null){
            SerialRecipeConfiguration.Group group=route.recipes.groupFor(nodeId);
            if(group!=null){
                String capacityKey=fill?fluidInputKey(nodeId,address,identity):SerialRecipeConfiguration.fluidKey(address,identity);
                SerialRecipeConfiguration.Capacity capacity=group.capacities.get(capacityKey);
                if(fill&&capacity==null){throw new IllegalStateException("流体输入缺少实际候选的容量认证");}
                if(capacity!=null){SerialRecipeCapacity.requireFluid(capacity,result);}
            }
        }
        return result;
    }
    private String fluidInputKey(String id,GenericFluidPort.Address address,String actual){
        for(SerialRoute.Node bound:route.nodes){
            if(bound.id.equals(id)&&bound.kind==SerialRoute.Kind.FLUID_INPUT){
                return SerialRecipeConfiguration.alternativeFluidKey(address,bound.identity,actual);
            }
        }
        throw new IllegalStateException("找不到已绑定的流体输入");
    }
    private SerialRecipeConfiguration.Capacity boundCapacity(Endpoint endpoint,String identity){
        if(nodeId==null){return null;}
        SerialRecipeConfiguration.Group group=route.recipes.groupFor(nodeId);
        return group==null?null:group.capacities.get(SerialRecipeConfiguration.itemKey(endpoint,identity));
    }
    private String alternativeBinding(String actual){
        if(recipeBatch==null){return null;}
        for(Map.Entry<String,Map<String,Long>> entry:recipeBatch.machineItemUse.entrySet()){
            if(!entry.getKey().equals(actual)&&entry.getValue().containsKey(actual)){return entry.getKey();}
        }
        return null;
    }
    private SerialRecipeConfiguration.Capacity alternativeCapacity(Endpoint endpoint,String original,String actual){
        SerialRecipeConfiguration.Group group=route.recipes.groupFor(nodeId);
        return group==null?null:group.capacities.get(SerialRecipeConfiguration.alternativeItemKey(endpoint,original,actual));
    }
    private static TaskRuntime.Slot asSlot(Endpoint endpoint,Stack stack){
        return new TaskRuntime.Slot(endpoint,stack.item,stack.count,stack.slotLimit,stack.stackLimit);
    }
    private static Endpoint fluidPosition(GenericFluidPort.Address address){
        return Endpoint.block(address.worldKey,address.dimension,address.x,address.y,address.z,"fluid-api",1,0,address.side);
    }
}
