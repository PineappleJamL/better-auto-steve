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

/** 多节点事实按同一背包重放；假回执不证明真实机器或超级缸兼容。 */
public final class FluidGraphStoreTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",OIL="3:oil:null";
    private static int checks;
    private FluidGraphStoreTest() { }
    public static void main(String[] args){
        linearGraph();joinWithSource();forkBudget();codecIsolation();
        System.out.println("FluidGraphStoreTest: "+checks+" checks passed");
    }
    private static void linearGraph(){
        Fixture f=new Fixture(linear(),false);
        f.perform(TaskSession.Kind.FLUID_COLLECT,WATER,0);f.next();
        check(f.round().restore("world").productCarriers().containsKey(0),"三节点范围保留第一节点产物");
        f.perform(TaskSession.Kind.FLUID_FEED,WATER,0);
        check(f.round().restore("world").productCarriers().isEmpty(),"中间节点投入确认释放原空容器");
        f.perform(TaskSession.Kind.FLUID_COLLECT,STEAM,0);f.next();
        TaskSession.Pending action=f.session.beginFluid(TaskSession.Kind.FLUID_FEED,"last-pending",STEAM,1000,0);
        GenericFluidTransfer.Request request=f.request(action,f.binding(TaskSession.Kind.FLUID_FEED,STEAM),stack("empty",1));
        TaskRuntimeStore.Envelope pending=TaskRuntimeStore.Envelope.fromData(f.envelope(request,null).toData());
        check(pending.restore("world").productCarriers().size()==1,"三节点末端pending不释放产物");
        GenericFluidTransfer.Result unknown=f.result(request,false,500);
        check(TaskRuntimeStore.Envelope.fromData(f.envelope(request,unknown).toData()).pendingFluidResult.actualMb==500,"末端部分未知结果完整往返");
        GenericFluidTransfer.Request wrong=f.request(action,f.binding(TaskSession.Kind.FLUID_FEED,STEAM),stack("other-empty",1));
        reject(()->f.envelope(wrong,null),"中间产物也须恢复其原空容器");
        GenericFluidTransfer.Result fed=f.result(request,true,1000);f.confirm(action,fed);
        check(f.round().restore("world").productCarriers().isEmpty()&&"empty".equals(f.bag.get(0).item),"末端投入确认后原空容器可循环复用");
    }
    private static void joinWithSource(){
        List<ExecutionPlan.Node> nodes=Arrays.asList(
                node(0,WATER,1000,Collections.singletonMap(OIL,1000L),Collections.emptyList(),true),
                node(1,STEAM,1000,Collections.emptyMap(),Collections.emptyList(),true),
                node(2,"product",1,fluids(WATER,1000,STEAM,1000),Arrays.asList(0,1),false));
        Fixture f=new Fixture(scoped(nodes,Collections.singletonList(2)),true);
        Map<String,Object> disabled=new LinkedHashMap<String,Object>(f.session.checkpoint());disabled.put("graphSources",false);
        Map<String,Object> denied=new LinkedHashMap<String,Object>(f.envelope(null,null).toData());denied.put("session",disabled);
        reject(()->TaskRuntimeStore.Envelope.fromData(denied),"未授来源权限的图会话不能夹带SOURCE绑定");
        f.perform(TaskSession.Kind.FLUID_TAKE,OIL,2);
        TaskSession restored=f.round().restore("world");
        check(restored.backpackFluidGraph()&&restored.backpackFluidSources()&&restored.sourcedFluidCarriers().containsKey(2),"来源开关与满载材料事实共同恢复");
        f.perform(TaskSession.Kind.FLUID_FEED,OIL,2);
        f.perform(TaskSession.Kind.FLUID_COLLECT,WATER,0);f.next();
        f.perform(TaskSession.Kind.FLUID_COLLECT,STEAM,1);f.next();
        check(f.round().restore("world").productCarriers().size()==2,"汇合节点前两种产物各保留独立物理槽");
        f.perform(TaskSession.Kind.FLUID_FEED,WATER,0);
        check(f.round().restore("world").productCarriers().keySet().equals(Collections.singleton(1)),"汇合消费只释放匹配上游槽");
        f.perform(TaskSession.Kind.FLUID_FEED,STEAM,1);
        restored=f.round().restore("world");
        check(restored.productCarriers().isEmpty()&&restored.sourcedFluidCarriers().isEmpty(),"来源与两条依赖耗用分别闭合");
        check("empty".equals(f.bag.get(0).item)&&"empty".equals(f.bag.get(1).item)&&"empty".equals(f.bag.get(2).item),"汇合材料卸液后全部原空容器留背包");
    }
    private static void forkBudget(){
        List<ExecutionPlan.Node> nodes=Arrays.asList(
                node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList(),true),
                node(1,"one",1,Collections.singletonMap(WATER,1000L),Collections.singletonList(0),false),
                node(2,"two",1,Collections.singletonMap(WATER,1000L),Collections.singletonList(0),false));
        ExecutionPlan oversold=scoped(nodes,Arrays.asList(1,2));
        reject(()->new Fixture(oversold,false),"同一产物额度不能同时许给两个分支");
        nodes=Arrays.asList(node(0,WATER,2000,Collections.emptyMap(),Collections.emptyList(),true),nodes.get(1),nodes.get(2));
        Fixture legal=new Fixture(scoped(nodes,Arrays.asList(1,2)),false);
        check(number(legal.round().toData(),"runtimeSchema")==19,"足额分支有独立可恢复运行格式");
    }
    private static void codecIsolation(){
        Fixture graph=new Fixture(linear(),false);
        Map<String,Object> encoded=graph.envelope(null,null).toData();
        check(number(encoded,"runtimeSchema")==19&&number(graph.session.checkpoint(),"schemaVersion")==16,"graph存档严格19与16");
        for(long old=13;old<=18;old++){
            Map<String,Object> bad=new LinkedHashMap<String,Object>(encoded);bad.put("runtimeSchema",old);
            reject(()->TaskRuntimeStore.Envelope.fromData(bad),"graph不能注入旧运行编码");
        }
        Map<String,Object> missing=new LinkedHashMap<String,Object>(graph.session.checkpoint());missing.remove("graphSources");
        Map<String,Object> bad=new LinkedHashMap<String,Object>(encoded);bad.put("session",missing);
        reject(()->TaskRuntimeStore.Envelope.fromData(bad),"来源开关字段不得缺失后推测");
        ExecutionPlan oldPlan=ExecutionPlan.compile("snapshot",Arrays.asList(
                node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList(),true),
                node(1,"product",1,Collections.singletonMap(WATER,1000L),Collections.singletonList(0),false)),Collections.singletonList(1));
        TaskSession old=TaskSession.backpackFluidChainLogistics(oldPlan,"task","world",Collections.emptyList());
        Map<String,Object> upgrade=new LinkedHashMap<String,Object>(encoded);upgrade.put("session",old.checkpoint());
        reject(()->TaskRuntimeStore.Envelope.fromData(upgrade),"runtime19不能升级解释旧会话");
    }
    private static ExecutionPlan linear(){return scoped(Arrays.asList(
            node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList(),true),
            node(1,STEAM,1000,Collections.singletonMap(WATER,1000L),Collections.singletonList(0),true),
            node(2,"product",1,Collections.singletonMap(STEAM,1000L),Collections.singletonList(1),false)),Collections.singletonList(2));}
    private static ExecutionPlan scoped(List<ExecutionPlan.Node> nodes,List<Integer> roots){ExecutionPlan p=ExecutionPlan.compile("snapshot",nodes,roots);List<Integer> selected=new ArrayList<Integer>();for(ExecutionPlan.Step step:p.steps){selected.add(step.node.id);}return p.selectConfiguredNodes(selected);}
    private static ExecutionPlan.Node node(int id,String output,long target,Map<String,Long> inputs,List<Integer> deps,boolean fluid){return new ExecutionPlan.Node(id,"recipe"+id,output,target,fluid?1000:1,Collections.emptyMap(),Collections.emptyMap(),inputs,deps,true,fluid?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);}
    private static Map<String,Long> fluids(String a,long x,String b,long y){Map<String,Long> values=new LinkedHashMap<String,Long>();values.put(a,x);values.put(b,y);return values;}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static void ready(TaskSession s){s.approvePrecheck(s.generation(),s.taskId,s.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);s.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);}
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
    private static void reject(Runnable action,String why){try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(why);}
    private static final class Fixture {
        final TaskSession session;final TaskConfiguration config;
        final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>(),bag=new ArrayList<WorkbenchTransaction.Stack>();
        final List<Integer> reserved=Collections.nCopies(36,0);
        final List<GenericFluidTransfer.Result> receipts=new ArrayList<GenericFluidTransfer.Result>();
        Fixture(ExecutionPlan plan,boolean sources){
            session=TaskSession.backpackFluidGraphLogistics(plan,"task","world",Collections.emptyList(),sources);
            List<Binding> bindings=new ArrayList<Binding>();List<FluidBinding> fluids=new ArrayList<FluidBinding>();
            for(ExecutionPlan.Step step:plan.steps){int node=step.node.id;
                for(int slot=0;slot<36;slot++){bindings.add(new Binding(node,Role.BACKPACK,Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot)));}
                if(step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){fluids.add(fluid(node,Role.OUTPUT,step.node.output));}
                else{bindings.add(new Binding(node,Role.OUTPUT,Endpoint.inventory("world",0,node*10+3,4,2,1,0,0)));}
                for(String identity:step.node.fluidInputsMbPerRun.keySet()){fluids.add(fluid(node,Role.INPUT,identity));if(sources&&OIL.equals(identity)){fluids.add(fluid(node,Role.SOURCE,identity));}}
            }
            config=new TaskConfiguration("world",1,bindings,fluids).withBackpackOutput();
            for(int slot=0;slot<36;slot++){initial.add(stack(slot<3?"empty":null,slot<3?1:0));}bag.addAll(initial);
            session.start();ready(session);
        }
        FluidBinding fluid(int node,Role role,String identity){return new FluidBinding(node,role,identity,new GenericFluidPort.Address("world",0,node*10+(role==Role.SOURCE?1:role==Role.INPUT?2:3),4,2,1));}
        FluidBinding binding(TaskSession.Kind kind,String identity){Role role=kind==TaskSession.Kind.FLUID_COLLECT?Role.OUTPUT:kind==TaskSession.Kind.FLUID_TAKE?Role.SOURCE:Role.INPUT;int node=session.plan.steps.get(session.stepIndex()).node.id;for(FluidBinding b:config.fluidBindings){if(b.stepNodeId==node&&b.role==role&&b.fluidIdentity.equals(identity)){return b;}}throw new AssertionError("缺少测试流体端口");}
        void next(){session.finishBatch();ready(session);}
        void perform(TaskSession.Kind kind,String identity,int slot){TaskSession.Pending action=session.beginFluid(kind,"action"+receipts.size(),identity,1000,slot);GenericFluidTransfer.Request request=request(action,binding(kind,identity),stack(kind==TaskSession.Kind.FLUID_FEED?"empty":"filled:"+identity,1));confirm(action,result(request,true,1000));round();}
        void confirm(TaskSession.Pending action,GenericFluidTransfer.Result result){check(session.confirmFluid(action.actionId,action.generation,1000),"精确联合动作确认");receipts.add(result);bag.clear();bag.addAll(result.backpackAfter);}
        TaskRuntimeStore.Envelope round(){return TaskRuntimeStore.Envelope.fromData(envelope(null,null).toData());}
        TaskRuntimeStore.Envelope envelope(GenericFluidTransfer.Request pending,GenericFluidTransfer.Result unknown){return new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,Collections.emptyList(),null,Collections.emptyList(),null,initial,reserved,pending,receipts,unknown);}
        GenericFluidTransfer.Request request(TaskSession.Pending action,FluidBinding binding,WorkbenchTransaction.Stack after){List<Object> before=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:bag){before.add(value.toData());}boolean feed=action.kind==TaskSession.Kind.FLUID_FEED;return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId","task","snapshotId","snapshot","actionId",action.actionId,"episode","episode","generation",action.generation,"bindingRevision",1L,"sequence",(long)(receipts.size()+1),"node",binding.stepNodeId,"address",binding.address.toData(),"direction",feed?"CARRIER_TO_TANK":"TANK_TO_CARRIER","carrierSlot",action.carrierSlot,"fluidIdentity",binding.fluidIdentity,"amountMb",1000L,"backpackBefore",before,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(binding.fluidIdentity,feed?0:1000)),"carrierAfter",after.toData()));}
        GenericFluidTransfer.Result result(GenericFluidTransfer.Request request,boolean confirmed,int actual){List<Object> after=new ArrayList<Object>();for(WorkbenchTransaction.Stack value:request.backpackBefore){after.add(value.toData());}if(confirmed){after.set(request.carrierSlot,request.carrierAfter.toData());}int amount=request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?actual:1000-actual;return GenericFluidTransfer.Result.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-result","request",request.toData(),"status",confirmed?"CONFIRMED":"UNKNOWN","actualMb",actual,"reason",confirmed?"":"partial","backpackAfter",after,"tanksAfter",Collections.singletonList(tank(request.fluidIdentity,amount))));}
        Map<String,Object> tank(String identity,int amount){String name=identity.substring(identity.indexOf(':')+1,identity.lastIndexOf(':'));return data("registryName",amount==0?null:name,"nbt",amount==0?null:"null","identity",amount==0?null:identity,"amountMb",amount,"capacityMb",4000);}
    }
}
