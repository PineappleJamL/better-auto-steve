package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.FluidBinding;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskRuntime.Slot;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import java.util.Arrays;
import java.util.List;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Collections;

/** 本轮内的位置只引导近距复核。变动时找其它授权仓，不能借旧读数完成补料。 */
public final class SerialRunStockTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private final SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
    private final ExecutionPlan plan=ExecutionPlan.compile("plate",Collections.singletonList(new ExecutionPlan.Node(
            0,"press","plate",2,1,Collections.singletonMap("ore",1L),Collections.emptyMap(),
            Collections.emptyList(),true)),Collections.singletonList(0));
    private final SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.emptyList())
            .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
    private final Endpoint a=Endpoint.inventory("world",0,5,4,0,2,0,1);
    private final Endpoint b=Endpoint.inventory("world",0,11,4,0,2,0,1);
    private final StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
            .putStorageContainer(a,2).putStorageContainer(b,2);

    private SerialRunStockTest()throws Exception { }
    public static void main(String[] args)throws Exception {
        for(int mode=0;mode<6;mode++){new SerialRunStockTest().run(mode);}
        for(int change=0;change<3;change++){new SerialRunStockTest().recheckAfterSupply(change);}
        new SerialRunStockTest().knownTank();
        new SerialRunStockTest().orderAndReceipts();
        new SerialRunStockTest().partialRead();
        new SerialRunStockTest().sharedTour();
        new SerialRunStockTest().mixedTour();
        new SerialRunStockTest().aisle();
        System.out.println("SerialRunStockTest passed");
    }
    // 12:00 链接树日志的连续六站。固定平坦过道，逐次按正式触及半径和站位候选判断是否需要再走。
    private void aisle()throws Exception {
        SerialRunStock stock=new SerialRunStock();
        stock.last=Endpoint.inventory("world",0,21,64,19,2,0,1);
        List<List<Endpoint>> points=new java.util.ArrayList<>();
        for(int x=17;x>=12;x--){points.add(Collections.singletonList(Endpoint.inventory("world",0,x,64,20,2,0,1)));}
        int[] order=SerialRunStock.order(6,-1);
        stock.ports(order,0,new int[0],points,Collections.emptyList(),false,i->false,i->false,i->false);
        double x=21.5;
        int walks=0;
        boolean[] seen=new boolean[6];
        for(int index:order){
            List<Endpoint> target=points.get(index);
            if(!CommonWorkspace.withinReach(target,0,x,64,19.5)){
                int[] stand=CommonWorkspace.select(target,0,x,64,19.5,(a,y,z)->y==64&&z==19);
                x=stand[0]+0.5;walks++;
            }
            if(seen[index]||!CommonWorkspace.withinReach(target,0,x,64,19.5)){throw new AssertionError("重复或远读");}
            seen[index]=true;
        }
        System.out.println("aisle walks="+walks+" checks="+order.length+" end="+x);
        if(walks>2||x!=16.5){throw new AssertionError("连续输出应合并行程 "+Arrays.toString(order));}
    }
    private void mixedTour(){
        SerialRunStock stock=new SerialRunStock();
        stock.last=Endpoint.inventory("world",0,0,4,0,2,0,1);
        List<List<Endpoint>> points=new java.util.ArrayList<>();
        for(int x:new int[]{-12,4,-6,-2}){
            points.add(Collections.singletonList(Endpoint.inventory("world",0,x,4,0,2,0,1)));
        }
        int[] items={0,1,2,3},fluids={0};
        FluidBinding tank=new FluidBinding(0,Role.SOURCE,"5:water:null",new Address("world",0,4,4,0,1));
        boolean[] steps=stock.ports(items,0,fluids,points,Collections.singletonList(tank),false,i->i>=2,i->false,i->false);
        if(!Arrays.equals(items,new int[]{2,3,1,0})||!Arrays.equals(steps,new boolean[]{false,false,false,true,false})){
            throw new AssertionError("已复用站点不应拉远路线，物品和液口同站相邻 "+Arrays.toString(items));
        }
    }
    private void sharedTour()throws Exception {
        Endpoint middle=Endpoint.inventory("world",0,7,4,0,2,0,1);
        StationBindings targets=saved.putStorageContainer(middle,2);
        for(Endpoint at:Arrays.asList(a,b,middle)){access.values.put(at.physicalSlotId(),new Stack("ore",1,64,64));}
        SerialRouteWorldPort seed=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        access.values.put(b.physicalSlotId(),new Stack("plate",2,64,64));
        for(int i=0;i<50&&!Boolean.TRUE.equals(seed.goalMet());i++){access.sequence++;}
        access.values.put(b.physicalSlotId(),new Stack("ore",1,64,64));
        access.craftStockChecks.clear();
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",targets);
        port.shareLocations(seed);
        ChainStock stock=new ChainStock();
        for(int i=0;i<50;i++){
            access.sequence++;
            if(port.pollPreflight(stock,Collections.emptyMap())!=null){break;}
        }
        System.out.println("warehouse tour from 11="+access.craftStockChecks);
        if(!access.craftStockChecks.equals(Arrays.asList(11,7,5))){throw new AssertionError("从当前已到达位置就近查仓，不能往返");}
    }

    private void recheckAfterSupply(int change)throws Exception {
        Endpoint middle=Endpoint.inventory("world",0,7,4,0,2,0,1);
        StationBindings stores=saved.putStorageContainer(middle,2);
        ExecutionPlan request=ExecutionPlan.compile("repeat",Collections.singletonList(new ExecutionPlan.Node(
                0,"press","plate",3,1,Collections.singletonMap("ore",1L),Collections.emptyMap(),
                Collections.emptyList(),true)),Collections.singletonList(0));
        access.delayWalk=true;
        for(Endpoint at:Arrays.asList(a,b)){access.values.put(at.physicalSlotId(),new Stack("plate",1,64,64));}
        SerialRouteWorldPort parent=new SerialRouteWorldPort(access,()->access.sequence,route,request,"episode",stores);
        SerialRouteRun run=new SerialRouteRun(route,parent);
        for(int i=0;i<120&&run.running()&&run.missing()==null;i++){access.sequence++;run.tick();}
        if(run.missing()==null||run.missing().amount!=1){throw new AssertionError("首次应缺一件 "+run.status());}
        // 子树带回一件。在取回期间，玩家可能清空原货位，或把实物移到第三个仓库。
        access.bag.set(0,new Stack("plate",1,64,64));
        if(change>0){access.values.remove(b.physicalSlotId());}
        if(change==1){access.values.put(middle.physicalSlotId(),new Stack("plate",1,64,64));}
        parent.refreshMissingInput();run.retryMissing();access.groupReads=0;
        for(int i=0;i<120&&run.running()&&run.missing()==null;i++){access.sequence++;run.tick();}
        System.out.println("after supply change="+change+" reads="+access.groupReads+" state="+run.status().get("phase"));
        if(access.groupReads!=(change==0?2:3)||!access.actions.isEmpty()
                ||(change==2?run.missing()==null||run.missing().amount!=1:!"COMPLETED".equals(run.status().get("phase")))){
            throw new AssertionError("补料后应先实查两个旧货位，失效才扩大核查 "+run.status());
        }
    }
    private void knownTank()throws Exception {
        String water="5:water:null";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"wet",water,1000,1000,Collections.emptyMap(),
                Collections.singletonMap("shell",1L),Collections.singletonMap(water,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan wet=ExecutionPlan.compile("wet",Collections.singletonList(recipe),Collections.singletonList(0));
        StationBindings stores=StationBindings.empty(wet,"world","episode",PLAYER,0)
                .putFluidPort(0,Role.SOURCE,water,new Address("world",0,19,4,0,1)).putStorageContainer(a,2);
        access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.delayWalk=true;
        access.fluidByPort=new java.util.LinkedHashMap<>();access.fluidByPort.put(19,1000);
        SerialRouteWorldPort seed=new SerialRouteWorldPort(access,()->access.sequence,route,wet,"episode",stores);
        for(int pass=0;pass<3;pass++){
            if(pass==2){
                access.fluidByPort.put(19,0);
                // 另一分支远读 a 后人物仍在原罐。空罐须重新核实，远读物品仓不改变出发点。
                SerialRouteWorldPort near=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
                near.shareLocations(seed);
                access.values.put(a.physicalSlotId(),new Stack("plate",2,64,64));
                for(int i=0;i<50&&!Boolean.TRUE.equals(near.goalMet());i++){access.sequence++;}
                stores=stores.putStorageContainer(Endpoint.inventory("world",0,19,4,0,2,0,1),2);
            }
            SerialRoute checkRoute=route;
            if(pass==2){
                // 首选罐读完后仍有两个独立输出，剩余路线不可再次索引该罐。
                Endpoint c=Endpoint.inventory("world",0,4,4,0,2,0,1);
                checkRoute=new SerialRoute("world",PLAYER,0,Arrays.asList(
                        new SerialRoute.Node("first",SerialRoute.Kind.ITEM_OUTPUT,"shell",1,c,null),
                        new SerialRoute.Node("second",SerialRoute.Kind.ITEM_OUTPUT,"shell",1,b,null)))
                        .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                                new SerialRecipeConfiguration.Group(0,"wet",Arrays.asList("first","second"),Collections.emptyMap()))));
            }
            SerialRouteWorldPort current=new SerialRouteWorldPort(access,()->access.sequence,checkRoute,wet,"episode",stores);
            current.shareLocations(seed);access.groupReads=0;access.tankPolls=0;
            Boolean result=null;
            List<Integer> stops=new java.util.ArrayList<>();
            for(int i=0;i<90&&result==null;i++){
                access.sequence++;Endpoint before=access.walk;result=current.goalMet();
                if(access.walk!=null&&access.walk!=before){stops.add(access.walk.x);}
            }
            if(!Boolean.valueOf(pass!=2).equals(result)||access.groupReads!=(pass==1?0:pass==2?2:1)||access.tankPolls!=1
                    ||pass==2&&(!stops.equals(Arrays.asList(11,4))||access.slotPolls!=2||access.nearSourceReads!=0)){
                throw new AssertionError("只按同轮液源位置优先复核，不得拿空罐完成 "+pass+" "+access.groupReads+" "+access.tankPolls+" "+stops);
            }
        }
    }
    private void partialRead()throws Exception {
        access.bag.set(0,new Stack("plate",2,64,64));
        access.values.put(a.physicalSlotId(),new Stack("plate",10,64,64));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        port.monitor.observed("plate",false,12);
        ChainStock stock=new ChainStock();
        for(int i=0;i<50;i++){
            access.sequence++;
            if(port.pollPreflight(stock,Collections.emptyMap())!=null){
                if(access.groupReads!=0||port.monitor.snapshot().rows.get(0).stock!=12){
                    throw new AssertionError("只核背包时不能用局部数量覆盖上次完整盘点");
                }
                return;
            }
        }
        throw new AssertionError("足量背包应直接通过");
    }

    private void orderAndReceipts(){
        SerialRunStock hints=new SerialRunStock();
        List<List<Endpoint>> stores=Arrays.asList(Collections.singletonList(a),Collections.singletonList(b));
        hints.observe(stores.get(0),Collections.singletonList(new Slot(a,"plate",2,64,64)));
        hints.observe(stores.get(1),Collections.singletonList(new Slot(b,"plate",5,64,64)));
        if(hints.firstStore(stores,2,Collections.singleton("plate"))!=1){throw new AssertionError("优先足量仓库");}
        Endpoint player=Endpoint.player("world",0,PLAYER,"player-main",1,0);
        hints.confirmed(new TransferIntent("task","snapshot",1,"take",0,"episode",1,TaskSession.Kind.TAKE,
                "plate",4,b,player,5,0,64,64,0,0),null);
        if(hints.firstStore(stores,2,Collections.singleton("plate"))!=0){throw new AssertionError("按已确认余量改选");}
        hints.last=b;
        int[] order=SerialRunStock.order(2,-1);
        hints.nearbyOutputs(order,0,stores);
        if(!Arrays.equals(order,new int[]{1,0})){throw new AssertionError("从已到达的输出口开始，不能漏查");}
        String water="5:water:null";
        Address front=new Address("world",0,4,4,0,1),back=new Address("world",0,4,4,0,2);
        List<FluidBinding> tanks=Arrays.asList(new FluidBinding(0,Role.SOURCE,water,front),
                new FluidBinding(0,Role.SOURCE,water,back));
        hints.tank(back,water,4000);
        if(hints.firstTank(tanks,water)!=1||hints.firstTank(tanks.subList(0,1),water)!=-1){
            throw new AssertionError("同储罐不能跨面借用读数");
        }
        hints.tank(back,water,0);
        if(hints.firstTank(tanks,water)!=-1){throw new AssertionError("空罐读数应清除旧位置");}
    }

    private void run(int mode)throws Exception {
        access.delayWalk=true;
        access.autoProduce=false;
        access.values.put(b.physicalSlotId(),new Stack("plate",2,64,64));
        SerialRouteWorldPort parent=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        ChainStock ledger=new ChainStock();
        for(int i=0;i<80;i++){
            access.sequence++;
            if(parent.pollPreflight(ledger,Collections.emptyMap())!=null){break;}
        }
        if(access.groupReads!=2){throw new AssertionError("初次盘点应核实两个仓库");}
        parent.resetPreflight();
        if(mode==1||mode==2){access.values.remove(b.physicalSlotId());}
        if(mode==1){access.values.put(a.physicalSlotId(),new Stack("plate",2,64,64));}
        if(mode==3){parent=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);}
        if(mode==5){
            SerialRouteWorldPort requester=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
            requester.inheritSupplyStock(parent);
            SerialRouteRun root=new SerialRouteRun(route,requester);
            for(int i=0;i<30&&root.running()&&root.missing()==null;i++){access.sequence++;root.tick();}
            if(root.missing()==null||root.missing().amount!=2){throw new AssertionError("实盘缺两件");}
            parent=requester;
            access.values.put(b.physicalSlotId(),new Stack("plate",1,64,64));
            access.bag.set(0,new Stack("plate",1,64,64));
        }
        StationBindings allowed=mode==4?StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(a,2):saved;
        SerialRouteWorldPort child=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",allowed,
                SerialRouteRun.Missing.preflight("plate",false,2,2));
        child.inheritSupplyStock(parent);
        SerialRouteRun run=new SerialRouteRun(route,child);
        access.groupReads=0;
        for(int i=0;i<120&&run.running()&&run.missing()==null;i++){access.sequence++;run.tick();}
        if(mode==2||mode==4){
            if(run.missing()==null||!access.actions.isEmpty()){throw new AssertionError("失效或未授权来源 "+run.status());}
        }else{
            if(!"COMPLETED".equals(run.status().get("phase"))||access.actions.size()!=1||access.bag.get(0).count!=2){
                throw new AssertionError("补料只应搬一次 "+run.status());
            }
            int expected=mode==0||mode==5?2:3;
            if(access.groupReads!=expected){throw new AssertionError("mode="+mode+" expected="+expected+" groupReads="+access.groupReads);}
        }
    }
}
