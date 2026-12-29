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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 两节点流体产物耗用协议；假端口不证明实际机器加工、权限或容器兼容。 */
public final class FluidChainRuntimeTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private FluidChainRuntimeTest() { }
    public static void main(String[] args)throws Exception {
        manualRecoveryAndDurability();
        automaticItemAndFluid();
        unknownNeverReplay();
        protectedProduct();
        currentProductDoesNotHideMaterial();
        System.out.println("FluidChainRuntimeTest: "+checks+" checks passed");
    }
    private static void manualRecoveryAndDurability(){
        Fixture f=new Fixture(false);Port p=new Port(f);TaskRuntime r=start(f,p);
        r.transferFluid(f.producer,0,1000);settle(r);
        check(p.fluidMoves==1&&"water-cell".equals(p.read(bag(0)).item),"上游流体产物装入真实原槽");
        check(number(p.last.session,"schemaVersion")==15&&number(p.last.toData(),"runtimeSchema")==18,"跨节点流体链独立编码");
        TaskRuntime restored=new TaskRuntime(p);restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","restored",ExecutionPlan.Mode.ONE_RECIPE);scan(restored);
        check(p.fluidMoves==1&&p.last.restore("world").productCarriers().containsKey(0),"确认上游产物恢复不重复收取");
        restored.finishBatch();settle(restored);scan(restored);
        p.holdNext=true;restored.transferFluid(f.input,0,1000);
        check(restored.phase()==TaskRuntime.Phase.WRITE_PENDING&&p.fluidMoves==1,"下游耗用上游产物前先写原pending");
        tick(restored,12);check(p.fluidMoves==1&&"water-cell".equals(p.read(bag(0)).item),"Future未成功不消费上游满容器");
        Map<String,Object> downgrade=new LinkedHashMap<String,Object>(p.last.toData());downgrade.put("runtimeSchema",17L);
        reject(()->TaskRuntimeStore.Envelope.fromData(downgrade),"链式满载产物不能按旧单节点解释");
        p.complete();settle(restored);
        check(p.fluidMoves==2&&p.inputMb==1000&&"empty".equals(p.read(bag(0)).item),"下游精确注液后恢复原空容器");
        check(p.last.restore("world").productCarriers().isEmpty(),"上游产物已耗用后释放占用槽");
        p.put(f.itemOutput,"product",1);restored.transfer(TaskSession.Kind.COLLECT,"product",1,f.itemOutput,bag(1));settle(restored);
        restored.finishBatch();settle(restored);
        check(restored.phase()==TaskRuntime.Phase.COMPLETED&&p.itemMoves==1&&p.fluidMoves==2,"两节点原任务按流体mB与物品件数完成");
        check("empty".equals(p.read(bag(0)).item)&&"product".equals(p.read(bag(1)).item)&&"book".equals(p.read(bag(8)).item),"空容器和最终物品留背包，无回存或归还");
    }
    private static void automaticItemAndFluid(){
        for(boolean fluid:new boolean[]{false,true}){
            Fixture f=new Fixture(fluid);Port p=new Port(f);p.delayedTravel=true;TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,300);
            check(p.fluidMoves==2&&p.inputMb==1000&&r.phase()!=TaskRuntime.Phase.BLOCKED,"跨站自动收上游并投下游一次："+r.reason());
            tick(r,60);check(p.fluidMoves==2,"等待下游产物不重收上游或重复注液");
            if(fluid){p.steamMb=1000;}else{p.put(f.itemOutput,"product",1);}
            tick(r,220);
            check(r.phase()==TaskRuntime.Phase.COMPLETED,"下游真实产物出现后完成："+r.reason());
            check(p.fluidMoves==(fluid?3:2)&&p.itemMoves==(fluid?0:1),"流体与物品产物分别使用真实对应回执");
            if(fluid){
                check("steam-cell".equals(p.read(bag(0)).item)&&p.last.restore("world").productCarriers().containsKey(0),"最后流体产物留满载容器，不为完成排空");
            }else{
                check("empty".equals(p.read(bag(0)).item)&&"product".equals(p.read(bag(1)).item),"物品叶节点完成后原空容器可复用");
            }
            check(p.trips>=2,"不同物理站点分别通过到达门");
        }
    }
    private static void unknownNeverReplay(){
        Fixture f=new Fixture(false);Port p=new Port(f);TaskRuntime r=start(f,p);
        r.transferFluid(f.producer,0,1000);settle(r);r.finishBatch();settle(r);scan(r);
        p.unknown=true;r.transferFluid(f.input,0,1000);tick(r,30);
        check(p.fluidMoves==2&&p.inputMb==500&&p.last.pendingFluid!=null&&p.last.pendingFluidResult!=null,"未知下游部分注液保留满载事实及原pending");
        tick(r,50);TaskRuntime recovered=new TaskRuntime(p);recovered.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","unknown",ExecutionPlan.Mode.ONE_RECIPE);tick(recovered,50);
        check(p.fluidMoves==2&&recovered.phase()==TaskRuntime.Phase.BLOCKED,"未知耗用跨重启不补投不清产物占用");
    }
    private static void protectedProduct(){
        Fixture f=new Fixture(false);Port p=new Port(f);TaskRuntime r=start(f,p);r.transferFluid(f.producer,0,1000);settle(r);
        reject(()->r.transfer(TaskSession.Kind.TAKE,"water-cell",1,f.itemOutput,bag(0)),"普通搬运不能占用上游产物槽");
        TaskRuntime again=new TaskRuntime(p);again.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","protected",ExecutionPlan.Mode.ONE_RECIPE);scan(again);
        again.transferFluid(f.input,0,1000);tick(again,10);
        check(p.fluidMoves==1,"当前节点不能把自产物冒作尚未到达的下游材料");
    }
    private static void currentProductDoesNotHideMaterial(){
        Fixture f=new Fixture(false,true);Port p=new Port(f);
        p.put(bag(1),"water-cell",1);
        TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,250);
        check(r.phase()!=TaskRuntime.Phase.BLOCKED,"当前自产物不能遮挡另一槽合法同身份材料："+r.reason());
        check(p.fluidMoves==2&&p.inputMb==1000&&p.waterMb==0,"先收半份产物，再仅投预装合法材料一次");
        check("water-cell".equals(p.read(bag(0)).item)&&"empty".equals(p.read(bag(1)).item),"跳过当前节点产物槽，合法材料卸液后保留原空容器");
        check(p.last.restore("world").stepIndex()==0&&p.last.restore("world").productCarriers().containsKey(0),"尚未收齐上游产物，不提前切换或释放产物占用");
    }
    private static TaskRuntime start(Fixture f,Port p){TaskRuntime r=new TaskRuntime(p);r.startLogistics(f.plan,f.config,"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.emptyList());scan(r);return r;}
    private static void scan(TaskRuntime r){for(int i=0;i<400&&r.phase()==TaskRuntime.Phase.SCANNING;i++){r.tick();}check(r.phase()==TaskRuntime.Phase.READY,"扫描应READY："+r.reason());}
    private static void settle(TaskRuntime r){for(int i=0;i<400;i++){r.tick();if(r.phase()==TaskRuntime.Phase.READY||r.phase()==TaskRuntime.Phase.COMPLETED){return;}if(r.phase()==TaskRuntime.Phase.BLOCKED){throw new AssertionError(r.reason());}}throw new AssertionError("动作未结束："+r.reason());}
    private static void tick(TaskRuntime r,int count){for(int i=0;i<count;i++){r.tick();}}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable action,String reason){try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(reason);}
    private static final class Fixture {
        final boolean fluidLeaf;final ExecutionPlan plan;final TaskConfiguration config;
        final FluidBinding producer=new FluidBinding(0,Role.OUTPUT,WATER,new GenericFluidPort.Address("world",0,1,4,2,2));
        final FluidBinding input=new FluidBinding(1,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,3,4,2,1));
        final FluidBinding fluidOutput=new FluidBinding(1,Role.OUTPUT,STEAM,new GenericFluidPort.Address("world",0,6,4,2,2));
        final Endpoint itemOutput=Endpoint.block("world",0,6,4,2,"machine-inventory",1,0,0);
        Fixture(boolean fluidLeaf){this(fluidLeaf,false);}
        Fixture(boolean fluidLeaf,boolean sameFluidProducerInput){
            this.fluidLeaf=fluidLeaf;
            // 产出分两次装液，第一桶在本节点仍属于产物，不能拿来满足同身份投入。
            long production=sameFluidProducerInput?2000:1000;
            ExecutionPlan.Node producerNode=new ExecutionPlan.Node(0,"upstream",WATER,production,production,Collections.emptyMap(),Collections.emptyMap(),sameFluidProducerInput?Collections.singletonMap(WATER,1000L):Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
            ExecutionPlan.Node consumerNode=new ExecutionPlan.Node(1,"consumer",fluidLeaf?STEAM:"product",fluidLeaf?1000:1,fluidLeaf?1000:1,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.singletonList(0),true,fluidLeaf?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
            plan=ExecutionPlan.compile("snapshot",Arrays.asList(producerNode,consumerNode),Collections.singletonList(1));
            List<Binding> bindings=new ArrayList<Binding>();for(int node=0;node<2;node++){for(int i=0;i<36;i++){bindings.add(new Binding(node,Role.BACKPACK,bag(i)));}}
            List<FluidBinding> fluids=new ArrayList<FluidBinding>(Arrays.asList(producer,input));
            if(sameFluidProducerInput){fluids.add(new FluidBinding(0,Role.INPUT,WATER,input.address));}
            if(fluidLeaf){fluids.add(fluidOutput);}else{bindings.add(new Binding(1,Role.OUTPUT,itemOutput));}
            config=new TaskConfiguration("world",1,bindings,fluids).withBackpackOutput();
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final Fixture fixture;final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();
        TaskRuntimeStore.Envelope last;CompletableFuture<Void> held;boolean holdNext,unknown,delayedTravel;
        int waterMb=1000,inputMb,steamMb,fluidMoves,itemMoves,currentX,destinationX=-1,trips;
        Port(Fixture fixture){this.fixture=fixture;for(int i=0;i<36;i++){put(bag(i),i==0?"empty":i==8?"book":null,i==0||i==8?1:0);}if(!fixture.fluidLeaf){put(fixture.itemOutput,null,0);}}
        void put(Endpoint endpoint,String item,int count){slots.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint endpoint){TaskRuntime.Slot value=slots.get(endpoint.physicalSlotId());return new TaskRuntime.Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit);}
        public boolean prepareWorkspace(List<Endpoint> endpoints,String episode){
            for(Endpoint endpoint:endpoints){if(endpoint.location==Location.BLOCK){
                if(delayedTravel&&currentX!=endpoint.x){if(destinationX!=endpoint.x){destinationX=endpoint.x;trips++;return false;}currentX=endpoint.x;destinationX=-1;}
                else if(!delayedTravel){currentX=endpoint.x;}
            }}return true;
        }
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){last=TaskRuntimeStore.Envelope.fromData(envelope.toData());CompletableFuture<Void> result=new CompletableFuture<Void>();if(holdNext){holdNext=false;held=result;}else{result.complete(null);}return result;}
        void complete(){check(held!=null&&!held.isDone(),"原pending Future待完成");held.complete(null);held=null;}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("不能借旧物品端口注液");}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration configuration,List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String episode,long sequence){
            check(last.pendingIntent!=null&&last.pendingIntent.toData().equals(intent.toData())&&intent.kind==TaskSession.Kind.COLLECT,"物品叶产物必须匹配同一持久收货pending");
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);put(intent.source,from.count==intent.count?null:from.item,(int)(from.count-intent.count));put(intent.target,intent.item,(int)(to.count+intent.count));itemMoves++;
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
        public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(Endpoint endpoint,String identity,int maximum,String episode){
            check(currentX==(WATER.equals(identity)?1:6),"到对应产物端口才检查空容器");TaskRuntime.Slot value=read(endpoint);
            return maximum>=1000&&value.count==1&&"empty".equals(value.item)?new TaskRuntime.FluidCarrierSelection(stack("empty",1),1000):null;
        }
        public TaskRuntime.FluidCarrierSelection inspectFilledFluidCarrierAmount(Endpoint endpoint,String identity,int maximum,String episode){
            check(currentX==3,"到消费节点才检查满载材料");TaskRuntime.Slot value=read(endpoint);
            return WATER.equals(identity)&&maximum>=1000&&value.count==1&&"water-cell".equals(value.item)?new TaskRuntime.FluidCarrierSelection(stack("water-cell",1),1000):null;
        }
        public GenericFluidPort.Observation readFluid(FluidBinding binding,String episode)throws Exception {
            check(currentX==binding.address.x,"到当前节点对应流体端口才读罐");int amount=binding.stepNodeId==0?waterMb:steamMb;String name=binding.stepNodeId==0?"water":"steam";
            java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);tank.setAccessible(true);
            java.lang.reflect.Constructor<GenericFluidPort.Observation> observation=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class);observation.setAccessible(true);
            return observation.newInstance(binding.address,Collections.singletonList(tank.newInstance(amount==0?null:name,amount==0?null:"null",amount,4000)));
        }
        public GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,FluidBinding binding,GenericFluidTransfer.Direction direction,int slot,int mb,List<Integer> reserved){
            boolean feed=binding.role==Role.INPUT;check(currentX==binding.address.x,"到节点端口才prepare");
            check(direction==(feed?GenericFluidTransfer.Direction.CARRIER_TO_TANK:GenericFluidTransfer.Direction.TANK_TO_CARRIER),"跨节点满载耗用使用正确方向");
            check((feed?"water-cell":"empty").equals(read(bag(slot)).item)&&reserved.get(slot)==0,"当前非private整件空满身份正确");
            String after=feed?"empty":WATER.equals(binding.fluidIdentity)?"water-cell":"steam-cell";
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId",task,"snapshotId",snapshot,"actionId",action,"episode",episode,"generation",generation,"bindingRevision",revision,"sequence",sequence,"node",binding.stepNodeId,"address",binding.address.toData(),"direction",direction.name(),"carrierSlot",slot,"fluidIdentity",binding.fluidIdentity,"amountMb",mb,"backpackBefore",bagData(),"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(binding,amount(binding))),"carrierAfter",stack(after,1).toData()));
        }
        public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope)throws Exception {
            check(last.pendingFluid!=null&&last.pendingFluid.toData().equals(request.toData())&&(held==null||held.isDone()),"只有原pending持久完成才有流体效果");scope.requireDurablePending(request.toData());
            boolean feed=request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK;int actual=unknown?500:request.amountMb;fluidMoves++;
            if(feed){inputMb+=actual;}else if(request.node==0){waterMb-=actual;}else{steamMb-=actual;}
            if(!unknown){put(bag(request.carrierSlot),feed?"empty":WATER.equals(request.fluidIdentity)?"water-cell":"steam-cell",1);}
            FluidBinding binding=feed?fixture.input:request.node==0?fixture.producer:fixture.fluidOutput;
            return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1,"request",request.toData(),"status",unknown?"UNKNOWN":"CONFIRMED","actualMb",actual,"reason",unknown?"partial":"","backpackAfter",bagData(),"tanksAfter",Collections.singletonList(tank(binding,amount(binding)))));
        }
        private int amount(FluidBinding binding){return binding.role==Role.INPUT?inputMb:binding.stepNodeId==0?waterMb:steamMb;}
        private Map<String,Object> tank(FluidBinding binding,int amount){String identity=binding.fluidIdentity;return data("registryName",amount==0?null:WATER.equals(identity)?"water":"steam","nbt",amount==0?null:"null","identity",amount==0?null:identity,"amountMb",amount,"capacityMb",4000);}
        private List<Object> bagData(){List<Object> values=new ArrayList<Object>();for(int i=0;i<36;i++){TaskRuntime.Slot value=read(bag(i));values.add(stack(value.item,value.count).toData());}return values;}
    }
}
