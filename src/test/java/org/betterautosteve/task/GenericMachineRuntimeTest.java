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

/** 以多材料冻结计划验证通用机器后端；假端口不背书原生机器接口或加工来源。 */
public final class GenericMachineRuntimeTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private GenericMachineRuntimeTest() { }
    public static void main(String[] args) {
        multiMaterialAndRestore();
        oldOutputSatisfies();
        missingSecondMaterial();
        fullSecondInput();
        unknownFeed();
        System.out.println("GenericMachineRuntimeTest: "+checks+" checks passed");
    }
    private static void multiMaterialAndRestore() {
        Fixture f=new Fixture();Port port=new Port(f);TaskRuntime runtime=start(f,port);scan(runtime);runtime.enableAutomaticLogistics();advance(runtime,90);
        check(port.takes==2&&port.feeds==3&&port.collects==0,"两种真实材料按三个任意输入槽实际量取投，无产物不确认");
        check(port.count(f.ironA)==1&&port.count(f.ironB)==2&&port.count(f.copper)==2,"同料分槽与不同料17/45/71实际预算分别执行");
        check(port.count(f.sourceIron)==4093&&port.count(f.sourceCopper)==4094,"仓储只扣实际3铁2铜，不改变冻结配方原量");
        check(port.last.receipts.size()==5&&port.last.pendingIntent==null,"取投五个双端回执完整持久化");
        check(runtime.reason().contains("等待产物"),"不读机器进度，只说明等待产物");
        port.put(f.ironA,null,0);port.put(f.ironB,null,0);port.put(f.copper,null,0);advance(runtime,45);
        check(port.takes==2&&port.feeds==3,"输入消失不恢复已投额度");
        TaskRuntime restored=new TaskRuntime(port);
        restored.restore(TaskRuntimeStore.Envelope.fromData(port.last.toData()),"world","restored",ExecutionPlan.Mode.ONE_RECIPE);scan(restored);restored.enableAutomaticLogistics();advance(restored,45);
        check(port.takes==2&&port.feeds==3&&restored.reason().contains("等待产物"),"Store恢复保留三个物理槽投料，不补投");
        port.put(f.outputA,"product",1);port.put(f.outputB,"product",2);advance(restored,150);
        check(restored.phase()==TaskRuntime.Phase.COMPLETED&&port.collects==2&&port.deposits==1,"两个检测输出汇总同目标产物，沿唯一Runtime收货存放完成");
        check(port.count(f.outputA)==0&&port.count(f.outputB)==0&&port.count(f.deposit)==4099,"输出6/70精确收3，存slot53原4096后4099");
        check(port.count(bag(0))==1&&"private-book".equals(port.values.get(bag(0).physicalSlotId()).item),"完整私人书保留");
        check(port.last.receipts.size()==8&&port.last.pendingIntent==null,"完成仅有八个实际回执，没有模拟加工回执");
        check(TaskRuntimeStore.Envelope.fromData(port.last.toData()).toData().equals(port.last.toData()),"多输入多检测完整存档严格重放");
    }
    private static void oldOutputSatisfies() {
        Fixture f=new Fixture();Port port=new Port(f);port.put(f.sourceIron,null,0);port.put(f.sourceCopper,null,0);
        port.put(f.outputA,"product",1);port.put(f.outputB,"product",4);
        TaskRuntime runtime=start(f,port);scan(runtime);runtime.enableAutomaticLogistics();advance(runtime,130);
        check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&port.takes==0&&port.feeds==0,"多检测旧输出可满足原目标，不因缺原料强制投料");
        check(port.count(f.outputB)==2&&port.count(f.deposit)==4099,"只收目标3，多余旧输出2留原位");
    }
    private static void missingSecondMaterial() {
        Fixture f=new Fixture();Port port=new Port(f);port.put(f.sourceCopper,"copper",1);
        TaskRuntime runtime=start(f,port);scan(runtime);runtime.enableAutomaticLogistics();advance(runtime,35);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.moves==0&&port.last==null,"第二种材料缺1在首TAKE前停止，不先取足量第一种");
    }
    private static void fullSecondInput() {
        Fixture f=new Fixture();Port port=new Port(f);port.put(f.copper,"copper",64);
        TaskRuntime runtime=start(f,port);scan(runtime);runtime.enableAutomaticLogistics();advance(runtime,35);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.moves==0&&port.last==null,"任一实际输入槽容量不足在首TAKE前停止");
    }
    private static void unknownFeed() {
        Fixture f=new Fixture();Port port=new Port(f);port.failFeed=true;TaskRuntime runtime=start(f,port);scan(runtime);runtime.enableAutomaticLogistics();advance(runtime,80);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.takes==2&&port.feeds==1&&port.last.pendingIntent!=null,
                "通用input17原生结果未知保留pending，不继续其它输入");
        int moves=port.moves;TaskRuntime restored=new TaskRuntime(port);
        restored.restore(TaskRuntimeStore.Envelope.fromData(port.last.toData()),"world","unknown",ExecutionPlan.Mode.ONE_RECIPE);advance(restored,30);
        check(restored.phase()==TaskRuntime.Phase.BLOCKED&&port.moves==moves,"通用机器未知投料恢复不重发");
    }
    private static TaskRuntime start(Fixture f,Port port) {
        TaskRuntime runtime=new TaskRuntime(port);
        runtime.startLogistics(f.plan,f.config,"generic-machine","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(f.input));
        return runtime;
    }
    private static final class Fixture {
        final Endpoint sourceIron=endpoint(1,54,2,1),sourceCopper=endpoint(1,54,3,1),deposit=endpoint(3,54,53,0);
        final Endpoint ironA=endpoint(2,72,17,1),ironB=endpoint(2,72,45,1),copper=endpoint(2,72,71,1);
        final Endpoint outputA=endpoint(2,72,6,0),outputB=endpoint(2,72,70,0);
        final ExecutionPlan plan;final TaskConfiguration config;final MachineInputConfiguration input;
        Fixture() {
            Map<String,Long> materials=new LinkedHashMap<String,Long>();materials.put("iron",4L);materials.put("copper",1L);
            plan=ExecutionPlan.compile("multi-material-snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"native-multi-material-recipe","product",3,3,
                    materials,Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            input=MachineInputConfiguration.empty(plan,0).assign(17,"iron").quantity(17,1).assign(45,"iron").quantity(45,2).assign(71,"copper").quantity(71,2);
            List<Binding> bindings=new ArrayList<Binding>();
            bindings.add(new Binding(0,Role.SOURCE,sourceIron));bindings.add(new Binding(0,Role.SOURCE,sourceCopper));
            for(Endpoint e:Arrays.asList(ironA,ironB,copper)){bindings.add(new Binding(0,Role.INPUT,e));}
            for(Endpoint e:Arrays.asList(outputA,outputB)){bindings.add(new Binding(0,Role.OUTPUT,e));}
            bindings.add(new Binding(0,Role.DEPOSIT,deposit));
            for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}
            config=new TaskConfiguration("world",1,bindings);
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final Fixture fixture;final Map<String,TaskRuntime.Slot> values=new LinkedHashMap<String,TaskRuntime.Slot>();
        TaskRuntimeStore.Envelope last;int moves,takes,feeds,collects,deposits;boolean failFeed;
        Port(Fixture f) {
            fixture=f;
            for(int x=1;x<=3;x++){int size=x==2?72:54;for(int slot=0;slot<size;slot++){put(endpoint(x,size,slot,-1),null,0);}}
            for(int slot=0;slot<36;slot++){put(bag(slot),null,0);}
            put(f.sourceIron,"iron",4096);put(f.sourceCopper,"copper",4096);put(f.deposit,"product",4096);put(bag(0),"private-book",1);
        }
        int count(Endpoint e){return values.get(e.physicalSlotId()).count;}
        void put(Endpoint e,String item,int count){int limit=e.location==TaskConfiguration.Location.PLAYER||e.x==2?64:8192;values.put(e.physicalSlotId(),new TaskRuntime.Slot(e,item,count,limit,64));}
        public TaskRuntime.Slot read(Endpoint e){TaskRuntime.Slot value=values.get(e.physicalSlotId());return new TaskRuntime.Slot(e,value.item,value.count,value.slotLimit,value.stackLimit);}
        public List<TaskRuntime.Slot> readInventory(Endpoint anchor) {
            List<TaskRuntime.Slot> result=new ArrayList<TaskRuntime.Slot>();
            for(int slot=0;slot<anchor.inventorySlots;slot++){result.add(read(endpoint(anchor.x,anchor.inventorySlots,slot,anchor.side)));}
            return result;
        }
        public Future<Void> write(TaskRuntimeStore.Envelope value){last=TaskRuntimeStore.Envelope.fromData(value.toData());return CompletableFuture.completedFuture(null);}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("不得另开执行器");}
        // 此假端口明确允许只读存放候选；原真实执行断言与故障注入保持。
        public boolean depositAllowed(org.betterautosteve.task.TransferIntent candidate,org.betterautosteve.task.TaskConfiguration configuration,
                java.util.List<org.betterautosteve.task.WorkbenchTransaction.Stack> before,java.util.List<Integer> reserved,String episode){return true;}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,
                List<Integer> reserved,String episode,long sequence) {
            moves++;check(last.pendingIntent!=null&&last.pendingIntent.actionId.equals(intent.actionId),"每次库存效果前已有相同WAL意图");
            check(before.size()==36&&reserved.size()==36&&reserved.get(0)==1&&"private-book".equals(before.get(0).item),"每次原生派发完整36背包私人基线");
            if(intent.kind==TaskSession.Kind.TAKE){takes++;}
            else if(intent.kind==TaskSession.Kind.FEED){feeds++;if(failFeed){throw new IllegalStateException("原生投料效果未知");}}
            else if(intent.kind==TaskSession.Kind.COLLECT){collects++;}else if(intent.kind==TaskSession.Kind.DEPOSIT){deposits++;}
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);
            check(from.count==intent.sourceBefore&&to.count==intent.targetBefore,"双端真实数量匹配意图");
            put(intent.source,intent.sourceExpectedAfter==0?null:from.item,(int)intent.sourceExpectedAfter);
            put(intent.target,intent.item,(int)intent.targetExpectedAfter);
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
    }
    private static Endpoint endpoint(int x,int size,int slot,int side){return Endpoint.inventory("world",0,x,4,1,size,slot,side);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static void scan(TaskRuntime runtime){for(int i=0;i<300&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}check(runtime.phase()==TaskRuntime.Phase.READY,"完整近距扫描到READY："+runtime.reason());}
    private static void advance(TaskRuntime runtime,int count){for(int i=0;i<count;i++){runtime.tick();}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
