package org.betterautosteve.client;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipePlan;

/** 联机只将本轮核实的计划和实际回执交给单人监控，不参与投料和库存决策。 */
final class RemoteTaskMonitor {
    private final TaskMonitor monitor=new TaskMonitor();
    private final ExecutionPlan root;

    RemoteTaskMonitor(ExecutionPlan root){
        this.root=root;
        Map<String,Long> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>();
        for(ExecutionPlan.Step step:root.treeSteps){
            ExecutionPlan.Node node=step.node;
            if(root.treeRoots.contains(node.id)&&node.target>0){
                (node.outputKind==ExecutionPlan.OutputKind.FLUID_MB?fluids:items).put(node.output,node.target);
            }
        }
        monitor.goals(items,fluids);
    }
    TaskMonitor.Snapshot snapshot(){return monitor.snapshot();}
    void status(String text,String machine){monitor.target(text,null,machine);}
    void shortage(String id,boolean fluid,long amount){monitor.shortage(id,fluid,amount);}
    void report(ChainReport report){
        monitor.chain(Collections.emptyMap(),report.totals);
        for(SupplyMaterial need:report.totals){
            monitor.observed(need.identity,need.fluid,Math.max(0,need.required-need.amount));
        }
    }
    void planned(Iterable<RemoteScheduleBatch> ready,RemoteScheduleStock stock){
        monitor.satisfied();
        Map<String,Long> items=stock.items(),fluids=stock.fluids(items,false);
        Map<SerialRecipePlan.Result,TaskMonitor> selected=new IdentityHashMap<>();
        for(RemoteScheduleBatch batch:ready){
            TaskMonitor branch=selected.get(batch.actual);
            if(branch==null){
                // 同一份试算可派出多个批次。仅汇总一次，未选中的候选没有批次也不计入。
                branch=batch.plan==root?monitor:new TaskMonitor();
                if(branch!=monitor){monitor.link(Integer.toString(selected.size()),branch);}
                branch.project(batch.plan,batch.actual,items,fluids,stock.unavailable(true).isEmpty());
                selected.put(batch.actual,branch);
            }
            batch.monitor=branch;
        }
    }
    void satisfied(RemoteScheduleStock stock){
        monitor.satisfied();
        Map<String,Long> items=stock.items(),fluids=stock.fluids(items,false);
        for(TaskMonitor.Row row:monitor.snapshot().rows){
            Long count=(row.fluid?fluids:items).get(row.identity);
            if(count!=null||stock.visits.isEmpty()&&stock.unavailable(row.fluid).isEmpty()){
                monitor.observed(row.identity,row.fluid,count==null?0:count);
            }
        }
    }
}
