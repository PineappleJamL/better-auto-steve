package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 唯一运行器的收液协议测试；假端口不证明真实容器、Forge权限或世界加工。 */
public final class BackpackFluidRuntimeTest {
    private static final String FLUID="5:water:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private BackpackFluidRuntimeTest() { }
    public static void main(String[] args)throws Exception {
        durableCollect();
        unknownNeverReplay();
        confirmedRecovery();
        failedWritesAndApproach();
        automaticCollection();
        collectOnlyFluidShortfall();
        waitingAndCapacity();
        System.out.println("BackpackFluidRuntimeTest: "+checks+" checks passed");
    }
    private static void durableCollect(){
        Fixture f=new Fixture(1000);Port p=new Port(f);TaskRuntime r=start(f,p);
        p.holdNext=true;r.transferFluid(f.output,0,1000);
        check(r.phase()==TaskRuntime.Phase.WRITE_PENDING&&p.last.pendingFluid!=null&&p.moves==0,"效果前保存原流体收货pending");
        tick(r,8);check(p.moves==0&&"empty".equals(p.read(bag(0)).item),"持久Future未完成绝不抽取");
        p.complete();settle(r);
        check(p.moves==1&&p.amount==1000&&"filled".equals(p.read(bag(0)).item),"精确取液且满载产物留原背包槽");
        check(p.last.pendingFluid==null&&p.last.fluidReceipts.size()==1&&p.last.restore("world").productCarriers().containsKey(0),"确认完整联合回执与产物槽");
        r.finishBatch();settle(r);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==1&&"filled".equals(p.read(bag(0)).item),"无需接收容器或回存完成");
        check("book".equals(p.read(bag(8)).item),"无关背包物品不变");
    }
    private static void unknownNeverReplay(){
        Fixture f=new Fixture(1000);Port p=new Port(f);TaskRuntime r=start(f,p);p.unknown=true;
        r.transferFluid(f.output,0,1000);tick(r,20);
        check(p.moves==1&&p.last.pendingFluid!=null&&p.last.pendingFluidResult!=null,"未知结果保留原pending和实际证据");
        tick(r,60);check(p.moves==1,"未知结果不自动重复抽取");
        TaskRuntime restored=new TaskRuntime(p);restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","recovered",ExecutionPlan.Mode.ONE_RECIPE);
        tick(restored,30);check(restored.phase()==TaskRuntime.Phase.BLOCKED&&p.moves==1,"跨进程未知恢复不重发");
    }
    private static void confirmedRecovery(){
        Fixture f=new Fixture(2000);Port p=new Port(f);TaskRuntime r=start(f,p);r.transferFluid(f.output,0,1000);settle(r);
        TaskRuntimeStore.Envelope saved=TaskRuntimeStore.Envelope.fromData(p.last.toData());
        TaskRuntime recovered=new TaskRuntime(p);recovered.restore(saved,"world","recovered",ExecutionPlan.Mode.ONE_RECIPE);scan(recovered);
        check(p.moves==1&&saved.restore("world").productCarriers().containsKey(0),"确认收货恢复沿真实满载背包链且不补抽");
        Endpoint other=Endpoint.inventory("world",0,9,4,2,1,0,1);
        for(TaskSession.Kind kind:new TaskSession.Kind[]{TaskSession.Kind.TAKE,TaskSession.Kind.FEED}){
            boolean rejected=false;
            try{recovered.transfer(kind,"filled",1,kind==TaskSession.Kind.FEED?bag(0):other,kind==TaskSession.Kind.FEED?other:bag(0));}
            catch(IllegalArgumentException|IllegalStateException expected){rejected=expected.getMessage().contains("产物槽");}
            check(rejected&&p.moves==1,"普通"+kind+"在建立新意图前保护已收货槽");
        }
        try{recovered.transferFluid(f.output,0,1000);}catch(IllegalArgumentException|IllegalStateException expected){checks++;}
        check(p.moves==1,"恢复后已收货槽不能再作运输空桶");
        // 非法复用会停止该运行器；另从同一已确认文件恢复，验证正常批次接续。
        TaskRuntime continuing=new TaskRuntime(p);continuing.restore(saved,"world","continue-episode",ExecutionPlan.Mode.ONE_RECIPE);scan(continuing);
        continuing.finishBatch();settle(continuing);continuing.enableAutomaticLogistics();tick(continuing,180);
        check(continuing.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==2&&p.last.restore("world").productCarriers().size()==2,
                "确认恢复后完成原批并自动续下一批，总共只收两件");
        check("filled".equals(p.read(bag(0)).item)&&"filled".equals(p.read(bag(1)).item),"恢复续批保留前一产物槽并使用另一空桶");
        continuing.recheckConfiguredTask("world");tick(continuing,100);
        check(continuing.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==2,"完成后只核原任务背包历史，不走现货计划或补抽");
    }
    private static void automaticCollection(){
        Fixture f=new Fixture(2000);Port p=new Port(f);TaskRuntime r=start(f,p);r.enableAutomaticLogistics();
        tick(r,240);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==2&&p.amount==0,"自动按两个真实整件容量收货并完成");
        check("filled".equals(p.read(bag(0)).item)&&"filled".equals(p.read(bag(1)).item),"两个满载产物均留背包，无归还要求");
        check(p.observations>0&&p.inspections>0&&p.arrived,"自动先到机器核流体，再查正规背包空载体");
    }
    private static void collectOnlyFluidShortfall(){
        Fixture f=new Fixture(1500);
        Port p=new Port(f);
        p.put(bag(2),"existing-water",1);
        p.existingMb=1000;
        p.flexible=true;
        TaskRuntime r=new TaskRuntime(p);
        ExecutionPlan scoped=f.plan.selectConfiguredNodes(Collections.singletonList(0));
        r.startConfiguredFluidLogistics(scoped,f.config,"task","episode",Collections.emptyList(),Collections.emptyList());
        scan(r);
        r.enableAutomaticLogistics();
        tick(r,180);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==1&&p.amount==1500,
                "已有1000 mB只从机器收500 mB并结束");
        check("existing-water".equals(p.read(bag(2)).item)&&"filled".equals(p.read(bag(0)).item),"原现货槽保留");
        check(p.last.restore("world").state()==TaskSession.State.PRECHECK&&p.last.restore("world").targetFor(0)==500,
                "完成存档重放差额和收货凭据");
        Map<String,Object> downgraded=new LinkedHashMap<String,Object>(p.last.toData());
        downgraded.put("runtimeSchema",20L);
        try{TaskRuntimeStore.Envelope.fromData(downgraded);throw new AssertionError("旧运行版本不能解释抵扣决定");}
        catch(IllegalArgumentException expected){checks++;}
    }
    private static void failedWritesAndApproach(){
        Fixture f=new Fixture(1000);Port p=new Port(f);TaskRuntime r=start(f,p);p.failNextWrite=true;
        r.transferFluid(f.output,0,1000);tick(r,40);
        check(r.phase()==TaskRuntime.Phase.BLOCKED&&p.moves==0,"pending文件失败不能抽取");
        Port after=new Port(f);TaskRuntime failedAfter=start(f,after);after.failConfirmedWrite=true;
        failedAfter.transferFluid(f.output,0,1000);tick(failedAfter,50);
        check(failedAfter.phase()==TaskRuntime.Phase.BLOCKED&&after.moves==1,"效果后确认落盘失败只停一次，不补抽");
        tick(failedAfter,50);check(after.moves==1,"确认写失败持续停机且保留已装液产物");
        Port walking=new Port(f);TaskRuntime moving=start(f,walking);walking.allowApproach=false;
        moving.transferFluid(f.output,0,1000);tick(moving,8);
        check(walking.preparations==0&&walking.inspections==0&&walking.observations==0&&walking.moves==0,"尚未到站不查询容器或准备/执行流体动作");
        walking.allowApproach=true;settle(moving);
        check(walking.moves==1,"到站后重核原意图且仅执行一次");
    }
    private static void waitingAndCapacity(){
        Fixture f=new Fixture(1000);Port p=new Port(f);p.amount=0;TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,80);
        check(p.moves==0&&r.phase()!=TaskRuntime.Phase.BLOCKED&&r.phase()!=TaskRuntime.Phase.COMPLETED,"机器尚无产物时只等待不伪造收货");
        p.amount=1000;tick(r,160);check(p.moves==1&&r.phase()==TaskRuntime.Phase.COMPLETED,"后续真实产物出现才收货");
        Fixture shortFixture=new Fixture(500);Port shortPort=new Port(shortFixture);TaskRuntime shortRuntime=start(shortFixture,shortPort);
        shortRuntime.enableAutomaticLogistics();tick(shortRuntime,100);
        check(shortPort.moves==0&&shortRuntime.phase()==TaskRuntime.Phase.BLOCKED,"无不超过剩余额度的正规容器则停，不假造半桶");
        Fixture noFixture=new Fixture(1000);Port noPort=new Port(noFixture);noPort.put(bag(0),null,0);noPort.put(bag(1),null,0);TaskRuntime noRuntime=start(noFixture,noPort);
        noRuntime.enableAutomaticLogistics();tick(noRuntime,100);
        check(noPort.moves==0&&noRuntime.phase()==TaskRuntime.Phase.BLOCKED,"缺空载体不能凭空获得容器或继续抽取");
    }
    private static TaskRuntime start(Fixture f,Port p){TaskRuntime r=new TaskRuntime(p);r.startLogistics(f.plan,f.config,"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.emptyList());scan(r);return r;}
    private static void scan(TaskRuntime r){for(int i=0;i<300&&r.phase()==TaskRuntime.Phase.SCANNING;i++){r.tick();}check(r.phase()==TaskRuntime.Phase.READY,"扫描应READY："+r.reason());}
    private static void settle(TaskRuntime r){for(int i=0;i<300;i++){r.tick();if(r.phase()==TaskRuntime.Phase.READY||r.phase()==TaskRuntime.Phase.COMPLETED){return;}if(r.phase()==TaskRuntime.Phase.BLOCKED){throw new AssertionError(r.reason());}}throw new AssertionError("动作未结束："+r.reason());}
    private static void tick(TaskRuntime r,int ticks){for(int i=0;i<ticks;i++){r.tick();}}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static final class Fixture {
        final ExecutionPlan plan;final TaskConfiguration config;
        final FluidBinding output=new FluidBinding(0,Role.OUTPUT,FLUID,new GenericFluidPort.Address("world",0,3,4,2,2));
        Fixture(long target){
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"contract-only",FLUID,target,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}
            config=new TaskConfiguration("world",1,bindings,Collections.singletonList(output)).withBackpackOutput();
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final Fixture fixture;final Map<Integer,TaskRuntime.Slot> bag=new LinkedHashMap<Integer,TaskRuntime.Slot>();
        TaskRuntimeStore.Envelope last;CompletableFuture<Void> held;
        boolean holdNext,unknown,arrived,failNextWrite,failConfirmedWrite,allowApproach=true;
        int amount=2000,moves,observations,inspections,preparations,existingMb;
        boolean flexible;
        Port(Fixture f){fixture=f;for(int i=0;i<36;i++){put(bag(i),i<2?"empty":i==8?"book":null,i<2||i==8?1:0);}}
        void put(Endpoint e,String item,int count){bag.put(e.slot,new TaskRuntime.Slot(e,item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint e){TaskRuntime.Slot s=bag.get(e.slot);return new TaskRuntime.Slot(e,s.item,s.count,s.slotLimit,s.stackLimit);}
        public boolean prepareWorkspace(List<Endpoint> endpoints,String episode){for(Endpoint endpoint:endpoints){if("forge-fluid-side".equals(endpoint.adapter)){if(!allowApproach){return false;}arrived=true;}}return true;}
        public Future<Void> write(TaskRuntimeStore.Envelope value){
            last=TaskRuntimeStore.Envelope.fromData(value.toData());CompletableFuture<Void> future=new CompletableFuture<Void>();
            if(failNextWrite||failConfirmedWrite&&!last.fluidReceipts.isEmpty()){failNextWrite=false;future.completeExceptionally(new IllegalStateException("test write failure"));}
            else if(holdNext){holdNext=false;held=future;}else{future.complete(null);}return future;
        }
        void complete(){check(held!=null&&!held.isDone(),"待写Future存在");held.complete(null);held=null;}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("不能借物品搬运模拟取液");}
        public Map<String,Long> inspectBackpackFluid(Endpoint anchor,List<WorkbenchTransaction.Stack> expected,String episode){
            return Collections.singletonMap(FLUID,(long)existingMb);
        }
        public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(Endpoint source,String identity,int maximum,String episode){
            check(arrived,"到站后才查载体");inspections++;TaskRuntime.Slot s=read(source);
            if(s.count!=1||!"empty".equals(s.item)||!flexible&&maximum<1000){return null;}
            return new TaskRuntime.FluidCarrierSelection(stack("empty",1),Math.min(maximum,1000));
        }
        public GenericFluidPort.Observation readFluid(FluidBinding binding,String episode)throws Exception {
            check(arrived&&binding.toData().equals(fixture.output.toData()),"到站核同一输出端口");observations++;
            java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);tank.setAccessible(true);
            java.lang.reflect.Constructor<GenericFluidPort.Observation> constructor=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class);constructor.setAccessible(true);
            return constructor.newInstance(binding.address,Collections.singletonList(tank.newInstance(amount==0?null:"water",amount==0?null:"null",amount,4000)));
        }
        public GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,FluidBinding binding,GenericFluidTransfer.Direction direction,int slot,int mb,List<Integer> reserved){
            preparations++;
            check(arrived&&direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER,"正规输出收液方向");
            check("empty".equals(read(bag(slot)).item)&&read(bag(slot)).count==1&&reserved.get(slot)==0,"只用非private单件空容器");
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId",task,"snapshotId",snapshot,"actionId",action,"episode",episode,"generation",generation,"bindingRevision",revision,"sequence",sequence,"node",0,"address",binding.address.toData(),"direction",direction.name(),"carrierSlot",slot,"fluidIdentity",binding.fluidIdentity,"amountMb",mb,"backpackBefore",bagData(),"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(amount)),"carrierAfter",stack("filled",1).toData()));
        }
        public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope)throws Exception {
            check(last.pendingFluid!=null&&last.pendingFluid.toData().equals(request.toData())&&(held==null||held.isDone()),"同一持久pending成功后才有流体效果");scope.requireDurablePending(request.toData());
            moves++;int actual=unknown?500:request.amountMb;amount-=actual;if(!unknown){put(bag(request.carrierSlot),"filled",1);}
            return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1,"request",request.toData(),"status",unknown?"UNKNOWN":"CONFIRMED","actualMb",actual,"reason",unknown?"partial":"","backpackAfter",bagData(),"tanksAfter",Collections.singletonList(tank(amount))));
        }
        private List<Object> bagData(){List<Object> data=new ArrayList<Object>();for(int i=0;i<36;i++){TaskRuntime.Slot s=read(bag(i));data.add(stack(s.item,s.count).toData());}return data;}
        private Map<String,Object> tank(int mb){return data("registryName",mb==0?null:"water","nbt",mb==0?null:"null","identity",mb==0?null:FLUID,"amountMb",mb,"capacityMb",4000);}
    }
}
