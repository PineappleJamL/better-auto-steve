package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 服务端只记本轮已经取得的事实。只读视图不回流到库存、调度或动作许可。 */
final class TaskMonitor {
    static final class Row {
        final String identity;
        final boolean fluid;
        final long stock,planned,waiting,done,missing;
        Row(Count c){
            identity=c.identity;fluid=c.fluid;stock=c.stock;planned=c.planned;
            waiting=c.waiting;done=c.done;missing=c.missing;
        }
    }
    static final class Snapshot {
        final List<Row> rows;
        final int completed,total;
        final String target,machine;
        Snapshot(Snapshot prior,String target,String machine){
            rows=prior.rows;total=prior.total;completed=prior.completed;this.target=target;this.machine=machine;
        }
        Snapshot(Map<String,Count> counts,long completed,long remaining,String target,String machine){
            List<Row> values=new ArrayList<>();
            for(Count c:counts.values()){values.add(new Row(c));}
            rows=Collections.unmodifiableList(values);
            long all=plus(completed,remaining);
            this.total=all>Integer.MAX_VALUE?0:(int)all;
            this.completed=total==0?0:(int)completed;
            this.target=target;this.machine=machine;
        }
    }
    private static final class Count {
        final String identity;
        final boolean fluid;
        long stock=-1,planned,waiting,done,missing,observedAt;
        Count(String id,boolean liquid){identity=id;fluid=liquid;}
    }
    private final Map<String,Count> counts=new LinkedHashMap<>();
    private final Map<String,TaskMonitor> branches=new LinkedHashMap<>();
    private TaskMonitor root=this;
    private Snapshot cached;
    private long completed,remaining;
    private String target="",machine="";
    private String circuitResult="";
    private long displayUntil;
    // 到站动作可能在下一刻更新。最近一次已落盘的清空结果短暂保留，不延缓调度。
    void circuitCleared(Endpoint at){
        root.circuitResult="已清空编程电路 ("+at.x+", "+at.y+", "+at.z+")";
        root.displayUntil=System.nanoTime()+3_000_000_000L;
        root.cached=null;
    }
    private String visibleTarget(){
        return circuitResult.isEmpty()||target.equals(circuitResult)?target:target+" · "+circuitResult;
    }

    private static long plus(long a,long b){return a>Long.MAX_VALUE-b?Long.MAX_VALUE:a+b;}
    private static long quantity(long runs,long each){return each<=0?0:runs>Long.MAX_VALUE/each?Long.MAX_VALUE:runs*each;}
    private static Count row(Map<String,Count> values,String id,boolean fluid){
        return values.computeIfAbsent((fluid?"f:":"i:")+id,k->new Count(id,fluid));
    }
    private Count row(String id,boolean fluid){return row(counts,id,fluid);}
    private void changed(){cached=null;root.cached=null;}
    void goals(Map<String,Long> items,Map<String,Long> fluids){
        items.keySet().forEach(id->row(id,false));fluids.keySet().forEach(id->row(id,true));changed();
    }
    void observed(String id,boolean fluid,long amount){
        Count c=row(id,fluid);c.stock=amount;c.observedAt=System.nanoTime();changed();
    }
    void target(String action,Endpoint point,String handler){
        String value=point==null?action:action+" ("+point.x+", "+point.y+", "+point.z+")";
        if(!value.equals(root.target)||!handler.equals(root.machine)){
            root.target=value;root.machine=handler;
            if(root.cached!=null){root.cached=new Snapshot(root.cached,root.visibleTarget(),handler);}
        }
    }
    void project(ExecutionPlan plan,SerialRecipePlan.Result result,Map<String,Long> items,Map<String,Long> fluids){
        project(plan,result,items,fluids,true);
    }
    void project(ExecutionPlan plan,SerialRecipePlan.Result result,Map<String,Long> items,Map<String,Long> fluids,
            boolean completeStock){
        remaining=0;
        for(Count c:counts.values()){c.planned=0;c.waiting=0;c.missing=0;}
        result.committedItems.keySet().forEach(id->row(id,false));
        result.committedFluids.keySet().forEach(id->row(id,true));
        result.recipeItems.values().forEach(inputs->inputs.keySet().forEach(id->row(id,false)));
        Map<Integer,Long> scheduled=new LinkedHashMap<>(result.runs);
        for(Map<Integer,Long> segment:result.continuation){
            segment.forEach((id,n)->scheduled.merge(id,n,Math::addExact));
        }
        for(ExecutionPlan.Step step:plan.treeSteps){
            ExecutionPlan.Node recipe=step.node;
            long runs=scheduled.getOrDefault(recipe.id,0L);
            if(runs<=0){continue;}
            remaining=plus(remaining,runs);
            Count c=row(recipe.output,recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
            c.planned=plus(c.planned,result.outputDemand.getOrDefault(recipe.id,quantity(runs,recipe.outputPerRun)));
        }
        for(SerialRecipePlan.Missing need:result.missing){
            Count c=row(need.identity,need.fluid);c.missing=plus(c.missing,need.amount);
        }
        if(!completeStock){changed();return;}
        long now=System.nanoTime();
        for(Count c:counts.values()){
            c.stock=(c.fluid?fluids:items).getOrDefault(c.identity,0L);c.observedAt=now;
        }
        changed();
    }
    void covered(List<SupplyMaterial> needs,List<SupplyLink> links){
        for(SupplyMaterial need:needs){
            if(SupplyPriority.linked(need,links)){shortage(need.identity,need.fluid,0);}
        }
    }
    void shortage(String id,boolean fluid,long amount){
        Count c=row(id,fluid);c.missing=amount;changed();
    }
    void fed(SerialRecipePlan.Batch batch,ExecutionPlan.Node recipe){
        for(SerialRoute.Node node:batch.nodes){
            if(node.kind.collection()){
                for(SerialRoute.Resource resource:node.collection.resources){
                    if(!resource.fluid&&recipe!=null&&recipe.verifiedOutputAlternatives.size()>1
                            &&recipe.verifiedOutputAlternatives.contains(resource.identity)&&!recipe.output.equals(resource.identity)){continue;}
                    awaiting(resource.identity,resource.fluid,node.id.equals(batch.chanceCollectionId)?batch.guaranteedPrimaryItems:resource.amount);
                }
            }else if(node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind==SerialRoute.Kind.FLUID_OUTPUT){
                awaiting(node.identity,node.kind.fluid(),node.id.equals(batch.chanceCollectionId)?batch.guaranteedPrimaryItems:node.pickupThreshold());
            }
        }
        changed();
    }
    private void awaiting(String id,boolean fluid,long amount){
        Count c=row(id,fluid);
        c.waiting=plus(c.waiting,amount);c.planned=Math.max(0,c.planned-amount);
    }
    void collected(String id,boolean fluid,long amount){
        collected(id,fluid,amount,id);
    }
    void collected(String id,boolean fluid,long amount,String expected){
        Count c=row(expected,fluid),actual=row(id,fluid);
        actual.done=plus(actual.done,amount);
        c.planned=Math.max(0,c.planned-Math.max(0,amount-c.waiting));
        c.waiting=Math.max(0,c.waiting-amount);changed();
    }
    void batch(long runs){batch(runs,true);}
    void batch(long runs,boolean clearWaiting){
        completed=plus(completed,runs);remaining=Math.max(0,remaining-runs);
        if(clearWaiting){for(Count c:counts.values()){c.waiting=0;}}
        changed();
    }
    void satisfied(){
        for(TaskMonitor child:branches.values()){child.satisfied();}
        remaining=0;
        for(Count c:counts.values()){c.planned=0;c.waiting=0;c.missing=0;}
        changed();
    }
    /** 仅合入预检选中的路径。试过但被舍弃的候选不会产生库存、缺口或预计产量。 */
    void chain(Map<String,TaskMonitor> chosen,List<SupplyMaterial> shortages){
        branches.clear();
        for(Map.Entry<String,TaskMonitor> entry:chosen.entrySet()){
            if(!entry.getKey().isEmpty()){link(entry.getKey(),entry.getValue());}
        }
        for(Count c:counts.values()){c.missing=0;}
        for(TaskMonitor child:branches.values()){
            for(Count c:child.counts.values()){c.missing=0;}
        }
        for(SupplyMaterial need:shortages){shortage(need.identity,need.fluid,need.amount);}
        changed();
    }
    void link(String path,TaskMonitor child){
        TaskMonitor prior=branches.put(path,child);
        child.root=this;
        if(prior!=null&&child!=prior){
            child.completed=prior.completed;
            // 新候选必须独立核算，不沿用旧分支的库存、缺口或预计产量。
            for(Count old:prior.counts.values()){
                if(old.done>0){child.row(old.identity,old.fluid).done=old.done;}
            }
        }
        changed();
    }
    void abandon(String branch){
        // 只在尚未派发动作的备用链接回退路径调用。
        branches.keySet().removeIf(path->path.startsWith(branch));changed();
    }
    Snapshot snapshot(){
        if(!circuitResult.isEmpty()&&System.nanoTime()-displayUntil>=0){
            circuitResult="";
            if(cached!=null){cached=new Snapshot(cached,target,machine);}
        }
        if(cached!=null){return cached;}
        if(branches.isEmpty()){return cached=new Snapshot(counts,completed,remaining,visibleTarget(),machine);}
        Map<String,Count> merged=new LinkedHashMap<>();
        long finished=completed,left=remaining;
        merge(merged,counts);
        for(TaskMonitor child:branches.values()){
            finished=plus(finished,child.completed);left=plus(left,child.remaining);
            merge(merged,child.counts);
        }
        return cached=new Snapshot(merged,finished,left,visibleTarget(),machine);
    }
    private static void merge(Map<String,Count> merged,Map<String,Count> rows){
        for(Count source:rows.values()){
            Count c=row(merged,source.identity,source.fluid);
            // 库存取最后核实该材料的任务范围。跨树直接相加会重复计算共享仓和背包。
            if(source.stock>=0&&(c.stock<0||source.observedAt-c.observedAt>0)){
                c.stock=source.stock;c.observedAt=source.observedAt;
            }
            c.planned=plus(c.planned,source.planned);c.done=plus(c.done,source.done);
            c.waiting=plus(c.waiting,source.waiting);c.missing=plus(c.missing,source.missing);
        }
    }
}
