package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 仓储目标必须有真实双端收货；重检不能覆盖来源在途载体。 */
public final class SourceGoalSessionStoreTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001",WATER="5:water:null";
    private static int checks;
    private SourceGoalSessionStoreTest() { }
    public static void main(String[] args){collection(false);collection(true);legacy();rechecks();sourcedProtection();System.out.println("SourceGoalSessionStoreTest: "+checks+" checks passed");}
    private static void collection(boolean fluid){
        Fixture f=new Fixture(fluid);TaskSession session=f.ready();
        check(session.sourceGoalCollection()&&session.stockFluidItems()&&session.targetFor(0)==2,"来源观察不会虚构目标已满足");
        TaskSession.Pending action=session.begin(TaskSession.Kind.SOURCE_COLLECT,"dough",2,0);
        TransferIntent intent=f.intent(action,f.source,f.bag(0),2,0);
        TaskRuntimeStore.Envelope pending=f.envelope(session,intent,Collections.emptyList(),Collections.emptyMap(),null,Collections.emptyList());
        check(((Number)pending.toData().get("runtimeSchema")).intValue()==22,"共享目标专用runtime22");
        check(TaskRuntimeStore.Envelope.fromData(pending.toData()).restore("world").state()==TaskSession.State.NEEDS_CONFIRMATION,"共享目标pending恢复不重发");
        TransferReceipt receipt=new TransferReceipt(intent,"episode",2,null,0,"dough",2);
        check(session.confirm(action.actionId,action.generation,2)&&session.remainingOutput()==0,"真实收取后才计目标数量");
        TaskRuntimeStore.Envelope stored=f.envelope(session,null,Collections.singletonList(receipt),Collections.emptyMap(),null,Collections.emptyList());
        TaskSession restored=TaskRuntimeStore.Envelope.fromData(stored.toData()).restore("world");
        check(restored.records().get(0).action.kind==TaskSession.Kind.SOURCE_COLLECT&&restored.remainingOutput()==0,"共享目标收货逐条重放");
        Map<String,Object> downgrade=new LinkedHashMap<String,Object>(stored.toData());downgrade.put("runtimeSchema",21L);
        reject(()->TaskRuntimeStore.Envelope.fromData(downgrade),"新收货记录不得降级旧运行版本");
        reject(()->f.envelope(session,null,Collections.singletonList(new TransferReceipt(f.intent(action,f.output,f.bag(0),2,0),"episode",2,null,0,"dough",2)),Collections.emptyMap(),null,Collections.emptyList()),"共享目标收货不可借OUTPUT角色");
        session.finishBatch();
        check(session.state()==TaskSession.State.COMPLETED&&TaskRuntimeStore.Envelope.fromData(f.envelope(session,null,Collections.singletonList(receipt),Collections.emptyMap(),null,Collections.emptyList()).toData()).restore("world").stepIndex()==1,"直接取到共享目标可无新投料完成并恢复");
    }
    private static void legacy(){
        Fixture f=new Fixture(true);TaskSession old=TaskSession.backpackStockFluidGraphLogistics(f.plan,"old","world",Collections.emptyList(),false);
        old.start();old.applyStockPlan(f.stock());approve(old);old.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        reject(()->old.begin(TaskSession.Kind.SOURCE_COLLECT,"dough",1,0),"旧18不授权新来源收货");
        TaskSession next=f.ready();Map<String,Object> changed=new LinkedHashMap<String,Object>(next.checkpoint());changed.put("schemaVersion",18L);
        check(TaskSession.restore(changed,"world").stockFluidItems()&&!TaskSession.restore(changed,"world").sourceGoalCollection(),"无新动作的18仍保持旧权限");
    }
    private static void rechecks(){
        Fixture f=new Fixture(false);TaskSession session=f.ready();
        List<WorkbenchTransaction.Stack> current=new ArrayList<WorkbenchTransaction.Stack>(f.initial);current.set(3,stack("new-book",1));
        Map<Integer,List<WorkbenchTransaction.Stack>> rechecks=Collections.singletonMap(0,current);
        TaskRuntimeStore.Envelope stored=f.envelope(session,null,Collections.emptyList(),rechecks,null,Collections.emptyList());
        Map<String,Object> data=stored.toData();
        check(((Number)data.get("runtimeSchema")).intValue()==23&&((Number)data.get("baseRuntimeSchema")).intValue()==22,"新重检独立23包装22");
        TaskRuntimeStore.Envelope round=TaskRuntimeStore.Envelope.fromData(data);
        check(round.backpackRechecks.get(0).get(3).item.equals("new-book")&&round.toData().equals(data),"新重检字段完整往返不丢失");
        Map<String,Object> invalid=new LinkedHashMap<String,Object>(data);invalid.put("baseRuntimeSchema",21L);
        reject(()->TaskRuntimeStore.Envelope.fromData(invalid),"新重检不能包旧运行协议");
        List<WorkbenchTransaction.Stack> removed=new ArrayList<WorkbenchTransaction.Stack>(current);removed.set(3,stack(null,0));
        Map<Integer,List<WorkbenchTransaction.Stack>> unordered=new LinkedHashMap<Integer,List<WorkbenchTransaction.Stack>>();unordered.put(1,removed);
        reject(()->f.envelope(session,null,Collections.emptyList(),unordered,null,Collections.emptyList()),"重检边界不能越过真实记录数");
    }
    private static void sourcedProtection(){
        Fixture f=new Fixture(true);TaskSession session=f.ready();TaskSession.Pending action=session.beginFluid(TaskSession.Kind.FLUID_TAKE,"take",WATER,1000,2);
        GenericFluidTransfer.Request request=GenericFluidTransfer.Request.fromData(data("schemaVersion",2,"kind","fluid-carrier-joint-request","taskId",session.taskId,"snapshotId",f.plan.snapshotId,
                "actionId",action.actionId,"episode","episode","generation",action.generation,"bindingRevision",1,"sequence",1,"node",0,"address",f.fluidSource.address.toData(),
                "direction","TANK_TO_CARRIER","sourceSlot",2,"carrierSlot",2,"fluidIdentity",WATER,"amountMb",1000,"backpackBefore",bagData(f.initial),"privateReserved",Collections.nCopies(36,0),
                "tanksBefore",Collections.singletonList(tank(1000)),"carrierAfter",stack("water-cell",1).toData()));
        GenericFluidTransfer.Result receipt=GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1,"request",request.toData(),"status","CONFIRMED","actualMb",1000,
                "reason","","backpackAfter",bagData(request.expectedBackpack()),"tanksAfter",Collections.singletonList(tank(0))));
        check(session.confirmFluid(action.actionId,action.generation,1000),"来源在途实液确认");
        List<WorkbenchTransaction.Stack> current=new ArrayList<WorkbenchTransaction.Stack>(receipt.backpackAfter);current.set(3,stack("new-book",1));
        TaskRuntimeStore.Envelope stored=f.envelope(session,null,Collections.emptyList(),Collections.singletonMap(1,current),null,Collections.singletonList(receipt));
        check(TaskRuntimeStore.Envelope.fromData(stored.toData()).restore("world").sourcedFluidCarriers().containsKey(2),"普通槽重检不丢来源在途载体");
        current.set(2,stack("different",1));
        reject(()->f.envelope(session,null,Collections.emptyList(),Collections.singletonMap(1,current),null,Collections.singletonList(receipt)),"重检不可改来源载体槽");
    }
    private static void approve(TaskSession session){session.approvePrecheck(session.generation(),session.taskId,session.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,session.candidateBatch(ExecutionPlan.Mode.ONE_RECIPE).runs,TaskSession.Processing.CLEAR);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static List<Object> bagData(List<WorkbenchTransaction.Stack> bag){List<Object> result=new ArrayList<Object>();for(WorkbenchTransaction.Stack stack:bag){result.add(stack.toData());}return result;}
    private static Map<String,Object> tank(int amount){return data("registryName",amount==0?null:"water","nbt",amount==0?null:"null","identity",amount==0?null:WATER,"amountMb",amount,"capacityMb",4000);}
    private static Map<String,Object> data(Object... pairs){Map<String,Object> result=new LinkedHashMap<String,Object>();for(int n=0;n<pairs.length;n+=2){result.put((String)pairs[n],pairs[n+1]);}return result;}
    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
    private static void reject(Runnable operation,String message){try{operation.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(message);}
    private static final class Fixture {
        final ExecutionPlan plan;final TaskConfiguration config;final Endpoint source,output;final FluidBinding fluidSource;
        final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>();final List<TaskRuntime.Slot> observations=new ArrayList<TaskRuntime.Slot>();
        Fixture(boolean fluid){
            ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe","dough",2,2,Collections.emptyMap(),Collections.emptyMap(),fluid?Collections.singletonMap(WATER,1000L):Collections.emptyMap(),Collections.emptyList(),true);
            plan=ExecutionPlan.compile("source-goal",Collections.singletonList(node),Collections.singletonList(0)).selectConfiguredNodes(Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();for(int slot=0;slot<36;slot++){Endpoint endpoint=bag(slot);WorkbenchTransaction.Stack value=slot==2?stack("empty-cell",1):slot==3?stack("book",1):stack(null,0);initial.add(value);bindings.add(new Binding(0,Role.BACKPACK,endpoint));observations.add(new TaskRuntime.Slot(endpoint,value.item,value.count,64,64));}
            source=Endpoint.block("world",0,1,4,2,"machine-inventory",1,0,0);output=Endpoint.block("world",0,2,4,2,"machine-inventory",1,0,0);
            bindings.add(new Binding(0,Role.SOURCE,source));bindings.add(new Binding(0,Role.OUTPUT,output));observations.add(new TaskRuntime.Slot(source,"dough",2,64,64));observations.add(new TaskRuntime.Slot(output,null,0,64,64));
            fluidSource=new FluidBinding(0,Role.SOURCE,WATER,new GenericFluidPort.Address("world",0,3,4,2,0));
            List<FluidBinding> fluids=new ArrayList<FluidBinding>();if(fluid){fluids.add(fluidSource);fluids.add(new FluidBinding(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,2,4,2,0)));}
            config=new TaskConfiguration("world",1,bindings,fluids).withBackpackOutput();
        }
        Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
        StockPlan stock(){return StockPlan.compile(plan,config,Collections.emptyList(),observations);}
        TaskSession ready(){TaskSession result=TaskSession.backpackSourceGoalFluidGraphLogistics(plan,"source-task","world",Collections.emptyList(),!config.fluidBindings.isEmpty());result.start();result.applyStockPlan(stock());approve(result);result.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);return result;}
        TransferIntent intent(TaskSession.Pending action,Endpoint from,Endpoint to,long before,long targetBefore){return new TransferIntent("source-task",plan.snapshotId,action.generation,action.actionId,1,"episode",1,action.kind,"dough",action.count,from,to,before,targetBefore,64,64,0,0);}
        TaskRuntimeStore.Envelope envelope(TaskSession session,TransferIntent intent,List<TransferReceipt> receipts,Map<Integer,List<WorkbenchTransaction.Stack>> rechecks,GenericFluidTransfer.Request pendingFluid,List<GenericFluidTransfer.Result> fluidReceipts){return new TaskRuntimeStore.Envelope(session.checkpoint(),config,intent,receipts,null,Collections.emptyList(),null,initial,Collections.nCopies(36,0),pendingFluid,fluidReceipts,null,rechecks);}
    }
}
