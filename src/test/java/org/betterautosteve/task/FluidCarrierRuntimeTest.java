package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.FluidBinding;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.data;

/** 唯一Runtime的载体物流协议测试；假端口不背书真实Forge填排、世界加工或原生权限回调。 */
public final class FluidCarrierRuntimeTest {
    private static final String FLUID="5:water:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private FluidCarrierRuntimeTest() { }
    public static void main(String[] arguments)throws Exception {
        displacedDuringFluidWrite();
        fluidOnlyLifecycle();
        finishInFlightFluidAfterSatisfiedOutput();
        completeLifecycle();
        explicitFutureBarrier();
        restoreBorrowedCarrier();
        rejectAcquisitionBeforeMoving();
        rejectOrdinaryCarrierUse();
        rejectFilledReturnAndOutstandingFinish();
        rejectChangedReturn();
        rejectUnrelatedFluidPreparation();
        sameIdentityCarrierShortage();
        unknownAndWriteFailureNeverRetry();
        System.out.println("FluidCarrierRuntimeTest: "+checks+" checks passed");
    }
    private static void displacedDuringFluidWrite() throws Exception {
        Fixture f = new Fixture(null);
        class MovingPort extends Port {
            boolean pushed;
            int station;
            MovingPort(Fixture fixture) { super(fixture); }
            @Override public boolean prepareWorkspace(List<Endpoint> endpoints,String episode) {
                for (Endpoint endpoint : endpoints) {
                    if ("forge-fluid-side".equals(endpoint.adapter)) { station = endpoint.x; return !pushed; }
                }
                return true;
            }
        }
        MovingPort p = new MovingPort(f); TaskRuntime r = start(f,p); acquire(r,p,f);
        for (FluidBinding binding : Arrays.asList(f.fluidSource,f.fluidInput)) {
            int moved = p.fluidMoves;
            r.transferFluid(binding,2,1000);
            TaskRuntimeStore.Envelope pending = p.last;
            p.station = -1; p.pushed = true; advance(r,40);
            check(r.phase() == TaskRuntime.Phase.WRITE_PENDING && p.station == binding.address.x
                    && p.last == pending && p.fluidMoves == moved, "超距不派发、不换流体站点或意图");
            p.pushed = false; r.tick();
            TaskRuntimeStore.Envelope confirmed = p.last;
            p.station = -1; p.pushed = true; advance(r,40);
            check(r.phase() == TaskRuntime.Phase.APPROACHING && p.station == binding.address.x
                    && p.last == confirmed && p.fluidMoves == moved + 1, "流体已确认，超距只等待原站回读");
            p.pushed = false; settle(r);
        }
        check(p.fluidMoves == 2 && p.sourceMb == 1000 && p.targetMb == 1000, "恢复后只抽液、注液各一次");
        privateUntouched(p);
    }
    private static void fluidOnlyLifecycle()throws Exception {
        Fixture f=new Fixture(null);Port p=new Port(f);TaskRuntime r=start(f,p);acquire(r,p,f);
        r.transferFluid(f.fluidSource,2,1000);settle(r);r.transferFluid(f.fluidInput,2,1000);settle(r);
        r.returnFluidCarrier(2);settle(r);p.put(f.output,"product",1);
        move(r,p,TaskSession.Kind.COLLECT,"product",f.output,bag(2));move(r,p,TaskSession.Kind.DEPOSIT,"product",bag(2),f.deposit);
        r.finishBatch();settle(r);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.last.restore("world").plan.steps.get(0).node.inputsPerRun.isEmpty(),"纯流体路线不伪造物品输入槽或空桶材料");
        privateUntouched(p);
    }

    private static void finishInFlightFluidAfterSatisfiedOutput()throws Exception {
        Fixture f=new Fixture();Port p=new Port(f);TaskRuntime r=start(f,p);acquire(r,p,f);
        r.transferFluid(f.fluidSource,2,1000);settle(r);
        p.put(f.output,"product",1);move(r,p,TaskSession.Kind.COLLECT,"product",f.output,bag(3));
        move(r,p,TaskSession.Kind.DEPOSIT,"product",bag(3),f.deposit);
        check(p.last.restore("world").remainingOutput()==0&&"filled".equals(p.read(bag(2)).item),"匹配旧产物已满足，但本任务已取流体仍由满载体承载");
        r.transferFluid(f.fluidInput,2,1000);settle(r);
        check(p.fluidMoves==2&&p.sourceMb==1000&&p.targetMb==1000&&"empty".equals(p.read(bag(2)).item),"只允许已在途满载体完成原配置卸液，不因目标满足遗弃载体");
        r.returnFluidCarrier(2);settle(r);r.finishBatch();settle(r);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.count(f.empty)==2,"在途流体安全收尾、原空载体归还后完成");
        privateUntouched(p);
    }

    private static void completeLifecycle()throws Exception {
        Fixture f=new Fixture();Port p=new Port(f);TaskRuntime r=start(f,p);
        acquire(r,p,f);
        check(p.count(f.empty)==1&&p.count(bag(2))==1,"载体只从共享来源借一件，原私人空桶不动");
        check(p.last.restore("world").ownedCarriers().equals(Collections.singletonMap(2,"empty")),"正式Store重放持有的专槽载体");
        move(r,p,TaskSession.Kind.TAKE,"dust",f.dust,bag(3));
        move(r,p,TaskSession.Kind.FEED,"dust",bag(3),f.input);
        r.transferFluid(f.fluidSource,2,1000);settle(r);
        check(p.count(bag(2))==1&&"filled".equals(p.read(bag(2)).item)&&p.sourceMb==1000,"联合取液真实协议后只变本任务载体槽");
        check(p.last.pendingFluid==null&&p.last.fluidReceipts.size()==1,"取液确认与物品前缀同一WAL");
        r.transferFluid(f.fluidInput,2,1000);settle(r);
        check("empty".equals(p.read(bag(2)).item)&&p.targetMb==1000,"联合投液后原空载体回同槽");
        r.returnFluidCarrier(2);settle(r);
        check(p.count(f.empty)==2&&p.count(bag(2))==0,"空载体归还原来源槽，不混成品去向");
        check(p.last.restore("world").ownedCarriers().isEmpty(),"已确认归还清本任务载体所有权");
        p.put(f.output,"product",1);
        move(r,p,TaskSession.Kind.COLLECT,"product",f.output,bag(2));
        move(r,p,TaskSession.Kind.DEPOSIT,"product",bag(2),f.deposit);
        r.finishBatch();settle(r);
        check(r.phase()==TaskRuntime.Phase.COMPLETED,"载体归还、原目标产物存放后当前任务完成");
        check(p.last.receipts.size()==6&&p.last.fluidReceipts.size()==2&&p.last.pendingIntent==null&&p.last.pendingFluid==null,"六物品双端回执和两联合回执，无额外预测回执");
        TaskSession session=p.last.restore("world");
        check(session.plan.steps.get(0).node.inputsPerRun.equals(Collections.singletonMap("dust",1L))
                &&session.plan.steps.get(0).node.returnsPerRun.isEmpty(),"空桶未塞进NEI材料或返还向量");
        check(((Number)p.last.toData().get("runtimeSchema")).intValue()==8,"载体使用独立Runtime8严格版本");
        check(TaskRuntimeStore.Envelope.fromData(p.last.toData()).toData().equals(p.last.toData()),"完整载体链严格Store往返");
        privateUntouched(p);check(p.fluidMoves==2&&p.moves==6,"原唯一路径效果数量不重复");
    }

    private static void explicitFutureBarrier()throws Exception {
        Fixture f=new Fixture();Port p=new Port(f);TaskRuntime r=start(f,p);p.holdNext=true;
        r.acquireFluidCarrier(f.empty,2,FLUID,1000);
        check(r.phase()==TaskRuntime.Phase.WRITE_PENDING&&p.last!=null&&p.moves==0,"载体效果之前先写同一pending");
        advance(r,8);check(p.moves==0&&p.count(f.empty)==2,"Future未成功时不派发载体效果");
        p.completeWrite();settle(r);check(p.moves==1&&p.count(f.empty)==1,"同一Future成功后仅执行一次");
        p.holdNext=true;r.returnFluidCarrier(2);advance(r,8);
        check(p.moves==1&&p.count(bag(2))==1,"归还也等待持久pending Future");
        p.completeWrite();settle(r);check(p.moves==2&&p.count(f.empty)==2,"归还Future成功只执行一次");
        privateUntouched(p);
    }

    private static void restoreBorrowedCarrier()throws Exception {
        Fixture f=new Fixture();Port p=new Port(f);TaskRuntime r=start(f,p);acquire(r,p,f);
        int before=p.moves;TaskRuntime restored=new TaskRuntime(p);
        restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","restored",ExecutionPlan.Mode.ONE_RECIPE);scan(restored);
        check(p.moves==before&&p.last.restore("world").ownedCarriers().containsKey(2),"重启保留已借空载体，不自动补借");
        restored.returnFluidCarrier(2);settle(restored);
        check(p.count(f.empty)==2&&p.count(bag(2))==0&&p.moves==before+1,"恢复后可沿原完整来源归还");
        privateUntouched(p);
    }

    private static void rejectAcquisitionBeforeMoving()throws Exception {
        for(int mode=0;mode<7;mode++) {
            Fixture f=new Fixture();Port p=new Port(f);
            if(mode==2){p.badPair=true;}
            if(mode==3){for(int i=2;i<36;i++){p.put(bag(i),"private-fill",64);}}
            if(mode==4){p.put(f.dust,null,0);}
            if(mode==5){for(int i=3;i<36;i++){p.put(bag(i),"private-fill",64);}}
            if(mode==6){p.put(f.input,"dust",64);}
            TaskRuntime r=start(f,p);int slot=mode==0?1:mode==1?0:2;
            rejectOrBlock(()->r.acquireFluidCarrier(f.empty,slot,FLUID,1000),r);
            advance(r,10);check(p.moves==0&&p.count(f.empty)==2&&p.last==null,"取载体首效果前拒private/非空/错pair/满包/缺料/产物峰值/输入满："+mode);
            privateUntouched(p);
        }
    }

    private static void rejectOrdinaryCarrierUse()throws Exception {
        Fixture f=new Fixture();Port p=new Port(f);TaskRuntime r=start(f,p);acquire(r,p,f);int before=p.moves;
        rejectOrBlock(()->r.transfer(TaskSession.Kind.DEPOSIT,"empty",1,bag(2),f.deposit),r);advance(r,10);
        check(p.moves==before&&p.count(bag(2))==1,"普通DEPOSIT不能耗任务owned载体");
        privateUntouched(p);
        Fixture same=new Fixture("empty");Port shared=new Port(same);TaskRuntime active=start(same,shared);acquire(active,shared,same);
        move(active,shared,TaskSession.Kind.TAKE,"empty",same.dust,bag(1));before=shared.moves;
        rejectOrBlock(()->active.transfer(TaskSession.Kind.FEED,"empty",1,bag(2),same.input),active);advance(active,10);
        check(shared.moves==before&&shared.count(bag(2))==1&&shared.count(bag(1))==2,"即使载体与合法已取材料同identity，普通FEED仍不能偷用owned槽");
    }

    private static void rejectFilledReturnAndOutstandingFinish()throws Exception {
        Fixture filled=new Fixture();Port fullPort=new Port(filled);TaskRuntime full=start(filled,fullPort);acquire(full,fullPort,filled);
        full.transferFluid(filled.fluidSource,2,1000);settle(full);int moves=fullPort.moves;
        rejectOrBlock(()->full.returnFluidCarrier(2),full);advance(full,10);
        check(fullPort.moves==moves&&"filled".equals(fullPort.read(bag(2)).item),"满载不能以原空载体名义归还");
        for(boolean takeFluid:new boolean[]{false,true}) {
            Fixture f=new Fixture();Port p=new Port(f);TaskRuntime r=start(f,p);acquire(r,p,f);
            if(takeFluid){r.transferFluid(f.fluidSource,2,1000);settle(r);}
            p.put(f.output,"product",1);move(r,p,TaskSession.Kind.COLLECT,"product",f.output,bag(3));
            move(r,p,TaskSession.Kind.DEPOSIT,"product",bag(3),f.deposit);
            rejectOrBlock(()->r.finishBatch(),r);advance(r,10);
            check(r.phase()!=TaskRuntime.Phase.COMPLETED&&p.count(bag(2))==1,"原目标已存放仍不能遗失未归还的空/满载体完成："+takeFluid);
            privateUntouched(p);
        }
    }

    private static void rejectChangedReturn()throws Exception {
        for(int mode=0;mode<2;mode++) {
            Fixture f=new Fixture();Port p=new Port(f);TaskRuntime r=start(f,p);acquire(r,p,f);
            p.put(f.empty,mode==0?"wrong-item":"empty",mode==0?1:64);int before=p.moves;
            rejectOrBlock(()->r.returnFluidCarrier(2),r);advance(r,10);
            check(p.moves==before&&p.count(bag(2))==1,"原归还源身份/容量变化阻断，不丢或换去向："+mode);
            privateUntouched(p);
        }
    }

    private static void rejectUnrelatedFluidPreparation()throws Exception {
        for(int mutation=1;mutation<=5;mutation++) {
            Fixture f=new Fixture();Port p=new Port(f);TaskRuntime r=start(f,p);acquire(r,p,f);
            p.requestMutation=mutation;int records=p.last.receipts.size();
            rejectOrBlock(()->r.transferFluid(f.fluidSource,2,1000),r);advance(r,10);
            check(p.fluidMoves==0&&p.sourceMb==2000&&"empty".equals(p.read(bag(2)).item),"错误task/episode/generation/完整bag/private准备不派流体效果："+mutation);
            check(p.last.receipts.size()==records&&p.last.pendingFluid==null,"错误准备结果不创建新联合pending或覆盖既有载体前缀");
            privateUntouched(p);
        }
    }

    private static void sameIdentityCarrierShortage()throws Exception {
        Fixture f=new Fixture("empty");Port p=new Port(f);p.put(f.dust,null,0);p.put(f.empty,"empty",1);
        TaskRuntime r=start(f,p);rejectOrBlock(()->r.acquireFluidCarrier(f.empty,2,FLUID,1000),r);advance(r,10);
        check(p.moves==0&&p.last==null&&p.count(f.empty)==1,"共享来源同identity唯一空桶不足同时充当NEI材料与载体，首借前停止");
        privateUntouched(p);
        Fixture enough=new Fixture("empty");Port available=new Port(enough);available.put(enough.empty,"empty",1);
        TaskRuntime allowed=start(enough,available);acquire(allowed,available,enough);
        check(available.count(enough.empty)==0&&available.count(enough.dust)==1,"独立另一共享源剩一件同identity材料时准许单件载体借用");
        privateUntouched(available);
    }

    private static void unknownAndWriteFailureNeverRetry()throws Exception {
        for(int mode=0;mode<2;mode++) {
            Fixture f=new Fixture();Port p=new Port(f);TaskRuntime r=start(f,p);
            p.failEffect=mode==0;p.failWrite=mode==1;
            r.acquireFluidCarrier(f.empty,2,FLUID,1000);advance(r,10);
            check(r.phase()==TaskRuntime.Phase.BLOCKED&&p.last!=null&&p.last.pendingIntent!=null,"效果异常/文件失败保留载体pending："+mode);
            check(p.moves==(mode==0?1:0),"写失败零效果；效果未知仅已尝试一次："+mode);
            int before=p.moves;TaskRuntime restored=new TaskRuntime(p);
            restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","unknown",ExecutionPlan.Mode.ONE_RECIPE);advance(restored,15);
            check(restored.phase()==TaskRuntime.Phase.BLOCKED&&p.moves==before,"未知或未落盘动作恢复不重发："+mode);
            privateUntouched(p);
        }
    }

    private static void acquire(TaskRuntime r,Port p,Fixture f)throws Exception {
        r.acquireFluidCarrier(f.empty,2,FLUID,1000);settle(r);
        check(p.moves==1&&p.last!=null,"正式acquire沿唯一Runtime建立可确认的载体搬运");
    }
    private static void move(TaskRuntime r,Port p,TaskSession.Kind kind,String item,Endpoint from,Endpoint to)throws Exception {
        int before=p.moves;r.transfer(kind,item,1,from,to);settle(r);check(p.moves==before+1,"显式"+kind+"只有一次已确认效果");
    }
    private static void rejectOrBlock(Throwing operation,TaskRuntime r)throws Exception {
        try{operation.run();check(r.phase()==TaskRuntime.Phase.BLOCKED,"非法载体动作必须拒绝或停止");}
        catch(IllegalArgumentException|IllegalStateException expected){checks++;}
    }
    private interface Throwing {void run()throws Exception;}
    static TaskRuntime start(Fixture f,Port p) {
        TaskRuntime r=new TaskRuntime(p);r.startLogistics(f.plan,f.config,"carrier-task","episode",ExecutionPlan.Mode.ONE_RECIPE,f.inputConfiguration==null?Collections.<MachineInputConfiguration>emptyList():Collections.singletonList(f.inputConfiguration));scan(r);return r;
    }
    private static void scan(TaskRuntime r) {for(int i=0;i<300&&r.phase()==TaskRuntime.Phase.SCANNING;i++){r.tick();}check(r.phase()==TaskRuntime.Phase.READY,"完整扫描应到READY："+r.reason());}
    private static void settle(TaskRuntime r) {for(int i=0;i<300;i++){r.tick();if(r.phase()==TaskRuntime.Phase.READY||r.phase()==TaskRuntime.Phase.COMPLETED){return;}if(r.phase()==TaskRuntime.Phase.BLOCKED){throw new AssertionError("动作停止："+r.reason());}}throw new AssertionError("有界动作未结束："+r.reason());}
    private static void advance(TaskRuntime r,int ticks){for(int i=0;i<ticks;i++){r.tick();}}
    private static void privateUntouched(Port p){check(p.count(bag(0))==1&&"private-book".equals(p.read(bag(0)).item)&&p.count(bag(1))==1&&"empty".equals(p.read(bag(1)).item),"原书与玩家原空桶全部private保持");}
    private static Endpoint endpoint(int x,int slot,int side){return Endpoint.inventory("world",0,x,4,1,3,slot,side);}
    static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static Stack stack(String item,int count){return new Stack(item,count,64,64);}
    private static void check(boolean condition,String reason){checks++;if(!condition){throw new AssertionError(reason);}}

    static final class Fixture {
        final Endpoint dust=endpoint(1,0,1),empty=endpoint(1,1,1),input=endpoint(2,0,1),output=endpoint(2,1,0),deposit=endpoint(3,0,0);
        final GenericFluidPort.Address sourceAddress=new GenericFluidPort.Address("world",0,4,4,1,3),targetAddress=new GenericFluidPort.Address("world",0,2,4,1,2);
        final FluidBinding fluidSource=new FluidBinding(0,Role.SOURCE,FLUID,sourceAddress),fluidInput=new FluidBinding(0,Role.INPUT,FLUID,targetAddress);
        final ExecutionPlan plan;final MachineInputConfiguration inputConfiguration;final TaskConfiguration config;final String material;
        Fixture(){this("dust");}
        Fixture(String selectedMaterial){this(selectedMaterial,1000);}
        Fixture(String selectedMaterial,int amountMb){
            material=selectedMaterial;
            plan=ExecutionPlan.compile("carrier-snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"selected-fluid-recipe","product",1,1,material==null?Collections.<String,Long>emptyMap():Collections.singletonMap(material,1L),Collections.<String,Long>emptyMap(),Collections.singletonMap(FLUID,(long)amountMb),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            inputConfiguration=material==null?null:MachineInputConfiguration.empty(plan,0).assign(0,material).quantity(0,1);
            List<Binding> bindings=new ArrayList<Binding>();bindings.add(new Binding(0,Role.SOURCE,dust));bindings.add(new Binding(0,Role.SOURCE,empty));if(material!=null){bindings.add(new Binding(0,Role.INPUT,input));}bindings.add(new Binding(0,Role.OUTPUT,output));bindings.add(new Binding(0,Role.DEPOSIT,deposit));
            for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}config=new TaskConfiguration("world",3,bindings,Arrays.asList(fluidSource,fluidInput));
        }
    }

    static class Port implements TaskRuntime.Ports {
        final Fixture f;final Map<String,TaskRuntime.Slot> values=new LinkedHashMap<String,TaskRuntime.Slot>();
        TaskRuntimeStore.Envelope last;CompletableFuture<Void> held;boolean holdNext,failEffect,failWrite,badPair;int moves,fluidMoves,sourceMb=2000,targetMb,requestMutation;
        Port(Fixture fixture){f=fixture;for(int x=1;x<=3;x++){for(int slot=0;slot<3;slot++){put(endpoint(x,slot,-1),null,0);}}for(int i=0;i<36;i++){put(bag(i),null,0);}if(f.material!=null){put(f.dust,f.material,1);}put(f.empty,"empty",2);put(bag(0),"private-book",1);put(bag(1),"empty",1);}
        void put(Endpoint e,String item,int count){values.put(e.physicalSlotId(),new TaskRuntime.Slot(e,item,count,64,64));}
        int count(Endpoint e){return values.get(e.physicalSlotId()).count;}
        public TaskRuntime.Slot read(Endpoint e){TaskRuntime.Slot value=values.get(e.physicalSlotId());return new TaskRuntime.Slot(e,value.item,value.count,value.slotLimit,value.stackLimit);}
        public List<TaskRuntime.Slot> readInventory(Endpoint anchor){List<TaskRuntime.Slot> result=new ArrayList<TaskRuntime.Slot>();for(int slot=0;slot<3;slot++){result.add(read(endpoint(anchor.x,slot,anchor.side)));}return result;}
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){last=TaskRuntimeStore.Envelope.fromData(envelope.toData());CompletableFuture<Void> result=new CompletableFuture<Void>();if(failWrite){result.completeExceptionally(new IllegalStateException("test file failure"));}else if(holdNext){holdNext=false;held=result;}else{result.complete(null);}return result;}
        void completeWrite(){check(held!=null&&!held.isDone(),"持久Future仍待成功确认");held.complete(null);held=null;}
        public Stack inspectFluidCarrier(Endpoint source,String identity,int amount,String episode){check(source.toData().equals(f.empty.toData())&&FLUID.equals(identity)&&amount==1000,"检查当前明确来源及完整流体用途");if(badPair){throw new IllegalArgumentException("wrong registered empty/full pair");}return stack("empty",1);}
        public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(Endpoint source,String identity,int maximum,String episode){
            if(!source.toData().equals(f.empty.toData())||maximum<1000){return null;}
            return new TaskRuntime.FluidCarrierSelection(inspectFluidCarrier(source,identity,1000,episode),1000);
        }
        public GenericFluidPort.Observation readFluid(FluidBinding binding,String episode)throws Exception {
            return observation(binding.address,sourceMb);
        }
        static GenericFluidPort.Observation observation(GenericFluidPort.Address address,int amount)throws Exception {
            java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);
            tank.setAccessible(true);
            java.lang.reflect.Constructor<GenericFluidPort.Observation> observation=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class);
            observation.setAccessible(true);
            return observation.newInstance(address,Collections.singletonList(tank.newInstance(amount==0?null:"water",amount==0?null:"null",amount,4000)));
        }
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("禁止另建执行器");}
        // 此假端口明确允许只读存放候选；原真实执行断言与故障注入保持。
        public boolean depositAllowed(org.betterautosteve.task.TransferIntent candidate,org.betterautosteve.task.TaskConfiguration configuration,
                java.util.List<org.betterautosteve.task.WorkbenchTransaction.Stack> before,java.util.List<Integer> reserved,String episode){return true;}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved,String episode,long sequence){
            check(last.pendingIntent!=null&&last.pendingIntent.toData().equals(intent.toData())&&(held==null||held.isDone()),"原生搬运前是同一已完成文件pending");
            check(before.size()==36&&reserved.size()==36&&reserved.get(0)==1&&reserved.get(1)==1,"每动作核全36槽与两项private");
            for(int i=0;i<36;i++){check(before.get(i).toData().equals(stack(read(bag(i)).item,count(bag(i))).toData()),"派发前真实背包槽一致："+i);}
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);check(from.count==intent.sourceBefore&&to.count==intent.targetBefore,"物理双端before精确");moves++;
            put(intent.source,intent.sourceExpectedAfter==0?null:intent.item,(int)intent.sourceExpectedAfter);put(intent.target,intent.item,(int)intent.targetExpectedAfter);
            if(failEffect){throw new IllegalStateException("test native wrote then threw");}
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
        public GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,FluidBinding binding,GenericFluidTransfer.Direction direction,int slot,int amount,List<Integer> reserved)throws Exception {
            List<Object> before=new ArrayList<Object>();for(int i=0;i<36;i++){before.add(stack(read(bag(i)).item,count(bag(i))).toData());}
            boolean take=direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER;int mb=take?sourceMb:targetMb;
            Map<String,Object> request=new LinkedHashMap<String,Object>(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId",task,"snapshotId",snapshot,"actionId",action,"episode",episode,"generation",generation,"bindingRevision",revision,"sequence",sequence,"node",0,"address",binding.address.toData(),"direction",direction.name(),"carrierSlot",slot,"fluidIdentity",binding.fluidIdentity,"amountMb",amount,"backpackBefore",before,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(mb)),"carrierAfter",stack(take?"filled":"empty",1).toData()));
            if(requestMutation==1){request.put("taskId","unrelated-task");}
            if(requestMutation==2){request.put("episode","old-episode");}
            if(requestMutation==3){request.put("generation",generation+1);}
            if(requestMutation==4){before.set(0,stack("replacement-private",1).toData());}
            if(requestMutation==5){List<Integer> changed=new ArrayList<Integer>(reserved);changed.set(0,0);request.put("privateReserved",changed);}
            return GenericFluidTransfer.Request.fromData(request);
        }
        public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope)throws Exception {
            check(last.pendingFluid!=null&&last.pendingFluid.toData().equals(request.toData())&&(held==null||held.isDone()),"联合效果前同一完整持久pending");scope.requireDurablePending(request.toData());
            fluidMoves++;boolean take=request.direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER;
            if(take){sourceMb-=request.amountMb;}else{targetMb+=request.amountMb;}put(bag(request.carrierSlot),request.carrierAfter.item,request.carrierAfter.count);
            List<Object> after=new ArrayList<Object>();for(int i=0;i<36;i++){after.add(stack(read(bag(i)).item,count(bag(i))).toData());}
            return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1,"request",request.toData(),"status","CONFIRMED","actualMb",request.amountMb,"reason","","backpackAfter",after,"tanksAfter",Collections.singletonList(tank(take?sourceMb:targetMb))));
        }
        private Map<String,Object> tank(int amount){return data("registryName",amount==0?null:"water","nbt",amount==0?null:"null","identity",amount==0?null:FLUID,"amountMb",amount,"capacityMb",4000);}
    }
}
