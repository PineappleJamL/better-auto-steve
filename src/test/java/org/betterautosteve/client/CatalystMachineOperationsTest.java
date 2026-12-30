package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystLedger.Debt;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun.Progress;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CatalystMachineOperationsTest {
    private static final Stack EMPTY=new Stack(null,0,64,64);
    private static int checks;

    public static void main(String[] args)throws Exception {
        Fixture reused=new Fixture("old");
        check(!reused.prepare("old").finished()&&reused.prepare("old").finished(),"现成催化剂先记录本轮使用");
        check(reused.takes.isEmpty()&&reused.moves.isEmpty(),"机器现成件不去仓储或重装");
        reused.operations.requireInPlace(reused.stages.get("old"));
        reused.finish();
        check(reused.moves.equals(Collections.singletonList("take old 1"))&&reused.bag.get(0).item.equals("old"),
                "本轮使用的预装催化剂返回背包");

        Fixture relocated=new Fixture(null);
        relocated.bag.set(0,new Stack("new",1,64,64));relocated.reselections=1;relocated.ready();
        check(relocated.moves.equals(Collections.singletonList("install new 1"))&&relocated.bag.get(5).count==0
                &&"new".equals(relocated.machine.item),"开窗前来源换槽，重新选中实物且只安装一次");
        relocated.reselections=1;relocated.finish();
        check(relocated.moves.equals(Arrays.asList("install new 1","take new 1"))&&relocated.machine.count==0
                &&"private".equals(relocated.bag.get(0).item)&&"new".equals(relocated.bag.get(1).item)
                &&relocated.file.poll().debts.isEmpty(),"归还目标被占，未执行确认后重选空槽，不覆盖私人物品");

        Fixture busy=new Fixture("new");busy.ready();busy.reselections=10;
        Progress result=null;
        for(int tick=0;tick<8;tick++){
            result=busy.operations.returnCatalysts(busy.file.poll(),busy.file,busy);
            if(result.blockage()!=null){break;}
        }
        check(result.blockage()!=null&&result.blockage().contains("尚未取回模具")&&busy.reselections==6
                &&busy.machine.count==1&&busy.file.poll().debts.size()==1&&busy.moves.isEmpty(),"持续变化最多三次复核，不消除归还义务");

        Fixture swap=new Fixture("old");
        check(!swap.prepare("old").finished()&&swap.prepare("old").finished(),"先确认本轮曾使用的旧件");
        for(int tick=0;tick<12&&!swap.prepare("new").finished();tick++){ }
        check(swap.takes.equals(Collections.singletonList("new 1")),"只从共享仓储补实际缺量："+swap.takes);
        check(swap.moves.equals(Arrays.asList("take old 1","install new 1"))&&"new".equals(swap.machine.item),
                "新件齐备后先收旧件再装新件");
        swap.operations.requireInPlace(swap.stages.get("new"));
        swap.machine=EMPTY;
        try{swap.operations.requireInPlace(swap.stages.get("new"));throw new AssertionError("必须重新核对投料");}
        catch(IllegalStateException expected){checks++;}

        Fixture full=new Fixture("old");
        check(!full.prepare("old").finished()&&full.prepare("old").finished(),"本轮旧件尚待归还");
        Collections.fill(full.bag,new Stack("stone",64,64,64));
        full.bag.set(0,new Stack("new",1,64,64));
        check(!full.prepare("new").finished()&&full.moves.isEmpty()&&"old".equals(full.machine.item),
                "背包满时旧件留在机器里");

        Fixture unrelated=new Fixture("ore");
        unrelated.bag.set(0,new Stack("new",1,64,64));
        check(!unrelated.prepare("new").finished()&&unrelated.moves.isEmpty()&&"ore".equals(unrelated.machine.item),
                "同槽普通原料不被误取");
        candidateCatalysts();
        installedAlternativeTakesPriority();
        stackedCatalysts();
        repeatedCatalystWithSmallerLaterRequirement();
        separateMachineAndStorageTrips();
        System.out.println("CatalystMachineOperationsTest: "+checks+" checks passed");
    }

    private static void separateMachineAndStorageTrips()throws Exception {
        Fixture trip=new Fixture(null);
        trip.walk=true;
        trip.ready();
        check(trip.arrivals.equals(Arrays.asList("机器","仓储","机器"))
                &&trip.takes.equals(Collections.singletonList("new 1"))
                &&trip.moves.equals(Collections.singletonList("install new 1")),
                "取模具期间只继续仓储导航，回机核验后仅安装一次");
        trip.operations.requireInPlace(trip.stages.get("new"));
        trip.finish();
        check(trip.moves.equals(Arrays.asList("install new 1","take new 1"))
                &&trip.file.poll().debts.isEmpty(),"跨站装模后仅归还一次");

        Fixture changed=new Fixture(null);
        changed.walk=true;
        for(int tick=0;tick<8&&changed.takes.isEmpty();tick++){changed.prepare("new");}
        check(changed.takes.size()==1&&changed.moves.isEmpty(),"已取模具，尚未回机");
        changed.machine=new Stack("new",1,64,64);
        changed.ready();
        check(changed.arrivals.equals(Arrays.asList("机器","仓储","机器"))&&changed.moves.isEmpty()
                &&changed.bag.get(1).count==1&&changed.file.poll().debts.size()==1,
                "回机后以实际预装为准，不按离站时的空槽重复安装");

        Fixture refilled=new Fixture(null);
        refilled.walk=true;
        for(int tick=0;tick<8&&refilled.takes.isEmpty();tick++){refilled.prepare("new");}
        refilled.machine=new Stack("old",1,64,64);
        Progress latest=Progress.busy();
        for(int tick=0;tick<8&&!latest.finished()&&latest.blockage()==null;tick++){latest=refilled.prepare("new");}
        check(latest.blockage()!=null&&refilled.moves.isEmpty()&&refilled.file.poll().debts.isEmpty()
                &&"old".equals(refilled.machine.item),"取料期间新出现的错模不能借用另一配方的许可生成归还记录");

        Fixture fallback=new Fixture("variant",true);
        fallback.walk=true;
        fallback.onlyVariant=true;
        fallback.ready();
        check(fallback.arrivals.equals(Collections.singletonList("机器"))
                &&fallback.takes.isEmpty()
                &&fallback.moves.isEmpty()&&"variant".equals(fallback.file.poll().debts.get(0).identity),
                "已装合法候选足量时不再往返仓储");

        Fixture stacked=new Fixture("new",false,3L);
        stacked.walk=true;
        stacked.ready();
        check(stacked.arrivals.equals(Arrays.asList("机器","仓储","机器"))
                &&stacked.takes.equals(Collections.singletonList("new 2"))
                &&stacked.moves.equals(Collections.singletonList("install new 2")),
                "部分预装时仅补所缺数量");

        Fixture pending=new Fixture(null);
        pending.walk=true;
        for(int tick=0;tick<8&&pending.takes.isEmpty();tick++){pending.prepare("new");}
        pending.file.save(pending.file.poll().withPending(Collections.singletonMap("item","new")));
        check(pending.prepare("new").blockage()!=null&&pending.takes.size()==1&&pending.moves.isEmpty()
                &&pending.arrivals.equals(Arrays.asList("机器","仓储")),"取料结果未知时不返机、不重发");
    }

    private static void repeatedCatalystWithSmallerLaterRequirement()throws Exception {
        Fixture fixture=new Fixture("mold",false,2L,true);
        fixture.machine=new Stack("mold",2,64,64);
        for(int tick=0;tick<12&&!fixture.prepare("old").finished();tick++){ }
        check(fixture.file.poll().debts.get(0).amount==2,"首配方保留两件实物的完整归还义务");
        check(fixture.prepare("new").finished(),"后续配方需求较少时复用同槽同身份催化剂");
        fixture.operations.requireInPlace(fixture.stages.get("new"));
        fixture.machine=new Stack("mold",1,64,64);
        try{fixture.operations.requireInPlace(fixture.stages.get("new"));throw new AssertionError("投料前必须保有原登记的两件模具");}
        catch(IllegalStateException expected){checks++;}
        fixture.machine=new Stack("mold",2,64,64);
        fixture.finish();
        check(fixture.moves.equals(Collections.singletonList("take mold 2"))&&fixture.file.poll().debts.isEmpty()
                &&fixture.bag.get(0).count==2,"同一轮只归还原债务数量，不缩账或丢失多余实物");

        Fixture larger=new Fixture("mold",false,1L,true,3L);
        larger.machine=new Stack("mold",1,64,64);
        for(int tick=0;tick<12&&!larger.prepare("old").finished();tick++){ }
        larger.ready();
        check(larger.machine.count==3
                &&larger.file.poll().debts.get(0).amount==3,"后续需求增加时只按实际回执扩增催化剂债务");
        larger.finish();
        check(larger.moves.equals(Arrays.asList("install mold 2","take mold 3"))&&larger.bag.get(0).count==3,
                "增加后的全部催化剂按原槽债务归还");
    }

    private static void candidateCatalysts()throws Exception {
        Fixture installed=new Fixture("variant",true);
        installed.onlyVariant=true;
        installed.ready();
        check(installed.moves.isEmpty()&&installed.takes.isEmpty()
                &&"variant".equals(installed.file.poll().debts.get(0).identity),
                "复用同槽已核验实物，按实际身份记债");
        installed.operations.requireInPlace(installed.stages.get("new"));
        installed.machine=new Stack("new",1,64,64);
        try{installed.operations.requireInPlace(installed.stages.get("new"));throw new AssertionError("投料前不能偷换另一合法候选");}
        catch(IllegalStateException expected){checks++;}
        check(installed.prepare("new").blockage()!=null,"债务未清时槽中候选变化须停止");
        installed.finish();
        check(installed.moves.isEmpty()&&installed.file.poll().debts.size()==1,"取回时不能用另一候选抵债");
        installed.machine=new Stack("variant",1,64,64);
        installed.finish();
        check(installed.moves.equals(Collections.singletonList("take variant 1"))&&installed.file.poll().debts.isEmpty(),
                "只归还原实物并清除匹配债务");

        Fixture partial=new Fixture("new",false,2L);
        partial.bag.set(0,new Stack("new",1,64,64));
        partial.ready();
        check(partial.moves.equals(Collections.singletonList("install new 1"))
                &&partial.machine.count==2,"半满的合法槽只补齐缺少的数量");
        partial.operations.requireInPlace(partial.stages.get("new"));
        partial.machine=new Stack("new",1,64,64);
        try{partial.operations.requireInPlace(partial.stages.get("new"));throw new AssertionError("投料前须拒绝数量不足");}
        catch(IllegalStateException expected){checks++;}
        Fixture planned=new Fixture(null,true);
        planned.preferred="variant";
        planned.bag.set(0,new Stack("variant",1,64,64));
        planned.ready();
        check(planned.takes.isEmpty()&&planned.moves.equals(Collections.singletonList("install variant 1")),
                "实际取料沿用已核实的槽位分配，不抢其它槽的首选");
        Fixture carried=new Fixture(null,true);
        carried.preferred="foreign";
        carried.onlyVariant=true;
        carried.bag.set(0,new Stack("variant",1,64,64));
        carried.ready();
        check(carried.file.poll().debts.size()==1&&"variant".equals(carried.file.poll().debts.get(0).identity),
                "安装实物与归还债务必须同一次持久确认");
        Debt borrowed=carried.file.poll().debts.get(0);
        CatalystRouteBindings.Stage stage=carried.stages.get("new");
        check(stage.boundInputSlots.size()==2&&!stage.boundInputSlots.contains(4)&&stage.boundInputSlots.contains(5)
                &&stage.boundInputSlots.contains(6)&&!stage.boundInputSlots.contains(9),
                "原生窗口只核对本配方物品和催化剂输入，不读未绑定普通槽或收货槽");
        check(!stage.acceptsAt(5,"variant")&&!stage.acceptsAt(6,"player-reserve"),"已绑定槽的异物仍须拦截");
        check(stage.permits(borrowed)&&stage.acceptsAt(borrowed.slot.slot,"variant")
                &&!stage.acceptsAt(borrowed.slot.slot+1,"variant")&&!stage.acceptsAt(borrowed.slot.slot,"variant-other-nbt"),
                "相邻原生槽或不同 NBT 不能借用候选授权");
        check(!stage.permits(new Debt(borrowed.nodeId,borrowed.collectionNodeId,borrowed.slot,"variant",2))
                &&!stage.permits(new Debt(borrowed.nodeId,borrowed.collectionNodeId,
                        borrowed.slot.inventorySlot(12,borrowed.slot.slot,2),"variant",1)),
                "原生窗口拒绝候选数量或访问面变化");
        check(carried.takes.equals(Collections.singletonList("new 1"))
                &&carried.moves.equals(Collections.singletonList("install variant 1")),
                "先核对指定材料库存缺货，再安装背包中的合法替代");
        carried.finish();
        check(carried.moves.equals(Arrays.asList("install variant 1","take variant 1")),"同一完整身份完成装入和取回");

        Fixture storage=new Fixture(null,true);
        storage.onlyVariant=true;
        storage.ready();
        check(storage.takes.equals(Arrays.asList("new 1","variant 1"))&&"variant".equals(storage.machine.item),
                "树选仓储缺货后才尝试已核验替代");
        Fixture lastCandidate=new Fixture(null,true);
        lastCandidate.onlyLastVariant=true;
        lastCandidate.ready();
        check(lastCandidate.takes.equals(Arrays.asList("new 1","variant 1","variant-two 1"))
                &&"variant-two".equals(lastCandidate.machine.item),"缺料时逐个尝试全部已核验催化剂候选");
        Fixture preferredStorage=new Fixture("variant",true);
        preferredStorage.ready();
        check(preferredStorage.takes.isEmpty()&&preferredStorage.moves.isEmpty()
                &&"variant".equals(preferredStorage.machine.item),"仓储有首选时仍直接复用已装的合格催化剂");
        Fixture denied=new Fixture(null,true);
        denied.blocked=true;
        check(denied.prepare("new").blockage()!=null&&denied.takes.equals(Collections.singletonList("new 1"))
                &&denied.moves.isEmpty(),"仓储权限或容量受阻不能冒充缺货换候选");
        Fixture unknown=new Fixture(null,true);
        unknown.file.save(unknown.file.poll().withPending(Collections.singletonMap("item","variant")));
        check(unknown.prepare("new").blockage()!=null&&unknown.moves.isEmpty()&&unknown.takes.isEmpty(),
                "未知请求不重新派发或改选候选");
    }

    private static void installedAlternativeTakesPriority()throws Exception {
        Fixture fixture=new Fixture("variant",true);
        fixture.bag.set(0,new Stack("new",1,64,64));
        fixture.ready();
        check(fixture.moves.isEmpty()&&fixture.takes.isEmpty()
                &&"variant".equals(fixture.machine.item),"背包有首选时仍复用足量的合法预装候选");
        fixture.operations.requireInPlace(fixture.stages.get("new"));
        fixture.finish();
        check(fixture.moves.equals(Collections.singletonList("take variant 1"))
                &&"new".equals(fixture.bag.get(0).item)&&fixture.file.poll().debts.isEmpty(),
                "收货后归还实际使用的候选，背包首选保持不动");
    }

    private static void stackedCatalysts()throws Exception {
        Fixture loaded=new Fixture("variant",true);
        loaded.onlyVariant=true;
        loaded.machine=new Stack("variant",5,64,64);
        loaded.ready();
        loaded.operations.requireInPlace(loaded.stages.get("new"));
        check(loaded.file.poll().debts.get(0).amount==1&&loaded.takes.isEmpty()
                &&loaded.moves.isEmpty(),"预装替代足量直接使用，只登记当前所需的一件");
        Collections.fill(loaded.bag,new Stack("stone",64,64,64));
        loaded.bag.set(0,new Stack("variant",63,64,64));
        loaded.finish();
        check(loaded.moves.equals(Collections.singletonList("take variant 1"))&&loaded.bag.get(0).count==64
                &&"variant".equals(loaded.machine.item)&&loaded.machine.count==4&&loaded.file.poll().debts.isEmpty(),
                "仅按一件归还需求检查背包容量，原生槽保留四件并清账");

        Fixture shortfall=new Fixture(null,false,2L);
        shortfall.machine=new Stack("new",2,64,64);
        shortfall.ready();
        shortfall.machine=new Stack("new",1,64,64);
        check(shortfall.prepare("new").blockage()!=null
                &&shortfall.operations.returnCatalysts(shortfall.file.poll(),shortfall.file,shortfall).blockage()!=null
                &&shortfall.moves.isEmpty()&&shortfall.file.poll().debts.get(0).amount==2,"实物少于登记数时不能补装或清账");

        Fixture split=new Fixture(null,false,2L);
        split.bag.set(0,new Stack("new",1,64,64));
        split.bag.set(1,new Stack("new",1,64,64));
        split.prepare("new");
        check(split.file.poll().debts.get(0).amount==1,"分次安装只登记已确认件数");
        split.ready();
        check(split.machine.count==2&&split.file.poll().debts.get(0).amount==2,"第二笔安装回执将原槽债务累计到两件");
        split.finish();
        check(split.moves.equals(Arrays.asList("install new 1","install new 1","take new 2"))
                &&split.machine.count==0&&split.file.poll().debts.isEmpty(),"多次安装的同槽催化剂只归还一次");
    }

    private static final class Fixture implements CatalystMachineOperations.Machine,SerialRouteWorldPort.CatalystSupply {
        final List<Stack> bag=new ArrayList<>(Collections.nCopies(36,EMPTY));
        final List<String> takes=new ArrayList<>(),moves=new ArrayList<>();
        final List<String> arrivals=new ArrayList<>();
        boolean walk,verified;
        String active,location,preferred;
        @Override public String preferredCatalyst(CatalystRouteBindings.Stage stage,Endpoint endpoint){return preferred;}
        int ticksLeft,reselections;
        final Map<String,CatalystRouteBindings.Stage> stages;
        final CatalystRunFile file;
        final CatalystMachineOperations operations;
        Stack machine;
        boolean onlyVariant,onlyLastVariant,blocked;
        Fixture(String initial)throws Exception{this(initial,false);}
        Fixture(String initial,boolean alternatives)throws Exception{this(initial,alternatives,1L);}
        Fixture(String initial,boolean alternatives,long required)throws Exception{this(initial,alternatives,required,false);}
        Fixture(String initial,boolean alternatives,long required,boolean sameCatalyst)throws Exception{
            this(initial,alternatives,required,sameCatalyst,1L);
        }
        Fixture(String initial,boolean alternatives,long required,boolean sameCatalyst,long laterRequirement)throws Exception{
            machine=initial==null?EMPTY:new Stack(initial,1,64,64);
            Endpoint input=Endpoint.inventory("world",0,1,64,0,12,5,1);
            Endpoint catalyst=input.inventorySlot(12,6,1),output=input.inventorySlot(12,9,1);
            List<SerialRoute.Node> nodes=new ArrayList<>();
            List<ExecutionPlan.Node> recipes=new ArrayList<>();
            List<CatalystRouteBindings.Binding> bindings=new ArrayList<>();
            for(String item:Arrays.asList("old","new")){
                String catalystIdentity=sameCatalyst?"mold":item;
                long catalystCount=sameCatalyst&&"new".equals(item)?laterRequirement:required;
                String result=item+"-result";
                nodes.add(new SerialRoute.Node(item,SerialRoute.Kind.ITEM_INPUT,"material",1,input,null));
                nodes.add(SerialRoute.Node.collection(result,new SerialRoute.CollectionOutput(
                        Collections.singletonList(new SerialRoute.Resource(false,result,1)),Collections.singletonList(output),
                        Collections.emptyList())));
                int id=recipes.size();
                recipes.add(new ExecutionPlan.Node(id,item,result,1,1,Collections.singletonMap("material",1L),
                        Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                        false,Collections.singletonMap(catalystIdentity,catalystCount),1L,false,Collections.emptyMap(),Collections.emptyMap(),
                        Collections.singletonList(result),alternatives&&"new".equals(item)
                                ?Collections.singletonMap(item,Arrays.asList(item,"variant","variant-two")):Collections.emptyMap()));
                bindings.add(new CatalystRouteBindings.Binding(id,item,Collections.singletonMap(catalystIdentity,catalyst),
                        Collections.singletonList(item),result));
            }
            SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,nodes).withCatalystBindings(bindings);
            ExecutionPlan plan=ExecutionPlan.compile("snapshot",recipes,Arrays.asList(0,1));
            stages=CatalystRouteBindings.resolve(plan,route,bindings);
            CatalystLedger ledger=new CatalystLedger(Files.createTempDirectory(Paths.get("build"),"catalyst-machine-"),route,plan);
            file=new CatalystRunFile(ledger,Runnable::run);
            operations=new CatalystMachineOperations(this,ledger);
        }
        Progress prepare(String stage)throws Exception{return operations.prepare(stages.get(stage),file,this);}
        void ready()throws Exception{
            for(int i=0;i<12;i++){
                Progress progress=prepare("new");
                if(progress.finished()){return;}
                if(progress.blockage()!=null){throw new AssertionError(progress.blockage());}
            }
            throw new AssertionError("催化剂未按时就绪");
        }
        void finish()throws Exception{
            for(int i=0;i<8&&!operations.returnCatalysts(file.poll(),file,this).finished();i++){ }
        }
        private boolean arrive(String target){
            if(!walk){return true;}
            if(active!=null&&!active.equals(target)){throw new AssertionError("导航许可属于其它物理站点："+active+" / "+target);}
            if(target.equals(location)){return true;}
            if(active==null){active=target;ticksLeft=2;location=null;verified=false;}
            if(ticksLeft>0){ticksLeft--;return false;}
            active=null;location=target;arrivals.add(target);return true;
        }
        public boolean reach(Endpoint station){return arrive("机器");}
        public void verifyMachine(CatalystRouteBindings.Stage stage){
            if(walk&&!"机器".equals(location)){throw new AssertionError("不在机器旁，不能核验机器");}
            verified=true;
        }
        public Stack inspect(Endpoint station){
            if(walk&&(!"机器".equals(location)||!verified)){throw new AssertionError("未到站核验，不能读取槽位");}
            return machine;
        }
        public List<Stack> backpack(){return bag;}
        public Progress take(String identity,long missing){
            if(!arrive("仓储")){return Progress.busy();}
            takes.add(identity+" "+missing);
            if(blocked){return Progress.blocked("仓储不可访问");}
            if(onlyVariant&&!"variant".equals(identity)){return Progress.shortage(missing);}
            if(onlyLastVariant&&!"variant-two".equals(identity)){return Progress.shortage(missing);}
            bag.set(1,new Stack(identity,(int)missing,64,64));return Progress.busy();
        }
        public Progress move(Debt permit,boolean install,int slot,int amount,CatalystRunFile checkpoint)throws Exception{
            if(walk&&!"机器".equals(location)){throw new AssertionError("没有到达机器，不能搬运");}
            if(reselections>0){
                reselections--;
                if(install){bag.set(5,bag.get(slot));bag.set(slot,EMPTY);}
                else{bag.set(slot,new Stack("private",1,64,64));}
                throw new CatalystWindowTransfer.BackpackReselect();
            }
            Stack source=install?bag.get(slot):machine,target=install?machine:bag.get(slot);
            if(!NativeCatalystSlot.canMove(source,target,permit.identity,amount)){throw new AssertionError("无权模拟此动作");}
            Map<String,Object> request=new LinkedHashMap<>();
            request.put("kind","GT_CATALYST");request.put("install",install);request.put("item",permit.identity);
            request.put("count",amount);request.put("machineSlot",permit.slot.slot);request.put("station",permit.slot.toData());
            request.put("catalystNodeId",permit.nodeId);request.put("catalystCollectionId",permit.collectionNodeId);
            request.put("source",source.toData());request.put("target",target.toData());
            checkpoint.save(checkpoint.poll().withPending(request));
            Stack after=new Stack(permit.identity,target.count+amount,64,64);
            Stack remainder=source.count==amount?EMPTY:new Stack(source.item,source.count-amount,source.stackLimit,source.slotLimit);
            if(install){machine=after;bag.set(slot,remainder);}else{machine=remainder;bag.set(slot,after);}
            Map<String,Object> receipt=new LinkedHashMap<>();
            receipt.put("request",request);receipt.put("sourceAfter",remainder.toData());receipt.put("targetAfter",after.toData());
            CatalystLedger.Snapshot confirmed=checkpoint.poll().confirmedCatalyst(receipt);
            if(install){checkpoint.save(confirmed.withDebt(new Debt(permit.nodeId,permit.collectionNodeId,permit.slot,
                    permit.identity,after.count)));}
            else{checkpoint.save(confirmed.withoutDebt(permit));}
            moves.add((install?"install ":"take ")+permit.identity+" "+amount);
            return Progress.done();
        }
    }
    private static void check(boolean condition,String reason){
        checks++;
        if(!condition){throw new AssertionError(reason);}
    }
}
