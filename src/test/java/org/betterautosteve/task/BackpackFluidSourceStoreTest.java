package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 来源空满容器的联合存档链；纯回执夹具不背书真实注册容器或机器加工。 */
public final class BackpackFluidSourceStoreTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null";
    private static int checks;
    private BackpackFluidSourceStoreTest() { }
    public static void main(String[] args){
        Fixture f=new Fixture();
        check(number(round(f.envelope(null,null)).toData(),"runtimeSchema")==15,"来源路线有专用运行版本");
        TaskSession.Pending take=f.session.beginFluid(TaskSession.Kind.FLUID_TAKE,"take",WATER,1000,0);
        GenericFluidTransfer.Request takeRequest=f.request(take,f.source,0,"empty",1000,"water-cell");
        check(round(f.envelope(takeRequest,null)).pendingFluid!=null,"来源pending完整往返");
        GenericFluidTransfer.Result unknown=f.result(takeRequest,false,500,"empty");
        check(round(f.envelope(takeRequest,unknown)).pendingFluidResult.actualMb==500,"未知来源量不丢失且保留pending");
        GenericFluidTransfer.Result taken=f.result(takeRequest,true,1000,"water-cell");
        check(f.session.confirmFluid(take.actionId,take.generation,1000),"来源装液只按精确量确认");f.fluids.add(taken);
        check(round(f.envelope(null,null)).restore("world").sourcedFluidCarriers().containsKey(0),"来源满载事实恢复后仍占用原槽");
        Map<String,Object> downgraded=new LinkedHashMap<String,Object>(f.envelope(null,null).toData());downgraded.put("runtimeSchema",14L);
        reject(()->TaskRuntimeStore.Envelope.fromData(downgraded),"来源存档不得按材料旧版解释");
        Map<String,Object> oldSession=new LinkedHashMap<String,Object>(f.session.checkpoint());oldSession.put("schemaVersion",11L);
        reject(()->TaskSession.restore(oldSession,"world"),"来源动作不能降级旧材料会话");
        TaskSession.Pending feed=f.session.beginFluid(TaskSession.Kind.FLUID_FEED,"feed",WATER,1000,0);
        GenericFluidTransfer.Request bad=f.request(feed,f.input,0,"water-cell",0,"other-empty");
        reject(()->f.envelope(bad,null),"pending不能把来源材料排成另一空容器身份");
        GenericFluidTransfer.Request feedRequest=f.request(feed,f.input,0,"water-cell",0,"empty");
        check(round(f.envelope(feedRequest,null)).pendingFluid!=null,"同原空容器身份的投入pending可恢复");
        GenericFluidTransfer.Result fed=f.result(feedRequest,true,1000,"empty");
        check(f.session.confirmFluid(feed.actionId,feed.generation,1000),"来源满载材料完整投出确认");f.fluids.add(fed);
        check(round(f.envelope(null,null)).restore("world").sourcedFluidCarriers().isEmpty(),"确认原槽排空释放来源占用");
        reject(()->f.envelopeWith(Arrays.asList(taken,f.result(bad,true,1000,"other-empty"))),"确认回执也不得替换来源空容器");
        TaskSession.Pending collect=f.session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"collect",STEAM,1000,0);
        GenericFluidTransfer.Request output=f.request(collect,f.output,0,"empty",1000,"steam-cell");
        GenericFluidTransfer.Result collected=f.result(output,true,1000,"steam-cell");
        check(f.session.confirmFluid(collect.actionId,collect.generation,1000),"已排空来源容器可复用装产物");f.fluids.add(collected);f.session.finishBatch();
        check(round(f.envelope(null,null)).restore("world").stepIndex()==1,"来源到投入到产物的完成链往返");
        roleBoundaries();
        ordinaryTransferProtection();
        System.out.println("BackpackFluidSourceStoreTest: "+checks+" checks passed");
    }
    private static void ordinaryTransferProtection(){
        Fixture f=new Fixture(true);
        TaskSession.Pending take=f.session.beginFluid(TaskSession.Kind.FLUID_TAKE,"source-take",WATER,1000,0);
        GenericFluidTransfer.Request request=f.request(take,f.source,0,"empty",1000,"water-cell");
        f.fluids.add(f.result(request,true,1000,"water-cell"));f.session.confirmFluid(take.actionId,take.generation,1000);
        TaskSession.Pending ordinary=f.session.begin(TaskSession.Kind.TAKE,"water-cell",1,1);
        TransferIntent intent=new TransferIntent("task","snapshot",ordinary.generation,ordinary.actionId,1,"episode",3,
                TaskSession.Kind.TAKE,"water-cell",1,f.itemSource,f.bindings.get(2).endpoint,1,1,64,64,0,0);
        reject(()->new TaskRuntimeStore.Envelope(f.session.checkpoint(),f.config,intent,Collections.emptyList(),null,Collections.emptyList(),null,
                f.initial,f.reserved,null,f.fluids,null),"普通同身份取料也不能合堆覆盖来源满载材料槽");
    }
    private static void roleBoundaries(){
        Fixture f=new Fixture();
        TaskConfiguration missing=new TaskConfiguration("world",1,f.bindings,Arrays.asList(f.input,f.output)).withBackpackOutput();
        reject(()->f.envelope(missing,null,null),"来源模式缺少材料来源授权拒绝");
        TaskSession old=TaskSession.backpackFluidLogistics(f.plan,"old","world",Collections.emptyList());old.start();
        reject(()->new TaskRuntimeStore.Envelope(old.checkpoint(),f.config,null,Collections.emptyList(),null,Collections.emptyList(),null,
                f.initial,f.reserved,null,Collections.emptyList(),null),"旧背包材料模式不能夹带来源授权");
    }
    private static TaskRuntimeStore.Envelope round(TaskRuntimeStore.Envelope e){return TaskRuntimeStore.Envelope.fromData(e.toData());}
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
    private static void reject(Runnable r,String why){try{r.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(why);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static final class Fixture {
        final ExecutionPlan plan;
        final TaskSession session;
        final List<Binding> bindings=new ArrayList<Binding>();final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>();
        final List<Integer> reserved=Collections.nCopies(36,0);final List<GenericFluidTransfer.Result> fluids=new ArrayList<GenericFluidTransfer.Result>();
        final FluidBinding source=new FluidBinding(0,Role.SOURCE,WATER,new GenericFluidPort.Address("world",0,1,4,2,2));
        final FluidBinding input=new FluidBinding(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,3,4,2,1));
        final FluidBinding output=new FluidBinding(0,Role.OUTPUT,STEAM,new GenericFluidPort.Address("world",0,6,4,2,2));
        final Endpoint itemSource=Endpoint.inventory("world",0,9,4,2,1,0,-1);
        final TaskConfiguration config;
        Fixture(){this(false);}
        Fixture(boolean materials){
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"contract-only",STEAM,1000,1000,
                    materials?Collections.singletonMap("water-cell",1L):Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));
            session=TaskSession.backpackFluidSourceLogistics(plan,"task","world",materials
                    ?Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"water-cell").quantity(0,1)):Collections.emptyList());
            if(materials){bindings.add(new Binding(0,Role.SOURCE,itemSource));bindings.add(new Binding(0,Role.INPUT,Endpoint.inventory("world",0,3,4,2,1,0,1)));}
            for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,i)));initial.add(stack(i==0?"empty":null,i==0?1:0));}
            config=new TaskConfiguration("world",1,bindings,Arrays.asList(source,input,output)).withBackpackOutput();session.start();
            session.approvePrecheck(session.generation(),session.taskId,session.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);
            session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        }
        TaskRuntimeStore.Envelope envelope(GenericFluidTransfer.Request pending,GenericFluidTransfer.Result unknown){return envelope(config,pending,unknown);}
        TaskRuntimeStore.Envelope envelope(TaskConfiguration c,GenericFluidTransfer.Request pending,GenericFluidTransfer.Result unknown){return new TaskRuntimeStore.Envelope(session.checkpoint(),c,null,Collections.emptyList(),null,Collections.emptyList(),null,initial,reserved,pending,fluids,unknown);}
        TaskRuntimeStore.Envelope envelopeWith(List<GenericFluidTransfer.Result> receipts){return new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,Collections.emptyList(),null,Collections.emptyList(),null,initial,reserved,null,receipts,null);}
        GenericFluidTransfer.Request request(TaskSession.Pending action,FluidBinding binding,int slot,String before,int tankBefore,String after){
            List<Object> bag=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:initial){bag.add(value.toData());}bag.set(slot,stack(before,1).toData());
            String name=binding.fluidIdentity.equals(WATER)?"water":"steam";
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId","task","snapshotId","snapshot","actionId",action.actionId,"episode","episode","generation",action.generation,"bindingRevision",1L,"sequence",(long)(fluids.size()+1),"node",0L,"address",binding.address.toData(),"direction",binding.role==Role.INPUT?"CARRIER_TO_TANK":"TANK_TO_CARRIER","carrierSlot",slot,"fluidIdentity",binding.fluidIdentity,"amountMb",1000L,"backpackBefore",bag,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(name,tankBefore)),"carrierAfter",stack(after,1).toData()));
        }
        GenericFluidTransfer.Result result(GenericFluidTransfer.Request request,boolean confirmed,int actual,String after){
            List<Object> bag=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:request.backpackBefore){bag.add(value.toData());}bag.set(request.carrierSlot,stack(after,1).toData());
            int before=request.tanksBefore.get(0).amountMb;int amount=request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?before+actual:before-actual;
            return GenericFluidTransfer.Result.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-result","request",request.toData(),"status",confirmed?"CONFIRMED":"UNKNOWN","actualMb",actual,"reason",confirmed?"":"partial","backpackAfter",bag,"tanksAfter",Collections.singletonList(tank(request.fluidIdentity.equals(WATER)?"water":"steam",amount))));
        }
        Map<String,Object> tank(String name,int amount){return data("registryName",amount==0?null:name,"nbt",amount==0?null:"null","identity",amount==0?null:name.length()+":"+name+":null","amountMb",amount,"capacityMb",4000);}
    }
}
