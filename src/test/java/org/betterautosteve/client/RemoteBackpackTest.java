package org.betterautosteve.client;

import java.util.*;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 只有服务端持久确认的本轮份额可以腾位。首轮和外部增加均为私人份额。 */
public final class RemoteBackpackTest {
    private static final Endpoint STORE=Endpoint.inventory("world",0,1,4,2,2,0,-1);
    private static final Endpoint OUTPUT=Endpoint.inventory("world",0,4,4,2,2,1,1);
    private static final RemoteOp TAKE=RemoteOp.take(STORE,"ore",1,false);
    private static final RemoteOp RETURN=new RemoteOp(Kind.RETURN,OUTPUT,null,"mold",1,null);
    private static final RemoteOp COLLECT=new RemoteOp(Kind.COLLECT,OUTPUT,null,"plate",64,null);
    private static final RemoteOp BAG=new RemoteOp(Kind.BAG,null,null,null,0,null);
    private static Stack stack(String item,int amount){return new Stack(item,amount,64,64);}
    private static final Stack EMPTY=stack(null,0);
    private static List<Stack> full(Stack first){
        List<Stack> bag=new ArrayList<>(Collections.nCopies(36,stack("private",64)));
        bag.set(0,first);
        return bag;
    }
    private static void check(boolean good){if(!good){throw new AssertionError();}}
    private static ChainPreflight.Job job(){return job(false);}
    private static ChainPreflight.Job job(boolean both){
        String player="00000000-0000-0000-0000-000000000001";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","plate",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("test",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint input=OUTPUT.inventorySlot(2,0,1);
        List<SerialRoute.Node> steps=Arrays.asList(new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"ore",1,input,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,OUTPUT,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(input,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(OUTPUT,"plate"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",player,0,steps).withRecipes(new SerialRecipeConfiguration(
                Collections.singletonList(new SerialRecipeConfiguration.Group(0,"recipe",Arrays.asList("in","out"),caps))));
        StationBindings stores=StationBindings.empty(plan,"world","episode",player,0)
                .putStorageContainer(STORE,2,both?Arrays.asList(0,1):Collections.singletonList(0));
        return new ChainPreflight.Job("tree",plan,route,null,stores,null);
    }
    private final RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(job(true)));
    private final RemoteBackpack space=stock.backpack;
    private RemoteOp prepare(RemoteOp op,long tick){return space.prepare(op,tick,Collections.emptyMap());}
    private void update(RemoteOp op,List<Stack> bag,long moved,Stack slot,long tick){
        Map<Integer,Stack> slots=slot==null?Collections.emptyMap():Collections.singletonMap(op.item.slot,slot);
        RemoteOp.Result result=new RemoteOp.Result(bag,slots,Collections.emptyMap(),Collections.emptyMap(),moved,null);
        stock.update(op,result);
        space.accept(op,result,tick);
    }
    private void wholeReturn(){
        RemoteOp pair=new RemoteOp(Kind.RETURN,OUTPUT,null,"mold",2,null);
        List<Stack> split=full(stack("mold",63));
        split.set(1,stack("mold",63));
        update(BAG,split,0,null,0);
        RemoteOp refresh=prepare(pair,1);
        check(refresh.kind==Kind.BAG&&space.waiting());
        update(refresh,split,0,null,2);
        check(prepare(pair,3)==null&&space.waiting());
        split.set(1,stack("mold",62));
        update(prepare(pair,42),split,0,null,43);
        check(prepare(pair,44)==pair&&!space.waiting());
    }
    private void rejectedStore(){
        Endpoint next=STORE.inventorySlot(2,1,-1);
        update(BAG,full(EMPTY),0,null,0);
        update(TAKE,full(stack("ore",1)),1,EMPTY,1);
        update(new RemoteOp(Collections.singletonMap(1,next)),Collections.emptyList(),0,EMPTY,2);
        RemoteOp refresh=prepare(RETURN,3);
        update(refresh,full(stack("ore",1)),0,null,4);
        RemoteOp first=prepare(RETURN,5);
        check(first.kind==Kind.STOW&&first.item.sameInventorySlot(STORE));
        update(first,full(stack("ore",1)),0,null,6);
        check(stock.at(STORE)==null);
        RemoteOp other=prepare(RETURN,7);
        check(other.kind==Kind.STOW&&other.item.sameInventorySlot(next));
        update(other,full(stack("ore",1)),0,null,8);
        check(prepare(RETURN,9)==null&&space.waiting());
        update(prepare(RETURN,45),full(stack("ore",1)),0,null,46);
        check(prepare(RETURN,47)==null&&space.waiting());
    }
    private void waits(){
        update(BAG,full(stack("personal",1)),0,null,0);
        RemoteOp refresh=prepare(RETURN,1);
        check(refresh.kind==Kind.BAG&&space.waiting());
        update(refresh,full(stack("external",1)),0,null,2);
        check(prepare(RETURN,3)==null&&space.waiting());
        check(prepare(RETURN,40)==null);
        refresh=prepare(RETURN,42);
        check(refresh.kind==Kind.BAG);
        update(refresh,full(stack("mold",3)),0,null,43);
        check(prepare(RETURN,44)==RETURN&&!space.waiting());
        check(prepare(TAKE,45).kind==Kind.BAG);
    }
    private void stows(){
        update(BAG,full(EMPTY),0,null,0);
        update(TAKE,full(stack("ore",1)),1,EMPTY,1);
        RemoteOp refresh=prepare(RETURN,2);
        check(refresh.kind==Kind.BAG);
        update(refresh,full(stack("ore",1)),0,null,3);
        RemoteOp deposit=prepare(RETURN,4);
        check(deposit.kind==Kind.STOW&&deposit.amount==1&&deposit.item.sameInventorySlot(STORE)&&deposit.bagSlot==0
                &&deposit.bagCount==1&&deposit.bagTotal==1&&deposit.serverMove()&&deposit.deposit());
        update(deposit,full(EMPTY),1,stack("ore",1),5);
        check(!space.waiting()&&prepare(RETURN,6)==RETURN);
    }
    private void privateMixture(){
        update(BAG,full(stack("ore",1)),0,null,0);
        update(TAKE,full(stack("ore",2)),1,EMPTY,1);
        RemoteOp refresh=prepare(RETURN,2);
        update(refresh,full(stack("ore",2)),0,null,3);
        check(prepare(RETURN,4)==null&&space.waiting());
    }
    private void unrelatedChange(){
        update(BAG,full(EMPTY),0,null,0);
        update(TAKE,full(stack("ore",1)),1,EMPTY,1);
        RemoteOp refresh=prepare(RETURN,2);
        update(refresh,full(stack("other",1)),0,null,3);
        check(prepare(RETURN,4)==null&&space.waiting());
        update(prepare(RETURN,43),full(stack("ore",1)),0,null,44);
        check(prepare(RETURN,45)==null&&space.waiting());
    }
    private void wrongSlot(){
        update(BAG,full(EMPTY),0,null,0);
        update(TAKE,full(stack("ore",1)),1,EMPTY,1);
        RemoteOp refresh=prepare(RETURN,2);
        update(refresh,full(stack("ore",1)),0,null,3);
        RemoteOp deposit=prepare(RETURN,4);
        List<Stack> changed=full(stack("other",1));
        changed.set(1,EMPTY);
        try{
            update(deposit,changed,1,stack("ore",1),5);
            throw new AssertionError("暂存后未确认原格清空");
        }catch(IllegalStateException expected){check(expected.getMessage().contains("回执"));}
    }
    private void reserved(){
        update(BAG,full(EMPTY),0,null,0);
        update(TAKE,full(stack("ore",1)),1,EMPTY,1);
        RemoteOp refresh=prepare(RETURN,2);
        update(refresh,full(stack("ore",1)),0,null,3);
        check(space.prepare(RETURN,4,Collections.singletonMap("ore",1L))==null&&space.waiting());
    }
    private void noPrematureStow(){
        update(BAG,full(stack("personal",1)),0,null,0);
        RemoteOp read=prepare(COLLECT,1);
        check(read.kind==Kind.READ&&read.item==OUTPUT&&!read.write());
        update(read,Collections.emptyList(),0,EMPTY,2);
        check(!space.waiting()&&space.toBatch(read)==COLLECT&&space.toBatch(read)==read);
        read=prepare(COLLECT,3);
        update(read,Collections.emptyList(),0,stack("plate",1),4);
        check(space.waiting()&&prepare(COLLECT,5).kind==Kind.BAG);
    }
    private static void fullAfterCollection(){
        String player="00000000-0000-0000-0000-000000000001";
        Endpoint mold=Endpoint.inventory("world",0,4,4,2,3,0,1);
        Endpoint input=mold.inventorySlot(3,1,1),output=mold.inventorySlot(3,2,1);
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"press","plate",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L),1,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList("plate"),Collections.emptyMap());
        ExecutionPlan plan=ExecutionPlan.compile("press",Collections.singletonList(node),Collections.singletonList(0));
        List<SerialRoute.Node> steps=Arrays.asList(new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"ore",1,input,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,output,null));
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(input,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(output,"plate"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration config=new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("setup","in","out"),caps)));
        SerialRoute route=new SerialRoute("world",player,0,steps).withRecipes(config).withCatalystBindings(Collections.singletonList(
                CatalystRouteBindings.Binding.forSlots(0,"press",Collections.singletonMap("mold",mold),"setup")));
        StationBindings stores=StationBindings.empty(plan,"world","episode",player,0)
                .putStorageContainer(STORE,2);
        ChainPreflight.Job main=new ChainPreflight.Job("tree",plan,route,null,stores,null);
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(main),Collections.emptyMap(),Collections.emptyMap());
        List<Stack> bag=full(stack("mold",1));bag.set(1,stack("ore",2));
        boolean feed=false,collect=false,refused=false,stow=false,returned=false;
        for(int i=0;i<24&&!schedule.done();i++){
            RemoteOp op=schedule.next();
            if(op==null){continue;}
            Map<Integer,Stack> slots=new LinkedHashMap<>();
            if(op.kind==Kind.READ){
                for(int slot:op.readSlots){slots.put(slot,op.item.x==4&&slot==0&&bag.get(0).count==0?stack("mold",1):EMPTY);}
            }else if(op.kind==Kind.INSTALL){bag.set(0,EMPTY);}
            else if(op.kind==Kind.FEED){check(!feed);feed=true;bag.set(1,stack("ore",1));}
            else if(op.kind==Kind.COLLECT){
                check(feed&&!collect);collect=true;bag.set(0,stack("plate",1));slots.put(2,EMPTY);
            }else if(op.kind==Kind.STOW){
                check(collect&&!stow&&op.bagSlot==0&&"plate".equals(op.identity));
                if(!refused){
                    check(op.item.sameInventorySlot(STORE));
                    refused=true;
                    schedule.accept(new RemoteOp.Result(bag,slots,Collections.emptyMap(),Collections.emptyMap(),0,null));
                    continue;
                }
                check(op.item.sameInventorySlot(STORE.inventorySlot(2,1,-1)));
                stow=true;bag.set(0,EMPTY);slots.put(1,stack("plate",1));
            }else if(op.kind==Kind.RETURN){
                check(stow&&!returned&&"mold".equals(op.identity));returned=true;bag.set(0,stack("mold",1));slots.put(0,EMPTY);
            }else{check(op.kind==Kind.BAG);}
            schedule.accept(new RemoteOp.Result(op.kind==Kind.READ?Collections.emptyList():bag,slots,
                    Collections.emptyMap(),Collections.emptyMap(),op.write()?1:0,null));
        }
        check(schedule.done()&&returned&&bag.get(1).count==1);
    }
    private static void active(){
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job()),Collections.emptyMap(),Collections.emptyMap());
        List<Stack> initial=full(stack("ore",2));
        while(!schedule.initialStockReady()){
            RemoteOp op=schedule.next();
            if(op.kind==Kind.BAG){
                schedule.accept(new RemoteOp.Result(initial,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),0,null));
            }else{
                schedule.accept(new RemoteOp.Result(Collections.emptyList(),Collections.singletonMap(op.item.slot,EMPTY),
                        Collections.emptyMap(),Collections.emptyMap(),0,null));
            }
        }
        RemoteOp feed=schedule.next();
        check(feed.kind==Kind.FEED);
        List<Stack> after=full(stack("ore",1));
        schedule.accept(new RemoteOp.Result(after,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),1,null));
        RemoteOp read=schedule.next();
        check(read.kind==Kind.READ&&!read.write());
        schedule.accept(new RemoteOp.Result(Collections.emptyList(),Collections.singletonMap(1,EMPTY),Collections.emptyMap(),Collections.emptyMap(),0,null));
        for(int i=0;i<19;i++){check(schedule.next()==null);}
        check(schedule.next().kind==Kind.READ);
        schedule.accept(new RemoteOp.Result(Collections.emptyList(),Collections.singletonMap(1,stack("plate",1)),Collections.emptyMap(),Collections.emptyMap(),0,null));
        check(schedule.next().kind==Kind.BAG);
        schedule.accept(new RemoteOp.Result(after,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),0,null));
        for(int i=0;i<39;i++){check(schedule.next()==null);}
        check(schedule.next().kind==Kind.BAG);
        schedule.accept(new RemoteOp.Result(full(EMPTY),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),0,null));
        check(schedule.next().kind==Kind.COLLECT);
        schedule.accept(new RemoteOp.Result(full(stack("plate",1)),Collections.singletonMap(1,EMPTY),Collections.emptyMap(),Collections.emptyMap(),1,null));
        check(schedule.next()==null&&schedule.done());
    }
    public static void main(String[] args){
        new RemoteBackpackTest().wholeReturn();
        new RemoteBackpackTest().rejectedStore();
        new RemoteBackpackTest().privateMixture();
        new RemoteBackpackTest().unrelatedChange();
        new RemoteBackpackTest().wrongSlot();
        fullAfterCollection();
        active();
        new RemoteBackpackTest().stows();
        new RemoteBackpackTest().reserved();
        new RemoteBackpackTest().waits();
        new RemoteBackpackTest().noPrematureStow();
    }
}
