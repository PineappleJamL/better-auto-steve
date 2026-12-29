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

/** 配置流体来源到背包再到机器的协调协议；假端口不证明实机加工或正规容器资格。 */
public final class BackpackFluidSourceRuntimeTest {
    private static final String WATER="5:water:null",LAVA="4:lava:null",STEAM="5:steam:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private BackpackFluidSourceRuntimeTest() { }
    public static void main(String[] args)throws Exception {
        durableSourceAndRecovery();
        unknownNeverReplay();
        automaticSourceAndPrefilled();
        sourceFailure();
        separateSources();
        otherMaterialReleasesCarrier();
        travelAcrossStations();
        twoBatchProducts();
        finishOutstandingMaterial();
        System.out.println("BackpackFluidSourceRuntimeTest: "+checks+" checks passed");
    }
    private static void durableSourceAndRecovery(){
        Fixture f=new Fixture(1000);Port p=new Port(f);TaskRuntime r=start(f,p);
        p.holdNext=true;r.transferFluid(f.source,0,1000);
        check(r.phase()==TaskRuntime.Phase.WRITE_PENDING&&p.moves==0,"来源取液先写pending");
        check(number(p.last.session,"schemaVersion")==12&&number(p.last.toData(),"runtimeSchema")==15,"来源运输独立版本");
        tick(r,12);check(p.moves==0&&p.sourceMb==4000,"Future未完成不抽取来源");
        Map<String,Object> old=new LinkedHashMap<String,Object>(p.last.toData());old.put("runtimeSchema",14L);
        reject(()->TaskRuntimeStore.Envelope.fromData(old),"来源记录不能降级旧材料格式");
        p.complete();settle(r);
        check(p.moves==1&&p.sourceMb==3000&&"water-cell".equals(p.read(bag(0)).item),"来源排液只装入真实原空容器");
        TaskRuntime recovered=new TaskRuntime(p);recovered.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","recovered",ExecutionPlan.Mode.ONE_RECIPE);scan(recovered);
        check(p.moves==1,"已确认来源取液恢复不重抽");
        TaskRuntime heldRuntime=recovered;Endpoint other=Endpoint.inventory("world",0,9,4,2,1,0,1);
        for(TaskSession.Kind kind:new TaskSession.Kind[]{TaskSession.Kind.TAKE,TaskSession.Kind.FEED}){
            reject(()->heldRuntime.transfer(kind,"water-cell",1,kind==TaskSession.Kind.FEED?bag(0):other,kind==TaskSession.Kind.FEED?other:bag(0)),"物品搬运不能覆盖源液在途槽");
        }
        try{recovered.transferFluid(f.output,0,1000);}catch(IllegalArgumentException|IllegalStateException expected){checks++;}tick(recovered,4);
        check(p.moves==1,"收货不能覆盖源液在途槽");
        // 被拒动作可以阻断当前运行器；重新恢复原已确认取液记录，不能清除其历史。
        recovered=new TaskRuntime(p);recovered.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","again",ExecutionPlan.Mode.ONE_RECIPE);scan(recovered);
        recovered.transferFluid(f.input,0,1000);settle(recovered);
        check(p.moves==2&&p.inputMb==1000&&"empty".equals(p.read(bag(0)).item),"源液注入后原空容器回同槽");
        p.outputMb=1000;recovered.transferFluid(f.output,0,1000);settle(recovered);recovered.finishBatch();settle(recovered);
        check(recovered.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==3&&"steam-cell".equals(p.read(bag(0)).item),"同一容器取料投料收货，无借还或回存");
        check(p.last.receipts.isEmpty(),"不伪造物品载体搬运");
    }
    private static void unknownNeverReplay(){
        for(boolean feed:new boolean[]{false,true}){
            Fixture f=new Fixture(1000);Port p=new Port(f);TaskRuntime r=start(f,p);
            if(feed){r.transferFluid(f.source,0,1000);settle(r);}
            p.unknown=true;r.transferFluid(feed?f.input:f.source,0,1000);tick(r,30);
            int moved=p.moves;check(p.last.pendingFluid!=null&&p.last.pendingFluidResult!=null,"未知来源或投入保留原pending");
            tick(r,50);TaskRuntime restored=new TaskRuntime(p);restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","restored",ExecutionPlan.Mode.ONE_RECIPE);tick(restored,40);
            check(p.moves==moved&&restored.phase()==TaskRuntime.Phase.BLOCKED,"未知抽取或注液恢复不重发");
        }
    }
    private static void automaticSourceAndPrefilled(){
        Fixture f=new Fixture(1000);Port p=new Port(f);TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,160);
        check(p.sourceMoves==1&&p.inputMoves==1&&p.moves==2&&r.phase()!=TaskRuntime.Phase.BLOCKED,"自动来源取液并注入后等待产物："+r.reason());
        tick(r,60);check(p.moves==2,"额度已满足不重取重投");p.outputMb=1000;tick(r,180);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==3&&"steam-cell".equals(p.read(bag(0)).item),"自动源液运输完成且最终满桶留背包");
        Fixture pre=new Fixture(1000);Port full=new Port(pre);full.put(bag(0),"water-cell",1);TaskRuntime existing=start(pre,full);existing.enableAutomaticLogistics();tick(existing,140);
        check(full.sourceMoves==0&&full.inputMoves==1,"已有匹配满载材料优先使用，不额外从来源取液");
    }
    private static void sourceFailure(){
        for(boolean denied:new boolean[]{false,true}){
            Fixture f=new Fixture(1000);Port p=new Port(f);p.sourceMb=500;p.denySource=denied;TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,120);
            check(p.moves==0&&r.phase()==TaskRuntime.Phase.BLOCKED,"来源不足整件或权限异常零效果");
        }
    }
    private static void otherMaterialReleasesCarrier(){
        Fixture f=new Fixture(1000,false,true);Port p=new Port(f);p.put(bag(0),"lava-cell",1);p.delayedTravel=true;
        TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,300);
        check(r.phase()!=TaskRuntime.Phase.BLOCKED&&p.lavaInputMb==1000&&p.inputMb==1000&&p.sourceMoves==1&&p.moves==3,
                "先投另一种已有满载材料释放唯一空桶，再取缺失材料，不按第一种缺料提前阻断："+r.reason());
        p.outputMb=1000;tick(r,180);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==4&&"steam-cell".equals(p.read(bag(0)).item),"多材料额度各消费一次且空桶复用收产物");
    }
    private static void separateSources(){
        Fixture f=new Fixture(1000,true);Port shortPort=new Port(f);shortPort.sourceMb=500;shortPort.secondSourceMb=500;
        TaskRuntime shortRuntime=start(f,shortPort);shortRuntime.enableAutomaticLogistics();tick(shortRuntime,180);
        check(shortPort.moves==0&&shortRuntime.phase()==TaskRuntime.Phase.BLOCKED,"两个来源各500mB不能相加成一次正规1000mB容器");
        Port next=new Port(f);next.sourceMb=500;next.secondSourceMb=1000;TaskRuntime r=start(f,next);r.enableAutomaticLogistics();tick(r,180);
        check(next.sourceMoves==1&&next.inputMoves==1&&next.lastSourceX==2&&next.sourceMb==500&&next.secondSourceMb==0,"首来源不足可读取下一已配置来源，不消耗首来源零碎量");
    }
    private static void finishOutstandingMaterial(){
        Fixture f=new Fixture(1000);Port p=new Port(f);p.put(bag(1),"empty",1);TaskRuntime r=start(f,p);
        r.transferFluid(f.source,0,1000);settle(r);p.outputMb=1000;r.transferFluid(f.output,1,1000);settle(r);
        r.enableAutomaticLogistics();tick(r,140);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.sourceMoves==1&&p.inputMoves==1&&p.moves==3,"已满足产物仍须先完成已取源液卸入原INPUT，再完成任务");
        check("empty".equals(p.read(bag(0)).item)&&"steam-cell".equals(p.read(bag(1)).item),"在途材料安全收尾不归还或覆盖满载产物");
    }
    private static void travelAcrossStations(){
        Fixture f=new Fixture(1000);Port p=new Port(f);p.delayedTravel=true;TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,240);
        check(p.sourceMoves==1&&p.inputMoves==1&&r.phase()!=TaskRuntime.Phase.BLOCKED,"多站逐次到达后完成来源取液与投液，不在输出和输入间反复导航："+r.reason());
        p.outputMb=1000;tick(r,200);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==3&&p.trips>=3,"真实到达门分别核来源、投入、输出，效果均唯一");
    }
    private static void twoBatchProducts(){
        Fixture f=new Fixture(2000);Port p=new Port(f);p.put(bag(1),"empty",1);TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,150);
        check(p.inputMoves==1&&p.sourceMoves==1,"第一批只运输一份材料");p.outputMb=1000;tick(r,200);
        check(p.inputMoves==2&&p.sourceMoves==2,"第二批使用另一空容器且不覆盖第一批产物："+r.reason());
        p.outputMb=1000;tick(r,200);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==6,"两批各取投收一次");
        check("steam-cell".equals(p.read(bag(0)).item)&&"steam-cell".equals(p.read(bag(1)).item)&&"book".equals(p.read(bag(8)).item),"两个产物满桶与无关物品全部保留");
    }
    private static TaskRuntime start(Fixture f,Port p){TaskRuntime r=new TaskRuntime(p);r.startLogistics(f.plan,f.config,"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.emptyList());scan(r);return r;}
    private static void scan(TaskRuntime r){for(int i=0;i<300&&r.phase()==TaskRuntime.Phase.SCANNING;i++){r.tick();}check(r.phase()==TaskRuntime.Phase.READY,"扫描应READY："+r.reason());}
    private static void settle(TaskRuntime r){for(int i=0;i<300;i++){r.tick();if(r.phase()==TaskRuntime.Phase.READY||r.phase()==TaskRuntime.Phase.COMPLETED){return;}if(r.phase()==TaskRuntime.Phase.BLOCKED){throw new AssertionError(r.reason());}}throw new AssertionError("动作未结束："+r.reason());}
    private static void tick(TaskRuntime r,int ticks){for(int i=0;i<ticks;i++){r.tick();}}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable action,String reason){try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(reason);}
    private static final class Fixture {
        final ExecutionPlan plan;final TaskConfiguration config;
        final FluidBinding source=new FluidBinding(0,Role.SOURCE,WATER,new GenericFluidPort.Address("world",0,1,4,2,2));
        final FluidBinding input=new FluidBinding(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,3,4,2,1));
        final FluidBinding output=new FluidBinding(0,Role.OUTPUT,STEAM,new GenericFluidPort.Address("world",0,6,4,2,2));
        Fixture(long target){this(target,false);}
        Fixture(long target,boolean second){this(target,second,false);}
        Fixture(long target,boolean second,boolean lava){
            Map<String,Long> materials=new LinkedHashMap<String,Long>();materials.put(WATER,1000L);if(lava){materials.put(LAVA,1000L);}
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"contract-only",STEAM,target,1000,Collections.emptyMap(),Collections.emptyMap(),materials,Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}
            List<FluidBinding> fluids=new ArrayList<FluidBinding>(Arrays.asList(source,input,output));
            if(second){fluids.add(new FluidBinding(0,Role.SOURCE,WATER,new GenericFluidPort.Address("world",0,2,4,2,5)));}
            if(lava){fluids.add(new FluidBinding(0,Role.INPUT,LAVA,new GenericFluidPort.Address("world",0,4,4,2,1)));fluids.add(new FluidBinding(0,Role.SOURCE,LAVA,new GenericFluidPort.Address("world",0,5,4,2,2)));}
            config=new TaskConfiguration("world",1,bindings,fluids).withBackpackOutput();
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final Fixture fixture;final Map<Integer,TaskRuntime.Slot> bag=new LinkedHashMap<Integer,TaskRuntime.Slot>();
        TaskRuntimeStore.Envelope last;CompletableFuture<Void> held;boolean holdNext,unknown,inputArrived,outputArrived,sourceArrived,denySource,delayedTravel;
        int inputMb,lavaInputMb,outputMb,moves,filledInspections,sourceMoves,inputMoves,sourceMb=4000,secondSourceMb=1000,lastSourceX,currentX,destinationX=-1,trips;
        Port(Fixture f){fixture=f;for(int i=0;i<36;i++){put(bag(i),i==0?"empty":i==8?"book":null,i==0||i==8?1:0);}}
        void put(Endpoint e,String item,int count){bag.put(e.slot,new TaskRuntime.Slot(e,item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint e){TaskRuntime.Slot s=bag.get(e.slot);return new TaskRuntime.Slot(e,s.item,s.count,s.slotLimit,s.stackLimit);}
        public boolean prepareWorkspace(List<Endpoint> endpoints,String episode){
            for(Endpoint e:endpoints){if("forge-fluid-side".equals(e.adapter)){
                if(delayedTravel&&currentX!=e.x){
                    if(destinationX!=e.x){destinationX=e.x;trips++;return false;}
                    currentX=e.x;
                }
                if(e.x==1||e.x==2){sourceArrived=true;}if(e.x==3||e.x==4){inputArrived=true;}if(e.x==6){outputArrived=true;}
            }}return true;
        }
        public Future<Void> write(TaskRuntimeStore.Envelope value){last=TaskRuntimeStore.Envelope.fromData(value.toData());CompletableFuture<Void> future=new CompletableFuture<Void>();if(holdNext){holdNext=false;held=future;}else{future.complete(null);}return future;}
        void complete(){check(held!=null&&!held.isDone(),"待写Future存在");held.complete(null);held=null;}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("流体材料不能借物品搬运模拟");}
        public TaskRuntime.FluidCarrierSelection inspectFilledFluidCarrierAmount(Endpoint source,String identity,int maximum,String episode){
            check(inputArrived,"到输入站后才查满载容器");filledInspections++;TaskRuntime.Slot s=read(source);
            if(s.count!=1||maximum<1000){return null;}
            String wanted=WATER.equals(identity)?"water-cell":LAVA.equals(identity)?"lava-cell":null;
            if(wanted==null||!wanted.equals(s.item)){return null;}
            return new TaskRuntime.FluidCarrierSelection(stack(wanted,1),1000);
        }
        public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(Endpoint source,String identity,int maximum,String episode){
            check(WATER.equals(identity)?sourceArrived:outputArrived,"到对应取液站后才查空容器");TaskRuntime.Slot s=read(source);
            if((!STEAM.equals(identity)&&!WATER.equals(identity))||s.count!=1||!"empty".equals(s.item)||maximum<1000){return null;}
            return new TaskRuntime.FluidCarrierSelection(stack("empty",1),1000);
        }
        public GenericFluidPort.Observation readFluid(FluidBinding binding,String episode)throws Exception {
            boolean input=binding.role==Role.INPUT,source=binding.role==Role.SOURCE;check((source?sourceArrived:input?inputArrived:outputArrived)&&(!delayedTravel||currentX==binding.address.x),"到对应流体站后才读罐");if(source&&denySource){throw new IllegalStateException("denied source");}
            int amount=source?(binding.address.x==2?secondSourceMb:sourceMb):input?inputMb:outputMb;String name=input||source?"water":"steam";
            java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);tank.setAccessible(true);
            java.lang.reflect.Constructor<GenericFluidPort.Observation> constructor=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class);constructor.setAccessible(true);
            return constructor.newInstance(binding.address,Collections.singletonList(tank.newInstance(amount==0?null:name,amount==0?null:"null",amount,4000)));
        }
        public GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,FluidBinding binding,GenericFluidTransfer.Direction direction,int slot,int mb,List<Integer> reserved){
            boolean feed=binding.role==Role.INPUT,source=binding.role==Role.SOURCE;
            check((source?sourceArrived:feed?inputArrived:outputArrived)&&(!delayedTravel||currentX==binding.address.x),"到对应机器才prepare");
            check(direction==(feed?GenericFluidTransfer.Direction.CARRIER_TO_TANK:GenericFluidTransfer.Direction.TANK_TO_CARRIER),"满载投入与产物收取方向独立");
            check((feed?(LAVA.equals(binding.fluidIdentity)?"lava-cell":"water-cell"):"empty").equals(read(bag(slot)).item)&&read(bag(slot)).count==1&&reserved.get(slot)==0,"使用当前非private整件正规容器");
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId",task,"snapshotId",snapshot,"actionId",action,"episode",episode,"generation",generation,"bindingRevision",revision,"sequence",sequence,"node",0,"address",binding.address.toData(),"direction",direction.name(),"carrierSlot",slot,"fluidIdentity",binding.fluidIdentity,"amountMb",mb,"backpackBefore",bagData(),"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(source?Role.SOURCE:feed?Role.INPUT:Role.OUTPUT,binding.address.x)),"carrierAfter",stack(feed?"empty":source?"water-cell":"steam-cell",1).toData()));
        }
        public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope)throws Exception {
            check(last.pendingFluid!=null&&last.pendingFluid.toData().equals(request.toData())&&(held==null||held.isDone()),"同一pending已持久完成后才有注液效果");scope.requireDurablePending(request.toData());
            boolean feed=request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK,source=request.address.x==1||request.address.x==2;moves++;if(source){sourceMoves++;lastSourceX=request.address.x;}if(feed){inputMoves++;}int actual=unknown?500:request.amountMb;
            if(source){if(request.address.x==2){secondSourceMb-=actual;}else{sourceMb-=actual;}}else if(feed){if(LAVA.equals(request.fluidIdentity)){lavaInputMb+=actual;}else{inputMb+=actual;}}else{outputMb-=actual;}if(!unknown){put(bag(request.carrierSlot),feed?"empty":source?"water-cell":"steam-cell",1);}
            return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1,"request",request.toData(),"status",unknown?"UNKNOWN":"CONFIRMED","actualMb",actual,"reason",unknown?"partial":"","backpackAfter",bagData(),"tanksAfter",Collections.singletonList(tank(source?Role.SOURCE:feed?Role.INPUT:Role.OUTPUT,request.address.x))));
        }
        private List<Object> bagData(){List<Object> values=new ArrayList<Object>();for(int i=0;i<36;i++){TaskRuntime.Slot s=read(bag(i));values.add(stack(s.item,s.count).toData());}return values;}
        private Map<String,Object> tank(Role role,int sourceX){boolean feed=role!=Role.OUTPUT;int amount=role==Role.SOURCE?(sourceX==2?secondSourceMb:sourceMb):feed?(sourceX==4?lavaInputMb:inputMb):outputMb;String identity=feed?(sourceX==4?LAVA:WATER):STEAM;return data("registryName",amount==0?null:feed?(sourceX==4?"lava":"water"):"steam","nbt",amount==0?null:"null","identity",amount==0?null:identity,"amountMb",amount,"capacityMb",4000);}
    }
}
