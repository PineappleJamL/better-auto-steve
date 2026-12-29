package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SupplyLink;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 按本轮已核实的任务范围建立材料用途目录。只补查候选来源，不重做库存分配。 */
final class ChainUsageIndex {
    private final Map<String,Job> jobs=new LinkedHashMap<>();
    private final Map<String,Map<String,Job>> candidates=new HashMap<>();
    private final Map<String,Job> dependencies=new LinkedHashMap<>();
    private final Set<String> unchecked=new HashSet<>();
    private final Map<SupplyLink,Set<String>> unresolved=new LinkedHashMap<>();
    private ArrayDeque<Job> frontier;
    private List<SupplyMaterial> dependencyQuery;
    private int depth;
    private final Map<String,List<SupplyMaterial>> rows=new LinkedHashMap<>();
    private final Map<String,List<SupplyMaterial>> inputs=new HashMap<>();
    private final Map<String,List<ExecutionPlan.Node>> targets=new HashMap<>();
    private final Map<String,SupplyMaterial> extra=new LinkedHashMap<>();
    private final Set<String> wanted=new HashSet<>();
    private final List<ChainReport.Group> groups=new ArrayList<>();
    private final Map<String,List<SupplyLink>> selections;
    private final List<WorkbenchSelection> benches;
    private final Job root;
    private ArrayDeque<Job> pending;
    private List<SupplyMaterial> query;

    ChainUsageIndex(Job root,Map<String,List<SupplyLink>> selections,List<WorkbenchSelection> benches){
        this.root=root;this.selections=selections;this.benches=benches;
    }
    void include(Map<String,Job> visited){jobs.putAll(visited);}
    Job job(String scope){return jobs.get(scope);}

    // 任务候选已核过原配方、目标、玩家和存档。不同任务的投入身份与替代量仍由各自材料行决定。
    void remember(List<SupplyMaterial> request,Map<SupplyLink,Job> found){
        for(SupplyMaterial row:request){
            if(!row.configured){
                for(String output:row.outputs.keySet()){candidates.put(SupplyPriority.key(row.fluid,output),new LinkedHashMap<>());}
            }
        }
        found.forEach((link,job)->{
            Map<String,Job> options=candidates.get(SupplyPriority.key(link.fluid,link.output));
            if(options!=null){options.put(job.scope,job);}
        });
    }

    private void begin(ChainReport report,ChainPreflight check){
        for(ChainReport.Group group:report.groups){
            if(group.alternative){continue;}
            Job verified=check.job(group.scope);
            if(verified!=null){jobs.put(verified.scope,verified);}
            List<SupplyMaterial> actual=rows.computeIfAbsent(group.scope,k->new ArrayList<>());
            for(SupplyMaterial row:group.materials){
                if(row.catalyst){continue;}
                actual.add(row);wanted.add(ChainReport.key(row));
            }
        }
        pending=new ArrayDeque<>(jobs.values());
    }
    private List<SupplyMaterial> inputs(Job job){
        return inputs.computeIfAbsent(job.scope,k->{
            List<WorkbenchSelection> tables=job==root?benches:
                    job.source==null?Collections.emptyList():job.source.selections.workbenches;
            List<SupplyMaterial> uses=new ArrayList<>();
            // 同树其他消费位置可能没有缺口。逐配方取候选，不能先把不同消费位置的许可取并集。
            for(ExecutionPlan.Step step:job.plan.treeSteps){
                uses.addAll(SupplyMaterial.forConsumer(job.plan,job.route,step.node,tables));
            }
            return uses;
        });
    }
    private void collect(Job job){
        List<SupplyMaterial> actual=rows.computeIfAbsent(job.scope,k->new ArrayList<>());
        if(wanted.isEmpty()){return;}
        for(SupplyMaterial row:inputs(job)){
            if(!wanted.contains(ChainReport.key(row))){continue;}
            // 目录用料量是配方单份数量。未产生缺口的用途不能把单份量冒充为本轮实测缺口。
            actual.add(new SupplyMaterial(row.identity,row.fluid,row.recipeId,0,row.outputs,row.configured));
        }
        Map<String,SupplyMaterial> unique=new LinkedHashMap<>();
        for(SupplyMaterial row:actual){unique.merge(ChainReport.key(row),row,ChainUsageIndex::combine);}
        actual.clear();actual.addAll(unique.values());
        for(SupplyMaterial row:actual){
            if(row.configured){continue;}
            for(String output:row.outputs.keySet()){
                String key=SupplyPriority.key(row.fluid,output);
                if(!candidates.containsKey(key)){
                    extra.putIfAbsent(key,new SupplyMaterial(output,row.fluid,-1,0,Collections.singletonMap(output,1L),false));
                }
            }
        }
    }
    private static SupplyMaterial combine(SupplyMaterial a,SupplyMaterial b){
        // 树内同材料共用一个链接列表。配置过的生产节点仍由原节点执行，不能借此切换。
        if(a.configured!=b.configured){return a.configured?b:a;}
        Map<String,Long> choices=new LinkedHashMap<>(a.outputs);
        choices.keySet().retainAll(b.outputs.keySet());
        return new SupplyMaterial(a.identity,a.fluid,-1,Math.addExact(a.amount,b.amount),choices,a.configured,
                Math.addExact(a.required,b.required),false);
    }
    private List<SupplyLink> selected(Job job){return selections.getOrDefault(job.scope,job.route.supplyLinks);}

    // 旧链接可能已换配方或不再适用，不能仅凭书签组号把失效链接算作反向依赖。
    private boolean connects(Job source,SupplyLink link,Job child){
        for(ExecutionPlan.Node target:targets.computeIfAbsent(child.scope,k->SupplyLinkSearch.roots(child.plan))){
            if(!link.recipeKey.equals(target.recipeKey)||!link.output.equals(target.output)){continue;}
            for(SupplyMaterial row:inputs(source)){
                if(!row.configured&&row.identity.equals(link.material)
                        &&link.equals(SupplyLinkSearch.link(row,target,child.scope))){return true;}
            }
        }
        return false;
    }
    private List<SupplyLink> dependencies(Job job){
        if(!selections.containsKey(job.scope)){return job.route.supplyLinks;}
        List<SupplyLink> links=new ArrayList<>(job.route.supplyLinks);
        links.addAll(selected(job));
        return links;
    }
    // 链外候选的下级只用于查环，不加入可编辑任务和本轮共享库存。按层合并检索，复用已核实的树。
    private boolean discoverDependencies(ChainPreflight.Access access,boolean searched)throws Exception {
        if(frontier==null){
            frontier=new ArrayDeque<>();
            dependencies.putAll(jobs);
            // 临时配置可能掩盖持久化路线里的另一条边，保存前需要两套路径均可核实。
            for(Job job:jobs.values()){if(selections.containsKey(job.scope)){frontier.add(job);}}
            for(Map<String,Job> options:candidates.values()){
                for(Job option:options.values()){
                    if(dependencies.putIfAbsent(option.scope,option)==null&&!dependencies(option).isEmpty()){frontier.add(option);}
                }
            }
        }
        if(dependencyQuery==null){
            for(int n=0;n<8&&!frontier.isEmpty();n++){
                Job parent=frontier.removeFirst();
                for(SupplyLink link:dependencies(parent)){
                    if(dependencies.containsKey(link.treeScope)){continue;}
                    for(SupplyMaterial row:inputs(parent)){
                        if(!row.configured&&row.fluid==link.fluid&&row.identity.equals(link.material)
                                &&row.outputs.containsKey(link.output)){
                            unresolved.computeIfAbsent(link,k->new HashSet<>()).add(parent.scope);break;
                        }
                    }
                }
            }
            if(!frontier.isEmpty()){return false;}
            if(unresolved.isEmpty()){return true;}
            if(++depth>16||unresolved.size()>128){
                unresolved.values().forEach(unchecked::addAll);
                unresolved.clear();return true;
            }
            Map<String,SupplyMaterial> requests=new LinkedHashMap<>();
            for(SupplyLink link:unresolved.keySet()){
                requests.putIfAbsent(SupplyPriority.key(link.fluid,link.output),new SupplyMaterial(
                        link.output,link.fluid,-1,0,Collections.singletonMap(link.output,1L),false));
            }
            dependencyQuery=new ArrayList<>(requests.values());
        }
        if(searched){return false;}
        Map<SupplyLink,Job> found;
        try{found=access.search(root,dependencyQuery);}
        catch(IllegalStateException failure){
            if(!ChainStorageSearch.localDiscoveryFailure(failure)){throw failure;}
            unresolved.values().forEach(unchecked::addAll);
            found=Collections.emptyMap();
        }
        if(found==null){return false;}
        for(SupplyLink link:unresolved.keySet()){
            Job child=found.get(new SupplyLink(link.fluid,link.output,link.output,link.treeScope,link.recipeKey));
            if(child!=null&&dependencies.putIfAbsent(child.scope,child)==null&&!dependencies(child).isEmpty()){frontier.add(child);}
        }
        unresolved.clear();dependencyQuery=null;
        return frontier.isEmpty();
    }
    // 不接受指回自身、任一上级任务或其同配方副本的链接。多选提交还要核对合并之后的边。
    private boolean cyclic(Job owner,Job candidate,Map<String,List<SupplyLink>> changes,boolean durable){
        ArrayDeque<Job> todo=new ArrayDeque<>();
        Set<String> seen=new HashSet<>();
        todo.add(candidate);
        while(!todo.isEmpty()){
            Job next=todo.removeFirst();
            if(!seen.add(next.scope)){continue;}
            if(unchecked.contains(next.scope)||next.scope.equals(owner.scope)||owner.identity().equals(next.identity())){return true;}
            for(SupplyLink link:changes.getOrDefault(next.scope,durable?next.route.supplyLinks:selected(next))){
                Job child=dependencies.getOrDefault(link.treeScope,jobs.get(link.treeScope));
                if(child!=null&&!seen.contains(child.scope)&&connects(next,link,child)){todo.add(child);}
            }
        }
        return false;
    }
    private void publish(Job job){
        List<SupplyMaterial> materials=rows.get(job.scope);
        Map<SupplyLink,NeiSupplyCatalog.Candidate> valid=new LinkedHashMap<>();
        Map<String,Boolean> cycles=new HashMap<>();
        for(SupplyMaterial row:materials){
            if(row.configured){continue;}
            for(String output:row.outputs.keySet()){
                String key=SupplyPriority.key(row.fluid,output);
                for(Job source:candidates.getOrDefault(key,Collections.emptyMap()).values()){
                    if(cycles.computeIfAbsent(source.scope,k->cyclic(job,source,Collections.emptyMap(),false))){continue;}
                    SupplyLink link=SupplyLinkSearch.link(row,source.target,source.scope);
                    if(link!=null){valid.putIfAbsent(link,source.source);}
                }
            }
        }
        groups.add(new ChainReport.Group(job.scope,job.title(),false,materials,selected(job),valid,job.source,
                Collections.emptyList(),job.output(),job.number(),inputs.getOrDefault(job.scope,Collections.emptyList())));
    }
    void verify(Map<String,List<SupplyLink>> changes){verify(changes,false);}
    void verify(Map<String,List<SupplyLink>> changes,boolean durable){
        for(Map.Entry<String,List<SupplyLink>> entry:changes.entrySet()){
            Job owner=jobs.get(entry.getKey());
            Set<SupplyLink> prior=new HashSet<>(durable?owner.route.supplyLinks:selected(owner));
            for(SupplyLink link:entry.getValue()){
                if(prior.contains(link)){continue;}
                Job candidate=candidates.getOrDefault(SupplyPriority.key(link.fluid,link.output),Collections.emptyMap()).get(link.treeScope);
                if(candidate==null||cyclic(owner,candidate,changes,durable)){throw new IllegalArgumentException("所选补料任务不可用或形成循环依赖");}
            }
        }
    }

    ChainReport poll(ChainPreflight check,ChainPreflight.Access access)throws Exception {
        ChainReport report=check.report();
        if(pending==null){begin(report,check);}
        if(query==null){
            for(int n=0;n<8&&!pending.isEmpty();n++){collect(pending.removeFirst());}
            if(!pending.isEmpty()){return null;}
            query=new ArrayList<>(extra.values());
            pending.addAll(jobs.values());
        }
        boolean searched=!query.isEmpty();
        if(searched){
            Map<SupplyLink,Job> found;
            try{found=access.search(root,query);}
            catch(IllegalStateException failure){
                if(!ChainStorageSearch.localDiscoveryFailure(failure)){throw failure;}
                found=Collections.emptyMap();
            }
            if(found==null){return null;}
            remember(query,found);query=Collections.emptyList();
        }
        if(!discoverDependencies(access,searched)){return null;}
        for(int n=0;n<8&&!pending.isEmpty();n++){publish(pending.removeFirst());}
        return pending.isEmpty()?report.withUsages(groups):null;
    }
}
