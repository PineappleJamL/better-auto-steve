package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 物流只核库存搬运；旧库存/外部产物可满足目标，机器内部状态从不参与。 */
public final class TaskRuntimeLogisticsTest {
    private static int checks;
    private TaskRuntimeLogisticsTest() {}
    public static void main(String[] args)throws Exception {
        Method start=TaskRuntime.class.getMethod("startLogistics",ExecutionPlan.class,TaskConfiguration.class,String.class,String.class,ExecutionPlan.Mode.class,List.class);
        Method enable=TaskRuntime.class.getMethod("enableAutomaticLogistics");
        Fixture old=new Fixture(2,0);old.port.put(output(),"ingot",3);old.start(start);old.scan();enable.invoke(old.runtime);old.run(60);
        check(old.runtime.phase()==TaskRuntime.Phase.COMPLETED&&old.port.count(deposit())==1,"现有产物直接收1存1完成原目标，不超收3");
        check(old.port.feeds==0&&old.port.takes==0&&old.port.internal==0,"旧库存无需投料、无机器内部状态读取");
        Fixture wait=new Fixture(2,2);wait.start(start);wait.scan();enable.invoke(wait.runtime);wait.run(70);
        check(wait.port.feeds==1&&wait.port.count(input())==2,"实际2完整投料，不按目标1裁剪");
        wait.port.put(input(),null,0);int reads=wait.port.sourceReads;wait.run(85);
        check(wait.port.feeds==1&&wait.port.sourceReads==reads&&wait.runtime.phase()==TaskRuntime.Phase.READY,"输入自然变空后只等产物、不重投、不巡回来源");
        check(wait.runtime.reason().contains("等待产物"),"等待只陈述物流事实");
        wait.runtime.pause();wait.runtime.resume("world");wait.scan();enable.invoke(wait.runtime);wait.run(30);
        check(wait.port.feeds==1&&wait.runtime.phase()==TaskRuntime.Phase.READY,"已知投料暂停恢复不恢复额度，只等收货");
        TaskRuntimeStore.Envelope fed=wait.port.last;
        Fixture restart=new Fixture(2,0);restart.port.slots.clear();restart.port.slots.putAll(wait.port.slots);
        restart.runtime.restore(TaskRuntimeStore.Envelope.fromData(fed.toData()),"world","new-episode",ExecutionPlan.Mode.ONE_RECIPE);restart.scan();enable.invoke(restart.runtime);restart.run(45);
        check(restart.port.feeds==0&&restart.runtime.phase()==TaskRuntime.Phase.READY,"已知投料恢复只等待，不重发");
        restart.port.put(output(),"ingot",1);restart.run(65);
        check(restart.runtime.phase()==TaskRuntime.Phase.COMPLETED&&restart.port.count(deposit())==1,"外部产物可在恢复后真实收货完成");
        Fixture zero=new Fixture(0,0);zero.start(start);zero.scan();enable.invoke(zero.runtime);zero.run(45);
        check(zero.port.moves==0&&zero.runtime.phase()==TaskRuntime.Phase.READY,"实际0无零动作、不自完成，等待可用产物");
        Fixture drift=new Fixture(1,1);drift.start(start);drift.scan();
        drift.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,source(),bag(0));drift.settle();
        drift.runtime.transfer(TaskSession.Kind.FEED,"ore",1,bag(0),input());
        drift.port.put(input(),"ore",1);drift.port.pending.complete(null);drift.runtime.tick();
        check(drift.port.feeds==0&&drift.runtime.phase()==TaskRuntime.Phase.BLOCKED,"pending等待时端点变化禁止派发既有意图");
        check(((Number)fed.toData().get("runtimeSchema")).intValue()==5,"物流独立runtime5");
        Fixture shortage=new Fixture(2,1);shortage.start(start);shortage.scan();enable.invoke(shortage.runtime);shortage.run(30);
        check(shortage.port.moves==0&&shortage.runtime.phase()==TaskRuntime.Phase.BLOCKED&&shortage.runtime.reason().contains("不足"),"已确认缺料在第一笔TAKE前停");
        Fixture capacity=new Fixture(2,2);capacity.port.put(input(),"ore",63);capacity.start(start);capacity.scan();enable.invoke(capacity.runtime);capacity.run(30);
        check(capacity.port.moves==0&&capacity.runtime.phase()==TaskRuntime.Phase.BLOCKED,"输入槽整批容量不足不先搬原料");
        Fixture privateSplit=new Fixture(2,2);privateSplit.port.put(bag(0),"ore",63);privateSplit.start(start);privateSplit.scan();enable.invoke(privateSplit.runtime);privateSplit.run(30);
        check(privateSplit.port.moves==0&&privateSplit.runtime.phase()==TaskRuntime.Phase.BLOCKED,"私人63导致实际2分散到两源时首取前拒绝");
        Fixture privateOutput=new Fixture(0,0);privateOutput.port.put(bag(0),"ingot",3);privateOutput.port.put(output(),"ingot",1);privateOutput.start(start);privateOutput.scan();
        privateOutput.runtime.transfer(TaskSession.Kind.COLLECT,"ingot",1,output(),bag(0));privateOutput.settle();
        TaskRuntimeStore.Envelope cargo=privateOutput.port.last;
        Fixture recoveredCargo=new Fixture(0,0);recoveredCargo.port.slots.clear();recoveredCargo.port.slots.putAll(privateOutput.port.slots);
        recoveredCargo.runtime.restore(TaskRuntimeStore.Envelope.fromData(cargo.toData()),"world","after-restart",ExecutionPlan.Mode.ONE_RECIPE);recoveredCargo.scan();enable.invoke(recoveredCargo.runtime);recoveredCargo.run(30);
        check(recoveredCargo.runtime.phase()==TaskRuntime.Phase.COMPLETED&&recoveredCargo.port.count(bag(0))==3&&recoveredCargo.port.count(deposit())==1,"恢复产物cargo只存任务1，不能把原私人3当货或把cargo归私人");
        Fixture many=new Fixture(0,0,2);many.port.put(output(),"ingot",2);many.start(start);many.scan();enable.invoke(many.runtime);many.run(100);
        check(many.runtime.phase()==TaskRuntime.Phase.COMPLETED&&many.port.count(deposit())==2&&many.port.takes==0,"多批目标沿原路线收已有产物完成，不扩大私人基线");
        Fixture tour=new Fixture(0,0);Endpoint distant=Endpoint.block("world",0,2,4,0,"machine-inventory",1,2,0);
        List<Binding> tourBindings=new ArrayList<Binding>(tour.config.bindings);tourBindings.add(new Binding(0,Role.OUTPUT,distant));
        tour.port.put(distant,"ingot",1);tour.port.walk=true;
        tour.runtime.startLogistics(tour.plan,new TaskConfiguration("world",1,tourBindings),"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(tour.edit));
        tour.scan();enable.invoke(tour.runtime);tour.run(100);
        check(tour.runtime.phase()==TaskRuntime.Phase.COMPLETED&&tour.port.count(deposit())==1,"多输出站点等待到达重试保留轮询游标，不在首站与末站之间空转");
        Fixture held=new Fixture(2,2);Endpoint extraDeposit=Endpoint.block("world",0,0,4,0,"minecraft-chest",1,2,-1);
        List<Binding> heldBindings=new ArrayList<Binding>(held.config.bindings);heldBindings.add(new Binding(0,Role.DEPOSIT,extraDeposit));held.port.put(extraDeposit,null,0);
        held.runtime.startLogistics(held.plan,new TaskConfiguration("world",1,heldBindings),"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(held.edit));held.scan();
        held.runtime.transfer(TaskSession.Kind.TAKE,"ore",2,source(),bag(0));held.settle();held.port.put(output(),"ingot",1);enable.invoke(held.runtime);held.run(65);
        check(held.runtime.phase()==TaskRuntime.Phase.COMPLETED&&held.port.feeds==0&&held.port.count(input())==0,"TAKE后外部产物已足不继续投料");
        check(held.port.count(deposit())==2&&held.port.count(extraDeposit)==1,"全部未投原料cargo和匹配产物都存储后才完成");
        Fixture continuing=new Fixture(1,1);continuing.start(start);continuing.scan();
        ExecutionPlan selected=ExecutionPlan.compile("new-snapshot",Collections.singletonList(continuing.plan.steps.get(0).node),Collections.singletonList(0));
        MachineInputConfiguration same=MachineInputConfiguration.empty(selected,0).assign(0,"ore").quantity(0,1);
        continuing.runtime.verifyLogisticsContinuation(selected,continuing.config,Collections.singletonList(same));
        check("snapshot".equals(continuing.runtime.status().get("snapshotId")),"新snapshot只重新认证原任务，不替换Session");
        reject(()->continuing.runtime.verifyLogisticsContinuation(selected,continuing.config,Collections.singletonList(same.quantity(0,2))),"同roles/revision不同实际量必须拒绝继续");
        reject(()->continuing.runtime.verifyLogisticsContinuation(selected,continuing.config,Collections.singletonList(same.automatic(0))),"同actual但不同手改模式不能冒认原配置");
        reject(()->continuing.runtime.verifyLogisticsContinuation(selected,continuing.config,Collections.<MachineInputConfiguration>emptyList()),"缺节点实际编辑拒绝");
        continuing.runtime.enableAutomaticLogistics();
        reject(()->continuing.runtime.verifyLogisticsContinuation(selected,continuing.config,Collections.singletonList(same)),"运行中自动物流不能重复continue");
        Fixture unload=new Fixture(0,0,2);unload.port.put(bag(0),"ingot",63);for(int slot=1;slot<36;slot++){unload.port.put(bag(slot),"private-full",64);}unload.port.put(output(),"ingot",2);
        unload.runtime.startLogistics(unload.plan,unload.config,"task","episode",ExecutionPlan.Mode.ALL_REMAINING,Collections.singletonList(unload.edit));unload.scan();unload.runtime.enableAutomaticLogistics();unload.run(90);
        check(unload.runtime.phase()==TaskRuntime.Phase.COMPLETED&&unload.port.count(deposit())==2,"剩余产物容量不足时先存已收任务产物再继续，不先收一件后永久阻断");
        check(unload.port.count(bag(0))==63&&unload.port.count(bag(1))==64&&unload.port.takes==0&&unload.port.feeds==0,"中途卸货不移动私人63和其它满栈，也不提前投取材料");
        for(int actual:new int[]{0,1}) {
            Fixture exact=new Fixture(actual,0,5,3);exact.port.put(output(),"ingot",5);exact.start(start);exact.scan();exact.runtime.enableAutomaticLogistics();exact.run(120);
            check(exact.runtime.phase()==TaskRuntime.Phase.COMPLETED&&exact.port.count(deposit())==5,"target5/yield3连续自动两批收3+2存3+2：actual"+actual);
            check(exact.port.collects.equals(java.util.Arrays.asList(3L,2L))&&exact.port.deposits.equals(java.util.Arrays.asList(3L,2L)),"按真实目标分批3和2，不超收第六件：actual"+actual);
            check(exact.port.takes==0&&exact.port.feeds==0,"后批已有匹配输出时来源空也不先缺料阻断：actual"+actual);
        }
        System.out.println("TaskRuntimeLogisticsTest: "+checks+" checks passed");
    }
    static final class Fixture {
        final ExecutionPlan plan;final TaskConfiguration config;final MachineInputConfiguration edit;final Fake port;final TaskRuntime runtime;
        Fixture(long actual,int sourceCount) {
            this(actual,sourceCount,1);
        }
        Fixture(long actual,int sourceCount,long goal) {
            this(actual,sourceCount,goal,1);
        }
        Fixture(long actual,int sourceCount,long goal,long yield) {
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"third-party-machine","ingot",goal,yield,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();bindings.add(new Binding(0,Role.SOURCE,source()));bindings.add(new Binding(0,Role.DEPOSIT,deposit()));bindings.add(new Binding(0,Role.INPUT,input()));bindings.add(new Binding(0,Role.OUTPUT,output()));
            for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}
            config=new TaskConfiguration("world",1,bindings);edit=MachineInputConfiguration.empty(plan,0).assign(0,"ore").quantity(0,actual);
            port=new Fake(sourceCount);runtime=new TaskRuntime(port);
        }
        void start(Method method)throws Exception{method.invoke(runtime,plan,config,"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(edit));}
        void scan(){for(int i=0;i<30&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}}
        void run(int count){for(int i=0;i<count;i++){if(port.pending!=null){port.pending.complete(null);}runtime.tick();}}
        void settle(){port.pending.complete(null);runtime.tick();port.pending.complete(null);runtime.tick();}
    }
    static final class Fake implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();
        final List<Long> collects=new ArrayList<Long>(),deposits=new ArrayList<Long>();
        CompletableFuture<Void> pending;TaskRuntimeStore.Envelope last;int moves,takes,feeds,internal,sourceReads;boolean walk;String near;
        Fake(int sourceCount){put(source(),sourceCount==0?null:"ore",sourceCount);put(input(),null,0);put(output(),null,0);put(deposit(),null,0);for(int i=0;i<36;i++){put(bag(i),null,0);}}
        void put(Endpoint e,String item,long count){slots.put(e.physicalSlotId(),new TaskRuntime.Slot(e,item,count,64,64));}
        int count(Endpoint e){return slots.get(e.physicalSlotId()).count;}
        public TaskRuntime.Slot read(Endpoint e){if(e.physicalSlotId().equals(source().physicalSlotId())){sourceReads++;}TaskRuntime.Slot old=slots.get(e.physicalSlotId());return new TaskRuntime.Slot(e,old.item,old.count,old.slotLimit,old.stackLimit);}
        public Future<Void> write(TaskRuntimeStore.Envelope value){last=value;pending=new CompletableFuture<Void>();return pending;}
        public boolean prepareWorkspace(List<Endpoint> endpoints,String episode){
            if(!walk){return true;}
            for(Endpoint endpoint:endpoints){if(endpoint.location==Location.BLOCK&&!endpoint.physicalInventoryId().equals(near)){near=endpoint.physicalInventoryId();return false;}}
            return true;
        }
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("物流不能走旧端口");}
        // 此假端口明确允许只读存放候选；原真实执行断言与故障注入保持。
        public boolean depositAllowed(org.betterautosteve.task.TransferIntent candidate,org.betterautosteve.task.TaskConfiguration configuration,
                java.util.List<org.betterautosteve.task.WorkbenchTransaction.Stack> before,java.util.List<Integer> reserved,String episode){return true;}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration configuration,List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String episode,long sequence){
            if(before.size()!=36||reserved.size()!=36){throw new AssertionError("完整背包基线缺失");}
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);put(intent.source,from.count==intent.count?null:from.item,from.count-intent.count);put(intent.target,intent.item,to.count+intent.count);
            moves++;if(intent.kind==TaskSession.Kind.TAKE){takes++;}if(intent.kind==TaskSession.Kind.FEED){feeds++;}
            if(intent.kind==TaskSession.Kind.COLLECT){collects.add(intent.count);}if(intent.kind==TaskSession.Kind.DEPOSIT){deposits.add(intent.count);}
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
        public FurnaceProcessFacts.Frame sampleFurnace(Endpoint at,long server,long world,long nanos){internal++;throw new AssertionError("不读机器状态");}
        public void validateWorkbench(Endpoint e){internal++;throw new AssertionError("物流不验证内部配方");}
    }
    static Endpoint source(){return Endpoint.block("world",0,0,4,0,"minecraft-chest",1,0,-1);}
    static Endpoint deposit(){return Endpoint.block("world",0,0,4,0,"minecraft-chest",1,1,-1);}
    static Endpoint input(){return Endpoint.block("world",0,1,4,0,"machine-inventory",1,0,1);}
    static Endpoint output(){return Endpoint.block("world",0,1,4,0,"machine-inventory",1,2,0);}
    static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static void check(boolean condition,String reason){checks++;if(!condition){throw new AssertionError(reason);}}
    private static void reject(Runnable operation,String reason){checks++;try{operation.run();}catch(IllegalStateException expected){return;}throw new AssertionError(reason);}
}
