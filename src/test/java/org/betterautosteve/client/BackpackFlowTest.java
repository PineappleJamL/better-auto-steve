package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.InventoryLogisticsAdapter;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 通过真实批次调度和写前文件验证腾位、停等及恢复。机器每次只容纳一份输入。 */
public final class BackpackFlowTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint IN=Endpoint.inventory("world",0,15,64,20,8,0,1);
    private static final Endpoint OUT=IN.inventorySlot(8,7,1);
    private static final Endpoint STORE=Endpoint.inventory("world",0,21,64,20,2,1,5);
    private static final Endpoint INPUT_ONLY=Endpoint.inventory("world",0,14,64,20,3,0,0);

    public static void main(String[] args)throws Exception {
        for(boolean shared:new boolean[]{false,true}){
            new Fixture(shared,64).complete();
            partial(shared);
        }
        // 物品端将装液容器作为普通产物入仓，流体端不能再沿用旧槽库存。
        Fixture cross=new Fixture(true,64);
        String water="5:water:null";
        ExecutionPlan.Node fluid=new ExecutionPlan.Node(0,"water",water,1000,1000,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),
                true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("fluid",Collections.singletonList(fluid),Collections.singletonList(0));
        org.betterautosteve.inventory.GenericFluidPort.Address tank=
                new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,25,64,20,1);
        Map<String,Capacity> bounds=new LinkedHashMap<>();
        bounds.put(SerialRecipeConfiguration.itemKey(IN,"raw"),Capacity.item(64,1));
        bounds.put(SerialRecipeConfiguration.fluidKey(tank,water),Capacity.fluid(4000));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"raw",1,IN,null),
                new SerialRoute.Node("water",SerialRoute.Kind.FLUID_OUTPUT,water,1000,null,tank)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"water",Arrays.asList("feed","water"),bounds))));
        SerialRouteWorldPort peer=new SerialRouteWorldPort(cross.access,()->cross.access.sequence,route,plan,"episode",null);
        StationBindings sideA=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(STORE.inventorySlot(2,0,STORE.side),2,Collections.singletonList(1));
        StationBindings sideB=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(STORE.inventorySlot(2,0,3),2,Collections.singletonList(1));
        peer.useStorage(new ChainStorage(Arrays.asList(sideA,sideB)));
        peer.shareLocations(cross.port);
        cross.complete();
        java.lang.reflect.Field stores=SerialRouteWorldPort.class.getDeclaredField("newCarrierStores");
        stores.setAccessible(true);
        cross.check(((java.util.Deque<?>)stores.get(peer)).size()==2,"物品入仓后须通知流体分支逐个复核两个授权面");
        Fixture retired=new Fixture(true,64);
        ChainStock.Bag old=new ChainStock.Bag();
        old.items.put("product",192L);
        retired.port.trackReservations(Collections.singletonMap("old-branch",old));
        SerialRouteWorldPort linked=new SerialRouteWorldPort(retired.access,()->retired.access.sequence,
                retired.port.batchRoute(),retired.port.batchPlan(),"episode",null);
        linked.inheritSupplyStock(retired.port,old);
        retired.waitForRoom();
        linked.discard();
        retired.complete();
        Fixture required=new Fixture(false,64);
        for(int i=0;i<200&&required.port.batchId()<0;i++){required.advance(1);}
        Map<String,Long> held=new LinkedHashMap<>();
        java.lang.reflect.Method protect=SerialRouteWorldPort.class.getDeclaredMethod("protectSpace",Map.class,java.util.Set.class,List.class);
        protect.setAccessible(true);
        protect.invoke(required.port,held,new java.util.HashSet<String>(),required.access.bag);
        required.check(held.getOrDefault("raw",0L)==1L,"本批只用一件时不得锁住全部同类物品");
        Fixture overlap=new Fixture(true,64);
        overlap.storage.excludeMachines(new SerialRoute("world",PLAYER,0,Collections.singletonList(
                new SerialRoute.Node("linked-in",SerialRoute.Kind.ITEM_INPUT,"other",1,STORE,null))));
        overlap.waitForRoom();
        overlap.check(overlap.frequency("DEPOSIT")==0,"其它链接的机器不能作为腾位目的地");
        Fixture unavailable=new Fixture(true,64);
        unavailable.storage.unavailable(STORE,"通用库存站点未加载");
        for(int i=0;i<300&&!unavailable.port.spaceReason().contains("未核实");i++){unavailable.advance(1);}
        unavailable.check(unavailable.port.spaceReason().contains("未核实"),"仓库未加载不能误报已满");
        unavailable.complete();
        Fixture full=new Fixture(true,64);
        full.access.values.put(STORE.physicalSlotId(),stack("other",64));
        full.waitForRoom();
        full.access.values.remove(STORE.physicalSlotId());
        full.complete();

        Fixture denied=new Fixture(true,64);
        denied.deny=true;
        denied.waitForRoom();
        denied.deny=false;
        denied.complete();

        Fixture oneWay=new Fixture(true,64,64,2,true);
        oneWay.complete();
        oneWay.check(oneWay.rejected>0&&oneWay.access.notAppliedReceipts==0,"预查拒绝的单向仓不应生成写前请求");

        Fixture noStore=new Fixture(true,64,64,2,true);
        noStore.deny=true;
        noStore.waitForRoom();
        noStore.check(noStore.rejected>0&&noStore.checkedStore&&noStore.port.spaceWaiting()
                &&noStore.access.journalActionIds.size()==noStore.access.actions.size(),"两仓均拒绝时只等待，不尝试实物存放");
        noStore.deny=false;
        noStore.advance(800); // 多仓待机轮转逐站退避，最长每站 600 刻。
        noStore.complete();

        Fixture revoked=new Fixture(true,63,1,2,true);
        revoked.revoke=true;
        revoked.access.holdNotApplied=true;
        revoked.advance(250);
        revoked.check(revoked.access.notAppliedFile!=null&&!revoked.checkedStore&&revoked.frequency("DEPOSIT")==0
                &&revoked.carried()==64,"未执行回执确认前不能切仓、搬运或扣减本轮份额");
        Map<String,Object> entry=SerialRuntimeJournal.evidence(revoked.access.file,"world");
        Map<?,?> receipt=(Map<?,?>)entry.get("receipt");
        revoked.check(entry.get("action")==null&&"NOT_APPLIED".equals(receipt.get("status"))
                &&revoked.rejectedId.equals(((Map<?,?>)receipt.get("request")).get("actionId")),"仅结清首次拒绝的原请求");
        revoked.access.notAppliedFile.complete(null);
        revoked.complete();
        revoked.check(revoked.access.notAppliedReceipts==1&&revoked.rejected==1,"写前拒绝应结清一次，不能反复尝试首仓");

        Fixture delayed=new Fixture(false,64);
        delayed.delay=true;
        delayed.advance(350);
        delayed.check(delayed.access.delayedConfirmation!=null&&delayed.frequency("DEPOSIT")==1
                &&delayed.frequency("COLLECT")==1&&delayed.run.running(),
                "存放回执尚未持久确认时不可提前使用空槽");
        delayed.access.delayedConfirmation.complete(null);
        delayed.complete();

        // 第一次收回的 63 件与玩家的 1 件合堆。只能存 63 件，原槽仍可接收下批产物。
        new Fixture(true,63).complete();

        Fixture personal=new Fixture(false,64);
        personal.access.bag.set(2,stack("private2",64));
        personal.advance(350);
        personal.check(personal.run.running()&&personal.run.missing()==null&&personal.carried()==64
                &&personal.frequency("DEPOSIT")==0&&personal.frequency("COLLECT")==0
                &&personal.frequency("FEED")<=1,"全部为原有物品时必须原处等待，不能转存或重复投料");
        personal.access.bag.set(2,stack(null,0));
        personal.complete();

        Fixture unknown=new Fixture(true,64);
        unknown.interrupt=true;
        unknown.advance(500);
        unknown.check("BLOCKED".equals(unknown.run.status().get("phase"))
                &&unknown.frequency("DEPOSIT")==1&&unknown.stored()==64
                &&SerialRuntimeJournal.needsReview(unknown.access.file,"world")
                &&SerialRuntimeJournal.evidence(unknown.access.file,"world").get("action")!=null,
                "存放已生效但没有回执时保留写前证据，不得重试");
        System.out.println("BackpackFlowTest passed: 18 scenarios");
    }

    private static void partial(boolean shared)throws Exception {
        // 一批 64 件已收 32 件。仓满期间保持机器中的余量和已收进度。
        Fixture half=new Fixture(shared,64,32,1);
        half.access.values.put(STORE.physicalSlotId(),stack("other",64));
        half.advance(350);
        half.check(half.run.running()&&half.access.actions.equals(Arrays.asList("FEED","COLLECT"))
                &&half.carried()==64&&half.access.values.get(OUT.physicalSlotId()).count==32,"已收半批时不得再投");
        half.access.values.remove(STORE.physicalSlotId());
        half.advance(500);
        half.check("COMPLETED".equals(half.run.status().get("phase"))
                &&half.access.actions.equals(Arrays.asList("FEED","COLLECT","DEPOSIT","COLLECT"))
                &&half.stored()==32&&half.carried()==64&&half.access.values.get(OUT.physicalSlotId()).count==0,
                "仓储恢复后只存本次 32 件，并收回余下半批");
    }

    private static Stack stack(String item,int count){return new Stack(item,count,64,64);}

    private static final class Fixture {
        final FakeAccess access=new FakeAccess();
        final SerialRouteRun run;
        final ChainStorage storage;
        final SerialRouteWorldPort port;
        final int unit,prior;
        boolean deny,interrupt,delay;
        final boolean inputOnly;
        boolean revoke,checkedStore;
        String rejectedId;
        int rejected;
        Fixture(boolean shared,int unit)throws Exception {this(shared,unit,unit==64?64:1,2);}
        Fixture(boolean shared,int unit,int prior,int batches)throws Exception {
            this(shared,unit,prior,batches,false);
        }
        Fixture(boolean shared,int unit,int prior,int batches,boolean inputOnly)throws Exception {
            this.inputOnly=inputOnly;
            this.unit=unit;this.prior=prior;
            access.delayWalk=true;access.autoProduce=false;access.recipeProduction=true;
            access.recipeOutput=OUT;access.recipeOutputCount=unit;
            access.values.put(IN.physicalSlotId(),new Stack(null,0,64,1));
            access.bag.set(0,stack("raw",3));
            access.bag.set(1,stack("product",prior));
            for(int i=prior==64?3:2;i<36;i++){access.bag.set(i,stack("private"+i,64));}
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","product",prior+batches*unit,unit,
                    Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("storage",Collections.singletonList(recipe),Collections.singletonList(0));
            Map<String,Capacity> limits=new LinkedHashMap<>();
            limits.put(SerialRecipeConfiguration.itemKey(IN,"raw"),Capacity.item(64,1));
            limits.put(SerialRecipeConfiguration.itemKey(OUT,"product"),Capacity.item(64,64));
            SerialRoute.Node input=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"raw",1,IN,null);
            SerialRoute.Node output=shared?SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                    Collections.singletonList(new SerialRoute.Resource(false,"product",unit)),
                    Collections.singletonList(OUT),Collections.emptyList()))
                    :new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",unit,OUT,null);
            SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(input,output)).withRecipes(
                    new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                            0,"press",Arrays.asList("feed","out"),limits))));
            StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0);
            if(inputOnly){saved=saved.putStorageContainer(INPUT_ONLY,3,Collections.singletonList(0));}
            saved=saved.putStorageContainer(STORE.inventorySlot(2,0,STORE.side),2,Collections.singletonList(1));
            port=new SerialRouteWorldPort(observeMoves(),()->access.sequence,route,plan,"episode",saved);
            storage=new ChainStorage(Collections.singletonList(saved));
            port.useStorage(storage);
            port.manageSpace(new BackpackLedger());
            run=new SerialRouteRun(route,port);
        }

        // 只拦截存放请求。原替身仍负责模拟实物、核验落盘顺序和生成回执。
        private SerialRouteWorldPort.Access observeMoves(){
            Class<SerialRouteWorldPort.Access> api=SerialRouteWorldPort.Access.class;
            return (SerialRouteWorldPort.Access)Proxy.newProxyInstance(api.getClassLoader(),new Class<?>[]{api},
                    (proxy,method,args)->{
                        TransferIntent move=args!=null&&args.length>0&&args[0] instanceof TransferIntent?(TransferIntent)args[0]:null;
                        boolean deposit=move!=null&&move.kind==TaskSession.Kind.DEPOSIT;
                        if(deposit){
                            boolean oneWay=inputOnly&&move.target.toData().equals(INPUT_ONLY.toData());
                            check((oneWay||move.target.toData().equals(STORE.toData()))&&"product".equals(move.item)
                                    &&carried()-move.count>=prior,"不能挪用个人数量或未授权仓槽");
                            TaskConfiguration scope=(TaskConfiguration)args[1];
                            List<?> reserved=(List<?>)args[3];
                            check(scope.bindings.stream().anyMatch(b->b.role==TaskConfiguration.Role.DEPOSIT
                                    &&b.endpoint.toData().equals(move.target.toData()))&&reserved.size()==36
                                    &&move.sourceReserved==((Integer)reserved.get(move.source.slot)).longValue()
                                    &&(prior==64||move.sourceReserved>=prior),"存放动作必须保留原生授权和私人份额");
                            if(oneWay){
                                if("pollAllowed".equals(method.getName())){
                                    if(!revoke){rejected++;return false;}
                                }else if("pollTransfer".equals(method.getName())){
                                    check(revoke&&move.toData().equals(access.durable.get("action")),"写前复核必须对应原请求");
                                    rejected++;rejectedId=move.actionId;
                                    throw new InventoryLogisticsAdapter.StorageRejectedException();
                                }
                            }else if("pollAllowed".equals(method.getName())){
                                checkedStore=true;
                                if(deny){return false;}
                            }
                            if(delay&&"pollTransfer".equals(method.getName())){access.delayConfirmation=true;}
                        }
                        Object result;
                        try{result=method.invoke(access,args);}
                        catch(InvocationTargetException failure){throw failure.getCause();}
                        if(deposit&&interrupt&&result!=null&&"pollTransfer".equals(method.getName())){
                            throw new IllegalStateException("实物已入仓，存放回执中断");
                        }
                        return result;
                    });
        }

        void advance(int ticks){
            for(int i=0;i<ticks;i++){access.sequence++;run.tick();}
        }
        int frequency(String action){return Collections.frequency(access.actions,action);}
        long carried(){return access.bag.stream().filter(s->"product".equals(s.item)).mapToLong(s->s.count).sum();}
        int stored(){
            Stack inStore=access.values.get(STORE.physicalSlotId());
            return inStore!=null&&"product".equals(inStore.item)?inStore.count:0;
        }
        void waitForRoom(){
            advance(350);
            check(run.running()&&run.missing()==null&&frequency("COLLECT")==1&&frequency("DEPOSIT")==0
                    &&frequency("FEED")<=2&&carried()==(unit==64?128:64),"容量不足须保留已收进度，不能当作缺料、重投或终止");
        }
        void complete()throws Exception {
            advance(600);
            check("COMPLETED".equals(run.status().get("phase"))&&frequency("COLLECT")==2
                    &&access.recipeFeeds.equals(Arrays.asList(1,1))&&access.bag.get(0).count==1
                    &&access.values.get(OUT.physicalSlotId()).count==0,"腾位后应收齐两批，不得重投");
            check(carried()+stored()==(unit==64?192:127)&&stored()==unit
                    &&frequency("DEPOSIT")==1,"仓中成品计入目标，保护原有同类物品");
            check(SerialRuntimeJournal.evidence(access.file,"world").get("action")==null
                    &&access.journalActionIds.size()==access.actions.size()+(revoke?1:0),"每笔搬运独立落盘，完成后无未确认动作");
        }
        void check(boolean ok,String reason){
            if(!ok){throw new AssertionError(reason+" "+run.status()+" "+access.actions);}
        }
    }
}
