package org.betterautosteve.client;

import java.util.*;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 使用真实联机调度器，逐次返回读数，确认首次投料前的取料范围。 */
public final class RemoteBatchPickupTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String WATER="5:water:null",OIL="3:oil:null";
    private static Endpoint at(int x,int slot){return Endpoint.inventory("world",0,x,4,1,3,slot,1);}
    private static Stack stack(String name,int count){return new Stack(name,count,64,64);}
    private static final Stack EMPTY=stack(null,0);
    private final List<Stack> bag=new ArrayList<>(Collections.nCopies(36,EMPTY));
    private final Map<String,Contents> carriers=new LinkedHashMap<>();
    private final Map<String,Stack> stored=new LinkedHashMap<>();
    private final List<String> actions=new ArrayList<>();
    private final RemoteSchedule schedule;
    private final int capacity;

    private RemoteBatchPickupTest(boolean fluid,boolean same,boolean nearby){
        capacity=same?1000:4000;
        String a=fluid?WATER:"copper",b=same?a:fluid?OIL:"iron";
        Map<String,Long> needs=new LinkedHashMap<>();
        needs.put(a,fluid?1000L:2L);needs.merge(b,fluid?1000L:3L,Math::addExact);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"batch","plate",1,1,fluid?Collections.emptyMap():needs,
                Collections.emptyMap(),fluid?needs:Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("machine",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,Capacity> capacities=new LinkedHashMap<>();
        List<SerialRoute.Node> steps=new ArrayList<>();
        for(int i=0;i<2;i++){
            String item=i==0?a:b;
            if(fluid){
                Address at=new Address("world",0,2,4+i,1,1);
                capacities.put(SerialRecipeConfiguration.fluidKey(at,item),Capacity.fluid(capacity));
                steps.add(new SerialRoute.Node("n"+i,SerialRoute.Kind.FLUID_INPUT,item,1000,null,at));
                carriers.put("cell-"+item,new Contents(item,1000,false));
            }else{
                Endpoint at=at(2,i);
                capacities.put(SerialRecipeConfiguration.itemKey(at,item),Capacity.item(64,same?(i==0?2:3):64));
                steps.add(new SerialRoute.Node("n"+i,SerialRoute.Kind.ITEM_INPUT,item,i==0?2:3,at,null));
            }
            stored.put("20-"+i,stack(fluid?"cell-"+item:item,12));
        }
        capacities.put(SerialRecipeConfiguration.itemKey(at(2,2),"plate"),Capacity.item(64,64));
        steps.add(new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,at(2,2),null));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"batch",
                Arrays.asList("n0","n1","out"),capacities,Collections.singletonMap("plate",1L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,steps).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        StationBindings stations=StationBindings.empty(plan,"world","episode",PLAYER,0);
        if(nearby){
            stations=stations.putStorageContainer(at(8,0),3,Collections.singletonList(0));
            stored.put("8-0",stored.get("20-0"));
        }
        stations=stations.putStorageContainer(at(20,0),3,Arrays.asList(0,1));
        Job job=new Job("main",plan,route,null,stations,null);
        schedule=new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),Collections.emptyMap());
        schedule.stock.position(3.0,4,1);
    }
    private void untilFeed(String... expected){
        for(int tick=0;tick<48;tick++){
            RemoteOp op=schedule.next();
            if(op==null){continue;}
            if(op.kind==Kind.FEED||op.kind==Kind.FLUID_FEED){
                actions.add(op.kind+" "+op.identity+" "+op.amount);
                if(!actions.equals(Arrays.asList(expected))){throw new AssertionError("expected="+Arrays.toString(expected)+" actual="+actions);}
                return;
            }
            Map<Integer,Stack> slots=new LinkedHashMap<>();
            Tank tank=null;
            if(op.kind==Kind.READ&&op.item!=null){
                for(int slot:op.readSlots){slots.put(slot,stored.getOrDefault(op.x()+"-"+slot,EMPTY));}
            }else if(op.kind==Kind.READ&&op.identity!=null){tank=Tank.fromIdentity(null,0,capacity);}
            else if(op.kind==Kind.TAKE){
                actions.add(op.x()+" "+op.identity+" "+op.amount);
                String key=op.x()+"-"+op.item.slot;
                Stack source=stored.get(key);
                if(!source.item.equals(op.identity)||op.amount>source.count||op.amount<=0){throw new AssertionError("invalid take");}
                long remaining=op.amount;
                for(int i=0;i<bag.size()&&remaining>0;i++){
                    Stack target=bag.get(i);
                    int add=(int)Math.min(remaining,RemoteActions.room(source,target));
                    if(add<=0){continue;}
                    bag.set(i,new Stack(op.identity,target.count+add,source.stackLimit,target.slotLimit));
                    remaining-=add;
                }
                if(remaining!=0){throw new AssertionError("pickup without room");}
                stored.put(key,op.amount==source.count?EMPTY:Stack.external(new TaskRuntime.Slot(op.item,
                        source.item,source.count-op.amount,source.slotLimit,source.stackLimit)));
                slots.put(op.item.slot,stored.get(key));
                schedule.stock.position(op.x(),op.y(),op.z());
            }else if(op.write()){throw new AssertionError("unexpected action "+op.kind);}
            schedule.accept(new RemoteOp.Result(new ArrayList<>(bag),slots,Collections.emptyMap(),carriers,op.write()?op.amount:0,null,tank));
        }
        throw new AssertionError("no first feed: "+actions+" "+schedule.status());
    }
    public static void main(String[] args){
        new RemoteBatchPickupTest(false,false,false).untilFeed("20 copper 2","20 iron 3","FEED copper 2");
        new RemoteBatchPickupTest(false,true,false).untilFeed("20 copper 5","FEED copper 2");
        new RemoteBatchPickupTest(false,false,true).untilFeed("20 copper 2","20 iron 3","FEED copper 2");
        RemoteBatchPickupTest partial=new RemoteBatchPickupTest(false,false,false);
        partial.bag.set(0,stack("copper",1));
        partial.bag.set(1,stack("iron",2));
        partial.untilFeed("20 copper 1","20 iron 1","FEED copper 2");
        RemoteBatchPickupTest limited=new RemoteBatchPickupTest(false,false,false);
        for(int i=1;i<36;i++){limited.bag.set(i,stack("private",64));}
        limited.untilFeed("20 copper 2","FEED copper 2");
        new RemoteBatchPickupTest(true,false,false).untilFeed("20 cell-"+WATER+" 1","20 cell-"+OIL+" 1","FLUID_FEED "+WATER+" 1000");
        new RemoteBatchPickupTest(true,true,false).untilFeed("20 cell-"+WATER+" 2","FLUID_FEED "+WATER+" 1000");
        RemoteBatchPickupTest reserve=new RemoteBatchPickupTest(true,true,false);
        for(int i=3;i<36;i++){reserve.bag.set(i,stack("private",64));}
        reserve.stored.put("20-0",Stack.external(new TaskRuntime.Slot(at(20,0),"cell-"+WATER,2,64,1)));
        reserve.stored.put("20-1",EMPTY);
        reserve.untilFeed("20 cell-"+WATER+" 1","FLUID_FEED "+WATER+" 1000");
        System.out.println("RemoteBatchPickupTest passed");
    }
}
