package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime.FluidCarrierSelection;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 储罐有货并不代表同一入口能同时备齐足量的流体。 */
public final class SourceCarrierCapacityTest {
    private static final Map<String,Long> NONE=Collections.emptyMap();
    private static int checks;

    public static void main(String[] args)throws Exception {
        List<Stack> bag=bag();
        List<FluidCarrierSelection> slots=slots();
        bag.set(0,stack("cell",3));
        slots.set(0,probe("cell","water",1000,true));
        Map<String,Long> held=Collections.singletonMap("cell",1L);
        check(SourceCarrierCapacity.reserve(bag,slots,held,3000)==2000,"保留整件原料，三桶只可装两桶");
        check(bag.get(0).count==3&&bag.get(1).count==0,"不足时不修改模拟背包");
        check(SourceCarrierCapacity.reserve(bag,slots,held,2000)==2000,"两桶水可合堆");
        check(bag.get(0).count==1&&bag.get(1).count==2&&"water".equals(bag.get(1).item),"保留原料并合堆新装的水");
        slots.set(0,probe("cell","oil",1000,true));
        check(SourceCarrierCapacity.reserve(bag,slots,held,1000)==0,"同时备液不可再借用已装水或已预留的单元");

        bag=bag();slots=slots();
        bag.set(0,stack("bucket",1));bag.set(1,stack("bucket",2));
        slots.set(0,probe("bucket","full",1000,false));slots.set(1,slots.get(0));
        check(SourceCarrierCapacity.reserve(bag,slots,Collections.singletonMap("bucket",1L),2000)==2000,
                "跨槽预留只扣一次");
        check(count(bag,"bucket")==1&&count(bag,"full")==2,"跨槽守恒");
        check(SourceCarrierCapacity.reserve(bag,slots,NONE,500)==0,"固定容器拒绝半桶，不能借用之前已装液的槽");

        bag=bag();slots=slots();
        bag.set(0,stack("small",2));slots.set(0,probe("small","filledSmall",1000,false));
        bag.set(1,stack("big",1));slots.set(1,probe("big","filledBig",1500,false));
        check(SourceCarrierCapacity.reserve(bag,slots,NONE,2500)==2500,"固定容器允许不同容量组合");
        check(count(bag,"filledBig")==1&&count(bag,"filledSmall")==1,"两种容器分别记账");

        bag=bag();slots=slots();
        bag.set(0,stack("partial",1));
        slots.set(0,new FluidCarrierSelection(stack("partial",1),600,600,true,true,false,stack("full",1),400));
        check(SourceCarrierCapacity.reserve(bag,slots,NONE,1000)==600,"续装只计可增加数量");
        check(SourceCarrierCapacity.reserve(bag,slots,NONE,350)==-1,"动态未验证尾量不能猜测");
        check(SourceCarrierCapacity.reserve(bag,slots,NONE,600)==600&&"full".equals(bag.get(0).item),
                "已试装的续装量可以原位替换");

        bag=bag();slots=slots();
        bag.set(0,stack("empty",2));slots.set(0,new FluidCarrierSelection(stack("empty",1),1000));
        check(SourceCarrierCapacity.reserve(bag,slots,NONE,3000)==2000,"返还身份未知也能识别上限");
        check(SourceCarrierCapacity.reserve(bag,slots,NONE,2000)==-1,"未知装液结果不得占位");
        check(bag.get(0).count==2,"证据不足不写预测");
        for(int i=1;i<36;i++){bag.set(i,stack("other",64));}
        slots.set(0,probe("empty","filled",1000,false));
        check(SourceCarrierCapacity.reserve(bag,slots,NONE,1000)==SourceCarrierCapacity.SPACE,"满包没有拆栈结果空间");
        bag.set(1,stack("filled",63));
        check(SourceCarrierCapacity.reserve(bag,slots,NONE,1000)==1000&&bag.get(1).count==64,
                "真实装液结果可以合堆时无需新空位");
        fullBackpackSource(true);
        fullBackpackSource(false);
        for(SourceCase scenario:SourceCase.values()){sourceRecovery(false,scenario);}
        sourceRecovery(true,SourceCase.EXACT);
        sourceRecovery(true,SourceCase.DYNAMIC);
        sourceRecovery(true,SourceCase.TOO_SMALL);
        System.out.println("SourceCarrierCapacityTest: "+checks+" checks passed");
    }

    private enum SourceCase { EXACT, NONE, FIXED_MISMATCH, DYNAMIC, TAIL_DENIED, SPLIT, SAME_TANK, OVERSIZED, TOO_SMALL, MIXED, SPARE }

    // 第一个槽受空间限制，后续槽跨多刻扫描。分别覆盖已开始的步骤和批次试排。
    private static void sourceRecovery(boolean grouped,SourceCase scenario)throws Exception {
        boolean partial=scenario==SourceCase.DYNAMIC||scenario==SourceCase.TAIL_DENIED;
        boolean split=scenario==SourceCase.SPLIT||scenario==SourceCase.SAME_TANK;
        boolean oversized=scenario==SourceCase.OVERSIZED;
        boolean small=scenario==SourceCase.TOO_SMALL,mixed=scenario==SourceCase.MIXED;
        boolean spare=scenario==SourceCase.SPARE;
        int capacity=split?576:mixed?700:scenario==SourceCase.EXACT||oversized||small||spare?1152:scenario==SourceCase.NONE?0:1000;
        String fluid="14:molten.plastic:null",player="00000000-0000-0000-0000-000000000001";
        FakeAccess access=new FakeAccess();
        access.realFluid=true;access.combinationCarriers=true;access.fluidName="molten.plastic";
        access.fluidTotals=NONE;access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(3,2304);
        access.carrierCapacities.put(0,capacity);
        if(scenario==SourceCase.TAIL_DENIED){access.carrierMultiples.put(0,100);}
        if(!partial&&!mixed){access.fixedCarriers.add(0);}
        for(int i=1;i<35;i++){access.bag.set(i,stack("personal",64));}
        if(oversized){
            access.bag.set(1,stack("filled-2000",1));access.fixedCarriers.add(1);
            access.carrierAmounts.put(1,2000);access.fluidTotals=Collections.singletonMap(fluid,2000L);
        }
        BackpackLedger ledger=new BackpackLedger();
        if(spare){access.bag.set(35,stack("surplus",12));}
        List<Stack> before=new ArrayList<>(access.bag);
        access.bag.set(0,stack("empty",2));access.bag.set(35,stack("surplus",12));ledger.confirmed(before,access.bag);
        Address inlet=new Address("world",0,2,4,0,1),source=new Address("world",0,3,4,0,1);
        TaskConfiguration.Endpoint store=TaskConfiguration.Endpoint.inventory("world",0,8,4,0,1,0,1);
        TaskConfiguration.Endpoint out=TaskConfiguration.Endpoint.inventory("world",0,2,4,0,2,1,1);
        access.values.put(store.physicalSlotId(),stack("occupied",64));
        SerialRoute.Node feed=new SerialRoute.Node("plastic",SerialRoute.Kind.FLUID_INPUT,fluid,1152,null,inlet);
        SerialRoute.Node output=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",1,out,null);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"use","product",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap(fluid,1152L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("plastic",Collections.singletonList(recipe),Collections.singletonList(0));
        StationBindings saved=StationBindings.empty(plan,"world","episode",player,0)
                .putFluidPort(0,TaskConfiguration.Role.SOURCE,fluid,source).putStorageContainer(store,1);
        if(split||small||mixed){
            saved=saved.putFluidPort(0,TaskConfiguration.Role.SOURCE,fluid,new Address("world",0,
                    scenario==SourceCase.SAME_TANK?3:4,4,0,2));
            access.fluidByPort.put(3,mixed?700:576);access.fluidByPort.put(4,mixed?452:576);
        }
        SerialRoute route=new SerialRoute("world",player,0,Arrays.asList(feed,output));
        if(grouped){
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.fluidKey(inlet,fluid),SerialRecipeConfiguration.Capacity.fluid(4000));
            caps.put(SerialRecipeConfiguration.itemKey(out,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
            route=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                    new SerialRecipeConfiguration.Group(0,"use",Arrays.asList("plastic","out"),caps))));
        }
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        port.useStorage(new ChainStorage(Collections.singletonList(saved)));port.manageSpace(ledger);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<350&&run.running();tick++){access.sequence++;run.tick();}
        check(access.actions.isEmpty()&&access.fluidJournalWrites==0&&access.fluidWrites==0,"仓满时不得提前写入");
        if(scenario==SourceCase.NONE||scenario==SourceCase.FIXED_MISMATCH||scenario==SourceCase.TAIL_DENIED
                ||scenario==SourceCase.SAME_TANK||small){
            if(scenario==SourceCase.TAIL_DENIED){check(access.rejectedTailAmounts.contains(152),"必须实测 152 mB 尾量");}
            check(run.running()&&!port.spaceWaiting()&&run.status().toString().contains("容器"),
                    scenario+" 无法取齐 1152 mB 应继续等容器，不能误等腾位 "+run.status());
            return;
        }
        check(run.running()&&port.spaceWaiting()&&run.missing()==null,"应保留本轮等待可用仓位 "+run.status());
        access.values.remove(store.physicalSlotId());
        for(int tick=0;tick<800&&run.running();tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;run.tick();
        }
        Stack stored=access.values.get(store.physicalSlotId());
        check(access.actions.equals(Collections.singletonList("DEPOSIT"))&&stored!=null
                &&(spare?"empty".equals(stored.item)&&stored.count==1&&count(access.bag,"surplus")==12
                        :"surplus".equals(stored.item)&&stored.count==12)
                &&count(access.bag,"personal")== (oversized?33:34)*64
                &&(!oversized||count(access.bag,"filled-2000")==1),"只可暂存本轮余料或多余的空容器 "+run.status());
        List<Integer> expected=partial?Arrays.asList(1000,152,152,1000):mixed?Arrays.asList(700,452,452,700)
                :capacity==576?Arrays.asList(576,576,576,576):Arrays.asList(1152,1152);
        boolean drained=split||mixed?access.fluidByPort.get(3)==0&&access.fluidByPort.get(4)==0:access.fluidByPort.get(3)==1152;
        check(drained&&access.fluidAmount==1152&&run.running()&&"out".equals(run.status().get("nodeId"))
                &&SerialRuntimeJournal.evidence(access.file,"world").get("action")==null
                &&access.movedFluidAmounts.equals(expected),"按实际容器量取投，不得重投 "+access.movedFluidAmounts+run.status());
    }

    private static void fullBackpackSource(boolean matching)throws Exception {
        String water="5:water:null",player="00000000-0000-0000-0000-000000000001";
        FakeAccess access=new FakeAccess();
        access.realFluid=true;access.combinationCarriers=true;
        for(int slot=0;slot<36;slot++){access.bag.set(slot,stack("held",64));}
        access.bag.set(1,stack("empty",3));access.carrierCapacities.put(1,1000);
        int carried=matching?1000:750;
        access.bag.set(6,stack("filled-"+carried,1));access.carrierAmounts.put(6,carried);
        access.fluidTotals=Collections.singletonMap(water,(long)carried);
        access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(3,3000);
        Address inlet=new Address("world",0,2,4,0,1),source=new Address("world",0,3,4,0,1);
        SerialRoute.Node feed=new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,water,2000,null,inlet);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"use","product",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap(water,2000L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("water",Collections.singletonList(recipe),Collections.singletonList(0));
        StationBindings saved=StationBindings.empty(plan,"world","episode",player,0)
                .putFluidPort(0,TaskConfiguration.Role.SOURCE,water,source);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,
                new SerialRoute("world",player,0,Collections.singletonList(feed)),plan,"episode",saved);
        String reason=null;
        for(int i=0;i<500&&access.fluidReplaces==0&&reason==null;i++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;
            SerialRouteRun.Progress progress=port.step(feed,2000);
            reason=progress.blockage();
        }
        if(matching){
            check(access.fluidByPort.get(3)==2000&&access.bag.get(1).count==2&&access.bag.get(6).count==2,
                    "满包取液必须按真实结果合堆并保留源件，实际受阻原因 "+reason);
            check(access.fluidWrites==1&&access.drainedSlots.equals(Collections.singletonList(1)),
                    "储罐只取净缺量，且恰好执行一次");
        }else{
            check(reason==null&&access.fluidWrites==0&&access.fluidByPort.get(3)==3000&&access.bag.get(1).count==3,
                    "不同余量不能混堆，等待且不改变仓储和背包");
        }
    }

    private static List<Stack> bag(){return new ArrayList<>(Collections.nCopies(36,stack(null,0)));}
    private static List<FluidCarrierSelection> slots(){return new ArrayList<>(Collections.nCopies(36,null));}
    private static Stack stack(String item,int count){return new Stack(item,count,64,64);}
    private static FluidCarrierSelection probe(String before,String after,int amount,boolean partial){
        return new FluidCarrierSelection(stack(before,1),amount,amount,partial,true,false,stack(after,1));
    }
    private static long count(List<Stack> bag,String item){
        return bag.stream().filter(s->item.equals(s.item)).mapToLong(s->s.count).sum();
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
