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

/** 流体材料与物品产物共用真实格式回执链，不把运输容器当配方材料。 */
public final class ItemFluidBackpackStoreTest {
    private static final String WATER="5:water:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private ItemFluidBackpackStoreTest() { }
    public static void main(String[] args){
        for(boolean sources:new boolean[]{false,true}){flow(sources);}
        System.out.println("ItemFluidBackpackStoreTest: "+checks+" checks passed");
    }
    private static void flow(boolean sources){
        Fixture f=new Fixture(sources);
        check(number(round(f.envelope(null)).toData(),"runtimeSchema")== (sources?17:16),"物品产物独立运行版本");
        TaskSession.Pending feed=f.session.beginFluid(TaskSession.Kind.FLUID_FEED,"feed",WATER,1000,0);
        GenericFluidTransfer.Request request=f.request(feed);
        check(round(f.envelope(request)).pendingFluid!=null,"材料pending完整往返");
        Map<String,Object> downgraded=new LinkedHashMap<String,Object>(f.envelope(request).toData());downgraded.put("runtimeSchema",sources?15L:14L);
        reject(()->TaskRuntimeStore.Envelope.fromData(downgraded),"物品产物不能降级为流体产物运行版");
        GenericFluidTransfer.Result receipt=f.result(request);
        check(f.session.confirmFluid(feed.actionId,feed.generation,1000),"精确材料投入确认");f.fluids.add(receipt);
        check(round(f.envelope(null)).fluidReceipts.size()==1,"材料与物品收货前缀可恢复");
        TaskSession.Pending collect=f.session.begin(TaskSession.Kind.COLLECT,"product",1,0);
        TransferIntent intent=new TransferIntent("task","snapshot",collect.generation,collect.actionId,1,"episode",3,TaskSession.Kind.COLLECT,"product",1,
                f.output,bag(1),1,0,64,64,0,0);
        TransferReceipt collected=new TransferReceipt(intent,"episode",4,null,0,"product",1);
        check(f.session.confirm(collect.actionId,collect.generation,1),"普通物品产物按件确认");f.items.add(collected);
        check(round(f.envelope(null)).receipts.size()==1,"物品回执和流体回执同档恢复");
        f.session.finishBatch();check(round(f.envelope(null)).restore("world").stepIndex()==1,"物品产物留背包且空桶保留后完成");
        List<Binding> missing=new ArrayList<Binding>(f.bindings);missing.remove(0);
        TaskConfiguration noOutput=new TaskConfiguration("world",1,missing,f.config.fluidBindings).withBackpackOutput();
        reject(()->f.envelope(noOutput,null),"物品产物须正规物品OUTPUT角色");
        List<FluidBinding> wrong=new ArrayList<FluidBinding>(f.config.fluidBindings);wrong.add(new FluidBinding(0,Role.OUTPUT,WATER,f.input.address));
        TaskConfiguration fluidOutput=new TaskConfiguration("world",1,f.bindings,wrong).withBackpackOutput();
        reject(()->f.envelope(fluidOutput,null),"物品产物不能借流体OUTPUT配置");
    }
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static TaskRuntimeStore.Envelope round(TaskRuntimeStore.Envelope e){return TaskRuntimeStore.Envelope.fromData(e.toData());}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable r,String reason){try{r.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(reason);}
    private static final class Fixture {
        final TaskSession session;final TaskConfiguration config;
        final List<Binding> bindings=new ArrayList<Binding>();final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>();
        final List<Integer> reserved=Collections.nCopies(36,0);final List<GenericFluidTransfer.Result> fluids=new ArrayList<GenericFluidTransfer.Result>();
        final List<TransferReceipt> items=new ArrayList<TransferReceipt>();
        final Endpoint output=Endpoint.inventory("world",0,3,4,2,1,0,2);
        final FluidBinding input=new FluidBinding(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,3,4,2,1));
        Fixture(boolean sources){
            ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"contract-only","product",1,1,
                    Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT)),Collections.singletonList(0));
            session=TaskSession.backpackItemFluidLogistics(plan,"task","world",Collections.emptyList(),sources);
            bindings.add(new Binding(0,Role.OUTPUT,output));
            for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));initial.add(stack(i==0?"water-cell":null,i==0?1:0));}
            List<FluidBinding> fluidBindings=new ArrayList<FluidBinding>();fluidBindings.add(input);
            if(sources){fluidBindings.add(new FluidBinding(0,Role.SOURCE,WATER,new GenericFluidPort.Address("world",0,1,4,2,2)));}
            config=new TaskConfiguration("world",1,bindings,fluidBindings).withBackpackOutput();session.start();
            session.approvePrecheck(session.generation(),"task","snapshot","world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);
            session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        }
        TaskRuntimeStore.Envelope envelope(GenericFluidTransfer.Request pending){return envelope(config,pending);}
        TaskRuntimeStore.Envelope envelope(TaskConfiguration configuration,GenericFluidTransfer.Request pending){return new TaskRuntimeStore.Envelope(session.checkpoint(),configuration,null,items,null,Collections.emptyList(),null,initial,reserved,pending,fluids,null);}
        GenericFluidTransfer.Request request(TaskSession.Pending action){
            List<Object> before=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:initial){before.add(value.toData());}
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId","task","snapshotId","snapshot","actionId",action.actionId,"episode","episode","generation",action.generation,"bindingRevision",1L,"sequence",1L,"node",0L,"address",input.address.toData(),"direction","CARRIER_TO_TANK","carrierSlot",0L,"fluidIdentity",WATER,"amountMb",1000L,"backpackBefore",before,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(0)),"carrierAfter",stack("empty",1).toData()));
        }
        GenericFluidTransfer.Result result(GenericFluidTransfer.Request request){
            List<Object> after=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:initial){after.add(value.toData());}after.set(0,stack("empty",1).toData());
            return GenericFluidTransfer.Result.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-result","request",request.toData(),"status","CONFIRMED","actualMb",1000L,"reason","","backpackAfter",after,"tanksAfter",Collections.singletonList(tank(1000))));
        }
        Map<String,Object> tank(int amount){return data("registryName",amount==0?null:"water","nbt",amount==0?null:"null","identity",amount==0?null:WATER,"amountMb",amount,"capacityMb",4000);}
    }
}
