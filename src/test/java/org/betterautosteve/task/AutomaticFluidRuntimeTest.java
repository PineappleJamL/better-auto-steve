package org.betterautosteve.task;

/** 自动选择只调用同Runtime真实协议端口，假端口不背书游戏加工。 */
public final class AutomaticFluidRuntimeTest {
    private static int checks;
    private AutomaticFluidRuntimeTest(){ }
    public static void main(String[] args)throws Exception {
        lifecycle(null,1000,1000);lifecycle("dust",1000,1000);lifecycle(null,2000,1000);lifecycle(null,500,500);lifecycle(null,2000,2000);lifecycle(null,1500,500);
        oldOutput();inFlightOutput();pauseAndRestore();barriers();sources();sourcePrepareBudgetRetry();capacityStops();navigationRetries();
        System.out.println("AutomaticFluidRuntimeTest: "+checks+" checks passed");
    }
    private static void lifecycle(String material,int needed,int capacity)throws Exception {
        FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture(material,needed);Port p=new Port(f,capacity);
        TaskRuntime r=FluidCarrierRuntimeTest.start(f,p);r.enableAutomaticLogistics();ticks(r,200);
        check(p.targetMb==needed&&p.fluidMoves==2*(needed/capacity)&&p.count(f.empty)==2,"自动完整整件投液并返原空载体："+r.reason());
        check(p.moves==(material==null?2:4)&&"等待产物".equals(r.status().get("currentAction")),"投后等待，不因机器输入变空重投");
        int item=p.moves,fluid=p.fluidMoves;ticks(r,100);check(item==p.moves&&fluid==p.fluidMoves,"等待没有新增投料");
        p.put(f.output,"product",1);ticks(r,100);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.count(f.deposit)==1&&p.last.restore("world").ownedCarriers().isEmpty(),"旧或外部产物满足后完成同Runtime/WAL");
        privateItems(p);
    }
    private static void oldOutput()throws Exception {
        FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture();Port p=new Port(f,1000);p.put(f.output,"product",1);
        TaskRuntime r=FluidCarrierRuntimeTest.start(f,p);r.enableAutomaticLogistics();ticks(r,150);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.fluidMoves==0&&p.moves==2&&p.inspections==0,"旧输出直接收存，不新借载体或取液");privateItems(p);
    }
    private static void inFlightOutput()throws Exception {
        FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture(null);Port p=new Port(f,1000);TaskRuntime r=FluidCarrierRuntimeTest.start(f,p);
        r.enableAutomaticLogistics();for(int i=0;i<100&&p.fluidMoves==0;i++){r.tick();}
        check(p.fluidMoves==1,"先取得真实在途满载体");p.put(f.output,"product",1);ticks(r,150);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.fluidMoves==2&&p.count(f.empty)==2&&p.targetMb==1000,"产物提前满足仍安全卸液及归还，不能再取液");privateItems(p);
    }
    private static void pauseAndRestore()throws Exception {
        FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture(null);Port p=new Port(f,1000);TaskRuntime r=FluidCarrierRuntimeTest.start(f,p);
        r.acquireFluidCarrier(f.empty,2,"5:water:null",1000);for(int i=0;i<10;i++){r.tick();}
        int before=p.moves;TaskRuntime restored=new TaskRuntime(p);restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","restored",org.betterautosteve.plan.ExecutionPlan.Mode.ONE_RECIPE);
        ticks(restored,100);check(p.moves==before&&p.fluidMoves==0,"恢复只扫描，不自动搬运或借第二件");
        restored.enableAutomaticLogistics();ticks(restored,150);check(p.targetMb==1000&&p.count(f.empty)==2,"已借空载体恢复后先正规返还再重新选择");
        restored.pause();int moves=p.moves,fluids=p.fluidMoves;ticks(restored,100);check(moves==p.moves&&fluids==p.fluidMoves,"暂停停止所有自动动作");privateItems(p);
    }
    private static void barriers()throws Exception {
        FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture(null);Port p=new Port(f,1000);TaskRuntime r=FluidCarrierRuntimeTest.start(f,p);r.enableAutomaticLogistics();r.tick();p.holdNext=true;ticks(r,30);
        check(p.moves==0&&r.phase()==TaskRuntime.Phase.WRITE_PENDING,"自动借用等待同一持久Future");p.completeWrite();ticks(r,100);check(p.targetMb==1000,"Future成功只推动一次链");
        FluidCarrierRuntimeTest.Fixture bad=new FluidCarrierRuntimeTest.Fixture(null,999);Port unsupported=new Port(bad,1000);TaskRuntime stopped=FluidCarrierRuntimeTest.start(bad,unsupported);stopped.enableAutomaticLogistics();ticks(stopped,100);
        check(stopped.phase()==TaskRuntime.Phase.BLOCKED&&unsupported.moves==0&&unsupported.fluidMoves==0,"余量不足正规整件容量时明确停止，不partial或借私人桶");
        FluidCarrierRuntimeTest.Fixture failed=new FluidCarrierRuntimeTest.Fixture(null);Port write=new Port(failed,1000);TaskRuntime failure=FluidCarrierRuntimeTest.start(failed,write);failure.enableAutomaticLogistics();failure.tick();write.failWrite=true;ticks(failure,100);
        check(failure.phase()==TaskRuntime.Phase.BLOCKED&&write.moves==0&&write.last.pendingIntent!=null,"自动写失败保留pending零效果");
        FluidCarrierRuntimeTest.Fixture unknown=new FluidCarrierRuntimeTest.Fixture(null);Port effect=new Port(unknown,1000);TaskRuntime uncertain=FluidCarrierRuntimeTest.start(unknown,effect);effect.failEffect=true;uncertain.enableAutomaticLogistics();ticks(uncertain,100);
        check(uncertain.phase()==TaskRuntime.Phase.BLOCKED&&effect.moves==1,"未知效果最多尝试一次");int once=effect.moves;ticks(uncertain,100);check(effect.moves==once,"停止后未知动作不重发");
    }
    private static void sources()throws Exception {
        for(int mode=0;mode<5;mode++){
            FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture(null);SourcePort p=new SourcePort(f,mode);
            org.betterautosteve.inventory.GenericFluidPort.Address original=f.fluidSource.address;
            TaskConfiguration.FluidBinding alternate=new TaskConfiguration.FluidBinding(0,TaskConfiguration.Role.SOURCE,"5:water:null",
                    new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,original.x,original.y,original.z,4));
            TaskConfiguration config=new TaskConfiguration("world",3,f.config.bindings,java.util.Arrays.asList(f.fluidSource,alternate,f.fluidInput));
            TaskRuntime r=new TaskRuntime(p);r.startLogistics(f.plan,config,"carrier-task","episode",org.betterautosteve.plan.ExecutionPlan.Mode.ONE_RECIPE,java.util.Collections.<MachineInputConfiguration>emptyList());
            ticks(r,100);r.enableAutomaticLogistics();ticks(r,180);
            if(mode==0){check(p.sourceReads==2&&p.fluidMoves==2&&p.targetMb==1000,"缺液侧面后选下一明确侧面，只从够量端口取一整件");}
            else if(mode==1){
                check(r.phase()==TaskRuntime.Phase.BLOCKED&&p.sourceReads==2&&p.fluidMoves==0&&p.count(f.empty)==2,"同物理owner两个500mB侧面不能相加；不足后先还空载体");
                int reads=p.sourceReads;ticks(r,200);check(p.sourceReads==reads&&p.moves==2,"有证据缺液后不重新借用或固定巡回");
            }else if(mode==2){check(r.phase()==TaskRuntime.Phase.BLOCKED&&p.sourceReads==2&&p.prepares==1&&p.fluidMoves==0,"正规prepare失败阻断，不能试下一桶或再次巡回");}
            else if(mode==3){check(r.phase()==TaskRuntime.Phase.BLOCKED&&p.sourceReads==1&&p.fluidMoves==0,"来源观察错完整侧面立即阻断");}
            else{
                check(r.phase()==TaskRuntime.Phase.BLOCKED&&p.fluidMoves==1&&p.last.pendingFluid!=null,"流体真实效果后异常保留原联合pending");
                ticks(r,100);check(p.fluidMoves==1,"自动流体未知效果不重发");
            }
            privateItems(p);
        }
    }
    private static void sourcePrepareBudgetRetry()throws Exception {
        FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture(null);SourcePort p=new SourcePort(f,5);
        TaskRuntime r=FluidCarrierRuntimeTest.start(f,p);r.enableAutomaticLogistics();
        for(int i=0;i<100&&p.prepares==0;i++){r.tick();}
        check(p.prepares==1&&p.fluidMoves==0&&p.last.pendingFluid==null&&r.phase()==TaskRuntime.Phase.READY,
                "唯一来源准备首读超时不取液、不生成pending");
        ticks(r,160);
        check(p.targetMb==1000&&p.sourceMb==1000&&p.fluidMoves==2&&p.prepares==3&&p.sourceReads==2,
                "下一时刻重读同一唯一来源，只取一次再投一次，不误缺料归还："+r.reason());
        check(p.count(f.empty)==2&&r.phase()!=TaskRuntime.Phase.BLOCKED,"流体传输后空载体正常归还，任务继续等待产物");
        privateItems(p);
    }
    private static void capacityStops()throws Exception {
        FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture(null,1500);Port p=new Port(f,1000);TaskRuntime r=FluidCarrierRuntimeTest.start(f,p);
        r.enableAutomaticLogistics();ticks(r,180);
        check(r.phase()==TaskRuntime.Phase.BLOCKED&&p.targetMb==1000&&p.fluidMoves==2&&p.count(f.empty)==2,"1500mB只能先送整件1000，余500缺适用载体后停止，不超投");
        FluidCarrierRuntimeTest.Fixture full=new FluidCarrierRuntimeTest.Fixture(null);Port bag=new Port(full,1000);
        for(int slot=2;slot<36;slot++){bag.put(FluidCarrierRuntimeTest.bag(slot),"private-full-"+slot,64);}
        TaskRuntime stopped=FluidCarrierRuntimeTest.start(full,bag);stopped.enableAutomaticLogistics();ticks(stopped,100);
        check(stopped.phase()==TaskRuntime.Phase.BLOCKED&&bag.moves==0&&bag.fluidMoves==0,"全private背包无独占空槽，借用前停止");
        for(int slot=2;slot<36;slot++){check(bag.count(FluidCarrierRuntimeTest.bag(slot))==64,"private满槽保持："+slot);}
        privateItems(p);privateItems(bag);
    }
    private static void navigationRetries()throws Exception {
        FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture(null);MovingPort p=new MovingPort(f);TaskRuntime r=FluidCarrierRuntimeTest.start(f,p);
        p.moving=true;r.enableAutomaticLogistics();ticks(r,250);
        check(p.targetMb==1000&&p.fluidMoves==2&&p.count(f.empty)==2,"远离输出的载体与流体SOURCE到站后应执行当前阶段，不能回OUTPUT循环："+r.reason());
        check(p.arrivals<40,"有限移动不能在OUTPUT与SOURCE之间无效果往返");privateItems(p);
    }
    private static class Port extends FluidCarrierRuntimeTest.Port {
        final int capacity;int inspections;
        Port(FluidCarrierRuntimeTest.Fixture f,int capacity){super(f);this.capacity=capacity;}
        @Override public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(TaskConfiguration.Endpoint source,String identity,int maximum,String episode){
            inspections++;if(!source.toData().equals(f.empty.toData())||maximum<capacity){return null;}
            return new TaskRuntime.FluidCarrierSelection(inspectFluidCarrier(source,identity,capacity,episode),capacity);
        }
        @Override public WorkbenchTransaction.Stack inspectFluidCarrier(TaskConfiguration.Endpoint source,String identity,int amount,String episode){
            if(!source.toData().equals(f.empty.toData())||!"5:water:null".equals(identity)||amount!=capacity){throw new AssertionError("完整正规载体用途必须保持");}
            if(badPair){throw new IllegalArgumentException("wrong pair");}return new WorkbenchTransaction.Stack("empty",1,64,64);
        }
    }
    private static final class SourcePort extends Port {
        final int mode;int sourceReads,prepares;
        SourcePort(FluidCarrierRuntimeTest.Fixture f,int mode){super(f,1000);this.mode=mode;}
        @Override public org.betterautosteve.inventory.GenericFluidPort.Observation readFluid(TaskConfiguration.FluidBinding binding,String episode)throws Exception {
            sourceReads++;return observation(mode==3?f.fluidInput.address:binding.address,mode==1?500:mode==5?1000:binding.address.side==3?0:1000);
        }
        @Override public org.betterautosteve.inventory.GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,TaskConfiguration.FluidBinding binding,org.betterautosteve.inventory.GenericFluidTransfer.Direction direction,int slot,int amount,java.util.List<Integer> reserved)throws Exception {
            prepares++;if(mode==2){throw new IllegalStateException("native prepare permission changed");}
            if(mode==5&&prepares==1){throw new org.betterautosteve.inventory.ReadBudgetExceededException("唯一来源准备冷读取超时");}
            return super.prepareFluid(task,snapshot,action,episode,generation,revision,sequence,binding,direction,slot,amount,reserved);
        }
        @Override public org.betterautosteve.inventory.GenericFluidTransfer.Result executeFluid(org.betterautosteve.inventory.GenericFluidTransfer.Request request,org.betterautosteve.inventory.GenericFluidTransfer.PendingScope scope)throws Exception {
            org.betterautosteve.inventory.GenericFluidTransfer.Result result=super.executeFluid(request,scope);
            if(mode==4){throw new IllegalStateException("native fluid wrote then threw");}return result;
        }
    }
    private static final class MovingPort extends Port {
        boolean moving;int x=2,arrivals;
        MovingPort(FluidCarrierRuntimeTest.Fixture f){super(f,1000);}
        @Override public boolean prepareWorkspace(java.util.List<TaskConfiguration.Endpoint> targets,String episode){
            if(!moving){return true;}for(TaskConfiguration.Endpoint target:targets){if(target.location==TaskConfiguration.Location.BLOCK&&target.x!=x){x=target.x;arrivals++;return false;}}
            return true;
        }
    }
    private static void ticks(TaskRuntime r,int count){for(int i=0;i<count;i++){r.tick();}}
    private static void privateItems(FluidCarrierRuntimeTest.Port p){check(p.count(FluidCarrierRuntimeTest.bag(0))==1&&p.count(FluidCarrierRuntimeTest.bag(1))==1,"玩家原书和空桶保持private");}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
