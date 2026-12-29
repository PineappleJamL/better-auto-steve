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

/** 用实际串行端口和逐笔回执统计行走目的地。夹具只模拟到站与外部产物到货。 */
public final class SerialBatchTripTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private SerialBatchTripTest(){}

    public static void main(String[] args)throws Exception {
        Scenario pair=new Scenario(false,false,false);
        pair.run();
        Scenario split=new Scenario(true,false,false);
        split.run();
        Scenario limited=new Scenario(false,true,false);
        limited.run();
        Scenario linked=new Scenario(false,false,true);
        linked.run();
        Scenario sliced=new Scenario(false,false,false);
        sliced.sliced=true;sliced.run();
        Scenario changed=new Scenario(false,false,false);
        changed.relocated=true;changed.run();
        Scenario group=new Scenario(false,false,false);
        group.collection=true;group.run();
        Scenario restricted=new Scenario(true,false,false);
        restricted.restrict=true;restricted.run();
        if(group.polls>=40||group.delay>1){throw new AssertionError("共用收货只在完整空轮后退避");}
        if(pair.visits!=1||split.visits!=1||linked.visits!=1||limited.visits!=2){
            throw new AssertionError("同仓只去一次，单个空位放不下两种时仍可分趟");
        }
        if(split.takes!=1){throw new AssertionError("同种材料分两个输入槽时应只取一次，仍分槽投料");}
        if(pair.polls>27||pair.delay>1){throw new AssertionError("长时间空等要减少探测，到货延迟最多一刻");}
        System.out.println("SerialBatchTripTest passed");
    }

    private static final class Scenario {
        final boolean same,limited,linked;
        boolean sliced,relocated,collection,restrict;
        int visits,polls,delay,takes;
        Scenario(boolean same,boolean limited,boolean linked){this.same=same;this.limited=limited;this.linked=linked;}
        void run()throws Exception{
            String second=same?"copper":"iron";
            Map<String,Long> need=new LinkedHashMap<>();
            need.put("copper",2L);need.merge(second,3L,Math::addExact);
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","plate",linked?500:1,1,need,
                    Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("batch",Collections.singletonList(recipe),Collections.singletonList(0));
            Endpoint first=Endpoint.inventory("world",0,10,4,0,3,0,1);
            Endpoint next=first.inventorySlot(3,1,1),output=first.inventorySlot(3,2,1);
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(first,"copper"),SerialRecipeConfiguration.Capacity.item(64,same?2:64));
            caps.put(SerialRecipeConfiguration.itemKey(next,second),SerialRecipeConfiguration.Capacity.item(64,same?3:64));
            caps.put(SerialRecipeConfiguration.itemKey(output,"plate"),SerialRecipeConfiguration.Capacity.item(64,64));
            SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                    new SerialRoute.Node("first",SerialRoute.Kind.ITEM_INPUT,"copper",2,first,null),
                    new SerialRoute.Node("next",SerialRoute.Kind.ITEM_INPUT,second,3,next,null),
                    collection?SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                            Collections.singletonList(new SerialRoute.Resource(false,"plate",1)),
                            Collections.singletonList(output),Collections.emptyList())):
                            new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,output,null)))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                            new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("first","next","out"),caps))));
            Endpoint empty=Endpoint.inventory("world",0,5,4,0,2,0,1);
            Endpoint chest=Endpoint.inventory("world",0,6,4,0,2,0,1);
            StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                    .putStorageContainer(empty,2).putStorageContainer(chest,2);
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
            access.delayWalk=true;access.autoProduce=false;
            access.slicedIronPickup=sliced;
            if(restrict){access.takeLimit=3;}
            if(same){access.values.put(first.physicalSlotId(),new Stack(null,0,64,2));}
            if(same){access.values.put(next.physicalSlotId(),new Stack(null,0,64,3));}
            if(limited){for(int i=1;i<36;i++){access.bag.set(i,new Stack("private",64,64,64));}}
            access.values.put(chest.physicalSlotId(),new Stack("copper",12,64,64));
            access.values.put(chest.inventorySlot(2,1,1).physicalSlotId(),new Stack(second,8,64,64));
            SerialRouteRun.Missing goal=linked?SerialRouteRun.Missing.preflight("plate",false,1,1):null;
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,goal);
            if(linked){
                access.bag.set(4,new Stack("iron",3,64,64));
                ChainStock.Bag reserved=new ChainStock.Bag();reserved.items.put("iron",3L);
                port.inheritSupplyStock(new SerialRouteWorldPort(access,()->access.sequence,route,plan,"parent",null),reserved);
            }
            SerialRouteRun task=new SerialRouteRun(route,port);
            int waiting=0,walks=0,arrived=0;
            for(int i=0;i<350&&task.running();i++){
                if(waiting==40&&arrived==0){access.values.put(output.physicalSlotId(),new Stack("plate",1,64,64));arrived=i;}
                Endpoint prior=access.walk;
                int before=access.slotPolls;
                access.sequence++;task.tick();
                if(relocated&&access.actions.size()==1&&access.values.get(empty.physicalSlotId())==null){
                    Stack moved=access.values.remove(chest.inventorySlot(2,1,1).physicalSlotId());
                    access.values.put(empty.physicalSlotId(),moved);
                }
                if(access.walk!=null&&prior==null){walks++;if(access.walk.x==6&&!task.checkingGoal()){visits++;}}
                if(Boolean.TRUE.equals(task.status().get("waiting"))){
                    if(arrived==0){waiting++;}
                    else{delay=i-arrived+1;}
                }
                if(arrived==0&&access.attemptedFeedItems.size()==2){
                    polls+=access.slotPolls-before;
                }
            }
            takes=Collections.frequency(access.actions,"TAKE");
            if(restrict&&access.largeTakeRejections!=1){
                throw new AssertionError("合取被拒应在同一格尝试当前净缺量，拒绝次数 "+access.largeTakeRejections);
            }
            System.out.println("same="+same+" limited="+limited+" linked="+linked+" visits="+visits+" walks="+walks
                    +" warehouseReads="+access.groupReads+" emptyPolls="+polls+" delay="+delay+" ticks="+access.sequence+" "+access.actions);
            if(!"COMPLETED".equals(task.status().get("phase"))||waiting!=40
                    ||linked&&access.bag.stream().filter(s->"iron".equals(s.item)).mapToInt(s->s.count).sum()!=3
                    ||sliced&&!access.executedBagSlots.contains(2)
                    ||access.values.get(first.physicalSlotId()).count!=2||access.values.get(next.physicalSlotId()).count!=3
                    ||!access.attemptedFeedItems.equals(Arrays.asList("copper",second))
                    ||access.bag.stream().noneMatch(stack->"plate".equals(stack.item)&&stack.count==1)){
                throw new AssertionError(task.status());
            }
        }
    }
}
