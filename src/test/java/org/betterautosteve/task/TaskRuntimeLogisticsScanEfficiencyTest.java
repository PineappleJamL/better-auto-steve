package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 完成持久屏障后的新批先核可用产物；不可达原料不得阻止已有目标收存。 */
public final class TaskRuntimeLogisticsScanEfficiencyTest {
    private static int checks;
    private TaskRuntimeLogisticsScanEfficiencyTest() { }
    public static void main(String[] args) {
        repeatedBatchUsesExistingOutput();
        nextNodeUsesExistingOutputAfterFinish();
        insufficientOutputReadsMaterialsBeforeStopping();
        ordinaryHistoryAndPhysicalAliasesStillStop();
        privateDriftStillStops();
        restoreAndInitialStartStillScanAll();
        System.out.println("TaskRuntimeLogisticsScanEfficiencyTest: "+checks+" checks passed");
    }
    private static void repeatedBatchUsesExistingOutput() {
        Fixture f=new Fixture(false,0);f.port.put(output(0),"a",5);f.start();f.firstFinish();
        f.port.denySource=true;f.port.resetVisits();f.advance(160);
        check(f.runtime.phase()==TaskRuntime.Phase.COMPLETED,"target5/yield3第二批已有2产物时，不可达来源不能阻断完成："+f.runtime.reason());
        check(f.port.collects.equals(Arrays.asList(3L,2L))&&f.port.count(deposit(0))==5,"按原目标只收存3+2");
        check(f.port.sourceApproaches==0&&f.port.sourceReads==0,"完成后已有产物不再巡回独立原料箱");
        check(f.port.takes==0&&f.port.feeds==0&&f.port.count(bag(0))==1,"无取投且私人书保留");
    }
    private static void nextNodeUsesExistingOutputAfterFinish() {
        Fixture f=new Fixture(true,0);f.port.put(output(0),"a",1);f.port.put(output(2),"b",1);f.start();f.firstFinish();
        int moves=f.port.moves;
        for(int tick=0;tick<20;tick++){f.runtime.tick();}
        check(f.port.moves==moves&&f.port.count(deposit(2))==0,"A完成Future未确认前B零动作");
        f.port.denySource=true;f.port.resetVisits();f.advance(150);
        check(f.runtime.phase()==TaskRuntime.Phase.COMPLETED&&f.port.count(deposit(0))==1&&f.port.count(deposit(2))==1,"A完成落盘后B现成输出可独立收存");
        check(f.port.sourceApproaches==0&&f.port.sourceReads==0&&f.port.firstMachineApproaches==0,"不巡回来源或已完成的A机器");
        check(output(2).physicalInventoryId().equals(f.port.firstVisitedInventory),"新批先到当前输出机器，再到成品去向");
        check(f.port.last.receipts.size()==4&&f.port.last.pendingIntent==null,"两步真实双端回执保留");
    }
    private static void insufficientOutputReadsMaterialsBeforeStopping() {
        Fixture shortage=new Fixture(true,0);shortage.port.put(output(0),"a",1);shortage.start();shortage.firstFinish();shortage.port.resetVisits();shortage.advance(140);
        check(shortage.runtime.phase()==TaskRuntime.Phase.BLOCKED&&shortage.runtime.reason().contains("不足"),"B无产物且来源空时明确缺料停止");
        check(shortage.port.sourceReads>0&&shortage.port.secondInputReads>0&&shortage.port.moves==2,"缺料前新读当前来源及输入，不把缓存空授权新动作");
        int reads=shortage.port.sourceReads;shortage.advance(30);check(shortage.port.sourceReads==reads,"可靠缺料后不重复巡回");
        Fixture full=new Fixture(true,1);full.port.put(output(0),"a",1);full.start();full.firstFinish();
        full.port.put(input(2),"ore",64);full.port.resetVisits();full.advance(140);
        check(full.runtime.phase()==TaskRuntime.Phase.BLOCKED&&full.port.moves==2&&full.port.takes==0,"新输入容量不足不得先拿材料");
        check(full.port.sourceReads>0&&full.port.secondInputReads>0,"输入检查和来源均是完成后新观察");
    }
    private static void privateDriftStillStops() {
        Fixture f=new Fixture(true,0);f.port.put(output(0),"a",1);f.port.put(output(2),"b",1);f.start();f.firstFinish();
        f.port.put(bag(0),null,0);f.advance(100);
        check(f.runtime.phase()==TaskRuntime.Phase.BLOCKED&&f.port.moves==2,"缩小扫描不能重归私人基线或忽略书漂移");
    }
    private static void ordinaryHistoryAndPhysicalAliasesStillStop() {
        Fixture sourceDrift=new Fixture(true,1);sourceDrift.port.put(output(0),"a",1);sourceDrift.start();sourceDrift.firstFinish();
        sourceDrift.port.put(source(),null,0);sourceDrift.port.resetVisits();sourceDrift.advance(120);
        check(sourceDrift.runtime.phase()==TaskRuntime.Phase.BLOCKED&&sourceDrift.port.sourceReads>0&&sourceDrift.port.moves==2,
                "补扫真实来源时拒绝未记录变化，不拿旧正向缓存授权TAKE");
        Fixture alias=new Fixture(true,0,true);alias.port.put(output(0),"a",1);alias.port.put(output(2),"b",1);alias.start();alias.firstFinish();
        alias.port.put(depositAlias(),"private-material",2);alias.advance(120);
        check(alias.runtime.phase()==TaskRuntime.Phase.BLOCKED&&alias.port.moves==2,"去向同物理箱其它配置角色槽漂移仍拒绝，不能只核目标槽");
    }
    private static void restoreAndInitialStartStillScanAll() {
        Fixture initial=new Fixture(true,0);initial.port.put(output(0),"a",1);initial.port.denySource=true;initial.startWithoutScan();initial.advance(30);
        check(initial.runtime.phase()==TaskRuntime.Phase.SCANNING&&initial.port.moves==0&&initial.port.sourceApproaches>0,"首次启动仍须完整配置扫描");
        Fixture original=new Fixture(true,0);original.port.put(output(0),"a",1);original.port.put(output(2),"b",1);original.start();original.firstFinish();
        Fixture restored=new Fixture(true,0);restored.port.values.clear();restored.port.values.putAll(original.port.values);restored.port.denySource=true;
        restored.runtime.restore(TaskRuntimeStore.Envelope.fromData(original.port.last.toData()),"world","after-restart",ExecutionPlan.Mode.ONE_RECIPE);restored.advance(30);
        check(restored.runtime.phase()==TaskRuntime.Phase.SCANNING&&restored.port.moves==0&&restored.port.sourceApproaches>0,"恢复仍完整重扫，不继承同进程缩小范围资格");
    }
    private static final class Fixture {
        final ExecutionPlan plan;final TaskConfiguration config;final List<MachineInputConfiguration> inputs;final Fake port=new Fake();final TaskRuntime runtime=new TaskRuntime(port);
        Fixture(boolean two,int sourceCount) {this(two,sourceCount,false);}
        Fixture(boolean two,int sourceCount,boolean alias) {
            ExecutionPlan.Node first=node(0,"a",two?1:5,two?1:3),second=node(2,"b",1,1);
            plan=ExecutionPlan.compile("snapshot",two?Arrays.asList(first,second):Collections.singletonList(first),two?Arrays.asList(0,2):Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();List<MachineInputConfiguration> edits=new ArrayList<MachineInputConfiguration>();
            for(ExecutionPlan.Step step:plan.steps) {
                int id=step.node.id;bindings.add(new Binding(id,Role.SOURCE,source()));bindings.add(new Binding(id,Role.DEPOSIT,deposit(id)));
                if(alias&&id==2){bindings.add(new Binding(id,Role.SOURCE,depositAlias()));port.put(depositAlias(),"private-material",1);}
                bindings.add(new Binding(id,Role.INPUT,input(id)));bindings.add(new Binding(id,Role.OUTPUT,output(id)));
                for(int slot=0;slot<36;slot++){bindings.add(new Binding(id,Role.BACKPACK,bag(slot)));}
                edits.add(MachineInputConfiguration.empty(plan,id).assign(0,"ore").quantity(0,1));
                port.put(input(id),null,0);port.put(output(id),null,0);port.put(deposit(id),null,0);
            }
            config=new TaskConfiguration("world",1,bindings);inputs=edits;port.put(source(),sourceCount==0?null:"ore",sourceCount);
            for(int slot=0;slot<36;slot++){port.put(bag(slot),slot==0?"book":null,slot==0?1:0);}
        }
        void startWithoutScan(){runtime.startLogistics(plan,config,"task","episode",ExecutionPlan.Mode.ONE_RECIPE,inputs);}
        void start(){startWithoutScan();advance(20);check(runtime.phase()==TaskRuntime.Phase.READY,"首次完整扫描就绪");runtime.enableAutomaticLogistics();}
        void firstFinish(){for(int tick=0;tick<150;tick++){if(port.last!=null&&port.last.receipts.size()==2&&port.last.pendingIntent==null
                    &&runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED&&((List<?>)port.last.session.get("batches")).size()==1
                    &&Boolean.TRUE.equals(((Map<?,?>)((List<?>)port.last.session.get("batches")).get(0)).get("finished"))){return;}advance(1);}
            throw new AssertionError("未到达首批完成屏障："+runtime.phase()+" / "+runtime.reason());}
        void advance(int ticks){for(int tick=0;tick<ticks;tick++){port.ack();runtime.tick();}}
    }
    private static final class Fake implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> values=new LinkedHashMap<String,TaskRuntime.Slot>();final List<Long> collects=new ArrayList<Long>();
        CompletableFuture<Void> pending;TaskRuntimeStore.Envelope last,durable;boolean denySource;String firstVisitedInventory;int moves,takes,feeds,sourceReads,sourceApproaches,firstMachineApproaches,secondInputReads;
        void put(Endpoint endpoint,String item,long count){values.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,item,count,64,64));}
        int count(Endpoint endpoint){return values.get(endpoint.physicalSlotId()).count;}
        void resetVisits(){sourceReads=0;sourceApproaches=0;firstMachineApproaches=0;secondInputReads=0;firstVisitedInventory=null;}
        void ack(){if(pending!=null&&!pending.isDone()){durable=last;pending.complete(null);}}
        @Override public boolean prepareWorkspace(List<Endpoint> endpoints,String episode){for(Endpoint endpoint:endpoints){
            if(endpoint.location==Location.BLOCK&&firstVisitedInventory==null){firstVisitedInventory=endpoint.physicalInventoryId();}
            if(endpoint.physicalInventoryId().equals(source().physicalInventoryId())){sourceApproaches++;if(denySource){return false;}}
            if(endpoint.physicalInventoryId().equals(output(0).physicalInventoryId())){firstMachineApproaches++;}}
            return true;}
        @Override public TaskRuntime.Slot read(Endpoint endpoint){if(endpoint.physicalSlotId().equals(source().physicalSlotId())){sourceReads++;}
            if(endpoint.physicalSlotId().equals(input(2).physicalSlotId())){secondInputReads++;}
            TaskRuntime.Slot value=values.get(endpoint.physicalSlotId());return new TaskRuntime.Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit);}
        @Override public Future<Void> write(TaskRuntimeStore.Envelope value){last=TaskRuntimeStore.Envelope.fromData(value.toData());pending=new CompletableFuture<Void>();return pending;}
        @Override public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("旧执行路径");}
        // 此假端口明确允许只读存放候选；原真实执行断言与故障注入保持。
        public boolean depositAllowed(org.betterautosteve.task.TransferIntent candidate,org.betterautosteve.task.TaskConfiguration configuration,
                java.util.List<org.betterautosteve.task.WorkbenchTransaction.Stack> before,java.util.List<Integer> reserved,String episode){return true;}
        @Override public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration configuration,List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String episode,long sequence){
            if(durable==null||durable.pendingIntent==null||!durable.pendingIntent.toData().equals(intent.toData())){throw new AssertionError("pending未落盘");}
            if(before.size()!=36||reserved.size()!=36){throw new AssertionError("背包不完整");}
            for(int slot=0;slot<36;slot++){TaskRuntime.Slot current=values.get(bag(slot).physicalSlotId());if(current.count!=before.get(slot).count||!java.util.Objects.equals(current.item,before.get(slot).item)
                    ||reserved.get(slot)!=(slot==0?1:0)){throw new AssertionError("背包/私人基线不符");}}
            TaskRuntime.Slot from=values.get(intent.source.physicalSlotId()),to=values.get(intent.target.physicalSlotId());
            if(from.count!=intent.sourceBefore||to.count!=intent.targetBefore||!intent.item.equals(from.item)){throw new AssertionError("陈旧双端");}
            put(intent.source,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter);put(intent.target,intent.item,intent.targetExpectedAfter);
            moves++;if(intent.kind==TaskSession.Kind.TAKE){takes++;}if(intent.kind==TaskSession.Kind.FEED){feeds++;}if(intent.kind==TaskSession.Kind.COLLECT){collects.add(intent.count);}
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
    }
    private static ExecutionPlan.Node node(int id,String output,long target,long yield){return new ExecutionPlan.Node(id,"machine-"+id,output,target,yield,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);}
    private static Endpoint source(){return Endpoint.block("world",0,9,4,0,"minecraft-chest",1,0,-1);}
    private static Endpoint deposit(int node){return Endpoint.block("world",0,node,4,4,"minecraft-chest",1,0,-1);}
    private static Endpoint depositAlias(){return Endpoint.block("world",0,2,4,4,"minecraft-chest",1,7,-1);}
    private static Endpoint input(int node){return Endpoint.block("world",0,node+1,4,0,"machine-inventory",1,0,1);}
    private static Endpoint output(int node){return Endpoint.block("world",0,node+1,4,0,"machine-inventory",1,2,0);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
