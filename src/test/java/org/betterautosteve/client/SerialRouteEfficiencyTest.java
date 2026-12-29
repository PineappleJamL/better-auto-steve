package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 实际调度、模拟到站和外界到货。用真实转移笔数和行走次数防止拆散整批。 */
public final class SerialRouteEfficiencyTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint A=Endpoint.inventory("world",0,5,4,0,2,0,1);
    private static final Endpoint B=Endpoint.inventory("world",0,9,4,0,2,0,1);
    private static final Endpoint IN=Endpoint.inventory("world",0,14,4,0,3,0,1);
    private static final Endpoint NEXT=IN.inventorySlot(3,1,1),OUT=IN.inventorySlot(3,2,1);
    private static final Endpoint OTHER=Endpoint.inventory("world",0,28,4,0,1,0,1);
    private SerialRouteEfficiencyTest(){}
    public static void main(String[] args)throws Exception {
        for(String mode:Arrays.asList("pickup","feed","collect","shared","relocated","empty","denied","machine","cleanup")){
            if(args.length==0||args[0].isEmpty()||mode.equals(args[0])){run(mode);}
        }
        timing();
    }

    private static void timing(){
        long[] now={0};
        List<String> lines=new ArrayList<>();
        SerialRouteTiming timing=new SerialRouteTiming(()->now[0],lines::add);
        timing.context("stages",2);timing.inventory(false);timing.inventoryDone();
        timing.waiting(SerialRouteRun.Progress.waiting());
        now[0]=5;timing.waiting(SerialRouteRun.Progress.busy());
        now[0]=7;timing.transfer("COLLECT",null,true);
        now[0]=11;timing.receipt(false);
        timing.finish("COMPLETED");
        if(!lines.get(0).contains("waitEmpty=1/1/0/7")||!lines.get(0).contains("readyToReceipt=1/1/0/4")
                ||!lines.get(0).contains("waitOutput=1/1/0/11")){throw new AssertionError(lines);}
        timing.inventory(false);timing.inventoryDone();
        now[0]=13;timing.output(true);now[0]=14;timing.output(true);
        now[0]=18;timing.output(false);now[0]=22;timing.transfer("COLLECT",null,true);
        now[0]=24;timing.receipt(true);now[0]=29;timing.output(false);
        now[0]=30;timing.transfer(null,"TANK_TO_CARRIER",true);now[0]=32;timing.receipt(false);
        timing.finish("COMPLETED");
        String line=lines.get(1);
        if(line.contains("waitEmpty=")||!line.contains("waitBatch=1/1/0/5")||!line.contains("waitRecheck=1/1/0/5")
                ||!line.contains("readyToReceipt=2/1/1/9")||!line.contains("waitOutput=1/1/0/19")){
            throw new AssertionError(lines);
        }
        timing.inventory(false);timing.inventoryDone();
        now[0]=40;timing.output(true);now[0]=45;timing.outputEmpty();
        now[0]=54;timing.finish("PAUSED");
        if(!lines.get(2).contains("waitEmpty=1/0/0/9")||!lines.get(2).contains("waitBatch=1/1/0/5")
                ||!lines.get(2).contains("waitOutput=1/0/0/14")){throw new AssertionError(lines);}
        timing.inventory(false);timing.inventoryDone();
        now[0]=61;timing.outputEmpty();now[0]=66;timing.overlap();
        now[0]=72;timing.overlap();now[0]=88;timing.resumed();
        now[0]=91;timing.transfer("COLLECT",null,true);now[0]=94;timing.receipt(false);
        timing.finish("COMPLETED");
        String parallel=lines.get(3);
        if(!parallel.contains("waitOverlap=1/1/0/22")||!parallel.contains("waitEmpty=1/1/0/5")
                ||!parallel.contains("waitRecheck=1/1/0/3")||!parallel.contains("readyToReceipt=1/1/0/3")
                ||!parallel.contains("waitOutput=1/1/0/33")){throw new AssertionError(lines);}
    }

    private static void run(String mode)throws Exception {
        boolean pick="pickup".equals(mode)||"relocated".equals(mode);
        boolean denied="denied".equals(mode);
        boolean empty="empty".equals(mode),shared="shared".equals(mode)||empty,collect="collect".equals(mode);
        FakeAccess access=new FakeAccess();
        access.delayWalk=true;access.autoProduce=false;access.allowedBusy=2;
        if(pick||denied){
            access.values.put(A.physicalSlotId(),new Stack("copper",denied?4:2,64,64));
            access.values.put(B.physicalSlotId(),new Stack("copper",6,64,64));
            access.values.put(B.inventorySlot(2,1,1).physicalSlotId(),new Stack("iron",3,64,64));
            if(denied){access.deniedTakeSource=B;}
        }else{
            access.bag.set(0,new Stack("copper",1,64,64));
            access.bag.set(1,new Stack("copper",4,64,64));
            access.bag.set(2,new Stack("iron",3,64,64));
        }
        if(collect){
            access.bag.set(0,new Stack("plate",63,64,64));
            access.bag.set(3,new Stack("plate",60,64,64));
        }
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put("copper",4L);inputs.put("iron",3L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","plate",collect?127:4,4,inputs,
                shared?Collections.singletonMap("slag",1L):Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("test",Collections.singletonList(recipe),Collections.singletonList(0));
        boolean cleanup="cleanup".equals(mode);
        Endpoint iron=cleanup?OTHER:NEXT;
        if(cleanup){access.values.put(iron.physicalSlotId(),new Stack("old",1,64,64));}
        Map<String,Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(IN,"copper"),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(iron,"iron"),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(OUT,"plate"),Capacity.item(64,64));
        if(shared){
            caps.put(SerialRecipeConfiguration.itemKey(OUT,"slag"),Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(OTHER,"plate"),Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(OTHER,"slag"),Capacity.item(64,64));
        }
        SerialRoute.Node out=shared?SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                Arrays.asList(new SerialRoute.Resource(false,"plate",4),new SerialRoute.Resource(false,"slag",1)),
                Arrays.asList(OUT,OTHER),Collections.emptyList()))
                :new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",4,OUT,null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("cu",SerialRoute.Kind.ITEM_INPUT,"copper",4,IN,null),
                new SerialRoute.Node("fe",SerialRoute.Kind.ITEM_INPUT,"iron",3,iron,null),out))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("cu","fe","out"),caps))));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(A,2).putStorageContainer(B,2);
        if("machine".equals(mode)){
            guardTiming(new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved),access);
            return;
        }
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        if(cleanup){
            port.guard=new MachineGuard("cleanup",(r,n,o,selectedRecipe)->{
                Stack current=access.values.get(iron.physicalSlotId());
                boolean dirty=current!=null&&"old".equals(current.item);
                return new MachineIsolation.Result(Collections.singleton("controller"),false,false,dirty,dirty?"残留":"");
            });
        }
        SerialRouteRun run=new SerialRouteRun(route,port);
        boolean produced=false,moved=false;
        int stores=0,outputTrips=0,polls=-1;
        for(int i=0;i<300&&run.running();i++){
            Endpoint prior=access.walk;
            access.sequence++;run.tick();
            if(!run.checkingGoal()&&prior==null&&access.walk!=null){
                if(access.walk.x==A.x||access.walk.x==B.x){stores++;}
                if(produced){outputTrips++;}
            }
            if(!moved&&"relocated".equals(mode)&&!run.checkingGoal()){
                access.values.put(A.physicalSlotId(),new Stack("copper",2+access.values.remove(B.physicalSlotId()).count,64,64));
                moved=true;
            }
            if(!produced&&access.attemptedFeedItems.contains("iron")){
                if(empty){
                    if(polls<0){polls=access.slotPolls;}
                    if(!Boolean.TRUE.equals(run.status().get("waiting"))){continue;}
                    if(access.slotPolls-polls!=2){throw new AssertionError("同一个空槽不应按材料重复读取 "+(access.slotPolls-polls));}
                }
                access.values.put(OUT.physicalSlotId(),new Stack("plate",4,64,64));
                if(shared){access.values.put(OTHER.physicalSlotId(),new Stack("slag",1,64,64));}
                produced=true;
            }
        }
        System.out.println(mode+" visits="+stores+" outputTrips="+outputTrips+" actions="+access.actions);
        if(!"COMPLETED".equals(run.status().get("phase"))||access.values.get(IN.physicalSlotId()).count!=4
                ||access.values.get(iron.physicalSlotId()).count!=3
                ||cleanup&&!"INPUT_CLEANUP".equals(access.actions.get(0))
                ||access.bag.stream().filter(stack->"plate".equals(stack.item)).mapToInt(stack->stack.count).sum()!=(collect?127:4)){
            throw new AssertionError(run.status()+" "+access.actions);
        }
        if("pickup".equals(mode)&&(stores!=1||Collections.frequency(access.actions,"TAKE")!=2)){
            throw new AssertionError("同一仓足够取齐时不应先访问不足的零头仓");
        }
        if(denied&&(access.values.get(B.physicalSlotId()).count!=6||access.values.get(A.physicalSlotId()).count!=0)){
            throw new AssertionError("同仓提示不能代替许可，拒绝后仍须复查其它授权仓");
        }
        if("feed".equals(mode)&&Collections.frequency(access.actions,"FEED")!=2){throw new AssertionError("整份原料无需拆投");}
        if(collect&&(Collections.frequency(access.actions,"COLLECT")!=1||access.bag.get(3).count!=64)){
            throw new AssertionError("一栈可完整合堆时无需拆收");
        }
        if(shared&&(outputTrips!=(empty?2:1)||access.bag.stream().noneMatch(stack->"slag".equals(stack.item)&&stack.count==1))){
            throw new AssertionError("同一共享端点应一次访问检查全部物品");
        }
    }

    private static void guardTiming(SerialRouteWorldPort port,FakeAccess access)throws Exception {
        List<String> lines=new ArrayList<>();
        java.lang.reflect.Field field=SerialRouteWorldPort.class.getDeclaredField("timing");
        field.setAccessible(true);
        field.set(port,new SerialRouteTiming(()->access.sequence,lines::add));
        port.timingContext("guard",0);
        boolean[] busy={true};
        port.guard=new MachineGuard("guard",(route,nodes,ownership,selectedRecipe)->new MachineIsolation.Result(
                Collections.singleton("machine"),false,busy[0],false,busy[0]?"加工中":""));
        for(int i=0;i<100&&!port.guard.waiting();i++){
            access.sequence++;port.goalMet();
        }
        long inventory=access.sequence-1;
        if(!port.canYield()){throw new AssertionError("机器占用时应允许其它独立批次借用角色");}
        for(int i=0;i<3;i++){access.sequence++;port.goalMet();}
        port.yieldTiming();
        access.sequence+=17;port.resumeReads();
        busy[0]=false;
        if(!Boolean.FALSE.equals(port.goalMet())){throw new AssertionError("重新读取后应允许执行");}
        port.reportTerminal("PAUSED");
        String line=lines.get(0);
        if(!line.contains("inventory=1/1/0/"+inventory+" ")||!line.contains("waitMachine=1/1/0/3")
                ||!line.contains("waitOverlap=1/1/0/17")||line.contains("waitOutput=")){
            throw new AssertionError("机器等待和交接不能计入盘点或收货 "+line);
        }
    }
}
