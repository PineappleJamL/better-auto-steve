package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.network.RemoteProtocol.Snapshot;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.lang.reflect.Constructor;

/** 由窗口回执逐步驱动，不连接游戏。 */
public final class RemoteScheduleTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static String scope(int i){return "nei-group:00000000-0000-0000-0000-00000000000"+i;}
    private static Endpoint at(int x,int slot){return Endpoint.inventory("world",0,x,4,1,2,slot,1);}
    private static Job job(int group,int[] machines,String[] inputs,String[] outputs,SupplyLink... links){
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> steps=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        List<Integer> roots=new ArrayList<>();
        for(int id=0;id<machines.length;id++){
            String key="recipe"+group+"-"+id;
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(id,key,outputs[id],1,1,Collections.singletonMap(inputs[id],1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            recipes.add(recipe);roots.add(id);
            Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
            List<String> ids=new ArrayList<>();
            for(int slot=0;slot<2;slot++){
                Endpoint endpoint=at(machines[id],slot);
                String name="n"+id+"-"+slot,identity=slot==0?inputs[id]:outputs[id];
                ids.add(name);
                steps.add(new SerialRoute.Node(name,slot==0?SerialRoute.Kind.ITEM_INPUT:SerialRoute.Kind.ITEM_OUTPUT,
                        identity,1,endpoint,null));
                capacities.put(SerialRecipeConfiguration.itemKey(endpoint,identity),SerialRecipeConfiguration.Capacity.item(64,64));
            }
            groups.add(new SerialRecipeConfiguration.Group(id,key,ids,capacities,Collections.singletonMap(outputs[id],1L),Collections.emptyMap()));
        }
        ExecutionPlan plan=ExecutionPlan.compile("plan"+group,recipes,roots);
        StationBindings stations=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(at(10+group,0),2,Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,steps).withRecipes(new SerialRecipeConfiguration(groups)).withSupplyLinks(Arrays.asList(links));
        return new Job(scope(group),plan,route,null,stations,group==0?null:recipes.get(0));
    }
    private static RemoteSchedule start(Job job){
        return new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),Collections.emptyMap());
    }
    private static void check(boolean test,String reason){if(!test){throw new AssertionError(reason);}}
    private static Stack stack(String name,int count){return new Stack(name,count,64,64);}
    private static RemoteOp.Result answer(long moved,Map<Integer,Stack> slots,String reason,Stack... bag){
        return new RemoteOp.Result(Arrays.asList(bag),slots,Collections.emptyMap(),Collections.emptyMap(),moved,reason);
    }
    private static RemoteOp.Result ok(long moved,Stack... bag){return answer(moved,Collections.emptyMap(),null,bag);}
    private static void fullBag(){
        RemoteSchedule schedule=start(job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"}));
        Stack[] bag=new Stack[36];Arrays.fill(bag,stack("private",64));
        check(next(schedule).kind==Kind.BAG,"开始先核背包");schedule.accept(ok(0,bag));
        RemoteOp store=next(schedule);
        schedule.accept(answer(0,Collections.singletonMap(store.item.slot,stack("iron",2)),null,bag));
        while(!schedule.initialStockReady()){
            RemoteOp op=next(schedule);
            schedule.accept(op.kind==Kind.BAG?ok(0,bag):empty(op,bag));
        }
        check(next(schedule).kind==Kind.BAG,"满背包先只读，不发取料");
        schedule.accept(ok(0,bag));
        for(int i=0;i<15;i++){check(schedule.next()==null&&!schedule.done(),"等待空间不能误判完成或推进批次");}
        for(int i=0;i<40;i++){
            RemoteOp op=schedule.next();if(op==null){continue;}
            check(op.kind==Kind.BAG,"未获空间前只读重查背包");
            bag[35]=stack(null,0);schedule.accept(ok(0,bag));
            check(next(schedule).kind==Kind.TAKE,"有空位后从原动作继续");return;
        }
        throw new AssertionError("等待腾位未重查");
    }
    private static void finalBag(){
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(main));
        stock.bag=Arrays.asList(stack("iron",1),stack("unrelated",1));
        RemoteReportStock report=new RemoteReportStock(stock,Collections.emptyMap());
        check(report.matchesBag(Collections.singletonList(main),ok(0,stack("iron",1),stack("other",1))),"无关物品等量变化不阻止启动");
        check(!report.matchesBag(Collections.singletonList(main),ok(0,stack("other",1),stack("unrelated",1))),"预检期间材料变化必须重新试算");
        check(!report.matchesBag(Collections.singletonList(main),ok(0,stack("iron",1),stack(null,0))),"空间变化须重算");
    }
    private static void earlyGoal(){
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        RemoteSchedule schedule=start(main);
        check(next(schedule).kind==Kind.BAG,"同单人先核背包，目标已足不走访其它机器");
        schedule.accept(ok(0,stack("plate",1)));
        check(schedule.next()==null&&schedule.done()&&schedule.status().contains("目标已满足"),"背包已足直接结束");
        schedule=start(main);
        check(next(schedule).kind==Kind.BAG,"先核背包目标");schedule.accept(ok(0));
        RemoteOp store=next(schedule);
        check(store.kind==Kind.READ&&!store.automaticItemSide&&store.x()==10,"先核仓库再核机器");
        schedule.accept(answer(0,Collections.singletonMap(0,stack("plate",1)),null));
        check(next(schedule).kind==Kind.BAG,"足量仓储只复核背包，不走无关机器");
        schedule.accept(ok(0));check(schedule.next()==null&&schedule.done(),"足量库存不重复生产");
        schedule=start(job(0,new int[]{2,3},new String[]{"iron","iron"},new String[]{"plate","rod"}));
        check(next(schedule).kind==Kind.BAG,"多根核实物");schedule.accept(ok(0,stack("plate",1)));
        check(next(schedule).kind==Kind.READ,"仅一根达到目标必须继续盘点");
        schedule.accept(answer(0,Collections.singletonMap(0,stack("rod",1)),null));
        check(next(schedule).kind==Kind.BAG,"背包和仓储合计达到目标后复读背包");
        schedule.accept(ok(0));check(next(schedule).kind==Kind.READ,"背包目标移走后继续核对");
    }
    private static void earlyFluidGoal(){
        String water="5:water:null";
        Address output=new Address("world",0,2,4,1,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"water",water,1000,1000,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        Job job=machine(recipe,Collections.singletonList(new SerialRoute.Node("out",SerialRoute.Kind.FLUID_OUTPUT,
                water,1000,null,output)),Collections.singletonMap(SerialRecipeConfiguration.fluidKey(output,water),Capacity.fluid(4000)));
        RemoteSchedule schedule=start(job);
        check(next(schedule).kind==Kind.BAG,"纯液体目标先核背包");
        schedule.accept(new RemoteOp.Result(Collections.singletonList(stack("filled",2)),Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap("filled",new Contents(water,500,true)),0,null));
        check(schedule.done()&&schedule.next()==null,"背包已有足量流体时无需打开或盘点机器");
    }
    private static void partialCarrier(){
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(main));
        RemoteOp store=stock.visits.removeFirst();
        String rubber="13:molten.rubber:null";
        stock.update(store,new RemoteOp.Result(Collections.emptyList(),Collections.singletonMap(0,stack("cell",3)),
                Collections.emptyMap(),Collections.singletonMap("cell",new Contents(rubber,1000,true)),0,null));
        RemoteOp take=stock.take(rubber,true,144);
        check(take.kind==Kind.TAKE&&take.amount==1&&"cell".equals(take.identity),"可部分排液时按余量向上取整");
        check(stock.take(rubber,true,1001).amount==2,"余量跨容器不得漏取最后一个");
        stock.contents.put("cell",new Contents(rubber,1000,false));
        take=stock.take(rubber,true,144);
        check(take.kind==Kind.TAKE&&take.amount==1&&"cell".equals(take.identity),"不可拆分载体只取一件换装，不能直接超量投料");
        try{stock.take(rubber,true,144,Collections.singletonMap("cell",3L));throw new AssertionError("不能换装预留件");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("缺料"),"整件保护优先于换装");}
        RemoteOp.Result empty=answer(0,Collections.singletonMap(0,stack("can",2)),null);
        empty.emptyCarriers.add("can");stock.update(store,empty);
        List<Stack> bag=Collections.nCopies(36,stack(null,0));
        RemoteOp.Result need=new RemoteOp.Result(bag,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),0,null);
        need.need=new org.betterautosteve.network.RemoteProtocol.CarrierNeed(rubber,1000,144);
        RemoteCarrierRecovery recovery=new RemoteCarrierRecovery();
        RemoteOp feed=new RemoteOp(Kind.FLUID_FEED,null,new Address("world",0,2,4,1,1),rubber,144,null);
        check(recovery.accept(feed,need,1)&&recovery.waiting(),"缺接收件不能推进投料");
        check(recovery.next(stock,2,Collections.singletonMap("can",2L),Collections.emptyMap())==null,"不能借用预留空壳");
        RemoteOp borrow=recovery.next(stock,21,Collections.emptyMap(),Collections.emptyMap());
        check(borrow.kind==Kind.TAKE&&borrow.amount==1&&borrow.borrow.tail==144,"借用只取一件并绑定尾量");
        RemoteOp.Result rejected=new RemoteOp.Result(bag,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),0,null);
        rejected.borrowRejected=true;
        check(recovery.accept(borrow,rejected,22)&&recovery.waiting(),
                "写前复核不兼容时不能反复借同一件");
        RemoteOp read=recovery.next(stock,23,Collections.emptyMap(),Collections.emptyMap());
        check(read.kind==Kind.BAG&&recovery.accept(read,new RemoteOp.Result(bag,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),0,null),23),"等待后先核背包");
        read=recovery.next(stock,24,Collections.emptyMap(),Collections.emptyMap());
        check(read.kind==Kind.READ&&read.item.x==store.item.x,"仅复核已配置仓位");
        RemoteOp.Result added=answer(0,Collections.singletonMap(0,stack("newCan",1)),null);
        added.emptyCarriers.add("newCan");stock.update(read,added);recovery.accept(read,added,25);
        borrow=recovery.next(stock,26,Collections.emptyMap(),Collections.emptyMap());
        check(borrow.borrow!=null&&borrow.identity.equals("newCan"),"更换不兼容空壳后重新借用");
        List<Stack> borrowed=new ArrayList<>(bag);borrowed.set(0,stack("newCan",1));
        check(recovery.accept(borrow,new RemoteOp.Result(borrowed,Collections.singletonMap(0,stack(null,0)),
                Collections.emptyMap(),Collections.emptyMap(),1,null),27)&&!recovery.waiting(),"借用确认后重新规划原投料");
    }
    private static void blockedCarrierStore(){
        Job original=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        Job main=new Job(original.scope,original.plan,original.route,null,
                original.stations.putStorageContainer(at(14,0),2,Collections.singletonList(0)),null);
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(main));
        RemoteCarrierRecovery recovery=new RemoteCarrierRecovery();
        String water="5:water:null";
        RemoteOp.Result need=ok(0,Collections.nCopies(36,stack(null,0)).toArray(new Stack[0]));
        need.need=new org.betterautosteve.network.RemoteProtocol.CarrierNeed(water,1000,0);
        RemoteOp drain=new RemoteOp(Kind.FLUID_TAKE,null,new Address("world",0,2,4,1,1),water,1000,null);
        recovery.accept(drain,need,1);
        RemoteOp bag=recovery.next(stock,21,Collections.emptyMap(),Collections.emptyMap());
        recovery.accept(bag,ok(0,need.bag.toArray(new Stack[0])),21);
        RemoteOp bad=recovery.next(stock,22,Collections.emptyMap(),Collections.emptyMap());
        check(recovery.auditing(bad),"等待补库的复查应可切换仓位");
        stock.update(bad,answer(0,Collections.singletonMap(0,stack("stale",1)),null));
        RemoteOp.Result denied=answer(0,Collections.emptyMap(),"无安全通路");
        stock.update(bad,denied,recovery.auditing(bad));recovery.accept(bad,denied,22);
        check(stock.at(bad.item)==null,"不得再使用坏仓的旧读数");
        RemoteOp good=recovery.next(stock,23,Collections.emptyMap(),Collections.emptyMap());
        check(recovery.auditing(good)&&good.x()!=bad.x(),"跳过坏仓后复查下一仓");
        RemoteOp.Result added=answer(0,Collections.singletonMap(0,stack("newCan",1)),null);
        added.emptyCarriers.add("newCan");stock.update(good,added);recovery.accept(good,added,23);
        RemoteOp take=recovery.next(stock,24,Collections.emptyMap(),Collections.emptyMap());
        check(take.borrow!=null&&take.x()==good.x()&&take.amount==1,"只从好仓借一件");
    }
    private static void outputPermissions(){
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(main));
        RemoteOp output=stock.visits.stream().filter(op->op.item!=null&&op.x()==2).findFirst().get();
        stock.update(output,answer(0,Collections.singletonMap(1,stack("iron",2)),null));
        check(!stock.items().containsKey("iron"),"机器输出槽中的非配置物品不能充当共享原料");
        try{stock.take("iron",false,1);throw new AssertionError("不能取出非配置产物");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("iron"),expected.getMessage());}
        stock.update(output,new RemoteOp.Result(Collections.emptyList(),Collections.singletonMap(1,stack("cell",2)),
                Collections.emptyMap(),Collections.singletonMap("cell",new Contents("5:water:null",1000,true)),0,null));
        check(stock.fluids(stock.items(),false).isEmpty(),"非配置载体中的流体不能抵扣需求");
        try{stock.take("5:water:null",true,144);throw new AssertionError("不能取出非配置载体");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("water"),expected.getMessage());}
        stock.update(output,answer(0,Collections.singletonMap(1,stack("plate",2)),null));
        check(stock.items().get("plate")==2&&stock.take("plate",false,1).automaticItemSide,"真实匹配的输出可用");
        RemoteOp store=stock.visits.getFirst();
        stock.update(store,answer(0,Collections.singletonMap(0,stack("iron",1)),null));
        check(stock.items().get("iron")==1&&!stock.take("iron",false,1).automaticItemSide,"整仓授权保持原始访问路径");
    }
    static void incidental(Job main){
        for(int variant=0;variant<3;variant++){
            RemoteSchedule schedule=start(main);
            RemoteOp ports=next(schedule);
            check(ports.kind==Kind.READ&&ports.readSlots.equals(Arrays.asList(1,2)),"先核已配置钢和副产物槽");
            Map<Integer,Stack> slots=new LinkedHashMap<>();
            slots.put(1,stack(null,0));slots.put(2,stack(null,0));
            schedule.accept(answer(0,slots,null));
            check(next(schedule).kind==Kind.BAG,"补查背包");
            if(variant==2){
                schedule.accept(ok(0,stack("steel",1),stack("ore",8)));
                try{schedule.next();throw new AssertionError("不能为灰烬重新炼钢");}
                catch(IllegalStateException stopped){check(stopped.getMessage().contains("ash"),stopped.toString());}
                continue;
            }
            schedule.accept(ok(0,stack("ore",8)));
            RemoteOp first=next(schedule);
            check(first.kind==Kind.FEED&&first.amount==1,"只投原计划的一份钢");
            schedule.accept(ok(1,stack("ore",7)));
            RemoteOp collect=next(schedule);
            check(collect.kind==Kind.COLLECT&&"steel".equals(collect.identity),"先收实产钢");
            schedule.accept(ok(1,stack("ore",7),stack("steel",1)));
            boolean ash=false;
            for(int i=0;i<4;i++){
                RemoteOp op;
                try{op=schedule.next();}
                catch(IllegalStateException stop){
                    check(variant==0&&stop.getMessage().contains("ash"),stop.toString());break;
                }
                if(op==null){break;}
                check(op.kind==Kind.COLLECT&&"ash".equals(op.identity),"副产物只核原收货范围，不得重投");
                ash=variant==1&&op.item.slot==2;
                schedule.accept(ash?ok(1,stack("ore",7),stack("steel",1),stack("ash",1)):
                        ok(0,stack("ore",7),stack("steel",1)));
            }
            check(variant==1?ash&&schedule.done():!schedule.done()&&schedule.next()==null,"有灰按实收，没有则整单停");
        }
    }
    private static void sharedSlot(){
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        Endpoint store=Endpoint.inventory("world",0,2,4,1,2,0,3);
        Job dual=new Job(main.scope,main.plan,main.route,null,
                main.stations.putStorageContainer(store,2,Collections.singletonList(1)),null);
        for(boolean matches:new boolean[]{true,false}){
            RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(dual));
            RemoteOp output=stock.visits.stream().filter(op->op.item!=null&&op.x()==2).findFirst().get();
            check(output.automaticItemSide&&output.item.side==1,"仓储面不能遮住同槽的机器输出授权");
            stock.visits.remove(output);
            String id=matches?"plate":"iron";
            RemoteOp.Result proof=answer(0,Collections.singletonMap(1,stack(id,2)),null);
            stock.update(output,proof);
            if(!matches){
                check(!stock.items().containsKey(id),"机器面不能授权其它仓储物品");
                RemoteOp fixed=stock.visits.removeFirst();
                check(!fixed.automaticItemSide&&fixed.item.side==3&&fixed.readSlots.equals(Collections.singletonList(1)),
                        "非匹配物品只按原仓储面核实");
                stock.update(fixed,proof);
            }
            RemoteOp take=stock.take(id,false,2);
            check(stock.items().get(id)==2&&take.automaticItemSide==matches&&take.item.side==(matches?1:3),
                    "同一物理槽只计一次并使用实证路径");
            stock.update(take,answer(2,Collections.singletonMap(1,stack(null,0)),null,stack(id,2)));
            check(stock.items().get(id)==2,"取出后不能复活另一视图的旧栈");
        }
    }
    private static void stalledBatch(){
        RemoteSchedule schedule=start(job(0,new int[]{2,3},new String[]{"iron","iron"},new String[]{"plate","rod"}));
        inspect(schedule,stack("iron",2));
        check(next(schedule).kind==Kind.FEED,"首批投料");
        try{
            schedule.accept(ok(1));
            RemoteOp extra=schedule.next();
            throw new AssertionError("余下原料消失后仍派发 "+extra.kind);
        }catch(IllegalStateException expected){
            check(expected.getMessage().contains("iron × 1"),"应明确余下缺料");
            check(!schedule.done()&&schedule.next()==null,"停止后不得再收货或投料");
        }
    }
    private static void wholeTaskShortage(boolean shared){
        Job main=job(0,new int[]{2,3,4},new String[]{"iron","iron",shared?"iron":"tin"},new String[]{"plate","rod","gear"});
        RemoteSchedule schedule=start(main);
        if(shared){inspect(schedule,stack("iron",3));}else{inspect(schedule,stack("iron",2),stack("tin",1));}
        RemoteOp first=next(schedule);
        check(first.kind==Kind.FEED&&"iron".equals(first.identity),"首批原料必须匹配");
        try{
            schedule.accept(ok(1,stack(shared?"iron":"tin",1)));
            RemoteOp extra=schedule.next();
            throw new AssertionError("已知整单缺料时仍发出 "+extra.kind);
        }catch(IllegalStateException stopped){
            check(stopped.getMessage().contains("iron × 1"),stopped.toString());
            check(schedule.next()==null&&!schedule.done(),"缺料必须阻止全部分支及排队收货");
        }
    }
    private static void unavailable(boolean enough,boolean readable)throws Exception{
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        RemoteSchedule schedule=start(main);
        boolean seen=false;
        for(int i=0;i<50;i++){
            RemoteOp op;
            try{op=schedule.next();}catch(IllegalStateException stopped){
                check(!enough&&seen&&stopped.getMessage().contains("iron")&&(readable?stopped.getMessage().contains("缺料")
                        :stopped.getMessage().contains("10,4,1")&&stopped.getMessage().contains("锁定")),stopped.toString());return;
            }
            if(op==null){continue;}
            check(schedule.next()==null,"等待回执不能重发");
            if(op.write()){check(seen&&enough&&op.kind==Kind.FEED,"仓储走访后只用实物");return;}
            if(op.item!=null&&op.x()==10){
                seen=true;
                Map<Integer,Stack> slots=new LinkedHashMap<>();
                slots.put(0,stack(enough?"iron":null,enough?64:0));
                schedule.accept(answer(0,slots,readable?null:"锁定"));
            }else if(op.kind==Kind.READ){schedule.accept(empty(op));}
            else{schedule.accept(enough?ok(0,stack("iron",1)):ok(0));}
        }
        throw new AssertionError("预检未结束");
    }
    private static RemoteOp.Result empty(RemoteOp op,Stack... bag){
        return answer(0,Collections.singletonMap(op.item.slot,stack(null,0)),null,bag);
    }
    private static RemoteOp next(RemoteSchedule schedule){
        for(int i=0;i<50;i++){
            RemoteOp op=schedule.next();
            if(op!=null){check(schedule.next()==null,"未确认动作必须阻塞整轮");return op;}
            if(schedule.done()){break;}
        }
        throw new AssertionError("没有下一条动作 · "+schedule.status());
    }
    private static void inspect(RemoteSchedule schedule,Stack... bag){
        check(next(schedule).kind==Kind.BAG,"先核对目标背包");schedule.accept(ok(0,bag));
        for(;;){
            RemoteOp op=next(schedule);
            if(op.kind==Kind.BAG){schedule.accept(ok(0,bag));return;}
            check(op.kind==Kind.READ,"全仓核实前不得写入");schedule.accept(empty(op,bag));
        }
    }
    private static void parallel(boolean shared){
        Job main=job(0,new int[]{2,shared?2:3},new String[]{"iron","iron"},new String[]{"plate","rod"});
        RemoteSchedule schedule=start(main);
        inspect(schedule,stack("iron",2));
        RemoteOp first=next(schedule);
        check(first.kind==Kind.FEED,"应先投料");
        schedule.accept(ok(1,stack("iron",1)));
        RemoteOp second=next(schedule);
        if(!shared){
            check(second.kind==Kind.FEED&&second.x()!=first.x(),"独立分支须能并行投料");
            schedule.accept(ok(1));
            second=next(schedule);
        }
        check(second.kind==Kind.COLLECT&&second.x()==first.x(),"共用机器必须先收货");
        schedule.accept(shared?ok(0,stack("iron",1)):ok(0));
        RemoteOp third=next(schedule);
        check(third.kind==Kind.COLLECT&&(third.x()==first.x())==shared,"不能因首台没加工完而重复投料或阻塞其他机器");
        Stack got=stack(third.identity,1);
        schedule.accept(shared?ok(1,got,stack("iron",1)):ok(1,got));
        if(shared){
            check(next(schedule).kind==Kind.FEED,"释放共用机器后才可再次投料");
            schedule.accept(ok(1,got));
        }
        RemoteOp fourth=next(schedule);
        check(fourth.kind==Kind.COLLECT&&!third.identity.equals(fourth.identity),"收齐剩余分支");
        schedule.accept(ok(1,got,stack(fourth.identity,1)));
        check(schedule.next()==null&&schedule.done(),"收齐后不能重投");
    }
    private static void supply(){
        Job child=job(1,new int[]{3},new String[]{"ore"},new String[]{"iron"});
        SupplyLink link=new SupplyLink(false,"iron","iron",child.scope,child.target.recipeKey);
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"},link);
        RemoteSchedule schedule=new RemoteSchedule(Arrays.asList(main,child),
                Collections.singletonMap(main.scope,Collections.singletonMap(link,child)),Collections.emptyMap());
        Job multi=job(0,new int[]{2,4},new String[]{"iron","tin"},new String[]{"plate","gear"},link);
        RemoteSchedule upstream=new RemoteSchedule(Arrays.asList(multi,child),
                Collections.singletonMap(multi.scope,Collections.singletonMap(link,child)),Collections.emptyMap());
        inspect(upstream,stack("ore",1),stack("tin",1));
        RemoteOp ore=next(upstream);
        check(ore.kind==Kind.FEED&&ore.x()==3,"唯一可投批次是补料树");
        try{
            upstream.accept(ok(1));
            throw new AssertionError("下游缺锡时仍会派发 "+next(upstream).kind);
        }catch(IllegalStateException stopped){
            check(stopped.getMessage().contains("tin × 1"),stopped.toString());
            check(upstream.next()==null&&!upstream.done(),"仅有一个在途批次也须停止");
        }
        check(next(schedule).kind==Kind.BAG,"补料树先核主目标背包");schedule.accept(ok(0));
        List<Integer> visits=new ArrayList<>();
        for(;;){
            RemoteOp op=next(schedule);
            if(op.kind==Kind.BAG){schedule.accept(ok(0));break;}
            check(op.kind==Kind.READ,"全树盘点期间不得投料");visits.add(op.x());
            schedule.accept(op.x()==11?answer(0,Collections.singletonMap(0,stack("ore",1)),null):empty(op));
        }
        check(visits.containsAll(Arrays.asList(10,11,2,3)),"主树和补料仓均须先核实");
        RemoteOp take=next(schedule);
        check(take.kind==Kind.TAKE&&take.x()==11&&"ore".equals(take.identity),"从补料仓取矿");
        schedule.accept(answer(1,Collections.singletonMap(0,stack(null,0)),null,stack("ore",1)));
        check(next(schedule).x()==3,"先启动补料树");
        schedule.accept(ok(1));
        check(next(schedule).kind==Kind.COLLECT,"收齐补料再投主树");schedule.accept(ok(1,stack("iron",1)));
        RemoteOp feed=next(schedule);
        check(feed.kind==Kind.FEED&&feed.x()==2,"主树按回执使用补料结果");
        try{schedule.accept(answer(0,Collections.emptyMap(),"服务器拒绝"));throw new AssertionError("失败不能放行");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("服务器拒绝"),expected.toString());}
        check(schedule.next()==null&&!schedule.done(),"失败后不能派发后续动作");
    }
    private static void workbench()throws Exception{
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(main.plan,0);
        List<String> grid=new ArrayList<>(Collections.nCopies(9,null));grid.set(0,"iron");
        List<java.util.Set<String>> candidates=new ArrayList<>(Collections.nCopies(9,null));
        candidates.set(0,new java.util.LinkedHashSet<>(Arrays.asList("iron","wrought")));
        WorkbenchSelection selection=WorkbenchSelection.select(recipe,grid,Collections.singletonList(
                new WorkbenchSelection.Material("iron",Collections.singletonList("iron"),"iron",candidates.get(0),false)),candidates);
        Endpoint at=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=main.route.withNodes(Collections.singletonList(SerialRoute.Node.craft("craft",0,1,at)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,recipe.recipeKey,Collections.singletonList("craft"),Collections.emptyMap()))));
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(new Job(main.scope,main.plan,route,null,main.stations,null)),
                Collections.emptyMap(),Collections.singletonMap(main.scope,Collections.singletonList(selection)));
        inspect(schedule,stack("wrought",1));
        RemoteOp craft=next(schedule);
        check(craft.kind==Kind.CRAFT&&craft.recipe==selection,"工作台按原生九格候选派发");
        List<String> used=new ArrayList<>(grid);used.set(0,"wrought");
        schedule.accept(new RemoteOp.Result(Collections.singletonList(stack("plate",1)),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),1,null,null,used));
        check(schedule.next()==null&&schedule.done(),"工作台已收齐");
    }
    private static Job machine(ExecutionPlan.Node recipe,List<SerialRoute.Node> nodes,Map<String,Capacity> limits){
        ExecutionPlan plan=ExecutionPlan.compile("machine",Collections.singletonList(recipe),Collections.singletonList(0));
        List<String> ids=new ArrayList<>();
        for(SerialRoute.Node node:nodes){ids.add(node.id);}
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,ids,limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        return new Job(scope(0),plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
    }
    private static void protectCarrier(boolean stored){
        String water="5:water:null";
        Address tank=new Address("world",0,2,4,1,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"mixed","plate",1,1,Collections.singletonMap("cell",1L),
                Collections.emptyMap(),Collections.singletonMap(water,500L),Collections.emptyList(),true);
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(at(2,0),"cell"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(at(2,1),"plate"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(tank,water),Capacity.fluid(4000));
        Job main=machine(recipe,Arrays.asList(new SerialRoute.Node("wet",SerialRoute.Kind.FLUID_INPUT,water,500,null,tank),
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"cell",1,at(2,0),null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,at(2,1),null)),limits);
        StationBindings stations=main.stations.putStorageContainer(at(10,0),2,Collections.singletonList(0));
        RemoteSchedule schedule=start(new Job(main.scope,main.plan,main.route,null,stations,null));
        Map<String,Contents> samples=new LinkedHashMap<>();
        samples.put("cell",new Contents(water,500,true));samples.put("other",new Contents(water,500,true));
        boolean fetched=!stored;
        for(int i=0;i<10;i++){
            RemoteOp op=next(schedule);
            if(op.kind==Kind.FLUID_FEED){
                check(fetched&&op.reservedItems.equals(Collections.singletonMap("cell",1L)),"注液必须在写前排除已预留整件");
                schedule.accept(ok(500,stack("cell",1),stack("empty",1)));
                check(next(schedule).kind==Kind.FEED,"预留容器仍可整件投入");return;
            }
            if(op.kind==Kind.TAKE){
                check(!fetched&&"other".equals(op.identity),"只可补取未预留载体");
                fetched=true;
            }else{check(!op.write(),"不得先执行其它投料");}
            schedule.accept(new RemoteOp.Result(fetched?Arrays.asList(stack("cell",1),stack("other",1)):
                    Collections.singletonList(stack("cell",1)),op.item==null?Collections.emptyMap():
                    Collections.singletonMap(op.item.slot,op.x()==10&&!fetched?stack("other",1):stack(null,0)),
                    Collections.emptyMap(),samples,op.write()?1:0,null,
                    op.fluid==tank?Tank.fromIdentity(null,0,4000):null));
        }
        throw new AssertionError("没有发出受保护的注液请求");
    }
    private static void wholeCarrier(boolean enough){
        String water="5:water:null";
        Address tank=new Address("world",0,2,4,1,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"mixed","plate",1,1,Collections.singletonMap("cell",1L),
                Collections.emptyMap(),Collections.singletonMap(water,500L),Collections.emptyList(),true);
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(at(2,0),"cell"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(at(2,1),"plate"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(tank,water),Capacity.fluid(4000));
        Job main=machine(recipe,Arrays.asList(new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"cell",1,at(2,0),null),
                new SerialRoute.Node("wet",SerialRoute.Kind.FLUID_INPUT,water,500,null,tank),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,at(2,1),null)),limits);
        RemoteSchedule schedule=start(main);
        for(int i=0;i<9;i++){
            RemoteOp op;
            try{op=schedule.next();}
            catch(IllegalStateException stop){
                check(!enough&&stop.getMessage().contains(water),stop.toString());return;
            }
            if(op.write()){
                check(enough&&op.kind==Kind.FEED,"一件满容器不能同时当物品和液体投入");
                schedule.accept(ok(1,stack("cell",1)));
                check(next(schedule).kind==Kind.FLUID_FEED,"整件投出后另一件可注液");return;
            }
            schedule.accept(new RemoteOp.Result(Collections.singletonList(stack("cell",enough?2:1)),
                    op.item==null?Collections.emptyMap():Collections.singletonMap(1,stack(null,0)),
                    Collections.emptyMap(),Collections.singletonMap("cell",new Contents(water,500,true)),0,null,
                    op.fluid==null?null:Tank.fromIdentity(null,0,4000)));
        }
        throw new AssertionError("没有完成整件与载液核对");
    }
    private static void displacedFluid(){
        Address tank=new Address("world",0,4,4,1,1);
        SerialRoute.Node input=new SerialRoute.Node("in",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,tank);
        check(RemoteMachine.displaced(input,Tank.fromIdentity("5:water:null",500,4000),true)==null,"同液保留抵扣");
        RemoteOp old=RemoteMachine.displaced(input,Tank.fromIdentity("3:oil:null",700,4000),true);
        check(old.kind==Kind.FLUID_CLEAR&&old.amount==700&&old.cleanupCapacity==-4000&&old.serverMove()
                &&!old.deposit()&&old.identity.equals("3:oil:null"),"异液只取已核验的独立输入量");
        check(old.withAmount(200).cleanupCapacity==-4000,"分次取回不可丢失分罐要求");
    }
    private static void fluid(boolean legacy){
        String water="5:water:null",distilled="9:distilled:null";
        Address tank=new Address("world",0,4,4,1,1);
        Endpoint output=at(4,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"wet","plate",1,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap(water,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("plate"),
                Collections.emptyMap(),Collections.singletonMap(water,Arrays.asList(water,distilled)),
                Collections.singletonMap(water,Collections.singletonMap(distilled,500L)));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.fluidKey(tank,water),Capacity.fluid(4000));
        limits.put(SerialRecipeConfiguration.alternativeFluidKey(tank,water,distilled),Capacity.fluid(4000));
        limits.put(SerialRecipeConfiguration.itemKey(output,"plate"),Capacity.item(64,64));
        Job job=machine(recipe,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.FLUID_INPUT,water,1000,null,tank),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,output,null)),limits);
        if(legacy){
            SerialRecipeConfiguration.SlotCandidates slot=new SerialRecipeConfiguration.SlotCandidates(0,"in",true,true,null,tank,
                    Arrays.asList(new SerialRecipeConfiguration.Candidate(true,water,1000,"NEI",true),
                            new SerialRecipeConfiguration.Candidate(true,distilled,500,"NEI",true)));
            SerialRoute route=job.route.withRecipes(job.route.recipes.withSlotCandidates(Collections.singletonList(slot)));
            job=new Job(job.scope,job.plan,route,null,job.stations,null);
        }
        RemoteSchedule schedule=start(job);
        check(next(schedule).kind==Kind.BAG,"流体树先核目标背包");schedule.accept(ok(0));
        for(;;){
            RemoteOp op=next(schedule);
            check(!op.write(),"核对输入罐和背包前禁止注液");
            schedule.accept(new RemoteOp.Result(Collections.singletonList(stack("filled",1)),
                    Collections.singletonMap(1,stack(null,0)),Collections.emptyMap(),
                    Collections.singletonMap("filled",new Contents(distilled,500,true)),0,null));
            if(op.kind==Kind.BAG){break;}
        }
        if(legacy){
            try{next(schedule);throw new AssertionError("旧逐槽流体记录不能放宽权限");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("逐槽"),expected.toString());}
            return;
        }
        RemoteOp op=next(schedule);
        check(op.kind==Kind.FLUID_FEED&&op.amount==500&&distilled.equals(op.identity),"使用同槽候选真实流体用量");
        schedule.accept(ok(500,stack("empty",1)));
        check(next(schedule).kind==Kind.COLLECT,"注液后等待收货");
        schedule.accept(ok(1,stack("empty",1),stack("plate",1)));
        check(schedule.next()==null&&schedule.done(),"流体配方已收齐");
    }
    private static void fluidSides()throws Exception{
        String water="5:water:null",oil="3:oil:null";
        Address left=new Address("world",0,4,4,1,0),right=new Address("world",0,4,4,1,1);
        Endpoint output=at(4,1);
        Map<String,Long> fluids=new LinkedHashMap<>();fluids.put(water,1000L);fluids.put(oil,500L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"dual-fluid","plate",1,1,Collections.emptyMap(),Collections.emptyMap(),
                fluids,Collections.emptyList(),true);
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.fluidKey(left,water),Capacity.fluid(4000));
        limits.put(SerialRecipeConfiguration.fluidKey(right,oil),Capacity.fluid(4000));
        limits.put(SerialRecipeConfiguration.itemKey(output,"plate"),Capacity.item(64,64));
        Job job=machine(recipe,Arrays.asList(
                new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,water,1000,null,left),
                new SerialRoute.Node("oil",SerialRoute.Kind.FLUID_INPUT,oil,500,null,right),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,output,null)),limits);
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(job));
        coexistence(job,water,oil);
        RemoteOp first=null,second=null;
        while(!stock.visits.isEmpty()){
            RemoteOp visit=stock.visits.removeFirst();
            if(visit.fluid!=null){if(first==null){first=visit;}else{second=visit;break;}}
        }
        check(first.kind==Kind.READ&&second.kind==Kind.READ,"同坐标不同 side 都必须生成独立 READ");
        check(first.fluid.side==0&&second.fluid.side==1,"READ 必须保留各自 side");
        stock.update(first,new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),
                0,null,tank(water,1000)));
        stock.update(second,new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),
                0,null,tank(oil,500)));
        RemoteOp.Result observed=new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),
                Collections.singletonMap(water,1000L),Collections.emptyMap(),0,null);
        stock.update(new RemoteOp(Kind.READ,null,left,null,0,null),observed);
        stock.update(new RemoteOp(Kind.READ,null,right,null,0,null),observed);
        check(stock.fluids(Collections.emptyMap(),false).get(water)==1000L,"同一物理罐两个面不能重复记账");
        check(stock.inputs.size()==2,"同坐标不同 side 的输入罐不得覆盖");
        check(stock.inputs.get(RemoteScheduleStock.fluidKey(left)).amountMb==1000
                &&stock.inputs.get(RemoteScheduleStock.fluidKey(right)).amountMb==500,"两个 side 分别保存服务端回执");
    }
    private static void coexistence(Job job,String water,String oil){
        Address at=new Address("world",0,8,4,1,3);
        StationBindings legacy=job.stations.putFluidPort(0,org.betterautosteve.task.TaskConfiguration.Role.SOURCE,water,at);
        for(boolean shared:new boolean[]{false,true}){
            StationBindings saved=shared?legacy.putStorageContainer(at(8,0),2,Collections.singletonList(0)):legacy;
            saved=saved.putStorageContainer(at(4,0),2,Collections.singletonList(0));
            Job bound=new Job(job.scope,job.plan,job.route,null,saved,null);
            RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(bound));
            int reads=0;
            for(RemoteOp visit:stock.visits){
                if(visit.fluid==null||visit.identity!=null){continue;}
                check(visit.x()==8,"不能探测同址机器的其它液格");
                check(stock.survey(visit)==(shared?5:0),"整仓与旧液种同址时仍需严格核实流体接口");
                reads++;
                stock.update(visit,new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),
                        Collections.singletonMap(oil,500L),Collections.emptyMap(),0,null));
            }
            check(reads==1,"同一储液方块只盘点一次");
            check(stock.fluids(Collections.emptyMap(),false).getOrDefault(oil,0L)==(shared?500L:0L),
                    "有整仓授权可使用当前液种，仅旧绑定不能扩大液种");
        }
    }
    private static Tank tank(String identity,int amount)throws Exception{
        int split=identity.indexOf(':');String name=identity.substring(split+1,identity.indexOf(':',split+1));
        Constructor<Tank> constructor=Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);
        constructor.setAccessible(true);return constructor.newInstance(name,"null",amount,4000);
    }
    private static void competingMolds(boolean rawCandidate){
        Endpoint first=Endpoint.inventory("world",0,8,4,0,4,0,1),second=first.inventorySlot(4,1,1);
        Endpoint input=first.inventorySlot(4,2,1),out=first.inventorySlot(4,3,1);
        Map<String,Long> molds=new LinkedHashMap<>();molds.put("wide",1L);molds.put("narrow",1L);
        Map<String,List<String>> alternatives=new LinkedHashMap<>();
        alternatives.put("wide",Arrays.asList("wide",rawCandidate?"kept":"shared","other"));
        alternatives.put("narrow",Arrays.asList("narrow","shared"));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","made",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,molds,1,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("made"),alternatives);
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(input,"raw"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(out,"made"),Capacity.item(64,64));
        Job base=machine(recipe,Arrays.asList(
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"made",1,out,null)),limits);
        Map<String,Endpoint> slots=new LinkedHashMap<>();slots.put("wide",first);slots.put("narrow",second);
        SerialRoute route=base.route.withCatalystBindings(Collections.singletonList(
                CatalystRouteBindings.Binding.forSlots(0,"press",slots,"setup")));
        ExecutionPlan plan=rawCandidate?ExecutionPlan.compile("kept-root",Collections.singletonList(recipe),Arrays.asList(0,1),
                Collections.singletonMap(1,"kept"),Collections.singletonMap(1,1L)):base.plan;
        RemoteSchedule schedule=start(new Job(base.scope,plan,route,null,null,null));
        if(!rawCandidate){check(next(schedule).kind==Kind.BAG,"模具树先核目标背包");schedule.accept(ok(0));}
        Map<Integer,Stack> empty=new LinkedHashMap<>();
        for(int slot:next(schedule).readSlots){empty.put(slot,stack(null,0));}
        schedule.accept(answer(0,empty,null));
        check(next(schedule).kind==Kind.BAG,"复核背包");
        schedule.accept(ok(0,stack("raw",1),stack("shared",1),stack("other",1),stack("kept",1)));
        RemoteOp wide=next(schedule);
        check(wide.kind==Kind.INSTALL&&"other".equals(wide.identity),"宽槽不能抢走保留成品或窄槽唯一模具");
        schedule.accept(ok(1,stack("raw",1),stack("shared",1),stack("kept",1)));
        RemoteOp narrow=next(schedule);
        check(narrow.kind==Kind.INSTALL&&"shared".equals(narrow.identity),"窄槽使用保留的模具");
    }
    private static void catalyst(boolean removed){
        Endpoint slot=Endpoint.inventory("world",0,8,4,0,3,0,1),input=slot.inventorySlot(3,1,1),out=slot.inventorySlot(3,2,1);
        Endpoint circuit=Endpoint.block("world",0,8,4,0,"gt-virtual-circuit",1,0,-1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"solidifier","made",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L),1,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList("made"),Collections.singletonMap("mold",Arrays.asList("mold","alternate")));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(input,"raw"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(out,"made"),Capacity.item(64,64));
        Job base=machine(recipe,Arrays.asList(
                new SerialRoute.Node("circuit",SerialRoute.Kind.SET_CIRCUIT,null,5,circuit,null),
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"made",1,out,null)),limits);
        SerialRoute route=base.route.withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(
                0,"solidifier",Collections.singletonMap("mold",slot),"setup")));
        RemoteSchedule schedule=start(new Job(base.scope,base.plan,route,null,base.stations,null));
        Map<Integer,Stack> empty=new LinkedHashMap<>();empty.put(0,stack(null,0));empty.put(2,stack(null,0));
        check(next(schedule).kind==Kind.BAG,"模具树先核目标背包");schedule.accept(ok(0));
        RemoteOp inspection=next(schedule);
        check(inspection.kind==Kind.READ&&inspection.catalystSlots.equals(Collections.singletonList(0))
                &&inspection.readSlots.contains(2),"模具输入和产物合并核实，只有模具槽走只读输入权限");schedule.accept(answer(0,empty,null));
        check(next(schedule).kind==Kind.BAG,"核实模具来源");schedule.accept(ok(0,stack("alternate",1),stack("raw",1)));
        RemoteOp setting=next(schedule);
        check(setting.kind==Kind.CIRCUIT&&setting.amount==5,"按配置顺序先设置电路");
        schedule.accept(ok(1,stack("alternate",1),stack("raw",1)));
        RemoteOp install=next(schedule);
        check(install.kind==Kind.INSTALL&&"alternate".equals(install.identity),"使用已核实的模具候选");
        schedule.accept(ok(1,stack("raw",1)));
        RemoteOp verify=next(schedule);
        check(verify.kind==Kind.READ&&verify.readSlots.equals(Collections.singletonList(0))
                &&verify.catalystSlots.equals(verify.readSlots)&&verify.automaticItemSide,"临投前只复核已选模具槽");
        if(removed){
            try{schedule.accept(answer(0,Collections.singletonMap(0,stack(null,0)),null));throw new AssertionError("模具已移走不能投料");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("模具"),"说明模具变化");}
            check(schedule.next()==null,"不补装不重发");return;
        }
        schedule.accept(answer(0,Collections.singletonMap(0,stack("alternate",1)),null));
        check(next(schedule).kind==Kind.FEED,"安装后再投料");schedule.accept(ok(1));
        check(next(schedule).kind==Kind.COLLECT,"完成前不归还模具");schedule.accept(ok(1,stack("made",1)));
        RemoteOp returned=next(schedule);
        check(returned.kind==Kind.RETURN&&returned.item.slot==0&&"alternate".equals(returned.identity),"原槽取回借用模具");
        schedule.accept(ok(1,stack("made",1),stack("alternate",1)));
        check(schedule.next()==null&&schedule.done(),"本轮只归还一次");
    }
    private static void nearbySources(){
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        Address far=new Address("world",0,10,4,1,0),near=new Address("world",0,3,4,1,0);
        StationBindings saved=main.stations.putStorageContainer(at(3,0),2,Collections.singletonList(0))
                .putFluidStore(far).putFluidStore(near);
        Job bound=new Job(main.scope,main.plan,main.route,null,saved,null);
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(bound));
        String water="5:water:null";
        for(RemoteOp visit:stock.visits){
            if(visit.item!=null&&visit.x()!=2){
                stock.update(visit,answer(0,Collections.singletonMap(0,stack("iron",2)),null));
            }else if(visit.fluid!=null){
                stock.update(visit,new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),
                        Collections.singletonMap(water,500L),Collections.emptyMap(),0,null));
            }
        }
        stock.position(7,4,1);
        check(stock.take("iron",false,1).x()==10&&stock.take(water,true,200).x()==10,"等距保留配置顺序");
        stock.position(3.5,4,1);
        RemoteOp take=stock.take("iron",false,1),drain=stock.take(water,true,200);
        check(take.x()==3&&take.amount==1&&!take.automaticItemSide,"近仓有同料时不绕远或改变访问授权");
        check(drain.x()==3&&drain.fluid.side==0&&drain.amount==200,"优先近罐并保留原面和缺量");
        stock.position(10.5,4,1);
        check(stock.take("iron",false,1).x()==10,"按实际位置重选取料点");
        stock.position(3.5,4,1);
        stock.update(take,answer(1,Collections.singletonMap(0,stack(null,0)),null));
        stock.update(drain,ok(200));
        check(stock.take("iron",false,1).x()==10&&stock.take(water,true,200).x()==10,"近仓已空时不折返");
    }
    private static void candidatePool(boolean nearest){
        Endpoint first=at(nearest?20:2,0),second=at(2,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"pool","dust",1,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),Arrays.asList("dust","other"));
        ExecutionPlan plan=ExecutionPlan.compile("pool",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node out=SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"dust",1)),Arrays.asList(first,second),Collections.emptyList()));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        Map<String,Long> vector=new LinkedHashMap<>();vector.put("dust",1L);vector.put("other",1L);
        for(Endpoint e:Arrays.asList(first,second)){
            caps.put(SerialRecipeConfiguration.itemKey(e,"dust"),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(e,"other"),SerialRecipeConfiguration.Capacity.item(64,64));
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(out)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,"pool",
                        Collections.singletonList("out"),caps,vector,Collections.emptyMap()))));
        Job job=new Job(scope(0),plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
        RemoteSchedule schedule=start(job);
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(job));
        RemoteOp read=stock.visits.getFirst();
        stock.update(read,answer(0,Collections.singletonMap(0,stack("other",1)),null));
        check(stock.items().containsKey("other"),"输出池保留经配置核实的同槽候选");
        stock.update(read,answer(0,Collections.singletonMap(0,stack("unrelated",1)),null));
        check(stock.items().isEmpty(),"共享输出槽不得开放非候选身份");
        inspect(schedule);
        schedule.stock.position(2,4,1);
        RemoteOp firstCollect=next(schedule);check(firstCollect.kind==Kind.COLLECT,"候选池收货");
        check(firstCollect.item.slot==(nearest?second:first).slot,"同一收货池先检查近处，等距保留原序");
        schedule.stock.position(20,4,1);
        String firstId=firstCollect.identity;schedule.accept(empty(firstCollect));
        RemoteOp candidate=next(schedule);
        for(int i=0;i<3&&firstId.equals(candidate.identity);i++){
            check(candidate.kind==Kind.COLLECT,"候选池继续检查输出");
            schedule.accept(empty(candidate));candidate=next(schedule);
        }
        check(candidate.kind==Kind.COLLECT&&!firstId.equals(candidate.identity),"候选池缺第一身份后检查其它身份");
        schedule.accept(empty(candidate));candidate=next(schedule);
        check(candidate.item.slot==(nearest?first:second).slot&&firstId.equals(candidate.identity),"第一槽全部候选缺失后必须检查第二个物理槽");
        schedule.accept(ok(1,stack(candidate.identity,1)));
        check(schedule.next()==null&&schedule.done(),"候选产物合计满足后停止");
    }
    private static void invalidStorage(boolean enough){
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        Job child=job(1,new int[]{3},new String[]{"ore"},new String[]{"iron"});
        Job linked=new Job(child.scope,child.plan,child.route,null,child.stations
                .putFluidStore(new Address("world",0,18,4,1,0))
                .putFluidStore(new Address("world",0,19,4,1,0)),child.target);
        RemoteSchedule schedule=new RemoteSchedule(Arrays.asList(main,linked),Collections.emptyMap(),Collections.emptyMap());
        Stack[] bag=new Stack[36];Arrays.fill(bag,stack(null,0));
        Snapshot missing=new Snapshot();
        missing.status=Snapshot.INVALID_STORE;missing.reason="已配置目标不存在";
        int skipped=0;
        while(!schedule.initialStockReady()){
            RemoteOp read=next(schedule);
            check(!read.write(),"全仓预检不得写入");
            if(read.kind==Kind.BAG){schedule.accept(ok(0,bag));continue;}
            if(read.x()==11||read.x()==18){
                missing.status=0;
                check(!schedule.skipInvalidStore(read,missing),"未知回执不得跳过");
                missing.status=Snapshot.INVALID_STORE;missing.nativeCleanup=true;
                check(!schedule.skipInvalidStore(read,missing),"原生清理不得跳过");
                missing.nativeCleanup=false;
                missing.rows.add(null);
                check(!schedule.skipInvalidStore(read,missing),"失效回执混入库存数据不得跳过");
                missing.rows.clear();
                check(schedule.skipInvalidStore(read,missing),"明确失效的补料共享仓应跳过");
                check(!schedule.skipInvalidStore(read,missing),"不能重复接纳失效回执");
                skipped++;
            }else if(read.x()==10){
                schedule.accept(answer(0,Collections.singletonMap(0,stack(enough?"iron":null,enough?1:0)),null,bag));
            }else if(read.fluid!=null){
                schedule.accept(new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),
                        Collections.singletonMap("water",500L),Collections.emptyMap(),0,null));
            }else{
                check(!schedule.skipInvalidStore(read,missing),"机器输出不能跳过");
                schedule.accept(empty(read,bag));
            }
        }
        check(skipped==2&&!schedule.stock.incomplete()&&schedule.stock.inaccessible(at(11,0))
                &&!schedule.stock.pickupStore(at(11,0)),"失效仓不能参与取料、腾位或再核实");
        check(schedule.stock.storedFluids().get("water")==500L,"失效罐后仍盘点有效罐");
        for(Job job:Arrays.asList(main,linked)){
            ChainPreflight.Scan scan=schedule.reportStock().poll(job,new ChainStock(),1);
            String details=String.join(" ",scan.skippedStores);
            check(scan.problems.isEmpty()&&details.contains("11,4,1")&&details.contains("18,4,1")
                    &&details.contains("已配置目标不存在"),"主任务和补料共享失效仓明细");
            if(job==main){check(scan.needs.isEmpty()==enough,"已失效仓不能遮住真实缺料");}
        }
        if(enough){
            RemoteOp take=next(schedule);
            check(take.kind==Kind.TAKE&&take.x()==10&&!schedule.skipInvalidStore(take,missing),"只从剩余有效仓取料，写入不能跳过");
            RemoteRun run=new RemoteRun(null,null,null,java.nio.file.Paths.get("."),null,"episode",main,Collections.emptyList());
            check(!run.status().containsKey("unverifiedStorage"),"足量时不展示失效仓储");
            try{
                schedule.accept(answer(0,Collections.singletonMap(0,stack(null,0)),null,bag));
                throw new AssertionError("最后一仓实物已被取走，必须立即停下");
            }catch(RemoteScheduleStock.Shortage shortage){
                run.shortage(shortage);
                TaskFailureFeedback feedback=TaskRunInputLock.routeFailure(true,run.status());
                check(feedback!=null&&feedback.lines.stream().anyMatch(line->line.contains("已跳过失效仓储")
                        &&line.contains("11,4,1")&&line.contains("18,4,1")),"运行中缺料也应保留本轮失效仓储信息");
            }
        }
        RemoteScheduleStock fresh=new RemoteScheduleStock(Arrays.asList(main,linked));
        check(fresh.pickupStore(at(11,0))&&fresh.visits.stream().anyMatch(op->op.fluid!=null&&op.x()==18),
                "新一轮必须重查原配置");
    }
    private static void alternateLayout(boolean originalValid){
        Job main=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        Job child=job(1,new int[]{3},new String[]{"ore"},new String[]{"iron"});
        Endpoint original=at(10,0),other=original.inventorySlot(3,0,1);
        Job linked=new Job(child.scope,child.plan,child.route,null,
                child.stations.putStorageContainer(other,3,Collections.singletonList(0)),child.target);
        RemoteSchedule schedule=new RemoteSchedule(Arrays.asList(main,linked),Collections.emptyMap(),Collections.emptyMap());
        Snapshot missing=new Snapshot();missing.status=Snapshot.INVALID_STORE;missing.reason="库存槽数已改变";
        Stack[] bag=new Stack[36];Arrays.fill(bag,stack(null,0));
        Endpoint valid=originalValid?original:other,stale=originalValid?other:original;
        while(!schedule.initialStockReady()){
            RemoteOp read=next(schedule);
            if(read.kind==Kind.BAG){schedule.accept(ok(0,bag));}
            else if(read.x()!=10){schedule.accept(empty(read,bag));}
            else if(read.item.inventorySlots==stale.inventorySlots){check(schedule.skipInvalidStore(read,missing),"过期布局可跳过");}
            else{schedule.accept(answer(0,Collections.singletonMap(0,stack("iron",1)),null,bag));}
        }
        check(schedule.stock.inaccessible(stale)&&!schedule.stock.inaccessible(valid)&&schedule.stock.pickupStore(valid)
                &&!schedule.stock.pickupStore(stale),"同址过期布局不能遮蔽有效授权");
        RemoteOp take=next(schedule);
        check(take.kind==Kind.TAKE&&take.item.sameInventorySlot(valid),"同槽必须使用本轮已核实的布局");
    }
    private static void machineAndStore(){
        Job shared=job(0,new int[]{10},new String[]{"iron"},new String[]{"plate"});
        RemoteSchedule schedule=start(new Job(shared.scope,shared.plan,shared.route,null,
                shared.stations.putFluidStore(new Address("world",0,10,4,1,0)),null));
        Snapshot missing=new Snapshot();missing.status=Snapshot.INVALID_STORE;missing.reason="原位置已无库存方块";
        int checked=0;
        while(!schedule.initialStockReady()){
            RemoteOp op=next(schedule);
            if(op.kind==Kind.BAG){schedule.accept(ok(0));continue;}
            check(!schedule.skipInvalidStore(op,missing),"同址机器和仓储不能跳过");
            schedule.accept(op.item==null?ok(0):empty(op));checked++;
        }
        check(checked==3,"须核实同址物品仓、机器输出和流体仓");
    }
    private static void alternateStore(boolean noPath){
        Job original=job(0,new int[]{2},new String[]{"iron"},new String[]{"plate"});
        Job main=new Job(original.scope,original.plan,original.route,null,
                original.stations.putStorageContainer(at(14,0),2,Collections.singletonList(0)),null);
        RemoteSchedule schedule=start(main);
        Stack[] bag=new Stack[36];Arrays.fill(bag,stack(null,0));
        while(!schedule.initialStockReady()){
            RemoteOp read=next(schedule);
            if(read.kind==Kind.BAG){schedule.accept(ok(0,bag));}
            else if(read.item.x>=10){schedule.accept(answer(0,Collections.singletonMap(0,stack("iron",1)),null,bag));}
            else{schedule.accept(empty(read,bag));}
        }
        RemoteOp take=next(schedule);
        check(take.kind==Kind.TAKE,"只派发一次取料");
        if(noPath){
            check(!schedule.skipUnreachable(RemoteOp.take(take.item,"iron",1,false)),"只跳过本次尚未发出的动作");
            check(schedule.skipUnreachable(take),"无路的首仓不再使用");
            check(!schedule.skipUnreachable(take),"同一失败不得重复跳过");
        }else{
            schedule.accept(answer(0,Collections.singletonMap(take.item.slot,stack(null,0)),null,bag));
        }
        RemoteOp other=next(schedule);
        check(other.kind==Kind.TAKE&&other.x()!=take.x()&&other.amount==1,"原仓已空或不可达后，只取另一仓的缺量");
        if(noPath){
            try{schedule.skipUnreachable(other);throw new AssertionError("所有仓都不可达时不能继续");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("无安全通路"),"应保留不可达原因");}
            check(schedule.next()==null,"不能循环选择不可达仓位");
        }else{
            try{
                schedule.accept(answer(0,Collections.singletonMap(other.item.slot,stack("iron",1)),null,bag));
                throw new AssertionError("原物仍在不能跳过拒绝");
            }catch(IllegalStateException expected){check(expected.getMessage().contains("未取到"),"明确拒绝必须停止");}
        }
    }
    private static void failureContext()throws Exception {
        Job child=job(1,new int[]{3},new String[]{"ore"},new String[]{"iron"});
        SupplyLink link=new SupplyLink(false,"iron","iron",child.scope,child.target.recipeKey);
        Job main=job(0,new int[]{2,4},new String[]{"iron","tin"},new String[]{"plate","gear"},link);
        RemoteSchedule schedule=new RemoteSchedule(Arrays.asList(main,child),
                Collections.singletonMap(main.scope,Collections.singletonMap(link,child)),Collections.emptyMap());
        inspect(schedule,stack("ore",1),stack("tin",1));
        RemoteOp feed=next(schedule);
        check(feed.kind==Kind.FEED&&feed.x()==3,"首条动作属于补料树");
        RemoteRun run=failureRun(main,schedule,feed);
        run.stop("服务端机器归属已变化",true);
        Map<String,Object> failure=run.status();
        check(child.scope.equals(failure.get("failureTreeScope"))&&Integer.valueOf(0).equals(failure.get("failureRecipe"))
                &&"n0-0".equals(failure.get("reviewNodeId"))&&Integer.valueOf(0).equals(failure.get("reviewIndex")),
                "补料树与投入步骤须成对冻结 "+failure);
        check("(3,4,1)".equals(failure.get("failureTarget"))&&"输入槽 0".equals(failure.get("failureSlot"))
                &&"服务端机器归属已变化".equals(failure.get("failureReason"))
                &&"NONE".equals(failure.get("batchFeedState")),"未派发投料只能显示原步骤和端点 "+failure);

        run=failureRun(main,schedule,feed);
        setRun(run,"dispatch",new RemoteDispatch(feed,new RemoteDispatch.IO(){
            public java.util.concurrent.Future<?> record(String state,long moved){throw new AssertionError("只读取回执状态");}
            public RemoteOp.Result poll(){throw new AssertionError("不提交动作");}
            public boolean dispatched(){return true;}
        }));
        run.stop("服务端回执超时",true);
        failure=run.status();
        check(Boolean.TRUE.equals(failure.get("unknown"))&&"UNKNOWN".equals(failure.get("batchFeedState"))
                &&"UNKNOWN".equals(failure.get("feedState")),"在途投料不可误报未投 "+failure);

        run=failureRun(main,schedule,feed);
        setRun(run,"fed",true);
        try{schedule.accept(ok(1));throw new AssertionError("锡不足应停止");}
        catch(RemoteScheduleStock.Shortage shortage){run.shortage(shortage);}
        failure=run.status();
        check(!failure.containsKey("failureRecipe")&&!failure.containsKey("reviewNodeId")&&!failure.containsKey("failureTarget")
                &&"主树".equals(failure.get("failureTree"))&&"CONFIRMED".equals(failure.get("feedState")),
                "整链库存不足不得误指引最后一个收到回执的补料步骤 "+failure);

        run=failureRun(main,null,null);
        run.stop("初始化联机任务时失败",true);
        failure=run.status();
        check("主树".equals(failure.get("failureTree"))&&failure.get("failureStage") instanceof String
                &&!failure.containsKey("failureRecipe")&&"NONE".equals(failure.get("feedState")),
                "开始前全局失败保留已知阶段与未投料证据 "+failure);
    }
    private static RemoteRun failureRun(Job main,RemoteSchedule schedule,RemoteOp op)throws Exception {
        RemoteRun run=new RemoteRun(null,null,null,java.nio.file.Paths.get("build","failure-test","stations"),null,
                "episode",main,Collections.emptyList());
        setRun(run,"schedule",schedule);setRun(run,"op",op);setRun(run,"checked",schedule!=null);
        return run;
    }
    private static void setRun(RemoteRun run,String name,Object value)throws Exception {
        java.lang.reflect.Field field=RemoteRun.class.getDeclaredField(name);
        field.setAccessible(true);field.set(run,value);
    }
    public static void main(String[] args)throws Exception{
        failureContext();
        invalidStorage(false);invalidStorage(true);machineAndStore();alternateLayout(false);alternateLayout(true);
        alternateStore(false);alternateStore(true);blockedCarrierStore();
        displacedFluid();fullBag();finalBag();wholeTaskShortage(false);wholeTaskShortage(true);outputPermissions();sharedSlot();earlyGoal();earlyFluidGoal();partialCarrier();stalledBatch();
        unavailable(true,false);unavailable(false,false);unavailable(false,true);
        parallel(false);parallel(true);supply();workbench();protectCarrier(false);protectCarrier(true);wholeCarrier(false);wholeCarrier(true);fluid(false);fluid(true);fluidSides();competingMolds(true);competingMolds(false);catalyst(true);catalyst(false);nearbySources();candidatePool(false);candidatePool(true);
        System.out.println("RemoteScheduleTest passed");
    }
}
