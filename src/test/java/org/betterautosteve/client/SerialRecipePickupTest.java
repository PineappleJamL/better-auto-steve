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

/** 同配方可集中备料，机器仍按实际容量分批投收。 */
public final class SerialRecipePickupTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private SerialRecipePickupTest(){}

    public static void main(String[] args)throws Exception {
        run(3,false,36,false,64,false);
        run(1,true,36,false,64,false);
        run(3,false,2,false,64,false);
        run(3,false,36,true,64,false);
        run(3,false,36,false,3,false);
        run(3,false,36,false,64,true);
        run(3,false,2,false,64,true);
        twoOutputStacks(64);
        twoOutputStacks(1);
        System.out.println("SerialRecipePickupTest passed");
    }

    private static void twoOutputStacks(int limit)throws Exception{
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","plate",4L*limit,2L*limit,
                Collections.singletonMap("copper",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("two-stacks",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint in=Endpoint.inventory("world",0,10,4,0,3,0,1);
        Endpoint a=in.inventorySlot(3,1,1),b=in.inventorySlot(3,2,1);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(in,"copper"),SerialRecipeConfiguration.Capacity.item(64,1));
        caps.put(SerialRecipeConfiguration.itemKey(a,"plate"),SerialRecipeConfiguration.Capacity.item(limit,64));
        caps.put(SerialRecipeConfiguration.itemKey(b,"plate"),SerialRecipeConfiguration.Capacity.item(limit,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"copper",1,in,null),
                SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                        Collections.singletonList(new SerialRoute.Resource(false,"plate",2L*limit)),
                        Arrays.asList(a,b),Collections.emptyList()))))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("in","out"),caps))));
        Endpoint chest=Endpoint.inventory("world",0,5,4,0,2,0,1);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(chest,2);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;
        for(int i=2;i<36;i++){access.bag.set(i,new Stack("private",64,64,64));}
        access.values.put(chest.physicalSlotId(),new Stack("copper",2,64,64));
        access.values.put(in.physicalSlotId(),new Stack(null,0,64,1));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        SerialRouteRun task=new SerialRouteRun(route,port);
        for(int i=0;i<150&&task.running()&&access.collectedSources.size()<2;i++){
            access.sequence++;task.tick();
            if(access.values.get(in.physicalSlotId()).count==1){
                if(access.values.get(chest.physicalSlotId()).count!=1){throw new AssertionError("预取挤占了第二组产物的背包位置");}
                access.values.put(in.physicalSlotId(),new Stack(null,0,64,1));
                access.values.put(a.physicalSlotId(),new Stack("plate",limit,limit,64));
                access.values.put(b.physicalSlotId(),new Stack("plate",limit,limit,64));
            }
        }
        if(access.collectedSources.size()!=2){throw new AssertionError(task.status()+" "+access.actions);}
    }

    private static void run(int runs,boolean separate,int slots,boolean carried,int takeLimit,boolean splitStock)throws Exception{
        Map<String,Long> need=new LinkedHashMap<>();
        need.put("copper",2L);need.put("iron",3L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","plate",runs,1,need,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("pickup",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint first=Endpoint.inventory("world",0,10,4,0,3,0,1);
        Endpoint next=separate?Endpoint.inventory("world",0,11,4,0,3,1,1):first.inventorySlot(3,1,1);
        Endpoint output=first.inventorySlot(3,2,1);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(first,"copper"),SerialRecipeConfiguration.Capacity.item(64,2));
        caps.put(SerialRecipeConfiguration.itemKey(next,"iron"),SerialRecipeConfiguration.Capacity.item(64,3));
        caps.put(SerialRecipeConfiguration.itemKey(output,"plate"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("first",SerialRoute.Kind.ITEM_INPUT,"copper",2,first,null),
                new SerialRoute.Node("next",SerialRoute.Kind.ITEM_INPUT,"iron",3,next,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,output,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("first","next","out"),caps))));
        Endpoint a=Endpoint.inventory("world",0,5,4,0,2,0,1);
        Endpoint b=Endpoint.inventory("world",0,6,4,0,2,0,1);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(a,2).putStorageContainer(b,2);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.delayWalk=true;access.autoProduce=false;access.takeLimit=takeLimit;
        for(int i=slots;i<36;i++){access.bag.set(i,new Stack("private",64,64,64));}
        if(carried){access.bag.set(0,new Stack("copper",2,64,64));}
        Endpoint extra=b.inventorySlot(2,1,1);
        access.values.put(a.physicalSlotId(),new Stack("copper",splitStock?2:24,64,64));
        // 本例必须跨仓才能取足 6 件。若第二仓已有 6 件，调度会直接在该仓取齐铜和铁。
        if(splitStock){access.values.put(extra.physicalSlotId(),new Stack("copper",4,64,64));}
        access.values.put(b.physicalSlotId(),new Stack("iron",24,64,64));
        access.values.put(first.physicalSlotId(),new Stack(null,0,64,2));
        access.values.put(next.physicalSlotId(),new Stack(null,0,64,3));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        SerialRouteRun task=new SerialRouteRun(route,port);
        int made=0;
        for(int i=0;i<650&&task.running();i++){
            access.sequence++;task.tick();
            if(access.actions.contains("FEED")&&slots==36&&takeLimit==64&&access.actions.indexOf("FEED")!=(splitStock?3:2)){
                throw new AssertionError("首投前应取齐两仓材料 "+access.actions);
            }
            if(access.attemptedFeedItems.size()==2*(made+1)){
                if(access.values.get(first.physicalSlotId()).count!=2||access.values.get(next.physicalSlotId()).count!=3){
                    throw new AssertionError("机器每批只允许投入各一份");
                }
                access.values.put(first.physicalSlotId(),new Stack(null,0,64,2));
                access.values.put(next.physicalSlotId(),new Stack(null,0,64,3));
                access.values.put(output.physicalSlotId(),new Stack("plate",1,64,64));made++;
            }
        }
        int takes=Collections.frequency(access.actions,"TAKE");
        int copper=access.values.get(a.physicalSlotId()).count+(splitStock?access.values.get(extra.physicalSlotId()).count:0);
        if(access.largeTakeRejections>2*(runs-1)){throw new AssertionError("大额拒绝重复探测 "+access.largeTakeRejections);}
        if(!"COMPLETED".equals(task.status().get("phase"))||made!=runs||slots==36&&takeLimit==64&&takes!=(splitStock?3:2)
                ||copper!=(splitStock?6:24)-2*runs+(carried?2:0)
                ||access.values.get(b.physicalSlotId()).count!=24-3*runs
                ||access.bag.stream().filter(stack->"plate".equals(stack.item)).mapToInt(stack->stack.count).sum()!=runs){
            throw new AssertionError(task.status()+" "+access.actions+" made="+made+" copper="+copper
                    +" iron="+access.values.get(b.physicalSlotId()).count);
        }
    }
}
