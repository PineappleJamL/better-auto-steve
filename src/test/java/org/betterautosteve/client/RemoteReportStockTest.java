package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.ChainPreflight.Scan;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 联机只读回执接入共用报告，覆盖分支占用、未核实库存和模具缺件。 */
public final class RemoteReportStockTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static Job job(int x,boolean child,boolean mold){
        Endpoint slot=Endpoint.inventory("world",0,x,4,0,3,0,1),input=slot.inventorySlot(3,1,1),out=slot.inventorySlot(3,2,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","made"+x,1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,mold?Collections.singletonMap("mold",1L):Collections.emptyMap(),1,false,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonList("made"+x),Collections.emptyMap());
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(input,"raw"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(out,recipe.output),Capacity.item(64,64));
        SerialRoute.Node in=new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null);
        SerialRoute.Node product=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,out,null);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"press",
                mold?Arrays.asList("setup","in","out"):Arrays.asList("in","out"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,mold?Arrays.asList(
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),in,product):Arrays.asList(in,product))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        if(mold){route=route.withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(
                0,"press",Collections.singletonMap("mold",slot),"setup")));}
        ExecutionPlan plan=ExecutionPlan.compile("machine"+x,Collections.singletonList(recipe),Collections.singletonList(0));
        return new Job("scope"+x,plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),child?recipe:null);
    }
    private static void check(boolean ok,String reason){if(!ok){throw new AssertionError(reason);}}
    private static Job wet(Address at,String water){
        Endpoint out=Endpoint.inventory("world",0,5,4,0,3,2,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"wet","wet"+at.side,1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap(water,500L),Collections.emptyList(),true);
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.fluidKey(at,water),Capacity.fluid(4000));
        limits.put(SerialRecipeConfiguration.itemKey(out,recipe.output),Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"wet",Arrays.asList("in","out"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.FLUID_INPUT,water,500,null,at),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        ExecutionPlan plan=ExecutionPlan.compile("wet"+at.side,Collections.singletonList(recipe),Collections.singletonList(0));
        return new Job("wet"+at.side,plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
    }
    private static void inputTank(){
        String water="5:water:null";
        Address first=new Address("world",0,5,4,0,0),second=new Address("world",0,5,4,0,1);
        Job root=wet(first,water),other=wet(second,water);
        RemoteScheduleStock stock=new RemoteScheduleStock(Arrays.asList(root,other));
        for(Address face:Arrays.asList(first,second)){
            stock.inputs.put(RemoteScheduleStock.fluidKey(face),Tank.fromIdentity(water,750,4000));
        }
        RemoteReportStock report=new RemoteReportStock(stock,Collections.emptyMap());
        ChainStock ledger=new ChainStock();
        check(report.poll(root,ledger,0).needs.isEmpty(),"可用本机原位液");
        Scan next=report.poll(other,ledger,0);
        check(next.needs.size()==1&&next.needs.get(0).row.fluid&&next.needs.get(0).row.amount==250,
                "两个面共用同一输入罐，不能重复抵扣");
    }
    public static void main(String[] args){
        inputTank();
        Job root=job(2,false,false),child=job(3,true,false);
        RemoteScheduleStock stock=new RemoteScheduleStock(Arrays.asList(root,child));
        stock.bag=Collections.singletonList(new Stack("raw",2,64,64));
        RemoteReportStock report=new RemoteReportStock(stock,Collections.emptyMap());
        ChainStock ledger=new ChainStock();
        check(report.poll(root,ledger,0).needs.isEmpty(),"主树先占一件");
        Scan branch=report.poll(child,ledger.copy(),8);
        check(branch.needs.size()==1&&branch.problems.isEmpty(),"子树按动态需求核算");
        SupplyMaterial row=branch.needs.get(0).row;
        check(row.required==8&&row.amount==7&&row.identity.equals("raw"),"子树只能使用剩余一件");
        check(report.poll(child,ledger,1).needs.isEmpty(),"放弃分支不影响下一候选");
        stock.update(stock.visits.removeFirst(),new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),0,"权限未知"));
        Scan unknown=new RemoteReportStock(stock,Collections.emptyMap()).poll(child,new ChainStock(),8);
        check(unknown.needs.size()==1&&unknown.needs.get(0).row.amount==6,"其它树专用产物槽不可读不应遮住本树的缺口");
        Scan enough=new RemoteReportStock(stock,Collections.emptyMap()).poll(root,new ChainStock(),0);
        check(!enough.problems.isEmpty(),"即使材料足够，服务端拒绝的输出端口也必须阻止执行");
        stock.bag=Collections.emptyList();
        Scan affected=new RemoteReportStock(stock,Collections.emptyMap()).poll(root,new ChainStock(),0);
        check(affected.needs.isEmpty()&&!affected.problems.isEmpty()&&affected.problems.get(0).pending
                &&affected.problems.get(0).reason.contains("权限未知"),"产物未核实，不能根据推算的依赖报缺料");
        Job mold=job(4,false,true);
        stock=new RemoteScheduleStock(Collections.singletonList(mold));
        Stack empty=new Stack(null,0,64,64);
        Map<Integer,Stack> slots=new LinkedHashMap<>();slots.put(0,empty);slots.put(2,empty);
        stock.update(stock.visits.removeFirst(),new RemoteOp.Result(Collections.emptyList(),slots,
                Collections.emptyMap(),Collections.emptyMap(),0,null));
        Scan scan=new RemoteReportStock(stock,Collections.emptyMap()).poll(mold,new ChainStock(),0);
        check(scan.problems.isEmpty()&&scan.needs.size()==2&&scan.needs.stream().anyMatch(n->
                n.row.catalyst&&n.row.amount==1&&n.row.identity.equals("mold")),"原料和模具同时缺少时各列一次");
    }
}
