package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime.Slot;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 预检和链接任务执行必须对同一件装液容器给出相同可用量。 */
public final class ChainCarrierRemainderTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String WATER="5:water:null";
    private static final Endpoint SOURCE=Endpoint.inventory("world",0,6,4,0,2,0,1);
    private static final Endpoint SECOND=SOURCE.inventorySlot(2,1,1);
    private static int checks;
    private ChainCarrierRemainderTest(){}
    private static void check(boolean ok,String why){
        if(!ok){throw new AssertionError(why);}
        checks++;
    }
    public static void main(String[] args)throws Exception{
        mixedCarrierReservations();
        layeredReservations();
        splitAcrossAncestors();
        run(1,0,72,144,true,0);
        run(1,0,72,145,true,1);
        run(1,0,72,144,false,144);
        run(2,0,250,182,true,0);
        run(64,36,7200,14400,true,0);
        run(64,36,7200,14401,true,1);
        run(64,36,7200,14400,false,144);
        System.out.println("ChainCarrierRemainderTest: "+checks+" checks passed");
    }
    private static void mixedCarrierReservations(){
        for(boolean partial:new boolean[]{false,true}){
            ChainStock ledger=new ChainStock();
            ChainStock.View view=new ChainStock.View(ledger);
            view.item(ledger,"large","largeCell",1,new Contents(WATER,1000,false));
            view.item(ledger,"small","smallCell",2,new Contents(WATER,partial?300:250,partial));
            check(view.reserve(ledger,WATER,true,500)==0,"首树可精确取得 500 mB");
            check(ledger.carried.heldItem("large","largeCell")==0&&ledger.carried.heldItem("small","smallCell")==2,
                    "不应因先看见 1000 mB 固定件就连同尾液一起预留");
            check(view.reserve(ledger,WATER,true,1000)==0,"后续分支可取得完整 1000 mB");
            check(view.reserve(ledger,WATER,true,101)==(partial?1:101),"只有动态容器实际剩余的液体可跨分支使用");
        }
        ChainStock mixed=new ChainStock();
        ChainStock.View prior=scan(mixed,1,0,new Contents(WATER,216,true));
        check(prior.reserve(mixed,WATER,true,72)==0,"先占用动态载体中的 72 mB");
        ChainStock.View branch=new ChainStock.View(mixed);
        branch.item(mixed,"first","firstCell",1,new Contents(WATER,400,false));
        branch.item(mixed,"second","secondCell",1,new Contents(WATER,500,false));
        branch.item(mixed,SOURCE.physicalSlotId(),"cell",1,new Contents(WATER,216,true));
        check(branch.reserve(mixed,WATER,true,600)==0&&mixed.carried.heldItem("first","firstCell")==0,
                "动态余量仅 144 mB，应选 500 + 100，不能选 400 + 200");
        check(branch.reserve(mixed,WATER,true,444)==0&&branch.reserve(mixed,WATER,true,1)==1,
                "下一分支只能取得 400 + 44 mB");
        ChainStock many=new ChainStock();
        ChainStock.View slots=new ChainStock.View(many);
        for(int i=0;i<257;i++){slots.item(many,"large"+i,"largeCell",1,new Contents(WATER,1000,false));}
        slots.item(many,"small","smallCell",2,new Contents(WATER,250,false));
        check(slots.reserve(many,WATER,true,500)==0&&many.carried.heldItem("small","smallCell")==2,
                "大量超出缺口的固定件不应占用精确组合预算");
        ChainStock ledger=new ChainStock();
        ChainStock.View view=new ChainStock.View(ledger);
        view.backpack(ledger,"bag0","fixed",3,new Contents(WATER,1000,false));
        check(view.reserve(ledger,WATER,true,2500)==0&&ledger.carried.fluids.get(WATER)==3000,
                "需要换装时仍预留整件，不能提前借出尚未产生的 500 mB");
        check(view.reserve(ledger,WATER,true,500)==500,"换装前不能跨任务重复抵扣固定件");
        ChainStock actual=new ChainStock();
        ChainStock.View after=new ChainStock.View(actual);
        after.backpack(actual,"bag1","remainder",1,new Contents(WATER,500,true));
        check(after.reserve(actual,WATER,true,500)==0&&after.reserve(actual,WATER,true,500)==500,
                "确认换装后按实盘把余液计入一次");
    }
    private static void splitAcrossAncestors(){
        Contents contents=new Contents(WATER,216,true);
        ChainStock root=new ChainStock();
        check(scan(root,2,0,contents).reserve(root,WATER,true,150)==0,"祖父预留 150");
        ChainStock parent=root.copy();
        check(scan(parent,2,0,contents).reserve(parent,WATER,true,100)==0,"父层预留 100");
        ChainStock.Bag older=root.carried.storageAfter(new ChainStock.Bag());
        ChainStock.Bag newer=parent.carried.storageAfter(root.carried);
        ChainStock.Bag active=new ChainStock.Bag();
        active.include(older);active.include(newer);
        Slot row=new Slot(SOURCE,"cell",2,64,64);
        check(active.heldItems(row)==2&&active.shareable(row,contents)==182,"孙层只可取 182 mB");
        String slot=SOURCE.physicalSlotId();
        Map<Long,Long> balances=active.confirmedTake(slot,"cell",1);
        older.syncTake(slot,"cell",balances);
        newer.syncTake(slot,"cell",balances);
        newer.syncTake(slot,"cell",balances);
        check(older.fluids.isEmpty()&&newer.fluids.getOrDefault(WATER,0L)==34,"较晚份额应移入背包 34 mB，仅迁入一次");
        Slot remaining=new Slot(SOURCE,"cell",1,64,64);
        ChainStock.Bag next=new ChainStock.Bag();
        next.include(older);next.include(newer);
        check(next.heldItems(remaining)==1&&next.fluids.get(WATER)==34,"未来兄弟应保留仓储 216、背包 34");
        check(next.shareable(remaining,contents)==0,"同级不能再用父份");
        check(older.shareable(remaining,contents)+next.fluids.get(WATER)==100,"父层恢复可用的 66 + 34 mB");
    }
    private static void layeredReservations(){
        Contents contents=new Contents(WATER,216,true);
        ChainStock ledger=new ChainStock();
        ChainStock.View root=scan(ledger,2,0,contents);
        check(root.reserve(ledger,"cell",false,1)==0,"预留一整件");
        check(root.reserve(ledger,WATER,true,72)==0,"根任务预留 72");
        ChainStock.Bag rootHeld=ledger.carried.storageAfter(new ChainStock.Bag());
        ChainStock child=ledger.copy();
        check(scan(child,2,0,contents).reserve(child,WATER,true,60)==0,"中层从同一件预留 60");
        ChainStock.Bag actual=new ChainStock.Bag();
        actual.copyFrom(rootHeld);actual.include(child.carried.after(ledger.carried));
        Slot row=new Slot(SOURCE,"cell",2,64,64);
        check(actual.heldItems(row)==2&&actual.shareable(row,contents)==84,"预留总和只能舍入一次");
        check(actual.shareable(new Slot(SECOND,"cell",2,64,64),contents)==0,"其它槽不能套用余液额度");
        check(actual.shareable(new Slot(SOURCE,"cell",1,64,64),contents)==0,"库存减少时保护整件");
        check(actual.shareable(row,new Contents(WATER,216,false))==0,"现场已不允许分量排液");
        check(actual.shareable(row,new Contents(WATER,144,true))==0,"现场容量变化");
        check(actual.shareable(row,new Contents("3:oil:null",216,true))==0,"流体变化");
        actual.confirmedTake(SOURCE.physicalSlotId(),"cell",2);
        check(actual.fluids.isEmpty(),"未取到共享件时不得预扣背包");
        actual.confirmedTake(SOURCE.physicalSlotId(),"cell",1);
        actual.confirmedTake(SOURCE.physicalSlotId(),"cell",1);
        check(actual.heldItems(row)==1&&actual.fluids.get(WATER)==132,"取走共享件后按实物回执保护余量，不重复扣");
        check(rootHeld.heldItems(row)==2&&rootHeld.fluids.isEmpty(),"分支副本不能改写原预留");
        ChainStock.Bag limits=actual.limits(Collections.singletonList(new Stack("residue",1,64,64)),
                Collections.singletonMap("residue",new Contents(WATER,132,true)));
        check(limits.items.get("residue")==1&&limits.fluids.get(WATER)==132,"余液不得作为整件再投");
    }
    private static ChainStock.View scan(ChainStock ledger,int first,int second,Contents contents){
        ChainStock.View v=new ChainStock.View(ledger);
        v.item(ledger,SOURCE.physicalSlotId(),"cell",first,contents);
        if(second>0){v.item(ledger,SECOND.physicalSlotId(),"cell",second,contents);}
        return v;
    }
    private static void run(int first,int second,long reserved,long need,boolean partial,long gap)throws Exception{
        Contents contents=new Contents(WATER,216,partial);
        ChainStock ledger=new ChainStock();
        ChainStock.Bag initial=new ChainStock.Bag();
        boolean nested=reserved==250;
        ChainStock.Bag older=new ChainStock.Bag();
        if(nested){
            check(scan(ledger,first,second,contents).reserve(ledger,WATER,true,150)==0,"祖父预留 150");
            older.copyFrom(ledger.carried);initial.copyFrom(ledger.carried);
        }
        check(scan(ledger,first,second,contents).reserve(ledger,WATER,true,nested?100:reserved)==0,"父树可预留");
        ChainStock.Bag parentStorage=ledger.carried.storageAfter(initial);
        ChainStock.Bag later=new ChainStock.Bag();later.include(older);later.includeParent(parentStorage);
        ChainStock.View view=scan(ledger,first,second,contents);
        check(view.items.getOrDefault("cell",0L)==first+second-(reserved+215)/216,"共用载体不得再作为整件领用");
        check(view.reserve(ledger.copy(),WATER,true,need)==gap,"预检余量不正确");

        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        int runs=need==14400?50:1;
        long perRun=need/runs;
        a.realFluid=true;a.fluidTotals=Collections.emptyMap();a.autoProduce=false;a.fluidTankCapacity=runs>1?2880:32000;
        a.knownCarrierContents.put("cell",contents);
        a.values.put(SOURCE.physicalSlotId(),new Stack("cell",first,64,64));
        if(second>0){a.values.put(SECOND.physicalSlotId(),new Stack("cell",second,64,64));}
        Endpoint slot=Endpoint.inventory("world",0,4,4,0,2,0,1);
        GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,4,4,0,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"root","raw",runs,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap(WATER,perRun),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("test",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(slot,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(tank,WATER),SerialRecipeConfiguration.Capacity.fluid(a.fluidTankCapacity));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"root",Arrays.asList("fluid","item"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_INPUT,WATER,perRun,null,tank),
                new SerialRoute.Node("item",SerialRoute.Kind.ITEM_OUTPUT,"raw",1,slot,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        StationBindings storage=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(SOURCE,2,Arrays.asList(0,1));
        SerialRouteWorldPort parent=new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",storage);
        ChainStock.Bag future=new ChainStock.Bag();future.includeParent(parentStorage);future.include(older);
        ChainStock.Bag futureParentOnly=new ChainStock.Bag();futureParentOnly.includeParent(parentStorage);
        Map<String,ChainStock.Bag> reservations=new LinkedHashMap<>();
        reservations.put("active",later);reservations.put("waiting",future);reservations.put("alias",future);
        reservations.put("older",older);reservations.put("futureParentOnly",futureParentOnly);
        parent.trackReservations(reservations);
        SerialRouteWorldPort waiting=new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",storage,
                SerialRouteRun.Missing.preflight("raw",false,runs,runs));
        waiting.inheritSupplyStock(parent,future);
        SerialRouteWorldPort child=new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",storage,
                SerialRouteRun.Missing.preflight("raw",false,runs,runs));
        child.inheritSupplyStock(parent,later);
        SerialRouteRun run=new SerialRouteRun(route,child);
        long produced=0;
        for(int tick=0;tick<5000&&run.running()&&run.missing()==null;tick++){
            if(a.fluidGate!=null){a.fluidGate.complete(null);}
            if(a.fluidAmount==(runs>1?2880:need)&&!child.hasPending()){
                produced+=a.fluidAmount;a.fluidAmount=0;
                a.values.put(slot.physicalSlotId(),new Stack("raw",runs>1?10:1,64,64));
                // FakeAccess 没有原生合堆适配器，批间仅把已返还的同种空壳按 64 件合起来。
                int empty=0;
                for(int i=0;i<a.bag.size();i++){
                    Stack shell=a.bag.get(i);
                    if("empty".equals(shell.item)){empty+=shell.count;a.bag.set(i,new Stack(null,0,64,64));}
                }
                for(int i=0;i<a.bag.size()&&empty>0;i++){
                    if(a.bag.get(i).count==0){
                        int count=Math.min(64,empty);empty-=count;
                        a.bag.set(i,new Stack("empty",count,64,64));
                    }
                }
                check(empty==0,"空壳必须守恒");
            }
            a.sequence++;run.tick();
        }
        if(gap>0){
            check(future.fluids.isEmpty(),"受阻前不能把尚在仓储的预留移到背包");
            check(run.missing()!=null&&run.missing().amount==gap&&a.fluidWrites==0&&a.actions.isEmpty(),
                    "缺口应在取料前报告 "+gap+" "+run.status());
            return;
        }
        check("COMPLETED".equals(run.status().get("phase"))&&!child.hasPending(),"链接任务必须实际完成 "+run.status());
        check(produced==need&&a.fluidAmount==0,"应准确投入 "+need+" mB，实投 "+(produced+a.fluidAmount)+" "+run.status()+" "+a.actions);
        long stored=a.values.get(SOURCE.physicalSlotId()).count*216L;
        if(second>0){stored+=a.values.get(SECOND.physicalSlotId()).count*216L;}
        long carried=a.pollGoalFluid(slot,a.bag).getOrDefault(WATER,0L);
        check(stored+carried==reserved,"余液和仓储应完整保留父树预留 "+stored+" "+carried);
        check(future.fluids.getOrDefault(WATER,0L)==carried,"未来兄弟的同一预留应且仅应迁入一次");
        check(parentStorage.fluids.getOrDefault(WATER,0L)==carried,"共享父份只能迁入一次");
        ChainStock.Bag rechecked=new ChainStock.Bag();
        rechecked.fluids.put(WATER,carried);
        rechecked.includeBranch(future,Collections.singletonMap(WATER,carried));
        check(rechecked.fluids.get(WATER)==carried,"父任务已实盘认领时，兄弟任务不能重复预留");
        java.lang.reflect.Field field=SerialRouteWorldPort.class.getDeclaredField("ancestorBag");
        field.setAccessible(true);
        ChainStock.Bag postponed=(ChainStock.Bag)field.get(waiting);
        check(postponed.fluids.getOrDefault(WATER,0L)==carried,"已挂起的兄弟端口必须同步保护余液");
        check(postponed.heldItem(SOURCE.physicalSlotId(),"cell")==stored/216,"仓储不可重复预留已移入背包的零头");
        SerialRouteWorldPort late=new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",storage,
                SerialRouteRun.Missing.preflight("raw",false,1,1));
        ChainStock.Bag inherited=new ChainStock.Bag();inherited.include(older);inherited.include(futureParentOnly);
        late.inheritSupplyStock(parent,inherited);
        check(((ChainStock.Bag)field.get(late)).fluids.getOrDefault(WATER,0L)==carried,"后启动的兄弟同样保护余量");
        if(nested){
            SerialRouteRun next=new SerialRouteRun(route,late);
            int actions=a.actions.size(),writes=a.fluidWrites;
            for(int tick=0;tick<300&&next.running()&&next.missing()==null;tick++){a.sequence++;next.tick();}
            check(next.missing()!=null&&next.missing().amount==182&&next.missing().fluid,
                    "新兄弟应实际查到可用零，不得把背包的 34 mB 当作可用 "+next.status());
            check(actions==a.actions.size()&&writes==a.fluidWrites,"不能对已预留的仓储和背包执行转移");
        }
    }
}
