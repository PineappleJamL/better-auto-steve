package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun.Progress;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 正式串行投料、储罐取液和写前屏障，容器与机器由离线协议夹具提供。 */
public final class CarrierExchangeRouteTest {
    private static final String ACID="12:sulfuricacid:null";
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private CarrierExchangeRouteTest() {}

    public static void main(String[] args)throws Exception {
        exactSourceCombination();
        directStep();
        borrowWholeBucket();
        fixedCellsNeedOneExchange();
        Scenario late=new Scenario(500,false,false);
        late.receiver();late.access.checkBackpackCurrent=true;
        late.access.bag.set(6,new Stack("ordinary",1,64,64));
        late.run(1);
        late.cells(1);late.run(250);
        check(late.remaining==0&&late.exchanges==1&&late.access.movedFluidAmounts.equals(Collections.singletonList(500))
                &&"residual-500".equals(late.access.bag.get(8).item),"扫过的普通物品换成固定大容量单元后仍须换装");
        preferDirectTransfer();
        borrowReceiver();
        unknownExchangeDoesNotRetry();
        protectReservedReceiver();
        protectReservedTank();
        preferExactTankAmount();
        overdrawRequiresSplit();
        overdrawSmallestUnit();
        overdrawBorrowsReceiverFirst();
        System.out.println("CarrierExchangeRouteTest: "+checks+" checks passed");
    }

    private static final class Scenario implements CarrierExchange {
        int exchanges,splitChecks;
        boolean failAfterExchange;
        final FakeAccess access=new FakeAccess();
        final SerialRoute.Node feed;
        final SerialRouteWorldPort port;
        final Endpoint store=Endpoint.inventory("world",0,8,4,0,1,0,1);
        long remaining;

        Scenario(int requested,boolean tank,boolean shared)throws Exception {
            remaining=requested;access.exchange=this;
            access.realFluid=true;access.combinationCarriers=true;access.fluidName="sulfuricacid";
            access.fluidTotals=Collections.emptyMap();access.fluidByPort=new LinkedHashMap<>();
            access.carrierAmounts.put(2,0);
            Address inlet=new Address("world",0,2,4,0,1);
            feed=new SerialRoute.Node("acid",SerialRoute.Kind.FLUID_INPUT,ACID,requested,null,inlet);
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"use","product",1,1,Collections.emptyMap(),
                    Collections.emptyMap(),Collections.singletonMap(ACID,(long)requested),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("acid",Collections.singletonList(recipe),Collections.singletonList(0));
            StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0);
            if(tank){
                access.fluidByPort.put(3,3000);
                saved=saved.putFluidPort(0,TaskConfiguration.Role.SOURCE,ACID,new Address("world",0,3,4,0,1));
            }
            if(shared){saved=saved.putStorageContainer(store,1);}
            SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(feed));
            port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
            if(shared){port.useStorage(new ChainStorage(Collections.singletonList(saved)));}
            port.manageSpace(new BackpackLedger());
        }
        void receiver(){access.bag.set(8,new Stack("receiver",1,64,64));}
        void bucket(int slot,int capacity){
            access.bag.set(slot,new Stack("empty",1,64,64));access.fixedCarriers.add(slot);
            access.carrierCapacities.put(slot,capacity);access.carrierAmounts.put(slot,0);
        }
        @Override public boolean canSplitFill(Endpoint anchor,List<Integer> reserved,List<Stack> before,
                String identity,int emptySlot,int wholeMb,int tailMb){
            splitChecks++;
            if(!ACID.equals(identity)||wholeMb<=tailMb||wholeMb>2000||tailMb!=500){return false;}
            for(int slot=0;slot<before.size();slot++){
                if("receiver".equals(before.get(slot).item)&&reserved.get(slot)==0){return true;}
            }
            return false;
        }
        @Override public boolean acceptsExchange(Endpoint stored,String identity,int amountMb,int tailMb){
            return store.physicalSlotId().equals(stored.physicalSlotId())&&ACID.equals(identity)
                    &&amountMb==1000&&tailMb==500;
        }
        @Override public Plan prepare(Endpoint anchor,List<Integer> reserved,List<Stack> before,
                String identity,int sourceSlot,int tailMb){
            int whole=access.carrierAmounts.getOrDefault(sourceSlot,0);
            Stack cells=before.get(sourceSlot);
            if(!ACID.equals(identity)||tailMb!=500||whole<=tailMb||cells.count<=reserved.get(sourceSlot)){return null;}
            int receiver=-1,shell=-1;
            for(int i=0;i<before.size();i++){
                if("receiver".equals(before.get(i).item)&&reserved.get(i)==0){receiver=i;}
                if(before.get(i).count==0&&shell<0){shell=i;}
            }
            if(receiver<0||shell<0){return null;}
            int target=receiver;
            List<Stack> next=new ArrayList<>(before);
            if(cells.count>1){next.set(sourceSlot,new Stack(cells.item,cells.count-1,64,64));}
            next.set(cells.count==1?sourceSlot:shell,new Stack("shell",1,64,64));
            next.set(target,new Stack("filled-"+whole,1,64,64));
            Map<String,Object> request=new LinkedHashMap<>();
            request.put("kind","BACKPACK_FLUID_EXCHANGE");request.put("actionId","exchange-"+exchanges);
            request.put("sourceSlot",sourceSlot);request.put("targetSlot",target);
            request.put("filledSlot",target);request.put("shellSlot",cells.count==1?sourceSlot:shell);
            request.put("fluidIdentity",identity);request.put("amountMb",whole);request.put("tailMb",tailMb);
            return new Plan(){
                @Override public Map<String,Object> request(){return request;}
                @Override public List<Stack> after(){return next;}
                @Override public Map<String,Object> execute(){
                    check(access.fluidGate!=null&&access.fluidGate.isDone()&&request.equals(access.durable.get("action")),
                            "换装必须等待本笔写前记录确认");
                    exchanges++;access.bag.clear();access.bag.addAll(next);
                    access.carrierAmounts.put(target,whole);access.fixedCarriers.remove(target);
                    if(cells.count==1){access.carrierAmounts.remove(sourceSlot);}
                    if(failAfterExchange){throw new IllegalStateException("换装结果未知");}
                    return Collections.singletonMap("status","CONFIRMED");
                }
            };
        }
        void cells(int count){
            access.bag.set(6,new Stack("filled-cell-1000",count,64,64));access.fixedCarriers.add(6);
            access.carrierAmounts.put(6,1000);access.fluidTotals=Collections.singletonMap(ACID,count*1000L);
        }
        ChainStock.Bag reservations()throws Exception {
            Field field=SerialRouteWorldPort.class.getDeclaredField("ancestorBag");field.setAccessible(true);
            return (ChainStock.Bag)field.get(port);
        }
        void waitForSupply()throws Exception {
            for(int i=0;i<250;i++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;
                Progress progress=port.step(feed,remaining);
                if(progress.blockage()!=null||progress.shortage()){break;}
            }
        }
        void run(int ticks)throws Exception {
            Field count=Progress.class.getDeclaredField("count");count.setAccessible(true);
            for(int tick=0;tick<ticks&&remaining>0;tick++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;
                Progress progress=port.step(feed,remaining);
                if(progress.blockage()!=null||progress.shortage()){throw new AssertionError("意外阻断 "+progress.blockage());}
                remaining-=count.getLong(progress);
            }
        }
    }

    private static void exactSourceCombination()throws Exception {
        Scenario s=new Scenario(1000,true,false);
        s.bucket(4,700);s.bucket(5,500);s.bucket(6,500);
        s.run(600);
        check(s.remaining==0&&s.access.fluidByPort.get(3)==2000&&!s.access.drainedSlots.contains(4),
                "700 不应抢在 500+500 的精确组合之前 "+s.access.movedFluidAmounts);
    }

    private static void directStep()throws Exception {
        Scenario s=new Scenario(1500,false,false);
        s.cells(1);s.access.bag.set(7,new Stack("filled-step",1,64,64));
        s.access.fixedCarriers.add(7);s.access.carrierAmounts.put(7,1000);s.access.carrierMultiples.put(7,500);
        s.access.fluidTotals=Collections.singletonMap(ACID,2000L);
        s.run(500);
        check(s.remaining==0&&s.exchanges==0&&s.access.movedFluidAmounts.equals(Arrays.asList(1000,500)),
                "不能排1mB仍能直接按500mB步长精确排液");
    }

    private static void borrowWholeBucket()throws Exception {
        Scenario s=new Scenario(500,true,true);s.receiver();
        s.access.fixedCarriers.add(0);s.access.carrierAmounts.put(0,0);s.access.carrierCapacities.put(0,1000);
        s.access.values.put(s.store.physicalSlotId(),new Stack("empty",2,64,64));
        s.access.storedFillCapacity.put("empty",1000);s.access.storedFixed=true;
        s.run(600);
        check(s.remaining==0&&s.exchanges==1&&s.access.values.get(s.store.physicalSlotId()).count==1,
                "精确取液无解时可从授权仓借一只整装桶，再预演和换装");
    }

    private static void fixedCellsNeedOneExchange()throws Exception {
        Scenario s=new Scenario(2500,false,false);
        s.cells(3);s.receiver();
        for(int i=0;i<120&&s.access.fluidGate==null;i++){s.access.sequence++;s.port.step(s.feed,s.remaining);}
        check(s.access.fluidGate!=null,"应准备换装");
        for(int i=0;i<4;i++){s.access.sequence++;s.port.step(s.feed,s.remaining);}
        check(s.exchanges==0&&s.access.fluidWrites==0&&s.access.bag.get(6).count==3,"写前记录未确认时背包和机器不变");
        s.run(500);
        check(s.remaining==0&&s.exchanges==1&&s.access.movedFluidAmounts.equals(Arrays.asList(1000,1000,500)),
                "三件固定硫酸单元只投2500mB "+s.access.movedFluidAmounts);
        check("residual-500".equals(s.access.bag.get(8).item),"余液500mB保留在背包容器");
    }

    private static void preferDirectTransfer()throws Exception {
        Scenario s=new Scenario(2500,false,false);
        s.cells(3);s.receiver();
        s.access.bag.set(4,new Stack("filled-500",1,64,64));s.access.carrierAmounts.put(4,500);
        s.run(500);
        check(s.remaining==0&&s.exchanges==0&&s.access.bag.get(6).count==1,"能精确凑量时不换装");
    }

    private static void borrowReceiver()throws Exception {
        Scenario s=new Scenario(500,false,true);s.cells(1);
        s.access.values.put(s.store.physicalSlotId(),new Stack("receiver",2,64,64));
        s.access.storedFillCapacity.put("receiver",1000);s.access.delayWalk=true;
        s.run(600);
        check(s.remaining==0&&s.exchanges==1&&s.access.actions.equals(Collections.singletonList("TAKE"))
                &&s.access.values.get(s.store.physicalSlotId()).count==1,"从授权仓只借一只换装容器");
    }

    private static void protectReservedReceiver()throws Exception {
        Scenario s=new Scenario(500,false,false);s.cells(1);s.receiver();
        s.reservations().items.put("receiver",1L);
        s.waitForSupply();
        check(s.exchanges==0&&s.access.fluidWrites==0&&"receiver".equals(s.access.bag.get(8).item),
                "其他节点保留的整件容器不能换装");
    }

    private static void protectReservedTank()throws Exception {
        Scenario s=new Scenario(500,true,false);s.bucket(6,1000);s.receiver();
        s.reservations().holdFluid(ChainStock.inputKey(new Address("world",0,3,4,0,1),ACID,false),2500);
        s.waitForSupply();
        check(s.access.fluidWrites==0&&s.access.fluidByPort.get(3)==3000,"储罐剩余可用量500mB时禁止占用另外500mB预留");
    }

    private static void preferExactTankAmount()throws Exception {
        Scenario s=new Scenario(500,true,false);s.bucket(4,1000);s.bucket(6,500);s.receiver();
        s.run(600);
        check(s.remaining==0&&s.access.movedFluidAmounts.equals(Arrays.asList(500,500))&&s.exchanges==0,
                "储罐存在可精确取液单件时不超取换装");
    }

    private static void overdrawRequiresSplit()throws Exception {
        Scenario s=new Scenario(500,true,false);s.bucket(6,1000);
        s.waitForSupply();
        check(s.splitChecks>0&&s.access.fluidWrites==0&&s.access.fluidByPort.get(3)==3000,
                "未核实接收器前不能超取整桶");
    }

    private static void overdrawSmallestUnit()throws Exception {
        Scenario s=new Scenario(500,true,false);s.bucket(4,1500);s.bucket(6,1000);s.receiver();
        s.run(600);
        check(s.remaining==0&&s.access.fluidByPort.get(3)==2000&&s.access.fluidByPort.get(2)==500
                &&s.access.movedFluidAmounts.equals(Arrays.asList(1000,500))&&s.exchanges==1
                &&"residual-500".equals(s.access.bag.get(8).item),"超取最小整份，余量不进入机器 "+s.access.movedFluidAmounts);
    }

    private static void overdrawBorrowsReceiverFirst()throws Exception {
        Scenario s=new Scenario(500,true,true);s.bucket(6,1000);
        s.access.values.put(s.store.physicalSlotId(),new Stack("receiver",2,64,64));
        // 这只接收器只允许整份装入，装好后支持分量排出。
        s.access.storedFillCapacity.put("receiver",1000);s.access.storedFixed=true;s.access.delayWalk=true;
        s.run(600);
        check(s.remaining==0&&s.exchanges==1&&s.access.actions.equals(Collections.singletonList("TAKE"))
                &&s.access.movedFluidAmounts.equals(Arrays.asList(1000,500))
                &&s.access.values.get(s.store.physicalSlotId()).count==1,"先借接收器，再超取一桶并精确投料");
    }

    private static void unknownExchangeDoesNotRetry()throws Exception {
        Scenario s=new Scenario(500,false,false);s.cells(1);s.receiver();s.failAfterExchange=true;
        try{s.run(200);throw new AssertionError("换装后未知回执必须停下");}
        catch(IllegalStateException expected){check(s.exchanges==1&&s.port.hasPending(),"保留换装在途记录");}
        try{s.run(1);throw new AssertionError("禁止重发在途换装");}
        catch(IllegalStateException expected){check(s.exchanges==1&&s.access.fluidWrites==0,"未知换装不重复执行");}
    }

    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
}
