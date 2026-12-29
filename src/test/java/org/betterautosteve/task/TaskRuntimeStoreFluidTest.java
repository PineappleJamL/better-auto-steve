package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 纯Store合同：桶在测试item向量仅用于建立真实TAKE前缀，不作为产品载体配方证明。 */
public final class TaskRuntimeStoreFluidTest {
    private static int checks;
    private static final String FLUID="5:water:null";
    public static void main(String[] args)throws Exception {
        Fixture fixture=new Fixture();TaskSession.Pending action=fixture.session.beginFluid(TaskSession.Kind.FLUID_TAKE,"fluid-take",FLUID,1000,0);
        GenericFluidTransfer.Request request=fixture.request(action,false);TaskRuntimeStore.Envelope pending=fixture.envelope(request,Collections.<GenericFluidTransfer.Result>emptyList(),null);
        Map<String,Object> noCarrierChange=new LinkedHashMap<String,Object>(request.toData());noCarrierChange.put("carrierAfter",request.backpackBefore.get(0).toData());
        reject(()->GenericFluidTransfer.Request.fromData(noCarrierChange),"登记流体量变化却不改变完整载体身份必须拒绝");
        // 未闭合联合动作必须保护全部初始private，不能只核数量向量和计划fluid。
        List<WorkbenchTransaction.Stack> disconnected=new ArrayList<WorkbenchTransaction.Stack>(fixture.initial);disconnected.set(8,stack("replaced-book",1));
        reject(()->new TaskRuntimeStore.Envelope(fixture.session.checkpoint(),fixture.config,null,fixture.receipts,null,Collections.<WorkbenchTransaction.Receipt>emptyList(),null,disconnected,fixture.reserved,request,Collections.<GenericFluidTransfer.Result>emptyList(),null),"流体pending前缀不能替换initial private身份");
        check(((Number)pending.toData().get("runtimeSchema")).intValue()==6,"流体必须显式runtimeSchema6");
        Path file=Files.createTempDirectory("fluid-runtime-store-").resolve("task-runtime.json");TaskRuntimeStore.write(file,pending);
        TaskRuntimeStore.Envelope restored=TaskRuntimeStore.read(file);check(restored.pendingFluid!=null&&restored.restore("world").state()==TaskSession.State.NEEDS_CONFIRMATION,"流体pending同文件恢复待核对");
        check(!restored.restore("world").confirmFluid(action.actionId,action.generation,1000),"恢复旧代次不得确认或重发");
        GenericFluidTransfer.Result unknown=fixture.result(request,false,500);
        TaskRuntimeStore.write(file,fixture.envelope(request,Collections.<GenericFluidTransfer.Result>emptyList(),unknown));
        check(TaskRuntimeStore.read(file).pendingFluidResult.actualMb==500&&TaskRuntimeStore.read(file).fluidReceipts.isEmpty(),"真实部分未知量保留在pending旁，不计确认");
        reject(()->fixture.envelope(null,Collections.<GenericFluidTransfer.Result>emptyList(),unknown),"未知结果无pending不得落盘");
        Map<String,Object> changed=new LinkedHashMap<String,Object>(request.toData());changed.put("generation",request.generation+1);
        GenericFluidTransfer.Request wrongGeneration=GenericFluidTransfer.Request.fromData(changed);
        reject(()->fixture.envelope(wrongGeneration,Collections.<GenericFluidTransfer.Result>emptyList(),null),"错误代次不得替代pending");
        changed=new LinkedHashMap<String,Object>(request.toData());changed.put("node",1);GenericFluidTransfer.Request wrongNode=GenericFluidTransfer.Request.fromData(changed);
        reject(()->fixture.envelope(wrongNode,Collections.<GenericFluidTransfer.Result>emptyList(),null),"node id不能冒充stepIndex");
        Map<String,Object> wrongSide=new LinkedHashMap<String,Object>(request.toData());Map<String,Object> address=new LinkedHashMap<String,Object>(map(wrongSide.get("address")));address.put("side",5);wrongSide.put("address",address);
        GenericFluidTransfer.Request unauthorized=GenericFluidTransfer.Request.fromData(wrongSide);reject(()->fixture.envelope(unauthorized,Collections.<GenericFluidTransfer.Result>emptyList(),null),"未绑定side无权限");
        GenericFluidTransfer.Result confirmed=fixture.result(request,true,1000);check(fixture.session.confirmFluid(action.actionId,action.generation,1000),"会话只接受精确真实mB");
        fixture.fluidReceipts.add(confirmed);TaskRuntimeStore.write(file,fixture.envelope(null,fixture.fluidReceipts,null));
        restored=TaskRuntimeStore.read(file);check(restored.fluidReceipts.size()==1&&restored.receipts.size()==1,"物品TAKE与流体收据同日志顺序共同恢复");
        reject(()->fixture.envelope(null,Arrays.asList(confirmed,confirmed),null),"重复流体收据不得匹配一个记录");
        reject(()->fixture.envelope(null,Collections.singletonList(unknown),null),"UNKNOWN不能冒充已确认receipt");
        TaskSession.Pending feed=fixture.session.beginFluid(TaskSession.Kind.FLUID_FEED,"fluid-feed",FLUID,1000,0);GenericFluidTransfer.Request feedRequest=fixture.request(feed,true);
        TaskRuntimeStore.write(file,fixture.envelope(feedRequest,fixture.fluidReceipts,null));check(TaskRuntimeStore.read(file).pendingFluid.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK,"已确认满容器续投使用同完整背包链");
        Map<String,Object> badResult=new LinkedHashMap<String,Object>(confirmed.evidence);badResult.put("actualMb",999);
        reject(()->GenericFluidTransfer.Result.fromData(badResult),"确认量与完整守恒不等拒绝");
        Map<String,Object> badBag=new LinkedHashMap<String,Object>(feedRequest.toData());List<Object> bag=new ArrayList<Object>((List<?>)badBag.get("backpackBefore"));bag.set(8,stack(null,0).toData());badBag.put("backpackBefore",bag);
        reject(()->GenericFluidTransfer.Request.fromData(badBag),"private数量大于完整before拒绝");
        Map<String,Object> downgrade=new LinkedHashMap<String,Object>(pending.toData());downgrade.put("runtimeSchema",5L);reject(()->TaskRuntimeStore.Envelope.fromData(downgrade),"流体不能降级旧schema");
        TaskConfiguration legacy=new TaskConfiguration("world",1,fixture.bindings);check(!legacy.toData().containsKey("schemaVersion")&&TaskConfiguration.fromData(legacy.toData()).fluidBindings.isEmpty(),"旧配置无流体权限且写法保持");
        TaskConfiguration round=TaskConfiguration.fromData(fixture.config.toData());check(round.fluidBindings.size()==2&&((Number)round.toData().get("schemaVersion")).intValue()==2,"显式流体地址角色配置保存恢复");
        TaskConfiguration wrongDimension=new TaskConfiguration("world",1,fixture.bindings,Arrays.asList(new FluidBinding(7,Role.SOURCE,FLUID,new GenericFluidPort.Address("world",1,1,4,2,3)),new FluidBinding(7,Role.INPUT,FLUID,fixture.target)));
        reject(()->new TaskRuntimeStore.Envelope(fixture.session.checkpoint(),wrongDimension,null,fixture.receipts,null,Collections.<WorkbenchTransaction.Receipt>emptyList(),null,fixture.initial,fixture.reserved,feedRequest,fixture.fluidReceipts,null),"跨维度流体角色不得借当前玩家授权");
        Map<String,Object> extraConfig=new LinkedHashMap<String,Object>(fixture.config.toData());extraConfig.remove("schemaVersion");reject(()->TaskConfiguration.fromData(extraConfig),"去掉新配置版本不得偷带流体授权");
        Map<String,Object> extraRequest=new LinkedHashMap<String,Object>(request.toData());extraRequest.put("amountMb",1000.5);reject(()->GenericFluidTransfer.Request.fromData(extraRequest),"mB不得浮点截断");
        System.out.println("TaskRuntimeStoreFluidTest: "+checks+" checks");
    }
    private static void reject(Runnable operation,String reason){checks++;try{operation.run();throw new AssertionError(reason);}catch(IllegalArgumentException expected){/* 严格拒绝。 */}}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static final class Fixture {
        final ExecutionPlan plan;final TaskSession session;final List<Binding> bindings=new ArrayList<Binding>();final TaskConfiguration config;
        final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>(),before=new ArrayList<WorkbenchTransaction.Stack>();
        final List<Integer> reserved=new ArrayList<Integer>();final List<TransferReceipt> receipts=new ArrayList<TransferReceipt>();final List<GenericFluidTransfer.Result> fluidReceipts=new ArrayList<GenericFluidTransfer.Result>();
        final GenericFluidPort.Address source=new GenericFluidPort.Address("world",0,1,4,2,3),target=new GenericFluidPort.Address("world",0,3,4,2,2);
        Fixture(){
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(7,"test-contract","output",1,1,Collections.singletonMap("empty",1L),Collections.<String,Long>emptyMap(),Collections.singletonMap(FLUID,1000L),Collections.<Integer>emptyList(),true)),Collections.singletonList(7));
            MachineInputConfiguration edit=MachineInputConfiguration.empty(plan,7).assign(0,"empty").quantity(0,1);
            session=TaskSession.logistics(plan,"task","world",Collections.singletonList(edit));session.start();session.approvePrecheck(session.generation(),"task","snapshot","world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
            Endpoint chest=Endpoint.inventory("world",0,1,4,1,27,0,-1),input=Endpoint.inventory("world",0,3,4,2,2,0,1),output=Endpoint.inventory("world",0,3,4,2,2,1,0),deposit=Endpoint.inventory("world",0,1,4,3,27,0,-1);
            bindings.add(new Binding(7,Role.SOURCE,chest));bindings.add(new Binding(7,Role.INPUT,input));bindings.add(new Binding(7,Role.OUTPUT,output));bindings.add(new Binding(7,Role.DEPOSIT,deposit));
            for(int i=0;i<36;i++){bindings.add(new Binding(7,Role.BACKPACK,bag(i)));initial.add(stack(i==8?"book":null,i==8?1:0));reserved.add(i==8?1:0);}
            before.addAll(initial);before.set(0,stack("empty",1));config=new TaskConfiguration("world",1,bindings,Arrays.asList(new FluidBinding(7,Role.SOURCE,FLUID,source),new FluidBinding(7,Role.INPUT,FLUID,target)));
            TaskSession.Pending take=session.begin(TaskSession.Kind.TAKE,"empty",1,0);TransferIntent intent=new TransferIntent("task","snapshot",session.generation(),take.actionId,1,"episode",1,TaskSession.Kind.TAKE,"empty",1,chest,bag(0),1,0,64,64,0,0);
            receipts.add(new TransferReceipt(intent,"episode",2,null,0,"empty",1));session.confirm(take.actionId,session.generation(),1);
        }
        GenericFluidTransfer.Request request(TaskSession.Pending action,boolean feed){
            List<Object> bag=new ArrayList<Object>();for(WorkbenchTransaction.Stack slot:before){bag.add(slot.toData());}if(feed){bag.set(0,stack("filled",1).toData());}
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId","task","snapshotId","snapshot","actionId",action.actionId,"episode","episode","generation",action.generation,"bindingRevision",1L,"sequence",feed?4L:3L,"node",7L,"address",(feed?target:source).toData(),"direction",feed?"CARRIER_TO_TANK":"TANK_TO_CARRIER","carrierSlot",0L,"fluidIdentity",FLUID,"amountMb",1000L,"backpackBefore",bag,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(feed?0:2000)),"carrierAfter",stack(feed?"empty":"filled",1).toData()));
        }
        GenericFluidTransfer.Result result(GenericFluidTransfer.Request request,boolean confirmed,int amount){
            List<Object> after=new ArrayList<Object>();for(WorkbenchTransaction.Stack slot:before){after.add(slot.toData());}if(confirmed){after.set(0,stack("filled",1).toData());}
            return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1L,"request",request.toData(),"status",confirmed?"CONFIRMED":"UNKNOWN","actualMb",amount,"reason",confirmed?"":"partial","backpackAfter",after,"tanksAfter",Collections.singletonList(tank(2000-amount))));
        }
        Map<String,Object> tank(int amount){return data("registryName",amount==0?null:"water","nbt",amount==0?null:"null","identity",amount==0?null:FLUID,"amountMb",amount,"capacityMb",4000);}
        TaskRuntimeStore.Envelope envelope(GenericFluidTransfer.Request pending,List<GenericFluidTransfer.Result> fluids,GenericFluidTransfer.Result unknown){return new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,receipts,null,Collections.<WorkbenchTransaction.Receipt>emptyList(),null,initial,reserved,pending,fluids,unknown);}
    }
}
