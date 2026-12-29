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

/** 上游满载产物跨节点存档与原空容器身份保护；不背书真实容器注册或机器兼容。 */
public final class FluidChainStoreTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null";
    private static int checks;
    private FluidChainStoreTest() { }
    public static void main(String[] args){
        for(boolean fluidLeaf:new boolean[]{false,true}){handoff(fluidLeaf);}
        configurationBoundaries();
        System.out.println("FluidChainStoreTest: "+checks+" checks passed");
    }
    private static void handoff(boolean fluidLeaf){
        Fixture f=new Fixture(fluidLeaf);
        check(number(round(f.envelope(null,null)).toData(),"runtimeSchema")==18,"链路线独立运行版本");
        TaskSession.Pending collected=f.session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"upstream",WATER,1000,0);
        GenericFluidTransfer.Request collect=f.request(collected,f.output,f.initial,1000,stack("water-cell",1));
        GenericFluidTransfer.Result filled=f.result(collect,true,1000);
        check(f.session.confirmFluid(collected.actionId,collected.generation,1000),"上游收货确认");f.fluids.add(filled);
        check(round(f.envelope(null,null)).restore("world").productCarriers().containsKey(0),"上游收货存档保留产物占用");
        for(long version=13;version<=17;version++){
            Map<String,Object> bad=new LinkedHashMap<String,Object>(f.envelope(null,null).toData());bad.put("runtimeSchema",version);
            reject(()->TaskRuntimeStore.Envelope.fromData(bad),"链会话不得按旧运行版本解释");
        }
        f.session.finishBatch();ready(f.session);
        check(round(f.envelope(null,null)).restore("world").stepIndex()==1,"节点推进后同一历史仍验证上游流体输出");
        TaskSession.Pending feeding=f.session.beginFluid(TaskSession.Kind.FLUID_FEED,"downstream",WATER,1000,0);
        GenericFluidTransfer.Request feed=f.request(feeding,f.input,filled.backpackAfter,0,stack("empty",1));
        TaskRuntimeStore.Envelope pending=round(f.envelope(feed,null));
        check(pending.pendingFluid!=null&&pending.restore("world").productCarriers().containsKey(0),"下游pending不提前释放产物槽");
        GenericFluidTransfer.Result unknown=f.result(feed,false,500);
        TaskRuntimeStore.Envelope unresolved=round(f.envelope(feed,unknown));
        check(unresolved.pendingFluidResult.actualMb==500&&unresolved.restore("world").productCarriers().containsKey(0),"未知部分注液保留原产物事实和未闭合动作");
        GenericFluidTransfer.Request wrongEmpty=f.request(feeding,f.input,filled.backpackAfter,0,stack("other-empty",1));
        reject(()->f.envelope(wrongEmpty,null),"下游不得换成另一空容器");
        GenericFluidTransfer.Request wrongLimit=f.request(feeding,f.input,filled.backpackAfter,0,new WorkbenchTransaction.Stack("empty",1,32,64));
        reject(()->f.envelope(wrongLimit,null),"恢复同名空容器也必须保留整件容量事实");
        GenericFluidTransfer.Result fed=f.result(feed,true,1000);
        check(f.session.confirmFluid(feeding.actionId,feeding.generation,1000),"下游精确耗用确认");f.fluids.add(fed);
        check(round(f.envelope(null,null)).restore("world").productCarriers().isEmpty(),"仅确认原容器排空后释放产物槽");
        List<GenericFluidTransfer.Result> badReceipts=Arrays.asList(filled,f.result(wrongEmpty,true,1000));
        reject(()->f.envelopeWith(badReceipts),"确认回执也不能改写原空容器身份");
    }
    private static void configurationBoundaries(){
        Fixture f=new Fixture(false);
        List<Binding> incomplete=new ArrayList<Binding>(f.bindings);incomplete.remove(71);
        TaskConfiguration missing=new TaskConfiguration("world",1,incomplete,Arrays.asList(f.output,f.input)).withBackpackOutput();
        reject(()->f.envelope(missing,null,null),"每个节点都必须完整配置36背包槽");
        List<Binding> wrongOutput=new ArrayList<Binding>(f.bindings);wrongOutput.remove(wrongOutput.size()-1);
        TaskConfiguration noItemOutput=new TaskConfiguration("world",1,wrongOutput,Arrays.asList(f.output,f.input)).withBackpackOutput();
        reject(()->f.envelope(noItemOutput,null,null),"物品叶节点不能借上游流体输出替代物品输出");
        Fixture fluid=new Fixture(true);
        TaskConfiguration missingFluidOutput=new TaskConfiguration("world",1,fluid.bindings,Arrays.asList(fluid.output,fluid.input)).withBackpackOutput();
        reject(()->fluid.envelope(missingFluidOutput,null,null),"流体叶节点必须有自身输出授权");
    }
    private static TaskRuntimeStore.Envelope round(TaskRuntimeStore.Envelope e){return TaskRuntimeStore.Envelope.fromData(e.toData());}
    private static void ready(TaskSession s){s.approvePrecheck(s.generation(),s.taskId,s.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);s.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
    private static void reject(Runnable action,String why){try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(why);}
    private static final class Fixture {
        final TaskSession session;
        final List<Binding> bindings=new ArrayList<Binding>();
        final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>();
        final List<Integer> reserved=Collections.nCopies(36,0);
        final List<GenericFluidTransfer.Result> fluids=new ArrayList<GenericFluidTransfer.Result>();
        final FluidBinding output=new FluidBinding(0,Role.OUTPUT,WATER,new GenericFluidPort.Address("world",0,1,4,2,2));
        final FluidBinding input=new FluidBinding(1,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,3,4,2,1));
        final FluidBinding leaf=new FluidBinding(1,Role.OUTPUT,STEAM,new GenericFluidPort.Address("world",0,6,4,2,2));
        final TaskConfiguration config;
        Fixture(boolean fluidLeaf){
            ExecutionPlan.Node source=new ExecutionPlan.Node(0,"upstream",WATER,1000,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
            ExecutionPlan.Node target=new ExecutionPlan.Node(1,"downstream",fluidLeaf?STEAM:"product",fluidLeaf?1000:1,fluidLeaf?1000:1,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.singletonList(0),true,fluidLeaf?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
            ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(source,target),Collections.singletonList(1));
            session=TaskSession.backpackFluidChainLogistics(plan,"task","world",Collections.emptyList());
            for(int node=0;node<2;node++){for(int slot=0;slot<36;slot++){bindings.add(new Binding(node,Role.BACKPACK,Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot)));}}
            for(int slot=0;slot<36;slot++){initial.add(stack(slot==0?"empty":null,slot==0?1:0));}
            if(!fluidLeaf){bindings.add(new Binding(1,Role.OUTPUT,Endpoint.inventory("world",0,6,4,2,1,0,0)));}
            config=new TaskConfiguration("world",1,bindings,fluidLeaf?Arrays.asList(output,input,leaf):Arrays.asList(output,input)).withBackpackOutput();
            session.start();ready(session);
        }
        TaskRuntimeStore.Envelope envelope(GenericFluidTransfer.Request pending,GenericFluidTransfer.Result unknown){return envelope(config,pending,unknown);}
        TaskRuntimeStore.Envelope envelope(TaskConfiguration c,GenericFluidTransfer.Request pending,GenericFluidTransfer.Result unknown){return new TaskRuntimeStore.Envelope(session.checkpoint(),c,null,Collections.emptyList(),null,Collections.emptyList(),null,initial,reserved,pending,fluids,unknown);}
        TaskRuntimeStore.Envelope envelopeWith(List<GenericFluidTransfer.Result> receipts){return new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,Collections.emptyList(),null,Collections.emptyList(),null,initial,reserved,null,receipts,null);}
        GenericFluidTransfer.Request request(TaskSession.Pending action,FluidBinding binding,List<WorkbenchTransaction.Stack> before,int tankBefore,WorkbenchTransaction.Stack after){
            List<Object> bag=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:before){bag.add(value.toData());}
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId","task","snapshotId","snapshot","actionId",action.actionId,"episode","episode","generation",action.generation,"bindingRevision",1L,"sequence",(long)(fluids.size()+1),"node",binding.stepNodeId,"address",binding.address.toData(),"direction",binding.role==Role.INPUT?"CARRIER_TO_TANK":"TANK_TO_CARRIER","carrierSlot",0,"fluidIdentity",WATER,"amountMb",1000L,"backpackBefore",bag,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(tankBefore)),"carrierAfter",after.toData()));
        }
        GenericFluidTransfer.Result result(GenericFluidTransfer.Request request,boolean confirmed,int actual){
            List<Object> bag=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:request.backpackBefore){bag.add(value.toData());}
            if(confirmed){bag.set(0,request.carrierAfter.toData());}
            int before=request.tanksBefore.get(0).amountMb,amount=request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?before+actual:before-actual;
            return GenericFluidTransfer.Result.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-result","request",request.toData(),"status",confirmed?"CONFIRMED":"UNKNOWN","actualMb",actual,"reason",confirmed?"":"partial","backpackAfter",bag,"tanksAfter",Collections.singletonList(tank(amount))));
        }
        Map<String,Object> tank(int amount){return data("registryName",amount==0?null:"water","nbt",amount==0?null:"null","identity",amount==0?null:WATER,"amountMb",amount,"capacityMb",4000);}
    }
}
