package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.RecipeCapacityIssue;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRecipePlan.Batch;
import org.betterautosteve.task.SerialRecipePlan.Result;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SupplyLink;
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
    private final Map<String,List<SupplyLink>> selections;
    private final List<Job> ancestors=new ArrayList<>();
    private int branches;
    private RemoteFailure failure;
    RemoteFailure failure(){return failure;}
    private void locate(Job job,int recipeId,String nodeId,String action){
        if(failure==null){failure=new RemoteFailure(job,recipeId,nodeId,"核算配方与本轮库存",action,null);}
    }
    RemoteSchedulePlan(RemoteScheduleStock stock,Map<String,Map<SupplyLink,Job>> links,Map<String,List<WorkbenchSelection>> choices,
            Map<String,List<SupplyLink>> selections){
        this.stock=stock;this.links=links;this.choices=choices;this.selections=selections;
    }

    private final class Budget {
        final ChainStock ledger;
        final Map<String,Long> claimedItems=new LinkedHashMap<>(),claimedFluids=new LinkedHashMap<>();
        final Map<SupplyLink,Long> surplus=new LinkedHashMap<>();
        final List<RemoteScheduleBatch> ready=new ArrayList<>();
        Budget(){
            ledger=new ChainStock();
        }
        Budget(Budget source){
            ledger=source.ledger.copy();
            claimedItems.putAll(source.claimedItems);claimedFluids.putAll(source.claimedFluids);
            surplus.putAll(source.surplus);ready.addAll(source.ready);
        }
        void reserve(Result result,ChainStock.View view){
            view.commit(ledger,result);
            result.committedItems.forEach((id,n)->claim(id,false,n-view.reused(result,id,false)));
            result.committedFluids.forEach((id,n)->claim(id,true,n-view.reused(result,id,true)));
        }
        void claim(String id,boolean fluid,long amount){
            if(amount>0){(fluid?claimedFluids:claimedItems).merge(id,amount,Math::addExact);}
        }
    }
    private RemoteReportStock snapshot;
    private Map<String,Long> heldItems,heldFluids;
    private Map<Integer,Long> incidentalRunsLeft;
    List<RemoteScheduleBatch> batches(Job root,Map<Integer,Long> incidentalRunsLeft){
        this.incidentalRunsLeft=incidentalRunsLeft;
        failure=null;
        snapshot=new RemoteReportStock(stock,choices);
        Budget left=inspect(root,0,new Budget());
        // 先完成所有树的预留，再剔除会抽走其它批次实物的候选。已投批次收齐后重新规划。
        boolean postponed=left.ready.removeIf(step->step.machine.waitsForInput(left.ledger.carried,stock));
        if(postponed&&left.ready.isEmpty()){
            throw new IllegalStateException("输入罐异液已被其它配方预留，不能抽出");
        }
        if(left.ready.size()>16){left.ready.subList(16,left.ready.size()).clear();}
        // 输出清理也必须看到本树和后续补料树的完整占用，不能复用构造候选时的半份账。
        for(RemoteScheduleBatch step:left.ready){step.reserveOutputs(left.ledger);}
        heldItems=left.claimedItems;heldFluids=left.claimedFluids;
        return left.ready;
    }
    Map<String,Long> heldItems(){return heldItems;}
    Map<String,Long> heldFluids(){return heldFluids;}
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
        stock.requireEnough(heldItems,heldFluids);
    }
    private Budget inspect(Job job,long demand,Budget budget){
        if(++branches>128||ancestors.size()>16){throw new IllegalStateException("联机补料核算达到本轮上限");}
        for(Job prior:ancestors){
            if(prior.scope.equals(job.scope)||prior.identity().equals(job.identity())){throw new IllegalStateException("联机补料任务循环依赖");}
        }
        ancestors.add(job);
        try{
            RemoteReportStock.Rules rules=snapshot.new Rules(job,budget.ledger,demand);
            Result checked=rules.checked;
            Map<String,Long> items=rules.items,fluids=rules.fluids;
            if(!rules.missingMolds.isEmpty()){
                SupplyMaterial need=rules.missingMolds.values().iterator().next();
                locate(job,need.recipeId,null,"核对催化剂");
                throw stock.shortage(need.identity,false,need.amount);
            }
            if(!checked.unverified.isEmpty()){
                Map.Entry<Integer,String> problem=checked.unverified.entrySet().iterator().next();
                locate(job,problem.getKey(),null,"核对配方来源");
                throw new IllegalStateException(problem.getValue());
            }
            if(!checked.capacityIssues.isEmpty()){
                RecipeCapacityIssue issue=checked.capacityIssues.get(0);
                locate(job,issue.recipeId,issue.nodeId,"核对绑定容量");
                throw new IllegalStateException("配方 "+(issue.recipeId+1)+" 的绑定容量不足");
            }
            if(checked.dependencyFailure!=null){
                locate(job,checked.dependencyFailure.recipeId,null,"核对配方顺序");
                throw new IllegalStateException(checked.dependencyFailure.getMessage());
            }
            int incidental=job.target==null?checked.incidentalBatches.stream()
                    .filter(id->incidentalRunsLeft.getOrDefault(id,1L)>0).findFirst().orElse(-1):-1;
            if(checked.missing.isEmpty()||incidental>=0){
                Result actual=SerialRecipePlan.calculate(job.plan,job.route,items,fluids,rules,rules.targets);
                if(!actual.missing.isEmpty()&&!actual.incidentalBatches.contains(incidental)){
                    throw new IllegalStateException("预检与实际配方缺口不一致");
                }
                Map<Integer,Long> ordered=new LinkedHashMap<>(actual.runs);
                InputTankRules.order(job.plan,job.route,ordered,actual.slotInputDependencies,actual.inputFluidCredits);
                for(Map.Entry<Integer,Long> entry:ordered.entrySet()){
                    int id=entry.getKey();
                    if(incidental>=0&&id!=incidental){continue;}
                    WorkbenchSelection bench=rules.benches.get(id);
                    long runs=bench==null?entry.getValue():1;
                    if(incidental>=0){runs=Math.min(runs,incidentalRunsLeft.getOrDefault(id,runs));}
                    // 先等上游实收，不能把同身份但留给其它槽位的库存提前用在依赖方。
                    if(actual.slotInputDependencies.stream().anyMatch(edge->edge.recipeNodeId==id
                            &&ordered.containsKey(edge.producerNodeId))){continue;}
                    Batch batch;
                    RemoteScheduleBatch step;
                    try{
                        batch=batch(job,actual,id,runs,bench!=null);
                        if(batch==null){continue;}
                        step=new RemoteScheduleBatch(job,batch,bench,stock,actual,items,rules.molds.get(id));
                        if(!step.available(items,fluids)){continue;}
                        step.authorizeInputs(job,budget.ledger);
                    }catch(RuntimeException problem){locate(job,id,null,"准备配方批次");throw problem;}
                    // 同一机器的批次保留到前批收齐后再启动。丢弃会漏执行已配置分支。
                    if(incidental>=0){
                        incidentalRunsLeft.put(id,incidentalRunsLeft.getOrDefault(id,entry.getValue())-batch.runs);
                        step.incidental(batch,actual.missing);
                    }
                    budget.ready.add(step);
                    // 前 16 个候选可能全部需要切罐，至少保留一个无需清罐的可执行分支。
                    if(budget.ready.size()>=16&&!step.machine.hasDisplacedInput()){break;}
                }
            }
            budget.reserve(checked,rules.view);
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
        }catch(SerialRecipePlan.DependencyFailure problem){
            locate(job,problem.recipeId,null,"核对配方顺序");throw problem;
        }catch(SerialRecipePlan.BindingFailure problem){
            locate(job,problem.recipeNodeId,null,"核对配方绑定");throw problem;
        }catch(RuntimeException problem){
            locate(job,-1,null,"核对本树库存");throw problem;
        }finally{ancestors.remove(ancestors.size()-1);}
    }
    private Budget supply(Job job,Result result,SerialRecipePlan.Missing need,Budget budget){
        SerialRouteRun.Missing missing=SupplyMaterial.preflightNeed(job.plan,job.route,result,need);
        SupplyMaterial material=SupplyMaterial.missing(job.plan,job.route,missing,choices.getOrDefault(job.scope,Collections.emptyList())).get(0);
        Map<SupplyLink,Job> valid=links.getOrDefault(job.scope,Collections.emptyMap());
        List<SupplyLink> selected=selections.getOrDefault(job.scope,job.route.supplyLinks);
        Set<SupplyLink> tried=new HashSet<>();
        RuntimeException firstFailure=null;
        RemoteFailure firstLocation=null;
        for(;;){
            SupplyLink link=SupplyPriority.first(material,selected,valid.keySet(),tried);
            if(link==null){break;}
            tried.add(link);
            Budget branch=new Budget(budget);
            long spare=SupplyMaterial.reservedAlternative(missing,link.output);
            long unavailable=snapshot.reserve(job,branch.ledger,missing,link.output);
            branch.claim(link.output,need.fluid,spare-unavailable);
            long required=Math.addExact(material.outputs.get(link.output),unavailable);
            long extra=branch.surplus.getOrDefault(link,0L);
            if(extra>=required){branch.surplus.put(link,extra-required);return branch;}
            branch.surplus.remove(link);
            try{return inspect(valid.get(link),required-extra,branch);}
            catch(IllegalArgumentException|IllegalStateException ex){
                if(firstFailure==null){firstFailure=ex;firstLocation=failure;}
                failure=null;
            }
        }
        if(firstFailure!=null){failure=firstLocation;throw firstFailure;}
        String step=missing.nodeIndex<0?null:job.route.nodes.get(missing.nodeIndex).id;
        org.betterautosteve.task.SerialRecipeConfiguration.Group owner=step==null||job.route.recipes==null
                ?null:job.route.recipes.groupFor(step);
        locate(job,owner==null?material.recipeId:owner.recipeNodeId,step,"核对材料与补料链接");
        if(SupplyPriority.linked(material,selected)){throw new IllegalStateException("补料链接失效或循环依赖 · "+need.identity);}
        throw stock.shortage(need.identity,need.fluid,need.amount);
    }

    private static Batch batch(Job job,Result result,int id,long runs,boolean bench){
        long demand=result.outputDemand.getOrDefault(id,0L);
        FrozenSlotInputBatch frozen=FrozenSlotInputBatch.freeze(job.plan,job.route,id,result.runs.get(id),bench,
                result.slotInputAllocations.get(id),result.slotInputDependencies,Collections.emptyMap());
        if(frozen!=null){
            return SerialRecipePlan.batchWithSlotInputs(job.plan,job.route,id,Math.min(runs,frozen.runs),demand,frozen.identities);
        }
        if(result.slotInputAllocations.containsKey(id)){return null;}
        return SerialRecipePlan.batch(job.plan,job.route,id,runs,demand,
                result.machineItemBudgets.getOrDefault(id,Collections.emptyMap()),result.machineFluidBudgets.getOrDefault(id,Collections.emptyMap()),
                result.inputFluidCredits,result.inputFluidIdentities);
    }
}
