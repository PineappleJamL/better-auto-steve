package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 载体是运输工具而非配方材料；全部联合事实只来自有界测试端口。 */
public final class TaskCarrierLifecycleTest {
    private static final String FLUID="5:water:null";
    private static int checks;
    private TaskCarrierLifecycleTest() { }
    public static void main(String[] args)throws Exception {
        // 先反射调用正式入口，使缺实现表现为运行期RED，非编译失败。
        Fixture f=new Fixture();
        check(f.session.plan.steps.get(0).node.inputsPerRun.isEmpty()&&f.session.plan.steps.get(0).node.returnsPerRun.isEmpty(),"fluid-only原路线没有借桶材料");
        reject(()->f.session.begin(TaskSession.Kind.TAKE,"empty",1,0),"普通TAKE不得取得配方外桶");
        reject(()->f.session.begin(TaskSession.Kind.valueOf("CARRIER_TAKE"),"empty",1,0),"普通begin不能绕过载体slot授权");
        reject(()->f.session.beginFluid(TaskSession.Kind.FLUID_TAKE,"unowned",FLUID,1000,0),"未取得载体不准取液");
        f.take();
        check(f.session.remainingDeposits().isEmpty(),"载体取得不污染产品cargo");
        reject(()->carrier(f.session,"CARRIER_TAKE","empty",0,0),"重复占用slot不得取桶");
        reject(()->carrier(f.session,"CARRIER_RETURN","wrong-empty",0,1),"原空桶完整身份必须匹配");
        f.fill();
        reject(()->carrier(f.session,"CARRIER_RETURN","empty",0,1),"满载体不能返还");
        f.feed();
        f.collectDeposit();
        reject(f.session::finishBatch,"未返载体不能完批");
        TaskRuntimeStore.Envelope held=f.envelope(null,null,null);
        check(number(held.toData(),"runtimeSchema")==8&&number(held.session,"schemaVersion")==6,"独立runtime8/session6");
        check(TaskRuntimeStore.Envelope.fromData(held.toData()).toData().equals(held.toData()),"卸液后持有载体完整重放");
        f.giveBack();f.session.finishBatch();
        TaskRuntimeStore.Envelope complete=f.envelope(null,null,null);
        check(TaskRuntimeStore.Envelope.fromData(complete.toData()).toData().equals(complete.toData()),"完整生命周期严格重放");
        check(f.session.state()==TaskSession.State.COMPLETED&&f.transfers.size()==4&&f.fluids.size()==2,"四普通两联合事实且原目标完成");
        check(f.session.plan.steps.get(0).node.inputsPerRun.isEmpty()&&f.session.plan.steps.get(0).node.returnsPerRun.isEmpty(),"完整生命周期不改变原配方向量");
        Map<String,Object> downgraded=new LinkedHashMap<String,Object>(complete.toData());downgraded.put("runtimeSchema",6L);
        reject(()->TaskRuntimeStore.Envelope.fromData(downgraded),"session6不可降级runtime6");
        Map<String,Object> oldSession=new LinkedHashMap<String,Object>(complete.session);oldSession.put("schemaVersion",4L);
        reject(()->TaskSession.restore(oldSession,"world"),"旧schema不得解释载体动作");
        wrongReturnSource();wrongFluidEmpty();pendingUnknown();ownedSlotConflict();oldFlowStillPrivate();reuse();tamperedRecords();
        System.out.println("TaskCarrierLifecycleTest: "+checks+" checks passed");
    }
    private static void wrongReturnSource()throws Exception {
        Fixture f=new Fixture();f.take();f.fill();f.feed();f.giveBack();
        TransferReceipt last=f.transfers.get(1);TransferIntent before=last.intent;
        Endpoint other=Endpoint.inventory("world",0,1,4,1,27,1,1);
        f.bindings.add(new Binding(7,Role.SOURCE,other));f.rebuild();
        TransferIntent changed=new TransferIntent(before.taskId,before.snapshotId,before.generation,before.actionId,before.bindingRevision,before.episode,before.serverSequence,before.kind,before.item,before.count,before.source,other,before.sourceBefore,before.targetBefore,before.sourceLimit,before.targetLimit,0,0);
        f.transfers.set(1,new TransferReceipt(changed,last.episode,last.serverSequence,null,0,"empty",1));
        reject(()->f.envelope(null,null,null),"即便同池已配置，返还也必须原始完整源slot/side");
        Endpoint otherSide=Endpoint.inventory("world",0,1,4,1,27,0,2);
        f.bindings.add(new Binding(7,Role.SOURCE,otherSide));f.rebuild();
        TransferIntent side=new TransferIntent(before.taskId,before.snapshotId,before.generation,before.actionId,before.bindingRevision,before.episode,before.serverSequence,before.kind,before.item,before.count,before.source,otherSide,before.sourceBefore,before.targetBefore,before.sourceLimit,before.targetLimit,0,0);
        f.transfers.set(1,new TransferReceipt(side,last.episode,last.serverSequence,null,0,"empty",1));
        reject(()->f.envelope(null,null,null),"同物理源slot换访问面也不能冒认原取得端点");
    }
    private static void wrongFluidEmpty()throws Exception {
        Fixture f=new Fixture();f.take();f.fill();
        TaskSession.Pending action=f.session.beginFluid(TaskSession.Kind.FLUID_FEED,"wrong-drained",FLUID,1000,0);
        GenericFluidTransfer.Request request=f.request(action,true,"other-empty");
        GenericFluidTransfer.Result result=f.result(request,true,1000);
        check(f.session.confirmFluid(action.actionId,f.session.generation(),1000),"纯session先只认精确mB");f.fluids.add(result);
        reject(()->f.envelope(null,null,null),"Store必须独立拒绝错误卸液空桶完整身份");
    }
    private static void pendingUnknown()throws Exception {
        Fixture f=new Fixture();TaskSession.Pending take=carrier(f.session,"CARRIER_TAKE","empty",0,0);
        TransferIntent intent=f.transfer(take,f.source,bag(0),1,0);
        TaskRuntimeStore.Envelope pending=f.envelope(intent,null,null);
        check(TaskRuntimeStore.Envelope.fromData(pending.toData()).restore("world").state()==TaskSession.State.NEEDS_CONFIRMATION,"取桶pending严格恢复待确认");
        Fixture filled=new Fixture();filled.take();TaskSession.Pending fluid=filled.session.beginFluid(TaskSession.Kind.FLUID_TAKE,"unknown-fill",FLUID,1000,0);
        GenericFluidTransfer.Request request=filled.request(fluid,false,"filled");GenericFluidTransfer.Result unknown=filled.result(request,false,500);
        TaskRuntimeStore.Envelope joint=filled.envelope(null,request,unknown);
        check(TaskRuntimeStore.Envelope.fromData(joint.toData()).restore("world").state()==TaskSession.State.NEEDS_CONFIRMATION,"未知流体保留所有权和原pending");
        reject(()->filled.envelope(null,null,unknown),"unknown必须附同一pending");
        Fixture returned=new Fixture();returned.take();TaskSession.Pending back=carrier(returned.session,"CARRIER_RETURN","empty",0,1);
        TaskRuntimeStore.Envelope returnPending=returned.envelope(returned.transfer(back,bag(0),returned.source,1,0),null,null);
        check(TaskRuntimeStore.Envelope.fromData(returnPending.toData()).restore("world").state()==TaskSession.State.NEEDS_CONFIRMATION,"返桶pending不自动清所有权");
    }
    private static void ownedSlotConflict()throws Exception {
        Fixture f=new Fixture();f.take();TaskSession.Pending collect=f.session.begin(TaskSession.Kind.COLLECT,"output",1,0);
        TransferIntent intent=f.transfer(collect,f.output,bag(0),1,0);f.transfers.add(new TransferReceipt(intent,"episode",f.nextSequence(),null,0,"output",1));f.session.confirm(collect.actionId,f.session.generation(),1);
        reject(()->f.envelope(null,null,null),"普通产物不能覆盖owned桶slot，即使前态伪造为空");
    }
    private static void oldFlowStillPrivate()throws Exception {
        Fixture f=new Fixture();TaskSession old=TaskSession.logistics(f.plan,"task","world",Collections.<MachineInputConfiguration>emptyList());
        old.start();precheck(old);old.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        reject(()->carrier(old,"CARRIER_TAKE","empty",0,0),"旧fluid会话不扩大载体授权");
        check(number(old.checkpoint(),"schemaVersion")==4,"旧流体格式保持4");
        f.initial.set(0,stack("empty",1));f.reserved.set(0,1);f.take();
        reject(()->f.envelope(null,null,null),"私有初始桶不能冒充后取载体");
    }
    private static void reuse()throws Exception {
        Fixture f=new Fixture(2000);f.take();f.fill();f.feed();f.fill();f.feed();f.giveBack();
        TaskRuntimeStore.Envelope round=f.envelope(null,null,null);
        check(TaskRuntimeStore.Envelope.fromData(round.toData()).fluidReceipts.size()==4&&f.transfers.size()==2,"同桶两次fill/feed只取一次还一次");
        reject(()->carrier(f.session,"CARRIER_TAKE","empty",0,0),"原mB已满足不能再取桶");
    }
    private static void tamperedRecords()throws Exception {
        Fixture f=new Fixture();f.take();Map<String,Object> original=f.session.checkpoint();
        for(int variant=0;variant<4;variant++){
            Map<String,Object> changed=new LinkedHashMap<String,Object>(original);
            List<Object> records=new ArrayList<Object>((List<?>)changed.get("records"));
            Map<String,Object> record=new LinkedHashMap<String,Object>(map(records.get(0)));
            if(variant==0){record.put("count",2L);record.put("afterCount",2L);}
            if(variant==1){record.put("inputSlot",36L);}
            if(variant==2){record.put("beforeCount",1L);record.put("afterCount",2L);}
            if(variant==3){record.put("fluidIdentity",FLUID);}
            records.set(0,record);changed.put("records",records);
            reject(()->TaskSession.restore(changed,"world"),"载体会话拒非法件数/槽/空槽基线/字段"+variant);
        }
        TaskRuntimeStore.Envelope held=f.envelope(null,null,null);Map<String,Object> missing=new LinkedHashMap<String,Object>(held.toData());missing.put("receipts",Collections.emptyList());
        reject(()->TaskRuntimeStore.Envelope.fromData(missing),"载体会话记录必须有唯一真实搬运回执");
        List<TransferReceipt> duplicated=new ArrayList<TransferReceipt>(f.transfers);duplicated.add(f.transfers.get(0));
        reject(()->new TaskRuntimeStore.Envelope(f.session.checkpoint(),f.config,null,duplicated,null,Collections.<WorkbenchTransaction.Receipt>emptyList(),null,f.initial,f.reserved,null,f.fluids,null),"载体回执不得重复");
    }
    private static TaskSession factory(ExecutionPlan plan)throws Exception {
        try{return (TaskSession)TaskSession.class.getMethod("carrierLogistics",ExecutionPlan.class,String.class,String.class,List.class).invoke(null,plan,"task","world",Collections.<MachineInputConfiguration>emptyList());}
        catch(NoSuchMethodException missing){throw new AssertionError("缺少正式carrierLogistics入口，载体不能通过假配方取得",missing);}
    }
    private static TaskSession.Pending carrier(TaskSession s,String kind,String item,int slot,long before){
        try{return (TaskSession.Pending)TaskSession.class.getMethod("beginCarrier",TaskSession.Kind.class,String.class,int.class,long.class).invoke(s,TaskSession.Kind.valueOf(kind),item,slot,before);}
        catch(InvocationTargetException failure){if(failure.getCause() instanceof RuntimeException){throw (RuntimeException)failure.getCause();}throw new AssertionError(failure.getCause());}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    private static void precheck(TaskSession s){check(s.approvePrecheck(s.generation(),"task","snapshot","world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR),"当前纯预检");}
    private static final class Fixture {
        final ExecutionPlan plan;final TaskSession session;final List<Binding> bindings=new ArrayList<Binding>();TaskConfiguration config;
        final Endpoint source=Endpoint.inventory("world",0,1,4,1,27,0,1),output=Endpoint.inventory("world",0,3,4,2,2,1,0),deposit=Endpoint.inventory("world",0,1,4,3,27,0,1);
        final GenericFluidPort.Address from=new GenericFluidPort.Address("world",0,1,4,2,3),to=new GenericFluidPort.Address("world",0,3,4,2,2);
        final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>(),current=new ArrayList<WorkbenchTransaction.Stack>();final List<Integer> reserved=new ArrayList<Integer>();
        final List<TransferReceipt> transfers=new ArrayList<TransferReceipt>();final List<GenericFluidTransfer.Result> fluids=new ArrayList<GenericFluidTransfer.Result>();long sequence;
        Fixture()throws Exception{this(1000);}
        Fixture(int mb)throws Exception{
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(7,"fluid-only","output",1,1,Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),Collections.singletonMap(FLUID,(long)mb),Collections.<Integer>emptyList(),true)),Collections.singletonList(7));
            session=factory(plan);session.start();precheck(session);session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
            bindings.add(new Binding(7,Role.SOURCE,source));bindings.add(new Binding(7,Role.OUTPUT,output));bindings.add(new Binding(7,Role.DEPOSIT,deposit));
            for(int slot=0;slot<36;slot++){bindings.add(new Binding(7,Role.BACKPACK,bag(slot)));initial.add(stack(slot==8?"book":null,slot==8?1:0));reserved.add(slot==8?1:0);}
            current.addAll(initial);rebuild();
        }
        void rebuild(){config=new TaskConfiguration("world",1,bindings,Arrays.asList(new FluidBinding(7,Role.SOURCE,FLUID,from),new FluidBinding(7,Role.INPUT,FLUID,to)));}
        long nextSequence(){return ++sequence;}
        void take(){TaskSession.Pending a=carrier(session,"CARRIER_TAKE","empty",0,0);move(a,source,bag(0),1,0);current.set(0,stack("empty",1));}
        void giveBack(){TaskSession.Pending a=carrier(session,"CARRIER_RETURN","empty",0,1);move(a,bag(0),source,1,0);current.set(0,stack(null,0));}
        void fill(){TaskSession.Pending a=session.beginFluid(TaskSession.Kind.FLUID_TAKE,"fill-"+sequence,FLUID,1000,0);GenericFluidTransfer.Request r=request(a,false,"filled");fluids.add(result(r,true,1000));check(session.confirmFluid(a.actionId,session.generation(),1000),"fill确认");current.set(0,stack("filled",1));}
        void feed(){TaskSession.Pending a=session.beginFluid(TaskSession.Kind.FLUID_FEED,"feed-"+sequence,FLUID,1000,0);GenericFluidTransfer.Request r=request(a,true,"empty");fluids.add(result(r,true,1000));check(session.confirmFluid(a.actionId,session.generation(),1000),"feed确认");current.set(0,stack("empty",1));}
        void collectDeposit(){TaskSession.Pending a=session.begin(TaskSession.Kind.COLLECT,"output",1,0);move(a,output,bag(1),1,0);current.set(1,stack("output",1));a=session.begin(TaskSession.Kind.DEPOSIT,"output",1,1);move(a,bag(1),deposit,1,0);current.set(1,stack(null,0));}
        void move(TaskSession.Pending a,Endpoint sourceEndpoint,Endpoint target,int fromCount,int targetCount){TransferIntent i=transfer(a,sourceEndpoint,target,fromCount,targetCount);TransferReceipt r=new TransferReceipt(i,"episode",nextSequence(),fromCount==1?null:a.item,fromCount-1,a.item,targetCount+1);transfers.add(r);check(session.confirm(a.actionId,session.generation(),target.location==Location.PLAYER?targetCount+1:fromCount-1),"搬运确认");}
        TransferIntent transfer(TaskSession.Pending a,Endpoint sourceEndpoint,Endpoint target,int fromCount,int targetCount){return new TransferIntent("task","snapshot",session.generation(),a.actionId,1,"episode",nextSequence(),a.kind,a.item,1,sourceEndpoint,target,fromCount,targetCount,64,64,0,0);}
        GenericFluidTransfer.Request request(TaskSession.Pending a,boolean feed,String after){List<Object> b=new ArrayList<Object>();for(WorkbenchTransaction.Stack s:current){b.add(s.toData());}return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId","task","snapshotId","snapshot","actionId",a.actionId,"episode","episode","generation",a.generation,"bindingRevision",1L,"sequence",nextSequence(),"node",7L,"address",(feed?to:from).toData(),"direction",feed?"CARRIER_TO_TANK":"TANK_TO_CARRIER","carrierSlot",0L,"fluidIdentity",FLUID,"amountMb",1000L,"backpackBefore",b,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(feed?0:2000)),"carrierAfter",stack(after,1).toData()));}
        GenericFluidTransfer.Result result(GenericFluidTransfer.Request r,boolean confirmed,int mb){List<Object> after=new ArrayList<Object>();for(WorkbenchTransaction.Stack s:r.backpackBefore){after.add(s.toData());}if(confirmed){after.set(0,r.carrierAfter.toData());}return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1L,"request",r.toData(),"status",confirmed?"CONFIRMED":"UNKNOWN","actualMb",mb,"reason",confirmed?"":"partial","backpackAfter",after,"tanksAfter",Collections.singletonList(tank(r.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?mb:2000-mb))));}
        TaskRuntimeStore.Envelope envelope(TransferIntent pending,GenericFluidTransfer.Request fluid,GenericFluidTransfer.Result unknown){return new TaskRuntimeStore.Envelope(session.checkpoint(),config,pending,transfers,null,Collections.<WorkbenchTransaction.Receipt>emptyList(),null,initial,reserved,fluid,fluids,unknown);}
    }
    private static Map<String,Object> tank(int amount){return data("registryName",amount==0?null:"water","nbt",amount==0?null:"null","identity",amount==0?null:FLUID,"amountMb",amount,"capacityMb",4000);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static void reject(Runnable action,String message){checks++;try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){return;}throw new AssertionError(message);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
