package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRecipePlan.Batch;
import org.betterautosteve.task.SerialRecipePlan.Ingredient;
import org.betterautosteve.task.SerialRecipePlan.Result;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SlotCandidateAllocator;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 预检递归扣除整树现货。仅对已核实的实物调用 calculate，收完在途批次才重新规划。 */
final class RemoteSchedulePlan {
    private final RemoteScheduleStock stock;
    private final Map<String,Map<SupplyLink,Job>> links;
    private final Map<String,List<WorkbenchSelection>> choices;
    private final List<Job> ancestors=new ArrayList<>();
    private int branches;
    RemoteSchedulePlan(RemoteScheduleStock stock,Map<String,Map<SupplyLink,Job>> links,Map<String,List<WorkbenchSelection>> choices){
        this.stock=stock;this.links=links;this.choices=choices;
    }

    private static final class Budget {
        final Map<String,Long> items,fluids;
        final Map<String,Tank> inputs;
        final Map<SupplyLink,Long> surplus=new LinkedHashMap<>();
        final List<RemoteScheduleBatch> ready=new ArrayList<>();
        Budget(RemoteScheduleStock stock){
            items=stock.items();fluids=stock.fluids(items,false);inputs=new LinkedHashMap<>(stock.inputs);
        }
        Budget(Budget source){
            items=new LinkedHashMap<>(source.items);fluids=new LinkedHashMap<>(source.fluids);
            inputs=new LinkedHashMap<>(source.inputs);surplus.putAll(source.surplus);ready.addAll(source.ready);
        }
        void reserve(Job job,Result result){
            items.replaceAll((id,total)->result.unassigned(id,false));
            fluids.replaceAll((id,total)->result.unassigned(id,true));
            for(SerialRoute.Node node:job.route.nodes){
                long used=result.inputFluidCredits.getOrDefault(node.id,0L);
                if(used>0){
                    String key=RemoteScheduleStock.fluidKey(node.fluid);
                    Tank current=inputs.get(key);
                    if(current==null||used>current.amountMb){throw new IllegalStateException("输入罐预留超出实际余量");}
                    String owner=node.fluid.physicalOwnerId()+":";
                    inputs.entrySet().removeIf(entry->entry.getKey().startsWith(owner)
                            &&current.identity.equals(entry.getValue().identity)&&entry.getValue().amountMb<=used);
                    inputs.replaceAll((other,tank)->other.startsWith(owner)&&current.identity.equals(tank.identity)
                            ?tank.available(tank.amountMb-(int)used):tank);
                }
            }
        }
    }
    // 只保留单人配方预检已经占用的实物。未产出的物品、暂借模具和规划余量不作新库存。
    private final Map<String,Long> heldItems=new LinkedHashMap<>(),heldFluids=new LinkedHashMap<>();
    List<RemoteScheduleBatch> batches(Job root){
        Budget initial=new Budget(stock);
        Budget left=inspect(root,0,new Budget(initial));
        reserve(heldItems,initial.items,left.items);
        reserve(heldFluids,initial.fluids,left.fluids);
        return left.ready;
    }
    private static void reserve(Map<String,Long> held,Map<String,Long> initial,Map<String,Long> left){
        initial.forEach((id,count)->{
            long amount=count-left.getOrDefault(id,0L);
            if(amount>0){held.put(id,amount);}
        });
    }
    private static void spent(Map<String,Long> held,String id,long count){
        held.computeIfPresent(id,(key,total)->total>count?total-count:null);
    }
    void confirm(RemoteOp op,long moved){
        if(op.kind==RemoteOp.Kind.FEED||op.kind==RemoteOp.Kind.INSTALL){
            spent(heldItems,op.identity,moved);
            Contents liquid=stock.contents.get(op.identity);
            if(liquid!=null){spent(heldFluids,liquid.identity,Math.multiplyExact(moved,liquid.amountMb));}
        }else if(op.kind==RemoteOp.Kind.FLUID_FEED){spent(heldFluids,op.identity,moved);}
        // 取料只是改变位置。先按本次回执复核全链，不能跳过缺料分支继续下一个动作。
        Map<String,Long> actual=stock.items();
        stock.requireEnough(actual,heldItems,false);
        if(!heldFluids.isEmpty()){stock.requireEnough(stock.fluids(actual,false),heldFluids,true);}
    }
    private Budget inspect(Job job,long demand,Budget budget){
        if(++branches>128||ancestors.size()>16){throw new IllegalStateException("联机补料核算达到本轮上限");}
        for(Job prior:ancestors){
            if(prior.scope.equals(job.scope)||prior.identity().equals(job.identity())){throw new IllegalStateException("联机补料任务循环依赖");}
        }
        ancestors.add(job);
        try{
            Map<Integer,Long> targets=new LinkedHashMap<>();
            if(job.target!=null){
                for(int id:job.plan.treeRoots){targets.put(id,id==job.target.id?demand:0L);}
                if(!targets.containsKey(job.target.id)){throw new IllegalStateException("补料目标已不属于该书签根节点");}
            }
            Rules rules=new Rules(job,budget);
            Result checked=SerialRecipePlan.preflight(job.plan,job.route,budget.items,budget.fluids,rules,targets);
            if(!checked.unverified.isEmpty()){throw new IllegalStateException(checked.unverified.values().iterator().next());}
            if(!checked.capacityIssues.isEmpty()){throw new IllegalStateException("配方 "+(checked.capacityIssues.get(0).recipeId+1)+" 的绑定容量不足");}
            if(checked.dependencyFailure!=null){throw new IllegalStateException(checked.dependencyFailure.getMessage());}
            if(checked.missing.isEmpty()){
                Result actual=SerialRecipePlan.calculate(job.plan,job.route,budget.items,budget.fluids,rules,targets);
                if(!actual.missing.isEmpty()){throw new IllegalStateException("预检与实际配方缺口不一致");}
                for(Map.Entry<Integer,Long> entry:actual.runs.entrySet()){
                    int id=entry.getKey();
                    WorkbenchSelection bench=rules.benches.get(id);
                    Batch batch=batch(job,actual,id,bench==null?entry.getValue():1);
                    if(batch==null){continue;}
                    RemoteScheduleBatch step=new RemoteScheduleBatch(job,batch,bench,stock,actual,budget.items);
                    if(!step.available(budget.items,budget.fluids)){continue;}
                    // 同一机器的批次保留到前批收齐后再启动。丢弃会漏执行已配置分支。
                    budget.ready.add(step);
                    if(budget.ready.size()>=16){break;}
                }
            }
            budget.reserve(job,checked);
            for(SerialRecipePlan.Missing need:checked.supplyMissing){
                budget=supply(job,checked,need,budget);
            }
            if(job.target!=null){
                long surplus=checked.surplus(job.target.output,job.target.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
                if(surplus>0){
                    Job parent=ancestors.get(ancestors.size()-2);
                    for(Map.Entry<SupplyLink,Job> entry:links.getOrDefault(parent.scope,Collections.emptyMap()).entrySet()){
                        if(entry.getValue()==job){budget.surplus.put(entry.getKey(),surplus);break;}
                    }
                }
            }
            if(!checked.runs.isEmpty()&&budget.ready.isEmpty()){throw new IllegalStateException("未找到可用实物安全启动的配方批次");}
            return budget;
        }finally{ancestors.remove(ancestors.size()-1);}
    }
    private Budget supply(Job job,Result result,SerialRecipePlan.Missing need,Budget budget){
        int index=-1;
        if(need.routeNodeId!=null){
            for(int i=0;i<job.route.nodes.size();i++){if(need.routeNodeId.equals(job.route.nodes.get(i).id)){index=i;break;}}
        }
        Map<String,Object> row=SupplyMaterial.preflightRow(job.plan,job.route,result,need,index);
        SerialRouteRun.Missing missing=SerialRouteRun.Missing.preflightDetails(need.identity,need.fluid,need.amount,need.required,
                index,Collections.singletonList(row));
        SupplyMaterial material=SupplyMaterial.missing(job.plan,job.route,missing,choices.getOrDefault(job.scope,Collections.emptyList())).get(0);
        Map<SupplyLink,Job> valid=links.getOrDefault(job.scope,Collections.emptyMap());
        Set<SupplyLink> tried=new HashSet<>();
        RuntimeException failure=null;
        for(;;){
            SupplyLink link=SupplyPriority.first(material,job.route.supplyLinks,valid.keySet(),tried);
            if(link==null){break;}
            tried.add(link);
            Budget branch=new Budget(budget);
            long required=material.outputs.get(link.output),extra=branch.surplus.getOrDefault(link,0L);
            if(extra>=required){branch.surplus.put(link,extra-required);return branch;}
            branch.surplus.remove(link);
            try{return inspect(valid.get(link),required-extra,branch);}
            catch(IllegalArgumentException|IllegalStateException ex){if(failure==null){failure=ex;}}
        }
        if(failure!=null){throw failure;}
        if(SupplyPriority.linked(material,job.route.supplyLinks)){throw new IllegalStateException("补料链接失效或循环依赖 · "+need.identity);}
        throw stock.shortage(need.identity,need.fluid,need.amount);
    }

    private static Batch batch(Job job,Result result,int id,long runs){
        long demand=result.outputDemand.getOrDefault(id,0L);
        Map<String,Map<String,Long>> assigned=new LinkedHashMap<>();
        for(SlotCandidateAllocator.Result allocation:result.slotInputAllocations.getOrDefault(id,Collections.emptyList())){
            allocation.runsBySlot.forEach((slot,uses)->uses.forEach((identity,count)->
                    assigned.computeIfAbsent(slot,k->new LinkedHashMap<>()).merge(identity,count,Math::addExact)));
        }
        Map<String,String> selected=new LinkedHashMap<>();
        for(SerialRecipeConfiguration.SlotCandidates slot:job.route.recipes.slotCandidates){
            if(slot.recipeNodeId!=id||!slot.input){continue;}
            Map<String,Long> uses=assigned.getOrDefault(slot.routeNodeId,Collections.emptyMap());
            for(SerialRecipeConfiguration.Candidate candidate:slot.candidates){
                long count=uses.getOrDefault(candidate.identity,0L);
                if(count<=0||candidate.fluid||!candidate.consumed){continue;}
                selected.put(slot.routeNodeId,candidate.identity);runs=Math.min(runs,count);break;
            }
            if(!selected.containsKey(slot.routeNodeId)){return null;}
        }
        return selected.isEmpty()?SerialRecipePlan.batch(job.plan,job.route,id,runs,demand,
                result.machineItemBudgets.getOrDefault(id,Collections.emptyMap()),result.machineFluidBudgets.getOrDefault(id,Collections.emptyMap()),
                result.inputFluidCredits,result.inputFluidIdentities):SerialRecipePlan.batchWithSlotInputs(job.plan,job.route,id,runs,demand,selected);
    }

    private final class Rules implements SerialRecipePlan.StockRules {
        final Map<Integer,WorkbenchSelection> benches=new LinkedHashMap<>();
        private final Job job;
        private final Budget budget;
        Rules(Job job,Budget budget){
            this.job=job;this.budget=budget;
            for(WorkbenchSelection selection:choices.getOrDefault(job.scope,Collections.emptyList())){benches.put(selection.nodeId,selection);}
        }
        @Override public Tank inputTank(SerialRoute.Node node){return budget.inputs.get(RemoteScheduleStock.fluidKey(node.fluid));}
        @Override public Map<String,Long> borrowedCatalysts(ExecutionPlan.Node recipe){
            if(recipe.catalysts.isEmpty()){return Collections.emptyMap();}
            Map<String,Long> borrowed=new LinkedHashMap<>(recipe.catalysts);
            for(Binding binding:job.route.catalystBindings){
                if(binding.recipeNodeId!=recipe.id){continue;}
                binding.catalystSlots.forEach((bound,at)->{
                    Stack actual=stock.at(at);
                    if(actual!=null&&actual.count>=recipe.catalysts.get(bound)&&binding.candidates(recipe,bound).contains(actual.item)){
                        borrowed.remove(bound);
                    }
                });
            }
            return borrowed;
        }
        @Override public String containedFluid(String item){
            Contents liquid=stock.contents.get(item);return liquid==null?null:liquid.identity;
        }
        @Override public int containedMb(String item){return stock.contents.get(item).amountMb;}
        @Override public List<Ingredient> ingredients(int id){
            WorkbenchSelection selection=benches.get(id);
            if(selection==null){return Collections.emptyList();}
            List<Ingredient> result=new ArrayList<>();
            for(int i=0;i<selection.grid.size();i++){
                String item=selection.grid.get(i);
                if(item!=null){result.add(new Ingredient(item,selection.candidates.get(i),selection.reuses(i,item)));}
            }
            return result;
        }
        @Override public List<Ingredient> selectTools(int id,List<Ingredient> cells,long runs,Map<String,Long> available){
            return benches.get(id).selectTools(cells,runs,available,stock.bag,benches.values());
        }
        @Override public boolean matches(int id,String required,String actual){
            WorkbenchSelection selection=benches.get(id);
            if(selection==null){return required.equals(actual);}
            for(int i=0;i<selection.grid.size();i++){
                if(required.equals(selection.grid.get(i))&&WorkbenchTransaction.matchesIngredient(selection.candidates.get(i),actual)){return true;}
            }
            return false;
        }
        @Override public boolean reusable(int id,String required,String actual){
            WorkbenchSelection selection=benches.get(id);
            if(selection==null){return false;}
            for(int i=0;i<selection.grid.size();i++){
                if(required.equals(selection.grid.get(i))&&selection.reuses(i,actual)){return true;}
            }
            return false;
        }
    }
}
