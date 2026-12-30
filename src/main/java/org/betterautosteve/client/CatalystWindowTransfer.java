package org.betterautosteve.client;

import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystLedger.Debt;
import org.betterautosteve.task.CatalystRouteBindings.Stage;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import static org.betterautosteve.task.SerialRouteRun.Progress;

/** 一次原生槽搬运的服务端生命周期和客户端确认。 */
final class CatalystWindowTransfer {
    /** 仅在未派发、原请求已结清且原生窗口双端关闭后通知调用方重新检索。 */
    static final class BackpackReselect extends Exception {
        private static final long serialVersionUID=1L;
        BackpackReselect(){super("原生搬运尚未执行，重新选择背包槽");}
    }

    interface Journal {
        /** 写前保存原请求，成功时以含原请求的实物回执结算。 */
        Future<Void> write(Map<String,Object> request,Map<String,Object> receipt)throws Exception;
    }

    interface Approach {
        boolean reach(Endpoint station)throws Exception;
    }

    volatile ConfigurationRead.Request request;
    final long generation;
    final Endpoint endpoint;
    private final Debt permit;
    private final Stage stage;
    private final String identity;
    private final boolean install;
    private final int backpackSlot,amount;
    private final String action=UUID.randomUUID().toString();
    private long created=System.nanoTime();
    volatile boolean armed,released,failedByClient;
    volatile int clientWindowId;
    volatile NativeConfigurationWindow.Ticket ticket;
    private NativeConfigurationWindow window;
    private NativeCatalystSlot slot;
    private NativeCatalystSlot.Move move;
    private boolean wroteResult,dispatched,returning,reselect;
    private int retryDelay;
    private NativeConfigurationWindow previousWindow;
    private NativeCatalystSlot.Move previousMove;
    private Future<Void> file;

    CatalystWindowTransfer(ConfigurationRead.Request request,long generation,Stage stage,Debt permit,
            boolean install,int backpackSlot,int amount){
        this(request,generation,stage,permit,permit.slot,permit.identity,install,backpackSlot,amount);
    }

    CatalystWindowTransfer(ConfigurationRead.Request request,long generation,Endpoint endpoint,String identity,int backpackSlot,int amount){
        this(request,generation,null,null,endpoint,identity,false,backpackSlot,amount);
    }

    private CatalystWindowTransfer(ConfigurationRead.Request request,long generation,Stage stage,Debt permit,Endpoint endpoint,
            String identity,boolean install,int backpackSlot,int amount){
        this.request=request;this.generation=generation;this.stage=stage;this.permit=permit;this.endpoint=endpoint;this.identity=identity;
        this.install=install;this.backpackSlot=backpackSlot;this.amount=amount;
    }

    boolean returningToStation(){return returning;}

    boolean matches(Debt debt,boolean insert,int bagSlot,int quantity){
        return permit!=null&&permit.equals(debt)&&install==insert&&backpackSlot==bagSlot&&amount==quantity;
    }

    boolean matchesCleanup(Endpoint source,String item,int bagSlot,int quantity){
        return stage==null&&endpoint.toData().equals(source.toData())&&identity.equals(item)&&backpackSlot==bagSlot&&amount==quantity;
    }

    Progress poll(Object player,Object world,BooleanSupplier authorized,CatalystRunFile checkpoint,Approach approach)throws Exception {
        return advance(player,world,authorized,checkpoint,null,approach);
    }

    Progress pollCleanup(Object player,Object world,BooleanSupplier authorized,CatalystRunFile checkpoint,Journal journal,
            Approach approach)throws Exception {
        if(stage!=null){throw new IllegalStateException("当前窗口不是输入槽清理");}
        return advance(player,world,authorized,checkpoint,journal,approach);
    }

    private Progress advance(Object player,Object world,BooleanSupplier authorized,CatalystRunFile checkpoint,Journal journal,
            Approach approach)throws Exception {
        try{return step(player,world,authorized,checkpoint,journal,approach);}
        catch(Exception|LinkageError error){
            if(!dispatched){throw error;}
            throw new IllegalStateException("催化剂搬运结果待核对，禁止重发："+error.getMessage(),error);
        }
    }

    private Progress step(Object player,Object world,BooleanSupplier authorized,CatalystRunFile checkpoint,Journal journal,
            Approach approach)throws Exception {
        boolean cleanup=stage==null;
        if(dispatched&&!wroteResult){throw new IllegalStateException("原生输入槽结果未知，禁止重发");}
        if(returning){
            if(failedByClient||approach==null){throw new IllegalStateException("原生窗口失去控制，禁止重新打开");}
            if(!released){return Progress.busy("等待原生输入窗口关闭后重新靠近");}
            if(retryDelay>0){retryDelay--;return Progress.busy("已离开机器，稍后重新靠近");}
            // 恢复步行前两端必须都回到默认容器。步行期间原生窗口授权保持关闭。
            if(!approach.reach(endpoint)){return Progress.busy("已离开机器，正在重新靠近");}
            if(!authorized.getAsBoolean()){throw new IllegalStateException("原生输入窗口已失去任务授权");}
            request=ConfigurationRead.Request.nativeSlotWindow(UUID.randomUUID().toString(),request.worldKey,request.episode,
                    request.playerUuid,request.snapshotId,request.dimension,request.x,request.y,request.z,request.revision,
                    request.kind,request.side,request.automaticInventory);
            created=System.nanoTime();
            window=null;slot=null;ticket=null;clientWindowId=0;
            returning=false;released=false;armed=false;
            return Progress.busy("重新核对原生输入窗口");
        }
        if(failedByClient||!authorized.getAsBoolean()||checkpoint==null&&journal==null){throw new IllegalStateException("原生输入窗口已失去任务授权");}
        if(wroteResult){
            if(checkpoint==null){
                if((!reselect||file!=null)&&!fileReady()){return Progress.busy();}
            }else{
                CatalystLedger.Snapshot saved=checkpoint.poll();
                if(saved==null){return Progress.busy();}
                if(saved.pending!=null){throw new IllegalStateException("原生槽搬运尚未完成持久确认");}
            }
            if(!ended()){
                if(InteractionReach.canReach(player,endpoint)){window.close();}else{window.releaseForMovement();}
                ticket=window.ticket();
            }
            if(!released){return Progress.busy("正在关闭原生输入窗口");}
            if(reselect){throw new BackpackReselect();}
            return Progress.done();
        }
        if(!armed){checkDeadline();return Progress.busy("正在等待原生输入窗口");}
        if(!InteractionReach.canReach(player,endpoint)){
            if(window!=null){
                window.releaseForMovement();ticket=window.ticket();
                previousWindow=window;
            }else{
                ticket=new NativeConfigurationWindow.Ticket(request,generation,0,endpoint.inventorySlots,
                        NativeConfigurationWindow.State.CLOSED,"",Collections.emptyList());
            }
            if(move!=null){previousMove=move;move=null;}
            returning=true;retryDelay=5;
            return Progress.busy("已离开机器，等待原生窗口释放");
        }
        if(window==null){
            window=cleanup?NativeConfigurationWindow.forInputCleanup(player,world,request,generation,endpoint,identity,amount,authorized)
                    :NativeConfigurationWindow.forCatalyst(player,world,request,generation,stage,permit,authorized);
            try{window.open(previousWindow);}finally{ticket=window.ticket();}
            previousWindow=null;
            return Progress.busy("正在核对原生输入窗口");
        }
        ticket=window.tick();
        if(ticket.state!=NativeConfigurationWindow.State.OPEN){throw new IllegalStateException("原生输入窗口被提前关闭");}
        if(clientWindowId!=ticket.windowId){checkDeadline();return Progress.busy("正在核对原生输入窗口");}
        if(slot==null){slot=window.bindCatalystSlot(player,this::confirmedByClient);}
        if(!cleanup){slot.requireCatalystInputs(stage);}
        CatalystLedger.Snapshot durable=checkpoint==null?null:checkpoint.poll();
        if(checkpoint!=null&&durable==null){return Progress.busy();}
        if(move==null){
            if(previousMove!=null&&durable==null&&!fileReady()){return Progress.busy();}
            if(cleanup&&durable!=null){cleanupDebt(durable);}
            try{move=slot.prepare(action,install,endpoint.slot,backpackSlot,identity,amount,cleanup,previousMove);}
            catch(NativeCatalystSlot.BackpackChanged changed){
                return cancelForReselect(previousMove,durable,checkpoint,journal,changed);
            }
            if(previousMove!=null){move.requireSameUnsentMove(previousMove);}
            if(durable==null){file=journal.write(move.request,null);}
            else{
                Map<String,Object> next=checkpointRequest(move.request);
                checkpoint.save(previousMove==null?durable.withPending(next):durable.rebindUnsentWindow(next));
            }
            previousMove=null;
            return Progress.busy();
        }
        if(durable==null&&!fileReady()){return Progress.busy();}
        Debt removed=durable==null||install?null:cleanup?cleanupDebt(durable):permit;
        Map<String,Object> receipt;
        try{
            receipt=slot.execute(move,durable==null?move.request:nativeRequest(durable.pending),()->{
                if(durable!=null){durable.claimNativeDispatch(checkpointRequest(move.request));}
                dispatched=true;
            });
        }catch(NativeCatalystSlot.BackpackChanged changed){
            return cancelForReselect(move,durable,checkpoint,journal,changed);
        }
        if(durable==null){file=journal.write(null,receipt);}
        else{
            CatalystLedger.Snapshot applied=durable.confirmedCatalyst(checkpointReceipt(receipt,durable.pending));
            if(install){
                WorkbenchTransaction.Stack target=WorkbenchTransaction.Stack.fromData(stackData(receipt.get("targetAfter")));
                if(!permit.identity.equals(target.item)||target.count>permit.amount){
                    throw new IllegalStateException("催化剂安装回执超出本槽授权数量");
                }
                applied=applied.withDebt(new Debt(permit.nodeId,permit.collectionNodeId,permit.slot,permit.identity,target.count));
            }
            checkpoint.save(removed==null?applied:applied.withoutDebt(removed));
        }
        wroteResult=true;
        return Progress.busy();
    }

    private Progress cancelForReselect(NativeCatalystSlot.Move unsent,CatalystLedger.Snapshot durable,
            CatalystRunFile checkpoint,Journal journal,NativeCatalystSlot.BackpackChanged changed)throws Exception {
        if(dispatched||wroteResult){throw new IllegalStateException("原生输入槽结果未知，禁止重发");}
        if(unsent!=null){
            if(checkpoint!=null){
                checkpoint.save(durable.cancelUnsentWindow(checkpointRequest(unsent.request)));
            }else{
                if(!fileReady()){throw new IllegalStateException("原生清理写前记录尚未确认");}
                Map<String,Object> receipt=new java.util.LinkedHashMap<>();
                receipt.put("status","NOT_APPLIED");receipt.put("request",unsent.request);receipt.put("reason",changed.getMessage());
                file=java.util.Objects.requireNonNull(journal.write(null,Collections.unmodifiableMap(receipt)));
            }
        }else if(durable!=null&&durable.pending!=null||file!=null){
            throw new IllegalStateException("原生槽存在未确认请求，禁止重新选槽");
        }
        reselect=true;wroteResult=true;
        return Progress.busy("正在确认原生搬运未执行");
    }

    private Map<String,Object> checkpointRequest(Map<String,Object> nativeRequest){
        if(stage==null||permit==null){return nativeRequest;}
        Map<String,Object> request=new java.util.LinkedHashMap<String,Object>(nativeRequest);
        request.put("catalystNodeId",permit.nodeId);request.put("catalystCollectionId",permit.collectionNodeId);
        return Collections.unmodifiableMap(request);
    }

    private Map<String,Object> nativeRequest(Map<String,Object> request){
        if(stage==null||permit==null){return request;}
        if(!permit.nodeId.equals(request.get("catalystNodeId"))
                ||!permit.collectionNodeId.equals(request.get("catalystCollectionId"))){
            throw new IllegalStateException("催化剂写前记录不属于当前配方范围");
        }
        Map<String,Object> nativeRequest=new java.util.LinkedHashMap<String,Object>(request);
        nativeRequest.remove("catalystNodeId");nativeRequest.remove("catalystCollectionId");
        return nativeRequest;
    }

    private static Map<String,Object> checkpointReceipt(Map<String,Object> receipt,Map<String,Object> request){
        Map<String,Object> confirmed=new java.util.LinkedHashMap<String,Object>(receipt);
        confirmed.put("request",request);
        return confirmed;
    }

    private boolean fileReady()throws Exception {
        if(file==null){throw new IllegalStateException("原生输入槽清理缺少写前或结果记录");}
        if(!file.isDone()){return false;}
        file.get();
        return true;
    }

    private Debt cleanupDebt(CatalystLedger.Snapshot current){
        for(Debt debt:current.debts){
            if(!endpoint.sameInventorySlot(debt.slot)){continue;}
            if(!identity.equals(debt.identity)||amount<debt.amount){
                throw new IllegalStateException("槽中物品与本轮催化剂归还记录不符，无法完整取回");
            }
            return debt;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String,Object> stackData(Object value){
        if(!(value instanceof Map)){throw new IllegalStateException("催化剂安装回执缺少目标实物");}
        return (Map<String,Object>)value;
    }

    private boolean confirmedByClient(NativeConfigurationWindow.Ticket actual){
        return !failedByClient&&armed&&!released&&clientWindowId==actual.windowId
                &&actual.generation==generation&&actual.request==request&&actual.catalystSlot==endpoint.slot;
    }

    private void checkDeadline(){
        if(System.nanoTime()-created>5000000000L){throw new IllegalStateException("原生输入窗口确认超时");}
    }

    private boolean ended(){return ticket!=null&&ticket.state==NativeConfigurationWindow.State.CLOSED;}

    /** 停止只尝试安全关闭本窗口，结果未知且窗口仍在时保留隔离。 */
    void closeAfterStop(boolean defaultReady){
        if(ended()){return;}
        if(window==null){
            ticket=new NativeConfigurationWindow.Ticket(request,generation,0,endpoint.inventorySlots,
                    NativeConfigurationWindow.State.CLOSED,"",Collections.emptyList());
            return;
        }
        try{window.close();ticket=window.ticket();}
        catch(Exception|LinkageError error){
            ticket=window.ticket();
            if(defaultReady&&ticket==null){
                ticket=new NativeConfigurationWindow.Ticket(request,generation,0,endpoint.inventorySlots,
                        NativeConfigurationWindow.State.FAILED,"催化剂窗口未获得确认",Collections.emptyList());
            }
        }
    }
}
