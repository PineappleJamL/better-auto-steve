package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SupplyLink;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 启动前仅沿有效的向下链接汇集仓储。这里不发起库存查询，也不选择要执行的补料分支。 */
final class ChainStorageSearch {
    private static final int MAX_DEPTH=16,MAX_CHILDREN=128,MAX_PATHS=4096;

    private static final class Branch {
        final Job job;
        final Branch parent;
        final int depth;
        final BitSet ancestors;
        Branch(Job job,Branch parent,BitSet ancestors){
            this.job=job;this.parent=parent;this.ancestors=ancestors;depth=parent==null?0:parent.depth+1;
        }
    }

    private final List<StationBindings> stations=new ArrayList<>();
    private final List<String> problems=new ArrayList<>();
    List<String> problems(){return Collections.unmodifiableList(new ArrayList<>(problems));}
    private final ArrayDeque<Branch> pending=new ArrayDeque<>();
    private final Job root;
    private final Map<String,Job> visited=new LinkedHashMap<>();
    private final Map<String,List<Job>> edges=new HashMap<>();
    // 一般菱形图只走一次。遇到同配方异书签的祖先冲突，才在已核实的边上区分该配方的有无。
    private final Map<Map<String,Object>,Integer> conflicts=new HashMap<>();
    private final Map<String,Set<BitSet>> paths=new HashMap<>();
    private boolean replay;
    private int pathCount;
    private final Map<String,Job> children=new LinkedHashMap<>();
    private final Map<String,List<SupplyLink>> selections;
    private final List<WorkbenchSelection> rootBenches;
    private List<SupplyMaterial> rows;
    private Map<SupplyLink,Job> verified;
    private int index;

    ChainStorageSearch(Job root,Map<String,List<SupplyLink>> selections){
        this(root,selections,Collections.emptyList());
    }

    ChainStorageSearch(Job root,Map<String,List<SupplyLink>> selections,List<WorkbenchSelection> rootBenches){
        this.root=root;this.selections=selections;
        this.rootBenches=rootBenches;
        include(root,null);
    }

    private void include(Job job,Branch parent){
        for(Branch p=parent;p!=null;p=p.parent){
            if(p.job.scope.equals(job.scope)){return;}
            if(p.job.identity().equals(job.identity())){
                if(!conflicts.containsKey(job.identity())){
                    conflicts.put(job.identity(),conflicts.size());replay=true;
                }
                return;
            }
        }
        if(parent!=null&&parent.depth>=MAX_DEPTH){
            if(visited.containsKey(job.scope)){return;}
            throw new IllegalStateException("共享仓储链接超过本轮核验上限（16 层）");
        }
        if(!visited.containsKey(job.scope)){
            if(visited.size()>MAX_CHILDREN){throw new IllegalStateException("共享仓储链接超过本轮核验上限（128 个下级任务）");}
            visited.put(job.scope,job);
            if(job.stations!=null){stations.add(job.stations);}
        }
        if(selected(job).isEmpty()){return;}
        BitSet ancestors=parent==null?new BitSet():(BitSet)parent.ancestors.clone();
        Integer bit=conflicts.isEmpty()?null:conflicts.get(job.identity());
        if(bit!=null){ancestors.set(bit);}
        if(!paths.computeIfAbsent(job.scope,k->new HashSet<>()).add(ancestors)){return;}
        if(++pathCount>MAX_PATHS){throw new IllegalStateException("共享仓储链接路径超过本轮核验上限");}
        pending.addLast(new Branch(job,parent,ancestors));
    }

    private List<SupplyLink> selected(Job job){
        return selections.getOrDefault(job.scope,job.route.supplyLinks);
    }

    /** 只向现有的 NEI 检索请求已选择的产物。已配置生产节点以及不再合法的候选不能借用仓储。 */
    private List<SupplyMaterial> requests(Branch branch){
        Job job=branch.job;
        Map<String,Set<String>> wanted=new HashMap<>();
        for(SupplyLink link:selected(job)){
            if(!root.scope.equals(link.treeScope)){
                wanted.computeIfAbsent((link.fluid?"f:":"i:")+link.material,k->new HashSet<>()).add(link.output);
            }
        }
        if(wanted.isEmpty()){return Collections.emptyList();}
        List<WorkbenchSelection> benches=branch.parent==null?rootBenches:
                job.source==null?Collections.emptyList():job.source.selections.workbenches;
        List<SupplyMaterial> result=new ArrayList<>();
        for(SupplyMaterial row:SupplyMaterial.all(job.plan,job.route,benches)){
            if(row.configured){continue;}
            Set<String> requested=wanted.get((row.fluid?"f:":"i:")+row.identity);
            if(requested==null){continue;}
            Map<String,Long> outputs=new LinkedHashMap<>(row.outputs);
            outputs.keySet().retainAll(requested);
            if(!outputs.isEmpty()){result.add(new SupplyMaterial(row.identity,row.fluid,row.recipeId,row.amount,outputs,false));}
        }
        return result;
    }

    private static boolean matches(SupplyLink link,Job child){
        return child!=null&&child.target!=null&&link.treeScope.equals(child.scope)
                &&link.recipeKey.equals(child.target.recipeKey)&&link.output.equals(child.target.output)
                &&link.fluid==(child.target.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
    }

    // 客户端把原异常类型和消息一并送回。仅目录本身不可用、单项或分组失效可继续只读检查。
    // 书签来源整体切换、权限或世界变化、预算超限及未知异常不允许降级。
    static boolean localDiscoveryFailure(Exception failure){
        if(failure.getClass()!=IllegalStateException.class||failure.getCause()!=null){return false;}
        String message=failure.getMessage();
        String prefix="无法检索 NEI 合成树：ReflectiveOperationException: ";
        if(message==null||!message.startsWith(prefix)){return false;}
        switch(message.substring(prefix.length())){
            case "当前世界的 NEI 书签尚未加载":
            case "NEI 书签不可用":
            case "NEI 书签存储不可用":
            case "NEI 书签网格格式不符":
            case "检索期间 NEI 书签变化":
            case "检索期间 NEI 合成树分组变化":
                return true;
            default:return false;
        }
    }

    private boolean discover(Branch branch,ChainPreflight.Access access)throws Exception {
        List<SupplyLink> links=selected(branch.job);
        if(rows==null){
            rows=requests(branch);
            if(links.stream().allMatch(link->root.scope.equals(link.treeScope)||matches(link,visited.get(link.treeScope)))){
                verified=Collections.emptyMap();
            }
        }
        if(!rows.isEmpty()){
            if(verified==null){
                try{verified=access.search(branch.job,rows);}
                catch(IllegalStateException failure){
                    if(!localDiscoveryFailure(failure)){throw failure;}
                    problems.add(branch.job.title()+" · "+failure.getMessage());
                    // 结果未通过最后一次快照核对。记录空边以便路径重放，不能借其它路径已发现的子树补齐。
                    verified=Collections.emptyMap();index=links.size();
                }
                if(verified==null){return false;}
            }
            // 结果可能包含同产物的其它书签。分刻核对本轮选择、合法输入和来源配方三者。
            for(int n=0;index<links.size();n++){
                if(n==16){return false;}
                SupplyLink link=links.get(index++);
                Job child=visited.get(link.treeScope);
                if(!matches(link,child)){child=verified.get(link);}
                if(!matches(link,child)){continue;}
                for(SupplyMaterial row:rows){
                    if(row.identity.equals(link.material)&&link.equals(SupplyLinkSearch.link(row,child.target,child.scope))){
                        children.putIfAbsent(child.scope,child);break;
                    }
                }
            }
        }
        edges.put(branch.job.scope,new ArrayList<>(children.values()));
        children.clear();rows=null;verified=null;index=0;
        return true;
    }

    boolean tick(ChainPreflight.Access access)throws Exception {
        Branch branch=pending.peekFirst();
        if(branch==null){return true;}
        if(!edges.containsKey(branch.job.scope)&&!discover(branch,access)){return false;}
        List<Job> next=edges.get(branch.job.scope);
        for(int n=0;index<next.size();n++){
            if(n==16){return false;}
            include(next.get(index++),branch);
        }
        index=0;pending.removeFirst();
        if(pending.isEmpty()&&replay){
            // 旧路径可能把不同祖先合并过。从根重算可达性，沿用已核实邻边及仓储，不重复检索。
            replay=false;paths.clear();include(root,null);
        }
        return pending.isEmpty();
    }

    void excludeMachines(ChainStorage storage){
        for(Job job:visited.values()){storage.excludeMachines(job.route);}
    }
    boolean requiresCarriers(){return requiresCarriers(visited.values());}
    static boolean requiresCarriers(Iterable<Job> jobs){
        for(Job job:jobs){
            if(job.plan.treeSteps.stream().anyMatch(step->!step.node.fluidInputsMbPerRun.isEmpty()
                    ||step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){return true;}
        }
        return false;
    }

    Map<String,Job> jobs(){
        if(!pending.isEmpty()){throw new IllegalStateException("共享仓储链接尚未核实");}
        return Collections.unmodifiableMap(visited);
    }

    List<StationBindings> stations(){
        if(!pending.isEmpty()){throw new IllegalStateException("共享仓储链接尚未核实");}
        return Collections.unmodifiableList(stations);
    }
}
