package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.CircuitTestFixture;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskRuntime.FluidCarrierSelection;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 第 27 组第 17–21 步：同一配方的电路、输入总线、两个输入仓和输出仓分处四个方块。 */
public final class SerialSplitHatchBatchTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String BOOKMARK="17:Natura:barleyFood:4:null";
    private static final String SULFUR="23:gregtech:gt.metaitem.01:2022:null";
    private static final String OXYGEN="6:oxygen:null",WATER="5:water:null",ACID="12:sulfuricacid:null";
    private static final Endpoint CIRCUIT=Endpoint.block("world",180,24,66,26,GtVirtualCircuit.ADAPTER,1,0,-1);
    private static final Endpoint BUS=Endpoint.inventory("world",180,24,66,26,5,0,2);
    private static final Address GAS=new Address("world",180,25,66,26,0);
    private static final Address LIQUID=new Address("world",180,25,65,26,0);
    private static final Address OUTPUT=new Address("world",180,23,66,26,0);

    private SerialSplitHatchBatchTest() { }

    private static SerialRoute route(ExecutionPlan.Node recipe,Endpoint circuit){
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(BUS,BOOKMARK),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.alternativeItemKey(BUS,BOOKMARK,SULFUR),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(GAS,OXYGEN),Capacity.fluid(8000));
        limits.put(SerialRecipeConfiguration.fluidKey(LIQUID,WATER),Capacity.fluid(8000));
        limits.put(SerialRecipeConfiguration.fluidKey(OUTPUT,ACID),Capacity.fluid(8000));
        Group group=new Group(7,recipe.recipeKey,Arrays.asList("17","18","19","20","21"),limits,
                Collections.emptyMap(),Collections.singletonMap(ACID,1000L));
        return new SerialRoute("world",PLAYER,180,Arrays.asList(
                new Node("17",Kind.SET_CIRCUIT,null,24,circuit,null),
                new Node("18",Kind.ITEM_INPUT,BOOKMARK,1,BUS,null),
                new Node("19",Kind.FLUID_INPUT,OXYGEN,3000,null,GAS),
                new Node("20",Kind.FLUID_INPUT,WATER,1000,null,LIQUID),
                new Node("21",Kind.FLUID_OUTPUT,ACID,1000,null,OUTPUT)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
    }

    private static SerialRouteWorldPort.Access withCircuit(FakeAccess access,CircuitTestFixture circuit){
        Class<?> type=SerialRouteWorldPort.Access.class;
        return (SerialRouteWorldPort.Access)Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
                (proxy,method,args)->{
                    if("circuit".equals(method.getName())){return circuit.adapter();}
                    try{return method.invoke(access,args);}
                    catch(InvocationTargetException error){throw error.getCause();}
                });
    }

    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node recipe=FormalGroup27Test.capturedRecipe(7);
        beforeFeed(recipe,4,1,false);
        beforeFeed(recipe,3,0,false);
        beforeFeed(recipe,5,2,true);
        beforeFeed(recipe,0,2,true);
        replay(recipe,SULFUR,CIRCUIT);
        replay(recipe,BOOKMARK,CIRCUIT);
        replay(recipe,BOOKMARK,Endpoint.block("world",180,26,66,26,GtVirtualCircuit.ADAPTER,1,0,-1));
        System.out.println("SerialSplitHatchBatchTest passed: GT @2022, bookmark and separate circuit, each 4 batches / 8 sulfuric acid receipts");
    }

    // 先在正式配方和投料顺序上验证批量选择，不能等硫粉入机后再发现氧气或水无法投入。
    private static void beforeFeed(ExecutionPlan.Node recipe,int free,int expected,boolean merge)throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("group-27",Collections.singletonList(recipe),Collections.singletonList(7));
        SerialRoute route=route(recipe,CIRCUIT);
        FakeAccess access=new FakeAccess();
        access.autoProduce=false;access.realFluid=true;access.fluidTankCapacity=8000;
        access.knownCarrierContents.put("oxygen-cell",new Contents(OXYGEN,1000,true));
        access.knownCarrierContents.put("water-cell",new Contents(WATER,1000,true));
        access.fluidTotals=Collections.emptyMap();
        access.bag.set(0,new Stack(SULFUR,44,64,64));
        access.bag.set(1,new Stack("oxygen-cell",52,64,64));
        access.bag.set(2,new Stack("empty",6,64,64));
        access.bag.set(3,new Stack("water-cell",46,64,64));
        access.bag.set(4,new Stack("oxygen-cell",64,64,64));
        access.bag.set(5,new Stack("oxygen-cell",22,64,64));
        for(int i=6;i<36-free;i++){access.bag.set(i,new Stack("held",64,64,64));}
        if(free==0){
            access.bag.set(2,new Stack("empty-a",6,64,64));
            access.bag.set(6,new Stack("empty-a",8,64,64));
        }
        Class<?> type=SerialRouteWorldPort.Access.class;
        SerialRouteWorldPort.Access probe=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[]{type},(proxy,method,args)->{
                    try{
                        if("emptyCarrierMerge".equals(method.getName())){
                            return org.betterautosteve.inventory.EmptyFluidCarrierMergeTest.forBag(access.bag);
                        }
                        Object result=method.invoke(access,args);
                        if(!"probeCarrier".equals(method.getName())||result==null||!(Boolean)args[4]){return result;}
                        FluidCarrierSelection v=(FluidCarrierSelection)result;
                        Stack returned=new Stack(merge?(free==0?"empty-a":"empty"):"unstackable",1,merge?64:1,64);
                        return new FluidCarrierSelection(v.empty,v.amountMb,v.containedAmountMb,true,true,true,
                                null,returned,true,true);
                    }catch(InvocationTargetException error){throw error.getCause();}
                });
        SerialRouteWorldPort port=new SerialRouteWorldPort(probe,()->access.sequence,route,plan,"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int i=0;i<1200&&run.checkingGoal();i++){access.sequence++;run.tick();}
        if(!access.actions.isEmpty()||!access.filledSlots.isEmpty()){throw new AssertionError("试排不得搬运");}
        if(expected==0){
            if(!"BLOCKED".equals(run.status().get("phase"))||!Integer.valueOf(3).equals(run.status().get("reviewIndex"))){
                throw new AssertionError("氧气返还占满空位，水应在硫粉投入前拦下 "+run.status());
            }
        }else{
            Node item=port.plannedNode(route.nodes.get(1)),gas=port.plannedNode(route.nodes.get(2));
            if(item==null||item.amount!=expected||gas.amount!=3000L*expected||!SULFUR.equals(item.identity)){
                throw new AssertionError("预计完整份数 "+expected+"，实际 "+(item==null?"无":item.amount)+" "+run.status());
            }
        }
    }

    private static void replay(ExecutionPlan.Node recipe,String actualSulfur,Endpoint circuitPosition)throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("group-27",Collections.singletonList(recipe),Collections.singletonList(7));
        SerialRoute route=route(recipe,circuitPosition);
        FakeAccess access=new FakeAccess();
        access.autoProduce=false;access.realFluid=true;access.fluidTankCapacity=8000;access.delayWalk=true;
        access.knownCarrierContents.put("oxygen-cell",new Contents(OXYGEN,1000,true));
        access.knownCarrierContents.put("water-cell",new Contents(WATER,1000,true));
        access.knownCarrierContents.put("filled",new Contents(ACID,1000,false));
        access.bag.set(0,new Stack(actualSulfur,8,64,64));
        access.bag.set(1,new Stack("oxygen-cell",24,64,64));
        access.bag.set(2,new Stack("empty",8,64,64));
        access.bag.set(3,new Stack("water-cell",8,64,64));
        access.fluidTotals=Collections.emptyMap();
        CircuitTestFixture circuit=new CircuitTestFixture();
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteWorldPort(withCircuit(access,circuit),
                ()->access.sequence,route,plan,"episode",null));
        String previous="";
        int batches=0,partialWaits=0;
        for(int tick=0;tick<12000&&run.running()&&run.missing()==null;tick++){
            Map<String,Object> status=run.status();
            String node=String.valueOf(status.get("nodeId"));
            if(!previous.equals(node)){
                if("19".equals(node)){
                    Stack fed=access.values.get(BUS.physicalSlotId());
                    if(circuit.setting!=24||fed==null||fed.count!=2||!actualSulfur.equals(fed.item)){
                        throw new AssertionError("电路 24 与氧气仓容量限制的两份硫粉 "+run.status());
                    }
                    access.fluidName="oxygen";access.fluidAmount=0;
                }else if("20".equals(node)){
                    if(access.fluidAmount!=6000){throw new AssertionError("应投入氧气 6000 mB");}
                    access.fluidName="water";access.fluidAmount=0;
                }else if("21".equals(node)){
                    if(access.fluidAmount!=2000){throw new AssertionError("应投入水 2000 mB");}
                    // 替身只模拟外部消耗与产物出现。两次收货、回执和下一批仍走正式调度。
                    access.values.remove(BUS.physicalSlotId());
                    access.fluidName="sulfuricacid";access.fluidAmount=1000;
                    batches++;
                }
                previous=node;
            }
            if("21".equals(node)&&access.drainedPorts.size()==2*batches-1&&partialWaits<batches
                    &&Boolean.TRUE.equals(status.get("waiting"))){
                Map<String,Object> record=SerialRuntimeJournal.evidence(access.file,"world");
                Map<?,?> receipt=(Map<?,?>)record.get("receipt");
                // 替代硫粉仍须保留整批占用，首笔确认只结束该笔搬运。
                if(access.fluidAmount!=0||access.actions.size()!=batches||record.get("action")!=null
                        ||receipt==null||!"CONFIRMED".equals(receipt.get("status"))
                        ||!(receipt.get("actualMb") instanceof Number)||((Number)receipt.get("actualMb")).longValue()!=1000
                        ||SULFUR.equals(actualSulfur)!=(record.get("chanceStation")!=null)){
                    throw new AssertionError("只收一份必须闭合首份回执、等待剩余一份且不重投 "+status);
                }
                access.fluidAmount=1000;
                partialWaits++;
            }
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;run.tick();
        }
        if(!"COMPLETED".equals(run.status().get("phase"))||batches!=4||partialWaits!=4
                ||!access.actions.equals(Collections.nCopies(4,"FEED"))
                ||!access.drainedPorts.equals(Collections.nCopies(8,23))||access.fluidAmount!=0
                ||SerialRuntimeJournal.needsReview(access.file,"world")){
            throw new AssertionError("分离仓收齐后应允许下批，四批各两份 "+run.status()+access.actions+access.drainedPorts);
        }
    }
}
