package org.betterautosteve.client;

import java.util.*;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 同一已绑定输入罐的异液必须先核实、按实物预留，再按本批缺量取回。 */
public final class RemoteDisplacedInputTest {
    private static final String WATER="5:water:null",OIL="3:oil:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static Job job(boolean shared){
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(int j=0;j<2;j++){
            String fluid=j==0?WATER:OIL,product=j==0?"raw":"other";
            Address tank=new Address("world",0,shared?4:4+j,4,0,j);
            Endpoint slot=Endpoint.inventory("world",0,4+j,4,0,2,0,1);
            recipes.add(new ExecutionPlan.Node(j,"recipe"+j,product,1,1,Collections.emptyMap(),Collections.emptyMap(),
                    Collections.singletonMap(fluid,1000L),Collections.emptyList(),true));
            nodes.add(new SerialRoute.Node("fluid"+j,SerialRoute.Kind.FLUID_INPUT,fluid,1000,null,tank));
            Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
            nodes.add(new SerialRoute.Node("item"+j,SerialRoute.Kind.ITEM_OUTPUT,product,1,slot,null));
            limits.put(SerialRecipeConfiguration.itemKey(slot,product),SerialRecipeConfiguration.Capacity.item(64,64));
            limits.put(SerialRecipeConfiguration.fluidKey(tank,fluid),SerialRecipeConfiguration.Capacity.fluid(4000));
            groups.add(new SerialRecipeConfiguration.Group(j,"recipe"+j,Arrays.asList("fluid"+j,"item"+j),limits));
        }
        ExecutionPlan plan=ExecutionPlan.compile("displaced",recipes,Arrays.asList(0,1));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        return new Job("scope",plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
    }
    private static RemoteScheduleStock observed(Job job){
        RemoteScheduleStock stock=new RemoteScheduleStock(Collections.singletonList(job));
        while(!stock.visits.isEmpty()){
            RemoteOp op=stock.visits.removeFirst();
            if(op.fluid==null){continue;}
            Tank tank=op.fluid.x==5||job.route.nodes.get(2).fluid.x==4?Tank.fromIdentity(WATER,1300,4000):Tank.fromIdentity(null,0,4000);
            stock.update(op,new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),
                    Collections.emptyMap(),0,null,tank));
        }
        stock.bag=Collections.singletonList(new Stack("other",1,64,64));
        return stock;
    }
    private static void check(boolean ok,String reason){if(!ok){throw new AssertionError(reason);}}
    private static void sharedInput(boolean needsWater){
        Job job=job(true);
        RemoteScheduleStock stock=observed(job);
        stock.contents.put("oilcell",new org.betterautosteve.inventory.GenericFluidTransfer.Contents(OIL,1000,true));
        List<Stack> bag=new ArrayList<>(Collections.nCopies(36,new Stack(null,0,64,64)));
        bag.set(0,new Stack("oilcell",1,64,64));
        if(!needsWater){bag.set(1,new Stack("raw",1,64,64));}
        stock.bag=bag;
        RemoteSchedulePlan plan=new RemoteSchedulePlan(stock,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap());
        List<RemoteScheduleBatch> ready=plan.batches(job,new LinkedHashMap<>());
        check(ready.size()==1&&ready.get(0).plannedBatch().recipeNodeId==(needsWater?0:1),
                "同一物理罐不同面只保护实际占用。优先使用已有水，水配方已满足时允许核验取回");
        if(needsWater){
            check(ready.get(0).machine.scope.credits.containsValue(1000),"只抵扣本批需要的水，余量未凭空消失");
            Map<Integer,Long> reverse=new LinkedHashMap<>();
            reverse.put(1,1L);reverse.put(0,1L);
            InputTankRules.order(job.plan,job.route,reverse,Collections.emptyList(),Collections.singletonMap("fluid0",1000L));
            check(reverse.keySet().iterator().next()==0,"原液对应配方排在后面时也应优先");
            check(stock.refreshInputs(ready.get(0).machine.scope),"收齐后必须按物理罐使旧抵扣失效");
            check(stock.inputs.isEmpty()&&stock.visits.size()==2,"同罐两面都必须重新核验");
            while(!stock.visits.isEmpty()){
                RemoteOp read=stock.visits.removeFirst();
                check(stock.refreshing(read),"只把定向重读当作盘点");
                stock.update(read,new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),
                        Collections.emptyMap(),0,null,Tank.fromIdentity(WATER,300,4000)));
                check(!stock.refreshing(read),"本次回执不得再用于下一次盘点");
            }
            bag.set(1,new Stack("raw",1,64,64));
            ready=plan.batches(job,new LinkedHashMap<>());
            check(ready.size()==1&&ready.get(0).plannedBatch().recipeNodeId==1,"重新读取原罐余量后允许切换");
            check(ready.get(0).machine.scope.credits.isEmpty(),"剩余的水不能抵扣油");
        }
    }
    private static void priorityBoundaries(){
        Job shared=job(true);
        Map<Integer,Long> runs=new LinkedHashMap<>();
        runs.put(2,1L);runs.put(1,1L);runs.put(0,1L);
        Map<String,Long> credits=Collections.singletonMap("fluid0",1000L);
        Job separate=job(false);
        InputTankRules.order(separate.plan,separate.route,runs,Collections.emptyList(),credits);
        check(new ArrayList<>(runs.keySet()).equals(Arrays.asList(2,1,0)),"不同罐保留原次序");
        InputTankRules.order(shared.plan,shared.route,runs,Collections.emptyList(),credits);
        check(new ArrayList<>(runs.keySet()).equals(Arrays.asList(2,0,1)),"不越过无关的先行配方");
        ExecutionPlan.Node first=SerialRecipeConfiguration.recipe(shared.plan,1);
        ExecutionPlan.Node dependent=new ExecutionPlan.Node(0,"recipe0","raw",1,1,Collections.singletonMap("other",1L),
                Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.singletonList(1),true);
        ExecutionPlan plan=ExecutionPlan.compile("ordered",Arrays.asList(first,dependent),Collections.singletonList(0));
        runs.clear();runs.put(1,1L);runs.put(0,1L);
        InputTankRules.order(plan,shared.route,runs,Collections.emptyList(),credits);
        check(runs.keySet().iterator().next()==1,"原液抵扣不能越过上游依赖");
    }
    public static void main(String[] args){
        priorityBoundaries();
        sharedInput(false);
        sharedInput(true);
        Job job=job(false);
        RemoteScheduleStock stock=observed(job);
        RemoteReportStock report=new RemoteReportStock(stock,Collections.emptyMap());
        ChainStock ledger=new ChainStock();
        check(report.poll(job,ledger,0).needs.isEmpty(),"同树另一输入罐中的水应满足 1000 mB 需求");
        String key=ChainStock.inputKey(job.route.nodes.get(2).fluid,WATER,false);
        check(ledger.carried.heldFluid(key)==1000,"必须按真实来源预留");
        ChainPreflight.Scan sibling=report.poll(job,ledger.copy(),0);
        check(sibling.needs.stream().anyMatch(need->WATER.equals(need.row.identity)&&need.row.amount==700),"同一罐只能再分配 300 mB");
        RemoteSchedulePlan plan=new RemoteSchedulePlan(stock,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap());
        RemoteScheduleBatch step=plan.batches(job,new LinkedHashMap<>()).get(0);
        RemoteOp take=step.next(1,plan.heldItems());
        check(take.kind==RemoteOp.Kind.FLUID_TAKE&&take.fluid.x==5&&take.expectedInputAmount==1300
                &&take.cleanupCapacity==4000&&take.amount==1000,"不允许整罐抽走 1300 mB");
        Map<String,org.betterautosteve.inventory.GenericFluidTransfer.Contents> carriers=new LinkedHashMap<>();
        carriers.put("filled",new org.betterautosteve.inventory.GenericFluidTransfer.Contents(WATER,400,true));
        RemoteOp.Result partial=new RemoteOp.Result(Arrays.asList(new Stack("other",1,64,64),new Stack("filled",1,64,64)),
                Collections.emptyMap(),Collections.emptyMap(),carriers,400,null);
        stock.update(take,partial);step.accept(take,partial,1);plan.confirm(take,partial);
        RemoteOp next=step.next(2,plan.heldItems());
        check(next.amount==600&&next.expectedInputAmount==900,"按实际回执扣减旧罐余量和缺量");
        check(stock.fluids(stock.items(),false).get(WATER)==1300,"异液取回不得重复计入背包和原罐");
        check(!observed(job(true)).fluids(Collections.emptyMap(),false).containsKey(WATER),"原位液不能重复作为共享来源");
        System.out.println("RemoteDisplacedInputTest passed");
    }
}
