package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import org.betterautosteve.task.WorkbenchTransaction;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** 配置库存物流端口；不读取机器进度、燃时、配方或加工来源。 */
public final class InventoryLogisticsAdapter {
    /** 远端源仓未加载或原生只读权限无法核实；允许调用方按库存未知处理。 */
    public static class RemoteStockUnavailableException extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        public RemoteStockUnavailableException(String reason){super(reason);}
    }
    /** 只在真实动作前报告机器选中槽变化，调用方须保留原记录再重新规划。 */
    public static final class CandidateChangedException extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        public CandidateChangedException(){super("机器当前库存已更新，需要重新观察候选");}
    }
    /** 已确认双端没有变化且尚未拆栈，当前暂存槽不再允许原路取回。 */
    public static final class StorageRejectedException extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        public StorageRejectedException(){super("暂存槽不能确认原路存取，尚未移动物品");}
    }
    private static final Logger LOG=LogManager.getLogger(InventoryLogisticsAdapter.class);
    public static final class ProjectedSourceException extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        public ProjectedSourceException(){super("深储桶或抽屉显示有材料，但无法核实实际取出数量。请使用普通仓储或将材料放入背包");}
    }
    private final Access access;
    private final String worldKey;
    private final Thread owner=Thread.currentThread();
    private boolean uncertain;
    private long started;
    private int work;
    private boolean slowLogged;
    private Snapshot[] attempted;
    private Object picked,attemptedSlot,sourceCandidate,targetCandidate;
    private GenericInventoryPort generic;
    private GenericInventoryPort remoteGeneric;
    private GenericInventoryPort.LayoutRead remoteStockRead;
    private GenericInventoryPort.RemoteOutputRead remoteOutputRead;
    private String remoteStockReadKey;
    private GenericInventoryPort.Frame[] genericAttempted;
    private ReadPair allowedRead,transferRead;
    private ReadPair committingRead;
    private GenericInventoryPort.LayoutRead sourceLayoutRead;
    private GenericInventoryPort.CraftStockRead craftStockRead;
    private boolean craftStockReadRemote;
    private Endpoint sourceLayoutAnchor;
    private int sourceRefreshes,remoteRefreshes;

    public InventoryLogisticsAdapter(Object player,String worldKey)throws ReflectiveOperationException {
        this(new ReflectiveAccess(player,worldKey),worldKey);
        generic=new GenericInventoryPort(player,worldKey);
        remoteGeneric=new GenericInventoryPort(player,worldKey,true);
    }
    InventoryLogisticsAdapter(Access access,String worldKey,GenericInventoryPort generic){this(access,worldKey);this.generic=generic;}
    InventoryLogisticsAdapter(Access access,String worldKey,GenericInventoryPort generic,GenericInventoryPort remoteGeneric){this(access,worldKey);this.generic=generic;this.remoteGeneric=remoteGeneric;}
    InventoryLogisticsAdapter(Access access,String worldKey) {
        if(access==null||worldKey==null||worldKey.isEmpty()){throw new IllegalArgumentException("缺少库存物流上下文");}
        this.access=access;this.worldKey=worldKey;
    }
    public boolean needsRescan(){return uncertain;}
    boolean hasAttemptEvidence(){return attempted!=null||genericAttempted!=null;}

    public void discardReads(){
        discardSourceLayout();
        discardCraftStock();
        remoteOutputRead=null;
        if(remoteStockRead!=null){remoteStockRead.discard();remoteStockRead=null;remoteStockReadKey=null;}
        if(allowedRead!=null){allowedRead.discard();allowedRead=null;}
        if(transferRead!=null){transferRead.discard();transferRead=null;}
    }
    public TaskRuntime.Slot pollRead(Endpoint endpoint)throws ReflectiveOperationException {
        // 机器会在tick间自然加工；当前观察的完整双读在同一tick结束。
        return read(endpoint);
    }
    /** 分片只读盘点本轮已配置的精确物品仓端点，不提供任何搬运入口。 */
    public List<TaskRuntime.Slot> remoteStockSlots(List<Endpoint> endpoints)throws ReflectiveOperationException {
        if(endpoints==null||endpoints.isEmpty()){throw failure("远端库存端点为空");}
        Endpoint first=endpoints.get(0);context(first);
        if(uncertain){throw failure("未知动作未确认，不能远端盘点");}
        if(remoteGeneric==null){throw new RemoteStockUnavailableException("远端库存只读权限无法核实");}
        if(!GenericInventoryPort.endpoint(first)||first.inventorySlots<1){
            throw new RemoteStockUnavailableException("该仓储协议的远端权限无法核实，需到站读取");
        }
        StringBuilder signature=new StringBuilder();
        for(Endpoint endpoint:endpoints){if(endpoint==null){throw failure("远端库存配置端点为空项");}signature.append(endpoint.toData()).append(';');}
        String key=signature.toString();
        if(remoteStockRead==null||!key.equals(remoteStockReadKey)){
            if(remoteStockRead!=null){remoteStockRead.discard();}
            Endpoint anchor=first.inventorySlot(first.inventorySlots,0,first.side);
            remoteStockRead=remoteGeneric.beginSourceLayoutRead(anchor);remoteStockReadKey=key;remoteRefreshes=0;
        }
        GenericInventoryPort.Layout layout;
        try{layout=remoteStockRead.poll();}
        catch(GenericInventoryPort.SourceContentChangedException changed){
            if(++remoteRefreshes<=2){
                remoteStockRead=remoteGeneric.beginSourceLayoutRead(first.inventorySlot(first.inventorySlots,0,first.side));
                return null;
            }
            remoteStockRead=null;remoteStockReadKey=null;
            throw failure("远端仓储内容持续变化，未能完成核对");
        }catch(GenericInventoryPort.RemoteUnavailableException|ProjectedSourceException unavailable){
            remoteStockRead.discard();remoteStockRead=null;remoteStockReadKey=null;
            throw new RemoteStockUnavailableException(unavailable.getMessage());
        }catch(ReflectiveOperationException|RuntimeException error){
            remoteStockRead.discard();remoteStockRead=null;remoteStockReadKey=null;throw error;
        }
        if(layout==null){return null;}
        remoteStockRead=null;remoteStockReadKey=null;
        if(layout.projected){throw new ProjectedSourceException();}
        List<TaskRuntime.Slot> result=new ArrayList<>(endpoints.size());
        for(Endpoint endpoint:endpoints){
            if(endpoint==null||!worldKey.equals(endpoint.worldKey)||endpoint.playerUuid!=null
                    ||!GenericInventoryPort.endpoint(endpoint)||endpoint.inventorySlots<1||endpoint.slot<0
                    ||endpoint.slot>=endpoint.inventorySlots){throw failure("远端库存配置端点或本轮上下文无效");}
            if(endpoint.dimension!=first.dimension||endpoint.x!=first.x||endpoint.y!=first.y||endpoint.z!=first.z
                    ||endpoint.side!=first.side||endpoint.inventorySlots!=first.inventorySlots){
                throw failure("同组远端配置端点跨越多个库存布局");
            }
            if(endpoint.slot>=layout.slots.size()||!layout.accessible.contains(endpoint.slot)){
                throw new RemoteStockUnavailableException("远端仓储已配置槽或原生访问面无法核实");
            }
            TaskRuntime.Slot slot=layout.slots.get(endpoint.slot);
            if(!slot.endpoint.sameInventorySlot(endpoint)||slot.endpoint.side!=endpoint.side){
                throw failure("远端仓储读取结果与精确配置端点不一致");
            }
            result.add(slot);
        }
        return java.util.Collections.unmodifiableList(result);
    }
    /** 只读绑定输出槽，提取面资格由第二次核对确认，保留自动换面。 */
    public TaskRuntime.Slot remoteOutputSlot(Endpoint endpoint)throws ReflectiveOperationException {
        GenericInventoryPort.RemoteOutputRead read=prepareRemoteOutput(endpoint,false);
        return read==null?null:read.finish(null);
    }
    private GenericInventoryPort.RemoteOutputRead prepareRemoteOutput(Endpoint endpoint,boolean permission)throws ReflectiveOperationException {
        GenericInventoryPort.RemoteOutputRead read=remoteOutputRead;
        remoteOutputRead=null;
        context(endpoint);
        if(uncertain){throw failure("未知动作未确认，不能核对输出");}
        if(remoteGeneric==null||!GenericInventoryPort.endpoint(endpoint)||endpoint.inventorySlots<1){
            throw new RemoteStockUnavailableException("远端输出权限无法核实");
        }
        if(read!=null&&read.permission==permission&&read.point.toData().equals(endpoint.toData())){return read;}
        read=remoteGeneric.new RemoteOutputRead(endpoint,permission);
        if(endpoint.inventorySlots<=64){return read;}
        remoteOutputRead=read;
        return null;
    }
    /** 原生取出权限通过后，远端输出库存才可用于抵扣目标。 */
    public List<TaskRuntime.Slot> pollRemoteOutputAllowed(List<TaskRuntime.Slot> observed)throws ReflectiveOperationException {
        if(observed.isEmpty()){remoteOutputRead=null;return java.util.Collections.emptyList();}
        if(observed.size()!=1||observed.get(0).count<1){throw failure("远端输出许可仅核验单个非空绑定槽");}
        TaskRuntime.Slot row=observed.get(0);
        GenericInventoryPort.RemoteOutputRead read=prepareRemoteOutput(row.endpoint,true);
        if(read==null){return null;}
        return read.finish(row)==null?java.util.Collections.emptyList():java.util.Collections.singletonList(row);
    }
    private void discardSourceLayout(){
        if(sourceLayoutRead!=null){sourceLayoutRead.discard();sourceLayoutRead=null;}
        sourceLayoutAnchor=null;sourceRefreshes=0;
    }
    private void discardCraftStock(){
        if(craftStockRead!=null){craftStockRead.discard();craftStockRead=null;}craftStockReadRemote=false;
    }
    /** 同一来源面取得一次候选观察，只返回配置允许的槽；真正搬运仍走双端独立复核。 */
    public List<TaskRuntime.Slot> pollSourceSlots(List<Endpoint> endpoints,String requiredItem)throws ReflectiveOperationException {
        Endpoint first=endpoints.get(0);context(first);
        if(!GenericInventoryPort.endpoint(first)||first.inventorySlots<1){
            if(endpoints.size()!=1){throw failure("旧仓储协议必须逐端点核验");}
            return java.util.Collections.singletonList(read(first));
        }
        Endpoint anchor=first.inventorySlot(first.inventorySlots,0,first.side);
        GenericInventoryPort.Layout layout;
        if(first.inventorySlots<=64){
            discardSourceLayout();
            layout=generic().capture(anchor);
        }else{
            if(sourceLayoutAnchor==null||!sourceLayoutAnchor.sameInventorySlot(anchor)||sourceLayoutAnchor.side!=anchor.side){
                discardSourceLayout();sourceLayoutRead=generic().beginSourceLayoutRead(anchor);sourceLayoutAnchor=anchor;
            }
            try{layout=sourceLayoutRead.poll();}
            catch(GenericInventoryPort.SourceContentChangedException changed){
                // 已观察的普通槽跨刻来料，丢掉整次候选；权限、访问面或原生回调异常不走这条恢复路径。
                if(++sourceRefreshes>2){discardSourceLayout();throw failure("来源仓储内容持续变化，未能完成核对；请在库存稳定后重试");}
                sourceLayoutRead=generic().beginSourceLayoutRead(anchor);return null;
            }
            catch(ReflectiveOperationException|RuntimeException|LinkageError error){discardSourceLayout();throw error;}
            if(layout==null){return null;}
            discardSourceLayout();
        }
        java.util.Set<Integer> visible=new java.util.HashSet<>(layout.accessible);
        List<TaskRuntime.Slot> selected=new ArrayList<>(endpoints.size());
        for(Endpoint endpoint:endpoints){
            if(!visible.contains(endpoint.slot)||endpoint.slot>=layout.slots.size()){throw failure("来源仓储的已选槽或访问面已变化");}
            TaskRuntime.Slot slot=layout.slots.get(endpoint.slot);
            if(!slot.endpoint.sameInventorySlot(endpoint)||slot.endpoint.side!=endpoint.side){throw failure("来源仓储分组端点不一致");}
            selected.add(slot);
        }
        if(layout.projected){
            if(requiredItem==null){throw new ProjectedSourceException();}
            for(TaskRuntime.Slot slot:selected){if(slot.count>0&&requiredItem.equals(slot.item)){throw new ProjectedSourceException();}}
        }
        return selected;
    }

    public List<TaskRuntime.Slot> pollStorageStock(List<TaskRuntime.Slot> observed,GenericFluidTransfer fluids,
            Map<String,GenericFluidTransfer.Contents> contents)throws ReflectiveOperationException {
        return pollStock(observed,null,null,java.util.Objects.requireNonNull(fluids),java.util.Objects.requireNonNull(contents),false);
    }
    /** 背包分段备料只统计附近已配来源中具备原生取出资格的实物槽。 */
    public List<TaskRuntime.Slot> pollCraftStockAllowed(List<TaskRuntime.Slot> observed)throws ReflectiveOperationException {
        return pollCraftStockAllowed(observed,null,null);
    }
    public List<TaskRuntime.Slot> pollCraftStockAllowed(List<TaskRuntime.Slot> observed,Map<String,Object> samples,
            java.util.Set<String> wanted)throws ReflectiveOperationException {
        return pollStock(observed,samples,wanted,null,null,false);
    }
    /** 远端只读样本仍须逐槽复核原生取出资格；不开放实际搬运。 */
    public List<TaskRuntime.Slot> pollRemoteStockAllowed(List<TaskRuntime.Slot> observed,Map<String,Object> samples,
            java.util.Set<String> wanted)throws ReflectiveOperationException {
        return pollRemoteStockAllowed(observed,samples,wanted,null,null);
    }
    public List<TaskRuntime.Slot> pollRemoteStockAllowed(List<TaskRuntime.Slot> observed,Map<String,Object> samples,
            java.util.Set<String> wanted,GenericFluidTransfer fluids,Map<String,GenericFluidTransfer.Contents> contents)
            throws ReflectiveOperationException {
        try{return pollStock(observed,samples,wanted,fluids,contents,true);}
        catch(GenericInventoryPort.InaccessibleStockSideException unavailable){throw new RemoteStockUnavailableException(unavailable.getMessage());}
    }
    private List<TaskRuntime.Slot> pollStock(List<TaskRuntime.Slot> observed,Map<String,Object> samples,
            java.util.Set<String> wanted,GenericFluidTransfer fluids,Map<String,GenericFluidTransfer.Contents> contents,
            boolean remote)
            throws ReflectiveOperationException {
        if(observed.isEmpty()){discardCraftStock();return java.util.Collections.emptyList();}
        TaskRuntime.Slot row=observed.get(0);
        Endpoint source=row.endpoint;
        context(source);
        if(uncertain||source.playerUuid!=null||row.count<1){throw failure("合成备料来源或未知动作状态无效");}
        if(GenericInventoryPort.endpoint(source)){
            try{
                GenericInventoryPort port=remote?remoteGeneric:generic();
                if(port==null){throw new RemoteStockUnavailableException("远端库存只读权限无法核实");}
                if(craftStockRead==null||craftStockReadRemote!=remote){
                    discardCraftStock();craftStockRead=port.beginCraftStockRead(observed);craftStockReadRemote=remote;
                }
                else if(!craftStockRead.sameRows(observed)){throw failure("合成备料分片来源已改变");}
                List<TaskRuntime.Slot> permitted=craftStockRead.poll(samples,wanted,fluids,contents);
                if(permitted!=null){discardCraftStock();}
                return permitted;
            }catch(GenericInventoryPort.SourceContentChangedException changed){
                discardCraftStock();throw new CandidateChangedException();
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){discardCraftStock();throw error;}
        }
        discardCraftStock();
        if(remote){throw new RemoteStockUnavailableException("该库存协议无法远端核验取出权限");}
        if(observed.size()!=1){throw failure("旧仓储协议必须逐端点核验");}
        begin();
        Object inventory=access.inventory(source);
        Snapshot frame=new Snapshot(inventory,source);
        Stack value=frame.describeSlot(source.slot);
        if(!java.util.Objects.equals(value.item,row.item)||value.count!=row.count
                ||value.slotLimit!=row.slotLimit||value.stackLimit!=row.stackLimit){throw new CandidateChangedException();}
        Object side=access.sideGuard(inventory,source);
        Object subject=copy(frame.raw[source.slot],1,value),guard=access.freeze(subject);
        boolean allowed=access.craftSourceAllowed(inventory,source,subject);
        GenericFluidTransfer.Contents fact=allowed&&fluids!=null&&access.stable(guard)?fluids.inspectContents(subject):null;
        if(access.inventory(source)!=inventory||!access.sideStable(inventory,source,side)
                ||!frame.unchanged(-1,null)||!access.stable(guard)){
            throw failure("合成备料许可核对期间来源内容或访问面变化");
        }
        budget();
        if(allowed&&samples!=null&&samples.size()<32&&!samples.containsKey(row.item)
                &&WorkbenchTransaction.matchesIngredient(wanted,row.item)){samples.put(row.item,subject);}
        if(fact!=null){fact.record(contents,row.item);}
        return allowed?java.util.Collections.singletonList(row):java.util.Collections.emptyList();
    }
    public Boolean pollTransferAllowed(TransferIntent candidate,TaskConfiguration config,List<Stack> before,List<Integer> reserved,
            String episode)throws ReflectiveOperationException {
        if(!genericIntent(candidate)){return transferAllowed(candidate,config,before,reserved,episode);}
        if(allowedRead==null){allowedRead=new ReadPair(candidate,config,before,reserved,episode);}
        ReadPair active=allowedRead;active.same(candidate,config,before,reserved,episode);
        try{
            if(!active.poll(false)){return null;}
            active.requireCurrentCandidate();
            // 独立预读已分片；实际许可回调后仍在本片完整复核，false也不能跳过守恒。
            committingRead=active;
            try{boolean allowed=transferAllowed(candidate,config,active.operationBefore,reserved,episode);allowedRead=null;return allowed;}
            finally{committingRead=null;}
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){active.discard();allowedRead=null;throw error;}
    }
    /** 待写前的许可可复用当前背包检索；真实执行仍独立读取双端。 */
    public boolean transferAllowedFromSearch(TransferIntent candidate,TaskConfiguration config,List<Stack> before,
            List<Integer> reserved,String episode,GenericInventoryPort.PlayerRead search)throws ReflectiveOperationException {
        return transferAllowed(candidate,config,before,reserved,episode,search,false);
    }
    // 只有背包腾位要求同一授权槽可存可取。普通成品交付仍允许单向投入。
    public boolean temporaryStorageAllowed(TransferIntent candidate,TaskConfiguration config,List<Stack> before,
            List<Integer> reserved,String episode,GenericInventoryPort.PlayerRead search)throws ReflectiveOperationException {
        requireDeposit(candidate);
        return transferAllowed(candidate,config,before,reserved,episode,search,true);
    }
    private static void requireDeposit(TransferIntent request)throws ReflectiveOperationException{
        if(request==null||request.kind!=TaskSession.Kind.DEPOSIT||request.source.playerUuid==null||request.target.playerUuid!=null){
            throw failure("暂存必须从玩家背包移动到授权仓储");
        }
    }
    public TransferReceipt pollTemporaryStorage(TransferIntent intent,TaskConfiguration config,List<Stack> before,
            List<Integer> reserved,String episode,long sequence)throws ReflectiveOperationException {
        requireDeposit(intent);
        return pollTransfer(intent,config,before,reserved,episode,sequence,true);
    }
    public TransferReceipt pollTransfer(TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved,
            String episode,long sequence)throws ReflectiveOperationException {
        return pollTransfer(intent,config,before,reserved,episode,sequence,false);
    }
    private TransferReceipt pollTransfer(TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved,
            String episode,long sequence,boolean temporary)throws ReflectiveOperationException {
        if(!genericIntent(intent)){return transfer(intent,config,before,reserved,episode,sequence,temporary,null);}
        if(transferRead==null){transferRead=new ReadPair(intent,config,before,reserved,episode);}
        ReadPair active=transferRead;active.same(intent,config,before,reserved,episode);
        try{
            if(!active.poll(temporary)){return null;}
            active.requireCurrentCandidate();
            // 拆栈到入目标的联合提交保持同tick；不把单边物品状态带到下一帧。
            committingRead=active;
            try{return transfer(intent,config,active.operationBefore,reserved,episode,sequence,temporary,null);}finally{committingRead=null;transferRead=null;}
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){active.discard();transferRead=null;throw error;}
    }
    private static boolean genericIntent(TransferIntent intent){return intent!=null&&(GenericInventoryPort.endpoint(intent.source)||GenericInventoryPort.endpoint(intent.target));}
    private final class ReadPair {
        final TransferIntent intent;final Map<String,Object> scope;final List<Stack> before;final List<Integer> reserved;final String episode;
        final GenericInventoryPort.FrameRead read;
        final GenericInventoryPort.Frame station;
        final GenericInventoryPort.BackpackFence fence;
        List<Stack> operationBefore;
        GenericInventoryPort.Frame first,second;
        ReadPair(TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved,String episode)throws ReflectiveOperationException {
            if(intent==null||config==null||before==null||reserved==null||before.size()!=36||reserved.size()!=36||uncertain||!intent.episode.equals(episode)){throw failure("分片物流请求或基线无效");}
            context(intent.source);context(intent.target);authorize(intent,config);
            this.intent=intent;scope=config.toData();this.before=new ArrayList<Stack>(before);this.reserved=new ArrayList<Integer>(reserved);this.episode=episode;
            GenericInventoryPort port=generic();port.begin();
            Endpoint machine=intent.source.playerUuid==null?intent.source:intent.target;
            fence=port.new BackpackFence(intent.source.playerUuid!=null?intent.source:intent.target);
            station=port.frame(machine);fence.verify();
            read=port.beginFrameRead(intent.source.playerUuid!=null?intent.source:intent.target);
        }
        void same(TransferIntent actual,TaskConfiguration config,List<Stack> actualBefore,List<Integer> actualReserved,String actualEpisode)throws ReflectiveOperationException {
            if(!intent.toData().equals(actual.toData())||!intent.source.stockSlotId().equals(actual.source.stockSlotId())
                    ||!scope.equals(config.toData())||!episode.equals(actualEpisode)||!reserved.equals(actualReserved)||actualBefore.size()!=before.size()){throw failure("分片物流请求身份改变");}
            for(int i=0;i<before.size();i++){if(!before.get(i).toData().equals(actualBefore.get(i).toData())){throw failure("分片物流完整背包基线改变");}}
        }
        void discard(){read.discard();}
        void requireCurrentCandidate()throws CandidateChangedException {
            GenericInventoryPort.Frame machine=intent.source.playerUuid==null?first:second;
            requireCurrentMachineCandidate(intent,machine);
        }
        boolean poll(boolean temporary)throws ReflectiveOperationException {
            GenericInventoryPort port=generic();GenericInventoryPort.Frame bag;
            Endpoint player=intent.source.playerUuid!=null?intent.source:intent.target;
            if(fence.refresh()){
                read.discard();port.begin();bag=port.frame(player);
            }else{
                if(read.poll()==null){fence.verify();return false;}
                bag=read.completedFrame();
            }
            // 跨片钉住机器身份和布局，内容以提交当tick的新鲜完整快照为准。
            port.begin();GenericInventoryPort.Frame machine=port.frame(station.endpoint);
            if(machine.inventory!=station.inventory||machine.virtualOwner!=station.virtualOwner
                    ||machine.limit!=station.limit||machine.values.size()!=station.values.size()
                    ||!Arrays.equals(machine.accessible,station.accessible)){
                throw failure("分片物流期间机器、虚拟所属、布局或访问面变化");
            }
            for(int slot=0;slot<machine.values.size();slot++){
                GenericInventoryPort.Value prior=station.values.get(slot),current=machine.values.get(slot);
                if((prior.virtualIdentity!=null||current.virtualIdentity!=null)&&!prior.equals(current)){
                    throw failure("分片物流期间虚拟电路配置变化");
                }
            }
            first=intent.source.playerUuid!=null?bag:machine;
            second=intent.source.playerUuid!=null?machine:bag;
            if(first.inventory==second.inventory||!port.stableFrames(first,-1,second,-1)){throw failure("分片物流双端或完整物品变化");}
            fence.verify();
            operationBefore=new ArrayList<Stack>(before);
            for(int i=0;i<36;i++){
                Stack baseline=before.get(i);GenericInventoryPort.Value actual=bag.values.get(i);Integer privateCount=reserved.get(i);
                if(baseline==null||privateCount==null||privateCount<0||privateCount>baseline.count||baseline.slotLimit!=actual.slotLimit){
                    throw failure("分片物流完整背包或私人基线无效");
                }
                Stack current=new Stack(actual.item,actual.count,actual.stackLimit,actual.slotLimit);
                if(baseline.sameValue(current)){continue;}
                // 选中槽、保护量、同料总量及空位变化均交由原调度重新计算，不用新材料顶替旧授权。
                // 腾位会把其它格全部锁定。无关物仍整格锁定且数量、上限未变时，以提交时实物做守恒核验。
                boolean fullyHeld=temporary&&privateCount==baseline.count&&privateCount==actual.count
                        &&baseline.stackLimit==actual.stackLimit;
                if(i==player.slot||privateCount>0&&!fullyHeld||baseline.count==0||actual.count==0
                        ||intent.acceptedTargetItems.contains(baseline.item)||intent.acceptedTargetItems.contains(actual.item)){
                    throw new CandidateChangedException();
                }
                operationBefore.set(i,current);
            }
            return true;
        }
    }
    private static void requireCurrentMachineCandidate(TransferIntent intent,GenericInventoryPort.Frame machine)throws CandidateChangedException {
        boolean source=intent.source.playerUuid==null;
        GenericInventoryPort.Value actual=machine.values.get(machine.endpoint.slot);
        String expectedItem=source||intent.targetBefore>0?intent.item:null;
        long expectedCount=source?intent.sourceBefore:intent.targetBefore;
        long expectedLimit=source?intent.sourceLimit:intent.targetLimit;
        if(!java.util.Objects.equals(expectedItem,actual.item)||expectedCount!=actual.count||expectedLimit!=machine.limit){
            throw new CandidateChangedException();
        }
    }

    public TaskRuntime.Slot read(Endpoint endpoint)throws ReflectiveOperationException {
        if(GenericInventoryPort.endpoint(endpoint)){context(endpoint);return generic().read(endpoint);}
        context(endpoint);begin();Object inventory=access.inventory(endpoint);
        Snapshot snapshot=new Snapshot(inventory,endpoint);
        Stack stack=snapshot.describeSlot(endpoint.slot);
        if(access.inventory(endpoint)!=inventory||!snapshot.unchanged(-1,null)){throw failure("库存读取期间原始库存或上下文变化");}
        budget();return new TaskRuntime.Slot(endpoint,stack.item,stack.count,stack.slotLimit,stack.stackLimit);
    }

    /** pending之前使用真实源栈只读核候选面；false可换已配置候选，异常必须停止本次选面。 */
    public boolean transferAllowed(TransferIntent candidate,TaskConfiguration config,List<Stack> before,List<Integer> reserved,
            String episode)throws ReflectiveOperationException {
        return transferAllowed(candidate,config,before,reserved,episode,null,false);
    }
    private boolean transferAllowed(TransferIntent candidate,TaskConfiguration config,List<Stack> before,List<Integer> reserved,
            String episode,GenericInventoryPort.PlayerRead search,boolean temporary)throws ReflectiveOperationException {
        if(candidate==null||uncertain||!candidate.episode.equals(episode)){throw failure("物流候选或当前未知动作状态不符");}
        context(candidate.source);context(candidate.target);authorize(candidate,config);
        if(before==null||reserved==null||before.size()!=36||reserved.size()!=36){throw failure("物流候选缺少完整背包与私人基线");}
        before=new ArrayList<Stack>(before);reserved=new ArrayList<Integer>(reserved);
        if(GenericInventoryPort.endpoint(candidate.source)||GenericInventoryPort.endpoint(candidate.target)){
            GenericInventoryPort port=generic();port.begin();
            GenericInventoryPort.Frame from,to;
            if(search!=null){
                boolean playerSource=candidate.source.playerUuid!=null;
                GenericInventoryPort.Frame planningBag=search.searchFrame(playerSource?candidate.source:candidate.target);
                GenericInventoryPort.Frame machine=port.frame(playerSource?candidate.target:candidate.source);
                requireCurrentMachineCandidate(candidate,machine);
                from=playerSource?planningBag:machine;to=playerSource?machine:planningBag;
            }else{
                from=committingRead==null?port.frame(candidate.source):committingRead.first;
                to=committingRead==null?port.frame(candidate.target):committingRead.second;
            }
            if(from.inventory==to.inventory){throw failure("候选库存双端相同");}
            GenericInventoryPort.Frame bag=candidate.source.playerUuid!=null?from:to;
            for(int i=0;i<36;i++){
                Stack baseline=before.get(i);Integer count=reserved.get(i);GenericInventoryPort.Value actual=bag.values.get(i);
                if(baseline==null||count==null||count<0||count>baseline.count||!java.util.Objects.equals(baseline.item,actual.item)
                        ||baseline.count!=actual.count||baseline.stackLimit!=actual.stackLimit||baseline.slotLimit!=actual.slotLimit){throw failure("候选完整背包或私人基线改变");}
            }
            GenericInventoryPort.Value source=from.values.get(candidate.source.slot),target=to.values.get(candidate.target.slot);
            validateTransferCandidate(candidate,source.item,source.count,source.stackLimit,from.limit,target.item,target.count,target.stackLimit,to.limit,
                    candidate.source.playerUuid==null?0:reserved.get(candidate.source.slot),true);
            Object subject=port.copy(from.raw[candidate.source.slot],(int)candidate.count,source),guard=port.freeze(subject);
            boolean allowed=permitted(port,from,to,subject,temporary);
            if(!port.stable(guard)||!port.matches(from,-1,null)||!port.matches(to,-1,null)||!port.matches(from,-1,null)
                    ||!port.stableFrames(from,-1,to,-1)){throw failure("候选许可回调改变完整双端、访问面或隔离副本");}
            if(search!=null){
                try{search.requireSearchCurrent();}
                catch(GenericInventoryPort.BackpackChangedException changed){
                    throw new ReflectiveOperationException("候选许可回调改变真实背包",changed);
                }
            }
            port.checkBudget();return allowed;
        }
        begin();Object sourceInventory=access.inventory(candidate.source);Snapshot from=new Snapshot(sourceInventory,candidate.source);
        Object targetInventory=access.inventory(candidate.target);Snapshot to=new Snapshot(targetInventory,candidate.target);
        Snapshot bag=candidate.source.playerUuid!=null?from:to;
        for(int i=0;i<36;i++){
            Stack baseline=before.get(i);Integer count=reserved.get(i);
            if(baseline==null||count==null||count<0||count>baseline.count||!baseline.toData().equals(bag.describeSlot(i).toData())){throw failure("候选完整背包或私人基线改变");}
        }
        Stack source=from.describeSlot(candidate.source.slot),target=to.describeSlot(candidate.target.slot);
        validateTransferCandidate(candidate,source.item,source.count,source.stackLimit,from.limit,target.item,target.count,target.stackLimit,to.limit,
                candidate.source.playerUuid==null?0:reserved.get(candidate.source.slot),false);
        Object subject=copy(from.raw[candidate.source.slot],(int)candidate.count,source),guard=access.freeze(subject);
        Object fromSide=access.sideGuard(sourceInventory,candidate.source),toSide=access.sideGuard(targetInventory,candidate.target);
        boolean allowed=permitted(sourceInventory,targetInventory,candidate,subject,temporary);
        if(!validatePair(candidate,sourceInventory,targetInventory)||!from.unchanged(-1,null)||!to.unchanged(-1,null)||!from.unchanged(-1,null)
                ||!access.stable(guard)||!access.sideStable(sourceInventory,candidate.source,fromSide)||!access.sideStable(targetInventory,candidate.target,toSide)){
            throw failure("候选许可回调改变完整双端、访问面或隔离副本");
        }
        budget();return allowed;
    }
    private static void validateTransferCandidate(TransferIntent candidate,String sourceItem,int sourceCount,int sourceStackLimit,int sourceLimit,
            String targetItem,int targetCount,int targetStackLimit,int targetLimit,int sourceReserved,boolean generic)throws ReflectiveOperationException {
        int capacity=generic&&candidate.target.playerUuid==null?targetLimit:Math.min(targetLimit,Math.min(sourceStackLimit,targetCount==0?sourceStackLimit:targetStackLimit));
        if(!candidate.item.equals(sourceItem)||targetItem!=null&&!candidate.item.equals(targetItem)||sourceCount!=candidate.sourceBefore||targetCount!=candidate.targetBefore
                ||sourceLimit!=candidate.sourceLimit||targetLimit!=candidate.targetLimit||candidate.sourceReserved!=sourceReserved||candidate.targetReserved!=0
                ||candidate.count>64||candidate.count>sourceCount-sourceReserved||candidate.count>capacity-targetCount){throw failure("候选身份、容量或私人额度改变");}
    }

    /** 到站后的候选只读许可；不建立pending、不拆栈，也不更改未知动作证据。 */
    public boolean depositAllowed(TransferIntent candidate,TaskConfiguration config,List<Stack> before,List<Integer> reserved,
            String episode)throws ReflectiveOperationException {
        if(candidate==null||uncertain||candidate.kind!=TaskSession.Kind.DEPOSIT||!candidate.episode.equals(episode)
                ||candidate.source.playerUuid==null||candidate.target.playerUuid!=null){throw failure("存放许可候选或当前未知动作状态不符");}
        context(candidate.source);context(candidate.target);authorize(candidate,config);
        if(before==null||reserved==null||before.size()!=36||reserved.size()!=36){throw failure("存放许可缺少完整主背包与私人基线");}
        before=new ArrayList<Stack>(before);reserved=new ArrayList<Integer>(reserved);
        if(GenericInventoryPort.endpoint(candidate.target)){
            return genericDepositAllowed(candidate,before,reserved);
        }
        begin();Object source=access.inventory(candidate.source);Snapshot from=new Snapshot(source,candidate.source);
        Object target=access.inventory(candidate.target);Snapshot to=new Snapshot(target,candidate.target);
        if(source==target){throw failure("存放许可不能在同一物理库存自转移");}
        for(int i=0;i<36;i++){
            Stack baseline=before.get(i);Integer count=reserved.get(i);
            if(baseline==null||count==null||count<0||count>baseline.count
                    ||!baseline.toData().equals(from.describeSlot(i).toData())){throw failure("存放许可完整背包或私人基线改变");}
        }
        Stack originalSource=from.describeSlot(candidate.source.slot),originalTarget=to.describeSlot(candidate.target.slot);
        validateDepositCandidate(candidate,originalSource.item,originalSource.count,originalSource.stackLimit,from.limit,
                originalTarget.item,originalTarget.count,originalTarget.stackLimit,to.limit,reserved.get(candidate.source.slot),false);
        Object subject=copy(from.raw[candidate.source.slot],(int)candidate.count,originalSource),subjectGuard=access.freeze(subject);
        Object fromSide=access.sideGuard(source,candidate.source),toSide=access.sideGuard(target,candidate.target);
        boolean allowed=access.permitted(source,target,candidate,subject);
        // false也须完成全端检查；拒绝回调不能顺带改物品后被当成可忽略候选。
        if(!validatePair(candidate,source,target)||!from.unchanged(-1,null)||!to.unchanged(-1,null)||!from.unchanged(-1,null)
                ||!access.stable(subjectGuard)||!access.sideStable(source,candidate.source,fromSide)
                ||!access.sideStable(target,candidate.target,toSide)){throw failure("存放许可回调改变完整双端、访问面或副本");}
        budget();return allowed;
    }

    private boolean genericDepositAllowed(TransferIntent candidate,List<Stack> before,List<Integer> reserved)throws ReflectiveOperationException {
        if(candidate.target.inventorySlots<1){throw failure("通用存放许可必须保存明确完整布局");}
        GenericInventoryPort port=generic();port.begin();GenericInventoryPort.Frame from=port.frame(candidate.source),to=port.frame(candidate.target);
        if(from.inventory==to.inventory||from.values.size()!=36){throw failure("存放许可必须为完整主背包到独立库存");}
        for(int i=0;i<36;i++){
            Stack baseline=before.get(i);Integer count=reserved.get(i);GenericInventoryPort.Value actual=from.values.get(i);
            if(baseline==null||count==null||count<0||count>baseline.count||!java.util.Objects.equals(baseline.item,actual.item)
                    ||baseline.count!=actual.count||baseline.stackLimit!=actual.stackLimit||baseline.slotLimit!=actual.slotLimit){
                throw failure("通用存放许可完整背包或私人基线改变");}
        }
        GenericInventoryPort.Value originalSource=from.values.get(candidate.source.slot),originalTarget=to.values.get(candidate.target.slot);
        validateDepositCandidate(candidate,originalSource.item,originalSource.count,originalSource.stackLimit,from.limit,
                originalTarget.item,originalTarget.count,originalTarget.stackLimit,to.limit,reserved.get(candidate.source.slot),true);
        Object subject=port.copy(from.raw[candidate.source.slot],(int)candidate.count,originalSource),subjectGuard=port.freeze(subject);
        boolean allowed=port.permitted(from,to,subject);
        if(!port.stable(subjectGuard)||!port.matches(from,-1,null)||!port.matches(to,-1,null)||!port.matches(from,-1,null)
                ||!port.stableFrames(from,-1,to,-1)){throw failure("通用存放许可回调改变完整双端、侧面或副本");}
        return allowed;
    }

    private static void validateDepositCandidate(TransferIntent candidate,String sourceItem,int sourceCount,int sourceStackLimit,int sourceLimit,
            String targetItem,int targetCount,int targetStackLimit,int targetLimit,int sourceReserved,boolean generic)throws ReflectiveOperationException {
        int capacity=generic?targetLimit:Math.min(targetLimit,Math.min(sourceStackLimit,targetCount==0?sourceStackLimit:targetStackLimit));
        if(!candidate.item.equals(sourceItem)||targetItem!=null&&!candidate.item.equals(targetItem)
                ||sourceCount!=candidate.sourceBefore||targetCount!=candidate.targetBefore
                ||sourceLimit!=candidate.sourceLimit||targetLimit!=candidate.targetLimit||candidate.sourceReserved!=sourceReserved
                ||candidate.targetReserved!=0||candidate.count>64||candidate.count>sourceCount-sourceReserved||candidate.count>capacity-targetCount){
            throw failure("存放许可候选身份、容量或私人额度改变");}
    }

    private static boolean permitted(GenericInventoryPort port,GenericInventoryPort.Frame from,GenericInventoryPort.Frame to,
            Object subject,boolean temporary)throws ReflectiveOperationException {
        // 用相同数量的隔离副本反向询问原槽和原面。没有试写，也不把已有同种物品算成本轮可取份额。
        return port.permitted(from,to,subject)&&(!temporary||port.permitted(to,from,subject));
    }
    private boolean permitted(Object from,Object to,TransferIntent intent,Object subject,boolean temporary)throws ReflectiveOperationException {
        return access.permitted(from,to,intent,subject)&&(!temporary||access.craftSourceAllowed(to,intent.target,subject));
    }

    public TransferReceipt transfer(TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved,
            String episode,long sequence)throws ReflectiveOperationException {
        return transfer(intent,config,before,reserved,episode,sequence,false,null);
    }
    TransferReceipt transfer(TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved,
            String episode,long sequence,boolean temporary,String feedItem)throws ReflectiveOperationException {
        if(intent==null||uncertain||!intent.episode.equals(episode)||sequence<=intent.serverSequence){throw failure("物流动作代次、序号或未知结果不允许执行");}
        if(feedItem!=null&&(temporary||intent.kind!=TaskSession.Kind.FEED||!GenericInventoryPort.endpoint(intent.target)
                ||!intent.acceptedTargetItems.contains(feedItem))){throw failure("通用投料预览身份无效");}
        if(GenericInventoryPort.endpoint(intent.source)||GenericInventoryPort.endpoint(intent.target)){
            return transferGeneric(intent,config,before,reserved,episode,sequence,temporary,feedItem);
        }
        context(intent.source);context(intent.target);begin();authorize(intent,config);
        if(before==null||reserved==null||before.size()!=36||reserved.size()!=36){throw failure("物流动作缺少完整36槽与私人预留");}
        List<Stack> baseline=new ArrayList<Stack>(before);List<Integer> privateCounts=new ArrayList<Integer>(reserved);
        for(int i=0;i<36;i++){if(baseline.get(i)==null||privateCounts.get(i)==null||privateCounts.get(i)<0||privateCounts.get(i)>baseline.get(i).count){throw failure("私人预留或背包基线无效");}}
        Object source=access.inventory(intent.source);Snapshot from=new Snapshot(source,intent.source);
        // 第二端查询也可能执行外部回调；第一端先冻结，不能在回调后才建立新基线。
        Object target=access.inventory(intent.target);Snapshot to=new Snapshot(target,intent.target);
        Snapshot bag=intent.source.playerUuid!=null?from:to;
        for(int i=0;i<36;i++){if(!baseline.get(i).toData().equals(bag.describeSlot(i).toData())){throw failure("完整背包在物流派发前已改变");}}
        int sourceIndex=intent.source.slot,targetIndex=intent.target.slot;
        Stack originalSource=from.describeSlot(sourceIndex),originalTarget=to.describeSlot(targetIndex);
        if(!intent.item.equals(originalSource.item)||intent.sourceBefore!=originalSource.count||intent.targetBefore!=originalTarget.count
                ||originalTarget.item!=null&&!intent.item.equals(originalTarget.item)||intent.sourceLimit!=from.limit||intent.targetLimit!=to.limit
                ||intent.count>Math.min(originalSource.stackLimit,Math.min(originalTarget.count==0?originalSource.stackLimit:originalTarget.stackLimit,to.limit))-originalTarget.count
                ||intent.source.playerUuid!=null&&intent.sourceReserved!=privateCounts.get(sourceIndex)
                ||intent.source.playerUuid==null&&intent.sourceReserved!=0){throw failure("真实双端身份、容量或私人预留与pending不符");}
        Object sourceLimit=access.freezeLimit(from.raw[sourceIndex],originalSource.stackLimit);
        Object targetLimit=originalTarget.count==0?null:access.freezeLimit(to.raw[targetIndex],originalTarget.stackLimit);
        Object subject=copy(from.raw[sourceIndex],(int)intent.count,originalSource);
        Object subjectGuard=access.freeze(subject);
        Object fromSide=access.sideGuard(source,intent.source),toSide=access.sideGuard(target,intent.target);
        boolean allowed=permitted(source,target,intent,subject,temporary);
        if(!allowed&&!temporary||!access.stable(subjectGuard)){throw failure("真实槽插取规则、侧面或玩家权限拒绝");}
        Object remaining=copy(from.raw[sourceIndex],(int)intent.sourceExpectedAfter,originalSource);
        Object inserted=copy(from.raw[sourceIndex],(int)intent.targetExpectedAfter,originalSource);
        Object remainingGuard=access.freeze(remaining),insertedGuard=access.freeze(inserted);
        boolean furnaceOutput=isFurnace(intent.source)&&intent.source.slot==2;
        boolean gtOutput=isGt(intent.source)&&intent.source.slot==GtSteamFurnaceInventory.OUTPUT_SLOT;
        Object outputSlot=furnaceOutput?access.outputSlot(source):null;
        if(!validatePair(intent,source,target)
                ||!from.unchanged(-1,null)||!to.unchanged(-1,null)||!access.stable(subjectGuard)
                ||!access.stable(remainingGuard)||!access.stable(insertedGuard)||!access.stableLimit(sourceLimit)
                ||targetLimit!=null&&!access.stableLimit(targetLimit)||!access.sideStable(source,intent.source,fromSide)
                ||!access.sideStable(target,intent.target,toSide)||furnaceOutput&&!access.outputStable(outputSlot,source)){throw failure("首次库存写入前原始双端、全背包或权限上下文变化");}
        budget();
        if(!allowed){throw new StorageRejectedException();}
        // 从第一次原生写/拆栈尝试起，异常一律保留证据，不猜测回滚或重发XP/物品动作。
        uncertain=true;attempted=new Snapshot[]{from,to};attemptedSlot=outputSlot;sourceCandidate=remaining;targetCandidate=inserted;
        Object pickedGuard=null;
        try {
            if(furnaceOutput) {
                picked=access.decr(outputSlot,(int)intent.count);
                pickedGuard=access.freeze(picked);
                if(!access.equivalent(picked,subject)||!access.stable(subjectGuard)
                        ||!from.unchanged(sourceIndex,remaining)||!to.unchanged(-1,null)||!access.outputStable(outputSlot,source)){throw failure("原生输出拆栈与完整即时库存不守恒");}
                access.pickup(outputSlot,picked);
                if(!access.stable(pickedGuard)||!access.stable(subjectGuard)||!access.equivalent(picked,subject)
                        ||!from.unchanged(sourceIndex,remaining)||!to.unchanged(-1,null)||!access.outputStable(outputSlot,source)){throw failure("原生输出回调改变取出栈、私人背包或库存");}
            }else if(gtOutput) {
                // 精确GT库存拆栈自身完成通知；不借SlotFurnace伪造XP或原版熔炼事件。
                picked=access.decrInventory(source,sourceIndex,(int)intent.count);pickedGuard=access.freeze(picked);
                if(!access.equivalent(picked,subject)||!access.stable(subjectGuard)
                        ||!from.unchanged(sourceIndex,remaining)||!to.unchanged(-1,null)){
                    throw failure("GT原生库存拆栈与完整即时双端不守恒");
                }
            }else{access.put(source,sourceIndex,remaining);}
            access.put(target,targetIndex,inserted);
            if(!from.unchanged(sourceIndex,remaining)||!to.unchanged(targetIndex,inserted)
                    ||!access.stable(remainingGuard)||!access.stable(insertedGuard)){throw failure("库存转移即时双端或私人背包不守恒");}
            access.dirty(source,target);
            if(!validatePair(intent,source,target)
                    ||!from.unchanged(sourceIndex,remaining)||!to.unchanged(targetIndex,inserted)
                    ||!access.stable(remainingGuard)||!access.stable(insertedGuard)||!access.stable(subjectGuard)
                    ||!access.stableLimit(sourceLimit)||targetLimit!=null&&!access.stableLimit(targetLimit)
                    ||!access.sideStable(source,intent.source,fromSide)||!access.sideStable(target,intent.target,toSide)
                    ||gtOutput&&(!access.stable(pickedGuard)||!access.equivalent(picked,subject))
                    ||furnaceOutput&&(!access.equivalent(picked,subject)||!access.outputStable(outputSlot,source))){throw failure("库存通知后双端、完整背包或物理上下文变化");}
            TransferReceipt receipt=new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,
                    intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
            uncertain=false;attempted=null;picked=null;attemptedSlot=null;sourceCandidate=null;targetCandidate=null;return receipt;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){throw new ReflectiveOperationException("物流动作已尝试，结果待确认；不得重发或盲回滚",error);}
    }

    private GenericInventoryPort generic()throws ReflectiveOperationException {if(generic==null){throw failure("缺少当前通用库存能力端口");}return generic;}
    private TransferReceipt transferGeneric(TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved,
            String episode,long sequence,boolean temporary,String feedItem)throws ReflectiveOperationException {
        if(GenericInventoryPort.endpoint(intent.source)&&intent.source.inventorySlots<1
                ||GenericInventoryPort.endpoint(intent.target)&&intent.target.inventorySlots<1){
            throw failure("通用执行端点必须保存明确完整布局，发现端点不能执行");
        }
        context(intent.source);context(intent.target);authorize(intent,config);GenericInventoryPort port=generic();port.begin();
        if(before==null||reserved==null||before.size()!=36||reserved.size()!=36){throw failure("通用物流缺少完整主背包与私人预留");}
        List<Stack> baseline=new ArrayList<Stack>(before);List<Integer> privateCounts=new ArrayList<Integer>(reserved);
        GenericInventoryPort.Frame from=committingRead==null?port.frame(intent.source):committingRead.first;
        // 第一端完整语义基线先于第二端查询，第二端回调不能悄悄更新首端基线。
        GenericInventoryPort.Frame to=committingRead==null?port.frame(intent.target):committingRead.second,bag=intent.source.playerUuid!=null?from:to;
        if(from.inventory==to.inventory){throw failure("通用物流不能在同一物理库存自转移");}
        if(bag.values.size()!=36){throw failure("通用物流玩家主背包不是36槽");}
        for(int i=0;i<36;i++){
            Stack original=baseline.get(i);Integer privateCount=privateCounts.get(i);GenericInventoryPort.Value current=bag.values.get(i);
            if(original==null||privateCount==null||privateCount<0||privateCount>original.count
                    ||!java.util.Objects.equals(original.item,current.item)||original.count!=current.count||original.slotLimit!=current.slotLimit||original.stackLimit!=current.stackLimit){
                throw failure("通用物流完整主背包或私人基线改变");
            }
        }
        int source=intent.source.slot,target=intent.target.slot;
        GenericInventoryPort.Value originalSource=from.values.get(source),originalTarget=to.values.get(target);
        int destinationLimit=intent.target.playerUuid==null?to.limit:Math.min(to.limit,originalSource.stackLimit);
        // 专服已在本次搬运内预览 GT 归一化结果，余量、再次预览与实际写入必须一致。
        String expectedRemainder=feedItem==null?intent.item:feedItem;
        if(!intent.item.equals(originalSource.item)||originalSource.count!=intent.sourceBefore||originalTarget.count!=intent.targetBefore
                ||originalTarget.item!=null&&!expectedRemainder.equals(originalTarget.item)||from.limit!=intent.sourceLimit||to.limit!=intent.targetLimit
                ||intent.count>64||intent.count>originalSource.count||intent.count>destinationLimit-originalTarget.count
                ||intent.source.playerUuid!=null&&(intent.sourceReserved!=privateCounts.get(source)||intent.count>originalSource.count-privateCounts.get(source))
                ||intent.source.playerUuid==null&&intent.sourceReserved!=0||intent.targetReserved!=0){throw failure("通用物流pending数量、容量或私人额度不符");}
        Object subject=port.copy(from.raw[source],(int)intent.count,originalSource),subjectGuard=port.freeze(subject);
        Object remaining=port.copy(from.raw[source],(int)intent.sourceExpectedAfter,originalSource);
        Object inserted=port.copy(from.raw[source],(int)intent.targetExpectedAfter,originalSource);
        if(intent.kind==TaskSession.Kind.FEED&&inserted!=null){
            inserted=GenericInventoryPort.unifyFeedCopy(to.inventory,inserted,inserted.getClass());
        }
        Object remainingGuard=port.freeze(remaining),insertedGuard=port.freeze(inserted);
        GenericInventoryPort.Value sourceAfter=originalSource.withCount((int)intent.sourceExpectedAfter);
        GenericInventoryPort.Value targetAfter=inserted==null?new GenericInventoryPort.Value(null,0,originalSource.stackLimit,to.limit)
                :port.describe(inserted,to.limit);
        if(targetAfter.count!=intent.targetExpectedAfter||!intent.acceptedTargetItems.contains(targetAfter.item)
                ||feedItem!=null&&!feedItem.equals(targetAfter.item)
                ||targetAfter.slotLimit!=intent.targetLimit){throw failure("GT原生归一化后的投料身份不在写前冻结的同槽候选内");}
        // GT 同槽续投按背包原料核提取，按已预览的实际新增栈核机器插入，不能用合堆总量询问权限。
        boolean allowed;
        if(feedItem!=null&&originalTarget.count>0&&!intent.item.equals(feedItem)){
            Object addition=port.copy(inserted,(int)intent.count,targetAfter),guard=port.freeze(addition);
            allowed=port.permitted(from,to,subject,addition)&&port.stable(guard);
        }else{allowed=permitted(port,from,to,subject,temporary);}
        if(!allowed&&!temporary||!port.stable(subjectGuard)||!port.stable(remainingGuard)||!port.stable(insertedGuard)
                ||!port.matches(from,-1,null)||!port.matches(to,-1,null)||!port.matches(from,-1,null)||!port.stableFrames(from,-1,to,-1)){
            throw failure("通用物流首次写入前权限、侧面、完整双端或副本改变");
        }
        if(!allowed){port.checkBudget();throw new StorageRejectedException();}
        // Runtime已先落pending；从正规拆栈尝试起保留全部双端及持有栈事实，未知不得重发。
        uncertain=true;genericAttempted=new GenericInventoryPort.Frame[]{from,to};sourceCandidate=remaining;targetCandidate=inserted;
        try {
            picked=port.extract(from,(int)intent.count);Object pickedGuard=port.freeze(picked);
            GenericInventoryPort.Value actual=port.describe(picked,from.limit);
            if(actual.count!=intent.count||!intent.item.equals(actual.item)||actual.stackLimit!=originalSource.stackLimit
                    ||!port.stable(subjectGuard)||!port.matches(from,source,sourceAfter)||!port.matches(to,-1,null)||!port.matches(from,source,sourceAfter)
                    ||!port.stableFrames(from,source,to,-1)){
                throw failure("通用原生拆栈返回值与完整双端不守恒");
            }
            port.insert(to,inserted);
            // 仅投料可接受写前已冻结的同槽候选身份，GT setter可能原地归一化 inserted。
            GenericInventoryPort.Value insertedAfter=port.describe(inserted,to.limit);
            GenericInventoryPort.Frame insertedTarget=port.frame(to.endpoint);
            GenericInventoryPort.Value observedTarget=insertedTarget.values.get(target);
            Object insertedAfterGuard=port.freeze(inserted);
            if(insertedAfter.count!=intent.targetExpectedAfter||!intent.acceptedTargetItems.contains(insertedAfter.item)
                    ||feedItem!=null&&!feedItem.equals(insertedAfter.item)
                    ||insertedAfter.slotLimit!=intent.targetLimit
                    ||!insertedAfter.equals(observedTarget)||!port.stable(insertedAfterGuard)
                    ||!port.stable(pickedGuard)||!port.stable(subjectGuard)||!port.stable(remainingGuard)
                    ||!port.matches(from,source,sourceAfter)||!port.matches(to,target,insertedAfter)||!port.matches(from,source,sourceAfter)
                    ||!port.stableFrames(from,source,to,target)){
                throw failure("通用库存写入后完整双端或持有栈不守恒");
            }
            targetAfter=insertedAfter;
            port.dirty(from,to);
            if(!port.stable(pickedGuard)||!port.stable(subjectGuard)||!port.stable(remainingGuard)||!port.stable(insertedAfterGuard)
                    ||!port.matches(from,source,sourceAfter)||!port.matches(to,target,targetAfter)||!port.matches(from,source,sourceAfter)
                    ||!port.stableFrames(from,source,to,target)){
                throw failure("通用库存通知后完整双端、private或身份变化");
            }
            TransferReceipt receipt=new TransferReceipt(intent,episode,sequence,sourceAfter.item,sourceAfter.count,
                    targetAfter.item,targetAfter.count,baseline);
            uncertain=false;genericAttempted=null;picked=null;sourceCandidate=null;targetCandidate=null;return receipt;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            LOG.warn("通用物流写入回执核对失败 actionId="+intent.actionId+" item="+intent.item
                    +" acceptedTargetItemCount="+intent.acceptedTargetItems.size()+" target="+intent.target.toData(),error);
            throw new ReflectiveOperationException("通用物流已尝试，结果待确认；不得回滚或重发",error);
        }
    }

    private boolean validatePair(TransferIntent intent,Object source,Object target)throws ReflectiveOperationException {
        // 背包布局/版本查询可执行外部代码；最后认证真实方块，之后只走无物品回调的原字段守卫。
        return intent.source.playerUuid!=null
                ?access.inventory(intent.source)==source&&access.inventory(intent.target)==target
                :access.inventory(intent.target)==target&&access.inventory(intent.source)==source;
    }

    private void authorize(TransferIntent intent,TaskConfiguration config)throws ReflectiveOperationException {
        if(config==null||!worldKey.equals(config.worldKey)||intent.bindingRevision!=config.bindingRevision
                ||(intent.source.playerUuid==null)==(intent.target.playerUuid==null)){throw failure("物流配置修订或物理两端形状不符");}
        Role sourceRole,targetRole;
        switch(intent.kind) {
            case TAKE:case CARRIER_TAKE:case SOURCE_COLLECT:sourceRole=Role.SOURCE;targetRole=Role.BACKPACK;break;
            case FEED:sourceRole=Role.BACKPACK;targetRole=Role.INPUT;break;
            case INPUT_CLEANUP:sourceRole=Role.INPUT;targetRole=Role.BACKPACK;break;
            case COLLECT:sourceRole=Role.OUTPUT;targetRole=Role.BACKPACK;break;
            case RETURN:sourceRole=Role.RETURN;targetRole=Role.BACKPACK;break;
            case DEPOSIT:sourceRole=Role.BACKPACK;targetRole=Role.DEPOSIT;break;
            case CARRIER_RETURN:sourceRole=Role.BACKPACK;targetRole=Role.SOURCE;break;
            default:throw failure("不是库存物流动作");
        }
        boolean found=false;
        for(TaskConfiguration.Binding binding:config.bindings) {
            if(binding.role!=sourceRole||!binding.endpoint.toData().equals(intent.source.toData())){continue;}
            boolean target=false;boolean[] main=new boolean[36];String player=null;
            for(TaskConfiguration.Binding other:config.bindings) {
                if(other.stepNodeId!=binding.stepNodeId){continue;}
                if(other.role==targetRole&&other.endpoint.toData().equals(intent.target.toData())){target=true;}
                if(other.role==Role.BACKPACK) {
                    Endpoint e=other.endpoint;context(e);
                    if(e.playerUuid==null||e.slot>=36||main[e.slot]||player!=null&&!player.equals(e.physicalInventoryId())){throw failure("同节点完整背包不唯一");}
                    main[e.slot]=true;player=e.physicalInventoryId();
                }
            }
            if(target){for(boolean slot:main){if(!slot){throw failure("同节点缺少完整背包绑定");}}found=true;break;}
        }
        if(!found){throw failure("物流两端没有同节点明确角色绑定");}
    }
    private void context(Endpoint e)throws ReflectiveOperationException {
        if(Thread.currentThread()!=owner||e==null||!worldKey.equals(e.worldKey)||e.adapterVersion!=1
                ||!(e.playerUuid!=null&&NearbyInventoryAdapter.BACKPACK.equals(e.adapter)&&e.slot<36&&e.side==-1
                ||e.playerUuid==null&&NearbyInventoryAdapter.CHEST.equals(e.adapter)&&e.slot<27&&e.side==-1
                ||e.playerUuid==null&&isFurnace(e)&&(e.slot==0&&e.side==1||e.slot==2&&e.side==0)
                ||GenericInventoryPort.endpoint(e)
                ||GtSteamFurnaceInventory.logisticsEndpoint(e))){throw failure("物流线程、世界或适配端点不符");}
    }
    private static boolean isFurnace(Endpoint e){return FurnaceReader.ADAPTER.equals(e.adapter);}
    private static boolean isGt(Endpoint e){return GtSteamFurnaceInventory.ADAPTER.equals(e.adapter);}
    private Stack describe(Object raw,int limit)throws ReflectiveOperationException {
        Object guard=access.freeze(raw);Stack value=access.describe(raw,limit);budget();
        if(value==null||!access.stable(guard)){throw failure("物品描述回调改变原栈");}return value;
    }
    private Object copy(Object raw,int count,Stack expected)throws ReflectiveOperationException {
        Object guard=access.freeze(raw);Object value=access.copy(raw,count);Stack actual=describe(value,expected.slotLimit);
        if(!access.stable(guard)||(count==0?value!=null:value==raw||actual.count!=count||!expected.item.equals(actual.item)||actual.stackLimit!=expected.stackLimit)){throw failure("原生复制不能保留完整物品或数量");}return value;
    }
    private void begin(){started=access.nanoTime();work=0;slowLogged=false;}
    private void budget()throws ReflectiveOperationException {
        if(++work>4096){throw failure("物流结构工作预算超限");}
        long elapsed=access.nanoTime()-started;
        if(elapsed>50000000L&&!slowLogged){slowLogged=true;LOG.warn("event=inventory_logistics_atomic_slow elapsedNs={} work={}",elapsed,work);}
    }
    private final class Snapshot {
        final Object inventory,inventoryGuard;final Endpoint endpoint;final Object[] array,raw,guards;final int limit;
        Snapshot(Object inventory,Endpoint endpoint)throws ReflectiveOperationException {
            this.inventory=inventory;this.endpoint=endpoint;inventoryGuard=access.inventoryGuard(inventory,endpoint);array=access.slots(inventory);int size=access.slotCount(inventory);
            if(array==null||size<1||size>36||array.length<size||endpoint.slot>=size){throw failure("物理库存布局不完整");}
            raw=Arrays.copyOf(array,size);guards=new Object[size];for(int i=0;i<size;i++){guards[i]=access.freeze(raw[i]);}
            limit=access.limit(inventory);if(limit<1||limit>64){throw failure("库存槽上限未适配");}
        }
        Stack describeSlot(int slot)throws ReflectiveOperationException {
            // 整体快照只核物品与数量是否被旁路修改，容量证明仅用于本次实际搬运的两端。
            return describe(raw[slot],limit);
        }
        boolean unchanged(int changed,Object expected)throws ReflectiveOperationException {
            if(!access.context(inventory,endpoint)||!access.inventoryStable(inventory,endpoint,inventoryGuard)||access.slots(inventory)!=array){return false;}
            for(int i=0;i<raw.length;i++) {
                if(i==changed){if(!access.equivalent(array[i],expected)){return false;}}
                else if(array[i]!=raw[i]||!access.stable(guards[i])){return false;}
            }return access.inventoryStable(inventory,endpoint,inventoryGuard);
        }
    }
    interface Access {
        default long nanoTime(){return System.nanoTime();}
        Object inventory(Endpoint endpoint)throws ReflectiveOperationException;
        Object[] slots(Object inventory)throws ReflectiveOperationException;
        int slotCount(Object inventory)throws ReflectiveOperationException;
        int limit(Object inventory)throws ReflectiveOperationException;
        Stack describe(Object stack,int limit)throws ReflectiveOperationException;
        Object freeze(Object stack)throws ReflectiveOperationException;
        boolean stable(Object guard)throws ReflectiveOperationException;
        Object freezeLimit(Object stack,int expected)throws ReflectiveOperationException;
        boolean stableLimit(Object guard)throws ReflectiveOperationException;
        Object copy(Object stack,int count)throws ReflectiveOperationException;
        boolean equivalent(Object first,Object second)throws ReflectiveOperationException;
        Object sideGuard(Object inventory,Endpoint endpoint)throws ReflectiveOperationException;
        boolean sideStable(Object inventory,Endpoint endpoint,Object guard)throws ReflectiveOperationException;
        boolean permitted(Object source,Object target,TransferIntent intent,Object subject)throws ReflectiveOperationException;
        default boolean craftSourceAllowed(Object inventory,Endpoint endpoint,Object subject)throws ReflectiveOperationException{return false;}
        boolean context(Object inventory,Endpoint endpoint)throws ReflectiveOperationException;
        default Object inventoryGuard(Object inventory,Endpoint endpoint)throws ReflectiveOperationException{return null;}
        default boolean inventoryStable(Object inventory,Endpoint endpoint,Object guard)throws ReflectiveOperationException{return true;}
        Object outputSlot(Object inventory)throws ReflectiveOperationException;
        boolean outputStable(Object slot,Object inventory)throws ReflectiveOperationException;
        Object decr(Object slot,int count)throws ReflectiveOperationException;
        default Object decrInventory(Object inventory,int slot,int count)throws ReflectiveOperationException {
            throw new UnsupportedOperationException("原生机器库存拆栈未适配");
        }
        void pickup(Object slot,Object actual)throws ReflectiveOperationException;
        void put(Object inventory,int slot,Object stack)throws ReflectiveOperationException;
        void dirty(Object source,Object target)throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        final Object player,world,bag,uuid,capabilities;
        final String worldKey;
        final Class<?> playerType,stackType,inventoryType,slotType,furnaceType;
        final NearbyInventoryAdapter.ReflectiveAccess ordinary;
        final FurnaceReader.ReflectiveAccess furnace;
        private GtSteamFurnaceInventory gt;
        private InteractionReach.Pose pose;
        ReflectiveAccess(Object player,String worldKey)throws ReflectiveOperationException {
            this.worldKey=worldKey;
            this.player=player;playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");
            if(player==null||player.getClass()!=Class.forName("net.minecraft.entity.player.EntityPlayerMP")){throw failure("只认证原生服务端玩家");}
            ordinary=new NearbyInventoryAdapter.ReflectiveAccess(player);furnace=new FurnaceReader.ReflectiveAccess(player);
            world=field(player,"worldObj","field_70170_p");bag=field(player,"inventory","field_71071_by");uuid=field(player,"entityUniqueID","field_96093_i");
            capabilities=field(player,"capabilities","field_71075_bZ");
            if(uuid==null||uuid.getClass()!=java.util.UUID.class||capabilities==null||capabilities.getClass()!=Class.forName("net.minecraft.entity.player.PlayerCapabilities")){throw failure("原生玩家身份或能力布局未认证");}
            stackType=Class.forName("net.minecraft.item.ItemStack");inventoryType=Class.forName("net.minecraft.inventory.IInventory");
            slotType=Class.forName("net.minecraft.inventory.Slot");furnaceType=Class.forName("net.minecraft.tileentity.TileEntityFurnace");
        }
        @Override public Object inventory(Endpoint e)throws ReflectiveOperationException {
            if(field(player,"worldObj","field_70170_p")!=world||integer(field(player,"dimension","field_71093_bK"))!=e.dimension
                    ||Boolean.TRUE.equals(field(world,"isRemote","field_72995_K"))){throw failure("库存读之前真实世界或维度已变化");}
            if(e.playerUuid==null){pose=InteractionReach.pose(player);}
            Object inventory;
            if(isFurnace(e)) {
                if(!furnace.loaded(world,e)){throw failure("配置炉未加载");}
                inventory=furnace.tile(world,e);
                if(inventory==null||inventory.getClass()!=furnaceType||furnace.size(inventory)!=3||!furnace.usable(inventory)
                        ||!furnace.reachable(e)){throw failure("配置炉类型、距离或库存权限不符");}
                Endpoint main=Endpoint.player(e.worldKey,e.dimension,uuid.toString(),NearbyInventoryAdapter.BACKPACK,1,0);ordinary.inventory(main);
                if(!furnace.loaded(world,e)||furnace.tile(world,e)!=inventory){throw failure("库存权限回调后炉已替换或卸载");}
            }else if(isGt(e)) {
                // 背包布局可能调用扩展模组；先完成它，再最后认证真实机器及原权限。
                Endpoint main=Endpoint.player(e.worldKey,e.dimension,uuid.toString(),NearbyInventoryAdapter.BACKPACK,1,0);ordinary.inventory(main);
                inventory=gt().inventory(e);
            }else{inventory=ordinary.inventory(e);}
            if(e.playerUuid==null&&(!furnace.loaded(world,e)||furnace.tile(world,e)!=inventory)){throw failure("最终物理库存已卸载或替换");}
            if(!context(inventory,e)){throw failure("真实库存上下文已变化");}return inventory;
        }
        @Override public Object[] slots(Object inventory)throws ReflectiveOperationException {
            if(inventory==bag){return nativeArray(field(bag,"mainInventory","field_70462_a"));}
            if(inventory.getClass()==furnaceType){return FurnaceReader.nativeSlots(inventory,stackType);}
            if(inventory.getClass().getName().equals("gregtech.api.metatileentity.BaseMetaTileEntity")){return gt().slots(inventory);}
            if(inventory.getClass()!=Class.forName("net.minecraft.tileentity.TileEntityChest")){throw failure("未知物理库存实现");}
            Object[] result=nativeArray(field(inventory,"chestContents","field_145985_p"));
            // 本版普通箱原数组可能预分配36，但实际IInventory合法槽仍只有27。
            if(result.length<27||result.length>36){throw failure("单箱原数组长度未认证");}return result;
        }
        private Object[] nativeArray(Object value)throws ReflectiveOperationException {
            if(value==null||value.getClass()!=java.lang.reflect.Array.newInstance(stackType,0).getClass()){throw failure("原生库存数组类型不符");}return (Object[])value;
        }
        @Override public int slotCount(Object inventory){return inventory==bag?36:inventory.getClass()==furnaceType?3:inventory.getClass().getName().equals("gregtech.api.metatileentity.BaseMetaTileEntity")?GtSteamFurnaceInventory.SLOT_COUNT:27;}
        @Override public int limit(Object inventory)throws ReflectiveOperationException {return integer(call(inventory,new Class<?>[0],new Object[0],"getInventoryStackLimit","func_70297_j_"));}
        @Override public Stack describe(Object value,int limit)throws ReflectiveOperationException {Map<String,Object> data=furnace.item(value);return new Stack((String)data.get("identity"),integer(data.get("count")),integer(data.get("stackLimit")),limit);}
        @Override public Object freeze(Object value)throws ReflectiveOperationException {return furnace.freeze(value);}
        @Override public boolean stable(Object guard)throws ReflectiveOperationException {return furnace.stable(guard);}
        @Override public Object freezeLimit(Object value,int expected)throws ReflectiveOperationException {return new FurnaceFeedAdapter.StackLimitState(value,stackType,Class.forName("net.minecraft.item.Item"),expected);}
        @Override public boolean stableLimit(Object guard)throws ReflectiveOperationException {return ((FurnaceFeedAdapter.StackLimitState)guard).unchanged();}
        @Override public Object copy(Object value,int count)throws ReflectiveOperationException {
            if(count==0){return null;}Object result=furnace.copy(value);Object tag=field(value,"stackTagCompound","field_77990_d");
            if(tag!=null&&field(result,"stackTagCompound","field_77990_d")==tag){throw failure("原生copy共享可变NBT根");}
            rawField(result,"stackSize","field_77994_a").setInt(result,count);return result;
        }
        @Override public boolean equivalent(Object first,Object second)throws ReflectiveOperationException {
            if(first==null||second==null){return first==second;}
            FurnaceReader.NativeStackState a=(FurnaceReader.NativeStackState)freeze(first),b=(FurnaceReader.NativeStackState)freeze(second);
            Object da=field(first,"delegate"),db=field(second,"delegate");
            return a.item==b.item&&a.count==b.count&&a.damage==b.damage&&java.util.Objects.equals(a.tagCopy,b.tagCopy)
                    &&field(da,"referant")==field(db,"referant")&&a.unchanged()&&b.unchanged();
        }
        @Override public Object sideGuard(Object inventory,Endpoint e)throws ReflectiveOperationException {
            if(isGt(e)){return gt().sideGuard(inventory,e);}
            if(!isFurnace(e)){return null;}int[] raw=furnace.accessible(inventory,e.side);
            if(raw==null||raw.length<1||raw.length>3){throw failure("真实侧槽布局无效");}
            boolean found=false;for(int slot:raw){found|=slot==e.slot;}if(!found){throw failure("配置侧面不可访问物理槽");}
            return new SideState(inventory,e.side,raw);
        }
        @Override public boolean sideStable(Object inventory,Endpoint e,Object guard)throws ReflectiveOperationException {return isGt(e)?gt().stable(guard):guard==null||((SideState)guard).unchanged();}
        @Override public boolean permitted(Object source,Object target,TransferIntent tx,Object subject)throws ReflectiveOperationException {
            Object from=slotType.getConstructor(inventoryType,int.class,int.class,int.class).newInstance(source,tx.source.slot,0,0);
            Object to=slotType.getConstructor(inventoryType,int.class,int.class,int.class).newInstance(target,tx.target.slot,0,0);
            if(!Boolean.TRUE.equals(call(from,new Class<?>[]{playerType},new Object[]{player},"canTakeStack","func_82869_a"))
                    ||!Boolean.TRUE.equals(call(to,new Class<?>[]{stackType},new Object[]{subject},"isItemValid","func_75214_a"))
                    ||!Boolean.TRUE.equals(call(target,new Class<?>[]{int.class,stackType},new Object[]{tx.target.slot,subject},"isItemValidForSlot","func_94041_b"))){return false;}
            if(isFurnace(tx.source)&&!furnace.extract(source,tx.source.slot,subject,tx.source.side)
                    ||isFurnace(tx.target)&&!furnace.insert(target,tx.target.slot,subject,tx.target.side)){return false;}
            if(isGt(tx.source)&&!gt().extract(source,tx.source,subject)||isGt(tx.target)&&!gt().insert(target,tx.target,subject)){return false;}
            Endpoint block=tx.source.playerUuid==null?tx.source:tx.target;
            return mayEdit(block,subject);
        }
        @Override public boolean craftSourceAllowed(Object inventory,Endpoint endpoint,Object subject)throws ReflectiveOperationException {
            Object slot=slotType.getConstructor(inventoryType,int.class,int.class,int.class).newInstance(inventory,endpoint.slot,0,0);
            return Boolean.TRUE.equals(call(slot,new Class<?>[]{playerType},new Object[]{player},"canTakeStack","func_82869_a"))
                    &&(!isFurnace(endpoint)||furnace.extract(inventory,endpoint.slot,subject,endpoint.side))
                    &&(!isGt(endpoint)||gt().extract(inventory,endpoint,subject))&&mayEdit(endpoint,subject);
        }
        private boolean mayEdit(Endpoint block,Object subject)throws ReflectiveOperationException {
            return Boolean.TRUE.equals(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,stackType},
                    new Object[]{block.x,block.y,block.z,block.side<0?1:block.side,subject},"canPlayerEdit","func_82247_a"));
        }
        @Override public boolean context(Object inventory,Endpoint e)throws ReflectiveOperationException {
            if(field(player,"worldObj","field_70170_p")!=world||field(player,"inventory","field_71071_by")!=bag
                    ||field(player,"entityUniqueID","field_96093_i")!=uuid||integer(field(player,"dimension","field_71093_bK"))!=e.dimension
                    ||Boolean.TRUE.equals(field(world,"isRemote","field_72995_K"))||field(player,"capabilities","field_71075_bZ")!=capabilities
                    ||!Boolean.TRUE.equals(field(capabilities,"allowEdit","field_75099_e"))||field(bag,"itemStack","field_70457_g")!=null
                    ||field(player,"openContainer","field_71070_bA")!=field(player,"inventoryContainer","field_71069_bz")){return false;}
            if(e.playerUuid!=null){return inventory==bag&&e.playerUuid.equals(uuid.toString());}
            return pose!=null&&pose.unchanged(player)&&field(inventory,"worldObj","field_145850_b")==world
                    &&!Boolean.TRUE.equals(field(inventory,"tileEntityInvalid","field_145846_f"))
                    &&integer(field(inventory,"xCoord","field_145851_c"))==e.x&&integer(field(inventory,"yCoord","field_145848_d"))==e.y
                    &&integer(field(inventory,"zCoord","field_145849_e"))==e.z;
        }
        @Override public Object outputSlot(Object inventory)throws ReflectiveOperationException {
            Class<?> type=Class.forName("net.minecraft.inventory.SlotFurnace");Object result=type.getConstructor(playerType,inventoryType,int.class,int.class,int.class).newInstance(player,inventory,2,0,0);
            if(result.getClass()!=type||!outputStable(result,inventory)){throw failure("原生炉输出槽映射不符");}return result;
        }
        @Override public Object inventoryGuard(Object inventory,Endpoint endpoint)throws ReflectiveOperationException {return isGt(endpoint)?gt().guard(inventory,endpoint):null;}
        @Override public boolean inventoryStable(Object inventory,Endpoint endpoint,Object guard)throws ReflectiveOperationException {return !isGt(endpoint)||gt().stable(guard);}
        @Override public Object decrInventory(Object inventory,int slot,int count)throws ReflectiveOperationException {return gt().decr(inventory,slot,count);}
        private GtSteamFurnaceInventory gt()throws ReflectiveOperationException {
            if(gt==null){gt=new GtSteamFurnaceInventory(player,worldKey);}return gt;
        }
        @Override public boolean outputStable(Object slot,Object inventory)throws ReflectiveOperationException {
            return slot!=null&&slot.getClass()==Class.forName("net.minecraft.inventory.SlotFurnace")
                    &&field(slot,"inventory","field_75224_c")==inventory&&integer(field(slot,"slotIndex","field_75225_a"))==2;
        }
        @Override public Object decr(Object slot,int count)throws ReflectiveOperationException {return call(slot,new Class<?>[]{int.class},new Object[]{count},"decrStackSize","func_75209_a");}
        @Override public void pickup(Object slot,Object actual)throws ReflectiveOperationException {call(slot,new Class<?>[]{playerType,stackType},new Object[]{player,actual},"onPickupFromSlot","func_82870_a");}
        @Override public void put(Object inventory,int slot,Object stack)throws ReflectiveOperationException {call(inventory,new Class<?>[]{int.class,stackType},new Object[]{slot,stack},"setInventorySlotContents","func_70299_a");}
        @Override public void dirty(Object source,Object target)throws ReflectiveOperationException {ordinary.dirty(source,target);}
    }
    private static final class SideState {
        final Field field;final int[] raw,values;
        SideState(Object furnace,int side,int[] raw)throws ReflectiveOperationException {
            field=rawField(furnace,side==1?"slots_top":"slots_bottom",side==1?"field_145962_k":"field_145959_l");
            if(field.getDeclaringClass()!=furnace.getClass()||field.getType()!=int[].class||!Modifier.isStatic(field.getModifiers())||!Modifier.isFinal(field.getModifiers())||field.get(null)!=raw){throw failure("原生侧槽字段与接口不符");}
            this.raw=raw;values=raw.clone();
        }
        boolean unchanged()throws IllegalAccessException {return field.get(null)==raw&&Arrays.equals(raw,values);}
    }
    private static ReflectiveOperationException failure(String message){return new ReflectiveOperationException(message);}
    private static int integer(Object value)throws ReflectiveOperationException {if(!(value instanceof Integer)){throw failure("原生整数类型不符");}return (Integer)value;}
    private static Field rawField(Object object,String...names)throws ReflectiveOperationException {
        for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass()){for(String name:names){try{Field result=type.getDeclaredField(name);result.setAccessible(true);return result;}catch(NoSuchFieldException absent){/* 精确本版字段别名。 */}}}throw new NoSuchFieldException(names[0]);
    }
    private static Object field(Object object,String...names)throws ReflectiveOperationException {return rawField(object,names).get(object);}
    private static Object call(Object object,Class<?>[] types,Object[] args,String...names)throws ReflectiveOperationException {
        for(String name:names){try{Method method=object.getClass().getMethod(name,types);return method.invoke(object,args);}catch(NoSuchMethodException absent){/* 精确本版方法别名。 */}}throw new NoSuchMethodException(names[0]);
    }
}
