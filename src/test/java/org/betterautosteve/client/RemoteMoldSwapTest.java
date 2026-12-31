package org.betterautosteve.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 旧模具只可按同一物理槽的已有身份和原授权面整栈取回。 */
public final class RemoteMoldSwapTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String SCOPE="nei-group:00000000-0000-0000-0000-000000000001";
    private static Stack stack(String id,int n){return new Stack(n==0?null:id,n,64,64);}
    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}}
    private static RemoteOp.Result receipt(long moved,Map<Integer,Stack> slots,Stack... bag){
        return new RemoteOp.Result(Arrays.asList(bag),slots,Collections.emptyMap(),Collections.emptyMap(),moved,null);
    }
    private static RemoteOp next(RemoteSchedule schedule,Kind kind){
        RemoteOp op=schedule.next();
        check(op!=null&&op.kind==kind,"预期 "+kind+" 实际 "+(op==null?"空":op.kind));
        return op;
    }
    private static final Endpoint SLOT=Endpoint.inventory("world",0,8,4,0,3,0,1);
    private static final Endpoint OLD=SLOT.inventorySlot(3,0,2);
    private static final String OTHER="nei-group:00000000-0000-0000-0000-000000000019";
    private static Job job(String scope,String id,Endpoint at){
        Endpoint input=SLOT.inventorySlot(3,1,1),out=SLOT.inventorySlot(3,2,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","made",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap(id,1L),1,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList("made"),Collections.emptyMap());
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(input,"raw"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(out,"made"),Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("setup","in","out"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"made",1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(
                        0,"press",Collections.singletonMap(id,at),"setup")));
        ExecutionPlan plan=ExecutionPlan.compile("machine",Collections.singletonList(recipe),Collections.singletonList(0));
        return new Job(scope,plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
    }
    private static final Job ROOT=job(SCOPE,"mold",SLOT);
    private static final Stack RAW=stack("raw",1),MOLD=stack("mold",1),PRIOR=stack("old",3),EMPTY=stack(null,0);
    private static RemoteSchedule scan(List<Job> jobs,Stack actual,boolean enough){
        RemoteSchedule schedule=new RemoteSchedule(jobs,Collections.emptyMap(),Collections.emptyMap());
        for(int i=0;i<12&&!schedule.initialStockReady();i++){
            RemoteOp op=schedule.next();
            if(op.kind==Kind.BAG){schedule.accept(receipt(0,Collections.emptyMap(),RAW,enough?MOLD:EMPTY));}
            else{
                check(op.kind==Kind.READ,"核验期间不能写入");
                Map<Integer,Stack> slots=new LinkedHashMap<>();
                for(int slot:op.readSlots){slots.put(slot,slot==0?actual:EMPTY);}
                schedule.accept(receipt(0,slots));
            }
        }
        check(schedule.initialStockReady(),"应完成盘点");
        return schedule;
    }
    private static void swap(RemoteSchedule schedule,boolean changed){
        check(schedule.reportStock().poll(ROOT,new ChainStock(),0).needs.isEmpty(),"旧件已授权，且本次新件充足");
        RemoteOp read=next(schedule,Kind.READ);
        check(read.item.side==2&&!read.automaticItemSide&&read.catalystSlots.equals(read.readSlots),"换模须先按原授权面核实");
        if(changed){
            try{schedule.accept(receipt(0,Collections.singletonMap(0,stack("old",2))));throw new AssertionError("旧件数量变化不得取回");}
            catch(IllegalStateException expected){check(schedule.next()==null,"变化时停止");}
            return;
        }
        schedule.accept(receipt(0,Collections.singletonMap(0,PRIOR)));
        RemoteOp old=next(schedule,Kind.RETURN);
        check(old.amount==3&&old.inputCleanup&&"old".equals(old.identity)&&old.item.side==2,"只按原面退回整栈旧件");
        schedule.accept(receipt(3,Collections.singletonMap(0,EMPTY),RAW,MOLD,PRIOR));
        RemoteOp install=next(schedule,Kind.INSTALL);
        check(install.installed==0&&install.amount==1&&"mold".equals(install.identity),"旧件不抵扣新模具");
        schedule.accept(receipt(1,Collections.singletonMap(0,MOLD),RAW,PRIOR));
        next(schedule,Kind.READ);schedule.accept(receipt(0,Collections.singletonMap(0,MOLD)));
        next(schedule,Kind.FEED);schedule.accept(receipt(1,Collections.emptyMap(),PRIOR));
        Stack product=stack("made",1);
        next(schedule,Kind.COLLECT);schedule.accept(receipt(1,Collections.emptyMap(),PRIOR,product));
        RemoteOp returned=next(schedule,Kind.RETURN);
        check(!returned.inputCleanup&&returned.amount==1&&"mold".equals(returned.identity),"收货后只退本批新模具");
        schedule.accept(receipt(1,Collections.singletonMap(0,EMPTY),PRIOR,product,MOLD));
        check(schedule.next()==null&&schedule.done(),"不得重复退件或投料");
    }
    private static void denied(RemoteSchedule schedule){
        try{schedule.reportStock().poll(ROOT,new ChainStock(),0);throw new AssertionError("未授权不得退件");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("未授权"),"应说明旧件未授权");}
    }
    private static void saved()throws Exception{
        Path folder=Files.createTempDirectory("remote-saved-mold");
        ExecutorService files=Executors.newSingleThreadExecutor();
        try{
            SavedCatalystTest.save(folder,OLD,"old");
            RemoteSchedule schedule=scan(Collections.singletonList(ROOT),PRIOR,true);
            RemoteScheduleStock stock=schedule.stock;
            stock.findSavedMolds(folder,Collections.emptySet(),files);
            check(!stock.findingMolds(),"不读取已删除的书签");
            denied(schedule);
            stock.findSavedMolds(folder,SavedCatalystTest.SCOPES,files);
            check(stock.findingMolds(),"未完成查询时不能放行预检");
            files.submit(()->{}).get(10,TimeUnit.SECONDS);
            check(stock.savedMoldsReady()&&schedule.reportStock().poll(ROOT,new ChainStock(),0).needs.isEmpty(),"已保存的同槽旧件允许退回");
            RemoteOp read=next(schedule,Kind.READ);
            check(!read.automaticItemSide&&read.item.side==2,"已保存旧件仅按原面退回");
            schedule.accept(receipt(0,Collections.singletonMap(0,PRIOR)));
            RemoteOp old=next(schedule,Kind.RETURN);
            SavedCatalystTest.save(folder,OLD,"different");
            try{
                if(!stock.recheckMold(old,folder,SavedCatalystTest.SCOPES,files)){
                    files.submit(()->{}).get(10,TimeUnit.SECONDS);
                    stock.recheckMold(old,folder,SavedCatalystTest.SCOPES,files);
                }
                throw new AssertionError("原授权变化不得继续");
            }catch(IllegalStateException expected){check(expected.getMessage().contains("授权"),"撤销书签后保留旧件");}
        }finally{files.shutdownNow();}
    }
    private static void inconsistent(List<Job> jobs){
        RemoteSchedule schedule=new RemoteSchedule(jobs,Collections.emptyMap(),Collections.emptyMap());
        next(schedule,Kind.BAG);schedule.accept(receipt(0,Collections.emptyMap()));
        next(schedule,Kind.READ);
        Map<Integer,Stack> slots=new LinkedHashMap<>();slots.put(0,PRIOR);slots.put(2,EMPTY);
        schedule.accept(receipt(0,slots));
        next(schedule,Kind.READ);
        try{schedule.accept(receipt(0,Collections.singletonMap(0,stack("old",2))));throw new AssertionError("同一槽不同面读数变化不能接受");}
        catch(IllegalStateException expected){check(schedule.next()==null,"不一致时停止");}
    }
    public static void main(String[] args)throws Exception{
        List<Job> jobs=Arrays.asList(ROOT,job(OTHER,"old",OLD));
        saved();
        inconsistent(jobs);
        swap(scan(jobs,PRIOR,true),false);
        swap(scan(jobs,PRIOR,true),true);
        denied(scan(jobs,stack("old:nbt",1),true));
        denied(scan(Arrays.asList(ROOT,job(OTHER,"old",Endpoint.inventory("world",0,9,4,0,3,0,2))),PRIOR,true));
        ChainPreflight.Scan report=scan(jobs,PRIOR,false).reportStock().poll(ROOT,new ChainStock(),0);
        check(report.needs.size()==1&&report.needs.get(0).row.amount==1,"新模具缺料须在退件前显示");
        System.out.println("RemoteMoldSwapTest passed");
    }
}
