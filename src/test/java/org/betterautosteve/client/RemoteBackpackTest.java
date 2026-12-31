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
    private RemoteOp prepare(RemoteOp op,long tick){return space.prepare(op,tick,Collections.emptyMap(),Collections.emptyMap());}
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
        check(prepare(pair,41)==null);
        RemoteOp retry=prepare(pair,42);
        check(retry.kind==Kind.BAG);
        update(retry,split,0,null,43);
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
        RemoteOp fresh=prepare(RETURN,45);
        check(fresh.kind==Kind.BAG);
        update(fresh,full(stack("ore",1)),0,null,46);
        RemoteOp audit=prepare(RETURN,47);
        check(audit.kind==Kind.READ&&audit.readSlots.equals(Arrays.asList(0,1)));
        RemoteOp.Result denied=new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyMap(),0,"授权已撤销");
        stock.update(audit,denied);
        check(space.accept(audit,denied,48)&&prepare(RETURN,49)==null&&space.waiting());
    }
    private void clearedStore(){
        update(BAG,full(EMPTY),0,null,0);
        update(TAKE,full(stack("ore",1)),1,EMPTY,1);
        update(new RemoteOp(Collections.singletonMap(0,STORE)),Collections.emptyList(),0,stack("foreign",64),2);
        update(prepare(RETURN,3),full(stack("ore",1)),0,null,4);
        check(prepare(RETURN,5)==null&&space.waiting());
        check(prepare(RETURN,40)==null);
        RemoteOp refresh=prepare(RETURN,45);
        check(refresh.kind==Kind.BAG);
        update(refresh,full(stack("ore",1)),0,null,46);
        RemoteOp audit=prepare(RETURN,47);
        check(audit.kind==Kind.READ&&audit.readSlots.equals(Arrays.asList(0,1)));
        Map<Integer,Stack> slots=new LinkedHashMap<>();
        slots.put(0,EMPTY);slots.put(1,stack("other",64));
        RemoteOp.Result cleared=new RemoteOp.Result(Collections.emptyList(),slots,Collections.emptyMap(),Collections.emptyMap(),0,null);
        stock.update(audit,cleared);
        check(space.accept(audit,cleared,48));
        RemoteOp stow=prepare(RETURN,49);
        check(stow!=null&&stow.kind==Kind.STOW&&stow.item.sameInventorySlot(STORE));
        update(stow,full(EMPTY),1,stack("ore",1),50);
        check(!space.waiting()&&prepare(RETURN,51)==RETURN);
    }
    private void keepCarrier(Kind kind){
        RemoteOp take=RemoteOp.take(STORE,"cell",2,false);
        update(BAG,full(EMPTY),0,null,0);
        update(take,full(stack("cell",2)),2,EMPTY,1);
        RemoteOp fluid=new RemoteOp(kind,null,new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,25,65,26,2),
                "5:water:null",1000,null);
        check(space.accept(fluid,RemoteOp.Result.noSpace(stock.bag,Collections.emptyMap(),0),2));
        update(prepare(fluid,3),stock.bag,0,null,4);
        RemoteOp store=prepare(fluid,5);
        check(store.kind==Kind.STOW&&store.amount==1&&store.bagCount==2&&store.bagTotal==2);
        update(store,full(stack("cell",1)),1,stack("cell",1),6);
        check(!space.waiting()&&prepare(fluid,7)==fluid);
    }
    private void returnedMold(boolean own){
        update(BAG,full(own?EMPTY:stack("mold",1)),0,null,0);
        if(own){update(RemoteOp.take(STORE,"mold",1,false),full(stack("mold",1)),1,EMPTY,1);}
        else{update(new RemoteOp(Collections.singletonMap(0,STORE)),Collections.emptyList(),0,EMPTY,1);}
        RemoteOp install=new RemoteOp(Kind.INSTALL,OUTPUT,null,"mold",1,null);
        install.catalystBefore=stock.bag;
        update(install,full(EMPTY),1,stack("mold",1),2);
        RemoteOp back=new RemoteOp(Kind.RETURN,OUTPUT,null,"mold",1,null);
        back.catalystBefore=stock.bag;
        update(back,full(stack("mold",1)),1,EMPTY,3);
        RemoteOp next=RemoteOp.take(OUTPUT,"other",1,true);
        update(prepare(next,4),stock.bag,0,null,5);
        RemoteOp stow=prepare(next,6);
        check(own?stow!=null&&stow.kind==Kind.STOW&&"mold".equals(stow.identity):stow==null);
    }
    private void returnedCell(boolean own){
        update(BAG,full(own?EMPTY:stack("filled",1)),0,null,0);
        if(own){update(RemoteOp.take(STORE,"filled",1,false),full(stack("filled",1)),1,EMPTY,1);}
        else{update(new RemoteOp(Collections.singletonMap(0,STORE)),Collections.emptyList(),0,EMPTY,1);}
        RemoteOp feed=new RemoteOp(Kind.FLUID_FEED,null,new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,25,65,26,2),
                "5:water:null",1000,null);
        feed.carrierFrom="filled";feed.carrierTo="empty";
        update(feed,full(stack("empty",1)),1000,null,2);
        update(prepare(RETURN,3),stock.bag,0,null,4);
        RemoteOp stow=prepare(RETURN,5);
        check(own?stow!=null&&stow.kind==Kind.STOW&&"empty".equals(stow.identity):stow==null);
    }
    private void spareLiquid(boolean held){
        update(BAG,full(EMPTY),0,null,0);
        update(RemoteOp.take(STORE,"full-cell",1,false),full(stack("full-cell",1)),1,EMPTY,1);
        stock.contents.put("full-cell",new org.betterautosteve.inventory.GenericFluidTransfer.Contents("5:water:null",1000,true));
        update(prepare(RETURN,2),stock.bag,0,null,3);
        RemoteOp action=space.prepare(RETURN,4,Collections.emptyMap(),held?Collections.singletonMap("5:water:null",1000L):Collections.emptyMap());
        check(held?action==null:action!=null&&action.kind==Kind.STOW&&action.identity.equals("full-cell"));
    }
    private void mixedProduct(){
        update(BAG,full(stack("plate",62)),0,null,0);
        update(COLLECT,full(stack("plate",64)),2,stack("plate",1),1);
        update(new RemoteOp(Collections.singletonMap(0,STORE)),Collections.emptyList(),0,stack("plate",63),2);
        update(prepare(COLLECT,3),Collections.emptyList(),0,stack("plate",1),4);
        update(prepare(COLLECT,5),stock.bag,0,null,6);
        RemoteOp store=prepare(COLLECT,7);
        check(store.kind==Kind.STOW&&store.amount==1&&store.bagCount==64);
        update(store,full(stack("plate",63)),1,stack("plate",64),8);
        check(prepare(COLLECT,9)==COLLECT);
    }
    private void stowSameProduct(boolean returning){
        String item=returning?"mold":"plate";
        RemoteOp collected=new RemoteOp(Kind.COLLECT,OUTPUT,null,item,64,null);
        RemoteOp pending=returning?new RemoteOp(Kind.RETURN,OUTPUT,null,item,1,null):collected;
        update(BAG,full(EMPTY),0,null,0);
        update(collected,full(stack(item,64)),64,stack(item,1),1);
        update(new RemoteOp(Collections.singletonMap(0,STORE)),Collections.emptyList(),0,EMPTY,2);
        RemoteOp action=prepare(pending,3);
        if(action.kind==Kind.READ){
            update(action,Collections.emptyList(),0,stack(item,1),4);
            action=prepare(pending,5);
        }
        check(action.kind==Kind.BAG);
        update(action,full(stack(item,64)),0,null,6);
        RemoteOp stow=prepare(pending,7);
        int amount=returning?1:64;
        check(stow!=null&&stow.kind==Kind.STOW&&item.equals(stow.identity)&&stow.amount==amount);
        update(stow,full(returning?stack(item,63):EMPTY),amount,stack(item,amount),8);
        check(!space.waiting()&&prepare(pending,9)==pending);
    }
    private void keepCurrentMaterial(){
        update(BAG,full(EMPTY),0,null,0);
        update(TAKE,full(stack("ore",64)),64,EMPTY,1);
        Endpoint next=STORE.inventorySlot(2,1,-1);
        update(new RemoteOp(Collections.singletonMap(1,next)),Collections.emptyList(),0,EMPTY,2);
        RemoteOp take=RemoteOp.take(OUTPUT,"ore",1,true);
        update(prepare(take,3),full(stack("ore",64)),0,null,4);
        check(prepare(take,5)==null&&space.waiting());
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
        check(space.prepare(RETURN,4,Collections.singletonMap("ore",1L),Collections.emptyMap())==null&&space.waiting());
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
    private void refusedWithoutWrite(Kind kind){
        update(BAG,full(EMPTY),0,null,0);
        update(TAKE,full(stack("ore",1)),1,EMPTY,1);
        boolean fluid=kind.name().startsWith("FLUID_");
        RemoteOp source=new RemoteOp(kind,fluid?null:OUTPUT,fluid?
                new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,25,65,26,2):null,
                "out",1,null);
        RemoteOp.Result noRoom=RemoteOp.Result.noSpace(stock.bag,Collections.emptyMap());
        check(space.accept(source,noRoom,2)&&space.waiting());
        RemoteOp verify=prepare(source,3);
        check(verify.kind==Kind.BAG);
        update(verify,stock.bag,0,null,4);
        RemoteOp store=prepare(source,5);
        check(store.kind==Kind.STOW&&store.identity.equals("ore")&&store.bagSlot==0);
        update(store,full(EMPTY),1,stack("ore",1),6);
        check(!space.waiting()&&prepare(source,7)==source);
    }
    private void mergeFirst(){
        List<Stack> initial=full(stack("empty",6));initial.set(1,stack("empty",58));
        update(BAG,initial,0,null,0);
        RemoteOp refresh=prepare(RETURN,1);
        update(refresh,initial,0,null,2);
        RemoteOp merge=prepare(RETURN,3);
        check(merge.kind==Kind.MERGE&&merge.serverMove());
        initial.set(0,stack("empty",64));initial.set(1,EMPTY);
        update(merge,initial,1,null,4);
        check(!space.waiting()&&prepare(RETURN,5)==RETURN);
    }
    private void noMergeLoop(){
        List<Stack> initial=full(stack("other",1));initial.set(1,stack("other",1));
        update(BAG,initial,0,null,0);
        update(prepare(RETURN,1),initial,0,null,2);
        RemoteOp merge=prepare(RETURN,3);
        check(merge.kind==Kind.MERGE);
        update(merge,initial,0,null,4);
        check(prepare(RETURN,5)==null);
        check(prepare(RETURN,41)==null);
        boolean refreshed=false;
        for(int tick=45;tick<60&&!refreshed;tick++){
            RemoteOp op=prepare(RETURN,tick);
            if(op==null){continue;}
            if(op.kind==Kind.READ){update(op,Collections.emptyList(),0,initial.get(op.item.slot),tick);}
            else if(op.kind==Kind.BAG){update(op,initial,0,null,tick);refreshed=true;}
            else{throw new AssertionError("合堆无变化后不能发出搬运动作");}
        }
        check(refreshed&&prepare(RETURN,61)==null&&space.waiting());
    }
    public static void main(String[] args){
        for(Kind kind:Arrays.asList(Kind.FLUID_FEED,Kind.FLUID_TAKE,Kind.FLUID_COLLECT,Kind.FLUID_CLEAR,Kind.CRAFT,
                Kind.TAKE,Kind.COLLECT,Kind.RETURN,Kind.ITEM_CLEAR)){
            new RemoteBackpackTest().refusedWithoutWrite(kind);
        }
        for(Kind kind:Arrays.asList(Kind.FLUID_TAKE,Kind.FLUID_CLEAR,Kind.FLUID_COLLECT)){
            new RemoteBackpackTest().keepCarrier(kind);
        }
        for(boolean own:new boolean[]{true,false}){
            new RemoteBackpackTest().returnedMold(own);
            new RemoteBackpackTest().returnedCell(own);
            new RemoteBackpackTest().spareLiquid(own);
        }
        new RemoteBackpackTest().mixedProduct();
        new RemoteBackpackTest().clearedStore();
        new RemoteBackpackTest().stowSameProduct(false);
        new RemoteBackpackTest().stowSameProduct(true);
        new RemoteBackpackTest().keepCurrentMaterial();
        new RemoteBackpackTest().mergeFirst();
        new RemoteBackpackTest().noMergeLoop();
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
