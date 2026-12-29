package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SupplyLink;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/** 配置页按帧推进检索。NEI 的页、树和预览只由客户端持有，文件线程只核对冻结的计划和授权。 */
final class SupplyLinkSearch {
    private final Path folder;
    private final ExecutorService files;
    private final ExecutionPlan plan;
    private final SerialRoute route;
    private final String episode,treeScope;
    private final List<SupplyMaterial> materials;
    private final Set<String> targets=new HashSet<>();
    private final Map<SupplyLink,NeiSupplyCatalog.Candidate> accepted=new LinkedHashMap<>();
    private List<NeiSupplyCatalog.Candidate> batch=Collections.emptyList();
    private List<ExecutionPlan.Node> batchTargets=Collections.emptyList();
    private NeiSupplyCatalog.Search search;
    private Future<List<Integer>> reading;
    private Map<SupplyLink,NeiSupplyCatalog.Candidate> result;
    private boolean cancelled;

    SupplyLinkSearch(Path folder,ExecutorService files,ExecutionPlan plan,SerialRoute route,
            String episode,String treeScope,List<SupplyMaterial> materials)throws ReflectiveOperationException {
        this.folder=folder;
        this.files=files;
        this.plan=plan;
        this.route=route;
        this.episode=episode;
        this.treeScope=treeScope;
        this.materials=new ArrayList<>(materials);
        for(SupplyMaterial material:materials){targets.addAll(material.outputs.keySet());}
        if(targets.isEmpty()){result=Collections.emptyMap();}
        else{search=new NeiSupplyCatalog.Search(targets);}
    }

    Map<SupplyLink,NeiSupplyCatalog.Candidate> poll()throws Exception {
        if(cancelled){return null;}
        if(result!=null){return result;}
        if(reading!=null){
            if(!reading.isDone()){return null;}
            List<NeiSupplyCatalog.Candidate> verified=new ArrayList<>();
            List<ExecutionPlan.Node> verifiedTargets=new ArrayList<>();
            for(int index:reading.get()){
                verified.add(batch.get(index));
                verifiedTargets.add(batchTargets.get(index));
            }
            accepted.putAll(options(materials,verified,verifiedTargets));
            reading=null;
            batch=Collections.emptyList();
            batchTargets=Collections.emptyList();
        }
        if(search.finished()){
            result=Collections.unmodifiableMap(new LinkedHashMap<>(accepted));
            search=null;
            accepted.clear();
            return result;
        }
        List<NeiSupplyCatalog.Candidate> found=search.poll();
        if(found==null||found.isEmpty()){return null;}
        // 让文件核验结果的下标与当前客户端批次一致。
        batch=new ArrayList<>();
        batchTargets=new ArrayList<>();
        List<NeiPlanAdapter.RouteSelections> trees=new ArrayList<>();
        List<String> scopes=new ArrayList<>();
        for(NeiSupplyCatalog.Candidate candidate:found){
            if(candidate.treeScope.equals(treeScope)){continue;}
            for(ExecutionPlan.Node target:roots(candidate.plan)){
                if(!targets.contains(target.output)){continue;}
                batch.add(candidate);
                batchTargets.add(target);
                trees.add(candidate.selections);
                scopes.add(candidate.treeScope);
            }
        }
        if(!trees.isEmpty()){
            // 不把含原生对象的检索会话捕获到工作线程。
            reading=verify(files,folder,trees,scopes,batchTargets,plan,route.worldKey,episode,route.playerUuid,route.dimension);
        }
        return null;
    }

    private static Future<List<Integer>> verify(ExecutorService files,Path folder,List<NeiPlanAdapter.RouteSelections> trees,
            List<String> scopes,List<ExecutionPlan.Node> targets,ExecutionPlan parent,String world,String episode,
            String player,int dimension){
        return files.submit(()->{
            List<Integer> accepted=new ArrayList<>();
            for(int index=0;index<trees.size();index++){
                NeiPlanAdapter.RouteSelections tree=trees.get(index);
                ExecutionPlan.Node target=targets.get(index);
                if(!TaskRuntimeHost.validSupplyRoutes(folder,Collections.singletonList(tree),target.output,
                        target.outputKind==ExecutionPlan.OutputKind.FLUID_MB,parent,world,episode,player,dimension,
                        Collections.singletonList(scopes.get(index))).isEmpty()){accepted.add(index);}
            }
            return accepted;
        });
    }

    void cancel(){
        cancelled=true;
        if(reading!=null){reading.cancel(false);reading=null;}
        search=null;
        accepted.clear();
        batch=Collections.emptyList();
        batchTargets=Collections.emptyList();
        result=null;
    }

    /** 补料调度按身份和单位定位目标。多目标树逐根验证，同一产物重复出现时无法唯一指定。 */
    static List<ExecutionPlan.Node> roots(ExecutionPlan plan){
        if(plan.configurationOnly){return Collections.emptyList();}
        Set<Integer> rootIds=new HashSet<>(plan.treeRoots);
        Map<String,ExecutionPlan.Node> unique=new LinkedHashMap<>();
        for(ExecutionPlan.Step step:plan.treeSteps){
            ExecutionPlan.Node node=step.node;
            if(!rootIds.contains(node.id)){continue;}
            String key=(node.outputKind==ExecutionPlan.OutputKind.FLUID_MB?"f:":"i:")+node.output;
            unique.put(key,unique.containsKey(key)?null:node);
        }
        List<ExecutionPlan.Node> result=new ArrayList<>();
        for(ExecutionPlan.Node node:unique.values()){
            if(node!=null&&node.target>0&&!plan.unavailableRecipes.containsKey(node.id)){result.add(node);}
        }
        return result;
    }

    static SupplyLink link(SupplyMaterial material,ExecutionPlan.Node target,String scope){
        if(material.fluid!=(target.outputKind==ExecutionPlan.OutputKind.FLUID_MB)
                ||!material.outputs.containsKey(target.output)){return null;}
        return new SupplyLink(material.fluid,material.identity,target.output,scope,target.recipeKey);
    }

    /** 同一产物可以供多个槽选择。保留材料顺序，单位和配置状态仍由各调用处核实。 */
    static Map<String,List<SupplyMaterial>> byOutput(List<SupplyMaterial> materials){
        Map<String,List<SupplyMaterial>> rows=new LinkedHashMap<>();
        for(SupplyMaterial material:materials){
            for(String output:material.outputs.keySet()){
                rows.computeIfAbsent(output,ignored->new ArrayList<>()).add(material);
            }
        }
        return rows;
    }

    /** 候选树必须已经核对当前玩家的已保存配置。每行按该槽的合法产物独立匹配。 */
    static Map<SupplyLink,NeiSupplyCatalog.Candidate> options(List<SupplyMaterial> materials,
            List<NeiSupplyCatalog.Candidate> candidates,List<ExecutionPlan.Node> targets){
        if(candidates.size()!=targets.size()){throw new IllegalArgumentException("补料树与审核目标数量不符");}
        if(candidates.isEmpty()){return Collections.emptyMap();}
        Map<String,List<SupplyMaterial>> rows=byOutput(materials);
        Map<ExecutionPlan,Set<ExecutionPlan.Node>> verified=new java.util.IdentityHashMap<>();
        Map<SupplyLink,NeiSupplyCatalog.Candidate> options=new LinkedHashMap<>();
        for(int index=0;index<candidates.size();index++){
            NeiSupplyCatalog.Candidate candidate=candidates.get(index);
            ExecutionPlan.Node target=targets.get(index);
            if(!verified.computeIfAbsent(candidate.plan,plan->new HashSet<>(roots(plan))).contains(target)){
                throw new IllegalArgumentException("补料树与审核目标不符");
            }
            for(SupplyMaterial material:rows.getOrDefault(target.output,Collections.emptyList())){
                SupplyLink link=link(material,target,candidate.treeScope);
                if(link!=null){options.putIfAbsent(link,candidate);}
            }
        }
        return Collections.unmodifiableMap(options);
    }
}
