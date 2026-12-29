package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** 通用仓储大计数沿唯一Runtime和真实写前日志流转；端口为纯假实现，不背书实机。 */
public final class GenericStorageRuntimeTest {
    private static final String GENERIC="inventory-api",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private GenericStorageRuntimeTest() { }
    public static void main(String[] args)throws Exception {
        slotBoundaries();
        logisticsRoundTrip();
        manySlots();
        unknownWrite();
        bagStackCapacity();
        deniedBeforeWrite();
        depositPrefersExistingStack();
        depositSkipsFullAndDifferentIdentity();
        depositCapacityBlocks();
        System.out.println("GenericStorageRuntimeTest: "+checks+" checks passed");
    }
    private static void slotBoundaries() {
        Endpoint generic=generic(1,71);
        TaskRuntime.Slot large=new TaskRuntime.Slot(generic,"raw",4096,8192,64);
        check(large.count==4096&&large.stackLimit==64&&large.slotLimit==8192,"远端数量与普通物品堆叠上限分离");
        TaskRuntime.Slot maximum=new TaskRuntime.Slot(generic,"raw",Integer.MAX_VALUE,Integer.MAX_VALUE,64);
        check(maximum.count==Integer.MAX_VALUE,"远端容量使用精确int上限");
        reject(()->new TaskRuntime.Slot(generic,null,1,8192,64),"非零不能缺完整身份");
        reject(()->new TaskRuntime.Slot(generic,"",1,8192,64),"物品身份不能为空");
        reject(()->new TaskRuntime.Slot(generic,"raw",8193,8192,64),"真实库存不能超存储容量");
        reject(()->new TaskRuntime.Slot(generic,"raw",(long)Integer.MAX_VALUE+1,Integer.MAX_VALUE,64),"int接口数量不能截断");
        reject(()->new TaskRuntime.Slot(generic,"raw",1,8192,0),"实际物品堆叠元数据必须有效");
        reject(()->new TaskRuntime.Slot(generic,"raw",1,8192,65),"通用远端不扩大玩家物品stackLimit模型");
        reject(()->new TaskRuntime.Slot(Endpoint.player("world",0,PLAYER,"player-main",1,0),"raw",65,64,64),"背包不能获得大库存栈");
        reject(()->new TaskRuntime.Slot(Endpoint.player("world",0,PLAYER,GENERIC,1,0),"raw",4096,8192,64),"通用adapter不能冒充玩家大栈");
        reject(()->new TaskRuntime.Slot(Endpoint.block("world",0,1,4,1,"minecraft-chest",1,0,-1),"raw",4096,8192,64),"旧箱协议不静默扩权");
        reject(()->new TaskRuntime.Slot(Endpoint.block("world",0,1,4,1,GENERIC,2,0,-1),"raw",4096,8192,64),"未知协议版本不扩权");
    }
    private static void logisticsRoundTrip()throws Exception {
        Fixture fixture=new Fixture(72,54);Port port=new Port(fixture);TaskRuntime runtime=new TaskRuntime(port);
        runtime.startLogistics(fixture.plan,fixture.config,"generic-task","episode",ExecutionPlan.Mode.ONE_RECIPE,fixture.inputs);
        scan(runtime);runtime.enableAutomaticLogistics();advance(runtime,100);
        check(port.takes==1&&port.feeds==1&&port.collects==0,"大仓储仍只取实际3并投一次");
        check(port.count(fixture.source)==4093&&port.count(fixture.input)==3,"slot71按真实量减少，不造4096件背包栈");
        check(port.last.pendingIntent==null&&runtime.reason().contains("等待产物"),"已投后等待且pending已确认");
        port.put(fixture.input,null,0);advance(runtime,50);
        check(port.takes==1&&port.feeds==1,"输入变空不会重取重投");
        TaskRuntimeStore.Envelope restored=TaskRuntimeStore.Envelope.fromData(port.last.toData());
        TaskRuntime next=new TaskRuntime(port);next.restore(restored,"world","next-episode",ExecutionPlan.Mode.ONE_RECIPE);
        scan(next);next.enableAutomaticLogistics();advance(next,70);
        check(port.takes==1&&port.feeds==1&&next.reason().contains("等待产物"),"持久恢复保留slot71大库存和已投额度");
        port.put(fixture.output,"cooked",1);advance(next,100);
        check(next.phase()==TaskRuntime.Phase.COMPLETED&&port.collects==1&&port.deposits==1,"收货存入同类4096大库存后完成");
        check(port.count(fixture.deposit)==4097&&port.count(fixture.output)==0,"目的slot53超过普通64上限仍按真实容量接收1");
        check(port.count(fixture.bag)==1&&"private-book".equals(port.read(fixture.bag).item),"私人书保持");
        check(port.last.receipts.size()==4&&port.last.pendingIntent==null,"只有四个真实双端回执");
        check(TaskRuntimeStore.Envelope.fromData(port.last.toData()).toData().equals(port.last.toData()),"完整Store大计数严格重放");
    }
    private static void manySlots() {
        Fixture fixture=new Fixture(300,300);Port port=new Port(fixture);TaskRuntime runtime=new TaskRuntime(port);
        runtime.startLogistics(fixture.plan,fixture.config,"large-layout","episode",ExecutionPlan.Mode.ONE_RECIPE,fixture.inputs);
        scan(runtime);
        check(fixture.config.endpoints().size()==638&&port.observed.size()==638,"超过旧256/512门仍完整扫描638槽，不截断");
    }
    private static void unknownWrite() {
        Fixture fixture=new Fixture(72,54);Port port=new Port(fixture);port.failWrite=true;TaskRuntime runtime=new TaskRuntime(port);
        runtime.startLogistics(fixture.plan,fixture.config,"unknown-layout","episode",ExecutionPlan.Mode.ONE_RECIPE,fixture.inputs);
        scan(runtime);runtime.enableAutomaticLogistics();advance(runtime,90);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.executions==1,"原生结果未知后停止且不重发");
        check(port.last.pendingIntent!=null&&port.last.receipts.isEmpty(),"未知保留写前pending不造回执");
        TaskRuntime next=new TaskRuntime(port);next.restore(TaskRuntimeStore.Envelope.fromData(port.last.toData()),"world","new-episode",ExecutionPlan.Mode.ONE_RECIPE);
        advance(next,150);check(port.executions==1,"恢复未知pending不重放搬运");
    }
    private static void bagStackCapacity() {
        Fixture fixture=new Fixture(72,54);Port port=new Port(fixture);
        port.values.put(fixture.source.physicalSlotId(),new TaskRuntime.Slot(fixture.source,"raw",4096,8192,1));
        TaskRuntime runtime=new TaskRuntime(port);runtime.startLogistics(fixture.plan,fixture.config,"single-stack","episode",ExecutionPlan.Mode.ONE_RECIPE,fixture.inputs);
        scan(runtime);
        runtime.transfer(TaskSession.Kind.TAKE,"raw",2,fixture.source,Endpoint.player("world",0,PLAYER,"player-main",1,1));
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.executions==0&&port.last==null,"手动取料也不能把远端大数量变成非法普通背包栈");
    }
    private static void deniedBeforeWrite() {
        Fixture fixture=new Fixture(72,54);Port port=new Port(fixture);TaskRuntime runtime=new TaskRuntime(port);
        runtime.startLogistics(fixture.plan,fixture.config,"denied-storage","episode",ExecutionPlan.Mode.ONE_RECIPE,fixture.inputs);
        scan(runtime);port.denyRead=true;
        runtime.transfer(TaskSession.Kind.TAKE,"raw",3,fixture.source,Endpoint.player("world",0,PLAYER,"player-main",1,1));
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.executions==0&&port.last==null,"权限/读取拒绝先于WAL和库存效果");
    }
    private static void depositPrefersExistingStack() {
        Fixture fixture=new Fixture(3,3);Port port=new Port(fixture);Endpoint empty=generic(3,0,3);
        port.put(empty,null,0);
        TaskRuntime runtime=collectAndDeposit(fixture,port,"merge-first");
        check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&port.deposits==1,"已有堆叠可合并时只存放一次并完成");
        check(port.count(fixture.deposit)==4097&&port.count(empty)==0,"低序空槽不抢占后方同完整身份已有堆叠");
        check(port.last.pendingIntent==null&&port.last.receipts.get(3).intent.target.physicalSlotId().equals(fixture.deposit.physicalSlotId()),"WAL回执确认真正合并的目标槽");
    }
    private static void depositSkipsFullAndDifferentIdentity() {
        String wanted="minecraft:cooked_beef:0:{variant:1b}",otherNbt="minecraft:cooked_beef:0:{variant:2b}";
        Fixture fixture=new Fixture(3,4,wanted);Port port=new Port(fixture);
        Endpoint full=generic(3,0,4),tagged=generic(3,1,4),different=generic(3,2,4);
        port.put(full,wanted,8192);port.put(tagged,otherNbt,1);port.put(different,"unrelated",1);port.put(fixture.deposit,null,0);
        TaskRuntime runtime=collectAndDeposit(fixture,port,"empty-after-full");
        check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&port.deposits==1&&port.count(fixture.deposit)==1,"无可合并容量时才使用空槽");
        check(port.count(full)==8192&&port.count(tagged)==1&&port.count(different)==1&&otherNbt.equals(port.read(tagged).item),"满堆叠、异物品和不同NBT完整身份均不混入");
    }
    private static void depositCapacityBlocks() {
        Fixture fixture=new Fixture(3,3);Port port=new Port(fixture);Endpoint unconfigured=generic(4,0,3);
        port.put(fixture.deposit,fixture.product,8192);port.put(unconfigured,null,0);
        TaskRuntime runtime=collectAndDeposit(fixture,port,"no-destination-room");
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&runtime.reason().contains("容量")&&port.deposits==0,"配置接收容量不足时不派发存放动作");
        check(port.count(fixture.deposit)==8192&&port.count(unconfigured)==0,"不改满堆叠或自行换到未配置容器");
        check(port.last.pendingIntent==null&&port.executions==3&&port.last.receipts.size()==3,"仅保此前取料、投料、收货事实，不制造存放pending或回执");
    }
    private static TaskRuntime collectAndDeposit(Fixture fixture,Port port,String task) {
        TaskRuntime runtime=new TaskRuntime(port);
        runtime.startLogistics(fixture.plan,fixture.config,task,"episode",ExecutionPlan.Mode.ONE_RECIPE,fixture.inputs);
        scan(runtime);runtime.enableAutomaticLogistics();advance(runtime,100);
        check(port.feeds==1&&port.collects==0&&runtime.reason().contains("等待产物"),"先经真实Runtime取投并等待一次输出");
        port.put(fixture.input,null,0);port.put(fixture.output,fixture.product,1);advance(runtime,120);
        check(port.takes==1&&port.feeds==1&&port.collects==1,"收货阶段不额外取料重投");
        return runtime;
    }
    private static final class Fixture {
        final ExecutionPlan plan;
        final TaskConfiguration config;
        final List<MachineInputConfiguration> inputs;
        final Endpoint source,deposit,input,output,bag;
        final String product;
        Fixture(int sources,int destinations){this(sources,destinations,"cooked");}
        Fixture(int sources,int destinations,String product) {
            this.product=product;
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"furnace-recipe",product,1,1,
                    Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            source=generic(1,sources-1,sources);deposit=generic(3,destinations-1,destinations);
            input=Endpoint.block("world",0,2,4,1,"minecraft-furnace",1,0,1);
            output=Endpoint.block("world",0,2,4,1,"minecraft-furnace",1,2,0);
            bag=Endpoint.player("world",0,PLAYER,"player-main",1,0);
            List<Binding> bindings=new ArrayList<Binding>();
            for(int slot=0;slot<sources;slot++){bindings.add(new Binding(0,Role.SOURCE,generic(1,slot,sources)));}
            for(int slot=0;slot<destinations;slot++){bindings.add(new Binding(0,Role.DEPOSIT,generic(3,slot,destinations)));}
            bindings.add(new Binding(0,Role.INPUT,input));bindings.add(new Binding(0,Role.OUTPUT,output));
            for(int slot=0;slot<36;slot++){bindings.add(new Binding(0,Role.BACKPACK,Endpoint.player("world",0,PLAYER,"player-main",1,slot)));}
            config=new TaskConfiguration("world",1,bindings);
            inputs=Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"raw").quantity(0,3));
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> values=new LinkedHashMap<String,TaskRuntime.Slot>();
        final Map<String,Boolean> observed=new LinkedHashMap<String,Boolean>();
        final Fixture fixture;TaskRuntimeStore.Envelope last;int takes,feeds,collects,deposits,executions;boolean failWrite,denyRead;
        Port(Fixture fixture) {
            this.fixture=fixture;
            for(Endpoint endpoint:fixture.config.endpoints()){put(endpoint,null,0);}put(fixture.source,"raw",4096);
            // 其它去向不接收；必须能选已有大堆叠目的，不能靠空槽绕过容量逻辑。
            for(Endpoint endpoint:fixture.config.bindingsFor(0,Role.DEPOSIT)){put(endpoint,"unrelated",8192);}
            put(fixture.deposit,fixture.product,4096);put(fixture.bag,"private-book",1);
        }
        int count(Endpoint endpoint){return values.get(endpoint.physicalSlotId()).count;}
        void put(Endpoint endpoint,String item,int count) {
            int limit=GENERIC.equals(endpoint.adapter)?8192:64;
            values.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,count==0?null:item,count,limit,64));
        }
        public TaskRuntime.Slot read(Endpoint endpoint) {
            if(denyRead){throw new IllegalStateException("原生权限拒绝");}
            observed.put(endpoint.physicalSlotId(),true);TaskRuntime.Slot value=values.get(endpoint.physicalSlotId());
            return new TaskRuntime.Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit);
        }
        public Future<Void> write(TaskRuntimeStore.Envelope value){last=TaskRuntimeStore.Envelope.fromData(value.toData());return CompletableFuture.completedFuture(null);}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("不能改走另一执行器");}
        // 此假端口明确允许只读存放候选；原真实执行断言与故障注入保持。
        public boolean depositAllowed(org.betterautosteve.task.TransferIntent candidate,org.betterautosteve.task.TaskConfiguration configuration,
                java.util.List<org.betterautosteve.task.WorkbenchTransaction.Stack> before,java.util.List<Integer> reserved,String episode){return true;}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,
                List<Integer> reserved,String episode,long sequence) {
            executions++;
            check(last.pendingIntent!=null&&last.pendingIntent.actionId.equals(intent.actionId),"每个原生动作先WAL再执行");
            check(before.size()==36&&reserved.size()==36&&reserved.get(0)==1&&"private-book".equals(before.get(0).item),"完整36bag私人基线每次保持");
            check(intent.count<=64,"大库存每批仍只搬普通背包可容纳栈");
            if(failWrite){throw new IllegalStateException("未知原生结果");}
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);
            check(from.count==intent.sourceBefore&&to.count==intent.targetBefore,"真实数量符合写前双端");
            if(intent.kind==TaskSession.Kind.TAKE){check(intent.source.slot==fixture.source.slot&&intent.count==3,"取来源末槽真实3");takes++;}
            else if(intent.kind==TaskSession.Kind.FEED){feeds++;}else if(intent.kind==TaskSession.Kind.COLLECT){collects++;}
            else if(intent.kind==TaskSession.Kind.DEPOSIT){deposits++;}else{throw new AssertionError("未知物流种类");}
            put(intent.source,from.item,from.count-(int)intent.count);put(intent.target,intent.item,to.count+(int)intent.count);
            return new TransferReceipt(intent,episode,sequence,read(intent.source).item,read(intent.source).count,read(intent.target).item,read(intent.target).count);
        }
    }
    private static Endpoint generic(int x,int slot){return generic(x,slot,72);}
    private static Endpoint generic(int x,int slot,int count){return Endpoint.inventory("world",0,x,4,1,count,slot,-1);}
    private static void scan(TaskRuntime runtime){for(int i=0;i<600&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}check(runtime.phase()==TaskRuntime.Phase.READY,"完整扫描到READY："+runtime.reason());}
    private static void advance(TaskRuntime runtime,int ticks){for(int i=0;i<ticks;i++){runtime.tick();}}
    private static void reject(Runnable action,String message){checks++;try{action.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError(message);}
    private static void check(boolean valid,String message){checks++;if(!valid){throw new AssertionError(message);}}
}
