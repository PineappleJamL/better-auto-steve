package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.ChainPreflight.Need;
import org.betterautosteve.client.ChainPreflight.Scan;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRecipePlan.Result;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SlotCandidateAllocator;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只使用本轮联机回执。报告和执行共享同一套分支余额、载体、候选和模具分配规则。 */
final class RemoteReportStock {
    private final RemoteScheduleStock stock;
    private final Map<String,List<WorkbenchSelection>> choices;
    private final Map<String,Long> physicalItems,physicalTanks;
    RemoteReportStock(RemoteScheduleStock stock,Map<String,List<WorkbenchSelection>> choices){
        this.stock=stock;this.choices=choices;
        physicalItems=stock.items();
        physicalTanks=stock.storedFluids();
    }
    // 整链搜索可能跨多个 tick。复用单人的材料、载体和空间变化判定，避免用旧背包授权首个动作。
    boolean matchesBag(List<Job> jobs,RemoteOp.Result fresh){
        ChainStock ledger=new ChainStock();
        for(Job job:jobs){ledger.includeMaterials(job.plan,choices.getOrDefault(job.scope,Collections.emptyList()));}
        ledger.verifyBag(stock.bag,stock.contents);
        try{ledger.verifyBag(fresh.bag,fresh.contents);}
        catch(ChainStock.BagChanged changed){return false;}
        stock.bag=fresh.bag;
        return true;
    }
    private ChainStock.View view(Job job,ChainStock ledger){
        ChainStock.View view=new ChainStock.View(ledger);
        physicalItems.forEach((id,count)->view.item(ledger,"item:"+id,id,count,stock.contents.get(id)));
        physicalTanks.forEach((id,count)->view.tank(ledger,"tank:"+id,id,count));
        stock.displaced.view(job,ledger,view);
        return view;
    }
    long reserve(Job job,ChainStock ledger,SerialRouteRun.Missing need,String output){
        long spare=SupplyMaterial.reservedAlternative(need,output);
        return spare==0?0:view(job,ledger).reserve(ledger,output,need.fluid,spare);
    }
    Scan poll(Job job,ChainStock ledger,long demand){
        Rules rules=new Rules(job,ledger,demand);
        List<WorkbenchSelection> benches=choices.getOrDefault(job.scope,Collections.emptyList());
        Scan scan=Scan.read(job,rules.checked,benches,null);
        for(SupplyMaterial row:rules.missingMolds.values()){
            scan.needs.add(new Need(SerialRouteRun.Missing.preflight(row.identity,false,row.amount,row.required),row));
        }
        StorageUnavailable.Impact impact=stock.impact(job);
        int before=scan.problems.size();
        scan.needs.removeIf(need->{
            SupplyMaterial row=need.row;
            if(!impact.affects(job.plan,benches,row.identity,row.fluid)
                    &&row.outputs.keySet().stream().noneMatch(id->impact.affects(job.plan,benches,id,row.fluid))){return false;}
            scan.problems.add(job.problem(row.recipeId,String.join("、",impact.problems),true,Collections.emptyList()));
            return true;
        });
        if(job.target==null&&scan.problems.size()==before&&!impact.problems.isEmpty()){
            // 明确拒绝始终阻止写入，但不吞掉与故障端口无关的确定缺口。
            for(String reason:impact.problems){scan.problems.add(job.problem(-1,reason,true,Collections.emptyList()));}
        }
        rules.view.commit(ledger,rules.checked);
        return scan;
    }

    final class Rules extends WorkbenchStockRules {
        private final Map<String,Long> drainable=new LinkedHashMap<>();
        private Map<String,Long> moldStock;
        final Map<Integer,Map<String,String>> molds=new LinkedHashMap<>();
        private final Job job;
        private final ChainStock ledger;
        final ChainStock.View view;
        final Map<String,Long> items,fluids;
        final Map<Integer,Long> targets=new LinkedHashMap<>();
        final Map<String,SupplyMaterial> missingMolds=new LinkedHashMap<>();
        final Result checked;
        Rules(Job job,ChainStock ledger,long demand){
            super(new LinkedHashMap<>(),stock.bag);
            this.job=job;this.ledger=ledger;this.view=view(job,ledger);
            for(WorkbenchSelection selection:choices.getOrDefault(job.scope,Collections.emptyList())){benches.put(selection.nodeId,selection);}
            if(job.target!=null){
                for(int id:job.plan.treeRoots){targets.put(id,id==job.target.id?demand:0L);}
                if(!targets.containsKey(job.target.id)){throw new IllegalStateException("补料目标已不属于该书签根节点");}
            }
            items=new LinkedHashMap<>(view.items);fluids=new LinkedHashMap<>(view.fluids);
            if(!job.route.catalystBindings.isEmpty()){
                Result inputs=SerialRecipePlan.preflightProjection(job.plan,job.route,items,fluids,this,targets);
                moldStock=CatalystPreflight.availableAfterInputs(inputs,items);
            }
            checked=CarrierAllocation.calculate(stock.contents,drainable,fluids,view,
                    id->view.carrierCounts.getOrDefault(id,0L),()->view.preflight(job.plan,job.route,items,fluids,this,targets));
        }
        @Override public Tank inputTank(SerialRoute.Node node){
            Tank tank=stock.inputs.get(RemoteScheduleStock.fluidKey(node.fluid));
            if(tank==null||tank.amountMb==0){return tank;}
            boolean separate=stock.displaced.separate(node.fluid);
            view.inputTank(node.id,node.fluid,tank.identity,tank.amountMb,separate);
            if(!stock.reservedInput(node.fluid,tank.identity)){return null;}
            long free=ledger.availableTank(ChainStock.inputKey(node.fluid,tank.identity,separate),tank.amountMb);
            return free==0?null:tank.available((int)free);
        }
        @Override public Map<String,Long> borrowedCatalysts(ExecutionPlan.Node recipe){
            if(recipe.catalysts.isEmpty()||moldStock==null){return Collections.emptyMap();}
            Map<String,Long> borrowed=new LinkedHashMap<>();
            Map<String,String> selected=new LinkedHashMap<>();
            molds.put(recipe.id,selected);
            for(Binding binding:job.route.catalystBindings){
                if(binding.recipeNodeId!=recipe.id){continue;}
                CatalystPreflight.Options options=new CatalystPreflight.Options();
                Map<String,Long> needs=new LinkedHashMap<>();
                binding.catalystSlots.forEach((bound,at)->{
                    Stack actual=stock.at(at);
                    if(actual==null){throw new IllegalStateException("模具槽尚未核实");}
                    long count=recipe.catalysts.get(bound);
                    List<String> candidates=binding.candidates(recipe,bound);
                    boolean installed=actual.count>0&&candidates.contains(actual.item);
                    if(actual.count>0&&!installed){stock.moldReturn(at,actual.item);}
                    long need=count-(installed?actual.count:0);
                    if(need<=0){return;}
                    needs.put(bound,need);
                    options.add(recipe.id,at,candidates,installed?actual.item:null,need,binding.catalystSlots.size(),moldStock);
                });
                if(needs.isEmpty()){continue;}
                SlotCandidateAllocator.Result allocation=options.allocate();
                int slot=0;
                for(Map.Entry<String,Long> need:needs.entrySet()){
                    String bound=need.getKey();
                    long required=recipe.catalysts.get(bound);
                    long count=need.getValue();
                    Map<String,Long> matched=allocation.runsBySlot.get(options.slots.get(slot++).routeNodeId);
                    if(matched.isEmpty()){
                        long partial=Math.min(count,moldStock.getOrDefault(bound,0L)-allocation.reservedItems.getOrDefault("i:"+bound,0L));
                        if(partial>0){borrowed.merge(bound,partial,Math::addExact);}
                        missingMolds.put(recipe.id+":"+bound,new SupplyMaterial(bound,false,recipe.id,count-partial,
                                Collections.emptyMap(),true,required,true));
                        continue;
                    }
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
