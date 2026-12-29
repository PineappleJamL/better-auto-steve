package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 分组路线实际走盘点、按需取货、投料和写前回执。 */
public final class ConfiguredOutputStockTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint OUT=Endpoint.inventory("world",0,12,4,0,2,1,1);
    private static final Endpoint FINAL=Endpoint.inventory("world",0,13,4,0,2,1,1);

    private static void nearGoal()throws Exception{
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.delayWalk=true;access.autoProduce=false;
        ExecutionPlan.Node middle=new ExecutionPlan.Node(0,"r0","dust",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node root=new ExecutionPlan.Node(1,"r1","product",1,1,Collections.singletonMap("dust",1L),
                Collections.emptyMap(),Collections.singletonList(0),true);
        ExecutionPlan plan=ExecutionPlan.compile("near",Arrays.asList(middle,root),Collections.singletonList(1));
        Endpoint third=Endpoint.inventory("world",0,14,4,0,2,1,1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in0",SerialRoute.Kind.ITEM_INPUT,"ore",1,FINAL.inventorySlot(2,0,1),null),
                SerialRoute.Node.collection("out0",new SerialRoute.CollectionOutput(
                        Collections.singletonList(new SerialRoute.Resource(false,"dust",1)),Arrays.asList(FINAL,third),Collections.emptyList())),
                new SerialRoute.Node("in1",SerialRoute.Kind.ITEM_INPUT,"dust",1,OUT.inventorySlot(2,0,1),null),
                new SerialRoute.Node("out1",SerialRoute.Kind.ITEM_OUTPUT,"product",1,OUT,null)))
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(group(0,"ore","dust",FINAL),group(1,"dust","product",OUT))));
        StationBindings stores=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(Endpoint.inventory("world",0,11,4,0,2,0,1),2);
        access.values.put(OUT.physicalSlotId(),new Stack("product",1,64,64));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",stores));
        for(int tick=0;tick<100&&run.running();tick++){access.sequence++;run.tick();}
        if(!"COMPLETED".equals(run.status().get("phase"))||access.slotPolls!=1||!access.actions.isEmpty()){
            throw new AssertionError("首站可满足目标时不应绕到中间站 "+access.slotPolls+" "+run.status());
        }
    }

    private static SerialRecipeConfiguration.Group group(int id,String input,String output,Endpoint slot){
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(slot.inventorySlot(2,0,1),input),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(slot,output),SerialRecipeConfiguration.Capacity.item(64,64));
        return new SerialRecipeConfiguration.Group(id,"r"+id,Arrays.asList("in"+id,"out"+id),capacities);
    }

    private static void check(boolean shared,boolean wrong,boolean finished,boolean duplicate)throws Exception{
        ExecutionPlan.Node middle=new ExecutionPlan.Node(0,"r0","dust",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node root=new ExecutionPlan.Node(1,"r1","product",1,1,Collections.singletonMap("dust",duplicate?2L:1L),
                Collections.emptyMap(),Collections.singletonList(0),true);
        ExecutionPlan plan=ExecutionPlan.compile("old-stock",Arrays.asList(middle,root),Collections.singletonList(1));
        if(!wrong&&!duplicate){plan=plan.withUnavailableRecipes(Collections.singletonMap(0,"测试未解析"));}
        SerialRoute.Node collection=shared?SerialRoute.Node.collection("out0",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"dust",1)),Collections.singletonList(OUT),Collections.emptyList()))
                :new SerialRoute.Node("out0",SerialRoute.Kind.ITEM_OUTPUT,"dust",1,OUT,null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in0",SerialRoute.Kind.ITEM_INPUT,"ore",1,OUT.inventorySlot(2,0,1),null),collection,
                new SerialRoute.Node("in1",SerialRoute.Kind.ITEM_INPUT,"dust",duplicate?2:1,FINAL.inventorySlot(2,0,1),null),
                new SerialRoute.Node("out1",SerialRoute.Kind.ITEM_OUTPUT,"product",1,FINAL,null)))
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(group(0,"ore","dust",OUT),group(1,"dust","product",FINAL))));
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;
        if(shared){access.stockSide=3;access.allowedSide=3;}
        access.values.put(OUT.physicalSlotId(),new Stack(wrong?"ore":"dust",duplicate?1:64,64,64));
        if(finished){access.values.put(FINAL.physicalSlotId(),new Stack("product",1,64,64));}
        StationBindings saved=duplicate?StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(OUT.inventorySlot(2,0,1),2,Collections.singletonList(1)):null;
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved));
        for(int i=0;i<150&&run.running()&&run.missing()==null;i++){
            access.sequence++;run.tick();
            if(access.actions.contains("FEED")){access.values.put(FINAL.physicalSlotId(),new Stack("product",1,64,64));}
        }
        if(wrong||duplicate){
            if(run.missing()==null||!"ore".equals(run.missing().identity)||!access.actions.isEmpty()){
                throw new AssertionError("输出槽不得扩大授权或重复记账 "+run.status()+access.actions);
            }
        }else if(!"COMPLETED".equals(run.status().get("phase"))||access.values.get(OUT.physicalSlotId()).count!=(finished?64:63)
                ||!access.actions.equals(finished?Collections.emptyList():Arrays.asList("COLLECT","FEED","COLLECT"))){
            throw new AssertionError("仅取一份已有中间品并跳过上游 "+run.status()+access.actions);
        }
    }

    private static void partial(boolean shared)throws Exception{
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"r0","dust",2,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("partial",Collections.singletonList(root),Collections.singletonList(0));
        SerialRoute.Node output=shared?SerialRoute.Node.collection("out0",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"dust",1)),Collections.singletonList(OUT),Collections.emptyList()))
                :new SerialRoute.Node("out0",SerialRoute.Kind.ITEM_OUTPUT,"dust",1,OUT,null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in0",SerialRoute.Kind.ITEM_INPUT,"ore",1,OUT.inventorySlot(2,0,1),null),output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(0,"ore","dust",OUT))));
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;access.bag.set(0,new Stack("ore",2,64,64));
        access.values.put(OUT.physicalSlotId(),new Stack("dust",1,64,64));
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
        for(int tick=0;tick<180&&run.running();tick++){access.sequence++;run.tick();}
        if(!run.running()||Collections.frequency(access.actions,"FEED")!=1||access.bag.get(0).count!=1){
            throw new AssertionError("已抵扣的旧货不能再次结算新批次 "+run.status()+access.actions);
        }
        access.values.put(OUT.physicalSlotId(),new Stack("dust",1,64,64));
        for(int tick=0;tick<120&&run.running();tick++){access.sequence++;run.tick();}
        if(!"COMPLETED".equals(run.status().get("phase"))||Collections.frequency(access.actions,"FEED")!=1){
            throw new AssertionError("新增一件后应完成 "+run.status()+access.actions);
        }
    }

    public static void main(String[] args)throws Exception{
        nearGoal();
        partial(false);partial(true);
        check(false,false,false,false);
        check(true,false,false,false);
        check(false,true,false,false);
        check(false,false,false,true);
        check(false,false,true,false);
        String failure=TaskFailureFeedback.from(Collections.singletonMap("reason","配方节点 31：NEI 原生键无法关联到当前输入气泡")).reason;
        if(!failure.contains("31")||!failure.contains("输入")){throw new AssertionError(failure);}
        System.out.println("ConfiguredOutputStockTest: 11 checks passed");
    }
}
