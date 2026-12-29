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

/** 物品产物与流体材料的联合协调合同；假端口不证明实际机器加工或注册容器兼容。 */
public final class ItemFluidBackpackRuntimeTest {
    private static final String WATER="5:water:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private ItemFluidBackpackRuntimeTest() { }
    public static void main(String[] args)throws Exception {
        durableFeedAndRecovery();
        automaticFlows();
        existingOutput();
        unknownNeverReplay();
        sourcedSlotProtection();
        finishOutstandingSource();
        twoBatchesReuseEmpty();
        fullBackpackMayFeedBeforeCollection();
        System.out.println("ItemFluidBackpackRuntimeTest: "+checks+" checks passed");
    }
    private static void durableFeedAndRecovery(){
        Fixture f=new Fixture(false);Port p=new Port(f);TaskRuntime r=start(f,p);
        p.holdNext=true;r.transferFluid(f.input,0,1000);
        check(r.phase()==TaskRuntime.Phase.WRITE_PENDING&&p.fluidMoves==0,"满载材料注液先保存原pending");
        check(number(p.last.session,"schemaVersion")==13&&number(p.last.toData(),"runtimeSchema")==16,"物品产物预装材料有独立版本");
        tick(r,10);check(p.fluidMoves==0&&p.inputMb==0,"pending Future未成功不能注液");
        Map<String,Object> old=new LinkedHashMap<String,Object>(p.last.toData());old.put("runtimeSchema",14L);
        reject(()->TaskRuntimeStore.Envelope.fromData(old),"物品模式不能降级流体产物运行格式");
        p.complete();settle(r);
        check(p.fluidMoves==1&&p.inputMb==1000&&"empty".equals(p.read(bag(0)).item),"真实流体协议后原槽保留空容器");
        check(p.last.receipts.isEmpty()&&p.last.fluidReceipts.size()==1,"流体投入不伪造物品搬运");
        TaskRuntime recovered=new TaskRuntime(p);recovered.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","recovered",ExecutionPlan.Mode.ONE_RECIPE);scan(recovered);
        check(p.fluidMoves==1,"恢复已确认投入不重投");
        p.put(f.output,"product",1);recovered.transfer(TaskSession.Kind.COLLECT,"product",1,f.output,bag(1));settle(recovered);
        recovered.finishBatch();settle(recovered);
        check(recovered.phase()==TaskRuntime.Phase.COMPLETED&&p.fluidMoves==1&&p.itemMoves==1,"流体投入与物品收货同任务完成");
        check("product".equals(p.read(bag(1)).item)&&"empty".equals(p.read(bag(0)).item)&&"book".equals(p.read(bag(8)).item),"物品产物留背包且不吞空桶或无关物品");
    }
    private static void automaticFlows(){
        for(boolean source:new boolean[]{false,true}){
            Fixture f=new Fixture(source);Port p=new Port(f);TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,150);
            check(p.inputMb==1000&&p.fluidMoves==(source?2:1)&&r.phase()!=TaskRuntime.Phase.BLOCKED,"自动按预装或来源投入一次："+r.reason());
            check(number(p.last.session,"schemaVersion")== (source?14:13)&&number(p.last.toData(),"runtimeSchema")== (source?17:16),"来源与预装物品模式独立编码");
            tick(r,70);check(p.fluidMoves==(source?2:1),"等待物品产物时不能重新注液");
            p.put(f.output,"product",1);tick(r,180);
            check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.itemMoves==1,"出现实际物品产物才收取并完成："+r.reason());
            check("empty".equals(p.read(bag(0)).item)&&"product".equals(p.read(bag(1)).item),"来源材料原空桶保留，物品产物占其它背包空槽");
            check(p.last.receipts.get(0).intent.kind==TaskSession.Kind.COLLECT,"唯一物品回执为真实产物收货");
        }
    }
    private static void existingOutput(){
        Fixture f=new Fixture(false);Port p=new Port(f);p.put(f.output,"product",1);TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,140);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.fluidMoves==0&&p.itemMoves==1,"已有匹配物品产物先收，不为已满足目标额外投入");
        check("water-cell".equals(p.read(bag(0)).item),"未用满载材料保持原样");
    }
    private static void unknownNeverReplay(){
        for(boolean source:new boolean[]{false,true}){
            Fixture f=new Fixture(source);Port p=new Port(f);TaskRuntime r=start(f,p);p.unknown=true;
            r.transferFluid(source?f.source:f.input,0,1000);tick(r,30);
            check(p.fluidMoves==1&&p.last.pendingFluid!=null&&p.last.pendingFluidResult!=null,"未知源取液或注液保留原证据");
            tick(r,40);TaskRuntime recovered=new TaskRuntime(p);recovered.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","unknown-recovery",ExecutionPlan.Mode.ONE_RECIPE);tick(recovered,40);
            check(recovered.phase()==TaskRuntime.Phase.BLOCKED&&p.fluidMoves==1,"未知流体动作跨重启也不重发");
        }
    }
    private static void sourcedSlotProtection(){
        Fixture f=new Fixture(true);Port p=new Port(f);TaskRuntime r=start(f,p);r.transferFluid(f.source,0,1000);settle(r);
        check(p.last.restore("world").sourcedFluidCarriers().containsKey(0),"来源满载材料保持原槽在途事实");
        reject(()->r.transfer(TaskSession.Kind.COLLECT,"product",1,f.output,bag(0)),"物品收货不能覆盖已取源液槽");
        TaskRuntime recovered=new TaskRuntime(p);recovered.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","source-recovery",ExecutionPlan.Mode.ONE_RECIPE);scan(recovered);
        recovered.transferFluid(f.input,0,1000);settle(recovered);
        check(p.fluidMoves==2&&p.inputMb==1000&&"empty".equals(p.read(bag(0)).item),"已取来源恢复只续原投入且恢复空桶");
    }
    private static void finishOutstandingSource(){
        Fixture f=new Fixture(true);Port p=new Port(f);TaskRuntime r=start(f,p);
        r.transferFluid(f.source,0,1000);settle(r);p.put(f.output,"product",1);
        r.transfer(TaskSession.Kind.COLLECT,"product",1,f.output,bag(1));settle(r);
        r.enableAutomaticLogistics();tick(r,140);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.fluidMoves==2&&p.inputMb==1000,"物品目标已满足仍先闭合已取源液，不能丢弃材料或重复取液");
        check("empty".equals(p.read(bag(0)).item)&&"product".equals(p.read(bag(1)).item),"已取材料安全卸液后空容器与已收物品分别保留");
    }
    private static void twoBatchesReuseEmpty(){
        Fixture f=new Fixture(true,2);Port p=new Port(f);TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,150);
        check(p.fluidMoves==2&&p.inputMb==1000,"首批仅取投一份流体材料");
        p.put(f.output,"product",1);tick(r,180);
        check(p.fluidMoves==4&&p.inputMb==2000&&"empty".equals(p.read(bag(0)).item),"第二批循环使用原空容器取投材料，不归还或新增容器");
        p.put(f.output,"product",1);tick(r,180);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.fluidMoves==4&&p.itemMoves==2,"两批只各取投收一次");
        check("empty".equals(p.read(bag(0)).item)&&p.read(bag(1)).count==2&&"product".equals(p.read(bag(1)).item),"两批物品产物合堆保留且原空容器仍在背包");
    }
    private static void fullBackpackMayFeedBeforeCollection(){
        Fixture f=new Fixture(false);Port p=new Port(f);
        for(int slot=1;slot<36;slot++){p.put(bag(slot),"stone",64);}
        TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,160);
        // 用户允许先注液再等收货空间；未来产物无位不是当前合法投液的拒绝条件。
        check(p.fluidMoves==1&&p.inputMb==1000&&"empty".equals(p.read(bag(0)).item),"满包允许真实投液并保留空件");
        check(r.phase()==TaskRuntime.Phase.READY&&p.itemMoves==0,"已投后正常等待产物，不要求先为未来收货腾位："+r.reason());
        p.put(f.output,"product",1);tick(r,100);
        check(r.phase()==TaskRuntime.Phase.BLOCKED&&r.reason().contains("背包"),"实际收货无位时才停止搬运："+r.reason());
        check(p.itemMoves==0&&p.read(f.output).count==1,"无位产物留机器，不丢弃或覆盖背包");
        tick(r,80);
        check(p.fluidMoves==1&&p.last.pendingFluid==null&&p.last.restore("world").records().size()==1,"容量等待保原投入回执，不重投或制造新pending");
    }
    private static TaskRuntime start(Fixture f,Port p){TaskRuntime r=new TaskRuntime(p);r.startLogistics(f.plan,f.config,"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.emptyList());scan(r);return r;}
    private static void scan(TaskRuntime r){for(int i=0;i<300&&r.phase()==TaskRuntime.Phase.SCANNING;i++){r.tick();}check(r.phase()==TaskRuntime.Phase.READY,"扫描应READY："+r.reason());}
    private static void settle(TaskRuntime r){for(int i=0;i<300;i++){r.tick();if(r.phase()==TaskRuntime.Phase.READY||r.phase()==TaskRuntime.Phase.COMPLETED){return;}if(r.phase()==TaskRuntime.Phase.BLOCKED){throw new AssertionError(r.reason());}}throw new AssertionError("动作未结束："+r.reason());}
    private static void tick(TaskRuntime r,int ticks){for(int i=0;i<ticks;i++){r.tick();}}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable run,String reason){try{run.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(reason);}
    private static final class Fixture {
        final boolean sources;final ExecutionPlan plan;final TaskConfiguration config;
        final Endpoint output=Endpoint.block("world",0,6,4,2,"machine-inventory",1,0,0);
        final FluidBinding input=new FluidBinding(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,3,4,2,1));
        final FluidBinding source=new FluidBinding(0,Role.SOURCE,WATER,new GenericFluidPort.Address("world",0,1,4,2,2));
        Fixture(boolean sources){this(sources,1);}
        Fixture(boolean sources,long target){
            this.sources=sources;
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"contract-only","product",target,1,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT)),Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();bindings.add(new Binding(0,Role.OUTPUT,output));for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}
            List<FluidBinding> fluids=new ArrayList<FluidBinding>();fluids.add(input);if(sources){fluids.add(source);}
            config=new TaskConfiguration("world",1,bindings,fluids).withBackpackOutput();
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final Fixture fixture;final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();
        TaskRuntimeStore.Envelope last;CompletableFuture<Void> held;boolean holdNext,unknown,inputArrived,sourceArrived;int inputMb,sourceMb=3000,fluidMoves,itemMoves;
        Port(Fixture f){fixture=f;for(int i=0;i<36;i++){put(bag(i),i==0?(f.sources?"empty":"water-cell"):i==8?"book":null,i==0||i==8?1:0);}put(f.output,null,0);}
        void put(Endpoint endpoint,String item,int count){slots.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint endpoint){TaskRuntime.Slot value=slots.get(endpoint.physicalSlotId());return new TaskRuntime.Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit);}
        public boolean prepareWorkspace(List<Endpoint> endpoints,String episode){for(Endpoint endpoint:endpoints){if("forge-fluid-side".equals(endpoint.adapter)){if(endpoint.x==3){inputArrived=true;}if(endpoint.x==1){sourceArrived=true;}}}return true;}
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){last=TaskRuntimeStore.Envelope.fromData(envelope.toData());CompletableFuture<Void> result=new CompletableFuture<Void>();if(holdNext){holdNext=false;held=result;}else{result.complete(null);}return result;}
        void complete(){check(held!=null&&!held.isDone(),"持久Future待完成");held.complete(null);held=null;}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("物流不走旧物品端口");}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String episode,long sequence){
            check(last.pendingIntent!=null&&last.pendingIntent.toData().equals(intent.toData()),"物品收货也必须有同一持久pending");
            check(intent.kind==TaskSession.Kind.COLLECT&&before.size()==36&&reserved.size()==36,"物品端口只收真实产物且保留完整背包证据");
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);put(intent.source,from.count==intent.count?null:from.item,(int)(from.count-intent.count));put(intent.target,intent.item,(int)(to.count+intent.count));itemMoves++;
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
        public TaskRuntime.FluidCarrierSelection inspectFilledFluidCarrierAmount(Endpoint endpoint,String identity,int maximum,String episode){
            check(inputArrived,"到机器后检查满载材料");TaskRuntime.Slot value=read(endpoint);
            return WATER.equals(identity)&&maximum>=1000&&value.count==1&&"water-cell".equals(value.item)?new TaskRuntime.FluidCarrierSelection(stack("water-cell",1),1000):null;
        }
        public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(Endpoint endpoint,String identity,int maximum,String episode){
            check(sourceArrived,"到来源后检查空容器");TaskRuntime.Slot value=read(endpoint);
            return WATER.equals(identity)&&maximum>=1000&&value.count==1&&"empty".equals(value.item)?new TaskRuntime.FluidCarrierSelection(stack("empty",1),1000):null;
        }
        public GenericFluidPort.Observation readFluid(FluidBinding binding,String episode)throws Exception {
            check(binding.role==Role.SOURCE&&sourceArrived,"只读当前已到达流体来源");
            java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);tank.setAccessible(true);
            java.lang.reflect.Constructor<GenericFluidPort.Observation> result=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class);result.setAccessible(true);
            return result.newInstance(binding.address,Collections.singletonList(tank.newInstance(sourceMb==0?null:"water",sourceMb==0?null:"null",sourceMb,4000)));
        }
        public GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,FluidBinding binding,GenericFluidTransfer.Direction direction,int slot,int mb,List<Integer> reserved){
            boolean feed=binding.role==Role.INPUT;check(feed?inputArrived:sourceArrived,"到对应真实端口才prepare");
            check(direction==(feed?GenericFluidTransfer.Direction.CARRIER_TO_TANK:GenericFluidTransfer.Direction.TANK_TO_CARRIER),"材料投入及来源取液方向正确");
            check((feed?"water-cell":"empty").equals(read(bag(slot)).item)&&reserved.get(slot)==0,"使用当前非private正规单件容器");
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId",task,"snapshotId",snapshot,"actionId",action,"episode",episode,"generation",generation,"bindingRevision",revision,"sequence",sequence,"node",0,"address",binding.address.toData(),"direction",direction.name(),"carrierSlot",slot,"fluidIdentity",WATER,"amountMb",mb,"backpackBefore",bagData(),"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(feed?inputMb:sourceMb)),"carrierAfter",stack(feed?"empty":"water-cell",1).toData()));
        }
        public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope)throws Exception {
            check(last.pendingFluid!=null&&last.pendingFluid.toData().equals(request.toData())&&(held==null||held.isDone()),"原pending成功后才执行流体效果");scope.requireDurablePending(request.toData());
            boolean feed=request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK;int actual=unknown?500:request.amountMb;fluidMoves++;
            if(feed){inputMb+=actual;}else{sourceMb-=actual;}if(!unknown){put(bag(request.carrierSlot),feed?"empty":"water-cell",1);}
            return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1,"request",request.toData(),"status",unknown?"UNKNOWN":"CONFIRMED","actualMb",actual,"reason",unknown?"partial":"","backpackAfter",bagData(),"tanksAfter",Collections.singletonList(tank(feed?inputMb:sourceMb))));
        }
        private List<Object> bagData(){List<Object> result=new ArrayList<Object>();for(int i=0;i<36;i++){TaskRuntime.Slot value=read(bag(i));result.add(stack(value.item,value.count).toData());}return result;}
        private Map<String,Object> tank(int amount){return data("registryName",amount==0?null:"water","nbt",amount==0?null:"null","identity",amount==0?null:WATER,"amountMb",amount,"capacityMb",4000);}
    }
}
