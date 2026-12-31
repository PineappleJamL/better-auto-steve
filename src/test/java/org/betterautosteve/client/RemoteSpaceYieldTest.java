package org.betterautosteve.client;

import java.util.*;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.network.RemoteProtocol.CarrierNeed;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 两端按每个授权槽的真实剩余量暂存。等待分支保留已投状态，不能妨碍已投的其它机器收货。 */
public final class RemoteSpaceYieldTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static Endpoint at(int x,int slot){return Endpoint.inventory("world",0,x,4,2,2,slot,x==1?-1:1);}
    private static final Endpoint STORE=at(1,0),NEXT=at(1,1);
    private static final RemoteOp RETURN=new RemoteOp(Kind.RETURN,at(4,1),null,"mold",1,null);
    private static Stack stack(String item,int n){return new Stack(item,n,64,64);}
    private static final Stack EMPTY=stack(null,0);
    private static List<Stack> full(Stack first,Stack second){
        List<Stack> bag=new ArrayList<>(Collections.nCopies(36,stack("private",64)));
        bag.set(0,first);bag.set(1,second);return bag;
    }
    private static final String WATER="5:water:null";
    private static ChainPreflight.Job job(){return job(false);}
    private static ChainPreflight.Job job(boolean needCarrier){return job(needCarrier,false);}
    private static ChainPreflight.Job job(boolean needCarrier,boolean fluidInput){
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> steps=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(int id=0;id<2;id++){
            Endpoint input=at(4+id,0),output=at(4+id,1);
            boolean liquid=needCarrier&&id==0;
            String key="recipe"+id,product=liquid?WATER:id==0?"plate":"rod";
            Address tank=new Address("world",0,4+id,4,2,1);
            boolean drain=fluidInput&&id==1;
            recipes.add(new ExecutionPlan.Node(id,key,product,liquid?1000:id+1,liquid?1000:1,
                    drain?Collections.emptyMap():Collections.singletonMap("ore",1L),Collections.emptyMap(),
                    drain?Collections.singletonMap(WATER,1000L):Collections.emptyMap(),
                    Collections.emptyList(),true,liquid?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT));
            steps.add(drain?new SerialRoute.Node("in"+id,SerialRoute.Kind.FLUID_INPUT,WATER,1000,null,tank):
                    new SerialRoute.Node("in"+id,SerialRoute.Kind.ITEM_INPUT,"ore",1,input,null));
            steps.add(liquid?new SerialRoute.Node("out"+id,SerialRoute.Kind.FLUID_OUTPUT,product,1000,null,tank):
                    new SerialRoute.Node("out"+id,SerialRoute.Kind.ITEM_OUTPUT,product,1,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            if(drain){caps.put(SerialRecipeConfiguration.fluidKey(tank,WATER),SerialRecipeConfiguration.Capacity.fluid(4000));}
            else{caps.put(SerialRecipeConfiguration.itemKey(input,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));}
            if(liquid){caps.put(SerialRecipeConfiguration.fluidKey(tank,product),SerialRecipeConfiguration.Capacity.fluid(4000));}
            else{caps.put(SerialRecipeConfiguration.itemKey(output,product),SerialRecipeConfiguration.Capacity.item(64,64));}
            groups.add(new SerialRecipeConfiguration.Group(id,key,Arrays.asList("in"+id,"out"+id),caps,
                    liquid?Collections.emptyMap():Collections.singletonMap(product,1L),
                    liquid?Collections.singletonMap(product,1000L):Collections.emptyMap()));
        }
        ExecutionPlan plan=ExecutionPlan.compile("two",recipes,Arrays.asList(0,1));
        SerialRoute route=new SerialRoute("world",PLAYER,0,steps).withRecipes(new SerialRecipeConfiguration(groups));
        StationBindings stores=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(STORE,2);
        if(fluidInput){stores=stores.putFluidStore(new Address("world",0,9,4,2,0));}
        return new ChainPreflight.Job("tree",plan,route,null,stores,null);
    }
    private static RemoteOp.Result result(List<Stack> bag,long moved,Map<Integer,Stack> slots){
        return new RemoteOp.Result(bag,slots,Collections.emptyMap(),Collections.emptyMap(),moved,null);
    }
    private final RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(job()));
    private RemoteOp prepare(long tick){return stock.backpack.prepare(RETURN,tick,Collections.emptyMap(),Collections.emptyMap());}
    private void update(RemoteOp op,List<Stack> bag,long moved,Stack target){
        RemoteOp.Result got=result(bag,moved,target==null?Collections.emptyMap():Collections.singletonMap(op.item.slot,target));
        stock.update(op,got);stock.backpack.accept(op,got,0);
    }
    private void read(RemoteOp op,Map<Integer,Stack> slots){
        RemoteOp.Result got=result(Collections.emptyList(),0,slots);
        stock.update(op,got);stock.backpack.accept(op,got,0);
    }
    private void split(){
        List<Stack> bag=full(stack("ore",8),stack("private",64));
        update(RemoteOp.take(STORE,"ore",8,false),bag,8,stack("ore",60));
        read(new RemoteOp(Collections.singletonMap(1,NEXT)),Collections.singletonMap(1,stack("ore",60)));
        for(int i=0;i<2;i++){
            RemoteOp refresh=prepare(i*3+1);
            assert refresh.kind==Kind.BAG;
            update(refresh,bag,0,null);
            RemoteOp stow=prepare(i*3+2);
            assert stow!=null&&stow.kind==Kind.STOW&&stow.item.slot==i&&stow.amount==4&&stow.bagCount==8-i*4:
                    "两格各剩 4，应分两笔暂存本轮 8 件物品";
            bag.set(0,i==0?stack("ore",4):EMPTY);
            update(stow,bag,4,stack("ore",64));
        }
        assert prepare(8)==RETURN&&stock.carried().getOrDefault("ore",0L)==0;
    }
    private void filtered(boolean denied){
        List<Stack> bag=full(stack("ore",1),EMPTY);
        update(RemoteOp.take(STORE,"ore",1,false),bag,1,EMPTY);
        bag.set(1,stack("ingot",2));
        update(RemoteOp.take(NEXT,"ingot",2,false),bag,2,stack("ingot",64));
        update(prepare(1),bag,0,null);
        RemoteOp first=prepare(2);
        assert first.kind==Kind.STOW&&first.bagSlot==0;
        update(first,bag,0,null);
        assert stock.at(STORE)==null;
        RemoteOp audit=prepare(3);
        assert audit!=null&&audit.kind==Kind.READ&&audit.item.sameInventorySlot(STORE):
                "过滤槽拒绝第一种物品后，应先重读同槽再试其它可存物品";
        Map<Integer,Stack> slots=new LinkedHashMap<>();
        for(int slot:audit.readSlots){slots.put(slot,slot==0?EMPTY:stack("ingot",64));}
        if(denied){
            RemoteOp.Result refusal=new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),
                    Collections.emptyMap(),Collections.emptyMap(),0,"访问已撤销");
            stock.update(audit,refusal);stock.backpack.accept(audit,refusal,4);
            assert prepare(5)==null:"丢失授权不能改存其它物品";
            return;
        }
        read(audit,slots);
        RemoteOp second=prepare(5);
        assert second!=null&&second.kind==Kind.STOW&&second.item.sameInventorySlot(STORE)
                &&second.bagSlot==1&&second.amount==2:"不能循环尝试已被原生接口拒绝的首件";
        bag.set(1,EMPTY);
        update(second,bag,2,stack("ingot",2));
        assert prepare(6)==RETURN&&stock.carried().get("ore")==1;
    }
    private static void parallel(){
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job()),Collections.emptyMap(),Collections.emptyMap());
        List<Stack> bag=full(stack("ore",3),stack("rod",1));
        int feeds=0,plate=0,rod=0;
        for(int tick=0;tick<150&&!schedule.done();tick++){
            RemoteOp op=schedule.next();
            if(op==null){continue;}
            assert schedule.next()==null:"等待回执时禁止轮换或重复派发";
            Map<Integer,Stack> slots=new LinkedHashMap<>();
            if(op.kind==Kind.READ){
                for(int slot:op.readSlots){slots.put(slot,feeds==2&&op.x()==4&&plate==0?stack("plate",1):EMPTY);}
            }else if(op.kind==Kind.FEED){
                feeds++;
                assert feeds<=2:"不得重投";
                bag.set(0,stack("ore",3-feeds));
            }else if(op.kind==Kind.COLLECT){
                assert feeds==2;
                if("rod".equals(op.identity)){
                    rod++;
                    assert rod==1&&plate==0:"先接收可以合堆的另一批产物";
                    bag.set(1,stack("rod",2));
                }else{
                    plate++;
                    assert "plate".equals(op.identity)&&rod==1&&plate==1&&bag.get(2).count==0;
                    bag.set(2,stack("plate",1));
                }
                slots.put(op.item.slot,EMPTY);
            }else if(op.kind==Kind.BAG){
                if(rod==1){bag.set(2,EMPTY);}
            }else{throw new AssertionError("等待时无须额外操作 "+op.kind);}
            schedule.accept(result(op.kind==Kind.READ?Collections.emptyList():bag,op.write()?1:0,slots));
        }
        assert rod==1:"第一批腾位等待不能饿死后续已投批次";
        assert schedule.done()&&plate==1&&feeds==2:"背包腾出一格后应仅收第一批，不丢失原有进度";
    }
    private static void inaccessibleStow(){
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job()),Collections.emptyMap(),Collections.emptyMap());
        List<Stack> bag=full(stack("byproduct",1),stack("rod",1));
        // 已确认的旁支产物可暂存，私人份额不能动。仓位 0 有必需原料，仓位 1 可暂存。
        schedule.stock.backpack.accept(RemoteOp.take(NEXT,"byproduct",1,false),
                result(bag,1,Collections.singletonMap(NEXT.slot,EMPTY)),0);
        for(int tick=0;tick<30;tick++){
            RemoteOp op=schedule.next();
            if(op==null){continue;}
            if(op.kind==Kind.STOW){
                assert op.item.slot==1&&"byproduct".equals(op.identity);
                try{
                    schedule.skipUnreachable(op);
                    throw new AssertionError("暂存仓不可达后，不能继续依赖同仓其它槽的材料");
                }catch(IllegalStateException expected){
                    assert expected.getMessage().contains("无安全通路"):expected.getMessage();
                }
                assert schedule.next()==null;
                return;
            }
            assert op.kind==Kind.READ||op.kind==Kind.BAG:op.kind;
            Map<Integer,Stack> slots=new LinkedHashMap<>();
            for(int slot:op.readSlots){slots.put(slot,op.x()==1&&slot==0?stack("ore",2):EMPTY);}
            schedule.accept(result(op.kind==Kind.READ?Collections.emptyList():bag,0,slots));
        }
        throw new AssertionError("未进入腾位");
    }
    private static void waitingCarrier(){
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job(true)),Collections.emptyMap(),Collections.emptyMap());
        List<Stack> bag=full(stack("ore",3),stack("rod",1));
        bag.set(2,EMPTY);
        int feeds=0,waitAt=-1;
        for(int tick=0;tick<80;tick++){
            RemoteOp op=schedule.next();
            if(waitAt>=0&&tick-waitAt>24){throw new AssertionError("等待流体载体时未轮换已投分支");}
            if(op==null){continue;}
            Map<Integer,Stack> slots=new LinkedHashMap<>();
            if(op.kind==Kind.READ){
                if(op.fluid!=null&&feeds==2){
                    schedule.accept(new RemoteOp.Result(Collections.emptyList(),slots,Collections.singletonMap(WATER,1000L),
                            Collections.emptyMap(),0,null));
                    continue;
                }
                for(int slot:op.readSlots){slots.put(slot,EMPTY);}
            }else if(op.kind==Kind.FEED){
                feeds++;
                assert feeds<=2:"等待载体时不能重投";
                bag.set(0,stack("ore",3-feeds));
            }else if(op.kind==Kind.FLUID_COLLECT){
                assert waitAt<0&&feeds==2;
                waitAt=tick;
                RemoteOp.Result need=result(bag,0,slots);
                need.need=new CarrierNeed(WATER,1000,0);
                schedule.accept(need);
                continue;
            }else if(op.kind==Kind.COLLECT){
                assert feeds==2&&"rod".equals(op.identity);
                if(waitAt<0){schedule.accept(result(bag,0,Collections.singletonMap(op.item.slot,EMPTY)));continue;}
                bag.set(1,stack("rod",2));
                slots.put(op.item.slot,EMPTY);
                schedule.accept(result(bag,1,slots));
                assert !schedule.done():"另一已投分支仍需收液";
                return;
            }else if(op.kind!=Kind.BAG){throw new AssertionError("等待载体时不应发起 "+op.kind);}
            schedule.accept(result(op.kind==Kind.READ?Collections.emptyList():bag,op.write()?1:0,slots));
        }
        throw new AssertionError("未收到可合堆产物");
    }
    private static void waitingBeforeFeed(boolean full){
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job(false,true)),Collections.emptyMap(),Collections.emptyMap());
        List<Stack> bag=full(stack("ore",1),stack("rod",1));
        boolean fed=false,waiting=false;
        for(int tick=0;tick<50;tick++){
            RemoteOp op=schedule.next();
            if(op==null){continue;}
            Map<Integer,Stack> slots=new LinkedHashMap<>();
            if(op.kind==Kind.READ&&op.fluid!=null){
                schedule.accept(new RemoteOp.Result(Collections.emptyList(),slots,op.x()==9?Collections.singletonMap(WATER,1000L):
                        Collections.emptyMap(),Collections.emptyMap(),0,null,op.x()==9?null:
                        org.betterautosteve.inventory.GenericFluidPort.Tank.fromIdentity(null,0,4000)));
                continue;
            }
            if(op.kind==Kind.READ){
                for(int slot:op.readSlots){slots.put(slot,EMPTY);}
            }else if(op.kind==Kind.FEED){
                assert !fed;fed=true;bag.set(0,EMPTY);
            }else if(op.kind==Kind.FLUID_TAKE){
                assert fed&&!waiting;waiting=true;
                if(full){schedule.accept(RemoteOp.Result.noSpace(bag,Collections.emptyMap(),1));}
                else{
                    RemoteOp.Result need=result(bag,0,slots);need.need=new CarrierNeed(WATER,1000,0);
                    schedule.accept(need);
                }
                continue;
            }else if(op.kind==Kind.COLLECT){
                assert fed&&waiting&&"plate".equals(op.identity);
                bag.set(0,stack("plate",1));slots.put(op.item.slot,EMPTY);
                schedule.accept(result(bag,1,slots));
                assert !schedule.done():"缺桶的批次还没投料";
                return;
            }else if(op.kind!=Kind.BAG){throw new AssertionError("未取到水时不得投料 "+op.kind);}
            schedule.accept(result(op.kind==Kind.READ?Collections.emptyList():bag,op.write()?1:0,slots));
        }
        throw new AssertionError("第二批取料缺桶或缺位时也要收回第一批成品");
    }
    public static void main(String[] args){
        waitingBeforeFeed(true);waitingBeforeFeed(false);
        if(args.length==0||"unreachable".equals(args[0])){inaccessibleStow();}
        if(args.length==0||"carrier".equals(args[0])){waitingCarrier();}
        if(args.length==0||"split".equals(args[0])){new RemoteSpaceYieldTest().split();}
        if(args.length==0||"filter".equals(args[0])){new RemoteSpaceYieldTest().filtered(false);new RemoteSpaceYieldTest().filtered(true);}
        if(args.length==0||"parallel".equals(args[0])){parallel();}
        System.out.println("RemoteSpaceYieldTest passed");
    }
}
