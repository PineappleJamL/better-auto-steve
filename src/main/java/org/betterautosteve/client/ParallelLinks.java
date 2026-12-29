package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun.Missing;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.WorkbenchTransaction;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/** 预检只决定可用的链接。缺量来自父树本轮实盘，物理机器和实际库存仍需在执行前核对。 */
final class ParallelLinks {
    private ParallelLinks(){}

    static final class Pick {
        final Job job;
        final String path;
        final SupplyLink link;
        final Missing need,goal;
        Pick(Job job,String path,SupplyLink link,Missing need,long amount){
            this.job=job;this.path=path;this.link=link;this.need=need;
            goal=link.output.equals(need.identity)?need:Missing.preflight(link.output,link.fluid,amount,amount);
        }
    }

    static Map<String,Job> jobs(ChainPreflight check,String rootScope){
        if(!check.ready()||check.job(rootScope)==null){return Collections.emptyMap();}
        Map<String,Job> result=new LinkedHashMap<>();
        result.put(rootScope,check.job(rootScope));
        for(SupplyLink link:check.decisions().values()){
            Job job=check.job(link.treeScope);
            if(job!=null){result.put(job.scope,job);}
        }
        return Collections.unmodifiableMap(result);
    }

    static Pick next(String parentScope,String parentPath,Missing current,Function<Missing,List<SupplyMaterial>> resolve,
            List<SupplyLink> selected,Map<String,SupplyLink> choices,Map<String,Job> jobs,
            Set<String> activeScopes,Set<String> startedPaths){
        return next(parentScope,parentPath,current,resolve,selected,choices,jobs,activeScopes,startedPaths,job->true);
    }

    static Pick next(String parentScope,String parentPath,Missing current,Function<Missing,List<SupplyMaterial>> resolve,
            List<SupplyLink> selected,Map<String,SupplyLink> choices,Map<String,Job> jobs,
            Set<String> activeScopes,Set<String> startedPaths,Predicate<Job> available){
        if(current==null||!current.preflight||current.reasonItems.size()<2||!activeScopes.contains(parentScope)
                ||!jobs.containsKey(parentScope)){return null;}
        Job owner=jobs.get(parentScope);
        SupplyLink parent=choices.get(parentPath);
        if(parentPath.isEmpty()?owner.target!=null:parent==null||!matches(owner,parent)){return null;}
        SupplyLink first=choices.get(parentPath+ChainPreflight.key(parentScope,current));
        if(first==null||!activeScopes.contains(first.treeScope)||!selected.contains(first)){return null;}
        Job running=jobs.get(first.treeScope);
        if(!matches(running,first)||first.treeScope.equals(parentScope)){return null;}
        // 逐层键带身份长度。只有整段前缀才是祖先，不能把其它分支误当作当前父链。
        Set<String> ancestors=new HashSet<>();
        choices.forEach((path,link)->{if(parentPath.startsWith(path)){ancestors.add(link.treeScope);}});
        if(ancestors.contains(first.treeScope)){return null;}
        Set<String> dispatched=new HashSet<>(),outputs=new HashSet<>();
        outputs.add(outputKey(first));
        for(String path:startedPaths){
            SupplyLink prior=choices.get(path);
            if(prior!=null){dispatched.add(prior.treeScope);outputs.add(outputKey(prior));}
        }
        Set<String> duplicate=new HashSet<>();
        Map<String,Missing> needs=new LinkedHashMap<>();
        for(Map<String,Object> row:current.reasonItems){
            if(!(row.get("identity") instanceof String)||!(row.get("amount") instanceof Long)
                    ||!(row.get("fluid") instanceof Boolean)||!(row.get("nodeIndex") instanceof Integer)){continue;}
            String id=(String)row.get("identity");
            long amount=(Long)row.get("amount");
            int index=(Integer)row.get("nodeIndex");
            boolean fluid=(Boolean)row.get("fluid");
            long required=row.get("required") instanceof Long?(Long)row.get("required"):amount;
            if(id.isEmpty()||amount<1||required<amount||index<0||index>=owner.route.nodes.size()
                    ||fluid==current.fluid&&id.equals(current.identity)){continue;}
            Missing need=Missing.preflightDetails(id,fluid,amount,required,index,Collections.singletonList(row));
            String path=parentPath+ChainPreflight.key(parentScope,need);
            if(needs.putIfAbsent(path,need)!=null){duplicate.add(path);}
        }
        for(Map.Entry<String,Missing> entry:needs.entrySet()){
            String path=entry.getKey();
            SupplyLink link=choices.get(path);
            if(link==null||duplicate.contains(path)||!selected.contains(link)||startedPaths.contains(path)
                    ||activeScopes.contains(link.treeScope)||dispatched.contains(link.treeScope)||outputs.contains(outputKey(link))){continue;}
            Missing need=entry.getValue();
            SerialRoute.Node slot=owner.route.nodes.get(need.nodeIndex);
            if(need.fluid!=slot.kind.fluid()||!(slot.kind.craft()||slot.kind.input()&&link.material.equals(slot.identity))
                    ||owner.route.recipes==null||owner.route.recipes.groupFor(slot.id)==null){continue;}
            Job job=jobs.get(link.treeScope);
            if(!matches(job,link)||!separate(job,ancestors,activeScopes,jobs)){continue;}
            List<SupplyMaterial> rows=resolve.apply(need);
            if(rows.size()!=1){continue;}
            SupplyMaterial row=rows.get(0);
            if(row.configured||row.fluid!=need.fluid||row.amount!=need.amount
                    ||!link.equals(SupplyLinkSearch.link(row,job.target,job.scope))){continue;}
            long amount=row.outputs.get(link.output);
            // 只探查通过路径、授权和缺量核验的分支。当前机器不可用时，继续找其它已选来源。
            if(amount>0&&available.test(job)){return new Pick(job,path,link,need,amount);}
        }
        return null;
    }

    private static String outputKey(SupplyLink link){return (link.fluid?"f:":"i:")+link.output;}

    private static boolean matches(Job job,SupplyLink link){
        return job!=null&&job.target!=null&&job.scope.equals(link.treeScope)&&job.target.recipeKey.equals(link.recipeKey)
                &&job.target.output.equals(link.output)&&link.fluid==(job.target.outputKind==ExecutionPlan.OutputKind.FLUID_MB)
                &&SupplyLinkSearch.roots(job.plan).contains(job.target)&&SupplyLink.configured(job.route,job.target.id);
    }

    private static boolean separate(Job candidate,Set<String> ancestors,Set<String> active,Map<String,Job> jobs){
        Materials left=new Materials();left.add(candidate);
        for(String scope:active){
            Job job=jobs.get(scope);
            if(job==null||candidate.identity().equals(job.identity())){return false;}
            if(job.target==null||ancestors.contains(scope)){continue;}
            // 跨树没有共同冻结的分批投入预算，连普通原料也必须完全分离。
            if(job.route.recipes==null){return false;}
            Materials right=new Materials();right.add(job);
            if(!left.separate(right)){return false;}
        }
        return true;
    }

    /** 仅同一份已分配的执行计划可共享普通原料。依赖顺序和物理互斥仍由调度器核对。 */
    static boolean independent(ExecutionPlan.Node a,ExecutionPlan.Node b){
        if(a==null||b==null||a.id==b.id||a.dependencies.contains(b.id)||b.dependencies.contains(a.id)){return false;}
        Materials left=new Materials(),right=new Materials();
        left.add(a);right.add(b);
        return left.independent(right);
    }

    static boolean independent(Job candidate,Materials running){
        if(candidate==null||candidate.route.recipes==null){return false;}
        Materials left=new Materials();
        left.add(candidate);
        return left.separate(running);
    }

    static final class Materials {
        Materials(){}
        Materials(List<ExecutionPlan.Node> nodes){nodes.forEach(this::add);}
        void add(SerialRouteWorldPort port,int recipe){
            if(recipe<0){
                for(ExecutionPlan.Step step:port.batchPlan().treeSteps){add(step.node);}
                port.workbenchSelections().forEach(this::addWorkbench);
            }else{
                add(SerialRecipeConfiguration.recipe(port.batchPlan(),recipe));
                WorkbenchSelection bench=port.workbenchSelection(recipe);
                if(bench!=null){addWorkbench(bench);}
            }
            addConfiguration(port.batchRoute().recipes,recipe);
        }
        final Set<String> inputs=new HashSet<>(),exclusive=new HashSet<>();
        // 只在对方的工作台格允许同类工具时匹配。两个固定 NBT 的不同工具仍可独立使用。
        private final Set<String> toolTypes=new HashSet<>();
        boolean complete=true;
        void include(Materials other){
            complete&=other.complete;
            inputs.addAll(other.inputs);exclusive.addAll(other.exclusive);
            toolTypes.addAll(other.toolTypes);
        }
        boolean separate(Materials other){
            return independent(other)&&Collections.disjoint(inputs,other.inputs);
        }
        boolean independent(Materials other){
            return complete&&other.complete&&Collections.disjoint(exclusive,other.exclusive)&&Collections.disjoint(inputs,other.exclusive)
                    &&Collections.disjoint(exclusive,other.inputs)&&Collections.disjoint(exclusive,other.toolTypes)
                    &&Collections.disjoint(toolTypes,other.exclusive);
        }
        void add(Job job){
            for(ExecutionPlan.Step step:job.plan.treeSteps){add(step.node);}
            addConfiguration(job.route.recipes,-1);
            if(job.source!=null){job.source.selections.workbenches.forEach(this::addWorkbench);}
        }
        private void addWorkbench(WorkbenchSelection bench){
            for(int cell=0;cell<bench.candidates.size();cell++){
                for(String item:bench.candidates.get(cell)){
                    boolean tool=item.startsWith("gt-tool|")||bench.reuses(cell,item);
                    add(tool?exclusive:inputs,false,item);
                }
            }
        }
        private void addConfiguration(SerialRecipeConfiguration config,int recipe){
            if(config==null){complete=false;return;}
            for(SerialRecipeConfiguration.Group group:config.groups){
                if(recipe>=0&&group.recipeNodeId!=recipe){continue;}
                addAll(exclusive,false,group.itemOutputs.keySet());addAll(exclusive,true,group.fluidOutputs.keySet());
            }
            for(SerialRecipeConfiguration.SlotCandidates slot:config.slotCandidates){
                if(recipe>=0&&slot.recipeNodeId!=recipe){continue;}
                for(SerialRecipeConfiguration.Candidate option:slot.candidates){
                    add(slot.input&&option.consumed?inputs:exclusive,slot.fluid,option.identity);
                }
            }
        }
        void add(ExecutionPlan.Node node){
            if(node.multipleOutputs&&node.outputItemsPerRun.size()+node.outputFluidsMbPerRun.size()<2){complete=false;}
            addAll(inputs,false,node.inputsPerRun.keySet());addAll(inputs,true,node.fluidInputsMbPerRun.keySet());
            node.verifiedItemAlternatives.values().forEach(items->addAll(inputs,false,items));
            node.verifiedFluidAlternatives.values().forEach(fluids->addAll(inputs,true,fluids));
            addAll(exclusive,false,node.catalysts.keySet());
            node.verifiedCatalystAlternatives.values().forEach(items->addAll(exclusive,false,items));
            addAll(exclusive,false,node.returnsPerRun.keySet());
            addAll(exclusive,false,node.outputItemsPerRun.keySet());addAll(exclusive,true,node.outputFluidsMbPerRun.keySet());
            addAll(exclusive,false,node.optionalItemsPerRun.keySet());
            boolean fluid=node.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
            add(exclusive,fluid,node.output);addAll(exclusive,fluid,node.verifiedOutputAlternatives);
        }
        private void addAll(Set<String> set,boolean fluid,Iterable<String> ids){
            for(String id:ids){add(set,fluid,id);}
        }
        private void add(Set<String> set,boolean fluid,String id){
            if(!set.add((fluid?"f:":"i:")+id)||fluid){return;}
            String tool=WorkbenchTransaction.toolCandidateKey(id);
            if(tool!=null){toolTypes.add("i:"+tool);}
        }
    }
}
