package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 链接检索期间外部到货。只运行真实分组盘点，到原料短缺或已满足即停止。 */
public final class LinkedSupplyQuantityTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";

    private LinkedSupplyQuantityTest() { }

    public static void main(String[] args)throws Exception {
        for(boolean fluid:new boolean[]{false,true}){
            for(int target:new int[]{1,64000}){
                for(int arrived:new int[]{0,2,4}){
                    check(fluid,target,arrived,false,-1);
                    check(fluid,target,arrived,true,-1);
                }
            }
            for(int held:new int[]{1,0,7}){
                for(int arrived:new int[]{0,2,4}){check(fluid,64000,arrived,false,held);}
            }
        }
        check(true,64000,4,false,0,true);
        System.out.println("LinkedSupplyQuantityTest passed: 43 scenarios");
    }

    private static void check(boolean fluid,int target,int arrived,boolean feeding,int held)throws Exception {
        check(fluid,target,arrived,feeding,held,false);
    }
    private static void check(boolean fluid,int target,int arrived,boolean feeding,int held,boolean full)throws Exception {
        int scale=fluid?100:1;
        String product=fluid?"5:water:null":"plate";
        ExecutionPlan.OutputKind kind=fluid?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT;
        ExecutionPlan.Node parentRecipe=new ExecutionPlan.Node(0,"parent",product,10L*scale,scale,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),
                held>=0&&fluid?Collections.singletonMap(product,1L):Collections.emptyMap(),Collections.emptyList(),true,kind);
        ExecutionPlan parentPlan=ExecutionPlan.compile("parent",Collections.singletonList(parentRecipe),Collections.singletonList(0));
        SerialRoute parentRoute=new SerialRoute("world",PLAYER,0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        if(feeding){
            SerialRoute.Node input=fluid?new SerialRoute.Node("input",SerialRoute.Kind.FLUID_INPUT,product,1000,null,
                    new GenericFluidPort.Address("world",0,8,4,0,1)):
                    new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,product,10,
                            Endpoint.inventory("world",0,8,4,0,2,0,1),null);
            parentRoute=new SerialRoute("world",PLAYER,0,Collections.singletonList(input));
            parentPlan=ExecutionPlan.compile("feeding",Collections.singletonList(new ExecutionPlan.Node(0,"pending","product",1,1,
                    Collections.singletonMap("plate",1L),Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
            parentRoute=parentRoute.withNodes(Arrays.asList(input,new SerialRoute.Node("receive",SerialRoute.Kind.ITEM_OUTPUT,
                    "product",1,Endpoint.inventory("world",0,8,4,0,2,1,1),null)));
        }
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;access.realFluid=fluid;access.fluidAmount=0;access.checkBackpackCurrent=true;
        Endpoint shared=Endpoint.inventory("world",0,4,4,0,2,0,1);
        GenericFluidPort.Address source=new GenericFluidPort.Address("world",0,4,4,0,1);
        StationBindings parentSaved=null;
        if(held>=0){
            parentSaved=sharedSource(parentPlan,fluid,product,shared,source);
            if(fluid){
                access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(4,600);
                access.fluidTotals=Collections.emptyMap();access.combinationCarriers=true;
                access.carrierCapacities.put(2,1000);access.bag.set(2,new Stack("empty",1,64,64));
            }else{access.values.put(shared.physicalSlotId(),new Stack(product,6,64,64));}
        }else if(fluid){access.fluidTotals=Collections.singletonMap(product,600L);}
        else{access.bag.set(0,new Stack(product,6,64,64));}
        SerialRouteWorldPort parent=new SerialRouteWorldPort(access,()->access.sequence,parentRoute,parentPlan,"episode",parentSaved);
        SerialRouteRun main=new SerialRouteRun(parentRoute,parent);
        tick(access,main);
        if(main.missing()==null||main.missing().amount!=4L*scale){throw new AssertionError(main.status());}
        if(!parent.missingBagCurrent()){throw new AssertionError("检索前背包仍然有效");}
        access.bag.set(1,new Stack("alternative",1,64,64));
        if(parent.missingBagCurrent()){throw new AssertionError("其它候选到货应先交还父任务重新核算");}
        access.bag.set(1,new Stack(null,0,64,64));
        int perRun=3*scale;
        ExecutionPlan.Node childRecipe=new ExecutionPlan.Node(0,"child",product,target,perRun,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,kind);
        ExecutionPlan childPlan=ExecutionPlan.compile("linked",Collections.singletonList(childRecipe),Collections.singletonList(0));
        if(held>=0&&fluid){
            ExecutionPlan.Node consumer=new ExecutionPlan.Node(1,"consumer","other",1,1,Collections.emptyMap(),
                    Collections.emptyMap(),Collections.singletonMap(product,1L),Collections.emptyList(),true);
            childPlan=ExecutionPlan.compile("linked",Arrays.asList(childRecipe,consumer),Arrays.asList(0,1));
        }
        Endpoint in=Endpoint.inventory("world",0,6,4,0,2,0,1),out=in.inventorySlot(2,1,1);
        GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,6,4,0,1);
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(in,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
        if(fluid){limits.put(SerialRecipeConfiguration.fluidKey(tank,product),SerialRecipeConfiguration.Capacity.fluid(4000));}
        else{limits.put(SerialRecipeConfiguration.itemKey(out,product),SerialRecipeConfiguration.Capacity.item(64,64));}
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"child",Arrays.asList("in","out"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"ore",1,in,null),
                new SerialRoute.Node("out",fluid?SerialRoute.Kind.FLUID_OUTPUT:SerialRoute.Kind.ITEM_OUTPUT,product,
                        perRun,fluid?null:out,fluid?tank:null))).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        if(held>=0){
            ChainStock.Bag prior=new ChainStock.Bag();
            if(fluid){
                prior.holdFluid(source.physicalOwnerId()+"|fluid|"+product,held*100L);
                access.fluidByPort.put(4,600+arrived*100);
            }else{
                prior.holdItem(shared.physicalSlotId(),product,held);
                access.values.put(shared.physicalSlotId(),new Stack(product,6+arrived,64,64));
            }
            SerialRouteWorldPort child=new SerialRouteWorldPort(access,()->access.sequence,route,childPlan,"episode",
                    sharedSource(childPlan,fluid,product,shared,source),main.missing());
            if(held==0){
                SerialRouteWorldPort middle=new SerialRouteWorldPort(access,()->access.sequence,parentRoute,parentPlan,"episode",null);
                middle.inheritSupplyStock(parent);parent=middle;
            }
            if(full){
                for(int slot=0;slot<36;slot++){access.bag.set(slot,new Stack("private",64,64,64));}
                access.bag.set(2,new Stack("empty",2,64,64));
                parent.manageSpace(new BackpackLedger());
            }
            child.inheritSupplyStock(parent,prior);
            SerialRouteRun run=new SerialRouteRun(route,child);
            if(full){
                for(int i=0;i<350&&run.running();i++){access.sequence++;run.tick();}
                if(!run.running()||!child.spaceWaiting()||access.fluidWrites!=0||access.fluidJournalWrites!=0
                        ||!access.actions.isEmpty()||access.fluidByPort.get(4)!=1000){
                    throw new AssertionError("链接补料满包时无可动份额，不能存私人物品或消耗父树库存 "+run.status());
                }
                access.bag.set(35,new Stack(null,0,64,64));
            }
            for(int i=0;i<250&&run.running()&&run.missing()==null;i++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                if(access.fluidWrites>0){access.fluidTotals=Collections.singletonMap(product,600L+arrived*100L-access.fluidByPort.get(4));}
                access.sequence++;run.tick();
            }
            int delta=Math.max(0,6+arrived-Math.max(6,held));
            int left=fluid?access.fluidByPort.get(4):access.values.get(shared.physicalSlotId()).count;
            long needed=(4L-delta+2)/3;
            if(left!=(6+arrived-delta)*scale||!(needed==0?"COMPLETED".equals(run.status().get("phase")):
                    run.missing()!=null&&"ore".equals(run.missing().identity)&&run.missing().amount==needed)){
                throw new AssertionError("共享来源只能取父盘点与预留之外的增量 "+product+" held="+held+" arrived="+arrived+
                        " left="+left+" "+run.status());
            }
            return;
        }
        if(fluid){access.fluidTotals=Collections.singletonMap(product,600L+arrived*100L);}
        else{access.bag.set(0,new Stack(product,6+arrived,64,64));}
        SerialRouteWorldPort child=new SerialRouteWorldPort(access,()->access.sequence,route,childPlan,"episode",null,main.missing());
        child.inheritSupplyStock(parent);
        SerialRouteRun run=new SerialRouteRun(route,child);
        tick(access,run);
        long needed=(4L-arrived+2)/3;
        if(!(needed==0?"COMPLETED".equals(run.status().get("phase")):
                run.missing()!=null&&"ore".equals(run.missing().identity)&&run.missing().amount==needed)
                ||!access.actions.isEmpty()||access.fluidWrites!=0){
            throw new AssertionError("补料只能按到货后的剩余缺口整批取整 "+product+" "+target+" "+arrived+" "+run.status());
        }
    }

    private static StationBindings sharedSource(ExecutionPlan plan,boolean fluid,String product,
            Endpoint shared,GenericFluidPort.Address source){
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0);
        return fluid?saved.putFluidPort(plan.treeRoots.size()-1,TaskConfiguration.Role.SOURCE,product,source):
                saved.putStorageContainer(shared,2,Collections.singletonList(0));
    }

    private static void tick(SerialRouteWorldPortTest.FakeAccess access,SerialRouteRun run){
        for(int i=0;i<120&&run.running()&&run.missing()==null;i++){access.sequence++;run.tick();}
    }
}
