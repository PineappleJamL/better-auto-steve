package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRecipePlan.Batch;
import org.betterautosteve.task.SerialRecipePlan.Result;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SlotCandidateAllocator;
import org.betterautosteve.task.SupplyLink;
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

    private final class Budget {
        final ChainStock ledger;
        final Map<String,Long> claimedItems=new LinkedHashMap<>(),claimedFluids=new LinkedHashMap<>();
        final Map<String,Tank> inputs;
        final Map<SupplyLink,Long> surplus=new LinkedHashMap<>();
        final List<RemoteScheduleBatch> ready=new ArrayList<>();
        Budget(){
            ledger=new ChainStock();inputs=new LinkedHashMap<>(stock.inputs);
        }
        Budget(Budget source){
            ledger=source.ledger.copy();
            claimedItems.putAll(source.claimedItems);claimedFluids.putAll(source.claimedFluids);
            inputs=new LinkedHashMap<>(source.inputs);surplus.putAll(source.surplus);ready.addAll(source.ready);
        }
        ChainStock.View view(){
            ChainStock.View view=new ChainStock.View(ledger);
            physicalItems.forEach((id,count)->view.item(ledger,"item:"+id,id,count,stock.contents.get(id)));
            physicalTanks.forEach((id,count)->view.tank(ledger,"tank:"+id,id,count));
            return view;
        }
        void reserve(Job job,Result result,ChainStock.View view){
            view.commitSources(ledger,result);
            result.committedItems.forEach((id,n)->claim(id,false,n-view.reused(result,id,false)));
            result.committedFluids.forEach((id,n)->claim(id,true,n-view.reused(result,id,true)));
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
        void claim(String id,boolean fluid,long amount){
            if(amount>0){(fluid?claimedFluids:claimedItems).merge(id,amount,Math::addExact);}
        }
    }
    private Map<String,Long> physicalItems,physicalTanks,heldItems,heldFluids;
    private Map<Integer,Long> incidentalRunsLeft;
    List<RemoteScheduleBatch> batches(Job root,Map<Integer,Long> incidentalRunsLeft){
        this.incidentalRunsLeft=incidentalRunsLeft;
        physicalItems=stock.items();
        physicalTanks=stock.fluids(Collections.emptyMap(),false);
        Budget left=inspect(root,0,new Budget());
        heldItems=left.claimedItems;heldFluids=left.claimedFluids;
        return left.ready;
    }
    Map<String,Long> heldItems(){return heldItems;}
    private static void spent(Map<String,Long> held,String id,long count){
        held.computeIfPresent(id,(key,total)->total>count?total-count:null);
    }
    void confirm(RemoteOp op,RemoteOp.Result result){
        long moved=result.moved;
        if(op.kind==RemoteOp.Kind.FEED||op.kind==RemoteOp.Kind.INSTALL){
            spent(heldItems,op.identity,moved);
        }else if(op.kind==RemoteOp.Kind.CRAFT){
            if(result.grid.size()!=9){throw new IllegalStateException("未核实本次工作台选材");}
            for(String material:result.grid){if(material!=null){spent(heldItems,material,1);}}
        }else if(op.kind==RemoteOp.Kind.FLUID_FEED){spent(heldFluids,op.identity,moved);}
        // 取料只是改变位置。先按本次回执复核全链，不能跳过缺料分支继续下一个动作。
        Map<String,Long> actual=stock.items();
        stock.requireEnough(actual,heldItems,false);
        if(!heldFluids.isEmpty()){
            heldItems.forEach((id,count)->spent(actual,id,count));
            stock.requireEnough(stock.fluids(actual,false),heldFluids,true);
        }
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
            ChainStock.View view=budget.view();
            Rules rules=new Rules(job,budget,view);
            Map<String,Long> items=new LinkedHashMap<>(view.items),fluids=new LinkedHashMap<>(view.fluids);
            if(!job.route.catalystBindings.isEmpty()){
                Result inputs=SerialRecipePlan.preflightProjection(job.plan,job.route,items,fluids,rules,targets);
                rules.moldStock=CatalystPreflight.availableAfterInputs(inputs,items);
            }
            Result checked=CarrierAllocation.calculate(stock.contents,rules.drainable,fluids,view,
                    id->view.carrierCounts.getOrDefault(id,0L),()->view.preflight(job.plan,job.route,items,fluids,rules,targets));
            if(!checked.unverified.isEmpty()){throw new IllegalStateException(checked.unverified.values().iterator().next());}
            if(!checked.capacityIssues.isEmpty()){throw new IllegalStateException("配方 "+(checked.capacityIssues.get(0).recipeId+1)+" 的绑定容量不足");}
            if(checked.dependencyFailure!=null){throw new IllegalStateException(checked.dependencyFailure.getMessage());}
            int incidental=job.target==null?checked.incidentalBatches.stream()
                    .filter(id->incidentalRunsLeft.getOrDefault(id,1L)>0).findFirst().orElse(-1):-1;
            if(checked.missing.isEmpty()||incidental>=0){
                Result actual=SerialRecipePlan.calculate(job.plan,job.route,items,fluids,rules,targets);
                if(!actual.missing.isEmpty()&&!actual.incidentalBatches.contains(incidental)){
                    throw new IllegalStateException("预检与实际配方缺口不一致");
                }
                for(Map.Entry<Integer,Long> entry:actual.runs.entrySet()){
                    int id=entry.getKey();
                    if(incidental>=0&&id!=incidental){continue;}
                    WorkbenchSelection bench=rules.benches.get(id);
                    long runs=bench==null?entry.getValue():1;
                    if(incidental>=0){runs=Math.min(runs,incidentalRunsLeft.getOrDefault(id,runs));}
                    Batch batch=batch(job,actual,id,runs);
                    if(batch==null){continue;}
                    RemoteScheduleBatch step=new RemoteScheduleBatch(job,batch,bench,stock,actual,items,rules.molds.get(id));
                    if(!step.available(items,fluids)){continue;}
                    // 同一机器的批次保留到前批收齐后再启动。丢弃会漏执行已配置分支。
                    if(incidental>=0){
                        incidentalRunsLeft.put(id,incidentalRunsLeft.getOrDefault(id,entry.getValue())-batch.runs);
                        step.incidental(batch,actual.missing);
                    }
                    budget.ready.add(step);
                    if(budget.ready.size()>=16){break;}
                }
            }
            budget.reserve(job,checked,view);
            if(incidental>=0&&!budget.ready.isEmpty()){return budget;}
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
        SerialRouteRun.Missing missing=SupplyMaterial.preflightNeed(job.plan,job.route,result,need);
        SupplyMaterial material=SupplyMaterial.missing(job.plan,job.route,missing,choices.getOrDefault(job.scope,Collections.emptyList())).get(0);
        Map<SupplyLink,Job> valid=links.getOrDefault(job.scope,Collections.emptyMap());
        Set<SupplyLink> tried=new HashSet<>();
        RuntimeException failure=null;
        for(;;){
            SupplyLink link=SupplyPriority.first(material,job.route.supplyLinks,valid.keySet(),tried);
            if(link==null){break;}
            tried.add(link);
            Budget branch=new Budget(budget);
            long spare=SupplyMaterial.reservedAlternative(missing,link.output);
            long unavailable=spare==0?0:branch.view().reserve(branch.ledger,link.output,need.fluid,spare);
            branch.claim(link.output,need.fluid,spare-unavailable);
            long required=Math.addExact(material.outputs.get(link.output),unavailable);
            long extra=branch.surplus.getOrDefault(link,0L);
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

    private final class Rules extends WorkbenchStockRules {
        final Map<String,Long> drainable=new LinkedHashMap<>();
        Map<String,Long> moldStock;
        final Map<Integer,Map<String,String>> molds=new LinkedHashMap<>();
        private final Job job;
        private final Budget budget;
        private final ChainStock.View view;
        Rules(Job job,Budget budget,ChainStock.View view){
            super(new LinkedHashMap<>(),stock.bag);
            this.job=job;this.budget=budget;this.view=view;
            for(WorkbenchSelection selection:choices.getOrDefault(job.scope,Collections.emptyList())){benches.put(selection.nodeId,selection);}
        }
        @Override public Tank inputTank(SerialRoute.Node node){return budget.inputs.get(RemoteScheduleStock.fluidKey(node.fluid));}
        @Override public Map<String,Long> borrowedCatalysts(ExecutionPlan.Node recipe){
            if(recipe.catalysts.isEmpty()||moldStock==null){return Collections.emptyMap();}
            Map<String,Long> borrowed=new LinkedHashMap<>();
            Map<String,String> selected=new LinkedHashMap<>();
            molds.put(recipe.id,selected);
            for(Binding binding:job.route.catalystBindings){
                if(binding.recipeNodeId!=recipe.id){continue;}
                CatalystPreflight.Options options=new CatalystPreflight.Options();
                List<String> pending=new ArrayList<>();
                binding.catalystSlots.forEach((bound,at)->{
                    Stack actual=stock.at(at);
                    if(actual==null){throw new IllegalStateException("模具槽尚未核实");}
                    long count=recipe.catalysts.get(bound);
                    List<String> candidates=binding.candidates(recipe,bound);
                    if(actual.count>0){
                        if(actual.count<count||!candidates.contains(actual.item)){throw new IllegalStateException("模具槽已有不匹配的物品 "+actual.item);}
                        return;
                    }
                    options.add(recipe.id,at,candidates,null,count,binding.catalystSlots.size(),moldStock);
                    pending.add(bound);
                });
                if(pending.isEmpty()){continue;}
                SlotCandidateAllocator.Result allocation=options.allocate();
                for(int i=0;i<pending.size();i++){
                    String bound=pending.get(i);
                    long count=recipe.catalysts.get(bound);
                    Map<String,Long> matched=allocation.runsBySlot.get(options.slots.get(i).routeNodeId);
                    if(matched.isEmpty()){throw stock.shortage(bound,false,count);}
                    String identity=matched.keySet().iterator().next();
                    selected.put(bound,identity);
                    borrowed.merge(identity,count,Math::addExact);
                }
            }
            return borrowed;
        }
        @Override public String containedFluid(String item){
            Contents liquid=stock.contents.get(item);return liquid==null?null:liquid.identity;
        }
        @Override public long excludedMb(String item){
            Long free=drainable.get(item);
            return free==null?0:Math.multiplyExact(view.carrierCounts.getOrDefault(item,0L)-free,containedMb(item));
        }
        @Override public int containedMb(String item){return stock.contents.get(item).amountMb;}
    }
}
