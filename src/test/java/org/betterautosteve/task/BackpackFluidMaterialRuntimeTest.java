package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.inventory.ReadBudgetExceededException;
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

/** 背包预装流体材料的协调协议；假端口不证明实机加工或正规容器资格。 */
public final class BackpackFluidMaterialRuntimeTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private BackpackFluidMaterialRuntimeTest() { }
    public static void main(String[] args)throws Exception {
        durableFeedAndReuse();
        unknownAndRecovery();
        automaticFeedOnce();
        feedReleasesOutputCarrier();
        rejectUnavailableMaterials();
        prepareReadBudgetRecovery();
        System.out.println("BackpackFluidMaterialRuntimeTest: "+checks+" checks passed");
    }
    private static void durableFeedAndReuse(){
        Fixture f=new Fixture(true,1000);Port p=new Port(f);TaskRuntime r=start(f,p);
        p.holdNext=true;r.transferFluid(f.input,0,1000);
        check(r.phase()==TaskRuntime.Phase.WRITE_PENDING&&p.last.pendingFluid!=null&&p.moves==0,"预装满容器投入也须先保存pending");
        check(number(p.last.session,"schemaVersion")==11&&number(p.last.toData(),"runtimeSchema")==14,"预装材料有专用会话与联合运行版本");
        tick(r,12);check(p.moves==0&&p.inputMb==0&&"water-cell".equals(p.read(bag(0)).item),"文件Future未完成不注液或清空容器");
        Map<String,Object> old=new LinkedHashMap<String,Object>(p.last.toData());old.put("runtimeSchema",13L);
        reject(()->TaskRuntimeStore.Envelope.fromData(old),"材料运行记录不能降级为旧收货格式");
        Map<String,Object> oldSession=new LinkedHashMap<String,Object>(p.last.session);oldSession.put("schemaVersion",10L);
        reject(()->TaskSession.restore(oldSession,"world"),"材料会话不能借旧schema10解释");
        p.complete();settle(r);
        check(p.moves==1&&p.inputMb==1000&&"empty".equals(p.read(bag(0)).item),"整件材料注入机器后原槽返还空容器");
        check(p.last.receipts.isEmpty()&&p.last.fluidReceipts.size()==1&&p.last.pendingFluid==null,"不伪造物品投料或旧取液回执");
        TaskRuntime recovered=new TaskRuntime(p);recovered.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","recovered",ExecutionPlan.Mode.ONE_RECIPE);scan(recovered);
        check(p.moves==1,"确认投入恢复不能重复注液");
        p.outputMb=1000;recovered.transferFluid(f.output,0,1000);settle(recovered);
        check(p.moves==2&&"steam-cell".equals(p.read(bag(0)).item)&&p.outputMb==0,"投入后空容器可在原槽复用于接取另一种流体产物");
        recovered.finishBatch();settle(recovered);
        check(recovered.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==2&&"empty".equals(p.read(bag(1)).item),"满产物留背包、无关空桶保留，无回存要求");
    }
    private static void prepareReadBudgetRecovery(){
        Fixture f=new Fixture(true,1000);Port cold=new Port(f);TaskRuntime r=start(f,cold);
        cold.prepareFailures=1;r.enableAutomaticLogistics();
        for(int i=0;i<100&&cold.prepareReads==0;i++){r.tick();}
        check(cold.prepareReads==1&&cold.moves==0&&cold.last.pendingFluid==null&&r.phase()==TaskRuntime.Phase.READY,
                "纯准备超时当刻不重读、不产生pending或实物效果");
        tick(r,100);check(cold.prepareReads==2&&cold.moves==1&&cold.inputMb==1000,"下一时刻完整重决策后只注入一次");
        Port exhausted=new Port(f);TaskRuntime stopped=start(f,exhausted);exhausted.prepareFailures=10;stopped.enableAutomaticLogistics();tick(stopped,120);
        check(stopped.phase()==TaskRuntime.Phase.BLOCKED&&exhausted.prepareReads==4&&exhausted.moves==0&&exhausted.last.pendingFluid==null,
                "流体纯准备最多三次重读，耗尽不写pending");
        tick(stopped,60);check(exhausted.prepareReads==4,"耗尽之后不继续准备轮询");
        Port paused=new Port(f);TaskRuntime suspended=start(f,paused);paused.prepareFailures=1;suspended.enableAutomaticLogistics();
        for(int i=0;i<100&&paused.prepareReads==0;i++){suspended.tick();}suspended.pause();tick(suspended,60);
        check(paused.prepareReads==1&&paused.moves==0,"暂停取消流体准备重读");
        Port manual=new Port(f);TaskRuntime explicit=start(f,manual);manual.prepareFailures=1;explicit.transferFluid(f.input,0,1000);tick(explicit,60);
        check(explicit.phase()==TaskRuntime.Phase.BLOCKED&&manual.prepareReads==1,"非自动物流不得扩大为隐式重试");
        Port effect=new Port(f);TaskRuntime uncertain=start(f,effect);effect.effectBudgetFailure=true;uncertain.enableAutomaticLogistics();tick(uncertain,120);
        check(uncertain.phase()==TaskRuntime.Phase.BLOCKED&&effect.moves==1&&effect.last.pendingFluid!=null,
                "实际注液后同类型超时保留pending并阻断，不能当纯读取重试");
        tick(uncertain,100);check(effect.moves==1&&effect.prepareReads==1,"未知实际效果不重放prepare或注液");
    }
    private static void unknownAndRecovery(){
        Fixture f=new Fixture(true,1000);Port p=new Port(f);TaskRuntime r=start(f,p);p.unknown=true;
        r.transferFluid(f.input,0,1000);tick(r,30);
        check(p.moves==1&&p.inputMb==500&&p.last.pendingFluid!=null&&p.last.pendingFluidResult!=null,"未知部分注液保留原满容器、pending及实际量证据");
        tick(r,60);check(p.moves==1,"未知部分注液不能自动补投");
        TaskRuntime restored=new TaskRuntime(p);restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","restored",ExecutionPlan.Mode.ONE_RECIPE);tick(restored,50);
        check(restored.phase()==TaskRuntime.Phase.BLOCKED&&p.moves==1,"未知投入跨进程恢复保持阻断且不重发");
    }
    private static void automaticFeedOnce(){
        Fixture f=new Fixture(true,1000);Port p=new Port(f);TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,100);
        check(p.moves==1&&p.inputMb==1000&&"empty".equals(p.read(bag(0)).item),"自动从预装材料整件注入且保留空容器");
        tick(r,80);check(p.moves==1&&r.phase()!=TaskRuntime.Phase.BLOCKED,"投入额度已满足时只等产物，输入槽状态不能触发重复投入："+r.phase()+"/"+p.moves+"/"+r.reason());
        check(p.filledInspections>0&&p.inputArrived,"到输入机器之后才检查满载容器");
        p.outputMb=1000;tick(r,160);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==2&&p.inputMb==1000,"真实协议产物出现才收取，无额外注液");
        check("steam-cell".equals(p.read(bag(0)).item)&&"book".equals(p.read(bag(8)).item),"自动收货复用空桶且无关物品不变");
    }
    private static void rejectUnavailableMaterials(){
        Fixture f=new Fixture(true,1000);Port missing=new Port(f);missing.put(bag(0),"lava-cell",1);
        TaskRuntime r=start(f,missing);r.enableAutomaticLogistics();tick(r,100);
        check(missing.moves==0&&r.phase()==TaskRuntime.Phase.BLOCKED,"无匹配预装流体不能消耗其它流体容器");
        Fixture small=new Fixture(true,500);Port tooLarge=new Port(small);TaskRuntime shortRuntime=start(small,tooLarge);shortRuntime.enableAutomaticLogistics();tick(shortRuntime,100);
        check(tooLarge.moves==0&&shortRuntime.phase()==TaskRuntime.Phase.BLOCKED,"整件1000mB超出投入500mB额度不能裁成半桶");
        Fixture privateFixture=new Fixture(false,1000);Port privatePort=new Port(privateFixture);TaskRuntime privateRuntime=start(privateFixture,privatePort);privateRuntime.enableAutomaticLogistics();tick(privateRuntime,100);
        check(privatePort.moves==0&&privateRuntime.phase()==TaskRuntime.Phase.BLOCKED&&"water-cell".equals(privatePort.read(bag(0)).item),"未显式开放初始物品的private满桶不能投入");
    }
    private static void feedReleasesOutputCarrier(){
        Fixture f=new Fixture(true,1000);Port p=new Port(f);p.put(bag(1),null,0);p.outputMb=1000;
        TaskRuntime r=start(f,p);r.enableAutomaticLogistics();tick(r,200);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==2&&p.inputMb==1000&&p.outputMb==0,
                "已有产物但无空桶时先整件投料释放空容器，再收产物，不因收货优先死锁");
        check("steam-cell".equals(p.read(bag(0)).item),"释放的原空容器在同槽承载产物");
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
        final FluidBinding input=new FluidBinding(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,3,4,2,1));
        final FluidBinding output=new FluidBinding(0,Role.OUTPUT,STEAM,new GenericFluidPort.Address("world",0,6,4,2,2));
        Fixture(boolean useBackpack,long material){
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"contract-only",STEAM,1000,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,material),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}
            TaskConfiguration base=new TaskConfiguration("world",1,bindings,Arrays.asList(input,output));config=useBackpack?base.withBackpackOutput():base;
        }
    }
    private static final class Port implements TaskRuntime.Ports {
        final Fixture fixture;final Map<Integer,TaskRuntime.Slot> bag=new LinkedHashMap<Integer,TaskRuntime.Slot>();
        TaskRuntimeStore.Envelope last;CompletableFuture<Void> held;boolean holdNext,unknown,inputArrived,outputArrived;
        int inputMb,outputMb,moves,filledInspections;
        int prepareFailures,prepareReads;boolean effectBudgetFailure;long lastPrepareSequence=-1;String lastPrepareEpisode;
        Port(Fixture f){fixture=f;for(int i=0;i<36;i++){put(bag(i),i==0?"water-cell":i==1?"empty":i==8?"book":null,i==0||i==1||i==8?1:0);}}
        void put(Endpoint e,String item,int count){bag.put(e.slot,new TaskRuntime.Slot(e,item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint e){TaskRuntime.Slot s=bag.get(e.slot);return new TaskRuntime.Slot(e,s.item,s.count,s.slotLimit,s.stackLimit);}
        public boolean prepareWorkspace(List<Endpoint> endpoints,String episode){for(Endpoint e:endpoints){if("forge-fluid-side".equals(e.adapter)){if(e.x==3){inputArrived=true;}if(e.x==6){outputArrived=true;}}}return true;}
        public Future<Void> write(TaskRuntimeStore.Envelope value){last=TaskRuntimeStore.Envelope.fromData(value.toData());CompletableFuture<Void> future=new CompletableFuture<Void>();if(holdNext){holdNext=false;held=future;}else{future.complete(null);}return future;}
        void complete(){check(held!=null&&!held.isDone(),"待写Future存在");held.complete(null);held=null;}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("流体材料不能借物品搬运模拟");}
        public TaskRuntime.FluidCarrierSelection inspectFilledFluidCarrierAmount(Endpoint source,String identity,int maximum,String episode){
            check(inputArrived,"到输入站后才查满载容器");filledInspections++;TaskRuntime.Slot s=read(source);
            if(!WATER.equals(identity)||s.count!=1||!"water-cell".equals(s.item)||maximum<1000){return null;}
            return new TaskRuntime.FluidCarrierSelection(stack("water-cell",1),1000);
        }
        public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(Endpoint source,String identity,int maximum,String episode){
            check(outputArrived,"到输出站后才查空容器");TaskRuntime.Slot s=read(source);
            if(!STEAM.equals(identity)||s.count!=1||!"empty".equals(s.item)||maximum<1000){return null;}
            return new TaskRuntime.FluidCarrierSelection(stack("empty",1),1000);
        }
        public GenericFluidPort.Observation readFluid(FluidBinding binding,String episode)throws Exception {
            boolean input=binding.role==Role.INPUT;check(input?inputArrived:outputArrived,"到对应流体站后才读罐");
            int amount=input?inputMb:outputMb;String name=input?"water":"steam";
            java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);tank.setAccessible(true);
            java.lang.reflect.Constructor<GenericFluidPort.Observation> constructor=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class);constructor.setAccessible(true);
            return constructor.newInstance(binding.address,Collections.singletonList(tank.newInstance(amount==0?null:name,amount==0?null:"null",amount,4000)));
        }
        public GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,FluidBinding binding,GenericFluidTransfer.Direction direction,int slot,int mb,List<Integer> reserved)throws Exception {
            prepareReads++;check(!episode.equals(lastPrepareEpisode)||lastPrepareSequence!=sequence,"同一运行时刻最多一次prepare读取");
            lastPrepareEpisode=episode;lastPrepareSequence=sequence;
            if(prepareFailures-->0){throw new ReadBudgetExceededException("流体读取预算超限");}
            boolean feed=binding.role==Role.INPUT;
            check(feed?inputArrived:outputArrived,"到对应机器才prepare");
            check(direction==(feed?GenericFluidTransfer.Direction.CARRIER_TO_TANK:GenericFluidTransfer.Direction.TANK_TO_CARRIER),"满载投入与产物收取方向独立");
            check((feed?"water-cell":"empty").equals(read(bag(slot)).item)&&read(bag(slot)).count==1&&reserved.get(slot)==0,"使用当前非private整件正规容器");
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId",task,"snapshotId",snapshot,"actionId",action,"episode",episode,"generation",generation,"bindingRevision",revision,"sequence",sequence,"node",0,"address",binding.address.toData(),"direction",direction.name(),"carrierSlot",slot,"fluidIdentity",binding.fluidIdentity,"amountMb",mb,"backpackBefore",bagData(),"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(feed,inputMb,outputMb)),"carrierAfter",stack(feed?"empty":"steam-cell",1).toData()));
        }
        public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope)throws Exception {
            check(last.pendingFluid!=null&&last.pendingFluid.toData().equals(request.toData())&&(held==null||held.isDone()),"同一pending已持久完成后才有注液效果");scope.requireDurablePending(request.toData());
            boolean feed=request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK;moves++;int actual=unknown?500:request.amountMb;
            if(feed){inputMb+=actual;}else{outputMb-=actual;}if(!unknown){put(bag(request.carrierSlot),feed?"empty":"steam-cell",1);}
            if(effectBudgetFailure){throw new ReadBudgetExceededException("真实填排之后发生超时");}
            return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1,"request",request.toData(),"status",unknown?"UNKNOWN":"CONFIRMED","actualMb",actual,"reason",unknown?"partial":"","backpackAfter",bagData(),"tanksAfter",Collections.singletonList(tank(feed,inputMb,outputMb))));
        }
        private List<Object> bagData(){List<Object> values=new ArrayList<Object>();for(int i=0;i<36;i++){TaskRuntime.Slot s=read(bag(i));values.add(stack(s.item,s.count).toData());}return values;}
        private Map<String,Object> tank(boolean feed,int input,int output){int amount=feed?input:output;String identity=feed?WATER:STEAM;return data("registryName",amount==0?null:feed?"water":"steam","nbt",amount==0?null:"null","identity",amount==0?null:identity,"amountMb",amount,"capacityMb",4000);}
    }
}
