package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** 同一3000mB真实内核夹具对照，仅基线主动丢弃规划缓存，不省略逐件WAL。 */
public final class SerialFluidBatchPerformanceTest {
    private static int checks;
    private SerialFluidBatchPerformanceTest() { }

    public static void main(String[] args)throws Exception {
        Result baseline=run(true,""),reused=run(false,"");
        Result oldGuard=run(false,"legacy-guard");
        check(oldGuard.guardFailures==2&&oldGuard.reuses==0,"旧Host持久观察在两次自身搬运后报过时，整批复用归零");
        check(reused.guardFailures==0&&reused.reuses==2,"确认结果后释放旧观察，新读背包并复用两次余计划");
        check(baseline.amount==0&&reused.amount==0,"两组都收完3000mB");
        check(baseline.writes==3&&reused.writes==3,"两组都执行3次1000mB物理搬运");
        check(baseline.journals==6&&reused.journals==6,"两组都保留逐件写前和结果共6次日志");
        check(baseline.slots.equals(Arrays.asList(2,5,8))&&reused.slots.equals(baseline.slots),"执行槽序和批次完全一致");
        check(baseline.quantities.equals(Arrays.asList(1000,1000,1000))&&reused.quantities.equals(baseline.quantities),"实际mB相同，不以合并事务提速");
        check(reused.bag.equals(baseline.bag),"完整背包最终身份和数量相同");
        check(reused.probes<baseline.probes,"预期变化可复用余计划，候选探测减少");
        check(reused.ticks<=baseline.ticks,"同一逐件日志确认节奏下调度tick不增加");
        Result changedBag=run(false,"bag"),changedTanks=run(false,"tank-layout"),produced=run(false,"tank-amount");
        check(changedBag.probes>reused.probes&&changedBag.bag.get(30).startsWith("external-identity:"),
                "其它槽同数量换身份使余计划失效重查，外部物品保持");
        check(changedTanks.probes>reused.probes&&changedTanks.writes==3,"罐体布局变化重查余计划但不重投或重收");
        check(produced.probes>reused.probes&&produced.amount==100&&produced.quantities.equals(reused.quantities),
                "外部来液使计划重查，当前整批仍只完成已冻结3000mB，新增100留现场");
        Result stopped=run(false,"stop");
        check(stopped.writes==1&&stopped.journals==2&&stopped.amount==2000,"结果确认前Esc丢弃余计划，不派发第二件");
        Result preparationGap=run(false,"prepare-gap");
        check(preparationGap.writes==3&&preparationGap.journals==6&&preparationGap.amount==0
                &&preparationGap.slots.equals(Arrays.asList(2,5,9))
                &&preparationGap.bag.get(8).startsWith("external-replaced-carrier:"),
                "分帧准备时第三件被替换，重查后仅用第二件，等待补入新容器后收齐，不动替换物");
        System.out.println("SerialFluidBatchPerformanceTest: "+checks+" checks; 3000mB baseline probes="+baseline.probes
                +", ticks="+baseline.ticks+"; reuse probes="+reused.probes+", ticks="+reused.ticks
                +"; old persistent guard probes="+oldGuard.probes+", ticks="+oldGuard.ticks+", invalidations="+oldGuard.guardFailures
                +", reuses="+oldGuard.reuses+"; refreshed guard invalidations="+reused.guardFailures+", reuses="+reused.reuses
                +"; mutations=3/3, journals=6/6");
    }

    private static Result run(boolean forceReplan,String change)throws Exception {
        Class<?> type=Class.forName(SerialRouteWorldPortTest.class.getName()+"$FakeAccess");
        Constructor<?> ctor=type.getDeclaredConstructor();ctor.setAccessible(true);Object fixture=ctor.newInstance();
        set(fixture,"realFluid",true);set(fixture,"combinationCarriers",true);set(fixture,"fluidTotals",Collections.emptyMap());set(fixture,"fluidAmount",3000);
        @SuppressWarnings("unchecked") List<Stack> bag=(List<Stack>)get(fixture,"bag");
        for(int slot=0;slot<33;slot++){bag.set(slot,new Stack("unrelated-"+slot,1,64,64));}
        @SuppressWarnings("unchecked") Map<Integer,Integer> capacities=(Map<Integer,Integer>)get(fixture,"carrierCapacities");
        @SuppressWarnings("unchecked") Set<Integer> fixed=(Set<Integer>)get(fixture,"fixedCarriers");
        for(int slot:new int[]{2,5,8}){bag.set(slot,new Stack("empty",1,64,64));capacities.put(slot,1000);fixed.add(slot);}
        final int[] probes={0};
        final int[] guardFailures={0};
        final java.util.concurrent.atomic.AtomicReference<List<Stack>> persistent=new java.util.concurrent.atomic.AtomicReference<>();
        SerialRouteWorldPort.Access access=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[]{SerialRouteWorldPort.Access.class},(proxy,method,arguments)->{
                    if("probeCarrier".equals(method.getName())){probes[0]++;}
                    String name=method.getName();
                    if("requireBackpackCurrent".equals(name)&&persistent.get()!=null&&!sameBag(persistent.get(),bag)){
                        guardFailures[0]++;throw new org.betterautosteve.inventory.GenericInventoryPort.BackpackChangedException();
                    }
                    if("discardReads".equals(name)||"discardGoalRead".equals(name)&&!"legacy-guard".equals(change)){persistent.set(null);}
                    if("pollBackpack".equals(name)||"goalBackpack".equals(name)){
                        if(persistent.get()==null){persistent.set(new ArrayList<Stack>(bag));}
                        return persistent.get();
                    }
                    try{return method.invoke(fixture,arguments);}
                    catch(InvocationTargetException error){throw error.getCause();}
                });
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node node=new SerialRoute.Node("batch-output",SerialRoute.Kind.FLUID_OUTPUT,"5:water:null",3000,null,address);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.singletonList(node));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->{
            try{return ((Number)get(fixture,"sequence")).longValue();}catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
        },route,ExecutionPlan.compile("batch",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        int ticks=0,reuses=0;
        boolean changed=false;int held=0,waitTicks=0;
        for(;ticks<1500;ticks++){
            Object pending=get(port,"pending");
            boolean resultPending=pending!=null&&Boolean.TRUE.equals(get(pending,"applied"))
                    &&((Number)get(fixture,"fluidWrites")).intValue()==1;
            if(resultPending&&held<5){
                int beforeWrites=((Number)get(fixture,"fluidWrites")).intValue();
                port.step(node,0);held++;
                check(((Number)get(fixture,"fluidWrites")).intValue()==beforeWrites,"结果日志未确认时不可派发下一件");
                if("stop".equals(change)&&held==5){
                    port.discard();Object gate=get(fixture,"fluidGate");((CompletableFuture<?>)gate).complete(null);
                    for(int i=0;i<10;i++){port.servicePending(false);}
                    ticks++;break;
                }
                continue;
            }
            Object gate=get(fixture,"fluidGate");if(gate instanceof CompletableFuture<?>){((CompletableFuture<?>)gate).complete(null);}
            set(fixture,"sequence",((Number)get(fixture,"sequence")).longValue()+1);
            // 基线只关闭已确认后的整批复用，不重置尚在分tick收集的候选或在途事务。
            if(forceReplan){set(port,"fluidBatch",null);}
            Object batchBefore=get(port,"fluidBatch"),preparationBefore=get(port,"fluidPreparation");
            SerialRouteRun.Progress progress=port.step(node,0);
            if(batchBefore!=null&&preparationBefore==null&&pending==null&&get(port,"fluidPreparation")!=null&&get(port,"fluidBatch")==batchBefore){reuses++;}
            Field kind=progress.getClass().getDeclaredField("kind");kind.setAccessible(true);
            String outcome=String.valueOf(kind.get(progress));
            if("BLOCKED".equals(outcome)){
                throw new AssertionError("3000mB对照被阻断 "+progress.blockage());
            }
            if(changed&&"prepare-gap".equals(change)&&get(port,"fillSearch")!=null&&++waitTicks==100){
                check(((Number)get(fixture,"fluidWrites")).intValue()==2&&((Number)get(fixture,"fluidJournalWrites")).intValue()==4
                        &&((Number)get(fixture,"fluidAmount")).intValue()==1000&&get(port,"pending")==null,
                        "可装的第二件确认后保留1000mB等待，不重复派发前两件或覆盖替换物");
                bag.set(9,new Stack("empty",1,64,64));capacities.put(9,1000);fixed.add(9);
            }
            if(!changed&&"prepare-gap".equals(change)&&get(port,"fluidPreparation")!=null
                    &&((Number)get(fixture,"fluidWrites")).intValue()==1){
                bag.set(8,new Stack("external-replaced-carrier",1,64,64));capacities.remove(8);changed=true;
            }
            if(!changed&&!"prepare-gap".equals(change)&&get(port,"pending")==null&&((Number)get(fixture,"fluidWrites")).intValue()==1){
                if("bag".equals(change)){bag.set(30,new Stack("external-identity",1,64,64));}
                if("tank-layout".equals(change)){set(fixture,"otherFluidName","hydrogen");}
                if("tank-amount".equals(change)){set(fixture,"fluidAmount",((Number)get(fixture,"fluidAmount")).intValue()+100);}
                changed=true;
            }
            if("DONE".equals(outcome)){ticks++;break;}
        }
        check(ticks<1500,"有限tick完成整批，包括最后结果日志确认");
        @SuppressWarnings("unchecked") List<Integer> slots=(List<Integer>)get(fixture,"drainedSlots");
        @SuppressWarnings("unchecked") List<Integer> quantities=(List<Integer>)get(fixture,"movedFluidAmounts");
        List<String> finalBag=new ArrayList<String>();for(Stack stack:bag){finalBag.add(stack.item+":"+stack.count+":"+stack.stackLimit+":"+stack.slotLimit);}
        return new Result(probes[0],ticks,((Number)get(fixture,"fluidWrites")).intValue(),((Number)get(fixture,"fluidJournalWrites")).intValue(),
                ((Number)get(fixture,"fluidAmount")).intValue(),new ArrayList<Integer>(slots),new ArrayList<Integer>(quantities),finalBag,guardFailures[0],reuses);
    }
    private static final class Result {
        final int probes,ticks,writes,journals,amount,guardFailures,reuses;final List<Integer> slots,quantities;final List<String> bag;
        Result(int probes,int ticks,int writes,int journals,int amount,List<Integer> slots,List<Integer> quantities,List<String> bag,int guardFailures,int reuses){
            this.probes=probes;this.ticks=ticks;this.writes=writes;this.journals=journals;this.amount=amount;this.slots=slots;this.quantities=quantities;this.bag=bag;
            this.guardFailures=guardFailures;this.reuses=reuses;
        }
    }
    private static boolean sameBag(List<Stack> first,List<Stack> second){
        for(int i=0;i<first.size();i++){Stack a=first.get(i),b=second.get(i);if(!java.util.Objects.equals(a.item,b.item)||a.count!=b.count||a.stackLimit!=b.stackLimit||a.slotLimit!=b.slotLimit){return false;}}return true;
    }
    private static Object get(Object owner,String name)throws ReflectiveOperationException {Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(owner);}
    private static void set(Object owner,String name,Object value)throws ReflectiveOperationException {Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);field.set(owner,value);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
