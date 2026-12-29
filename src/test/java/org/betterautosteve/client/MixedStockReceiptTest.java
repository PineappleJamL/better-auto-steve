package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRouteRun.Progress;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 在本轮已盘点的输出槽原位加入新产物，核对实物搬运量和冻结批次进度。 */
public final class MixedStockReceiptTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String WATER="5:water:null";
    private static final Endpoint MOLD=Endpoint.inventory("world",0,22,64,20,12,6,1);
    private static final Endpoint OUTPUT=Endpoint.inventory("world",0,12,64,20,12,9,1);
    private static final Address TANK=new Address("world",0,11,64,20,1);

    public static void main(String[] args)throws Exception {
        for(boolean fluid:new boolean[]{false,true}){
            for(boolean shared:new boolean[]{false,true}){
                run(fluid,shared,false);
                run(fluid,shared,true);
            }
        }
        System.out.println("MixedStockReceiptTest passed: item/fluid, single/shared, combined/split (8 cases)");
    }

    private static void run(boolean fluid,boolean shared,boolean split)throws Exception {
        FakeAccess access=new FakeAccess();
        access.autoProduce=false;
        String product=fluid?WATER:"product";
        int held=fluid?0:3,old=fluid?500:1,added=fluid?1000:3,total=old+added;
        access.bag.set(0,new Stack("other",1,64,64));
        if(fluid){
            access.realFluid=true;access.combinationCarriers=true;
            access.fluidName="water";access.fluidTankCapacity=4000;access.fluidAmount=old;
            access.fluidTotals=Collections.emptyMap();
            access.bag.set(2,new Stack("empty",1,64,64));access.carrierCapacities.put(2,split?old:total);
            if(split){access.bag.set(3,new Stack("empty",1,64,64));access.carrierCapacities.put(3,added);}
        }else{
            access.values.put(OUTPUT.physicalSlotId(),new Stack(product,held+old,64,64));
            if(split){access.bag.set(1,new Stack(null,0,64,old));}
        }
        // 已满足的另一组配方启用正式催化剂检查点。当前组仅收货，液罐不经过投料前清理。
        ExecutionPlan.Node press=new ExecutionPlan.Node(19,"press","other",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(20,"receipt",product,total,added,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                fluid?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT,true);
        ExecutionPlan plan=ExecutionPlan.compile("batch",Arrays.asList(press,recipe),Arrays.asList(19,20));
        Node output=shared?Node.collection("finish",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(fluid,product,added)),
                fluid?Collections.emptyList():Collections.singletonList(OUTPUT),
                fluid?Collections.singletonList(TANK):Collections.emptyList()))
                :new Node("finish",fluid?Kind.FLUID_OUTPUT:Kind.ITEM_OUTPUT,product,added,fluid?null:OUTPUT,fluid?TANK:null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(new Node("setup",Kind.BIND_CATALYST,null,0,null,null),
                new Node("press",Kind.ITEM_INPUT,"raw",1,MOLD.inventorySlot(12,5,1),null),
                new Node("other",Kind.ITEM_OUTPUT,"other",1,MOLD.inventorySlot(12,9,1),null),output))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(19,"press",
                        Collections.singletonMap("mold",MOLD),"setup")));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        for(Node node:route.nodes){
            if(node.item!=null){limits.put(SerialRecipeConfiguration.itemKey(node.item,node.identity),Capacity.item(64,64));}
        }
        if(fluid){limits.put(SerialRecipeConfiguration.fluidKey(TANK,product),Capacity.fluid(4000));}
        else{limits.put(SerialRecipeConfiguration.itemKey(OUTPUT,product),Capacity.item(64,64));}
        route=route.withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                new SerialRecipeConfiguration.Group(19,"press",Arrays.asList("setup","press","other"),limits),
                new SerialRecipeConfiguration.Group(20,"receipt",Collections.singletonList("finish"),limits))));
        CatalystLedger ledger=new CatalystLedger(access.file.getParent(),route,plan);
        access.catalystLedger=ledger;
        if(fluid){receiptOnlyTank(access,ledger);}
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,
                Collections.emptyList(),new CatalystRunFile(ledger,Runnable::run),new SerialRouteWorldPort.CatalystOperations(){
                    public Progress prepare(CatalystRouteBindings.Stage stage,CatalystRunFile file,
                            SerialRouteWorldPort.CatalystSupply supply){throw new AssertionError("已满足配方不应装模");}
                    public void requireInPlace(CatalystRouteBindings.Stage stage){throw new AssertionError("已满足配方不应投料");}
                    public Progress returnCatalysts(CatalystLedger.Snapshot snapshot,CatalystRunFile file,
                            SerialRouteWorldPort.CatalystSupply supply){return Progress.done();}
                });
        if(held>0){
            // 祖先树预留 3 件，原有 4 件中仅 1 件可供当前批次。借出的执行端沿用父任务预留。
            SerialRouteWorldPort ancestor=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"ancestor",null);
            SerialRouteWorldPort parent=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"parent",null,
                    SerialRouteRun.Missing.preflight(product,false,total,total));
            ChainStock.Bag reserved=new ChainStock.Bag();
            reserved.holdItem(OUTPUT.stockSlotId(),product,held);
            parent.inheritSupplyStock(ancestor,reserved);
            port.inheritSupplyStock(parent);
        }
        SerialRouteRun run=SerialRouteRun.withCatalysts(route,port);
        boolean produced=false,confirmed=false,oldOnly=false;
        for(int tick=0;tick<500&&run.running();tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            CatalystLedger.Snapshot snapshot=ledger.read();
            if(snapshot.nextNode==3&&!produced){
                if(fluid){access.fluidAmount=total;}
                else{access.values.put(OUTPUT.physicalSlotId(),new Stack(product,held+total,64,64));}
                produced=true;
            }
            if(fluid&&produced){access.fluidTotals=Collections.singletonMap(WATER,(long)total-access.fluidAmount);}
            if(snapshot.nextNode==3&&snapshot.pending==null){
                if(snapshot.collected.equals(Collections.singletonList((long)added))){confirmed=true;}
                if((fluid?access.fluidWrites:access.actions.size())==1&&snapshot.collected.equals(Collections.singletonList(0L))){
                    oldOnly=true;
                }
            }
            access.sequence++;run.tick();
        }
        String context="fluid="+fluid+" shared="+shared+" split="+split+" oldOnly="+oldOnly+" "+run.status()+" actions="+access.actions
                +" moved="+access.movedFluidAmounts+" ledger="+ledger.read().collected;
        check(produced&&confirmed&&oldOnly==split&&"COMPLETED".equals(run.status().get("phase")),context);
        check(ledger.read().pending==null&&!SerialRuntimeJournal.needsReview(access.file,"world"),context);
        if(fluid){
            check(access.fluidAmount==0&&access.movedFluidAmounts.equals(split?Arrays.asList(old,added):Collections.singletonList(total))
                    &&("filled-"+(split?old:total)).equals(access.bag.get(2).item)
                    &&(!split||("filled-"+added).equals(access.bag.get(3).item)),context);
        }else{
            check(access.actions.equals(Collections.nCopies(split?2:1,"COLLECT"))&&access.values.get(OUTPUT.physicalSlotId()).count==held
                    &&access.bag.stream().filter(stack->product.equals(stack.item)).mapToInt(stack->stack.count).sum()==total,context);
        }
    }
    // 通用夹具的抽液要求已有投料互锁。仅收货配方无投料，底层罐按真实催化剂台账的待办抽液。
    private static void receiptOnlyTank(FakeAccess access,CatalystLedger ledger)throws Exception {
        Field field=GenericFluidTransfer.class.getDeclaredField("access");
        field.setAccessible(true);
        Object original=field.get(access.fluidTransfer());
        InvocationHandler delegate=Proxy.getInvocationHandler(original);
        Class<?> type=field.getType();
        Object tank=Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(proxy,method,args)->{
            if(!"drain".equals(method.getName())){return delegate.invoke(original,method,args);}
            GenericFluidTransfer.Request request=GenericFluidTransfer.Request.fromData(ledger.read().pending);
            check(request.direction==GenericFluidTransfer.Direction.TANK_TO_CARRIER&&WATER.equals(request.fluidIdentity)
                    &&TANK.toData().equals(request.address.toData())&&TANK.toData().equals(((Address)args[1]).toData())
                    &&request.amountMb<=access.fluidAmount,"实际抽液前核对已落盘的方向、位置、身份和余量");
            int amount=request.amountMb;
            access.movedFluidAmounts.add(amount);access.fluidWrites++;access.fluidAmount-=amount;
            Constructor<Tank> ctor=Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);
            ctor.setAccessible(true);return ctor.newInstance("water","null",amount,amount);
        });
        Constructor<GenericFluidTransfer> ctor=GenericFluidTransfer.class.getDeclaredConstructor(type);
        ctor.setAccessible(true);access.realFluidAdapter=ctor.newInstance(tank);
    }
    private static void check(boolean ok,String detail){if(!ok){throw new AssertionError(detail);}}
}
