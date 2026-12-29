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

/** 部分依赖耗用的纯状态与联合存档；不代替真实容器接口验收。 */
public final class PartialFluidProductSessionTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private PartialFluidProductSessionTest() { }
    public static void main(String[] args){
        partialAndReplay();legacyIsolation();unknownAndMalformed();
        System.out.println("PartialFluidProductSessionTest: "+checks+" checks passed");
    }
    private static void partialAndReplay(){
        Fixture fresh=new Fixture(true);
        TaskConfiguration refreshedConfig=new TaskConfiguration("world",2,fresh.config.bindings,fresh.config.fluidBindings).withBackpackOutput();
        TaskRuntimeStore.Envelope refreshed=TaskRuntimeStore.refreshUnstartedFluidConfiguration(fresh.envelope(null,null),fresh.session.plan,refreshedConfig,Collections.emptyList());
        check(number(refreshed.toData(),"runtimeSchema")==20&&refreshed.restore("world").partialFluidProducts(),"零动作配置刷新保留17/20及部分耗用权限");
        Fixture f=new Fixture(true);f.perform(TaskSession.Kind.FLUID_COLLECT,WATER,1000,0,"water1000");f.next();
        TaskSession.Pending producer=f.session.productCarriers().get(0);
        f.perform(TaskSession.Kind.FLUID_FEED,WATER,500,0,"water500");
        TaskRuntimeStore.Envelope first=f.round();TaskSession restored=first.restore("world");
        TaskSession.Pending residue=restored.productCarriers().get(0);
        check(residue!=null&&residue.amountMb==500&&residue.stepIndex==producer.stepIndex
                &&residue.actionId.equals(producer.actionId),"首消费者只用500，余500仍沿原产物归属受保护");
        check(first.fluidReceipts.get(1).backpackAfter.get(0).item.equals("water500"),"残液完整物品身份仅来自实际联合确认");
        check(number(first.toData(),"runtimeSchema")==20&&number(first.session,"schemaVersion")==17,"新部分协议严格runtime20/session17");
        Map<String,Object> downgraded=new LinkedHashMap<String,Object>(first.toData());downgraded.put("runtimeSchema",19L);
        reject(()->TaskRuntimeStore.Envelope.fromData(downgraded),"新会话不能降级到旧运行格式");
        Map<String,Object> old=new LinkedHashMap<String,Object>(first.session);old.put("schemaVersion",16L);
        reject(()->TaskSession.restore(old,"world"),"旧16重放不能接受部分依赖投入记录");
        f.perform(TaskSession.Kind.FLUID_COLLECT,STEAM,500,1,"steam500");f.next();
        f.perform(TaskSession.Kind.FLUID_FEED,WATER,500,0,"empty");
        TaskSession finalState=f.round().restore("world");
        check(!finalState.productCarriers().containsKey(0)&&finalState.productCarriers().get(1).amountMb==500,
                "末消费者耗尽原水容器，只释放水槽，另一种最终产物保留");
        check(f.bag.get(0).item.equals("empty")&&f.receipts.size()==4,"两次500注液衔接原1000产物，不重收或虚构液量");
        Map<String,Object> replayed=f.round().session;
        check(number(replayed,"schemaVersion")==17&&TaskSession.restore(replayed,"world").partialFluidProducts(),"完整重放保部分语义");
    }
    private static void legacyIsolation(){
        Fixture legacy=new Fixture(false);legacy.perform(TaskSession.Kind.FLUID_COLLECT,WATER,1000,0,"water1000");legacy.next();
        reject(()->legacy.session.beginFluid(TaskSession.Kind.FLUID_FEED,"partial-old",WATER,500,0),"旧16保持整份产物投入规则");
        check(!legacy.round().restore("world").partialFluidProducts(),"旧16不会因新代码自动启用部分排液");
        Fixture f=new Fixture(true);f.perform(TaskSession.Kind.FLUID_COLLECT,WATER,1000,0,"water1000");f.next();
        reject(()->f.session.beginFluid(TaskSession.Kind.FLUID_FEED,"too-much",WATER,501,0),"部分排液仍不能超本消费者500额度");
        reject(()->f.session.beginFluid(TaskSession.Kind.FLUID_FEED,"wrong-fluid",STEAM,500,0),"产物归属不能换流体身份");
    }
    private static void unknownAndMalformed(){
        Fixture f=new Fixture(true);f.perform(TaskSession.Kind.FLUID_COLLECT,WATER,1000,0,"water1000");f.next();
        TaskSession.Pending action=f.session.beginFluid(TaskSession.Kind.FLUID_FEED,"partial-pending",WATER,500,0);
        GenericFluidTransfer.Request request=f.request(action,"water500",2);
        check(f.envelope(request,null).restore("world").productCarriers().get(0).amountMb==1000,"未确认的部分pending不提前减少产物额度");
        GenericFluidTransfer.Request legacy=f.request(action,"water500",1);
        reject(()->f.envelope(legacy,null),"新会话的部分排液仍须显式第二版联合请求");
        GenericFluidTransfer.Request missingResidual=f.request(action,null,2);
        reject(()->f.envelope(missingResidual,null),"仍有500残液时不能用消耗空结果确认");
        GenericFluidTransfer.Result unknown=f.result(request,false,250);
        f.session.confirmUnknown(action.actionId);
        TaskRuntimeStore.Envelope observed=TaskRuntimeStore.Envelope.fromData(f.envelope(request,unknown).toData());
        TaskSession restored=observed.restore("world");
        check(restored.state()==TaskSession.State.NEEDS_CONFIRMATION&&restored.pending()!=null
                &&restored.productCarriers().get(0).amountMb==1000,"UNKNOWN重放保原1000及在途250物理证据，不猜测余量");
        reject(()->restored.beginFluid(TaskSession.Kind.FLUID_FEED,"replay",WATER,500,0),"UNKNOWN恢复禁止重新投液");
        Fixture different=new Fixture(true);different.perform(TaskSession.Kind.FLUID_COLLECT,WATER,1000,0,"water1000");different.next();
        different.perform(TaskSession.Kind.FLUID_FEED,WATER,500,0,"water500");different.perform(TaskSession.Kind.FLUID_COLLECT,STEAM,500,1,"steam500");different.next();
        TaskSession.Pending next=different.session.beginFluid(TaskSession.Kind.FLUID_FEED,"next",WATER,500,0);
        GenericFluidTransfer.Request good=different.request(next,"empty",2);
        Map<String,Object> malformed=new LinkedHashMap<String,Object>(good.toData());
        List<Object> before=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:good.backpackBefore){before.add(value.toData());}before.set(0,stack("water1000").toData());malformed.put("backpackBefore",before);
        GenericFluidTransfer.Request bad=GenericFluidTransfer.Request.fromData(malformed);
        reject(()->different.envelope(bad,null),"第二次耗用必须衔接首次真实water500，不能恢复成原water1000");
    }
    private static WorkbenchTransaction.Stack stack(String item){return new WorkbenchTransaction.Stack(item,item==null?0:1,64,64);}
    private static void ready(TaskSession s){s.approvePrecheck(s.generation(),s.taskId,s.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);s.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);}
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
    private static void reject(Runnable work,String why){try{work.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(why);}
    private static final class Fixture {
        final TaskSession session;final TaskConfiguration config;
        final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>(),bag=new ArrayList<WorkbenchTransaction.Stack>();
        final List<GenericFluidTransfer.Result> receipts=new ArrayList<GenericFluidTransfer.Result>();
        final List<Integer> reserved=Collections.nCopies(36,0);
        Fixture(boolean partial){
            List<ExecutionPlan.Node> nodes=Arrays.asList(node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList()),
                    node(1,STEAM,500,Collections.singletonMap(WATER,500L),Collections.singletonList(0)),
                    node(2,"product",1,Collections.singletonMap(WATER,500L),Collections.singletonList(0)));
            ExecutionPlan plan=ExecutionPlan.compile("snapshot",nodes,Arrays.asList(1,2)).selectConfiguredNodes(Arrays.asList(0,1,2));
            session=partial?TaskSession.backpackPartialFluidGraphLogistics(plan,"task","world",Collections.emptyList(),false)
                    :TaskSession.backpackFluidGraphLogistics(plan,"task","world",Collections.emptyList(),false);
            List<Binding> bindings=new ArrayList<Binding>();List<FluidBinding> fluids=new ArrayList<FluidBinding>();
            for(ExecutionPlan.Step step:plan.steps){int id=step.node.id;for(int slot=0;slot<36;slot++){bindings.add(new Binding(id,Role.BACKPACK,Endpoint.player("world",0,PLAYER,"player-main",1,slot)));}
                if(id<2){fluids.add(fluid(id,Role.OUTPUT,step.node.output));}else{bindings.add(new Binding(id,Role.OUTPUT,Endpoint.inventory("world",0,23,4,2,1,0,0)));}
                if(id>0){fluids.add(fluid(id,Role.INPUT,WATER));}
            }
            config=new TaskConfiguration("world",1,bindings,fluids).withBackpackOutput();
            for(int i=0;i<36;i++){initial.add(stack(i<2?"empty":null));}bag.addAll(initial);session.start();ready(session);
        }
        private ExecutionPlan.Node node(int id,String output,long amount,Map<String,Long> inputs,List<Integer> deps){return new ExecutionPlan.Node(id,"recipe"+id,output,amount,amount,Collections.emptyMap(),Collections.emptyMap(),inputs,deps,true,id<2?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);}
        private FluidBinding fluid(int id,Role role,String identity){return new FluidBinding(id,role,identity,new GenericFluidPort.Address("world",0,id*10+(role==Role.INPUT?2:3),4,2,1));}
        void next(){session.finishBatch();ready(session);}
        void perform(TaskSession.Kind kind,String identity,int amount,int slot,String after){TaskSession.Pending action=session.beginFluid(kind,"action"+receipts.size(),identity,amount,slot);GenericFluidTransfer.Result result=result(request(action,after,2),true,amount);check(session.confirmFluid(action.actionId,action.generation,amount),"完整联合动作确认");receipts.add(result);bag.clear();bag.addAll(result.backpackAfter);round();}
        TaskRuntimeStore.Envelope round(){return TaskRuntimeStore.Envelope.fromData(envelope(null,null).toData());}
        TaskRuntimeStore.Envelope envelope(GenericFluidTransfer.Request pending,GenericFluidTransfer.Result unknown){return new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,Collections.emptyList(),null,Collections.emptyList(),null,initial,reserved,pending,receipts,unknown);}
        GenericFluidTransfer.Request request(TaskSession.Pending action,String after,int version){
            boolean feed=action.kind==TaskSession.Kind.FLUID_FEED;FluidBinding binding=fluid(session.plan.steps.get(session.stepIndex()).node.id,feed?Role.INPUT:Role.OUTPUT,action.fluidIdentity);
            List<Object> before=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:bag){before.add(value.toData());}
            Map<String,Object> data=new LinkedHashMap<String,Object>(data("schemaVersion",version,"kind","fluid-carrier-joint-request","taskId","task","snapshotId","snapshot","actionId",action.actionId,"episode","episode","generation",action.generation,"bindingRevision",1L,"sequence",(long)receipts.size()+1,"node",binding.stepNodeId,"address",binding.address.toData(),"direction",feed?"CARRIER_TO_TANK":"TANK_TO_CARRIER","carrierSlot",action.carrierSlot,"fluidIdentity",action.fluidIdentity,"amountMb",action.amountMb,"backpackBefore",before,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(action.fluidIdentity,feed?0:action.amountMb)),"carrierAfter",stack(after).toData()));
            if(version==2){data.put("sourceSlot",action.carrierSlot);}return GenericFluidTransfer.Request.fromData(data);
        }
        GenericFluidTransfer.Result result(GenericFluidTransfer.Request request,boolean confirmed,int amount){List<Object> after=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:confirmed?request.expectedBackpack():request.backpackBefore){after.add(value.toData());}int tankAmount=request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?amount:request.amountMb-amount;return GenericFluidTransfer.Result.fromData(data("schemaVersion",1,"kind","fluid-carrier-joint-result","request",request.toData(),"status",confirmed?"CONFIRMED":"UNKNOWN","actualMb",amount,"reason",confirmed?"":"partial","backpackAfter",after,"tanksAfter",Collections.singletonList(tank(request.fluidIdentity,tankAmount))));}
        Map<String,Object> tank(String identity,int amount){String name=identity.substring(identity.indexOf(':')+1,identity.lastIndexOf(':'));return data("registryName",amount==0?null:name,"nbt",amount==0?null:"null","identity",amount==0?null:identity,"amountMb",amount,"capacityMb",4000);}
    }
}
