package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** 唯一Runtime真正驱动工作台、共享箱、机器；假端口只返回已发生的双端/九格事实。 */
public final class MixedMachineRuntimeTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private MixedMachineRuntimeTest() { }
    public static void main(String[] args) {
        completeAndRestore(new Fixture());
        completeAndRestore(new Fixture(2,Arrays.asList("ore",null,null,null,null,null,null,null,"ore")));
        completeAndRestore(new Fixture(3,Arrays.asList(null,"ore",null,"ore","ore",null,null,null,null)));
        completeAndRestore(new Fixture(2,Arrays.asList("ore",null,null,null,null,null,null,null,"ore"),true));
        completeAndRestore(new Fixture(2,Arrays.asList("ore",null,null,null,null,null,null,null,"ore"),true,true));
        stockAwareCraftSurplusUsesReceivingSlot();
        stockAwareTerminalAlreadyReceived();
        unknownWorkbench();
        System.out.println("MixedMachineRuntimeTest: "+checks+" checks passed");
    }
    private static void completeAndRestore(Fixture f) {
        Port port=new Port(f);TaskRuntime runtime=start(f,port);scan(runtime);
        if(f.plan.scoped()){verifyLegacyStockPlan(port);}
        runtime.enableAutomaticLogistics(f.permits);
        advance(runtime,160);
        check(runtime.phase()==TaskRuntime.Phase.READY&&runtime.reason().contains("等待产物"),"工作台完成后机器只等匹配产物："+runtime.reason());
        check(port.actions.equals(Arrays.asList("TAKE:ore","CRAFT:plate","DEPOSIT:plate","TAKE:plate","FEED:plate")),
                "先真实工作台取合存，再从同共享槽新取投机器，次序不可跳过");
        check(port.count(f.raw)==0&&port.count(f.intermediate)==0&&port.count(f.input)==1,"仅所选非空格原料消耗，中间成品由共享slot1搬至input71");
        check(port.last.receipts.size()==4&&port.last.workbenchReceipts.size()==1&&port.last.pendingIntent==null&&port.last.pendingWorkbench==null,
                "前五动作各独立回执已持久，未造机器加工回执");
        int runtimeSchema=f.plan.scoped()?11:7;
        check(((Number)port.last.toData().get("runtimeSchema")).intValue()==runtimeSchema,"同一Runtime统一保存两类动作");
        if(f.plan.scoped()){
            check(port.count(f.depositOnly)==63,"中间产物必须交给同时授权下游取料的槽");
        }
        port.put(f.input,null,0);TaskRuntime restored=new TaskRuntime(port);
        restored.restore(TaskRuntimeStore.Envelope.fromData(port.last.toData()),"world","restored",ExecutionPlan.Mode.ONE_RECIPE);
        scan(restored);restored.enableAutomaticLogistics(f.permits);advance(restored,45);
        check(port.actions.size()==5&&restored.reason().contains("等待产物"),"跨Store恢复后不重做工作台，不因input空重取投");
        port.put(f.output,"ingot",1);advance(restored,120);
        check(restored.phase()==TaskRuntime.Phase.COMPLETED,"等待后匹配外部产物真实收存并完成："+restored.reason());
        check(port.actions.equals(Arrays.asList("TAKE:ore","CRAFT:plate","DEPOSIT:plate","TAKE:plate","FEED:plate","COLLECT:ingot","DEPOSIT:ingot")),
                "完整混链只有七次实际效果，无返还或重复加工");
        check(port.count(f.finalSlot)==1&&port.count(f.output)==0&&port.count(bag(0))==1,"目标精确入共享箱，private书1保留");
        check(port.last.receipts.size()==6&&port.last.workbenchReceipts.size()==1&&port.last.pendingIntent==null,
                "六双端加一原生工作台回执严格持久完成");
        check(TaskRuntimeStore.Envelope.fromData(port.last.toData()).toData().equals(port.last.toData()),"最终混合存档可以完整严格重放");
    }
    private static void verifyLegacyStockPlan(Port port){
        Map<String,Object> savedStock=TaskConfiguration.map(port.last.session.get("stockPlan"));
        Map<String,Object> legacy=new LinkedHashMap<String,Object>(savedStock);
        legacy.put("targets",Arrays.asList(TaskConfiguration.data("node",0L,"target",0L),TaskConfiguration.data("node",7L,"target",1L)));
        Map<String,Object> savedEnvelope=new LinkedHashMap<String,Object>(port.last.toData());
        Map<String,Object> savedSession=new LinkedHashMap<String,Object>(port.last.session);
        savedSession.put("stockPlan",legacy);
        savedSession.put("stepIndex",1L);
        savedSession.put("schemaVersion",8L);
        savedEnvelope.put("session",savedSession);
        try{
            TaskRuntimeStore.Envelope.fromData(savedEnvelope);
            throw new AssertionError("新运行存档须拒绝旧会话版本");
        }catch(IllegalArgumentException expected){}
        savedEnvelope.put("runtimeSchema",10L);
        check(TaskRuntimeStore.Envelope.fromData(savedEnvelope).toData().equals(savedEnvelope),"旧混链库存决定按原规则严格重放");
    }
    private static void stockAwareTerminalAlreadyReceived(){
        Fixture f=new Fixture(2,Arrays.asList("ore",null,null,null,null,null,null,null,"ore"),true);
        Port port=new Port(f);
        port.put(f.finalSlot,"ingot",1);
        TaskRuntime runtime=start(f,port);
        advance(runtime,120);
        check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&port.actions.isEmpty(),"仅收货槽有最终成品时无需执行任何步骤");
    }
    private static void stockAwareCraftSurplusUsesReceivingSlot(){
        Fixture f=new Fixture(2,Arrays.asList("ore",null,null,null,null,null,null,null,"ore"),true,false,2);
        Port port=new Port(f);
        port.slots.put(f.intermediate.physicalSlotId(),new TaskRuntime.Slot(f.intermediate,null,0,1,64));
        TaskRuntime runtime=start(f,port);scan(runtime);runtime.enableAutomaticLogistics(f.permits);
        advance(runtime,180);
        check(runtime.phase()==TaskRuntime.Phase.READY&&runtime.reason().contains("等待产物"),"交接槽只容一件时，工作台余量正常存放："+runtime.reason()+" "+port.actions);
        check(port.count(f.input)==1&&port.count(f.depositOnly)==64,"下游取得一件，多出的成品存入普通接收槽");
    }
    private static void unknownWorkbench() {
        Fixture f=new Fixture();Port port=new Port(f);port.failCraft=true;TaskRuntime runtime=start(f,port);scan(runtime);runtime.enableAutomaticLogistics(f.permits);advance(runtime,60);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.last.pendingWorkbench!=null&&port.last.workbenchReceipts.isEmpty(),
                "工作台原生效果未知保留原pending，不造加工确认");
        check(port.actions.equals(Arrays.asList("TAKE:ore","CRAFT:plate")),"未知工作台后机器节点零取投");
        TaskRuntime restored=new TaskRuntime(port);restored.restore(TaskRuntimeStore.Envelope.fromData(port.last.toData()),"world","unknown",ExecutionPlan.Mode.ONE_RECIPE);advance(restored,30);
        check(restored.phase()==TaskRuntime.Phase.BLOCKED&&port.actions.size()==2,"恢复未知工作台pending不重新合成或派发后续机器");
    }
    private static TaskRuntime start(Fixture f,Port port){TaskRuntime runtime=new TaskRuntime(port);
        if(f.plan.scoped()){
            runtime.startStockAwareLogistics(f.plan,f.config,"mixed-task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(f.edit),f.permits);
        }else{
            runtime.startLogistics(f.plan,f.config,"mixed-task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(f.edit),f.permits);
        }
        return runtime;
    }
    private static final class Fixture {
        final Endpoint raw=storage(0),intermediate=storage(1),finalSlot=storage(2),depositOnly=storage(3),input=machine(71,1),output=machine(6,0),
                bench=Endpoint.block("world",0,2,4,1,"minecraft-workbench",1,0,-1);
        final ExecutionPlan plan;final TaskConfiguration config;final MachineInputConfiguration edit;final TaskRuntime.WorkbenchPermit permit;
        final List<TaskRuntime.WorkbenchPermit> permits;
        Fixture(){this(9,Collections.nCopies(9,"ore"));}
        Fixture(int materialCount,List<String> grid){this(materialCount,grid,false);}
        Fixture(int materialCount,List<String> grid,boolean stockAware){this(materialCount,grid,stockAware,false);}
        Fixture(int materialCount,List<String> grid,boolean stockAware,boolean indirectDependency){
            this(materialCount,grid,stockAware,indirectDependency,1);
        }
        Fixture(int materialCount,List<String> grid,boolean stockAware,boolean indirectDependency,int craftYield){
            ExecutionPlan.Node a=new ExecutionPlan.Node(0,"bench-recipe","plate",1,craftYield,Collections.singletonMap("ore",(long)materialCount),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
            ExecutionPlan.Node skipped=new ExecutionPlan.Node(3,"unconfigured","rod",1,1,Collections.singletonMap("plate",1L),Collections.<String,Long>emptyMap(),Collections.singletonList(0),true);
            ExecutionPlan.Node b=new ExecutionPlan.Node(7,"machine-recipe","ingot",1,1,Collections.singletonMap("plate",1L),Collections.<String,Long>emptyMap(),Collections.singletonList(indirectDependency?3:0),true);
            ExecutionPlan tree=ExecutionPlan.compile("snapshot",indirectDependency?Arrays.asList(a,skipped,b):Arrays.asList(a,b),Collections.singletonList(7));
            plan=stockAware?tree.selectConfiguredNodes(Arrays.asList(0,7)):tree;
            edit=MachineInputConfiguration.empty(plan,7).assign(71,"plate");
            permit=new TaskRuntime.WorkbenchPermit(0,a.recipeKey,a.output,a.target,a.outputPerRun,a.inputsPerRun,grid,bench);
            permits=Collections.singletonList(permit);
            List<Binding> bindings=new ArrayList<Binding>();
            for(int node:new int[]{0,7}){for(int slot=0;slot<(stockAware?2:3);slot++){bindings.add(new Binding(node,Role.SOURCE,storage(slot)));}
                for(int slot=0;slot<36;slot++){bindings.add(new Binding(node,Role.BACKPACK,bag(slot)));}}
            bindings.add(new Binding(0,Role.INPUT,bench));bindings.add(new Binding(0,Role.OUTPUT,bench));bindings.add(new Binding(0,Role.DEPOSIT,intermediate));
            if(stockAware){bindings.add(new Binding(0,Role.DEPOSIT,depositOnly));}
            bindings.add(new Binding(7,Role.INPUT,input));bindings.add(new Binding(7,Role.OUTPUT,output));bindings.add(new Binding(7,Role.DEPOSIT,finalSlot));
            config=new TaskConfiguration("world",1,bindings);
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final Fixture f;final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();final List<String> actions=new ArrayList<String>();
        TaskRuntimeStore.Envelope last;boolean failCraft;
        Port(Fixture f){
            this.f=f;
            for(int i=0;i<54;i++){put(storage(i),null,0);}
            for(int i=0;i<72;i++){put(machine(i,1),null,0);}
            for(int i=0;i<36;i++){put(bag(i),null,0);}
            put(f.raw,"ore",f.permit.inputs.get("ore").intValue());
            put(bag(0),"private-book",1);
            if(f.plan.scoped()){put(f.depositOnly,"plate",63);}
        }
        int count(Endpoint e){return slots.get(e.physicalSlotId()).count;}
        void put(Endpoint e,String item,int count){slots.put(e.physicalSlotId(),new TaskRuntime.Slot(e,item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint e){if("minecraft-workbench".equals(e.adapter)){throw new AssertionError("工作台不能假装持久库存");}
            TaskRuntime.Slot current=slots.get(e.physicalSlotId());return new TaskRuntime.Slot(e,current.item,current.count,current.slotLimit,current.stackLimit);}
        public List<TaskRuntime.Slot> readInventory(Endpoint anchor){List<TaskRuntime.Slot> result=new ArrayList<TaskRuntime.Slot>();
            for(int i=0;i<anchor.inventorySlots;i++){result.add(read(Endpoint.inventory("world",0,anchor.x,4,1,anchor.inventorySlots,i,anchor.side)));}return result;}
        public void validateWorkbench(Endpoint station){if(!station.toData().equals(f.bench.toData())){throw new AssertionError("错工作台");}}
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){last=TaskRuntimeStore.Envelope.fromData(envelope.toData());return CompletableFuture.completedFuture(null);}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("混链不能换另一执行器");}
        // 此假端口明确允许只读存放候选；原真实执行断言与故障注入保持。
        public boolean depositAllowed(org.betterautosteve.task.TransferIntent candidate,org.betterautosteve.task.TaskConfiguration configuration,
                java.util.List<org.betterautosteve.task.WorkbenchTransaction.Stack> before,java.util.List<Integer> reserved,String episode){return true;}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String episode,long sequence){
            check(last.pendingIntent!=null&&last.pendingIntent.actionId.equals(intent.actionId),"每双端效果前相同WAL pending已持久");
            check(before.size()==36&&reserved.size()==36&&reserved.get(0)==1&&"private-book".equals(before.get(0).item),"跨节点仍完整36bag与原始私人书预留");
            if(intent.kind==TaskSession.Kind.TAKE&&"plate".equals(intent.item)){
                check(last.workbenchReceipts.size()==1&&last.receipts.size()>=2&&count(f.intermediate)==1,"下游取料前上游加工和共享存放确认已落盘");}
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);
            check(from.count==intent.sourceBefore&&to.count==intent.targetBefore,"原生型双端回执按当前真实数量");
            actions.add(intent.kind.name()+":"+intent.item);
            slots.put(intent.source.physicalSlotId(),new TaskRuntime.Slot(intent.source,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,from.slotLimit,from.stackLimit));
            slots.put(intent.target.physicalSlotId(),new TaskRuntime.Slot(intent.target,intent.item,intent.targetExpectedAfter,to.slotLimit,to.stackLimit));
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
        public WorkbenchTransaction.Receipt craft(WorkbenchTransaction.Intent intent,String episode,long sequence){
            check(last.pendingWorkbench!=null&&last.pendingWorkbench.actionId.equals(intent.actionId),"原生型九格加工前相同WAL pending已持久");
            check(intent.before.size()==36&&intent.privateReserved.get(0)==1&&intent.grid.size()==9&&intent.inputs().equals(f.permit.inputs),"完整九格材料与全计划private基线核对");
            for(int gridSlot=0;gridSlot<9;gridSlot++){
                int source=intent.grid.get(gridSlot);String material=f.permit.grid.get(gridSlot);
                check(material==null?source==-1:source>=0&&material.equals(intent.before.get(source).item),"稀疏配方空格须为source=-1，其余格保持所选原料和位置");
            }
            actions.add("CRAFT:"+intent.output);if(failCraft){throw new IllegalStateException("原生工作台结果未知");}
            List<WorkbenchTransaction.Stack> after=new ArrayList<WorkbenchTransaction.Stack>();int[] used=new int[36];for(int source:intent.grid){if(source>=0){used[source]++;}}
            for(int i=0;i<36;i++){WorkbenchTransaction.Stack current=intent.before.get(i);int remaining=current.count-used[i];after.add(stack(remaining==0?null:current.item,remaining));}
            int target=-1;for(int i=0;i<36;i++){if(after.get(i).count==0){target=i;break;}}if(target<0){throw new AssertionError("没有加工产物空间");}
            after.set(target,stack(intent.output,(int)intent.outputCount));for(int i=0;i<36;i++){WorkbenchTransaction.Stack value=after.get(i);put(bag(i),value.item,value.count);}
            return new WorkbenchTransaction.Receipt(intent,episode,sequence,after,Collections.nCopies(9,stack(null,0)),stack(intent.output,(int)intent.outputCount),"net.minecraft.inventory.SlotCrafting");
        }
    }
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static Endpoint storage(int slot){return Endpoint.inventory("world",0,1,4,1,54,slot,1);}
    private static Endpoint machine(int slot,int side){return Endpoint.inventory("world",0,3,4,1,72,slot,side);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static void scan(TaskRuntime runtime){
        for(int i=0;i<300&&(runtime.phase()==TaskRuntime.Phase.SCANNING||runtime.stockDecisionPending());i++){runtime.tick();}
        check(runtime.phase()==TaskRuntime.Phase.READY,"混链完整扫描应READY："+runtime.reason());
    }
    private static void advance(TaskRuntime runtime,int count){for(int i=0;i<count;i++){runtime.tick();}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
