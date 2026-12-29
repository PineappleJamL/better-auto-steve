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

/** 大布局规划每轮只读一张完整表；真正动作及恢复仍须重新获取当前库存。 */
public final class GenericInventoryScanTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private GenericInventoryScanTest() { }
    public static void main(String[] args) {
        oneCapture(72);oneCapture(600);
        twoInventories();
        independentlyAuthorizedSide();
        freshActionAndRestore();
        changedWhilePending();
        unknownAction();
        malformedAction();
        changedAfterScan();
        oneCoherentTable();
        malformed("missing");malformed("duplicate");malformed("layout");malformed("other");malformed("null");
        fallback();
        System.out.println("GenericInventoryScanTest: "+checks+" checks passed");
    }
    private static void oneCapture(int size) {
        Fixture f=new Fixture(size);Fake port=new Fake(f);TaskRuntime runtime=start(f,port);scan(runtime);
        check(port.batchReads==1&&port.singleGenericReads==0,"完整"+size+"槽规划只获取一张表，不逐槽重新取全表");
        check(port.batchAnchorSlot==0,"首槽发起一次全表读取");
        runtime.pause();runtime.resume("world");scan(runtime);
        check(port.batchReads==2&&port.singleGenericReads==0,"暂停恢复开始新轮全表，不复用旧缓存");
    }
    private static void twoInventories() {
        Fixture f=new Fixture(72,true);Fake port=new Fake(f);TaskRuntime runtime=start(f,port);scan(runtime);
        check(port.batchReads==2&&port.singleGenericReads==0,"72槽来源和54槽目的各读一次，切换物理库存清缓存");
        runtime.pause();runtime.resume("world");scan(runtime);
        check(port.batchReads==4,"下一轮两个库存各取新表");
    }
    private static void independentlyAuthorizedSide() {
        Fixture f=new Fixture(72);Fake port=new Fake(f);
        Endpoint alternate=Endpoint.inventory("world",0,1,4,1,72,71,2);
        List<Binding> bindings=new ArrayList<Binding>(f.config.bindings);bindings.add(new Binding(0,Role.SOURCE,alternate));
        TaskConfiguration config=new TaskConfiguration("world",1,bindings);
        TaskRuntime runtime=new TaskRuntime(port);runtime.startLogistics(f.plan,config,"side-task","episode",ExecutionPlan.Mode.ONE_RECIPE,f.inputs);scan(runtime);
        check(config.endpoints().size()==f.config.endpoints().size(),"用途面不会制造第二份物理库存");
        runtime.transfer(TaskSession.Kind.TAKE,"raw",1,alternate,bag(1));
        check(runtime.phase()!=TaskRuntime.Phase.BLOCKED&&port.last!=null&&port.last.pendingIntent!=null,
                "独立已授权用途面新读不应把同物理库存误判为变化："+runtime.reason());
        runtime.tick();runtime.tick();
        check(port.executions==1&&runtime.phase()==TaskRuntime.Phase.READY,"不同用途面仍只执行一次且守住完整范围");
    }
    private static void freshActionAndRestore() {
        Fixture f=new Fixture(72);Fake port=new Fake(f);TaskRuntime runtime=start(f,port);scan(runtime);
        runtime.transfer(TaskSession.Kind.TAKE,"raw",1,f.source,bag(1));
        System.out.println("preWAL batchReads="+port.batchReads+", singleGenericReads="+port.singleGenericReads);
        check(port.batchReads==2&&port.singleGenericReads==1&&port.last!=null&&port.last.pendingIntent!=null,
                "写pending前完整范围仅新读一张表，双端额外单槽新读仍保留");
        runtime.tick();
        System.out.println("afterPending batchReads="+port.batchReads+", singleGenericReads="+port.singleGenericReads);
        check(port.batchReads==3&&port.singleGenericReads==1&&port.executions==1&&port.last.pendingIntent==null,
                "pending落盘后再取一张新表并重核双端，才执行一次");
        runtime.tick();
        System.out.println("afterConfirmed batchReads="+port.batchReads+", singleGenericReads="+port.singleGenericReads);
        check(port.batchReads==4&&port.singleGenericReads==1&&runtime.phase()==TaskRuntime.Phase.READY,
                "确认落盘后第三次新读完整表，不借用写前或pending表");
        int batchBefore=port.batchReads;TaskRuntime restored=new TaskRuntime(port);
        restored.restore(TaskRuntimeStore.Envelope.fromData(port.last.toData()),"world","restored",ExecutionPlan.Mode.ONE_RECIPE);
        scan(restored);
        check(port.batchReads==batchBefore+1,"跨进程恢复逻辑重新获取完整表");
    }
    private static void changedWhilePending() {
        Fixture f=new Fixture(72);Fake port=new Fake(f);TaskRuntime runtime=start(f,port);scan(runtime);
        runtime.transfer(TaskSession.Kind.TAKE,"raw",1,f.source,bag(1));
        port.put(bag(0),"private-book",2);runtime.tick();
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.executions==0&&port.last.pendingIntent!=null,
                "pending等待时私人背包变化阻止执行，并保原pending");
        check(port.batchReads==3,"pending后的核验确实取得新表");
    }
    private static void unknownAction() {
        Fixture f=new Fixture(72);Fake port=new Fake(f);port.failExecute=true;TaskRuntime runtime=start(f,port);scan(runtime);
        runtime.transfer(TaskSession.Kind.TAKE,"raw",1,f.source,bag(1));runtime.tick();
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.executions==1&&port.last.pendingIntent!=null,
                "未知原生效果保留WAL pending，不造确认");
        TaskRuntime restored=new TaskRuntime(port);
        restored.restore(TaskRuntimeStore.Envelope.fromData(port.last.toData()),"world","unknown-restored",ExecutionPlan.Mode.ONE_RECIPE);
        for(int i=0;i<12;i++){restored.tick();}
        check(port.executions==1&&restored.phase()==TaskRuntime.Phase.BLOCKED,"未知pending恢复不重发");
    }
    private static void malformedAction() {
        Fixture f=new Fixture(72);Fake port=new Fake(f);TaskRuntime runtime=start(f,port);scan(runtime);
        port.malformed="missing";runtime.transfer(TaskSession.Kind.TAKE,"raw",1,f.source,bag(1));
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.last==null&&port.executions==0,
                "动作阶段完整表漏槽也在pending前拒绝");
    }
    private static void changedAfterScan() {
        Fixture f=new Fixture(72);Fake port=new Fake(f);TaskRuntime runtime=start(f,port);scan(runtime);
        port.put(f.source,"raw",2);runtime.transfer(TaskSession.Kind.TAKE,"raw",1,f.source,bag(1));
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.executions==0&&port.last==null,"扫描后来源改变由写前新读拒绝，零WAL零执行");
        check(port.batchReads==2,"变化检查确实访问新的完整表端口");
    }
    private static void oneCoherentTable() {
        Fixture f=new Fixture(72);Fake port=new Fake(f);TaskRuntime runtime=start(f,port);
        runtime.tick();check(runtime.phase()==TaskRuntime.Phase.SCANNING&&port.batchReads==1,"首tick只消化预算内令牌，不整轮一次执行");
        port.put(f.source,"raw",2);scan(runtime);
        check(port.batchReads==1&&port.singleGenericReads==0,"多tick令牌引用同一次完整观察，不混合新旧表");
        runtime.transfer(TaskSession.Kind.TAKE,"raw",1,f.source,bag(1));
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.last==null,"规划单票据不能越过动作时的新鲜变化屏障");
    }
    private static void malformed(String mode) {
        Fixture f=new Fixture(72);Fake port=new Fake(f);port.malformed=mode;TaskRuntime runtime=start(f,port);
        for(int i=0;i<150&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.last==null&&port.executions==0,"完整表"+mode+"不能形成部分成功扫描");
    }
    private static void fallback() {
        Fixture f=new Fixture(72);Fake storage=new Fake(f);
        TaskRuntime.Ports legacy=new TaskRuntime.Ports() {
            public TaskRuntime.Slot read(Endpoint endpoint){return storage.read(endpoint);}
            public Future<Void> write(TaskRuntimeStore.Envelope value){return storage.write(value);}
            public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("无执行");}
            public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration configured,List<WorkbenchTransaction.Stack> before,
                    List<Integer> reserved,String episode,long sequence){return storage.executeLogistics(intent,configured,before,reserved,episode,sequence);}
        };
        TaskRuntime runtime=start(f,legacy);scan(runtime);
        check(storage.batchReads==0&&storage.singleGenericReads==72,"旧端口默认空表按原单槽路径扫描");
        check(storage.singleLegacyReads>0,"非通用端口维持原观察路径");
        runtime.transfer(TaskSession.Kind.TAKE,"raw",1,f.source,bag(1));
        check(storage.singleGenericReads==145&&storage.last.pendingIntent!=null,"旧端口动作范围仍逐槽新读，零批量实现也可执行");
        runtime.tick();runtime.tick();
        check(storage.executions==1&&runtime.phase()==TaskRuntime.Phase.READY&&storage.batchReads==0,"旧端口完整动作回退保持一次执行");
    }
    private static TaskRuntime start(Fixture f,TaskRuntime.Ports port) {
        TaskRuntime runtime=new TaskRuntime(port);
        runtime.startLogistics(f.plan,f.config,"scan-task","episode",ExecutionPlan.Mode.ONE_RECIPE,f.inputs);
        return runtime;
    }
    private static final class Fixture {
        final int size;final Endpoint source;final ExecutionPlan plan;final TaskConfiguration config;
        final List<MachineInputConfiguration> inputs;
        Fixture(int size){this(size,false);}
        Fixture(int size,boolean genericDeposit) {
            this.size=size;source=generic(size-1,size);
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","cooked",1,1,
                    Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();
            for(int i=0;i<size;i++){bindings.add(new Binding(0,Role.SOURCE,generic(i,size)));}
            bindings.add(new Binding(0,Role.INPUT,Endpoint.block("world",0,2,4,1,"minecraft-furnace",1,0,1)));
            bindings.add(new Binding(0,Role.OUTPUT,Endpoint.block("world",0,2,4,1,"minecraft-furnace",1,2,0)));
            if(genericDeposit){for(int i=0;i<54;i++){bindings.add(new Binding(0,Role.DEPOSIT,Endpoint.inventory("world",0,3,4,1,54,i,-1)));}}
            else{bindings.add(new Binding(0,Role.DEPOSIT,Endpoint.block("world",0,3,4,1,"minecraft-chest",1,0,-1)));}
            for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}
            config=new TaskConfiguration("world",1,bindings);
            inputs=Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"raw").quantity(0,1));
        }
    }
    private static final class Fake implements TaskRuntime.Ports {
        final Fixture f;final Map<String,TaskRuntime.Slot> values=new LinkedHashMap<String,TaskRuntime.Slot>();
        int batchReads,singleGenericReads,singleLegacyReads,executions,batchAnchorSlot=-1;
        String malformed="";TaskRuntimeStore.Envelope last;boolean failExecute;
        Fake(Fixture f){this.f=f;for(Endpoint e:f.config.endpoints()){put(e,null,0);}put(f.source,"raw",3);put(bag(0),"private-book",1);}
        void put(Endpoint e,String item,int count){values.put(e.physicalSlotId(),new TaskRuntime.Slot(e,item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint e) {
            if("inventory-api".equals(e.adapter)){singleGenericReads++;}else{singleLegacyReads++;}
            TaskRuntime.Slot value=values.get(e.physicalSlotId());return new TaskRuntime.Slot(e,value.item,value.count,value.slotLimit,value.stackLimit);
        }
        public List<TaskRuntime.Slot> readInventory(Endpoint anchor) {
            batchReads++;batchAnchorSlot=anchor.slot;List<TaskRuntime.Slot> result=new ArrayList<TaskRuntime.Slot>();
            for(int i=0;i<anchor.inventorySlots;i++){
                Endpoint e=Endpoint.inventory(anchor.worldKey,anchor.dimension,anchor.x,anchor.y,anchor.z,anchor.inventorySlots,i,anchor.side);
                result.add(values.get(e.physicalSlotId()));
            }
            if("missing".equals(malformed)){result.remove(result.size()-1);}
            if("duplicate".equals(malformed)){result.set(result.size()-1,result.get(0));}
            if("layout".equals(malformed)){result.set(0,new TaskRuntime.Slot(generic(0,f.size+1),null,0,64,64));}
            if("other".equals(malformed)){result.set(0,new TaskRuntime.Slot(Endpoint.inventory("world",0,9,4,1,f.size,0,-1),null,0,64,64));}
            if("null".equals(malformed)){return null;}
            return result;
        }
        public Future<Void> write(TaskRuntimeStore.Envelope value){last=TaskRuntimeStore.Envelope.fromData(value.toData());return CompletableFuture.completedFuture(null);}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("不能另开执行器");}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,
                List<Integer> reserved,String episode,long sequence) {
            executions++;
            check(before.size()==36&&reserved.size()==36&&reserved.get(0)==1&&"private-book".equals(before.get(0).item),
                    "每次实际派发仍携完整36背包与私人额度");
            if(failExecute){throw new IllegalStateException("原生效果未知");}
            TaskRuntime.Slot from=values.get(intent.source.physicalSlotId()),to=values.get(intent.target.physicalSlotId());
            put(intent.source,intent.sourceExpectedAfter==0?null:from.item,(int)intent.sourceExpectedAfter);
            put(intent.target,intent.item,to.count+(int)intent.count);
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
    }
    private static Endpoint generic(int slot,int size){return Endpoint.inventory("world",0,1,4,1,size,slot,-1);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static void scan(TaskRuntime runtime){for(int i=0;i<1000&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}check(runtime.phase()==TaskRuntime.Phase.READY,"完整扫描应到READY："+runtime.reason());}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
